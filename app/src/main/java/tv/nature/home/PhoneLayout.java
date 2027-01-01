package tv.nature.home;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;

/** A narrow window on a TV is still a TV, even with a touch peripheral. */
final class PhoneLayout {
    private PhoneLayout() {}

    static boolean active(Context context) {
        Configuration c=context.getResources().getConfiguration();
        int mode=c.uiMode & Configuration.UI_MODE_TYPE_MASK;
        if (mode!=Configuration.UI_MODE_TYPE_NORMAL && mode!=Configuration.UI_MODE_TYPE_UNDEFINED) return false;
        if (c.smallestScreenWidthDp<=0 || c.smallestScreenWidthDp>=600
                || c.touchscreen!=Configuration.TOUCHSCREEN_FINGER) return false;
        PackageManager pm=context.getPackageManager();
        // A touch-enabled box can report normal UI mode and a small display.
        // The hardware feature does not need a SIM, a phone number or a permission.
        return pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
                && pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
                && !pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
                && !pm.hasSystemFeature("android.hardware.type.television");
    }

    static boolean portrait(Context context) {
        return context.getResources().getConfiguration().orientation==Configuration.ORIENTATION_PORTRAIT
                && active(context);
    }

    static int columns(int widthDp) {
        return Math.max(3,Math.min(8,(widthDp-24)/80));
    }
}
