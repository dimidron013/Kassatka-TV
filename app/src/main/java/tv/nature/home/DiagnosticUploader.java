package tv.nature.home;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.JsonReader;
import android.util.JsonToken;
import java.io.*;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;

final class DiagnosticUploader {
    static final String ENDPOINT="https://logs.kassatka.online/v1/tv-logs";
    private static String unknown() { return UiLanguage.text(R.string.ui_delivery_unconfirmed_email_may_have,"Отправка не подтверждена. Письмо могло быть принято."); }
    private static final int TIMEOUT=35000;
    private static final Handler UI=new Handler(Looper.getMainLooper());
    private static final ScheduledExecutorService TIMER=IdleWorkers.timer();
    private static DiagnosticUploader active;

    interface Transport { Result send(byte[] body) throws IOException; }
    interface Observer { void changed(); }
    static final class Result {
        final String text;
        final boolean retry;
        final int waitSeconds;
        Result(String text,boolean retry,int waitSeconds) {
            this.text=text;
            this.retry=retry;
            this.waitSeconds=waitSeconds;
        }
    }

    final DiagnosticReport report;
    private final Transport transport;
    private WeakReference<Observer> observer=new WeakReference<>(null);
    Result result;
    boolean sending;
    private long blockedUntil,firstAttempt=-1;

    static DiagnosticUploader active() { return active; }

    static DiagnosticUploader open(Context context) {
        return active!=null ? active : capture(context);
    }

    static DiagnosticUploader capture(Context context) {
        Context app=context.getApplicationContext();
        return new DiagnosticUploader(DiagnosticReport.capture(app), new Http(app));
    }

    DiagnosticUploader(DiagnosticReport report,Transport transport) {
        this.report=report;
        this.transport=transport;
    }
    void attach(Observer listener) { observer=new WeakReference<>(listener); }
    void detach(Observer listener) { if (observer.get()==listener) observer.clear(); }
    private void changed() {
        Observer listener=observer.get();
        if (listener!=null) listener.changed();
    }
    long waitSeconds() { return Math.max(0,(blockedUntil-SystemClock.elapsedRealtime()+999)/1000); }

    // Only the foreground confirmation button calls this method. No automatic retries.
    void send() {
        if (!report.sendable() || sending || result!=null && !result.retry) return;
        if (active!=null || waitSeconds()>0) { changed(); return; }
        long now=SystemClock.elapsedRealtime();
        if (firstAttempt<0) firstAttempt=now;
        if (now-firstAttempt>=TimeUnit.HOURS.toMillis(23)) {
            result=new Result(UiLanguage.text(R.string.ui_log_expired_open_it_again,"Снимок устарел. Откройте журнал заново."),false,0);
            changed();
            return;
        }
        active=this;
        sending=true;
        changed();
        new Thread(()->{
            Result outcome;
            try { outcome=transport.send(report.body); }
            catch (Exception e) { outcome=uncertain(); }
            Result done=outcome;
            UI.post(()->{
                active=null;
                sending=false;
                result=done;
                blockedUntil=SystemClock.elapsedRealtime()+done.waitSeconds*1000L;
                changed();
            });
        },"TV-log-upload").start();
    }

    static Result uncertain() { return new Result(unknown(),true,0); }

