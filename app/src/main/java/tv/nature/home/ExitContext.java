package tv.nature.home;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.content.ComponentCallbacks2;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Debug;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import org.json.JSONException;
import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import tv.nature.home.ExitTrail.Key;

/** Collect state transitions without retaining activities, intents or media identifiers. */
final class ExitContext implements Application.ActivityLifecycleCallbacks, ComponentCallbacks2 {
    private static volatile ExitContext active;
    private final Application app;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExitTrail trail=new ExitTrail();
    private final AtomicBoolean queued=new AtomicBoolean(),sampling=new AtomicBoolean();
    private final Executor writer,memory;
    private final Consumer<JSONObject> output;
    private final ScheduledThreadPoolExecutor timer=IdleWorkers.timer();
    private final ExitWatch watch=new ExitWatch(this::delay);
    private ScheduledFuture<?> pulse;
    private ScheduledFuture<?> background;
    private volatile BackgroundSamples interval;
    private final RemoteSamples keys=new RemoteSamples();
    private Runnable pending;
    private volatile long lastSample=-1;
    private WeakReference<Activity> current=new WeakReference<>(null);
    private boolean awake=true,focused,serviceConnected;
    private String screen="other",state="unknown",action;
    private volatile String lastAction=" action=unknown phase=unknown";
    private String stalledAction=lastAction;
    private long startMs,startUptime;

    private ExitContext(Application app,Executor writer,Executor memory,Consumer<JSONObject> output) {
        this.app=app;
        this.writer=writer;
        this.memory=memory;
        this.output=output;
    }

    static void install(Application app) {
        install(app,IdleWorkers.pool(1),IdleWorkers.pool(1),ExitJournal::context);
    }

    static ExitContext install(Application app,Executor writer,Executor memory,Consumer<JSONObject> output) {
        if (active!=null) return active;
        ExitContext context=new ExitContext(app,writer,memory,output);
        app.registerActivityLifecycleCallbacks(context);
        app.registerComponentCallbacks(context);
        active=context;
        context.sample(false);
        return context;
    }

    static String render(JSONObject data,long endTime) {return ExitTrail.render(data,endTime);}

    private void update(Key key,String value) {
        if (trail.put(key,System.currentTimeMillis(),value)) save();
    }

    private void save() {
        if (queued.compareAndSet(false,true)) writer.execute(()->{
            queued.set(false);
            try { output.accept(trail.snapshot()); }
            catch (JSONException | RuntimeException ignored) { }
        });
    }

    private static void record(Key key,String value) {
        ExitContext context=active;
        if (context!=null) context.update(key,value);
    }

    static void home(String role,String resolved,String service) {
        record(Key.home,"role="+role+" resolved="+resolved+" buttons="+service);
    }
    static void service(boolean connected) {
        ExitContext context=active;
        if (context==null) return;
        context.update(Key.service,connected?"service=connected":"service=disconnected");
        context.serviceConnected=connected;
        context.scheduleBackground();
    }

    // Measure delivery and execution separately. Do not retain key codes, targets or input.
    static void remote(long event,long received,long finished) {
        ExitContext context=active;
        if (context==null || event<=0 || received<event || finished<received) return;
        long queue=received-event, duration=finished-received;
        boolean slow=queue+duration>=250;
        if (context.keys.add(queue,duration,slow)) {
            context.timer.schedule(()->context.update(Key.remote,context.keys.summary()),2,TimeUnit.SECONDS);
        }
        if (slow) context.update(Key.slowKey,"remoteDelay queueMs="+queue+" handleMs="+duration);
    }

    private static final class RemoteSamples {
        private int count,slow;
        private long queue,handle;
        private boolean scheduled;

        synchronized boolean add(long wait,long duration,boolean late) {
            count++;
            if (late) slow++;
            queue=Math.max(queue,wait);
            handle=Math.max(handle,duration);
            if (scheduled) return false;
            scheduled=true;
            return true;
        }

        synchronized String summary() {
            scheduled=false;
            return "remoteSamples="+count+" maxQueueMs="+queue+" maxHandleMs="+handle+" slow="+slow;
        }
    }
    static void stock() {record(Key.stock,"stockHome=appeared");}
    static void late(long delay) {record(Key.late,"latePulseMs="+delay);}
    static void player(String phase,boolean surface,boolean frame,int http,int error) {
        record(Key.player,"iptv="+phase+" output="+(surface?"surface":"texture")+" frame="+frame
                +" http="+(http>=100 && http<=599?http:0)+" errorCode="+(error>0 && error<=99999?error:0));
    }

