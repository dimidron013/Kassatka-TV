package tv.nature.home;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

/** Timer menu reachable from the dock even when the remote accessibility service is off. */
public final class TimerMenuActivity extends LocalizedActivity {
    private static final int[] VOLUMES = {0, 30, 40, 60, 80};
    private TextView volumeValue;
    private ControlCenter controls;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setContentView(R.layout.dialog_timers);
        TimerLook.panel(findViewById(R.id.timerGlassCard));
        controls = new ControlCenter(findViewById(R.id.timerGlassCard), false, this::finish);
        MainActivity.setTimerOverlayPending(true);
        volumeValue = findViewById(R.id.valueRivendell);
        ((TextView) findViewById(R.id.labelStockTimers)).setText(UiLanguage.text(R.string.ui_tv_timer_settings,"Настройки таймера ТВ"));
        ((TextView) findViewById(R.id.valueTurnOnTv)).setText(UiLanguage.text(R.string.ui_tv_settings,"Настройки ТВ"));
        ((TextView) findViewById(R.id.valueTurnOffTv)).setText(UiLanguage.text(R.string.ui_tv_settings,"Настройки ТВ"));
        ((TextView) findViewById(R.id.valueSleepTimer)).setText(UiLanguage.text(R.string.ui_tv_settings,"Настройки ТВ"));
        findViewById(R.id.btnTurnOnTv).setOnClickListener(v -> openStockTimers());
        findViewById(R.id.btnTurnOffTv).setOnClickListener(v -> openStockTimers());
        findViewById(R.id.btnSleepTimer).setOnClickListener(v -> openStockTimers());
        findViewById(R.id.btnStockTimers).setOnClickListener(v -> openStockTimers());
        findViewById(R.id.btnRivendell).setOnClickListener(v -> cycleVolume());
        findViewById(R.id.btnWatchRivendell).setOnClickListener(v -> preview());
        findViewById(R.id.btnInputs).setOnClickListener(v -> {
            startActivity(new Intent(this, InputSourceActivity.class));
            finish();
        });
        renderVolume();
        View first = findViewById(getIntent().getBooleanExtra("focus_sleep",false)
                ? R.id.btnSleepTimer : R.id.btnTurnOnTv);
        first.requestFocus();
        first.post(() -> {
            if (!findViewById(R.id.timerGlassCard).hasFocus() && first.isShown() && !isFinishing())
                first.requestFocusFromTouch();
        });
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                controls.handleKey(code);
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override public void onBackPressed() {
        if (!controls.handleKey(KeyEvent.KEYCODE_BACK)) super.onBackPressed();
    }

    private int volume() {
        return getSharedPreferences("local_timer_menu", 0).getInt("rivendell_volume", 0);
    }

    private void cycleVolume() {
        int current = volume();
        int next = VOLUMES[0];
        for (int i = 0; i < VOLUMES.length; i++) {
            if (VOLUMES[i] == current) {
                next = VOLUMES[(i + 1) % VOLUMES.length];
                break;
            }
        }
        getSharedPreferences("local_timer_menu", 0).edit()
                .putInt("rivendell_volume", next).apply();
        renderVolume();
    }

    private void renderVolume() {
        int value = volume();
        volumeValue.setText(value == 0 ? UiLanguage.text(R.string.ui_off_64,"Выкл") : value + "%");
        SceneStore.timerLabels(this,getWindow().getDecorView());
    }

    private void preview() {
        Intent video = SceneStore.wakePreview(this,volume());
        startActivity(video);
        finish();
    }

    private void openStockTimers() {
        try {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
            finish();
        } catch (RuntimeException error) {
            Toast.makeText(this, UiLanguage.text(R.string.ui_tv_settings_unavailable,"Настройки ТВ недоступны"), Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onDestroy() {
        MainActivity.setTimerOverlayPending(false);
        super.onDestroy();
    }
}
