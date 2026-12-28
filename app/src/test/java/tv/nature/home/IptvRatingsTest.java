package tv.nature.home;

import android.app.Application;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.cert.Certificate;
import java.util.List;
import javax.net.ssl.HttpsURLConnection;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
public class IptvRatingsTest {
    private static final String A="https://example.org/live/main.m3u8", B="https://example.org/live/backup.m3u8";
    private static final String PAIR=row(A,25,4)+","+row(B,100,4);
    private final long now=System.currentTimeMillis()/1000;
    private Application app;
    private File input;

    @Before public void setup() {
        app=RuntimeEnvironment.getApplication();
        input=new File(app.getCacheDir(),"input.json");
        IptvFallback.setEnabled(app,false);
        IptvFallback.setEnabled(app,true);
    }

    private static String row(String url,int score,int samples) {
        return "{\"id\":\""+IptvRatings.id(url)+"\",\"score\":"+score+",\"samples\":"+samples+"}";
    }
    private static String json(long time,String rows) {
        return "{\"schemaVersion\":1,\"generatedAt\":"+time+",\"sources\":["+rows+"]}";
    }
    private static IptvStore.Snapshot snapshot(boolean supported,String a,String b) {
        IptvStore.Channel c=new IptvStore.Channel("example","Live",a,"","","","",false,List.of(),
                b.isEmpty()?List.of():List.of(b));
        return new IptvStore.Snapshot(1,List.of(c),false,true,false,supported);
    }
    private static void write(File to,String data) throws IOException {
        Files.write(to.toPath(),data.getBytes(StandardCharsets.UTF_8));
    }
    private IptvRatings.Feed parse(String data) throws IOException {
        write(input,data);
        return IptvRatings.parse(input,snapshot(true,A,B).favorites,now);
    }
    @Test public void stableIdsAndMinimumEvidenceForBothSources() throws Exception {
        assertEquals("8c89107f2d225d8e88d3eb38008325d3fad0a2b6adc2c3c2fbaa2ff1249ba21d",IptvRatings.id(A));
        assertEquals("9b6b33624008c522fc70487bb995fba76145cf208fdc941866f7d9a281f12504",IptvRatings.id(B));
        assertEquals(2,parse(json(now,PAIR+","+row("https://example.org/other",0,3))).scores.size());
        assertTrue(parse(json(now,row(B,100,4))).scores.isEmpty());
        assertTrue(parse(json(now,row(A,10,2)+","+row(B,100,3))).scores.isEmpty());
        assertTrue(parse(json(now,row(A,10,3)+","+row(B,100,1))).scores.isEmpty());
        assertEquals(2,parse(json(now+300,row(A,0,3)+","+row(B,100,3))).scores.size());
    }
    @Test public void rejectMalformedStaleFutureAndAmbiguousFiles() {
        String ok=json(now,PAIR);
        for(String bad:List.of("", "{}",ok+"{}",ok.substring(0,ok.length()-1),
                json(now-86400,PAIR),json(now+301,PAIR),json(now,PAIR+","+row(A,22,4)),
                json(now,row(A,101,4)),json(now,row(A,20,0)),json(now,row(A,20,10081)),
                ok.replace("25,","25.0,"),ok.replace(":25,",":\"25\","),
                ok.replace("\"score\":25","\"score\":20,\"score\":25"),
                ok.replace("\"id\":","\"extra\":1,\"id\":"),ok.replace("8c8910","ABCDEF"),
                ok.replace("Version\":1","Version\":2"),ok.replace("Version\":1","Version\":1,\"schemaVersion\":1"))) {
            assertThrows(bad,IOException.class,()->parse(bad));
        }
    }
    @Test public void privateListsSingleStreamsAndOptOutNeverFetch() {
        assertEquals("ffc1b2c0a589513c7844889ba55d51f5f840a357ab46710048f91ae3559472bc",
                IptvRatings.id(IptvRatings.DROP_TV));
        assertTrue(IptvRatings.supports(IptvRatings.DROP_TV));
        assertFalse(IptvRatings.supports(IptvRatings.DROP_TV+"?other"));
        assertFalse(IptvRatings.supports(""));
        assertFalse(IptvRatings.supports("https://example.org/private.m3u"));
        IptvRatings.Download never=file->fail("must not send a request");
        for(IptvStore.Snapshot s:List.of(snapshot(false,A,B),snapshot(true,A,""),
                snapshot(true,A+"?user=test",B),snapshot(true,A,B+"?token=test"),
                snapshot(true,A,"https://192.168.1.1/channel"),snapshot(true,A,"https://example.org:9000/a"))) {
            IptvRatings.refresh(app,s,never,now);
        }
        IptvRatings.setEnabled(app,false);
        IptvRatings.refresh(app,snapshot(true,A,B),never,now);
        IptvRatings.setEnabled(app,true);
        IptvFallback.setEnabled(app,false);
        IptvRatings.refresh(app,snapshot(true,A,B),never,now);
    }
    @Test public void activeFeedRoutesPlaybackSurvivesFailureAndCanBeRevoked() {
        IptvStore.Snapshot s=snapshot(true,A,B);
        IptvStore.Channel c=s.favorites.get(0);
        IptvRatings.Download never=file->fail("throttle");
        IptvRatings.refresh(app,s,f->write(f,json(now-100,PAIR)),now);
        assertTrue(IptvRatings.available());
        assertEquals(B,new IptvFallback(c,true,true).url());
        assertEquals(A,new IptvFallback(c,true,false).url());
        IptvRatings.refresh(app,snapshot(true,A,B),never,now+3599);
        assertEquals(100,IptvRatings.score(B));
        IptvRatings.refresh(app,s,f->write(f,"broken"),now+3600);
        IptvRatings.refresh(app,s,never,now+4499);
        IptvRatings.refresh(app,s,f->write(f,json(now-101,"")),now+4500);
        IptvRatings.refresh(app,snapshot(true,A,B),never,now+4501);
        assertEquals(25,IptvRatings.score(A));
        IptvRatings.refresh(app,s,f->write(f,json(now,"")),now+5400);
        assertFalse(IptvRatings.available());
        assertEquals(A,new IptvFallback(c,true,true).url());
    }
    @Test public void publicRequestUsesStrictTransportAndNoRedirect() throws Exception {
        assertEquals("https://download.kassatka.online/Kassatka-TV/iptv/ratings-v1.json",IptvRatings.ENDPOINT);
        byte[] bytes=json(now,PAIR).getBytes(StandardCharsets.UTF_8);
        class Reply extends HttpsURLConnection {
            int status=200;
            long length=bytes.length;
            boolean closed;
            Reply() throws IOException {super(new URL(IptvRatings.ENDPOINT));}
            public void disconnect(){closed=true;}
            public boolean usingProxy(){return false;}
            public void connect(){}
            public String getCipherSuite(){return null;}
            public Certificate[] getLocalCertificates(){return null;}
            public Certificate[] getServerCertificates(){return null;}
            public int getResponseCode(){return status;}
            public long getContentLengthLong(){return length;}
            public InputStream getInputStream(){
                assertEquals(200,status);
                assertFalse(getInstanceFollowRedirects());
                assertEquals("identity",getRequestProperty("Accept-Encoding"));
                return new ByteArrayInputStream(bytes);
            }
        }
        Reply ok=new Reply();
        IptvRatings.download(ok,input);
        assertTrue(ok.closed);
        assertArrayEquals(bytes,Files.readAllBytes(input.toPath()));
        for(int code:new int[]{302,404,503}) {
            Reply bad=new Reply();
            bad.status=code;
            assertThrows(IOException.class,()->IptvRatings.download(bad,input));
            assertTrue(bad.closed);
        }
        for(long length:new long[]{bytes.length+1,4194305}) {
            Reply bad=new Reply();
            bad.length=length;
            assertThrows(IOException.class,()->IptvRatings.download(bad,input));
            assertTrue(bad.closed);
        }
    }
}
