package tv.nature.home;

import android.content.SharedPreferences;

final class WallpaperOptions {
    static final String DIM = "wallpaper_dim";
    static final String MINUTES = "wallpaper_interval_minutes";
    static final int[] LEVELS = {0,10,20,30,40,50,60,70,80,90,100};
    // Keep the 3.91 behaviour until an interval is chosen, including parked video backgrounds.
    static final int LEGACY = -1;
    static final int[] INTERVALS = {LEGACY,0,1,5,10,15,30,60,180,360,1440};

    static int read(SharedPreferences prefs, String key) {
        int[] values = DIM.equals(key) ? LEVELS : INTERVALS;
        int stored = prefs.getInt(key, values[0]);
        for (int value : values) if (value == stored) return value;
        return values[0];
    }

    static int step(SharedPreferences prefs, String key, int delta, boolean wrap) {
        int[] values = DIM.equals(key) ? LEVELS : INTERVALS;
        int current = read(prefs, key);
        int i = 0;
        while (values[i] != current) i++;
        int next = i + delta;
        if (wrap && next == values.length) next = 0;
        if (next < 0 || next >= values.length) return current;
        SharedPreferences.Editor edit = prefs.edit().putInt(key, values[next]);
        if (MINUTES.equals(key)) edit.putLong("wallpaper_changed_at", System.currentTimeMillis());
        edit.apply();
        return values[next];
    }

    static String label(String key, int value) {
        if (DIM.equals(key)) return value + "%";
        if (value == LEGACY) return UiLanguage.text(R.string.ui_photo_30_min,"Фото · 30 мин");
        if (value == 0) return UiLanguage.text(R.string.ui_off_64,"Выкл");
        return value < 60 ? value + (" " + UiLanguage.text(R.string.ui_min,"мин")) : value / 60 + (" " + UiLanguage.text(R.string.ui_h,"ч"));
    }
}
