package tv.nature.home;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Local, per-TV remote assignments. The accessibility service learns physical key events. */
public final class RemoteButtonsActivity extends LocalizedActivity {
    private static WeakReference<RemoteButtonsActivity> current = new WeakReference<>(null);
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean learning;
    private String capturedKey;
    private TextView status;
    private TextView serviceRow;
    private LinearLayout rows;
    private final Runnable timeout = () -> {
        learning = false;
        boolean connected = RemoteKeyService.isConnected();
        DiagnosticLog.add(this, "Button learning timed out; serviceConnected=" + connected);
        if (status != null) status.setText(connected
                ? UiLanguage.text(R.string.ui_android_received_no_key_tv,"Кнопка не пришла в Android. Прошивка ТВ может перехватывать её раньше службы.")
                : UiLanguage.text(R.string.ui_enable_remote_service_in_tv,"Служба кнопок не работает. Включите её в специальных возможностях ТВ."));
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(16), dp(22), dp(16));
        card.setBackgroundResource(R.drawable.bg_glass_card);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(dp(450), -1,
                Gravity.START | Gravity.TOP);
        cp.leftMargin = dp(30);
        cp.topMargin = dp(24);
        cp.bottomMargin = dp(24);
        root.addView(card, cp);
        setContentView(root);

        TextView title = text(UiLanguage.text(R.string.ui_remote_buttons,"Настройки пульта ТВ"), 25, Color.WHITE);
        title.setTypeface(null, Typeface.BOLD);
        card.addView(title);
        TextView hint = text(UiLanguage.text(R.string.ui_assignments_apply_only_to_this,"Назначения действуют только на этом ТВ"), 14, 0xFFD4E3F3);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
        hp.topMargin = dp(4);
        hp.bottomMargin = dp(4);
        card.addView(hint, hp);

