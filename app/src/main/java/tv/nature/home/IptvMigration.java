package tv.nature.home;

import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.os.StatFs;

import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

/** Called under the IptvStore lock. No other IPTV database handles may be open. */
final class IptvMigration {
    static final int VERSION=6;
    static final long RETENTION=TimeUnit.DAYS.toMillis(7);
    private static final long RESERVE=4*1024*1024L;
    private static final String[] SIDE_FILES={"-journal","-wal","-shm"};
    private IptvMigration() {}

    static File backup(Context context) {return new File(context.getNoBackupFilesDir(),"iptv-before-v6.db");}
    private static File staging(Context context) {return new File(context.getNoBackupFilesDir(),"iptv-v6-copy.tmp");}

    private static SQLiteDatabase connect(File file,int flags) {
        // The default Android corruption handler deletes a damaged database.
        return SQLiteDatabase.openDatabase(file.getPath(),null,
                flags|SQLiteDatabase.NO_LOCALIZED_COLLATORS,corrupt->{});
    }

    static SQLiteDatabase open(Context context,IptvStore.Change initialize,IptvStore.Change providers)
            throws IOException {
        File live=IptvStore.file(context);
        SQLiteDatabase db=null;
        try {
            db=connect(live,SQLiteDatabase.CREATE_IF_NECESSARY);
            int version=db.getVersion();
            if(version==VERSION) {
                try {
                    File saved=backup(context);
                    if(saved.isFile() && expired(saved))discard(context);
                    else if(staging(context).isFile())remove(staging(context));
                } catch(IOException ignored) { /* Retry cleanup on the next open. */ }
                return db;
            }
            if(version<0 || version>VERSION)throw new IOException();
            if(version==0 && DatabaseUtils.longForQuery(db,"SELECT COUNT(*) FROM sqlite_master "+
                    "WHERE type='table' AND name NOT IN ('android_metadata','sqlite_sequence')",null)!=0)
                throw new IOException();
            if(version>0) {
                checkpoint(db);
                db.close();
                copyClosed(context,live,backup(context),version);
                db=connect(live,SQLiteDatabase.OPEN_READWRITE);
                if(db.getVersion()!=version)throw new IOException();
            }
            db.beginTransaction();
            try {
                byte[] before=version>0?fingerprint(db,version):null;
                if(version==0) {
                    // IptvCatalog.create already includes providers, folders and archive columns.
                    initialize.apply(db);
                } else {
                    if(version<3) {
                        if(version==1)IptvCatalog.addSources(db);
                        IptvSources.create(db);
                    }
                    providers.apply(db);
                    if(version<5) {
                        IptvHistory.create(db);
                        IptvGuide.create(db);
                        IptvReminderStore.create(db);
                    }
                }
                IptvProviders.sync(db);
                if(before!=null && !Arrays.equals(before,fingerprint(db,version)))throw new IOException();
                if(Thread.currentThread().isInterrupted())throw new IOException();
                check(db);
                db.setVersion(VERSION);
                db.setTransactionSuccessful();
            } finally {db.endTransaction();}
            return db;
        } catch(IOException | RuntimeException failure) {
            if(db!=null && db.isOpen()) db.close();
            throw new IOException();
        }
    }

