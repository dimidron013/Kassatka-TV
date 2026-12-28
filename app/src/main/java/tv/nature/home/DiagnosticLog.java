package tv.nature.home;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.concurrent.Executor;

/** Small local diagnostic log. Never records typed text, city, Wi-Fi name or network traffic. */
final class DiagnosticLog {
    private static final String FILE = "diagnostics.txt";
    private static final int LIMIT = 80 * 1024;
    private static final Object LOCK = new Object();
    private static final Executor writer = IdleWorkers.pool(1);
    private static final ArrayDeque<Entry> pending = new ArrayDeque<>();
    private static boolean scheduled;

    private static final class Entry {
        final Context app;
        final String event;
        final long time = System.currentTimeMillis();
        Entry(Context context, String event) {
            app = context.getApplicationContext();
            this.event = event;
        }
    }

    private DiagnosticLog() { }

    static void crash(Context context, Throwable failure) {
        // Stack frames only: exception messages may contain URLs or user input.
        synchronized (LOCK) {
            drain();
            writeCrash(context, failure);
        }
    }

    private static void writeCrash(Context context, Throwable failure) {
        write(context, "CRASH " + BuildConfig.VERSION_NAME + " SDK="
                + android.os.Build.VERSION.SDK_INT + " " + failure.getClass().getName());
        Throwable cause = failure;
        for (int depth = 0; cause != null && depth < 4; depth++, cause = cause.getCause()) {
            if (depth > 0) write(context, "Caused by " + cause.getClass().getName());
            StackTraceElement[] frames = cause.getStackTrace();
            for (int i = 0; i < Math.min(20, frames.length); i++)
                write(context, "  at " + frames[i].toString().substring(0,
                        Math.min(170, frames[i].toString().length())));
        }
    }

    static void add(Context context, String event) {
        if (event == null || event.length() > 200) return;
        // The key listener never waits for rotation or a disk flush.
        synchronized (pending) {
            if (pending.size() >= 256) pending.removeFirst();
            pending.addLast(new Entry(context,event));
            if (scheduled) return;
            scheduled = true;
        }
        writer.execute(DiagnosticLog::drain);
    }

    private static void drain() {
        synchronized (LOCK) {
            while (true) {
                Entry entry;
                synchronized (pending) {
                    entry = pending.pollFirst();
                    if (entry == null) { scheduled=false; return; }
                }
                append(entry);
            }
        }
    }

    private static void write(Context context,String event) {
        if (event.length()<=200) append(new Entry(context,event));
    }

    private static void append(Entry entry) {
        synchronized (LOCK) {
            try {
                File file = new File(entry.app.getFilesDir(), FILE);
                if (file.length() > LIMIT) {
                    byte[] data = readBytes(file);
                    int start = Math.max(0, data.length - LIMIT / 2);
                    while (start < data.length && data[start] != '\n') start++;
                    if (start < data.length) start++;
                    try (FileOutputStream out = new FileOutputStream(file, false)) {
                        out.write(data, start, data.length - start);
                    }
                }
                String line = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
                        .format(new Date(entry.time)) + " " + entry.event + "\n";
                try (FileOutputStream out = new FileOutputStream(file, true)) {
                    out.write(line.getBytes(StandardCharsets.UTF_8));
                }
            } catch (Exception error) {
                Log.w("KassatkaLog", "Diagnostic log unavailable", error);
            }
        }
    }

    static String read(Context context) {
        synchronized (LOCK) {
            drain();
            try {
                File file = new File(context.getFilesDir(), FILE);
                if (!file.isFile()) return "Журнал пока пуст";
                return new String(readBytes(file), StandardCharsets.UTF_8);
            } catch (Exception error) {
                return "Не удалось прочитать журнал";
            }
        }
    }

    private static byte[] readBytes(File file) throws Exception {
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] data = new byte[(int) Math.min(file.length(), LIMIT + 4096)];
            int offset = 0;
            while (offset < data.length) {
                int n = in.read(data, offset, data.length - offset);
                if (n < 0) break;
                offset += n;
            }
            if (offset == data.length) return data;
            return java.util.Arrays.copyOf(data, offset);
        }
    }
}
