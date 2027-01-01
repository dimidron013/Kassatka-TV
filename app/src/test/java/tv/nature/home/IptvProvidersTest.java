package tv.nature.home;

import android.app.Application;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import tv.nature.home.IptvProviders.Entry;
import tv.nature.home.IptvStore.Channel;

import static org.junit.Assert.*;
import static tv.nature.home.IptvParserTest.text;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class)
public class IptvProvidersTest {
    private static final String A="https://same.example/play.m3u?token=private-one";
    private static final String B="https://same.example/play.m3u?token=private-two";
    private static final String XML="https://same.example/guide.xml?token=private-guide";
    private static final String OWN="https://hls.example/one.m3u8";
    private static final String EXTRA="#EXTINF:-1 tvg-id=E.ru@LIVE,Added\nhttps://extra.example/tv\n";
    private static final String ONE="private-stream-one", TWO="private-stream-two";
    private Application app;
    private KeyStore keys;
    private long now;

    @Before public void setup() throws Exception {
        keys=KeyStore.getInstance("JCEKS");
        keys.load(null,null);
        IptvSecrets.testKeys(keys);
        app=RuntimeEnvironment.getApplication();
        IptvStore.clear(app);
        now=System.currentTimeMillis();
    }

    @After public void cleanup() {IptvSecrets.testKeys(null);}

    @Test public void firstPublicOrgSeedsOnlyOnceAndNeverSeedsPersonalLists() throws Exception {
        String list="#EXTM3U\n#EXTINF:-1 group-title=\"News\",Don 24 (1080p)\nhttps://tv.example/live.m3u8\n"+
                "#EXTINF:-1 group-title=\"ANTENNA (VPN)\",ещё Сваты\nhttps://tv.example/restricted.m3u8\n";
        IptvStore.Download source=url->text(list);
        IptvStore.Snapshot first=IptvProviders.addUrl(app,"iptv-org",IptvSources.ORG,source,()->false);
        assertEquals(1,first.favorites.size());
        assertEquals("Don 24 (1080p)",first.favorites.get(0).name);
        assertTrue(IptvStore.toggle(app,first.favorites.get(0).id).favorites.isEmpty());
        assertTrue(IptvProviders.refresh(app,find("iptv-org").id,source,()->false).favorites.isEmpty());
        IptvStore.clear(app);
        assertTrue(IptvProviders.addUrl(app,"iptv-org",A,source,()->false).favorites.isEmpty());
        assertTrue(IptvProviders.addUrl(app,"extra",IptvSources.ORG,source,()->false).favorites.isEmpty());
    }

    private String playlist(String token) {
        return "#EXTM3U\n#EXTINF:-1 tvg-id=\"same\",Same\nhttps://private.example/live.m3u8?key="+token+
                "\n#EXTINF:-1 tvg-id=\"same\",Same\nhttps://private.example/alt.m3u8?key="+token+"\n";
    }

    private String xml(String title) {
        DateTimeFormatter f=DateTimeFormatter.ofPattern("uuuuMMddHHmmss",Locale.ROOT).withZone(ZoneOffset.UTC);
        return "<tv><programme channel=\"same\" start=\""+f.format(Instant.ofEpochMilli(now-300000))+
                "\" stop=\""+f.format(Instant.ofEpochMilli(now+300000))+"\"><title>"+title+"</title></programme></tv>";
    }

    private Entry find(String name) throws IOException {
        for(Entry item:IptvProviders.list(app)) if(item.name.equals(name))return item;
        throw new AssertionError(name);
    }

    private String add(String name,String url,String stream) throws IOException {
        IptvProviders.addUrl(app,name,url,ignored->text(playlist(stream)),()->false);
        return find(name).id;
    }

