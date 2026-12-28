package tv.nature.home;

import android.app.Application;
import android.net.Uri;
import android.os.SystemClock;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
public class IptvWarmupTest {
    private static final String MAIN="https://main.example/playlist.m3u8";
    private static final String BACKUP="https://mirror.example/live.m3u8?channel=42";
    private static final String LIVE="#EXTM3U\n#EXT-X-TARGETDURATION:5\n#EXTINF:5,\nseg.ts\n";
    private static final String MASTER="#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=400000\nvariant.m3u8\n";

    private static IptvStore.Channel channel(String url,String... backups) {
        return new IptvStore.Channel("warmup","Channel",url,"","","","",false,List.of(),List.of(backups));
    }

    private static IptvWarmup attempt() {
        return IptvWarmup.forRoute(new IptvFallback(channel(MAIN,BACKUP),true));
    }

    private static IptvWarmup inFlight() {
        IptvWarmup w=attempt();
        org.robolectric.util.ReflectionHelpers.setField(w,"deadline",SystemClock.elapsedRealtime()+3000L);
        org.robolectric.util.ReflectionHelpers.setField(w,"loading",true);
        return w;
    }

    private static void waitForLimit() {
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(1500));
    }

    @Test public void timeoutJoinsLoadingPlaylistAndHandsItOffOnce() throws Exception {
        int[] events={0,0};
        IptvWarmup w=inFlight();
        assertFalse(attempt().join(()->fail()));
        assertTrue(w.join(()->events[0]++));
        assertFalse(w.join(()->fail()));
        IptvWarmup.Manifest m=read(w,LIVE);
        w.complete(m,manifest->events[1]++);
        w.complete(m,manifest->fail());
        waitForLimit();
        assertArrayEquals(new int[]{0,1},events);
    }

    @Test public void joinIsBoundedAndDisarmedOnNavigationOrPrimaryResponse() throws Exception {
        int[] misses={0};
        IptvWarmup w=inFlight();
        IptvWarmup.Manifest m=read(w,LIVE);
        assertTrue(w.join(()->misses[0]++));
        waitForLimit();
        assertEquals(1,misses[0]);
        w.complete(m,ignored->fail());
        IptvWarmup next=inFlight();
        assertTrue(next.join(()->fail()));
        next.cancel();
        next.complete(m,ignored->fail());
        waitForLimit();
        assertEquals(1,misses[0]);
    }

    @Test public void failedWorkReleasesWaitingPlayerWithoutWaitingForDeadline() {
        int[] misses={0};
        IptvWarmup w=inFlight();
        assertTrue(w.join(()->misses[0]++));
        w.complete(null,ignored->fail());
        assertEquals(1,misses[0]);
        waitForLimit();
        assertEquals(1,misses[0]);
    }

    private static IptvWarmup.Manifest read(IptvWarmup attempt,String body) throws IOException {
        try(MediaResponse r=MediaResponse.buffered(body.getBytes(StandardCharsets.UTF_8))) {
            return attempt.read(r,Long.MAX_VALUE);
        }
    }

    @Test public void onlyFirstColdPublicHlsPairCanStartAnExtraRequest() {
        IptvStore.Channel ch=channel(MAIN,BACKUP);
        assertNull(IptvWarmup.forRoute(new IptvFallback(ch,false)));
        assertNull(IptvWarmup.forRoute(new IptvFallback(channel(MAIN),true)));
        for(String url:List.of("http://192.168.1.3/a.m3u8","https://nas.local/b.m3u8",
                "https://user@tv.example/k.m3u8","https://tv.example/a.ts","https://tv.example/live")) {
            assertNull(IptvWarmup.forRoute(new IptvFallback(channel(MAIN,url),true)));
            assertNull(IptvWarmup.forRoute(new IptvFallback(channel(url,BACKUP),true)));
        }
        IptvFallback route=new IptvFallback(ch,true);
        assertNotNull(IptvWarmup.forRoute(route));
        assertTrue(route.advance(true));
        assertNull(IptvWarmup.forRoute(route));
        assertFalse(new IptvFallback(ch,true).isBackup());
        route.rendered();
        assertNull(attempt());
        assertTrue(route.advance(false));
        assertEquals(MAIN,route.url());
        assertNull(IptvWarmup.forRoute(route));
        assertFalse(route.advance(true));
    }

    @Test public void primaryResponseOrChangeOfChannelDisarmsEvenAQueuedResult() throws Exception {
        IptvWarmup w=attempt();
        IptvWarmup.Manifest m=read(w,MASTER);
        assertNotNull(m);
        w.cancel();
        assertFalse(w.claim(m,Long.MAX_VALUE));
        assertThrows(InterruptedIOException.class,()->read(w,LIVE));
        IptvWarmup next=attempt();
        assertFalse(next.claim(read(next,LIVE),SystemClock.elapsedRealtime()));
        assertTrue(next.claim(read(next,LIVE),Long.MAX_VALUE));
        assertFalse(next.claim(m,Long.MAX_VALUE));
    }

    @Test public void onlyCompleteBoundedHlsCanWin() throws Exception {
        IptvWarmup w=attempt();
        assertNotNull(read(w,MASTER));
        assertNotNull(read(w,LIVE));
        assertNull(read(w,"#EXTM3U\n#EXT-X-TARGETDURATION:5\n"));
        assertNull(read(w,LIVE+"a".repeat(IptvHealth.MAX_MANIFEST)));
        for(String bad:List.of("","<html>offline</html>","#EXTM3U\n#EXTINF:-1,Station\nstation\n")) {
            try {assertNull(read(w,bad));} catch(IOException malformed) { /* ignored by warmup */ }
        }
        try(MediaResponse r=MediaResponse.buffered(LIVE.getBytes(StandardCharsets.UTF_8))) {
            assertThrows(InterruptedIOException.class,()->w.read(r,SystemClock.elapsedRealtime()));
        }
    }

    @Test public void playlistWithBlockedResourcesOrOnlyGapsCannotSupersedePrimary() throws Exception {
        IptvWarmup w=attempt();
        assertNull(read(w,MASTER.replace("variant.m3u8","http://mirror.example/blocked.m3u8")));
        assertNull(read(w,LIVE.replace("seg.ts","http://mirror.example/segment.ts")));
        assertNull(read(w,LIVE.replace("seg.ts","#EXT-X-GAP\nseg.ts")));
        assertNull(read(w,LIVE.replace("#EXTINF","#EXT-X-KEY:METHOD=AES-128,URI=\"http://mirror.example/key\"\n#EXTINF")));
        assertNull(read(w,LIVE.replace("#EXTINF","#EXT-X-MAP:URI=\"http://mirror.example/init\"\n#EXTINF")));
    }

    @Test public void exactManifestReachesMedia3OnceWithoutASecondConnection() throws Exception {
        IptvWarmup.Manifest m=read(attempt(),LIVE);
        DataSpec get=new DataSpec(Uri.parse(BACKUP));
        DataSource source=IptvDataSource.factory(BACKUP,false,null,m,new IptvStartup(false,0))
                .createDataSource(androidx.media3.common.C.DATA_TYPE_MANIFEST);
        byte[] expected=LIVE.getBytes(StandardCharsets.UTF_8), out=new byte[expected.length];
        try {
            assertEquals(expected.length,source.open(get));
            assertEquals(get.uri,source.getUri());
            assertEquals(out.length,source.read(out,0,out.length));
            assertArrayEquals(expected,out);
            assertEquals(-1,source.read(out,0,1));
        } finally {source.close();}
        assertNull(m.take(get));
        assertNull(read(attempt(),LIVE).take(get.subrange(1)));
        assertNull(read(attempt(),LIVE).take(get.subrange(0,8)));
        assertNull(read(attempt(),LIVE).take(new DataSpec(Uri.parse(BACKUP+"0"))));
        assertNull(read(attempt(),LIVE).take(get.buildUpon().setHttpMethod(DataSpec.HTTP_METHOD_HEAD).build()));
        IptvWarmup.Manifest stale=read(attempt(),LIVE);
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2));
        assertNull(stale.take(get));
    }
}
