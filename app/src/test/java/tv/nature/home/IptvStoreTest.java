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
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import tv.nature.home.IptvStore.Channel;
import tv.nature.home.IptvStore.Snapshot;
import static org.junit.Assert.*;
import static tv.nature.home.IptvParserTest.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
public class IptvStoreTest {
    @org.junit.Rule public final IptvKeyRule subscriptionKeys=new IptvKeyRule();

    private static final long NOW=System.currentTimeMillis()/60000*60000;
    private static String utc(int offset) {
        return java.time.format.DateTimeFormatter.ofPattern("uuuuMMddHHmmss",java.util.Locale.ROOT)
                .withZone(java.time.ZoneOffset.UTC).format(java.time.Instant.ofEpochMilli(NOW+offset*60000L));
    }
    private static final String GUIDE=IptvParserTest.GUIDE
            .replace("20261228063000 +0300",utc(18)).replace("202612280400 Z",utc(48))
            .replace("20261228063000 +03:00",utc(18)).replace("20261228030000",utc(-12))
            .replace("20261228040000 +0000",utc(48));
    @Test public void newCatalogStoresMirrorForCyrillicStation() throws Exception {
        try (SQLiteDatabase db=SQLiteDatabase.create(null)) {
            IptvCatalog.create(db);
            IptvCatalog.replace(db,false,"",text("#EXTM3U\n#EXTINF:-1,Мир\nhttps://tv.example/main\n"+
                    "#EXTINF:-1,Мир\nhttps://tv.example/reserve\n"));
            db.execSQL("INSERT INTO stars SELECT id FROM channels");
            assertEquals(Collections.singletonList("https://tv.example/reserve"),
                    IptvCatalog.snapshot(db).favorites.get(0).alternatives);
        }
    }

    private static final String SOURCE="https://tv.example/list.m3u8?token=test-secret";
    private static final String XML="https://tv.example/schedule.xml";
    static final String STARTER="#EXTM3U\n#EXTINF:-1 group-title=\"Общественные\",ОТР\nhttps://tv.example/one.m3u8\n"
            +"#EXTINF:-1 group-title=\"Culture\",Russia-K HD (1080p)\nhttps://tv.example/two.m3u8\n"
            +"#EXTINF:-1 group-title=\"Other\",Москва 24\nhttps://tv.example/three.m3u8\n";
    private Application app;
    private File file;
    @Before public void setup() throws Exception {
        app=RuntimeEnvironment.getApplication();
        IptvStore.clear(app);
        file=new File(app.getNoBackupFilesDir(),"iptv-v2.db");
    }

    @Test public void hlsDetectionPreservesCatalogUntilTheChannelIsNamed() throws Exception {
        IptvStore.importUrl(app,false,SOURCE,url->text(STARTER));
        String live="https://tv.example/live.m3u8?key=sample";
        assertNull(IptvStore.importUrl(app,false,live,url->{
            assertEquals(live,url);
            return text("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=400000\nsub.m3u8\n");
        }));
        assertThrows(IOException.class,()->IptvStore.importUrl(app,false,live,
                url->text("#EXTM3U\n#EXT-X-TARGETDURATION:5\n")));
        assertThrows(IOException.class,()->IptvStore.addHls(app," ",live));
        assertThrows(IOException.class,()->IptvStore.addHls(app,"Channel","http://tv.example/test"));
        assertEquals(3,IptvStore.readChecked(app).count);
        assertTrue(IptvStore.readChecked(app).favorites.isEmpty());
        Snapshot added=IptvStore.addHls(app,"  Мой канал  ",live);
        assertEquals(4,added.count);
        Channel own=added.favorites.get(0);
        assertTrue(own.id.startsWith("hls:"));
        assertEquals("Мой канал",own.name);
        assertEquals(live,own.url);
        assertEquals("HLS",own.group);
        assertTrue(IptvStore.toggle(app,own.id).favorites.isEmpty());
        Snapshot repeated=IptvStore.addHls(app,own.name,live);
        assertEquals(4,repeated.count);
        assertEquals(own.id,repeated.favorites.get(0).id);
        Channel provider=IptvStore.page(app,"ОТР","","",false,false,0,10).items.get(0);
        assertThrows(IOException.class,()->IptvStore.removeHls(app,provider.id));
        Snapshot removed=IptvStore.removeHls(app,own.id);
        assertEquals(3,removed.count);
        assertTrue(removed.favorites.isEmpty());
        assertNull(IptvStore.preview(app,own.id));
        assertNotNull(IptvStore.preview(app,provider.id));
    }

