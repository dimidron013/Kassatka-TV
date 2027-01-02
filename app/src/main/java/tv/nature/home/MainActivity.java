package tv.nature.home;

import android.app.Activity;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.net.NetworkInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.json.JSONObject;

public class MainActivity extends LocalizedActivity {
    private static final AccelerateDecelerateInterpolator FOCUS_EASING =
            new AccelerateDecelerateInterpolator();
    private static final String TIMER_PANEL_ACTION = "tv.nature.home.TIMER_PANEL";
    private static final long DOCK_IDLE_MS = 20_000L;
    private static WeakReference<MainActivity> currentHome = new WeakReference<>(null);
    private static final String STORE_PKG = "com.android.vending";
    private static final int CAMP_WALLPAPER = 3;
    private static final int OCEAN_WALLPAPER = 4;
    private static final int RIVENDELL_WALLPAPER = 6;
    private static final int DEFAULT_WALLPAPER = 0;
    static final int MAX_FAVORITES = 9;
    private static final int VISIBLE_FAVORITES = 6;
    private boolean phone;
    private boolean verticalPhone;
    private static final long WEATHER_INTERVAL_MS = 30L * 60L * 1000L;
    private static final String DEFAULT_WEATHER_CITY = "";
    // These are curated nature photos. The app downloads them only in the background
    // and always has bundled images available when the TV is offline.
    private static final String[] PHOTO_URLS = {
            "https://images.unsplash.com/photo-1441974231531-c6227db76b6e?w=1920&h=1080&fit=crop&q=78",
            "https://images.unsplash.com/photo-1470071459604-3b5ec3a7fe05?w=1920&h=1080&fit=crop&q=78",
            "https://images.unsplash.com/photo-1500534623283-312aade485b7?w=1920&h=1080&fit=crop&q=78"
    };
    private static final int[] FALLBACKS = {R.drawable.nature_1, R.drawable.nature_2, R.drawable.nature_3, R.drawable.tenet_inspired_camp};
    private final Handler handler = new Handler(Looper.getMainLooper());
    private AppIconLoader iconLoader;
    private CatalogIndex catalogIndex;
    private final BroadcastReceiver packageChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (foreground) catalogIndex.refresh();
        }
    };
    private final BroadcastReceiver timerPanelReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            timerPanelOpen = intent.getBooleanExtra("visible", false);
            ExitContext.screen(diagnosticScreen());
            if (timerPanelOpen) closeControls();
            timerOverlayPending = false;
            animateHomeChrome(canShowHomeChrome());
        }
    };
    private final List<String> favorites = new ArrayList<>();
    private boolean favoritesDirty;
    private final Runnable rotate = new Runnable() {
        @Override public void run() {
            if (!foreground || wallpaperInterval() == 0) return;
            int next = wallpaperLibrary.nextVisible(wallpaperIndex);
            if (next == wallpaperIndex) return;
            selectWallpaper(next);
            scheduleWallpaperRotation();
        }
    };
    private final Runnable refreshStatus = new Runnable() {
        @Override public void run() {
            if (deferStatus && foreground && settingsPanel==null) {
                long remaining=returnDelayMs();
                if (remaining>0) { handler.postDelayed(this,remaining+16); return; }
                deferStatus=false;
                bindResumeShelf(getPreferences(MODE_PRIVATE));
                scheduleContext();
            }
            updateNetworkStatus();
            checkVisibleHome();
            maybeFetchWeather();
            handler.postDelayed(this, 15_000L);
        }
    };
    private final Runnable hideIdleDock = this::hideDockForIdle;
    private ImageView wallpaper;
    private final WallpaperPhotos photos = new WallpaperPhotos();
    private int wallpaperGeneration;
    private View scrim;
    private Bitmap shadeStrip;
    private boolean shadedPoster;
    private SurfaceView videoWallpaper;
    private PhotoSurface photoSurface;
    private MediaPlayer videoPlayer;
    private RivendellWallpaper silentWallpaper;
    private boolean useSystemWallpaperPlayer;
    private boolean videoFrameReady, pausedForMenu;
    private boolean foreground;
    private final Runnable startIdleScreensaver = () -> {
        if (!foreground || RemoteKeyService.isConnected() || ScreenSaverPrefs.minutes(this)==0) return;
        if (!idleHomeFocused() || IdleSaver.blockedByPlayback(this,true)) {
            scheduleHomeScreensaver();
            return;
        }
        try {
            startActivity(IdleSaver.intent(this,"home"));
        } catch (RuntimeException error) {
            DiagnosticLog.add(this,"Screensaver failed: "+error.getClass().getSimpleName());
            scheduleHomeScreensaver();
        }
    };
    private boolean homeVisible;
    private boolean timerPanelOpen;
    private boolean timerOverlayPending;
    private boolean wallpaperLibraryVisible;
    private SettingsPanel settingsPanel, preparedSettings;
    private final Runnable warmSettings=this::prepareSettings;
    private boolean settingsFromCatalog;
    private HomeSettingsHint settingsHint;
    private final Runnable expireSettingsHint=this::dismissSettingsHint;
    private HomeControls controls;
    private boolean returnToIptvControl;
    private HomeControls preparedControls;
    private HomeControls settingsOrigin;
    private SettingsMorph settingsMorph;
    private ImageView centerButton;
    private View quickOrigin;
    private String favoritesAtSettingsOpen;
    private boolean restoringSettings;
    private boolean deferStatus;
    private int resumeGeneration;
    private boolean sceneLibraryVisible;
    private boolean inputSourcesVisible;
    private boolean dockAutoHidden;
    private ResumeShelf resumeShelf;
    private IptvPanel iptv;
    private IptvReminderHost liveReminders;
    private TextView liveShortcut;
    private final HomeCallouts callouts=new HomeCallouts();
    private long liveRevision=-1;
    private long folderRevision=-1;
    private IptvFolders.Selection liveFolder;
    private IptvStore.Snapshot liveSnapshot;
    private IptvStore.Download liveSource;
    private String previousChannel;
    private java.util.List<IptvStore.Channel> liveChannels=java.util.Collections.emptyList();
    private static final String WATCH_INTRO = "watch_permission_introduced";
    private static final int WATCH_PERMISSION = 68;
    private boolean usingWatchNext;
    private boolean longOkHandled;
    private TileMenu tileMenu;
    private View movingTile, moveCaller;
    private final TvMotion panels=new TvMotion();
    private Runnable pendingLaunch;
    private int jumpMode;
    private MotionDiagnostics motion;
    private boolean launchedTile;
    private TextView moveHint;
    private View tileSource, heldTile;
    private TextView undoMessage;
    private Runnable undoHide;
    private final Runnable expireUndo=this::clearUndo;
    private boolean visibilityFromSettings, reflectionEnabled;
    private List<String> shelfPackages = new ArrayList<>();
    private final Runnable onHold=() -> {
        if (heldTile == null || !heldTile.isFocused() || !heldTile.isShown() || !foreground) return;
        longOkHandled=true;
        openTileMenu(heldTile);
    };
    private int dockWakeKey = KeyEvent.KEYCODE_UNKNOWN;
    private View lastDockFocus;
    private View appsAction;
    private String lastShelfPackage;
    private FrameLayout wallpaperLayer;
    private View wallpaperDim;
    private int appliedDim = -1;
    private CampfireMotionView campfireMotion;
    private WeatherParticlesView weatherParticles;
    private OceanMotionView oceanMotion;
    private FrameLayout root;
    private LinearLayout homeContent;
    private View homeStatus;
    private View phoneClock;
    private DockClock dockClock;
    private View homeDock;
    private View appsPanel;
    private CatalogVisibility catalogVisibility;
    private CatalogVisibility preparedCatalog;
    private final Runnable warmControls=this::prepareControls;
    private final Runnable warmCatalog=this::prepareCatalog;
    private boolean waitingForCatalogIndex;
    private long lastMenuInput;
    private LinearLayout networkStatus;
    private View networkDot;
    private TextView networkLabel;
    private LinearLayout networkBars;
    private final View[] signalBars = new View[4];
    private TextView weatherStatus;
    private boolean weatherLoading;
    private long lastWeatherAttemptAt;
    private long nextWeatherAttemptAt;
    private int weatherFailures;
    private boolean networkWasConnected;
    private HomeFrameSample frameSample;
    private String weatherCity = DEFAULT_WEATHER_CITY;
    private String weatherCoords = "";
    private boolean setupPending;
    private boolean weatherVisible = true;
    private boolean autoWeatherWallpaper;
    private boolean weatherSceneActive;
    private SceneCatalog.Scene weatherVideo;
    private SceneCatalog.Scene homeVideo;
    private String weatherPeriod;
    private TextView sceneNotice;
    private int weatherCode = -1;
    private boolean weatherIsDay = true;
    private int weatherSceneResource;
    private int wallpaperIndex;
    private WallpaperLibrary wallpaperLibrary;
    private ObjectAnimator wallpaperMotion;
    private long wallpaperChangedAt;

    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag") // Old overload only below API 33.
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        phone=PhoneLayout.active(this);
        verticalPhone=phone && getResources().getConfiguration().orientation==
                android.content.res.Configuration.ORIENTATION_PORTRAIT;
        if(getApplication() instanceof LauncherApplication) liveSource=IptvStore.HTTP;
        iconLoader = new AppIconLoader(this);
        catalogIndex = iconLoader.catalogIndex(this::catalogUpdated);
        IntentFilter packages = new IntentFilter();
        packages.addAction(Intent.ACTION_PACKAGE_ADDED);
        packages.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packages.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packages.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            registerReceiver(packageChanges,packages,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(packageChanges,packages);
        currentHome = new WeakReference<>(this);
        wallpaperLibraryVisible = WallpaperLibraryActivity.isOpen();
        IntentFilter timerPanelFilter = new IntentFilter(TIMER_PANEL_ACTION);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(timerPanelReceiver, timerPanelFilter,
                    "tv.nature.home.permission.WAKE_VIDEO", null, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(timerPanelReceiver, timerPanelFilter,
                    "tv.nature.home.permission.WAKE_VIDEO", null);
        }
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        SharedPreferences preferences = getPreferences(MODE_PRIVATE);
        setupPending = SetupGuide.pending(preferences);
        wallpaperLibrary = new WallpaperLibrary(this);
        loadFavorites(preferences);
        if (!preferences.getBoolean("ocean_introduced", false)) {
            preferences.edit().putBoolean("ocean_introduced", true)
                    .putInt("wallpaper_index", DEFAULT_WALLPAPER)
                    .putLong("wallpaper_changed_at", System.currentTimeMillis()).apply();
        }
        int savedWallpaper = preferences.getInt("wallpaper_index", DEFAULT_WALLPAPER);
        wallpaperIndex = wallpaperLibrary.validIndex(savedWallpaper);
        if (wallpaperIndex != savedWallpaper) preferences.edit()
                .putInt("wallpaper_index", wallpaperIndex)
                .putLong("wallpaper_changed_at", System.currentTimeMillis()).apply();
        wallpaperChangedAt = preferences.getLong("wallpaper_changed_at", System.currentTimeMillis());
        buildHome();
        liveReminders=new IptvReminderHost(root,()->foreground && root.getWidth()>0 && root.getHeight()>0
                && heldTile==null && !longOkHandled && !timerPanelOpen && !timerOverlayPending
                && (iptv!=null ? iptv.reminderReady() : idleHomeFocused()),
                this::watchReminder,IptvReminderStore.WORKER);
        if (WallpaperCadence.isXiaomi(Build.MODEL,Build.VERSION.SDK_INT)) {
            handler.postDelayed(() -> {
                if (foreground && canShowHomeChrome() && !launchedTile && pendingLaunch==null
                        && catalogIndex.entries()!=null)
                    iconLoader.preloadCatalog(new CatalogPreferences(getPreferences(MODE_PRIVATE)),catalogIndex.entries());
            }, 1200L);
        }
    }

    private void checkVisibleHome() {
        if (deferStatus || !foreground || !homeVisible || !hasWindowFocus() || !canShowHomeChrome()
                || !homeContent.isShown()) return;
        if (setupPending && Intent.ACTION_MAIN.equals(getIntent().getAction())) {
            setupPending=false;
            openSettings(false);
            if (settingsPanel!=null) settingsPanel.startSetup(true);
            return;
        }
        UsageStats stats=UsageStats.get(this);
        long now=System.currentTimeMillis();
        stats.startFirstReportDelay(now);
        if (networkWasConnected) {
            stats.visibleHome(now,hasWallpaperPlayer());
            Updates.get(this).check(false);
            SceneNews.check(this);
        }
        if (sceneNotice.getVisibility()==View.VISIBLE) return;
        int count=SceneNews.takeNotice(new SceneStore(this).prefs);
        if (count>0) {
            sceneNotice.setText(getString(R.string.scene_news_home,count));
            sceneNotice.setVisibility(View.VISIBLE);
            handler.postDelayed(()->sceneNotice.setVisibility(View.GONE),8000);
        }
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        ExitContext.window(focused);
        if(liveReminders!=null)liveReminders.focus(focused);
        if (!focused) dockWakeKey=KeyEvent.KEYCODE_UNKNOWN;
        if (returnFrame!=null) returnFrame.windowFocus(focused);
        if (!focused && !launchedTile) cancelPendingLaunch();
        if (!focused && resumeShelf!=null) {
            if (launchedTile) resumeShelf.holdPreview();
            else resumeShelf.clearPreview(false);
        }
        if (focused) {
            scheduleContext();
            if (resumeShelf!=null && resumeShelf.isOpen() && canShowHomeChrome()) {
                revealDock();
                resumeShelf.restoreFocus();
            }
            checkVisibleHome();
            if (foreground && canShowHomeChrome()) {
                if (offerWatchAccess()) return;
                SceneStore scenes=new SceneStore(this);
                if (!scenes.prefs.getBoolean("introduced",false)) {
                    scenes.prefs.edit().putBoolean("introduced",true).apply();
                    if (scenes.installed(SceneStore.DEFAULT)==null) Toast.makeText(this,
                            UiLanguage.text(R.string.ui_download_rivendell_with_sound_in,"Скачайте Ривенделл со звуком в «Настройки → Заставка → Каталог заставок»"),
                            Toast.LENGTH_LONG).show();
                }
            }
        }
    }

    private boolean offerWatchAccess() {
        if (!usingWatchNext) return false;
        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        if (prefs.contains(WatchNext.ENABLED) || prefs.getBoolean(WATCH_INTRO,false)) return false;
        // Record even an existing grant so revoking it later never causes an automatic re-prompt.
        prefs.edit().putBoolean(WATCH_INTRO,true).apply();
        if (WatchNext.granted(this) || shouldShowRequestPermissionRationale(WatchNext.PERMISSION)) return false;
        try {
            requestPermissions(new String[]{WatchNext.PERMISSION},WATCH_PERMISSION);
            return true;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private boolean checkVideoOutput;
    private boolean checkAfterLaunch;
    private TvMotion.ReturnFrame returnFrame;
    private boolean homeWithoutWindowAnimation;
    private WallpaperCadence videoCadence;
    private boolean videoStartPending;
    private final Runnable resumeVideo = new Runnable() {
        @Override public void run() {
            long remaining=returnDelayMs();
            if (remaining>0) { root.postOnAnimationDelayed(this,remaining+48); return; }
            videoStartPending = false;
            startVideoWallpaper();
        }
    };

    // Late window handoffs can otherwise restart the decoder and query
    // providers while the first visible frames are still in flight.
    private long returnDelayMs() {
        return returnFrame==null ? 0 : returnFrame.remainingMs();
    }

    // Keep the poster on short round trips, but not for the duration of a movie.
    private final Runnable releaseHiddenHome=this::dropHiddenResources;

    @Override protected void onStart() {
        super.onStart();
        handler.removeCallbacks(releaseHiddenHome);
        homeVisible = true;
        checkVideoOutput = WallpaperCadence.applies(Build.MODEL, Build.VERSION.SDK_INT);
        checkAfterLaunch = launchedTile && canShowHomeChrome();
        // The player can evict the poster texture while Home is stopped.
        // Keep the normal upload path on MiTV Android 9 with its slow first swap.
        if (checkAfterLaunch && !WallpaperCadence.isXiaomi(Build.MODEL, Build.VERSION.SDK_INT)
                && wallpaper.getDrawable() instanceof BitmapDrawable) {
            Bitmap poster = ((BitmapDrawable) wallpaper.getDrawable()).getBitmap();
            if (poster != null && !poster.isRecycled()) poster.prepareToDraw();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        boolean animateShelfOnly=homeWithoutWindowAnimation;
        homeWithoutWindowAnimation=false;
        ++resumeGeneration;
        loadLiveChannels(resumeGeneration);
        handler.postDelayed(checkLiveRefresh,8000L);
        deferStatus=false;
        jumpMode=TvMotion.mode(getPreferences(MODE_PRIVATE));
        motion=new MotionDiagnostics(this,handler);
        motion.resume(jumpMode);
        frameSample=UsageStats.get(this).enabled()
                ? new HomeFrameSample(getWindow(),handler,UsageStats.get(this),motion) : null;
        // A translucent destination can return without stopping the home window.
        if (launchedTile) cancelPendingLaunch();
        SharedPreferences wallpaperPreferences = getPreferences(MODE_PRIVATE);
        boolean returningHome = launchedTile && canShowHomeChrome();
        if (returningHome) {
            refreshShelfIfChanged(wallpaperPreferences, TextUtils.join(",", favorites));
            wallpaperLibrary.refresh();
            int catalogGeneration=resumeGeneration;
            handler.postDelayed(()->{
                if (foreground && resumeGeneration==catalogGeneration) catalogIndex.refresh();
            },TvMotion.RETURN_MS+240L);
        } else {
            refreshApplications();
            wallpaperLibrary.reload();
        }
        // Avoid provider queries during window handoff. An immediate Up still
        // binds the shelf synchronously via dispatchKeyEvent.
        deferStatus=returningHome;
        if (settingsPanel==null && !returningHome) bindResumeShelf(wallpaperPreferences);
        applyWeatherPreferences(wallpaperPreferences);
        if (canShowHomeChrome()) {
            homeContent.setVisibility(View.VISIBLE);
            resetHomeChrome();
        }
        long now = System.currentTimeMillis();
        foreground = true;
        if (tileMenu!=null) tileMenu.resumeStorage();
        liveReminders.resume();
        if (launchedTile) {
            launchedTile=false;
            View target=appsPanel!=null ? appsPanel : (canShowHomeChrome() ? homeDock : null);
            if (target!=null) {
                returnFrame=new TvMotion.ReturnFrame();
                returnFrame.start(target,animateShelfOnly);
            }
        }
        scheduleContext();
        scheduleDockHide();
        scheduleHomeScreensaver();
        long interval = wallpaperInterval();
        if (interval > 0 && now - wallpaperChangedAt >= interval) {
            long steps = (now - wallpaperChangedAt) / interval;
            wallpaperIndex = wallpaperLibrary.advance(wallpaperIndex, steps);
            wallpaperChangedAt += steps * interval;
            saveWallpaperSelection();
            showWallpaper(wallpaperIndex);
        }
        if (!weatherSceneActive && wallpaperIndex == CAMP_WALLPAPER) startWallpaperMotion();
        if (campfireMotion != null) campfireMotion.setActive(!weatherSceneActive && wallpaperIndex == CAMP_WALLPAPER);
        if (oceanMotion != null) oceanMotion.setActive(!weatherSceneActive && wallpaperIndex == OCEAN_WALLPAPER);
        if (wallpaperMotion!=null && wallpaperMotion.isPaused()) wallpaperMotion.resume();
        if (weatherParticles != null) weatherParticles.setActive(true);
        if (weatherSceneActive && weatherVideo==null) startWeatherSceneMotion();
        if (usesVideo()) {
            if (returningHome && !hasWallpaperPlayer() && !videoStartPending) {
                // Leave the poster in place while the returning window draws its first frames.
                videoStartPending = true;
                root.postOnAnimationDelayed(resumeVideo, TvMotion.RETURN_MS + 160L);
            } else startVideoWallpaper();
        }
        syncMenuBackdrop();
        if (settingsPanel==null) scheduleWallpaperRotation();
        handler.postDelayed(warmControls,1200);
        handler.postDelayed(warmCatalog,1650);
        handler.removeCallbacks(refreshStatus);
        if (settingsPanel!=null) settingsPanel.resume();
        else if (returningHome) handler.postDelayed(refreshStatus, TvMotion.RETURN_MS + 120L);
        else refreshStatus.run();
        if (returnToIptvControl) {
            returnToIptvControl=false;
            openControls(true);
        }
    }

    private void applyWeatherPreferences(SharedPreferences wallpaperPreferences) {
        String configuredCity = wallpaperPreferences.getString("weather_city", DEFAULT_WEATHER_CITY).trim();
        boolean configuredVisibility = wallpaperPreferences.getBoolean("weather_visible", true);
        boolean configuredAutoWallpaper = wallpaperPreferences.getBoolean("auto_weather_wallpaper", false);
        boolean cityChanged = !configuredCity.equals(weatherCity)
                || !weatherCoords.equals(wallpaperPreferences.getString(WeatherPlaces.COORDS,""));
        if (cityChanged || configuredVisibility != weatherVisible) {
            weatherCity = configuredCity;
            weatherVisible = configuredVisibility;
            lastWeatherAttemptAt = 0;
            nextWeatherAttemptAt = 0;
            weatherFailures = 0;
            if (cityChanged) weatherCode = -1;
            if (weatherStatus != null) weatherStatus.setVisibility(View.GONE);
            restoreCachedWeather();
        }
        applyWallpaperPreferences(wallpaperPreferences, configuredAutoWallpaper, cityChanged);
    }

    private void bindResumeShelf(SharedPreferences prefs) {
        if (resumeShelf==null) return;
        boolean demo=prefs.getBoolean(EmbyResume.DEMO,false);
        EmbyServer server=EmbyServer.configured(this) ? new EmbyServer(this) : null;
        boolean direct=server!=null && server.connected();
        boolean enabled=WatchNext.enabled(prefs);
        usingWatchNext=enabled && (!direct || prefs.getBoolean(WatchNext.SYSTEM,false));
        if (usingWatchNext) resumeShelf.bindWatch(prefs);
        else if (enabled) resumeShelf.bind("local",server);
        else resumeShelf.bind(BuildConfig.DEBUG && demo ? "demo" : null,
                profile -> getAssets().open("emby-resume.json"));
    }

    private void cancelReturnFrame() {
        if (returnFrame==null) return;
        returnFrame.cancel();
        returnFrame=null;
    }

    @Override protected void onPause() {
        callouts.clear();
        if (photoSurface!=null) photoSurface.cancelCheck();
        liveReminders.pause();
        handler.removeCallbacks(checkLiveRefresh);
        closeIptv(false);
        cancelReturnFrame();
        if (launchedTile && canShowHomeChrome() && root.findFocus() instanceof HomeTile)
            lastDockFocus=root.findFocus();
        dismissSettingsHint();
        if(settingsMorph!=null) settingsMorph.finish();
        closeControls();
        discardPreparedMenus();
        if (catalogVisibility!=null) catalogVisibility.scroll.dropPage();
        if (settingsPanel!=null) settingsPanel.pause();
        motion.pause();
        foreground = false;
        // Before dispatch, losing the foreground must prevent a delayed launch.
        // After dispatch only the visual loop remains, until home is covered.
        if (!launchedTile) cancelPendingLaunch();
        if (frameSample!=null) frameSample.stop();
        frameSample=null;
        panels.clear(root);
        finishMove(false);
        if (resumeShelf!=null) {
            // Removing a visible row here forces layout during the next app's first frames.
            if (launchedTile) resumeShelf.holdPreview();
            else resumeShelf.clearPreview(false);
            resumeShelf.cancelResume();
        }
        if (launchedTile && weatherParticles!=null) weatherParticles.holdFrame();
        if (launchedTile && wallpaperMotion!=null) wallpaperMotion.pause();
        sceneNotice.setVisibility(View.GONE);
        cancelHold();
        clearUndo();
        if (tileMenu!=null && !tileMenu.waitingForStorage()) dismissTileMenu();
        longOkHandled = false;
        handler.removeCallbacks(hideIdleDock);
        handler.removeCallbacks(startIdleScreensaver);
        handler.removeCallbacks(rotate);
        handler.removeCallbacks(refreshStatus);
        super.onPause();
    }

    @Override protected void onStop() {
        cancelPendingLaunch();
        if (launchedTile && resumeShelf!=null) resumeShelf.suspendPreview();
        // A translucent timer panel pauses this Activity but leaves it visible.
        // Keep the wallpaper moving until an opaque activity fully covers home.
        if (settingsPanel!=null) settingsPanel.stop();
        homeVisible = false;
        checkVideoOutput = false;
        stopVideoWallpaper();
        stopWallpaperMotion();
        if (campfireMotion != null) campfireMotion.setActive(false);
        if (oceanMotion != null) oceanMotion.setActive(false);
        if (weatherParticles != null) weatherParticles.setActive(false);
        handler.removeCallbacks(releaseHiddenHome);
        handler.postDelayed(releaseHiddenHome,20000L);
        super.onStop();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (!homeVisible && (level>=TRIM_MEMORY_BACKGROUND ||
                (level>=TRIM_MEMORY_RUNNING_LOW && level<TRIM_MEMORY_UI_HIDDEN))) {
            dropHiddenResources();
            return;
        }
        trimCaches(level);
    }

    @Override public void onLowMemory() {
        super.onLowMemory();
        if (homeVisible) trimCaches(TRIM_MEMORY_RUNNING_CRITICAL);
        else dropHiddenResources();
    }

    private void trimCaches(int level) {
        discardPreparedMenus();
        if (catalogVisibility!=null) catalogVisibility.scroll.dropPage();
        if (iconLoader!=null) iconLoader.trimMemory(level);
        if (resumeShelf!=null) resumeShelf.trimMemory(level);
    }

    private void dropHiddenResources() {
        if (homeVisible || isDestroyed()) return;
        handler.removeCallbacks(releaseHiddenHome);
        trimCaches(TRIM_MEMORY_BACKGROUND);
        photos.cancel();
        wallpaperGeneration++;
        if (photoSurface!=null) photoSurface.hide();
        // A null drawable lets applyWallpaperPreferences restore the selected scene on resume.
        if (wallpaper!=null) wallpaper.setImageDrawable(null);
    }

    @Override protected void onDestroy() {
        photos.cancel();
        wallpaperGeneration++;
        discardSettingsOrigin();
        if (settingsPanel!=null) settingsPanel.dispose();
        if (resumeShelf != null) resumeShelf.destroy();
        unregisterReceiver(packageChanges);
        catalogIndex.close();
        iconLoader.close();
        handler.removeCallbacksAndMessages(null);
        unregisterReceiver(timerPanelReceiver);
        if (currentHome.get() == this) currentHome.clear();
        super.onDestroy();
    }

    String diagnosticScreen() {
        if (settingsPanel!=null || controls!=null || timerPanelOpen) return "settings";
        if (iptv!=null) return iptv.diagnosticScreen();
        if (appsPanel!=null) return "catalog";
        if (resumeShelf!=null && resumeShelf.isOpen()) return "resume";
        return "home";
    }

    private boolean canShowHomeChrome() {
        return homeContent != null && appsPanel == null && iptv==null && !timerPanelOpen && !timerOverlayPending && controls==null
                && !wallpaperLibraryVisible && settingsPanel==null && !sceneLibraryVisible && !inputSourcesVisible;
    }

    static boolean homeInForeground() {
        MainActivity home=currentHome.get();
        return home!=null && home.foreground && home.homeVisible && home.hasWindowFocus();
    }

    static boolean idleHomeFocused() {
        MainActivity home=currentHome.get();
        return home!=null && home.foreground && home.homeVisible && home.hasWindowFocus()
                && home.canShowHomeChrome() && home.tileMenu==null && home.movingTile==null
                && !home.launchedTile && home.pendingLaunch==null;
    }

    private long wallpaperInterval() {
        if (autoWeatherWallpaper || wallpaperLibrary.nextVisible(wallpaperIndex) == wallpaperIndex)
            return 0;
        int minutes = WallpaperOptions.read(getPreferences(MODE_PRIVATE), WallpaperOptions.MINUTES);
        if (minutes == WallpaperOptions.LEGACY)
            minutes = wallpaperIndex == OCEAN_WALLPAPER || isVideoWallpaper(wallpaperIndex) ? 0 : 30;
        return minutes * 60_000L;
    }

    private void scheduleWallpaperRotation() {
        handler.removeCallbacks(rotate);
        long interval = wallpaperInterval();
        long elapsed = Math.max(0, System.currentTimeMillis() - wallpaperChangedAt);
        if (interval > 0) handler.postDelayed(rotate, Math.max(1000L, interval - elapsed));
    }

    static void previewWallpaperDim(int percent) {
        MainActivity home = currentHome.get();
        if (home != null && home.homeVisible) home.applyDim(percent);
    }

    private void applyDim(int percent) {
        if (appliedDim==percent) return;
        appliedDim=percent;
        wallpaperDim.setVisibility(percent == 0 ? View.GONE : View.VISIBLE);
        wallpaperDim.setBackgroundColor(Color.argb(Math.round(255f * percent / 100f), 0, 0, 0));
    }

    // Translucent settings pause Home, so a selection cannot wait for onResume.
    static void wallpaperSelectionChanged() {
        MainActivity home = currentHome.get();
        if (home == null || !home.homeVisible || home.isFinishing() || home.isDestroyed()) return;
        home.wallpaperLibrary.reload();
        SharedPreferences prefs = home.getPreferences(MODE_PRIVATE);
        home.applyWallpaperPreferences(prefs, prefs.getBoolean("auto_weather_wallpaper", false), true);
    }

    private void applyWallpaperPreferences(SharedPreferences prefs, boolean automatic, boolean force) {
        applyDim(WallpaperOptions.read(prefs, WallpaperOptions.DIM));
        wallpaperChangedAt = prefs.getLong("wallpaper_changed_at", wallpaperChangedAt);
        boolean refresh = force || automatic != autoWeatherWallpaper;
        autoWeatherWallpaper = automatic;
        int index = wallpaperLibrary.validIndex(prefs.getInt("wallpaper_index", DEFAULT_WALLPAPER));
        // All downloaded videos share one index. Keep a running surface across
        // translucent menus unless the chosen scene or its file actually changed.
        if (wallpaper.getDrawable() == null || refresh || index != wallpaperIndex
                || sceneChanged(index)) {
            wallpaperIndex = index;
            showWallpaper(index);
        }
    }

    private boolean sceneChanged(int index) {
        boolean weather = autoWeatherWallpaper && weatherCode >= 0;
        if (weather != weatherSceneActive) return true;
        if (!weather && index != RIVENDELL_WALLPAPER) return false;
        SceneStore store = new SceneStore(this);
        SceneCatalog.Scene current = weather ? weatherVideo : homeVideo;
        SceneCatalog.Scene next;
        if (weather) {
            int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            if (!SceneStore.period(hour).equals(weatherPeriod)
                    || weatherScene(weatherCode, weatherIsDay) != weatherSceneResource) return true;
            next = store.landscape(hour, weatherCode);
        } else next = store.forRole(SceneStore.HOME);
        return current == null ? next != null : next == null
                || !current.id.equals(next.id) || !current.sha.equals(next.sha);
    }

    static void nestedWindowReady(android.content.ComponentName target) {
        MainActivity home=currentHome.get();
        if (home!=null && home.settingsPanel!=null) home.settingsPanel.nestedWindowReady(target);
    }

    static void setWallpaperLibraryVisible(boolean visible) {
        MainActivity home = currentHome.get();
        if (home == null) return;
        home.wallpaperLibraryVisible = visible;
        home.updatePanelVisibility(visible);
    }

    static boolean closeSettingsForTimer() {
        MainActivity home=currentHome.get();
        if (home==null || !home.homeVisible || home.settingsPanel==null
                || (!home.foreground && !home.timerOverlayPending)) return false;
        setTimerOverlayPending(true);
        home.closeSettings(SettingsPanel.CLOSE);
        return true;
    }

    static void setSceneLibraryVisible(boolean visible) {
        MainActivity home = currentHome.get();
        if (home == null) return;
        home.sceneLibraryVisible = visible;
        home.updatePanelVisibility(visible);
    }

    private void updatePanelVisibility(boolean visible) {
        handler.removeCallbacks(hideIdleDock);
        syncMenuBackdrop();
        if (visible) {
            if (homeContent != null) homeContent.setVisibility(View.INVISIBLE);
        } else if (canShowHomeChrome()) {
            homeContent.setVisibility(View.VISIBLE);
            resetHomeChrome();
            revealDock();
        }
    }

    static void setTimerOverlayPending(boolean pending) {
        MainActivity home = currentHome.get();
        if (home == null) return;
        home.timerOverlayPending = pending;
        if (pending) home.closeControls();
        if (pending) {
            home.cancelPendingLaunch();
            home.panels.clear(home.root);
            home.finishMove(false);
            home.dismissTileMenu();
            home.clearUndo();
            home.cancelHold();
            home.handler.removeCallbacks(home.hideIdleDock);
            if (home.homeContent != null) home.homeContent.setVisibility(View.INVISIBLE);
        } else if (home.canShowHomeChrome()) {
            home.homeContent.setVisibility(View.VISIBLE);
            home.resetHomeChrome();
            home.revealDock();
        }
    }

    static void setInputSourcesVisible(boolean visible) {
        MainActivity home = currentHome.get();
        if (home == null) return;
        home.inputSourcesVisible = visible;
        home.handler.removeCallbacks(home.hideIdleDock);
        if (visible) {
            if (home.homeContent != null) home.homeContent.setVisibility(View.INVISIBLE);
        } else if (home.canShowHomeChrome()) {
            home.homeContent.setVisibility(View.VISIBLE);
            home.resetHomeChrome();
            home.revealDock();
        }
    }

    private void animateHomeChrome(boolean show) {
        if (homeContent == null || appsPanel != null) return;
        if (!show && resumeShelf != null) resumeShelf.dismiss();
        View[] chrome = {homeStatus, homeDock};
        if (show) {
            homeContent.setVisibility(View.VISIBLE);
            dockAutoHidden = false;
            if (homeDock != null) homeDock.setVisibility(View.VISIBLE);
            restoreDockFocus();
            for (View view : chrome) {
                if (view == null) continue;
                view.animate().cancel();
                view.setAlpha(0f);
                view.setTranslationY(dp(10));
                view.animate().alpha(1f).translationY(0f).withLayer()
                        .setDuration(260).setInterpolator(new AccelerateDecelerateInterpolator()).start();
            }
            scheduleDockHide();
            scheduleContext();
        } else {
            handler.removeCallbacks(hideIdleDock);
            for (View view : chrome) {
                if (view == null) continue;
                view.animate().cancel();
                view.animate().alpha(0f).translationY(dp(10)).withLayer()
                        .setDuration(190).setInterpolator(new AccelerateDecelerateInterpolator()).start();
            }
            handler.postDelayed(() -> {
                if ((timerPanelOpen || wallpaperLibraryVisible || settingsPanel!=null || sceneLibraryVisible
                        || inputSourcesVisible || timerOverlayPending)
                        && homeContent != null) homeContent.setVisibility(View.INVISIBLE);
            }, 200);
        }
    }

    private void resetHomeChrome() {
        restoreDockFocus();
        if (resumeShelf!=null) resumeShelf.restoreFocus();
        for (View view : new View[]{homeStatus, homeDock}) {
            if (view == null) continue;
            view.animate().cancel();
            view.setAlpha(1f);
            view.setTranslationY(0f);
        }
    }

    private void scheduleContext() {
        if (!deferStatus && resumeShelf!=null && foreground && tileMenu==null && movingTile==null && !dockAutoHidden && canShowHomeChrome()
                && getCurrentFocus() instanceof HomeTile) resumeShelf.dwell((HomeTile)getCurrentFocus());
    }

    private void scheduleDockHide() {
        handler.removeCallbacks(hideIdleDock);
        if (phone) return;
        if (foreground && tileMenu == null && movingTile == null && !dockAutoHidden && canShowHomeChrome()
                && homeContent.getVisibility() == View.VISIBLE)
            handler.postDelayed(hideIdleDock, DOCK_IDLE_MS);
    }

    private void scheduleHomeScreensaver() {
        handler.removeCallbacks(startIdleScreensaver);
        int minutes = ScreenSaverPrefs.minutes(this);
        if (settingsPanel==null && foreground && minutes > 0 && !RemoteKeyService.isConnected())
            handler.postDelayed(startIdleScreensaver, minutes * 60_000L);
    }

    private void hideDockForIdle() {
        if (!foreground || timerPanelOpen || timerOverlayPending || wallpaperLibraryVisible
                || settingsPanel!=null || sceneLibraryVisible || inputSourcesVisible
                || appsPanel != null || homeDock == null || dockAutoHidden) return;
        dockAutoHidden = true;
        lastDockFocus = getCurrentFocus();
        if (resumeShelf!=null) resumeShelf.clearPreview(true);
        if (resumeShelf != null && resumeShelf.isOpen()) resumeShelf.setVisibility(View.INVISIBLE);
        View dock = homeDock;
        dock.animate().cancel();
        dock.animate().alpha(0f).translationY(dp(16)).withLayer().setDuration(220)
                .withEndAction(() -> {
                    if (dockAutoHidden) dock.setVisibility(View.INVISIBLE);
                }).start();
    }

    private void restoreDockFocus() {
        if (appsPanel != null || lastDockFocus == null || !lastDockFocus.isShown()) return;
        if (lastDockFocus.requestFocus()) lastDockFocus = null;
    }

    private void revealDock() {
        if (homeDock == null) return;
        if (dockAutoHidden) {
            dockAutoHidden = false;
            homeDock.animate().cancel();
            if (resumeShelf != null) resumeShelf.setVisibility(View.VISIBLE);
            homeDock.setVisibility(View.VISIBLE);
            homeDock.setAlpha(0f);
            homeDock.setTranslationY(dp(16));
            homeDock.animate().alpha(1f).translationY(0f).withLayer().setDuration(240).start();
            restoreDockFocus();
            scheduleContext();
        }
        scheduleDockHide();
    }

    private float startX,startY;
    private boolean homeGesture,gestureHandled;

    private boolean phoneSwipe(MotionEvent event) {
        int action=event.getActionMasked();
        if (action==MotionEvent.ACTION_DOWN) {
            gestureHandled=false;
            startX=event.getX();
            startY=event.getY();
            homeGesture=foreground && (canShowHomeChrome() || movingTile!=null) && tileMenu==null && pendingLaunch==null
                    && homeDock!=null && homeDock.isShown() && !resumeShelf.isOpen();
        }
        if(gestureHandled) return true;
        if(event.getPointerCount()!=1 || action==MotionEvent.ACTION_CANCEL) homeGesture=false;
        if(!homeGesture || action!=MotionEvent.ACTION_MOVE || (!canShowHomeChrome() && movingTile==null)
                || tileMenu!=null) return false;
        float dx=event.getX()-startX,dy=event.getY()-startY;
        boolean vertical=Math.abs(dy)>Math.abs(dx)*1.3f && Math.abs(dy)>dp(64);
        boolean across=Math.abs(dx)>Math.abs(dy)*1.3f && Math.abs(dx)>dp(42) && startY>=homeDock.getTop()-dp(20);
        if(!(vertical && movingTile==null) && !across) return false;
        // Cancel the original icon press before replacing or scrolling the shelf.
        gestureHandled=true;
        MotionEvent cancel=MotionEvent.obtain(event);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        super.dispatchTouchEvent(cancel);
        cancel.recycle();
        if(vertical) {
            if(dy<0) showApps(); else openControls();
        } else {
            FavoriteRow row=(FavoriteRow)((ViewGroup)homeDock).getChildAt(0);
            int direction=(dx<0?1:-1)*(row.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL?-1:1);
            if(movingTile!=null) shiftTile(-direction);
            else {
                View next=row.getChildAt(row.first+(direction>0?row.capacity:-1));
                if(next!=null) { row.reveal(next); TvMotion.enter(row); }
            }
        }
        return true;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        lastMenuInput=SystemClock.uptimeMillis();
        if (phone && phoneSwipe(event)) return true;
        if (event.getActionMasked()==MotionEvent.ACTION_DOWN && catalogVisibility!=null)
            catalogVisibility.scroll.finishOpening();
        return super.dispatchTouchEvent(event);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        // A tap on the wallpaper can wake the dock without activating a hidden tile.
        if (event.getActionMasked()==MotionEvent.ACTION_DOWN && dockAutoHidden
                && foreground && canShowHomeChrome() && tileMenu==null && movingTile==null) {
            revealDock();
            scheduleHomeScreensaver();
            return true;
        }
        return super.onTouchEvent(event);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        lastMenuInput=SystemClock.uptimeMillis();
        if (event.getAction()==KeyEvent.ACTION_DOWN) {
            cancelReturnFrame();
            if(callouts.card!=null && callouts.last==null)callouts.clear();
        }
        if(liveReminders.key(event))return true;
        if(iptv!=null) {
            if(event.getKeyCode()==KeyEvent.KEYCODE_MENU){
                if(event.getAction()==KeyEvent.ACTION_UP && !event.isCanceled()){closeIptv(false);openControls();}
                return true;
            }
            if(iptv.key(event)) return true;
            return super.dispatchKeyEvent(event);
        }
        if (settingsMorph!=null) settingsMorph.reveal();
        if (settingsHint!=null && event.getAction()==KeyEvent.ACTION_DOWN
                && event.getKeyCode()!=KeyEvent.KEYCODE_DPAD_UP) dismissSettingsHint();
        if (settingsPanel!=null) {
            if (settingsOrigin!=null && settingsMorph!=null && settingsPanel.atRoot()
                    && event.getKeyCode()==KeyEvent.KEYCODE_BACK
                    && event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0) {
                settingsMorph.warmClose();
            }
            return super.dispatchKeyEvent(event);
        }
        if (controls!=null) {
            if (event.getKeyCode()==KeyEvent.KEYCODE_MENU) {
                if(event.getAction()==KeyEvent.ACTION_UP) closeControls();
                return true;
            }
            return super.dispatchKeyEvent(event);
        }
        int code = event.getKeyCode();
        // Let Android handle held volume keys without dock animations or timer work
        // on every repeat. TV remotes differ in how they deliver these events.
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
                || code == KeyEvent.KEYCODE_VOLUME_MUTE) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                scheduleHomeScreensaver();
            return super.dispatchKeyEvent(event);
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN) scheduleHomeScreensaver();
        if (event.getAction() == KeyEvent.ACTION_UP && code == dockWakeKey) {
            dockWakeKey = KeyEvent.KEYCODE_UNKNOWN;
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && code == dockWakeKey) return true;
        // Down opens on key-down. Its repeats and release belong to the opener,
        // while a new action must immediately hand rendering back to the grid.
        if (event.getAction()==KeyEvent.ACTION_DOWN && catalogVisibility!=null)
            catalogVisibility.scroll.finishOpening();
        boolean confirmKey = code == KeyEvent.KEYCODE_DPAD_CENTER
                || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
        if (pendingLaunch!=null) {
            if (confirmKey) return true;
            if (code==KeyEvent.KEYCODE_DPAD_LEFT || code==KeyEvent.KEYCODE_DPAD_RIGHT ||
                    code==KeyEvent.KEYCODE_DPAD_UP || code==KeyEvent.KEYCODE_DPAD_DOWN) cancelPendingLaunch();
            if (event.getAction()==KeyEvent.ACTION_DOWN && code==KeyEvent.KEYCODE_BACK) {
                cancelPendingLaunch();
                dockWakeKey=code;
                return true;
            }
        }
        if (movingTile!=null && (confirmKey || code==KeyEvent.KEYCODE_BACK ||
                code==KeyEvent.KEYCODE_DPAD_LEFT || code==KeyEvent.KEYCODE_DPAD_RIGHT ||
                code==KeyEvent.KEYCODE_DPAD_UP || code==KeyEvent.KEYCODE_DPAD_DOWN)) {
            if (event.getAction()==KeyEvent.ACTION_DOWN) {
                if (confirmKey || code==KeyEvent.KEYCODE_BACK) {
                    if (event.getRepeatCount()==0) {
                        dockWakeKey=code;
                        finishMove(confirmKey);
                    }
                } else if (code==KeyEvent.KEYCODE_DPAD_LEFT || code==KeyEvent.KEYCODE_DPAD_RIGHT) {
                    shiftTile(code==KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                }
            }
            return true;
        }
        if (confirmKey && (heldTile!=null || longOkHandled)) {
            if (event.getAction()==KeyEvent.ACTION_UP) {
                View source=heldTile;
                boolean click=!longOkHandled && !event.isCanceled();
                cancelHold();
                longOkHandled=false;
                if (click && source!=null && source.isFocused() && source.isShown()) source.performClick();
            } else if (!longOkHandled && event.isLongPress()) onHold.run();
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && foreground && !timerPanelOpen
                && !timerOverlayPending && !wallpaperLibraryVisible
                && !inputSourcesVisible && appsPanel == null) {
            if (dockAutoHidden) {
                revealDock();
                if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                        || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                        || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                        || code == KeyEvent.KEYCODE_BACK) {
                    dockWakeKey = code;
                    return true;
                }
            } else scheduleDockHide();
        }
        if (event.getAction()==KeyEvent.ACTION_DOWN && code!=KeyEvent.KEYCODE_BACK) clearUndo();
        View focused=root.findFocus();
        if (foreground && canShowHomeChrome() && tileMenu==null) {
            if (code==KeyEvent.KEYCODE_MENU) {
                if(event.getAction()==KeyEvent.ACTION_UP) openControls();
                return true;
            }
            if((focused==centerButton || focused==liveShortcut)
                    && code>=KeyEvent.KEYCODE_DPAD_UP && code<=KeyEvent.KEYCODE_DPAD_RIGHT) {
                if(event.getAction()==KeyEvent.ACTION_DOWN) {
                    if(code==KeyEvent.KEYCODE_DPAD_DOWN) {
                        if(focused==liveShortcut && callouts.last!=null) openLiveShortcut();
                        else returnToShelf();
                    }
                    else if(code==KeyEvent.KEYCODE_DPAD_LEFT && liveShortcut.isShown()) liveShortcut.requestFocusFromTouch();
                    else if(code==KeyEvent.KEYCODE_DPAD_RIGHT) centerButton.requestFocusFromTouch();
                }
                return true;
            }
        }
        if (deferStatus && code==KeyEvent.KEYCODE_DPAD_UP && event.getAction()==KeyEvent.ACTION_DOWN) {
            deferStatus=false;
            bindResumeShelf(getPreferences(MODE_PRIVATE));
        }
        if (code==KeyEvent.KEYCODE_DPAD_UP && event.getAction()==KeyEvent.ACTION_DOWN
                && (focused instanceof HomeTile || focused==appsAction) && tileMenu==null
                && foreground && canShowHomeChrome()) {
            if (event.getRepeatCount()==0) {
                if(focused==appsAction && !shelfPackages.isEmpty()) focusControls();
                else if(focused==appsAction || !resumeShelf.hasContent(focused) || !resumeShelf.show(focused)) aboveShelf();
            }
            return true;
        }
        if (confirmKey && tileMenu==null && ordinaryTile(focused) && foreground
                && !timerPanelOpen && !timerOverlayPending && !inputSourcesVisible
                && settingsPanel==null && !sceneLibraryVisible && !wallpaperLibraryVisible) {
            if (event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0) {
                heldTile=focused;
                if (jumpMode!=TvMotion.OFF) TvMotion.press(focused);
                handler.postDelayed(onHold,android.view.ViewConfiguration.getLongPressTimeout());
            }
            return true;
        }
        if (tileMenu!=null && confirmKey && event.getRepeatCount()>0) return true;
        return super.dispatchKeyEvent(event);
    }

    @Override public void onBackPressed() {
        if(liveReminders.dismiss())return;
        if(iptv!=null){iptv.goBack();return;}
        dismissSettingsHint();
        if (controls!=null) { closeControls(); return; }
        if (canShowHomeChrome() && (centerButton.isFocused() || liveShortcut.isFocused())) { returnToShelf(); return; }
        if (settingsPanel!=null) { settingsPanel.onBackPressed(); return; }
        if (pendingLaunch!=null) { cancelPendingLaunch(); return; }
        if (movingTile!=null) { finishMove(false); return; }
        if (resumeShelf!=null && resumeShelf.dismiss()) return;
        if (tileMenu!=null) { tileMenu.back(); return; }
        if (undoHide!=null) {
            Runnable undo=undoHide;
            clearUndo();
            undo.run();
            return;
        }
        if (appsPanel != null) {
            if (catalogVisibility != null && catalogVisibility.managing) {
                catalogVisibility.close();
                return;
            }
            if(catalogVisibility!=null && catalogVisibility.search!=null) catalogVisibility.search.reset();
            // A retained hardware layer temporarily drops its focused listener
            // while folding. Never reuse that hierarchy or an editor session.
            if (catalogVisibility!=null && catalogVisibility.reusable
                    && appsPanel.getLayerType()!=View.LAYER_TYPE_HARDWARE && canKeepCatalog()) {
                preparedCatalog=catalogVisibility;
            }
            catalogVisibility = null;
            panels.dismiss(root,appsPanel,true);
            appsPanel = null;
            ExitContext.screen(diagnosticScreen());
            releaseBackdropAfter(TvMotion.CATALOG_CLOSE_MS);
            if (preparedCatalog==null && WallpaperCadence.isXiaomi(Build.MODEL,Build.VERSION.SDK_INT)) {
                // A folded hardware layer cannot be reused. Prepare a fresh grid
                // during the next idle period, never during the fold.
                handler.removeCallbacks(warmCatalog);
                handler.postDelayed(warmCatalog,850L);
            }
            homeContent.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            if (favoritesDirty) {
                favoritesDirty = false;
                // Rebuild only the shelf so editing favorites never restarts the wallpaper.
                View caller = lastDockFocus;
                if (caller instanceof HomeTile) lastShelfPackage = (String) caller.getTag();
                boolean fromApps = caller == appsAction;
                homeContent.removeView(homeDock);
                lastDockFocus = buildDock(homeContent);
                if (fromApps) lastDockFocus = appsAction;
            }
            if (canShowHomeChrome()) {
                TvMotion.reset(homeContent);
                homeContent.setVisibility(View.VISIBLE);
                resetHomeChrome();
                if (WallpaperCadence.isXiaomi(Build.MODEL,Build.VERSION.SDK_INT)) {
                    TvMotion.returnHome(homeDock);
                } else {
                    TvMotion.enter(homeStatus);
                    TvMotion.enter(homeDock);
                }
            } else TvMotion.reset(homeContent);
            scheduleDockHide();
        }
    }

    static String initialFavorites(Context context) {
        List<String> defaults = new ArrayList<>();
        for (String pkg : new String[]{"com.gsgroup.tricoloronline", "top.rootu.lampa",
                "com.google.android.youtube.tv"}) {
            if (AppIconLoader.launchIntent(context.getPackageManager(),pkg) != null) defaults.add(pkg);
        }
        return TextUtils.join(",",defaults);
    }

    private void loadFavorites(SharedPreferences preferences) {
        String saved = preferences.getString("favorite_packages",null);
        if (saved == null) {
            saved = initialFavorites(this);
            preferences.edit().putString("favorite_packages",saved).apply();
        }
        favorites.clear();
        for (String pkg : saved.split(","))
            if (!pkg.isEmpty() && !favorites.contains(pkg)) favorites.add(pkg);
    }

    private List<String> availableFavorites() {
        List<String> visible = new ArrayList<>();
        for (String pkg : favorites) {
            if (AppIconLoader.launchIntent(getPackageManager(),pkg) != null) visible.add(pkg);
        }
        return visible;
    }

    static List<ResolveInfo> installedApps(Context context) {
        PackageManager pm = context.getPackageManager();
        List<ResolveInfo> found = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String[] categories=PhoneLayout.active(context)
                ?new String[]{Intent.CATEGORY_LAUNCHER,Intent.CATEGORY_LEANBACK_LAUNCHER}
                :new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER,Intent.CATEGORY_LAUNCHER};
        for (String category : categories) {
            Intent query = new Intent(Intent.ACTION_MAIN).addCategory(category);
            for (ResolveInfo item : pm.queryIntentActivities(query,0)) {
                if (item.activityInfo == null || !item.activityInfo.exported || !item.activityInfo.enabled
                        || !item.activityInfo.applicationInfo.enabled) continue;
                String pkg=item.activityInfo.packageName;
                if (!context.getPackageName().equals(pkg) && seen.add(pkg)) found.add(item);
            }
        }
        found.sort(java.util.Comparator.comparing(item -> !STORE_PKG.equals(item.activityInfo.packageName)));
        return found;
    }

    private void refreshShelfIfChanged(SharedPreferences prefs,String previous) {
        // Imports may replace favorites. Otherwise check package availability off the UI thread.
        if (!TextUtils.equals(previous,prefs.getString("favorite_packages",null))
                || reflectionEnabled!=TileReflection.enabled(prefs)) {
            refreshApplications();
            return;
        }
        scheduleShelfCheck();
    }

    private void scheduleShelfCheck() {
        int generation=resumeGeneration;
        // Avoid competing with the first frames of the returning shelf.
        handler.postDelayed(()->{
            if (!foreground || generation!=resumeGeneration) return;
            List<String> snapshot=new ArrayList<>(favorites);
            List<String> shown=new ArrayList<>(shelfPackages);
            iconLoader.checkShelf(snapshot,shown,()->{
                if (foreground && generation==resumeGeneration && snapshot.equals(favorites)
                        && shown.equals(shelfPackages) && movingTile==null && pendingLaunch==null)
                    refreshApplications();
            });
        },launchedTile ? TvMotion.RETURN_MS + 240L
                : (settingsOrigin!=null?SettingsMorph.FOLD_MS:TvMotion.FOCUS_MS)+80L);
    }

    private void refreshApplications() {
        finishMove(false);
        loadFavorites(getPreferences(MODE_PRIVATE));
        catalogIndex.refresh();
        if (!shelfPackages.equals(availableFavorites())
                || reflectionEnabled != TileReflection.enabled(getPreferences(MODE_PRIVATE))) {
            if (appsPanel != null) favoritesDirty=true;
            else {
                if (tileMenu != null) dismissTileMenu();
                rebuildDock(lastDockFocus!=null ? lastDockFocus : root.findFocus(),0);
            }
        }
    }

    // Keep an already-open panel (including its running transition) when an async scan completes.
    private void catalogUpdated() {
        preparedCatalog=null;
        if (waitingForCatalogIndex) {
            waitingForCatalogIndex=false;
            handler.postDelayed(warmCatalog,550);
        }
        CatalogVisibility visible=catalogVisibility;
        if (visible==null || appsPanel==null) return;
        if (tileMenu!=null) dismissTileMenu();
        clearUndo();
        View focus=root.findFocus();
        int index=visible.scroll.grid.indexOfChild(focus);
        Object tag=focus==null?null:focus.getTag();
        visible.cards.clear();
        visible.returnTile=null;
        visible.fill.run();
        if (visible.managing) visible.display(visible.hiddenTab,Math.max(0,index));
        else {
            visible.populate(false);
            visible.restoreLinks.run();
        }
        if (index>=0) visible.focusNear(tag,index);
        else if (focus!=null && focus.isShown()) focus.requestFocus();
    }

    private void rebuildDock(View previous, int fallback) {
        if (resumeShelf!=null) resumeShelf.dismiss();
        boolean fromApps=previous==appsAction;
        if (previous instanceof HomeTile) {
            lastShelfPackage = (String)previous.getTag();
            fallback = ((ViewGroup)previous.getParent()).indexOfChild(previous);
        }
        homeContent.removeView(homeDock);
        View target = buildDock(homeContent);
        if (controls!=null) {
            dimDockForControls();
            return;
        }
        ViewGroup shelf=(ViewGroup)((ViewGroup)homeDock).getChildAt(0);
        if (fromApps) target=appsAction;
        else if(previous==centerButton) target=centerButton;
        else if (shelf.getChildCount()>0 && !shelfPackages.contains(lastShelfPackage))
            target=shelf.getChildAt(Math.max(0,Math.min(fallback,shelf.getChildCount()-1)));
        if (target instanceof HomeTile) ((FavoriteRow)shelf).reveal(target);
        lastDockFocus=target;
        favoritesDirty=false;
        restoreDockFocus();
    }

    private boolean ordinaryTile(View view) {
        return view instanceof HomeTile || (view instanceof CatalogTile && catalogVisibility!=null
                && view!=catalogVisibility.settings && !catalogVisibility.managing && !catalogVisibility.editing[0]);
    }

    private void cancelHold() {
        handler.removeCallbacks(onHold);
        if (heldTile!=null && heldTile.isFocused()) {
            if (heldTile instanceof HomeTile) animateDockFocus(heldTile,true);
            else TvMotion.focus(heldTile,1.022f);
        }
        heldTile=null;
    }

    private void openTileMenu(View source) {
        if (tileMenu!=null || !source.isShown() || (!phone && !source.isFocused())) return;
        panels.clear(root);
        clearUndo();
        handler.removeCallbacks(hideIdleDock);
        tileSource=source;
        String pkg=(String)source.getTag();
        CatalogPreferences visibility=new CatalogPreferences(getPreferences(MODE_PRIVATE));
        boolean hidden=visibility.hidden(pkg,source.getContentDescription());
        List<String> visible=availableFavorites();
        tileMenu=new TileMenu(this,source.getContentDescription().toString(),
                visible.indexOf(pkg),visible.size(),hidden,pkg,
                new TileMenu.Actions() {
            @Override public void close() { dismissTileMenu(); }
            @Override public void launch() {
                if (tileSource!=source || !foreground || !source.isShown()) return;
                close();
                launchTile(source,pkg);
            }
            @Override public void pin() {
                close();
                if (favorites.contains(pkg)) favorites.remove(pkg);
                else if (favorites.size() < MAX_FAVORITES) favorites.add(pkg);
                else {
                    Toast.makeText(MainActivity.this,UiLanguage.text(R.string.ui_pin_up_to_9_apps,"На главной помещается до 9 приложений"),
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                saveFavorites();
                if (appsPanel==null) rebuildDock(source,0);
            }
            @Override public void move() {
                close();
                beginMove(source,pkg);
            }
            @Override public void visibility() {
                close();
                int pos=catalogVisibility==null?0:catalogVisibility.scroll.grid.indexOfChild(source);
                visibility.setHidden(pkg,!hidden);
                preparedCatalog=null;
                if (catalogVisibility!=null) catalogVisibility.refreshNormal(pkg,pos);
                if (hidden) {
                    Toast.makeText(MainActivity.this,UiLanguage.text(R.string.ui_restored_to_catalog,"Возвращено в каталог"),Toast.LENGTH_SHORT).show();
                } else {
                    undoHide=() -> {
                        visibility.setHidden(pkg,false);
                        preparedCatalog=null;
                        if (catalogVisibility!=null) catalogVisibility.refreshNormal(pkg,pos);
                        else if (source.isShown()) source.requestFocus();
                    };
                    showUndo();
                }
            }
        });
        ViewGroup base=appsPanel==null ? homeContent : (ViewGroup)appsPanel;
        base.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        tileMenu.artwork(source);
        root.addView(tileMenu,new FrameLayout.LayoutParams(-1,-1));
        tileMenu.requestFocus();
        TvMotion.pop(tileMenu);
    }

    private void beginMove(View caller,String pkg) {
        if (appsPanel!=null && favoritesDirty) {
            homeContent.removeView(homeDock);
            buildDock(homeContent);
            lastDockFocus=appsAction;
            favoritesDirty=false;
        }
        ViewGroup shell=(ViewGroup)homeDock;
        FavoriteRow row=(FavoriteRow)shell.getChildAt(0);
        movingTile=row.findViewWithTag(pkg);
        if (movingTile==null) return;
        row.reveal(movingTile);
        moveCaller=caller;
        if (appsPanel!=null) {
            appsPanel.setVisibility(View.INVISIBLE);
            TvMotion.reset(homeContent);
            TvMotion.reset(homeStatus);
            TvMotion.reset(homeDock);
            homeContent.setVisibility(View.VISIBLE);
            homeContent.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        }
        handler.removeCallbacks(hideIdleDock);
        if (resumeShelf!=null) resumeShelf.clearPreview(false);
        shell.getChildAt(1).setVisibility(View.INVISIBLE);
        shell.getChildAt(2).setAlpha(.45f);
        markMoving(movingTile, true);
        movingTile.requestFocusFromTouch();
        moveHint=text(UiLanguage.text(R.string.ui_move_ok_save_back_cancel,"←  →   Переместить     ·     OK   Сохранить     ·     Назад   Отменить"),15,Color.WHITE,false);
        moveHint.setTextColor(SoftLight.MINT);
        SoftLight.type(moveHint,600);
        moveHint.setBackgroundResource(R.drawable.bg_glass_card);
        moveHint.setPadding(dp(18),dp(10),dp(18),dp(10));
        if (phone) {
            moveHint.setText(getString(R.string.phone_move_actions,getString(R.string.ui_move),getString(R.string.ui_done)));
            moveHint.setMinHeight(dp(48));
            moveHint.setGravity(Gravity.CENTER);
            moveHint.setOnClickListener(v->finishMove(true));
        }
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin=dp(18)+Math.max(shell.getHeight(),dp(166));
        root.addView(moveHint,lp);
    }

    // Move the neighbour so the selected view stays attached and keeps focus.
    private void shiftTile(int direction) {
        FavoriteRow row=(FavoriteRow)movingTile.getParent();
        int from=row.indexOfChild(movingTile);
        View neighbour=row.getChildAt(from+direction);
        if (neighbour==null) return;
        LinearLayout.LayoutParams slot=(LinearLayout.LayoutParams)movingTile.getLayoutParams();
        int distance=direction*(movingTile.getWidth()+slot.leftMargin+slot.rightMargin);
        if (row.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL) distance=-distance;
        row.removeView(neighbour);
        row.addView(neighbour,from);
        if (row.reveal(movingTile)) return;
        slideTile(movingTile,-distance);
        slideTile(neighbour,distance);
    }

    private void slideTile(View tile,int offset) {
        tile.setTranslationX(tile.getTranslationX()+offset);
        tile.animate().translationX(0f).setDuration(125).setInterpolator(FOCUS_EASING).start();
    }

    private void finishMove(boolean save) {
        if (movingTile==null) return;
        ViewGroup row=(ViewGroup)movingTile.getParent();
        if (save && row!=null && shelfPackages.equals(availableFavorites())) {
            // Entries for temporarily unavailable apps retain their original slots.
            int next=0;
            for (int i=0;i<favorites.size();i++) {
                if (shelfPackages.contains(favorites.get(i)))
                    favorites.set(i,(String)row.getChildAt(next++).getTag());
            }
            saveFavorites();
        }
        markMoving(movingTile, false);
        root.removeView(moveHint);
        moveHint=null;
        View selected=movingTile;
        movingTile=null;
        if (appsPanel!=null) {
            homeContent.setVisibility(View.INVISIBLE);
            homeContent.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            appsPanel.setVisibility(View.VISIBLE);
        }
        rebuildDock(selected,0);
        if (appsPanel!=null) {
            lastDockFocus=appsAction;
            moveCaller.requestFocusFromTouch();
        }
        moveCaller=null;
        scheduleDockHide();
        scheduleContext();
    }

    private TextView homeNotice(int icon) {
        TextView notice=text("",15,SoftLight.TEXT,false);
        SoftLight.type(notice,600);
        ServiceUi.icon(notice,icon,SoftLight.MINT,20);
        notice.setCompoundDrawablePadding(dp(9));
        notice.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        notice.setBackgroundResource(R.drawable.bg_glass_popup);
        notice.setPadding(dp(15),dp(9),dp(16),dp(9));
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        return notice;
    }

    private void showUndo() {
        if (catalogVisibility!=null) {
            catalogVisibility.setHeading(UiLanguage.text(R.string.ui_hidden_back_to_undo,"Скрыто  ·  Назад — отменить"),true);
        } else {
            undoMessage=homeNotice(R.drawable.air_previous);
            undoMessage.setText(UiLanguage.text(R.string.ui_hidden_from_catalog_back_to,"Скрыто из каталога    ·    Назад — отменить"));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
            lp.gravity=Gravity.CENTER_HORIZONTAL;
            lp.topMargin=dp(8);
            // Follow the measured header and any active scene notice, even at large font scales.
            homeContent.addView(undoMessage,homeContent.indexOfChild(sceneNotice)+1,lp);
        }
        handler.postDelayed(expireUndo,6000);
    }

    private void dismissTileMenu() {
        if (tileMenu==null) return;
        ViewGroup base=appsPanel==null ? homeContent : (ViewGroup)appsPanel;
        base.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (foreground && !timerOverlayPending) panels.dismiss(root,tileMenu);
        else root.removeView(tileMenu);
        tileMenu=null;
        if (tileSource!=null) tileSource.requestFocus();
        tileSource=null;
        scheduleDockHide();
    }

    private void clearUndo() {
        handler.removeCallbacks(expireUndo);
        if (undoHide!=null && catalogVisibility!=null && !catalogVisibility.managing) {
            catalogVisibility.setHeading(UiLanguage.text(R.string.ui_all_apps,"Все приложения"),false);
        }
        if (undoMessage!=null) homeContent.removeView(undoMessage);
        undoMessage=null;
        undoHide=null;
    }

    private boolean companionTimersAvailable() {
        try {
            getPackageManager().getActivityInfo(new ComponentName("tv.nature.volume.boot",
                    "tv.nature.volume.boot.TimerActivity"), 0);
            return true;
        } catch (PackageManager.NameNotFoundException unavailable) {
            return false;
        }
    }

    private void dismissSettingsHint() {
        if (settingsHint==null) return;
        handler.removeCallbacks(expireSettingsHint);
        root.removeView(settingsHint);
        settingsHint=null;
    }

    private void openSettings(boolean visibilityReturn) {
        if (settingsPanel!=null || !canShowHomeChrome()) return;
        ExitContext.begin("settings");
        SettingsPanel ready=!visibilityReturn && settingsOrigin!=null && preparedSettings!=null
                && preparedSettings.matches(root) ? preparedSettings : null;
        discardPreparedMenus();
        dismissSettingsHint();
        ++resumeGeneration;
        deferStatus=false;
        handler.removeCallbacks(refreshStatus);
        handler.removeCallbacks(startIdleScreensaver);
        handler.removeCallbacks(rotate);
        if (frameSample!=null) frameSample.stop();
        if (resumeShelf!=null) resumeShelf.clearPreview(false);
        panels.clear(root);
        TvMotion.reset(homeContent);
        lastDockFocus=root.findFocus();
        favoritesAtSettingsOpen=getPreferences(MODE_PRIVATE).getString("favorite_packages",null);
        settingsPanel=ready!=null ? ready : new SettingsPanel(this,this::closeSettings);
        updatePanelVisibility(true);
        settingsPanel.show(root,visibilityReturn);
        ExitContext.screen("settings");
        ExitContext.finish("settings","end");
        android.util.Log.d("KassatkaMotion","Settings panel opened");
    }

    private void discardSettingsOrigin() {
        if(settingsMorph!=null) {
            settingsMorph.cancel();
            settingsMorph=null;
        }
        if(settingsOrigin==null) return;
        root.removeView(settingsOrigin);
        settingsOrigin=null;
        homeContent.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        centerButton.setSelected(false);
        dimDockForControls();
    }

    private void closeSettings(int action) {
        if (settingsPanel==null) return;
        android.util.Log.d("KassatkaMotion","Settings panel closing");
        boolean returnToCenter=settingsOrigin!=null && action==SettingsPanel.CLOSE
                && foreground && !timerPanelOpen && !timerOverlayPending && !isFinishing();
        if(!returnToCenter) discardSettingsOrigin();
        else settingsMorph.prepareClose();
        settingsPanel.dispose();
        settingsPanel=null;
        ExitContext.screen(returnToCenter?"settings":diagnosticScreen());
        SharedPreferences prefs=getPreferences(MODE_PRIVATE);
        jumpMode=TvMotion.mode(prefs);
        if (foreground && (frameSample!=null)!=UsageStats.get(this).enabled()) {
            frameSample=frameSample==null
                    ? new HomeFrameSample(getWindow(),handler,UsageStats.get(this),motion) : null;
        }
        refreshShelfIfChanged(prefs,favoritesAtSettingsOpen);
        favoritesAtSettingsOpen=null;
        deferStatus=true;
        if(returnToCenter) {
            // The dock is already parked behind the controls. Restoring Home focus
            // first would traverse the shelf just to take focus away again.
            controls=settingsOrigin;
            settingsOrigin=null;
            handler.removeCallbacks(hideIdleDock);
            HomeControls returning=controls;
            settingsMorph.close(homeDock,homeStatus,()->{
                if (controls!=returning) return;
                homeContent.setVisibility(View.VISIBLE);
                dimDockForControls();
                returning.resumeSettings(currentBackground());
                handler.postDelayed(warmSettings,SettingsMorph.FOLD_MS+80L);
            });
        } else {
            restoringSettings=true;
            updatePanelVisibility(false);
            restoringSettings=false;
        }
        if (action==SettingsPanel.OPEN_VISIBILITY) {
            visibilityFromSettings=true;
            showApps();
            catalogVisibility.manageButton.performClick();
        } else if (action==SettingsPanel.OPEN_TIMERS) {
            settingsFromCatalog=false;
            openTimers();
        } else if (action==SettingsPanel.FIRST_HOME && canShowHomeChrome()) {
            settingsHint=new HomeSettingsHint(centerButton);
            root.addView(settingsHint,new FrameLayout.LayoutParams(-1,-1));
            handler.postDelayed(expireSettingsHint,10_000);
        } else if (settingsFromCatalog) {
            settingsFromCatalog=false;
            showApps();
            catalogVisibility.settings.requestFocusFromTouch();
        }
        // Keep disk, network and media queries out of the focus animation.
        int generation=resumeGeneration;
        handler.postDelayed(()->{
            if (!foreground || generation!=resumeGeneration) return;
            wallpaperLibrary.reload();
            applyWeatherPreferences(prefs);
            if (deferStatus) bindResumeShelf(prefs);
            deferStatus=false;
            scheduleWallpaperRotation();
            scheduleHomeScreensaver();
            refreshStatus.run();
        },returnToCenter?SettingsMorph.FOLD_MS+80L:400L);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        liveReminders.dismiss();
        returnToIptvControl=false;
        closeIptv(false);
        setIntent(intent);
        // Consume once: a later Back can resume the same Activity without a new intent.
        homeWithoutWindowAnimation=Intent.ACTION_MAIN.equals(intent.getAction())
                && intent.hasCategory(Intent.CATEGORY_HOME)
                && (intent.getFlags() & Intent.FLAG_ACTIVITY_NO_ANIMATION)!=0;
        dismissSettingsHint();
        settingsFromCatalog=false;
        discardSettingsOrigin();
        closeControls();
        if (settingsPanel!=null && !settingsPanel.inSetup() && !settingsPanel.homeRequestPending())
            closeSettings(SettingsPanel.CLOSE);
    }

    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data) {
        super.onActivityResult(requestCode,resultCode,data);
        if (settingsPanel!=null) settingsPanel.onActivityResult(requestCode,resultCode,data);
    }

    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results) {
        super.onRequestPermissionsResult(code,names,results);
        if (settingsPanel!=null) settingsPanel.onRequestPermissionsResult(code,names,results);
    }

    private final Runnable checkLiveRefresh=new Runnable(){
        @Override public void run(){
            if(!foreground || isDestroyed() || liveSource==null)return;
            if(!canShowHomeChrome() || !hasWindowFocus() || !networkWasConnected){
                handler.postDelayed(this,15000L);
                return;
            }
            handler.postDelayed(this,30*60*1000L);
            Context app=getApplicationContext();
            IptvStore.Download source=liveSource;
            java.util.concurrent.ForkJoinPool.commonPool().execute(()->{
                if(IptvStore.refreshHome(app,source,System.currentTimeMillis())) new Handler(Looper.getMainLooper()).post(()->{
                    // The download can outlive a pause or the Activity that started it.
                    MainActivity home=currentHome.get();
                    if(home!=null && home.foreground && !home.isDestroyed())
                        home.loadLiveChannels(home.resumeGeneration);
                });
                else IptvRatings.refreshAsync(app,IptvStore.read(app));
            });
        }
    };

    private void loadLiveChannels(int generation) {
        long revision=IptvStore.revision();
        long folders=IptvFolders.revision();
        if(liveRevision==revision && folderRevision==folders) {
            IptvRatings.refreshAsync(this,liveSnapshot);
            return;
        }
        Context app=getApplicationContext();
        java.util.concurrent.ForkJoinPool.commonPool().execute(()->{
            IptvStore.Snapshot snapshot;
            IptvFolders.Selection choice;
            try {
                snapshot=IptvStore.readChecked(app);
                choice=snapshot.favorites.isEmpty()?null:IptvFolders.current(app,snapshot.favorites);
            }
            catch (java.io.IOException unavailable) {
                // Retry on resume without treating a failed read as an empty playlist.
                return;
            }
            handler.post(()->{
                if(generation!=resumeGeneration || isDestroyed() || revision!=IptvStore.revision())return;
                if(folders!=IptvFolders.revision()){loadLiveChannels(generation);return;}
                liveRevision=revision;
                folderRevision=folders;
                liveFolder=choice;
                liveSnapshot=snapshot;
                bindLiveChannels(snapshot.favorites);
                IptvRatings.refreshAsync(app,snapshot);
            });
        });
    }

    private void bindLiveChannels(List<IptvStore.Channel> channels) {
        liveChannels=channels;
        refreshLiveReminders();
        if(controls!=null) controls.liveAvailable(!channels.isEmpty());
        if(settingsOrigin!=null) settingsOrigin.liveAvailable(!channels.isEmpty());
        if (channels.isEmpty() && liveShortcut.isFocused()) centerButton.requestFocusFromTouch();
        liveShortcut.setVisibility(!phone && channels.isEmpty()?View.GONE:View.VISIBLE);
        resumeShelf.liveAvailable(!channels.isEmpty());
    }

    private boolean openLiveShortcut() {
        if (liveChannels.isEmpty() || !foreground || !canShowHomeChrome() || tileMenu!=null
                || movingTile!=null || pendingLaunch!=null || launchedTile || root.getWidth()==0) return false;
        revealDock();
        aboveShelf();
        return true;
    }

    void refreshLiveReminders() {
        if(liveReminders!=null)liveReminders.refresh();
    }

    private void watchReminder(IptvStore.Channel channel) {
        if(iptv==null) {
            revealDock();
            List<IptvStore.Channel> initial=java.util.Collections.singletonList(channel);
            for(IptvStore.Channel favorite:liveChannels)if(favorite.id.equals(channel.id)) {
                initial=liveChannels;
                break;
            }
            aboveShelf(initial,channel.id,false);
        }
        if(iptv!=null)iptv.watchReminder(channel);
    }

    private final class HomeCallouts {
        View card;
        ImageView logo;
        IptvStore.Channel last;
        int generation;
        private final Runnable expire=this::clear;
        void clear() {
            generation++;
            handler.removeCallbacks(expire);
            if(logo!=null) IptvLogos.unbind(logo);
            if(card!=null) root.removeView(card);
            card=null;
            logo=null;
            last=null;
        }
        TextView text(String value,int size,int color){
            TextView t=new TextView(MainActivity.this);
            t.setText(value);
            t.setTextColor(color);
            t.setTextSize(size*TvReadability.scale(MainActivity.this));
            t.setMaxLines(1);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            SoftLight.type(t,600);
            return t;
        }
        void show(View panel,int x,int y,int width){
            panel.setBackground(SoftLight.plate(MainActivity.this,0xf3132539,14));
            panel.setPadding(dp(16),dp(10),dp(16),dp(10));
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(width,-2);
            lp.leftMargin=x;lp.topMargin=y;
            root.addView(panel,lp);
            card=panel;
            panel.setAlpha(0f);
            panel.animate().alpha(1).setDuration(150).start();
        }
        void tile(View origin,boolean focused) {
            clear();
            if(!focused || movingTile!=null || getPreferences(MODE_PRIVATE).getBoolean("tile_hint_seen",false)) return;
            int request=generation;
            handler.postDelayed(()->{
                if(request!=generation || !foreground || !origin.hasFocus() || !canShowHomeChrome()
                        || !origin.isShown() || tileMenu!=null || movingTile!=null || pendingLaunch!=null
                        || !origin.isLaidOut() || heldTile!=null || settingsHint!=null || dockAutoHidden) return;
                int[] xy=new int[2];
                origin.getLocationInWindow(xy);
                TextView hint=text(origin.getContentDescription()+"   ·   "+getString(R.string.read_hold),14,SoftLight.TEXT);
                hint.measure(View.MeasureSpec.UNSPECIFIED,View.MeasureSpec.UNSPECIFIED);
                int width=Math.min(root.getWidth()-dp(48),hint.getMeasuredWidth()+dp(36));
                int x=Math.max(dp(24),Math.min(xy[0]+(origin.getWidth()-width)/2,root.getWidth()-width-dp(24)));
                show(hint,x,Math.max(0,xy[1]-dp(64)),width);
                handler.postDelayed(expire,3800);
                getPreferences(MODE_PRIVATE).edit().putBoolean("tile_hint_seen",true).apply();
            },1150);
        }
        void live(boolean focused) {
            clear();
            if(!focused || liveChannels.isEmpty())return;
            int request=generation;
            Context app=getApplicationContext();
            handler.postDelayed(()->{
                if(request!=generation || !liveShortcut.isFocused())return;
                java.util.concurrent.ForkJoinPool.commonPool().execute(()->{
                    try {
                        IptvStore.Channel c=IptvHistory.last(app);
                        if(c!=null) handler.post(()->render(request,c));
                    }catch(java.io.IOException | RuntimeException ignored) {
                        // A missing history must never prevent access to the channel list.
                    }
                });
            },250);
        }
        void render(int request,IptvStore.Channel channel) {
            if(request!=generation || !foreground || !liveShortcut.isFocused() || !canShowHomeChrome()
                    || liveRevision!=IptvStore.revision() || !liveShortcut.isShown()) return;
            last=channel;
            LinearLayout body=new LinearLayout(MainActivity.this);
            body.setOrientation(LinearLayout.VERTICAL);
            body.addView(text(getString(R.string.read_last),14,SoftLight.MINT));
            LinearLayout row=new LinearLayout(MainActivity.this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            logo=new ImageView(MainActivity.this);
            logo.setImageResource(R.drawable.iptv_shortcut);
            row.addView(logo,dp(72),dp(54));
            if(!android.text.TextUtils.isEmpty(channel.logo)) IptvLogos.bind(logo,channel.logo);
            LinearLayout info=new LinearLayout(MainActivity.this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setPadding(dp(10),0,0,0);
            info.addView(text(channel.displayName(),18,Color.WHITE));
            long now=System.currentTimeMillis();
            IptvStore.Program p=channel.current(now);
            if(p!=null && p.end>p.start) {
                info.addView(text(p.title,14,SoftLight.SOFT));
                android.widget.ProgressBar bar=new android.widget.ProgressBar(MainActivity.this,null,android.R.attr.progressBarStyleHorizontal);
                bar.setProgressTintList(android.content.res.ColorStateList.valueOf(SoftLight.MINT));
                bar.setProgress((int)(100L*(now-p.start)/(p.end-p.start)));
                info.addView(bar,-1,dp(8));
            }
            row.addView(info,new LinearLayout.LayoutParams(0,-2,1));
            body.addView(row,-1,dp(76));
            body.addView(text("OK · "+getString(R.string.iptv_grid_watch)+"    ↓ "+getString(R.string.iptv_favorites),13,SoftLight.TEXT));
            int[] xy=new int[2];liveShortcut.getLocationInWindow(xy);
            show(body,xy[0],xy[1]+liveShortcut.getHeight()+dp(8),Math.min(dp(380),root.getWidth()-xy[0]-dp(16)));
        }
    }

    private void aboveShelf(){
        aboveShelf(liveChannels,previousChannel,true);
    }

    private void aboveShelf(List<IptvStore.Channel> initial,String select,boolean restoreFolder){
        if(initial.isEmpty() || root.getWidth()==0){focusControls();return;}
        dismissSettingsHint();
        resumeShelf.dismiss();
        View origin=root.findFocus();
        if(origin instanceof HomeTile || origin==appsAction) quickOrigin=origin;
        cancelHold();
        clearUndo();
        handler.removeCallbacks(hideIdleDock);
        handler.removeCallbacks(startIdleScreensaver);
        handler.removeCallbacks(rotate);
        iptv=new IptvPanel(this,root.getWidth(),root.getHeight(),homeDock.getTop(),
                initial,select,()->closeIptv(false),()->closeIptv(true),
                liveSnapshot!=null && liveSnapshot.ratingsSupported);
        if(restoreFolder)iptv.restoreFolder(liveFolder);
        syncMenuBackdrop();
        if (iptvNeedsVideoOutput()) coverWallpaperForIptv();
        root.addView(iptv,new FrameLayout.LayoutParams(-1,-1));
        ExitContext.screen(iptv.diagnosticScreen());
        iptv.start();
        homeContent.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
    }

    private void closeIptv(boolean controlsNext){
        if(iptv==null)return;
        IptvPanel old=iptv;
        previousChannel=old.selection();
        IptvFolders.Selection chosen=old.folderSelection();
        if(chosen!=null)liveFolder=chosen;
        old.dispose();
        root.removeView(old);
        iptv=null;
        if (videoHandoff!=null) {
            cancelVideoHandoff();
            if (videoFrameReady) setPosterVisible(false);
        }
        ExitContext.screen(diagnosticScreen());
        homeContent.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if(controlsNext) centerButton.requestFocusFromTouch();
        else returnToShelf();
        syncMenuBackdrop();
        if (homeVisible && iptvNeedsVideoOutput() && !videoFrameReady) {
            returningFromIptv=true;
            videoStartPending=true;
            root.postOnAnimationDelayed(resumeVideo,controlsNext?450L:160L);
        }
        scheduleDockHide();
        scheduleHomeScreensaver();
        scheduleWallpaperRotation();
    }

    private void focusControls() {
        View from=root.findFocus();
        if (from==appsAction || from instanceof HomeTile) quickOrigin=from;
        resumeShelf.dismiss();
        if (root.findFocus() instanceof HomeTile) quickOrigin=root.findFocus();
        centerButton.requestFocusFromTouch();
    }

    private void returnToShelf() {
        View view=quickOrigin;
        if(view==null || !view.isShown() || !view.isAttachedToWindow()){
            ViewGroup shelf=(ViewGroup)((ViewGroup)homeDock).getChildAt(0);
            view=shelf.getChildCount()==0?appsAction:shelf.getChildAt(((FavoriteRow)shelf).first);
        }
        view.requestFocusFromTouch();
    }

    String quickNetwork() {
        String network=networkLabel.getText().toString();
        return "Wi-Fi".equals(network)?UiLanguage.text(R.string.ui_connected,"Подключено"):"LAN".equals(network)?UiLanguage.text(R.string.ui_ethernet,"Кабель"):network;
    }

    private String currentBackground() {
        if(autoWeatherWallpaper) return UiLanguage.text(R.string.ui_weather,"По погоде");
        WallpaperLibrary.Entry custom=wallpaperLibrary.get(wallpaperIndex);
        if(custom!=null) return custom.name;
        if(wallpaperIndex==RIVENDELL_WALLPAPER) {
            // showWallpaper resolved this exact scene. Opening the panel must not stat the video again.
            return homeVideo==null?UiLanguage.text(R.string.ui_rivendell,"Ривенделл"):homeVideo.displayTitle();
        }
        String[] names={UiLanguage.text(R.string.ui_forest,"Лес"),UiLanguage.text(R.string.ui_mountains,"Горы"),UiLanguage.text(R.string.ui_valley,"Долина"),UiLanguage.text(R.string.ui_tent,"Палатка"),UiLanguage.text(R.string.ui_ocean,"Океан")};
        return wallpaperIndex>=0 && wallpaperIndex<names.length?names[wallpaperIndex]:UiLanguage.text(R.string.ui_gallery,"Галерея");
    }

    private int headerBottom() {
        int[] header=new int[2];
        homeStatus.getLocationInWindow(header);
        return header[1]+homeStatus.getHeight();
    }

    private void prepareSettings() {
        if (controls==null || !foreground || !hasWindowFocus() || !controls.isShown()
                || settingsPanel!=null || preparedSettings!=null || root.getWidth()==0 || root.getHeight()==0) return;
        preparedSettings=new SettingsPanel(this,this::closeSettings);
        preparedSettings.prepare(root);
    }

    private void discardPreparedSettings() {
        handler.removeCallbacks(warmSettings);
        preparedSettings=null;
    }

    private void discardPreparedMenus() {
        discardPreparedSettings();
        waitingForCatalogIndex=false;
        handler.removeCallbacks(warmControls);
        handler.removeCallbacks(warmCatalog);
        preparedCatalog=null;
        preparedControls=null;
    }

    private boolean idleForMenus() {
        return foreground && homeVisible && canShowHomeChrome() && hasWindowFocus()
                && !launchedTile && pendingLaunch==null && tileMenu==null && movingTile==null
                && !backdropExiting && root.getWidth()>0 && root.getHeight()>0
                && (lastMenuInput==0 || SystemClock.uptimeMillis()-lastMenuInput>500);
    }

    private boolean canKeepCatalog() {
        List<CatalogIndex.Entry> entries=catalogIndex.entries();
        android.app.ActivityManager am=getSystemService(android.app.ActivityManager.class);
        return entries!=null && entries.size()<=64 && am!=null && !am.isLowRamDevice();
    }

    // Measure against the real Home bounds. Detached views cannot take focus,
    // receive touches, or add render layers to the visible window.
    private void measureMenu(View menu) {
        int w=root.getWidth(),h=root.getHeight();
        menu.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        menu.layout(0,0,w,h);
    }

    private boolean menuReady(Runnable task) {
        if (idleForMenus()) return true;
        // A key during the initial delay should defer preparation until idle.
        // Only retry recent input; do not poll a hidden or unfocused window.
        if (lastMenuInput!=0 && SystemClock.uptimeMillis()-lastMenuInput<=500
                && foreground && homeVisible && canShowHomeChrome() && hasWindowFocus()) {
            handler.removeCallbacks(task);
            handler.postDelayed(task,task==warmControls?550:800);
        }
        return false;
    }

    private void prepareControls() {
        if (preparedControls!=null || !menuReady(warmControls)) return;
        preparedControls=new HomeControls(this,root.getWidth(),root.getHeight(),headerBottom());
        measureMenu(preparedControls);
    }

    private void prepareCatalog() {
        if (preparedCatalog!=null || !menuReady(warmCatalog)) return;
        if (catalogIndex.entries()==null) {
            waitingForCatalogIndex=true;
            return;
        }
        if (!canKeepCatalog()) return;
        CatalogVisibility menu=createCatalog();
        preparedCatalog=menu;
        iconLoader.afterArtwork(()->{
            if (menu!=preparedCatalog || !idleForMenus()) return;
            measureMenu(menu.panel);
            // MSSP1 caches the entire panel in a single render layer for the
            // zoom. A second grid texture adds a full-size blend to every frame.
            if (Build.VERSION.SDK_INT>=28 && root.isHardwareAccelerated()
                    && !WallpaperCadence.isXiaomi(Build.MODEL,Build.VERSION.SDK_INT)) {
                android.graphics.Picture picture=menu.scroll.recordPage();
                if (picture!=null) iconLoader.renderPage(picture,image->{
                    if (menu==preparedCatalog && menu.panel.getParent()==null)
                        menu.scroll.setPage(image);
                });
            }
        });
    }

    private void openControls() {
        openControls(false);
    }

    private void openControls(boolean focusIptv) {
        dismissSettingsHint();
        if(!canShowHomeChrome() || tileMenu!=null || movingTile!=null || !foreground
                || pendingLaunch!=null || launchedTile || root.getHeight()==0) return;
        revealDock();
        clearUndo();
        cancelHold();
        focusControls();
        panels.clear(root);
        handler.removeCallbacks(hideIdleDock);
        handler.removeCallbacks(startIdleScreensaver);
        handler.removeCallbacks(rotate);
        int width=root.getWidth(),height=root.getHeight(),bottom=headerBottom();
        controls=preparedControls;
        preparedControls=null;
        if (controls==null || !controls.prepare(width,height,bottom))
            controls=new HomeControls(this,width,height,bottom);
        syncMenuBackdrop();
        centerButton.setSelected(true);
        homeContent.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        root.addView(controls,new FrameLayout.LayoutParams(-1,-1));
        ExitContext.screen("settings");
        dimDockForControls();
        controls.liveAvailable(!liveChannels.isEmpty());
        controls.show(currentBackground(),focusIptv);
        handler.postDelayed(warmSettings,260);
    }

    private void dimDockForControls() {
        sceneNotice.setAlpha(controls==null?1f:0f);
        if(phoneClock!=null) phoneClock.setAlpha(controls==null?1f:0f);
        ViewGroup shell=(ViewGroup)homeDock;
        ViewGroup shelf=(ViewGroup)shell.getChildAt(0);
        for(int i=0;i<shelf.getChildCount();i++){
            View tile=shelf.getChildAt(i);
            int end=homeContent.getPaddingLeft()+shelf.getLeft()+tile.getRight();
            tile.setAlpha(controls==null?1f:end>controls.leftEdge?0f:.72f);
        }
        appsAction.setAlpha(controls==null?1f:0f);
    }

    void closeControls() {
        if(controls==null) return;
        discardPreparedSettings();
        discardSettingsOrigin();
        HomeControls current=controls;
        controls=null;
        ExitContext.screen(diagnosticScreen());
        releaseBackdropAfter(TvMotion.PANEL_CLOSE_MS);
        current.dispose();
        current.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        homeContent.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        dimDockForControls();
        centerButton.setSelected(false);
        centerButton.requestFocusFromTouch();
        panels.dismissControls(root,current);
        preparedControls=current;
        scheduleDockHide();
        scheduleHomeScreensaver();
        scheduleWallpaperRotation();
    }

    void openControlScreen(Class<?> screen) {
        startActivity(new Intent(this,screen));
        // Home dismisses the center. Only a normal return from IPTV restores its shortcut.
        returnToIptvControl=screen==IptvSettingsActivity.class;
        closeControls();
        if(returnToIptvControl) updatePanelVisibility(true);
    }

    void quickApplications() {
        if(!phone || controls==null) return;
        closeControls();
        showApps();
    }

    void quickLiveMenu() {
        if(controls==null || liveChannels.isEmpty()) return;
        closeControls();
        if(openLiveShortcut()) iptv.openMenu();
    }

    void quickSettings() {
        if(controls==null || settingsPanel!=null) return;
        discardSettingsOrigin();
        settingsOrigin=controls;
        controls=null;
        settingsOrigin.park();
        openSettings(false);
        lastDockFocus=centerButton;
        if(settingsPanel==null) {
            discardSettingsOrigin();
            return;
        }
        settingsMorph=new SettingsMorph(root,settingsOrigin.settingsButton(),
                settingsPanel.motionCard(),settingsPanel.motionMark());
        settingsMorph.open();
    }

    void quickTimers() {
        closeControls();
        openTimers(true);
    }

    private void openTimers() { openTimers(false); }

    private void openTimers(boolean sleep) {
        if (RemoteKeyService.showGlassTimers(sleep)) return;
        if (companionTimersAvailable()) {
            try {
                startActivity(new Intent().setClassName("tv.nature.volume.boot",
                        "tv.nature.volume.boot.TimerActivity"));
                return;
            } catch (ActivityNotFoundException ignored) { }
        }
        startActivity(new Intent(this, TimerMenuActivity.class).putExtra("focus_sleep",sleep));
    }

    private String favoriteName(String pkg) {
        switch (pkg) {
            case "com.gsgroup.tricoloronline": return "Триколор Кино и ТВ";
            case "top.rootu.lampa": return "Lampa";
            case "ru.ivi.client": return "Иви";
            case "ru.kinopoisk.tv": return "Кинопоиск";
            case "com.google.android.youtube.tv": return "YouTube";
            case "ru.rutube.app": return "Rutube";
            default:
                try { return getPackageManager().getApplicationLabel(
                        getPackageManager().getApplicationInfo(pkg, 0)).toString(); }
                catch (PackageManager.NameNotFoundException ignored) { return pkg; }
        }
    }

    private void toggleFavorite(String pkg, TextView status) {
        if (favorites.contains(pkg)) favorites.remove(pkg);
        else {
            if (favorites.size() >= MAX_FAVORITES) {
                Toast.makeText(this, UiLanguage.text(R.string.ui_pin_up_to_9_apps,"На главной помещается до 9 приложений"), Toast.LENGTH_SHORT).show();
                return;
            }
            favorites.add(pkg);
        }
        saveFavorites();
        updateFavoriteStatus(pkg, status);
    }

    private void saveFavorites() {
        preparedCatalog=null;
        if (catalogVisibility!=null) catalogVisibility.scroll.dropPage();
        getPreferences(MODE_PRIVATE).edit()
                .putString("favorite_packages", TextUtils.join(",", favorites)).apply();
        if (catalogVisibility != null) {
            for (CatalogTile card : catalogVisibility.cards) {
                card.setPinned(favorites.contains(card.getTag()));
            }
        }
        favoritesDirty = true;
    }

    private void updateFavoriteStatus(String pkg, TextView status) {
        boolean selected = favorites.contains(pkg);
        status.setText(getString(selected ? R.string.ui_ok_to_unpin : R.string.ui_ok_to_pin, favoriteName(pkg)));
    }

    private void buildHome() {
        handler.removeCallbacks(hideIdleDock);
        dockAutoHidden = false;
        lastDockFocus = null;
        stopVideoWallpaper();
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(12, 20, 28));
        // The opaque root already fills the window behind the wallpaper.
        getWindow().setBackgroundDrawable(null);
        wallpaperLayer = new FrameLayout(this);
        root.addView(wallpaperLayer, new FrameLayout.LayoutParams(-1, -1));
        wallpaper = new ImageView(this);
        wallpaper.setScaleType(ImageView.ScaleType.CENTER_CROP);
        // Keep decoder buffers out of the launcher render pass. Cover the surface
        // with the existing poster until the decoder has presented its first frame.
        videoWallpaper = new SurfaceView(this);
        videoWallpaper.setVisibility(View.GONE);
        videoWallpaper.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder holder) {
                if (holder == videoWallpaper.getHolder()) startVideoWallpaper();
            }
            @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) { }
            @Override public void surfaceDestroyed(SurfaceHolder holder) {
                if (holder != videoWallpaper.getHolder()) return;
                setPosterVisible(true);
                releaseVideoPlayer();
            }
        });
        wallpaperLayer.addView(videoWallpaper, new FrameLayout.LayoutParams(-1, -1));
        if (WallpaperCadence.isXiaomi(Build.MODEL,Build.VERSION.SDK_INT)) {
            SurfaceView still=new SurfaceView(this);
            photoSurface=new PhotoSurface(still,wallpaper);
            wallpaperLayer.addView(still,new FrameLayout.LayoutParams(-1,-1));
        }
        wallpaperLayer.addView(wallpaper, new FrameLayout.LayoutParams(-1, -1));
        campfireMotion = new CampfireMotionView();
        wallpaperLayer.addView(campfireMotion, new FrameLayout.LayoutParams(-1, -1));
        oceanMotion = new OceanMotionView();
        root.addView(oceanMotion, new FrameLayout.LayoutParams(-1, -1));
        weatherParticles = new WeatherParticlesView(this);
        root.addView(weatherParticles, new FrameLayout.LayoutParams(-1, -1));

        // The tint varies only vertically. Sample a single column instead of
        // evaluating a five-stop gradient across the whole screen on every frame.
        scrim = new View(this);
        Drawable fade = homeShade();
        int height=Math.max(1,getResources().getDisplayMetrics().heightPixels);
        Bitmap strip=Bitmap.createBitmap(1,height,Bitmap.Config.ARGB_8888);
        fade.setBounds(0,0,1,height);
        fade.draw(new Canvas(strip));
        shadeStrip=strip;
        BitmapDrawable shade=new BitmapDrawable(getResources(),strip);
        shade.setFilterBitmap(true);
        scrim.setBackground(shade);
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
        wallpaperDim = new View(this);
        appliedDim = -1;
        root.addView(wallpaperDim, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout content = new LinearLayout(this);
        homeContent = content;
        content.setOrientation(LinearLayout.VERTICAL);
        if (phone) content.setPadding(dp(16),dp(10),dp(16),dp(16));
        else content.setPadding(dp(42), dp(26), dp(42), dp(10));
        content.setClipChildren(false);
        content.setClipToPadding(false);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        content.addView(header, new LinearLayout.LayoutParams(-1, -2));
        homeStatus=header;
        liveShortcut=text("IPTV",16,SoftLight.TEXT,true);
        SoftLight.type(liveShortcut,650);
        liveShortcut.setVisibility(View.GONE);
        liveShortcut.setGravity(Gravity.CENTER);
        liveShortcut.setSingleLine();
        liveShortcut.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.iptv_shortcut,0,0,0);
        liveShortcut.setCompoundDrawablePadding(dp(7));
        // Expand only the paint, not the existing hit target or its neighbours.
        header.setClipChildren(false);
        int inset=-dp(12);
        android.graphics.drawable.StateListDrawable liveStates=new android.graphics.drawable.StateListDrawable();
        liveStates.addState(SoftLight.FOCUS,new android.graphics.drawable.InsetDrawable(
                SoftLight.plate(this,SoftLight.PAPER,24),inset,0,inset,0));
        liveShortcut.setBackground(liveStates);
        liveShortcut.setPadding(0,0,0,0);
        liveShortcut.setTextColor(SoftLight.TEXT);
        liveShortcut.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(SoftLight.TEXT));
        liveShortcut.setContentDescription("IPTV · "+getString(R.string.iptv_favorites));
        liveShortcut.setFocusable(true);
        liveShortcut.setDefaultFocusHighlightEnabled(false);
        liveShortcut.setOnClickListener(v->{
            if(phone && liveChannels.isEmpty()) startActivity(new Intent(this,IptvSettingsActivity.class));
            else {
                IptvStore.Channel recent=callouts.last;
                if(openLiveShortcut() && recent!=null) iptv.watchReminder(recent);
            }
        });
        liveShortcut.setOnFocusChangeListener((v,focused)->{
            if(!phone) callouts.live(focused);
            int color=focused?SoftLight.INK:SoftLight.TEXT;
            liveShortcut.setTextColor(color);
            liveShortcut.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(color));
            float scale=focused?1.035f:1f;
            v.animate().scaleX(scale).scaleY(scale).setDuration(150).start();
        });
        header.addView(liveShortcut,new LinearLayout.LayoutParams(-2,dp(48)));
        // Measure the status group only in the space left by IPTV. A weighted
        // spacer lets a long city push the time and date past the right edge.
        FrameLayout statusSlot = new FrameLayout(this);
        header.addView(statusSlot, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout statusCapsule = new LinearLayout(this);
        statusCapsule.setGravity(Gravity.CENTER_VERTICAL);
        if (!phone) statusCapsule.setPadding(dp(18), dp(5), dp(22), dp(5));
        // Let the weather, network, and clock float over the wallpaper.
        statusSlot.addView(statusCapsule, new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL));
        weatherStatus = text("", 17, SoftLight.TEXT, false);
        SoftLight.type(weatherStatus,550);
        weatherStatus.setGravity(Gravity.CENTER);
        weatherStatus.setVisibility(View.GONE);
        LinearLayout.LayoutParams weatherParams = new LinearLayout.LayoutParams(-2, dp(42));
        weatherParams.rightMargin = dp(11);
        weatherStatus.setSingleLine();
        weatherStatus.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        weatherParams.weight=1;
        if(!verticalPhone) statusCapsule.addView(weatherStatus, weatherParams);
        networkStatus = new LinearLayout(this);
        networkStatus.setOrientation(LinearLayout.HORIZONTAL);
        networkStatus.setGravity(Gravity.CENTER);
        networkStatus.setPadding(0, 0, 0, 0);
        networkDot = new View(this);
        GradientDrawable dotBackground = new GradientDrawable();
        dotBackground.setShape(GradientDrawable.OVAL);
        dotBackground.setColor(0xFF4ADE9C);
        networkDot.setBackground(dotBackground);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(10), dp(10));
        dotParams.rightMargin = dp(7);
        networkStatus.addView(networkDot, dotParams);
        networkLabel = text(UiLanguage.text(R.string.ui_checking_network,"Проверка сети"), 14, 0xFFF4F8FB, false);
        SoftLight.type(networkLabel,550);
        networkStatus.addView(networkLabel);
        networkBars = new LinearLayout(this);
        networkBars.setGravity(Gravity.BOTTOM);
        LinearLayout.LayoutParams barsParams = new LinearLayout.LayoutParams(-2, dp(14));
        barsParams.leftMargin = dp(8);
        networkStatus.addView(networkBars, barsParams);
        for (int i = 0; i < signalBars.length; i++) {
            View bar = new View(this);
            GradientDrawable barBackground = new GradientDrawable();
            barBackground.setColor(0xFFF4FFFA);
            barBackground.setCornerRadius(dp(2));
            bar.setBackground(barBackground);
            bar.setAlpha(0.25f);
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(dp(3), dp(5 + i * 3));
            if (i > 0) barParams.leftMargin = dp(2);
            networkBars.addView(bar, barParams);
            signalBars[i] = bar;
        }
        LinearLayout.LayoutParams networkParams = new LinearLayout.LayoutParams(-2, dp(30));
        networkParams.rightMargin = dp(phone?3:16);
        if (phone) {
            networkLabel.setVisibility(View.GONE);
            dotParams.rightMargin=0;
            barsParams.leftMargin=dp(4);
            weatherParams.rightMargin=dp(6);
            weatherStatus.setTextSize(14);
            if (getResources().getConfiguration().screenWidthDp<380) networkStatus.setVisibility(View.GONE);
        }
        statusCapsule.addView(networkStatus, networkParams);
        centerButton=HomeControls.trigger(this);
        centerButton.setOnClickListener(v->openControls());
        centerButton.setPadding(dp(8),dp(10),dp(8),dp(10));
        LinearLayout.LayoutParams centerParams=new LinearLayout.LayoutParams(dp(40),dp(44));
        centerParams.rightMargin=dp(12);
        if (phone) {
            centerButton.setPadding(dp(12),dp(12),dp(12),dp(12));
            centerParams.width=centerParams.height=dp(48);
            centerParams.rightMargin=dp(3);
        }
        statusCapsule.addView(centerButton,centerParams);
        LinearLayout clockColumn = new LinearLayout(this);
        clockColumn.setOrientation(LinearLayout.VERTICAL);
        clockColumn.setGravity(Gravity.END);
        dockClock=WallpaperCadence.isXiaomi(Build.MODEL,Build.VERSION.SDK_INT) ? new DockClock(this) : null;
        TextClock clock = dockClock!=null ? dockClock : new TextClock(this);
        clock.setFormat24Hour("HH:mm");
        clock.setTextColor(Color.WHITE);
        clock.setTextSize(phone?22:getResources().getConfiguration().screenWidthDp>=800?33:24);
        SoftLight.type(clock,650);
        clock.setIncludeFontPadding(false);
        clock.setLetterSpacing(-.03f);
        clock.setFontFeatureSettings("tnum");
        clock.setGravity(Gravity.END);
        clock.setSingleLine();
        clock.setMinWidth((int)Math.ceil(clock.getPaint().measureText("00:00")));
        clockColumn.addView(clock);
        TextView date = new TextView(this);
        java.util.Locale locale=getResources().getConfiguration().getLocales().get(0);
        String pattern=android.text.format.DateFormat.getBestDateTimePattern(locale,verticalPhone?"MMMMEEEEd":"MMMEd");
        java.time.format.DateTimeFormatter calendarFormat=java.time.format.DateTimeFormatter.ofPattern(pattern,locale);
        date.setText(calendarFormat.format(java.time.LocalDate.now()));
        clock.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) {}
            public void afterTextChanged(android.text.Editable s) {
                String today=calendarFormat.format(java.time.LocalDate.now());
                if (!today.contentEquals(date.getText())) date.setText(today);
            }
        });
        date.setTextColor(0xffe3eaf1);
        SoftLight.type(date,500);
        date.setIncludeFontPadding(false);
        date.setTextSize(phone?12:14);
        date.setGravity(Gravity.END);
        phoneClock=null;
        if(verticalPhone) {
            phoneClock=clockColumn;
            clockColumn.setGravity(Gravity.CENTER_HORIZONTAL);
            int heightDp=getResources().getConfiguration().screenHeightDp;
            int pad=Math.max(8,Math.min(68,(heightDp-500)/6));
            int size=heightDp<620?62:heightDp<720?78:94;
            clockColumn.setPadding(0,dp(pad),0,dp(8));
            clock.setMinWidth(0);
            clock.setGravity(Gravity.CENTER);
            clock.setFormat12Hour("h:mm a");
            SoftLight.type(clock,550);
            clock.setLetterSpacing(-.045f);
            clock.setAutoSizeTextTypeUniformWithConfiguration(36,size,1,android.util.TypedValue.COMPLEX_UNIT_DIP);
            clock.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(size+16)));
            clock.setShadowLayer(dp(9),0,dp(2),0x74041220);
            date.setGravity(Gravity.CENTER);
            date.setSingleLine();
            date.setShadowLayer(dp(4),0,dp(1),Color.BLACK);
            date.setAutoSizeTextTypeUniformWithConfiguration(12,18,1,android.util.TypedValue.COMPLEX_UNIT_DIP);
            clockColumn.addView(date,0,new LinearLayout.LayoutParams(-1,dp(27)));
            weatherStatus.setBackground(SoftLight.plate(this,0x85112438,22));
            weatherStatus.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(SoftLight.MINT));
            weatherStatus.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,17);
            weatherStatus.setPadding(dp(16),0,dp(16),0);
            weatherParams.rightMargin=0;
            weatherParams.weight=0;
            weatherParams.topMargin=dp(8);
            clockColumn.addView(weatherStatus,weatherParams);
            content.addView(clockColumn,new LinearLayout.LayoutParams(-1,-2));
        } else {
            clockColumn.addView(date);
            statusCapsule.addView(clockColumn);
        }
        restoreCachedWeather();

        sceneNotice=homeNotice(R.drawable.quick_pic);
        sceneNotice.setFontFeatureSettings("tnum");
        sceneNotice.setVisibility(View.GONE);
        LinearLayout.LayoutParams noticeParams=new LinearLayout.LayoutParams(-2,-2);
        noticeParams.gravity=Gravity.END;
        noticeParams.setMarginEnd(dp(22));
        noticeParams.topMargin=dp(6);
        content.addView(sceneNotice,noticeParams);

        resumeShelf = new ResumeShelf(this, () -> launch(EmbyResume.CLIENT));
        resumeShelf.onTop(this::aboveShelf);
        bindLiveChannels(liveChannels);
        View spacer = resumeShelf;
        content.addView(spacer, new LinearLayout.LayoutParams(-1, 0, 1));

        View initialFocus = buildDock(content);
        setContentView(root);
        initialFocus.requestFocus();
        scheduleDockHide();
    }

    // Keep all pins attached so reordering and saving still use the full package order.
    private static final class FavoriteRow extends LinearLayout implements Runnable {
        int first;
        int capacity=VISIBLE_FAVORITES;
        private long navigationUntil;
        FavoriteRow(Context context) { super(context); }

        // Keep vsync callbacks warm between horizontal steps, only until the
        // context shelf's dwell interval. No invalidation or idle rendering.
        private void keepCadence() {
            if (!ValueAnimator.areAnimatorsEnabled() || !isAttachedToWindow()) return;
            if (navigationUntil==0) postOnAnimation(this);
            navigationUntil=SystemClock.uptimeMillis()+1500L;
        }

        @Override public void run() {
            if (SystemClock.uptimeMillis()<navigationUntil && hasWindowFocus() && hasFocus() && isShown())
                postOnAnimation(this);
            else navigationUntil=0;
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(this);
            navigationUntil=0;
            super.onDetachedFromWindow();
        }

        @Override protected void onLayout(boolean changed,int l,int t,int r,int b) {
            super.onLayout(changed,l,t,r,b);
            // A new window changes tile positions without resizing the row itself.
            if (getChildCount()>capacity && getFocusedChild() instanceof HomeTile tile
                    && tile.reflection!=null) tile.reflection.align();
        }

        boolean reveal(View tile) {
            int index=indexOfChild(tile);
            int start=Math.max(0,Math.min(first,getChildCount()-capacity));
            if (index<start) start=Math.max(0,index);
            else if (index>=start+capacity) start=index-capacity+1;
            boolean shifted=first!=start;
            first=start;
            for(int i=0;i<getChildCount();i++)
                getChildAt(i).setVisibility(i>=first && i<first+capacity ? VISIBLE : GONE);
            return shifted;
        }

        boolean navigate(View tile, int key, KeyEvent event) {
            int delta=key==KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1;
            if (getLayoutDirection()==LAYOUT_DIRECTION_RTL) delta=-delta;
            View next=getChildAt(indexOfChild(tile)+delta);
            if (next==null) return true;
            if (event.getAction()==KeyEvent.ACTION_DOWN) keepCadence();
            if (next.getVisibility()==VISIBLE) return false;
            if (event.getAction()==KeyEvent.ACTION_DOWN) {
                reveal(next);
                next.requestFocusFromTouch();
            }
            return true;
        }
    }

    private View buildDock(LinearLayout content) {
        quickOrigin=null;
        FrameLayout dockShell = new FrameLayout(this);
        homeDock = dockShell;
        dockShell.setClipChildren(false);
        dockShell.setClipToPadding(false);
        dockShell.setPadding(0, dp(8), 0, 0);

        FavoriteRow dock = new FavoriteRow(this);
        dock.setClipChildren(false);
        dock.setClipToPadding(false);
        FrameLayout reflectionRow = new FrameLayout(this);
        shelfPackages=availableFavorites();
        int count = shelfPackages.size();
        reflectionEnabled=TileReflection.enabled(getPreferences(MODE_PRIVATE));
        TileReflection reflection=reflectionEnabled ? new TileReflection(this,dock) : null;
        android.util.DisplayMetrics metrics=getResources().getDisplayMetrics();
        int width=Math.min(metrics.widthPixels,Math.round(metrics.heightPixels*16f/9f));
        // The mockup spaces the visible banners, excluding the focus insets of each HomeTile.
        float gapFraction=.018866f;
        int slot=Math.round(width*(1f-2*.0506f+gapFraction)/VISIBLE_FAVORITES);
        if(phone) {
            dock.capacity=Math.min(6,Math.max(3,(metrics.widthPixels-dp(32))/dp(72)));
            slot=Math.min(dp(86),(metrics.widthPixels-dp(32))/dock.capacity);
        }
        HomeTile.Geometry geometry=phone?new HomeTile.Geometry(Math.min(dp(66),slot-dp(6)),dp(5))
                :new HomeTile.Geometry(slot,Math.round(width*gapFraction),dp(5));
        int cardWidth=geometry.width, cardHeight=geometry.height;
        int gap=slot-cardWidth;
        int buttonSize=Math.max(dp(48),Math.round(width*.0525f));
        float frameHeight=width*9f/16f;
        int bottom=Math.max(0,Math.round(frameHeight*.0294f)-content.getPaddingBottom());
        if(phone) { bottom=0;buttonSize=dp(52); }
        int shellHeight=Math.max(Math.round(frameHeight*(1f-.7182f))+dp(8)+geometry.verticalInset-content.getPaddingBottom(),
                dp(8)+cardHeight+buttonSize+bottom);
        if (phone) shellHeight=dp(12)+cardHeight+buttonSize;
        content.addView(dockShell,new LinearLayout.LayoutParams(-1,shellHeight));
        if (reflection!=null) reflectionRow.addView(reflection,new FrameLayout.LayoutParams(cardWidth,-1));
        for (int i = 0; i < count; i++) {
            String pkg = shelfPackages.get(i);
            String name = systemAppName(pkg);
            FrameLayout card = dockCard(pkg, name, geometry);
            ((HomeTile)card).reflection=reflection;
            LinearLayout.LayoutParams tile = new LinearLayout.LayoutParams(cardWidth, cardHeight);
            tile.setMargins(gap/2, 0, gap-gap/2, 0);
            dock.addView(card, tile);
        }
        FrameLayout.LayoutParams shelfParams=new FrameLayout.LayoutParams(
                slot*Math.min(dock.capacity,count),cardHeight,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        dockShell.addView(dock,shelfParams);
        FrameLayout.LayoutParams mirrorSpace=new FrameLayout.LayoutParams(-1,dp(30));
        mirrorSpace.topMargin=cardHeight;
        dockShell.addView(reflectionRow,mirrorSpace);
        appsAction=appsShortcut(phone?dp(24):Math.max(dp(14),Math.round(width*.0147f)));
        FrameLayout.LayoutParams shortcut=new FrameLayout.LayoutParams(buttonSize,buttonSize,
                Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        shortcut.bottomMargin=bottom;
        dockShell.addView(appsAction,shortcut);
        appsAction.setOnKeyListener((v,key,e)->{
            if(key==KeyEvent.KEYCODE_DPAD_LEFT && count>0 && e.getAction()==KeyEvent.ACTION_DOWN) {
                View last=dock.getChildAt(count-1);
                dock.reveal(last);
                last.requestFocusFromTouch();
            }
            return key==KeyEvent.KEYCODE_DPAD_RIGHT || key==KeyEvent.KEYCODE_DPAD_LEFT
                    || key==KeyEvent.KEYCODE_DPAD_DOWN;
        });
        if (count==0) return appsAction;
        View previous=dock.getChildAt(0);
        for(int i=0;i<count;i++){
            View tile=dock.getChildAt(i);
            tile.setOnKeyListener((v,key,event)->{
                if(key==KeyEvent.KEYCODE_DPAD_DOWN){
                    if(event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0){
                        lastShelfPackage=(String)v.getTag();
                        dockWakeKey=key;
                        showApps();
                    }
                    return true;
                }
                return (key==KeyEvent.KEYCODE_DPAD_LEFT || key==KeyEvent.KEYCODE_DPAD_RIGHT)
                        && dock.navigate(v,key,event);
            });
            if(tile.getTag().equals(lastShelfPackage)) previous=tile;
        }
        dock.reveal(previous);
        return previous;
    }

    private String systemAppName(String pkg) {
        try {
            PackageManager packages = getPackageManager();
            return packages.getApplicationLabel(packages.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException missing) {
            return favoriteName(pkg);
        }
    }

    private FrameLayout dockCard(String pkg, String name, HomeTile.Geometry geometry) {
        HomeTile card = new HomeTile(this);
        card.bind(pkg, name, geometry, iconLoader);
        if(!phone) {
            TvReadability.describe(card,true);
            if(android.os.Build.VERSION.SDK_INT>=28){
                card.setOutlineAmbientShadowColor(0xff70ecdf);
                card.setOutlineSpotShadowColor(0xff61d5cc);
            }
        }
        card.setId(View.generateViewId());
        card.setFocusable(true);
        card.setClickable(true);
        card.setTag(pkg);
        card.setElevation(dp(2));
        card.setOnClickListener(v -> {
            if (movingTile!=null) { if(v==movingTile) finishMove(true);return; }
            launchTile(v,pkg);
        });
        card.setOnLongClickListener(v->{
            if (movingTile==null) openTileMenu(v);
            return true;
        });
        card.setOnFocusChangeListener((v, focused) -> {
            // Android can briefly give the first tile focus while its parent
            // becomes visible. Only animate the actual returning button.
            if (restoringSettings && lastDockFocus!=null && lastDockFocus!=v) return;
            if (focused && foreground && frameSample!=null && ValueAnimator.areAnimatorsEnabled())
                frameSample.sample(TvMotion.FOCUS_MS,false);
            if (focused && foreground && photoSurface!=null && ValueAnimator.areAnimatorsEnabled())
                photoSurface.checkMove();
            if (focused && foreground && dockClock!=null && videoFrameReady && !pausedForMenu
                    && ValueAnimator.areAnimatorsEnabled()) dockClock.moving();
            if(!phone) callouts.tile(card,focused);
            animateDockFocus(v, focused);
            v.setElevation(focused ? dp(10) : dp(2));
            if (focused) card.refreshReflection();
            else if (card.reflection!=null) card.reflection.invalidate();
            if (focused) scheduleContext();
            else if (resumeShelf!=null) resumeShelf.clearPreview(true);
        });
        return card;
    }

    private void animateDockFocus(View view, boolean focused) {
        // Keep the focus animation on Android's render thread and land on whole
        // horizontal pixels without relaying out neighbouring cards.
        TvMotion.focus(view,focused ? TvMotion.dockScale(view) : 1f);
    }

    private static void markMoving(View tile, boolean moving) {
        if (moving) tile.setForegroundGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tile.setForeground(moving ? tile.getContext().getDrawable(R.drawable.catalog_move) : null);
    }

    private TextView editButton(String label) {
        TextView button = text(label, 14, SoftLight.TEXT, true);
        SoftLight.type(button,600);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(17), dp(9), dp(17), dp(9));
        button.setMinHeight(dp(42));
        button.setMaxLines(1);
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setAutoSizeTextTypeUniformWithConfiguration(11,14,1,android.util.TypedValue.COMPLEX_UNIT_DIP);
        if (verticalPhone) {
            button.setPadding(dp(4),dp(4),dp(4),dp(4));
            button.setMinHeight(dp(48));
            button.setMaxLines(2);
            button.setBackground(SoftLight.plate(this,0x681b334b,16));
        } else button.setMaxWidth(dp(Math.max(100, (getResources().getConfiguration().screenWidthDp-214)/3)));
        button.setFocusable(true);
        button.setClickable(true);
        button.setDefaultFocusHighlightEnabled(false);
        button.setTextColor(getColorStateList(R.color.soft_label));
        button.setBackgroundResource(R.drawable.selector_timer_item);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        button.setLayoutParams(lp);
        return button;
    }

    private View appsShortcut(int iconSize) {
        FrameLayout button=new FrameLayout(this);
        button.setId(View.generateViewId());
        button.setContentDescription(UiLanguage.text(R.string.ui_all_apps,"Все приложения"));
        button.setFocusable(true);
        button.setDefaultFocusHighlightEnabled(false);
        ImageView grid=new ImageView(this);
        grid.setImageResource(R.drawable.dock_apps);
        grid.setColorFilter(0xFFEBF3FF);
        grid.setAlpha(.94f);
        button.addView(grid,new FrameLayout.LayoutParams(iconSize,iconSize,Gravity.CENTER));
        button.setOnClickListener(v->showApps());
        if (phone) button.setBackground(SoftLight.plate(this,0x80152c42,18));
        button.setOnLongClickListener(v->{
            if(!openLiveShortcut()) return false;
            quickOrigin=v;
            return true;
        });
        button.setOnFocusChangeListener((v,focused)->{
            grid.setColorFilter(focused ? 0xFF77E6FF : 0xFFEBF3FF);
            float scale=focused ? 1.16f : 1f;
            grid.animate().scaleX(scale).scaleY(scale).alpha(focused ? 1f : .94f).setDuration(150).start();
        });
        return button;
    }

    private void showApps() {
        if (appsPanel != null) return;
        ExitContext.begin("catalog");
        dismissSettingsHint();
        handler.removeCallbacks(hideIdleDock);
        lastDockFocus = getCurrentFocus();
        homeContent.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        CatalogVisibility menu=preparedCatalog;
        preparedCatalog=null;
        if (menu!=null && (menu.panel.isAttachedToWindow() || menu.panel.getParent()!=null))
            menu=null;
        panels.clear(root);
        if (homeContent.isShown()) TvMotion.hideHome(homeContent,homeStatus,homeDock);
        if (menu==null) menu=createCatalog();
        else {
            TvMotion.reset(menu.panel);
            menu.panel.setScaleX(1);
            menu.panel.setScaleY(1);
            menu.scroll.scrollTo(0,0);
        }
        catalogVisibility=menu;
        appsPanel=menu.panel;
        root.addView(appsPanel,new FrameLayout.LayoutParams(-1,-1));
        syncMenuBackdrop();
        TvMotion.catalog(root,appsPanel,appsAction,menu.scroll);
        menu.restoreLinks.run();
        menu.settings.requestOpeningFocus();
        ExitContext.screen("catalog");
        ExitContext.finish("catalog","end");
    }

    private CatalogVisibility createCatalog() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        if (phone) panel.setPadding(dp(12),dp(12),dp(12),dp(12));
        else panel.setPadding(dp(32), dp(21), dp(32), dp(22));
        panel.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x99061120, 0x66061120, 0x59061120}));
        LinearLayout top = new LinearLayout(this);
        top.setPadding(dp(5), 0, dp(5), 0);
        top.setGravity(Gravity.CENTER_VERTICAL);
        if (!verticalPhone) panel.addView(top, new LinearLayout.LayoutParams(-1, -2));
        TextView heading = text(UiLanguage.text(R.string.ui_all_apps,"Все приложения"), 26, Color.WHITE, true);
        SoftLight.type(heading,700);
        heading.setMaxLines(1);
        heading.setAutoSizeTextTypeUniformWithConfiguration(14,26,1,android.util.TypedValue.COMPLEX_UNIT_DIP);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        heading.setPadding(0,0,dp(8),0);
        if (verticalPhone) {
            LinearLayout titleRow=new LinearLayout(this);
            titleRow.setGravity(Gravity.CENTER_VERTICAL);
            titleRow.setPadding(dp(6),0,0,dp(8));
            titleRow.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
            ImageView close=new ImageView(this);
            close.setImageResource(R.drawable.quick_close);
            close.setColorFilter(SoftLight.TEXT);
            close.setPadding(dp(12),dp(12),dp(12),dp(12));
            close.setContentDescription(getString(R.string.ui_close));
            close.setOnClickListener(v->onBackPressed());
            titleRow.addView(close,dp(48),dp(48));
            panel.addView(titleRow,-1,-2);
            panel.addView(top,-1,-2);
        } else top.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        TextView toggleButton = editButton(UiLanguage.text(R.string.ui_edit_home,"Изменить главную"));
        toggleButton.setId(View.generateViewId());
        if(verticalPhone) top.addView(toggleButton,new LinearLayout.LayoutParams(0,-2,1));
        else top.addView(toggleButton);
        TextView status = text("", 14, SoftLight.SOFT, false);
        SoftLight.type(status,500);
        status.setVisibility(View.GONE);
        status.setSingleLine(true);
        status.setEllipsize(TextUtils.TruncateAt.END);
        status.setPadding(dp(5), 0, dp(5), 0);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
        statusParams.topMargin = dp(8);
        panel.addView(status, statusParams);
        final boolean[] editMode = {false};
        final boolean[] moving = {false};
        final List<String> moveStart = new ArrayList<>();
        TextView stripHint = text(UiLanguage.text(R.string.ui_on_home,"На главной"), 16, Color.WHITE, true);
        SoftLight.type(stripHint,650);
        stripHint.setTextColor(SoftLight.MINT);
        stripHint.setVisibility(View.GONE);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(-1, -2);
        hintParams.topMargin = dp(8);
        hintParams.leftMargin = dp(5);
        panel.addView(stripHint, hintParams);
        HorizontalScrollView favoriteScroll = new HorizontalScrollView(this);
        favoriteScroll.setHorizontalScrollBarEnabled(false);
        favoriteScroll.setFocusable(false);
        favoriteScroll.setVisibility(View.GONE);
        LinearLayout.LayoutParams favoriteScrollParams = new LinearLayout.LayoutParams(-1, dp(72));
        favoriteScrollParams.topMargin = dp(4);
        panel.addView(favoriteScroll, favoriteScrollParams);
        LinearLayout favoriteStrip = new LinearLayout(this);
        favoriteStrip.setOrientation(LinearLayout.HORIZONTAL);
        favoriteStrip.setPadding(dp(5), 0, dp(5), 0);
        favoriteScroll.addView(favoriteStrip);
        CatalogScrollView scroll = new CatalogScrollView(this);
        GridLayout grid = scroll.grid;
        CatalogVisibility visibility = new CatalogVisibility(top, heading, toggleButton, status, scroll,
                () -> updateEditorFocusLinks(toggleButton, grid, favoriteStrip, editMode[0]));
        visibility.panel=panel;
        visibility.editing=editMode;
        if(phone) {
            visibility.search=new PhoneCatalogSearch(this);
            visibility.search.onFilter(()->{
                scroll.finishOpening();
                scroll.scrollTo(0,0);
                visibility.populate(false);
                visibility.restoreLinks.run();
            });
            LinearLayout.LayoutParams searchParams=new LinearLayout.LayoutParams(-1,-2);
            searchParams.setMargins(dp(5),0,dp(5),dp(6));
            panel.addView(visibility.search,panel.indexOfChild(top)+(verticalPhone?0:1),searchParams);
        }
        toggleButton.setOnClickListener(v -> {
            visibility.reusable=false;
            if(visibility.search!=null) {
                visibility.search.reset();
                visibility.search.setVisibility(editMode[0]?View.VISIBLE:View.GONE);
            }
            editMode[0] = !editMode[0];
            visibility.populate(false);
            visibility.manageButton.setVisibility(editMode[0] ? View.GONE : View.VISIBLE);
            moving[0] = false;
            moveStart.clear();
            toggleButton.setText(editMode[0] ? UiLanguage.text(R.string.ui_done,"Готово") : UiLanguage.text(R.string.ui_edit_home,"Изменить главную"));
            status.setVisibility(editMode[0] ? View.VISIBLE : View.GONE);
            stripHint.setVisibility(editMode[0] ? View.VISIBLE : View.GONE);
            favoriteScroll.setVisibility(editMode[0] ? View.VISIBLE : View.GONE);
            if (editMode[0]) renderFavoriteStrip(favoriteStrip, status,
                    toggleButton, grid, moving, moveStart, null);
            updateEditorFocusLinks(toggleButton, grid, favoriteStrip, editMode[0]);
            if (editMode[0] && !availableFavorites().isEmpty())
                favoriteStrip.getChildAt(0).requestFocus();
            else if (grid.getChildCount() > 0) grid.getChildAt(0).requestFocus();
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, 0, 1);
        sp.topMargin = dp(10);
        panel.addView(scroll, sp);
        visibility.fill = () -> {
            for (CatalogIndex.Entry item : catalogIndex.entries()) {
                String pkg = item.pkg;
                CatalogTile card = new CatalogTile(this, item);
                card.setTag(pkg);
                if(!phone) TvReadability.describe(card,favorites.contains(pkg));
                card.setOnLongClickListener(v->{
                    if(visibility.managing || editMode[0]) return false;
                    if(phone) visibility.search.dismissKeyboard();
                    openTileMenu(v);
                    return true;
                });
                card.setOnClickListener(v -> {
                    if (visibility.managing) {
                        visibility.change(card);
                    } else if (editMode[0]) {
                        toggleFavorite(pkg, status);
                        renderFavoriteStrip(favoriteStrip, status,
                                toggleButton, grid, moving, moveStart, null);
                        updateEditorFocusLinks(toggleButton, grid, favoriteStrip, true);
                    }
                    else {
                        if(visibility.search!=null) visibility.search.dismissKeyboard();
                        launchTile(v,pkg);
                    }
                });
                card.setOnFocusChangeListener((v, focused) -> {
                    card.focusChanged(focused);
                    if (focused && visibility.managing) visibility.describe(card);
                    if (focused && editMode[0]) updateFavoriteStatus(pkg, status);
                });
                visibility.register(card);
            }
            if (editMode[0]) {
                View selected=favoriteStrip.getFocusedChild();
                renderFavoriteStrip(favoriteStrip,status,toggleButton,grid,moving,moveStart,
                        selected==null?null:(String)selected.getTag());
                if (selected!=null && !favoriteStrip.hasFocus()) toggleButton.requestFocus();
            }
        };
        if (catalogIndex.entries()!=null) visibility.fill.run();
        else catalogIndex.ensureLoaded();
        visibility.populate(false);
        return visibility;
    }

    private final class CatalogVisibility {
        private PhoneCatalogSearch search;
        private LinearLayout panel;
        private boolean reusable=true;
        private final CatalogPreferences preferences = new CatalogPreferences(getPreferences(MODE_PRIVATE));
        private final List<CatalogTile> cards = new ArrayList<>();
        private final TextView heading, editor, status, manageButton, shown, hidden, done;
        private final CatalogTile settings;
        private final CatalogScrollView scroll;
        private final Runnable restoreLinks;
        private Runnable fill;
        private boolean managing, hiddenTab;
        private boolean[] editing;

        void focusNear(Object tag, int position) {
            GridLayout grid=scroll.grid;
            View target=tag==null?null:grid.findViewWithTag(tag);
            if (target!=null) target.requestFocus();
            else if (grid.getChildCount()>0)
                grid.getChildAt(Math.max(0,Math.min(position,grid.getChildCount()-1))).requestFocus();
            else (managing ? (hiddenTab ? hidden : shown) : manageButton).requestFocus();
        }

        void refreshNormal(String pkg,int position) {
            manageButton.requestFocus();
            populate(false);
            restoreLinks.run();
            focusNear(pkg,position);
        }
        private CatalogTile returnTile;

        CatalogVisibility(LinearLayout top, TextView heading, TextView editor, TextView status,
                          CatalogScrollView scroll, Runnable restoreLinks) {
            this.heading = heading;
            this.editor = editor;
            this.status = status;
            this.scroll = scroll;
            scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->scroll.bindVisible(iconLoader));
            if(phone) scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
                if (b-t!=ob-ot) scroll.bindVisible(iconLoader);
            });
            this.restoreLinks = restoreLinks;
            settings = CatalogTile.settings(MainActivity.this);
            settings.setOnClickListener(v -> {
                clearUndo();
                MainActivity.this.onBackPressed();
                openSettings(false);
                settingsFromCatalog=settingsPanel!=null;
                if (settingsFromCatalog) TvMotion.pop(settingsPanel.motionCard());
            });
            manageButton = button(top, UiLanguage.text(R.string.ui_app_visibility,"Видимость приложений"));
            shown = button(top, UiLanguage.text(R.string.ui_in_catalog,"В каталоге"));
            hidden = button(top, UiLanguage.text(R.string.ui_hidden,"Скрытые"));
            done = button(top, UiLanguage.text(R.string.ui_done,"Готово"));
            manageButton.setVisibility(View.VISIBLE);
            manageButton.setNextFocusRightId(editor.getId());
            editor.setNextFocusLeftId(manageButton.getId());
            manageButton.setOnClickListener(v -> {
                reusable=false;
                if(search!=null) {
                    search.reset();
                    search.setVisibility(View.GONE);
                }
                managing = true;
                returnTile = null;
                setHeading(UiLanguage.text(R.string.ui_app_visibility,"Видимость приложений"),false);
                editor.setVisibility(View.GONE);
                manageButton.setVisibility(View.GONE);
                shown.setVisibility(View.VISIBLE);
                hidden.setVisibility(View.VISIBLE);
                done.setVisibility(View.VISIBLE);
                status.setVisibility(View.VISIBLE);
                display(false, 0);
            });
            shown.setOnClickListener(v -> display(false, 0));
            hidden.setOnClickListener(v -> display(true, 0));
            done.setOnClickListener(v -> close());
        }

        private TextView button(LinearLayout top, String title) {
            TextView button = editButton(title);
            button.setId(View.generateViewId());
            button.setVisibility(View.GONE);
            LinearLayout.LayoutParams lp = verticalPhone?new LinearLayout.LayoutParams(0,-2,1)
                    :new LinearLayout.LayoutParams(-2,-2);
            lp.rightMargin = dp(verticalPhone?6:9);
            top.addView(button, top.indexOfChild(editor), lp);
            return button;
        }

        void register(CatalogTile card) {
            card.setPinned(favorites.contains(card.getTag()));
            cards.add(card);
        }

        void describe(CatalogTile card) {
            if (!hiddenTab) returnTile = card;
            status.setText(getString(R.string.ui_favorites_stay_unchanged,
                    getString(hiddenTab ? R.string.ui_ok_to_show : R.string.ui_ok_to_hide), card.getContentDescription()));
        }

        void change(CatalogTile card) {
            int position = scroll.grid.indexOfChild(card);
            if (position < 0) return;
            preferences.setHidden((String) card.getTag(), !hiddenTab);
            returnTile = hiddenTab ? card : null;
            display(hiddenTab, position);
        }

        private void populate(boolean showHidden) {
            scroll.grid.removeAllViews();
            // The local shortcut is not an installed package or an editable favorite.
            if (!managing && !editing[0] && (search==null || search.matches(settings))) scroll.addTile(settings);
            for (CatalogTile card : cards) {
                if ((search==null || search.matches(card)) &&
                        preferences.hidden((String)card.getTag(),card.getContentDescription()) == showHidden) {
                    scroll.addTile(card);
                }
            }
            if(search!=null) search.showCount(scroll.grid.getChildCount());
            scroll.bindVisible(iconLoader);
        }

        private void display(boolean showHidden, int position) {
            if(phone && hiddenTab!=showHidden) scroll.scrollTo(0,0);
            hiddenTab = showHidden;
            TextView active = hiddenTab ? hidden : shown;
            active.requestFocus();
            populate(hiddenTab);
            GridLayout grid = scroll.grid;
            int count = grid.getChildCount();
            int hiddenCount = hiddenTab ? count : cards.size() - count;
            shown.setText(getString(R.string.ui_catalog_count, getString(R.string.ui_in_catalog), cards.size()-hiddenCount));
            hidden.setText(getString(R.string.ui_catalog_count, getString(R.string.ui_hidden), hiddenCount));
            shown.setTextColor(SoftLight.colors(hiddenTab?SoftLight.SOFT:SoftLight.MINT,SoftLight.INK,SoftLight.FOCUS));
            hidden.setTextColor(SoftLight.colors(hiddenTab?SoftLight.MINT:SoftLight.SOFT,SoftLight.INK,SoftLight.FOCUS));
            int first = count == 0 ? View.NO_ID : grid.getChildAt(0).getId();
            shown.setNextFocusDownId(first);
            hidden.setNextFocusDownId(first);
            done.setNextFocusDownId(first);
            for (int i = 0; i < Math.min(count, grid.getColumnCount()); i++)
                grid.getChildAt(i).setNextFocusUpId(active.getId());
            if (count == 0) {
                status.setText(hiddenTab ? UiLanguage.text(R.string.ui_no_hidden_apps,"Скрытых приложений нет") : UiLanguage.text(R.string.ui_open_hidden_to_restore_apps,"Откройте «Скрытые», чтобы вернуть приложения"));
                return;
            }
            grid.getChildAt(Math.min(position, count - 1)).requestFocus();
        }

        private void setHeading(String value,boolean undo) {
            heading.setText(value);
            SoftLight.type(heading,undo?600:700);
            heading.setAutoSizeTextTypeUniformWithConfiguration(14,undo?19:26,1,android.util.TypedValue.COMPLEX_UNIT_DIP);
            if (undo) ServiceUi.icon(heading,R.drawable.air_previous,SoftLight.MINT,21);
            else heading.setCompoundDrawablesRelative(null,null,null,null);
        }

        void close() {
            managing = false;
            if(search!=null) search.setVisibility(View.VISIBLE);
            if (visibilityFromSettings) {
                visibilityFromSettings=false;
                MainActivity.this.onBackPressed();
                openSettings(true);
                return;
            }
            setHeading(UiLanguage.text(R.string.ui_all_apps,"Все приложения"),false);
            editor.setVisibility(View.VISIBLE);
            manageButton.setVisibility(View.VISIBLE);
            manageButton.requestFocus();
            shown.setVisibility(View.GONE);
            hidden.setVisibility(View.GONE);
            done.setVisibility(View.GONE);
            status.setVisibility(View.GONE);
            status.setText("");
            populate(false);
            restoreLinks.run();
            if (returnTile != null && returnTile.getParent() == scroll.grid) returnTile.requestFocus();
            else if (scroll.grid.getChildCount() > 0) scroll.grid.getChildAt(0).requestFocus();
        }
    }

    private void updateEditorFocusLinks(TextView toggleButton, GridLayout grid,
                                        LinearLayout favoriteStrip, boolean editing) {
        // The favorite cards exist only after the editor has rendered the strip.
        // Hidden editor children must not participate in normal list navigation.
        int favoriteCount = editing && favoriteStrip.getChildAt(0) instanceof CatalogTile
                ? favoriteStrip.getChildCount() : 0;
        View firstFavorite = favoriteCount > 0 ? favoriteStrip.getChildAt(0) : null;
        View firstGrid = grid.getChildCount() > 0 ? grid.getChildAt(0) : null;
        if (!editing && catalogVisibility!=null) {
            int down=firstGrid==null ? View.NO_ID : firstGrid.getId();
            catalogVisibility.manageButton.setNextFocusDownId(down);
        }
        if (firstFavorite != null) toggleButton.setNextFocusDownId(firstFavorite.getId());
        else if (firstGrid != null) toggleButton.setNextFocusDownId(firstGrid.getId());
        else toggleButton.setNextFocusDownId(toggleButton.getId());
        int upId = firstFavorite != null ? firstFavorite.getId() : toggleButton.getId();
        int columns = grid.getColumnCount();
        for (int i = 0; i < Math.min(columns, grid.getChildCount()); i++)
            grid.getChildAt(i).setNextFocusUpId(upId);
        for (int i = 0; i < favoriteCount; i++) {
            View card = favoriteStrip.getChildAt(i);
            card.setNextFocusUpId(toggleButton.getId());
            if (firstGrid != null)
                card.setNextFocusDownId(grid.getChildAt(Math.min(i,
                        Math.min(columns - 1, grid.getChildCount() - 1))).getId());
            card.setNextFocusLeftId(i > 0 ? favoriteStrip.getChildAt(i - 1).getId() : View.NO_ID);
            card.setNextFocusRightId(i + 1 < favoriteCount ? favoriteStrip.getChildAt(i + 1).getId() : View.NO_ID);
        }
    }

    private void renderFavoriteStrip(LinearLayout strip, TextView status,
                                     TextView toggleButton, GridLayout grid,
                                     boolean[] moving, List<String> moveStart,
                                     String focusPackage) {
        strip.removeAllViews();
        List<String> visible=availableFavorites();
        if (visible.isEmpty()) {
            TextView empty=text(UiLanguage.text(R.string.ui_add_apps_from_the_list,"Добавьте приложения из списка ниже"),15,SoftLight.SOFT,false);
            SoftLight.type(empty,500);
            strip.addView(empty);
            return;
        }
        for (String pkg : visible) {
            String title=favoriteName(pkg);
            CatalogTile card = new CatalogTile(this, pkg, title, catalogIndex.keyFor(pkg), iconLoader);
            card.setTag(pkg);
            card.setOnClickListener(v -> { if(phone) beginMove(v,pkg); });
            Runnable describe=()->status.setText(getString(moving[0]
                    ? R.string.ui_move_ok_pin_back_cancel : R.string.ui_ok_move_add_apps, title));
            card.setOnFocusChangeListener((v, focused) -> {
                card.refreshFocus();
                if (focused) describe.run();
            });
            card.setOnKeyListener((v, code, event) -> {
                boolean confirm = code == KeyEvent.KEYCODE_DPAD_CENTER
                        || code == KeyEvent.KEYCODE_ENTER
                        || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
                boolean moveKey = code == KeyEvent.KEYCODE_DPAD_LEFT
                        || code == KeyEvent.KEYCODE_DPAD_RIGHT;
                boolean cancel = code == KeyEvent.KEYCODE_BACK;
                if (!confirm && !(moving[0] && (moveKey || cancel
                        || code == KeyEvent.KEYCODE_DPAD_UP
                        || code == KeyEvent.KEYCODE_DPAD_DOWN))) return false;
                if (event.getAction() != KeyEvent.ACTION_DOWN || event.getRepeatCount() > 0)
                    return true;
                if (confirm) {
                    if (moving[0]) {
                        moving[0] = false;
                        moveStart.clear();
                    } else {
                        moveStart.clear();
                        moveStart.addAll(favorites);
                        moving[0] = true;
                    }
                    markMoving(card, moving[0]);
                    describe.run();
                } else if (cancel) {
                    favorites.clear();
                    favorites.addAll(moveStart);
                    saveFavorites();
                    moveStart.clear();
                    moving[0] = false;
                    renderFavoriteStrip(strip, status, toggleButton, grid, moving, moveStart, pkg);
                    updateEditorFocusLinks(toggleButton, grid, strip, true);
                } else if (moveKey) {
                    int from = visible.indexOf(pkg);
                    int to = from + (code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                    if (from >= 0 && to >= 0 && to < visible.size()) {
                        Collections.swap(favorites, favorites.indexOf(pkg), favorites.indexOf(visible.get(to)));
                        saveFavorites();
                        // Keep decoded tiles and their listeners. The stored list can include unavailable apps.
                        Collections.swap(visible,from,to);
                        strip.removeViewAt(from);
                        strip.addView(card,to);
                        updateEditorFocusLinks(toggleButton,grid,strip,true);
                        card.requestFocus();
                    }
                }
                return true;
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(phone?58:112), dp(62));
            params.rightMargin = dp(10);
            strip.addView(card, params);
        }
        if (focusPackage != null) {
            for (int i = 0; i < strip.getChildCount(); i++) {
                View card = strip.getChildAt(i);
                if (focusPackage.equals(card.getTag())) {
                    card.requestFocus();
                    break;
                }
            }
        }
    }

    private void cancelPendingLaunch() {
        if (pendingLaunch!=null) {
            if (!launchedTile && frameSample!=null) frameSample.cancelJump();
            motion.cancel();
            pendingLaunch.run();
        }
        pendingLaunch=null;
    }

    private void launchTile(View tile,String pkg) {
        if (pendingLaunch!=null) return;
        boolean disabled=jumpMode==TvMotion.SYSTEM && !ValueAnimator.areAnimatorsEnabled();
        motion.begin(tile instanceof HomeTile,disabled?"disabled":MotionDiagnostics.modeName(jumpMode));
        if (disabled || jumpMode==TvMotion.OFF) {
            dispatchTile(pkg,null);
            return;
        }
        if (frameSample!=null && tile instanceof HomeTile) frameSample.sample(TvMotion.JUMP_MS,true);
        AppIconLoader.LaunchTarget target=iconLoader.prepareLaunch(pkg);
        boolean fromFocus=tile.isFocused();
        Runnable landed=()->{
            if (!foreground || !tile.isShown() || (fromFocus && !tile.isFocused()) || timerOverlayPending || timerPanelOpen) {
                cancelPendingLaunch();
                return;
            }
            launchedTile=dispatchTile(pkg,target.ready());
            if (!launchedTile) cancelPendingLaunch();
        };
        Runnable finished=()->pendingLaunch=null;
        if (jumpMode==TvMotion.ALWAYS) {
            TvMotion.LocalJump jump=new TvMotion.LocalJump(tile,landed,finished);
            pendingLaunch=jump::cancel;
            jump.start();
        } else {
            ValueAnimator jump=TvMotion.jump(tile,landed,finished);
            pendingLaunch=jump::cancel;
            jump.start();
        }
    }

    private boolean dispatchTile(String pkg,Intent prepared) {
        motion.launching();
        boolean ok=launch(pkg,prepared);
        motion.launched(ok);
        return ok;
    }

    private boolean launch(String pkg) {
        ExitContext.begin("launch");
        boolean ok=launch(pkg,null);
        ExitContext.sent("launch",ok);
        return ok;
    }

    private boolean launch(String pkg,Intent prepared) {
        Intent intent = prepared!=null ? prepared : iconLoader.targetIntent(getPackageManager(), pkg);
        if (intent != null) {
            try {
                if (ValueAnimator.areAnimatorsEnabled()) {
                    startActivity(intent,android.app.ActivityOptions.makeCustomAnimation(this,
                            R.anim.app_arrive,R.anim.home_recede).toBundle());
                } else startActivity(intent);
                return true;
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                DiagnosticLog.add(this, "Application launch unavailable");
            }
        }
        Toast.makeText(this, UiLanguage.text(R.string.ui_app_unavailable_check_that_it,"Приложение недоступно. Проверьте, установлено ли оно и включено ли."),
                Toast.LENGTH_LONG).show();
        refreshApplications();
        return false;
    }

    private void showWallpaper(int index) {
        photos.cancel();
        if (photoSurface!=null) photoSurface.hide();
        wallpaperGeneration++;
        // Keep the previous photo's tint until the replacement is actually bound.
        boolean builtinPhoto=index>=0 && index<PHOTO_URLS.length && !(autoWeatherWallpaper && weatherCode>=0);
        if (!builtinPhoto || wallpaper.getDrawable()==null) shadedPoster=false;
        stopVideoWallpaper();
        stopWallpaperMotion();
        weatherSceneActive = false;
        weatherVideo = null;
        homeVideo = null;
        weatherSceneResource = 0;
        if (weatherParticles != null) weatherParticles.setMode(WeatherParticlesView.NONE);
        wallpaper.setTranslationY(0f);
        if (campfireMotion != null) campfireMotion.setActive(false);
        if (oceanMotion != null) oceanMotion.setActive(false);
        if (autoWeatherWallpaper && weatherCode >= 0) {
            weatherSceneActive = true;
            weatherSceneResource = weatherScene(weatherCode, weatherIsDay);
            wallpaper.setImageResource(weatherSceneResource);
            int hour=Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            weatherPeriod=SceneStore.period(hour);
            weatherVideo=new SceneStore(this).landscape(hour,weatherCode);
            if (weatherVideo!=null) {
                if (SceneStore.DEFAULT.equals(weatherVideo.id)) showVideoPoster(weatherVideo);
                startVideoWallpaper();
            } else showBuiltInWeather();
            return;
        }
        WallpaperLibrary.Entry custom = wallpaperLibrary.get(index);
        if (custom != null && !custom.video) {
            loadPhoto(custom.file,null,R.drawable.nature_1,null);
            return;
        }
        if (isVideoWallpaper(index)) {
            if (index == RIVENDELL_WALLPAPER) {
                homeVideo = new SceneStore(this).forRole(SceneStore.HOME);
                showVideoPoster(homeVideo);
            } else wallpaper.setImageResource(R.drawable.nature_1);
            startVideoWallpaper();
            return;
        }
        if (index == OCEAN_WALLPAPER) {
            wallpaper.setImageResource(R.drawable.ocean_sunset);
            if (oceanMotion != null) oceanMotion.setActive(true);
            return;
        }
        if (index == CAMP_WALLPAPER) {
            wallpaper.setImageResource(FALLBACKS[index]);
            if (campfireMotion != null) campfireMotion.setActive(true);
            startWallpaperMotion();
            return;
        }
        File file = new File(getCacheDir(), "nature-" + index + ".jpg");
        loadPhoto(file,PHOTO_URLS[index],FALLBACKS[index],shadeStrip);
    }

    private void loadPhoto(File file,String url,int fallback,Bitmap strip) {
        boolean placeholder=wallpaper.getDrawable()==null;
        photos.load(wallpaper,handler,file,url,fallback,strip,shaded->{
            shadedPoster=shaded;
            setPosterVisible(true);
            if (photoSurface!=null) photoSurface.showPhoto();
        });
        if (placeholder && photoSurface!=null) photoSurface.showPhoto();
    }

    private void selectWallpaper(int index) {
        if (autoWeatherWallpaper) {
            autoWeatherWallpaper = false;
            getPreferences(MODE_PRIVATE).edit().putBoolean("auto_weather_wallpaper", false).apply();
        }
        wallpaperIndex = wallpaperLibrary.validIndex(index);
        wallpaperChangedAt = System.currentTimeMillis();
        saveWallpaperSelection();
        showWallpaper(index);
    }

    private void saveWallpaperSelection() {
        getPreferences(MODE_PRIVATE).edit()
                .putInt("wallpaper_index", wallpaperIndex)
                .putLong("wallpaper_changed_at", wallpaperChangedAt)
                .apply();
    }

    private void showBuiltInWeather() {
        weatherVideo=null;
        if (weatherParticles!=null) weatherParticles.setMode(weatherParticleMode(weatherCode));
        if (homeVisible) startWeatherSceneMotion();
    }

    private boolean usesVideo() {
        return weatherSceneActive ? weatherVideo!=null : isVideoWallpaper(wallpaperIndex);
    }

    static Drawable homeShade() {
        return SoftLight.gradient(true,new int[]{0xc4061120,0x00061120,0x0003111b,0xc9030f1b,0xef040c18},
                new float[]{0,.29f,.52f,.85f,1});
    }

    private void setPosterVisible(boolean visible) {
        boolean onSurface=photoSurface!=null && photoSurface.posted();
        wallpaper.setVisibility(visible && !onSurface ? View.VISIBLE : View.INVISIBLE);
        if (scrim!=null) scrim.setVisibility(visible && shadedPoster ? View.INVISIBLE : View.VISIBLE);
    }

    private void showVideoPoster(SceneCatalog.Scene scene) {
        if (scene != null && SceneStore.DEFAULT.equals(scene.id)) {
            wallpaper.setImageResource(R.drawable.rivendell_poster);
            return;
        }
        wallpaper.setImageDrawable(new android.graphics.drawable.ColorDrawable(Color.rgb(12, 20, 28)));
        if (scene == null) return;
        SceneTransfer cache = new SceneTransfer(this);
        int generation=wallpaperGeneration;
        android.util.DisplayMetrics metrics=getResources().getDisplayMetrics();
        boolean bake=WallpaperCadence.applies(Build.MODEL,Build.VERSION.SDK_INT)
                && metrics.widthPixels*9==metrics.heightPixels*16;
        new Thread(() -> {
            try {
                Bitmap poster = cache.preview(scene, false, 640);
                if (poster==null) return;
                // Fold the fixed gradient into the local 16:9 poster once. Live
                // frames still use the separate shade, as does adjustable dimming.
                boolean shade=bake && poster.getWidth()*9==poster.getHeight()*16;
                Bitmap ready=shade ? poster.copy(Bitmap.Config.ARGB_8888,true) : poster;
                if (ready==null) return;
                if (shade) {
                    WallpaperPhotos.contrast(ready);
                    Drawable fade=homeShade();
                    fade.setBounds(0,0,ready.getWidth(),ready.getHeight());
                    fade.draw(new Canvas(ready));
                }
                handler.post(() -> {
                    if (isDestroyed() || generation!=wallpaperGeneration || scene!=homeVideo) return;
                    wallpaper.setImageBitmap(ready);
                    shadedPoster=shade;
                    setPosterVisible(wallpaper.getVisibility()==View.VISIBLE);
                });
            } catch (java.io.IOException ignored) { /* Cache can be evicted independently of the video. */ }
        }, "wallpaper-poster").start();
    }

    private boolean iptvNeedsVideoOutput() {
        return WallpaperCadence.applies(Build.MODEL,Build.VERSION.SDK_INT) && usesVideo();
    }

    static void prepareIptvPreview() {
        MainActivity home=currentHome.get();
        // The translucent settings window only pauses Home. On MiTV the paused
        // decoder loses its surface to IPTV. onResume starts it again over the poster.
        if (home!=null && home.homeVisible && !home.foreground && home.iptvNeedsVideoOutput()) {
            home.stopVideoWallpaper();
        }
    }

    private void startVideoWallpaper() {
        startVideoWallpaper(false);
    }

    private boolean hasWallpaperPlayer() {
        return videoPlayer!=null || silentWallpaper!=null;
    }

    private boolean silentReturn(SceneCatalog.Scene scene) {
        return returningFromIptv && !useSystemWallpaperPlayer && !weatherSceneActive
                && WallpaperCadence.isXiaomi(Build.MODEL,Build.VERSION.SDK_INT)
                && scene!=null && SceneStore.DEFAULT.equals(scene.id);
    }

    private void fallbackWallpaper() {
        if (silentWallpaper==null) return;
        useSystemWallpaperPlayer=true;
        setPosterVisible(true);
        releaseVideoPlayer();
        returningFromIptv=true;
        DiagnosticLog.add(this,"Wallpaper video-only fallback");
        startVideoWallpaper();
    }

    private void startVideoWallpaper(boolean verifyCadence) {
        if (iptv!=null && iptvNeedsVideoOutput()) return;
        if (videoStartPending || !homeVisible || !usesVideo() || videoWallpaper == null || hasWallpaperPlayer()) return;
        SceneCatalog.Scene scene = weatherSceneActive ? weatherVideo : homeVideo;
        if (wallpaperIndex == RIVENDELL_WALLPAPER && scene == null) {
            videoWallpaper.setVisibility(View.GONE);
            return;
        }
        videoWallpaper.setVisibility(View.VISIBLE);
        android.view.Surface surface = videoWallpaper.getHolder().getSurface();
        if (surface == null || !surface.isValid() || hasWallpaperPlayer()) return;
        if (silentReturn(scene)) {
            silentWallpaper=new RivendellWallpaper(this::silentWallpaperStarted,this::fallbackWallpaper);
            try {
                silentWallpaper.start(this,scene.file(this),surface);
            } catch (RuntimeException unavailable) {
                fallbackWallpaper();
            }
            return;
        }
        MediaPlayer player = new MediaPlayer();
        try {
            WallpaperLibrary.Entry custom = wallpaperLibrary.get(wallpaperIndex);
            if (scene!=null) {
                player.setDataSource(scene.file(this).getPath());
            } else if (custom != null && custom.video) {
                player.setDataSource(custom.file.getAbsolutePath());
            } else throw new java.io.FileNotFoundException(UiLanguage.text(R.string.ui_video_wallpaper_missing,"Видеообои не найдены"));
            player.setDisplay(videoWallpaper.getHolder());
            player.setOnInfoListener((source, what, extra) -> {
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && source == videoPlayer) {
                    wallpaperRenderingStarted(source);
                    if (checkVideoOutput && homeVisible) {
                        checkVideoOutput = false;
                        boolean xiaomi = WallpaperCadence.isXiaomi(Build.MODEL, Build.VERSION.SDK_INT);
                        videoCadence = new WallpaperCadence(xiaomi, () -> {
                            if (!homeVisible || videoPlayer != source || !usesVideo()) return;
                            if (xiaomi) {
                                float rate = getWindowManager().getDefaultDisplay().getRefreshRate();
                                if (rate < 59 || rate > 61 || !foreground || holdBackdrop()) return;
                                android.view.WindowManager.LayoutParams params = getWindow().getAttributes();
                                params.preferredRefreshRate = rate;
                                getWindow().setAttributes(params);
                                // Keep the last frame on the same Surface during the handoff.
                                releaseVideoPlayer();
                                startVideoWallpaper(true);
                            } else {
                                stopVideoWallpaper();
                                startVideoWallpaper();
                            }
                        });
                        videoCadence.start(checkAfterLaunch);
                        checkAfterLaunch = false;
                    } else if (verifyCadence && homeVisible && videoCadence == null) {
                        videoCadence = new WallpaperCadence(true, null);
                        videoCadence.start(false);
                    }
                }
                return false;
            });
            player.setVolume(0f, 0f);
            player.setLooping(true);
            player.setOnPreparedListener(ready -> {
                if (homeVisible && usesVideo() && videoPlayer == ready) ready.start();
            });
            player.setOnErrorListener((failed, what, extra) -> {
                DiagnosticLog.add(this, "Wallpaper playback error=" + what + "/" + extra);
                handler.post(() -> {
                    if (videoPlayer == failed) {
                        stopVideoWallpaper();
                        if (weatherSceneActive) showBuiltInWeather();
                        else if (foreground) Toast.makeText(this,
                                UiLanguage.text(R.string.ui_cannot_play_wallpaper_on_this,"Не удалось воспроизвести видеообои на этом ТВ"),
                                Toast.LENGTH_LONG).show();
                    }
                });
                return true;
            });
            videoPlayer = player;
            player.prepareAsync();
        } catch (Exception error) {
            DiagnosticLog.add(this, "Wallpaper playback failed: " + error.getClass().getSimpleName());
            if (videoPlayer == player) videoPlayer = null;
            player.release();
            videoWallpaper.setVisibility(View.GONE);
            if (verifyCadence) setPosterVisible(true);
            if (weatherSceneActive) showBuiltInWeather();
        }
    }

    private boolean isVideoWallpaper(int index) {
        WallpaperLibrary.Entry custom = wallpaperLibrary == null ? null : wallpaperLibrary.get(index);
        return index == RIVENDELL_WALLPAPER
                || custom != null && custom.video;
    }

    private boolean backdropExiting;
    private final Runnable finishBackdropExit = () -> {
        backdropExiting=false;
        syncMenuBackdrop();
    };

    // Restarting the decoder competes with the last composites, especially on Android 9.
    // Always recheck the current panel: Back followed by OK can reopen it immediately.
    private void releaseBackdropAfter(int duration) {
        handler.removeCallbacks(finishBackdropExit);
        backdropExiting=foreground && ValueAnimator.areAnimatorsEnabled();
        if (backdropExiting) handler.postDelayed(finishBackdropExit,duration+48L);
        else syncMenuBackdrop();
    }

    private boolean holdBackdrop() {
        return (controls != null || iptv != null || returnToIptvControl || settingsPanel != null || appsPanel != null || backdropExiting)
                && !wallpaperLibraryVisible && !sceneLibraryVisible;
    }

    // Keep the last decoded frame on its Surface. Never seek, recreate the decoder
    // or freeze a newly selected wallpaper before it has presented its first frame.
    private void syncMenuBackdrop() {
        if (!homeVisible) return;
        boolean hold = holdBackdrop();
        if (wallpaperMotion != null) {
            if (hold && !wallpaperMotion.isPaused()) wallpaperMotion.pause();
            else if (!hold && wallpaperMotion.isPaused() && !launchedTile) wallpaperMotion.resume();
        }
        if (weatherParticles != null) {
            if (hold) weatherParticles.holdFrame();
            else if (!launchedTile) weatherParticles.setActive(true);
        }
        if (!hold) {
            if (campfireMotion != null && campfireMotion.isShown()) campfireMotion.invalidate();
            if (oceanMotion != null && oceanMotion.isShown()) oceanMotion.invalidate();
        }
        if (!videoFrameReady || !hasWallpaperPlayer() || pausedForMenu == hold) return;
        try {
            if (silentWallpaper!=null) silentWallpaper.hold(hold);
            else if (hold) videoPlayer.pause();
            else videoPlayer.start();
            pausedForMenu = hold;
            android.util.Log.d("KassatkaMotion", hold ? "Wallpaper held" : "Wallpaper resumed");
        } catch (IllegalStateException unavailable) {
            // A player error may have already queued the normal fallback.
            android.util.Log.w("KassatkaMotion", "Wallpaper playback state unavailable");
        }
    }

    private void releaseVideoPlayer() {
        cancelVideoHandoff();
        returningFromIptv=false;
        if (videoCadence != null) {
            videoCadence.cancel();
            videoCadence = null;
        }
        pausedForMenu = videoFrameReady = false;
        if (silentWallpaper!=null) {
            RivendellWallpaper oldWallpaper=silentWallpaper;
            silentWallpaper=null;
            oldWallpaper.release();
        }
        if (videoPlayer == null) return;
        MediaPlayer old = videoPlayer;
        videoPlayer = null;
        old.release();
    }

    private boolean returningFromIptv;
    private Runnable videoHandoff;

    private void silentWallpaperStarted() {
        RivendellWallpaper source=silentWallpaper;
        if (source==null || videoHandoff!=null || videoFrameReady) return;
        afterWallpaperDraw(()->{
            if (source==silentWallpaper && iptv==null && homeVisible && videoWallpaper.isShown())
                revealWallpaperVideo();
        });
    }

    private void wallpaperRenderingStarted(MediaPlayer source) {
        if (source!=videoPlayer || videoFrameReady || videoHandoff!=null) return;
        if (!returningFromIptv) {
            revealWallpaperVideo();
            return;
        }
        // The decoder can signal rendering before the compositor latches the new
        // SurfaceView buffer. Leave the existing poster over it for a traversal.
        afterWallpaperDraw(()->{
            if (source==videoPlayer && iptv==null && homeVisible && videoWallpaper.isShown())
                revealWallpaperVideo();
        });
    }

    private void revealWallpaperVideo() {
        returningFromIptv=false;
        setPosterVisible(false);
        videoFrameReady=true;
        syncMenuBackdrop();
    }

    private void coverWallpaperForIptv() {
        if (!videoFrameReady || !videoWallpaper.isShown()) {
            stopVideoWallpaper();
            return;
        }
        // A SurfaceView can disappear before the window redraws. Keep its paused
        // frame behind the poster for one traversal before releasing the decoder.
        setPosterVisible(true);
        afterWallpaperDraw(()->{
            if (iptv!=null && iptvNeedsVideoOutput()) stopVideoWallpaper();
        });
    }

    private void afterWallpaperDraw(Runnable action) {
        videoHandoff=new Runnable() {
            private boolean covered;
            @Override public void run() {
                if (videoHandoff!=this) return;
                if (!covered) {
                    covered=true;
                    root.postOnAnimation(this);
                    return;
                }
                videoHandoff=null;
                action.run();
            }
        };
        root.postOnAnimation(videoHandoff);
    }

    private void cancelVideoHandoff() {
        if (videoHandoff!=null) root.removeCallbacks(videoHandoff);
        videoHandoff=null;
    }

    private void stopVideoWallpaper() {
        if (videoStartPending) {
            root.removeCallbacks(resumeVideo);
            videoStartPending = false;
        }
        releaseVideoPlayer();
        if (wallpaper != null) setPosterVisible(true);
        // Release the surface without measuring the entire home layout again
        // on the way back from the player. The poster covers this fixed slot.
        if (videoWallpaper != null && videoWallpaper.getVisibility() == View.VISIBLE)
            videoWallpaper.setVisibility(View.INVISIBLE);
    }

    private void startWallpaperMotion() {
        if (wallpaperMotion != null || wallpaperIndex != CAMP_WALLPAPER) return;
        wallpaperLayer.setScaleX(1.05f);
        wallpaperLayer.setScaleY(1.05f);
        wallpaperMotion = ObjectAnimator.ofFloat(wallpaperLayer, View.TRANSLATION_X, -dp(12), dp(12));
        wallpaperMotion.setDuration(60000L);
        wallpaperMotion.setRepeatCount(ValueAnimator.INFINITE);
        wallpaperMotion.setRepeatMode(ValueAnimator.REVERSE);
        wallpaperMotion.setInterpolator(new AccelerateDecelerateInterpolator());
        wallpaperMotion.start();
    }

    private void startWeatherSceneMotion() {
        if (wallpaperMotion != null || !weatherSceneActive) return;
        wallpaperLayer.setScaleX(1.035f);
        wallpaperLayer.setScaleY(1.035f);
        wallpaperMotion = ObjectAnimator.ofFloat(wallpaperLayer, View.TRANSLATION_X,
                -dp(6), dp(6));
        wallpaperMotion.setDuration(45000L);
        wallpaperMotion.setRepeatCount(ValueAnimator.INFINITE);
        wallpaperMotion.setRepeatMode(ValueAnimator.REVERSE);
        wallpaperMotion.setInterpolator(new AccelerateDecelerateInterpolator());
        wallpaperMotion.start();
    }

    private static int weatherParticleMode(int code) {
        if (code >= 71 && code <= 77 || code == 85 || code == 86)
            return WeatherParticlesView.SNOW;
        if (code >= 51 && code <= 67 || code >= 80 && code <= 82 || code >= 95)
            return WeatherParticlesView.RAIN;
        return WeatherParticlesView.NONE;
    }

    private int weatherScene(int code, boolean isDay) {
        int effect = weatherParticleMode(code);
        if (effect == WeatherParticlesView.SNOW) return R.drawable.weather_snow;
        if (effect == WeatherParticlesView.RAIN)
            return isDay ? R.drawable.weather_rain_day : R.drawable.weather_rain_night;
        if (code >= 1 && code <= 3 || code == 45 || code == 48)
            return isDay ? R.drawable.weather_cloud_day : R.drawable.weather_cloud_night;
        return isDay ? R.drawable.nature_3 : R.drawable.weather_clear_night;
    }

    private void stopWallpaperMotion() {
        if (wallpaperMotion != null) {
            wallpaperMotion.cancel();
            wallpaperMotion = null;
        }
        if (wallpaperLayer != null) {
            wallpaperLayer.setScaleX(1f);
            wallpaperLayer.setScaleY(1f);
            wallpaperLayer.setTranslationX(0f);
        }
    }

    private void updateNetworkStatus() {
        if (networkStatus == null) return;
        ConnectivityManager manager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkInfo active = manager == null ? null : manager.getActiveNetworkInfo();
        boolean connected = active != null && active.isConnected();
        if (connected && !networkWasConnected && weatherFailures > 0) nextWeatherAttemptAt = 0;
        networkWasConnected = connected;
        boolean wifi = connected && active.getType() == ConnectivityManager.TYPE_WIFI;
        int dotColor = connected ? 0xFF4ADE9C : 0xFFFF6868;
        GradientDrawable dot=(GradientDrawable)networkDot.getBackground();
        if (dot.getColor()==null || dot.getColor().getDefaultColor()!=dotColor) dot.setColor(dotColor);
        String label=!connected ? UiLanguage.text(R.string.ui_offline_124,"Нет сети") : wifi ? "Wi-Fi"
                : active.getType() == ConnectivityManager.TYPE_ETHERNET ? "LAN" : UiLanguage.text(R.string.ui_network,"Сеть");
        if (!TextUtils.equals(networkLabel.getText(),label)) networkLabel.setText(label);
        int color=connected ? 0xFFF4F8FB : 0xFFFFD3D3;
        if (networkLabel.getCurrentTextColor()!=color) networkLabel.setTextColor(color);
        networkBars.setVisibility(wifi ? View.VISIBLE : View.GONE);
        if (wifi) {
            int level = 0;
            WifiManager wifiManager = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            WifiInfo connection = wifiManager == null ? null : wifiManager.getConnectionInfo();
            if (connection != null && connection.getRssi() > -127) {
                level = Math.max(1, WifiManager.calculateSignalLevel(connection.getRssi(), 5));
            }
            for (int i = 0; i < signalBars.length; i++) {
                signalBars[i].setAlpha(i < level ? 1f : 0.22f);
            }
            networkStatus.setContentDescription("Wi-Fi, " + level + (" " + UiLanguage.text(R.string.ui_of_4_bars,"из 4 делений")));
        } else {
            networkStatus.setContentDescription(connected ? UiLanguage.text(R.string.ui_connected_127,"Сеть подключена") : UiLanguage.text(R.string.ui_offline_124,"Нет сети"));
        }
    }

    private void restoreCachedWeather() {
        SharedPreferences preferences = getPreferences(MODE_PRIVATE);
        weatherCity = preferences.getString("weather_city", DEFAULT_WEATHER_CITY).trim();
        weatherCoords = preferences.getString(WeatherPlaces.COORDS,"");
        weatherVisible = preferences.getBoolean("weather_visible", true);
        if (weatherCity.isEmpty()) {
            weatherCode = -1;
            weatherStatus.setVisibility(View.GONE);
            return;
        }
        long updatedAt = preferences.getLong("weather_updated_at", 0);
        long age=System.currentTimeMillis()-updatedAt;
        if (updatedAt > 0 && age>=0 && age < 3L * 60L * 60L * 1000L) {
            weatherCode = preferences.getInt("weather_code", -1);
            weatherIsDay = preferences.getBoolean("weather_is_day", true);
            if (weatherVisible) showWeather(preferences.getInt("weather_temperature", 0));
            else weatherStatus.setVisibility(View.GONE);
            if (weatherCode >= 0) lastWeatherAttemptAt = updatedAt;
        } else {
            weatherCode = -1;
            weatherStatus.setVisibility(View.GONE);
        }
    }

    static int weatherIcon(int code,boolean day) {
        if (code<0) return 0;
        int mode=weatherParticleMode(code);
        if (mode==WeatherParticlesView.SNOW) return R.drawable.soft_snow;
        if (mode==WeatherParticlesView.RAIN) return R.drawable.soft_rain;
        if (code==0) return day?R.drawable.soft_sun:R.drawable.soft_moon;
        return R.drawable.soft_cloud;
    }

    private void showWeather(int temperature) {
        if (!weatherVisible || weatherCity.isEmpty()) return;
        String primary = weatherCity + " " + (temperature > 0 ? "+" : "") + temperature + "°";
        int icon=weatherIcon(weatherCode,weatherIsDay);
        weatherStatus.setCompoundDrawablesRelativeWithIntrinsicBounds(icon,0,0,0);
        weatherStatus.setCompoundDrawablePadding(dp(7));
        weatherStatus.setText(primary);
        weatherStatus.setVisibility(View.VISIBLE);
    }

    private final class CampfireMotionView extends View {
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint flamePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sparkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path flamePath = new Path();
        private boolean active;

        CampfireMotionView() {
            super(MainActivity.this);
            glowPaint.setShader(new RadialGradient(688f, 601f, 108f,
                    new int[]{0xAFFFAD42, 0x66FF7614, 0x00FF6B00},
                    new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP));
            setVisibility(GONE);
            setClickable(false);
        }

        void setActive(boolean enabled) {
            active = enabled;
            setVisibility(enabled ? VISIBLE : GONE);
            if (enabled) invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            if (!active || getWidth() == 0 || getHeight() == 0) return;
            float imageScale = Math.max(getWidth() / 1672f, getHeight() / 941f);
            float left = (getWidth() - 1672f * imageScale) / 2f;
            float top = (getHeight() - 941f * imageScale) / 2f;
            float time = SystemClock.uptimeMillis() / 1000f;
            float flicker = 0.5f + 0.3f * (float) Math.sin(time * 4.7f)
                    + 0.2f * (float) Math.sin(time * 9.1f + 1.3f);

            canvas.save();
            canvas.translate(left, top);
            canvas.scale(imageScale, imageScale);
            glowPaint.setAlpha((int) (105f + 115f * flicker));
            canvas.drawCircle(688f, 601f, 108f, glowPaint);

            drawFlame(canvas, 677f, 611f, 28f + 12f * flicker, 9f,
                    9f * (float) Math.sin(time * 5.2f), 0xFFFF8216, 105);
            drawFlame(canvas, 688f, 612f, 42f + 14f * flicker, 10f,
                    12f * (float) Math.sin(time * 4.6f + 0.8f), 0xFFFFB42A, 155);
            drawFlame(canvas, 699f, 611f, 29f + 11f * flicker, 9f,
                    9f * (float) Math.sin(time * 6.1f + 2f), 0xFFFF8216, 105);
            drawFlame(canvas, 689f, 607f, 24f + 8f * flicker, 4f,
                    6f * (float) Math.sin(time * 5.9f + 1.7f), 0xFFFFE8A2, 135);

            sparkPaint.setColor(0xFFFFC960);
            for (int i = 0; i < 3; i++) {
                float rise = (time * (0.38f + i * 0.06f) + i * 0.31f) % 1f;
                sparkPaint.setAlpha((int) (110f * (1f - rise)));
                float x = 685f + i * 7f + 3f * (float) Math.sin(time * 2.3f + i);
                canvas.drawCircle(x, 578f - rise * 28f, 1.5f, sparkPaint);
            }
            canvas.restore();
            if (!holdBackdrop() && (foreground || !launchedTile)) postInvalidateDelayed(24);
        }

        private void drawFlame(Canvas canvas, float x, float baseY, float height,
                               float width, float sway, int color, int alpha) {
            flamePath.reset();
            flamePath.moveTo(x - width, baseY);
            flamePath.cubicTo(x - width * 0.8f, baseY - height * 0.35f,
                    x + sway - width * 0.35f, baseY - height * 0.72f,
                    x + sway, baseY - height);
            flamePath.cubicTo(x + sway + width * 0.3f, baseY - height * 0.68f,
                    x + width * 0.85f, baseY - height * 0.3f,
                    x + width, baseY);
            flamePath.close();
            flamePaint.setColor(color);
            flamePaint.setAlpha(alpha);
            canvas.drawPath(flamePath, flamePaint);
        }
    }

    private final class OceanMotionView extends View {
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Rect source = new Rect();
        private final RectF destination = new RectF();
        private boolean active;
        private long startedAt;

        OceanMotionView() {
            super(MainActivity.this);
            setVisibility(GONE);
            setClickable(false);
        }

        void setActive(boolean enabled) {
            active = enabled && wallpaper.getDrawable() instanceof BitmapDrawable;
            setVisibility(active ? VISIBLE : GONE);
            if (active) {
                if (startedAt == 0) startedAt = SystemClock.uptimeMillis();
                invalidate();
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            if (!active) return;
            // Share the current background without pinning the ocean after a scene change.
            Drawable background = wallpaper.getDrawable();
            if (!(background instanceof BitmapDrawable)) return;
            Bitmap image = ((BitmapDrawable) background).getBitmap();
            if (image == null) return;
            float width = getWidth();
            float height = getHeight();
            float waterTop = height * 0.43f;
            float elapsed = (SystemClock.uptimeMillis() - startedAt) / 1000f;
            int bands = 16;
            paint.setAlpha(230);
            for (int band = 0; band < bands; band++) {
                float y0 = waterTop + (height - waterTop) * band / bands;
                float y1 = waterTop + (height - waterTop) * (band + 1) / bands;
                int srcY0 = Math.round(image.getHeight() * y0 / height);
                int srcY1 = Math.min(image.getHeight(), Math.round(image.getHeight() * y1 / height) + 1);
                source.set(0, srcY0, image.getWidth(), srcY1);
                float drift = (float) (7.0 * Math.sin(elapsed * 0.65 + band * 1.26)
                        + 3.0 * Math.sin(elapsed * 1.15 - band * 0.58));
                destination.set(drift, y0, width + drift, y1 + 1f);
                canvas.drawBitmap(image, source, destination, paint);
            }
            if (!holdBackdrop() && (foreground || !launchedTile)) postInvalidateDelayed(24);
        }
    }

    private void maybeFetchWeather() {
        if ((!weatherVisible && !autoWeatherWallpaper && new SceneStore(this).mode()!=4) || weatherCity.isEmpty()) return;
        long now = System.currentTimeMillis();
        if (lastWeatherAttemptAt > 0 && (now<lastWeatherAttemptAt || now - lastWeatherAttemptAt >= 3L * 60L * 60L * 1000L)) {
            weatherStatus.setVisibility(View.GONE);
            weatherCode = -1;
            if (weatherSceneActive) showWallpaper(wallpaperIndex);
        } else if (weatherSceneActive && !SceneStore.period(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)).equals(weatherPeriod)) {
            showWallpaper(wallpaperIndex);
        }
        if (weatherLoading || SystemClock.elapsedRealtime() < nextWeatherAttemptAt
                || now >= lastWeatherAttemptAt && now - lastWeatherAttemptAt < WEATHER_INTERVAL_MS) return;
        weatherLoading = true;
        String requestedCity = weatherCity;
        String requestedCoords = weatherCoords;
        SharedPreferences weatherPrefs=getPreferences(MODE_PRIVATE);
        WeatherPlaces.Place selected=WeatherPlaces.saved(weatherPrefs,requestedCity);
        new Thread(() -> {
            Integer temperature = null;
            Integer fetchedCode = null;
            Boolean daylight = null;
            try {
                WeatherPlaces places=new WeatherPlaces();
                WeatherPlaces.Place place=selected;
                if (place==null) {
                    java.util.List<WeatherPlaces.Place> matches=places.search(requestedCity);
                    if (matches.isEmpty()) throw new java.io.IOException();
                    place=matches.get(0);
                }
                JSONObject current=places.forecast(place);
                temperature=WeatherPlaces.temperature(current);
                fetchedCode = current.getInt("weather_code");
                daylight = current.getInt("is_day") == 1;
            } catch (Exception error) {
                DiagnosticLog.add(getApplicationContext(), "Weather request failed: "
                        + error.getClass().getSimpleName());
            }
            Integer result = temperature;
            Integer condition = fetchedCode;
            Boolean isDay = daylight;
            handler.post(() -> {
                weatherLoading = false;
                if (isFinishing() || isDestroyed() || !requestedCity.equals(weatherCity)
                        || !requestedCoords.equals(weatherCoords)
                        || !requestedCoords.equals(weatherPrefs.getString(WeatherPlaces.COORDS,""))
                        || !requestedCity.equals(weatherPrefs.getString("weather_city","").trim())) return;
                if (result != null && condition != null && isDay != null) {
                    lastWeatherAttemptAt = System.currentTimeMillis();
                    nextWeatherAttemptAt = 0;
                    weatherFailures = 0;
                    SharedPreferences.Editor change = getPreferences(MODE_PRIVATE).edit()
                            .putInt("weather_temperature", result)
                            .putLong("weather_updated_at", System.currentTimeMillis());
                    if (condition != null) change.putInt("weather_code", condition);
                    if (isDay != null) change.putBoolean("weather_is_day", isDay);
                    change.apply();
                    String oldWeather = SceneStore.weather(weatherCode);
                    weatherCode = condition == null ? -1 : condition;
                    weatherIsDay = isDay != null && isDay;
                    if (weatherVisible) showWeather(result);
                    if (autoWeatherWallpaper && weatherCode >= 0
                            && (!weatherSceneActive
                            || weatherScene(weatherCode, weatherIsDay) != weatherSceneResource
                            || !SceneStore.weather(weatherCode).equals(oldWeather)))
                        showWallpaper(wallpaperIndex);
                } else {
                    weatherFailures++;
                    nextWeatherAttemptAt = SystemClock.elapsedRealtime()
                            + WeatherRetryPolicy.delayMillis(weatherFailures);
                }
            });
        }, "weather-city").start();
    }


    private TextView text(String value, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextColor(color);
        t.setTextSize(sp);
        t.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
}
