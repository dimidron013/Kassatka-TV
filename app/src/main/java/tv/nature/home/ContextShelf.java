package tv.nature.home;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import java.util.ArrayList;
import java.util.List;

/** A single app's row. Keep progress ahead of previews and never mix in disabled Lampa channels. */
final class ContextShelf {
    static final String ENABLED="resume_context";
    private static String picks() { return UiLanguage.text(R.string.ui_recommendations,"Рекомендации"); }
    static final Uri TABLE=Uri.parse("content://android.media.tv/preview_program");
    static final String[] FIELDS={"package_name","_id","title","intent_uri","thumbnail_uri","poster_art_uri","browsable"};
    static final int LIMIT=4;

    static List<WatchNext.Item> read(Context context,SharedPreferences prefs,String pkg,List<WatchNext.Item> items) {
        List<WatchNext.Item> row=new ArrayList<>(LIMIT);
        if (!WatchNext.granted(context) || !WatchNext.included(prefs,pkg)) return row;
        for (WatchNext.Item item:items) {
            if (pkg.equals(item.pkg) && !contains(row,item.name,item.open)) row.add(item);
            if (row.size()==LIMIT) return row;
        }
        if (LampaChannels.PACKAGE.equals(pkg)) return row;
        try (Cursor c=context.getContentResolver().query(TABLE,FIELDS,null,null,null)) {
            append(row,c,pkg,WatchNext.label(context.getPackageManager(),pkg),i->WatchNext.resolves(context,i));
        } catch (RuntimeException unavailable) { /* Watch Next can still be available independently. */ }
        return row;
    }

    static void append(List<WatchNext.Item> row,Cursor c,String pkg,String app,WatchNext.Resolver resolver) {
        while (row.size()<LIMIT && c!=null && c.moveToNext()) {
            if (!pkg.equals(c.getString(0)) || c.getInt(6)!=1 || c.isNull(2)) continue;
            String name=c.getString(2).trim();
            if (name.isEmpty()) continue;
            Intent open=WatchNext.safeLink(pkg,c.getString(3));
            if (open==null || !Intent.ACTION_VIEW.equals(open.getAction()) || contains(row,name,open)
                    || !resolver.allowed(open)) continue;
            String art=c.getString(4),poster=c.getString(5);
            row.add(new WatchNext.Item("preview/"+pkg+"/"+c.getLong(1),pkg,app,picks(),name,
                    art==null || art.isEmpty() ? poster : art,poster,open));
        }
    }

    private static boolean contains(List<WatchNext.Item> row,String name,Intent open) {
        for (WatchNext.Item item:row) {
            if (item.name.equalsIgnoreCase(name) || (open.getData()!=null && open.getData().equals(item.open.getData())))
                return true;
        }
        return false;
    }
}
