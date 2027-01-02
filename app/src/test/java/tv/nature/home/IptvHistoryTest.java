package tv.nature.home;

import android.app.Application;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import tv.nature.home.IptvStore.Channel;

import static org.junit.Assert.*;
import static tv.nature.home.IptvParserTest.text;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class)
public class IptvHistoryTest {
    @org.junit.Rule public final IptvKeyRule subscriptionKeys=new IptvKeyRule();

    private static final String PROVIDER="https://example.test/primary.m3u";
    private static final String EXTRA="#EXTINF:-1 tvg-id=E.ru@LIVE,Added\nhttps://extra.example/tv\n";
    private Application app;
    private List<Channel> channels;
    private IptvHistory session;
    private File file;

    @Before public void setup() throws Exception {
        app=RuntimeEnvironment.getApplication();
        IptvStore.clear(app);
        file=new File(app.getNoBackupFilesDir(),"iptv-v2.db");
        IptvStore.importUrl(app,false,PROVIDER,ignored->text(playlist(0,30)));
        channels=IptvStore.page(app,"","","",false,false,0,100).items;
        session=new IptvHistory(Runnable::run);
    }

    private static String playlist(int first,int end) {
        StringBuilder builder=new StringBuilder("#EXTM3U\n");
        for(int i=first;i<end;i++)
            builder.append("#EXTINF:-1 tvg-id=\"").append(i).append("\",Private ").append(i)
                    .append("\nhttps://live.example/").append(i).append(".m3u8?key=private\n");
        return builder.toString();
    }

    private void update(Channel c,boolean full,boolean playing,long time) {
        session.update(app,c,IptvStore.revision(),full,playing,time);
    }

    private void watch(Channel c) {
        update(c,true,true,0);
        update(c,true,true,10_000);
    }

    @Test public void onlyConfirmedFullScreenChangesPairAndPreviousCanToggle() throws Exception {
        Channel a=channels.get(0),b=channels.get(1);
        update(a,false,true,0);
        assertNull(session.current());
        update(a,true,true,100);
        assertNull(session.previous());
        update(b,true,true,200);
        update(channels.get(2),false,true,300);
        update(channels.get(3),false,false,400);
        assertSame(a,session.previous());
        assertSame(b,session.current());
        update(session.previous(),true,true,500);
        update(session.previous(),true,true,600);
        assertSame(b,session.current());
        assertSame(a,session.previous());
        update(IptvStore.preview(app,b.id),true,true,700);
        assertSame(a,session.previous());
        assertTrue(IptvHistory.recent(app).isEmpty());
        long old=IptvStore.revision();
        IptvStore.importUrl(app,false,"https://other.example/m3u",ignored->text(playlist(0,5)));
        session.update(app,a,old,true,true,800);
        assertNull(session.previous());
        assertNull(session.current());
        assertTrue(IptvHistory.nearby(app,a.id,old).isEmpty());
    }

    @Test public void pausedBufferingPreviewAndMirrorDoNotCount() throws Exception {
        Channel a=channels.get(0);
        long version=IptvStore.revision();
        update(a,false,true,100);
        update(a,true,true,30_000);
        update(a,true,false,35_000);
        update(a,false,false,70_000);
        update(IptvStore.preview(app,a.id),true,true,100_000);
        update(a,true,true,104_999);
        assertTrue(IptvHistory.recent(app).isEmpty());
        update(a,false,false,105_000);
        assertEquals(1,IptvHistory.recent(app).size());
        assertEquals(version,IptvStore.revision());
        assertTrue(IptvStore.read(app).favorites.isEmpty());
        IptvHistory.remove(app,a.id);
        watch(a);
        assertTrue(IptvHistory.recent(app).isEmpty());
    }

