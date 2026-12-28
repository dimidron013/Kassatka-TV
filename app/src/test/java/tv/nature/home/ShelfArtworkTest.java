package tv.nature.home;

import android.app.Application;
import android.content.ComponentCallbacks2;
import android.graphics.Bitmap;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.InputStream;
import java.util.concurrent.ThreadPoolExecutor;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ShelfArtworkTest {
    private static Bitmap bitmap(int width,int height) {
        return Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
    }

    private static byte[] png(int width,int height) {
        Bitmap source=bitmap(width,height);
        ByteArrayOutputStream encoded=new ByteArrayOutputStream();
        assertTrue(source.compress(Bitmap.CompressFormat.PNG,100,encoded));
        source.recycle();
        return encoded.toByteArray();
    }

    private static MediaResponse streamed(byte[] png,long declared) {
        InputStream input=new ByteArrayInputStream(png);
        return callConstructor(MediaResponse.class,ClassParameter.from(int.class,200),
                ClassParameter.from(long.class,declared),ClassParameter.from(InputStream.class,input),
                ClassParameter.from(Closeable.class,input));
    }

    @Test public void decodesForCardWithBoundsAndWithoutEnlarging() throws Exception {
        byte[] wide=png(1920,1080);
        Bitmap image=ShelfArtwork.decode(MediaResponse.buffered(wide),wide.length,8192,8192,480,270,false);
        assertEquals(480,image.getWidth());
        assertEquals(270,image.getHeight());
        Bitmap poster=ShelfArtwork.decode(streamed(png(600,900),-1),524288,8192,8192,480,270,true);
        assertEquals(180,poster.getWidth());
        assertEquals(270,poster.getHeight());
        assertEquals(12,ShelfArtwork.decode(MediaResponse.buffered(png(12,9)),524288,
                1024,800,500,300,true).getWidth());
        assertNull(ShelfArtwork.decode(MediaResponse.buffered(wide),wide.length,1024,800,500,300,true));
        assertNull(ShelfArtwork.decode(streamed(wide,-1),wide.length-1,8192,8192,480,270,false));
        assertNull(ShelfArtwork.decode(streamed(wide,wide.length+1),wide.length+1,8192,8192,480,270,false));
        assertNull(ShelfArtwork.decode(streamed(wide,wide.length-1),wide.length,8192,8192,480,270,false));
    }

    @Test public void limitedByBytesWithoutRecyclingVisibleArt() {
        ShelfArtwork cache=new ShelfArtwork();
        Object first=new Object();
        Bitmap visible=bitmap(512,512);
        cache.put(cache.epoch(),first,visible);
        assertSame(visible,cache.get(first));
        for(int i=0;i<4;i++) cache.put(cache.epoch(),new Object(),bitmap(512,512));
        assertNull(cache.get(first));
        assertFalse(visible.isRecycled());
    }

    @Test public void providerRebindAndTrimInvalidateLateResults() {
        ResumeShelf shelf=new ResumeShelf(RuntimeEnvironment.getApplication(),()->{});
        ShelfArtwork cache=getField(shelf,"artwork");
        ThreadPoolExecutor pool=getField(shelf,"images");
        try {
            WatchNext.Item a=new WatchNext.Item("1","section","Film","https://example.org/a",null,null);
            WatchNext.Item b=new WatchNext.Item("1","section","Film","https://example.org/b",null,null);
            Bitmap visible=bitmap(100,50);
            int epoch=cache.epoch();
            cache.put(epoch,a.artKey,visible);
            assertNull(cache.get(b.artKey));
            shelf.bind("other",null);
            assertNull(cache.get(a.artKey));
            cache.put(epoch,a.artKey,visible);
            assertNull(cache.get(a.artKey));
            epoch=cache.epoch();
            cache.put(epoch,b.artKey,visible);
            shelf.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE);
            assertSame(visible,cache.get(b.artKey));
            shelf.trimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN);
            cache.put(epoch,b.artKey,visible);
            assertNull(cache.get(b.artKey));
            assertFalse(visible.isRecycled());
            assertTrue(pool.allowsCoreThreadTimeOut());
        } finally {shelf.destroy();}
        assertTrue(pool.isShutdown());
    }
}
