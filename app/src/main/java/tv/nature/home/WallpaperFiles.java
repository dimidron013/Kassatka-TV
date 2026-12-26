package tv.nature.home;

import android.content.Context;
import android.os.Environment;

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
        final boolean folder;

        Item(File file, boolean folder) {
            this.file = file;
            this.folder = folder;
        }
    }

    static List<Item> list(File directory) {
        try {
            File[] files = directory.listFiles();
            if (files == null) return null;
            List<Item> items = new ArrayList<>();
            for (File file : files) {
                String name = file.getName();
                if (name.startsWith(".") || Files.isSymbolicLink(file.toPath())) continue;
                boolean folder = file.isDirectory();
                if (folder || (WallpaperLibrary.recognized(name) && file.isFile()))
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
