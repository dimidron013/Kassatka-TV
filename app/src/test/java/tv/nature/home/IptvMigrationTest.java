package tv.nature.home;

import android.app.Application;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class)
public class IptvMigrationTest {
    private Application app;
    private File live,backup;
    private long start;

    @Before public void setup() throws Exception {
        app=RuntimeEnvironment.getApplication();
        IptvStore.clear(app);
        live=IptvStore.file(app);
        backup=IptvMigration.backup(app);
        start=System.currentTimeMillis()+TimeUnit.HOURS.toMillis(1);
    }

    private SQLiteDatabase raw(File file) {
        return SQLiteDatabase.openDatabase(file.getPath(),null,
                SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS);
    }

    // Build the historical layouts independently of the current provider/folder tables.
    private void fixture(int version,boolean org) throws IOException {
        IptvStore.clear(app);
        IptvFallback.setEnabled(app,false);
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(live,null)) {
            db.execSQL("CREATE TABLE info(k TEXT PRIMARY KEY, v TEXT NOT NULL)");
            db.execSQL("CREATE TABLE channels(id TEXT UNIQUE NOT NULL,name TEXT,url TEXT,category TEXT,"+
                    "tvg TEXT,alias TEXT,country TEXT,search TEXT,failed INTEGER DEFAULT 0)");
            db.execSQL("CREATE TABLE stars(id TEXT UNIQUE NOT NULL)");
            db.execSQL("CREATE TABLE guide_names(name TEXT PRIMARY KEY,tvg TEXT)");
            db.execSQL("CREATE TABLE shows(tvg TEXT,name TEXT,start INTEGER,stop INTEGER)");
            db.execSQL("CREATE INDEX schedule ON shows(tvg,start)");
            db.execSQL("INSERT INTO guide_names VALUES('Station','a')");
            db.execSQL("INSERT INTO shows VALUES('a','Today',?,?)",new Object[]{start,start+600_000L});
            db.execSQL("INSERT INTO channels VALUES('id:a','Station','https://fixture.example/a','TV','a','','RU'," +
                    "'station'||char(10)||'tv',0)");
            db.execSQL("INSERT INTO channels VALUES('hls:manual','Direct','https://fixture.example/live.m3u8',"+
                    "'HLS','','','','direct'||char(10)||'hls',0)");
            db.execSQL("INSERT INTO stars VALUES('hls:manual')");
            db.execSQL("INSERT INTO stars VALUES('id:a')");
            IptvCatalog.put(db,"playlist","https://fixture.example/list.m3u");
            IptvCatalog.put(db,"guide","https://fixture.example/guide.xml");
            IptvCatalog.put(db,"daily","0");
            if(version>=2) {
                IptvCatalog.addSources(db);
                db.execSQL("INSERT INTO mirrors VALUES('station','RU','https://fixture.example/alt')");
            }
            if(version>=3) {
                IptvSources.create(db);
                if(org) {
                    IptvCatalog.put(db,"org","fixture");
                    db.execSQL("INSERT INTO org_channels VALUES('org:extra','Station',"+
                            "'https://fixture.example/extra','TV','a','','RU','','id:a',2)");
                }
            }
            if(version>=4) {
                IptvHistory.create(db);
                db.execSQL("INSERT INTO watch_history VALUES(?,'primary',123,1)",
                        new Object[]{IptvRatings.id("watch\nid:a")});
            }
            if(version>=5) {
                db.execSQL("ALTER TABLE shows ADD COLUMN search TEXT");
                db.execSQL("UPDATE shows SET search='today'");
                IptvGuide.create(db);
                db.execSQL("INSERT INTO guide_options VALUES('a','Station','station')");
                db.execSQL("INSERT INTO guide_map VALUES('id:a','a')");
                db.execSQL("INSERT INTO guide_manual VALUES('id:a','a')");
                IptvReminderStore.create(db);
                db.execSQL("INSERT INTO reminders(channel,hint,title,start,stop,lead,offset_ms) "+
                        "VALUES(?,1,?,?,?,0,0)",new Object[]{IptvRatings.id("reminder\nid:a"),
                                IptvRatings.id("today"),start,start+600_000L});
            }
            db.setVersion(version);
        }
    }

    private void expectOld(File file,int version) {
        try(SQLiteDatabase db=raw(file)) {
            assertEquals(version,db.getVersion());
            assertEquals("0",IptvCatalog.get(db,"daily"));
            assertEquals(2,DatabaseUtils.queryNumEntries(db,"stars"));
            assertEquals("hls:manual",DatabaseUtils.stringForQuery(db,
                    "SELECT id FROM stars ORDER BY rowid LIMIT 1",null));
            assertEquals("ok",DatabaseUtils.stringForQuery(db,"PRAGMA quick_check",null));
        }
    }

    @Test public void migrationsPreserveIdentityDataAndOrderThenSupportExplicitOfflineRollback() throws Exception {
        for(int version=1;version<=5;version++) {
            fixture(version,version>=3);
            IptvStore.Snapshot result=IptvStore.readChecked(app);
            assertEquals(2,result.count);
            assertEquals(2,result.favorites.size());
            assertEquals("hls:manual",result.favorites.get(0).id);
            assertEquals("id:a",result.favorites.get(1).id);
            assertEquals("Today",result.favorites.get(1).current(start+1).title);
            assertFalse(result.autoRefresh);
            assertFalse(IptvFallback.enabled(app));
            if(version>=2)assertTrue(result.favorites.get(1).alternatives.contains("https://fixture.example/alt"));
            if(version>=3)assertEquals(1,result.sources.channels);
            if(version>=4)assertEquals("id:a",IptvHistory.recent(app).get(0).id);
            if(version>=5) {
                assertEquals("a",IptvGuide.mapped(app,"id:a").id);
                assertEquals("Today",IptvReminderStore.list(app,start-1).get(0).program);
            }
            expectOld(backup,version);
            byte[] baseline=Files.readAllBytes(backup.toPath());
            IptvStore.autoRefresh(app,true);
            IptvStore.toggle(app,"id:a");
            assertEquals(1,IptvStore.page(app,"","","",false,true,0,10).total);
            assertArrayEquals(baseline,Files.readAllBytes(backup.toPath()));
            assertThrows(IOException.class,()->IptvStore.restoreForRollback(app,false));
            try(SQLiteDatabase db=raw(live)){assertEquals(6,db.getVersion());}
            IptvStore.restoreForRollback(app,true);
            expectOld(live,version);
        }
    }

    @Test public void interruptedOrLossyUpgradeRollsBackBeforeChangingVersion() throws Exception {
        fixture(4,false);
        synchronized(IptvStore.class) {
            assertThrows(IOException.class,()->IptvMigration.open(app,db->fail(),db->{
                db.execSQL("DELETE FROM stars");
                throw new IOException();
            }));
            expectOld(live,4);
            expectOld(backup,4);
            assertThrows(IOException.class,()->IptvMigration.open(app,db->fail(),db->{
                IptvProviders.create(db);
                db.execSQL("UPDATE channels SET id='wrong' WHERE id='id:a'");
            }));
            expectOld(live,4);
        }
        assertEquals(2,IptvStore.readChecked(app).favorites.size());
        assertEquals(0,IptvStore.readChecked(app).sources.channels);
    }

    @Test public void expiryCleanupAndNoBackupForCleanInstall() throws Exception {
        assertFalse(IptvMigration.fits(4_000_000L,1_000_000L));
        assertTrue(IptvMigration.fits(4_000_000L,32_000_000L));
        synchronized(IptvStore.class) {
            try(SQLiteDatabase db=IptvStore.open(app)) {assertEquals(6,db.getVersion());}
            assertFalse(backup.exists());
            fixture(5,false);
            try(SQLiteDatabase db=IptvStore.open(app)) {assertEquals(6,db.getVersion());}
            assertTrue(backup.setLastModified(System.currentTimeMillis()-IptvMigration.RETENTION-100_000L));
            assertThrows(IOException.class,()->IptvStore.restoreForRollback(app,true));
            try(SQLiteDatabase db=IptvStore.open(app)) {assertEquals(6,db.getVersion());}
            assertFalse(backup.exists());
        }
    }

    @Test public void unrecognizedFileAndUnreadableBackupNeverReplaceWorkingData() throws Exception {
        fixture(5,false);
        assertEquals(2,IptvStore.readChecked(app).count);
        Files.write(backup.toPath(),new byte[]{12,34,56});
        assertThrows(IOException.class,()->IptvStore.restoreForRollback(app,true));
        try(SQLiteDatabase db=raw(live)){assertEquals(6,db.getVersion());}
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(live,null)){db.setVersion(98);}
        assertThrows(IOException.class,()->IptvStore.page(app,"","","",false,false,0,10));
        try(SQLiteDatabase db=raw(live)){assertEquals(98,db.getVersion());}
        IptvStore.clear(app);
        assertFalse(backup.exists());
        assertFalse(live.exists());
        byte[] damaged=new byte[2048];
        damaged[0]=42;
        Files.write(live.toPath(),damaged);
        assertThrows(IOException.class,()->IptvStore.readChecked(app));
        assertArrayEquals(damaged,Files.readAllBytes(live.toPath()));
        IptvStore.clear(app);
        assertFalse(live.exists());
    }
}
