package tv.nature.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.JsonReader;
import android.util.JsonToken;
import android.view.InputDevice;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.charset.CodingErrorAction;
import java.util.*;
import org.json.JSONObject;

/** Explicit allow-list. A file never supplies preference file names, intents or media paths. */
final class SettingsCopy {
    static final int LIMIT = 128 * 1024;
    private static final String FORMAT = "tv.nature.home.settings";
    private static final String HIDDEN = "catalog_hidden.";
    private static final String REMOTE = "remote.";
    private static final String PACKAGE = "[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)*";
    private static final String[] FLAGS = {"weather_visible", "auto_weather_wallpaper", HdmiInputs.HIGHLIGHT};
    private static SharedPreferences main(Context c) {
        return c.getSharedPreferences("MainActivity", Context.MODE_PRIVATE);
    }

    static String encode(Context c) throws Exception {
        SharedPreferences p = main(c);
        JSONObject out = new JSONObject();
        out.put("format", FORMAT).put("version", 2).put("firmware", Build.FINGERPRINT);
        out.put("favorite_packages", p.getString("favorite_packages", MainActivity.initialFavorites(c)));
        out.put("weather_city", p.getString("weather_city", ""));
        out.put(WallpaperOptions.DIM, WallpaperOptions.read(p, WallpaperOptions.DIM));
        out.put(TvMotion.MODE,TvMotion.mode(p));
        out.put(WallpaperOptions.MINUTES, WallpaperOptions.read(p, WallpaperOptions.MINUTES));
        for (String flag : FLAGS) out.put(flag, p.getBoolean(flag, flag.equals("weather_visible")));
        out.put("minutes", ScreenSaverPrefs.minutes(c)).put("volume", ScreenSaverPrefs.volume(c));
        out.put(TileReflection.ENABLED,TileReflection.enabled(p))
                .put(ContextShelf.ENABLED,p.getBoolean(ContextShelf.ENABLED,true))
                .put(WatchNext.ENABLED,p.getBoolean(WatchNext.ENABLED,true))
                .put(WatchNext.DAYS,p.getInt(WatchNext.DAYS,30))
                .put(ScreenSaverPrefs.HOME_ONLY,ScreenSaverPrefs.homeOnly(c));
        if (p.contains(WatchNext.SYSTEM)) out.put(WatchNext.SYSTEM,p.getBoolean(WatchNext.SYSTEM,true));
        for (LampaChannels.Group group:LampaChannels.Group.values()) out.put(group.key,group.enabled(p));
        for (Map.Entry<String,?> entry:ScreenSaverPrefs.get(c).getAll().entrySet()) {
            if (entry.getKey().startsWith(ScreenSaverPrefs.EXCLUDE) && Boolean.TRUE.equals(entry.getValue()))
                out.put(entry.getKey(),true);
        }
        out.put("hidden_builtin_wallpapers", p.getString("hidden_builtin_wallpapers", "3,4"));
        int index = p.getInt("wallpaper_index", 0);
        if (index >= 0 && index < WallpaperLibrary.BUILTIN_COUNT && index != 5)
            out.put("wallpaper_index", index);
        for (Map.Entry<String, ?> entry : p.getAll().entrySet()) {
            String key = entry.getKey();
            if (key.startsWith(HIDDEN) || key.startsWith(HdmiInputs.ALIAS) || key.startsWith(WatchNext.SOURCE))
                out.put(key,entry.getValue());
        }
        for (Map.Entry<String, ?> entry : RemoteButtonConfig.prefs(c).getAll().entrySet()) {
            String key = entry.getKey();
            if (key.startsWith("action_")) out.put(REMOTE + key.substring(7), entry.getValue());
        }
        String json = out.toString(2);
        // Validate our own output before creating a document.
        decode(c, new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        return json;
    }

    private static void require(boolean valid) throws IOException {
        if (!valid) throw new IOException(UiLanguage.text(R.string.ui_invalid_settings_file,"Некорректный файл настроек"));
    }

    private static boolean validPackage(String pkg) {
        return pkg.length() <= 255 && pkg.matches(PACKAGE) && !pkg.equals("tv.nature.home");
    }

    private static String text(Object raw, int limit) throws IOException {
        require(raw instanceof String);
        String s = (String) raw;
        require(s.length() <= limit && !s.matches("(?s).*\\p{Cntrl}.*"));
        return s;
    }

    private static int number(Object raw, int[] choices) throws IOException {
        for (int i : choices) if (Integer.valueOf(i).equals(raw)) return i;
        throw new IOException(UiLanguage.text(R.string.ui_invalid_value,"Недопустимое значение"));
    }

    private static boolean compatibleButton(Context c, String key, String action) throws IOException {
        boolean launch = action.startsWith("app:");
        require(launch ? validPackage(action.substring(4)) :
                Arrays.asList("home","system","timers").contains(action));
        boolean available = !launch || AppIconLoader.launchIntent(c.getPackageManager(), action.substring(4)) != null;
        if (key.equals("home")) return available;
        require(key.matches("[0-9]{1,6}(:[0-9]{1,6}){3}"));
        String[] parts = key.split(":");
        int vendor = Integer.parseInt(parts[0]), product = Integer.parseInt(parts[1]);
        int code = Integer.parseInt(parts[2]);
        require(!RemoteButtonConfig.protectedKey(code));
        if (vendor == 0 || product == 0) return false;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice device = InputDevice.getDevice(id);
            if (device != null && device.getVendorId() == vendor && device.getProductId() == product)
                return available;
        }
        return false;
    }

