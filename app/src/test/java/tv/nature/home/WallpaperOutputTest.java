package tv.nature.home;
import android.app.Application;
import android.os.Looper;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowBuild;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.getField;
@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class WallpaperOutputTest {
    private boolean armed(MainActivity a) { return getField(a,"checkVideoOutput"); }
    private void run(String model, int wallpaper, boolean enabled) {
        ShadowBuild.setModel(model);
        RuntimeEnvironment.getApplication().getSharedPreferences("MainActivity",0).edit().clear()
            .putBoolean("ocean_introduced",true).putString("weather_city","").putInt("wallpaper_index",wallpaper)
            .putLong("wallpaper_changed_at", System.currentTimeMillis()).commit();
        var c=Robolectric.buildActivity(MainActivity.class).setup();
        var a=c.get();
        assertEquals(wallpaper,(int)getField(a,"wallpaperIndex"));
        assertEquals(enabled,armed(a));
        assertNull(getField(a, "videoCadence"));
        c.pause().resume();
        assertEquals(enabled,armed(a));
        c.pause().stop().restart().start().resume();
        assertEquals(enabled,armed(a));
        c.pause().stop();
        assertFalse(armed(a));
        assertNull(getField(a, "videoCadence"));
        c.destroy();
    }
    @Test public void haierVideo(){ run("Haier MatrixTV AEL",6,true); }
    @Test public void haierPhoto(){ run("Haier MatrixTV AEL",0,true); }
    @Test public void otherVideo(){ run("Other",6,false); }

    @Test public void returningFromAppShowsShelfBeforeVideoAndCancelsPendingRestart() {
        ShadowBuild.setModel("Haier MatrixTV AEL");
        RuntimeEnvironment.getApplication().getSharedPreferences("MainActivity",0).edit().clear()
                .putBoolean("ocean_introduced",true).putString("weather_city","").putInt("wallpaper_index",6)
                .putLong("wallpaper_changed_at", System.currentTimeMillis()).commit();
        var c=Robolectric.buildActivity(MainActivity.class).setup();
        var a=c.get();
        assertFalse((boolean)getField(a,"videoStartPending"));
        for (int i=0;i<2;i++) {
            org.robolectric.util.ReflectionHelpers.setField(a,"launchedTile",true);
            c.pause().stop().restart().start().resume().visible();
            assertTrue((boolean)getField(a,"videoStartPending"));
            android.view.View home=getField(a,"homeContent");
            assertEquals(1f,home.getAlpha(),0f);
            if (i==0) {
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(400,TimeUnit.MILLISECONDS);
                assertFalse((boolean)getField(a,"videoStartPending"));
                assertEquals(0f,home.getTranslationY(),.1f);
            }
        }
        c.pause().stop();
        assertFalse((boolean)getField(a,"videoStartPending"));
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(400,TimeUnit.MILLISECONDS);
        assertNull(getField(a,"videoPlayer"));
        c.destroy();
    }

    @Test public void returningHomeReadsChangesFromOtherWallpaperMenus() {
        var app=RuntimeEnvironment.getApplication();
        var prefs=app.getSharedPreferences("MainActivity",0);
        prefs.edit().clear().commit();
        var home=new WallpaperLibrary(app);
        assertTrue(home.isBuiltinVisible(0));
        new WallpaperLibrary(app).setBuiltinVisible(0,false);
        home.refresh();
        assertFalse(home.isBuiltinVisible(0));
        prefs.edit().clear().commit();
        home.refresh();
        assertTrue(home.isBuiltinVisible(0));
    }
    @Test @Config(sdk=28) public void xiaomiVideo(){ run("MiTV-MSSP1",6,true); }
    @Test @Config(sdk=28) public void xiaomiSettingsPreviewUsesPosterUntilHomeResumes() {
        ShadowBuild.setModel("MiTV-MSSP1");
        RuntimeEnvironment.getApplication().getSharedPreferences("MainActivity",0).edit().clear()
                .putBoolean("ocean_introduced",true).putInt("wallpaper_index",6)
                .putLong("wallpaper_changed_at",System.currentTimeMillis()).commit();
        var c=Robolectric.buildActivity(MainActivity.class).setup();
        var a=c.get();
        android.view.View poster=getField(a,"wallpaper");
        android.view.View surface=getField(a,"videoWallpaper");
        surface.setVisibility(android.view.View.VISIBLE);
        poster.setVisibility(android.view.View.INVISIBLE);
        MainActivity.prepareIptvPreview();
        assertEquals(android.view.View.VISIBLE,surface.getVisibility());
        c.pause();
        MainActivity.prepareIptvPreview();
        MainActivity.prepareIptvPreview();
        assertEquals(android.view.View.VISIBLE,poster.getVisibility());
        assertEquals(android.view.View.INVISIBLE,surface.getVisibility());
        assertFalse((boolean)getField(a,"videoStartPending"));
        c.resume();
        assertTrue((boolean)getField(a,"foreground"));
        assertNotEquals(android.view.View.INVISIBLE,surface.getVisibility());
        c.pause().stop().destroy();
    }
    @Test @Config(sdk=28) public void xiaomiLendsVideoOutputToIptvAndCancelsStaleResume() {
        ShadowBuild.setModel("MiTV-MSSP1");
        RuntimeEnvironment.getApplication().getSharedPreferences("MainActivity",0).edit().clear()
                .putBoolean("ocean_introduced",true).putInt("wallpaper_index",6)
                .putLong("wallpaper_changed_at", System.currentTimeMillis()).commit();
        var c=Robolectric.buildActivity(MainActivity.class).setup();
        var a=c.get();
        android.view.View poster=getField(a,"wallpaper");
        android.view.View surface=getField(a,"videoWallpaper");
        android.view.View live=getField(a,"liveShortcut");
        var channel=new IptvStore.Channel("one","TV","https://example.invalid/one.m3u8","","","");
        org.robolectric.util.ReflectionHelpers.setField(a,"liveChannels",java.util.Collections.singletonList(channel));
        for(int i=0;i<2;i++){
            surface.setVisibility(android.view.View.VISIBLE);
            poster.setVisibility(android.view.View.INVISIBLE);
            assertTrue(live.performClick());
            assertNotNull(getField(a,"iptv"));
            assertEquals(android.view.View.VISIBLE,poster.getVisibility());
            assertNotEquals(android.view.View.VISIBLE,surface.getVisibility());
            assertFalse((boolean)getField(a,"videoStartPending"));
            a.onBackPressed();
            assertTrue((boolean)getField(a,"videoStartPending"));
        }
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(300,TimeUnit.MILLISECONDS);
        assertFalse((boolean)getField(a,"videoStartPending"));
        assertTrue(live.performClick());
        c.pause().stop();
        assertFalse((boolean)getField(a,"videoStartPending"));
        c.destroy();
    }
    @Test @Config(sdk=28) public void xiaomiKeepsLiveFrameUntilIptvPosterIsDrawn() {
        ShadowBuild.setModel("MiTV-MSSP1");
        RuntimeEnvironment.getApplication().getSharedPreferences("MainActivity",0).edit().clear()
                .putBoolean("ocean_introduced",true).putInt("wallpaper_index",6)
                .putLong("wallpaper_changed_at",System.currentTimeMillis()).commit();
        try(var c=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=c.get();
            android.view.View poster=getField(a,"wallpaper"),surface=getField(a,"videoWallpaper");
            android.view.View live=getField(a,"liveShortcut");
            var channel=new IptvStore.Channel("one","TV","https://example.invalid/one.m3u8","","","");
            org.robolectric.util.ReflectionHelpers.setField(a,"liveChannels",java.util.Collections.singletonList(channel));
            surface.setVisibility(android.view.View.VISIBLE);
            poster.setVisibility(android.view.View.INVISIBLE);
            org.robolectric.util.ReflectionHelpers.setField(a,"videoFrameReady",true);
            assertTrue(live.performClick());
            Runnable first=getField(a,"videoHandoff");
            assertNotNull(first);
            assertTrue(poster.isShown());
            assertTrue(surface.isShown());
            a.onBackPressed();
            assertNull(getField(a,"videoHandoff"));
            assertFalse(poster.isShown());
            assertTrue(surface.isShown());
            assertFalse((boolean)getField(a,"videoStartPending"));
            assertTrue(live.performClick());
            first.run();
            assertTrue(surface.isShown());
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(80,TimeUnit.MILLISECONDS);
            assertNull(getField(a,"videoHandoff"));
            assertFalse(surface.isShown());
            assertTrue(poster.isShown());
            a.onBackPressed();
            assertTrue((boolean)getField(a,"videoStartPending"));
        }
    }

    @Test @Config(sdk=28) public void backFromIptvWaitsForWallpaperAndRejectsLateFrames() {
        ShadowBuild.setModel("MiTV-MSSP1");
        RuntimeEnvironment.getApplication().getSharedPreferences("MainActivity",0).edit().clear()
                .putBoolean("ocean_introduced",true).putInt("wallpaper_index",6)
                .putLong("wallpaper_changed_at",System.currentTimeMillis()).commit();
        try(var c=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=c.get();
            android.view.View poster=getField(a,"wallpaper"),surface=getField(a,"videoWallpaper");
            android.view.View live=getField(a,"liveShortcut");
            var channel=new IptvStore.Channel("one","TV","https://example.invalid/one.m3u8","","","");
            org.robolectric.util.ReflectionHelpers.setField(a,"liveChannels",java.util.Collections.singletonList(channel));
            var ui=Shadows.shadowOf(Looper.getMainLooper());
            assertTrue(live.performClick());
            a.onBackPressed();
            ui.idleFor(300,TimeUnit.MILLISECONDS);
            assertTrue(poster.isShown());
            var first=simulateWallpaperStart(a,surface);
            Runnable stale=getField(a,"videoHandoff");
            assertNotNull(stale);
            // Advance exactly one traversal regardless of Robolectric's frame interval.
            android.view.View root=getField(a,"root");
            root.removeCallbacks(stale);
            stale.run();
            assertSame(stale,getField(a,"videoHandoff"));
            assertTrue(poster.isShown());
            assertFalse((boolean)getField(a,"videoFrameReady"));
            assertTrue(live.performClick());
            assertNull(getField(a,"videoHandoff"));
            assertTrue(poster.isShown());
            a.onBackPressed();
            ui.idleFor(300,TimeUnit.MILLISECONDS);
            var second=simulateWallpaperStart(a,surface);
            assertNotSame(first,second);
            stale.run();
            assertTrue(poster.isShown());
            ui.idleFor(90,TimeUnit.MILLISECONDS);
            assertNull(getField(a,"videoHandoff"));
            assertFalse(poster.isShown());
            assertTrue((boolean)getField(a,"videoFrameReady"));
        }
    }

    private android.media.MediaPlayer simulateWallpaperStart(MainActivity a,android.view.View surface) {
        surface.setVisibility(android.view.View.VISIBLE);
        var source=new android.media.MediaPlayer();
        org.robolectric.util.ReflectionHelpers.setField(a,"videoPlayer",source);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(a,"wallpaperRenderingStarted",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(android.media.MediaPlayer.class,source));
        return source;
    }

    @Test @Config(sdk=28) public void onlyMiTvReturnUsesSilentRivendellAndFallbackIsBounded() {
        ShadowBuild.setModel("MiTV-MSSP1");
        RuntimeEnvironment.getApplication().getSharedPreferences("MainActivity",0).edit().clear()
                .putBoolean("ocean_introduced",true).putInt("wallpaper_index",6)
                .putLong("wallpaper_changed_at",System.currentTimeMillis()).commit();
        try(var c=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=c.get();
            var scene=new SceneCatalog.Scene();
            scene.id=SceneStore.DEFAULT;
            assertFalse(silentReturn(a,scene));
            org.robolectric.util.ReflectionHelpers.setField(a,"returningFromIptv",true);
            assertTrue(silentReturn(a,scene));
            scene.id="night";
            assertFalse(silentReturn(a,scene));
            scene.id=SceneStore.DEFAULT;
            assertFalse(silentReturn(a,null));
            ShadowBuild.setModel("Other");
            assertFalse(silentReturn(a,scene));
            ShadowBuild.setModel("MiTV-MSSP1");
            var silent=new RivendellWallpaper(()->fail("late frame"),()->fail("late error"));
            org.robolectric.util.ReflectionHelpers.setField(a,"silentWallpaper",silent);
            android.view.View surface=getField(a,"videoWallpaper"),poster=getField(a,"wallpaper");
            surface.setVisibility(android.view.View.VISIBLE);
            org.robolectric.util.ReflectionHelpers.callInstanceMethod(a,"silentWallpaperStarted");
            Runnable stale=getField(a,"videoHandoff");
            assertNotNull(stale);
            org.robolectric.util.ReflectionHelpers.callInstanceMethod(a,"fallbackWallpaper");
            assertTrue((boolean)getField(a,"useSystemWallpaperPlayer"));
            assertNull(getField(a,"silentWallpaper"));
            assertFalse(silentReturn(a,scene));
            stale.run();
            silent.onRenderedFirstFrame();
            assertTrue(poster.isShown());
            assertNull(getField(a,"videoHandoff"));
        }
    }

    private boolean silentReturn(MainActivity a,SceneCatalog.Scene scene) {
        return org.robolectric.util.ReflectionHelpers.callInstanceMethod(a,"silentReturn",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(SceneCatalog.Scene.class,scene));
    }

    @Test public void sameModelDifferentSdk(){ run("MiTV-MSSP1",6,false); }

    @Test public void xiaomiRecoversOnlyFromSteadyFiftyHertz() {
        for (long step : new long[]{16_666_667L,20_000_000L,33_333_333L,40_000_000L}) {
            for (int frames : new int[]{9,10,12}) {
                int[] attempts = {0};
                for (WallpaperCadence probe : new WallpaperCadence[]{
                        new WallpaperCadence(true, () -> attempts[0]++),
                        new WallpaperCadence(true, null)}) {
                    long t=1;
                    for (int i=0; i<=12; i++) {
                        probe.doFrame(t);
                        probe.cancel();
                        t += i < frames ? step : 16_666_667L;
                    }
                }
                assertEquals(step == 20_000_000L && frames>=10 ? 1 : 0, attempts[0]);
            }
        }
    }

    @Test public void onlySustainedSlownessRecovers() {
        assertFalse(WallpaperCadence.applies("Haier MatrixTV AEL", 28));
        for (int slow : new int[]{0, 1, 8, 9, 12}) {
            int[] recovered = {0};
            WallpaperCadence probe = new WallpaperCadence(false, () -> recovered[0]++);
            long t = 1;
            for (int i=0; i<=12; i++) {
                probe.doFrame(t);
                probe.cancel();
                t += i < slow ? 40_000_000L : 16_666_666L;
            }
            assertEquals(slow>=9 ? 1 : 0, recovered[0]);
        }
    }

    @Test public void cancelBeforeFirstFrame() {
        WallpaperCadence probe = new WallpaperCadence(false, () -> fail("late restart"));
        probe.start(true);
        probe.cancel();
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(2,TimeUnit.SECONDS);
    }

    @Test public void earlyCadenceCheckOnlyOnHaierAfterLaunch() {
        for (boolean afterLaunch : new boolean[]{true,false}) {
            for (boolean xiaomi : new boolean[]{true,false}) {
                var probe = new WallpaperCadence(xiaomi, null);
                probe.start(afterLaunch);
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(100,TimeUnit.MILLISECONDS);
                probe.cancel();
                assertEquals(afterLaunch && !xiaomi, (long)getField(probe,"previous") != 0);
            }
        }
    }
}
