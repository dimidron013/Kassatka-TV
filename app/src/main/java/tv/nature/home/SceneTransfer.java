package tv.nature.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;
import java.io.*;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import tv.nature.home.SceneCatalog.Scene;

final class SceneTransfer {
    interface Transport { InputStream open(String path) throws IOException; }
    interface Progress { void percent(int value); }
    interface Validator { boolean playable(File video,boolean requireAudio); }
    static final class Problem extends IOException {
        Problem(String message) { super(message); }
    }
    private final Context app;
    private final SceneStore store;
    private final Transport source;
    private final Validator validator;
    volatile boolean cancelled;

    SceneTransfer(Context c) { this(c,SceneTransfer::https,WallpaperLibrary::hasPlayableVideoSamples); }
    SceneTransfer(Context c,Transport source,Validator validator) {
        app=c.getApplicationContext();
        store=new SceneStore(c);
        this.source=source;
        this.validator=validator;
    }

    private static InputStream https(String path) throws IOException {
        HttpsURLConnection http=(HttpsURLConnection)new URL(SceneCatalog.BASE+path).openConnection();
        try {
            http.setConnectTimeout(8000);
            http.setReadTimeout(12000);
            http.setInstanceFollowRedirects(false);
            http.setUseCaches(false);
            http.setRequestProperty("Accept-Encoding","identity");
            if (http.getResponseCode()!=200) throw new IOException("Media unavailable");
            return new FilterInputStream(http.getInputStream()) {
                @Override public void close() throws IOException {
                    try { super.close(); } finally { http.disconnect(); }
                }
            };
        } catch (IOException | RuntimeException e) { http.disconnect(); throw e; }
    }

    private void active() throws InterruptedIOException {
        if (cancelled || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    private void transfer(String path,OutputStream out,long max,String sha,Progress progress) throws IOException {
        active();
        MessageDigest digest;
        try { digest=MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new IOException(e); }
        long size=0, start=SystemClock.elapsedRealtime();
        int last=-1;
        try (InputStream input=source.open(path)) {
            byte[] buf=new byte[65536];
            for (int n;(n=input.read(buf))!=-1;) {
                active();
                if (SystemClock.elapsedRealtime()-start>(progress==null?25000:600000))
                    throw new Problem(UiLanguage.text(R.string.ui_download_timed_out,"Слишком долгая загрузка"));
                size+=n;
                if (n==0 || size>max) throw new Problem(UiLanguage.text(R.string.ui_wrong_file_size,"Неверный размер файла"));
                digest.update(buf,0,n);
                out.write(buf,0,n);
                int percent=(int)(100*size/max);
                if (progress!=null && last!=percent) { last=percent; progress.percent(percent); }
            }
        }
        active();
        if (progress!=null && size!=max) throw new Problem(UiLanguage.text(R.string.ui_incomplete_download,"Файл загружен не полностью"));
        if (sha!=null) {
            StringBuilder hex=new StringBuilder();
            for (byte b : digest.digest()) hex.append(String.format(Locale.ROOT,"%02x",b&255));
            if (!sha.contentEquals(hex)) throw new Problem(UiLanguage.text(R.string.ui_sha_256_check_failed,"Файл не прошёл проверку SHA-256"));
        }
    }

    List<Scene> catalog() throws IOException {
        return catalog(false);
    }

    List<Scene> catalog(boolean automatic) throws IOException {
        String previous=store.prefs.getString("catalog",null);
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        transfer("catalog.json",data,SceneCatalog.LIMIT,null,null);
        String raw=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data.toByteArray())).toString();
        List<Scene> scenes=SceneCatalog.parse(raw);
        active();
        SceneNews.record(store.prefs,previous,raw,scenes,automatic);
        return scenes;
    }

    static File previewFile(Context app, Scene scene) {
        return new File(app.getCacheDir(),"scene-"+scene.previewSha+".webp");
    }

    Bitmap preview(Scene scene,boolean online,int width) throws IOException {
        File file=previewFile(app,scene);
        if (!file.exists() && online) {
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();
            transfer(scene.preview,buffer,512*1024,scene.previewSha,null);
            File tmp=File.createTempFile("pic-", ".part",app.getCacheDir());
            try {
                try (OutputStream out=new FileOutputStream(tmp)) {buffer.writeTo(out);}
                Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE);
            } finally {tmp.delete();}
        }
        if (!file.isFile()) return null;
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(file.getPath(),options);
        if (options.outWidth<=0 || options.outHeight<=0 || options.outWidth>1280 || options.outHeight>720
                || !"image/webp".equals(options.outMimeType)) {
            file.delete();
            throw new IOException("Bad preview");
        }
        options.inJustDecodeBounds=false;
        options.inSampleSize=1;
        while (options.outWidth>width*options.inSampleSize || options.outHeight*16>width*9*options.inSampleSize)
            options.inSampleSize*=2;
        return BitmapFactory.decodeFile(file.getPath(),options);
    }

    static void checkSpace(long free,long size) throws Problem {
        if (free<size+32L*1024*1024) throw new Problem(UiLanguage.text(R.string.ui_not_enough_space,"Недостаточно места на ТВ"));
    }

    // Only the app's foreground catalog can initiate a transfer. Never replace a playable
    // file until the new one has passed both integrity and device decoder checks.
    void download(Scene scene,Progress progress) throws IOException {
        synchronized (SceneTransfer.class) {
            active();
            File dir=SceneStore.directory(app);
            if (!dir.isDirectory() && !dir.mkdirs()) throw new Problem(UiLanguage.text(R.string.ui_storage_unavailable,"Хранилище недоступно"));
            File[] leftovers=dir.listFiles(f -> f.getName().endsWith(".part"));
            if (leftovers!=null) for (File f : leftovers) f.delete();
            checkSpace(dir.getUsableSpace(),scene.bytes);
            File tmp=File.createTempFile("download-", ".part",dir);
            try {
                try (FileOutputStream out=new FileOutputStream(tmp)) {
                    transfer(scene.video,out,scene.bytes,scene.sha,progress);
                    out.getFD().sync();
                }
                active();
                if (!validator.playable(tmp,scene.audio)) throw new Problem(UiLanguage.text(R.string.ui_unsupported_video_or_sound,"ТВ не распознал видео или звук"));
                active();
                Files.move(tmp.toPath(),scene.file(app).toPath(),StandardCopyOption.ATOMIC_MOVE);
                store.register(scene);
            } finally { tmp.delete(); }
        }
    }
}
