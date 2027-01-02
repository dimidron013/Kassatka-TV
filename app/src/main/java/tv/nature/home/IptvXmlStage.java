package tv.nature.home;

import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteFullException;
import android.database.sqlite.SQLiteStatement;
import android.os.StatFs;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;

import tv.nature.home.IptvGuide.Code;
import tv.nature.home.IptvGuide.Problem;

import static tv.nature.home.IptvCatalog.get;

/** The live database is opened only for the final atomic swap. No WAL or active
 * transaction is shared between the SAX reader and the UI. */
final class IptvXmlStage implements AutoCloseable {
    private static final long MAX_BYTES=160L<<20, RESERVE=2L<<20;
    private static final Set<File> ACTIVE=new HashSet<>();
    private final File path;
    private final BooleanSupplier cancelled;
    private final long from,to;

    private IptvXmlStage(File path,BooleanSupplier cancelled,int minutes,int days) {
        this.path=path;
        this.cancelled=cancelled;
        ZoneId zone=ZoneId.systemDefault();
        LocalDate today=LocalDate.now(zone);
        from=today.minusDays(days).atStartOfDay(zone).toInstant().toEpochMilli()-minutes*60000L;
        to=today.plusDays(8).atStartOfDay(zone).toInstant().toEpochMilli()-minutes*60000L;
    }

    private static File dir(Context app) {return new File(app.getNoBackupFilesDir(),"xmltv-stage");}

    static synchronized void cleanup(Context app) {
        File[] files=dir(app).listFiles((folder,name)->name.startsWith("epg-") && name.endsWith(".db"));
        if(files!=null) for(File file:files) if(!ACTIVE.contains(file)) SQLiteDatabase.deleteDatabase(file);
    }

    private static synchronized File reserve(Context app) throws IOException {
        File folder=dir(app);
        if(!folder.isDirectory() && !folder.mkdirs()) throw new Problem(Code.SPACE);
        File file=File.createTempFile("epg-",".db",folder);
        ACTIVE.add(file);
        return file;
    }

    @Override public void close() {
        synchronized(IptvXmlStage.class) {
            ACTIVE.remove(path);
            SQLiteDatabase.deleteDatabase(path);
        }
    }

