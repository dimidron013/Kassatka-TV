package tv.nature.home;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.*;
import java.util.*;
import tv.nature.home.SceneCatalog.Scene;

/** The installed library is independent of the last online catalog and of user wallpapers. */
final class SceneStore {
    static final String DEFAULT="rivendell", HOME="home", IDLE="idle", WAKE="wake";
    static String[] modes() { return new String[]{UiLanguage.text(R.string.ui_one_screensaver,"Одна заставка"),UiLanguage.text(R.string.ui_in_order,"По порядку"),UiLanguage.text(R.string.ui_shuffle,"Случайно"),UiLanguage.text(R.string.ui_time_of_day,"По времени суток"),UiLanguage.text(R.string.ui_weather,"По погоде")}; }
    private final Context app;
    final SharedPreferences prefs;
    // Key by the entire stored value. A replacement must never inherit the old file or tags.
    private static final android.util.LruCache<String,Scene> metadata=
            new android.util.LruCache<>(SceneCatalog.MAX_ITEMS);

    SceneStore(Context c) {
        app=c.getApplicationContext();
        prefs=app.getSharedPreferences("scene_library",Context.MODE_PRIVATE);
    }

    static File directory(Context c) { return new File(c.getNoBackupFilesDir(),"scenes"); }

    Scene installed(String id) {
        if (!SceneCatalog.validId(id)) return null;
        String raw=prefs.getString("installed."+id,null);
        if (raw==null) return null;
        try {
            Scene s=metadata.get(raw);
            if (s==null) {
                s=SceneCatalog.fromMetadata(raw);
                metadata.put(raw,s);
            }
            // A valid record alone does not mean the media is still present.
            return id.equals(s.id) && s.ready(app) ? s : null;
        } catch (IOException | RuntimeException e) { return null; }
    }

    List<Scene> local() {
        List<Scene> list=new ArrayList<>();
        for (String id : prefs.getString("order","").split(",")) {
            Scene s=installed(id);
            if (s!=null) list.add(s);
        }
        return list;
    }

    private String orderWithout(String id) {
        List<String> order=new ArrayList<>(Arrays.asList(prefs.getString("order","").split(",")));
        order.remove(id);
        order.remove("");
        return String.join(",",order);
    }

    void register(Scene s) throws IOException {
        synchronized (SceneStore.class) {
            registerReady(s);
        }
    }

    private void registerReady(Scene s) throws IOException {
        if (!s.ready(app)) throw new IOException("Incomplete video");
        Scene old=installed(s.id);
        String order=prefs.getString("order","");
        if (!Arrays.asList(order.split(",")).contains(s.id))
            order=order.isEmpty()?s.id:order+","+s.id;
        if (!prefs.edit().putString("installed."+s.id,s.metadata).putString("order",order).commit())
            throw new IOException("Cannot save library");
        if (old!=null && !old.sha.equals(s.sha)) old.file(app).delete();
    }

    boolean remove(Scene s) {
        // A confirmation can outlive a replacement in another catalog instance.
        // Serialize only metadata changes, never wait on the network transfer.
        synchronized (SceneStore.class) {
            Scene current=installed(s.id);
            if (current==null || !current.sha.equals(s.sha)) return false;
            File file=s.file(app);
            if (file.exists() && !file.delete()) return false;
            SharedPreferences.Editor change=prefs.edit().remove("installed."+s.id)
                    .remove("exclude."+s.id).putString("order",orderWithout(s.id));
            for (String role : new String[]{HOME,IDLE,WAKE})
                if (selected(role).equals(s.id)) change.remove(role);
            change.apply();
            return true;
        }
    }

    String selected(String role) { return prefs.getString(role,DEFAULT); }
    Scene forRole(String role) {
        String id=selected(role);
        Scene s=installed(id);
        return s!=null || DEFAULT.equals(id)?s:installed(DEFAULT);
    }
    static android.content.Intent wakePreview(Context c,int volume) {
        Scene scene=new SceneStore(c).forRole(WAKE);
        if (scene==null) return new android.content.Intent(c,SceneLibraryActivity.class);
        return new android.content.Intent(c,WakeVideoActivity.class)
                .putExtra(WakeVideoActivity.EXTRA_PREVIEW,scene.id)
                .putExtra("wake_video_volume",volume);
    }

