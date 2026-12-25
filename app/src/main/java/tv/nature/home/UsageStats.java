package tv.nature.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Debug;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONException;
import org.json.JSONObject;

/** One random identity per enabled period. Never reads the diagnostic log or program data. */
final class UsageStats {
    static final String ENDPOINT="https://logs.kassatka.online/v1/tv-stats";
    static final long DAY=86_400_000L;
    private static final String ID="installationId";
    private static final String ATTEMPT="attempt", DAILY="dailyAttempt", VERSION="attemptVersion";
    // Keep the existing key for installations that have not yet opened Home.
    private static final String DISABLED="disabled", WAIT_FOR_HOME="notice", FIRST_AT="firstAt";
    private static final String PREFS="usage_stats_v1";
    private static final String[] COUNTERS={"javaCrashes","frameIntervals","frameTimeUs",
            "missedVsyncs","updateAttempts","updateInstalled","updateFailed","updateCancelled"};
    private static UsageStats instance;

    static synchronized UsageStats get(Context context) {
        if (instance==null || instance.app!=context.getApplicationContext())
            instance=new UsageStats(context,Executors.newSingleThreadExecutor(),
                    () -> (HttpsURLConnection)new URL(ENDPOINT).openConnection());
        return instance;
    }

    interface Connection { HttpsURLConnection open() throws IOException; }
    private final Context app;
    private final SharedPreferences prefs;
    private final Executor worker;
    private final Connection connection;
    private HttpsURLConnection active;
    private boolean busy;
    private String lastAnimation;

    UsageStats(Context context,Executor worker,Connection connection) {
        app=context.getApplicationContext();
        prefs=app.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
        this.worker=worker;
        this.connection=connection;
        if (!enabled() && !prefs.getBoolean(DISABLED,false)) {
            // The first 3.111 build cleared the entire XML on opt-out. An untouched
            // installation never wrote the file. Preserve an existing empty store.
            java.io.File old=new java.io.File(app.getDataDir(),"shared_prefs/"+PREFS+".xml");
            if (old.exists()) prefs.edit().putBoolean(DISABLED,true).apply();
            else prefs.edit().putString(ID,UUID.randomUUID().toString()).putBoolean(WAIT_FOR_HOME,true).apply();
        }
    }

    boolean enabled() { return prefs.contains(ID); }

    synchronized void enable() {
        if (!enabled()) prefs.edit().clear().putString(ID,UUID.randomUUID().toString()).apply();
    }

    void disable() {
        HttpsURLConnection pending;
        synchronized (this) {
            prefs.edit().clear().putBoolean(DISABLED,true).apply();
            lastAnimation=null;
            pending=active;
        }
        if (pending!=null) new Thread(()->{
            try { pending.disconnect(); } catch (RuntimeException ignored) {}
        },"StatsCancel").start();
    }

    synchronized String status() {
        if (!enabled()) return UiLanguage.text(R.string.ui_off_541,"Выключено");
        if (busy) return UiLanguage.text(R.string.ui_sending,"Идёт отправка");
        long last=prefs.getLong(ATTEMPT,0);
        if (last==0) return UiLanguage.text(R.string.ui_enabled_first_report_from_home,"Включено · Первая отправка с главного экрана");
        return (prefs.getBoolean("accepted",false)?(UiLanguage.text(R.string.ui_accepted_by_server,"Принято сервером ·") + " "):(UiLanguage.text(R.string.ui_not_confirmed,"Нет подтверждения ·") + " "))+date(last);
    }

    private static String date(long time) {
        return new java.text.SimpleDateFormat("dd.MM.yyyy HH:mm",java.util.Locale.getDefault())
                .format(new java.util.Date(time));
    }

    synchronized String deliveryDetails() {
        if (!enabled()) return UiLanguage.text(R.string.ui_statistics_disabled,"Статистика выключена");
        if (count(ATTEMPT)==0) return status();
        long ok=prefs.getLong("lastAccepted",prefs.getBoolean("accepted",false)?count(ATTEMPT):0);
        String result=ok>0?(UiLanguage.text(R.string.ui_last_accepted,"Последний приём ·") + " ")+date(ok):UiLanguage.text(R.string.ui_no_reports_accepted_yet,"Принятых отчётов пока нет");
        if (busy) return result+("\n" + UiLanguage.text(R.string.ui_sending,"Идёт отправка"));
        if (prefs.getBoolean("accepted",false) || count(ATTEMPT)==0) return result;
        int code=prefs.getInt("result",0);
        String reason=code==429?UiLanguage.text(R.string.ui_reporting_limit_429,"Лимит отчётов (429)"):code>0?(UiLanguage.text(R.string.ui_http_response,"Ответ сервера HTTP") + " ")+code:
                code==-1?UiLanguage.text(R.string.ui_network_error,"Ошибка сети"):code==-2?UiLanguage.text(R.string.ui_timeout,"Время ожидания истекло"):
                code==-3?UiLanguage.text(R.string.ui_tls_error,"Ошибка TLS"):code==-4?UiLanguage.text(R.string.ui_cannot_prepare_report,"Ошибка подготовки отчёта"):UiLanguage.text(R.string.ui_unconfirmed,"Нет подтверждения");
        return result+"\n"+reason+" · "+date(count(ATTEMPT));
    }

