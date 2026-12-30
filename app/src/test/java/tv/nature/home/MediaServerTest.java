package tv.nature.home;

import android.app.Application;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.getField;
import static tv.nature.home.MediaServer.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MediaServerTest {
    Application app;
    SettingsTestActivity screen;
    LinearLayout rows;

    @Before public void init() {
        app=RuntimeEnvironment.getApplication();
        app.getSharedPreferences("media_servers",0).edit().clear().commit();
    }

    void install(String pkg) {
        PackageInfo info=new PackageInfo();
        info.packageName=pkg;
        info.applicationInfo=new ApplicationInfo();
        info.applicationInfo.packageName=pkg;
        info.applicationInfo.enabled=true;
        shadowOf(app.getPackageManager()).installPackage(info);
    }

    void open() {
        screen=Robolectric.buildActivity(SettingsTestActivity.class).setup().get();
        rows=getField(screen.panel,"options");
        rows.getChildAt(0).performClick();
        rows=getField(screen.panel,"options");
        for (int i=0;i<rows.getChildCount();i++) {
            View row=rows.getChildAt(i);
            if (row instanceof TextView && "Продолжить просмотр".contentEquals(((TextView)row).getText())) {
                row.performClick();
                return;
            }
        }
        fail("No resume menu");
    }

    @Test public void noClients() {
        open();
        assertNull(rows.findViewWithTag(EMBY));
        assertNull(rows.findViewWithTag(TORR));
    }

    @Test public void lampaWithoutPlayer() {
        install(LampaChannels.PACKAGE);
        open();
        assertNull(rows.findViewWithTag(EMBY));
        rows.findViewWithTag(TORR).performClick();
        ((EditText)rows.getChildAt(0)).setText("10.2.3.4");
        rows.getChildAt(1).performClick();
        assertEquals("http://10.2.3.4:8090",TORR.origin(app));
        assertEquals(TORR,rows.findFocus().getTag());
        assertFalse(TorrResume.configured(app));
        install(TorrResume.PLAYER);
        assertTrue(TorrResume.configured(app));
        open();
        rows.findViewWithTag(TORR).performClick();
        EditText field=(EditText)rows.getChildAt(0);
        assertEquals(TORR.origin(app),field.getText().toString());
        field.setText("http://example.org");
        rows.getChildAt(1).performClick();
        assertSame(field,rows.getChildAt(0));
        assertEquals("http://10.2.3.4:8090",TORR.origin(app));
        rows.getChildAt(2).performClick();
        assertEquals("",TORR.origin(app));
    }

    @Test public void embyOnly() throws Exception {
        install(EmbyResume.CLIENT);
        open();
        assertNull(rows.findViewWithTag(TORR));
        rows.findViewWithTag(EMBY).performClick();
        ((EditText)rows.getChildAt(0)).setText("HTTPS://MEDIA.EXAMPLE.ORG:443/");
        rows.getChildAt(1).performClick();
        for (int i=0;i<100 && rows.findViewWithTag(EMBY)==null;i++) {
            Thread.sleep(10);
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertEquals("https://media.example.org",EMBY.origin(app));
        assertEquals(EMBY,rows.findFocus().getTag());
        assertFalse(new EmbyServer(app).connected());
        rows.findViewWithTag(EMBY).performClick();
        rows.getChildAt(2).performClick();
        assertTrue(rows.getChildAt(0) instanceof EditText);
        screen.onBackPressed();
        assertEquals("https://media.example.org",((EditText)rows.getChildAt(0)).getText().toString());
        screen.onBackPressed();
        assertEquals(EMBY,rows.findFocus().getTag());
    }

    @Test public void finishServers() throws Exception {
        install(EmbyResume.CLIENT);
        install(LampaChannels.PACKAGE);
        EMBY.save(app,"https://media.example.org");
        open();
        rows.findViewWithTag(TORR).performClick();
        ((EditText)rows.getChildAt(0)).setText("demo.invalid/path");
        rows.getChildAt(1).performClick();
        serverShot("torr");
        screen.onBackPressed();
        rows.findViewWithTag(EMBY).performClick();
        serverShot("server");
        rows.getChildAt(2).performClick();
        ((EditText)rows.getChildAt(0)).setText("demo");
        ((EditText)rows.getChildAt(1)).setText("demo");
        rows.getChildAt(1).requestFocusFromTouch();
        serverShot("login");
        screen.onBackPressed();
        assertEquals("https://media.example.org",((EditText)rows.getChildAt(0)).getText().toString());
    }

    private void serverShot(String name) throws Exception {
        shadowOf(Looper.getMainLooper()).idleFor(500,java.util.concurrent.TimeUnit.MILLISECONDS);
        IptvAirMenuTest.frame(screen.getWindow().getDecorView(),"finish-"+name);
    }

    @Test public void bothRows() throws Exception {
        install(EmbyResume.CLIENT);
        install(LampaChannels.PACKAGE);
        open();
        rows.findViewWithTag(TORR).requestFocusFromTouch();
        shadowOf(Looper.getMainLooper()).idle();
        View root=screen.getWindow().getDecorView();
        Bitmap frame=Bitmap.createBitmap(root.getWidth(),root.getHeight(),Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(frame));
        try (FileOutputStream out=new FileOutputStream(new File(System.getProperty("tv.previews"),"servers.png"))) {
            frame.compress(Bitmap.CompressFormat.PNG,100,out);
        }
    }

    @Test public void addresses() {
        assertEquals("http://10.0.0.2:8096",EMBY.normalize(" 10.0.0.2 "));
        assertEquals("http://172.31.0.9:4321",TORR.normalize("172.31.0.9:4321/"));
        assertEquals("https://demo.example.org",TORR.normalize("demo.example.org"));
        for (String invalid:new String[]{"","http://example.org","ftp://10.1.1.1","https://u:p@a.org",
                "https://a.org/abc","http://172.32.0.1","http://10.1.1.1:0","10.0.0.1:65536",
                "localhost:","https://a.org?q","https://a.org#abc","http://010.0.0.1"})
            assertNull(invalid,EMBY.normalize(invalid));
        assertThrows(IOException.class,()->MediaResponse.open("http://10.0.0.1","http://10.0.0.10/",null,50,50));
        assertThrows(IOException.class,()->MediaResponse.open("http://example.org","http://example.org/",null,50,50));
        assertThrows(IOException.class,()->MediaResponse.open("https://a.org","https://b.org/",null,50,50,"X-Test","1"));
    }

    @Test public void cancelledArtRequestDoesNotConnectToAnotherSource() throws Exception {
        try (ServerSocket server=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))) {
            String origin="http://127.0.0.1:"+server.getLocalPort();
            Thread.currentThread().interrupt();
            try {
                IOException error=assertThrows(IOException.class,
                        ()->MediaResponse.open(origin,origin+"/poster.jpg",null,100,100));
                assertEquals(InterruptedIOException.class,error.getClass());
                assertTrue(Thread.currentThread().isInterrupted());
            } finally {Thread.interrupted();}
            server.setSoTimeout(50);
            assertThrows(SocketTimeoutException.class,server::accept);
        }
    }

    @Test public void embyPosterOnConfiguredServerOnly() throws Exception {
        install(EmbyResume.CLIENT);
        try (ServerSocket server=new ServerSocket(0,2,InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(3500);
            String origin="http://127.0.0.1:"+server.getLocalPort();
            WatchNext.Item card=new WatchNext.Item("1",EmbyResume.CLIENT,"Emby",null,"Video",
                    origin+"/emby/Items/13/Images/Thumb?Size=100",null,null);
            assertNull(WatchNext.cover(app,card));
            EMBY.save(app,origin);
            ByteArrayOutputStream png=new ByteArrayOutputStream();
            Bitmap.createBitmap(12,9,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG,100,png);
            FutureTask<String> observed=new FutureTask<>(()->{
                String path=null;
                for (int i=0;i<2;i++) try (Socket client=server.accept()) {
                    client.setSoTimeout(2000);
                    BufferedReader in=new BufferedReader(new InputStreamReader(client.getInputStream(),StandardCharsets.UTF_8));
                    path=in.readLine();
                    while (!in.readLine().isEmpty()) { }
                    String response=i==0?"404 Not Found\r\nContent-Length: 0":"200 OK\r\nContent-Length: "+png.size();
                    client.getOutputStream().write(("HTTP/1.1 "+response+"\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    if (i==1) png.writeTo(client.getOutputStream());
                }
                return path;
            });
            new Thread(observed).start();
            Bitmap cover=WatchNext.cover(app,card);
            assertTrue(observed.get(4,TimeUnit.SECONDS).startsWith("GET /emby/Items/13/Images/Primary?MaxWidth="));
            assertNotNull(cover);
            assertEquals(12,cover.getWidth());
        }
    }

    @Test @Config(sdk={28,34}) public void localTransport() throws Exception {
        try (ServerSocket server=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))) {
            String origin="http://127.0.0.1:"+server.getLocalPort();
            for (boolean post:new boolean[]{false,true}) {
                FutureTask<String> observed=new FutureTask<>(()->{
                    try (Socket client=server.accept()) {
                        client.setSoTimeout(2000);
                        BufferedReader in=new BufferedReader(new InputStreamReader(client.getInputStream(),StandardCharsets.UTF_8));
                        String start=in.readLine();
                        while (!in.readLine().isEmpty()) { }
                        if (post) start+=(char)in.read()+""+(char)in.read();
                        String reply=post?"HTTP/1.1 302 Found\r\nLocation: https://example.org/\r\nContent-Length: 0\r\n\r\n"
                                :"HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n2\r\nOK\r\n0\r\n\r\n";
                        client.getOutputStream().write(reply.getBytes(StandardCharsets.US_ASCII));
                        return start;
                    }
                });
                new Thread(observed).start();
                try (MediaResponse r=MediaResponse.open(origin,origin+"/page?a=1",post?new byte[]{123,125}:null,2000,2000)) {
                    assertEquals(post?302:200,r.status);
                    if (!post) assertEquals("OK",new String(r.stream.readAllBytes(),StandardCharsets.UTF_8));
                    assertEquals(post?"POST /page?a=1 HTTP/1.1{}":"GET /page?a=1 HTTP/1.1",observed.get(2,TimeUnit.SECONDS));
                }
            }
        }
    }
}