    static void timerLabels(Context c,android.view.View root) {
        Scene s=new SceneStore(c).forRole(WAKE);
        android.widget.TextView sound=root.findViewById(R.id.labelRivendell);
        android.widget.TextView preview=root.findViewById(R.id.labelWatchRivendell);
        sound.setText(UiLanguage.text(R.string.ui_alarm_volume,"Громкость будильника"));
        root.findViewById(R.id.valueWatchRivendell).setVisibility(android.view.View.GONE);
        preview.setSingleLine();
        preview.setEllipsize(android.text.TextUtils.TruncateAt.END);
        preview.setText(s==null?UiLanguage.text(R.string.ui_download_screensaver,"Скачать заставку"):(UiLanguage.text(R.string.ui_watch,"Посмотреть ·") + " ")+s.displayTitle());
    }
    boolean assign(String role,Scene scene) {
        if (!scene.ready(app)) return false;
        SharedPreferences.Editor change=prefs.edit().putString(role,scene.id);
        if (IDLE.equals(role)) change.putInt("mode",0);
        change.apply();
        if (HOME.equals(role)) app.getSharedPreferences("MainActivity",0).edit()
                .putInt("wallpaper_index",6).putLong("wallpaper_changed_at",System.currentTimeMillis())
                .putBoolean("auto_weather_wallpaper",false).apply();
        return true;
    }

    int mode() {
        int value=prefs.getInt("mode",0);
        return value>=0 && value<modes().length ? value : 0;
    }
    boolean included(Scene s) { return !prefs.getBoolean("exclude."+s.id,false); }

    // Keep the home choice independent of the idle playlist's cursor.
    Scene landscape(int hour,int code) {
        if (code<0) return null;
        return landscape(hour,code,local());
    }

    private Scene landscape(int hour,int code,Collection<Scene> files) {
        if (code<0) return null;
        String forecast=weather(code), now=period(hour);
        Scene best=null, fallback=null;
        for (Scene s : files) {
            if (!included(s) || !s.weather.contains(forecast)) continue;
            // Prefer a scene tagged for this particular forecast and period.
            if (s.times.contains(now) && (best==null ||
                    s.weather.size()+s.times.size()<best.weather.size()+best.times.size())) best=s;
            if (fallback==null && (s.times.isEmpty() || forecast.equals("rain") || forecast.equals("snow")))
                fallback=s;
        }
        return best!=null?best:fallback;
    }

    List<Scene> removable() {
        return removable(local());
    }

    List<Scene> removable(Collection<Scene> files) {
        Set<String> keep=new HashSet<>(Arrays.asList(DEFAULT,selected(HOME),selected(IDLE),selected(WAKE)));
        SharedPreferences home=app.getSharedPreferences("MainActivity",0);
        if (home.getBoolean("auto_weather_wallpaper",false)) {
            Scene current=landscape(Calendar.getInstance().get(Calendar.HOUR_OF_DAY),currentCode(),files);
            if (current!=null) keep.add(current.id);
        }
        List<Scene> result=new ArrayList<>();
        boolean rotating=mode()!=0;
        for (Scene s : files)
            if (!keep.contains(s.id) && (!rotating || !included(s))) result.add(s);
        return result;
    }

    long clearUnused(List<Scene> approved) {
        synchronized (SceneTransfer.class) {
            Map<String,String> permitted=new HashMap<>();
            for (Scene s:approved) permitted.put(s.id,s.sha);
            long freed=0;
            for (Scene s:removable())
                if (s.sha.equals(permitted.get(s.id)) && remove(s)) freed+=s.bytes;
            return freed;
        }
    }

    static String period(int hour) {
        return hour<6?"night":hour<12?"morning":hour<18?"day":hour<23?"evening":"night";
    }
    static String weather(int code) {
        if (code<0) return "";
        if (code>=71 && code<=77 || code==85 || code==86) return "snow";
        if (code>=51 && code<=67 || code>=80 && code<=82 || code>=95) return "rain";
        return code==0?"clear":"cloudy";
    }

    // One choice per idle session. Opening a preview must not advance the playlist.
    private int currentCode() {
        SharedPreferences p=app.getSharedPreferences("MainActivity",0);
        long age=System.currentTimeMillis()-p.getLong("weather_updated_at",0);
        return age>=0 && age<10800000L?p.getInt("weather_code",-1):-1;
    }

    Scene nextIdle(boolean advance) {
        return choose(Calendar.getInstance().get(Calendar.HOUR_OF_DAY),currentCode(),advance);
    }

    Scene choose(int hour,int code,boolean advance) {
        int mode=mode();
        if (mode==0) return forRole(IDLE);
        List<Scene> pool=new ArrayList<>(), matches=new ArrayList<>();
        for (Scene s : local()) if (included(s)) {
            pool.add(s);
            if (mode==3 && s.times.contains(period(hour)) || mode==4 && s.weather.contains(weather(code)))
                matches.add(s);
        }
        if (!matches.isEmpty()) pool=matches;
        if (pool.isEmpty()) return null;
        String last=prefs.getString("last","");
        int previous=-1;
        for (int i=0;i<pool.size();i++) if (pool.get(i).id.equals(last)) previous=i;
        int n=pool.size();
        int index=(previous+1)%n;
        if (mode==2 && n>1) index=(index+new Random().nextInt(previous<0?n:n-1))%n;
        Scene chosen=pool.get(index);
        if (advance) prefs.edit().putString("last",chosen.id).apply();
        return chosen;
    }
}
