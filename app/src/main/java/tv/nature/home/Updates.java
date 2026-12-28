package tv.nature.home;

import android.content.*;
import android.content.pm.PackageInstaller;
import android.os.*;
import java.io.*;
import java.util.UUID;
import java.util.concurrent.ExecutorService;

/** State transitions run on the main thread. Only the settings page may start an install. */
final class Updates {
    private static Updates instance;
    static Updates get(Context c) {
        if (instance==null) instance=new Updates(c,UpdateFeed::https);
        return instance;
    }

    private static final long DAY=86400000L;
    private static final long[] DELAYS={DAY,15*60_000L,60*60_000L,6*3600_000L,DAY};
    private final Context app;
    private final SharedPreferences prefs;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=IdleWorkers.pool(1);
    private final UpdateFeed.Transport transport;
    private SettingsPanel screen;
    private UpdateFeed.Release available;
    private String status;
    private String statusLocale;
    private String token;
    private int session=-1;
    private boolean checking, downloading, awaiting;
    private volatile boolean cancelled;

    Updates(Context c,UpdateFeed.Transport transport) {
        app=c.getApplicationContext();
        this.transport=transport;
        prefs=app.getSharedPreferences("launcher_updates",Context.MODE_PRIVATE);
        status=prefs.getString("status",null);
        statusLocale=prefs.getString("statusLocale","ru");
        if (prefs.getInt("installed",0)!=BuildConfig.VERSION_CODE) {
            status=UiLanguage.text(R.string.ui_no_checks_for_this_version,"Проверок для этой версии пока не было");
        } else if (lastTime()==0) {
            status=UiLanguage.text(R.string.ui_no_result_select_check_now,"Нет результата. Выберите «Проверить сейчас».");
        } else if (recent(System.currentTimeMillis())) {
            try {
                available=newer(UpdateFeed.parse(prefs.getString("index","")));
                if (available!=null) available.github=prefs.getBoolean("github",false);
            }
            catch (UpdateFeed.Invalid ignored) {}
        } else if (lastTime()!=0) status=UiLanguage.text(R.string.ui_data_expired_check_for_updates,"Данные устарели. Проверьте обновления.");
    }

    static UpdateFeed.Release newer(UpdateFeed.Release r) {
        return r!=null && r.code>BuildConfig.VERSION_CODE && !r.name.equals(BuildConfig.VERSION_NAME) ? r : null;
    }

    boolean auto() { return prefs.getBoolean("auto",true); }
    void toggle() { prefs.edit().putBoolean("auto",!auto()).apply(); }
    long lastTime() {
        if (prefs.getInt("installed",0)!=BuildConfig.VERSION_CODE) return 0;
        // Legacy attempts can contain a placeholder instead of a real result.
        return prefs.getLong("completed",0);
    }
    boolean busy() { return checking || downloading || session>=0; }
    boolean downloading() { return downloading; }
    String status() {
        if (busy() || UiLanguage.code().equals(statusLocale)) return status;
        if (lastTime()==0) return UiLanguage.text(R.string.ui_no_checks_for_this_version,"Проверок для этой версии пока не было");
        if (!recent(System.currentTimeMillis()) || !prefs.contains("index"))
            return UiLanguage.text(R.string.ui_check_for_updates_again,"Проверьте обновления заново");
        return available==null ? UiLanguage.text(R.string.ui_up_to_date,"Новых версий нет")
                : UiLanguage.text(R.string.ui_update_available,"Доступно обновление");
    }
    UpdateFeed.Release offer() { return available; }
    boolean allowed() {
        try { return app.getPackageManager().canRequestPackageInstalls(); }
        catch (RuntimeException unavailable) { return false; }
    }
    private boolean recent(long now) {
        long last=prefs.getLong("attempt",0);
        int failures=prefs.getInt("failures",0);
        long delay=failures>0?DELAYS[Math.min(failures,DELAYS.length-1)]:DAY;
        return last>0 && now>=last && now-last<delay;
    }

