package tv.nature.home;

import android.content.Context;
import android.content.SharedPreferences;

final class ScreenSaverPrefs {
    static final String HOME_ONLY = "home_only";
    static final String EXCLUDE = "exclude.";
    static boolean homeOnly(Context c) { return get(c).getBoolean(HOME_ONLY,false); }
    static boolean excluded(Context c, String pkg) { return get(c).getBoolean(EXCLUDE+pkg,false); }
    static final int[] MINUTES = {0, 1, 5, 10, 15, 30, 60};
    static final int[] VOLUMES = {0, 10, 20, 30, 40, 50};

    private ScreenSaverPrefs() { }

    static SharedPreferences get(Context context) {
        return context.getSharedPreferences("screensaver", Context.MODE_PRIVATE);
    }

    static int minutes(Context context) { return get(context).getInt("minutes", 0); }
    static int volume(Context context) { return get(context).getInt("volume", 0); }

    static int next(int current, int[] choices) {
        for (int i = 0; i < choices.length; i++)
            if (choices[i] == current) return choices[(i + 1) % choices.length];
        return choices[0];
    }
}
