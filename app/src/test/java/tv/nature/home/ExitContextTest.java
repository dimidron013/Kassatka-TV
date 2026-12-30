package tv.nature.home;

import android.app.Activity;
import android.app.Application;
import android.os.PowerManager;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import tv.nature.home.ExitTrail.Key;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, application=Application.class)
public class ExitContextTest {
    @Test public void stallHasOneWarningOneExtensionAndOneRecoveryWithoutAnr() {
        List<String> events=new ArrayList<>();
        ExitWatch watch=new ExitWatch((state,ms)->events.add(state+" "+ms));
        assertTrue(watch.pulse(1000,9000,true));
        assertFalse(watch.pulse(2000,10000,true));
        assertTrue(events.isEmpty());
        for (long now=3000;now<=7000;now+=1000) assertFalse(watch.pulse(now,now+8000,true));
        watch.acknowledge(7200,15200,true);
        watch.acknowledge(7500,15500,true);
        assertEquals(List.of("warning 2000","extended 5000","recovered 6200"),events);
        assertTrue(watch.pulse(8000,16000,true));
        watch.acknowledge(9999,17999,true);
        assertEquals(3,events.size());
    }

    @Test public void suspendBackgroundDebuggerAndActivitySwitchDiscardOldPulse() {
        List<String> events=new ArrayList<>();
        ExitWatch watch=new ExitWatch((state,ms)->events.add(state));
        watch.pulse(0,0,true);
        watch.acknowledge(5000,35000,true);
        assertTrue(watch.pulse(6000,36000,true));
        assertTrue(watch.pulse(9000,60000,true));
        assertFalse(watch.pulse(15000,66000,false));
        assertTrue(watch.pulse(16000,67000,true));
        watch.acknowledge(22000,73000,false);
        assertTrue(watch.pulse(23000,74000,true));
        watch.reset();
        watch.acknowledge(34000,85000,true);
        assertTrue(events.isEmpty());
    }

    @Test public void tailIsBoundedAndMemoryDoesNotDisplaceTransitions() throws Exception {
        ExitTrail trail=new ExitTrail();
        String ui="screen=home state=resumed homeVisible=true";
        assertTrue(trail.put(Key.ui,1000,ui));
        assertFalse(trail.put(Key.ui,1500,ui));
        for (int i=0;i<25;i++) {
            trail.put(Key.action,2000+i,"action=launch phase=end startMs="+(1900+i)+" durationMs=100 result=sent");
            trail.put(Key.heap,2000+i,"heapBytes="+i+" maxBytes=128");
        }
        String frame="tv.nature.home.MainActivity."+"x".repeat(105)+"(MainActivity.java:754)";
        trail.frames(Collections.nCopies(10,frame).toArray(new String[0]));
        JSONObject data=trail.snapshot();
        assertTrue(data.toString().getBytes(StandardCharsets.UTF_8).length<=4400);
        assertEquals(12,data.getJSONArray("tail").length());
        assertTrue(data.getJSONArray("main").length()>0 && data.getJSONArray("main").length()<=8);
        String report=ExitContext.render(data,9000);
        assertTrue(report.contains(ui+" ageMs=8000"));
        assertTrue(report.contains("heapBytes=24 maxBytes=128 ageMs=6976"));
        assertFalse(report.contains("startMs=1912 "));
        assertTrue(report.contains("startMs=1913 "));
        assertTrue(ExitContext.render(data,0).contains("ageMs=unknown"));
        assertTrue(ExitContext.render(data,100).contains("ageMs=unknown"));
        for (String line:report.split("\n")) assertTrue(line.length()<=200);
    }

    @Test public void rejectInjectedValuesAndUnknownKeysAtReadTime() throws Exception {
        ExitTrail trail=new ExitTrail();
        trail.put(Key.home,500,"role=launcher resolved=private buttons=connected");
        trail.frames(new String[]{"com.private.app.Player.start(Player.java:15)","thread=private"});
        assertFalse(trail.snapshot().toString().contains("private"));
        JSONArray values=new JSONArray();
        values.put(new JSONArray().put("ui").put(1).put("screen=other state=resumed homeVisible=true\nhttps://secret"));
        values.put(new JSONArray().put("action").put(1).put("action=launch phase=end startMs=1 result=ru.private.app"));
        values.put(new JSONArray().put("trim").put(1).put("trim=10 token=secret"));
        values.put(new JSONArray().put("unknown").put(1).put("trim=10"));
        values.put(new JSONArray().put("ui").put(1).put("screen=http://10.0.0.1 state=resumed homeVisible=false"));
        values.put(new JSONArray().put("stock").put(-2).put("stockHome=appeared"));
        JSONObject data=new JSONObject().put("state",values).put("tail",values)
                .put("main",new JSONArray().put("com.other.Secret.User(https://secret)"));
        assertEquals("",ExitContext.render(data,9999));
    }

