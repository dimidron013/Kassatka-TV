package tv.nature.home;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Remote-driven glass panel; Haier's own settings program its hardware power timers. */
final class HaierTimerOverlay {
    private static final int[] VOLUMES = {0, 30, 40, 60, 80};
    private final RemoteKeyService service;
    private final WindowManager windows;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final View[] rows = new View[7];
    private FrameLayout root;
    private View panel;
    private LinearLayout choiceCard;
    private ControlCenter controls;
    private ScrollView choiceScroll;
    private TextView[] choiceRows;
    private LinearLayout inputsCard;
    private ScrollView inputsScroll;
    private final List<HdmiInputs.Port> hdmiInputs = new ArrayList<>();
    private final List<TextView> inputRows = new ArrayList<>();
    private boolean showing;
    private int selected;
    private int selectedChoice;
    private int selectedInput;

    HaierTimerOverlay(RemoteKeyService service) {
        this.service = service;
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
        removeImmediately();
        root = (FrameLayout) LayoutInflater.from(service).cloneInContext(UiLanguage.wrap(service.getApplicationContext())).inflate(R.layout.dialog_timers, null);
        panel = root.findViewById(R.id.timerGlassCard);
        controls = new ControlCenter(root, true, this::hide);
        panel.setBackgroundResource(R.drawable.bg_glass_card);
        panel.getLayoutParams().width = dp(430);
        TimerLook.panel(root);
        int[] ids = {R.id.btnTurnOnTv, R.id.btnRivendell, R.id.btnWatchRivendell,
                R.id.btnTurnOffTv, R.id.btnSleepTimer, R.id.btnStockTimers,
                R.id.btnInputs};
        for (int i = 0; i < rows.length; i++) {
            final int index = i;
            rows[i] = root.findViewById(ids[i]);
            rows[i].setOnClickListener(v -> select(index));
        }
        ((TextView) root.findViewById(R.id.labelStockTimers)).setText(UiLanguage.text(R.string.ui_haier_timers,"Штатные таймеры Haier"));
        ((TextView) root.findViewById(R.id.labelSleepTimer)).setText(UiLanguage.text(R.string.ui_scheduled_shutdown,"Выключить по времени"));
        clock(R.id.valueTurnOnTv,"tv_timer_power_on_time_type_entry_values","tv_timer_power_on_timer_values");
        clock(R.id.valueTurnOffTv,"tv_timer_power_off_time_type_entry_values","tv_timer_power_off_timer_values");
        updateVideoValues();
        ((TextView) root.findViewById(R.id.valueSleepTimer)).setText(UiLanguage.text(R.string.ui_set_up,"Настроить"));
        selected = sleep ? 4 : 0;
        updateFocus();
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(-1, -1,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.setTitle(UiLanguage.text(R.string.ui_kassatka_tv_haier_timers,"Кассатка-ТВ: таймеры Haier"));
        try {
            windows.addView(root, params);
        } catch (RuntimeException error) {
            removeImmediately();
            // Opening from Settings or a library has already hidden Home.
            MainActivity.setTimerOverlayPending(false);
            DiagnosticLog.add(service, "Haier timer window rejected: " + error.getClass().getSimpleName());
            Toast.makeText(service, UiLanguage.text(R.string.ui_cannot_open_timers,"Не удалось открыть таймеры"),
                    Toast.LENGTH_SHORT).show();
            return;
        }
        showing = true;
        MainActivity.setTimerOverlayPending(true);
        panel.setAlpha(0f);
        panel.setTranslationX(-dp(18));
        panel.animate().alpha(1f).translationX(0f).withLayer().setDuration(240).start();
    }

    void hide() {
        if (!showing) return;
        showing = false;
        closeChoices();
        FrameLayout oldRoot = root;
        View visiblePanel = inputsCard != null ? inputsCard : panel;
        visiblePanel.animate().cancel();
        visiblePanel.animate().alpha(0f).translationX(-dp(18)).withLayer()
                .setDuration(190).start();
        ui.postDelayed(() -> {
            if (!showing && root == oldRoot) {
                removeImmediately();
                MainActivity.setTimerOverlayPending(false);
            }
        }, 200);
    }

    void destroy() {
        showing = false;
        ui.removeCallbacksAndMessages(null);
        removeImmediately();
        MainActivity.setTimerOverlayPending(false);
    }

    void handleKey(int code) {
        if (!showing) return;
        if (inputsCard != null) {
            handleInputKey(code);
            return;
        }
        if (choiceCard == null && controls.handleKey(code)) return;
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (choiceCard != null) closeChoices();
            else hide();
        } else if (code == KeyEvent.KEYCODE_DPAD_UP) {
            if (choiceCard != null) moveChoice(-1);
            else { selected = Math.max(0, selected - 1); updateFocus(); }
        } else if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (choiceCard != null) moveChoice(1);
            else { selected = Math.min(rows.length - 1, selected + 1); updateFocus(); }
        } else if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
            if (choiceCard != null) selectChoice();
            else select(selected);
        }
    }

    private void select(int index) {
        if (!showing) return;
        selected = index;
        updateFocus();
        if (index == 1) showVolumeChoices();
        else if (index == 2) previewRivendell();
        else if (index == 6) openInputs();
        else openNative();
    }

    private void openInputs() {
        if (root == null || inputsCard != null) return;
        closeChoices();
        hdmiInputs.clear();
        inputRows.clear();
        hdmiInputs.addAll(HdmiInputs.list(service));
        inputsCard = new LinearLayout(service);
        inputsCard.setOrientation(LinearLayout.VERTICAL);
        inputsCard.setPadding(dp(22), dp(22), dp(22), dp(22));
        inputsCard.setBackgroundResource(R.drawable.bg_glass_card);
        TextView title = inputText(UiLanguage.text(R.string.ui_inputs,"Входы"), 30, Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                service.getResources().getDimension(R.dimen.glass_menu_title_text));
        SoftLight.type(title,700);
        inputsCard.addView(title);
        TextView subtitle = inputText(UiLanguage.text(R.string.ui_tv_hdmi_inputs,"HDMI этого телевизора"), 14, 0xFFD4E3F3);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(-1, -2);
        subtitleParams.topMargin = dp(3);
        subtitleParams.bottomMargin = dp(18);
        inputsCard.addView(subtitle, subtitleParams);
        inputsScroll = new EdgeScrollView(service);
        inputsScroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(service);
        list.setOrientation(LinearLayout.VERTICAL);
        inputsScroll.addView(list);
        inputsCard.addView(inputsScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        if (hdmiInputs.isEmpty()) {
            list.addView(inputText(UiLanguage.text(R.string.ui_this_tv_does_not_share,"Телевизор не открыл список HDMI для приложений."),
                    16, Color.WHITE));
        } else {
            for (int i = 0; i < hdmiInputs.size(); i++) {
                addInputRow(list, hdmiInputs.get(i).display(service), i);
            }
        }
        addInputRow(inputsCard, UiLanguage.text(R.string.ui_back,"Назад"), hdmiInputs.size());
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(dp(430), -1,
                Gravity.START | Gravity.TOP);
        root.addView(inputsCard, params);
        panel.setVisibility(View.GONE);
        selectedInput = HdmiInputs.initial(service, hdmiInputs);
        updateInputFocus();
        DiagnosticLog.add(service, "HDMI overlay opened; ports=" + hdmiInputs.size());
    }

    private void addInputRow(LinearLayout parent, String label, int index) {
        TextView row = inputText(label, 15, Color.WHITE);
        row.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                service.getResources().getDimension(R.dimen.glass_menu_row_text));
        row.setGravity(index==hdmiInputs.size() ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(16), 0);
        row.setMinHeight(service.getResources().getDimensionPixelSize(R.dimen.glass_menu_row_height));
        row.setOnClickListener(v -> { selectedInput = index; selectInput(); });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = service.getResources().getDimensionPixelSize(
                R.dimen.glass_menu_row_gap);
        parent.addView(row, params);
        inputRows.add(row);
    }

    private TextView inputText(String value, int size, int color) {
        TextView text = new TextView(service);
        text.setText(value);
        text.setTextSize(size);
        SoftLight.type(text,550);
        text.setTextColor(color);
        return text;
    }

    private void handleInputKey(int code) {
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_DPAD_LEFT) {
            closeInputs();
        } else if (code == KeyEvent.KEYCODE_DPAD_UP) {
            selectedInput = Math.max(0, selectedInput - 1);
            updateInputFocus();
        } else if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
            selectedInput = Math.min(inputRows.size() - 1, selectedInput + 1);
            updateInputFocus();
        } else if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
            selectInput();
        }
    }

    private void updateInputFocus() {
        for (int i = 0; i < inputRows.size(); i++)
            SoftLight.choice(inputRows.get(i),i==selectedInput);
        if (selectedInput < hdmiInputs.size() && inputsScroll != null) {
            reveal(inputsScroll, inputRows.get(selectedInput));
        }
    }

    private void selectInput() {
        if (selectedInput >= hdmiInputs.size()) {
            closeInputs();
            return;
        }
        String inputId = hdmiInputs.get(selectedInput).id;
        hide();
        ui.postDelayed(() -> service.openTimerItem(new Intent(service, InputSourceActivity.class)
                .putExtra(InputSourceActivity.EXTRA_INPUT_ID, inputId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                        | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)), 210);
    }

    private void closeInputs() {
        if (inputsCard != null && root != null) root.removeView(inputsCard);
        inputsCard = null;
        inputsScroll = null;
        hdmiInputs.clear();
        inputRows.clear();
        if (panel != null) panel.setVisibility(View.VISIBLE);
    }

    private int savedVolume() {
        return service.getSharedPreferences("haier_timers", 0).getInt("rivendell_volume", 30);
    }

    private void updateVideoValues() {
        SceneStore.timerLabels(service,root);
        int volume = savedVolume();
        ((TextView) root.findViewById(R.id.valueRivendell))
                .setText(volume == 0 ? UiLanguage.text(R.string.ui_off_64,"Выкл") : volume + "%");
    }

    private void previewRivendell() {
        int volume = savedVolume();
        hide();
        ui.postDelayed(() -> {
            Intent preview = SceneStore.wakePreview(service,volume);
            preview.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            service.openTimerItem(preview);
        }, 210);
    }

    private void openNative() {
        hide();
        ui.postDelayed(service::openHaierTimers, 210);
    }

    private void showVolumeChoices() {
        if (root == null) return;
        closeChoices();
        choiceCard = new LinearLayout(service);
        updateFocus();
        choiceCard.setOrientation(LinearLayout.VERTICAL);
        choiceCard.setPadding(dp(18), dp(18), dp(18), dp(14));
        choiceCard.setBackgroundResource(R.drawable.bg_glass_popup);
        TextView heading = new TextView(service);
        heading.setText(UiLanguage.text(R.string.ui_alarm_volume,"Громкость будильника"));
        TimerLook.heading(heading);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
        hp.bottomMargin = dp(14);
        choiceCard.addView(heading, hp);
        choiceScroll = new EdgeScrollView(service);
        choiceScroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(service);
        list.setOrientation(LinearLayout.VERTICAL);
        choiceRows = new TextView[VOLUMES.length + 1];
        for (int i = 0; i < VOLUMES.length; i++) {
            final int index = i;
            TextView row = new TextView(service);
            row.setText(VOLUMES[i] == 0 ? UiLanguage.text(R.string.ui_off_64,"Выкл") : VOLUMES[i] + "%");
            SoftLight.type(row,550);
            row.setTextColor(Color.WHITE);
            row.setTextSize(15);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), 0, dp(16), 0);
            row.setOnClickListener(v -> { selectedChoice = index; selectChoice(); });
            TimerLook.level(row,VOLUMES[i]);
            row.setMinHeight(dp(46));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.bottomMargin = dp(8);
            list.addView(row, rp);
            choiceRows[i] = row;
        }
        choiceScroll.addView(list);
        choiceCard.addView(choiceScroll, new LinearLayout.LayoutParams(-1, dp(270), 1));
        TextView back = new TextView(service);
        back.setText(UiLanguage.text(R.string.ui_back,"Назад"));
        SoftLight.type(back,550);
        back.setTextColor(Color.WHITE);
        back.setTextSize(14);
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(v -> closeChoices());
        back.setMinHeight(dp(38));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(100), -2);
        bp.gravity = Gravity.END;
        bp.topMargin = dp(9);
        choiceCard.addView(back, bp);
        choiceRows[VOLUMES.length] = back;
        TimerLook.place(root,panel,choiceCard);
        selectedChoice = 0;
        for (int i = 0; i < VOLUMES.length; i++)
            if (VOLUMES[i] == savedVolume()) selectedChoice = i;
        TimerLook.checked(choiceRows[selectedChoice]);
        updateChoiceFocus();
    }

    private void moveChoice(int step) {
        selectedChoice = Math.max(0, Math.min(choiceRows.length - 1, selectedChoice + step));
        updateChoiceFocus();
    }

    private void updateChoiceFocus() {
        if (choiceRows == null) return;
        for (int i = 0; i < choiceRows.length; i++)
            SoftLight.choice(choiceRows[i],i==selectedChoice);
        if (selectedChoice < VOLUMES.length) {
            reveal(choiceScroll, choiceRows[selectedChoice]);
        }
    }

    private void reveal(ScrollView scroll, View target) {
        scroll.post(() -> {
            if (scroll != inputsScroll && scroll != choiceScroll) return;
            int inset = Math.min(dp(100), Math.max(0, scroll.getHeight() - target.getHeight()));
            scroll.smoothScrollTo(0, Math.max(0, target.getTop() - inset));
        });
    }

    private void selectChoice() {
        if (selectedChoice == VOLUMES.length) {
            closeChoices();
            return;
        }
        int volume = VOLUMES[selectedChoice];
        closeChoices();
        service.getSharedPreferences("haier_timers", 0).edit()
                .putInt("rivendell_volume", volume).apply();
        updateVideoValues();
    }

    private void closeChoices() {
        boolean restore = choiceCard != null && root != null;
        if (restore) {
            root.removeView(choiceCard);
            panel.setVisibility(View.VISIBLE);
        }
        choiceCard = null;
        choiceScroll = null;
        choiceRows = null;
        if (restore && showing) updateFocus();
    }

    private void clock(int id,String modeKey,String timeKey) {
        String text=label(modeKey,timeKey);
        TimerLook.clock(root.findViewById(id),text,validClock(text));
    }

    private static boolean validClock(String time) {
        return time != null && time.matches("(?:[01][0-9]|2[0-3]):[0-5][0-9]");
    }

    private String label(String modeKey, String timeKey) {
        try {
            int mode = Settings.Global.getInt(service.getContentResolver(), modeKey, 0);
            if (mode == 0) return UiLanguage.text(R.string.ui_off_64,"Выкл");
            String time = Settings.Global.getString(service.getContentResolver(), timeKey);
            return validClock(time) ? time : UiLanguage.text(R.string.ui_on,"Вкл");
        } catch (RuntimeException error) {
            return "—";
        }
    }

    private void updateFocus() {
        for (int i = 0; i < rows.length; i++) {
            View row = rows[i];
            if (row == null) continue;
            boolean focused = choiceCard == null && i == selected;
            row.setActivated(focused);
            if (choiceCard!=null && i==selected)
                row.setBackground(SoftLight.plate(root.getContext(),0x1689e7da,10));
            else row.setBackgroundResource(focused ? R.drawable.timer_overlay_focus
                    : R.drawable.timer_overlay_idle);
        }
        ScrollView scroll = root == null ? null : root.findViewById(R.id.timerItemsScroll);
        if (scroll != null) {
            View target = rows[selected];
            scroll.post(() -> {
                if (scroll.isAttachedToWindow())
                    scroll.smoothScrollTo(0, Math.max(0,
                            target.getBottom() + dp(4) - scroll.getHeight()));
            });
        }
    }

    private void removeImmediately() {
        closeChoices();
        closeInputs();
        if (root != null) {
            try { windows.removeViewImmediate(root); } catch (RuntimeException ignored) { }
        }
        root = null;
        panel = null;
        controls = null;
        java.util.Arrays.fill(rows, null);
    }

    private int dp(float value) {
        return Math.round(value * service.getResources().getDisplayMetrics().density);
    }
}
