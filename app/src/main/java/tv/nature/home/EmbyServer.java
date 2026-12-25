package tv.nature.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import org.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** One TV profile. Only an address saved on this TV can receive credentials. */
final class EmbyServer implements EmbyResume.Source {
    private static final String ALIAS = "tv.nature.home.emby1";
    private final String origin, device;
    private String user, token;
    private final AtomicFile session;
    private final android.content.SharedPreferences settings;
    private static final String BOUND = "emby_session_origin";
    private static final Object LOCK = new Object();

    EmbyServer(Context context) {
        settings=context.getSharedPreferences("media_servers",Context.MODE_PRIVATE);
        origin = MediaServer.EMBY.origin(context);
        session = new AtomicFile(new File(context.getNoBackupFilesDir(),"emby.session"));
        device = UUID.randomUUID().toString();
    }

    static boolean configured(Context context) {
        return MediaServer.EMBY.available(context) && !MediaServer.EMBY.origin(context).isEmpty();
    }

    boolean connected() {
        return !origin.isEmpty() && origin.equals(settings.getString(BOUND,"")) && session.getBaseFile().isFile();
    }

    // Older builds stored only the encrypted session. Authenticate its origin locally.
    void recoverSession() {
        synchronized (LOCK) {
            if (origin.isEmpty() || connected() || !session.getBaseFile().isFile()) return;
            try {
                load();
                settings.edit().putString(BOUND,origin).apply();
            } catch (IOException otherServer) { /* Keep it for the original address. */ }
        }
    }

    private SecretKey key(boolean create) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey existing = (SecretKey)store.getKey(ALIAS,null);
        if (existing != null || !create) return existing;
        KeyGenerator generator = KeyGenerator.getInstance("AES","AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }

    private String clientId;
    void login(String name,String password) throws Exception {
        clientId = device;
        byte[] body = new JSONObject().put("Username",name).put("Pw",password)
                .toString().getBytes(StandardCharsets.UTF_8);
        JSONObject data;
        try {
            data = new JSONObject(new String(fetch("/Users/AuthenticateByName",body,262144),StandardCharsets.UTF_8));
        } finally { Arrays.fill(body,(byte)0); }
        user = data.getJSONObject("User").getString("Id");
        token = data.getString("AccessToken");
        if (!EmbyResume.validId(user) || !EmbyResume.validId(token)) throw new IOException();
    }

    void save() throws Exception {
        synchronized (LOCK) {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,key(true));
            cipher.updateAAD(origin.getBytes(StandardCharsets.UTF_8));
            byte[] data = cipher.doFinal((user+"\n"+token+"\n"+clientId).getBytes(StandardCharsets.UTF_8));
            if (cipher.getIV().length != 12) throw new IOException();
            FileOutputStream out = session.startWrite();
            try {
                out.write(cipher.getIV());
                out.write(data);
                session.finishWrite(out);
                settings.edit().putString(BOUND,origin).apply();
            } catch (IOException e) { session.failWrite(out); throw e; }
        }
    }

    private void load() throws IOException {
        synchronized (LOCK) {
            try {
                byte[] data = session.readFully();
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,data,0,12));
                cipher.updateAAD(origin.getBytes(StandardCharsets.UTF_8));
                String[] parts = new String(cipher.doFinal(data,12,data.length-12),StandardCharsets.UTF_8).split("\n");
                user = parts[0];
                token = parts[1];
                clientId = parts[2];
            } catch (Exception e) { throw new IOException(); }
        }
    }

    void disconnect() {
        synchronized (LOCK) {
            try { load(); } catch (IOException ignored) { }
            session.delete();
            settings.edit().remove(BOUND).apply();
        }
        if (token!=null) try { fetch("/Sessions/Logout",new byte[0],8192); } catch (IOException ignored) { }
    }

    static class Rejected extends IOException { }

    private byte[] fetch(String path, byte[] body, int limit) throws IOException {
        String auth="MediaBrowser Client=\"Kassatka TV\", Device=\"Android TV\", DeviceId=\""
                +clientId+"\", Version=\""+BuildConfig.VERSION_NAME+"\"";
        String[] headers=token==null ? new String[]{"X-Emby-Authorization",auth}
                : new String[]{"X-Emby-Authorization",auth,"X-Emby-Token",token};
        try (MediaResponse c=MediaResponse.open(origin,origin+"/emby"+path,body,3500,5500,headers)) {
            if (c.status==401 || c.status==403) throw new Rejected();
            if (c.status<200 || c.status>=300 || c.length>limit) throw new IOException();
            if (c.stream==null) return new byte[0];
            try (ByteArrayOutputStream bytes=new ByteArrayOutputStream()) {
                byte[] buf=new byte[8192];
                for (int n;(n=c.stream.read(buf))!=-1;) {
                    if (bytes.size()+n>limit) throw new IOException();
                    bytes.write(buf,0,n);
                }
                return bytes.toByteArray();
            }
        }
    }

    @Override public InputStream resume(String profile) throws IOException {
        load();
        return new ByteArrayInputStream(fetch("/Users/"+user+"/Items/Resume?Limit=8&MediaTypes=Video"
                +"&EnableUserData=true&EnableImages=true&ImageTypeLimit=1&Fields=SeriesName,ParentId",
                null,262144));
    }

    Bitmap cover(EmbyResume item) {
        if (item.thumb || item.backdrop) {
            Bitmap wide = image(item.id,item.thumb ? "Thumb":"Backdrop/0");
            if (wide!=null) return wide;
        }
        String parent = EmbyResume.validId(item.backdropId) ? item.backdropId : item.seriesId;
        if (EmbyResume.validId(parent)) {
            Bitmap backdrop = image(parent,"Backdrop/0");
            if (backdrop!=null) return backdrop;
        }
        return image(item.id,"Primary");
    }

    private Bitmap image(String id,String type) {
        try {
            byte[] data=fetch("/Items/"+id+"/Images/"+type+"?MaxWidth=500&MaxHeight=300&Quality=88&Format=jpg",
                    null,524288);
            BitmapFactory.Options size=new BitmapFactory.Options();
            size.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(data,0,data.length,size);
            if (size.outWidth<=0 || size.outHeight<=0 || size.outWidth>1024 || size.outHeight>800) return null;
            return BitmapFactory.decodeByteArray(data,0,data.length);
        } catch (IOException ignored) { return null; }
    }
}
