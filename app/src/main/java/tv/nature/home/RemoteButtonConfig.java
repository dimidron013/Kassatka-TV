package tv.nature.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.InputDevice;
import android.view.KeyEvent;

final class RemoteButtonConfig {
    static final String DEFAULT = "default";
    static final String SYSTEM = "system";
    static final String HOME = "home";
    static final String TIMERS = "timers";

    private RemoteButtonConfig() { }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("remote_buttons", Context.MODE_PRIVATE);
    }

    static String key(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_HOME) return "home";
        InputDevice device = InputDevice.getDevice(event.getDeviceId());
        int vendor = device == null ? 0 : device.getVendorId();
        int product = device == null ? 0 : device.getProductId();
        return vendor + ":" + product + ":" + event.getKeyCode() + ":" + event.getScanCode();
    }

    static String action(Context context, String key) {
        return prefs(context).getString("action_" + key, DEFAULT);
    }

    static void setAction(Context context, String key, String action) {
        SharedPreferences.Editor change = prefs(context).edit();
        if (DEFAULT.equals(action)) change.remove("action_" + key);
        else change.putString("action_" + key, action);
        change.apply();
    }

    static boolean protectedKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
            case KeyEvent.KEYCODE_POWER:
                return true;
            default:
                return false;
        }
    }
}