        status = text("", 14, 0xFFD4E3F3);
        status.setPadding(0, 0, 0, dp(6));
        card.addView(status);
        row(card, UiLanguage.text(R.string.ui_learn_a_button,"Запомнить кнопку пульта"), this::startLearning, 34, 15, 4);
        serviceRow=row(card, "", this::openAccessibilitySettings, 34, 15, 4);
        row(card, UiLanguage.text(R.string.ui_open_tv_settings,"Открыть настройки ТВ"), this::openTvSettings, 34, 15, 4);
        ScrollView scroll = new MenuScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        card.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(0, dp(4), 0, dp(4));
        rows.setClipChildren(false);
        rows.setClipToPadding(false);
        scroll.addView(rows);
        row(card, getString(R.string.ui_back), this::finish, 34, 15, 4).setGravity(Gravity.CENTER);
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        current = new WeakReference<>(this);
        updateStatus();
    }

    @Override protected void onPause() {
        learning = false;
        ui.removeCallbacks(timeout);
        if (current.get() == this) current.clear();
        super.onPause();
    }

    private void updateStatus() {
        serviceRow.setText(getString(R.string.setup_home_status,getString(R.string.ui_remote_service_setup),
                HomeStatus.buttonsLabel(this)));
        String state=HomeStatus.buttons(this);
        if ("unknown".equals(state)) status.setText(R.string.ui_no_data);
        else if ("disabled".equals(state))
            status.setText(UiLanguage.text(R.string.ui_service_off_tv_settings_system,"Служба выключена. Настройки ТВ → Система / Настройки устройства")
                    + (" " + UiLanguage.text(R.string.ui_accessibility_kassatka_tv_remote_buttons,"→ Специальные возможности → Кассатка-ТВ: кнопки пульта.")));
        else if ("disconnected".equals(state))
            status.setText(UiLanguage.text(R.string.ui_service_allowed_but_stopped_check,"Служба разрешена, но не запущена. Проверьте её в специальных возможностях."));
        else status.setText(UiLanguage.text(R.string.ui_remote_service_running,"Служба кнопок работает"));
    }

    private void openAccessibilitySettings() {
        String maker = Build.MANUFACTURER.toLowerCase(java.util.Locale.ROOT);
        if (maker.contains("xiaomi") || maker.equals("mitv")) {
            openTvSettings();
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (RuntimeException error) {
            DiagnosticLog.add(this, "Accessibility settings unavailable: "
                    + error.getClass().getSimpleName());
            Toast.makeText(this, UiLanguage.text(R.string.ui_shortcut_unavailable_open_accessibility,"Прямой переход недоступен. Откройте специальные")
                    + (" " + UiLanguage.text(R.string.ui_in_tv_settings,"возможности в настройках ТВ.")), Toast.LENGTH_LONG).show();
            openTvSettings();
        }
    }

    private void openTvSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        } catch (RuntimeException error) {
            DiagnosticLog.add(this, "TV settings unavailable: "
                    + error.getClass().getSimpleName());
            status.setText(UiLanguage.text(R.string.ui_open_tv_settings_system_or,"Откройте настройки ТВ с пульта: Система / Настройки устройства")
                    + (" " + UiLanguage.text(R.string.ui_accessibility_kassatka_tv_remote_buttons,"→ Специальные возможности → Кассатка-ТВ: кнопки пульта.")));
        }
    }

    private void startLearning() {
        learning = false;
        ui.removeCallbacks(timeout);
        updateStatus();
        if (!RemoteKeyService.isEnabled(this) || !RemoteKeyService.isConnected()) {
            DiagnosticLog.add(this, "Button learning blocked; serviceEnabled="
                    + RemoteKeyService.isEnabled(this) + "; serviceConnected="
                    + RemoteKeyService.isConnected());
            return;
        }
        learning = true;
        status.setText(UiLanguage.text(R.string.ui_press_a_button_once_within,"Один раз нажмите нужную кнопку в течение 15 секунд."));
        ui.removeCallbacks(timeout);
        ui.postDelayed(timeout, 15000);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (captureKey(event)) return true;
        return super.dispatchKeyEvent(event);
    }

    static boolean captureKey(KeyEvent event) {
        RemoteButtonsActivity activity = current.get();
        if (activity == null) return false;
        if (event.getAction() == KeyEvent.ACTION_UP && activity.capturedKey != null) {
            boolean matched = activity.capturedKey.equals(RemoteButtonConfig.key(event));
            if (matched) activity.capturedKey = null;
            return matched;
        }
        if (!activity.learning || event.getAction() != KeyEvent.ACTION_DOWN) return false;
        if (RemoteButtonConfig.protectedKey(event.getKeyCode())) {
            activity.status.setText(UiLanguage.text(R.string.ui_protected_system_button_try_another,"Эта системная кнопка защищена. Нажмите другую."));
            return false;
        }
        if (event.getRepeatCount() != 0) return true;
        activity.learning = false;
        activity.ui.removeCallbacks(activity.timeout);
        String key = RemoteButtonConfig.key(event);
        activity.capturedKey = key;
        DiagnosticLog.add(activity, "Button learned; code=" + event.getKeyCode()
                + "; scan=" + event.getScanCode());
        String name = event.getKeyCode() == KeyEvent.KEYCODE_HOME ? "Home"
                : KeyEvent.keyCodeToString(event.getKeyCode());
        activity.getSharedPreferences("remote_buttons", MODE_PRIVATE).edit()
                .putString("label_" + key, name + (" " + UiLanguage.text(R.string.ui_key_code,"· код") + " ") + event.getKeyCode()
                        + ", scan " + event.getScanCode()).apply();
        activity.ui.post(() -> {
            activity.status.setText((UiLanguage.text(R.string.ui_button_saved,"Кнопка записана:") + " ") + name);
            activity.render();
            activity.chooseAction(key);
        });
        return true;
    }

    private void render() {
        rows.removeAllViews();
        Map<String, String> known = new HashMap<>();
        known.put("home", "Home");
        if ("Haier".equalsIgnoreCase(android.os.Build.MANUFACTURER)) {
            known.put("93:1:" + KeyEvent.KEYCODE_STEM_1 + ":165", "Netflix");
            known.put("93:1:129:240", "EVO");
            known.put("93:1:200:240", "WinK");
            known.put("93:1:250:240", "Okko");
            known.put("93:1:249:240", "PrimeVideo");
        }
        for (Map.Entry<String, ?> entry : RemoteButtonConfig.prefs(this).getAll().entrySet()) {
            if (entry.getKey().startsWith("label_")) {
                String key = entry.getKey().substring(6);
                if (!known.containsKey(key)) known.put(key, String.valueOf(entry.getValue()));
            }
        }
        List<String> keys = new ArrayList<>(known.keySet());
        Collections.sort(keys, (a, b) -> {
            if (a.equals("home")) return -1;
            if (b.equals("home")) return 1;
            return known.get(a).compareToIgnoreCase(known.get(b));
        });
        for (String key : keys) {
            String name = known.get(key);
            String action = RemoteButtonConfig.action(this, key);
            row(rows, name + "  →  " + actionLabel(key, action),
                    () -> chooseAction(key), 32, 15, 3).setTag(key);
        }
    }

    private String actionLabel(String key, String action) {
        if (RemoteButtonConfig.DEFAULT.equals(action)) {
            if (key.equals("home")) {
                String maker = android.os.Build.MANUFACTURER;
                return "Haier".equalsIgnoreCase(maker) || "Xiaomi".equalsIgnoreCase(maker)
                        || "MiTV".equalsIgnoreCase(maker)
                        ? UiLanguage.text(R.string.ui_kassatka_tv,"Кассатка-ТВ") : UiLanguage.text(R.string.ui_system_action,"Штатное действие");
            }
            if (key.endsWith(":" + KeyEvent.KEYCODE_STEM_1 + ":165")) return UiLanguage.text(R.string.ui_control_center,"Центр управления");
            if (key.endsWith(":129:240")) return UiLanguage.text(R.string.ui_tricolor,"Триколор");
            if (key.endsWith(":200:240")) return "Lampa";
            if (key.endsWith(":250:240")) return "Иви";
            if (key.endsWith(":249:240")) return "Emby";
            return UiLanguage.text(R.string.ui_system_action,"Штатное действие");
        }
        if (RemoteButtonConfig.SYSTEM.equals(action)) return UiLanguage.text(R.string.ui_system_action,"Штатное действие");
        if (RemoteButtonConfig.HOME.equals(action)) return UiLanguage.text(R.string.ui_kassatka_tv,"Кассатка-ТВ");
        if (RemoteButtonConfig.TIMERS.equals(action)) return UiLanguage.text(R.string.ui_control_center,"Центр управления");
        if (action.startsWith("app:")) {
            try {
                return getPackageManager().getApplicationLabel(getPackageManager()
                        .getApplicationInfo(action.substring(4), 0)).toString();
            } catch (Exception ignored) { return action.substring(4); }
        }
        return action;
    }

    private void chooseAction(String key) { chooseAction(key,false); }

    private void chooseAction(String key, boolean focusApps) {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(22), dp(22), dp(22));
        card.setBackgroundResource(R.drawable.bg_glass_popup);
        TextView title = text(UiLanguage.text(R.string.ui_assign_action,"Назначить действие"), 23, Color.WHITE);
        title.setTypeface(null, Typeface.BOLD);
        card.addView(title);
        LinearLayout options = new LinearLayout(this);
        options.setOrientation(LinearLayout.VERTICAL);
        options.setPadding(0, dp(12), 0, 0);
        card.addView(options);
        choice(options, UiLanguage.text(R.string.ui_current_default,"Как сейчас (по умолчанию)"), key, RemoteButtonConfig.DEFAULT, dialog);
        choice(options, UiLanguage.text(R.string.ui_original_button_action,"Штатное действие кнопки"), key, RemoteButtonConfig.SYSTEM, dialog);
        choice(options, UiLanguage.text(R.string.ui_open_kassatka_tv,"Открыть Кассатка-ТВ"), key, RemoteButtonConfig.HOME, dialog);
        choice(options, UiLanguage.text(R.string.ui_control_center,"Центр управления"), key, RemoteButtonConfig.TIMERS, dialog);
        TextView choose = row(options, UiLanguage.text(R.string.ui_choose_app,"Выбрать приложение…"), () -> {
            dialog.dismiss();
            chooseApp(key);
        });
        row(card, getString(R.string.ui_back), dialog::dismiss).setGravity(Gravity.CENTER);
        showSideDialog(dialog, card, false);
        if (focusApps) choose.requestFocus();
    }

    private void chooseApp(String key) {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(22), dp(22), dp(22));
        card.setBackgroundResource(R.drawable.bg_glass_popup);
        TextView title = text(UiLanguage.text(R.string.ui_choose_app_153,"Выбрать приложение"), 23, Color.WHITE);
        title.setTypeface(null, Typeface.BOLD);
        card.addView(title);
        ScrollView scroll = new MenuScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        card.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout options = new LinearLayout(this);
        options.setOrientation(LinearLayout.VERTICAL);
        options.setPadding(0, dp(12), 0, 0);
        scroll.addView(options);
        Map<String, String> launches = new HashMap<>();
        for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER,
                Intent.CATEGORY_LAUNCHER}) {
            Intent query = new Intent(Intent.ACTION_MAIN).addCategory(category);
            for (ResolveInfo info : getPackageManager().queryIntentActivities(query, 0)) {
                String pkg = info.activityInfo.packageName;
                if (!pkg.equals(getPackageName())) launches.put(pkg,
                        info.loadLabel(getPackageManager()).toString());
            }
        }
        List<String> packages = new ArrayList<>(launches.keySet());
        Collections.sort(packages, (a, b) -> launches.get(a).compareToIgnoreCase(launches.get(b)));
        for (String pkg : packages)
            choice(options, launches.get(pkg), key, "app:" + pkg, dialog);
        dialog.setOnCancelListener(d -> {
            if (!isFinishing() && !isDestroyed()) chooseAction(key,true);
        });
        row(card, getString(R.string.ui_back), dialog::cancel).setGravity(Gravity.CENTER);
        showSideDialog(dialog, card, true);
    }

    private void showSideDialog(Dialog dialog, LinearLayout card, boolean fullHeight) {
        dialog.setContentView(card);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setWindowAnimations(R.style.GlassSideMotion);
            window.setLayout(dp(430), fullHeight ? -1 : -2);
            window.setGravity(Gravity.RIGHT | Gravity.TOP);
        }
        dialog.show();
        if (window != null) {
            window.setLayout(dp(430), fullHeight ? -1 : -2);
            WindowManager.LayoutParams p = window.getAttributes();
            p.gravity = Gravity.RIGHT | Gravity.TOP;
            p.y = dp(24);
            p.height = fullHeight ? getResources().getDisplayMetrics().heightPixels - dp(48)
                    : WindowManager.LayoutParams.WRAP_CONTENT;
            window.setAttributes(p);
        }
    }

    private void choice(LinearLayout parent, String label, String key, String action, Dialog dialog) {
        row(parent, label, () -> {
            RemoteButtonConfig.setAction(this, key, action);
            dialog.dismiss();
            render();
            View selected = rows.findViewWithTag(key);
            if (selected != null) selected.requestFocus();
            status.setText(UiLanguage.text(R.string.ui_assignment_saved,"Назначение сохранено"));
        });
    }

    private TextView row(LinearLayout parent, String label, Runnable click) {
        return row(parent, label, click, 46, 15, 8);
    }

    private TextView row(LinearLayout parent, String label, Runnable click,
                         int heightDp, int textSp, int marginDp) {
        TextView view = text(label, textSp, Color.WHITE);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setPadding(dp(16), 0, dp(16), 0);
        view.setSingleLine(true);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        view.setFocusable(true);
        view.setClickable(true);
        view.setBackgroundResource(R.drawable.selector_timer_item);
        view.setOnClickListener(v -> click.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(heightDp));
        p.bottomMargin = dp(marginDp);
        parent.addView(view, p);
        return view;
    }

    private TextView text(String value, int size, int color) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        return text;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