    @Test public void productionInstallObservesActualLifecycleWithoutAnExitOnDestroy() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        ExitContext.install(app);
        ExitContext context=getStaticField(ExitContext.class,"active");
        ScheduledThreadPoolExecutor timer=getField(context,"timer");
        ExecutorService memory=getField(context,"memory"),writer=getField(context,"writer");
        try {
            ExitContext.install(app);
            assertSame(context,getStaticField(ExitContext.class,"active"));
            var controller=Robolectric.buildActivity(Activity.class).create().start().resume();
            ExitTrail trail=getField(context,"trail");
            assertTrue(ExitContext.render(trail.snapshot(),0).contains("screen=other state=resumed"));
            ExitContext.begin("launch");
            ExitContext.sent("launch",true);
            controller.pause().stop().destroy();
            String report=ExitContext.render(trail.snapshot(),0);
            assertTrue(report.contains("state=destroyed homeVisible=false"));
            assertTrue(report.contains("result=sent"));
            assertFalse(report.contains("reason="));
            assertNull(getField(context,"pulse"));
        } finally {
            app.unregisterActivityLifecycleCallbacks(context);
            app.unregisterComponentCallbacks(context);
            timer.shutdownNow();
            memory.shutdown();
            memory.awaitTermination(5,TimeUnit.SECONDS);
            writer.shutdown();
            writer.awaitTermination(5,TimeUnit.SECONDS);
            setStaticField(ExitContext.class,"active",null);
        }
    }

    @Test public void oneObserverAndOneOutstandingMessageUntilPauseOrSleep() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        Activity activity=Robolectric.buildActivity(Activity.class).create().get();
        shadowOf(app.getSystemService(PowerManager.class)).setIsInteractive(true);
        ExitContext context=ExitContext.install(app,Runnable::run,Runnable::run,ignored->{});
        ScheduledThreadPoolExecutor timer=getField(context,"timer");
        try {
            assertSame(context,ExitContext.install(app,Runnable::run,Runnable::run,ignored->fail()));
            context.onActivityResumed(activity);
            timer.submit(()->{}).get(5,TimeUnit.SECONDS);
            Runnable pending=getField(context,"pending");
            ScheduledFuture<?> pulse=getField(context,"pulse");
            assertNotNull(pending);
            callInstanceMethod(context,"tick");
            assertSame(pending,getField(context,"pending"));
            ExitContext.power(false);
            assertTrue(pulse.isCancelled());
            assertNull(getField(context,"pending"));
            assertNull(getField(context,"pulse"));
            ExitContext.power(true);
            assertNotNull(getField(context,"pulse"));
            context.onActivityPaused(activity);
            assertNull(getField(context,"pending"));
            assertNull(getField(context,"pulse"));
            pending.run();
            assertNull(getField(context,"pending"));
        } finally {
            context.onActivityPaused(activity);
            app.unregisterActivityLifecycleCallbacks(context);
            app.unregisterComponentCallbacks(context);
            timer.shutdownNow();
            setStaticField(ExitContext.class,"active",null);
        }
    }

    @Test public void sampledLifecycleAndDispatchAreCoalescedAndNeverClaimAnExternalCrash() {
        Application app=RuntimeEnvironment.getApplication();
        ArrayDeque<Runnable> jobs=new ArrayDeque<>();
        List<JSONObject> saves=new ArrayList<>();
        ExitContext context=ExitContext.install(app,jobs::addLast,Runnable::run,saves::add);
        try {
            ExitContext.power(false);
            Activity activity=Robolectric.buildActivity(Activity.class).create().get();
            context.onActivityResumed(activity);
            ExitContext.home("unavailable","other","disabled");
            ExitContext.service(true);
            ExitContext.stock();
            ExitContext.begin("home");
            ExitContext.sent("home",true);
            ExitContext.begin("launch");
            ExitContext.sent("launch",true);
            context.onActivityPaused(activity);
            context.onActivityStopped(activity);
            context.onTrimMemory(15);
            context.onLowMemory();
            assertEquals(1,jobs.size());
            jobs.removeFirst().run();
            String report=ExitContext.render(saves.get(0),0);
            assertTrue(report.contains("role=unavailable resolved=other buttons=disabled"));
            assertTrue(report.contains("stockHome=appeared"));
            assertTrue(report.contains("service=connected"));
            assertTrue(report.contains("action=launch phase=end"));
            assertTrue(report.contains("result=sent"));
            assertTrue(report.contains("state=stopped homeVisible=false"));
            assertTrue(report.contains("heapBytes="));
            assertTrue(report.contains("availBytes="));
            assertTrue(report.contains("trim=15"));
            assertTrue(report.contains("lowMemoryCallback=true"));
            assertFalse(report.contains("CRASH"));
            assertFalse(report.contains("ANR"));
            context.onActivityResumed(activity);
            context.onActivityStopped(Robolectric.buildActivity(Activity.class).create().get());
            ExitContext.player("error",true,false,503,2004);
            jobs.removeFirst().run();
            String second=ExitContext.render(saves.get(1),0);
            assertTrue(second.contains("screen=other state=resumed"));
            assertTrue(second.contains("iptv=error output=surface frame=false http=503 errorCode=2004"));
            assertEquals(report,ExitContext.render(saves.get(0),0));
            context.onActivityDestroyed(activity);
        } finally {
            app.unregisterActivityLifecycleCallbacks(context);
            app.unregisterComponentCallbacks(context);
            ScheduledThreadPoolExecutor timer=getField(context,"timer");
            timer.shutdownNow();
            setStaticField(ExitContext.class,"active",null);
        }
    }
}
