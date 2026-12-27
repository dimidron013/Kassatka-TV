package tv.nature.home;

import android.util.Log;
import android.view.Choreographer;

/** Check the UI clock after the video surface starts. A recovery gets one
 * verification sample, never another recovery in the same visible session. */
final class WallpaperCadence implements Choreographer.FrameCallback {
    private final Runnable recover;
    private final boolean xiaomi;
    private long previous;
    private int count, late, atFifty;

    WallpaperCadence(boolean xiaomi, Runnable recover) {
        this.xiaomi = xiaomi;
        this.recover = recover;
    }

    static boolean isXiaomi(String model, int sdk) {
        return sdk == 28 && "MiTV-MSSP1".equalsIgnoreCase(model);
    }

    static boolean applies(String model, int sdk) {
        return isXiaomi(model, sdk)
                || (sdk == 34 && "Haier MatrixTV AEL".equalsIgnoreCase(model.replace('_', ' ')));
    }

    void start(boolean afterLaunch) {
        // On Haier the returning player already waited for the shelf. Another delay
        // can put decoder recovery in the middle of the first D-pad movement.
        Choreographer.getInstance().postFrameCallbackDelayed(this, afterLaunch && !xiaomi ? 0 : 350);
    }

    void cancel() { Choreographer.getInstance().removeFrameCallback(this); }

    @Override public void doFrame(long now) {
        if (previous != 0) {
            long delta = now - previous;
            if (delta > 18_500_000L) late++;
            if (delta >= 19_000_000L && delta <= 21_000_000L) atFifty++;
            if (++count == 12) {
                Log.d("KassatkaMotion", "Wallpaper " + (recover == null ? "recheck" : "check")
                        + " slow=" + late + " 50Hz=" + atFifty + "/" + count);
                if (recover != null && (xiaomi ? atFifty >= 10 : late >= 9)) recover.run();
                return;
            }
        }
        previous = now;
        Choreographer.getInstance().postFrameCallback(this);
    }
}
