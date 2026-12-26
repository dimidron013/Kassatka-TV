package tv.nature.home;

import android.util.Log;
import android.view.Choreographer;

/** Some Haier handoffs from 25 fps broadcasts keep UI callbacks on a slow clock.
 * Sample only on entry, once per visible session, never in a retry loop. */
final class WallpaperCadence implements Choreographer.FrameCallback {
    private final Runnable recover;
    private long previous;
    private int count, late;

    WallpaperCadence(Runnable recover) { this.recover = recover; }

    static boolean applies(String model, int sdk) {
        return sdk == 34 && "Haier MatrixTV AEL".equalsIgnoreCase(model.replace('_', ' '));
    }

    void start() { Choreographer.getInstance().postFrameCallbackDelayed(this, 350); }

    void cancel() { Choreographer.getInstance().removeFrameCallback(this); }

    @Override public void doFrame(long now) {
        if (previous != 0) {
            if (now - previous > 18_500_000L) late++;
            if (++count == 12) {
                Log.d("KassatkaMotion", "Wallpaper slow frames " + late + "/" + count);
                if (late >= 9) recover.run();
                return;
            }
        }
        previous = now;
        Choreographer.getInstance().postFrameCallback(this);
    }
}
