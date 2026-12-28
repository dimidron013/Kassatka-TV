package tv.nature.home;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;
import java.util.function.IntConsumer;

/** Non-focusable accessibility overlay: the TV player stays resumed underneath. */
final class TimerOverlay {
    private static final Uri BRIDGE = Uri.parse("content://tv.nature.volume.boot.timers");
    private static String[] clock_modes() { return new String[]{UiLanguage.text(R.string.ui_off_64,"Выкл"), UiLanguage.text(R.string.ui_daily,"Каждый день"), UiLanguage.text(R.string.ui_once,"Один раз")}; }
    private static String[] video_options() { return new String[]{UiLanguage.text(R.string.ui_off_64,"Выкл"), UiLanguage.text(R.string.ui_on_30,"Вкл · 30%"), UiLanguage.text(R.string.ui_on_40,"Вкл · 40%"), UiLanguage.text(R.string.ui_on_60,"Вкл · 60%"), UiLanguage.text(R.string.ui_on_80,"Вкл · 80%")}; }
    private static final int[] VIDEO_VOLUMES = {0, 30, 40, 60, 80};
    private static String[] sleep_options() { return new String[]{UiLanguage.text(R.string.ui_off_64,"Выкл"), UiLanguage.text(R.string.ui_10_minutes,"10 минут"), UiLanguage.text(R.string.ui_20_minutes,"20 минут"), UiLanguage.text(R.string.ui_30_minutes,"30 минут"),
            UiLanguage.text(R.string.ui_40_minutes,"40 минут"), UiLanguage.text(R.string.ui_50_minutes,"50 минут"), UiLanguage.text(R.string.ui_60_minutes,"60 минут"), UiLanguage.text(R.string.ui_90_minutes,"90 минут"), UiLanguage.text(R.string.ui_120_minutes,"120 минут")}; }
    private static final int[] SLEEP_MINUTES = {0, 10, 20, 30, 40, 50, 60, 90, 120};

    private final RemoteKeyService service;
    private final boolean hasCompanion;
    private final WindowManager windows;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private View panel;
    private LinearLayout choiceCard;
    private ControlCenter controls;
    private ScrollView choiceScroll;
    private TextView[] choiceRows;
    private final View[] mainRows = new View[7];
    private final TextView[] values = new TextView[5];
    private int selectedMain;
    private int selectedChoice;
    private IntConsumer choiceAction;
    private Bundle state = new Bundle();
    private boolean showing;
    private boolean busy;
    private int stateRequest;

    TimerOverlay(RemoteKeyService service, boolean hasCompanion) {
        this.service = service;
        this.hasCompanion = hasCompanion;
        windows = (WindowManager) service.getSystemService(WindowManager.class);
    }

    boolean isShowing() { return showing; }

    void toggle() {
        if (showing) hide();
        else show();
    }

    void show() { show(false); }