    @Test public void c2SeparateOwnersStarsSchedulesEncryptedUrlsAndRemoval() throws Exception {
        IptvStore.importUrl(app,false,IptvRatings.DROP_TV,ignored->text(playlist("public")
                .replace("#EXTM3U","#EXTM3U url-tvg=\"https://guide.example/public.xml\"")));
        IptvStore.supplement(app,true,ignored->text(EXTRA),()->false);
        String hls=IptvStore.addHls(app,"Personal",OWN).favorites.get(0).id;
        String a=add("First",A,ONE),b=add("Second",B,TWO);
        assertNotEquals(a,b);
        assertEquals(5,IptvStore.readChecked(app).count);
        IptvProviders.Duplicate duplicate=assertThrows(IptvProviders.Duplicate.class,()->
                IptvProviders.addUrl(app,"Again",A,url->{throw new AssertionError();},()->false));
        assertEquals(a,duplicate.id);
        IptvProviders.setGuide(app,a,XML,ignored->text(xml("A only")),()->false);
        IptvProviders.setGuide(app,b,XML,ignored->text(xml("B only")),()->false);
        assertTrue(IptvGuideLinks.read(app).ask);
        IptvStore.importFile(app,true,text(xml("Public")));
        assertFalse(IptvGuideLinks.read(app).ask);
        Channel first=IptvStore.preview(app,a+"id:same"),second=IptvStore.preview(app,b+"id:same");
        assertThrows(IOException.class,()->IptvGuide.bind(app,first.id,IptvGuide.mapped(app,second.id).id));
        assertEquals("A only",first.current(now).title);
        assertEquals("B only",second.current(now).title);
        assertEquals("Public",IptvStore.preview(app,"id:same").current(now).title);
        assertTrue(first.url.endsWith(ONE));
        assertEquals(1,first.alternatives.size());
        assertTrue(first.alternatives.get(0).endsWith(ONE));
        assertTrue(second.alternatives.get(0).endsWith(TWO));
        IptvFallback route=new IptvFallback(first,true,url->{
            throw new AssertionError("Private stream sent to public ranking");
        });
        assertEquals(first.url,route.url());
        assertNull(route.firstBackup());
        assertNull(IptvWarmup.forRoute(route));
        assertTrue(route.advance(false));
        assertEquals(first.alternatives.get(0),route.url());
        IptvStore.toggle(app,first.id);
        IptvStore.toggle(app,second.id);
        assertEquals(2,IptvGuide.search(app,"only",true,0,Long.MAX_VALUE,now,0,10).size());
        IptvHistory history=new IptvHistory(Runnable::run);
        history.update(app,first,IptvStore.revision(),true,true,0);
        history.update(app,first,IptvStore.revision(),true,true,10000);
        assertEquals(1,IptvHistory.recent(app).size());
        IptvProviders.enabled(app,a,false);
        assertEquals(2,IptvStore.readChecked(app).favorites.size());
        assertNull(IptvStore.preview(app,first.id));
        assertTrue(IptvHistory.recent(app).isEmpty());
        assertEquals(1,IptvGuide.search(app,"only",true,0,Long.MAX_VALUE,now,0,10).size());
        IptvProviders.enabled(app,a,true);
        IptvProviders.rename(app,a,"Renamed");
        assertEquals(a,find("Renamed").id);
        assertEquals(1,find("Renamed").stars);
        assertEquals(first.id,IptvHistory.recent(app).get(0).id);
        IptvStore.refresh(app,url->text(IptvSources.ORG.equals(url)?EXTRA:playlist("new")));
        assertEquals("A only",IptvStore.preview(app,first.id).current(now).title);
        assertEquals("B only",IptvStore.preview(app,second.id).current(now).title);
        String data=new String(Files.readAllBytes(IptvStore.file(app).toPath()),StandardCharsets.ISO_8859_1);
        for(String secret:Arrays.asList(ONE,TWO,"private-one","private-two","private-guide"))
            assertFalse(data.contains(secret));
        IptvProviders.remove(app,a);
        assertEquals(2,IptvStore.readChecked(app).favorites.size());
        assertEquals(OWN,IptvStore.preview(app,hls).url);
        assertTrue(IptvHistory.recent(app).isEmpty());
        assertNull(IptvStore.preview(app,first.id));
        assertEquals("B only",IptvStore.preview(app,second.id).current(now).title);
        assertTrue(IptvGuide.search(app,"A only",false,0,Long.MAX_VALUE,now,0,10).isEmpty());
    }

