package tv.nature.home;

import android.app.Application;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.Executor;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class UsageStatsTest {
    private final Application app=RuntimeEnvironment.getApplication();
    private final ArrayList<Endpoint> calls=new ArrayList<>();
    private int code=204;
    private UsageStats stats;
    private static final long NOW=1800000000000L;

    private static class Endpoint extends HttpsURLConnection {
        final ByteArrayOutputStream body=new ByteArrayOutputStream();
        int response;
        boolean closed;
        Endpoint(int code) throws IOException {super(new URL(UsageStats.ENDPOINT)); response=code;}
        public String getCipherSuite(){return "TEST";}
        public java.security.cert.Certificate[] getLocalCertificates(){return null;}
        public java.security.cert.Certificate[] getServerCertificates(){return null;}
        public boolean usingProxy(){return false;}
        public void connect(){throw new AssertionError("Unexpected network access");}
        public void disconnect(){closed=true;}
        public OutputStream getOutputStream(){return body;}
        public int getResponseCode() throws IOException {
            if (response==-1) throw new IOException("offline");
            return response;
        }
        JSONObject json() throws Exception {return new JSONObject(body.toString("UTF-8"));}
    }

    private UsageStats service(Executor worker) {
        return new UsageStats(app,worker,()->{
            Endpoint e=new Endpoint(code);
            calls.add(e);
            return e;
        });
    }

    @Before public void init() {
        // Status messages use the active resources, which may belong to another locale test.
        UiLanguage.wrap(app);
        app.deleteSharedPreferences("usage_stats_v1");
        stats=service(Runnable::run);
        setStaticField(UsageStats.class,"instance",stats);
    }

    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test public void menuOptOutAndReturn() throws Exception {
        var ctrl=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=ctrl.get();
        LinearLayout rows=getField(a.panel,"options");
        rows.getChildAt(4).performClick();
        rows.findViewWithTag("usageStats").performClick();
        TextView button=rows.findViewWithTag("statsToggle");
        assertTrue(stats.enabled());
        assertSame(button,rows.findFocus());
        assertEquals("Отключить и удалить ID с ТВ",button.getText().toString());
        preview(a,"stats-menu.png");
        TextView summary=(TextView)rows.getChildAt(0);
        assertTrue(summary.getText().toString().contains("после обновления"));
        assertFullyVisible(summary);
        assertFullyVisible(rows.getChildAt(rows.getChildCount()-1));
        assertTrue(button.getGlobalVisibleRect(new android.graphics.Rect()));
        button.performClick();
        assertFalse(stats.enabled());
        assertFalse(service(Runnable::run).enabled());
        assertTrue(calls.isEmpty());
        a.onBackPressed();
        View row=rows.findViewWithTag("usageStats");
        assertSame(row,rows.findFocus());
        row.performClick();
        TextView enable=rows.findViewWithTag("statsToggle");
        assertEquals("Включить отправку",enable.getText().toString());
        enable.performClick();
        assertTrue(stats.enabled());
        ctrl.pause().stop().destroy();
    }

    private static void preview(SettingsTestActivity a,String file) throws IOException {
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400));
        View root=a.getWindow().getDecorView();
        android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(root.getWidth(),root.getHeight(),
                android.graphics.Bitmap.Config.ARGB_8888);
        root.draw(new android.graphics.Canvas(image));
        try (FileOutputStream out=new FileOutputStream(new File(System.getProperty("tv.previews"),file))) {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
        } finally { image.recycle(); }
    }

    private static void assertFullyVisible(View view) {
        android.graphics.Rect visible=new android.graphics.Rect();
        assertTrue(view.getGlobalVisibleRect(visible));
        assertEquals(view.getHeight(),visible.height());
        assertEquals(view.getWidth(),visible.width());
    }

    private static void key(SettingsTestActivity a,int code) {
        a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,code));
        a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,code));
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400));
    }

    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test public void policyPagesRemoteNavigationAndReturnWithoutChangingStats() throws Exception {
        var ctrl=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=ctrl.get();
        LinearLayout rows=getField(a.panel,"options");
        rows.getChildAt(4).performClick();
        rows.findViewWithTag("usageStats").performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400));
        View below=rows.findFocus().focusSearch(View.FOCUS_DOWN);
        assertNotNull(below);
        below.requestFocus();
        assertSame(rows.findViewWithTag("statsPolicy"),rows.findFocus());
        key(a,KeyEvent.KEYCODE_DPAD_CENTER);
        String[] parts={"через минуту","номер последовательности","HMAC","365 суток","Отключить и удалить ID"};
        for (int i=0;i<parts.length;i++) {
            preview(a,"stats-policy-"+(i+1)+".png");
            TextView body=rows.findViewWithTag("statsPolicyText");
            assertNotNull(body);
            assertTrue(body.getText().toString().contains(parts[i]));
            if (i==0) assertTrue(body.getText().toString().contains("после обновления"));
            assertFullyVisible(body);
            assertFullyVisible(rows.findFocus());
            assertSame(rows.findViewWithTag("statsPolicyNext"),rows.findFocus());
            if (i<parts.length-1) key(a,i==0?KeyEvent.KEYCODE_DPAD_CENTER:KeyEvent.KEYCODE_DPAD_RIGHT);
        }
        key(a,KeyEvent.KEYCODE_DPAD_LEFT);
        assertTrue(((TextView)rows.findViewWithTag("statsPolicyText")).getText().toString().contains("90 суток"));
        key(a,KeyEvent.KEYCODE_DPAD_RIGHT);
        key(a,KeyEvent.KEYCODE_DPAD_CENTER);
        assertSame(rows.findViewWithTag("statsPolicy"),rows.findFocus());
        assertTrue(stats.enabled());
        rows.findViewWithTag("statsToggle").performClick();
        rows.findViewWithTag("statsPolicy").performClick();
        a.onBackPressed();
        assertSame(rows.findViewWithTag("statsPolicy"),rows.findFocus());
        a.onBackPressed();
        assertSame(rows.findViewWithTag("usageStats"),rows.findFocus());
        assertOnlyOptOutStored();
        assertTrue(calls.isEmpty());
        ctrl.pause().stop().destroy();
    }

    private void assertOnlyOptOutStored() {
        assertEquals(java.util.Collections.singletonMap("disabled",true),
                app.getSharedPreferences("usage_stats_v1",0).getAll());
    }

    @Test public void defaultOnWithGraceAcrossRestart() {
        assertTrue(stats.enabled());
        stats.visibleHome(NOW,false);
        assertTrue(calls.isEmpty());
        stats.startFirstReportDelay(NOW);
        UsageStats restart=service(Runnable::run);
        restart.startFirstReportDelay(NOW+1);
        restart.visibleHome(NOW+59999,false);
        assertTrue(calls.isEmpty());
        restart.visibleHome(NOW+60000,false);
        service(Runnable::run).visibleHome(NOW+60001,false);
        assertEquals(1,calls.size());
    }

    @Test public void oldEmptyPreferencesAfterManualDisableRemainOff() {
        app.getSharedPreferences("usage_stats_v1",0).edit().clear().commit();
        UsageStats restart=service(Runnable::run);
        assertFalse(restart.enabled());
        assertOnlyOptOutStored();
    }

    @Test public void optOutDuringGraceStopsCollectionAcrossRestart() {
        stats.startFirstReportDelay(NOW);
        stats.disable();
        UsageStats restart=service(Runnable::run);
        restart.startFirstReportDelay(NOW+UsageStats.DAY);
        restart.visibleHome(NOW+UsageStats.DAY,true);
        assertTrue(calls.isEmpty());
        assertOnlyOptOutStored();
    }

    @Test public void disabledNoDataAndNoExport() throws Exception {
        stats.disable();
        stats.frames(15,240000,1);
        stats.crash();
        stats.beginUpdate(134);
        stats.visibleHome(NOW,false);
        assertTrue(calls.isEmpty());
        assertOnlyOptOutStored();
        stats.enable();
        app.getSharedPreferences("MainActivity",0).edit().putString("weather_city","PRIVATE_CITY")
                .putBoolean(TileReflection.ENABLED,false).apply();
        DiagnosticLog.add(app,"PRIVATE_TITLE");
        stats.visibleHome(NOW,true);
        Endpoint e=calls.get(0);
        assertTrue(e.closed);
        assertFalse(e.getInstanceFollowRedirects());
        assertEquals("POST",e.getRequestMethod());
        assertEquals("https://logs.kassatka.online/v1/tv-stats",e.getURL().toString());
        assertTrue(e.getConnectTimeout()>0 && e.getReadTimeout()>0);
        JSONObject report=e.json();
        assertTrue(e.body.size()<4096);
        assertEquals(15,report.length());
        assertFalse(report.toString().contains("PRIVATE"));
        assertFalse(report.has("log"));
        assertEquals("android",report.getString("platform"));
        assertEquals(BuildConfig.VERSION_CODE,report.getInt("versionCode"));
        assertEquals(4,UUID.fromString(report.getString("installationId")).version());
        assertFalse(SettingsCopy.encode(app).contains(report.getString("installationId")));
        assertFalse(report.getJSONObject("features").getBoolean("reflection"));
        assertTrue(report.getJSONObject("features").getBoolean("videoWallpaper"));
        assertEquals(0,report.getJSONObject("totals").getInt("javaCrashes"));
        assertEquals(8,report.getJSONObject("totals").length());
        assertEquals(4,report.getJSONObject("features").length());
        String dir=System.getProperty("tv.previews");
        if (dir!=null) java.nio.file.Files.write(new File(dir,"stats-example.json").toPath(),
                report.toString(2).getBytes(StandardCharsets.UTF_8));
    }

    @Test public void visibleHomeOnlyAndIndependentOfUpdates() throws Exception {
        app.getSharedPreferences("launcher_updates",0).edit().putBoolean("auto",false).apply();
        SceneNews.toggle(new SceneStore(app).prefs);
        var ctrl=Robolectric.buildActivity(MainActivity.class).setup();
        var a=ctrl.get();
        assertTrue(stats.enabled());
        setField(a,"networkWasConnected",false);
        ctrl.windowFocusChanged(true);
        callInstanceMethod(a,"checkVisibleHome");
        assertTrue(calls.isEmpty());
        setField(a,"networkWasConnected",true);
        setField(a,"timerPanelOpen",true);
        callInstanceMethod(a,"checkVisibleHome");
        assertTrue(calls.isEmpty());
        setField(a,"timerPanelOpen",false);
        callInstanceMethod(a,"checkVisibleHome");
        assertTrue(calls.isEmpty());
        TextView notice=getField(a,"sceneNotice");
        assertEquals(View.GONE,notice.getVisibility());
        assertTrue(notice.getText().toString().isEmpty());
        assertTrue(store().getLong("firstAt",0)>0);
        app.getSharedPreferences("usage_stats_v1",0).edit().putLong("firstAt",System.currentTimeMillis()-1).apply();
        callInstanceMethod(a,"checkVisibleHome");
        assertEquals(1,calls.size());
        store().edit().putInt("attemptVersion",BuildConfig.VERSION_CODE-1).apply();
        setField(a,"networkWasConnected",false);
        callInstanceMethod(a,"checkVisibleHome");
        assertEquals(1,calls.size());
        setField(a,"networkWasConnected",true);
        setField(a,"timerPanelOpen",true);
        callInstanceMethod(a,"checkVisibleHome");
        assertEquals(1,calls.size());
        setField(a,"timerPanelOpen",false);
        callInstanceMethod(a,"checkVisibleHome");
        callInstanceMethod(a,"checkVisibleHome");
        assertEquals(2,calls.size());
        ctrl.pause().stop().destroy();
    }

    @Test public void firstHomeStillShowsNewScenes() {
        new SceneStore(app).prefs.edit().putStringSet("news_unread",
                java.util.Collections.singleton("new-scene")).apply();
        var ctrl=Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity home=ctrl.get();
        setField(home,"networkWasConnected",false);
        ctrl.windowFocusChanged(true);
        callInstanceMethod(home,"checkVisibleHome");
        TextView notice=getField(home,"sceneNotice");
        assertEquals(View.VISIBLE,notice.getVisibility());
        assertEquals(home.getString(R.string.scene_news_home,1),notice.getText().toString());
        assertTrue(calls.isEmpty());
        ctrl.pause().stop().destroy();
    }

    private android.content.SharedPreferences store() {
        return app.getSharedPreferences("usage_stats_v1",0);
    }

    private void priorVersion() {
        stats.startFirstReportDelay(NOW-60000);
        stats.visibleHome(NOW,false);
        store().edit().putInt("attemptVersion",BuildConfig.VERSION_CODE-1).commit();
    }

    @Test public void oldAttemptWithoutVersionMigratesOnce() throws Exception {
        stats.startFirstReportDelay(NOW-60000);
        stats.frames(12,240000,2);
        stats.crash();
        String id=store().getString("installationId",null);
        store().edit().remove("firstAt").putLong("attempt",NOW).putLong("sequence",41)
                .putBoolean("accepted",true).commit();
        UsageStats migrated=service(Runnable::run);
        migrated.visibleHome(NOW+1000,false);
        service(Runnable::run).visibleHome(NOW+2000,false);
        assertEquals(1,calls.size());
        JSONObject report=calls.get(0).json();
        assertEquals(id,report.getString("installationId"));
        assertEquals(42,report.getLong("sequence"));
        assertEquals(1,report.getJSONObject("totals").getInt("javaCrashes"));
        assertEquals(12,report.getJSONObject("totals").getLong("frameIntervals"));
        assertEquals(NOW,store().getLong("dailyAttempt",0));
        assertEquals(NOW+1000,store().getLong("attempt",0));
        assertEquals(BuildConfig.VERSION_CODE,store().getInt("attemptVersion",-1));
    }

    @Test public void manualUpgradeKeepsIdentityContractAndDailyDeadline() throws Exception {
        priorVersion();
        UsageStats next=service(Runnable::run);
        next.visibleHome(NOW+3600000,true);
        service(Runnable::run).visibleHome(NOW+UsageStats.DAY-1,false);
        assertEquals(2,calls.size());
        JSONObject first=calls.get(0).json(), update=calls.get(1).json();
        assertEquals(1,update.getInt("schemaVersion"));
        assertEquals(first.length(),update.length());
        first.keys().forEachRemaining(key->assertTrue(update.has(key)));
        assertEquals(15,update.length());
        assertEquals(BuildConfig.VERSION_NAME,update.getString("appVersion"));
        assertEquals(BuildConfig.VERSION_CODE,update.getInt("versionCode"));
        assertEquals(first.getString("installationId"),update.getString("installationId"));
        assertNotEquals(first.getString("reportId"),update.getString("reportId"));
        assertEquals(2,update.getLong("sequence"));
        java.nio.file.Files.write(new File(System.getProperty("tv.previews"),"stats-upgrade.json").toPath(),
                calls.get(1).body.toByteArray());
        next.visibleHome(NOW+UsageStats.DAY,false);
        assertEquals(3,calls.size());
        assertEquals(3,calls.get(2).json().getLong("sequence"));
        assertEquals(NOW+UsageStats.DAY,store().getLong("dailyAttempt",0));
    }

    @Test public void otaAndDueDailyShareOneReport() throws Exception {
        priorVersion();
        stats.beginUpdate(BuildConfig.VERSION_CODE);
        stats.submitted();
        UsageStats next=service(Runnable::run);
        next.installedVersion(BuildConfig.VERSION_CODE);
        assertEquals(1,calls.size());
        next.visibleHome(NOW+UsageStats.DAY,false);
        service(Runnable::run).visibleHome(NOW+2*UsageStats.DAY-1,false);
        assertEquals(2,calls.size());
        assertEquals(1,calls.get(1).json().getJSONObject("totals").getInt("updateInstalled"));
        assertEquals(NOW+UsageStats.DAY,store().getLong("dailyAttempt",0));
        assertEquals(BuildConfig.VERSION_CODE,store().getInt("attemptVersion",-1));
    }

    @Test public void rejectedUpgradeAndOfflineUpgradeWaitForNextDailyAttempt() throws Exception {
        priorVersion();
        for (int failure:new int[]{429,503,-1}) {
            code=failure;
            store().edit().putInt("attemptVersion",BuildConfig.VERSION_CODE-1).commit();
            int before=calls.size();
            service(Runnable::run).visibleHome(NOW+before*1000L,true);
            UsageStats restart=service(Runnable::run);
            assertTrue(restart.status().contains("Нет подтверждения"));
            restart.visibleHome(NOW+before*1000L+1,true);
            assertEquals(before+1,calls.size());
            assertEquals(NOW,store().getLong("dailyAttempt",0));
        }
        code=204;
        stats.visibleHome(NOW+UsageStats.DAY,false);
        assertEquals(5,calls.size());
        assertEquals(5,calls.get(4).json().getLong("sequence"));
        assertTrue(stats.status().contains("Принято"));
    }

    @Test public void upgradeReservedBeforeHttpAndNeverQueuedTwice() {
        priorVersion();
        ArrayList<Runnable> jobs=new ArrayList<>();
        UsageStats next=new UsageStats(app,jobs::add,()->{
            assertEquals(NOW+1,store().getLong("attempt",0));
            assertEquals(2,store().getLong("sequence",0));
            assertEquals(BuildConfig.VERSION_CODE,store().getInt("attemptVersion",-1));
            assertFalse(store().getBoolean("accepted",true));
            service(Runnable::run).visibleHome(NOW+2,false);
            assertEquals(1,calls.size());
            Endpoint e=new Endpoint(204);
            calls.add(e);
            return e;
        });
        next.visibleHome(NOW+1,false);
        next.visibleHome(NOW+UsageStats.DAY,false);
        assertEquals(1,jobs.size());
        jobs.remove(0).run();
        assertEquals(2,calls.size());
        assertTrue(next.status().contains("Принято"));
    }

    @Test public void optOutCancelsQueuedUpgradeAcrossRestart() {
        priorVersion();
        ArrayList<Runnable> jobs=new ArrayList<>();
        UsageStats next=service(jobs::add);
        next.visibleHome(NOW+1,false);
        next.disable();
        jobs.remove(0).run();
        service(Runnable::run).visibleHome(NOW+UsageStats.DAY,false);
        assertEquals(1,calls.size());
        assertOnlyOptOutStored();
    }

    @Test public void failureAndRelaunchKeepThrottleAndCounts() throws Exception {
        stats.startFirstReportDelay(NOW-60000);
        stats.crash();
        stats.frames(4,100000,2);
        code=302;
        stats.visibleHome(NOW,false);
        assertTrue(stats.status().contains("Нет подтверждения"));
        UsageStats restart=service(Runnable::run);
        restart.visibleHome(NOW+UsageStats.DAY-1,false);
        assertEquals(1,calls.size());
        code=-1;
        restart.visibleHome(NOW+UsageStats.DAY,false);
        assertTrue(restart.status().contains("Нет подтверждения"));
        code=204;
        restart.visibleHome(NOW+2*UsageStats.DAY,false);
        assertTrue(restart.status().contains("Принято"));
        JSONObject first=calls.get(0).json(), last=calls.get(2).json();
        assertEquals(3,last.getLong("sequence"));
        assertEquals(first.getString("installationId"),last.getString("installationId"));
        assertNotEquals(first.getString("reportId"),last.getString("reportId"));
        assertEquals(1,last.getJSONObject("totals").getInt("javaCrashes"));
        assertEquals(2,last.getJSONObject("totals").getInt("missedVsyncs"));
    }

    @Test public void revokeBeforeWorkerAndResetIdentity() throws Exception {
        ArrayList<Runnable> jobs=new ArrayList<>();
        stats=service(jobs::add);
        stats.startFirstReportDelay(NOW-60000);
        stats.visibleHome(NOW,true);
        stats.visibleHome(NOW+2*UsageStats.DAY,true);
        assertEquals(1,jobs.size());
        stats.disable();
        stats.enable();
        jobs.remove(0).run();
        assertTrue(calls.isEmpty());
        stats.crash();
        stats.visibleHome(NOW,true);
        jobs.remove(0).run();
        stats.disable();
        assertOnlyOptOutStored();
        stats.enable();
        stats.visibleHome(NOW,true);
        jobs.remove(0).run();
        assertNotEquals(calls.get(0).json().getString("installationId"),calls.get(1).json().getString("installationId"));
        assertEquals(0,calls.get(1).json().getJSONObject("totals").getInt("javaCrashes"));
    }

    @Test public void onlyVerifiedSourceSurvivesUpgradeAndOptOutClearsIt() throws Exception {
        stats.startFirstReportDelay(NOW-60000);
        assertNull(stats.sourceHeader());
        stats.beginUpdate(150);
        stats.sourceEvent("s3Failed");
        stats.sourceEvent("apkFallback");
        stats.verifiedSource(true);
        stats.submitted();
        UsageStats next=service(Runnable::run);
        next.installedVersion(150);
        next.installedVersion(150);
        next.visibleHome(NOW,false);
        assertEquals("v1;s3Verified=0;githubVerified=1;s3Installed=0;githubInstalled=1;"
                +"s3Failed=1;githubFailed=0;feedFallback=0;apkFallback=1",
                calls.get(0).getRequestProperty("X-Kassatka-Update-Stats"));
        assertEquals(8,calls.get(0).json().getJSONObject("totals").length());
        next.disable();
        next.sourceEvent("feedFallback");
        next.enable();
        assertNull(next.sourceHeader());
    }

    @Test public void updateOutcomesNotCountedTwice() throws Exception {
        stats.startFirstReportDelay(NOW-60000);
        stats.beginUpdate(134);
        stats.endUpdate("updateCancelled");
        stats.beginUpdate(134);
        stats.endUpdate("updateFailed");
        stats.beginUpdate(134);
        stats.submitted();
        UsageStats next=service(Runnable::run);
        next.installedVersion(134);
        next.installedVersion(134);
        next.endUpdate("updateInstalled");
        next.visibleHome(NOW,false);
        JSONObject t=calls.get(0).json().getJSONObject("totals");
        assertEquals(3,t.getInt("updateAttempts"));
        assertEquals(1,t.getInt("updateInstalled"));
        assertEquals(1,t.getInt("updateCancelled"));
        assertEquals(1,t.getInt("updateFailed"));
    }

    @Test public void revokedDuringConnectCannotSendOrRestoreState() {
        priorVersion();
        UsageStats sending=new UsageStats(app,Runnable::run,()->{
            Endpoint e=new Endpoint(204) {
                @Override public OutputStream getOutputStream() {
                    UsageStats.get(app).disable();
                    return super.getOutputStream();
                }
            };
            calls.add(e);
            return e;
        });
        setStaticField(UsageStats.class,"instance",sending);
        sending.visibleHome(NOW+1,false);
        assertEquals(0,calls.get(1).body.size());
        assertOnlyOptOutStored();
    }

    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test public void diagnosticsRefreshAndBackWithoutSending() throws Exception {
        stats.startFirstReportDelay(NOW-60000);
        stats.visibleHome(NOW,false);
        code=429;
        stats.visibleHome(NOW+UsageStats.DAY,false);
        assertEquals(NOW,store().getLong("lastAccepted",0));
        var sample=new HomeFrameSample.Series();
        sample.intervals=10; sample.nanos=166666667;
        stats.animation(false,sample);
        assertTrue(stats.animation().contains("FPS"));
        var ctrl=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=ctrl.get();
        LinearLayout rows=getField(a.panel,"options");
        rows.getChildAt(4).performClick();
        rows.findViewWithTag("tvDiagnostics").performClick();
        org.robolectric.Shadows.shadowOf(MotionDiagnostics.worker().getLooper()).idle();
        preview(a,"tv-diagnostics.png");
        TextView delivery=rows.findViewWithTag("delivery");
        assertTrue(delivery.getText().toString().contains("429"));
        assertTrue(delivery.getText().toString().contains("Последний приём"));
        assertFullyVisible(delivery);
        assertFullyVisible(rows.getChildAt(rows.getChildCount()-1));
        assertSame(rows.findViewWithTag("refreshTv"),rows.findFocus());
        key(a,KeyEvent.KEYCODE_DPAD_CENTER);
        a.onBackPressed();
        org.robolectric.Shadows.shadowOf(MotionDiagnostics.worker().getLooper()).idle();
        preview(a,"tv-system.png");
        assertSame(rows.findViewWithTag("tvDiagnostics"),rows.findFocus());
        assertFullyVisible(rows.findFocus());
        rows.findViewWithTag("usageStats").performClick();
        preview(a,"stats-failure.png");
        assertFullyVisible(rows.getChildAt(rows.getChildCount()-1));
        assertEquals(2,calls.size());
        stats.disable();
        assertFalse(stats.deliveryDetails().contains("429"));
        assertFalse(stats.animation().contains("60"));
        assertOnlyOptOutStored();
        ctrl.pause().stop().destroy();
    }

    @Test public void transportReasonsStayLocalAndSuccessClearsFailure() throws Exception {
        stats.startFirstReportDelay(NOW-60000);
        code=-1;
        stats.visibleHome(NOW,false);
        assertTrue(stats.deliveryDetails().contains("Ошибка сети"));
        code=503;
        stats.visibleHome(NOW+UsageStats.DAY,false);
        assertTrue(service(Runnable::run).deliveryDetails().contains("HTTP 503"));
        code=204;
        stats.visibleHome(NOW+2*UsageStats.DAY,false);
        assertFalse(stats.deliveryDetails().contains("503"));
        assertEquals(NOW+2*UsageStats.DAY,store().getLong("lastAccepted",0));
        assertEquals(15,calls.get(2).json().length());
    }

    @Test public void frameRatesExcludeLostReportsAndPause() {
        var series=new HomeFrameSample.Series();
        long t=1_000_000_000L, period=16_666_667L;
        series.frame(t,0,period);
        series.frame(t+period,0,period);
        series.frame(t+4*period,0,period);
        series.frame(t+7*period,2,period);
        series.frame(t+2_000_000_000L,0,period);
        assertEquals(2,series.intervals);
        assertEquals(4*period,series.nanos);
        assertEquals(2,series.missed);
    }
}
