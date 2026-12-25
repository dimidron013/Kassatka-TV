package tv.nature.home;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Read-only, per Android user. Never persist program data or log provider URIs. */
final class WatchNext {
    static final String PERMISSION="android.permission.READ_TV_LISTINGS";
    static final String ENABLED="resume_enabled", SYSTEM="resume_watch", DAYS="resume_days";
    static final String SOURCE="resume_source.";
    static final String EVO="ru.haier.evo";
    static final Uri TABLE=Uri.parse("content://android.media.tv/watch_next_program");
    static final String[] FIELDS={"_id","package_name","title","poster_art_uri","thumbnail_uri",
            "intent_uri","last_playback_position_millis","duration_millis","watch_next_type",
            "last_engagement_time_utc_millis","browsable"};
    static boolean granted(Context c) {
        return c.checkSelfPermission(PERMISSION)==PackageManager.PERMISSION_GRANTED;
    }
    static boolean enabled(SharedPreferences prefs) {
        return prefs.getBoolean(ENABLED,true)
                && !(BuildConfig.DEBUG && prefs.getBoolean(EmbyResume.DEMO,false));
    }
    static boolean included(SharedPreferences prefs,String pkg) {
        return prefs.getBoolean(SOURCE+pkg,!EVO.equals(pkg));
    }
    static String label(PackageManager pm,String pkg) {
        if (EVO.equals(pkg)) return "EVO";
        if (EmbyResume.CLIENT.equals(pkg)) return "Emby";
        try { return pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString(); }
        catch (PackageManager.NameNotFoundException | RuntimeException e) { return pkg; }
    }

    static Map<String,String> sources(Context c) {
        Map<String,String> result=new TreeMap<>();
        if (!granted(c)) return result;
        collectSources(c,TABLE,result);
        collectSources(c,ContextShelf.TABLE,result);
        return result;
    }

    private static void collectSources(Context c,Uri table,Map<String,String> result) {
        try (Cursor rows=c.getContentResolver().query(table,new String[]{"package_name"},null,null,null)) {
            while (rows!=null && rows.moveToNext()) {
                String pkg=rows.getString(0);
                if (table.equals(ContextShelf.TABLE) && LampaChannels.PACKAGE.equals(pkg)) continue;
                if (pkg!=null && !result.containsKey(pkg)) result.put(pkg,label(c.getPackageManager(),pkg));
            }
        } catch (RuntimeException unavailable) { }
    }

    static final class Item {
        final String id, pkg, name, source, image;
        final String section;
        final String alternateImage;
        final Intent open;
        final long time, minutesLeft;
        final int percent;
        final EmbyResume emby;

        Item(EmbyResume video) {
            section=null;
            alternateImage=null;
            emby=video;
            pkg=EmbyResume.CLIENT;
            id=video.id;
            name=video.name;
            source="Emby";
            time=0;
            image=null;
            percent=video.percent;
            minutesLeft=video.minutesLeft;
            open=video.details();
        }

        Item(Cursor c,String app,Intent intent) {
            section=null;
            emby=null;
            pkg=c.getString(1);
            id=pkg+"/"+c.getLong(0);
            name=c.getString(2).trim();
            source=app;
            String thumb=c.getString(4);
            String poster=c.getString(3);
            image=thumb==null || thumb.isEmpty() ? poster : thumb;
            alternateImage=poster==null || poster.isEmpty() || poster.equals(image) ? null : poster;
            open=intent;
            time=c.getLong(9);
            long position=c.getLong(6),duration=c.getLong(7);
            boolean valid=position>0 && duration>position;
            percent=valid ? Math.min(99,Math.max(1,(int)Math.round(100.0*position/duration))) : 0;
            minutesLeft=valid ? 1+(duration-position-1)/60000 : 0;
        }

        Item(String key,String group,String title,String art,String alternate,Intent intent) {
            this(key,LampaChannels.PACKAGE,"Lampa","Lampa · "+group,title,art,alternate,intent);
        }

        Item(String key,String pkg,String app,String section,String title,String art,String alternate,Intent intent) {
            id=key;
            this.pkg=pkg;
            name=title;
            source=app;
            this.section=section;
            image=art;
            alternateImage=alternate;
            open=intent;
            emby=null;
            time=0;
            percent=0;
            minutesLeft=0;
        }
    }

    // Treat provider intents as untrusted. Never delegate a grant, a selector or a cross-app jump.
    static Intent safeLink(String pkg,String raw) {
        if (raw==null || raw.length()>16384 || pkg==null || pkg.equals(BuildConfig.APPLICATION_ID)) return null;
        try {
            Intent i=Intent.parseUri(raw,Intent.URI_INTENT_SCHEME);
            if (i.getSelector()!=null || (i.getPackage()!=null && !pkg.equals(i.getPackage()))
                    || (i.getComponent()!=null && !pkg.equals(i.getComponent().getPackageName()))) return null;
            if (i.getData()==null && i.getComponent()==null) return null;
            if ("file".equalsIgnoreCase(i.getScheme()) || "content".equalsIgnoreCase(i.getScheme())) return null;
            return i.setPackage(pkg).setFlags(0);
        } catch (Exception invalid) { return null; }
    }

    static boolean resolves(Context context,Intent intent) {
        if (intent==null) return false;
        try {
            ResolveInfo r=context.getPackageManager().resolveActivity(intent,PackageManager.MATCH_DEFAULT_ONLY);
            return r!=null && r.activityInfo!=null && r.activityInfo.enabled && r.activityInfo.exported
                    && intent.getPackage().equals(r.activityInfo.packageName)
                    && (r.activityInfo.permission==null ||
                    context.checkSelfPermission(r.activityInfo.permission)==PackageManager.PERMISSION_GRANTED);
        } catch (RuntimeException invalid) { return false; }
    }

