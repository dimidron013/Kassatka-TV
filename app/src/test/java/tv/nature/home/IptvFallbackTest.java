package tv.nature.home;

import android.app.Application;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
public class IptvFallbackTest {
    @org.junit.Before public void resetLocalPlayback() {
        IptvFallback.setEnabled(RuntimeEnvironment.getApplication(),false);
        IptvFallback.setEnabled(RuntimeEnvironment.getApplication(),true);
    }

    private final IptvStore.Channel channel=new IptvStore.Channel("test","Channel","https://example.org/a",
            "","","","",false,List.of(),List.of("https://example.org/b","https://example.org/c"));

    private ToIntFunction<String> scores(int primary,int first,int second) {
        return url->url.equals(channel.url)?primary:url.equals(channel.alternatives.get(0))?first:second;
    }

    private void assertOrder(IptvFallback route,int... indices) {
        for(int i=0;i<indices.length;i++) {
            if(i>0) assertTrue(route.advance(false));
            int index=indices[i];
            assertEquals(index==0?channel.url:channel.alternatives.get(index-1),route.url());
            if(i>0) assertFalse(route.rankedFirst());
        }
        assertFalse(route.advance(false));
    }

    @Test public void rankedMirrorsLeadOnlyWithComparableScoresAndTenPointAdvantage() {
        IptvFallback best=new IptvFallback(channel,true,scores(50,60,91));
        assertTrue(best.rankedFirst());
        assertFalse(best.fastConnect());
        assertNull(best.firstBackup());
        assertOrder(best,2,1,0);
        assertOrder(new IptvFallback(channel,true,scores(50,60,60)),1,2,0);
        assertOrder(new IptvFallback(channel,true,scores(50,59,60)),2,0,1);
        assertOrder(new IptvFallback(channel,true,scores(0,-1,10)),2,0,1);
        assertOrder(new IptvFallback(channel,true,scores(-1,80,100)),0,1,2);
        assertOrder(new IptvFallback(channel,true,scores(91,100,-1)),0,1,2);
        assertOrder(new IptvFallback(channel,true,false),0,1,2);
    }

    @Test public void noRatingLookupWhenFallbackOffOrNoBackupExists() {
        ToIntFunction<String> unexpected=url->{throw new AssertionError("Unexpected rating lookup");};
        IptvFallback off=new IptvFallback(channel,false,unexpected);
        assertFalse(off.rankedFirst());
        assertOrder(off,0);
        IptvStore.Channel only=new IptvStore.Channel("only","Channel",channel.url,"","","");
        assertOrder(new IptvFallback(only,true,unexpected),0);
    }

    @Test public void unknownAndCloseScoresKeepTheirRelativePlaylistOrder() {
        IptvStore.Channel three=new IptvStore.Channel("three","Channel",channel.url,"","","","",false,
                List.of(),List.of("https://example.org/b","https://example.org/c","https://example.org/d"));
        Map<String,Integer> ratings=Map.of(three.url,65,three.alternatives.get(1),74,three.alternatives.get(2),88);
        IptvFallback route=new IptvFallback(three,true,url->ratings.getOrDefault(url,-1));
        assertEquals(three.alternatives.get(2),route.url());
        assertTrue(route.advance(false));
        assertOrder(route,0,1,2);
    }

    @Test public void localPrimaryAfterFailedRatedMirrorWinsAndWarmsCorrectNextAddress() {
        ToIntFunction<String> scores=scores(45,53,92);
        IptvFallback first=new IptvFallback(channel,true,scores);
        assertTrue(first.rankedFirst());
        assertTrue(first.advance(true));
        assertFalse(first.isBackup());
        first.rendered();
        IptvFallback next=new IptvFallback(channel,true,scores);
        assertFalse(next.isBackup());
        assertFalse(next.rankedFirst());
        assertTrue(next.fastConnect());
        String warmed=next.firstBackup();
        assertEquals(channel.alternatives.get(1),warmed);
        assertTrue(next.advance(true));
        assertEquals(warmed,next.url());
        assertOrder(next,2,1,0);
        assertTrue(new IptvFallback(channel,true,scores).rankedFirst());
    }

