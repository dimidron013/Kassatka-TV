package tv.nature.home;

public class KeyPressTrackerChecks {
    public static void main(String[] args) {
        KeyPressTracker tracker = new KeyPressTracker();
        tracker.capture("OK", 100, false);
        require(tracker.owns("OK", 100) && !tracker.repeats("OK"));
        require(!tracker.owns("OK", 101));
        tracker.release("OK");
        require(!tracker.owns("OK", 100));
        tracker.capture("DOWN", 200, true);
        require(tracker.owns("DOWN", 200) && tracker.repeats("DOWN"));
        require(WeatherRetryPolicy.delayMillis(1) == 30_000);
        require(WeatherRetryPolicy.delayMillis(2) == 60_000);
        require(WeatherRetryPolicy.delayMillis(100) == 300_000);
        System.out.println("PASS key press ownership and weather retry");
    }
    static void require(boolean value) { if (!value) throw new AssertionError(); }
}
