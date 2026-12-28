package tv.nature.home;

import android.content.Context;
import android.os.Environment;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Fallback for TVs without a working document picker. Only call on the I/O thread. */
final class IptvFiles {
    private IptvFiles() {}

    static Map<File,String> roots(Context context) {
        List<UsbSettings.Drive> drives;
        try { drives=UsbSettings.drives(context); }
        catch (RuntimeException unavailable) { drives=Collections.emptyList(); }
        Map<File,String> roots=WallpaperFiles.usb(drives,new File("/storage"));
        roots.put(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                context.getString(R.string.ui_tv_downloads));
        roots.put(Environment.getExternalStorageDirectory(),context.getString(R.string.iptv_storage));
        return roots;
    }

    static boolean accepts(String name,boolean guide) {
        String lower=name.toLowerCase(Locale.ROOT);
        if (!guide) return lower.endsWith(".m3u") || lower.endsWith(".m3u8");
        if (lower.endsWith(".gz")) lower=lower.substring(0,lower.length()-3);
        return lower.endsWith(".xml") || lower.endsWith(".xmltv");
    }

    static final class Item {
        final File file;
        final boolean folder;
        Item(File file,boolean folder) { this.file=file; this.folder=folder; }
    }

    private static void check(File root,File file) throws IOException {
        if (!file.getAbsoluteFile().equals(file.getCanonicalFile())
                || !file.toPath().startsWith(root.toPath())) throw new IOException("Invalid location");
    }

    static List<Item> list(File root,File directory,boolean guide) throws IOException {
        check(root,directory);
        File[] entries=directory.listFiles();
        if (entries==null) throw new IOException("Folder unavailable");
        List<Item> items=new ArrayList<>();
        for (File file:entries) {
            if (file.getName().startsWith(".") || Files.isSymbolicLink(file.toPath())) continue;
            boolean folder=file.isDirectory();
            if (folder || (accepts(file.getName(),guide) && file.isFile()))
                items.add(new Item(file,folder));
        }
        items.sort(Comparator.comparing((Item item)->!item.folder)
                .thenComparing(item->item.file.getName(),String.CASE_INSENSITIVE_ORDER));
        return items;
    }

    static InputStream open(File root,File file,boolean guide) throws IOException {
        check(root,file);
        if (!accepts(file.getName(),guide) || !Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Unsupported file");
        return Files.newInputStream(file.toPath(),LinkOption.NOFOLLOW_LINKS);
    }
}