    @Test public void c2HlsSealedUniqueAndLegacyLinksCanBeUpgradedInPlace() throws Exception {
        String live=OWN+"?token=private-live-token";
        String id=IptvStore.addHls(app,"My HLS",live).favorites.get(0).id;
        assertEquals(id,IptvStore.addHls(app,"Same link",live).favorites.get(0).id);
        assertEquals(1,IptvStore.readChecked(app).count);
        String data=new String(Files.readAllBytes(IptvStore.file(app).toPath()),StandardCharsets.ISO_8859_1);
        assertFalse(data.contains("private-live-token"));
        assertEquals(live,IptvStore.preview(app,id).url);
        IptvStore.playback(app,IptvStore.preview(app,id),false,IptvStore.revision());
        assertTrue(IptvStore.preview(app,id).unavailable);
        IptvStore.playback(app,IptvStore.preview(app,id),true,IptvStore.revision());
        assertFalse(IptvStore.preview(app,id).unavailable);
        IptvSecrets.forget(id);
        assertTrue(IptvStore.preview(app,id).unavailable);
        assertEquals(id,IptvStore.addHls(app,"Again",live).favorites.get(0).id);
        assertEquals(live,IptvStore.preview(app,id).url);
        IptvProviders.remove(app,id);
        assertEquals(0,keys.size());

        String old="hls:legacy";
        try(SQLiteDatabase db=IptvStore.open(app)) {
            db.execSQL("INSERT INTO channels(id,name,url,category,tvg,alias,country,search,station,owner) "+
                    "VALUES(?,'Legacy',?,'HLS','','','','legacy','',?)",new String[]{old,OWN,old});
        }
        assertEquals(OWN,IptvStore.preview(app,old).url);
        assertEquals(old,IptvStore.addHls(app,"Same link",OWN).favorites.get(0).id);
        try(SQLiteDatabase db=IptvStore.open(app)) {
            String sealed=DatabaseUtils.stringForQuery(db,"SELECT url FROM channels WHERE id=?",new String[]{old});
            assertNotEquals(OWN,sealed);
            assertEquals(OWN,IptvSecrets.reveal(old,sealed));
        }
        IptvStore.removeHls(app,old);
        assertEquals(0,keys.size());
    }

