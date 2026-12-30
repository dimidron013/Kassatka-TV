package tv.nature.home;

import android.app.role.RoleManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

/** Observe wake independently of the accessibility service. Never redirect a wake or name other apps. */
final class HomeStatus extends BroadcastReceiver {
    private final Context app;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Runnable settled=()->sample("settled");

    HomeStatus(Context app) { this.app=app; }

    static String role(Context context) {
        if (Build.VERSION.SDK_INT>=29) try {
            RoleManager roles=context.getSystemService(RoleManager.class);
            if (roles!=null && roles.isRoleAvailable(RoleManager.ROLE_HOME))
                return roles.isRoleHeld(RoleManager.ROLE_HOME)?"launcher":"other";
        } catch (RuntimeException ignored) { }
        return "unavailable";
    }

    static String home(Context context) {
        String role=role(context);
        return "unavailable".equals(role) ? resolved(context) : role;
    }

    // Vendor launchers can win intent resolution even when this app holds ROLE_HOME.
    static String resolved(Context context) {
        try {
            ResolveInfo info=context.getPackageManager().resolveActivity(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    PackageManager.MATCH_DEFAULT_ONLY);
            if (info!=null && info.activityInfo!=null && info.activityInfo.packageName!=null
                    && !"android".equals(info.activityInfo.packageName))
                return context.getPackageName().equals(info.activityInfo.packageName)?"launcher":"other";
        } catch (RuntimeException ignored) { }
        return "unavailable";
    }

    static String buttons(Context context) {
        try {
            return !RemoteKeyService.isEnabled(context)?"disabled":
                    RemoteKeyService.isConnected()?"connected":"disconnected";
        } catch (SecurityException unavailable) {
            return "unknown";
        }
    }

    static String buttonsLabel(Context context) {
        switch (buttons(context)) {
            case "connected": return context.getString(R.string.ui_running);
            case "disconnected": return context.getString(R.string.ui_stopped);
            case "disabled": return context.getString(R.string.ui_off_64);
            default: return context.getString(R.string.ui_no_data);
        }
    }

    static String key(Context context) {
        String action=RemoteButtonConfig.action(context,"home");
        return RemoteButtonConfig.SYSTEM.equals(action) || RemoteButtonConfig.HOME.equals(action)
                || RemoteButtonConfig.DEFAULT.equals(action) ? action : "custom";
    }

    void start() {
        IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        try {
            if (Build.VERSION.SDK_INT>=33) app.registerReceiver(this,filter,Context.RECEIVER_NOT_EXPORTED);
            else app.registerReceiver(this,filter);
        } catch (RuntimeException ignored) { }
        sample("startup");
        ui.postDelayed(settled,4000);
    }

    @Override public void onReceive(Context context,Intent intent) {
        boolean wake=Intent.ACTION_SCREEN_ON.equals(intent.getAction());
        if (!wake && !Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) return;
        ExitContext.power(wake);
        ui.removeCallbacks(settled);
        sample(wake?"wake":"sleep");
        if (wake) ui.postDelayed(settled,4000);
    }

    private void sample(String reason) {
        boolean visible=MainActivity.homeInForeground();
        MotionDiagnostics.worker().post(()->{
            String service="unknown", action="unknown";
            try { service=buttons(app); action=key(app); } catch (RuntimeException ignored) { }
            String held=role(app),resolution=resolved(app);
            ExitContext.home(held,resolution,service);
            String line="Home state "+reason+" role="+held+" resolved="+resolution+" buttons="+service
                    +" key="+action+" visible="+visible;
            DiagnosticLog.add(app,line);
            android.util.Log.i("KassatkaHome",line);
        });
    }
}
