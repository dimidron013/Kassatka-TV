package tv.nature.home;

import android.content.SharedPreferences;

/** Catalog filtering only. A saved false explicitly restores a factory utility. */
final class CatalogPreferences {
    private static final String PREFIX = "catalog_hidden.";
    private final SharedPreferences preferences;

    CatalogPreferences(SharedPreferences preferences) {
        this.preferences = preferences;
    }

    boolean hidden(String pkg) {
        boolean factory = "mediatek.factorymenu.ui".equals(pkg)
                || "com.haier.tv.hmagicboard".equals(pkg)
                || "com.haier.hkcfac".equals(pkg);
        return preferences.getBoolean(PREFIX + pkg, factory);
    }

    void setHidden(String pkg, boolean hidden) {
        preferences.edit().putBoolean(PREFIX + pkg, hidden).apply();
    }
}