    synchronized String animation() {
        if (!enabled()) return UiLanguage.text(R.string.ui_fps_tracking_disabled,"Замер FPS отключён");
        return lastAnimation==null?UiLanguage.text(R.string.ui_fps_move_between_tiles,"FPS · пройдите по плиткам"):lastAnimation;
    }

    synchronized void animation(boolean launch,HomeFrameSample.Series sample) {
        if (!enabled() || sample.intervals<2 || sample.nanos<=0) return;
        lastAnimation=String.format(java.util.Locale.getDefault(),UiLanguage.text(R.string.ui_s_1f_fps_missed_d,"%s · %.1f FPS · пропусков %d%s"),
                launch?UiLanguage.text(R.string.ui_launch,"Запуск"):UiLanguage.text(R.string.ui_focus,"Фокус"),sample.intervals*1e9/sample.nanos,sample.missed,
                sample.lost==0?"":(" " + UiLanguage.text(R.string.ui_partial,"(частично)")));
    }

    private long count(String key) { return prefs.getLong(key,0); }

    synchronized void crash() {
        // The process may exit immediately after the default exception handler runs.
        if (enabled()) prefs.edit().putLong("javaCrashes",count("javaCrashes")+1).commit();
    }

    synchronized void frames(long intervals,long micros,long missed) {
        if (!enabled() || intervals<=0 || micros<=0) return;
        prefs.edit().putLong("frameIntervals",count("frameIntervals")+intervals)
                .putLong("frameTimeUs",count("frameTimeUs")+micros)
                .putLong("missedVsyncs",count("missedVsyncs")+missed).apply();
    }

    synchronized void beginUpdate(int target) {
        if (!enabled()) return;
        prefs.edit().putLong("updateAttempts",count("updateAttempts")+1)
                .putInt("target",target).remove("submitted").remove("apkSource").apply();
    }

    private static final String[] SOURCE_COUNTS={"s3Verified","githubVerified","s3Installed","githubInstalled",
            "s3Failed","githubFailed","feedFallback","apkFallback"};

    synchronized void sourceEvent(String key) {
        if (enabled()) prefs.edit().putLong(key,count(key)+1).apply();
    }

    synchronized void verifiedSource(boolean mirror) {
        if (!enabled() || !prefs.contains("target")) return;
        String source=mirror?"github":"s3";
        String key=source+"Verified";
        prefs.edit().putLong(key,count(key)+1).putString("apkSource",source).apply();
    }

    // Keep v1 JSON unchanged for collectors which reject unknown fields.
    synchronized String sourceHeader() {
        if (!enabled()) return null;
        StringBuilder header=new StringBuilder("v1");
        boolean used=false;
        for (String key:SOURCE_COUNTS) {
            long value=count(key);
            if (value>0) used=true;
            header.append(';').append(key).append('=').append(value);
        }
        return used?header.toString():null;
    }

    synchronized void submitted() {
        // Package replacement often kills the old process before STATUS_SUCCESS.
        if (enabled() && prefs.contains("target")) prefs.edit().putBoolean("submitted",true).commit();
    }

    synchronized void installedVersion(int current) {
        if (prefs.getBoolean("submitted",false) && current==prefs.getInt("target",-1))
            endUpdate("updateInstalled");
    }

    synchronized void endUpdate(String outcome) {
        if (!enabled() || !prefs.contains("target")) return;
        SharedPreferences.Editor change=prefs.edit().remove("target").remove("submitted").remove("apkSource");
        String source=prefs.getString("apkSource",null);
        if (source!=null && "updateInstalled".equals(outcome)) {
            String key=source+"Installed";
            change.putLong(key,count(key)+1);
        }
        change.putLong(outcome,count(outcome)+1).apply();
    }

    synchronized void startFirstReportDelay(long now) {
        if (!prefs.getBoolean(WAIT_FOR_HOME,false) || now<=0) return;
        prefs.edit().remove(WAIT_FOR_HOME).putLong(FIRST_AT,now+60_000L).apply();
    }

    // Invoked only from the visible Home network check, independently of the OTA toggle.
    synchronized void visibleHome(long now,boolean videoWallpaper) {
        if (!enabled() || busy || now<=0 || prefs.getBoolean(WAIT_FOR_HOME,false)) return;
        long first=prefs.getLong(FIRST_AT,0);
        if (first>now) return;
        // Before 3.117 every attempt was a daily one. A missing version marker
        // on an existing installation allows one report without moving that date.
        long daily=prefs.getLong(DAILY,prefs.getLong(ATTEMPT,0));
        boolean due=daily<=0 || now<daily || now-daily>=DAY;
        if (!due && prefs.getInt(VERSION,-1)==BuildConfig.VERSION_CODE) return;
        String id=prefs.getString(ID,null);
        busy=true;
        try {
            worker.execute(()->send(id,now,due?now:daily,videoWallpaper));
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            busy=false;
        }
    }

