package tv.nature.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

/** Local, bounded diagnostics. Never include a target package, title or key contents. */
final class MotionDiagnostics {
    private static final class Writer {
        static final Handler handler;
        static {
            HandlerThread thread=new HandlerThread("HomeMetrics");
            thread.start();
            handler=new Handler(thread.getLooper());
        }
    }

    static Handler worker() { return Writer.handler; }

    static String device() {
        return "TV model="+DiagnosticReport.device(Build.MANUFACTURER,40)+" "
                +DiagnosticReport.device(Build.MODEL,64);
    }

    private static String lastConfig;
    private static long lastStall=-1, lastFocus=-1;
    private final Context app;
    private final Handler ui;
    private long due;
    private final Runnable probe=this::pulse;
    private long click=-1,dispatch=-1;
    private String source;

    MotionDiagnostics(Context context,Handler ui) {
        app=context.getApplicationContext();
        this.ui=ui;
    }

    static String modeName(int mode) {
        return mode==TvMotion.ALWAYS?"always":mode==TvMotion.OFF?"off":"system";
    }

    static float scale(Context app) {
        try {
            float value=Settings.Global.getFloat(app.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE,1f);
            if (value>=0 && value<=100) return value;
        } catch (RuntimeException ignored) {}
        return -1;
    }

    void resume(int mode) {
        boolean enabled=ValueAnimator.areAnimatorsEnabled();
        worker().post(()->{
            String config="Motion mode="+modeName(mode)+" android="+enabled+" scale="+scale(app);
            if (!config.equals(lastConfig)) {
                lastConfig=config;
                write(config);
            }
        });
        schedule();
    }

    private void schedule() {
        due=SystemClock.uptimeMillis()+500;
        ui.postAtTime(probe,due);
    }

    private void pulse() {
        checkDelay();
        schedule();
    }

    private void checkDelay() {
        long delay=SystemClock.uptimeMillis()-due;
        if (delay>=250) worker().post(()->{
            long now=SystemClock.uptimeMillis();
            if (lastStall>=0 && now-lastStall<5000) return;
            lastStall=now;
            ExitContext.late(delay);
            write("UI stall delayMs="+delay);
        });
    }

    void begin(boolean home,String path) {
        ExitContext.begin("launch");
        source=(home?"home":"catalog")+" path="+path;
        click=SystemClock.uptimeMillis();
        dispatch=-1;
    }

    void launching() { dispatch=SystemClock.uptimeMillis(); }

    void launched(boolean ok) {
        long now=SystemClock.uptimeMillis();
        ExitContext.sent("launch",ok);
        report("Launch "+source+" result="+(ok?"sent":"failed")
                +" toIntentMs="+(dispatch-click)+" callMs="+(now-dispatch));
        click=-1;
        if (!ok) dispatch=-1;
    }

    void cancel() {
        if (click>=0) ExitContext.finish("launch","cancel");
        if (click>=0) report("Launch "+source+" result=cancelled elapsedMs="+(SystemClock.uptimeMillis()-click));
        click=-1;
    }

    void pause() {
        ui.removeCallbacks(probe);
        checkDelay();
        if (dispatch>=0) report("Launch toPauseMs="+(SystemClock.uptimeMillis()-dispatch));
        dispatch=-1;
    }

    private void report(String text) { worker().post(()->write(text)); }

    // Called on the same thread that receives frame metrics.
    void frames(boolean launch,HomeFrameSample.Series s) {
        if (s.intervals<2) return;
        long now=SystemClock.uptimeMillis();
        if (!launch && lastFocus>=0 && now-lastFocus<10_000) return;
        if (!launch) lastFocus=now;
        write("Frames "+(launch?"jump":"focus")+" fps="+Math.round(s.intervals*1e9/s.nanos)
                +" intervals="+s.intervals+" missed="+s.missed+" lost="+s.lost);
    }

    private void write(String text) {
        DiagnosticLog.add(app,text);
        Log.i("KassatkaMotion",text);
    }
}
