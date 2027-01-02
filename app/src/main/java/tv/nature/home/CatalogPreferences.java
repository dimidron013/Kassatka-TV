package tv.nature.home;

import android.content.SharedPreferences;

/** Catalog filtering only. A saved false explicitly restores a utility. */
final class CatalogPreferences {
    private static final String PREFIX = "catalog_hidden.";
    private final SharedPreferences preferences;

    CatalogPreferences(SharedPreferences preferences) {
        this.preferences = preferences;
    }

    boolean hidden(String pkg) { return hidden(pkg,null); }

    boolean hidden(String pkg, CharSequence label) {
        String key=PREFIX+pkg;
        if (preferences.contains(key)) return preferences.getBoolean(key,false);
        switch (pkg) {
            case "mediatek.factorymenu.ui":
            case "com.haier.tv.hmagicboard":
            case "com.haier.hkcfac":
            case "com.android.webview":
            case "com.google.android.webview":
            case "org.chromium.webview_shell":
            case "com.mediatek.engineermode":
            case "com.mediatek.factorymode":
            case "com.android.cts.verifier":
                return true;
            case "com.android.settings":
            case "com.android.tv.settings":
            case "com.android.vending":
                return false;
        }
        // OEM package names vary. Match the entire launcher label, never a
        // substring, package prefix or the generic Android system-app flag.
        if (label==null) return false;
        switch (label.toString().toLowerCase(java.util.Locale.ROOT).replace(" ","").replace("\u00a0","")) {
            case "webview":
            case "androidsystemwebview":
            case "disclaimercustomization":
            case "tvservice":
            case "factorymenu":
            case "factorytest":
            case "factorymode":
            case "engineeringmode":
            case "engineermode":
            case "hmagicboard":
            case "hkcfactoryat":
                return true;
            default: return false;
        }
    }

    void setHidden(String pkg, boolean hidden) {
        preferences.edit().putBoolean(PREFIX + pkg, hidden).apply();
    }
}