    void attach(SettingsPanel activity) { screen=activity; }
    void detach(SettingsPanel activity) {
        if (screen!=activity) return;
        screen=null;
        if (downloading) cancel();
        if (session>=0 && !awaiting) finish(UiLanguage.text(R.string.ui_installation_canceled,"Установка отменена"),true,"updateCancelled");
    }
    private void update(String text) {
        status=text;
        statusLocale=UiLanguage.code();
        if (screen!=null) screen.renderUpdates();
    }
    void check(boolean manual) {
        long now=System.currentTimeMillis();
        if (busy() || (!manual && (!auto() || recent(now)))) return;
        checking=true;
        available=null;
        // A killed process leaves an interrupted attempt on the same bounded backoff.
        int failures=Math.min(DELAYS.length-1,prefs.getInt("failures",0)+1);
        prefs.edit().putLong("attempt",now).putInt("installed",BuildConfig.VERSION_CODE)
                .putInt("failures",failures)
                .remove("index").remove("completed").remove("status").apply();
        update(UiLanguage.text(R.string.ui_checking_for_updates,"Проверяем обновления…"));
        worker.execute(() -> {
            DiagnosticLog.add(app,"Update check started " + (manual ? "manual" : "auto")
                    + " v" + BuildConfig.VERSION_NAME);
            try {
                Index chosen=readIndex();
                ui.post(() -> {
                    available=newer(chosen.release);
                    String text=available==null ? UiLanguage.text(R.string.ui_up_to_date,"Новых версий нет") : UiLanguage.text(R.string.ui_update_available,"Доступно обновление");
                    completeCheck(text,chosen.raw,available==null ? "no update" : "available " + available.code,false);
                });
            } catch (Exception error) {
                String text=error instanceof UpdateFeed.Invalid ? UiLanguage.text(R.string.ui_invalid_update_metadata,"Некорректное описание обновления")
                        : UiLanguage.text(R.string.ui_server_unavailable_check_network,"Сервер недоступен. Проверьте подключение к сети.");
                boolean transientFailure=error instanceof IOException && !(error instanceof UpdateFeed.Invalid);
                ui.post(() -> completeCheck(text,null,"failed " + error.getClass().getSimpleName(),transientFailure));
            }
        });
    }

    private void completeCheck(String text,String index,String event,boolean retry) {
        SharedPreferences.Editor result=prefs.edit().putLong("completed",System.currentTimeMillis())
                .putBoolean("github",available!=null && available.github)
                .putString("index",index).putString("status",text).putString("statusLocale",UiLanguage.code());
        if (!retry) result.remove("failures");
        result.apply();
        checking=false;
        DiagnosticLog.add(app,"Update check " + event);
        update(text);
    }

    void cancel() {
        if (!downloading) return;
        cancelled=true;
        update(UiLanguage.text(R.string.ui_canceling_download,"Отменяем загрузку…"));
    }

    void install() {
        if (screen==null || busy() || available==null) return;
        if (!allowed()) {
            update(UiLanguage.text(R.string.ui_allow_installation_in_android_settings,"Для установки требуется ваше разрешение в настройках Android."));
            return;
        }
        UpdateFeed.Release selected=available;
        UsageStats.get(app).beginUpdate(selected.code);
        cancelled=false;
        downloading=true;
        update(UiLanguage.text(R.string.ui_downloading_and_verifying_apk,"Загружаем и проверяем APK…"));
        worker.execute(() -> prepare(selected));
    }

    private void event(String action,boolean mirror) {
        DiagnosticLog.add(app,"Update "+action+" "+(mirror?"github":"s3"));
    }

    static final class Index {
        final String raw;
        final UpdateFeed.Release release;

        Index(String raw,boolean github) throws UpdateFeed.Invalid {
            this.raw=raw;
            release=UpdateFeed.parse(raw);
            if (release!=null) release.github=github;
        }
    }

    private Index fetch(boolean github) throws IOException {
        try {
            Index index=new Index(UpdateFeed.read(github ? ignored -> transport.open(UpdateFeed.MIRROR) : transport),github);
            event("feed",github);
            return index;
        } catch (IOException e) {
            event("feed-failed",github);
            throw e;
        }
    }

