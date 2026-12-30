package tv.nature.home;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.util.Collections;

import tv.nature.home.IptvStore.Channel;
import tv.nature.home.IptvStore.Snapshot;

import static org.junit.Assert.*;
import static tv.nature.home.IptvParserTest.text;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class)
public class IptvSourcesTest {
    @org.junit.Rule public final IptvKeyRule subscriptionKeys=new IptvKeyRule();

    private static final String LOGO="https://i.imgur.com/station.png";
    private static final String PRIMARY="#EXTM3U\n"+
            "#EXTINF:-1 tvg-id=\"A.ru@HD\",A\nhttps://a.example/hd.m3u8\n"+
            "#EXTINF:-1 tvg-id=\"B.ru@SD\",B\nhttps://b.example/sd.m3u8\n";
    private static final String EXTRA="#EXTM3U\n"+
            "#EXTINF:-1 tvg-id=\"a\" tvg-logo=\""+LOGO+"\",A2\nhttps://a.example/hd.m3u8\n"+
            "#EXTINF:-1 tvg-id=\"B.ru@SD\",B 720p\nhttps://backup.example/b.m3u8\n"+
            "#EXTINF:-1 tvg-id=\"A.ru@SD\",A\nhttps://a.example/sd.m3u8\n";
    private Application app;

    @Before public void setup() throws Exception {
        app=RuntimeEnvironment.getApplication();
        IptvStore.clear(app);
        IptvStore.importDropTv(app,false,url->text(PRIMARY),()->false);
        IptvStore.toggle(app,"id:B.ru@SD");
        IptvStore.toggle(app,"id:A.ru@HD");
    }

    private Snapshot org(String m3u) throws Exception {
        return IptvStore.supplement(app,m3u!=null,url->{
            assertEquals(IptvSources.ORG,url);
            assertNotNull(m3u);
            return text(m3u);
        },()->false);
    }

    @Test public void upgradeFrom415PreservesOrderAndJoinsFullFeedOnly() throws Exception {
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(new File(app.getNoBackupFilesDir(),"iptv-v2.db"),null)) {
            db.execSQL("DROP TABLE org_channels");
            db.execSQL("DROP INDEX mirror_address");
            db.execSQL("CREATE TABLE old AS SELECT id,name,url,category,tvg,alias,country,search,failed,station FROM channels");
            db.execSQL("DROP TABLE channels");
            db.execSQL("ALTER TABLE old RENAME TO channels");
            db.setVersion(2);
        }
        Snapshot data=org(EXTRA);
        assertEquals(3,data.count);
        assertEquals(3,data.sources.channels);
        assertEquals(1,data.sources.added);
        assertEquals(1,data.sources.backups);
        assertTrue(data.ratingsSupported);
        assertEquals("B",data.favorites.get(0).name);
        assertEquals(Collections.singletonList("https://backup.example/b.m3u8"),data.favorites.get(0).alternatives);
        assertEquals(LOGO,data.favorites.get(1).logo);
        assertTrue(data.favorites.get(1).alternatives.isEmpty());
        String id="org:id:A.ru@SD";
        assertTrue(IptvStore.preview(app,id).alternatives.isEmpty());
        assertEquals(3,IptvStore.toggle(app,id).favorites.size());
        Snapshot disabled=org(null);
        assertEquals(2,disabled.count);
        assertEquals(2,disabled.favorites.size());
        assertEquals("",disabled.favorites.get(1).logo);
        assertTrue(disabled.favorites.get(0).alternatives.isEmpty());
        assertEquals(id,org(EXTRA).favorites.get(2).id);
    }

    @Test public void filtersAndBackupsRemainScopedToProvider() throws Exception {
        String own="#EXTINF:-1 tvg-id=\"B.ru@SD\" tvg-logo=\""+LOGO+"\",B\nhttps://my.example/own\n";
        IptvStore.importFile(app,false,text(own));
        IptvStore.toggle(app,"id:B.ru@SD");
        IptvStore.addHls(app,"A","https://a.example/sd.m3u8");
        Snapshot data=org(EXTRA);
        assertFalse(data.ratingsSupported);
        assertEquals(5,data.count);
        assertEquals("",data.favorites.get(0).logo);
        assertTrue(data.favorites.get(0).alternatives.isEmpty());
        assertTrue(data.favorites.get(1).id.startsWith("hls:"));
        assertEquals(3,IptvStore.page(app,"","","",false,false,true,0,5).total);
        assertEquals(0,IptvStore.page(app,"","","",false,true,true,0,5).total);
        assertEquals(3,IptvStore.refresh(app,url->text(EXTRA)).sources.channels);
        assertFalse(org(null).canRefresh);
    }

    @Test public void brokenSupplementDoesNotAbortPrimaryOrResetStars() throws Exception {
        org(EXTRA);
        Snapshot updated=IptvStore.refresh(app,url->text(url.equals(IptvSources.ORG)?"#EXTM3U":
                PRIMARY+"#EXTINF:-1,C\nhttps://c.example/c\n"));
        assertEquals(4,updated.count);
        assertTrue(updated.sources.stale);
        assertEquals(2,updated.favorites.size());
        Snapshot fixed=IptvStore.refresh(app,url->text(url.equals(IptvSources.ORG)?EXTRA:PRIMARY));
        assertEquals(3,fixed.count);
        assertFalse(fixed.sources.stale);
        assertThrows(IOException.class,()->org("#EXTINF:-1,A\nhttp://127.0.0.1/stream\n"));
        assertThrows(IOException.class,()->IptvStore.supplement(app,false,url->null,()->true));
        assertEquals(3,IptvStore.read(app).count);
    }

    @Test public void staleDownloadCannotResurrectDisconnectedSource() throws Exception {
        org(EXTRA);
        assertThrows(IOException.class,()->IptvStore.refresh(app,url->{
            if(!url.equals(IptvSources.ORG)) return text(PRIMARY);
            IptvStore.supplement(app,false,ignored->null,()->false);
            return text(EXTRA);
        }));
        assertEquals(0,IptvStore.read(app).sources.channels);
    }

    @Test public void alternativesInsideSecondListDoNotLeakToSimilarlyNamedStreams() throws Exception {
        String extra="#EXTINF:-1 tvg-id=C.ru@SD,A\nhttps://c.example/1\n"+
                "#EXTINF:-1 tvg-id=C.ru@SD,A\nhttps://c.example/2\n"+
                "#EXTINF:-1 tvg-id=C.ru@SD,A\nhttps://c.example/2\n"+
                "#EXTINF:-1 tvg-id=C.ru@SD,A channel\nhttps://c.example/3\n";
        Snapshot result=org(extra);
        assertEquals(3,result.count);
        assertTrue(result.favorites.get(1).alternatives.isEmpty());
        Channel c=IptvStore.page(app,"","","",false,false,true,0,5).items.get(0);
        assertEquals(2,IptvStore.preview(app,c.id).alternatives.size());
        assertEquals(2,result.sources.backups);
    }

    @Test public void providerSwitchAndUnambiguousBackupOnly() throws Exception {
        IptvStore.importUrl(app,false,IptvRatings.DROP_TV,ignored->text(PRIMARY+
                "#EXTINF:-1 tvg-id=\"B.ru@SD\",B2\nhttps://b.example/2\n"));
        assertEquals(0,org(EXTRA).sources.backups);
        Snapshot replaced=IptvStore.importUrl(app,false,IptvSources.ORG,url->text(EXTRA));
        assertTrue(replaced.sources.primary);
        assertEquals(3,replaced.count);
        assertThrows(IOException.class,()->org(EXTRA));
    }
}
