package tv.nature.home;

import android.os.Process;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

/** Only the confirmed action starts su. The helper is an entry point in the installed APK,
 * not a component or a service reachable via intents. */
final class CacheCleaner {
    private static final String[] SU={"/system/bin/su","/system/xbin/su","/sbin/su","/su/bin/su"};
    private CacheCleaner() {}

    static String executable() {
        for (String path : SU) if (new File(path).canExecute()) return path;
        return null;
    }

    // Only regular application UIDs in the owner profile. Never act on another user,
    // a system UID, the launcher itself or an arbitrary path supplied by another app.
    static boolean eligible(String pkg,int uid) {
        return uid>=10000 && uid<=19999 && pkg!=null && !pkg.equals(BuildConfig.APPLICATION_ID)
                && pkg.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+");
    }

    static String command(String apk,String pkg,int uid) {
        if (!eligible(pkg,uid) || apk==null || !apk.matches("/[A-Za-z0-9_./~=+-]+/base\\.apk")
                || apk.contains("/../")) return null;
        return "CLASSPATH="+apk+" /system/bin/app_process /system/bin "
                +CacheCleaner.class.getName()+" "+pkg+" "+uid;
    }

    static boolean request(String apk,String pkg,int uid) {
        String command=command(apk,pkg,uid);
        String su=executable();
        if (su==null || command==null) return false;
        java.lang.Process child=null;
        try {
            child=new ProcessBuilder(su,"-c",command).redirectErrorStream(true)
                    .redirectOutput(new File("/dev/null")).start();
            child.getOutputStream().close();
            return child.waitFor(30,TimeUnit.SECONDS) && child.exitValue()==0;
        } catch (IOException | RuntimeException failed) {
            return false;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            if (child!=null && child.isAlive()) child.destroy();
        }
    }

    // The Android 9 shell lacks --cache-only. Ask PackageManager for the same cache-only
    // operation used by Settings. No filesystem deletion or whole-app reset fallback.
    // This optional root process may fail on OEM firmware. The caller verifies the cache
    // delta and always leaves the system settings action available.
    @android.annotation.SuppressLint("PrivateApi")
    public static void main(String[] args) throws Exception {
        if (Process.myUid()!=0 || args.length!=2) throw new SecurityException();
        String pkg=args[0];
        int uid=Integer.parseInt(args[1]);
        if (!eligible(pkg,uid)) throw new IllegalArgumentException();
        Object binder=Class.forName("android.os.ServiceManager").getMethod("getService",String.class)
                .invoke(null,"package");
        Class<?> api=Class.forName("android.content.pm.IPackageManager");
        Object pm=Class.forName("android.content.pm.IPackageManager$Stub")
                .getMethod("asInterface",android.os.IBinder.class).invoke(null,binder);
        clearForOwner(api,pm,Class.forName("android.content.pm.IPackageDataObserver"),pkg,uid);
    }

    static void clearForOwner(Class<?> api,Object pm,Class<?> observer,String pkg,int uid)
            throws ReflectiveOperationException {
        int installed;
        try {
            installed=(int)api.getMethod("getPackageUid",String.class,long.class,int.class)
                    .invoke(pm,pkg,0L,0);
        } catch (NoSuchMethodException legacy) {
            installed=(int)api.getMethod("getPackageUid",String.class,int.class,int.class)
                    .invoke(pm,pkg,0,0);
        }
        if (installed!=uid) throw new SecurityException();
        api.getMethod("deleteApplicationCacheFilesAsUser",String.class,int.class,observer)
                .invoke(pm,pkg,0,null);
    }
}
