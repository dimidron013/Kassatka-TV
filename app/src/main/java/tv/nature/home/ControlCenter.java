package tv.nature.home;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

/** Shared by the two non-focusable overlays and the ordinary Activity fallback. */
final class ControlCenter {
    private static final String[][] ACTIONS = {
        {Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS},
        {Settings.ACTION_BLUETOOTH_SETTINGS, "com.google.android.intent.action.CONNECT_INPUT"},
        {"com.android.tv.action.VIEW_SOUND_SETTINGS", Settings.ACTION_SOUND_SETTINGS},
        {Settings.ACTION_SETTINGS}
    };
    private final Context context;
    private final Runnable close;
    private final View timers, devices;
    private final TextView timerTab, deviceTab;
    private final View[] rows;
    private final boolean overlay;
    private View previous;
    private int selected;

    ControlCenter(View root, boolean overlay, Runnable close) {
        this.context = root.getContext();
        this.overlay = overlay;
        this.close = close;
        timers = root.findViewById(R.id.timerItemsScroll);
        devices = root.findViewById(R.id.deviceItems);
        timerTab = root.findViewById(R.id.timerTab);
        deviceTab = root.findViewById(R.id.deviceTab);
        rows = new View[]{root.findViewById(R.id.networkRow), root.findViewById(R.id.bluetoothRow),
                root.findViewById(R.id.soundRow), root.findViewById(R.id.androidRow)};
        for (int i = 0; i < rows.length; i++) {
            int index = i;
            rows[i].setOnClickListener(v -> open(index));
        }
        timerTab.setOnClickListener(v -> switchTab(false));
        deviceTab.setOnClickListener(v -> switchTab(true));
        renderTabs(false);
    }

    private void renderTabs(boolean quick) {
        timerTab.setText(quick ? UiLanguage.text(R.string.ui_timers,"←  Таймер") : UiLanguage.text(R.string.ui_timers_3,"Таймер"));
        deviceTab.setText(quick ? UiLanguage.text(R.string.ui_quick_settings,"Быстрые настройки") : UiLanguage.text(R.string.ui_quick_settings_5,"Быстрые настройки  →"));
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(10 * context.getResources().getDisplayMetrics().density);
        pill.setColor(SoftLight.MINT);
        timerTab.setBackground(quick ? null : pill);
        deviceTab.setBackground(quick ? pill : null);
        timerTab.setTextColor(quick ? SoftLight.SOFT : SoftLight.INK);
        deviceTab.setTextColor(quick ? SoftLight.INK : SoftLight.SOFT);
    }

    private void switchTab(boolean quick) {
        if (quick == isQuick()) return;
        if (quick) previous = timers.findFocus();
        timers.setVisibility(quick ? View.GONE : View.VISIBLE);
        devices.setVisibility(quick ? View.VISIBLE : View.GONE);
        renderTabs(quick);
        if (quick) {
            select(0);
            refreshStatus();
        } else {
            devices.removeCallbacks(refresh);
            if (!overlay && previous != null) previous.requestFocus();
        }
    }

    private boolean isQuick() { return devices.getVisibility() == View.VISIBLE; }

    private void select(int index) {
        selected = Math.max(0, Math.min(rows.length - 1, index));
        if (!overlay) {
            rows[selected].requestFocus();
            return;
        }
        for (int i = 0; i < rows.length; i++) {
            rows[i].setActivated(i == selected);
            rows[i].setBackgroundResource(i == selected ? R.drawable.timer_overlay_focus
                    : R.drawable.timer_overlay_idle);
        }
    }

    boolean handleKey(int key) {
        if (key == KeyEvent.KEYCODE_DPAD_RIGHT) {
            switchTab(true);
            return true;
        }
        if (!isQuick()) return false;
        if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_BACK) {
            switchTab(false);
            return true;
        }
        if (!overlay) return false;
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_DOWN: select(selected + 1); break;
            case KeyEvent.KEYCODE_DPAD_UP: select(selected - 1); break;
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_DPAD_CENTER: open(selected); break;
            default: return false;
        }
        return true;
    }

    private final Runnable refresh = this::refreshStatus;

    private void refreshStatus() {
        if (!isQuick()) return;
        TextView network = devices.findViewById(R.id.networkStatus);
        TextView sound = devices.findViewById(R.id.soundStatus);
        try {
            ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
            NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
            network.setText(caps == null ? UiLanguage.text(R.string.ui_offline,"Нет подключения") :
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? UiLanguage.text(R.string.ui_ethernet,"Кабель") :
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "Wi-Fi" : UiLanguage.text(R.string.ui_connected,"Подключено"));
        } catch (RuntimeException unavailable) { network.setText("→"); }
        try {
            AudioManager audio = context.getSystemService(AudioManager.class);
            int stream = AudioManager.STREAM_MUSIC;
            sound.setText(audio.isStreamMute(stream) ? UiLanguage.text(R.string.ui_muted,"Без звука") :
                    audio.getStreamVolume(stream) + (" " + UiLanguage.text(R.string.ui_of,"из") + " ") + audio.getStreamMaxVolume(stream));
        } catch (RuntimeException unavailable) { sound.setText("→"); }
        if (devices.isShown()) devices.postDelayed(refresh, 2000);
    }

    private void open(int index) {
        open(context,index,overlay,close);
    }

    static boolean open(Context context,int index,boolean overlay,Runnable close) {
        for (String action : ACTIONS[index]) {
            Intent intent = new Intent(action);
            if (overlay) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                context.startActivity(intent);
                close.run();
                return true;
            } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
                // Older TV firmwares often only register the TV-specific action.
            }
        }
        Toast.makeText(context, UiLanguage.text(R.string.ui_unavailable_open_android_settings,"Раздел недоступен. Откройте настройки Android."), Toast.LENGTH_SHORT).show();
        return false;
    }
}