    interface Resolver { boolean allowed(Intent i); }
    static List<Item> rows(Cursor c,SharedPreferences prefs,long now,PackageManager pm,Resolver resolver) {
        List<Item> out=new ArrayList<>();
        Map<String,String> names=new HashMap<>();
        int days=prefs.getInt(DAYS,30);
        while (c!=null && c.moveToNext()) {
            String pkg=c.getString(1);
            if (pkg==null || c.isNull(8) || c.getInt(8)!=0 || c.getInt(10)!=1 || !included(prefs,pkg)) continue;
            long time=c.getLong(9);
            if (time>now+300000L || (days>0 && time<now-days*86400000L)) continue;
            if (c.isNull(2) || c.getString(2).trim().isEmpty()) continue;
            if (c.getLong(7)>0 && c.getLong(6)>=c.getLong(7)) continue;
            Intent open=safeLink(pkg,c.getString(5));
            if (open==null || !resolver.allowed(open)) continue;
            out.add(new Item(c,names.computeIfAbsent(pkg,key->label(pm,key)),open));
        }
        out.sort(Comparator.comparingLong((Item i)->i.time).reversed());
        return out;
    }

    static List<Item> read(Context context,SharedPreferences prefs) {
        if (!granted(context)) return new ArrayList<>();
        try (Cursor c=context.getContentResolver().query(TABLE,FIELDS,null,null,null)) {
            return rows(c,prefs,System.currentTimeMillis(),context.getPackageManager(),i->resolves(context,i));
        } catch (RuntimeException unavailable) { return new ArrayList<>(); }
    }

    static boolean imageAllowed(String address,String pkg,String local) {
        if (address==null || address.length()>8192) return false;
        Uri uri=Uri.parse(address);
        if (uri.getHost()==null || uri.getUserInfo()!=null || address.indexOf('\\')>=0) return false;
        if ("https".equals(uri.getScheme())) return true;
        return EmbyResume.CLIENT.equals(pkg) && local.startsWith("http://") && address.startsWith(local+"/");
    }

    static Bitmap cover(Context c,Item item) {
        Bitmap result=cover(c,item.pkg,item.image);
        if (result==null && item.alternateImage!=null && !item.alternateImage.equals(item.image))
            result=cover(c,item.pkg,item.alternateImage);
        if (result==null && EmbyResume.CLIENT.equals(item.pkg)) {
            String primary=embyPrimary(item.image,MediaServer.EMBY.origin(c));
            if (primary!=null && !primary.equals(item.alternateImage)) result=cover(c,item.pkg,primary);
        }
        return result;
    }

    // Episode thumbnails can be missing. Never forward provider query parameters or credentials.
    static String embyPrimary(String address,String local) {
        if (local.isEmpty() || !imageAllowed(address,EmbyResume.CLIENT,local)
                || !address.startsWith(local+"/")) return null;
        String path=Uri.parse(address).getEncodedPath();
        if (path==null || !path.matches("/emby/Items/[0-9]{1,20}/Images/Thumb")) return null;
        return local+path.substring(0,path.lastIndexOf('/')+1)+"Primary?MaxWidth=500&MaxHeight=300&Quality=88&Format=jpg";
    }

    static boolean embyDrawable(String pkg,String address) {
        if (!EmbyResume.CLIENT.equals(pkg) || address==null || address.length()>256) return false;
        String prefix="android.resource://"+pkg+"/drawable/";
        return address.startsWith(prefix) && address.substring(prefix.length()).matches("[a-zA-Z0-9_]+");
    }

    private static Bitmap cover(Context c,String pkg,String address) {

        try {
            if (embyDrawable(pkg,address)) {
                android.content.res.Resources resources=c.getPackageManager().getResourcesForApplication(pkg);
                int id=resources.getIdentifier(Uri.parse(address).getLastPathSegment(),"drawable",pkg);
                if (id==0 || !pkg.equals(resources.getResourcePackageName(id))) return null;
                return AppIconLoader.render(resources.getDrawable(id,null),500,300);
            }
            String local=MediaServer.EMBY.origin(c);
            if (!imageAllowed(address,pkg,local)) return null;
            int limit=3*1024*1024;
            try (MediaResponse response=MediaResponse.open(local,address,null,2600,3500);
                 ByteArrayOutputStream bytes=new ByteArrayOutputStream()) {
                if (response.status!=200 || response.length>limit || response.stream==null) return null;
                InputStream input=response.stream;
                byte[] block=new byte[8192];
                for(int n;(n=input.read(block))!=-1;) {
                    if (bytes.size()+n>limit) return null;
                    bytes.write(block,0,n);
                }
                byte[] data=bytes.toByteArray();
                BitmapFactory.Options size=new BitmapFactory.Options();
                size.inJustDecodeBounds=true;
                BitmapFactory.decodeByteArray(data,0,data.length,size);
                if (size.outWidth<=0 || size.outHeight<=0 || size.outWidth>8192 || size.outHeight>8192) return null;
                size.inSampleSize=1;
                while(size.outWidth/size.inSampleSize>960 || size.outHeight/size.inSampleSize>720)
                    size.inSampleSize*=2;
                size.inJustDecodeBounds=false;
                return BitmapFactory.decodeByteArray(data,0,data.length,size);
            }
        } catch (Exception unavailable) { return null; }
    }
}
