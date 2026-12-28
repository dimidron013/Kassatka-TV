package tv.nature.home;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class WeatherRetryPolicyTest {
    @Test public void retriesBackOffToFiveMinutesAndRestartWithFirstFailure() {
        int[] seconds = {30, 30, 60, 120, 240, 300, 300};
        for (int failures = 0; failures < seconds.length; failures++) {
            assertEquals(seconds[failures] * 1000L, WeatherRetryPolicy.delayMillis(failures));
        }
        assertEquals(300_000L, WeatherRetryPolicy.delayMillis(Integer.MAX_VALUE));
        assertEquals(30_000L, WeatherRetryPolicy.delayMillis(1));
    }
}
