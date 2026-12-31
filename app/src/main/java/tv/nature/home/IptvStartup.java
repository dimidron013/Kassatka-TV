package tv.nature.home;

import android.os.SystemClock;
import android.util.Log;
import androidx.media3.common.C;
import androidx.media3.common.ParserException;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import java.io.IOException;
import java.net.SocketTimeoutException;
import javax.net.ssl.SSLException;

/** One recovery budget per source, shared by the HLS master, renditions and live window. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class IptvStartup extends DefaultLoadErrorHandlingPolicy {
    private static final String TAG="KassatkaIptv";
    private final boolean preferMirror;
    private final long selectedAt;
    private volatile long playlist=-1,media=-1;
    private volatile long lastProgress=SystemClock.elapsedRealtime();
    private volatile boolean retry,rendered;
    private volatile IOException expired;
    volatile boolean live;

    IptvStartup(boolean preferMirror,long selectedAt) {
        this.preferMirror=preferMirror;
        this.selectedAt=selectedAt;
    }

    // A reconnect starts with a fresh playlist and consumes the ordinary startup retry.
    void reconnecting() {retry=true;}
    boolean starting() {return !rendered;}
    boolean quickManifest() {return !rendered && !retry;}
    boolean refreshManifest() {return !rendered && retry;}

    // Report timings and response classes only. Never log the station, URL, body or credentials.
    boolean header(byte[] sample,int length) {
        String prefix=IptvHealth.prefix(sample,length);
        if(prefix.startsWith("#EXTM3U")) {
            if(playlist<0) {
                playlist=elapsed();
                lastProgress=SystemClock.elapsedRealtime();
            }
            return true;
        }
        String type=length==0?"empty":prefix.startsWith("<")?"markup":
                prefix.startsWith("{")?"json":length>=2 && sample[0]==31 && sample[1]==(byte)139?"gzip":"other";
        Log.d(TAG,"playlist="+type+" atMs="+elapsed());
        return false;
    }

    void mediaBytes() {
        if(media<0) media=elapsed();
        lastProgress=SystemClock.elapsedRealtime();
    }
    boolean receivedMedia() {return media>=0;}
    long idleMs() {return SystemClock.elapsedRealtime()-lastProgress;}
    private long elapsed() {return SystemClock.elapsedRealtime()-selectedAt;}

    void frame(boolean backup) {
        if(rendered) return;
        rendered=true;
        Log.d(TAG,"firstMs="+elapsed()+" playlistMs="+playlist+" mediaMs="+media+
                " backup="+backup+" recovery="+retry);
    }

    @Override public long getRetryDelayMsFor(LoadErrorInfo error) {
        if(rendered) return super.getRetryDelayMsFor(error);
        IOException cause=error.exception;
        int type=error.mediaLoadData.dataType;
        boolean manifest=type==C.DATA_TYPE_MANIFEST;
        if(cause instanceof IptvDataSource.Blocked || cause instanceof SSLException)
            return C.TIME_UNSET;
        if(cause instanceof IptvDataSource.HttpFailure http) {
            if(live && type==C.DATA_TYPE_MEDIA && (http.status==404 || http.status==410) && !retry)
                expired=cause;
            if(http.status>=300 && http.status<500) {
                Log.d(TAG,"http="+http.status+" type="+type+" atMs="+elapsed());
                return C.TIME_UNSET;
            }
        }
        if(cause instanceof SocketTimeoutException && preferMirror) return C.TIME_UNSET;
        if(manifest && (cause instanceof SocketTimeoutException ||
                cause instanceof ParserException parse && parse.contentIsMalformed)) {
            if(retry) return C.TIME_UNSET;
            retry=true;
            Log.d(TAG,"retry="+(cause instanceof ParserException?"manifest":"timeout")+" atMs="+elapsed());
            return 200;
        }
        return super.getRetryDelayMsFor(error);
    }

    // Only the failing live chunk may restart playback. A terminal response for a playlist,
    // a key, VOD or an unrelated load must not trigger another attempt.
    boolean refreshWindow(Throwable failure) {
        if(rendered || retry || expired==null) return false;
        for(int i=0;failure!=null && i<12;i++,failure=failure.getCause()) {
            if(failure!=expired) continue;
            retry=true;
            expired=null;
            Log.d(TAG,"retry=live atMs="+elapsed());
            return true;
        }
        return false;
    }
}
