package tv.nature.home;

import android.app.Application;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
public class IptvAvailabilityTest {
    private Application app;
    private static final long NOW=1800000000;
    private static String row(String url,String state,long at){
        return "{\"id\":\""+IptvRatings.id(url)+"\",\"state\":\""+state+"\",\"checkedAt\":"+at+"}";
    }
    private static String feed(long now,String rows){
        return "{\"schemaVersion\":1,\"generatedAt\":"+now+",\"sources\":["+rows+"]}";
    }
    private static File write(File f,String data)throws IOException{
        Files.write(f.toPath(),data.getBytes(StandardCharsets.UTF_8));return f;
    }
    private Map<String,Long> parse(String json)throws IOException{
        return IptvAvailability.parse(write(new File(app.getCacheDir(),"health.json"),json),NOW);
    }
    @Before public void setup()throws Exception{
        app=RuntimeEnvironment.getApplication();
        IptvStore.clear(app);
        IptvRatings.setEnabled(app,true);
        IptvFallback.setEnabled(app,true);
    }
    @Test public void strictPublicContractAndExpiry()throws Exception{
        String up=row("a","up",NOW),down=row("b","down",NOW-1);
        assertEquals(2,parse(feed(NOW,up+","+down)).size());
        assertTrue(parse(feed(NOW,row("c","up",NOW-900))).isEmpty());
        assertTrue(parse(feed(NOW,"")).isEmpty());
        for(String invalid:List.of(feed(NOW,up+","+up),feed(NOW,up.replace("up","maybe")),
                feed(NOW,up.replace("checkedAt","unknown")),feed(NOW,row("a","down",NOW+1)),
                feed(NOW-900,""),feed(NOW+121,""),feed(NOW,up).replace(":1,",":2,"),
                feed(NOW,up).replace(IptvRatings.id("a"),"secret"),feed(NOW,"")+"{}",
                feed(NOW,up).replace("1800000000","\"1800000000\""))){
            assertThrows(IOException.class,()->parse(invalid));
        }
    }

    private List<IptvStore.Channel> catalog(String source)throws Exception{
        StringBuilder text=new StringBuilder("#EXTM3U\n");
        for(int i=1;i<=12;i++)text.append("#EXTINF:-1 tvg-id=\"x").append(i)
                .append("\",Test ").append(i).append("\nhttps://news.example/").append(i).append(".m3u8\n");
        IptvStore.importUrl(app,false,source,url->new ByteArrayInputStream(text.toString().getBytes(StandardCharsets.UTF_8)));
        return IptvStore.page(app,"","","",false,false,0,20).items;
    }
    private IptvStore.Page working(int offset)throws IOException{
        return IptvStore.page(app,"","","",false,false,false,offset,5,"",false,true);
    }
    @Test public void freshSingleSourceLocalOverrideAndRevocation()throws Exception{
        List<IptvStore.Channel> items=catalog(IptvRatings.DROP_TV);
        IptvStore.Channel a=items.get(0),b=items.get(11);
        IptvStore.Snapshot s=IptvStore.readChecked(app);
        long now=System.currentTimeMillis()/1000;
        IptvAvailability.refresh(app,s,f->write(f,feed(now,row(a.url,"up",now)+","+row(b.url,"down",now))));
        assertTrue(IptvAvailability.available());
        assertEquals(1,IptvAvailability.state(a.id));
        assertEquals(-1,IptvAvailability.state(b.id));
        assertEquals(0,IptvAvailability.state(items.get(1).id));
        IptvAvailability.refresh(app,s,f->fail("poll throttled"));
        IptvAvailability.observe(a.id,false,IptvStore.revision());
        assertEquals(-1,IptvAvailability.state(a.id));
        assertEquals(0,working(0).total);
        IptvRatings.setEnabled(app,false);
        assertFalse(IptvAvailability.available());
        assertEquals(0,IptvAvailability.state(b.id));
        IptvAvailability.refresh(app,s,f->fail("opt out"));
        ShadowSystemClock.advanceBy(Duration.ofMinutes(16));
        assertEquals(0,IptvAvailability.state(a.id));
    }
    @Test public void largeEvidenceSetsKeepUnknownChannelsAndPageCounts()throws Exception{
        List<IptvStore.Channel> items=catalog(IptvRatings.DROP_TV);
        for(int i=0;i<405;i++)IptvAvailability.observe("irrelevant-"+i,false,IptvStore.revision());
        IptvAvailability.observe(items.get(1).id,false,IptvStore.revision());
        IptvStore.Page page=IptvStore.page(app,"","","",true,false,10,5);
        assertEquals(11,page.total);
        assertEquals(1,page.items.size());
        assertEquals(items.get(11).id,page.items.get(0).id);
    }