    private void send(String id,long now,long daily,boolean videoWallpaper) {
        HttpsURLConnection http=null;
        int result=-4;
        try {
            long seq;
            synchronized (this) {
                if (!id.equals(prefs.getString(ID,null))) return;
                seq=count("sequence")+1;
                // Reserve on the worker before HTTP, even if the server later
                // rejects the report. Serialize with opt-out and identity reset.
                SharedPreferences.Editor reservation=prefs.edit().remove("result");
                if (prefs.getBoolean("accepted",false) && !prefs.contains("lastAccepted"))
                    reservation.putLong("lastAccepted",count(ATTEMPT));
                if (!reservation.remove(FIRST_AT).putLong(ATTEMPT,now).putLong(DAILY,daily)
                        .putInt(VERSION,BuildConfig.VERSION_CODE).putLong("sequence",seq)
                        .putBoolean("accepted",false).commit()) return;
            }
            String sources=sourceHeader();
            byte[] data=payload(id,seq,videoWallpaper);
            if (data==null || data.length>4096) return;
            http=connection.open();
            synchronized (this) {
                if (!id.equals(prefs.getString(ID,null))) return;
                active=http;
            }
            http.setInstanceFollowRedirects(false);
            http.setUseCaches(false);
            http.setConnectTimeout(5000);
            http.setReadTimeout(7000);
            http.setRequestMethod("POST");
            http.setRequestProperty("Content-Type","application/json; charset=utf-8");
            http.setRequestProperty("User-Agent","Kassatka-TV/Stats-1");
            if (sources!=null) http.setRequestProperty("X-Kassatka-Update-Stats",sources);
            http.setDoOutput(true);
            http.setFixedLengthStreamingMode(data.length);
            try (OutputStream out=http.getOutputStream()) {
                if (!id.equals(prefs.getString(ID,null))) return;
                out.write(data);
            }
            result=http.getResponseCode();
        } catch (java.net.SocketTimeoutException timeout) {
            result=-2;
        } catch (javax.net.ssl.SSLException tls) {
            result=-3;
        } catch (IOException offline) {
            result=-1;
        } catch (JSONException | RuntimeException ignored) {
            result=-4;
        } finally {
            if (http!=null) try { http.disconnect(); } catch (RuntimeException ignored) {}
            synchronized (this) {
                active=null;
                busy=false;
                if (id.equals(prefs.getString(ID,null))) {
                    SharedPreferences.Editor state=prefs.edit().putBoolean("accepted",result==204)
                            .putInt("result",result);
                    if (result==204) state.putLong("lastAccepted",now);
                    state.apply();
                }
            }
        }
    }

    private JSONObject counters() throws JSONException {
        JSONObject totals=new JSONObject();
        for (String key:COUNTERS) totals.put(key,count(key));
        return totals;
    }

    private byte[] payload(String id,long seq,boolean videoWallpaper) throws JSONException {
        JSONObject totals;
        synchronized (this) {
            if (!id.equals(prefs.getString(ID,null))) return null;
            totals=counters();
        }
        SharedPreferences home=app.getSharedPreferences("MainActivity",Context.MODE_PRIVATE);
        JSONObject features=new JSONObject().put("resume",WatchNext.enabled(home))
                .put("contextShelf",home.getBoolean(ContextShelf.ENABLED,true))
                .put("reflection",TileReflection.enabled(home)).put("videoWallpaper",videoWallpaper);
        String remote="unknown";
        try {
            remote=RemoteKeyService.isConnected()?"connected":
                    RemoteKeyService.isEnabled(app)?"disconnected":"disabled";
        } catch (RuntimeException ignored) {}
        int pss=0;
        try {
            Debug.MemoryInfo memory=new Debug.MemoryInfo();
            Debug.getMemoryInfo(memory);
            pss=memory.getTotalPss();
        } catch (RuntimeException ignored) {}
        return new JSONObject().put("schemaVersion",1).put("platform","android")
                .put("installationId",id).put("reportId",UUID.randomUUID().toString()).put("sequence",seq)
                .put("appVersion",BuildConfig.VERSION_NAME).put("versionCode",BuildConfig.VERSION_CODE)
                .put("manufacturer",DiagnosticReport.device(Build.MANUFACTURER,80))
                .put("model",DiagnosticReport.device(Build.MODEL,80))
                .put("osVersion",DiagnosticReport.device(Build.VERSION.RELEASE,32))
                .put("apiLevel",Build.VERSION.SDK_INT).put("pssKiB",pss>0?pss:JSONObject.NULL)
                .put("remoteService",remote).put("features",features).put("totals",totals)
                .toString().getBytes(StandardCharsets.UTF_8);
    }
}
