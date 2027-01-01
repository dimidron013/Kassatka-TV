package tv.nature.home;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Intent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ComponentName;
import android.content.IntentFilter;
import android.content.pm.ResolveInfo;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;
import android.view.InputDevice;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.Set;

public class RemoteKeyService extends AccessibilityService {
    private static final String PATCHWALL_PACKAGE = "com.mitv.tvhome.atv";
    private static final String PATCHWALL_ENTRY = "com.mitv.tvhome.atv.app.PatchWallActivity";
    private static volatile WeakReference<RemoteKeyService> currentService = new WeakReference<>(null);
    private long lastTimerAt;
    private final KeyPressTracker keyPresses = new KeyPressTracker();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final VolumeKeyWindow volumeWindow=new VolumeKeyWindow(new VolumeKeyWindow.Filter() {
        public boolean busy() {
            return isTimerPanelShowing() || timerActivityVisible || keyPresses.hasCapturedKey()
                    || WakeVideoActivity.isScreensaverShowing();
        }
        public boolean request(boolean enabled) {
            try {
                AccessibilityServiceInfo info=getServiceInfo();
                if (info==null) return false;
                if (enabled) info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
                else info.flags &= ~AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
                setServiceInfo(info);
                Log.i("NatureTVKey","Volume filter="+enabled);
                return true;
            } catch (RuntimeException unavailable) {
                Log.w("NatureTVKey","Volume filter update failed");
                return false;
            }
        }
    },ui);

    static void refreshVolumeMode() {
        RemoteKeyService s=currentService.get();
        if (s!=null) s.volumeWindow.configure(s);
    }

