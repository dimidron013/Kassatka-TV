package tv.nature.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.Log;
import java.io.*;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

/** One public file, independent of the viewer. Never send a channel, URL or digest to the server. */
final class IptvRatings {
    static final String ENDPOINT=UpdateFeed.BASE+"iptv/ratings-v1.json";
    static final String DROP_TV="https://gitverse.ru/api/repos/RUVIPIEN/IPTVMIR/raw/branch/main/IPTV_MEGA_PLAYLIST.m3u";
    private static final String CACHE="iptv-ratings-v1.json", NEXT="ratings_next", PREF="use_ratings";
    private static final String TAG="KassatkaIptv";
    private static final int LIMIT=4*1024*1024, MAX_ROWS=30000;
    private static final Pattern ID=Pattern.compile("[0-9a-f]{64}");
    private static final Executor worker=IdleWorkers.pool(1);
    private static volatile Feed active;
    private static WeakReference<IptvStore.Snapshot> loaded=new WeakReference<>(null);

    static boolean supports(String playlist) {
        return DROP_TV.equals(playlist);
    }

    static String id(String url) {
        try {
            byte[] bytes=MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));
            StringBuilder result=new StringBuilder(64);
            for(byte b:bytes) result.append(Character.forDigit((b&255)>>>4,16)).append(Character.forDigit(b&15,16));
            return result.toString();
        } catch(NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    static boolean enabled(Context context) {
        return context.getSharedPreferences("iptv",Context.MODE_PRIVATE).getBoolean(PREF,true);
    }

    static void setEnabled(Context context,boolean enabled) {
        context.getSharedPreferences("iptv",Context.MODE_PRIVATE).edit().putBoolean(PREF,enabled).apply();
        if(!enabled)IptvAvailability.clearRemote();
    }

    static final class Feed {
        final long generated;
        final Map<String,Integer> scores;
        Feed(long generated,Map<String,Integer> scores) {this.generated=generated;this.scores=scores;}
        boolean fresh(long now) {return generated>now-86400 && generated<=now+300;}
    }

    static boolean available() {
        Feed feed=active;
        return feed!=null && feed.fresh(System.currentTimeMillis()/1000) && !feed.scores.isEmpty();
    }

    static int score(String url) {
        Feed feed=active;
        return feed!=null && feed.fresh(System.currentTimeMillis()/1000)?feed.scores.getOrDefault(url,-1):-1;
    }

    static boolean eligible(String url) {
        if(url.indexOf('?')>=0 || !url.equals(IptvParser.url(url,false))) return false;
        int port=java.net.URI.create(url).getPort();
        return port==-1 || port==443;
    }

    private static void require(boolean valid) throws IOException {
        if(!valid) throw new IOException();
    }

    private static long number(JsonReader reader,long min,long max) throws IOException {
        require(reader.peek()==JsonToken.NUMBER);
        String s=reader.nextString();
        require(s.length()>0 && s.length()<=12);
        for(int i=0;i<s.length();i++) require(s.charAt(i)>='0' && s.charAt(i)<='9');
        long n=Long.parseLong(s);
        require(n>=min && n<=max);
        return n;
    }

    // Validate the entire document, retaining only comparable pairs for current favorites.
    static Feed parse(File file,List<IptvStore.Channel> channels,long now) throws IOException {
        require(file.length()>0 && file.length()<=LIMIT);
        Map<String,String> wanted=new HashMap<>();
        for(IptvStore.Channel c:channels) if(!c.alternatives.isEmpty() && eligible(c.url)) {
            wanted.put(id(c.url),c.url);
            for(String alt:c.alternatives) if(eligible(alt)) wanted.put(id(alt),alt);
        }
        Map<String,Integer> matches=new HashMap<>(),scores=new HashMap<>();
        Set<String> seen=new HashSet<>();
        try(JsonReader in=new JsonReader(new InputStreamReader(new BufferedInputStream(
                new FileInputStream(file)),StandardCharsets.UTF_8.newDecoder()))) {
            long generated=0;
            boolean version=false,rows=false;
            in.beginObject();
            while(in.hasNext()) switch(in.nextName()) {
                case "schemaVersion": require(!version); number(in,1,1); version=true; break;
                case "generatedAt": require(generated==0); generated=number(in,1,99999999999L); break;
                case "sources":
                    require(!rows);
                    rows=true;
                    in.beginArray();
                    while(in.hasNext()) {
                        require(seen.size()<MAX_ROWS);
                        in.beginObject();
                        String key=null;
                        int value=-1,samples=0;
                        while(in.hasNext()) switch(in.nextName()) {
                            case "id":
                                require(key==null && in.peek()==JsonToken.STRING);
                                key=in.nextString();
                                require(ID.matcher(key).matches() && seen.add(key));
                                break;
                            case "score": require(value==-1); value=(int)number(in,0,100); break;
                            case "samples": require(samples==0); samples=(int)number(in,1,10080); break;
                            default: throw new IOException();
                        }
                        in.endObject();
                        require(key!=null && value>=0 && samples>0);
                        String url=wanted.get(key);
                        if(samples>=3 && url!=null) matches.put(url,value);
                    }
                    in.endArray();
                    break;
                default: throw new IOException();
            }
            in.endObject();
            require(version && generated>0 && rows && in.peek()==JsonToken.END_DOCUMENT);
            for(IptvStore.Channel c:channels) if(matches.containsKey(c.url)) {
                for(String alt:c.alternatives) if(matches.containsKey(alt)) {
                    scores.put(c.url,matches.get(c.url));
                    scores.put(alt,matches.get(alt));
                }
            }
            Feed feed=new Feed(generated,scores);
            require(feed.fresh(now));
            return feed;
        } catch(RuntimeException invalid) {throw new IOException();}
    }

    interface Download {void fetch(File destination) throws IOException;}

    private static void download(File file) throws IOException {
        HttpsURLConnection http=(HttpsURLConnection)new URL(ENDPOINT).openConnection();
        download(http,file);
    }

    static void download(HttpsURLConnection http,File file) throws IOException {
        download(http,file,"ratingsHttp=");
    }

    static void download(HttpsURLConnection http,File file,String statusLabel) throws IOException {
        try {
            http.setInstanceFollowRedirects(false);
            http.setUseCaches(false);
            http.setConnectTimeout(5000);
            http.setReadTimeout(7000);
            http.setRequestProperty("Accept-Encoding","identity");
            int status=http.getResponseCode();
            if(status!=200) {
                Log.d(TAG,statusLabel+status);
                throw new IOException();
            }
            long expected=http.getContentLengthLong();
            require(expected<=LIMIT);
            long deadline=SystemClock.elapsedRealtime()+20000;
            try(InputStream in=http.getInputStream(); OutputStream out=new FileOutputStream(file)) {
                byte[] bytes=new byte[16384];
                int total=0;
                for(int n;(n=in.read(bytes))!=-1;) {
                    total+=n;
                    require(n>0 && total<=LIMIT && SystemClock.elapsedRealtime()<deadline);
                    out.write(bytes,0,n);
                }
                require(expected<0 || total==expected);
            }
        } finally {http.disconnect();}
    }

    static void refreshAsync(Context context,IptvStore.Snapshot snapshot) {
        refreshAsync(context,snapshot,null);
    }

    static void refreshAsync(Context context,IptvStore.Snapshot snapshot,Runnable onComplete) {
        if(snapshot==null || !snapshot.ratingsSupported || snapshot.favorites.isEmpty()) return;
        Context app=context.getApplicationContext();
        worker.execute(()->{
            try {
                refresh(app,snapshot,IptvRatings::download,System.currentTimeMillis()/1000);
                IptvAvailability.refresh(app,snapshot);
            }
            finally {if(onComplete!=null) new Handler(Looper.getMainLooper()).post(onComplete);}
        });
    }

    // Serial worker, independent of the player and the catalog database lock.
    static void refresh(Context app,IptvStore.Snapshot snapshot,Download source,long now) {
        if(!snapshot.ratingsSupported || !enabled(app) || !IptvFallback.enabled(app)) return;
        boolean hasPair=false;
        for(IptvStore.Channel channel:snapshot.favorites) if(!channel.alternatives.isEmpty() && eligible(channel.url)) {
            for(String alt:channel.alternatives) if(eligible(alt)) {hasPair=true;break;}
            if(hasPair) break;
        }
        if(!hasPair) {active=null;loaded.clear();return;}
        File cache=new File(app.getNoBackupFilesDir(),CACHE);
        if(loaded.get()!=snapshot) {
            try {active=parse(cache,snapshot.favorites,now);}
            catch(IOException | RuntimeException missing) {active=null;}
            loaded=new WeakReference<>(snapshot);
        }
        SharedPreferences prefs=app.getSharedPreferences("iptv",Context.MODE_PRIVATE);
        long next=prefs.getLong(NEXT,0);
        if(next>now && next<=now+3600) return;
        prefs.edit().putLong(NEXT,now+900).apply();
        File tmp=new File(cache.getPath()+".part");
        try {
            source.fetch(tmp);
            Feed feed=parse(tmp,snapshot.favorites,now);
            Feed previous=active;
            require(previous==null || !previous.fresh(now) || feed.generated>=previous.generated);
            Files.move(tmp.toPath(),cache.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            active=feed;
            prefs.edit().putLong(NEXT,now+3600).apply();
            Log.d(TAG,"ratingsMatched="+feed.scores.size());
        } catch(IOException | RuntimeException unavailable) {
            Log.d(TAG,"ratings=unavailable");
        } finally {if(tmp.exists() && !tmp.delete()) Log.d(TAG,"ratings=cleanup");}
    }
}
