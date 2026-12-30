package tv.nature.home;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.widget.ImageView;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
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

    @Test public void singleLayerPhotoFallsBackOnlyAfterRepeatedStallsDuringOneMove() {
        ImageView image=new ImageView(app);
        android.view.SurfaceView layer=new android.view.SurfaceView(app);
        PhotoSurface surface=new PhotoSurface(layer,image);
        surface.showPhoto();
        assertEquals(ImageView.LAYER_TYPE_HARDWARE,image.getLayerType());
        assertEquals(ImageView.INVISIBLE,layer.getVisibility());
        surface.checkMove();
        surface.doFrame(1L);
        surface.doFrame(60_000_001L);
        for(int i=1;i<=8;i++) surface.doFrame(60_000_001L+i*16_666_667L);
        surface.doFrame(400_000_001L);
        assertEquals(ImageView.INVISIBLE,layer.getVisibility());
        surface.checkMove();
        surface.doFrame(500_000_001L);
        surface.doFrame(550_000_001L);
        surface.checkMove();
        surface.doFrame(610_000_001L);
        assertEquals(ImageView.VISIBLE,layer.getVisibility());
        assertEquals(ImageView.LAYER_TYPE_NONE,image.getLayerType());
        surface.showPhoto();
        assertEquals(ImageView.VISIBLE,layer.getVisibility());
        surface.hide();
        surface.showPhoto();
        surface.checkMove();
        surface.doFrame(700_000_001L);
        surface.doFrame(780_000_001L);
        surface.hide();
        surface.doFrame(850_000_001L);
        assertEquals(ImageView.INVISIBLE,layer.getVisibility());
        assertEquals(ImageView.LAYER_TYPE_NONE,image.getLayerType());
    }

    @Test public void photoSurfaceUsesImageViewCropAndRestoresFallbackAfterSurfaceLoss() {
        ImageView image=new ImageView(app);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap wide=Bitmap.createBitmap(12,4,Bitmap.Config.ARGB_8888);
        wide.eraseColor(Color.BLUE);
        for(int j=0;j<4;j++) for(int i=4;i<8;i++) wide.setPixel(i,j,Color.RED);
        image.setImageBitmap(wide);
        image.layout(0,0,4,4);
        Bitmap frame=Bitmap.createBitmap(4,4,Bitmap.Config.ARGB_8888);
        android.view.SurfaceView layer=new android.view.SurfaceView(app);
        PhotoSurface surface=new PhotoSurface(layer,image);
        int[] posts={0};
        android.view.SurfaceHolder holder=(android.view.SurfaceHolder)java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(),new Class<?>[]{android.view.SurfaceHolder.class},(p,m,a)->{
                    if ("lockCanvas".equals(m.getName())) return new android.graphics.Canvas(frame);
                    if ("unlockCanvasAndPost".equals(m.getName())) {posts[0]++;return null;}
                    throw new AssertionError(m);
                });
        surface.show();
        surface.surfaceRedrawNeeded(holder);
        assertTrue(surface.posted());
        assertEquals(1,posts[0]);
        assertEquals(Color.RED,frame.getPixel(0,0));
        assertEquals(Color.RED,frame.getPixel(3,3));
        assertEquals(ImageView.INVISIBLE,image.getVisibility());
        surface.surfaceDestroyed(holder);
        assertFalse(surface.posted());
        assertEquals(ImageView.VISIBLE,image.getVisibility());
        image.layout(0,0,6,6);
        surface.surfaceRedrawNeeded(holder);
        assertFalse(surface.posted());
        assertEquals(2,posts[0]);
        assertEquals(ImageView.VISIBLE,image.getVisibility());
        image.layout(0,0,4,4);
        surface.surfaceRedrawNeeded(holder);
        assertTrue(surface.posted());
        surface.hide();
        assertFalse(surface.posted());
        assertEquals(ImageView.VISIBLE,image.getVisibility());
        image.setVisibility(ImageView.INVISIBLE);
        surface.surfaceDestroyed(holder);
        surface.surfaceRedrawNeeded(holder);
        assertEquals(3,posts[0]);
        assertEquals(ImageView.INVISIBLE,image.getVisibility());
    }

    @Test public void missingPhotoBufferKeepsImageVisible() {
        ImageView image=new ImageView(app);
        image.setImageDrawable(new ColorDrawable(Color.RED));
        image.layout(0,0,4,4);
        for(boolean fail:new boolean[]{false,true}) {
            android.view.SurfaceHolder unavailable=(android.view.SurfaceHolder)java.lang.reflect.Proxy.newProxyInstance(
                    getClass().getClassLoader(),new Class<?>[]{android.view.SurfaceHolder.class},(p,m,a)->{
                        if(fail) throw new IllegalStateException();
                        return null;
                    });
            assertFalse(PhotoSurface.draw(unavailable,image));
        }
    }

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

    @Test public void shadeMatchesTheOverlayEvenWhenCenterCropTrimsTheSides() {
        Bitmap strip=Bitmap.createBitmap(1,8,Bitmap.Config.ARGB_8888);
        for(int y=0;y<8;y++) strip.setPixel(0,y,Color.argb(32*y,4,12,24));
        Bitmap photo=Bitmap.createBitmap(16,8,Bitmap.Config.ARGB_8888);
        photo.eraseColor(Color.rgb(89,165,208));
        photo.setHasAlpha(false);
        Bitmap expected=photo.copy(Bitmap.Config.ARGB_8888,true);
        android.graphics.Canvas canvas=new android.graphics.Canvas(expected);
        android.graphics.Paint paint=new android.graphics.Paint();
        for(int y=0;y<8;y++) {
            paint.setColor(strip.getPixel(0,y));
            canvas.drawRect(0,y,16,y+1,paint);
        }
        assertTrue(WallpaperPhotos.shadePhoto(photo,strip,12));
        for(int y=0;y<8;y++) for(int x:new int[]{0,8,15}) {
            int actual=photo.getPixel(x,y), reference=expected.getPixel(x,y);
            assertTrue(Math.abs(Color.red(actual)-Color.red(reference))<=1);
            assertTrue(Math.abs(Color.green(actual)-Color.green(reference))<=1);
            assertTrue(Math.abs(Color.blue(actual)-Color.blue(reference))<=1);
        }
    }

    @Test public void shadeSkipsTransparentScaledAndImmutableImages() {
        Bitmap strip=Bitmap.createBitmap(1,8,Bitmap.Config.ARGB_8888);
        strip.eraseColor(Color.BLACK);
        Bitmap photo=Bitmap.createBitmap(12,8,Bitmap.Config.ARGB_8888);
        photo.eraseColor(Color.RED);
        assertFalse(WallpaperPhotos.shadePhoto(photo,strip,12));
        photo.setHasAlpha(false);
        assertFalse(WallpaperPhotos.shadePhoto(photo,strip,13));
        assertFalse(WallpaperPhotos.shadePhoto(photo,null,12));
        assertFalse(WallpaperPhotos.shadePhoto(photo,Bitmap.createBitmap(1,9,Bitmap.Config.ARGB_8888),12));
        assertFalse(WallpaperPhotos.shadePhoto(photo.copy(Bitmap.Config.ARGB_8888,false),strip,12));
        assertEquals(Color.RED,photo.getPixel(0,0));
    }

    @Test public void backgroundLoadShadesOnlyTheDecodedCopyAndRestoresOverlayOnFallback() throws Exception {
        File file=new File(app.getCacheDir(),"mountain.jpg");
        android.util.DisplayMetrics metrics=app.getResources().getDisplayMetrics();
        Bitmap source=Bitmap.createBitmap(metrics.widthPixels,metrics.heightPixels,Bitmap.Config.ARGB_8888);
        source.eraseColor(Color.WHITE);
        try(FileOutputStream out=new FileOutputStream(file)) {
            assertTrue(source.compress(Bitmap.CompressFormat.JPEG,95,out));
        }
        Bitmap strip=Bitmap.createBitmap(1,source.getHeight(),Bitmap.Config.ARGB_8888);
        strip.eraseColor(Color.BLACK);
        WallpaperPhotos photos=new WallpaperPhotos();
        ImageView target=new ImageView(app);
        Handler ui=new Handler(Looper.getMainLooper());
        ExecutorService disk=ReflectionHelpers.getStaticField(WallpaperPhotos.class,"disk");
        java.util.List<Boolean> ready=new java.util.ArrayList<>();
        photos.load(target,ui,file,null,R.drawable.nature_1,strip,ready::add);
        disk.submit(()->{}).get(5,TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(java.util.Collections.singletonList(true),ready);
        assertEquals(Color.BLACK,((android.graphics.drawable.BitmapDrawable)target.getDrawable()).getBitmap().getPixel(0,0));
        assertTrue(Color.red(WallpaperPhotos.decode(file,source.getWidth(),source.getHeight()).getPixel(0,0))>245);
        photos.load(target,ui,new File(app.getCacheDir(),"missing"),null,R.drawable.nature_1,strip,ready::add);
        disk.submit(()->{}).get(5,TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(java.util.Arrays.asList(true,false),ready);
    }

    @Test public void cancelledPhotoCannotReplaceANewerScene() throws Exception {
        ImageView target=new ImageView(app);
        target.setImageDrawable(new ColorDrawable(Color.RED));
        WallpaperPhotos photos=new WallpaperPhotos();
        ExecutorService disk=ReflectionHelpers.getStaticField(WallpaperPhotos.class,"disk");
        photos.load(target,new Handler(Looper.getMainLooper()),new File(app.getCacheDir(),"missing"),
                null,R.drawable.nature_1,null,shaded->fail("stale shade callback"));
        disk.submit(()->{}).get(5,TimeUnit.SECONDS);
        photos.cancel();
        ColorDrawable scene=new ColorDrawable(Color.BLUE);
        target.setImageDrawable(scene);
        shadowOf(Looper.getMainLooper()).idle();
        assertSame(scene,target.getDrawable());
    }

    @Test public void launcherDelegatesOnceOnWriteFailureAndNeverCountsReplayedCrashes() throws Exception {
        LauncherApplication launcher=new LauncherApplication();
        ReflectionHelpers.callInstanceMethod(launcher,"attachBaseContext",
                ReflectionHelpers.ClassParameter.from(Context.class,app));
        Thread.UncaughtExceptionHandler original=Thread.getDefaultUncaughtExceptionHandler();
        ExitJournal oldJournal=ReflectionHelpers.getStaticField(ExitJournal.class,"active");
        UsageStats oldStats=ReflectionHelpers.getStaticField(UsageStats.class,"instance");
        UsageStats stats=new UsageStats(app,Runnable::run,()->{throw new AssertionError("Unexpected network");});
        SharedPreferences prefs=app.getSharedPreferences("usage_stats_v1",Context.MODE_PRIVATE);
        File directory=Files.createTempDirectory(app.getCacheDir().toPath(),"exit").toFile();
        File blocked=new File(directory,"ordinary-file");
        assertTrue(blocked.createNewFile());
        long start=System.currentTimeMillis()-1000;
        ExitHistory.Start session=new ExitHistory.Start("1122334455667788",start,1000,0,42,"4.22",203,28);
        ScheduledThreadPoolExecutor writer=IdleWorkers.timer();
        int[] attempts={0};
        ExitJournal journal=new ExitJournal(session,()->++attempts[0]<=2?blocked:directory,
                writer,Runnable::run,Collections::emptyList);
        List<Throwable> delegated=new ArrayList<>();
        ExitContext context=ExitContext.install(app,Runnable::run,Runnable::run,ignored->{});
        try {
            ReflectionHelpers.setStaticField(ExitJournal.class,"active",journal);
            ReflectionHelpers.setStaticField(UsageStats.class,"instance",stats);
            Thread.UncaughtExceptionHandler previous=(thread,error)->{
                assertSame(Thread.currentThread(),thread);
                delegated.add(error);
            };
            Thread.setDefaultUncaughtExceptionHandler(previous);
            stats.disable();
            launcher.onCreate();
            Thread.UncaughtExceptionHandler handler=Thread.getDefaultUncaughtExceptionHandler();
            assertNotSame(previous,handler);
            for (int i=0;i<3;i++) {
                if (i==1) stats.enable();
                Throwable failure=new IllegalStateException("private-message-"+i);
                handler.uncaughtException(Thread.currentThread(),failure);
                assertEquals(i+1,attempts[0]);
                assertEquals(i+1,delegated.size());
                assertSame(failure,delegated.get(i));
                assertEquals(i,prefs.getLong("javaCrashes",0));
                assertEquals(i==2,new File(directory,"java-"+session.sid).isFile());
            }
            ExitHistory.Start next=new ExitHistory.Start("8877665544332211",System.currentTimeMillis()+1000,
                    3000,0,43,"4.22",203,28);
            for (int pass=0;pass<2;pass++) {
                ExitJournal reopened=new ExitJournal(next,()->directory,writer,Runnable::run,Collections::emptyList);
                ReflectionHelpers.setStaticField(ExitJournal.class,"active",reopened);
                reopened.begin();
                writer.submit(()->{}).get(5,TimeUnit.SECONDS);
                String report=String.join("\n",ExitJournal.blocks());
                assertTrue(report.contains("java.lang.IllegalStateException"));
                assertFalse(report.contains("private-message"));
                assertEquals(2,prefs.getLong("javaCrashes",0));
                assertEquals(3,delegated.size());
            }
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(original);
            ReflectionHelpers.setStaticField(UsageStats.class,"instance",oldStats);
            ReflectionHelpers.setStaticField(ExitJournal.class,"active",oldJournal);
            app.unregisterActivityLifecycleCallbacks(context);
            app.unregisterComponentCallbacks(context);
            ReflectionHelpers.setStaticField(ExitContext.class,"active",null);
            writer.shutdownNow();
        }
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
