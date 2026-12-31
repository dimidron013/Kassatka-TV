package tv.nature.home;

import android.content.Context;
import android.net.Uri;

import androidx.media3.common.C;
import androidx.media3.common.ParserException;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.util.UriUtil;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser;
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateException;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import javax.net.ssl.SSLException;

/** On-demand transport check. Only playback can confirm a decoded frame. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class IptvHealth {
    static final int MAX_MANIFEST=256*1024;
    private static final int MAX_SAMPLE=64*1024, MIN_SAMPLE=188;
    private static final byte[] REJECTED_SIZE=new byte[0];
    private static final int FAST_MS=3000, RETRY_MS=6500;
    private static final Result OK=new Result(0,0);
    private static final Result FORMAT=new Result(R.string.iptv_format,0);
    private static final Result UNSTABLE=new Result(R.string.iptv_unstable,0);
    private static final Pattern REGION=Pattern.compile("(?i)(?:^|\\s)\\[geo-blocked\\](?=\\s|$)");
    private static final Pattern SCHEDULE=Pattern.compile("(?i)(?:^|\\s)\\[not 24/7\\](?=\\s|$)");

    // Playlist labels describe the station, not the cause of a failed request.
    static String restriction(Context c,String name) {
        if (name==null) return "";
        String region=REGION.matcher(name).find()?c.getString(R.string.iptv_region_notice):"";
        if (!SCHEDULE.matcher(name).find()) return region;
        String hours=c.getString(R.string.iptv_hours_notice);
        return region.isEmpty()?hours:region+" · "+hours;
    }

    static final class Result {
        final int reason,http;
        private final int decoderCode;
        Result(int reason,int http) {this(reason,http,0);}
        private Result(int reason,int http,int decoderCode) {
            this.reason=reason;this.http=http;this.decoderCode=decoderCode;
        }
        String text(Context c) {
            if (reason==0) return c.getString(R.string.iptv_ok_source);
            if (reason==R.string.iptv_decoder) {
                if (decoderCode==PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)
                    return c.getString(R.string.iptv_decoder);
                if (decoderCode==PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES)
                    return c.getString(R.string.iptv_tv_limit);
                return c.getString(R.string.iptv_decoder_failed);
            }
            if (http==0) return c.getString(reason);
            if (http==429) return c.getString(R.string.iptv_rate_limited,http);
            int detail=switch(http) {
                case 401 -> R.string.iptv_auth_required;
                case 404 -> R.string.iptv_not_found;
                case 410 -> R.string.iptv_removed;
                case 451 -> R.string.iptv_legal_limit;
                case 408,504 -> R.string.iptv_timeout;
                default -> reason==R.string.iptv_redirect || reason==R.string.iptv_format ? reason : 0;
            };
            if (detail!=0) return c.getString(R.string.iptv_http_detail,c.getString(detail),http);
            if (http>=500) return c.getString(R.string.iptv_server_error,http);
            return c.getString(reason,http);
        }

        int hint(String name) {
            if (name!=null) {
                if ((http==403 || http==451) && REGION.matcher(name).find()) return R.string.iptv_region_notice;
                if ((http==404 || http==204 || reason==R.string.iptv_timeout ||
                        reason==R.string.iptv_playlist_stalled) && SCHEDULE.matcher(name).find())
                    return R.string.iptv_hours_notice;
            }
            return hint();
        }

        int hint() {
            if (decoderCode==PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED)
                return R.string.iptv_hint_later;
            if (reason==R.string.iptv_network || reason==R.string.iptv_dns) return R.string.iptv_hint_network;
            if (reason==R.string.iptv_tls) return R.string.iptv_hint_clock;
            if (reason==R.string.iptv_gone || reason==R.string.iptv_redirect) return R.string.iptv_hint_refresh;
            if (reason==R.string.iptv_denied || reason==R.string.iptv_drm) return R.string.iptv_hint_access;
            if (reason==R.string.iptv_format || reason==R.string.iptv_decoder || reason==R.string.iptv_policy)
                return R.string.iptv_hint_source;
            return R.string.iptv_hint_later;
        }
    }

    private static Result httpFailure(int status) {
        if (status<100 || status>599) return new Result(R.string.iptv_network,0);
        int reason=switch(status) {
            case 301,302,303,307,308 -> R.string.iptv_redirect;
            case 401,403,451 -> R.string.iptv_denied;
            case 404,410 -> R.string.iptv_gone;
            case 200,204,206 -> R.string.iptv_format;
            default -> R.string.iptv_http;
        };
        return new Result(reason,status);
    }

    static Result failure(Throwable error) {
        int reason=R.string.iptv_play_error;
        int decoderCode=0;
        for (int depth=0;error!=null && depth<16;depth++,error=error.getCause()) {
            if (error instanceof IptvDataSource.HttpFailure status) return httpFailure(status.status);
            if (error instanceof HttpDataSource.InvalidResponseCodeException status) return httpFailure(status.responseCode);
            if (error instanceof IptvDataSource.Blocked) return new Result(R.string.iptv_policy,0);
            if (error instanceof HlsPlaylistTracker.PlaylistStuckException ||
                    error instanceof HlsPlaylistTracker.PlaylistResetException)
                return new Result(R.string.iptv_playlist_stalled,0);
            if (error instanceof UnknownHostException) return new Result(R.string.iptv_dns,0);
            if (error instanceof SocketTimeoutException) return new Result(R.string.iptv_timeout,0);
            if (error instanceof SSLException || error instanceof CertificateException)
                return new Result(R.string.iptv_tls,0);
            if (error instanceof ParserException) reason=R.string.iptv_format;
            else if (error instanceof IOException && reason==R.string.iptv_play_error) reason=R.string.iptv_network;
            if (error instanceof PlaybackException playback) {
                int code=playback.errorCode;
                if (code==PlaybackException.ERROR_CODE_TIMEOUT ||
                        code==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
                    reason=R.string.iptv_timeout;
                else if (code==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
                    reason=R.string.iptv_network;
                else if (code==PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED ||
                        code==PlaybackException.ERROR_CODE_IO_NO_PERMISSION)
                    reason=R.string.iptv_policy;
                else if (code==PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE ||
                        code>=PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED &&
                                code<=PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED)
                    reason=R.string.iptv_format;
                else if (code>=PlaybackException.ERROR_CODE_DECODER_INIT_FAILED &&
                        code<=PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED) {
                    reason=R.string.iptv_decoder;
                    decoderCode=code;
                }
                else if (code>=PlaybackException.ERROR_CODE_DRM_UNSPECIFIED &&
                        code<=PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED)
                    reason=R.string.iptv_drm;
            }
        }
        return new Result(reason,0,reason==R.string.iptv_decoder?decoderCode:0);
    }

    interface Source {
        InputStream open(String origin,String url,int timeout,String[] headers) throws IOException;
    }

    private final String origin;
    private final Source source;
    private final long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(16);
    private boolean retried;

    private IptvHealth(String url,Source source) {
        this.origin=IptvDataSource.origin(url);
        this.source=source;
    }

    static final class ResponseStream extends FilterInputStream {
        private final MediaResponse response;
        ResponseStream(MediaResponse response) {
            super(response.stream);
            this.response=response;
        }
        @Override public void close() throws IOException {response.close();}
    }

    static Result check(String url) {
        return check(url,(origin,address,timeout,headers)->new ResponseStream(
                IptvDataSource.get(origin,address,timeout,timeout,headers)));
    }

    static Result check(String url,Source source) {
        String address=IptvParser.url(url);
        if (address==null) return new Result(R.string.iptv_policy,0);
        try {
            return new IptvHealth(address,source).playlist(address,null);
        } catch (IOException failed) {
            return failure(failed);
        } catch (RuntimeException malformed) {
            return FORMAT;
        }
    }

    private int budget() throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        long remaining=TimeUnit.NANOSECONDS.toMillis(deadline-System.nanoTime());
        if (remaining<=0) throw new SocketTimeoutException();
        return (int)Math.min(retried?RETRY_MS:FAST_MS,remaining);
    }

    private interface Read<T> {
        T from(InputStream in) throws IOException;
    }

    // Timeouts, temporary non-HLS responses and a moving live window share
    // one recovery attempt and the original deadline, including all variants.
    private boolean retry() {
        if (retried) return false;
        retried=true;
        return true;
    }

    private <T> T fetch(String address,Read<T> read,String... headers) throws IOException {
        if (!IptvDataSource.allowed(origin,address)) throw new IptvDataSource.Blocked();
        while (true) {
            int timeout=budget();
            boolean complete=false;
            try (InputStream in=source.open(origin,address,timeout,headers)) {
                budget();
                T value=read.from(in);
                complete=true;
                budget();
                return value;
            } catch (SocketTimeoutException slow) {
                if (complete || !retry()) throw slow;
            }
        }
    }

    static String prefix(byte[] buf,int length) {
        return new String(buf,0,Math.min(length,16),StandardCharsets.UTF_8).replace("\ufeff","").trim();
    }

    interface Budget {void check() throws IOException;}

    static byte[] manifest(InputStream in,Budget limit) throws IOException {
        byte[] buf=new byte[4096];
        int n=0;
        while (n<16) {
            limit.check();
            int read=in.read(buf,n,16-n);
            if (read<=0) break;
            n+=read;
        }
        if (!prefix(buf,n).startsWith("#EXTM3U")) return Arrays.copyOf(buf,n);
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        data.write(buf,0,n);
        while (true) {
            limit.check();
            int read=in.read(buf,0,Math.min(buf.length,MAX_MANIFEST-data.size()+1));
            if (read<0) break;
            if (read==0 || data.size()+read>MAX_MANIFEST) return REJECTED_SIZE;
            data.write(buf,0,read);
        }
        return data.toByteArray();
    }

    // Both IPTV lists and a single HLS stream use .m3u8. Inspect the document without
    // contacting any of its renditions, keys or segments. Larger catalogs remain streaming.
    static boolean singleChannel(java.io.BufferedInputStream input,String address) throws IOException {
        input.mark(MAX_MANIFEST+2);
        byte[] bytes=manifest(input,()->{
            if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        });
        input.reset();
        if(!prefix(bytes,bytes.length).startsWith("#EXTM3U")) return false;
        String text=new String(bytes,StandardCharsets.UTF_8);
        if(!text.contains("#EXT-X-STREAM-INF:") && !text.contains("#EXT-X-TARGETDURATION:")) return false;
        HlsPlaylist parsed=new HlsPlaylistParser().parse(Uri.parse(address),new ByteArrayInputStream(bytes));
        if(parsed instanceof HlsMultivariantPlaylist master && !master.variants.isEmpty()) return true;
        if(parsed instanceof HlsMediaPlaylist media && latest(media)!=null) return true;
        throw new IOException();
    }

    private byte[] document(String url,boolean refresh) throws IOException {
        String[] headers=refresh ? new String[]{"Accept-Encoding","identity","Cache-Control","no-cache"}
                : new String[]{"Accept-Encoding","identity"};
        return fetch(url,in->manifest(in,this::budget),headers);
    }

    private HlsPlaylist parse(String url,HlsMultivariantPlaylist master,byte[] bytes) throws IOException {
        budget();
        HlsPlaylistParser parser=master==null ? new HlsPlaylistParser() : new HlsPlaylistParser(master,null);
        return parser.parse(Uri.parse(url),new ByteArrayInputStream(bytes));
    }

    private Result playlist(String url,HlsMultivariantPlaylist master) throws IOException {
        byte[] bytes=document(url,false);
        String header=prefix(bytes,bytes.length);
        if (!header.startsWith("#EXTM3U")) {
            String path=Uri.parse(url).getPath();
            path=path==null ? "" : path.toLowerCase(Locale.ROOT);
            if (master==null && !path.endsWith(".m3u8") && !path.endsWith(".m3u"))
                return bytes.length==0 || header.startsWith("<") || header.startsWith("{") ? FORMAT : OK;
            if (bytes==REJECTED_SIZE || !retry()) return FORMAT;
            bytes=document(url,true);
            if (!prefix(bytes,bytes.length).startsWith("#EXTM3U")) return FORMAT;
        }
        HlsPlaylist parsed=parse(url,master,bytes);
        if (parsed instanceof HlsMultivariantPlaylist variants) {
            if (master!=null || variants.variants.isEmpty()) return FORMAT;
            // A single offline quality should not mark the entire station unavailable.
            Result last=FORMAT;
            for (int i=0;i<Math.min(2,variants.variants.size());i++) {
                budget();
                try {
                    last=playlist(variants.variants.get(i).url.toString(),variants);
                    if (last.reason==0) return last;
                } catch (IOException failed) {
                    if (failed instanceof InterruptedIOException && !(failed instanceof SocketTimeoutException))
                        throw failed;
                    last=failure(failed);
                }
            }
            return last;
        }
        if (!(parsed instanceof HlsMediaPlaylist media)) return FORMAT;
        HlsMediaPlaylist.SegmentBase part=latest(media);
        if (part==null) return FORMAT;
        try {
            return segment(url,part);
        } catch (IptvDataSource.HttpFailure missing) {
            if ((missing.status!=404 && missing.status!=410) || media.hasEndTag ||
                    media.playlistType==HlsMediaPlaylist.PLAYLIST_TYPE_VOD || !retry()) throw missing;
            // A live segment can leave the window between reading the list and the GET.
            // Reload only this rendition and require a different resource or byte range.
            if (!(parse(url,master,document(url,true)) instanceof HlsMediaPlaylist fresh)) return FORMAT;
            HlsMediaPlaylist.SegmentBase next=latest(fresh);
            if (next==null || (part.byteRangeOffset==next.byteRangeOffset &&
                    UriUtil.resolve(url,part.url).equals(UriUtil.resolve(url,next.url)))) throw missing;
            return segment(url,next);
        }
    }

    private static HlsMediaPlaylist.SegmentBase latest(HlsMediaPlaylist media) {
        for (int i=media.segments.size()-1;i>=0;i--) {
            HlsMediaPlaylist.Segment segment=media.segments.get(i);
            if (!segment.hasGapTag) return segment;
        }
        for (int i=media.trailingParts.size()-1;i>=0;i--) {
            HlsMediaPlaylist.Part part=media.trailingParts.get(i);
            if (!part.isPreload && !part.hasGapTag) return part;
        }
        return null;
    }

    static boolean allowedSegment(String origin,String base,HlsMediaPlaylist.SegmentBase part) {
        return IptvDataSource.allowed(origin,UriUtil.resolve(base,part.url)) &&
                (part.fullSegmentEncryptionKeyUri==null || IptvDataSource.allowed(origin,
                        UriUtil.resolve(base,part.fullSegmentEncryptionKeyUri))) &&
                (part.initializationSegment==null || IptvDataSource.allowed(origin,
                        UriUtil.resolve(base,part.initializationSegment.url)));
    }

    private Result segment(String base,HlsMediaPlaylist.SegmentBase part) throws IOException {
        if (part.drmInitData!=null) return new Result(R.string.iptv_drm,0);
        if (!allowedSegment(origin,base,part)) throw new IptvDataSource.Blocked();
        String url=UriUtil.resolve(base,part.url);
        boolean ranged=part.byteRangeLength!=C.LENGTH_UNSET;
        int limit=ranged?(int)Math.min(part.byteRangeLength,MAX_SAMPLE):MAX_SAMPLE;
        long start=part.byteRangeOffset;
        if (limit<=0 || start<0 || start>Long.MAX_VALUE-(limit-1)) return FORMAT;
        String[] headers=ranged ? new String[]{"Accept-Encoding","identity","Range","bytes="+start+"-"+(start+limit-1)} :
                new String[]{"Accept-Encoding","identity"};
        return fetch(url,in->sample(in,part,limit),headers);
    }

    // A server can send an initial burst then stall before the player has buffered a frame.
    // Use a bounded sample, or the complete segment if its declared length is smaller.
    private Result sample(InputStream in,HlsMediaPlaylist.SegmentBase part,int limit) throws IOException {
        if (in instanceof ResponseStream stream) {
            MediaResponse response=stream.response;
            if (part.byteRangeOffset>0 && response.status!=206) return FORMAT;
            if (part.byteRangeLength==C.LENGTH_UNSET && response.length>=0)
                limit=(int)Math.min(limit,response.length);
        }
        byte[] buffer=new byte[4096];
        int total=0;
        try {
            while (total<limit) {
                budget();
                int n=in.read(buffer,0,Math.min(buffer.length,limit-total));
                if (n<=0) return total==0?FORMAT:UNSTABLE;
                if (total==0 && buffer[0]=='<' && part.fullSegmentEncryptionKeyUri==null) return FORMAT;
                total+=n;
            }
        } catch (IOException failed) {
            if (total==0 || (failed instanceof InterruptedIOException && !(failed instanceof SocketTimeoutException)))
                throw failed;
            return UNSTABLE;
        }
        if (total==0) return FORMAT;
        return total<MIN_SAMPLE?UNSTABLE:OK;
    }
}