    @Test public void c6XtreamScopeSealsAccountEpgAndTimeshiftDetails() throws Exception {
        String base="https://player.example",logo="https://i.imgur.com/show.png";
        String account=IptvXtream.account(base,"xc-secret-user","xc-secret-password");
        IptvStore.Download api=url->{
            assertTrue(url.startsWith(base+"/"));
            if(url.startsWith(base+"/xmltv.php?")) return text(xml("Now"));
            assertTrue(url.startsWith(base+"/player_api.php?"));
            if(url.endsWith("get_live_categories"))
                return text("[{\"category_id\":\"1\",\"category_name\":\"News\"}]");
            if(url.endsWith("get_live_streams"))
                return text("[{\"stream_id\":42,\"name\":\"Same\",\"epg_channel_id\":\"same\",\"category_id\":1,"+
                        "\"stream_icon\":\""+logo+"\",\"tv_archive\":1,\"tv_archive_duration\":3,"+
                        "\"direct_source\":\"https://invalid.example/live.m3u8\"}]");
            return text("{\"user_info\":{\"auth\":1,\"status\":\"Active\"}}");
        };
        IptvProviders.addUrl(app,"Account",account,api,()->false);
        String owner=find("Account").id;
        IptvProviders.xtreamGuide(app,owner,api,()->false);
        Channel c=IptvStore.preview(app,owner+"id:same");
        assertEquals(base+"/live/xc-secret-user/xc-secret-password/42.m3u8",c.url);
        assertEquals(logo,c.logo);
        assertEquals("News",c.group);
        assertEquals("Now",c.current(now).title);
        assertTrue(IptvArchive.url(c,c.current(now),now).startsWith(base+"/timeshift/xc-secret-user/xc-secret-password/"));
        IptvProviders.refresh(app,owner,api,()->false);
        long folder=IptvFolders.add(app,"Live");
        IptvFolders.member(app,folder,c.id,true);
        String rotated=IptvXtream.account(base,"xc-secret-user","xc-new-password");
        IptvProviders.replaceUrl(app,owner,rotated,api,()->false);
        assertEquals(1,IptvFolders.memberships(app,c.id));
        assertEquals(c.id,IptvStore.readChecked(app).favorites.get(0).id);
        assertEquals("Now",IptvStore.preview(app,c.id).current(now).title);
        AtomicInteger guideRequests=new AtomicInteger();
        IptvProviders.refresh(app,owner,url->{
            assertTrue(url.contains("xc-new-password"));
            if(url.startsWith(base+"/xmltv.php?")) guideRequests.incrementAndGet();
            return api.open(url);
        },()->false);
        assertEquals(1,guideRequests.get());
        assertEquals(base+"/live/xc-secret-user/xc-new-password/42.m3u8",IptvStore.preview(app,c.id).url);
        String data=new String(Files.readAllBytes(IptvStore.file(app).toPath()),StandardCharsets.ISO_8859_1);
        for(String secret:Arrays.asList("xc-secret-user","xc-secret-password","xc-new-password",account,rotated,
                "xmltv.php","player_api.php"))
            assertFalse(data.contains(secret));
        String other=IptvXtream.account(base,"xc-other-user","xc-new-password");
        IptvProviders.replaceUrl(app,owner,other,api,()->false);
        assertEquals(0,IptvFolders.memberships(app,c.id));
        assertTrue(IptvStore.readChecked(app).favorites.isEmpty());
        assertNull(IptvStore.preview(app,c.id).current(now));
        IptvProviders.remove(app,owner);
        assertEquals(0,keys.size());
    }

    @Test public void c3SourceFilterCombinesWithStarsSearchAndCountryWithoutChangingKeysOrNames() throws Exception {
        String a=add("A",A,ONE);
        assertFalse(IptvStore.readChecked(app).multipleSources);
        IptvProviders.addUrl(app,"B",B,url->text(playlist(TWO).replace("tvg-id=",
                "tvg-country=\"RU\" group-title=\"Science\" tvg-id=")),()->false);
        String b=find("B").id;
        assertTrue(IptvStore.readChecked(app).multipleSources);
        assertEquals(Arrays.asList("Science"),IptvStore.facets(app,false,"RU",b));
        assertTrue(IptvStore.facets(app,false,"RU",a).isEmpty());
        assertEquals(0,IptvStore.page(app,"same","RU","Science",false,true,false,0,5,b).total);
        IptvStore.toggle(app,b+"id:same");
        IptvStore.Page page=IptvStore.page(app,"same","RU","Science",false,true,false,0,5,b);
        assertEquals(1,page.total);
        Channel c=page.items.get(0);
        assertEquals(b+"id:same",c.id);
        assertEquals("Same",c.name);
        assertEquals("Same · B",c.displayName());
        assertEquals("Same · A",IptvStore.preview(app,a+"id:same").displayName());
        IptvProviders.enabled(app,a,false);
        assertFalse(IptvStore.readChecked(app).multipleSources);
        assertEquals("Same",IptvStore.readChecked(app).favorites.get(0).displayName());
        assertEquals(0,IptvStore.page(app,"","","",false,false,false,0,5,a).total);
    }

