package tv.nature.home;

import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;


/** Optional wakeup scene, launched only by the timer app or its preview control. */
public final class WakeVideoActivity extends LocalizedActivity {
    static final String EXTRA_SCREENSAVER = "tv.nature.home.extra.SCREENSAVER";
    static final String EXTRA_PREVIEW = "tv.nature.home.extra.SCENE_PREVIEW";
    private static java.lang.ref.WeakReference<WakeVideoActivity> activeScreensaver =
            new java.lang.ref.WeakReference<>(null);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private SurfaceView video;
    private ImageView poster;
    private int volumePercent;
    private boolean screensaver;
    private SceneCatalog.Scene scene;
    private boolean preview;
    private boolean chime;

    static boolean closeScreensaver() {
        WakeVideoActivity active = activeScreensaver.get();
        if (active == null) return false;
        active.runOnUiThread(active::finish);
        return true;
    }

    static boolean isScreensaverShowing() {
        WakeVideoActivity active = activeScreensaver.get();
        return active != null && !active.isFinishing();
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        screensaver = getIntent().getBooleanExtra(EXTRA_SCREENSAVER, false);
        SceneStore library=new SceneStore(this);
        String id=getIntent().getStringExtra(EXTRA_PREVIEW);
        preview=id!=null;
        if (state==null) {
            String source="home".equals(getIntent().getStringExtra(IdleSaver.ORIGIN)) ? "home" : "app";
            DiagnosticLog.add(this, "Screensaver started: "+(preview ? "preview" : !screensaver ? "wake"
                    : "idle-"+source+" minutes="+ScreenSaverPrefs.minutes(this)));
        }
        scene=preview?library.installed(id):screensaver?library.nextIdle(true):library.forRole(SceneStore.WAKE);
        if (screensaver) activeScreensaver = new java.lang.ref.WeakReference<>(this);
        volumePercent = Math.max(0, Math.min(100, getIntent().getIntExtra("wake_video_volume", 0)));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        if (!preview && !screensaver && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else if (!preview && !screensaver) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        if (scene!=null) {
            video = new SurfaceView(this);
            video.getHolder().addCallback(new SurfaceHolder.Callback() {
                @Override public void surfaceCreated(SurfaceHolder holder) {
                    if (isFinishing() || chime || video.getVisibility()!=View.VISIBLE) return;
                    showPoster();
                    startVideo(holder);
                }
                @Override public void surfaceChanged(SurfaceHolder holder,int format,int width,int height) { }
                @Override public void surfaceDestroyed(SurfaceHolder holder) {
                    if (!chime) releasePlayer();
                }
            });
            root.addView(video, new FrameLayout.LayoutParams(-1, -1));
        }
        // Cover the decoder surface until the first frame, keeping wake controls above both.
        poster = new ImageView(this);
        showPoster();
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(poster, new FrameLayout.LayoutParams(-1, -1));
        TextView stop=!screensaver && !preview?addWakeControls(root):null;
        setContentView(root);
        if (stop!=null) {
            stop.requestFocus();
            handler.postDelayed(this::finish, 10L * 60L * 1000L);
        }
        if (preview) handler.postDelayed(this::finish,60000);
        if (scene==null) fallbackSound();
    }

    private void showPoster() {
        if (poster.getDrawable()==null)
            poster.setImageResource(scene==null || SceneStore.DEFAULT.equals(scene.id)
                    ? R.drawable.rivendell_poster : R.drawable.nature_1);
        poster.setVisibility(View.VISIBLE);
    }

    private boolean videoInfo(MediaPlayer source,int what,int extra) {
        if (source!=null && source==player && !chime && what==MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
            poster.setVisibility(View.GONE);
            poster.setImageDrawable(null);
        }
        return false;
    }

    private TextView addWakeControls(FrameLayout root) {
        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setPadding(dp(27), dp(12), dp(27), dp(12));
        controls.setBackgroundResource(R.drawable.bg_glass_card);
        TextView title = new TextView(this);
        title.setText(scene==null?UiLanguage.text(R.string.ui_download_a_video_in_screensaver,"Загрузите видео в разделе «Заставка»")
                :volumePercent==0?scene.title+(" " + UiLanguage.text(R.string.ui_preview_568,"· просмотр")):(UiLanguage.text(R.string.ui_good_morning,"Доброе утро ·") + " ")+scene.title);
        title.setTextSize(18);
        title.setTextColor(SoftLight.TEXT);
        SoftLight.type(title,650);
        controls.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView stop = new TextView(this);
        stop.setText(UiLanguage.text(R.string.ui_close,"Закрыть"));
        stop.setTextSize(15);
        stop.setTextColor(Color.WHITE);
        stop.setGravity(Gravity.CENTER);
        stop.setPadding(dp(15), dp(9), dp(15), dp(9));
        stop.setFocusable(true);
        stop.setClickable(true);
        SoftLight.action(stop);
        stop.setOnClickListener(v -> finish());
        controls.addView(stop);
        FrameLayout.LayoutParams controlsParams = new FrameLayout.LayoutParams(
                -1, -2, Gravity.BOTTOM);
        controlsParams.setMargins(dp(50), 0, dp(50), dp(35));
        root.addView(controls, controlsParams);
        return stop;
    }

    private void startVideo(SurfaceHolder holder) {
        releasePlayer();
        MediaPlayer next = new MediaPlayer();
        try {
            next.setDataSource(scene.file(this).getPath());
            next.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            next.setDisplay(holder);
            next.setOnInfoListener(this::videoInfo);
            next.setLooping(true);
            next.setVolume(0f, 0f);
            next.setOnPreparedListener(ready -> {
                if (player != ready || isFinishing()) return;
                ready.start();
                if (volumePercent==0) return;
                for (int step = 1; step <= 10; step++) {
                    final float level = volumePercent / 100f * step / 10f;
                    handler.postDelayed(() -> {
                        if (player == ready) ready.setVolume(level, level);
                    }, step * 1000L);
                }
            });
            next.setOnErrorListener((failed, what, extra) -> {
                if (player == failed) failedVideo("error="+what+"/"+extra);
                return true;
            });
            player = next;
            next.prepareAsync();
        } catch (Exception failure) {
            if (player == next) player = null;
            next.release();
            failedVideo(failure.getClass().getSimpleName());
        }
    }

    private void failedVideo(String reason) {
        DiagnosticLog.add(this,"Scene playback "+reason);
        releasePlayer();
        video.setVisibility(View.GONE);
        if (preview) {
            android.widget.Toast.makeText(this,UiLanguage.text(R.string.ui_cannot_play_screensaver,"Не удалось воспроизвести заставку"),android.widget.Toast.LENGTH_LONG).show();
            finish();
        } else {
            showPoster();
            fallbackSound();
        }
    }

    // A scheduled wake with sound must still work before the first download and offline.
    private void fallbackSound() {
        if (screensaver || preview || volumePercent==0 || chime || isFinishing()) return;
        chime=true;
        try {
            player=MediaPlayer.create(this,R.raw.wake_chime);
            if (player==null) return;
            player.setVolume(volumePercent/100f,volumePercent/100f);
            player.setLooping(true);
            player.start();
        } catch (RuntimeException unavailable) { releasePlayer(); }
    }

    private void releasePlayer() {
        if (player == null) return;
        MediaPlayer old = player;
        player = null;
        old.release();
    }

    @Override protected void onStop() {
        releasePlayer();
        if (screensaver || preview) finish();
        super.onStop();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        releasePlayer();
        if (activeScreensaver.get() == this) activeScreensaver.clear();
        super.onDestroy();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if ((screensaver || preview) && event.getAction() == KeyEvent.ACTION_DOWN) {
            finish();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override public void onBackPressed() { finish(); }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
