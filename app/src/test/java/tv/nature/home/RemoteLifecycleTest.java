package tv.nature.home;

import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import java.lang.reflect.Proxy;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, application=Application.class, qualifiers="ru-w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class RemoteLifecycleTest {
    private static void waitMs(int ms) {
        shadowOf(Looper.getMainLooper()).idleFor(ms,TimeUnit.MILLISECONDS);
    }

    @Test public void delayedHomeStopsWithService() { delayedHome(true); }
    @Test public void activeServiceStillRetriesHome() { delayedHome(false); }

    @Test public void unassignedLiveKeysReachForegroundWindowWithoutOwningVolumeOrPower() {
        var ctrl=Robolectric.buildService(RemoteKeyService.class).create();
        try {
            RemoteKeyService service=ctrl.get();
            for(int key:new int[]{KeyEvent.KEYCODE_MENU,KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER,KeyEvent.KEYCODE_LAST_CHANNEL,KeyEvent.KEYCODE_CHANNEL_UP,
                    KeyEvent.KEYCODE_CHANNEL_DOWN,KeyEvent.KEYCODE_5,KeyEvent.KEYCODE_NUMPAD_2,
                    KeyEvent.KEYCODE_VOLUME_UP,KeyEvent.KEYCODE_VOLUME_DOWN,KeyEvent.KEYCODE_POWER}) {
                long now=SystemClock.uptimeMillis();
                KeyEvent down=new KeyEvent(now,now,KeyEvent.ACTION_DOWN,key,0);
                assertFalse(KeyEvent.keyCodeToString(key),service.onKeyEvent(down));
                assertFalse(service.onKeyEvent(KeyEvent.changeTimeRepeat(down,now+600,1)));
                assertFalse(service.onKeyEvent(KeyEvent.changeAction(down,KeyEvent.ACTION_UP)));
            }
        } finally { ctrl.destroy(); }
    }

    @Test public void localTimerReopenKeepsVolumeAndIgnoresOldDismissal() {
        var ctrl=Robolectric.buildService(RemoteKeyService.class).create();
        var service=ctrl.get();
        var overlay=new TimerOverlay(service,false);
        setField(service,"overlay",overlay);
        try {
            var prefs=service.getSharedPreferences("local_timer_menu",0);
            prefs.edit().putInt("rivendell_volume",0).apply();
            overlay.toggle();
            assertTrue(overlay.isShowing());
            assertTrue(overlay.handleKey(KeyEvent.KEYCODE_DPAD_DOWN));
            assertTrue(overlay.handleKey(KeyEvent.KEYCODE_DPAD_CENTER));
            assertNotNull(getField(overlay,"choiceCard"));
            assertTrue(overlay.handleKey(KeyEvent.KEYCODE_DPAD_DOWN));
            assertTrue(overlay.handleKey(KeyEvent.KEYCODE_ENTER));
            assertEquals(30,prefs.getInt("rivendell_volume",-1));
            assertTrue(overlay.handleKey(KeyEvent.KEYCODE_BACK));
            assertFalse(overlay.isShowing());
            overlay.show(true);
            waitMs(320);
            assertTrue(overlay.isShowing());
            android.widget.TextView[] labels=getField(overlay,"values");
            assertEquals("30%",labels[1].getText().toString());
            overlay.hide();
            waitMs(300);
            assertNull(getField(overlay,"root"));
            assertNull(getField(overlay,"controls"));
            assertNull(labels[1]);
            assertFalse(overlay.handleKey(KeyEvent.KEYCODE_ENTER));
        } finally { ctrl.destroy(); }
    }

    @Test public void rejectedLocalTimerWindowCanReopen() {
        var ctrl=Robolectric.buildService(RemoteKeyService.class).create();
        var overlay=new TimerOverlay(ctrl.get(),false);
        setField(ctrl.get(),"overlay",overlay);
        WindowManager original=getField(overlay,"windows");
        try {
            WindowManager rejected=(WindowManager)Proxy.newProxyInstance(WindowManager.class.getClassLoader(),
                    new Class<?>[]{WindowManager.class},(p,m,a)->{
                        if ("addView".equals(m.getName())) throw new WindowManager.BadTokenException("rejected");
                        return null;
                    });
            setField(overlay,"windows",rejected);
            overlay.show();
            assertFalse(overlay.isShowing());
            assertNull(getField(overlay,"root"));
            assertNull(getField(overlay,"controls"));
            setField(overlay,"windows",original);
            overlay.toggle();
            assertTrue(overlay.isShowing());
        } finally { ctrl.destroy(); }
        assertFalse(overlay.isShowing());
        assertNull(getField(overlay,"root"));
    }

    private void delayedHome(boolean stop) {
        Application app=RuntimeEnvironment.getApplication();
        var ctrl=Robolectric.buildService(RemoteKeyService.class).create();
        RemoteKeyService service=ctrl.get();
        var event=AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
        event.setClassName("TestActivity");
        event.setPackageName("com.google.android.apps.tv.launcherx");
        setField(service,"homeSequence",1L);
        setField(service,"lastHomeAt",SystemClock.elapsedRealtime());
        service.onAccessibilityEvent(event);
        assertNull(shadowOf(app).getNextStartedActivity());
        if (stop) ctrl.destroy();
        waitMs(150);
        var launched=shadowOf(app).getNextStartedActivity();
        if (stop) assertNull(launched);
        else {
            ctrl.destroy();
            assertNotNull(launched);
            assertEquals(MainActivity.class.getName(),launched.getComponent().getClassName());
        }
    }

    @Test public void rejectedHaierWindowRestoresHome() throws Exception { haier(true,false); }
    @Test public void normalHaierDismissalRestoresHome() throws Exception { haier(false,false); }
    @Test public void stoppingBeforeDeferredShowRestoresHome() throws Exception { haier(false,true); }

    private void haier(boolean reject, boolean stop) throws Exception {
        CatalogTest f=new CatalogTest();
        var ctrl=Robolectric.buildService(RemoteKeyService.class).create();
        boolean destroyed=false;
        try {
            f.setup();
            f.home.onBackPressed(); f.tick();
            callInstanceMethod(f,"openQuickSettings");
            assertNotNull(getField(f.home,"settingsPanel"));
            var service=ctrl.get();
            var overlay=new HaierTimerOverlay(service);
            setField(service,"haierOverlay",overlay);
            AtomicBoolean rejected=new AtomicBoolean();
            if (reject) {
                WindowManager windows=(WindowManager)Proxy.newProxyInstance(WindowManager.class.getClassLoader(),
                        new Class<?>[]{WindowManager.class},(p,m,a)->{
                            if (m.getName().equals("addView")) {
                                rejected.set(true);
                                throw new WindowManager.BadTokenException("injected rejection");
                            }
                            return null;
                        });
                setField(overlay,"windows",windows);
            }
            KeyEvent down=new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_STEM_1);
            RemoteButtonConfig.setAction(service,RemoteButtonConfig.key(down),RemoteButtonConfig.TIMERS);
            assertTrue(service.onKeyEvent(down));
            assertTrue(service.onKeyEvent(KeyEvent.changeAction(down,KeyEvent.ACTION_UP)));
            assertEquals(Boolean.TRUE,getField(f.home,"timerOverlayPending"));
            if (stop) {
                ctrl.destroy();
                destroyed=true;
            }
            waitMs(700);
            assertEquals(reject,rejected.get());
            if (!reject && !stop) {
                assertTrue(overlay.isShowing());
                overlay.hide();
                waitMs(300);
            }
            assertFalse(overlay.isShowing());
            assertNull(getField(f.home,"settingsPanel"));
            assertEquals(Boolean.FALSE,getField(f.home,"timerOverlayPending"));
            assertTrue(f.chrome.isShown());
            assertNull(getField(overlay,"root"));
            assertNull(getField(overlay,"controls"));
            for (android.view.View row : (android.view.View[])getField(overlay,"rows")) assertNull(row);
        } finally {
            if (!destroyed) ctrl.destroy();
            f.close();
        }
    }

    @Test public void previewScheduledByOverlayStopsWithService() {
        var ctrl=Robolectric.buildService(RemoteKeyService.class).create();
        var overlay=new HaierTimerOverlay(ctrl.get());
        setField(ctrl.get(),"haierOverlay",overlay);
        overlay.show();
        assertTrue(overlay.isShowing());
        overlay.handleKey(KeyEvent.KEYCODE_DPAD_DOWN);
        overlay.handleKey(KeyEvent.KEYCODE_DPAD_DOWN);
        overlay.handleKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertFalse(overlay.isShowing());
        ctrl.destroy();
        waitMs(300);
        assertNull(shadowOf(RuntimeEnvironment.getApplication()).getNextStartedActivity());
    }

    @Test public void gracePeriodBelongsToTheScheduledDay() {
        var now=LocalDateTime.of(2026,12,31,23,59,32);
        assertEquals("2026-12-31_23:59",RemoteKeyService.wakeOccurrence("23:59",now));
        assertEquals("2026-12-31_23:59",RemoteKeyService.wakeOccurrence("23:59",now.plusMinutes(2)));
        assertNull(RemoteKeyService.wakeOccurrence("23:59",now.plusMinutes(3)));
        assertNull(RemoteKeyService.wakeOccurrence("23:59",now.minusMinutes(1)));
    }

    public static class RejectOnce extends RemoteKeyService {
        int attempts;
        @Override public void startActivity(Intent intent) {
            assertEquals(WakeVideoActivity.class.getName(), intent.getComponent().getClassName());
            if (++attempts==1) throw new SecurityException("injected rejection");
        }
    }

    @Test public void refusedWakeMayRetryButSuccessfulWakeIsNeverRepeated() {
        var ctrl=Robolectric.buildService(RejectOnce.class).create();
        try {
            var service=ctrl.get();
            setField(service,"isHaier",true);
            var settings=service.getContentResolver();
            Settings.Global.putInt(settings,"tv_timer_power_on_time_type_entry_values",1);
            Settings.Global.putString(settings,"tv_timer_power_on_timer_values",
                    LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm",Locale.ROOT)));
            var prefs=service.getSharedPreferences("haier_timers",0);
            callInstanceMethod(service,"maybeStartScheduledRivendell");
            assertEquals(1,service.attempts);
            assertFalse(prefs.contains("last_wake_video"));
            callInstanceMethod(service,"maybeStartScheduledRivendell");
            assertTrue(prefs.contains("last_wake_video"));
            callInstanceMethod(service,"maybeStartScheduledRivendell");
            assertEquals(2,service.attempts);
        } finally { ctrl.destroy(); }
    }
}
