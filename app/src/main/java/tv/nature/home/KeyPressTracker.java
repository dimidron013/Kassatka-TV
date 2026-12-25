package tv.nature.home;

import java.util.HashMap;
import java.util.Map;

/** Keeps ownership of a consumed physical press until its matching release. */
final class KeyPressTracker {
    private static final class Press {
        final long downTime;
        final boolean arrowsRepeat;
        Press(long downTime, boolean arrowsRepeat) {
            this.downTime = downTime;
            this.arrowsRepeat = arrowsRepeat;
        }
    }
    private final Map<String, Press> presses = new HashMap<>();
    boolean hasCapturedKey() { return !presses.isEmpty(); }

    boolean owns(String key, long downTime) {
        Press press = presses.get(key);
        return press != null && press.downTime == downTime;
    }

    boolean repeats(String key) {
        Press press = presses.get(key);
        return press != null && press.arrowsRepeat;
    }

    void capture(String key, long downTime, boolean arrowsRepeat) {
        presses.put(key, new Press(downTime, arrowsRepeat));
    }

    void release(String key) { presses.remove(key); }
}
