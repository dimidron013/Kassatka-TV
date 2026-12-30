package tv.nature.home;

import android.app.Application;
import java.io.IOException;
import java.io.InputStream;
import java.security.KeyStore;
import java.time.Instant;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import tv.nature.home.IptvStore.Channel;
import tv.nature.home.IptvStore.Program;
import tv.nature.home.IptvXtream.Status;
import static org.junit.Assert.*;
import static tv.nature.home.IptvParserTest.text;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class)
public class IptvAccountTest {
    private static final String BASE="https://provider.test/api";
    private static final String AUTH="{\"user_info\":{\"auth\":1,\"status\":\"Active\",\"exp_date\":null}}";
    private static final String CHANNELS="[{\"name\":\"Demo\",\"stream_id\":42,\"category_id\":3,"+
            "\"epg_channel_id\":\"demo\",\"tv_archive\":1,\"tv_archive_duration\":\"3\","+
            "\"direct_source\":\"http://other.test/\",\"stream_icon\":\"https://other.test/x?token=something\"}]";
    private int queries;
    private Application app;
    private String account;
    private final long now=Instant.parse("2026-01-03T14:00:00Z").toEpochMilli();
    private final Program movie=new Program("Demo",now-3600000,now-59000);

    @Before public void init()throws Exception{
        KeyStore keys=KeyStore.getInstance("JCEKS");
        keys.load(null,null);
        IptvSecrets.testKeys(keys);
        app=RuntimeEnvironment.getApplication();
        IptvStore.clear(app);
        account=IptvXtream.account(BASE+"/","sample user","dummy+pass");
    }
    @After public void close(){IptvSecrets.testKeys(null);}

    private InputStream provider(String url){
        assertTrue(url.startsWith(BASE+"/player_api.php?username=sample%20user&password=dummy%2Bpass"));
        queries++;
        if(url.endsWith("get_live_streams"))return text(CHANNELS);
        if(url.endsWith("get_live_categories"))return text("[{\"category_id\":3,\"category_name\":\"Shows\"}]");
        return text(AUTH);
    }

    @Test public void xtreamProtectedCatalogueAndReplayStayOnOwner()throws Exception{
        IptvProviders.addUrl(app,"Test",account,this::provider,()->false);
        assertEquals(3,queries);
        IptvProviders.Entry entry=IptvProviders.list(app).get(0);
        assertEquals("Xtream",entry.type);
        Channel c=IptvStore.preview(app,entry.id+"id:demo");
        assertNotNull(c);
        assertEquals(BASE+"/live/sample%20user/dummy%2Bpass/42.m3u8",c.url);
        assertEquals("Shows",c.group);
        assertTrue(c.logo.isEmpty());
        assertEquals(3,IptvArchive.days(c));
        assertEquals(BASE+"/timeshift/sample%20user/dummy%2Bpass/60/2026-01-03:13-00/42.m3u8",
                IptvArchive.url(c,movie,now));
        assertNull(IptvArchive.url(c,movie,now+3*86400000L));
        assertEquals(BASE+"/xmltv.php?username=sample%20user&password=dummy%2Bpass",IptvXtream.xml(account));
        IptvXtream.Problem problem=assertThrows(IptvXtream.Problem.class,()->IptvProviders.replaceUrl(app,entry.id,
                IptvXtream.account(BASE,"new","bad"),url->text("{\"user_info\":{\"auth\":0}}"),()->false));
        assertEquals(Status.AUTH,problem.status);
        assertEquals(c.url,IptvStore.preview(app,c.id).url);
        String protectedValue=IptvSecrets.protect(entry.id,account);
        assertFalse(protectedValue.contains(account));
        IptvProviders.remove(app,entry.id);
        assertThrows(IptvSecrets.Locked.class,()->IptvSecrets.reveal(entry.id,protectedValue));
        assertTrue(IptvProviders.list(app).isEmpty());
    }