    @Test public void c3StaleGuideCannotOverwriteNewSelectionAndTransportErrorsAreSafe() throws Exception {
        String a=add("A",A,ONE);
        long old=find("A").revision;
        IptvProviders.setGuide(app,a,XML,ignored->text(xml("Keep")),()->false,old);
        IptvGuide.Problem stale=assertThrows(IptvGuide.Problem.class,()->IptvProviders.setGuide(app,a,XML,
                url->{throw new AssertionError("Obsolete address requested");},()->false,old));
        assertEquals(IptvGuide.Code.STALE,stale.code);
        IptvGuide.Problem failed=assertThrows(IptvGuide.Problem.class,()->IptvProviders.setGuide(app,a,XML,
                url->{throw new IOException(url);},()->false));
        assertEquals(IptvGuide.Code.TRANSPORT,failed.code);
        assertFalse(failed.getMessage().contains(XML));
        assertNull(failed.getCause());
        long active=find("A").revision;
        stale=assertThrows(IptvGuide.Problem.class,()->IptvProviders.setGuide(app,a,XML,url->{
            IptvProviders.enabled(app,a,false);
            return text(xml("Obsolete"));
        },()->false,active));
        assertEquals(IptvGuide.Code.STALE,stale.code);
        IptvProviders.enabled(app,a,true);
        assertEquals("Keep",IptvStore.preview(app,a+"id:same").current(now).title);
    }

    @Test public void c3PrimaryGuideAndSuggestionsProtectedWithoutBlockingLegacyOrOfflineMode() throws Exception {
        String header=playlist("public").replace("#EXTM3U","#EXTM3U url-tvg=\""+XML+"\"");
        IptvStore.importUrl(app,false,IptvRatings.DROP_TV,ignored->text(header));
        IptvStore.importUrl(app,true,XML,url->text(xml("Saved")));
        String data=new String(Files.readAllBytes(IptvStore.file(app).toPath()),StandardCharsets.ISO_8859_1);
        assertFalse(data.contains("private-guide"));
        assertEquals("same.example",IptvGuide.info(app).source);
        IptvStore.refresh(app,url->text(XML.equals(url)?xml("Updated"):header));
        assertEquals("Updated",IptvStore.preview(app,"id:same").current(now).title);
        IptvSecrets.forget(IptvCatalog.GUIDE_KEY);
        assertEquals("XMLTV",IptvGuide.info(app).source);
        IptvStore.refresh(app,url->{
            assertEquals(IptvRatings.DROP_TV,url);
            return text(playlist("alive"));
        });
        Channel c=IptvStore.preview(app,"id:same");
        assertTrue(c.url.endsWith("alive"));
        assertEquals("Updated",c.current(now).title);
        IptvStore.importUrl(app,true,XML,url->text(xml("Reconnected")));
        assertEquals("Reconnected",IptvStore.preview(app,c.id).current(now).title);
        String raw;
        try(SQLiteDatabase db=IptvStore.open(app)) {
            raw=DatabaseUtils.stringForQuery(db,"SELECT v FROM info WHERE k='guide'",null);
            assertNotEquals(XML,raw);
        }
        IptvGuide.disconnect(app);
        assertThrows(IptvSecrets.Locked.class,()->IptvSecrets.reveal(IptvCatalog.GUIDE_KEY,
                raw.substring(raw.indexOf(':')+1)));
        try(SQLiteDatabase db=IptvStore.open(app)) {
            IptvCatalog.put(db,"guide",XML);
            assertEquals(XML,IptvCatalog.get(db,"guide"));
        }
    }

