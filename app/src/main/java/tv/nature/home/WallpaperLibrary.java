package tv.nature.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaCodecList;
import android.net.Uri;
import android.database.Cursor;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.Set;
import java.util.HashSet;
import java.util.function.LongSupplier;

final class WallpaperLibrary {
    // Keep the retired slot so existing wallpaper indices and custom wallpaper IDs stay stable.
    static final int BUILTIN_COUNT = 7;
    private static final int REMOVED_FIREPLACE_INDEX = 5;
    private static final int RIVENDELL_INDEX = 6;
    private static final long MAX_FILE = 256L * 1024 * 1024;
    private static final long MAX_TOTAL = 768L * 1024 * 1024;
    private static final long RESERVE = 128L * 1024 * 1024;
    private static final long SPACE_WINDOW = 4L * 1024 * 1024;
    private static final String KEY = "custom_wallpapers";
    private static final String HIDDEN_KEY = "hidden_builtin_wallpapers";
    // A previous activity may still be copying a large video when the library is reopened.
    private static final Object CATALOG_WRITE = new Object();

    static final class Entry {
        final String id;
        final String name;
        final boolean video;
        final File file;

        Entry(String id, String name, boolean video, File file) {
            this.id = id;
            this.name = name;
            this.video = video;
            this.file = file;
        }
    }

    private final Context context;
    private final File directory;
    private final List<Entry> entries = new ArrayList<>();
    private final Set<Integer> hidden = new HashSet<>();
    private String loadedHidden;

    WallpaperLibrary(Context context) {
        this.context = context.getApplicationContext();
        directory = new File(this.context.getFilesDir(), "user_wallpapers");
        reload();
    }

    synchronized void refresh() {
        // Custom files still need their existence checked after an external activity.
        SharedPreferences p = prefs();
        if (entries.isEmpty() && "[]".equals(p.getString(KEY, "[]"))
                && p.getString(HIDDEN_KEY, "3,4").equals(loadedHidden)) return;
        reload();
    }