    private void check(long required) throws Problem {
        if(cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new Problem(Code.CANCELLED);
        StatFs volume=new StatFs(path.getParent());
        if(volume.getTotalBytes()>0 && volume.getAvailableBytes()<RESERVE+required) throw new Problem(Code.SPACE);
    }

    static IptvXmlStage prepare(Context app,InputStream input,BooleanSupplier cancelled,int minutes) throws IOException {
        return prepare(app,input,cancelled,minutes,MAX_BYTES);
    }

    static IptvXmlStage prepare(Context app,InputStream input,BooleanSupplier cancelled,int minutes,long budget) throws IOException {
        IptvXmlStage stage;
        int days=1;
        synchronized(IptvStore.class) {
            try(SQLiteDatabase db=IptvStore.open(app)) {
                if(DatabaseUtils.longForQuery(db,"SELECT EXISTS(SELECT 1 FROM channels WHERE catchup<>'' AND enabled=1)",null)!=0)
                    days=7;
            }
        }
        try {stage=new IptvXmlStage(reserve(app),cancelled,minutes,days);}
        catch(IOException failure) {throw new Problem(Code.SPACE);}
        boolean complete=false;
        try {
            stage.write(input,Math.min(MAX_BYTES,budget));
            complete=true;
            return stage;
        } catch(Problem known) {
            if(cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new Problem(Code.CANCELLED);
            throw known;
        } catch(SQLiteFullException full) {throw new Problem(Code.SPACE);}
        catch(RuntimeException failed) {throw new Problem(Code.INVALID);}
        finally {if(!complete) stage.close();}
    }

    private int programmes;
    private void write(InputStream input,long budget) throws IOException {
        check(0);
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(path.getPath(),null,
                SQLiteDatabase.CREATE_IF_NECESSARY|SQLiteDatabase.NO_LOCALIZED_COLLATORS)) {
            db.setMaximumSize(budget);
            db.execSQL("CREATE TABLE names(tvg TEXT,name TEXT,norm TEXT)");
            db.execSQL("CREATE TABLE entries(tvg TEXT,name TEXT,start INTEGER,stop INTEGER,search TEXT,"+
                    "PRIMARY KEY(tvg,start,stop,name)) WITHOUT ROWID");
            try(Batch batch=new Batch(db)) {
                IptvParser.guide(input,batch);
                batch.commit();
            }
            GuideProgress.report(cancelled,GuideProgress.MATCH,programmes);
            if(DatabaseUtils.queryNumEntries(db,"entries")==0) throw new Problem(Code.EMPTY);
            db.execSQL("CREATE INDEX names_by_id ON names(tvg)");
            db.execSQL("CREATE TABLE options(tvg TEXT PRIMARY KEY,name TEXT,norm TEXT)");
            db.beginTransaction();
            try {
            try(Cursor c=db.rawQuery("SELECT t.tvg,COALESCE((SELECT name FROM names WHERE tvg=t.tvg LIMIT 1),t.tvg) "+
                    "FROM (SELECT DISTINCT tvg FROM entries) t",null);
                SQLiteStatement insert=db.compileStatement("INSERT INTO options VALUES(?,?,?)")) {
                while(c.moveToNext()) {
                    String id=c.getString(0),name=c.getString(1);
                    insert.bindString(1,id);
                    insert.bindString(2,name);
                    insert.bindString(3,IptvGuide.norm(name+" "+id));
                    insert.executeInsert();
                }
            }
            db.execSQL("DELETE FROM names WHERE tvg NOT IN (SELECT tvg FROM options)");
            try(Cursor c=db.rawQuery("SELECT tvg FROM options",null);
                    SQLiteStatement alias=db.compileStatement("INSERT INTO names VALUES(?,?,?)")) {
                while(c.moveToNext()) {
                    String id=c.getString(0);
                    alias.bindString(1,id);
                    alias.bindString(2,id);
                    alias.bindString(3,IptvGuide.norm(id));
                    alias.executeInsert();
                }
            }
                db.setTransactionSuccessful();
            } finally {db.endTransaction();}
            check(path.length());
        }
    }

    private final class Batch implements IptvParser.GuideSink,AutoCloseable {
        private final SQLiteDatabase db;
        private final SQLiteStatement alias,program;
        private int pending;
        Batch(SQLiteDatabase db) {
            this.db=db;
            alias=db.compileStatement("INSERT INTO names VALUES(?,?,?)");
            program=db.compileStatement("INSERT OR IGNORE INTO entries VALUES(?,?,?,?,?)");
        }
        private void next() throws Problem {
            // Amortize flash syncs in the temporary DB without delaying cancellation.
            if(pending==4000)commit();
            if(pending%500==0)check(0);
            if(pending++==0)db.beginTransaction();
        }
        void commit() {
            if(db.inTransaction()) {
                db.setTransactionSuccessful();
                db.endTransaction();
                pending=0;
            }
        }
        @Override public void alias(String id,String name) throws Problem {
            next();
            alias.bindString(1,id);
            alias.bindString(2,name);
            alias.bindString(3,IptvGuide.norm(name));
            alias.executeInsert();
        }
        @Override public void show(String id,String title,long start,long stop) throws Problem {
            if(++programmes==1 || programmes%5000==0)
                GuideProgress.report(cancelled,GuideProgress.READ,programmes);
            if(stop<=from || start>=to) return;
            next();
            program.bindString(1,id);
            program.bindString(2,title);
            program.bindLong(3,start);
            program.bindLong(4,stop);
            program.bindString(5,title.toLowerCase(Locale.ROOT));
            program.executeInsert();
        }
        @Override public void close() {
            if(db.inTransaction()) db.endTransaction();
            alias.close();
            program.close();
        }
    }

    void attach(SQLiteDatabase db) throws Problem {
        check(path.length());
        db.execSQL("ATTACH DATABASE ? AS epg",new String[]{path.getAbsolutePath()});
    }

    // Only the main DB is modified. Rejected results roll back aliases, schedule,
    // manual mappings and validators together, including after process death.
    void publish(SQLiteDatabase db,String address,boolean acceptPartial) throws Problem {
        publish(db,address,acceptPartial,"");
    }

    void publish(SQLiteDatabase db,String address,boolean acceptPartial,String owner) throws Problem {
        check(path.length());
        String scope=IptvGuide.scope("tvg",owner);
        String source=owner.isEmpty()?"owner NOT GLOB 'p:*'":"owner="+DatabaseUtils.sqlEscapeString(owner);
        boolean inUse=DatabaseUtils.queryNumEntries(db,"channels",source+" AND enabled=1",null)>0;
        String prefix=IptvGuide.prefix(owner);
        boolean same=!prefix.isEmpty() || address.equals(get(db,"guide"));
        boolean compare=IptvGuide.exists(db,owner) && inUse;
        IptvGuide.Coverage before=compare && owner.isEmpty() && !acceptPartial?new IptvGuide.Coverage(db):null;
        long lo=0,hi=0;
        if(compare) {
            try(Cursor c=db.rawQuery("SELECT MAX((SELECT MIN(start) FROM shows WHERE "+scope+"),MIN(start)),"+
                    "MIN((SELECT MAX(stop) FROM shows WHERE "+scope+"),MAX(stop)) FROM epg.entries",null)) {
                c.moveToFirst();
                lo=c.getLong(0); hi=c.getLong(1);
            }
            db.execSQL("CREATE TEMP TABLE previous_coverage AS SELECT m.id AS id,COUNT(*) AS n "+
                    "FROM guide_map m JOIN shows s USING(tvg) WHERE "+scope+" AND s.start<? AND s.stop>? GROUP BY m.id",
                    new Object[]{hi,lo});
        }
        if(!same) {
            db.execSQL("DELETE FROM guide_manual WHERE "+scope);
            db.delete("info","k='guide_shift'",null);
        }
        db.execSQL("DELETE FROM shows WHERE "+scope);
        if(owner.isEmpty())db.execSQL("DELETE FROM guide_names");
        db.execSQL("DELETE FROM guide_alias WHERE "+IptvGuide.scope("norm",owner));
        db.execSQL("DELETE FROM guide_options WHERE "+scope);
        db.execSQL("INSERT INTO shows(tvg,name,start,stop,search) SELECT ?||tvg,name,start,stop,search FROM epg.entries",
                new String[]{prefix});
        db.execSQL("INSERT INTO guide_options SELECT ?||tvg,name,norm FROM epg.options",new String[]{prefix});
        db.execSQL("INSERT INTO guide_alias SELECT ?||norm,CASE WHEN MIN(tvg)=MAX(tvg) THEN ?||MIN(tvg) END "+
                "FROM epg.names GROUP BY norm",new String[]{prefix,prefix});
        IptvGuide.relink(db);
        if(inUse && DatabaseUtils.queryNumEntries(db,"guide_map",scope,null)==0)
            throw new Problem(Code.UNMATCHED);
        if(compare && hi>lo) {
            long previous=DatabaseUtils.queryNumEntries(db,"previous_coverage");
            if(previous>0) {
                String coverage="SELECT m.id AS id,COUNT(*) AS n FROM guide_map m JOIN shows s USING(tvg) "+
                        "JOIN previous_coverage p ON p.id=m.id WHERE s.start<? AND s.stop>? GROUP BY m.id";
                try(Cursor c=db.rawQuery("SELECT COUNT(*),SUM(n),(SELECT SUM(n) FROM previous_coverage) "+
                        "FROM ("+coverage+")",new String[]{Long.toString(hi),Long.toString(lo)})) {
                    c.moveToFirst();
                    if(c.getLong(0)==0) throw new Problem(Code.UNMATCHED);
                    if(!acceptPartial && (c.getLong(0)*2<=previous || c.getLong(1)*2<=c.getLong(2)))
                        throw new Problem(Code.PARTIAL).comparison(before,before==null?null:new IptvGuide.Coverage(db));
                }
            }
        }
        GuideProgress.report(cancelled,GuideProgress.SAVE,programmes);
        check(0);
        if(compare) db.execSQL("DROP TABLE previous_coverage");
        if(owner.isEmpty()) {
            IptvCatalog.saveGuide(db,address);
            IptvGuideLinks.accept(db,address);
        }
        IptvReminderStore.reconcile(db,System.currentTimeMillis());
        check(0);
    }
}