    void show(boolean sleep) {
        if (showing) return;
        if (root != null) removeImmediately();
        root = (FrameLayout) LayoutInflater.from(service).cloneInContext(UiLanguage.wrap(service.getApplicationContext())).inflate(R.layout.dialog_timers, null);
        panel = root.findViewById(R.id.timerGlassCard);
        controls = new ControlCenter(root, true, this::hide);
        int[] rowIds = {R.id.btnTurnOnTv, R.id.btnRivendell, R.id.btnWatchRivendell,
                R.id.btnTurnOffTv, R.id.btnSleepTimer, R.id.btnStockTimers,
                R.id.btnInputs};
        for (int i = 0; i < mainRows.length; i++) {
            final int index = i;
            mainRows[i] = root.findViewById(rowIds[i]);
            mainRows[i].setOnClickListener(v -> selectMain(index));
        }
        values[0] = root.findViewById(R.id.valueTurnOnTv);
        values[1] = root.findViewById(R.id.valueRivendell);
        values[2] = root.findViewById(R.id.valueWatchRivendell);
        values[3] = root.findViewById(R.id.valueTurnOffTv);
        values[4] = root.findViewById(R.id.valueSleepTimer);
        if (!hasCompanion) {
            ((TextView) root.findViewById(R.id.labelStockTimers))
                    .setText(UiLanguage.text(R.string.ui_tv_timer_settings,"Настройки таймера ТВ"));
        }
        selectedMain = sleep ? 4 : 0;
        updateMainFocus();
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(-1, -1,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.setTitle(UiLanguage.text(R.string.ui_kassatka_tv_timers,"Кассатка-ТВ: таймеры"));
        try {
            windows.addView(root, params);
        } catch (RuntimeException error) {
            removeImmediately();
            notifyHome(false);
            Toast.makeText(service, UiLanguage.text(R.string.ui_cannot_open_timers,"Не удалось открыть таймеры"), Toast.LENGTH_SHORT).show();
            return;
        }
        showing = true;
        notifyHome(true);
        panel.setAlpha(0f);
        panel.setTranslationX(-dp(18));
        panel.animate().alpha(1f).translationX(0f).withLayer().setDuration(240).start();
        loadState();
    }

    void hide() {
        if (!showing) return;
        showing = false;
        closeChoices();
        View oldRoot = root;
        View oldPanel = panel;
        if (oldPanel != null) oldPanel.animate().alpha(0f).translationX(-dp(18))
                .withLayer().setDuration(200).start();
        ui.postDelayed(() -> {
            if (!showing && root == oldRoot) {
                removeImmediately();
                notifyHome(false);
            }
        }, 210);
    }

    void destroy() {
        showing = false;
        ui.removeCallbacksAndMessages(null);
        removeImmediately();
        notifyHome(false);
    }

    private void removeImmediately() {
        stateRequest++;
        if (root != null) {
            root.animate().cancel();
            if (panel != null) panel.animate().cancel();
            try { windows.removeViewImmediate(root); } catch (RuntimeException ignored) { }
        }
        root = null;
        panel = null;
        controls = null;
        java.util.Arrays.fill(mainRows, null);
        java.util.Arrays.fill(values, null);
        closeChoices();
    }

    private void notifyHome(boolean visible) {
        service.sendBroadcast(new Intent("tv.nature.home.TIMER_PANEL")
                .setPackage("tv.nature.home").putExtra("visible", visible));
    }

    boolean handleKey(int code) {
        if (!showing) return false;
        if (choiceCard == null && controls.handleKey(code)) return true;
        switch (code) {
            case android.view.KeyEvent.KEYCODE_BACK:
                if (choiceCard != null) closeChoices();
                else hide();
                return true;
            case android.view.KeyEvent.KEYCODE_DPAD_UP:
                if (choiceCard != null) moveChoice(-1);
                else moveMain(-1);
                return true;
            case android.view.KeyEvent.KEYCODE_DPAD_DOWN:
                if (choiceCard != null) moveChoice(1);
                else moveMain(1);
                return true;
            case android.view.KeyEvent.KEYCODE_DPAD_CENTER:
            case android.view.KeyEvent.KEYCODE_ENTER:
                if (choiceCard != null) selectChoice();
                else selectMain(selectedMain);
                return true;
            case android.view.KeyEvent.KEYCODE_DPAD_LEFT:
                if (choiceCard != null) closeChoices();
                return true;
            case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:
                return true;
            default:
                return false;
        }
    }

    private void moveMain(int step) {
        selectedMain = Math.max(0, Math.min(mainRows.length - 1, selectedMain + step));
        updateMainFocus();
    }

    private void updateMainFocus() {
        for (int i = 0; i < mainRows.length; i++) {
            mainRows[i].setActivated(i == selectedMain);
            mainRows[i].setBackgroundResource(i == selectedMain
                    ? R.drawable.timer_overlay_focus : R.drawable.timer_overlay_idle);
        }
        ScrollView scroll = root == null ? null : root.findViewById(R.id.timerItemsScroll);
        if (scroll != null) {
            View target = mainRows[selectedMain];
            scroll.post(() -> {
                if (scroll.isAttachedToWindow())
                    scroll.smoothScrollTo(0, Math.max(0,
                            target.getBottom() + dp(4) - scroll.getHeight()));
            });
        }
    }

    private void selectMain(int index) {
        if (!showing) return;
        selectedMain = index;
        updateMainFocus();
        if (busy) return;
        switch (index) {
            case 0: if (hasCompanion) chooseClock("on"); else openStockTimers(); break;
            case 1: chooseVideo(); break;
            case 2: previewVideo(); break;
            case 3: if (hasCompanion) chooseClock("off"); else openStockTimers(); break;
            case 4: if (hasCompanion) chooseSleep(); else openStockTimers(); break;
            case 5:
                openStockTimers();
                break;
            case 6:
                hide();
                service.openTimerItem(new Intent(service, InputSourceActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                                | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS));
                break;
            default: break;
        }
    }

    private void openStockTimers() {
        hide();
        Intent settings = new Intent(android.provider.Settings.ACTION_SETTINGS);
        settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { service.startActivity(settings); }
        catch (RuntimeException error) {
            Toast.makeText(service, UiLanguage.text(R.string.ui_tv_settings_unavailable,"Настройки ТВ недоступны"), Toast.LENGTH_SHORT).show();
        }
    }

    private void loadState() {
        if (!hasCompanion) {
            state = new Bundle();
            int volume = service.getSharedPreferences("local_timer_menu", 0)
                    .getInt("rivendell_volume", 0);
            state.putBoolean("video_enabled", volume > 0);
            state.putInt("video_volume", volume);
            state.putString("on_label", UiLanguage.text(R.string.ui_tv_settings,"Настройки ТВ"));
            state.putString("off_label", UiLanguage.text(R.string.ui_tv_settings,"Настройки ТВ"));
            state.putString("sleep_label", UiLanguage.text(R.string.ui_tv_settings,"Настройки ТВ"));
            renderState();
            return;
        }
        // A late provider read must never overwrite a save or a reopened panel.
        int request = ++stateRequest;
        new Thread(() -> {
            Bundle result = bridge("state", null);
            ui.post(() -> {
                if (!showing || request != stateRequest || busy) return;
                if (result.containsKey("error")) {
                    Toast.makeText(service, result.getString("error"), Toast.LENGTH_LONG).show();
                    return;
                }
                state = result;
                renderState();
            });
        }, "nature-timer-state").start();
    }

    private Bundle bridge(String method, Bundle extras) {
        try {
            Bundle result = service.getContentResolver().call(BRIDGE, method, null, extras);
            if (result != null) return result;
        } catch (RuntimeException error) {
            android.util.Log.e("NatureTimerOverlay", method + " failed", error);
        }
        Bundle failure = new Bundle();
        failure.putString("error", UiLanguage.text(R.string.ui_timers_unavailable,"Связь с таймерами недоступна"));
        return failure;
    }

    private void renderState() {
        if (root == null) return;
        values[0].setText(state.getString("on_label", "…"));
        boolean video = state.getBoolean("video_enabled", false);
        int volume = state.getInt("video_volume", 40);
        values[1].setText(video ? volume + "%" : UiLanguage.text(R.string.ui_off_64,"Выкл"));
        SceneStore.timerLabels(service,root);
        values[3].setText(state.getString("off_label", "…"));
        values[4].setText(state.getString("sleep_label", "…"));
    }

    private void submit(String method, Bundle extras) {
        busy = true;
        closeChoices();
        int request = ++stateRequest;
        new Thread(() -> {
            Bundle result = bridge(method, extras);
            ui.post(() -> {
                busy = false;
                if (!showing) return;
                if (request != stateRequest) {
                    loadState();
                    return;
                }
                if (result.containsKey("error"))
                    Toast.makeText(service, result.getString("error"), Toast.LENGTH_LONG).show();
                else {
                    state = result;
                    renderState();
                }
            });
        }, "nature-timer-save").start();
    }

    private void chooseClock(String kind) {
        int mode = state.getInt(kind + "_mode", 0);
        showChoices("on".equals(kind) ? UiLanguage.text(R.string.ui_power_on_time,"Включение по времени") : UiLanguage.text(R.string.ui_power_off_time,"Выключение по времени"),
                clock_modes(), mode, choice -> {
                    if (choice == 0) saveClock(kind, 0, 0, 0);
                    else chooseHour(kind, choice);
                });
    }

    private void chooseHour(String kind, int mode) {
        String[] hours = new String[24];
        for (int i = 0; i < hours.length; i++)
            hours[i] = String.format(Locale.getDefault(), "%02d", i);
        showChoices(UiLanguage.text(R.string.ui_hour,"Час"), hours, state.getInt(kind + "_hour", 0),
                hour -> chooseMinute(kind, mode, hour));
    }

    private void chooseMinute(String kind, int mode, int hour) {
        String[] minutes = new String[12];
        for (int i = 0; i < minutes.length; i++)
            minutes[i] = String.format(Locale.getDefault(), "%02d", i * 5);
        showChoices(String.format(Locale.getDefault(), UiLanguage.text(R.string.ui_02d_minutes,"%02d:__ · минуты"), hour), minutes,
                state.getInt(kind + "_minute", 0) / 5,
                index -> saveClock(kind, mode, hour, index * 5));
    }

    private void saveClock(String kind, int mode, int hour, int minute) {
        Bundle data = new Bundle();
        data.putString("kind", kind);
        data.putInt("mode", mode);
        data.putInt("hour", hour);
        data.putInt("minute", minute);
        submit("clock", data);
    }

    private void chooseVideo() {
        int current = state.getBoolean("video_enabled", false)
                ? state.getInt("video_volume", 40) : 0;
        int index = 0;
        for (int i = 0; i < VIDEO_VOLUMES.length; i++)
            if (VIDEO_VOLUMES[i] == current) index = i;
        showChoices(hasCompanion ? UiLanguage.text(R.string.ui_wake_up_music,"Музыка при включении ТВ") : UiLanguage.text(R.string.ui_preview_sound,"Звук предпросмотра"),
                video_options(), index, choice -> {
            if (!hasCompanion) {
                int volume = VIDEO_VOLUMES[choice];
                service.getSharedPreferences("local_timer_menu", 0).edit()
                        .putInt("rivendell_volume", volume).apply();
                loadState();
                return;
            }
            Bundle data = new Bundle();
            data.putInt("volume", VIDEO_VOLUMES[choice]);
            submit("video", data);
        });
    }

    private void previewVideo() {
        int volume = state.getBoolean("video_enabled", false)
                ? state.getInt("video_volume", 40) : 0;
        hide();
        Intent preview = SceneStore.wakePreview(service,volume);
        preview.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        service.openTimerItem(preview);
    }

    private void chooseSleep() {
        long until = state.getLong("sleep_at", 0);
        int remaining = until > System.currentTimeMillis()
                ? (int) Math.ceil((until - System.currentTimeMillis()) / 60000.0) : 0;
        int selected = 0;
        if (remaining > 0) {
            selected = 1;
            for (int i = 2; i < SLEEP_MINUTES.length; i++)
                if (Math.abs(SLEEP_MINUTES[i] - remaining)
                        < Math.abs(SLEEP_MINUTES[selected] - remaining)) selected = i;
        }
        showChoices(UiLanguage.text(R.string.ui_turn_off_after,"Выключить через"), sleep_options(), selected, choice -> {
            Bundle data = new Bundle();
            data.putInt("minutes", SLEEP_MINUTES[choice]);
            submit("sleep", data);
        });
    }

    private void showChoices(String title, String[] labels, int initial, IntConsumer action) {
        if (root == null) return;
        closeChoices();
        choiceAction = action;
        choiceCard = new LinearLayout(service);
        choiceCard.setOrientation(LinearLayout.VERTICAL);
        choiceCard.setPadding(dp(18), dp(18), dp(18), dp(14));
        choiceCard.setBackgroundResource(R.drawable.bg_glass_popup);
        TextView heading = new TextView(service);
        heading.setText(title);
        heading.setTextColor(Color.WHITE);
        heading.setTextSize(28);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(-1, -2);
        headingParams.bottomMargin = dp(14);
        choiceCard.addView(heading, headingParams);
        choiceScroll = new ScrollView(service);
        choiceScroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(service);
        list.setOrientation(LinearLayout.VERTICAL);
        choiceRows = new TextView[labels.length + 1];
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView row = new TextView(service);
            row.setText(labels[i]);
            row.setTextColor(Color.WHITE);
            row.setTextSize(15);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), 0, dp(16), 0);
            row.setOnClickListener(v -> { selectedChoice = index; selectChoice(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(46));
            p.bottomMargin = dp(8);
            list.addView(row, p);
            choiceRows[i] = row;
        }
        choiceScroll.addView(list);
        choiceCard.addView(choiceScroll, new LinearLayout.LayoutParams(-1,
                Math.min(dp(270), labels.length * dp(54))));
        TextView back = new TextView(service);
        back.setText(UiLanguage.text(R.string.ui_back,"Назад"));
        back.setTextColor(Color.WHITE);
        back.setTextSize(14);
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(v -> closeChoices());
        LinearLayout.LayoutParams backParams = new LinearLayout.LayoutParams(dp(100), dp(38));
        backParams.gravity = Gravity.END;
        backParams.topMargin = dp(9);
        choiceCard.addView(back, backParams);
        choiceRows[labels.length] = back;
        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(dp(408), -2,
                Gravity.END | Gravity.CENTER_VERTICAL);
        cardParams.rightMargin = dp(24);
        root.addView(choiceCard, cardParams);
        selectedChoice = Math.max(0, Math.min(initial, labels.length - 1));
        updateChoiceFocus();
    }