    @Test public void c3LateResultsAndIndependentRefreshes() throws Exception {
        String a=add("A",A,ONE),b=add("B",B,TWO);
        IptvProviders.automatic(app,a,true);
        IptvProviders.automatic(app,b,true);
        IptvGuide.Problem stale=assertThrows(IptvGuide.Problem.class,()->IptvProviders.refresh(app,a,url->{
            IptvProviders.enabled(app,a,false);
            return text(playlist("late"));
        },()->false));
        assertEquals(IptvGuide.Code.STALE,stale.code);
        assertFalse(find("A").enabled);
        IptvProviders.enabled(app,a,true);
        assertTrue(IptvStore.preview(app,a+"id:same").url.endsWith(ONE));
        AtomicInteger hits=new AtomicInteger();
        assertTrue(IptvProviders.refreshDue(app,url->{
            hits.incrementAndGet();
            if(A.equals(url))throw new IOException();
            return text(playlist("healthy"));
        },now+86400000L*2));
        assertEquals(2,hits.get());
        assertEquals("error",find("A").status);
        assertTrue(IptvStore.preview(app,b+"id:same").url.endsWith("healthy"));
        String replacement="https://same.example/play?key=fresh";
        assertThrows(IOException.class,()->IptvProviders.replaceUrl(app,a,replacement,ignored->text("broken"),()->false));
        assertTrue(IptvStore.preview(app,a+"id:same").url.endsWith(ONE));
        IptvProviders.replaceUrl(app,a,replacement,ignored->text(playlist("updated")),()->false);
        IptvProviders.refresh(app,a,url->{
            assertEquals(replacement,url);
            return text(playlist("updated-again"));
        },()->false);
        assertTrue(IptvStore.preview(app,a+"id:same").url.endsWith("updated-again"));
        IptvProviders.remove(app,a);
        IptvProviders.remove(app,b);
        assertTrue(IptvProviders.list(app).isEmpty());
        assertFalse(IptvStore.refreshHome(app,url->{throw new AssertionError();},now));
    }

    @Test public void c2UsbReplacementPreservesOldOnFailureAndKeyLossDoesNotBlockPublicChannels() throws Exception {
        IptvStore.importFile(app,false,text(playlist("public")));
        IptvProviders.addFile(app,"Local",text(playlist(ONE)),()->false);
        String id=find("Local").id;
        assertThrows(IptvProviders.Duplicate.class,()->
                IptvProviders.addFile(app,"Again",text(playlist(ONE)),()->false));
        assertThrows(IOException.class,()->IptvProviders.replaceFile(app,id,text("broken"),()->false));
        assertTrue(IptvStore.preview(app,id+"id:same").url.endsWith(ONE));
        IptvSecrets.forget(id);
        assertTrue(IptvStore.preview(app,id+"id:same").unavailable);
        assertTrue(IptvStore.preview(app,"id:same").url.endsWith("public"));
    }