    @Test public void guideHintsAreAccountScopedAndNeverLoadedImplicitly()throws Exception{
        String m="#EXTM3U x-tvg-url=\"https://guide.test/one?token=fake\"\n"+
                "#EXTINF:-1 tvg-id=\"one\",Demo\n"+BASE+"/tv.m3u8\n";
        IptvProviders.addUrl(app,"Example",BASE+"/playlist",url->{assertEquals(BASE+"/playlist",url);return text(m);},()->false);
        IptvProviders.Entry entry=IptvProviders.list(app).get(0);
        assertTrue(entry.offersGuide);
        IptvGuideLinks links=IptvGuideLinks.subscription(app,entry);
        assertTrue(links.ask);
        assertEquals("1 · guide.test",links.label(0));
        assertTrue(IptvGuideLinks.read(app).addresses.isEmpty());
        links.later(app);
        assertFalse(IptvGuideLinks.subscription(app,entry).ask);
        try(android.database.sqlite.SQLiteDatabase db=IptvStore.open(app)){
            assertFalse(IptvCatalog.get(db,entry.id+"epg_candidates").contains("fake"));
        }
        IptvProviders.enabled(app,entry.id,false);
        assertThrows(IOException.class,()->links.connect(app,0,url->{throw new AssertionError();},()->false,false));
        IptvProviders.remove(app,entry.id);
        try(android.database.sqlite.SQLiteDatabase db=IptvStore.open(app)){
            assertTrue(IptvCatalog.get(db,entry.id+"epg_candidates").isEmpty());
        }
    }

    private void error(Status expected,IptvStore.Download download){
        IptvXtream.Problem e=assertThrows(IptvXtream.Problem.class,()->
                IptvXtream.playlist(account,download,()->expected==Status.CANCELLED));
        assertEquals(expected,e.status);
        assertEquals(expected.name(),e.getMessage());
        assertNull(e.getCause());
    }
    @Test public void malformedExpiredAndInterruptedResponsesDoNotLeakDetails(){
        error(Status.AUTH,url->text("{\"user_info\":{\"auth\":0}}"));
        error(Status.EXPIRED,url->text("{\"user_info\":{\"auth\":1,\"exp_date\":1}}"));
        error(Status.FORMAT,url->text("{\"other\":\"bad\"}"));
        error(Status.FORMAT,url->text("["));
        error(Status.FORMAT,url->text(url.contains("&action=")?"[]":AUTH));
        error(Status.FORMAT,url->url.endsWith("streams")?text("[{\"name\":\"x\",\"stream_id\":\"../1\"}]"):provider(url));
        error(Status.FORMAT,url->url.endsWith("streams")?text(CHANNELS+"{}"):provider(url));
        error(Status.NETWORK,url->{throw new IOException(url);});
        error(Status.CANCELLED,url->{throw new AssertionError();});
        for(String base:new String[]{"http://provider.test","https://provider.test?foo=1","bad"})
            assertThrows(IptvXtream.Problem.class,()->IptvXtream.account(base,"name","secret"));
        for(String pwd:new String[]{"","..","a/b","\n","\\"})
            assertThrows(IptvXtream.Problem.class,()->IptvXtream.account(BASE,"user",pwd));
        assertThrows(IptvXtream.Problem.class,()->IptvXtream.xml("xtream:bad*"));
    }

    @Test public void m3uHeaderAndOverridesRoundTripThroughCatalogue()throws Exception{
        String m="#EXTM3U catchup=\"append\" tvg-rec=\"8\" catchup-source=\"?from={utc}&len={duration}\"\n"+
                "#EXTINF:-1 tvg-id=\"one\",Demo\n"+BASE+"/tv.m3u8?v=1\n"+
                "#EXTINF:-1 tvg-id=\"two\" catchup=\"default\" catchup-days=\"2\" "+
                "catchup-source=\"/watch/{utc}/{duration}\",Two\n"+BASE+"/b\n";
        IptvStore.importFile(app,false,text(m));
        Channel a=IptvStore.preview(app,"id:one"),b=IptvStore.preview(app,"id:two");
        assertEquals(7,IptvArchive.days(a));
        assertEquals(2,IptvArchive.days(b));
        assertEquals(a.url+"&from="+movie.start/1000+"&len=3541",IptvArchive.url(a,movie,now));
        assertEquals("https://provider.test/watch/"+movie.start/1000+"/3541",IptvArchive.url(b,movie,now));
        assertEquals("https://provider.test/watch/"+movie.start/1000+"/60",IptvArchive.url(b,movie,movie.start+60000));
        assertFalse(IptvArchive.available(b,movie,movie.start));
        assertFalse(IptvArchive.available(a,new Program("Demo",now-2000,now-3000),now));
        assertFalse(IptvArchive.available(a,null,movie.start));
        assertFalse(IptvArchive.available(null,movie,now));
        for(String rule:new String[]{"","2xc","2+/{utc}/{duration}","2+?x={utc}&y={bad}",
                "2=https://other.test/{utc}/{duration}","2=http://provider.test/{utc}/{duration}",
                "2=/{utc}/{duration}/{bad}","2=/../[/{utc}/{duration}","2=/x/{utc}/$/{duration}"}){
            assertNull(rule,IptvArchive.url(a.withArchive(rule),movie,now));
        }
    }
}