    private static Map<String,Object> parse(InputStream input) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        for (int n; (n = input.read(chunk)) != -1;) {
            require(n > 0 && data.size() + n <= LIMIT);
            data.write(chunk, 0, n);
        }
        Map<String,Object> map = new LinkedHashMap<>();
        try (JsonReader reader = new JsonReader(new InputStreamReader(new ByteArrayInputStream(data.toByteArray()),
                StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)))) {
            reader.beginObject();
            while (reader.hasNext()) {
                String key = reader.nextName();
                require(!map.containsKey(key) && key.length() <= 512 && map.size() < 1500);
                switch (reader.peek()) {
                    case BOOLEAN: map.put(key, reader.nextBoolean()); break;
                    case STRING: map.put(key, reader.nextString()); break;
                    case NUMBER: map.put(key, Integer.valueOf(reader.nextString())); break;
                    default: throw new IOException(UiLanguage.text(R.string.ui_invalid_field_type,"Недопустимый тип поля"));
                }
            }
            reader.endObject();
            require(reader.peek() == JsonToken.END_DOCUMENT);
        } catch (IllegalStateException | NumberFormatException bad) {
            throw new IOException(UiLanguage.text(R.string.ui_invalid_file_structure,"Неверная структура файла"), bad);
        }
        return map;
    }

    static Plan decode(Context c, InputStream input) throws IOException {
        Map<String,Object> fields = parse(input);
        require(FORMAT.equals(fields.remove("format")));
        int version=number(fields.remove("version"),new int[]{1,2});
        boolean same = Build.FINGERPRINT.equals(text(fields.remove("firmware"), 512))
                && !"unknown".equals(Build.FINGERPRINT);
        Plan result = new Plan(version);
        String favorites = text(fields.remove("favorite_packages"), 2400);
        Set<String> seen = new HashSet<>();
        if (!favorites.isEmpty()) for (String pkg : favorites.split(",",-1)) {
            require(validPackage(pkg) && seen.add(pkg) && seen.size() <= MainActivity.MAX_FAVORITES);
            if (AppIconLoader.launchIntent(c.getPackageManager(), pkg) == null) result.missing++;
        }
        result.count = seen.size();
        result.home.put("favorite_packages", favorites);
        result.home.put("weather_city", text(fields.remove("weather_city"),64));
        if (fields.containsKey(TvMotion.MODE))
            result.home.put(TvMotion.MODE,number(fields.remove(TvMotion.MODE),
                    new int[]{TvMotion.SYSTEM,TvMotion.ALWAYS,TvMotion.OFF}));
        if (fields.containsKey(WallpaperOptions.DIM))
            result.home.put(WallpaperOptions.DIM, number(fields.remove(WallpaperOptions.DIM), WallpaperOptions.LEVELS));
        if (fields.containsKey(WallpaperOptions.MINUTES))
            result.home.put(WallpaperOptions.MINUTES, number(fields.remove(WallpaperOptions.MINUTES), WallpaperOptions.INTERVALS));
        for (String flag : FLAGS) {
            Object value = fields.remove(flag);
            require(value instanceof Boolean);
            result.home.put(flag,value);
        }
        result.saver.put("minutes",number(fields.remove("minutes"),ScreenSaverPrefs.MINUTES));
        result.saver.put("volume",number(fields.remove("volume"),ScreenSaverPrefs.VOLUMES));
        if (version==2) {
            for (String key:new String[]{TileReflection.ENABLED,ContextShelf.ENABLED,WatchNext.ENABLED,
                    ScreenSaverPrefs.HOME_ONLY}) {
                Object value=fields.remove(key);
                require(value instanceof Boolean);
                (key.equals(ScreenSaverPrefs.HOME_ONLY)?result.saver:result.home).put(key,value);
            }
            if (fields.containsKey(WatchNext.SYSTEM)) {
                require(fields.get(WatchNext.SYSTEM) instanceof Boolean);
                result.home.put(WatchNext.SYSTEM,fields.remove(WatchNext.SYSTEM));
            } else result.home.put(WatchNext.SYSTEM,null);
            result.home.put(WatchNext.DAYS,number(fields.remove(WatchNext.DAYS),new int[]{0,7,30,90}));
            for (LampaChannels.Group group:LampaChannels.Group.values()) {
                Object value=fields.remove(group.key);
                require(value instanceof Boolean);
                result.home.put(group.key,value);
            }
        }
        String hidden = text(fields.remove("hidden_builtin_wallpapers"), 12);
        require(hidden.isEmpty() || hidden.matches("[0-4](,[0-4])*"));
        result.home.put("hidden_builtin_wallpapers",hidden);
        if (fields.containsKey("wallpaper_index")) {
            int index = number(fields.remove("wallpaper_index"),new int[]{0,1,2,3,4,6});
            require(!hidden.contains(String.valueOf(index)));
            result.home.put("wallpaper_index",index);
        }
        Set<String> ports = new HashSet<>();
        if (same) for (HdmiInputs.Port p : HdmiInputs.list(c)) ports.add(p.id);
        for (Map.Entry<String,Object> item : fields.entrySet()) {
            String key = item.getKey();
            Object value = item.getValue();
            if (version==2 && key.startsWith(ScreenSaverPrefs.EXCLUDE)) {
                require(validPackage(key.substring(ScreenSaverPrefs.EXCLUDE.length())) && Boolean.TRUE.equals(value));
                result.saver.put(key,true);
            } else if (version==2 && key.startsWith(WatchNext.SOURCE)) {
                require(validPackage(key.substring(WatchNext.SOURCE.length())) && value instanceof Boolean);
                result.home.put(key,value);
            } else if (key.startsWith(HIDDEN)) {
                require(validPackage(key.substring(HIDDEN.length())) && value instanceof Boolean);
                result.home.put(key,value);
            } else if (key.startsWith(HdmiInputs.ALIAS)) {
                String id = key.substring(HdmiInputs.ALIAS.length());
                String name = text(value,32).trim();
                require(!name.isEmpty() && !id.isEmpty());
                if (ports.contains(id)) result.home.put(key,name);
                else result.skippedPorts++;
            } else if (key.startsWith(REMOTE)) {
                String button = key.substring(REMOTE.length());
                String action = text(value,260);
                if (compatibleButton(c,button,action) && same) {
                    result.remote.put("action_" + button,action);
                    if (!button.equals("home") && !RemoteButtonConfig.prefs(c).contains("label_" + button))
                        result.remote.put("label_" + button,(UiLanguage.text(R.string.ui_button,"Кнопка") + " ") + button.split(":")[2]);
                } else result.skippedKeys++;
            } else throw new IOException(UiLanguage.text(R.string.ui_unknown_option,"Неизвестный параметр"));
        }
        return result;
    }

    static final class Plan {
        final int version;
        Plan(int version) { this.version=version; }
        final Map<String,Object> home = new HashMap<>(), saver = new HashMap<>(), remote = new HashMap<>();
        int count, missing, skippedKeys, skippedPorts;

        String summary() {
            return (UiLanguage.text(R.string.ui_favorites,"Избранное:") + " ") + count + (" " + UiLanguage.text(R.string.ui_unavailable_257,"· недоступно:") + " ") + missing
                    + ("\n" + UiLanguage.text(R.string.ui_skipped_button_mappings,"Пропущено привязок пульта:") + " ") + skippedKeys + " · HDMI: " + skippedPorts;
        }

        // All parsing and confirmation precede writes. Roll back touched keys if storage fails.
        void apply(Context c) throws IOException {
            SharedPreferences p = main(c);
            Map<String,Object> updates = new HashMap<>(home);
            for (String key : p.getAll().keySet())
                if (key.startsWith(HIDDEN) || (version==2 && key.startsWith(WatchNext.SOURCE)))
                    updates.putIfAbsent(key,null);
            // Only v2 describes the complete sets. A v1 restore must not clear either list.
            SharedPreferences saverPrefs=ScreenSaverPrefs.get(c);
            Map<String,Object> saverUpdates=new HashMap<>(saver);
            if (version==2) for (String key:saverPrefs.getAll().keySet())
                if (key.startsWith(ScreenSaverPrefs.EXCLUDE)) saverUpdates.putIfAbsent(key,null);
            if (!home.get("weather_city").equals(p.getString("weather_city",""))) {
                for (String key : new String[]{"weather_temperature","weather_location_city","weather_updated_at",
                        "weather_code","weather_is_day",WeatherPlaces.COORDS,WeatherPlaces.REGION}) updates.put(key,null);
            }
            if (updates.containsKey("wallpaper_index") || updates.containsKey(WallpaperOptions.MINUTES))
                updates.put("wallpaper_changed_at",System.currentTimeMillis());
            Map<SharedPreferences,Map<String,Object>> rollback = new LinkedHashMap<>();
            try {
                write(p,updates,rollback);
                write(saverPrefs,saverUpdates,rollback);
                write(RemoteButtonConfig.prefs(c),remote,rollback);
            } catch (IOException | RuntimeException error) {
                for (Map.Entry<SharedPreferences,Map<String,Object>> previous : rollback.entrySet())
                    edit(previous.getKey(),previous.getValue()).commit();
                throw new IOException(UiLanguage.text(R.string.ui_cannot_save_settings,"Не удалось сохранить настройки"),error);
            }
        }

        private void write(SharedPreferences p, Map<String,Object> changes,
                           Map<SharedPreferences,Map<String,Object>> rollback) throws IOException {
            if (changes.isEmpty()) return;
            Map<String,Object> old = new HashMap<>();
            Map<String,?> snapshot = p.getAll();
            for (String key : changes.keySet()) old.put(key,snapshot.get(key));
            rollback.put(p,old);
            require(edit(p,changes).commit());
        }

        private SharedPreferences.Editor edit(SharedPreferences p, Map<String,Object> changes) {
            SharedPreferences.Editor e = p.edit();
            for (Map.Entry<String,Object> entry : changes.entrySet()) {
                String k = entry.getKey();
                Object v = entry.getValue();
                if (v == null) e.remove(k);
                else if (v instanceof Boolean) e.putBoolean(k,(Boolean)v);
                else if (v instanceof Integer) e.putInt(k,(Integer)v);
                else if (v instanceof Long) e.putLong(k,(Long)v);
                else e.putString(k,(String)v);
            }
            return e;
        }
    }
}
