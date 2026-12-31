package tv.nature.home;

import android.app.Application;
import androidx.media3.common.PlaybackException;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.net.ssl.SSLHandshakeException;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru")
public class IptvHealthTest {
    private static final String BASE="https://tv.example/live/";
    private static final String INDEX=BASE+"index.m3u8";
    private static final String MEDIA="#EXTM3U\n#EXT-X-TARGETDURATION:5\n";
    private static final String MASTER="#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=400000\n";

    private static InputStream body(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    @Test public void singleChannelRecognizesMasterAndMediaAndRewindsTheInput() throws Exception {
        for(String manifest:new String[]{MASTER+"sub/child.m3u8\n",MEDIA+"#EXTINF:5,\npart.ts\n"}) {
            try(BufferedInputStream input=new BufferedInputStream(body(manifest))) {
                assertTrue(IptvHealth.singleChannel(input,INDEX));
                assertArrayEquals(manifest.getBytes(StandardCharsets.UTF_8),input.readAllBytes());
            }
        }
        try(BufferedInputStream list=new BufferedInputStream(body(IptvParserTest.LIST))) {
            assertFalse(IptvHealth.singleChannel(list,INDEX));
            assertEquals(2,IptvParser.playlist(list,INDEX).size());
        }
    }

    @Test public void incompleteHlsCannotBeAddedAsAChannel() {
        for(String manifest:new String[]{MASTER,MEDIA,MEDIA+"#EXTINF:5,\n"}) {
            assertThrows(IOException.class,()->IptvHealth.singleChannel(
                    new BufferedInputStream(body(manifest)),INDEX));
        }
    }

    @Test public void httpAndTransportErrorsRetainSafeDetails() {
        for (int[] pair:new int[][]{{302,R.string.iptv_redirect},{403,R.string.iptv_denied},
                {410,R.string.iptv_gone},{503,R.string.iptv_http},{429,R.string.iptv_http},
                {204,R.string.iptv_format},{206,R.string.iptv_format},{408,R.string.iptv_http},
                {504,R.string.iptv_http},{451,R.string.iptv_denied},{404,R.string.iptv_gone}}) {
            IptvDataSource.HttpFailure status=new IptvDataSource.HttpFailure(pair[0]);
            IptvHealth.Result r=IptvHealth.failure(new PlaybackException(INDEX+"?secret",status,
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS));
            assertEquals(pair[1],r.reason);
            assertEquals(pair[0],r.http);
            String text=r.text(RuntimeEnvironment.getApplication());
            assertFalse(text.contains("secret"));
            assertTrue(text.contains(Integer.toString(pair[0])));
        }
        assertEquals(R.string.iptv_dns,IptvHealth.failure(new IOException(new UnknownHostException())).reason);
        assertEquals(R.string.iptv_tls,IptvHealth.failure(new SSLHandshakeException("secret")).reason);
        assertEquals(R.string.iptv_timeout,IptvHealth.failure(new SocketTimeoutException()).reason);
        assertEquals(R.string.iptv_network,IptvHealth.failure(new IOException()).reason);
        assertEquals(R.string.iptv_decoder,IptvHealth.failure(new PlaybackException("x",null,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)).reason);
        assertEquals(R.string.iptv_drm,IptvHealth.failure(new PlaybackException("x",null,
                PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED)).reason);
    }

    @Test public void previewHintsMatchTheCauseWithoutRevealingRawErrors() {
        Application c=RuntimeEnvironment.getApplication();
        assertEquals(R.string.iptv_hint_refresh,IptvHealth.failure(new IptvDataSource.HttpFailure(404)).hint());
        assertEquals(R.string.iptv_hint_access,IptvHealth.failure(new IptvDataSource.HttpFailure(403)).hint());
        assertEquals(R.string.iptv_hint_clock,IptvHealth.failure(new SSLHandshakeException("secret")).hint());
        assertEquals(R.string.iptv_hint_later,IptvHealth.failure(new SocketTimeoutException()).hint());
        assertEquals(R.string.iptv_hint_source,IptvHealth.failure(new PlaybackException("secret",null,
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED)).hint());
        IptvHealth.Result dns=IptvHealth.failure(new PlaybackException("secret",new IOException(
                new UnknownHostException("secret")),PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED));
        assertEquals(R.string.iptv_hint_network,dns.hint());
        assertEquals(c.getString(R.string.iptv_dns),dns.text(c));
        assertEquals(c.getString(R.string.iptv_rate_limited,429),
                IptvHealth.failure(new IptvDataSource.HttpFailure(429)).text(c));
        assertEquals(c.getString(R.string.iptv_server_error,503),
                IptvHealth.failure(new IptvDataSource.HttpFailure(503)).text(c));
        assertEquals(c.getString(R.string.iptv_play_error),IptvHealth.failure(new IllegalStateException("secret")).text(c));
        assertEquals(c.getString(R.string.iptv_network),IptvHealth.failure(new IptvDataSource.HttpFailure(-1)).text(c));
    }

    @Test public void httpDetailsDistinguishUnavailableResourcesFromTemporaryErrors() {
        Application c=RuntimeEnvironment.getApplication();
        for (int[] row:new int[][] {
                {401,R.string.iptv_auth_required,R.string.iptv_hint_access},
                {404,R.string.iptv_not_found,R.string.iptv_hint_refresh},
                {410,R.string.iptv_removed,R.string.iptv_hint_refresh},
                {451,R.string.iptv_legal_limit,R.string.iptv_hint_access},
                {408,R.string.iptv_timeout,R.string.iptv_hint_later},
                {504,R.string.iptv_timeout,R.string.iptv_hint_later}}) {
            IptvHealth.Result r=IptvHealth.failure(new IptvDataSource.HttpFailure(row[0]));
            assertEquals(c.getString(R.string.iptv_http_detail,c.getString(row[1]),row[0]),r.text(c));
            assertEquals(row[2],r.hint());
        }
    }

    @Test public void decoderErrorsAreNotAllUnsupportedCodecs() {
        Application c=RuntimeEnvironment.getApplication();
        for (int[] row:new int[][] {
                {PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,R.string.iptv_decoder_failed,R.string.iptv_hint_source},
                {PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,R.string.iptv_decoder_failed,R.string.iptv_hint_later},
                {PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,R.string.iptv_tv_limit,R.string.iptv_hint_source},
                {PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,R.string.iptv_decoder,R.string.iptv_hint_source}}) {
            IptvHealth.Result r=IptvHealth.failure(new PlaybackException(INDEX+"?secret",null,row[0]));
            assertEquals(R.string.iptv_decoder,r.reason);
            assertEquals(c.getString(row[1]),r.text(c));
            assertEquals(row[2],r.hint("News [Geo-blocked] [Not 24/7]"));
        }
    }

    @Test public void playlistLabelsAreHintsOnlyForMatchingFailures() throws Exception {
        Application c=RuntimeEnvironment.getApplication();
        List<IptvStore.Channel> channels=IptvParser.playlist(body("#EXTM3U\n"+
                "#EXTINF:-1,News (720p) [Geo-blocked]\n"+BASE+"news\n"+
                "#EXTINF:-1,Sports (1080p) [Not 24/7]\n"+BASE+"sport\n"),INDEX);
        String region=channels.get(0).name,hours=channels.get(1).name;
        assertEquals(c.getString(R.string.iptv_region_notice),IptvHealth.restriction(c,region));
        assertEquals(c.getString(R.string.iptv_hours_notice),IptvHealth.restriction(c,hours));
        assertEquals("",IptvHealth.restriction(c,"Geo-blocked News 24/7"));
        assertEquals("",IptvHealth.restriction(c,INDEX+"?name=[Geo-blocked]"));
        String both=IptvHealth.restriction(c,"secret [geo-blocked] [NOT 24/7]");
        assertTrue(both.contains(c.getString(R.string.iptv_region_notice)));
        assertTrue(both.contains(c.getString(R.string.iptv_hours_notice)));
        assertFalse(both.contains("secret"));
        IptvHealth.Result denied=IptvHealth.failure(new IptvDataSource.HttpFailure(403));
        assertEquals(R.string.iptv_region_notice,denied.hint(region));
        assertEquals(R.string.iptv_hint_access,denied.hint(hours));
        assertEquals(R.string.iptv_hint_access,denied.hint("News"));
        assertEquals(R.string.iptv_hours_notice,IptvHealth.failure(new SocketTimeoutException()).hint(hours));
        assertEquals(R.string.iptv_hint_network,IptvHealth.failure(new UnknownHostException()).hint(hours));
        assertEquals(R.string.iptv_hint_later,IptvHealth.failure(new IptvDataSource.HttpFailure(429)).hint(region));
        assertEquals(R.string.iptv_hint_refresh,IptvHealth.failure(new IptvDataSource.HttpFailure(410)).hint(hours));
    }

    private static InputStream shortSegment() {
        return new IptvHealth.ResponseStream(MediaResponse.buffered(new byte[512]));
    }

    @Test public void checksRelativeHlsWithBoundedSampleWithoutRequestingKeys() {
        List<String> visited=new ArrayList<>();
        ByteArrayInputStream segment=new ByteArrayInputStream(new byte[128*1024]);
        IptvHealth.Result r=IptvHealth.check(INDEX,(origin,url,timeout,headers)->{
            visited.add(url);
            assertEquals("https://tv.example",origin);
            assertTrue(timeout>0 && timeout<=3000);
            if (url.equals(INDEX)) return body(MASTER+"sub/child\n");
            if (url.equals(BASE+"sub/child")) return body(MEDIA+
                    "#EXT-X-KEY:METHOD=AES-128,URI=\"keys/private\"\n"+
                    "#EXTINF:5,\nold.ts\n#EXTINF:5,\n../latest.ts\n");
            assertEquals(BASE+"latest.ts",url);
            assertArrayEquals(new String[]{"Accept-Encoding","identity"},headers);
            return segment;
        });
        assertEquals(0,r.reason);
        assertEquals(Arrays.asList(INDEX,BASE+"sub/child",BASE+"latest.ts"),visited);
        assertEquals(64*1024,segment.available());
    }

    @Test public void shortDeclaredSegmentMustBeCompleteAndMoreThanAFirstByte() {
        for (int length:new int[]{0,1,512}) {
            IptvHealth.Result r=IptvHealth.check(INDEX,(o,url,t,h)->url.equals(INDEX)
                    ?body(MEDIA+"#EXTINF:5,\npart.ts\n")
                    :new IptvHealth.ResponseStream(MediaResponse.buffered(new byte[length])));
            assertEquals(length==0?R.string.iptv_format:length==1?R.string.iptv_unstable:0,r.reason);
        }
        assertEquals(R.string.iptv_format,IptvHealth.check(INDEX,(o,url,t,h)->url.equals(INDEX)
                ?body(MEDIA+"#EXTINF:5,\npart.ts\n"):body("<html>login</html>")).reason);
    }

    @Test public void firstBurstThenStallOrTruncationIsNotAPlayableSource() {
        for (IOException failure:new IOException[]{null,new SocketTimeoutException(),new IOException("secret")}) {
            int[] closed={0};
            IptvHealth.Result r=IptvHealth.check(INDEX,(o,url,t,h)->{
                if (url.equals(INDEX)) return body(MEDIA+"#EXTINF:5,\npart.ts\n");
                return new InputStream() {
                    int left=21733;
                    @Override public int read() {throw new AssertionError();}
                    @Override public int read(byte[] b,int off,int len) throws IOException {
                        if (left==0) {
                            if (failure!=null) throw failure;
                            return -1;
                        }
                        int n=Math.min(left,Math.min(537,len));
                        left-=n;
                        return n;
                    }
                    @Override public void close() {closed[0]++;}
                };
            });
            assertEquals(R.string.iptv_unstable,r.reason);
            assertEquals(1,closed[0]);
            assertFalse(r.text(RuntimeEnvironment.getApplication()).contains("secret"));
        }
    }

    @Test public void segmentCancellationStopsAtTheNextReadWithoutRetrying() {
        int[] reads={0};
        try {
            IptvHealth.Result r=IptvHealth.check(INDEX,(o,url,t,h)->url.equals(INDEX)
                    ?body(MEDIA+"#EXTINF:5,\npart.ts\n")
                    :new ByteArrayInputStream(new byte[128*1024]) {
                        @Override public int read(byte[] b,int off,int len) {
                            reads[0]++;
                            Thread.currentThread().interrupt();
                            return super.read(b,off,len);
                        }
                    });
            assertTrue(Thread.currentThread().isInterrupted());
            assertNotEquals(0,r.reason);
            assertEquals(1,reads[0]);
        } finally {Thread.interrupted();}
    }

    @Test public void byteRangeRespectsTheSampleLimitAndRequiresTheRequestedBytes() {
        for (int size:new int[]{512,65536}) {
            IptvHealth.Result r=IptvHealth.check(INDEX,(o,url,t,h)->{
                if (url.equals(INDEX)) return body(MEDIA+"#EXTINF:5,\n#EXT-X-BYTERANGE:131072@4096\nfile.ts\n");
                assertArrayEquals(new String[]{"Accept-Encoding","identity","Range","bytes=4096-69631"},h);
                return new ByteArrayInputStream(new byte[size]);
            });
            assertEquals(size<65536?R.string.iptv_unstable:0,r.reason);
        }
        assertEquals(R.string.iptv_format,IptvHealth.check(INDEX,(o,url,t,h)->url.equals(INDEX)
                ?body(MEDIA+"#EXTINF:5,\n#EXT-X-BYTERANGE:512@4096\nfile.ts\n"):shortSegment()).reason);
    }

    @Test public void reportsFailedSegmentAndRetriesAnotherQuality() {
        IptvHealth.Source source=(origin,url,timeout,headers)->{
            if (url.equals(INDEX)) return body(MASTER+"lost.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=800000\nok.m3u8\n");
            if (url.equals(BASE+"lost.m3u8")) return body(MEDIA+"#EXTINF:5,\nexpired.ts\n");
            if (url.equals(BASE+"expired.ts")) throw new IptvDataSource.HttpFailure(410);
            if (url.equals(BASE+"ok.m3u8")) return body(MEDIA+"#EXTINF:5,\n#EXT-X-BYTERANGE:256@4096\nfile.ts\n");
            assertEquals(BASE+"file.ts",url);
            assertTrue(Arrays.asList(headers).contains("bytes=4096-4351"));
            return new ByteArrayInputStream(new byte[256]);
        };
        assertEquals(410,IptvHealth.check(BASE+"lost.m3u8",source).http);
        assertEquals(0,IptvHealth.check(INDEX,source).reason);
    }

    @Test public void oneSlowConnectionGetsPlayerTimeoutAndStillChecksTheSegment() {
        List<Integer> timeouts=new ArrayList<>();
        IptvHealth.Result r=IptvHealth.check(INDEX,(origin,url,timeout,headers)->{
            timeouts.add(timeout);
            if (timeouts.size()==1) throw new SocketTimeoutException();
            if (url.equals(INDEX)) return body(MEDIA+"#EXTINF:5,\npart.ts\n");
            assertEquals(BASE+"part.ts",url);
            return shortSegment();
        });
        assertEquals(0,r.reason);
        assertEquals(Arrays.asList(3000,6500,6500),timeouts);
    }

    @Test public void slowSegmentReadReopensOnlyThatRangeAndClosesBothAttempts() {
        List<String> visited=new ArrayList<>();
        int[] closed={0};
        IptvHealth.Result r=IptvHealth.check(INDEX,(origin,url,timeout,headers)->{
            visited.add(url);
            if (url.equals(INDEX)) return body(MASTER+"sub/child\n");
            if (url.equals(BASE+"sub/child"))
                return body(MEDIA+"#EXTINF:5,\n#EXT-X-BYTERANGE:256@4096\n../file.ts\n");
            assertTrue(Arrays.asList(headers).contains("bytes=4096-4351"));
            return new InputStream() {
                @Override public int read() throws IOException {
                    if (timeout==3000) throw new SocketTimeoutException();
                    assertEquals(6500,timeout);
                    return 'G';
                }
                @Override public void close() {closed[0]++;}
            };
        });
        assertEquals(0,r.reason);
        assertEquals(Arrays.asList(INDEX,BASE+"sub/child",BASE+"file.ts",BASE+"file.ts"),visited);
        assertEquals(2,closed[0]);
    }

    @Test public void twoTimeoutsStopCheckingAndChildrenShareOneRetry() {
        List<String> visited=new ArrayList<>();
        IptvHealth.Result offline=IptvHealth.check(INDEX,(origin,url,timeout,headers)->{
            visited.add(url);
            throw new SocketTimeoutException();
        });
        assertEquals(R.string.iptv_timeout,offline.reason);
        assertEquals(Arrays.asList(INDEX,INDEX),visited);
        visited.clear();
        IptvHealth.Result segment=IptvHealth.check(INDEX,(origin,url,timeout,headers)->{
            visited.add(url);
            if (visited.size()==2) return body(MEDIA+"#EXTINF:5,\npart.ts\n");
            throw new SocketTimeoutException();
        });
        assertEquals(R.string.iptv_timeout,segment.reason);
        assertEquals(Arrays.asList(INDEX,INDEX,BASE+"part.ts"),visited);
    }

    @Test public void missingHlsHeaderRefreshesOnlyTheAffectedManifestBeforeProbingMedia() {
        for (String transientBody:List.of("", "Server busy", "<html>Offline</html>")) {
            List<String> visited=new ArrayList<>();
            IptvHealth.Result r=IptvHealth.check(INDEX,(origin,url,timeout,headers)->{
                visited.add(url);
                if (url.equals(INDEX)) return body(MASTER+"sub/child\n");
                if (visited.size()==2) return body(transientBody);
                if (visited.size()==3) {
                    assertTrue(Arrays.asList(headers).contains("no-cache"));
                    return body(MEDIA+"#EXTINF:5,\nseg.ts\n");
                }
                return shortSegment();
            });
            assertEquals(0,r.reason);
            assertEquals(List.of(INDEX,BASE+"sub/child",BASE+"sub/child",BASE+"sub/seg.ts"),visited);
        }
    }

    @Test public void invalidManifestCanNeitherPassNorConsumeMoreThanOneRecovery() {
        for (String payload:List.of("Offline",MEDIA+"#".repeat(IptvHealth.MAX_MANIFEST))) {
            int[] calls={0};
            IptvHealth.Result result=IptvHealth.check(INDEX+"?a=1",(origin,url,timeout,headers)->{
                calls[0]++;
                assertEquals(INDEX+"?a=1",url);
                return body(payload);
            });
            assertEquals(R.string.iptv_format,result.reason);
            assertEquals(payload.length()>IptvHealth.MAX_MANIFEST?1:2,calls[0]);
        }
        List<String> visited=new ArrayList<>();
        IptvHealth.Result result=IptvHealth.check(INDEX,(origin,url,timeout,headers)->{
            visited.add(url);
            if (visited.size()==1) return body("Temporary failure");
            if (url.equals(INDEX)) return body(MEDIA+"#EXTINF:5,\nfrag.ts\n");
            throw new SocketTimeoutException();
        });
        assertEquals(R.string.iptv_timeout,result.reason);
        assertEquals(List.of(INDEX,INDEX,BASE+"frag.ts"),visited);
    }

    @Test public void missingLiveSegmentNeedsNewVerifiedSegmentAndKeepsParent() {
        for (int status:new int[]{404,410}) {
            List<String> visited=new ArrayList<>();
            IptvHealth.Result result=IptvHealth.check(INDEX,(origin,url,timeout,headers)->{
                visited.add(url);
                if (url.equals(INDEX)) return body(MASTER+"sub/child\n");
                if (url.equals(BASE+"sub/child")) {
                    boolean refresh=Arrays.asList(headers).contains("no-cache");
                    return body(MEDIA+"#EXTINF:5,\n"+(refresh?"new.ts":"old.ts")+"\n");
                }
                if (url.endsWith("old.ts")) throw new IptvDataSource.HttpFailure(status);
                return shortSegment();
            });
            assertEquals(0,result.reason);
            assertEquals(List.of(INDEX,BASE+"sub/child",BASE+"sub/old.ts",BASE+"sub/child",
                    BASE+"sub/new.ts"),visited);
        }
    }

    @Test public void unchangedExpiredSegmentOrForbiddenReplacementCannotPass() {
        for (String updated:List.of("old.ts","http://192.168.1.1/private","new.ts")) {
            List<String> visited=new ArrayList<>();
            IptvHealth.Result result=IptvHealth.check(INDEX,(origin,url,timeout,headers)->{
                visited.add(url);
                if (url.equals(INDEX)) return body(MEDIA+"#EXTINF:5,\n"+(visited.size()==1?"old.ts":updated)+"\n");
                if (url.equals(BASE+"old.ts")) throw new IptvDataSource.HttpFailure(410);
                assertEquals(BASE+"new.ts",url);
                throw new IptvDataSource.HttpFailure(404);
            });
            if (updated.equals("new.ts")) {
                assertEquals(404,result.http);
                assertEquals(List.of(INDEX,BASE+"old.ts",INDEX,BASE+"new.ts"),visited);
            } else {
                assertEquals(updated.equals("old.ts")?R.string.iptv_gone:R.string.iptv_policy,result.reason);
                assertEquals(List.of(INDEX,BASE+"old.ts",INDEX),visited);
            }
        }
    }

    @Test public void accessFailuresAndEndedPlaylistsDoNotRefresh() {
        for (int status:new int[]{401,403,451,404,410}) {
            List<String> visited=new ArrayList<>();
            IptvHealth.Result result=IptvHealth.check(INDEX,(origin,url,timeout,headers)->{
                visited.add(url);
                if (url.equals(INDEX)) return body(MEDIA+"#EXTINF:5,\nseg.ts\n"+
                        (status==404 || status==410 ? "#EXT-X-ENDLIST\n" : ""));
                throw new IptvDataSource.HttpFailure(status);
            });
            assertEquals(status,result.http);
            assertEquals(List.of(INDEX,BASE+"seg.ts"),visited);
        }
    }

    @Test public void nonTimeoutRequestFailuresAreNeverRepeated() {
        for (IOException failure:new IOException[]{new IptvDataSource.HttpFailure(410),
                new IptvDataSource.HttpFailure(403),new IptvDataSource.Blocked(),
                new SSLHandshakeException("tls"),new UnknownHostException(),new InterruptedIOException()}) {
            int[] calls={0};
            IptvHealth.Result r=IptvHealth.check(INDEX,(origin,url,timeout,headers)->{
                calls[0]++;
                throw failure;
            });
            assertEquals(IptvHealth.failure(failure).reason,r.reason);
            assertEquals(1,calls[0]);
        }
    }

    @Test public void cancellationDuringTimeoutPreventsRetryOrNextQuality() {
        List<String> visited=new ArrayList<>();
        try {
            IptvHealth.check(INDEX,(origin,url,timeout,headers)->{
                visited.add(url);
                if (url.equals(INDEX)) return body(MASTER+"slow\n#EXT-X-STREAM-INF:BANDWIDTH=800000\nother\n");
                Thread.currentThread().interrupt();
                throw new SocketTimeoutException();
            });
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {Thread.interrupted();}
        assertEquals(Arrays.asList(INDEX,BASE+"slow"),visited);
    }

    @Test public void blockedAddressesAndRedirectsNeverReachAnotherHost() {
        IptvHealth.Source denied=(origin,url,timeout,headers)->{
            assertEquals(INDEX,url);
            return body(MEDIA+"#EXTINF:5,\nhttp://192.168.1.1/private\n");
        };
        assertEquals(R.string.iptv_policy,IptvHealth.check(INDEX,denied).reason);
        assertEquals(R.string.iptv_policy,IptvHealth.check("file:///private",denied).reason);
        assertEquals(R.string.iptv_policy,IptvHealth.check("http://tv.example/live",denied).reason);
        assertEquals(R.string.iptv_redirect,IptvHealth.check(INDEX,(origin,url,timeout,headers)->{
            throw new IptvDataSource.HttpFailure(307);
        }).reason);
    }

    @Test public void boundedManifestsAndNonHlsSources() {
        int[] requests={0};
        IptvHealth.Result recursive=IptvHealth.check(INDEX,(origin,url,timeout,headers)->{
            requests[0]++;
            return body(MASTER+"index.m3u8\n");
        });
        assertEquals(R.string.iptv_format,recursive.reason);
        assertEquals(2,requests[0]);
        for (String invalid:new String[]{"","<html>login</html>",MEDIA,MEDIA+"#".repeat(300000)})
            assertEquals(R.string.iptv_format,IptvHealth.check(INDEX,(o,url,t,h)->body(invalid)).reason);
        assertEquals(R.string.iptv_format,IptvHealth.check(BASE+"live.m3u",(o,url,t,h)->body("Offline")).reason);
        byte[] ts=new byte[188*6];
        for (int i=0;i<ts.length;i+=188) ts[i]=0x47;
        ByteArrayInputStream stream=new ByteArrayInputStream(ts);
        assertEquals(0,IptvHealth.check(BASE+"live.ts",(o,url,t,h)->stream).reason);
        assertTrue(stream.available()>=1000);
    }

    @Test public void interruptedWorkerDoesNotOpenAnySource() {
        Thread.currentThread().interrupt();
        try {
            IptvHealth.check(INDEX,(o,url,t,h)->{throw new AssertionError("cancelled");});
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {Thread.interrupted();}
    }
}
