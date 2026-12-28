package tv.nature.home;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Storage and directory probes can block on removable media. Call from a worker. */
final class WallpaperFiles {
    private WallpaperFiles() {}

    static final class Access {
        final boolean images, videos, selected;

        Access(Context context) {
            if (Build.VERSION.SDK_INT >= 33) {
                images = context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES)
                        == PackageManager.PERMISSION_GRANTED;
                videos = context.checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO)
                        == PackageManager.PERMISSION_GRANTED;
            } else {
                images = videos = context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                        == PackageManager.PERMISSION_GRANTED;
            }
            selected = Build.VERSION.SDK_INT >= 34 && !(images && videos)
                    && context.checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                    == PackageManager.PERMISSION_GRANTED;
        }

        boolean granted() { return images || videos || selected; }
        boolean limited() { return granted() && !(images && videos); }
    }

    static Map<File, String> removable(Context context) {
        List<UsbSettings.Drive> drives;
        try {
            drives = UsbSettings.drives(context);
        } catch (RuntimeException unavailable) {
            drives = new ArrayList<>();
        }
        Map<File, String> sources = usb(drives, new File("/storage"));
        DiagnosticLog.add(context, "Wallpaper browser usb=" + sources.size());
        return sources;
    }

    static void addTvFolders(Context context, Map<File, String> sources) {
        sources.put(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                context.getString(R.string.ui_tv_downloads));
        sources.put(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                context.getString(R.string.ui_tv_movies));
        sources.put(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                context.getString(R.string.ui_tv_pictures));
    }

    static Map<File, String> usb(List<UsbSettings.Drive> drives, File storage) {
        // Android can report a mounted volume even when listing /storage is forbidden.
        Map<File, String> roots = new LinkedHashMap<>();
        for (UsbSettings.Drive drive : drives) roots.put(drive.root, usbLabel(drive.label));
        try {
            File[] mounts = storage.listFiles();
            if (mounts != null) for (File mount : mounts) {
                String name = mount.getName();
                if (!name.equals("emulated") && !name.equals("self") && !name.startsWith(".")
                        && mount.isDirectory() && !Files.isSymbolicLink(mount.toPath()))
                    roots.putIfAbsent(mount, usbLabel(name));
            }
        } catch (SecurityException ignored) {
            // Still offer all volumes reported by StorageManager, including read-only USB.
        }
        return roots;
    }

    static String usbLabel(String label) {
        StringBuilder text = new StringBuilder("USB");
        if (label != null) for (String part : label.split("·")) {
            String name = part.trim();
            if (!name.isEmpty() && !"USB".equalsIgnoreCase(name)) text.append(" · ").append(name);
        }
        return text.toString();
    }

    static final class Item {
        final File file;
        final Uri uri;
        final String name;
        final boolean folder;

        Item(File file, boolean folder) {
            this.file = file;
            this.uri = null;
            this.name = file.getName();
            this.folder = folder;
        }

        Item(Uri uri, String name) {
            this.file = null;
            this.uri = uri;
            this.name = name;
            this.folder = false;
        }
    }

    // The selection may span several folders and volumes. Never expand a full grant into this list.
    static List<Item> selection(Context context, Access access) {
        if (!access.selected) return null;
        List<Item> items = new ArrayList<>();
        boolean read = false;
        if (!access.images) read = readCollection(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, items);
        if (!access.videos) read |= readCollection(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, items);
        if (!read) return null;
        items.sort(Comparator.comparing(item -> item.name, String.CASE_INSENSITIVE_ORDER));
        return items;
    }

    private static boolean readCollection(Context context, Uri collection, List<Item> items) {
        String[] columns = {MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME};
        try (Cursor cursor = context.getContentResolver().query(collection, columns, null, null, null)) {
            if (cursor == null) return false;
            while (cursor.moveToNext()) {
                if (Thread.currentThread().isInterrupted()) return false;
                String name = cursor.getString(1);
                if (name != null && WallpaperLibrary.recognized(name))
                    items.add(new Item(ContentUris.withAppendedId(collection, cursor.getLong(0)), name));
            }
            return true;
        } catch (RuntimeException unavailable) {
            // Some providers deny one collection even when the other has selected entries.
            return false;
        }
    }

    static List<Item> list(File directory, Access access) {
        try {
            File[] files = directory.listFiles();
            if (files == null) return null;
            List<Item> items = new ArrayList<>();
            for (File file : files) {
                String name = file.getName();
                if (name.startsWith(".") || Files.isSymbolicLink(file.toPath())) continue;
                boolean folder = file.isDirectory();
                boolean allowed = (access.images && WallpaperLibrary.isImage(name))
                        || (access.videos && WallpaperLibrary.isVideo(name));
                if (folder || (allowed && file.isFile()))
                    items.add(new Item(file, folder));
            }
            items.sort(Comparator.comparing((Item item) -> !item.folder)
                    .thenComparing(item -> item.file.getName(), String.CASE_INSENSITIVE_ORDER));
            return items;
        } catch (SecurityException unavailable) {
            return null;
        }
    }
}
