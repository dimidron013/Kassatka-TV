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