    @Test public void primaryOutageDoesNotHideAnUntestedBackup()throws Exception{
        String text="#EXTM3U\n#EXTINF:-1 tvg-country=RU,Test 1\nhttps://first.example/live.m3u8\n"+
                "#EXTINF:-1 tvg-country=RU,Test 1\nhttps://other.example/live.m3u8\n";
        IptvStore.importUrl(app,false,IptvRatings.DROP_TV,
                url->new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
        IptvStore.Page all=IptvStore.page(app,"","","",false,false,0,5);
        long now=System.currentTimeMillis()/1000;
        IptvAvailability.refresh(app,IptvStore.readChecked(app),f->write(f,feed(now,row(all.items.get(0).url,"down",now))));
        assertEquals(all.total,IptvStore.page(app,"","","",true,false,0,5).total);
    }

    @Test public void optionalNegativeFeedFiltersBeforePaginationAndExpires()throws Exception{
        List<IptvStore.Channel> items=catalog(IptvRatings.DROP_TV);
        IptvStore.Channel first=items.get(0);
        long now=System.currentTimeMillis()/1000;
        IptvAvailability.refresh(app,IptvStore.readChecked(app),f->write(f,feed(now,row(first.url,"down",now))));
        IptvStore.Page page=IptvStore.page(app,"","","",true,false,0,5);
        assertEquals(11,page.total);
        assertEquals(5,page.items.size());
        assertEquals(items.get(1).id,page.items.get(0).id);
        assertEquals(12,IptvStore.page(app,"","","",false,false,0,5).total);
        IptvAvailability.observe(first.id,true,IptvStore.revision());
        assertEquals(12,IptvStore.page(app,"","","",true,false,0,5).total);
        IptvAvailability.observe(first.id,false,IptvStore.revision());
        ShadowSystemClock.advanceBy(Duration.ofMinutes(16));
        assertEquals(12,IptvStore.page(app,"","","",true,false,0,5).total);
    }
    @Test public void neverPublishPrivateListAndDropLateResults()throws Exception{
        List<IptvStore.Channel> items=catalog("https://news.example/private");
        IptvAvailability.refresh(app,IptvStore.readChecked(app),f->fail("private"));
        long revision=IptvStore.revision();
        IptvStore.clear(app);
        IptvAvailability.observe(items.get(0).id,true,revision);
        assertTrue(IptvAvailability.working().isEmpty());
    }
    @Test public void positiveFilterBeforePaginationAndWarningRecovery()throws Exception{
        List<IptvStore.Channel> items=catalog(IptvRatings.DROP_TV);
        assertEquals(0,working(0).total);
        long revision=IptvStore.revision();
        for(int i=0;i<3;i++)IptvAvailability.observe(items.get(i).id,false,revision);
        assertTrue(IptvAvailability.warning(app,items,null).contains("news.example"));
        assertTrue(IptvAvailability.warning(app,items,items.get(0).id).contains("news.example"));
        assertEquals("",IptvAvailability.warning(app,items,items.get(11).id));
        for(int i=5;i<items.size();i++)IptvAvailability.observe(items.get(i).id,true,revision);
        assertEquals("",IptvAvailability.warning(app,items,null));
        assertEquals(7,working(0).total);
        assertEquals(items.get(5).id,working(0).items.get(0).id);
        assertEquals(2,working(5).items.size());
        assertEquals(items.get(11).id,working(5).items.get(1).id);
        assertEquals(12,IptvStore.page(app,"","","",false,false,0,20).total);
        IptvStore.toggle(app,items.get(6).id);
        assertEquals(1,IptvStore.page(app,"","","",false,true,false,0,5,"",false,true).total);
    }
}
