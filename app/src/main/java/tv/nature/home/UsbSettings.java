package tv.nature.home;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.MediaStore;
import android.util.Log;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.*;

/** Only mounted, removable volumes. Never silently redirect a backup to internal storage. */
final class UsbSettings {
    private static final String DOWNLOAD = "Download/Kassatka-TV/";
    private static final String MEDIA = "Android/media/tv.nature.home/Kassatka-TV/";
    private static final String PREFIX = "Kassatka-TV";
    private static final String TAG = "KassatkaUSB";

    static final class Drive {
        final String id, label;
        final File root;
        final Uri downloads;
        final boolean writable;

        Drive(String id, String label, File root, Uri downloads, boolean writable) {
            this.id=id;
            this.label=label;
            this.root=root;
            this.downloads=downloads;
            this.writable=writable;
        }
    }

    static List<Drive> drives(Context c) {
        List<Drive> result = new ArrayList<>();
        StorageManager manager=c.getSystemService(StorageManager.class);
        if (manager==null) return result;
        for (StorageVolume v : manager.getStorageVolumes()) {
            if (!v.isRemovable() || v.isEmulated() || v.isPrimary()) continue;
            boolean writable=Environment.MEDIA_MOUNTED.equals(v.getState());
            if (!writable && !Environment.MEDIA_MOUNTED_READ_ONLY.equals(v.getState())) continue;
            String uuid=v.getUuid();
            File root=null;
            Uri downloads=null;
            if (Build.VERSION.SDK_INT>=30) {
                root=v.getDirectory();
                String name=v.getMediaStoreVolumeName();
                if (name!=null && !name.equals(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                        && !name.equals(MediaStore.VOLUME_EXTERNAL))
                    downloads=MediaStore.Downloads.getContentUri(name);
            } else if (uuid!=null && uuid.matches("[A-Za-z0-9-]+")) {
                root=new File("/storage",uuid).getAbsoluteFile();
                if (Build.VERSION.SDK_INT==29) {
                    for (String name : MediaStore.getExternalVolumeNames(c))
                        if (name.equalsIgnoreCase(uuid)) downloads=MediaStore.Downloads.getContentUri(name);
                }
            }
            if (root==null || !root.isAbsolute()) continue;
            String label=v.getDescription(c);
            try {
                android.system.StructStatVfs stat=android.system.Os.statvfs(root.getPath());
                if ((stat.f_flag & android.system.OsConstants.ST_RDONLY)!=0) writable=false;
                label+=" · "+android.text.format.Formatter.formatFileSize(c,stat.f_blocks*stat.f_frsize)
                        +(" " + UiLanguage.text(R.string.ui_free_562,"· свободно") + " ")+android.text.format.Formatter.formatFileSize(c,stat.f_bavail*stat.f_frsize);
            } catch (android.system.ErrnoException | RuntimeException unavailable) {
                label+=" · "+root.getName();
            }
            result.add(new Drive(root.getAbsolutePath()+"#"+uuid,label,root,downloads,writable));
        }
        return result;
    }

    static Drive current(Context c,String id) throws IOException {
        for (Drive drive : drives(c)) if (drive.id.equals(id)) return drive;
        throw new IOException("USB disconnected");
    }

    static final class Copy {
        final String name;
        final String folder;
        final File file;
        final Uri uri;

        Copy(String folder,String name,File file,Uri uri) {
            this.name=name;
            this.folder=folder;
            this.file=file;
            this.uri=uri;
        }

        InputStream open(Context context) throws IOException {
            if (uri!=null) {
                InputStream stream=context.getContentResolver().openInputStream(uri);
                if (stream==null) throw new IOException("USB unavailable");
                return stream;
            }
            if (!file.getCanonicalFile().equals(file.getAbsoluteFile())
                    || !Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Invalid file");
            return Files.newInputStream(file.toPath(),LinkOption.NOFOLLOW_LINKS);
        }
    }

    private static File folder(Drive drive,String relative) throws IOException {
        File dir=new File(drive.root,relative);
        if (!dir.getCanonicalFile().equals(dir.getAbsoluteFile())) throw new IOException("Invalid directory");
        return dir;
    }

    private static boolean accepted(String name) {
        return name!=null && name.matches("(?i)Kassatka-TV(?:[-_ (][a-z0-9 _()\\-]{1,72})?\\.json");
    }

    static List<Copy> copies(Context context, Drive drive) {
        Map<String,Copy> files=new LinkedHashMap<>();
        if (Build.VERSION.SDK_INT>=29 && drive.downloads!=null) {
            String[] columns={"_id","_display_name"};
            try (Cursor cursor=context.getContentResolver().query(drive.downloads,columns,
                    "relative_path=? AND is_pending=0",new String[]{DOWNLOAD},null)) {
                while (cursor!=null && cursor.moveToNext()) {
                    String name=cursor.getString(1);
                    if (accepted(name)) files.put(DOWNLOAD+name,new Copy(DOWNLOAD,name,null,
                            ContentUris.withAppendedId(drive.downloads,cursor.getLong(0))));
                }
            } catch (RuntimeException unavailable) {
                Log.i(TAG,"Download index unavailable");
            }
        }
        for (String relative : new String[]{DOWNLOAD,MEDIA,"Kassatka-TV/",""}) {
            try {
                File dir=folder(drive,relative);
                File[] candidates=dir.listFiles((parent,name) -> accepted(name));
                if (candidates==null) continue;
                for (File file : candidates) {
                    if (!Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS) || !file.canRead()) continue;
                    files.putIfAbsent(relative+file.getName(),new Copy(relative,file.getName(),file,null));
                }
            } catch (IOException | SecurityException denied) {
                Log.i(TAG,"USB directory unavailable");
            }
        }
        List<Copy> result=new ArrayList<>(files.values());
        result.sort((a,b)->b.name.compareToIgnoreCase(a.name));
        return result;
    }

    static Copy export(Context c,Drive drive) throws Exception {
        if (!drive.writable) throw new IOException("Read only");
        byte[] bytes=SettingsCopy.encode(c).getBytes(StandardCharsets.UTF_8);
        String stamp=new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss",Locale.ROOT).format(new Date());
        String name=PREFIX+"-"+stamp+"-"+UUID.randomUUID().toString().substring(0,6)+".json";
        if (Build.VERSION.SDK_INT>=29 && drive.downloads!=null) {
            try {
                return saveDownload(c,drive.downloads,name,bytes);
            } catch (IOException | RuntimeException unavailable) {
                Log.i(TAG,"USB Download unavailable: "+unavailable.getClass().getSimpleName());
            }
        }
        // Some TV firmwares mount removable storage without a MediaStore provider.
        for (String path : new String[]{DOWNLOAD,MEDIA}) {
            try {
                return saveFile(c,drive,path,name,bytes);
            } catch (IOException | SecurityException denied) {
                Log.i(TAG,"USB directory write failed: "+denied.getClass().getSimpleName());
            }
        }
        throw new IOException("No writable USB folder");
    }

    private static void verify(Context context,Copy copy,byte[] expected) throws IOException {
        try (InputStream input=copy.open(context)) {
            byte[] actual=new byte[expected.length];
            new DataInputStream(input).readFully(actual);
            if (input.read()!=-1 || !Arrays.equals(actual,expected)) throw new IOException("USB verification failed");
        }
    }

    static Copy saveFile(Context c,Drive drive,String relative,String name,byte[] bytes) throws IOException {
        if (!drive.writable || !accepted(name) || !(DOWNLOAD.equals(relative) || MEDIA.equals(relative)))
            throw new IOException("Invalid USB destination");
        File dir=folder(drive,relative);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create folder");
        File target=new File(folder(drive,relative),name);
        Copy copy=new Copy(relative,name,target,null);
        // CREATE_NEW is atomic even when a file with the same name already exists.
        OutputStream out=Files.newOutputStream(target.toPath(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);
        try {
            try (OutputStream stream=out) { stream.write(bytes); }
            verify(c,copy,bytes);
            return copy;
        } catch (IOException | RuntimeException failure) {
            if (!target.delete()) Log.w(TAG,"Could not remove incomplete copy");
            throw failure;
        }
    }

    @androidx.annotation.RequiresApi(29)
    private static Copy saveDownload(Context c,Uri collection,String name,byte[] bytes) throws IOException {
        ContentResolver resolver=c.getContentResolver();
        ContentValues meta=new ContentValues();
        meta.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
        meta.put(MediaStore.MediaColumns.RELATIVE_PATH,DOWNLOAD);
        meta.put(MediaStore.MediaColumns.MIME_TYPE,"application/json");
        meta.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri item=resolver.insert(collection,meta);
        if (item==null) throw new IOException("No file created");
        boolean published=false;
        try {
            Copy copy=new Copy(DOWNLOAD,name,null,item);
            try (OutputStream stream=resolver.openOutputStream(item,"w")) {
                if (stream==null) throw new IOException("No stream");
                stream.write(bytes);
            }
            verify(c,copy,bytes);
            meta.clear();
            meta.put(MediaStore.MediaColumns.IS_PENDING,0);
            if (resolver.update(item,meta,null,null)!=1) throw new IOException("Cannot publish copy");
            published=true;
            return copy;
        } finally {
            if (!published) resolver.delete(item,null,null);
        }
    }
}
