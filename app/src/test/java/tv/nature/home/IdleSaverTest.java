package tv.nature.home;

import android.app.Application;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Looper;
import android.os.PowerManager;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.widget.LinearLayout;
import java.time.Duration;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.getField;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class IdleSaverTest {
    Application app=RuntimeEnvironment.getApplication();
    CatalogTest fixture=new CatalogTest();

    @Before public void init() {
        ScreenSaverPrefs.get(app).edit().clear().commit();
    }

    private void simulate(String pkg,boolean audio,boolean launch,String reason) {
        var ctrl=Robolectric.buildService(RemoteKeyService.class).create();
        RemoteKeyService s=ctrl.get();
        try {
            shadowOf(s.getSystemService(PowerManager.class)).setIsInteractive(true);
            shadowOf(s.getSystemService(AudioManager.class)).setIsMusicActive(audio);
            AccessibilityEvent e=AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
            e.setPackageName(pkg);
            e.setClassName(pkg+".Player");
            s.onAccessibilityEvent(e);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(59));
            assertNull(shadowOf(app).getNextStartedActivity());
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
            Intent started=shadowOf(app).getNextStartedActivity();
            if (launch) {
                assertNotNull(started);
                assertEquals(WakeVideoActivity.class.getName(),started.getComponent().getClassName());
                assertTrue(started.getBooleanExtra(WakeVideoActivity.EXTRA_SCREENSAVER,false));
                assertEquals("app",started.getStringExtra(IdleSaver.ORIGIN));
            } else assertNull(started);
            assertEquals(reason,getField(s,"lastIdleBlock"));
        } finally {ctrl.destroy();}
    }

    @Test public void liveTvAndPassthroughWithoutAudio() {
        ScreenSaverPrefs.get(app).edit().putInt("minutes",1).commit();
        simulate("test.example.livetv",false,false,"tv-input");
        simulate("com.google.android.tv.inputplayer",false,false,"tv-input");
        simulate("com.android.tv",false,false,"tv-input");
        simulate("com.google.android.apps.tv.dreamx",false,false,"dream");
        assertEquals("dream",IdleSaver.blockReason(app,"android/android.service.dreams.DreamActivity",false));
        assertTrue(IdleSaver.tvSource("vendor","Screen","Live TV"));
        assertTrue(IdleSaver.tvSource("vendor","HdmiActivity",null));
        assertFalse(IdleSaver.tvSource("com.google.android.youtube.tv","Screen","YouTube"));
        assertEquals("unknown",IdleSaver.blockReason(app,null,false));
        assertEquals("panel",IdleSaver.blockReason(app,app.getPackageName()+"/MainActivity",false));
    }

    @Test public void externalIdlePermissionAndScope() {
        fixture.addApps();
        String pkg=fixture.pkg(2);
        simulate(pkg,false,false,null);
        ScreenSaverPrefs.get(app).edit().putInt("minutes",1).commit();
        simulate(pkg,true,false,"playback");
        simulate(pkg,false,true,null);
        ScreenSaverPrefs.get(app).edit().putBoolean(ScreenSaverPrefs.EXCLUDE+pkg,true).commit();
        simulate(pkg,false,false,"excluded");
        ScreenSaverPrefs.get(app).edit().putBoolean(ScreenSaverPrefs.HOME_ONLY,true).commit();
        simulate(fixture.pkg(3),false,false,"home-only");
        assertNull(IdleSaver.blockReason(app,null,true));
    }

    @Test public void hdmiInLauncherBlocksEvenWithStaleFocus() {
        var input=Robolectric.buildActivity(InputSourceActivity.class).setup();
        assertEquals("hdmi",IdleSaver.blockReason(app,null,true));
        input.pause().stop().destroy();
        assertNull(IdleSaver.blockReason(app,null,true));
    }

    @Test public void overlappingHdmiWindowsKeepHomeHiddenUntilLastStop() {
        fixture.addApps();
        app.getSharedPreferences("MainActivity",0).edit().putBoolean("ocean_introduced",true)
                .putBoolean("watch_permission_introduced",true).commit();
        var home=Robolectric.buildActivity(MainActivity.class).setup();
        try {
            var first=Robolectric.buildActivity(InputSourceActivity.class).setup();
            first.pause();
            var second=Robolectric.buildActivity(InputSourceActivity.class).setup();
            first.stop().destroy();
            try {
                assertEquals("hdmi",IdleSaver.blockReason(app,null,true));
                assertEquals(Boolean.TRUE,getField(home.get(),"inputSourcesVisible"));
            } finally { second.pause().stop().destroy(); }
            assertNull(IdleSaver.blockReason(app,null,true));
            assertEquals(Boolean.FALSE,getField(home.get(),"inputSourcesVisible"));
        } finally { home.pause().stop().destroy(); }
    }

    @Test public void exclusionsAndBack() throws Exception {
        fixture.addApps();
        var ctrl=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=ctrl.get();
        LinearLayout rows=getField(a.panel,"options");
        rows.getChildAt(1).performClick();
        rows.findViewWithTag("saverScope").performClick();
        assertTrue(ScreenSaverPrefs.homeOnly(app));
        rows.findViewWithTag("saverExclusions").performClick();
        String pkg=fixture.pkg(2);
        for(int i=0;i<100 && rows.findViewWithTag(pkg)==null;i++){
            Thread.sleep(10);
            shadowOf(Looper.getMainLooper()).idle();
        }
        View row=rows.findViewWithTag(pkg);
        assertNotNull(row);
        assertTrue(row.createAccessibilityNodeInfo().isCheckable());
        assertFalse(row.createAccessibilityNodeInfo().isChecked());
        row.performClick();
        assertTrue(row.createAccessibilityNodeInfo().isChecked());
        assertTrue(ScreenSaverPrefs.excluded(app,pkg));
        a.onBackPressed();
        assertSame(rows.findViewWithTag("saverExclusions"),rows.findFocus());
        rows.findViewWithTag("saverScope").performClick();
        assertFalse(ScreenSaverPrefs.homeOnly(app));
        assertTrue(ScreenSaverPrefs.excluded(app,pkg));
        ctrl.pause().stop().destroy();
    }

    @Test public void journalHasReasonAndNoTitles() {
        ScreenSaverPrefs.get(app).edit().putInt("minutes",5).commit();
        var ctrl=Robolectric.buildActivity(WakeVideoActivity.class,IdleSaver.intent(app,"home")).create();
        ctrl.destroy();
        DiagnosticLog.add(app,"Screensaver skipped: tv-input");
        DiagnosticLog.add(app,"Screensaver skipped: private.channel");
        String report=new DiagnosticReport(DiagnosticLog.read(app),"other","connected").log;
        assertTrue(report.contains("Screensaver started: idle-home minutes=5"));
        assertTrue(report.contains("Screensaver skipped: tv-input"));
        assertFalse(report.contains("private.channel"));
    }
}