    @Test public void personalHlsStaysStarredAcrossRefreshAndProviderChangeWithoutSharingMirrors() throws Exception {
        String catalog="#EXTM3U\n#EXTINF:-1,Мир\nhttps://tv.example/main\n"+
                "#EXTINF:-1,Мир\nhttps://tv.example/reserve\n";
        IptvStore.importUrl(app,false,SOURCE,url->text(catalog));
        String provider=IptvStore.page(app,"","","",false,false,0,10).items.get(0).id;
        IptvStore.toggle(app,provider);
        String personal="https://private.example/live.m3u8";
        Snapshot saved=IptvStore.addHls(app,"Мир",personal);
        String own=saved.favorites.get(1).id;
        Snapshot refreshed=IptvStore.refresh(app,url->{
            assertEquals(SOURCE,url);
            return text(catalog.replace("reserve","backup"));
        });
        assertEquals(2,refreshed.count);
        assertEquals(own,refreshed.favorites.get(1).id);
        assertEquals(Collections.singletonList("https://tv.example/backup"),
                IptvStore.preview(app,provider).alternatives);
        assertTrue(IptvStore.preview(app,own).alternatives.isEmpty());
        assertFalse(new IptvFallback(refreshed.favorites.get(1),true).hasNext());
        Snapshot changed=IptvStore.importUrl(app,false,"https://other.example/list.m3u",
                url->text("#EXTM3U\n#EXTINF:-1,Another\n"+personal+"\n"));
        assertEquals(2,changed.count);
        assertEquals(1,changed.favorites.size());
        assertEquals(own,changed.favorites.get(0).id);
        assertEquals(personal,changed.favorites.get(0).url);
        assertEquals("Мир",changed.favorites.get(0).name);
    }

    @Test public void largeCatalogIsReadFromTheBeginningAfterHlsProbe() throws Exception {
        String list="#EXTM3U\n#EXTINF:-1,First\nhttps://tv.example/a\n"
                +"# Comment line\n".repeat(20000)+"#EXTINF:-1,Last\nhttps://tv.example/b\n";
        assertTrue(list.length()>IptvHealth.MAX_MANIFEST);
        Snapshot imported=IptvStore.importUrl(app,false,SOURCE,url->text(list));
        assertEquals(2,imported.count);
        assertTrue(imported.canRefresh);
    }

