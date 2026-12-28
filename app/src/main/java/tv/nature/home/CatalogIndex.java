package tv.nature.home;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;

/** Activity-scoped metadata only. Never retain package resources, drawables or ResolveInfo. */
final class CatalogIndex {
    static final class Entry {
        final String pkg, name, key;
        Entry(PackageManager packages,ResolveInfo item) {
            pkg=item.activityInfo.packageName;
            key=AppIconLoader.catalogKey(item.activityInfo);
            String title="";
            try {
                CharSequence label=item.loadLabel(packages);
                title=label==null?"":label.toString().trim();
                if (title.isEmpty()) {
                    label=packages.getApplicationLabel(item.activityInfo.applicationInfo);
                    title=label==null?"":label.toString().trim();
                }
            } catch (RuntimeException missing) { /* One malformed label must not hide other apps. */ }
            name=title.isEmpty()?pkg:title;
        }

        boolean matches(Entry other) {
            return pkg.equals(other.pkg) && name.equals(other.name) && Objects.equals(key,other.key);
        }
    }

    private final Context app;
    private final Executor worker;
    private final Handler ui;
    private final Runnable changed;
    private List<Entry> current;
    private boolean loading, dirty, closed;

    CatalogIndex(Context context,Executor worker,Handler ui,Runnable changed) {
        app=context.getApplicationContext();
        this.worker=worker;
        this.ui=ui;
        this.changed=changed;
    }

    static List<Entry> read(Context app) {
        PackageManager pm=app.getPackageManager();
        List<Entry> entries=new ArrayList<>();
        for (ResolveInfo item:MainActivity.installedApps(app)) entries.add(new Entry(pm,item));
        return entries;
    }

    List<Entry> entries() { return current; }

    String keyFor(String pkg) {
        if (current!=null) for (Entry entry:current) if (pkg.equals(entry.pkg)) return entry.key;
        return null;
    }

    // Main-thread state. A package broadcast while scanning invalidates the in-flight answer.
    void refresh() {
        if (closed) return;
        if (loading) { dirty=true; return; }
        loading=true;
        worker.execute(()->{
            try {
                List<Entry> result=read(app);
                ui.post(()->complete(result));
            } catch (RuntimeException unavailable) {
                ui.post(()->complete(null)); // Keep the previous index through transient PM failures.
            }
        });
    }

    private void complete(List<Entry> result) {
        loading=false;
        if (closed) return;
        if (dirty) { dirty=false; refresh(); return; }
        if (result==null) return;
        if (current!=null && current.size()==result.size()) {
            int i=0;
            while (i<result.size() && current.get(i).matches(result.get(i))) i++;
            if (i==result.size()) return;
        }
        current=result;
        changed.run();
    }

    void ensureLoaded() { if (current==null && !loading) refresh(); }

    void close() {
        closed=true;
        current=null;
    }
}
