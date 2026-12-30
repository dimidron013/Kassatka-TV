package tv.nature.home;

import android.net.Uri;
import androidx.media3.common.C;
import androidx.media3.datasource.BaseDataSource;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.exoplayer.hls.HlsDataSourceFactory;
import java.io.EOFException;
import java.io.IOException;
import java.net.URI;
import java.util.concurrent.atomic.AtomicBoolean;

/** Validate every HLS child request, including keys, before opening a connection. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class IptvDataSource extends BaseDataSource {
    private final String origin;
    private final AtomicBoolean fastConnect;
    private final IptvWarmup warmup;
    private final IptvWarmup.Manifest prepared;
    private final IptvStartup startup;
    private final int type;
    private final byte[] prefix;
    private int captured;
    private Uri uri;
    private MediaResponse response;
    private long remaining;

    // A media item can create multiple HLS data sources. Only its first connection
    // may use the short timeout, never segments or playlist refreshes after that.
    static HlsDataSourceFactory factory(String channel,boolean fast,IptvWarmup warmup,
                                        IptvWarmup.Manifest prepared,IptvStartup startup) {
        return factory(channel,fast,warmup,prepared,startup,false);
    }
    private boolean sameOrigin;
    static HlsDataSourceFactory factory(String channel,boolean fast,IptvWarmup warmup,
                                        IptvWarmup.Manifest prepared,IptvStartup startup,boolean sameOrigin){
        AtomicBoolean first=new AtomicBoolean(fast);
        return type->{
            IptvDataSource data=new IptvDataSource(channel,first,warmup,prepared,startup,type);
            data.sameOrigin=sameOrigin;
            return data;
        };
    }

    private IptvDataSource(String channel,AtomicBoolean first,IptvWarmup warmup,
                           IptvWarmup.Manifest prepared,IptvStartup startup,int type) {
        super(true);
        origin=origin(channel);
        fastConnect=first;
        this.warmup=warmup;
        this.prepared=prepared;
        this.startup=startup;
        this.type=type;
        prefix=type==C.DATA_TYPE_MANIFEST?new byte[16]:null;
    }

    static String origin(String url) {
        URI u=URI.create(url);
        return u.getScheme()+"://"+u.getRawAuthority();
    }

    static boolean allowed(String origin,String url) {
        return IptvParser.url(url,IptvParser.localHost(URI.create(origin).getHost()))!=null && (url.startsWith("https://")
                || (url.startsWith("http://") && origin.equals(origin(url))));
    }

    // ExoPlayer may log the entire cause chain. Never put the request URL or headers in it.
    static final class HttpFailure extends IOException {
        final int status;
        HttpFailure(int status) {super("HTTP "+status);this.status=status;}
    }

    static final class Blocked extends IOException {}

    static MediaResponse get(String channelOrigin,String url,int connectMs,int readMs,String... headers) throws IOException {
        if (!allowed(channelOrigin,url)) throw new Blocked();
        MediaResponse r=MediaResponse.open(origin(url),url,null,connectMs,readMs,headers);
        if ((r.status==200 || r.status==206) && r.stream!=null) return r;
        try {r.close();} catch (IOException ignored) {}
        throw new HttpFailure(r.status);
    }

    @Override public long open(DataSpec spec) throws IOException {
        transferInitializing(spec);
        String url=spec.uri.toString();
        if(spec.httpMethod!=DataSpec.HTTP_METHOD_GET || sameOrigin && !url.startsWith(origin+"/"))throw new Blocked();
        String range="bytes="+spec.position+"-"+(spec.length==C.LENGTH_UNSET?"":spec.position+spec.length-1);
        String[] headers=spec.position==0 && spec.length==C.LENGTH_UNSET
                ? new String[]{"Accept-Encoding","identity"}
                : new String[]{"Accept-Encoding","identity","Range",range};
        captured=0;
        if(prefix!=null && startup.refreshManifest()) {
            headers=java.util.Arrays.copyOf(headers,headers.length+2);
            headers[headers.length-2]="Cache-Control";
            headers[headers.length-1]="no-cache";
        }
        MediaResponse r=prefix==null || prepared==null?null:prepared.take(spec);
        if(r==null) {
            boolean quick=prefix!=null && startup.quickManifest();
            int connect=fastConnect.getAndSet(false)?2500:quick?3000:6500;
            r=get(origin,url,connect,quick?3000:10000,headers);
        }
        try {
            long skip=r.status==200?spec.position:0;
            remaining=spec.length!=C.LENGTH_UNSET ? spec.length :
                    r.length<0?C.LENGTH_UNSET:Math.max(0,r.length-skip);
            while(skip>0) {
                if(Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
                long n=r.stream.skip(skip);
                if(n<=0) {
                    if(r.stream.read()<0) throw new EOFException();
                    n=1;
                }
                skip-=n;
            }
        } catch(IOException|RuntimeException e) {
            r.close();
            throw e;
        }
        uri=spec.uri;
        response=r;
        transferStarted(spec);
        return remaining;
    }

    @Override public int read(byte[] b,int offset,int len) throws IOException {
        if(len==0) return 0;
        if(remaining==0) {
            observe(b,offset,-1);
            return C.RESULT_END_OF_INPUT;
        }
        int n=response.stream.read(b,offset,remaining<0 ? len : (int)Math.min(len,remaining));
        observe(b,offset,n);
        if(n<0) {
            if(remaining>0) throw new EOFException();
            return C.RESULT_END_OF_INPUT;
        }
        if(remaining>0) remaining-=n;
        bytesTransferred(n);
        return n;
    }

    private void observe(byte[] bytes,int offset,int n) {
        if(!startup.starting()) return;
        if(type==C.DATA_TYPE_MEDIA && n>0) startup.mediaBytes();
        if(prefix==null || captured<0) return;
        if(n>0) {
            int take=Math.min(n,prefix.length-captured);
            System.arraycopy(bytes,offset,prefix,captured,take);
            captured+=take;
            if(captured<prefix.length && remaining!=n) return;
        } else if(n==0) return;
        if(startup.header(prefix,captured) && warmup!=null) warmup.cancel();
        captured=-1;
    }

    @Override public Uri getUri(){return uri;}

    @Override public void close() throws IOException {
        if(response==null) return;
        try { response.close(); }
        finally {
            response=null;
            uri=null;
            transferEnded();
        }
    }
}
