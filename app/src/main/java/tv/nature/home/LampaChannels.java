package tv.nature.home;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Lampa publishes separate preview channels, without a Watch Next playback position. */
final class LampaChannels {
    static final String PACKAGE="top.rootu.lampa";
    static final String[] CHANNELS={"package_name","_id","display_name"};
    static final String[] PROGRAMS={"package_name","channel_id","_id","title","intent_uri",
            "poster_art_uri","thumbnail_uri","weight","browsable"};
    enum Group {
        HISTORY("history","История"), BOOKMARKS("bookmarks","Закладки"), PICKS("picks","Рекомендации");
        final String key,label;
        Group(String id,String label) { key="resume_lampa."+id; this.label=label; }
        String display() {
            if(this==HISTORY) return UiLanguage.text(R.string.ui_history,label);
            if(this==BOOKMARKS) return UiLanguage.text(R.string.ui_bookmarks,label);
            return UiLanguage.text(R.string.ui_recommendations,label);
        }
        boolean enabled(SharedPreferences prefs) {return prefs.getBoolean(key,false);}
    }

    static boolean installed(Context c) {
        try { return c.getPackageManager().getApplicationInfo(PACKAGE,0).enabled; }
        catch (PackageManager.NameNotFoundException | RuntimeException missing) { return false; }
    }

    static List<WatchNext.Item> read(Context c,SharedPreferences prefs) {
        boolean enabled=false;
        for (Group g:Group.values()) enabled|=g.enabled(prefs);
        if (!enabled || !WatchNext.granted(c) || !installed(c)) return Collections.emptyList();
        try (Cursor channels=c.getContentResolver().query(Uri.parse("content://android.media.tv/channel"),
                CHANNELS,null,null,null)) {
            Map<Long,Group> selected=selected(channels,prefs);
            if (selected.isEmpty()) return Collections.emptyList();
            try (Cursor programs=c.getContentResolver().query(Uri.parse("content://android.media.tv/preview_program"),
                    PROGRAMS,null,null,null)) {
                return rows(programs,selected,i->WatchNext.resolves(c,i));
            }
        } catch (RuntimeException unavailable) {return Collections.emptyList();}
    }

    static Map<Long,Group> selected(Cursor c,SharedPreferences prefs) {
        Map<Long,Group> groups=new HashMap<>();
        while (c!=null && c.moveToNext()) {
            if (!PACKAGE.equals(c.getString(0))) continue;
            for (Group g:Group.values())
                if (g.enabled(prefs) && g.label.equals(c.getString(2))) groups.put(c.getLong(1),g);
        }
        return groups;
    }

    static String image(String raw) {
        if (raw==null || raw.length()>8192) return null;
        if (raw.startsWith("http://")) raw="https://"+raw.substring(7);
        if (!WatchNext.imageAllowed(raw,PACKAGE,"")) return null;
        Uri uri=Uri.parse(raw);
        if (uri.getPort()!=-1 && uri.getPort()!=443) return null;
        return raw;
    }

    private static final class Entry {
        final long weight,id;
        final WatchNext.Item item;
        Entry(long weight,long id,WatchNext.Item item){this.weight=weight;this.id=id;this.item=item;}
    }

    static List<WatchNext.Item> rows(Cursor c,Map<Long,Group> selected,WatchNext.Resolver allowed) {
        Map<Group,List<Entry>> groups=new EnumMap<>(Group.class);
        while (c!=null && c.moveToNext()) {
            if (!PACKAGE.equals(c.getString(0)) || c.getInt(8)!=1) continue;
            Group group=selected.get(c.getLong(1));
            if (group==null || c.isNull(3) || c.getString(3).trim().isEmpty()) continue;
            Intent open=WatchNext.safeLink(PACKAGE,c.getString(4));
            if (open==null || open.getComponent()==null ||
                    !(PACKAGE+".MainActivity").equals(open.getComponent().getClassName())) continue;
            if (open.getData()!=null || !open.hasExtra("id")) continue;
            if (!groups.containsKey(group) && !allowed.allowed(open)) continue;
            long id=c.getLong(2);
            WatchNext.Item item=new WatchNext.Item(group.key+"/"+id,group.display(),c.getString(3).trim(),
                    image(c.getString(6)),image(c.getString(5)),open);
            groups.computeIfAbsent(group,k->new ArrayList<>()).add(new Entry(c.getLong(7),id,item));
        }
        List<WatchNext.Item> result=new ArrayList<>();
        for (List<Entry> list:groups.values()) {
            list.sort(Comparator.comparingLong((Entry e)->e.weight).thenComparingLong(e->e.id).reversed());
            for (Entry entry:list) result.add(entry.item);
        }
        return result;
    }
}
