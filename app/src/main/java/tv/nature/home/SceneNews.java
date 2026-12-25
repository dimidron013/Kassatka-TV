package tv.nature.home;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.util.*;
import tv.nature.home.SceneCatalog.Scene;

/** Home fetches metadata only. A manual visit acknowledges the displayed catalog. */
final class SceneNews {
    private static final String ENABLED="notify_new", CHECKED="news_checked",
            UNREAD="news_unread", SHOWN="news_shown";
    private static final long DAY=86400000L;

    static boolean enabled(SharedPreferences p) { return p.getBoolean(ENABLED,true); }
    static synchronized void toggle(SharedPreferences p) {
        p.edit().putBoolean(ENABLED,!enabled(p)).remove(UNREAD).remove(SHOWN).apply();
    }

    static synchronized boolean claim(SharedPreferences p,long now) {
        long last=p.getLong(CHECKED,0);
        if (!enabled(p) || (last>0 && now>=last && now-last<DAY)) return false;
        p.edit().putLong(CHECKED,now).apply();
        return true;
    }

    static void check(Context context) {
        SceneStore store=new SceneStore(context);
        if (!claim(store.prefs,System.currentTimeMillis())) return;
        SceneTransfer request=new SceneTransfer(context);
        new Thread(()->{
            try { request.catalog(true); }
            catch (IOException | RuntimeException ignored) {
                // Leave the last valid catalog available offline. Manual refresh is independent.
            }
        },"scene-news").start();
    }

    static synchronized void record(SharedPreferences p,String previous,String raw,
                                    List<Scene> scenes,boolean automatic) {
        if (automatic && (!enabled(p) || !Objects.equals(previous,p.getString("catalog",null)))) return;
        Set<String> old=new HashSet<>(), pending=new HashSet<>(), current=new HashSet<>();
        if (previous!=null) {
            try { for (Scene s:SceneCatalog.parse(previous)) old.add(s.id); }
            catch (IOException invalid) { previous=null; }
        }
        Set<String> unread=p.getStringSet(UNREAD,Collections.emptySet());
        for (Scene s:scenes) {
            current.add(s.id);
            if (previous!=null && enabled(p) && (unread.contains(s.id) || !old.contains(s.id)))
                pending.add(s.id);
        }
        Set<String> shown=new HashSet<>(p.getStringSet(SHOWN,Collections.emptySet()));
        shown.retainAll(current);
        p.edit().putString("catalog",raw).putLong(CHECKED,System.currentTimeMillis())
                .putStringSet(UNREAD,pending).putStringSet(SHOWN,shown).apply();
    }

    static synchronized Set<String> unread(SharedPreferences p) {
        return new HashSet<>(p.getStringSet(UNREAD,Collections.emptySet()));
    }

    static synchronized int takeNotice(SharedPreferences p) {
        Set<String> ids=unread(p);
        if (ids.isEmpty() || p.getStringSet(SHOWN,Collections.emptySet()).containsAll(ids)) return 0;
        p.edit().putStringSet(SHOWN,ids).apply();
        return ids.size();
    }

    static synchronized void seen(SharedPreferences p,Set<String> displayed) {
        Set<String> left=unread(p);
        if (left.removeAll(displayed)) p.edit().putStringSet(UNREAD,left).remove(SHOWN).apply();
    }
}
