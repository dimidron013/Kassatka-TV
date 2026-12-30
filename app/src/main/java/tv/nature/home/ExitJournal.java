package tv.nature.home;

import android.app.Application;
import android.os.Build;
import android.os.SystemClock;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/** A stalled system service must never block start persistence, the UI or the crash handler. */
final class ExitJournal {
    private static volatile ExitJournal active;
    private final ExitHistory.Start start;
    private final Supplier<File> directory;
    private final ScheduledExecutorService writer;
    private final Executor worker;
    private final Callable<List<ExitHistory.Event>> reader;
    private final AtomicReference<JSONObject> latest=new AtomicReference<>();
    private ExitStore store;
    private String status="pending";
    private volatile boolean pending=true;
    private volatile Snapshot view;

    static void install(Application app) {
        if (active!=null) return;
        long wall=System.currentTimeMillis();
        ExitHistory.Start current=new ExitHistory.Start(UUID.randomUUID().toString().replace("-","").substring(0,16),
                wall,SystemClock.elapsedRealtime(),TimeZone.getDefault().getOffset(wall)/60000,
                Math.max(1,android.os.Process.myPid()),BuildConfig.VERSION_NAME,BuildConfig.VERSION_CODE,Build.VERSION.SDK_INT);
        active=new ExitJournal(current,()->new File(java.util.Objects.requireNonNull(app.getNoBackupFilesDir()),"exit-v1"),
                IdleWorkers.timer(),IdleWorkers.pool(1),()->ProcessExitReader.read(app,current));
        active.begin();
    }

    ExitJournal(ExitHistory.Start start,Supplier<File> directory,ScheduledExecutorService writer,
                Executor worker,Callable<List<ExitHistory.Event>> reader) {
        this.start=start;
        this.directory=directory;
        this.writer=writer;
        this.worker=worker;
        this.reader=reader;
    }

    void begin() {
        writer.execute(()->{
            try {
                store=new ExitStore(directory.get());
                store.open(start);
            } catch (RuntimeException ignored) {
                // The OS may still have usable records when the device cannot open app storage.
                store=new ExitStore(null);
                store.history.start(start);
            }
            if (start.api<30) status="unsupported";
            publish();
            if(start.api>=30) query(false);
        });
    }

    private void query(boolean retry) {
        worker.execute(()->{
            try {
                List<ExitHistory.Event> events=reader.call();
                writer.execute(()->finish(events.isEmpty()?"empty":"ok",events,retry));
            } catch(SecurityException denied) {
                writer.execute(()->finish("denied",Collections.emptyList(),retry));
            } catch(Exception | LinkageError unavailable) {
                writer.execute(()->finish("error",Collections.emptyList(),retry));
            }
        });
    }

    private void finish(String result,List<ExitHistory.Event> batch,boolean retry) {
        status=result;
        store.history.events(batch);
        publish();
        if (!retry && ("empty".equals(result) || ("ok".equals(result) && store.history.waiting())))
            writer.schedule(()->query(true),5,TimeUnit.SECONDS);
    }

    private void publish() {
        if (store.dir!=null) store.save();
        try {view=new Snapshot(store,status);}
        catch(JSONException | RuntimeException ignored) { }
        pending="pending".equals(status);
    }

    static boolean installed() { return active!=null; }
    static boolean pending() { ExitJournal journal=active;return journal!=null && journal.pending; }

    static ExitCrash marker(Thread thread,Throwable error) {
        ExitJournal journal=active;
        ExitCrash crash=ExitCrash.capture(journal==null?null:journal.start,thread,error,System.currentTimeMillis());
        if (journal!=null) {
            try {crash.write(journal.directory.get());}
            catch (Exception ignored) { }
        }
        return crash;
    }

    static void context(JSONObject data) {
        ExitJournal journal=active;
        if (journal==null || data==null || journal.latest.getAndSet(data)!=null) return;
        journal.writer.schedule(()->{
            JSONObject snapshot=journal.latest.getAndSet(null);
            if(journal.store==null) return;
            journal.store.context.put(journal.start.sid,snapshot);
            journal.publish();
        },150,TimeUnit.MILLISECONDS);
    }

    private static final class Snapshot {
        final ExitHistory history;
        final Map<String,String> crashes;
        final Map<String,JSONObject> context;
        final String status;
        Snapshot(ExitStore store,String status) throws JSONException {
            history=ExitHistory.parse(store.history.json());
            this.status=status;
            crashes=new HashMap<>(store.crashes);
            context=new HashMap<>(store.context);
        }
    }

    static List<String> blocks() {
        ExitJournal journal=active;
        if(journal==null) return Collections.emptyList();
        Snapshot snapshot=journal.view;
        if (snapshot==null) {
            ExitHistory startOnly=new ExitHistory();
            startOnly.start(journal.start);
            return startOnly.blocks(journal.pending?"pending":"error",Collections.emptyMap(),Collections.emptyMap());
        }
        Map<String,String> rendered=new HashMap<>();
        for(Map.Entry<String,JSONObject> entry:snapshot.context.entrySet()) {
            String sid=entry.getKey();
            long end=sid.equals(journal.start.sid)?System.currentTimeMillis():snapshot.history.endTime(sid);
            try {rendered.put(sid,ExitTrail.render(entry.getValue(),end,sid));}
            catch (RuntimeException | StackOverflowError ignored) { }
        }
        return snapshot.history.blocks(snapshot.status,snapshot.crashes,rendered);
    }
}
