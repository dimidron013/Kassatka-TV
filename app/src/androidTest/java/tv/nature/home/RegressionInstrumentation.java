package tv.nature.home;

import android.app.Instrumentation;
import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;

/** Device checks use the real media framework and real overlay, without power actions. */
public final class RegressionInstrumentation extends Instrumentation {
    private int checks;
    private boolean mediaOnly;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        mediaOnly = args != null && "true".equals(args.getString("mediaOnly"));
        start();
    }
    private void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        checks++;
    }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            check(WeatherRetryPolicy.delayMillis(1) == 30_000L, "retry starts at 30s");
            check(WeatherRetryPolicy.delayMillis(20) == 300_000L, "retry capped at 5min");
            media("valid.mp4", true);
            media("fragmented.mp4", true);
            media("audio-only.mp4", false);
            media("broken.mp4", false);
            if (mediaOnly) {
                result.putString("stream", "PASS " + checks + " checks; media validation and weather retry\n");
                finish(Activity.RESULT_OK, result);
                return;
            }
            RemoteKeyService service = null;
            Field current = RemoteKeyService.class.getDeclaredField("currentService");
            current.setAccessible(true);
            for (int i = 0; i < 300 && service == null; i++) {
                service = (RemoteKeyService) ((WeakReference<?>) current.get(null)).get();
                if (service == null) SystemClock.sleep(100);
            }
            check(service != null, "accessibility service connected");
            RemoteKeyService keys = service;
            Throwable[] failure = {null};
            runOnMainSync(() -> {
                try { overlayKeys(keys); } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw new AssertionError(failure[0]);
            result.putString("stream", "PASS " + checks + " checks; media and held OK/BACK\n");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable failure) {
            result.putString("stream", "FAIL " + android.util.Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED, result);
        }
    }
    private Object field(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
    private boolean key(RemoteKeyService keys, int code, int action, long down, int repeats) {
        return keys.onKeyEvent(new KeyEvent(down, SystemClock.uptimeMillis(), action, code,
                repeats, 0, 0, 0));
    }
    private void press(RemoteKeyService keys, int code) {
        long down = SystemClock.uptimeMillis();
        check(key(keys, code, KeyEvent.ACTION_DOWN, down, 0), "down consumed " + code);
        check(key(keys, code, KeyEvent.ACTION_UP, down, 0), "up consumed " + code);
    }
    private void overlayKeys(RemoteKeyService keys) throws Exception {
        check(RemoteKeyService.showGlassTimers(), "overlay opened");
        Object overlay = field(keys, "haierOverlay");
        if (overlay == null) overlay = field(keys, "overlay");
        press(keys, KeyEvent.KEYCODE_DPAD_DOWN);
        long down = SystemClock.uptimeMillis();
        check(key(keys, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_DOWN, down, 0), "OK down");
        Object choices = field(overlay, "choiceCard");
        check(choices != null, "sound choices opened");
        int selected = (Integer) field(overlay, "selectedChoice");
        for (int i = 1; i <= 20; i++)
            check(key(keys, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_DOWN, down, i), "OK repeat consumed");
        check(field(overlay, "choiceCard") == choices, "held OK did not confirm or advance");
        check((Integer) field(overlay, "selectedChoice") == selected, "volume unchanged");
        check(key(keys, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_UP, down, 0), "OK up consumed");
        press(keys, KeyEvent.KEYCODE_BACK);
        check(field(overlay, "choiceCard") == null, "Back closed nested choices only");
        press(keys, KeyEvent.KEYCODE_BACK);
        check(!(Boolean) field(overlay, "showing"), "Back closed panel and kept key ownership");
    }
    private void media(String name, boolean expected) throws Exception {
        File file = new File(getTargetContext().getCacheDir(), "regression-" + name);
        try (InputStream input = getContext().getAssets().open(name);
             FileOutputStream output = new FileOutputStream(file)) {
            byte[] data = new byte[8192];
            int n;
            while ((n = input.read(data)) != -1) output.write(data, 0, n);
        }
        WallpaperLibrary library = new WallpaperLibrary(getTargetContext());
        WallpaperLibrary.Entry entry = null;
        boolean accepted = false;
        try { entry = library.importFile(file); accepted = true; }
        catch (Exception rejected) { }
        finally {
            if (entry != null) library.remove(entry.id);
            file.delete();
        }
        check(accepted == expected, "media validation " + name + ", accepted=" + accepted);
    }
}
