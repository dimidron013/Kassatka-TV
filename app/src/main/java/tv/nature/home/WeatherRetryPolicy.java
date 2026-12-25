package tv.nature.home;

final class WeatherRetryPolicy {
    static long delayMillis(int failures) {
        return Math.min(300_000L, 30_000L * (1L << Math.min(4, Math.max(0, failures - 1))));
    }
}