    private void moveChoice(int step) {
        selectedChoice = Math.max(0, Math.min(choiceRows.length - 1, selectedChoice + step));
        updateChoiceFocus();
    }

    private void updateChoiceFocus() {
        if (choiceRows == null) return;
        for (int i = 0; i < choiceRows.length; i++)
            choiceRows[i].setBackgroundResource(i == selectedChoice
                    ? R.drawable.timer_overlay_focus : R.drawable.timer_overlay_idle);
        if (selectedChoice < choiceRows.length - 1) {
            View target = choiceRows[selectedChoice];
            ScrollView scroll = choiceScroll;
            scroll.post(() -> {
                if (scroll == choiceScroll)
                    scroll.smoothScrollTo(0, Math.max(0, target.getTop() - dp(100)));
            });
        }
    }

    private void selectChoice() {
        if (choiceRows == null) return;
        if (selectedChoice == choiceRows.length - 1) {
            closeChoices();
            return;
        }
        IntConsumer action = choiceAction;
        int choice = selectedChoice;
        closeChoices();
        if (action != null) action.accept(choice);
    }

    private void closeChoices() {
        if (choiceCard != null && root != null) root.removeView(choiceCard);
        choiceCard = null;
        choiceScroll = null;
        choiceRows = null;
        choiceAction = null;
    }

    private int dp(int value) {
        return Math.round(value * service.getResources().getDisplayMetrics().density);
    }
}
