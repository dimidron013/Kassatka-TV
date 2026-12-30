package tv.nature.home;

import android.app.Application;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.setStaticField;

@RunWith(RobolectricTestRunner.class)
@Config(application=Application.class,sdk=34,qualifiers="ru")
public class ExitJournalTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private final ScheduledThreadPoolExecutor writer=IdleWorkers.timer();
    private final java.util.concurrent.ExecutorService worker=IdleWorkers.pool(1);
    private final Application app=RuntimeEnvironment.getApplication();
    private static final long BASE=1768469300000L;

    @After public void close() {
        setStaticField(ExitJournal.class,"active",null);
        writer.shutdownNow();
        worker.shutdownNow();
    }

    private static ExitHistory.Start start(int id,int api) {
        return new ExitHistory.Start(String.format(Locale.ROOT,"%016x",id),BASE+id*60000L,300000+id*60000L,
                180,4000+id,BuildConfig.VERSION_NAME,BuildConfig.VERSION_CODE,api);
    }
    private static ExitHistory.Event os(ExitHistory.Start s,int reason) {
        return new ExitHistory.Event(s.sid,s.code,s.pid,s.wall+51000,reason,0,100,87200,156400,true);
    }
    private static JSONObject snapshot(ExitHistory.Start s) throws Exception {
        ExitTrail state=new ExitTrail();
        state.put(ExitTrail.Key.ui,s.wall+4000,"screen=iptv state=resumed homeVisible=false");
        state.put(ExitTrail.Key.heap,s.wall+4050,"heapBytes=30561280 maxBytes=134217728");
        state.put(ExitTrail.Key.action,s.wall+46000,"action=channel phase=begin startMs="+(s.wall+46000));
        state.put(ExitTrail.Key.player,s.wall+46100,"iptv=prepare output=surface frame=false http=0 errorCode=0");
        return state.snapshot();
    }

    private static RuntimeException failure() {
        IllegalStateException cause=new IllegalStateException("user name, ssid, token=hidden");
        cause.setStackTrace(new StackTraceElement[]{
                new StackTraceElement("private.vendor.Carrier","city","secret.java",8),
                new StackTraceElement("tv.nature.home.Example","open","/sdcard/secret",42)});
        RuntimeException outer=new RuntimeException("https://example.net/private",cause);
        outer.setStackTrace(new StackTraceElement[]{
                new StackTraceElement("android.os.Handler","dispatchMessage","Handler.java",105)});
        return outer;
    }

    private void flush() throws Exception {writer.submit(()->{}).get(4,TimeUnit.SECONDS);}
    private void settled() throws Exception {
        flush();
        worker.submit(()->{}).get(4,TimeUnit.SECONDS);
        flush();
        assertFalse(ExitJournal.pending());
    }

    @Test public void actualWireSamplesAfterRestart() throws Exception {
        File output=new File(System.getProperty("tv.previews"),"exit-examples");
        assertTrue(output.isDirectory() || output.mkdirs());
        String[] cases={"java","lmk","anr","native","unknown"};
        int[] reasons={4,3,6,5,-1};
        String[] names={"CRASH","LOW_MEMORY","ANR","CRASH_NATIVE","UNKNOWN"};
        for (int i=0;i<cases.length;i++) {
            File dir=temp.newFolder(cases[i]);
            ExitHistory.Start previous=start(i+1,34);
            ExitStore old=new ExitStore(dir);
            old.open(previous);
            old.context.put(previous.sid,snapshot(previous));
            assertTrue(old.save());
            if(i==0) ExitCrash.capture(previous,Thread.currentThread(),failure(),previous.wall+51000).write(dir);
            int reason=reasons[i];
            ExitHistory.Start current=start(i+2,34);
            ExitJournal journal=new ExitJournal(current,()->dir,writer,worker,
                    ()->reason<0?Collections.emptyList():Collections.singletonList(os(previous,reason)));
            setStaticField(ExitJournal.class,"active",journal);
            journal.begin();
            settled();
            DiagnosticReport report=new DiagnosticReport("","launcher","connected",ExitJournal.blocks());
            assertTrue(report.sendable());
            assertTrue(report.log,report.log.contains("reason="+names[i]+" "));
            assertTrue(report.log.contains("ExitEvent sid="+previous.sid+" "));
            assertTrue(report.log.contains("screen=iptv"));
            assertFalse(report.log.contains("secret") || report.log.contains("token=") || report.log.contains("Carrier"));
            assertTrue(report.log.contains("ended=unknown")== (i==4));
            if (i==0) {
                assertTrue(report.log.contains("source=os+java"));
                assertTrue(report.log.contains("tv.nature.home.Example.open(Example.java:42)"));
            }
            for(String line:report.log.split("\n")) assertTrue(line,line.length()<=200);
            assertEquals(report.log,new JSONObject(new String(report.body,StandardCharsets.UTF_8)).getString("log"));
            Files.write(new File(output,cases[i]+".txt").toPath(),report.log.getBytes(StandardCharsets.UTF_8));
            Files.write(new File(output,cases[i]+".json").toPath(),report.body);
        }
    }

    @Test public void delayedHistoryRetriesOnceAndDoesNotHoldDiskOrCrash() throws Exception {
        File dir=temp.newFolder();
        ExitHistory.Start old=start(1,34), current=start(2,34);
        ExitStore seed=new ExitStore(dir);
        seed.open(old);
        assertTrue(seed.save());
        CountDownLatch blocked=new CountDownLatch(1),release=new CountDownLatch(1);
        AtomicInteger calls=new AtomicInteger();
        AtomicReference<Thread> fileThread=new AtomicReference<>();
        ExitJournal journal=new ExitJournal(current,()->{fileThread.set(Thread.currentThread());return dir;},writer,worker,()->{
            if (calls.incrementAndGet()==1) {
                blocked.countDown();
                release.await(8,TimeUnit.SECONDS);
                return Collections.emptyList();
            }
            return Collections.singletonList(os(old,6));
        });
        setStaticField(ExitJournal.class,"active",journal);
        journal.begin();
        assertTrue(blocked.await(4,TimeUnit.SECONDS));
        assertNotSame(Thread.currentThread(),fileThread.get());
        assertTrue(ExitJournal.pending());
        DiagnosticReport before=DiagnosticReport.capture(app);
        assertTrue(before.log.contains("history=pending"));
        ExitJournal.context(snapshot(current));
        writer.schedule(()->{},260,TimeUnit.MILLISECONDS).get(3,TimeUnit.SECONDS);
        assertTrue(String.join("",ExitJournal.blocks()).contains("screen=iptv"));
        DiagnosticLog.add(app,"Home request started");
        DiagnosticLog.crash(app,new Thread("hidden personal name"),failure());
        assertTrue(new File(dir,"java-"+current.sid).isFile());
        String raw=DiagnosticLog.read(app);
        assertTrue(raw.indexOf("Home request started")<raw.indexOf("CRASH "));
        assertTrue(raw.contains("thread=worker"));
        assertFalse(raw.contains("hidden") || raw.contains("secret"));
        release.countDown();
        settled();
        assertTrue(String.join("",ExitJournal.blocks()).contains("history=empty"));
        writer.schedule(()->{},5200,TimeUnit.MILLISECONDS).get(9,TimeUnit.SECONDS);
        settled();
        assertEquals(2,calls.get());
        assertTrue(writer.getQueue().isEmpty());
        assertTrue(before.log.contains("history=pending"));
        assertTrue(DiagnosticReport.capture(app).log.contains("reason=ANR"));
        ExitStore restored=new ExitStore(dir);
        restored.open(start(3,34));
        List<String> blocks=restored.history.blocks("ok",restored.crashes,Collections.emptyMap());
        String text=new DiagnosticReport(raw,"other","connected",blocks).log;
        assertEquals(1,text.split("CRASH "+BuildConfig.VERSION_NAME,-1).length-1);
        assertTrue(text.contains("Caused by java.lang.IllegalStateException"));
        assertTrue(text.contains("reason=ANR"));
    }

    @Test public void brokenStorageDoesNotHideSystemHistoryOrAssignItToNewRun() throws Exception {
        ExitJournal journal=new ExitJournal(start(2,34),()->{throw new SecurityException();},writer,worker,
                ()->Collections.singletonList(os(start(1,34),5)));
        setStaticField(ExitJournal.class,"active",journal);
        journal.begin();
        settled();
        String text=DiagnosticReport.capture(app).log;
        assertTrue(text.contains("match=unlinked source=os reason=CRASH_NATIVE"));
        assertTrue(text.contains("Current v=1 sid="+start(2,34).sid));
        assertFalse(text.contains("gapMs="));
    }

    @Test public void unsupportedApiRecoversEarlyOomWithoutBinder() throws Exception {
        File dir=temp.newFolder();
        ExitHistory.Start old=start(1,28);
        ExitCrash crash=ExitCrash.capture(old,null,new OutOfMemoryError("private"),old.wall+3000);
        crash.write(dir);
        assertTrue(crash.trace.isEmpty());
        ExitJournal journal=new ExitJournal(start(2,28),()->dir,writer,worker,()->{throw new AssertionError();});
        setStaticField(ExitJournal.class,"active",journal);
        journal.begin();
        settled();
        String text=DiagnosticReport.capture(app).log;
        assertTrue(text.contains("history=unsupported"));
        assertTrue(text.contains("reason=JAVA_OOM"));
        assertFalse(text.contains("LOW_MEMORY") || text.contains("private"));
    }

    @Test public void independentRowsRotationAndInvalidRecords() throws Exception {
        File dir=temp.newFolder();
        for(int i=1;i<=13;i++) {
            ExitHistory.Start s=start(i,34);
            ExitStore store=new ExitStore(dir);
            store.open(s);
            store.history.events(Collections.singletonList(os(s,3)));
            store.context.put(s.sid,snapshot(s));
            assertTrue(store.save());
            ExitCrash.capture(s,null,failure(),s.wall+51000).write(dir);
            long total=0;
            for(File f:dir.listFiles()) total+=f.length();
            assertTrue(total<=65536);
        }
        File file=new File(dir,"history");
        String raw=new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);
        assertFalse(raw.contains(start(1,34).sid));
        Files.write(file.toPath(),(raw.replace("KTV1 main\n","KTV1 main\nS [\nC not-allowed\nE [bad\n")+"C corrupted").getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir,"java-000000000000ffff").toPath(),"invalid\n".getBytes(StandardCharsets.UTF_8));
        ExitStore again=new ExitStore(dir);
        again.open(start(14,34));
        assertEquals(8,again.history.sids().size());
        assertEquals(8,again.history.json().getJSONArray("events").length());
        assertEquals(7,again.crashes.size());
        assertEquals(7,again.context.size());
        assertFalse(new ExitStore(temp.newFile()).save());
        Files.write(file.toPath(),("KTV2 other\n"+raw).getBytes(StandardCharsets.UTF_8));
        ExitStore foreign=new ExitStore(dir);
        foreign.open(start(14,34));
        assertTrue(foreign.context.isEmpty());
        assertTrue(again.save());
        assertNull(ExitCrash.parse("secret",start(1,34).sid));
        assertNull(ExitCrash.parse("x".repeat(2000),start(1,34).sid));
    }

    @Test public void ordinaryLogRotationDoesNotEraseCrash() throws Exception {
        File dir=temp.newFolder();
        ExitHistory.Start previous=start(1,30);
        ExitCrash.capture(previous,null,failure(),previous.wall+51000).write(dir);
        File file=new File(app.getFilesDir(),"diagnostics.txt");
        Files.write(file.toPath(),"abc\n".repeat(20480).getBytes(StandardCharsets.UTF_8));
        DiagnosticLog.add(app,"Update check started manual v4.22");
        DiagnosticLog.add(app,"Key code=42 scan=1\n2026-03-10 03:15:00 CRASH 4.22 SDK=34 java.lang.Error");
        ExitJournal journal=new ExitJournal(start(2,34),()->dir,writer,worker,()->{throw new IllegalStateException();});
        setStaticField(ExitJournal.class,"active",journal);
        journal.begin();
        settled();
        String text=DiagnosticReport.capture(app).log;
        assertTrue(file.length()<=80*1024);
        assertTrue(text.contains("history=error"));
        assertTrue(text.contains("Example.java:42"));
        assertTrue(text.contains("Update check"));
        assertFalse(text.contains("java.lang.Error"));
    }

    @Test public void legacyExcerptDoesNotImplyAnrOrAnExitTime() throws Exception {
        String text;
        try (var in=getClass().getResourceAsStream("/legacy-excerpt.txt")) {
            text=new String(in.readAllBytes(),StandardCharsets.UTF_8).replace("\r\n","\n");
        }
        assertEquals(21,text.lines().count());
        String log=new DiagnosticReport(text,"other","connected").log;
        assertTrue(log.contains("21:00:18 App started 4.15 (196)"));
        assertTrue(log.contains("ended=unknown"));
        assertTrue(log.contains("UI stall delayMs=933"));
        assertFalse(log.contains("ANR") || log.contains("gapMs=") || log.contains("CRASH"));
        ExitHistory upgraded=new ExitHistory();
        upgraded.start(start(3,28));
        String first=new DiagnosticReport(text,"other","connected",upgraded.blocks("unsupported",
                Collections.emptyMap(),Collections.emptyMap())).log;
        assertTrue(first.contains("source=legacy"));
        assertTrue(first.contains("history=unsupported"));
    }
}
