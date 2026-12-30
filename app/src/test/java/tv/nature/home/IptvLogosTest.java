package tv.nature.home;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayDeque;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class IptvLogosTest {
    private static final String ONE="https://i.imgur.com/4Ww7CsR.png";
    private static final String TWO="https://containercinema.b-cdn.net/ant-8e114372e7/antenna-channels/v1/eshe-svaty/picon.png";
    private static final String THREE="https://upload.wikimedia.org/wikipedia/commons/6/61/TV_6_HD_%E2%80%93_logo.png";

    @Test public void acceptsOnlyRecognisedPublicArtworkPaths() {
        for(String url:new String[]{ONE,TWO,THREE,"https://cdn2-static.ntv.ru:443/home/promo/24740/5minut_live.jpg"})
            assertTrue(url,IptvLogos.allowed(url));
        for(String url:new String[]{null,"","https://","https://i.imgur.com",ONE+"?token=redacted",ONE+"#fragment",
                "https://i.imgur.com/%2e%2e/a.png","https://i.imgur.com/skip.svg","http://i.imgur.com/a.png",
                "https://i.imgur.com:444/a.png","https://i.imgur.com:/a.png","https://x@i.imgur.com/a.png",
                "https://i.imgur.com@localhost/a.png","https://i.imgur.com.example.org/a.png",
                "https://i.imgur.com./a.png","https://i.imgur.com//evil.example/a.png",
                "https://127.0.0.1/a.png","https://[::1]/a.png","file:///tmp/x.png","https://i.imgur.com/a b.png"})
            assertFalse(url,IptvLogos.allowed(url));
    }

    @Test public void rejectsLocalPrivateAndReservedDnsResults() throws Exception {
        for(String ip:new String[]{"0.0.0.0","127.0.0.1","169.254.169.254","10.1.1.1","172.16.0.2",
                "192.168.3.2","100.64.1.1","224.0.0.1","192.0.2.1","198.18.0.1","203.0.113.7",
                "::1","fe80::1","fc00::3","fd70::1","2001:db8::1"})
            assertFalse(ip,IptvLogos.external(InetAddress.getByName(ip)));
        assertTrue(IptvLogos.external(InetAddress.getByName("8.8.8.8")));
        assertTrue(IptvLogos.external(InetAddress.getByName("2606:4700:4700::1111")));
    }

    private static Bitmap bitmap(int width,int height) {
        return Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
    }

    private static MediaResponse png(int width,int height) {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        Bitmap source=bitmap(width,height);
        assertTrue(source.compress(Bitmap.CompressFormat.PNG,100,bytes));
        source.recycle();
        return MediaResponse.buffered(bytes.toByteArray());
    }

    @Test public void samplesBeforeDisplayingAndRejectsOversizeOrBrokenFiles() throws Exception {
        Bitmap logo=IptvLogos.decode(png(1600,800));
        assertEquals(160,logo.getWidth());
        assertEquals(80,logo.getHeight());
        assertNull(IptvLogos.decode(png(2049,8)));
        assertNull(IptvLogos.decode(png(8,2049)));
        assertNull(IptvLogos.decode(MediaResponse.buffered(new byte[256*1024+1])));
        assertNull(IptvLogos.decode(MediaResponse.buffered(new byte[]{1,2,3})));
    }

    private final ArrayDeque<Runnable> jobs=new ArrayDeque<>();
    @Test public void stampedeLeavesOnlyLastChannelOnScreen() {
        Bitmap image=bitmap(16,12);
        IptvLogos.Loader loader=new IptvLogos.Loader(jobs::add,url->TWO.equals(url)?image:null);
        ImageView row=new ImageView(RuntimeEnvironment.getApplication());
        for(int i=0;i<100;i++)loader.bind(row,i==99?TWO:i%2==0?ONE:THREE);
        assertNull(row.getDrawable());
        while(jobs.size()>1){runNext();assertNull(row.getDrawable());}
        runNext();
        assertSame(image,((BitmapDrawable)row.getDrawable()).getBitmap());
    }

    private void runNext() {
        jobs.removeFirst().run();
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void reusedRowsCoalesceDownloadsAndIgnoreStaleResults() {
        Bitmap one=bitmap(16,12),two=bitmap(10,14);
        IptvLogos.Loader loader=new IptvLogos.Loader(jobs::add,url->ONE.equals(url)?one:two);
        ImageView row=new ImageView(RuntimeEnvironment.getApplication());
        ImageView copy=new ImageView(row.getContext());
        loader.bind(row,ONE);
        loader.bind(copy,ONE);
        assertEquals(1,jobs.size());
        loader.bind(row,TWO);
        runNext();
        assertEquals(View.GONE,row.getVisibility());
        assertEquals(View.VISIBLE,copy.getVisibility());
        assertSame(one,((BitmapDrawable)copy.getDrawable()).getBitmap());
        runNext();
        assertSame(two,((BitmapDrawable)row.getDrawable()).getBitmap());
        loader.bind(row,ONE);
        assertSame(one,((BitmapDrawable)row.getDrawable()).getBitmap());
        assertTrue(jobs.isEmpty());
        loader.bind(row,null);
        assertNull(row.getDrawable());
        assertEquals(View.GONE,row.getVisibility());
    }

    @Test public void rapidPagingSkipsOffscreenRowsAndBacksOffOnFailure() {
        IptvLogos.Loader loader=new IptvLogos.Loader(jobs::add,url->{
            if(TWO.equals(url)) throw new IOException();
            return bitmap(8,8);
        });
        ImageView row=new ImageView(RuntimeEnvironment.getApplication());
        loader.bind(row,"https://unknown.example/a.png");
        assertTrue(jobs.isEmpty());
        loader.bind(row,ONE);
        loader.bind(row,TWO);
        loader.bind(row,THREE);
        assertEquals(2,jobs.size());
        loader.bind(row,null);
        runNext();
        runNext();
        assertTrue(jobs.isEmpty());
        assertNull(row.getDrawable());
        loader.bind(row,TWO);
        assertTrue(jobs.isEmpty());
        assertEquals(View.GONE,row.getVisibility());
        loader.bind(row,THREE);
        runNext();
        assertEquals(View.VISIBLE,row.getVisibility());
        IptvLogos.unbind(row);
        assertEquals(View.GONE,row.getVisibility());
    }
}
