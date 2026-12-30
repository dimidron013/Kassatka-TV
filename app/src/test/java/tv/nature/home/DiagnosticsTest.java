package tv.nature.home;

import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.view.KeyEvent;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, application=Application.class, qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class DiagnosticsTest {
    private static final String PREFIX="2026-12-22 10:02:01 ";
    private static final String SUCCESS="{\"status\":\"accepted\",\"reportId\":\"A123456789BF\"}";
    private static final String LINE=PREFIX+"Weather request failed: SocketTimeoutException\n";
    private Application app=RuntimeEnvironment.getApplication();
    @Test @Config(sdk=28) public void homeOnAndroidNineUsesDefaultActivity() {
        Intent query=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        var pm=shadowOf(app.getPackageManager());
        var info=new android.content.pm.ResolveInfo();
        info.activityInfo=new android.content.pm.ActivityInfo();
        info.activityInfo.packageName=app.getPackageName();
        info.activityInfo.name=MainActivity.class.getName();
        info.activityInfo.applicationInfo=app.getApplicationInfo();
        info.isDefault=true;
        pm.setResolveInfosForIntent(query,java.util.List.of(info));
        assertEquals("launcher",HomeStatus.home(app));
        // Exclude the real manifest entry from Robolectric's implicit intent candidates.
        app.getPackageManager().setComponentEnabledSetting(
                new android.content.ComponentName(app,MainActivity.class),
                android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                android.content.pm.PackageManager.DONT_KILL_APP);
        info.activityInfo.name="example.home.Main";
        info.activityInfo.applicationInfo=new android.content.pm.ApplicationInfo();
        info.activityInfo.applicationInfo.packageName="example.home";
        info.activityInfo.exported=true;
        info.activityInfo.packageName="example.home";
        pm.setResolveInfosForIntent(query,java.util.List.of(info));
        assertEquals("other",HomeStatus.home(app));
        info.activityInfo.packageName="android";
        info.activityInfo.applicationInfo.packageName="android";
        info.activityInfo.name="android.app.ResolverActivity";
        pm.setResolveInfosForIntent(query,java.util.List.of(info));
        assertEquals("unavailable",HomeStatus.home(app));
    }

    @Test public void wakeReportOnlyContainsEnumeratedStates() {
        String keep=PREFIX+"Home state wake role=unavailable resolved=other buttons=disconnected key=default visible=false\n"
                +PREFIX+"Home state settled role=launcher resolved=other buttons=connected key=home visible=true\n"
                +PREFIX+"Service disconnected\n";
        String bad=keep.replace("key=default","key=com.secret.app").split("\n")[0];
        assertEquals(keep,new DiagnosticReport(keep+bad,"launcher","connected").log);
        RemoteButtonConfig.setAction(app,"home","app:com.secret.app");
        assertEquals("custom",HomeStatus.key(app));
    }

    @Test public void homeRoleAndHandlerAreIndependent() {
        var roles=shadowOf(app.getSystemService(android.app.role.RoleManager.class));
        roles.addAvailableRole(android.app.role.RoleManager.ROLE_HOME);
        roles.addHeldRole(android.app.role.RoleManager.ROLE_HOME);
        app.getPackageManager().setComponentEnabledSetting(
                new android.content.ComponentName(app,MainActivity.class),
                android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                android.content.pm.PackageManager.DONT_KILL_APP);
        assertEquals("launcher",HomeStatus.role(app));
        assertEquals("unavailable",HomeStatus.resolved(app));
    }

    @Test public void motionReportIsStrict() {
        String keep=PREFIX+MotionDiagnostics.device()+"\n"
                +PREFIX+"IPTV restart output=surface frame=true http=0\n"
                +PREFIX+"IPTV playlist output=texture frame=true http=0\n"
                +PREFIX+"IPTV failed output=texture frame=false http=410\n"
                +PREFIX+"Motion mode=always android=false scale=0.0\n"
                +PREFIX+"Launch home path=always result=sent toIntentMs=733 callMs=5\n"
                +PREFIX+"Launch catalog path=disabled result=cancelled elapsedMs=18\n"
                +PREFIX+"Frames jump fps=57 intervals=41 missed=2 lost=1\n"
                +PREFIX+"UI stall delayMs=349\n"+PREFIX+"Launch toPauseMs=110\n";
        assertEquals(keep,new DiagnosticReport(keep+PREFIX+"TV model=secret\n"
                +PREFIX+"IPTV failed output=texture frame=false http=410 https://example.test/secret\n"
                +PREFIX+"Launch home path=system result=secret\n","other","disabled").log);
    }
    @Test @Config(sdk={28,34}) public void volumeTestInJournal() throws Exception {
        var ctrl=Robolectric.buildActivity(DiagnosticsActivity.class).setup();
        var a=ctrl.get();
        ctrl.windowFocusChanged(true);
        TextView volume=getField(a,"volume"), send=getField(a,"primary");
        volume.performClick();
        assertFalse(send.isEnabled());
        long start=android.os.SystemClock.uptimeMillis();
        int key=KeyEvent.KEYCODE_VOLUME_DOWN;
        RemoteKeyService service=Robolectric.buildService(RemoteKeyService.class).create().get();
        for(int i=0;i<5;i++){
            KeyEvent event=new KeyEvent(start,start+750*i,i==4?1:0,key,i==4?0:i);
            assertFalse(service.onKeyEvent(event));
            a.dispatchKeyEvent(event);
        }
        VolumeProbe.observe(new KeyEvent(0,KeyEvent.KEYCODE_A),true);
        volume.performClick();
        DiagnosticUploader u=getField(a,"uploader");
        assertTrue(send.isEnabled());
        assertTrue(u.report.log.contains("Volume test ms="));
        assertTrue(u.report.log.contains("serviceDown=4 screenDown=4"));
        assertTrue(u.report.log.contains("Volume service key=25 down=4 up=1 repeats=3 peak=3"));
        assertTrue(u.report.log.contains("Volume screen key=25 down=4 up=1 repeats=3 peak=3"));
        assertTrue(u.report.log.contains("heldMs=3000"));
        assertFalse(u.report.log.contains("key=29"));
        assertTrue(new DiagnosticReport(PREFIX+"Volume test ms=5 service=true route=secret","other","disabled").log.isEmpty());
        volume.performClick();
        a.onBackPressed();
        assertFalse(a.isFinishing());
        assertNull(getField(a,"probe"));
        ctrl.pause().stop().destroy();
    }

    @Test public void volumeTimeoutAndMissingRelease(){
        var ctrl=Robolectric.buildActivity(DiagnosticsActivity.class).setup();
        var a=ctrl.get();
        TextView volume=getField(a,"volume");
        volume.performClick();
        VolumeProbe.observe(new KeyEvent(0,KeyEvent.KEYCODE_VOLUME_UP),true);
        shadowOf(Looper.getMainLooper()).idleFor(61,TimeUnit.SECONDS);
        assertNull(getField(a,"probe"));
        DiagnosticUploader u=getField(a,"uploader");
        assertTrue(u.report.log.contains("Volume service key=24 down=1 up=0 repeats=0 peak=0"));
        assertTrue(u.report.log.contains("heldMs=-1"));
        ctrl.pause().stop().destroy();
    }
    private void idle(){shadowOf(Looper.getMainLooper()).idleFor(90,TimeUnit.MILLISECONDS);}
    private DiagnosticUploader.Result reply(int code,String text)throws IOException{
        return DiagnosticUploader.response(code,"7",new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }
    private void awaitResult(DiagnosticUploader upload)throws Exception{
        for(int i=0;i<200 && upload.sending;i++){Thread.sleep(5);idle();}
        assertFalse(upload.sending);
        assertNotNull(upload.result);
    }
    @Test public void reviewedSnapshotInSettings() throws Exception {
        DiagnosticLog.add(app,"Key code=3 scan=165");
        var settings=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        LinearLayout rows=getField(settings.get().panel,"options");
        rows.getChildAt(4).performClick();
        rows.getChildAt(3).performClick();
        Intent page=shadowOf(settings.get()).getNextStartedActivity();
        assertEquals(DiagnosticsActivity.class.getName(),page.getComponent().getClassName());
        var ctrl=Robolectric.buildActivity(DiagnosticsActivity.class,page).setup();
        var a=ctrl.get();
        ctrl.windowFocusChanged(true);
        idle();
        DiagnosticUploader original=getField(a,"uploader");
        AtomicInteger calls=new AtomicInteger();
        DiagnosticUploader test=new DiagnosticUploader(original.report,b->{calls.incrementAndGet();return reply(200,SUCCESS);});
        setField(a,"uploader",test);
        test.attach(a);
        TextView send=getField(a,"primary"),share=getField(a,"secondary"),status=getField(a,"status");
        assertTrue(send.hasFocus());
        DiagnosticLog.add(app,"Home action changed: system");
        send.performClick();
        assertEquals("Отмена",send.getText().toString());
        assertTrue(status.getText().toString().contains("log_tv@kassatka.online"));
        assertTrue(send.hasFocus());
        assertTrue(a.dispatchKeyEvent(new KeyEvent(1,2,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_CENTER,3)));
        a.onBackPressed();
        assertTrue(send.hasFocus());
        send.performClick();
        send.performClick();
        assertEquals(0,calls.get());
        assertNull(shadowOf(a).getNextStartedActivity());
        share.performClick();
        Intent chooser=shadowOf(a).getNextStartedActivity();
        assertEquals(Intent.ACTION_CHOOSER,chooser.getAction());
        Intent shared=chooser.getParcelableExtra(Intent.EXTRA_INTENT);
        assertEquals(Intent.ACTION_SEND,shared.getAction());
        assertEquals(test.report.header+"\n\n"+test.report.log,shared.getStringExtra(Intent.EXTRA_TEXT));
        assertTrue(test.report.log.contains("Key code=3"));
        assertFalse(test.report.log.contains("Home action changed"));
        send.performClick();
        share.performClick();
        test.send();
        awaitResult(test);
        assertEquals(1,calls.get());
        assertTrue(status.getText().toString().contains("A123456789BF"));
        assertFalse(send.isEnabled());
        test.send();
        assertEquals(1,calls.get());
        ctrl.pause().stop().destroy();
        settings.pause().stop().destroy();
    }

    @Test public void filterAndContract() throws Exception {
        String raw=LINE+PREFIX+"HDMI selected: Секретное имя\n"+PREFIX+"Window http://host/path?token=secret\n"
                +PREFIX+"Unknown password=secret\n"+PREFIX+"  at tv.nature.home.Some.run(Some.java:8)\n"
                +PREFIX+"Window com.example.app/.Activity\n"+PREFIX+"Key code=3 scan=165\n"
                +PREFIX+"Update check started manual v3.81\n"+PREFIX+"Update check failed UnknownHostException\n"
                +PREFIX+"Service connected; manufacturer=secret; companion=true; homePackages=2\n"
                +PREFIX+"CRASH 3.81 SDK=34 java.lang.NullPointerException\n"+PREFIX+"Button learned; code=123; scan=444\n";
        DiagnosticReport report=new DiagnosticReport(raw,"other","connected");
        String text=new String(report.body,StandardCharsets.UTF_8);
        JSONObject json=new JSONObject(text);
        assertEquals(11,json.length());
        assertEquals(4,UUID.fromString(json.getString("requestId")).version());
        assertEquals(report.log,json.getString("log"));
        assertTrue(report.log.contains("HDMI selected\n"));
        assertTrue(report.log.contains("Some.java:8"));
        assertFalse(text.contains("com.example.app"));
        assertTrue(report.log.contains("homePackages=2"));
        assertTrue(report.log.contains("Update check started"));
        assertTrue(report.log.contains("Button learned"));
        assertTrue(report.log.contains("CRASH"));
        assertFalse(text.contains("Секрет"));
        assertFalse(text.contains("secret"));
        assertFalse(text.contains("http:"));
        assertTrue(report.sendable());
        Files.write(new File(System.getProperty("tv.previews"),"synthetic.json").toPath(),report.body);
    }

    @Test public void oldWindowHistoryAndNormalHomeSuccessAreExcluded() {
        String old=PREFIX+"Window com.example.app/.Activity\n"+PREFIX+"Home opened Kassatka-TV\n";
        String keep=PREFIX+"Key code=3 scan=172\n"+PREFIX+"Stock Home appeared: com.example.launcher\n"
                +PREFIX+"Home retry after Google TV\n"+PREFIX+"Home failed: SecurityException\n"
                +PREFIX+"Service connected; companion=false; homePackages=3\n"+LINE;
        assertEquals(keep,new DiagnosticReport(old.repeat(600)+keep+old,"other","connected").log);
        assertFalse(new DiagnosticReport(old,"other","connected").sendable());
    }

    @Test public void haierHomeSkipsWindowTransitionOnlyOnce() {
        verifyRemoteHome("isHaier");
    }

    @Test @Config(sdk=28) public void xiaomiHomeSkipsWindowTransitionOnlyOnce() {
        verifyRemoteHome("isXiaomi");
    }

    private void verifyRemoteHome(String device) {
        var ctrl=Robolectric.buildService(RemoteKeyService.class).create();
        RemoteKeyService service=ctrl.get();
        setField(service,device,true);
        RemoteButtonConfig.setAction(service,"home",RemoteButtonConfig.DEFAULT);
        try {
            long now=android.os.SystemClock.uptimeMillis();
            int key=KeyEvent.KEYCODE_HOME;
            assertTrue(service.onKeyEvent(new KeyEvent(now,now,KeyEvent.ACTION_DOWN,key,0)));
            assertTrue(service.onKeyEvent(new KeyEvent(now,now+100,KeyEvent.ACTION_DOWN,key,1)));
            assertTrue(service.onKeyEvent(new KeyEvent(now,now+130,KeyEvent.ACTION_UP,key,0)));
            Intent home=shadowOf(app).getNextStartedActivity();
            assertNotNull(home);
            assertEquals(MainActivity.class.getName(),home.getComponent().getClassName());
            assertEquals(Intent.ACTION_MAIN,home.getAction());
            assertTrue(home.hasCategory(Intent.CATEGORY_HOME));
            int required=Intent.FLAG_ACTIVITY_NO_ANIMATION | Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP;
            assertEquals(required,home.getFlags() & required);
            assertNull(shadowOf(app).getNextStartedActivity());
            RemoteButtonConfig.setAction(service,"home",RemoteButtonConfig.SYSTEM);
            assertFalse(service.onKeyEvent(new KeyEvent(now+500,now+500,KeyEvent.ACTION_DOWN,key,0)));
            assertNull(shadowOf(app).getNextStartedActivity());
        } finally {
            RemoteButtonConfig.setAction(service,"home",RemoteButtonConfig.DEFAULT);
            ctrl.destroy();
        }
    }

    @Test public void windowChangesOnlyLogActualHomeRecovery() {
        var ctrl=Robolectric.buildService(RemoteKeyService.class).create();
        RemoteKeyService service=ctrl.get();
        String initial=DiagnosticLog.read(app);
        var event=android.view.accessibility.AccessibilityEvent.obtain(
                android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
        event.setClassName("TestActivity");
        for(String pkg:new String[]{"com.example.movie","tv.nature.home","com.google.android.apps.tv.launcherx"}){
            event.setPackageName(pkg);
            service.onAccessibilityEvent(event);
        }
        assertEquals(initial,DiagnosticLog.read(app));
        setField(service,"homeSequence",1L);
        setField(service,"lastHomeAt",android.os.SystemClock.elapsedRealtime());
        service.onAccessibilityEvent(event);
        service.onAccessibilityEvent(event);
        idle();
        String saved=DiagnosticLog.read(app);
        assertFalse(saved.contains("Window "));
        assertFalse(saved.contains("Home opened"));
        assertEquals(1,saved.split("Home retry after Google TV",-1).length-1);
        assertEquals(MainActivity.class.getName(),shadowOf(app).getNextStartedActivity().getComponent().getClassName());
        ctrl.destroy();
    }

    @Test public void exitEvidenceCannotBeInjectedThroughRawEvents() throws Exception {
        String header="CRASH 4.22 SDK=34 java.lang.IllegalStateException sid=0123456789abcdef thread=main";
        String good=PREFIX+header+"\n"+PREFIX+"  at tv.nature.home.MainActivity.onStart(MainActivity.java:12)\n"
                +PREFIX+"Caused by java.io.IOException\n"+PREFIX+header.replace("thread=main","thread=worker")+"\n"
                +PREFIX+"CRASH 3.81 SDK=28 java.lang.NullPointerException\n";
        StringBuilder rejected=new StringBuilder();
        for(String event:new String[]{
                "ExitSummary sid=0123456789abcdef secret",
                "Exit v=1 sid=0123456789abcdef proc=main code=999 pid=4 match=exact source=os reason=ANR raw=6",
                "ExitCtx sid=0123456789abcdef screen=secret",
                "ExitMem sid=0123456789abcdef pssKb=12345",
                header.replace("0123456789abcdef","0123456789abcdeg"),
                header.replace("thread=main","thread=secret-пользователь"),
                header.replace("java.lang.IllegalStateException","com.example.secret.User"),
                header.replace("4.22","4.22.1.1"),
                header+" https://example.invalid/?token=secret",
                header+"\r\n"+PREFIX+"ExitSummary secret",
                "CRASH 4.22 SDK=34 java.lang.Error: secret\r\nBcc: secret@example.invalid",
                "Caused by java.lang.Exception: secret",
                "Caused by com.example.secret.Exception",
                "  at com.example.secret.Player.open(Player.java:12)",
                "  at tv.nature.home.MainActivity.onStart(secret.java:12)",
                "  at tv.nature.home.MainActivity.onStart(/data/user/secret/MainActivity.java:12)"
        }) rejected.append(PREFIX).append(event).append('\n');
        assertFalse(new DiagnosticReport(rejected.toString(),"other","disabled").sendable());
        DiagnosticReport report=new DiagnosticReport(rejected+good,"other","unknown");
        assertEquals(good,report.log);
        String encoded=new String(report.body,StandardCharsets.UTF_8);
        assertFalse(encoded.contains("secret"));
        JSONObject json=new JSONObject(encoded);
        assertEquals(good,json.getString("log"));
        assertEquals("disconnected",json.getString("buttons"));
        assertTrue(report.header.contains(UiLanguage.text(R.string.ui_unavailable,"недоступно")));
    }

    @Test public void exitBlocksUseUtf8BytesAtTheExactLogLimit() throws Exception {
        // Eight synthetic localized blocks including the one-byte separator after each.
        String block=("Я".repeat(95)+"\n").repeat(64)+"Ю".repeat(31)+"A";
        assertEquals(12*1024-1,block.getBytes(StandardCharsets.UTF_8).length);
        java.util.List<String> blocks=new java.util.ArrayList<>(java.util.Collections.nCopies(8,block));
        String expected=(block+"\n").repeat(8);
        DiagnosticReport exact=new DiagnosticReport("","launcher","disabled",blocks);
        assertEquals(96*1024,exact.log.getBytes(StandardCharsets.UTF_8).length);
        assertEquals(expected,exact.log);
        assertTrue(exact.sendable());
        blocks.set(7,block+"B");
        DiagnosticReport overflow=new DiagnosticReport("","launcher","disabled",blocks);
        String trimmed=UiLanguage.text(R.string.ui_showing_recent_log_entries,"Показаны последние события журнала.")+"\n";
        assertEquals((block+"\n").repeat(7)+trimmed,overflow.log);
        assertEquals(overflow.log,new JSONObject(new String(overflow.body,StandardCharsets.UTF_8)).getString("log"));
        assertTrue(overflow.sendable());
    }

    @Test public void jsonEscapingCanForceAnotherWholeBlockToBeDropped() throws Exception {
        // Simulate translated strings with adversarial quoting. A raw log line cannot supply a block.
        String block=("\\\"".repeat(95)+"\n").repeat(64)+"\"".repeat(63);
        String original=(block+"\n").repeat(8);
        assertEquals(96*1024,original.getBytes(StandardCharsets.UTF_8).length);
        assertTrue(new JSONObject().put("log",original).toString().getBytes(StandardCharsets.UTF_8).length>192*1024);
        DiagnosticReport report=new DiagnosticReport("","launcher","disabled",java.util.Collections.nCopies(8,block));
        String trimmed=UiLanguage.text(R.string.ui_showing_recent_log_entries,"Показаны последние события журнала.")+"\n";
        assertEquals((block+"\n").repeat(7)+trimmed,report.log);
        assertTrue(report.sendable());
        assertTrue(report.body.length<=192*1024);
        assertEquals(report.log,new JSONObject(new String(report.body,StandardCharsets.UTF_8)).getString("log"));
    }

    @Test public void rotationPreservesLatestSummaryAndLinkedStackWithoutDuplicates() {
        ExitHistory.Start start=new ExitHistory.Start("0123456789abcdef",10000,3000,0,45,"4.22",999,34);
        ExitHistory.Start next=new ExitHistory.Start("123456789abcdef0",20000,13000,0,46,"4.22",999,34);
        ExitHistory.Event evidence=new ExitHistory.Event(start.sid,start.code,start.pid,18500,4,0,100,0,0,true);
        String crash="CRASH 4.22 SDK=34 java.lang.NullPointerException sid="+start.sid+" thread=main";
        String frame="  at tv.nature.home.MainActivity.onStart(MainActivity.java:12)";
        String cause="Caused by java.lang.IllegalStateException";
        String marker=crash+" at=1970-01-01T00:00:18.500Z\n"+frame;
        String newest=ExitClassifier.block(start,next,evidence,"ok",marker,null);
        String complete=ExitClassifier.block(start,next,evidence,"ok",marker+"\n"+cause,null);
        String raw=PREFIX+crash+"\n"+PREFIX+frame+"\n"+PREFIX+cause+"\n"+LINE.repeat(2500);
        String trimmed=UiLanguage.text(R.string.ui_showing_recent_log_entries,"Показаны последние события журнала.")+"\n";
        String previous=("Старый блок\n").repeat(500);
        DiagnosticReport report=new DiagnosticReport(raw,"other","connected",java.util.List.of(newest,previous));
        assertTrue(report.log.startsWith(complete+"\n"+previous+"\n"+trimmed));
        assertTrue(report.log.endsWith(LINE));
        assertEquals(report.log.indexOf(crash),report.log.lastIndexOf(crash));
        assertTrue(report.sendable());
        DiagnosticReport rotated=new DiagnosticReport("","other","connected",java.util.List.of(newest));
        assertEquals(newest+"\n",rotated.log);
    }

    @Test public void sizeLimitAndEmpty(){
        DiagnosticReport report=new DiagnosticReport(LINE.repeat(2500),"launcher","disabled");
        assertTrue(report.log.startsWith("Показаны"));
        assertTrue(report.log.endsWith(LINE));
        assertTrue(report.log.getBytes(StandardCharsets.UTF_8).length<=96*1024);
        assertTrue(report.sendable());
        assertFalse(new DiagnosticReport("Журнал пока пуст","launcher","disabled").sendable());
        assertFalse(new DiagnosticReport(PREFIX+"Unknown /data/private","launcher","disabled").sendable());
    }

    @Test public void validatesReplies() throws Exception {
        for(String bad:new String[]{"",SUCCESS+"{}",SUCCESS.replace("A123","a123"),SUCCESS.replace("BF","B"),
                SUCCESS.replace("accepted","processing"),SUCCESS.replace("\"status\"","\"status\":\"accepted\",\"status\""),
                SUCCESS.replace("}",",\"other\":\"secret\"}"),"<html>not json</html>"," ".repeat(4100)+SUCCESS}) {
            assertFalse(reply(200,bad).text.contains("принял"));
        }
        assertFalse(reply(302,SUCCESS).text.contains("принял"));
        assertFalse(reply(500,SUCCESS).text.contains("принял"));
        assertTrue(reply(200,SUCCESS).text.contains("принял"));
        for(int code:new int[]{400,413,415}) assertFalse(reply(code,"").retry);
        assertTrue(reply(409,SUCCESS.replace("accepted","processing")).retry);
        assertFalse(reply(409,"{\"status\":\"conflict\"}").retry);
        assertFalse(reply(504,SUCCESS.replace("accepted","unknown")).retry);
        assertTrue(reply(503,"{\"status\":\"busy\"}").retry);
        assertTrue(reply(502,"{\"status\":\"mail_refused\"}").retry);
        assertEquals(7,reply(429,"").waitSeconds);
    }

    @Test public void timeoutAndManualRetry() throws Exception {
        AtomicInteger calls=new AtomicInteger();
        AtomicReference<byte[]> bytes=new AtomicReference<>();
        DiagnosticUploader u=new DiagnosticUploader(new DiagnosticReport(LINE,"other","connected"),b->{
            if(calls.incrementAndGet()==1){bytes.set(b.clone());throw new java.net.SocketTimeoutException();}
            assertArrayEquals(bytes.get(),b);
            return reply(200,SUCCESS);
        });
        u.send();
        awaitResult(u);
        assertTrue(u.result.text.contains("не подтверждена"));
        idle();
        assertEquals(1,calls.get());
        u.send();
        awaitResult(u);
        assertEquals(2,calls.get());
        assertTrue(u.result.text.contains("A123456789BF"));
    }

    @Test public void preventOverlapOnReopen() throws Exception {
        CountDownLatch gate=new CountDownLatch(1);
        AtomicInteger calls=new AtomicInteger();
        var u=new DiagnosticUploader(new DiagnosticReport(LINE,"other","disabled"),b->{
            calls.incrementAndGet();
            try {gate.await(2,TimeUnit.SECONDS);} catch(InterruptedException e){throw new IOException(e);}
            return reply(429,"");
        });
        u.send();
        assertSame(u,DiagnosticUploader.open(app));
        u.send();
        gate.countDown();
        awaitResult(u);
        u.send();
        assertEquals(1,calls.get());
        assertTrue(u.waitSeconds()>0);
    }

    @Test public void offlineBeforeUpload() throws Exception {
        android.net.ConnectivityManager cm=app.getSystemService(android.net.ConnectivityManager.class);
        shadowOf(cm).clearAllNetworks();
        assertNull(cm.getActiveNetwork());
        DiagnosticUploader.Result r=new DiagnosticUploader.Http(app).send(new byte[0]);
        assertTrue(r.text.contains("интернет"));
    }

    static final class FakeHttps extends javax.net.ssl.HttpsURLConnection {
        int code=200;
        String mime="application/json; charset=utf-8";
        boolean closed;
        ByteArrayOutputStream request=new ByteArrayOutputStream();
        FakeHttps() throws Exception {super(new java.net.URL(DiagnosticUploader.ENDPOINT));}
        @Override public String getCipherSuite(){return "TEST";}
        @Override public java.security.cert.Certificate[] getLocalCertificates(){return null;}
        @Override public java.security.cert.Certificate[] getServerCertificates(){return null;}
        @Override public boolean usingProxy(){return false;}
        @Override public void connect(){throw new AssertionError("Unexpected network access");}
        @Override public void disconnect(){closed=true;}
        @Override public OutputStream getOutputStream(){return request;}
        @Override public int getResponseCode(){return code;}
        @Override public String getHeaderField(String name){return null;}
        @Override public String getContentType(){return mime;}
        @Override public InputStream getInputStream(){
            return new ByteArrayInputStream(SUCCESS.getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test public void postExactlyReviewedBytesNoRedirect() throws Exception {
        DiagnosticReport report=new DiagnosticReport(LINE,"other","connected");
        FakeHttps http=new FakeHttps();
        var outcome=DiagnosticUploader.Http.post(http,report.body);
        assertTrue(http.closed);
        assertTrue(outcome.text.contains("A123456789BF"));
        assertArrayEquals(report.body,http.request.toByteArray());
        assertEquals("POST",http.getRequestMethod());
        assertEquals("https://logs.kassatka.online/v1/tv-logs",http.getURL().toString());
        assertEquals("application/json; charset=utf-8",http.getRequestProperty("Content-Type"));
        assertFalse(http.getInstanceFollowRedirects());
        assertFalse(http.getUseCaches());
        assertTrue(http.getConnectTimeout()>0 && http.getReadTimeout()>0);
        http=new FakeHttps();
        http.code=307;
        assertFalse(DiagnosticUploader.Http.post(http,report.body).text.contains("принял"));
        http=new FakeHttps();
        http.mime="text/html";
        assertFalse(DiagnosticUploader.Http.post(http,report.body).text.contains("принял"));
    }
}
