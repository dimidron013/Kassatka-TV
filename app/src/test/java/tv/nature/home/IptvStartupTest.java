package tv.nature.home;

import android.app.Application;
import android.net.Uri;
import androidx.media3.common.C;
import androidx.media3.common.ParserException;
import androidx.media3.datasource.DataSpec;
import androidx.media3.exoplayer.source.LoadEventInfo;
import androidx.media3.exoplayer.source.MediaLoadData;
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.SSLException;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
public class IptvStartupTest {
    private static LoadErrorInfo failure(int type,IOException e) {
        DataSpec spec=new DataSpec(Uri.parse("https://tv.example/live.m3u8"));
        return new LoadErrorInfo(new LoadEventInfo(1,spec,0),new MediaLoadData(type),e,1);
    }

    @Test public void brokenManifestHasOneRetryEvenWithoutAMirror() {
        IptvStartup s=new IptvStartup(false,0);
        assertTrue(s.quickManifest());
        LoadErrorInfo bad=failure(C.DATA_TYPE_MANIFEST,ParserException.createForMalformedManifest("header",null));
        assertEquals(200,s.getRetryDelayMsFor(bad));
        assertTrue(s.refreshManifest());
        assertFalse(s.quickManifest());
        assertEquals(C.TIME_UNSET,s.getRetryDelayMsFor(bad));
        assertEquals(C.TIME_UNSET,s.getRetryDelayMsFor(failure(C.DATA_TYPE_MANIFEST,new SocketTimeoutException())));
        s.frame(false);
        assertFalse(s.refreshManifest());
        assertFalse(s.starting());
    }

    @Test public void readTimeoutBeforeFirstFrameUsesMirrorOrOneNormalAttempt() {
        LoadErrorInfo timeout=failure(C.DATA_TYPE_MANIFEST,new SocketTimeoutException());
        IptvStartup direct=new IptvStartup(false,0);
        IptvStartup mirror=new IptvStartup(true,0);
        assertEquals(200,direct.getRetryDelayMsFor(timeout));
        assertFalse(direct.quickManifest());
        assertEquals(C.TIME_UNSET,mirror.getRetryDelayMsFor(timeout));
        assertFalse(mirror.refreshManifest());
        mirror.frame(true);
        assertNotEquals(C.TIME_UNSET,mirror.getRetryDelayMsFor(timeout));
    }

    @Test public void vanishedLiveFragmentRejoinsOnceButNotVodOrAnotherLoad() {
        for(int code:new int[]{404,410}) {
            IptvDataSource.HttpFailure gone=new IptvDataSource.HttpFailure(code);
            LoadErrorInfo chunk=failure(C.DATA_TYPE_MEDIA,gone);
            IptvStartup vod=new IptvStartup(false,0);
            assertEquals(C.TIME_UNSET,vod.getRetryDelayMsFor(chunk));
            assertFalse(vod.refreshWindow(gone));
            IptvStartup live=new IptvStartup(true,0);
            live.live=true;
            assertEquals(C.TIME_UNSET,live.getRetryDelayMsFor(chunk));
            assertFalse(live.refreshWindow(new IptvDataSource.HttpFailure(code)));
            assertTrue(live.refreshWindow(new IOException(gone)));
            assertTrue(live.refreshManifest());
            assertFalse(live.refreshWindow(gone));
            assertEquals(C.TIME_UNSET,live.getRetryDelayMsFor(chunk));
            assertFalse(live.refreshWindow(gone));
        }
    }

    @Test public void noRecoveryForAccessErrorsOrMissingPlaylist() {
        IptvStartup s=new IptvStartup(true,0);
        s.live=true;
        for(IOException error:new IOException[]{new IptvDataSource.Blocked(),new SSLException("tls"),
                new IptvDataSource.HttpFailure(302),new IptvDataSource.HttpFailure(403),
                new IptvDataSource.HttpFailure(404),new IptvDataSource.HttpFailure(410),
                new IptvDataSource.HttpFailure(429),new IptvDataSource.HttpFailure(451)}) {
            assertEquals(C.TIME_UNSET,s.getRetryDelayMsFor(failure(C.DATA_TYPE_MANIFEST,error)));
            assertFalse(s.refreshWindow(error));
            assertFalse(s.refreshManifest());
        }
    }

    @Test public void onlyHlsHeaderCanDisarmWarmup() {
        IptvStartup s=new IptvStartup(true,0);
        for(String invalid:new String[]{"","<html>","{}","text","#EXTINF:2"}) {
            byte[] data=invalid.getBytes(StandardCharsets.UTF_8);
            assertFalse(s.header(data,data.length));
        }
        byte[] valid="\ufeff#EXTM3U\n#EXTINF:".getBytes(StandardCharsets.UTF_8);
        assertTrue(s.header(valid,valid.length));
    }
}
