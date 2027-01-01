package tv.nature.home;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentCallbacks2;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.widget.ImageView;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class PlaybackDiagnosticsTest {
    private ExitContext previous;

    // Robolectric can reuse a sandbox where LauncherApplication installed async workers.
    @org.junit.Before public void isolateContext() {
        previous=getStaticField(ExitContext.class,"active");
        setStaticField(ExitContext.class,"active",null);
    }

    @org.junit.After public void restoreContext() {
        setStaticField(ExitContext.class,"active",previous);
    }

    @Test public void delayedReleaseRespectsReturnAndRestoresWallpaperUnderPressure() {
        Application app=RuntimeEnvironment.getApplication();
        app.getSharedPreferences("MainActivity",0).edit().putBoolean("ocean_introduced",true)
                .putBoolean("watch_permission_introduced",true).putInt("wallpaper_index",3)
                .putString("weather_city","").apply();
        var controller=Robolectric.buildActivity(MainActivity.class).setup();
        var loop=shadowOf(Looper.getMainLooper());
        MainActivity home=controller.get();
        ImageView wallpaper=getField(home,"wallpaper");
        try {
            assertNotNull(wallpaper.getDrawable());
            controller.pause().stop();
            loop.idleFor(Duration.ofSeconds(12));
            assertNotNull(wallpaper.getDrawable());
            controller.restart().start().resume();
            loop.idleFor(Duration.ofSeconds(9));
            assertNotNull(wallpaper.getDrawable());
            home.onLowMemory();
            assertNotNull(wallpaper.getDrawable());
            controller.pause().stop();
            home.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN);
            assertNotNull(wallpaper.getDrawable());
            loop.idleFor(Duration.ofSeconds(21));
            assertNull(wallpaper.getDrawable());
            controller.restart().start().resume();
            assertNotNull(wallpaper.getDrawable());
            controller.pause().stop();
            home.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW);
            assertNull(wallpaper.getDrawable());
            controller.restart().start().resume();
            assertNotNull(wallpaper.getDrawable());
            controller.pause().stop();
            home.onLowMemory();
            assertNull(wallpaper.getDrawable());
        } finally {controller.destroy();}
    }

    @Test public void memoryIntervalKeepsMinimumAndPeakAndResetsBetweenFilms() {
        ExitContext.BackgroundSamples first=new ExitContext.BackgroundSamples();
        first.add(100L<<20,22000);
        first.add(87L<<20,31000);
        assertEquals("bgSamples=3 pssKb=25000 peakPssKb=31000 minAvailMb=87",first.add(120L<<20,25000));
        assertEquals("bgSamples=1 pssKb=3 peakPssKb=3 minAvailMb=250",
                new ExitContext.BackgroundSamples().add(250L<<20,3));
    }

    @Test public void stoppedOnlySamplesWhileInteractiveAndNeverRevivesOldRequests() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        Activity activity=Robolectric.buildActivity(Activity.class).create().get();
        ExitContext c=ExitContext.install(app,Runnable::run,Runnable::run,ignored->{});
        ScheduledThreadPoolExecutor timer=getField(c,"timer");
        try {
            c.onActivityResumed(activity);
            c.onActivityPaused(activity);
            c.onActivityStopped(activity);
            ScheduledFuture<?> job=getField(c,"background");
            assertNotNull(job);
            ExitContext.BackgroundSamples token=getField(c,"interval");
            assertNotNull(token);
            ExitTrail trail=getField(c,"trail");
            setField(c,"lastSample",-1L);
            shadowOf(app.getSystemService(PowerManager.class)).setIsInteractive(false);
            sample(c,token);
            assertFalse(ExitTrail.render(trail.snapshot(),0).contains("bgSamples="));
            shadowOf(app.getSystemService(PowerManager.class)).setIsInteractive(true);
            sample(c,token);
            assertSame(app,getField(c,"app"));
            String text=ExitTrail.render(trail.snapshot(),0);
            assertTrue(text,text.contains("bgSamples=1"));
            ExitContext.power(false);
            assertTrue(job.isCancelled());
            assertNull(getField(c,"background"));
            ExitContext.power(true);
            assertNotSame(token,getField(c,"interval"));
            c.onActivityResumed(activity);
            assertNull(getField(c,"background"));
            setField(c,"lastSample",-1L);
            sample(c,token);
            assertFalse(ExitTrail.render(trail.snapshot(),0).contains("bgSamples=2"));
        } finally {c.onActivityPaused(activity);close(app,c,timer);}
    }

    private static void sample(ExitContext c,ExitContext.BackgroundSamples token) {
        callInstanceMethod(c,"sample",ClassParameter.from(boolean.class,false),
                ClassParameter.from(ExitContext.BackgroundSamples.class,token));
    }

    private static void close(Application app,ExitContext c,ScheduledThreadPoolExecutor timer) {
        app.unregisterActivityLifecycleCallbacks(c);
        app.unregisterComponentCallbacks(c);
        timer.shutdownNow();
        setStaticField(ExitContext.class,"active",null);
    }

    @Test public void remoteLoadRecordsDelaysWithoutCapturingOrSwallowingKeys() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        ExitContext c=ExitContext.install(app,Runnable::run,Runnable::run,ignored->{});
        ScheduledThreadPoolExecutor timer=getField(c,"timer");
        var service=Robolectric.buildService(RemoteKeyService.class).create();
        try {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            for (int i=0;i<100;i++) {
                long at=SystemClock.uptimeMillis()-(i==0?400:10);
                KeyEvent down=new KeyEvent(at,at,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_RIGHT,0);
                assertFalse(service.get().onKeyEvent(down));
                assertFalse(service.get().onKeyEvent(KeyEvent.changeTimeRepeat(down,at+10,1)));
                assertFalse(service.get().onKeyEvent(KeyEvent.changeAction(down,KeyEvent.ACTION_UP)));
            }
            ExitContext.remote(0,200,300);
            ExitContext.remote(10,11,312);
            timer.schedule(()->{},2100,TimeUnit.MILLISECONDS).get(10,TimeUnit.SECONDS);
            ExitTrail trail=getField(c,"trail");
            String report=ExitTrail.render(trail.snapshot(),0);
            assertTrue(report,report.contains("remoteSamples=101 maxQueueMs=400 maxHandleMs=301 slow=2"));
            assertTrue(report.contains("remoteDelay queueMs=1 handleMs=301"));
            assertFalse(report.contains("KEYCODE"));
        } finally {service.destroy();close(app,c,timer);}
    }

    @Test @Config(sdk={28,30})
    public void heldVolumeGoesToAndroidEvenWhenDeliveryIsLate() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        ExitContext c=ExitContext.install(app,Runnable::run,Runnable::run,ignored->{});
        ScheduledThreadPoolExecutor timer=getField(c,"timer");
        var service=Robolectric.buildService(RemoteKeyService.class).create();
        try {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            var audio=app.getSystemService(android.media.AudioManager.class);
            int music=android.media.AudioManager.STREAM_MUSIC;
            int level=audio.getStreamVolume(music);
            boolean muted=audio.isStreamMute(music);
            for (int code:new int[]{KeyEvent.KEYCODE_VOLUME_DOWN,KeyEvent.KEYCODE_VOLUME_UP,KeyEvent.KEYCODE_VOLUME_MUTE}) {
                long at=SystemClock.uptimeMillis()-400;
                KeyEvent down=new KeyEvent(at,at,KeyEvent.ACTION_DOWN,code,0);
                assertFalse(service.get().onKeyEvent(down));
                for (int i=1;i<=30;i++)
                    assertFalse(service.get().onKeyEvent(KeyEvent.changeTimeRepeat(down,at+i*10,i)));
                assertFalse(service.get().onKeyEvent(KeyEvent.changeAction(down,KeyEvent.ACTION_UP)));
                assertEquals(level,audio.getStreamVolume(music));
                assertEquals(muted,audio.isStreamMute(music));
            }
            timer.schedule(()->{},2100,TimeUnit.MILLISECONDS).get(10,TimeUnit.SECONDS);
            ExitTrail trail=getField(c,"trail");
            String report=ExitTrail.render(trail.snapshot(),0);
            assertTrue(report,report.contains("remoteSamples=3 maxQueueMs=400 maxHandleMs=0 slow=3"));
            assertFalse(report.contains("KEYCODE_VOLUME"));
        } finally {service.destroy();close(app,c,timer);}
    }

    private static List<String> parse(String trace) throws Exception {
        return AnrTrace.read(new ByteArrayInputStream(trace.getBytes(StandardCharsets.UTF_8)),"tv.nature.home",33);
    }

    @Test public void anrAcceptsOnlyMainFramesAndPersistsNoRawInput() throws Exception {
        String header="----- pid 33 at 2027 -----\nCmd line: tv.nature.home\n\"main\" prio=5 tid=1 Native\n";
        String frame="tv.nature.home.RemoteKeyService.onKeyEvent(RemoteKeyService.java:321)";
        String secret="https://invalid.invalid/private";
        String body="  at "+frame+"\n  at android.app.Activity.call("+secret+")\n"+
                "  at android.os.Looper.loop(Looper.java:60)\n\"worker\" tid=2\n  at "+frame;
        List<String> trace=parse(header+body);
        assertEquals(2,trace.size());
        assertTrue(parse(header.replace("pid 33","pid 12")+body).isEmpty());
        assertTrue(parse(header.replace("tv.nature.home","external")+body).isEmpty());
        assertTrue(parse(body).isEmpty());
        assertTrue(AnrTrace.read(null,"tv.nature.home",33).isEmpty());
        assertTrue(parse(new String(new char[70000])+"\n"+header+body).isEmpty());
        assertEquals(6,parse(header+String.join("",Collections.nCopies(50,"  at "+frame+"\n"))).size());
        ExitHistory history=new ExitHistory();
        history.events(Collections.singletonList(new ExitHistory.Event(null,0,33,8000,6,0,100,12,11,true,trace)));
        history.events(Collections.singletonList(new ExitHistory.Event(null,0,33,8000,6,0,100,12,11,true)));
        var saved=history.json();
        saved.getJSONArray("events").getJSONArray(0).getJSONArray(10).put(secret);
        ExitHistory loaded=ExitHistory.parse(saved);
        String report=loaded.blocks("ok",Collections.emptyMap(),Collections.emptyMap()).get(0);
        assertTrue(report,report.contains("mainFrames=2"));
        assertTrue(report.contains("ExitAnrMain sid=unknown "+frame));
        assertFalse(report.contains(secret));
        assertFalse(loaded.json().toString().contains(secret));
        loaded.events(Collections.singletonList(new ExitHistory.Event(null,0,33,8000,3,0,100,12,11,true)));
        assertFalse(loaded.json().toString().contains(frame));
    }
}