    @Test public void c2PrivateArchivesSurvivePrimaryDisableRefreshAndRemovalButNotClear() throws Exception {
        IptvStore.importUrl(app,false,IptvRatings.DROP_TV,ignored->text(playlist("public")));
        IptvStore.importFile(app,true,text(xml("Public")));
        for(String url:Arrays.asList(A,B)) {
            String name=A.equals(url)?"Alpha":"Beta";
            IptvProviders.addUrl(app,name,url,ignored->text(playlist(name).replace("#EXTM3U",
                    "#EXTM3U catchup=\"append\" catchup-days=\"2\" "+
                    "catchup-source=\"?start={utc}&duration={duration}&token=archive-"+name+"\"")),()->false);
            IptvProviders.setGuide(app,find(name).id,XML,ignored->text(xml(name)),()->false);
        }
        String a=find("Alpha").id,b=find("Beta").id;
        IptvProviders.enabled(app,IptvProviders.PRIMARY,false);
        assertNull(IptvStore.preview(app,"id:same"));
        assertThrows(IOException.class,()->IptvProviders.refresh(app,IptvProviders.PRIMARY,
                url->{throw new AssertionError("disabled provider");},()->false));
        assertEquals(2,IptvGuide.search(app,"",false,0,Long.MAX_VALUE,now,0,10,null,true).size());
        IptvProviders.enabled(app,IptvProviders.PRIMARY,true);
        IptvProviders.refresh(app,IptvProviders.PRIMARY,ignored->text(playlist("new")),()->false);
        assertEquals("Public",IptvStore.preview(app,"id:same").current(now).title);
        IptvProviders.remove(app,IptvProviders.PRIMARY);
        assertNull(IptvStore.preview(app,"id:same"));
        for(String owner:Arrays.asList(a,b)) {
            Channel c=IptvStore.preview(app,owner+"id:same");
            String name=owner.equals(a)?"Alpha":"Beta";
            assertEquals(name,c.current(now).title);
            assertTrue(IptvArchive.url(c,c.current(now),now).contains("archive-"+name));
        }
        String template;
        try(SQLiteDatabase db=IptvStore.open(app)) {
            template=DatabaseUtils.stringForQuery(db,"SELECT catchup FROM channels WHERE owner=?",new String[]{a});
        }
        assertFalse(template.contains("archive-Alpha"));
        assertTrue(IptvSecrets.reveal(a,template).contains("archive-Alpha"));
        IptvStore.clear(app);
        assertEquals(0,keys.size());
        assertThrows(IptvSecrets.Locked.class,()->IptvSecrets.reveal(a,template));
    }

    @Test public void c3HiddenLegacyAndOrgSurviveFirstFileAndManualDropTv() throws Exception {
        for(boolean usb:new boolean[]{true,false}) {
            IptvStore.clear(app);
            IptvStore.importUrl(app,false,A,url->text(playlist("original")));
            IptvStore.importFile(app,true,text(xml("Original guide")));
            IptvStore.supplement(app,true,url->text(EXTRA),()->false);
            IptvStore.toggle(app,"id:same");
            String extra=IptvStore.page(app,"Added","","",false,false,0,5).items.get(0).id;
            assertTrue(extra.startsWith("org:"));
            IptvStore.toggle(app,extra);
            IptvProviders.enabled(app,IptvProviders.ORG,false);
            IptvProviders.enabled(app,IptvProviders.PRIMARY,false);
            assertEquals(0,IptvStore.readChecked(app).count);
            IptvStore.Snapshot imported=usb?
                    new IptvUpdates(app,IptvStore.HTTP,now,()->false,false).firstFile(text(playlist("added"))):
                    IptvStore.importDropTv(app,false,url->text(playlist("added")),()->false);
            assertEquals(1,imported.count);
            assertTrue(imported.favorites.isEmpty());
            assertNull(IptvStore.preview(app,"id:same"));
            assertNull(IptvStore.preview(app,extra));
            Channel added=IptvStore.page(app,"","","",false,false,0,5).items.get(0);
            assertTrue(added.id.startsWith("p:"));
            assertTrue(added.url.endsWith("added"));
            assertNull(IptvStore.preview(app,added.id).current(now));
            IptvProviders.enabled(app,IptvProviders.PRIMARY,true);
            assertNull(IptvStore.preview(app,extra));
            IptvStore.Snapshot visible=IptvProviders.enabled(app,IptvProviders.ORG,true);
            assertEquals(2,visible.favorites.size());
            Channel original=visible.favorites.get(0);
            assertEquals("id:same",original.id);
            assertTrue(original.url.endsWith("original"));
            assertEquals("Original guide",original.current(now).title);
            assertEquals(extra,visible.favorites.get(1).id);
        }
    }

