package tv.nature.home;

import android.app.Application;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, application=Application.class)
public class IptvPilotContractTest {
    private static IptvStore.Channel pair(String name) {
        String base="https://example.org/"+name+"/";
        return new IptvStore.Channel(name,name,base+"main.m3u8","","","","",false,
                List.of(),List.of(base+"backup.m3u8"));
    }

    @Test public void serverPilotRanksBothPairsAndExpiresAtOneDay() throws Exception {
        File input=new File(RuntimeEnvironment.getApplication().getCacheDir(),"pilot.json");
        try (java.io.InputStream data=getClass().getResourceAsStream("/iptv-pilot-v1.json")) {
            assertNotNull(data);
            Files.copy(data,input.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        List<IptvStore.Channel> favorites=List.of(pair("live"),pair("panorama"));
        long generated=1798462800L;
        IptvRatings.Feed feed=IptvRatings.parse(input,favorites,generated);
        assertEquals(4,feed.scores.size());
        for (IptvStore.Channel channel:favorites) {
            String mirror=channel.alternatives.get(0);
            assertEquals(Integer.valueOf(25),feed.scores.get(channel.url));
            assertEquals(Integer.valueOf(100),feed.scores.get(mirror));
            IptvFallback order=new IptvFallback(channel,true,feed.scores::get);
            assertEquals(mirror,order.url());
            assertTrue(order.advance(false));
            assertEquals(channel.url,order.url());
        }
        assertThrows(IOException.class,()->IptvRatings.parse(input,favorites,generated+86400));
    }
}
