package tv.nature.home;

import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Process;
import android.os.storage.StorageManager;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/** A single package on its install volume. Never collects usage events or other apps' sizes. */
class AppStorage {
    private static final AtomicBoolean CLEARING=new AtomicBoolean();
    final Context app;
    final String pkg;
    final int uid;

    static final class Sizes {
        final long code,data,cache,total;
        Sizes(long code,long allData,long cache) {
            this.code=Math.max(0,code);
            this.cache=Math.max(0,cache);
            // Android counts cache in data. Some vendors update the two counters separately.
            this.data=Math.max(0,allData-this.cache);
            this.total=this.code+this.data+this.cache;
        }
    }

    AppStorage(Context context,ApplicationInfo info) {
        app=context.getApplicationContext();
        pkg=info.packageName;
        uid=info.uid;
    }

    boolean canRequestRoot() {
        return CacheCleaner.eligible(pkg,uid) && CacheCleaner.executable()!=null;
    }

    Sizes read() {
        try {
            ApplicationInfo info=app.getPackageManager().getApplicationInfo(pkg,0);
            StorageStatsManager service=app.getSystemService(StorageStatsManager.class);
            if (info.uid!=uid || service==null) return null;
            // Some TV firmwares omit storageUuid for apps on internal storage.
            java.util.UUID volume=info.storageUuid;
            if (volume==null && (info.flags & ApplicationInfo.FLAG_EXTERNAL_STORAGE)==0)
                volume=StorageManager.UUID_DEFAULT;
            if (volume==null) return null;
            StorageStats s=service.queryStatsForPackage(volume,pkg,Process.myUserHandle());
            return new Sizes(s.getAppBytes(),s.getDataBytes(),s.getCacheBytes());
        } catch (PackageManager.NameNotFoundException | IOException | RuntimeException unavailable) {
            return null;
        }
    }

    boolean submit() {
        return CacheCleaner.request(app.getPackageCodePath(),pkg,uid);
    }

    static final class Result {
        final Sizes sizes;
        final long freed;
        Result(Sizes sizes,long freed) { this.sizes=sizes; this.freed=freed; }
    }

    Result clear() {
        if (!CLEARING.compareAndSet(false,true)) return new Result(read(),0);
        try {
            Sizes before=read();
            if (before==null || before.cache==0 || !canRequestRoot() || !submit())
                return new Result(before,0);
            // PackageManager queues deletion asynchronously. Exit code alone is not success.
            Sizes after=null;
            for (int wait : new int[]{150,300,550,1000,1500}) {
                try { Thread.sleep(wait); }
                catch (InterruptedException stopped) { Thread.currentThread().interrupt(); break; }
                after=read();
                if (after!=null && after.cache<before.cache)
                    return new Result(after,before.cache-after.cache);
            }
            return new Result(after,0);
        } finally {
            CLEARING.set(false);
        }
    }
}
