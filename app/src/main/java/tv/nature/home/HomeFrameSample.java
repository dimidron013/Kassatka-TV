package tv.nature.home;

import android.os.Handler;
import android.view.FrameMetrics;
import android.view.Window;

/** Measure Home's rendered frame cadence only during focus and launch animations.
 * Missed refresh periods are estimates. Lost listener callbacks break the series. */
final class HomeFrameSample {
    static final class Series {
        long previous,intervals,nanos,missed,lost;
        void frame(long vsync,int lost,long period) {
            this.lost+=lost;
            long delta=vsync-previous;
            if (previous>0 && lost==0 && period>0 && delta>0 && delta<1_000_000_000L) {
                intervals++;
                nanos+=delta;
                missed+=Math.max(0,(delta+period/2)/period-1);
            }
            previous=vsync;
        }
    }

    private final Window window;
    private final Handler ui;
    private final UsageStats stats;
    private final MotionDiagnostics diagnostics;
    private final Runnable finish=this::stop;
    private Burst active;

    HomeFrameSample(Window window,Handler ui,UsageStats stats,MotionDiagnostics diagnostics) {
        this.window=window;
        this.ui=ui;
        this.stats=stats;
        this.diagnostics=diagnostics;
    }

    // One listener per burst. A late callback cannot pollute the next animation.
    private static final class Burst implements Window.OnFrameMetricsAvailableListener {
        final Series series=new Series();
        final long period;
        final boolean launch;
        boolean closed;

        Burst(float hz,boolean launch) {
            this.launch=launch;
            period=Math.round(1_000_000_000d/hz);
        }

        @Override public void onFrameMetricsAvailable(Window w,FrameMetrics data,int lost) {
            if (!closed) series.frame(data.getMetric(FrameMetrics.VSYNC_TIMESTAMP),lost,period);
        }
    }

    void sample(int durationMs,boolean launch) {
        if (active!=null && active.launch!=launch) stop();
        if (active==null) {
            try {
                float hz=window.getDecorView().getDisplay().getRefreshRate();
                if (!(hz>=20 && hz<=240)) return;
                Burst burst=new Burst(hz,launch);
                window.addOnFrameMetricsAvailableListener(burst,MotionDiagnostics.worker());
                active=burst;
            } catch (RuntimeException unavailable) { return; }
        }
        ui.removeCallbacks(finish);
        ui.postDelayed(finish,durationMs+32L);
    }

    void cancelJump() {
        if (active!=null && active.launch) finish(false);
    }

    void stop() { finish(true); }

    private void finish(boolean keep) {
        if (active==null) return;
        ui.removeCallbacks(finish);
        Burst done=active;
        active=null;
        try { window.removeOnFrameMetricsAvailableListener(done); }
        catch (RuntimeException ignored) {}
        MotionDiagnostics.worker().post(()->{
            done.closed=true;
            if (!keep) return;
            Series s=done.series;
            stats.frames(s.intervals,s.nanos/1000,s.missed);
            stats.animation(done.launch,s);
            diagnostics.frames(done.launch,s);
        });
    }
}