    static void begin(String name) {
        ExitContext context=active;
        if (context==null) return;
        context.action=name;
        context.lastAction=" action="+name+" phase=begin";
        context.startMs=System.currentTimeMillis();
        context.startUptime=SystemClock.uptimeMillis();
        context.update(Key.action,"action="+name+" phase=begin startMs="+context.startMs);
        context.sample(false);
    }

    static void sent(String name,boolean success) {
        finish(name,success?"end":"error",success?" result=sent":" result=failed");
    }
    static void finish(String name,String phase) {finish(name,phase,"");}

    private static void finish(String name,String phase,String result) {
        ExitContext context=active;
        if (context==null || !name.equals(context.action)) return;
        long duration=SystemClock.uptimeMillis()-context.startUptime;
        context.lastAction=" action="+name+" phase="+phase;
        context.update(Key.action,"action="+name+" phase="+phase+" startMs="+context.startMs
                +" durationMs="+duration+result);
        context.action=null;
    }

    static void power(boolean wake) {
        ExitContext context=active;
        if (context==null) return;
        context.awake=wake;
        context.update(Key.power,wake?"power=wake":"power=sleep");
        context.lifecycle(context.state);
    }

    static void window(boolean focused) {
        ExitContext context=active;
        if (context==null || !(context.current.get() instanceof MainActivity)) return;
        context.focused=focused;
        if (focused) context.update(Key.returned,"homeWindow=focused");
        context.visibility();
    }

    static void screen(String value) {
        ExitContext context=active;
        if (context==null || !"resumed".equals(context.state) || !(context.current.get() instanceof MainActivity)) return;
        context.screen=value;
        context.visibility();
    }

    private void visibility() {
        if ("unknown".equals(state)) return;
        boolean visible=awake && focused && "home".equals(screen) && "resumed".equals(state);
        update(Key.ui,"screen="+screen+" state="+state+" homeVisible="+visible);
    }

    @Override public void onActivityResumed(Activity activity) {
        current=new WeakReference<>(activity);
        focused=activity.hasWindowFocus();
        if (activity instanceof MainActivity) screen=((MainActivity)activity).diagnosticScreen();
        else if (activity instanceof IptvSettingsActivity) screen="iptv";
        else if (activity instanceof DiagnosticsActivity) screen="diagnostics";
        else if (activity instanceof WakeVideoActivity) screen="screensaver";
        else if (activity instanceof LocalizedActivity) screen="settings";
        else screen="other";
        lifecycle("resumed");
        sample(false);
    }

    @Override public void onActivityPaused(Activity a) {if (current.get()==a) lifecycle("paused");}
    @Override public void onActivityStopped(Activity a) {if (current.get()==a) lifecycle("stopped");}
    @Override public void onActivityDestroyed(Activity a) {
        if (current.get()==a) {lifecycle("destroyed");current.clear();}
    }
    @Override public void onActivityCreated(Activity a,Bundle b) {}
    @Override public void onActivityStarted(Activity a) {}
    @Override public void onActivitySaveInstanceState(Activity a,Bundle b) {}

    private void lifecycle(String next) {
        state=next;
        visibility();
        scheduleBackground();
        synchronized (watch) {
            if (pulse!=null) pulse.cancel(false);
            pulse=null;
            discardPing();
            watch.reset();
            if (awake && "resumed".equals(next)) {
                pulse=timer.scheduleWithFixedDelay(this::tick,0,1000,TimeUnit.MILLISECONDS);
            }
        }
    }

    // No wake locks. A stop followed by destroy is one continuous background interval.
    private void scheduleBackground() {
        boolean hidden="stopped".equals(state) || "destroyed".equals(state) ||
                ("unknown".equals(state) && serviceConnected);
        if (!awake || !hidden) {
            interval=null;
            if (background!=null) background.cancel(false);
            background=null;
        } else if (background==null) {
            BackgroundSamples current=new BackgroundSamples();
            interval=current;
            background=timer.scheduleWithFixedDelay(()->sample(false,current),30,60,TimeUnit.SECONDS);
        }
    }