    Index readIndex() throws IOException {
        Index s3=null, github=null;
        IOException primaryError=null;
        try { s3=fetch(false); }
        catch (IOException e) { primaryError=e; }
        if (cancelled && downloading) throw new InterruptedIOException();
        try { github=fetch(true); }
        catch (IOException e) {
            if (s3==null) throw primaryError;
        }
        Index chosen;
        if (s3==null) {
            // A malformed primary response or a TLS failure is not an outage.
            if (!UpdateFeed.unavailable(primaryError)) throw primaryError;
            event("fallback",true);
            UsageStats.get(app).sourceEvent("feedFallback");
            chosen=github;
        } else if (s3.release==null || github==null || github.release==null) {
            // An explicit withdrawal on the primary channel also stops a stale mirror.
            chosen=s3;
        } else {
            UpdateFeed.Release a=s3.release, b=github.release;
            if (a.code==b.code && !a.sameAs(b)) {
                DiagnosticLog.add(app,"Update conflict "+a.code);
                throw new UpdateFeed.Invalid();
            }
            chosen=b.code>a.code ? github : s3;
        }
        if (chosen.release!=null) event("selected",chosen.release.github);
        return chosen;
    }

    boolean download(UpdateFeed.Release live,File file) throws Exception {
        try {
            return downloadFrom(live,file,live.github);
        } catch (IOException e) {
            if (cancelled || !UpdateFeed.unavailable(e)) throw e;
            event("fallback",!live.github);
            UsageStats.get(app).sourceEvent("apkFallback");
            // Retry the same artifact once, with a fresh file and the original size and digest.
            return downloadFrom(live,file,!live.github);
        }
    }

    private boolean downloadFrom(UpdateFeed.Release live,File file,boolean mirror) throws Exception {
        UpdateInstall.active(() -> cancelled);
        event("attempt",mirror);
        try {
            UpdateInstall.download(mirror ? ignored -> transport.open(UpdateFeed.mirrorApk(live)) : transport,
                    live,file,() -> cancelled);
            return mirror;
        } catch (IOException e) {
            if (cancelled) throw e;
            failedSource(mirror);
            throw e;
        }
    }

    private void failedSource(boolean mirror) {
        event("failed",mirror);
        UsageStats.get(app).sourceEvent(mirror?"githubFailed":"s3Failed");
    }

    private void prepare(UpdateFeed.Release selected) {
        File file=null;
        try {
            // Revalidate the offer in case the channel was withdrawn after the check.
            UpdateFeed.Release live=newer(readIndex().release);
            if (!selected.sameAs(live)) {
                ui.post(() -> {
                    available=null;
                    // The user may cancel while the mirror is still returning the index.
                    UsageStats.get(app).endUpdate(cancelled ? "updateCancelled" : "updateFailed");
                    prefs.edit().remove("index").putString("status",UiLanguage.text(R.string.ui_check_for_updates_again,"Проверьте обновления заново")).apply();
                    downloading=false;
                    update(cancelled ? UiLanguage.text(R.string.ui_download_canceled,"Загрузка отменена")
                            : UiLanguage.text(R.string.ui_release_changed_or_withdrawn_check,"Релиз изменён или отозван. Проверьте обновления заново."));
                });
                return;
            }
            file=File.createTempFile("update-", ".apk",app.getCacheDir());
            boolean mirror=download(live,file);
            UpdateInstall.active(() -> cancelled);
            try { UpdateInstall.verifyArchive(app,file,live); }
            catch (Exception invalid) {
                if (!cancelled) failedSource(mirror);
                throw invalid;
            }
            event("verified",mirror);
            UsageStats.get(app).verifiedSource(mirror);
            int id=UpdateInstall.stage(app,file,() -> cancelled);
            // Flush the pending install on the download worker before handing off to Android.
            // The UI rechecks focus and cancellation and clears the marker on every refusal.
            try {
                if (!cancelled) UsageStats.get(app).submitted();
            } catch (RuntimeException failed) {
                UpdateInstall.abandon(app,id);
                throw failed;
            }
            ui.post(() -> {
                downloading=false;
                session=id;
                if (cancelled || screen==null || !screen.hasWindowFocus() || !allowed()) {
                    finish(UiLanguage.text(R.string.ui_installation_canceled,"Установка отменена"),true,"updateCancelled");
                    return;
                }
                token="tv.nature.home.UPDATE."+UUID.randomUUID();
                try {
                    UpdateInstall.commit(app,id,token);
                    update(UiLanguage.text(R.string.ui_waiting_for_android_confirmation,"Ожидаем подтверждения Android…"));
                } catch (Exception unavailable) { finish(UiLanguage.text(R.string.ui_cannot_open_installer,"Не удалось открыть установщик Android"),true); }
            });
        } catch (Exception error) {
            String text=error instanceof UpdateInstall.Failure ? error.getMessage()
                    : error instanceof UpdateFeed.Invalid ? UiLanguage.text(R.string.ui_damaged_update_metadata,"Описание обновления повреждено")
                    : error instanceof SecurityException ? UiLanguage.text(R.string.ui_installation_blocked,"Система запретила установку")
                    : app.getCacheDir().getUsableSpace()<selected.bytes+8L*1024*1024 ? UiLanguage.text(R.string.ui_not_enough_space_534,"Не хватает свободного места")
                    : UiLanguage.text(R.string.ui_cannot_download_or_verify_apk,"Не удалось получить или проверить APK. Повторите попытку.");
            ui.post(() -> {
                downloading=false;
                UsageStats.get(app).endUpdate(cancelled ? "updateCancelled" : "updateFailed");
                update(cancelled ? UiLanguage.text(R.string.ui_download_canceled,"Загрузка отменена") : text);
            });
        } finally {
            if (file!=null && file.exists() && !file.delete())
                android.util.Log.w("KassatkaUpdate","Temporary file cleanup deferred to Android cache");
        }
    }