    @Test public void c3EmptyVisibleCatalogCannotSeedOverDisabledUsb() throws Exception {
        IptvStore.importFile(app,false,text(playlist("original")));
        IptvStore.toggle(app,"id:same");
        IptvProviders.enabled(app,IptvProviders.PRIMARY,false);
        app.getSharedPreferences("iptv",android.content.Context.MODE_PRIVATE)
                .edit().remove("drop_tv_visited").apply();
        assertFalse(IptvStore.firstVisit(app,true).second);
        assertThrows(IOException.class,()->IptvStore.importDemo(app));
        IptvStore.Snapshot restored=IptvProviders.enabled(app,IptvProviders.PRIMARY,true);
        assertEquals(1,restored.favorites.size());
        assertTrue(restored.favorites.get(0).url.endsWith("original"));
    }

    @Test public void c3ClearDuringImportDoesNotRestoreCatalogOrKeys() throws Exception {
        IptvGuide.Problem problem=assertThrows(IptvGuide.Problem.class,
                ()->IptvProviders.addUrl(app,"Test",A,url->{
                    IptvStore.clear(app);
                    return text(playlist(ONE));
                },()->false));
        assertEquals(IptvGuide.Code.STALE,problem.code);
        assertFalse(IptvStore.file(app).exists());
        assertEquals(0,keys.size());
    }

    @Test public void c3LatePrimaryConversionCannotDeleteNewPrimaryStarsAndGuide() throws Exception {
        IptvStore.importUrl(app,false,A,url->text(playlist("old")));
        String current="https://same.example/current.m3u";
        IptvGuide.Problem stale=assertThrows(IptvGuide.Problem.class,()->
                IptvProviders.replaceUrl(app,IptvProviders.PRIMARY,B,url->{
                    IptvStore.importUrl(app,false,current,ignored->text(playlist("current")));
                    IptvStore.toggle(app,"id:same");
                    IptvStore.importFile(app,true,text(xml("Current guide")));
                    return text(playlist("late"));
                },()->false));
        assertEquals(IptvGuide.Code.STALE,stale.code);
        assertEquals(1,IptvProviders.list(app).size());
        assertEquals(IptvProviders.PRIMARY,find("M3U").id);
        IptvStore.Snapshot result=IptvStore.readChecked(app);
        assertEquals(1,result.favorites.size());
        Channel c=result.favorites.get(0);
        assertEquals("id:same",c.id);
        assertTrue(c.url.endsWith("current"));
        assertEquals("Current guide",c.current(now).title);
    }

    @Test public void c3ExistingLegacyAddressRemainsRefreshableUntilConfirmedReplacement() throws Exception {
        IptvStore.importUrl(app,false,A,url->text(playlist("old")));
        IptvStore.toggle(app,"id:same");
        IptvStore.importFile(app,true,text(xml("Legacy")));
        assertEquals(IptvProviders.PRIMARY,find("M3U").id);
        assertThrows(IOException.class,()->IptvProviders.replaceUrl(app,IptvProviders.PRIMARY,B,
                ignored->text("not a playlist"),()->false));
        IptvProviders.refresh(app,IptvProviders.PRIMARY,url->{
            assertEquals(A,url);
            return text(playlist("old-updated"));
        },()->false);
        Channel c=IptvStore.readChecked(app).favorites.get(0);
        assertEquals("id:same",c.id);
        assertTrue(c.url.endsWith("old-updated"));
        assertEquals("Legacy",c.current(now).title);
        IptvProviders.replaceUrl(app,IptvProviders.PRIMARY,B,ignored->text(playlist(TWO)),()->false);
        String owner=find("M3U").id;
        assertTrue(owner.startsWith("p:"));
        assertTrue(IptvStore.readChecked(app).favorites.isEmpty());
        assertTrue(IptvStore.preview(app,owner+"id:same").url.endsWith(TWO));
        assertNull(IptvStore.preview(app,"id:same"));
        String data=new String(Files.readAllBytes(IptvStore.file(app).toPath()),StandardCharsets.ISO_8859_1);
        assertFalse(data.contains(TWO));
        assertFalse(data.contains("private-two"));
    }
}