    static Result response(int code,String retryAfter,InputStream in) throws IOException {
        int delay=0;
        if (retryAfter!=null && retryAfter.matches("[0-9]{1,9}"))
            delay=Math.min(86400,Integer.parseInt(retryAfter));
        if (code==429) return new Result(UiLanguage.text(R.string.ui_too_many_attempts_try_later,"Слишком много попыток. Попробуйте позже."),true,delay);
        if (code==400 || code==413 || code==415)
            return new Result(UiLanguage.text(R.string.ui_server_rejected_log_size_or,"Сервис отклонил формат или размер журнала."),false,0);
        if (in==null) return uncertain();
        byte[] buffer=new byte[4097];
        int total=0;
        while (total<buffer.length) {
            int n=in.read(buffer,total,buffer.length-total);
            if (n<0) break;
            if (n==0) return uncertain();
            total+=n;
        }
        if (total==buffer.length) return uncertain();
        String status=null,id=null;
        try (JsonReader r=new JsonReader(new StringReader(StandardCharsets.UTF_8.newDecoder()
                .decode(ByteBuffer.wrap(buffer,0,total)).toString()))) {
            r.beginObject();
            while (r.hasNext()) {
                String key=r.nextName();
                if (r.peek()!=JsonToken.STRING) return uncertain();
                if ("status".equals(key) && status==null) status=r.nextString();
                else if ("reportId".equals(key) && id==null) id=r.nextString();
                else return uncertain();
            }
            r.endObject();
            if (r.peek()!=JsonToken.END_DOCUMENT || id!=null && !id.matches("[A-F0-9]{12}")) return uncertain();
        } catch (IOException | RuntimeException e) { return uncertain(); }
        String number=id==null?"":" № "+id;
        if (code==200 && "accepted".equals(status) && id!=null)
            return new Result(UiLanguage.text(R.string.ui_mail_server_accepted_log,"Почтовый сервер принял журнал")+number,false,0);
        if (code==409 && "conflict".equals(status))
            return new Result(UiLanguage.text(R.string.ui_request_id_in_use_reopen,"Номер запроса занят. Откройте журнал заново."),false,0);
        if (code==409 && "processing".equals(status))
            return new Result(UiLanguage.text(R.string.ui_processing_log,"Сервер обрабатывает журнал")+number+UiLanguage.text(R.string.ui_check_later,". Проверьте позже."),true,Math.max(5,delay));
        if ((code==409 || code==504) && "unknown".equals(status))
            return new Result(UiLanguage.text(R.string.ui_delivery_unconfirmed,"Отправка не подтверждена")+number+UiLanguage.text(R.string.ui_contact_support,". Уточните у поддержки."),false,0);
        if (code==502 && "mail_refused".equals(status)
                || code==503 && ("unavailable".equals(status) || "busy".equals(status)))
            return new Result(UiLanguage.text(R.string.ui_service_unavailable_try_later,"Сервис временно недоступен. Попробуйте позже."),true,delay);
        return uncertain();
    }

    static final class Http implements Transport {
        private final Context app;
        Http(Context app) { this.app=app; }
        @Override public Result send(byte[] body) throws IOException {
            ConnectivityManager cm=app.getSystemService(ConnectivityManager.class);
            NetworkCapabilities network=cm==null?null:cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (network==null || !network.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
                return new Result(UiLanguage.text(R.string.ui_no_internet_check_network,"Нет подключения к интернету. Проверьте сеть."),true,0);
            return post((HttpsURLConnection)new URL(ENDPOINT).openConnection(),body);
        }

        static Result post(HttpsURLConnection http,byte[] body) throws IOException {
            http.setConnectTimeout(8000);
            http.setReadTimeout(30000);
            http.setUseCaches(false);
            http.setInstanceFollowRedirects(false);
            http.setRequestMethod("POST");
            http.setDoOutput(true);
            http.setFixedLengthStreamingMode(body.length);
            http.setRequestProperty("Content-Type","application/json; charset=utf-8");
            http.setRequestProperty("Accept","application/json");
            http.setRequestProperty("Accept-Encoding","identity");
            ScheduledFuture<?> deadline=TIMER.schedule(http::disconnect,TIMEOUT,TimeUnit.MILLISECONDS);
            boolean writing=false;
            try {
                try (OutputStream out=http.getOutputStream()) {
                    writing=true;
                    out.write(body);
                }
                int code=http.getResponseCode();
                if (code>=300 && code<400) return uncertain();
                String mime=http.getContentType();
                if (mime==null || !"application/json".equalsIgnoreCase(mime.split(";",2)[0].trim()))
                    return code==429?response(code,http.getHeaderField("Retry-After"),null):uncertain();
                try(InputStream in=code>=400?http.getErrorStream():http.getInputStream()) {
                    return response(code,http.getHeaderField("Retry-After"),in);
                }
            } catch (IOException e) {
                return writing?uncertain():new Result(UiLanguage.text(R.string.ui_cannot_reach_service_check_network,"Нет связи с сервисом. Проверьте сеть."),true,0);
            } finally {
                deadline.cancel(false);
                http.disconnect();
            }
        }
    }
}