    @Test public void unreadableVersionIsNotAnEmptyPlaylist() throws Exception {
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(file,null)) { db.setVersion(99); }
        assertThrows(IOException.class,()->IptvStore.readChecked(app));
        assertFalse(IptvStore.claimDropTv(app,IptvStore.read(app)));
    }

    @Test public void staleFirstVisitCannotReplaceAnotherPlaylistOrStartADownload() throws Exception {
        IptvStore.importDemo(app);
        assertThrows(IOException.class,()->IptvStore.importDropTv(app,false,
                url->{throw new AssertionError("Unexpected download");},()->false));
        assertEquals(4,IptvStore.read(app).favorites.size());
    }

    private void freshVisit() {
        app.getSharedPreferences("iptv",0).edit().remove("drop_tv_visited").commit();
    }

    @Test public void homeSeedsOnceAndHonorsUnstarringRefreshReplacementAndRemoval() throws Exception {
        freshVisit();
        long now=System.currentTimeMillis();
        IptvStore.Download source=url->{assertEquals(IptvRatings.DROP_TV,url);return text(STARTER);};
        IptvStore.Download unexpected=url->{throw new AssertionError("Unexpected second request");};
        assertTrue(IptvStore.refreshHome(app,source,now));
        Snapshot seeded=IptvStore.readChecked(app);
        assertTrue(seeded.autoRefresh);
        assertEquals(2,seeded.favorites.size());
        assertEquals("Russia-K HD (1080p)",seeded.favorites.get(0).name);
        assertEquals("ОТР",seeded.favorites.get(1).name);
        assertFalse(IptvStore.firstVisit(app,true).second);
        for(Channel channel:seeded.favorites) IptvStore.toggle(app,channel.id);
        long afterImport=System.currentTimeMillis();
        long next=afterImport+java.util.concurrent.TimeUnit.DAYS.toMillis(1);
        assertFalse(IptvStore.refreshHome(app,unexpected,afterImport));
        assertTrue(IptvStore.refreshHome(app,source,next));
        assertTrue(IptvStore.readChecked(app).favorites.isEmpty());
        assertTrue(IptvStore.importDropTv(app,true,source,()->false).favorites.isEmpty());
        IptvStore.clear(app);
        assertFalse(IptvStore.refreshHome(app,unexpected,next));
        assertEquals(0,IptvStore.readChecked(app).count);
    }

    @Test public void starterSkipsRestrictedAndMissingRowsAndStopsAtTenInPriorityOrder() throws Exception {
        String[] channels={"ANTENNA (VPN)|ещё Сваты","ANTENNA (VPN)|ANTENNA Мелодрамы",
                "Кинозалы|Retrovision Movies","Other|Don 24 (1080p)","Undefined|S1 (1080p) [Not 24/7]",
                "Undefined|Samara-GIS (1080p) [Not 24/7]","🇷🇺 Streams-RU|TNT (576p)",
                "General|360° (1080p)","Music|VIVA Russia (1080p)","Общественные|ОТР",
                "General|Telekanal Krasnodar (1080p)","General|Moskva 24 (1080p)",
                "Undefined|Univer TV (1080p)","Sports|Astrahan.Ru Sport (720p)",
                "Classic;Culture|Patefona TV (720p)","🇷🇺 Streams-RU|КИНОТВ (576p)","Culture|Russia-K HD (1080p)"};
        StringBuilder list=new StringBuilder("#EXTM3U\n");
        for(int i=0;i<channels.length;i++) {
            list.append("#EXTINF:-1 group-title=\"").append(channels[i].replace("|","\","))
                    .append("\nhttps://tv.example/").append(i).append(".m3u8\n");
        }
        Snapshot seeded=IptvStore.importDropTv(app,false,url->text(list.toString()),()->false);
        assertEquals(10,seeded.favorites.size());
        for(int i=0;i<10;i++) assertEquals("https://tv.example/"+(16-i)+".m3u8",seeded.favorites.get(i).url);
        Snapshot merged=IptvStore.supplement(app,true,url->text(list.toString()),()->false);
        assertEquals(10,merged.favorites.size());
        for(int i=0;i<10;i++) assertEquals(seeded.favorites.get(i).id,merged.favorites.get(i).id);
    }

    @Test public void settingsClaimCancelledImportAndFailedFirstLoadBlockHomeRetries() throws Exception {
        freshVisit();
        IptvStore.Download unexpected=url->{throw new AssertionError("Unexpected automatic request");};
        assertTrue(IptvStore.firstVisit(app,true).second);
        assertFalse(IptvStore.refreshHome(app,unexpected,1));
        assertThrows(IOException.class,()->IptvStore.importDropTv(app,false,unexpected,()->true));
        assertFalse(IptvStore.refreshHome(app,unexpected,2));
        freshVisit();
        assertFalse(IptvStore.refreshHome(app,url->{throw new IOException();},3));
        assertFalse(IptvStore.refreshHome(app,unexpected,4));
        assertFalse(IptvStore.firstVisit(app,true).second);
        assertFalse(IptvStore.importDropTv(app,false,url->text(STARTER),()->false).favorites.isEmpty());
    }

    @Test public void homeDoesNotReplaceAnExistingLocalPlaylistWithoutStars() throws Exception {
        freshVisit();
        IptvStore.importFile(app,false,text(LIST));
        assertFalse(IptvStore.refreshHome(app,url->{throw new AssertionError("Unexpected download");},1));
        assertEquals(2,IptvStore.readChecked(app).count);
        assertTrue(IptvStore.readChecked(app).favorites.isEmpty());
    }

    @Test public void dropTvRefreshesOncePerDayAndRespectsAnExplicitOptOut() throws Exception {
        java.util.concurrent.atomic.AtomicInteger hits=new java.util.concurrent.atomic.AtomicInteger();
        IptvStore.Download source=url->{
            assertEquals(IptvRatings.DROP_TV,url);
            hits.incrementAndGet();
            return text(LIST);
        };
        Snapshot loaded=IptvStore.importDropTv(app,false,source,()->false);
        assertTrue(loaded.autoRefresh && loaded.ratingsSupported);
        long now=System.currentTimeMillis();
        assertFalse(IptvStore.refreshIfDue(app,source,now));
        long day=java.util.concurrent.TimeUnit.DAYS.toMillis(1);
        assertTrue(IptvStore.refreshIfDue(app,source,now+day));
        assertFalse(IptvStore.refreshIfDue(app,source,now+day+1));
        assertEquals(2,hits.get());
        IptvStore.autoRefresh(app,false);
        assertFalse(IptvStore.refreshIfDue(app,source,now+2*day));
        assertFalse(IptvStore.importUrl(app,false,IptvRatings.DROP_TV,source).autoRefresh);
        assertEquals(3,hits.get());
    }

    @Test public void migrate41WithoutLosingOrderOrGuide() throws Exception {
        IptvStore.clear(app);
        File legacy=new File(file.getParentFile(),"iptv-v1.bin");
        try(java.io.DataOutputStream out=new java.io.DataOutputStream(Files.newOutputStream(legacy.toPath()))) {
            out.writeInt(0x49505401);
            out.writeUTF(SOURCE);out.writeUTF("");
            out.writeInt(2);
            for(String key:new String[]{"a","b"}) {
                for(String s:new String[]{"id:"+key,key,"https://tv.example/"+key,"TV",key,""}) out.writeUTF(s);
            }
            out.writeInt(2);out.writeUTF("id:b");out.writeUTF("id:a");
            out.writeInt(0);out.writeInt(1);
            out.writeUTF("b");out.writeInt(1);
            out.writeUTF("Show");out.writeLong(NOW-5);out.writeLong(NOW+120000);
        }
        Snapshot state=IptvStore.read(app);
        assertEquals(2,state.count);
        assertTrue(state.canRefresh && state.hasGuide);
        assertFalse(state.autoRefresh);
        assertEquals("b",state.favorites.get(0).name);
        assertEquals("Show",state.favorites.get(0).current(NOW).title);
        assertEquals("a",state.favorites.get(1).name);
        IptvStore.clear(app);
        assertFalse(legacy.exists());
        assertEquals(0,IptvStore.read(app).count);
    }

    @Test public void pagesSearchCountryAndFailureFilterWorkOnLargePlaylist() throws Exception {
        StringBuilder input=new StringBuilder("#EXTM3U\n");
        for(int i=0;i<30000;i++) {
            input.append("#EXTINF:-1 tvg-country=RU group-title=\"Новости\",Канал ").append(i)
                    .append("\nhttps://tv.example/").append(i).append(".m3u8\n");
        }
        long started=System.nanoTime();
        assertEquals(30000,IptvStore.importFile(app,false,text(input.toString())).count);
        long imported=System.nanoTime();
        IptvStore.Page end=IptvStore.page(app,"","RU","Новости",false,false,30000,5000);
        assertEquals(30000,end.total);
        assertEquals(29900,end.offset);
        assertEquals(100,end.items.size());
        Channel last=end.items.get(99);
        assertEquals("Канал 29999",last.name);
        assertEquals("RU",IptvStore.facets(app,true,"").get(0));
        assertEquals(1,IptvStore.page(app,"кАнАл 29999","","",false,false,0,100).total);
        assertEquals(0,IptvStore.page(app,"","?","",false,false,0,100).total);
        IptvStore.toggle(app,last.id);
        IptvStore.playback(app,last,false,IptvStore.revision());
        assertEquals(0,IptvStore.page(app,"","","",true,true,0,100).total);
        assertTrue(IptvStore.page(app,"","","",false,true,0,100).items.get(0).unavailable);
        IptvStore.playback(app,last,true,IptvStore.revision());
        assertEquals(1,IptvStore.page(app,"","","",true,true,0,100).total);
        assertThrows(IOException.class,()->IptvStore.importFile(app,false,text(
                "#EXTINF:-1,Partial\nhttps://tv.example/good\n#EXTINF:-1,Incomplete")));
        assertEquals(30000,IptvStore.read(app).count);
        assertEquals(last.id,IptvStore.page(app,"","","",false,true,0,1).items.get(0).id);
        IptvStore.writeLocal(app,db->db.execSQL("INSERT INTO stars SELECT id FROM channels ORDER BY rowid LIMIT 1999"));
        long read=System.nanoTime();
        IptvStore.Snapshot selection;
        try(SQLiteDatabase db=IptvStore.open(app)){selection=IptvCatalog.snapshot(db);}
        long elapsed=System.nanoTime()-read;
        assertEquals(2000,selection.favorites.size());
        assertEquals(last.id,selection.favorites.get(0).id);
        assertEquals("Канал 1998",selection.favorites.get(1999).name);
        assertThrows(IOException.class,()->IptvStore.toggle(app,end.items.get(0).id));
        assertEquals(2000,IptvStore.readChecked(app).favorites.size());
        System.out.printf(java.util.Locale.ROOT,"C2 stations=30000 stars=2000 importMs=%d readMs=%d dbBytes=%d%n",
                (imported-started)/1000000,elapsed/1000000,IptvStore.file(app).length());
    }

    @Test public void switchingProviderMatchesStreamAddressesInsteadOfSharedNames() throws Exception {
        Snapshot demo=IptvStore.importDemo(app);
        Channel first=demo.favorites.get(0);
        Channel third=demo.favorites.get(2);
        String remote="#EXTM3U\n#EXTINF:-1,"+first.name+"\nhttps://tv.example/different.m3u8\n"+
                "#EXTINF:-1 tvg-id=other,Third HD\n"+third.url+"\n"+
                "#EXTINF:-1 tvg-id=one,First HD\n"+first.url+"\n";
        Snapshot state=IptvStore.importUrl(app,false,SOURCE,url->text(remote));
        assertEquals(2,state.favorites.size());
        assertEquals("First HD",state.favorites.get(0).name);
        assertEquals("Third HD",state.favorites.get(1).name);
        state=IptvStore.refresh(app,url->text(remote.replace(first.url,"https://tv.example/updated")));
        assertEquals(2,state.favorites.size());
        assertEquals("https://tv.example/updated",state.favorites.get(0).url);
    }

    @Test public void favoritesKeepOnlyDistinctCompatibleSourcesFromThisPlaylist() throws Exception {
        String prefix="#EXTINF:-1 tvg-id=one tvg-country=RU group-title=News,Дон 24\n";
        String main=prefix+"https://tv.example/main\n";
        String feed=main+main+
                "#EXTINF:-1 tvg-id=two tvg-country=RU group-title=Sport,ДОН24\nhttps://tv.example/two\n"+
                "#EXTINF:-1 tvg-id=shift tvg-country=RU,Дон 24 +1\nhttps://tv.example/shift\n"+
                prefix+"http://192.168.10.2/insecure\n"+prefix+"https://127.0.0.1/local\n"+
                prefix+"https://tv.example/two\n"+prefix+"https://tv.example/three\n"+
                prefix+"https://tv.example/four\n"+prefix+"https://tv.example/five\n";
        assertEquals(3,IptvStore.importFile(app,false,text(feed)).count);
        Channel first=IptvStore.toggle(app,"id:one").favorites.get(0);
        assertEquals("https://tv.example/main",first.url);
        assertEquals(Arrays.asList("https://tv.example/two","https://tv.example/three",
                "https://tv.example/four"),first.alternatives);
        assertThrows(UnsupportedOperationException.class,first.alternatives::clear);
        assertTrue(IptvStore.page(app,"","","",false,false,0,100).items.get(0).alternatives.isEmpty());
        assertTrue(IptvStore.importUrl(app,false,SOURCE,url->text(main)).favorites.get(0).alternatives.isEmpty());
    }

    @Test public void unknownRegionOnlyMatchesAnUnambiguousName() throws Exception {
        String feed="#EXTINF:-1 tvg-id=a,News\nhttps://tv.example/default\n"+
                "#EXTINF:-1 tvg-id=b tvg-country=RU,News\nhttps://tv.example/ru\n";
        IptvStore.importFile(app,false,text(feed));
        assertEquals(Collections.singletonList("https://tv.example/ru"),
                IptvStore.toggle(app,"id:a").favorites.get(0).alternatives);
        IptvStore.toggle(app,"id:b");
        Snapshot updated=IptvStore.importFile(app,false,text(feed+
                "#EXTINF:-1 tvg-id=b tvg-country=US,News\nhttps://tv.example/us\n"+
                "#EXTINF:-1 tvg-id=b tvg-country=RU,News\nhttps://tv.example/ru2\n"));
        assertTrue(updated.favorites.get(0).alternatives.isEmpty());
        assertEquals(Collections.singletonList("https://tv.example/ru2"),updated.favorites.get(1).alternatives);
    }

    @Test public void migrate42FindsExistingNamesBeforeRefreshingAndPreservesOrderedStars() throws Exception {
        String source="#EXTINF:-1 tvg-id=a,Дон 24\nhttps://tv.example/a\n"+
                "#EXTINF:-1 tvg-id=b,ДОН24\nhttps://tv.example/b\n";
        IptvStore.importUrl(app,false,SOURCE,url->text(source));
        IptvStore.toggle(app,"id:b");
        IptvStore.toggle(app,"id:a");
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(file,null)) {
            db.execSQL("DROP TABLE mirrors");
            db.execSQL("ALTER TABLE channels RENAME TO fresh");
            db.execSQL("CREATE TABLE channels AS SELECT id,name,url,category,tvg,alias,country,search,failed FROM fresh");
            db.execSQL("DROP TABLE fresh");
            db.setVersion(1);
        }
        Snapshot migrated=IptvStore.autoRefresh(app,true);
        assertEquals(2,migrated.count);
        assertEquals("id:b",migrated.favorites.get(0).id);
        assertEquals("id:a",migrated.favorites.get(1).id);
        assertEquals(Collections.singletonList("https://tv.example/a"),migrated.favorites.get(0).alternatives);
        Snapshot refreshed=IptvStore.refresh(app,url->{
            assertEquals(SOURCE,url);
            return text(source+"#EXTINF:-1 tvg-id=a,Дон 24\nhttps://tv.example/c\n");
        });
        assertEquals(2,refreshed.count);
        assertEquals(Arrays.asList("https://tv.example/a","https://tv.example/c"),
                refreshed.favorites.get(0).alternatives);
    }

    @Test public void lateFailureCannotHideStationAfterReimport() throws Exception {
        IptvStore.importFile(app,false,text(LIST));
        Channel c=IptvStore.page(app,"","","",false,false,0,1).items.get(0);
        IptvStore.toggle(app,c.id);
        long previous=IptvStore.revision();
        IptvStore.importFile(app,false,text(LIST));
        IptvStore.playback(app,c,false,previous);
        assertEquals(1,IptvStore.page(app,"","","",true,true,0,1).total);
        IptvStore.playback(app,c,false,IptvStore.revision());
        IptvStore.playback(app,c,true,previous);
        assertEquals(0,IptvStore.page(app,"","","",true,true,0,1).total);
    }

    @Test public void cancelledRefreshDoesNotStartConnectionOrSpendDailySlot() throws Exception {
        IptvStore.importUrl(app,false,SOURCE,url->text(LIST));
        IptvStore.autoRefresh(app,true);
        long due=System.currentTimeMillis()+86400001L;
        long revision=IptvStore.revision();
        IptvStore.Download cancelled=url->{throw new AssertionError("request after cancellation");};
        Thread.currentThread().interrupt();
        try {
            assertThrows(IOException.class,()->IptvStore.refresh(app,cancelled));
            assertFalse(IptvStore.refreshIfDue(app,cancelled,due));
        } finally {Thread.interrupted();}
        assertEquals(revision,IptvStore.revision());
        assertTrue(IptvStore.refreshIfDue(app,url->text(LIST),due));
    }

    @Test public void dailyRefreshIsOptInAndRateLimitedAfterSuccessAndFailure() throws Exception {
        IptvStore.importUrl(app,false,SOURCE,url->text(LIST));
        long day=86400000L,now=System.currentTimeMillis();
        java.util.concurrent.atomic.AtomicInteger hits=new java.util.concurrent.atomic.AtomicInteger();
        IptvStore.Download update=url->{hits.incrementAndGet();return text(LIST);};
        assertFalse(IptvStore.refreshIfDue(app,update,now+day));
        assertTrue(IptvStore.autoRefresh(app,true).autoRefresh);
        assertFalse(IptvStore.refreshIfDue(app,update,now+1));
        assertTrue(IptvStore.refreshIfDue(app,update,now+day));
        assertFalse(IptvStore.refreshIfDue(app,update,now+day+1));
        assertFalse(IptvStore.refreshIfDue(app,url->{hits.incrementAndGet();throw new IOException();},now+2*day));
        assertFalse(IptvStore.refreshIfDue(app,update,now+2*day+1));
        assertEquals(2,hits.get());
        assertEquals(2,IptvStore.read(app).count);
        assertTrue(IptvStore.refreshIfDue(app,update,now+3*day));
        assertFalse(IptvStore.autoRefresh(app,false).autoRefresh);
        assertFalse(IptvStore.refreshIfDue(app,update,now+4*day));
    }

    @Test public void offlineCacheAndOrderedFavoritesSurviveTemporaryRemoval() throws Exception {
        assertEquals(0,IptvStore.read(app).count);
        Snapshot initial=IptvStore.importFile(app,false,text(LIST));
        assertFalse(initial.canRefresh);
        assertFalse(initial.hasGuide);
        assertTrue(file.isFile());
        IptvStore.Page page=IptvStore.page(app,"","","",false,false,0,100);
        String a=page.items.get(0).id,b=page.items.get(1).id;
        IptvStore.toggle(app,b);
        IptvStore.toggle(app,a);
        Snapshot partial=IptvStore.importFile(app,false,text("#EXTINF:-1 tvg-id=one,One\nhttps://tv.example/new"));
        assertEquals(1,partial.favorites.size());
        assertEquals("One",partial.favorites.get(0).name);
        Snapshot restored=IptvStore.importFile(app,false,text(LIST.replace("auth=example","auth=rotated")));
        assertEquals(b,restored.favorites.get(0).id);
        assertEquals(a,restored.favorites.get(1).id);
        assertTrue(restored.favorites.get(1).url.endsWith("rotated"));
        assertSame(restored,IptvStore.read(app));
        assertEquals(1,IptvStore.toggle(app,a).favorites.size());
        assertEquals(2,restored.favorites.size());
        assertThrows(UnsupportedOperationException.class,page.items::clear);
        File interrupted=new File(file.getParentFile(),"iptv-v1.bin.tmp");
        Files.write(interrupted.toPath(),new byte[]{1,2});
        IptvStore.clear(app);
        assertFalse(file.exists());
        assertFalse(interrupted.exists());
        assertTrue(IptvStore.read(app).favorites.isEmpty());
    }

    @Test public void scheduleWorksBeforeAndAfterPlaylistAtTimeBoundaries() throws Exception {
        assertTrue(IptvStore.importFile(app,true,text(GUIDE)).hasGuide);
        IptvStore.importFile(app,false,text(LIST));
        String id=IptvStore.page(app,"","","",false,false,0,1).items.get(0).id;
        Channel c=IptvStore.toggle(app,id).favorites.get(0);
        assertNull(c.current(NOW-24*60000));
        assertEquals("Новости & мир",c.next(NOW-24*60000).title);
        assertEquals("Новости & мир",c.current(NOW).title);
        assertEquals("Погода",c.next(NOW).title);
        assertEquals("Погода",c.current(NOW+18*60000).title);
        assertNull(c.next(NOW+18*60000));
        assertNull(c.current(NOW+48*60000));
        assertFalse(IptvStore.read(app).canRefresh);
    }

    @Test public void staleDownloadCannotReplaceADifferentProviderOrStartTwice() throws Exception {
        IptvStore.importUrl(app,false,SOURCE,url->text(LIST));
        assertThrows(IOException.class,()->IptvStore.refresh(app,url->{
            assertThrows(IOException.class,()->IptvStore.refresh(app,other->{
                throw new AssertionError("duplicate download");
            }));
            IptvStore.importFile(app,false,text(LIST.replace("Первый","Private")));
            return text(LIST);
        }));
        assertFalse(IptvStore.readChecked(app).canRefresh);
        assertEquals("Private, HD",IptvStore.page(app,"Private","","",false,false,0,1).items.get(0).name);
        assertEquals(0,app.getCacheDir().listFiles((dir,name)->name.startsWith("iptv-") && name.endsWith(".part")).length);
    }

    @Test public void refreshKeepsNewChannelsOnGuideFailureAndDoesNotLeakTransportErrors() throws Exception {
        IptvStore.importUrl(app,false,SOURCE,url->text(LIST));
        IptvStore.toggle(app,IptvStore.page(app,"","","",false,false,0,1).items.get(0).id);
        Snapshot before=IptvStore.importUrl(app,true,XML,url->text(GUIDE));
        assertTrue(before.canRefresh);
        IptvGuide.Problem fault=assertThrows(IptvGuide.Problem.class,()->IptvStore.refresh(app,
                url->text(url.equals(XML)?"<tv/>":LIST.replace("Первый","Changed"))));
        assertTrue(fault.playlistUpdated);
        assertEquals(IptvGuide.Code.EMPTY,fault.code);
        assertThrows(IOException.class,()->IptvStore.importFile(app,false,text("broken")));
        assertThrows(IOException.class,()->IptvStore.importUrl(app,false,"file:///unused",
                url->{throw new AssertionError("invalid URL reached transport");}));
        IOException error=assertThrows(IOException.class,()->IptvStore.refresh(app,
                url->{throw new IOException(url);}));
        assertFalse(error.toString().contains("test-secret"));
        assertNull(error.getCause());
        assertEquals("Changed, HD",IptvStore.readChecked(app).favorites.get(0).name);
        assertEquals("Новости & мир",IptvStore.readChecked(app).favorites.get(0).current(NOW).title);
        Snapshot after=IptvStore.refresh(app,url->text(url.equals(XML)?GUIDE:LIST.replace("Первый","Changed")));
        assertEquals("Changed, HD",after.favorites.get(0).name);
        assertEquals("Новости & мир",after.favorites.get(0).current(NOW).title);
        Snapshot local=IptvStore.importFile(app,false,text(LIST));
        assertFalse(local.canRefresh);
        assertFalse(local.hasGuide);
        assertFalse(IptvStore.importFile(app,true,text(GUIDE)).canRefresh);
    }
}