    static boolean testVolume(boolean start) {
        RemoteKeyService s=currentService.get();
        if (s==null) return false;
        if (start) return s.volumeWindow.startTest();
        if (s.volumeWindow.testing()) s.volumeWindow.restore();
        return false;
    }
    private final Runnable startScreensaver = this::maybeStartScreensaver;
    private final SharedPreferences.OnSharedPreferenceChangeListener screensaverChanged =
            (preferences, key) -> scheduleScreensaver();
    private TimerOverlay overlay;
    private HaierTimerOverlay haierOverlay;
    private boolean timerActivityVisible;
    private boolean hasTimerCompanion;
    private boolean isHaier;
    private boolean isXiaomi;
    private final Set<String> stockHomePackages = new HashSet<>();
    private long lastStockRedirectAt;
    private String lastWindow;
    private String lastIdleBlock;
    private boolean homeIntercepted;
    private long lastHomeAt;
    private long homeSequence;
    private long reassertedSequence;
    private boolean screenReceiverRegistered;
    private boolean systemDreaming;
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_DREAMING_STARTED.equals(intent.getAction())) {
                systemDreaming = true;
                ui.removeCallbacks(startScreensaver);
            } else if (Intent.ACTION_DREAMING_STOPPED.equals(intent.getAction())) {
                systemDreaming = false;
                scheduleScreensaver();
            } else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                systemDreaming = false;
                scheduleScreensaver();
                ui.postDelayed(RemoteKeyService.this::maybeStartScheduledRivendell, 1200);
            }
        }
    };

    @Override protected void onServiceConnected() {
        try {
            getPackageManager().getPackageInfo("tv.nature.volume.boot", 0);
            hasTimerCompanion = true;
        } catch (android.content.pm.PackageManager.NameNotFoundException unavailable) {
            hasTimerCompanion = false;
        }
        isHaier = "Haier".equalsIgnoreCase(Build.MANUFACTURER);
        isXiaomi = Build.MANUFACTURER.toLowerCase(java.util.Locale.ROOT)
                .contains("xiaomi") || "MiTV".equalsIgnoreCase(Build.MANUFACTURER)
                || Build.BRAND.toLowerCase(java.util.Locale.ROOT).contains("xiaomi");
        Intent homeQuery = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo resolved : getPackageManager().queryIntentActivities(homeQuery, 0)) {
            if (resolved.activityInfo != null && !getPackageName().equals(
                    resolved.activityInfo.packageName))
                stockHomePackages.add(resolved.activityInfo.packageName);
        }
        // Some TV firmwares publish their Settings package as a HOME candidate.
        // Redirecting every window in that package would immediately close Settings.
        stockHomePackages.remove("com.android.tv.settings");
        ResolveInfo settings = getPackageManager().resolveActivity(
                new Intent(Settings.ACTION_SETTINGS), 0);
        if (settings != null && settings.activityInfo != null)
            stockHomePackages.remove(settings.activityInfo.packageName);
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) {
            DiagnosticLog.add(this, "Service connection lost before configuration");
            return;
        }
        info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        setServiceInfo(info);
        if (isHaier && !hasTimerCompanion) {
            haierOverlay = new HaierTimerOverlay(this);
            ui.postDelayed(this::maybeStartScheduledRivendell, 1500);
        } else overlay = new TimerOverlay(this, hasTimerCompanion);
        try {
            IntentFilter screenOn = new IntentFilter(Intent.ACTION_SCREEN_ON);
            screenOn.addAction(Intent.ACTION_DREAMING_STARTED);
            screenOn.addAction(Intent.ACTION_DREAMING_STOPPED);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                registerReceiver(screenReceiver, screenOn, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(screenReceiver, screenOn);
            screenReceiverRegistered = true;
        } catch (RuntimeException error) {
            Log.w("NatureTVKey", "Screen-on listener unavailable", error);
        }
        currentService = new WeakReference<>(this);
        volumeWindow.configure(this);
        ScreenSaverPrefs.get(this).registerOnSharedPreferenceChangeListener(screensaverChanged);
        scheduleScreensaver();
        Log.i("NatureTVKey", "connected flags=" + info.flags
                + " timerCompanion=" + hasTimerCompanion);
        ExitContext.service(true);
        DiagnosticLog.add(this, "Service connected; manufacturer=" + Build.MANUFACTURER
                + "; companion=" + hasTimerCompanion + "; homePackages="
                + stockHomePackages.size());
    }

    static boolean showGlassTimers() {
        return showGlassTimers(false);
    }

    static boolean showGlassTimers(boolean sleep) {
        RemoteKeyService service = currentService.get();
        if (service == null) return false;
        service.volumeWindow.restore();
        if (service.haierOverlay != null) {
            service.haierOverlay.show(sleep);
            return service.haierOverlay.isShowing();
        }
        if (service.overlay != null) {
            service.overlay.show(sleep);
            return service.overlay.isShowing();
        }
        return false;
    }

    static boolean isConnected() {
        return currentService.get() != null;
    }

    static boolean isEnabled(Context context) {
        String services = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (services == null) return false;
        ComponentName component = new ComponentName(context, RemoteKeyService.class);
        for (String service : services.split(":")) {
            if (component.equals(ComponentName.unflattenFromString(service))) return true;
        }
        return false;
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event.getPackageName() == null) return;
        String pkg = event.getPackageName().toString();
        String window = pkg + "/" + String.valueOf(event.getClassName());
        if (!window.equals(lastWindow)) {
            lastWindow = window;
            lastIdleBlock = null;
            if (!WakeVideoActivity.isScreensaverShowing()) scheduleScreensaver();
        }
        if (isXiaomi && stockHomePackages.contains(pkg)
                && !String.valueOf(event.getClassName()).toLowerCase(
                        java.util.Locale.ROOT).contains("setting")
                && !RemoteButtonConfig.SYSTEM.equals(RemoteButtonConfig.action(this, "home"))
                && SystemClock.elapsedRealtime() - lastStockRedirectAt > 5000L) {
            lastStockRedirectAt = SystemClock.elapsedRealtime();
            DiagnosticLog.add(this, "Stock Home appeared: " + pkg);
            ExitContext.stock();
            ui.postDelayed(this::openHome, 100);
        }
        if (!hasTimerCompanion && "com.google.android.apps.tv.launcherx".equals(pkg)
                && SystemClock.elapsedRealtime() - lastHomeAt < 4000L
                && reassertedSequence != homeSequence) {
            reassertedSequence = homeSequence;
            DiagnosticLog.add(this, "Home retry after Google TV");
            ui.postDelayed(this::openHome, 80);
        }
        if ("tv.nature.volume.boot".equals(pkg)) {
            if (event.getClassName() != null &&
                    "tv.nature.volume.boot.TimerActivity".contentEquals(event.getClassName()))
                timerActivityVisible = true;
        } else {
            timerActivityVisible = false;
        }
        if (PATCHWALL_PACKAGE.equals(pkg) && event.getClassName() != null &&
                PATCHWALL_ENTRY.contentEquals(event.getClassName())) {
            Log.i("NatureTVKey", "PatchWall entry opened");
            if (overlay != null) overlay.show();
        }
    }

    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        volumeWindow.destroy(this);
        // This handler belongs only to this service. A delayed Home, timer or
        // shortcut must not outlive the connection that received the key.
        ui.removeCallbacksAndMessages(null);
        ScreenSaverPrefs.get(this).unregisterOnSharedPreferenceChangeListener(screensaverChanged);
        if (currentService.get() == this) {
            currentService=new WeakReference<>(null);
            DiagnosticLog.add(this,"Service disconnected");
            ExitContext.service(false);
        }
        if (screenReceiverRegistered) {
            try { unregisterReceiver(screenReceiver); } catch (RuntimeException ignored) { }
            screenReceiverRegistered = false;
        }
        if (overlay != null) overlay.destroy();
        if (haierOverlay != null) haierOverlay.destroy();
        super.onDestroy();
    }

    @Override protected boolean onKeyEvent(KeyEvent event) {
        if (event.getAction()!=KeyEvent.ACTION_DOWN || event.getRepeatCount()!=0)
            return dispatchRemoteKey(event);
        long received=SystemClock.uptimeMillis();
        try {
            return dispatchRemoteKey(event);
        } finally {
            ExitContext.remote(event.getEventTime(),received,SystemClock.uptimeMillis());
        }
    }

    private boolean dispatchRemoteKey(KeyEvent event) {
        VolumeProbe.observe(event,true);
        String key = event.getDeviceId() + ":" + event.getKeyCode() + ":" + event.getScanCode();
        if (event.getAction() == KeyEvent.ACTION_UP) {
            boolean owned = keyPresses.owns(key, event.getDownTime());
            keyPresses.release(key);
            if (owned) {
                if (event.getKeyCode() == KeyEvent.KEYCODE_HOME) homeIntercepted = false;
                RemoteButtonsActivity.captureKey(event);
                return true;
            }
        } else if (event.getAction() == KeyEvent.ACTION_DOWN) {
            boolean arrow = isArrow(event.getKeyCode());
            if (keyPresses.owns(key, event.getDownTime())) {
                if (keyPresses.repeats(key) && isTimerPanelShowing()) handleOwnedKey(event);
                return true;
            }
            keyPresses.release(key);
            boolean repeatArrows = arrow && isTimerPanelShowing();
            boolean consumed = handleOwnedKey(event);
            if (consumed) keyPresses.capture(key, event.getDownTime(), repeatArrows);
            return consumed;
        }
        return handleOwnedKey(event);
    }

    private boolean isTimerPanelShowing() {
        return overlay != null && overlay.isShowing()
                || haierOverlay != null && haierOverlay.isShowing();
    }

    private boolean isArrow(int code) {
        return code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    private boolean handleOwnedKey(KeyEvent event) {
        int code = event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() > 0
                && isOverlayNavigation(code) && !isArrow(code) && isTimerPanelShowing())
            return true;
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
                || code == KeyEvent.KEYCODE_VOLUME_MUTE) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                scheduleScreensaver();
                WakeVideoActivity.closeScreensaver();
            }
            return false;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            scheduleScreensaver();
            if (WakeVideoActivity.closeScreensaver()
                    && code != KeyEvent.KEYCODE_POWER && code != KeyEvent.KEYCODE_VOLUME_UP
                    && code != KeyEvent.KEYCODE_VOLUME_DOWN
                    && code != KeyEvent.KEYCODE_VOLUME_MUTE) return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0
                && (code == KeyEvent.KEYCODE_HOME || code == KeyEvent.KEYCODE_STEM_1))
            DiagnosticLog.add(this, "Key code=" + code + " scan=" + event.getScanCode());
        if (RemoteButtonsActivity.captureKey(event)) return true;
        String assigned = RemoteButtonConfig.action(this, RemoteButtonConfig.key(event));
        if (!RemoteButtonConfig.DEFAULT.equals(assigned)) {
            if (RemoteButtonConfig.SYSTEM.equals(assigned)) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                performAssignedAction(assigned);
            return true;
        }
        if (code == KeyEvent.KEYCODE_HOME && isXiaomi) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                if (overlay != null && overlay.isShowing()) overlay.hide();
                openHome();
            }
            return true;
        }
        if (overlay != null && overlay.isShowing()) {
            if (code == KeyEvent.KEYCODE_BUTTON_4) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                    toggleOverlay();
                return true;
            }
            if (isOverlayNavigation(code)) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) overlay.handleKey(code);
                return true;
            }
        }
        if (!hasTimerCompanion) {
            if (haierOverlay != null && haierOverlay.isShowing()) {
                if (code == KeyEvent.KEYCODE_HOME && event.getAction() == KeyEvent.ACTION_DOWN)
                    haierOverlay.hide();
                else if (isOverlayNavigation(code)) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN)
                        haierOverlay.handleKey(code);
                    return true;
                }
            }
            if (isHaierNetflixKey(event)) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                    toggleHaierOverlay();
                return true;
            }
            if (isHaierShortcutKey(event)) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    if (haierOverlay != null && haierOverlay.isShowing()) haierOverlay.hide();
                    ui.post(() -> openHaierShortcut(code));
                }
                return true;
            }
            if (overlay != null && code == KeyEvent.KEYCODE_BUTTON_4) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                    toggleOverlay();
                return true;
            }
            if (code != KeyEvent.KEYCODE_HOME || !isHaier) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) {
                    homeIntercepted = true;
                    lastHomeAt = SystemClock.elapsedRealtime();
                    homeSequence++;
                    openHome();
                }
                return homeIntercepted;
            }
            if (event.getAction() == KeyEvent.ACTION_UP) {
                boolean consumed = homeIntercepted;
                homeIntercepted = false;
                return consumed;
            }
            return homeIntercepted;
        }
        if (overlay != null && overlay.isShowing()) {
            if (code == KeyEvent.KEYCODE_HOME) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) overlay.hide();
                return false;
            }
            if (isOverlayNavigation(code)) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) overlay.handleKey(code);
                return true;
            }
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN &&
                (code == KeyEvent.KEYCODE_BUTTON_4 || code == KeyEvent.KEYCODE_BACK)) {
            Log.i("NatureTVKey", "key=" + code);
        }
        if (code != KeyEvent.KEYCODE_BUTTON_4) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            if (timerActivityVisible) openTimers();
            else toggleOverlay();
        }
        return true;
    }

    private void performAssignedAction(String action) {
        if (RemoteButtonConfig.HOME.equals(action)) {
            if (haierOverlay != null && haierOverlay.isShowing()) haierOverlay.hide();
            if (overlay != null && overlay.isShowing()) overlay.hide();
            lastHomeAt = SystemClock.elapsedRealtime();
            homeSequence++;
            openHome();
        } else if (RemoteButtonConfig.TIMERS.equals(action)) {
            if (haierOverlay != null) toggleHaierOverlay();
            else if (overlay != null) toggleOverlay();
            else Toast.makeText(this, UiLanguage.text(R.string.ui_timers_unavailable_on_this_tv,"Панель таймеров недоступна на этом ТВ"),
                    Toast.LENGTH_SHORT).show();
        } else if (action.startsWith("app:")) {
            String pkg = action.substring(4);
            if (haierOverlay != null && haierOverlay.isShowing()) haierOverlay.hide();
            if (overlay != null && overlay.isShowing()) overlay.hide();
            ui.post(() -> openApp(pkg));
        }
    }

    private void scheduleScreensaver() {
        ui.removeCallbacks(startScreensaver);
        int minutes = ScreenSaverPrefs.minutes(this);
        if (minutes > 0 && !systemDreaming) ui.postDelayed(startScreensaver, minutes * 60_000L);
    }

    private void maybeStartScreensaver() {
        if (systemDreaming || ScreenSaverPrefs.minutes(this) == 0 || WakeVideoActivity.isScreensaverShowing())
            return;
        boolean home=MainActivity.idleHomeFocused();
        String reason=isTimerPanelShowing() ? "panel" : IdleSaver.blockReason(this,lastWindow,home);
        if (reason==null && IdleSaver.blockedByPlayback(this,home)) reason="playback";
        if (reason!=null) {
            if (!reason.equals(lastIdleBlock)) {
                lastIdleBlock=reason;
                DiagnosticLog.add(this,"Screensaver skipped: "+reason);
            }
            scheduleScreensaver();
            return;
        }
        lastIdleBlock=null;
        try {
            Intent scene = IdleSaver.intent(this,home ? "home" : "app")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                            | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
            startActivity(scene);
        } catch (RuntimeException error) {
            DiagnosticLog.add(this, "Screensaver failed: " + error.getClass().getSimpleName());
            scheduleScreensaver();
        }
    }

    private void dispatchApp(Intent intent) {
        ExitContext.begin("launch");
        boolean sent=false;
        try {
            startActivity(intent);
            sent=true;
        } finally {ExitContext.sent("launch",sent);}
    }

    private void openApp(String pkg) {
        try {
            Intent launch = getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
            if (launch == null) launch = getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch == null) {
                Toast.makeText(this, UiLanguage.text(R.string.ui_app_missing,"Приложение не найдено"), Toast.LENGTH_SHORT).show();
                return;
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            dispatchApp(launch);
        } catch (RuntimeException error) {
            Log.w("NatureTVKey", "Assigned app launch failed for " + pkg, error);
            Toast.makeText(this, UiLanguage.text(R.string.ui_cannot_open_app,"Не удалось открыть приложение"), Toast.LENGTH_SHORT).show();
        }
    }

    private void openHome() {
        ExitContext.begin("home");
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.setClass(this, MainActivity.class);
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP
                    | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            Log.d("NatureTVKey", "Home request noWindowAnimation");
            startActivity(home);
            ExitContext.sent("home",true);
            Log.i("NatureTVKey", "Home opened Kassatka-TV as HOME task");
        } catch (RuntimeException error) {
            Log.w("NatureTVKey", "Home launch failed", error);
            ExitContext.sent("home",false);
            DiagnosticLog.add(this, "Home failed: " + error.getClass().getSimpleName());
        }
    }

    /** Only a real Haier power-on schedule can trigger the optional wake video. */
    private void maybeStartScheduledRivendell() {
        if (!isHaier) return;
        int volume = getSharedPreferences("haier_timers", 0)
                .getInt("rivendell_volume", 30);
        if (volume <= 0) return;
        try {
            if (Settings.Global.getInt(getContentResolver(),
                    "tv_timer_power_on_time_type_entry_values", 0) == 0) return;
            String raw = Settings.Global.getString(getContentResolver(),
                    "tv_timer_power_on_timer_values");
            if (raw == null || !raw.matches("[0-9]{2}:[0-9]{2}")) return;
            String once = wakeOccurrence(raw, LocalDateTime.now());
            if (once == null) return;
            if (once.equals(getSharedPreferences("haier_timers", 0)
                    .getString("last_wake_video", ""))) return;
            Intent play = new Intent(this, WakeVideoActivity.class);
            play.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            play.putExtra("wake_video_volume", volume);
            startActivity(play);
            getSharedPreferences("haier_timers", 0).edit()
                    .putString("last_wake_video", once).apply();
            Log.i("NatureTVKey", "Started Rivendell after Haier power-on timer");
        } catch (RuntimeException error) {
            Log.w("NatureTVKey", "Haier wake video unavailable", error);
        }
    }

    // The two-minute grace window belongs to the scheduled day even after midnight.
    static String wakeOccurrence(String raw, LocalDateTime now) {
        LocalTime scheduled = LocalTime.parse(raw);
        for (int minutes = 0; minutes <= 2; minutes++) {
            LocalDateTime candidate = now.minusMinutes(minutes);
            if (candidate.getHour() == scheduled.getHour() && candidate.getMinute() == scheduled.getMinute())
                return candidate.toLocalDate() + "_" + raw;
        }
        return null;
    }

    private boolean isHaierNetflixKey(KeyEvent event) {
        if (!isHaier || event.getKeyCode() != KeyEvent.KEYCODE_STEM_1
                || event.getScanCode() != 165) return false;
        InputDevice device = InputDevice.getDevice(event.getDeviceId());
        return device != null && device.getVendorId() == 0x005d
                && device.getProductId() == 0x0001;
    }

    private boolean isHaierShortcutKey(KeyEvent event) {
        if (!isHaier || event.getScanCode() != 240) return false;
        int code = event.getKeyCode();
        if (code != 129 && code != 200 && code != 250 && code != 249) return false;
        InputDevice device = InputDevice.getDevice(event.getDeviceId());
        return device != null && device.getVendorId() == 0x005d
                && device.getProductId() == 0x0001;
    }

    private void openHaierShortcut(int code) {
        String pkg;
        if (code == 129) pkg = "com.gsgroup.tricoloronline";       // EVO
        else if (code == 200) pkg = "top.rootu.lampa";            // WinK
        else if (code == 250) pkg = "ru.ivi.client";              // Okko
        else if (code == 249) pkg = "tv.emby.embyatv";            // PrimeVideo
        else return;
        try {
            Intent launch = getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
            if (launch == null) launch = getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch == null) {
                Toast.makeText(this, UiLanguage.text(R.string.ui_app_missing,"Приложение не найдено"), Toast.LENGTH_SHORT).show();
                return;
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            dispatchApp(launch);
            Log.i("NatureTVKey", "Haier shortcut " + code + " opened " + pkg);
        } catch (RuntimeException error) {
            Log.w("NatureTVKey", "Haier shortcut failed for " + pkg, error);
            Toast.makeText(this, UiLanguage.text(R.string.ui_cannot_open_app,"Не удалось открыть приложение"), Toast.LENGTH_SHORT).show();
        }
    }

    private void toggleHaierOverlay() {
        if (haierOverlay == null) return;
        if (SceneLibraryActivity.closeForTimer() || WallpaperLibraryActivity.closeForTimer() || MainActivity.closeSettingsForTimer())
            ui.postDelayed(() -> haierOverlay.show(), 80);
        else haierOverlay.toggle();
    }

    void openTimerItem(Intent intent) {
        try {
            startActivity(intent);
        } catch (RuntimeException error) {
            DiagnosticLog.add(this, "Timer activity failed: " + error.getClass().getSimpleName());
            Toast.makeText(this, UiLanguage.text(R.string.ui_cannot_open_app,"Не удалось открыть приложение"),
                    Toast.LENGTH_SHORT).show();
        }
    }

    void openHaierTimers() {
        try {
            Intent timers = new Intent().setClassName("com.android.tv.settings",
                    "com.android.tv.settings.partnercustomizer.timer.TimerSetActivity");
            timers.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                    | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
            startActivity(timers);
            Log.i("NatureTVKey", "Netflix opened Haier timers");
        } catch (RuntimeException error) {
            Log.w("NatureTVKey", "Haier timers unavailable", error);
        }
    }

    private boolean isOverlayNavigation(int code) {
        return code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_DPAD_UP ||
                code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_DPAD_LEFT ||
                code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_CENTER ||
                code == KeyEvent.KEYCODE_ENTER;
    }

    private void toggleOverlay() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastTimerAt < 350) return;
        lastTimerAt = now;
        if (overlay == null) return;
        if (SceneLibraryActivity.closeForTimer() || WallpaperLibraryActivity.closeForTimer() || MainActivity.closeSettingsForTimer()) {
            ui.postDelayed(() -> {
                if (overlay != null) overlay.show();
                if (overlay == null || !overlay.isShowing())
                    MainActivity.setTimerOverlayPending(false);
            }, 80);
        } else overlay.toggle();
    }

    private void openTimers() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastTimerAt < 1000) return;
        lastTimerAt = now;
        try {
            Intent timers = new Intent().setClassName("tv.nature.volume.boot",
                    "tv.nature.volume.boot.TimerActivity");
            timers.setAction("tv.nature.volume.boot.TOGGLE_TIMERS");
            timers.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(timers);
        } catch (RuntimeException error) {
            Log.w("NatureTVKey", "timer panel unavailable", error);
        }
    }
}