    @Test public void primaryHintExpiresWithoutExtensionAndNeverDuplicatesPrimary() {
        ToIntFunction<String> scores=scores(20,40,90);
        IptvFallback.remember(channel,0,IptvStore.revision());
        ShadowSystemClock.advanceBy(Duration.ofMinutes(4));
        IptvFallback local=new IptvFallback(channel,true,scores);
        assertFalse(local.isBackup());
        local.rendered();
        ShadowSystemClock.advanceBy(Duration.ofMinutes(1));
        assertTrue(new IptvFallback(channel,true,scores).rankedFirst());
        assertOrder(local,0,2,1);
    }

    @Test public void recentMirrorWinsEvenWhenRemoteWouldPickAnotherOne() {
        IptvFallback.remember(channel,1,IptvStore.revision());
        IptvFallback local=new IptvFallback(channel,true,scores(40,30,90));
        assertFalse(local.rankedFirst());
        assertOrder(local,1,2,0);
        assertTrue(new IptvFallback(channel,true,scores(40,30,90)).rankedFirst());
    }

    @Test public void initialTimeoutGivesSlowPrimaryOneFullRetryOnlyAfterAllBackups() {
        IptvFallback route=new IptvFallback(channel,true);
        assertTrue(route.fastConnect());
        for(String url:channel.alternatives) {
            assertTrue(route.advance(true));
            assertEquals(url,route.url());
            assertFalse(route.fastConnect());
        }
        assertTrue(route.advance(true));
        assertEquals(channel.url,route.url());
        assertFalse(route.fastConnect());
        assertFalse(route.advance(true));
    }

    @Test public void playbackPrefersRecentWorkingMirrorThenTriesPrimaryWithoutDuplicatingMirrors() {
        IptvFallback route=new IptvFallback(channel,true);
        assertTrue(route.advance(false));
        assertTrue(route.advance(false));
        assertFalse(new IptvFallback(channel,true).isBackup());
        route.rendered();
        IptvFallback next=new IptvFallback(channel,true);
        assertEquals(channel.alternatives.get(1),next.url());
        assertFalse(next.fastConnect());
        assertTrue(next.advance(true));
        assertEquals(channel.url,next.url());
        assertFalse(new IptvFallback(channel,true).isBackup());
        assertTrue(next.advance(false));
        assertEquals(channel.alternatives.get(0),next.url());
        assertFalse(next.advance(false));
    }

    @Test public void hintExpiresEvenIfUsedAndNeverOverridesOptOut() {
        IptvFallback.remember(channel,1,IptvStore.revision());
        IptvFallback off=new IptvFallback(channel,false);
        assertFalse(off.isBackup());
        assertFalse(off.fastConnect());
        assertFalse(off.advance(true));
        ShadowSystemClock.advanceBy(Duration.ofMinutes(4));
        IptvFallback recent=new IptvFallback(channel,true);
        assertTrue(recent.isBackup());
        recent.rendered();
        ShadowSystemClock.advanceBy(Duration.ofMinutes(1));
        assertFalse(new IptvFallback(channel,true).isBackup());
    }

    @Test public void playlistChangesInvalidateHintsAndLateResults() throws Exception {
        long old=IptvStore.revision();
        IptvFallback.remember(channel,1,old);
        assertTrue(new IptvFallback(channel,true).isBackup());
        IptvStore.clear(RuntimeEnvironment.getApplication());
        IptvFallback.remember(channel,2,old);
        assertFalse(new IptvFallback(channel,true).isBackup());
        IptvFallback.remember(channel,2,IptvStore.revision());
        IptvFallback.remember(channel,0,IptvStore.revision());
        assertFalse(new IptvFallback(channel,true).isBackup());
    }
}
