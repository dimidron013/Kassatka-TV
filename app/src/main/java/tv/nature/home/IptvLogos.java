package tv.nature.home;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;

/** Optional artwork for the public catalogues. Channel selection never waits for a logo. */
final class IptvLogos {
    private IptvLogos() {}

    private static final Set<String> HOSTS=new HashSet<>(Arrays.asList(
            "i.imgur.com","upload.wikimedia.org","thumb.wikimedia.org","i.ibb.co","i.postimg.cc",
            "containercinema.b-cdn.net","interra-cdn-europe1.b-cdn.net","antiabuse-container.b-cdn.net",
            "iptvx.one","pic.rtbcdn.ru","cdn2-static.ntv.ru","cdn.smotrim.ru","www.cableman.ru",
            "images.pluto.tv","jiotvimages.cdn.jio.com","static.wikia.nocookie.net","ushba.tv"));

    static boolean allowed(String url) {
        if(url==null || url.length()>1024 || !url.startsWith("https://")) return false;
        try {
            URI uri=URI.create(url);
            String host=uri.getHost();
            if(!HOSTS.contains(host) || !(host.equals(uri.getRawAuthority()) ||
                    (host+":443").equals(uri.getRawAuthority())) ||
                    uri.getRawQuery()!=null || uri.getRawFragment()!=null) return false;
            String path=uri.getPath().toLowerCase(Locale.ROOT);
            if(path.contains("//") || path.contains("/../") || path.indexOf('\\')>=0) return false;
            return path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg") ||
                    path.endsWith(".webp");
        } catch(IllegalArgumentException malformed) {return false;}
    }

    static boolean external(InetAddress address) {
        if(address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress() ||
                address.isSiteLocalAddress() || address.isMulticastAddress()) return false;
        byte[] raw=address.getAddress();
        int first=raw[0]&255,second=raw[1]&255;
        if(raw.length==16) return (first&0xe0)==0x20 && !(first==0x20 && second==0x01 &&
                raw[2]==0x0d && (raw[3]&255)==0xb8);
        int third=raw[2]&255;
        return first>0 && first<224 && !(first==100 && second>=64 && second<=127) &&
                !(first==192 && second==0 && (third==0 || third==2)) &&
                !(first==198 && (second==18 || second==19 || second==51 && third==100)) &&
                !(first==203 && second==0 && third==113);
    }

    private static Bitmap fetch(String url) throws IOException {
        URI uri=URI.create(url);
        for(InetAddress ip:InetAddress.getAllByName(uri.getHost())) if(!external(ip)) return null;
        // MediaResponse disables redirects. Bound the body even without Content-Length.
        try(MediaResponse response=MediaResponse.open("https://"+uri.getRawAuthority(),url,null,3500,3500,
                "Accept-Encoding","identity")) {
            return decode(response);
        }
    }

    static Bitmap decode(MediaResponse response) throws IOException {
        return ShelfArtwork.decode(response,256*1024,2048,2048,80,80,true);
    }

    private static final class Shared {
        static final Loader loader=new Loader(IdleWorkers.pool(2),IptvLogos::fetch);
    }
    static void bind(ImageView view,String logo) {Shared.loader.bind(view,logo);}
    static void unbind(ImageView view) {Shared.loader.bind(view,null);}

    interface Source {Bitmap load(String url) throws IOException;}

    // All state belongs to the UI thread. Only requests for currently bound rows can start.
    static final class Loader {
        private final Handler ui=new Handler(Looper.getMainLooper());
        private final Executor worker;
        private final Source source;
        private final Map<ImageView,String> waiting=new WeakHashMap<>();
        private final Set<String> running=new HashSet<>();
        private final LruCache<String,Long> failures=new LruCache<>(64);
        private final LruCache<String,Bitmap> images=new LruCache<String,Bitmap>(1024*1024) {
            @Override protected int sizeOf(String key,Bitmap image) {return image.getAllocationByteCount();}
        };

        Loader(Executor worker,Source source) {this.worker=worker;this.source=source;}

        void bind(ImageView view,String url) {
            waiting.remove(view);
            boolean valid=allowed(url);
            Bitmap image=valid?images.get(url):null;
            view.setScaleType(ImageView.ScaleType.FIT_CENTER);
            show(view,image);
            if(!valid || image!=null) return;
            Long failed=failures.get(url);
            if(failed!=null && SystemClock.elapsedRealtime()-failed<60000) return;
            waiting.put(view,url);
            startWaiting();
        }

        private static void show(ImageView view,Bitmap image) {
            if(image==null) view.setImageDrawable(null);
            else view.setImageBitmap(image);
            view.setVisibility(image==null?View.GONE:View.VISIBLE);
        }

        private void startWaiting() {
            for(String url:waiting.values()) {
                if(running.size()>=2) break;
                if(running.add(url)) worker.execute(()->load(url));
            }
        }

        private void load(String url) {
            Bitmap result;
            try {result=source.load(url);}
            catch(IOException | RuntimeException | OutOfMemoryError unavailable) {result=null;}
            Bitmap image=result;
            ui.post(()->complete(url,image));
        }

        private void complete(String url,Bitmap image) {
            running.remove(url);
            if(image==null) failures.put(url,SystemClock.elapsedRealtime());
            else images.put(url,image);
            Iterator<Map.Entry<ImageView,String>> it=waiting.entrySet().iterator();
            while(it.hasNext()) {
                Map.Entry<ImageView,String> entry=it.next();
                if(url.equals(entry.getValue())) {
                    ImageView view=entry.getKey();
                    it.remove();
                    if(view!=null) show(view,image);
                }
            }
            startWaiting();
        }
    }
}