    @Test public void persistentTwelveMovingToFrontAndOptOut() throws Exception {
        for(int i=0;i<13;i++) watch(channels.get(i));
        session=new IptvHistory(Runnable::run);
        List<Channel> items=IptvHistory.recent(app);
        assertEquals(12,items.size());
        assertEquals(items.get(0).id,IptvHistory.last(app).id);
        for(int i=0;i<12;i++) assertEquals(channels.get(12-i).id,items.get(i).id);
        watch(channels.get(1));
        assertEquals(channels.get(1).id,IptvHistory.recent(app).get(0).id);
        assertEquals(12,IptvHistory.recent(app).size());
        assertTrue(IptvHistory.enabled(app));
        assertEquals(channels.get(1).id,IptvHistory.last(app).id);
        IptvHistory.setEnabled(app,false);
        assertNull(IptvHistory.last(app));
        IptvHistory.clear(app);
        assertFalse(IptvHistory.enabled(app));
        watch(channels.get(3));
        assertTrue(IptvHistory.recent(app).isEmpty());
        IptvHistory.setEnabled(app,true);
        watch(channels.get(3));
        assertEquals(1,IptvHistory.recent(app).size());
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(file,null);
            Cursor c=db.rawQuery("SELECT * FROM watch_history",null)) {
            assertTrue(c.moveToFirst());
            assertEquals(4,c.getColumnCount());
            assertTrue(c.getString(c.getColumnIndexOrThrow("digest")).matches("[a-f0-9]{64}"));
            for(int col=0;col<c.getColumnCount();col++) {
                assertFalse(c.getString(col).contains("private"));
                assertFalse(c.getString(col).contains("https:"));
            }
        }
        IptvStore.clear(app);
        assertFalse(file.exists());
    }

    @Test public void catalogRefreshRebindsDigestButReplacementAndDeletionForgetChannels() throws Exception {
        watch(channels.get(0));
        watch(channels.get(3));
        IptvStore.refresh(app,ignored->text(playlist(2,7).replace("key=private","key=rotated")));
        List<Channel> items=IptvHistory.recent(app);
        assertEquals(1,items.size());
        assertEquals(channels.get(3).id,items.get(0).id);
        assertTrue(items.get(0).url.endsWith("rotated"));
        IptvStore.importUrl(app,false,"https://different.example/list",ignored->text(playlist(2,7)));
        assertTrue(IptvHistory.recent(app).isEmpty());
        Channel personal=IptvStore.addHls(app,"Test","https://personal.example/watch").favorites.get(0);
        watch(personal);
        assertEquals(1,IptvHistory.nearby(app,personal.id,IptvStore.revision()).size());
        IptvStore.removeHls(app,personal.id);
        assertTrue(IptvHistory.recent(app).isEmpty());
    }

    @Test public void supplementaryHistoryIsHiddenWhileDisconnected() throws Exception {
        IptvStore.supplement(app,true,ignored->text(EXTRA),()->false);
        Channel c=IptvStore.preview(app,"org:id:E.ru@LIVE");
        watch(channels.get(4));
        watch(c);
        assertEquals(1,IptvHistory.nearby(app,c.id,IptvStore.revision()).size());
        IptvStore.supplement(app,false,ignored->null,()->false);
        assertEquals(1,IptvHistory.recent(app).size());
        assertTrue(IptvHistory.nearby(app,c.id,IptvStore.revision()).isEmpty());
        IptvStore.refresh(app,ignored->text(playlist(0,30)));
        IptvStore.supplement(app,true,ignored->text(EXTRA),()->false);
        assertEquals(c.id,IptvHistory.recent(app).get(0).id);
        assertEquals(2,IptvHistory.recent(app).size());
        List<Channel> near=IptvHistory.nearby(app,channels.get(10).id,IptvStore.revision());
        assertEquals(17,near.size());
        assertEquals(channels.get(10).id,near.get(8).id);
        assertEquals(channels.get(18).id,near.get(16).id);
    }

    @Test public void pendingRecordDoesNotSurviveClearOrReload() throws Exception {
        List<Runnable> tasks=new ArrayList<>();
        session=new IptvHistory(tasks::add);
        watch(channels.get(0));
        assertEquals(1,tasks.size());
        IptvHistory.clear(app);
        tasks.remove(0).run();
        assertTrue(IptvHistory.recent(app).isEmpty());
        watch(channels.get(1));
        IptvStore.clear(app);
        tasks.remove(0).run();
        assertFalse(file.exists());
    }

    @Test public void upgradeExistingV3KeepsStarsAndRejectsFutureSchemas() throws Exception {
        IptvStore.toggle(app,channels.get(0).id);
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(file,null)) {
            db.execSQL("DROP TABLE watch_history");
            db.setVersion(3);
        }
        watch(channels.get(0));
        assertEquals(1,IptvHistory.recent(app).size());
        assertEquals(1,IptvStore.page(app,"","","",false,true,0,3).total);
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(file,null)) {
            db.setVersion(99);
        }
        assertThrows(IOException.class,()->IptvHistory.recent(app));
        watch(channels.get(2));
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(file,null)) {
            assertEquals(99,db.getVersion());
        }
    }
}