    synchronized void reload() {
        entries.clear();
        hidden.clear();
        String savedHidden = prefs().getString(HIDDEN_KEY, "3,4");
        loadedHidden = savedHidden;
        for (String item : savedHidden.split(",")) {
            try {
                int index = Integer.parseInt(item.trim());
                if (index >= 0 && index < BUILTIN_COUNT - 1) hidden.add(index);
            } catch (NumberFormatException ignored) { }
        }
        hidden.remove(REMOVED_FIREPLACE_INDEX);
        String json = prefs().getString(KEY, "[]");
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject row = array.getJSONObject(i);
                String id = row.getString("id");
                if (!id.matches("[a-f0-9-]{36}")) continue;
                boolean video = row.getBoolean("video");
                File file = new File(directory, id + (video ? ".mp4" : ".jpg"));
                if (file.isFile()) entries.add(new Entry(id, row.optString("name", UiLanguage.text(R.string.ui_my_wallpapers,"Свои обои")), video, file));
            }
        } catch (Exception ignored) {
            // Keep built-in wallpapers available if metadata is damaged.
        }
    }

    synchronized int count() { return BUILTIN_COUNT + entries.size(); }

    synchronized boolean isBuiltinVisible(int index) {
        if (index < 0 || index >= BUILTIN_COUNT || index == REMOVED_FIREPLACE_INDEX) return false;
        if (index == RIVENDELL_INDEX) return true;
        return !hidden.contains(index);
    }

    synchronized int fallbackIndex() {
        return RIVENDELL_INDEX;
    }

    synchronized void setBuiltinVisible(int index, boolean visible) {
        if (index < 0 || index >= RIVENDELL_INDEX || index == REMOVED_FIREPLACE_INDEX
                || index == fallbackIndex()) return;
        if (visible) hidden.remove(index);
        else hidden.add(index);
        List<String> values = new ArrayList<>();
        for (int hiddenIndex : hidden) values.add(Integer.toString(hiddenIndex));
        java.util.Collections.sort(values);
        loadedHidden = android.text.TextUtils.join(",", values);
        prefs().edit().putString(HIDDEN_KEY, loadedHidden).apply();
    }

    synchronized int validIndex(int index) {
        return index >= 0 && index < count() && (index >= BUILTIN_COUNT || isBuiltinVisible(index))
                ? index : fallbackIndex();
    }

    synchronized int nextVisible(int index) {
        for (int step = 1; step <= count(); step++) {
            int candidate = (index + step) % count();
            if (candidate >= BUILTIN_COUNT || isBuiltinVisible(candidate)) return candidate;
        }
        return fallbackIndex();
    }

    synchronized int advance(int index, long steps) {
        int visible = entries.size();
        for (int i = 0; i < BUILTIN_COUNT; i++) if (isBuiltinVisible(i)) visible++;
        for (long i = 0; i < steps % visible; i++) index = nextVisible(index);
        return index;
    }

    synchronized Entry get(int index) {
        int custom = index - BUILTIN_COUNT;
        return custom >= 0 && custom < entries.size() ? entries.get(custom) : null;
    }

    synchronized List<Entry> list() { return new ArrayList<>(entries); }

    Entry importFile(File source) throws Exception {
        if (!source.isFile()) throw new Exception(UiLanguage.text(R.string.ui_file_missing,"Файл не найден"));
        try (InputStream in = new java.io.FileInputStream(source)) {
            return importStream(in, source.getName(), source.length());
        }
    }

    Entry importUri(Uri uri) throws Exception {
        String name = UiLanguage.text(R.string.ui_wallpapers,"Обои");
        long length = -1;
        try (Cursor cursor = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (nameColumn >= 0 && !cursor.isNull(nameColumn)) name = cursor.getString(nameColumn);
                if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) length = cursor.getLong(sizeColumn);
            }
        }
        if (!recognized(name)) {
            String mime = context.getContentResolver().getType(uri);
            if (mime != null && mime.startsWith("video/")) name += ".mp4";
            else if (mime != null && mime.startsWith("image/")) name += ".jpg";
        }
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) throw new Exception(UiLanguage.text(R.string.ui_cannot_open_file,"Не удалось открыть выбранный файл"));
            return importStream(input, name, length);
        }
    }

    Entry importUrl(String address) throws Exception {
        URL url = new URL(address.trim());
        if (!"https".equalsIgnoreCase(url.getProtocol())) throw new Exception(UiLanguage.text(R.string.ui_direct_https_link_required,"Нужна прямая ссылка HTTPS"));
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(20000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "NatureTV/3.25");
        try {
            if (connection.getResponseCode() != 200) throw new Exception((UiLanguage.text(R.string.ui_download_error_http,"Ошибка загрузки: HTTP") + " ") + connection.getResponseCode());
            if (!"https".equalsIgnoreCase(connection.getURL().getProtocol())) throw new Exception(UiLanguage.text(R.string.ui_redirect_to_http,"Ссылка перенаправлена на HTTP"));
            String mime = connection.getContentType();
            String path = connection.getURL().getPath();
            String name = path.substring(path.lastIndexOf('/') + 1);
            if (name.isEmpty()) name = UiLanguage.text(R.string.ui_online_wallpaper,"Обои из сети");
            if (!recognized(name) && mime != null) {
                if (mime.startsWith("image/")) name += ".jpg";
                else if (mime.startsWith("video/")) name += ".mp4";
            }
            try (InputStream in = connection.getInputStream()) {
                return importStream(in, name, connection.getContentLengthLong());
            }
        } finally {
            connection.disconnect();
        }
    }

    private Entry importStream(InputStream in, String name, long expectedBytes) throws Exception {
        boolean video = isVideo(name);
        if (!video && !isImage(name)) throw new Exception(UiLanguage.text(R.string.ui_supports_jpg_png_webp_mp4,"Поддерживаются JPG, PNG, WebP, MP4 и WebM"));
        if (expectedBytes > MAX_FILE) throw new Exception(UiLanguage.text(R.string.ui_file_exceeds_256_mb,"Файл больше 256 МБ"));
        if (!directory.isDirectory() && !directory.mkdirs()) throw new Exception(UiLanguage.text(R.string.ui_cannot_create_wallpaper_folder,"Не удалось создать папку обоев"));
        synchronized (this) {
            long total = 0;
            for (Entry entry : entries) total += entry.file.length();
            if (total + Math.max(0, expectedBytes) > MAX_TOTAL) throw new Exception(UiLanguage.text(R.string.ui_library_limit_768_mb,"Лимит библиотеки: 768 МБ"));
        }
        String id = UUID.randomUUID().toString();
        File destination = new File(directory, id + (video ? ".mp4" : ".jpg"));
        try {
            long copied;
            try (FileOutputStream out = new FileOutputStream(destination)) {
                copied = copyLimited(in, out, expectedBytes, destination::getUsableSpace);
            }
            // Metadata alone can remain decodable when a USB transfer stops early.
            if (expectedBytes > 0 && copied != expectedBytes)
                throw new java.io.IOException(UiLanguage.text(R.string.ui_incomplete_download,"Файл загружен не полностью"));
            if (copied < 1024) throw new Exception(UiLanguage.text(R.string.ui_file_empty_or_too_small,"Файл слишком мал или пуст"));
            validate(destination, video);
            String display = name.replaceAll("(?i)\\.(jpg|jpeg|png|webp|mp4|webm)$", "");
            if (display.length() > 50) display = display.substring(0, 50);
            if (display.trim().isEmpty()) display = UiLanguage.text(R.string.ui_my_wallpapers,"Свои обои");
            Entry entry = new Entry(id, display, video, destination);
            append(entry,copied);
            return entry;
        } catch (Exception error) {
            destination.delete();
            throw error;
        }
    }

    static long copyLimited(InputStream in, OutputStream out, long expectedBytes, LongSupplier freeBytes)
            throws java.io.IOException {
        long copied = 0;
        long budget = 0;
        byte[] buffer = new byte[64 * 1024];
        int length;
        while ((length = in.read(buffer)) != -1) {
            if (length == 0 || Thread.currentThread().isInterrupted())
                throw new java.io.InterruptedIOException(UiLanguage.text(R.string.ui_incomplete_download,"Файл загружен не полностью"));
            if (copied + length > MAX_FILE) throw storageFull();
            if (length > budget) {
                // Charge every block against the last measurement, including short reads from USB.
                long available = freeBytes.getAsLong() - RESERVE;
                if (available < length || available < expectedBytes - copied) throw storageFull();
                budget = Math.min(SPACE_WINDOW, available);
            }
            out.write(buffer, 0, length);
            copied += length;
            budget -= length;
        }
        // A concurrent transfer may have used part of the reserve since the last measurement.
        if (freeBytes.getAsLong() < RESERVE) throw storageFull();
        return copied;
    }

    private static java.io.IOException storageFull() {
        return new java.io.IOException(UiLanguage.text(R.string.ui_storage_full_or_file_exceeds,"Недостаточно места или файл больше 256 МБ"));
    }

    private void validate(File file, boolean video) throws Exception {
        if (video) {
            if (!hasPlayableVideoSamples(file))
                throw new Exception(UiLanguage.text(R.string.ui_unsupported_video,"Видео не распознано"));
        } else {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            if (options.outWidth < 640 || options.outHeight < 360)
                throw new Exception(UiLanguage.text(R.string.ui_image_smaller_than_640_360,"Изображение меньше 640×360 или не распознано"));
        }
    }

    static boolean hasPlayableVideoSamples(File file) {
        return hasPlayableVideoSamples(file,false);
    }

    static boolean hasPlayableVideoSamples(File file,boolean requireAudio) {
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(file.getAbsolutePath());
            int videoTrack = -1;
            boolean usableAudio=false;
            MediaCodecList codecs=new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat format = extractor.getTrackFormat(i);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (requireAudio && mime!=null && mime.startsWith("audio/") &&
                        codecs.findDecoderForFormat(format)!=null) usableAudio=true;
                if (videoTrack<0 && mime != null && mime.startsWith("video/")
                        && format.containsKey(MediaFormat.KEY_WIDTH)
                        && format.containsKey(MediaFormat.KEY_HEIGHT)
                        && format.getInteger(MediaFormat.KEY_WIDTH) >= 640
                        && format.getInteger(MediaFormat.KEY_HEIGHT) >= 360) {
                    if (codecs.findDecoderForFormat(format) == null) continue;
                    videoTrack = i;
                }
                if (videoTrack>=0 && (!requireAudio || usableAudio)) break;
            }
            if (videoTrack < 0 || (requireAudio && !usableAudio)) return false;
            extractor.selectTrack(videoTrack);
            long firstUs = -1;
            long lastUs = -1;
            int samples = 0;
            while (samples < 100_000 && extractor.getSampleTrackIndex() >= 0) {
                long timeUs = extractor.getSampleTime();
                if (timeUs >= 0) {
                    if (firstUs < 0) firstUs = timeUs;
                    lastUs = timeUs;
                    samples++;
                }
                if (!extractor.advance()) break;
            }
            return samples >= 2 && lastUs - firstUs >= 1_000_000L;
        } catch (RuntimeException | java.io.IOException ignored) {
            return false;
        } finally {
            extractor.release();
        }
    }

    private synchronized void append(Entry entry,long copied) throws Exception {
        synchronized (CATALOG_WRITE) {
            reload();
            long total = copied;
            for (Entry old : entries) total += old.file.length();
            if (total > MAX_TOTAL) throw new Exception(UiLanguage.text(R.string.ui_library_limit_768_mb,"Лимит библиотеки: 768 МБ"));
            if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
            entries.add(entry);
            persist();
        }
    }

    synchronized void remove(String id) {
        synchronized (CATALOG_WRITE) {
            reload();
            for (int i = 0; i < entries.size(); i++) {
                Entry entry = entries.get(i);
                if (entry.id.equals(id)) {
                    entries.remove(i);
                    persist();
                    entry.file.delete();
                    return;
                }
            }
        }
    }

    private void persist() {
        JSONArray array = new JSONArray();
        for (Entry entry : entries) {
            JSONObject row = new JSONObject();
            try {
                row.put("id", entry.id);
                row.put("name", entry.name);
                row.put("video", entry.video);
                array.put(row);
            } catch (Exception ignored) { }
        }
        prefs().edit().putString(KEY, array.toString()).apply();
    }

    private SharedPreferences prefs() { return context.getSharedPreferences("MainActivity", Context.MODE_PRIVATE); }

    static boolean recognized(String name) { return isImage(name) || isVideo(name); }
    static boolean isImage(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp");
    }
    static boolean isVideo(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".mp4") || lower.endsWith(".webm");
    }
}
