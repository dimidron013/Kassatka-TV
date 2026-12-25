package tv.nature.home;

import android.app.Application;

public final class LauncherApplication extends Application {
    @Override public void onCreate() {
        super.onCreate();
        UiLanguage.wrap(this);
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, failure) -> {
            try { DiagnosticLog.crash(this, failure); }
            catch (Throwable ignored) { }
            try { UsageStats.get(this).crash(); }
            catch (Throwable ignored) { }
            finally {
                if (previous != null) previous.uncaughtException(thread, failure);
                else {
                    android.os.Process.killProcess(android.os.Process.myPid());
                    System.exit(10);
                }
            }
        });
        UsageStats.get(this).installedVersion(BuildConfig.VERSION_CODE);
        DiagnosticLog.add(this, "App started " + BuildConfig.VERSION_NAME
                + " (" + BuildConfig.VERSION_CODE + "), SDK=" + android.os.Build.VERSION.SDK_INT);
        DiagnosticLog.add(this,MotionDiagnostics.device());
        new HomeStatus(this).start();
    }
}
