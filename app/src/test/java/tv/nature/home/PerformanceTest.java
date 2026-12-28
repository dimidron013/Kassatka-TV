package tv.nature.home;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.widget.ImageView;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class PerformanceTest {
    private final Application app=RuntimeEnvironment.getApplication();

    @Test public void photoDecodeBoundsMemoryWithoutUpscalingOrReducingColorDepth() throws Exception {
        File file=new File(app.getCacheDir(),"photo.png");
        Bitmap source=Bitmap.createBitmap(1600,900,Bitmap.Config.ARGB_8888);
        source.eraseColor(Color.rgb(36,80,123));
        try(FileOutputStream out=new FileOutputStream(file)) {
            assertTrue(source.compress(Bitmap.CompressFormat.PNG,100,out));
        }
        Bitmap photo=WallpaperPhotos.decode(file,960,540);
        assertEquals(960,photo.getWidth());
        assertEquals(540,photo.getHeight());
        assertEquals(Bitmap.Config.ARGB_8888,photo.getConfig());
        assertEquals(1600,WallpaperPhotos.decode(file,1920,1080).getWidth());
        assertEquals(400,WallpaperPhotos.decode(file,400,225).getWidth());
        Files.write(file.toPath(),new byte[]{1,2,3});
        assertNull(WallpaperPhotos.decode(file,1920,1080));
    }

    @Test public void cancelledPhotoCannotReplaceANewerScene() throws Exception {
        ImageView target=new ImageView(app);
        target.setImageDrawable(new ColorDrawable(Color.RED));
        WallpaperPhotos photos=new WallpaperPhotos();
        ExecutorService disk=ReflectionHelpers.getStaticField(WallpaperPhotos.class,"disk");
        photos.load(target,new Handler(Looper.getMainLooper()),new File(app.getCacheDir(),"missing"),
                null,R.drawable.nature_1);
        disk.submit(()->{}).get(5,TimeUnit.SECONDS);
        photos.cancel();
        ColorDrawable scene=new ColorDrawable(Color.BLUE);
        target.setImageDrawable(scene);
        shadowOf(Looper.getMainLooper()).idle();
        assertSame(scene,target.getDrawable());
    }

    @Test public void keyLogDoesNotWaitForDiskAndCrashFlushesPendingMessages() throws Exception {
        ExecutorService writer=ReflectionHelpers.getStaticField(DiagnosticLog.class,"writer");
        CountDownLatch gate=new CountDownLatch(1);
        File file=new File(app.getFilesDir(),"diagnostics.txt");
        long length=file.length();
        writer.execute(()->{
            try {gate.await(5,TimeUnit.SECONDS);}
            catch(InterruptedException e) {Thread.currentThread().interrupt();}
        });
        try {
            DiagnosticLog.add(app,"Key code=3 scan=165");
            assertEquals(length,file.length());
            DiagnosticLog.crash(app,new IllegalStateException("PRIVATE_MESSAGE"));
            String log=new String(Files.readAllBytes(file.toPath()),java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(log.contains("Key code=3 scan=165"));
            assertTrue(log.indexOf("Key code=3 scan=165")<log.indexOf("CRASH "));
            assertFalse(log.contains("PRIVATE_MESSAGE"));
        } finally { gate.countDown(); }
        writer.submit(()->{}).get(5,TimeUnit.SECONDS);
        String text=DiagnosticLog.read(app);
        assertEquals(text.indexOf("Key code="),text.lastIndexOf("Key code="));
    }
}