    static final class BackgroundSamples {
        private long minAvailable=Long.MAX_VALUE,peak;
        private int count;

        String add(long available,long pss) {
            minAvailable=Math.min(minAvailable,Math.max(0,available)/1048576);
            peak=Math.max(peak,pss);
            return "bgSamples="+(++count)+" pssKb="+Math.max(0,pss)+" peakPssKb="+peak+" minAvailMb="+minAvailable;
        }
    }

    private void discardPing() {
        if (pending!=null) ui.removeCallbacks(pending);
        pending=null;
    }

    private static boolean debugging() {return Debug.isDebuggerConnected() || Debug.waitingForDebugger();}

    private void tick() {
        boolean allowed;
        try {
            PowerManager power=app.getSystemService(PowerManager.class);
            allowed=power!=null && power.isInteractive() && !debugging();
        } catch (RuntimeException unavailable) { allowed=false; }
        synchronized (watch) {
            if (pulse==null) return;
            if (!allowed) discardPing();
            if (!watch.pulse(SystemClock.uptimeMillis(),SystemClock.elapsedRealtime(),allowed)) return;
            discardPing();
            pending=new Runnable() {
                @Override public void run() {
                    synchronized (watch) {
                        if (this!=pending) return;
                        pending=null;
                        watch.acknowledge(SystemClock.uptimeMillis(),SystemClock.elapsedRealtime(),!debugging());
                    }
                }
            };
            if (!ui.post(pending)) {pending=null;watch.reset();}
        }
    }

    private void delay(String phase,long duration) {
        if ("warning".equals(phase)) {
            stalledAction=lastAction;
            trail.frames(new String[0]);
        }
        update(Key.stall,"ui="+phase+" delayMs="+duration+stalledAction);
        if ("recovered".equals(phase)) return;
        sample(true);
        final Runnable stalled=pending;
        if (stalled!=null) timer.execute(()->{
            ArrayList<String> stack=new ArrayList<>(8);
            try {
                for (StackTraceElement frame:ui.getLooper().getThread().getStackTrace()) {
                    String safe=ExitCrash.frame(frame);
                    if (!safe.isEmpty() && safe.length()<=165) stack.add(safe);
                    if (stack.size()==8) break;
                }
            } catch (RuntimeException | OutOfMemoryError unavailable) { return; }
            synchronized (watch) {
                if (pending==stalled && !stack.isEmpty()) {
                    trail.frames(stack.toArray(new String[0]));
                    save();
                }
            }
        });
    }

    private void sample(boolean urgent) {sample(urgent,urgent?interval:null);}

    private void sample(boolean urgent,BackgroundSamples current) {
        if (current!=null && current!=interval) return;
        long now=SystemClock.elapsedRealtime();
        if (lastSample>=0 && now-lastSample<(urgent?1000:5000)) return;
        if (!sampling.compareAndSet(false,true)) return;
        memory.execute(()->{
            try {
                if (current!=null) {
                    PowerManager power=app.getSystemService(PowerManager.class);
                    if (current!=interval || power==null || !power.isInteractive()) return;
                }
                lastSample=SystemClock.elapsedRealtime();
                Runtime vm=Runtime.getRuntime();
                update(Key.heap,"heapBytes="+(vm.totalMemory()-vm.freeMemory())+" maxBytes="+vm.maxMemory());
                ActivityManager manager=app.getSystemService(ActivityManager.class);
                if (manager==null) return;
                ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
                manager.getMemoryInfo(info);
                if (current!=null) {
                    long pss=Debug.getPss();
                    if (current!=interval) return;
                    update(Key.background,current.add(info.availMem,pss));
                }
                update(Key.ram,"availBytes="+info.availMem+" thresholdBytes="+info.threshold+" lowMemory="+info.lowMemory);
            } catch (RuntimeException unavailable) { }
            finally {sampling.set(false);}
        });
    }

    @Override public void onTrimMemory(int level) {update(Key.trim,"trim="+level);sample(true);}
    @Override public void onLowMemory() {update(Key.low,"lowMemoryCallback=true");sample(true);}
    @Override public void onConfigurationChanged(Configuration config) {}
}