    private static void checkpoint(SQLiteDatabase db) throws IOException {
        if(db.inTransaction())throw new IOException();
        // Non-WAL databases return (0,-1,-1). A busy checkpoint is not a valid snapshot.
        try(Cursor c=db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)",null)) {
            if(!c.moveToFirst() || c.getInt(0)!=0 || c.getLong(1)!=c.getLong(2))throw new IOException();
        }
    }

    private static void check(SQLiteDatabase db) throws IOException {
        if(!"ok".equals(DatabaseUtils.stringForQuery(db,"PRAGMA quick_check(1)",null)))throw new IOException();
        try(Cursor c=db.rawQuery("PRAGMA foreign_key_check",null)) {
            if(c.moveToFirst())throw new IOException();
        }
    }

    private static boolean expired(File file) {
        return System.currentTimeMillis()-file.lastModified()>=RETENTION;
    }

    static boolean fits(long bytes,long free) {
        // A copy, a rollback journal and growth of the upgraded tables.
        return bytes>0 && free>=RESERVE && bytes<=(free-RESERVE)/3;
    }

    private static void sideFiles(File file) throws IOException {
        for(String suffix:SIDE_FILES)Files.deleteIfExists(new File(file.getPath()+suffix).toPath());
    }

    private static void remove(File file) throws IOException {
        sideFiles(file);
        Files.deleteIfExists(file.toPath());
    }

    static void discard(Context context) throws IOException {
        remove(staging(context));
        remove(backup(context));
    }

    private static void copyClosed(Context context,File from,File target,int expected) throws IOException {
        File temp=staging(context);
        remove(temp);
        StatFs volume=new StatFs(context.getNoBackupFilesDir().getPath());
        if((volume.getTotalBytes()>0 && !fits(from.length(),volume.getAvailableBytes())) ||
                new File(from.getPath()+"-wal").length()!=0)
            throw new IOException();
        try {
            Files.copy(from.toPath(),temp.toPath());
            if(temp.length()!=from.length())throw new IOException();
            try(FileChannel channel=FileChannel.open(temp.toPath(),StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            try(SQLiteDatabase copy=connect(temp,SQLiteDatabase.OPEN_READONLY)) {
                int version=copy.getVersion();
                if(version<1 || version>=VERSION || (expected>0 && version!=expected))throw new IOException();
                check(copy);
                // A structurally valid but unrelated SQLite file is not a rollback candidate.
                if(expected==0)fingerprint(copy,version);
            }
            // Only a closed, checkpointed target is replaced. Never replace a live database
            // when the OS cannot provide atomic rename within this private directory.
            if(new File(target.getPath()+"-wal").length()!=0)throw new IOException();
            sideFiles(target);
            Files.move(temp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally {remove(temp);}
    }

    // Offline rollback only. Opening v1..5 in this build would migrate it again.
    static void restore(Context context,boolean confirmed) throws IOException {
        File live=IptvStore.file(context),saved=backup(context);
        if(!confirmed || !saved.isFile() || expired(saved))throw new IOException();
        try {
            if(live.exists()) {
                try(SQLiteDatabase db=connect(live,SQLiteDatabase.OPEN_READWRITE)) {
                    if(db.getVersion()!=VERSION)throw new IOException();
                    checkpoint(db);
                }
            }
            copyClosed(context,saved,live,0);
        } catch(RuntimeException failure) {throw new IOException();}
    }

    // Stream existing logical values in their saved order. No URL, name or digest leaves memory.
    private static byte[] fingerprint(SQLiteDatabase db,int version) {
        MessageDigest digest;
        try {digest=MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException impossible) {throw new AssertionError(impossible);}
        hash(db,digest,"id,name,url,category,tvg,alias,country,search,failed"+
                (version>=2?",station":"")+(version>=3?",logo":"")+" FROM channels");
        hash(db,digest,"id FROM stars");
        hash(db,digest,"k,v FROM info WHERE k IN ('playlist','guide','org','daily','record_history','guide_shift')");
        hash(db,digest,"tvg,name,start,stop FROM shows");
        if(version>=2)hash(db,digest,"station,country,url FROM mirrors");
        if(version>=3)hash(db,digest,"id,name,url,target,kind FROM org_channels");
        if(version>=4)hash(db,digest,"digest,family,watched,hint FROM watch_history");
        if(version>=5) {
            hash(db,digest,"id,tvg FROM guide_manual");
            hash(db,digest,"id,tvg FROM guide_map");
            hash(db,digest,"channel,hint,title,start,stop,lead,offset_ms,shown,review FROM reminders");
        }
        return digest.digest();
    }

    private static void hash(SQLiteDatabase db,MessageDigest digest,String projection) {
        try(Cursor c=db.rawQuery("SELECT "+projection+" ORDER BY rowid",null)) {
            integer(digest,c.getCount());
            while(c.moveToNext()) {
                for(int i=0;i<c.getColumnCount();i++) {
                    if(c.isNull(i)) {integer(digest,-1);continue;}
                    byte[] data=c.getString(i).getBytes(StandardCharsets.UTF_8);
                    integer(digest,data.length);
                    digest.update(data);
                }
            }
        }
    }

    private static void integer(MessageDigest digest,int value) {
        for(int i=24;i>=0;i-=8)digest.update((byte)(value>>>i));
    }
}
