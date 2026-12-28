package tv.nature.home;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.media3.common.C;
import androidx.media3.datasource.DataSpec;
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Locale;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Give the primary a head start. Only fetch the first HLS document of one mirror. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class IptvWarmup {
    private static final int DELAY_MS=250, BUDGET_MS=3900, JOIN_MS=1400;
    private static final ScheduledThreadPoolExecutor worker=IdleWorkers.timer();

    private final String url;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final AtomicBoolean waiting=new AtomicBoolean(true);
    private volatile ScheduledFuture<?> pending;
    private volatile boolean loading;
    private long deadline;
    private Runnable fallback;
    private final Runnable miss=this::unavailable;

    static IptvWarmup forRoute(IptvFallback route) {
        String backup=route.firstBackup();
        return backup!=null && !backup.equals(route.url()) && eligible(backup) && eligible(route.url())
                ? new IptvWarmup(backup) : null;
    }

    private IptvWarmup(String url) {this.url=url;}

    private static boolean eligible(String url) {
        return url.equals(IptvParser.url(url,false)) &&
                String.valueOf(Uri.parse(url).getPath()).toLowerCase(Locale.ROOT).endsWith(".m3u8");
    }

    void start(Consumer<Manifest> switchToBackup) {
        deadline=SystemClock.elapsedRealtime()+DELAY_MS+BUDGET_MS;
        pending=worker.schedule(()->{
            if(!waiting.get() || SystemClock.elapsedRealtime()>=deadline) return;
            loading=true;
            try(MediaResponse r=IptvDataSource.get(IptvDataSource.origin(url),url,3400,3000,
                    "Accept-Encoding","identity")) {
                Manifest result=read(r,deadline);
                if(waiting.get()) main.post(()->complete(result,switchToBackup));
            } catch(IOException | RuntimeException ignored) {
                if(waiting.get()) main.post(miss);
            }
        },DELAY_MS,TimeUnit.MILLISECONDS);
    }

    // The primary timed out while the mirror is still responding. Let that request
    // finish, without blocking the UI or opening the exact same URL in parallel.
    boolean join(Runnable onMiss) {
        long remaining=deadline-SystemClock.elapsedRealtime();
        if(!loading || !waiting.get() || remaining<=0 || fallback!=null) return false;
        fallback=onMiss;
        main.postDelayed(miss,Math.min(JOIN_MS,remaining));
        return true;
    }

    void complete(Manifest result,Consumer<Manifest> switchToBackup) {
        if(result!=null && claim(result,deadline)) {
            main.removeCallbacks(miss);
            fallback=null;
            switchToBackup.accept(result);
        } else unavailable();
    }

    private void unavailable() {
        if(!waiting.getAndSet(false)) return;
        main.removeCallbacks(miss);
        if(pending!=null) pending.cancel(true);
        Runnable onMiss=fallback;
        fallback=null;
        if(onMiss!=null) onMiss.run();
    }

    // Called directly on the loader thread as soon as the primary supplies an HLS header,
    // or on the UI thread when leaving this channel. A queued UI callback can no longer win.
    void cancel() {
        if(waiting.getAndSet(false) && pending!=null) pending.cancel(true);
        main.removeCallbacks(miss);
    }

    boolean claim(Manifest manifest,long deadline) {
        return manifest.url.equals(url) && SystemClock.elapsedRealtime()<deadline &&
                waiting.compareAndSet(true,false);
    }

    Manifest read(MediaResponse r,long deadline) throws IOException {
        if(r.status!=200 || r.length>IptvHealth.MAX_MANIFEST) return null;
        byte[] bytes=IptvHealth.manifest(r.stream,()->{
            if(!waiting.get() || Thread.currentThread().isInterrupted() ||
                    SystemClock.elapsedRealtime()>=deadline) throw new InterruptedIOException();
        });
        if(bytes.length==0 || (r.length>=0 && r.length!=bytes.length)) return null;
        HlsPlaylist playlist=new HlsPlaylistParser().parse(Uri.parse(url),new ByteArrayInputStream(bytes));
        // Do not interrupt a slow primary for a known unusable playlist.
        String origin=IptvDataSource.origin(url);
        if(playlist instanceof HlsMultivariantPlaylist master) {
            if(master.variants.isEmpty()) return null;
            for(HlsMultivariantPlaylist.Variant variant:master.variants)
                if(!IptvDataSource.allowed(origin,variant.url.toString())) return null;
        } else if(playlist instanceof HlsMediaPlaylist media) {
            int last=media.segments.size()-1;
            while(last>=0 && media.segments.get(last).hasGapTag) last--;
            if(last<0 || media.segments.get(last).drmInitData!=null ||
                    !IptvHealth.allowedSegment(origin,url,media.segments.get(last))) return null;
        } else return null;
        return new Manifest(url,bytes);
    }

    /** Single-use handoff to Media3. Ranges, child URLs and live refreshes always use the network. */
    static final class Manifest {
        private final String url;
        private final long expires=SystemClock.elapsedRealtime()+1500;
        private byte[] data;
        private Manifest(String url,byte[] bytes) {this.url=url;data=bytes;}

        synchronized MediaResponse take(DataSpec request) {
            byte[] bytes=data;
            data=null;
            if(bytes==null || SystemClock.elapsedRealtime()>=expires || request.position!=0 ||
                    request.length!=C.LENGTH_UNSET || request.httpMethod!=DataSpec.HTTP_METHOD_GET ||
                    !url.equals(request.uri.toString())) return null;
            return MediaResponse.buffered(bytes);
        }
    }
}
