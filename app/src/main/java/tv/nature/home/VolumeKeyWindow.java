package tv.nature.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;

/** Temporarily return key handling to the TV. Never synthesize a press or adjust audio. */
final class VolumeKeyWindow extends BroadcastReceiver {
    static final String ENABLED="system_volume_hold";
    static final String ACTION="android.media.VOLUME_CHANGED_ACTION";
    static final String STREAM="android.media.EXTRA_VOLUME_STREAM_TYPE";
    static final int QUIET_MS=1800, LIMIT_MS=12000, TEST_MS=60000;
    interface Filter {
        boolean busy();
        boolean request(boolean enabled);
    }
    private final Filter filter;
    private final Handler ui;
    private boolean registered,paused,testing;
    private long deadline;
    private final Runnable resume=this::restore;

    VolumeKeyWindow(Filter filter,Handler ui) {
        this.filter=filter;
        this.ui=ui;
    }

    static boolean enabled(Context context) {
        return RemoteButtonConfig.prefs(context).getBoolean(ENABLED,false);
    }

    void configure(Context context) {
        if (!enabled(context)) { close(context); return; }
        if (registered) return;
        IntentFilter events=new IntentFilter(ACTION);
        try {
            if (Build.VERSION.SDK_INT>=33) context.registerReceiver(this,events,Context.RECEIVER_NOT_EXPORTED);
            else context.registerReceiver(this,events);
            registered=true;
        } catch (RuntimeException unavailable) {
            Log.w("NatureTVKey","Volume signal unavailable");
        }
    }

    @Override public void onReceive(Context context,Intent intent) {
        if (!registered || !ACTION.equals(intent.getAction()) || testing
                || intent.getIntExtra(STREAM,-1)!=AudioManager.STREAM_MUSIC) return;
        onVolumeChange();
    }

    void onVolumeChange() {
        if (testing || filter.busy()) return;
        long now=SystemClock.uptimeMillis();
        if (!paused) {
            if (!filter.request(false)) return;
            paused=true;
            deadline=now+LIMIT_MS;
        }
        ui.removeCallbacks(resume);
        ui.postAtTime(resume,Math.min(now+QUIET_MS,deadline));
    }

    boolean startTest() {
        if (filter.busy() || (!paused && !filter.request(false))) return false;
        testing=paused=true;
        ui.removeCallbacks(resume);
        ui.postDelayed(resume,TEST_MS);
        return true;
    }

    boolean testing() { return testing; }

    void restore() {
        ui.removeCallbacks(resume);
        testing=false;
        if (!paused) return;
        if (filter.request(true)) paused=false;
        else ui.postDelayed(resume,1000);
    }

    void close(Context context) {
        if (registered) {
            registered=false;
            try { context.unregisterReceiver(this); } catch (IllegalArgumentException ignored) { }
        }
        restore();
    }

    void destroy(Context context) {
        close(context);
        ui.removeCallbacks(resume);
    }
}