    private void finish(String message,boolean abandon) {
        finish(message,abandon,"updateFailed");
    }

    private void finish(String message,boolean abandon,String outcome) {
        UsageStats.get(app).endUpdate(outcome);
        if (abandon) UpdateInstall.abandon(app,session);
        session=-1;
        token=null;
        awaiting=false;
        update(message);
    }

    @SuppressWarnings("deprecation")
    void onStatus(Intent result) {
        if (token==null || !token.equals(result.getAction())
                || result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID,-1)!=session) return;
        int code=result.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE);
        switch (code) {
            case PackageInstaller.STATUS_PENDING_USER_ACTION:
                Intent confirmation=result.getParcelableExtra(Intent.EXTRA_INTENT);
                if (screen==null || !screen.hasWindowFocus() || confirmation==null || awaiting) {
                    finish(UiLanguage.text(R.string.ui_installation_canceled,"Установка отменена"),true,"updateCancelled");
                    return;
                }
                try {
                    awaiting=true;
                    screen.startActivityForResult(confirmation,SettingsPanel.CONFIRM_UPDATE);
                } catch (RuntimeException e) { finish(UiLanguage.text(R.string.ui_android_confirmation_unavailable,"Подтверждение Android недоступно"),true); }
                return;
            case PackageInstaller.STATUS_SUCCESS: finish(UiLanguage.text(R.string.ui_update_installed,"Обновление установлено"),false,"updateInstalled"); return;
            case PackageInstaller.STATUS_FAILURE_ABORTED: finish(UiLanguage.text(R.string.ui_installation_canceled,"Установка отменена"),false,"updateCancelled"); return;
            case PackageInstaller.STATUS_FAILURE_BLOCKED: finish(UiLanguage.text(R.string.ui_system_blocked_installation,"Установка запрещена системой"),false); return;
            case PackageInstaller.STATUS_FAILURE_STORAGE: finish(UiLanguage.text(R.string.ui_not_enough_space,"Недостаточно места на ТВ"),false); return;
            case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE: finish(UiLanguage.text(R.string.ui_incompatible_tv,"Версия несовместима с ТВ"),false); return;
            default: finish(UiLanguage.text(R.string.ui_android_rejected_the_update,"Android отклонил обновление"),false);
        }
    }

    void confirmationClosed() {
        int pending=session;
        ui.postDelayed(() -> {
            if (awaiting && session==pending && installerGone(pending)) finish(UiLanguage.text(R.string.ui_installation_canceled,"Установка отменена"),false,"updateCancelled");
        },1500);
    }
    private boolean installerGone(int id) {
        try { return UpdateInstall.installer(app).getSessionInfo(id)==null; }
        catch (RuntimeException ignored) { return true; }
    }
}
