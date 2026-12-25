package tv.nature.home;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.PowerManager;
import java.util.Locale;

/** Evaluated at idle timeout. No channel names, titles or window text are collected. */
final class IdleSaver {
    static final String ORIGIN="tv.nature.home.extra.IDLE_ORIGIN";

    static Intent intent(Context c,String origin) {
        return new Intent(c,WakeVideoActivity.class)
                .putExtra(WakeVideoActivity.EXTRA_SCREENSAVER,true)
                .putExtra(ORIGIN,origin)
                .putExtra("wake_video_volume",ScreenSaverPrefs.volume(c));
    }

    static boolean blockedByPlayback(Context c, boolean home) {
        PowerManager power=c.getSystemService(PowerManager.class);
        AudioManager audio=c.getSystemService(AudioManager.class);
        try {
            // Haier lists the silent video wallpaper as an active player on Home.
            // Keep the music check everywhere, and guard other apps even when muted.
            return power==null || !power.isInteractive() || audio==null || audio.isMusicActive()
                    || (!home && !audio.getActivePlaybackConfigurations().isEmpty());
        } catch (RuntimeException unavailable) {
            return true;
        }
    }

    static boolean tvSource(String pkg,String screen,CharSequence label) {
        String id=(pkg+" "+screen).toLowerCase(Locale.ROOT);
        if (pkg.equals("com.android.tv") || pkg.equals("com.google.android.tv")
                || pkg.equals("com.google.android.tv.inputplayer")
                || id.contains("livetv") || id.contains("live.tv") || id.contains("live_tv")
                || id.contains("hdmi") || id.contains("passthroughplayer")
                || id.contains("tvinput") || id.contains("tvcenter")) return true;
        if (label==null) return false;
        String name=label.toString().toLowerCase(Locale.ROOT).replaceAll("[\\s._-]","");
        return name.contains("livetv") || name.startsWith("hdmi") || name.equals("тв")
                || name.equals("tv") || name.contains("эфирноетв") || name.equals("телевидение");
    }

    static String blockReason(Context c,String window,boolean home) {
        if (InputSourceActivity.showing()) return "hdmi";
        if (home) return null;
        if (ScreenSaverPrefs.homeOnly(c)) return "home-only";
        int separator=window==null ? -1 : window.indexOf('/');
        if (separator<=0) return "unknown";
        String pkg=window.substring(0,separator);
        String screen=window.substring(separator+1);
        if (pkg.equals("com.google.android.apps.tv.dreamx") || screen.endsWith(".DreamActivity"))
            return "dream";
        if (pkg.equals(c.getPackageName())) return "panel";
        if (ScreenSaverPrefs.excluded(c,pkg)) return "excluded";
        if (tvSource(pkg,screen,null)) return "tv-input";
        // A system overlay or an unrecognised input window is not evidence of an idle app.
        PackageManager pm=c.getPackageManager();
        try {
            if (tvSource(pkg,screen,pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)))) return "tv-input";
            Intent launch=pm.getLeanbackLaunchIntentForPackage(pkg);
            if (launch==null) launch=pm.getLaunchIntentForPackage(pkg);
            if (launch==null || launch.getComponent()==null) return "unknown";
            android.content.pm.ActivityInfo activity=pm.getActivityInfo(launch.getComponent(),0);
            if (tvSource(pkg,activity.name,activity.loadLabel(pm))) return "tv-input";
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            return "unknown";
        }
        return null;
    }
}
