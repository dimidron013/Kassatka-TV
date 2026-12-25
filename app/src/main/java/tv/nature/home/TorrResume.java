package tv.nature.home;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import android.util.JsonReader;
import android.util.JsonToken;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Resolves only an explicit click on a Lampa history item. Never persists the server catalogue. */
final class TorrResume {
    static final String KEY="resume_lampa.direct_vimu";
    static final String PLAYER="net.gtvbox.vimuhd";
    private static final int MIB=1024*1024;
    private static final String HASH="[a-fA-F0-9]{40}";

    static boolean configured(Context context) {
        if (!MediaServer.TORR.available(context) || MediaServer.TORR.origin(context).isEmpty()) return false;
        try { return context.getPackageManager().getApplicationInfo(PLAYER,0).enabled; }
        catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException missing) { return false; }
    }

    static boolean history(WatchNext.Item item) {
        return LampaChannels.PACKAGE.equals(item.pkg) && item.id.startsWith(LampaChannels.Group.HISTORY.key+"/");
    }

    static Intent resolve(Context context,WatchNext.Item item) {
        try {
            if (!configured(context) || !history(item) || !WatchNext.granted(context)) return null;
            String origin=MediaServer.TORR.origin(context);
            String id=String.valueOf(item.open.getExtras().get("id"));
            String source=item.open.getStringExtra("source");
            if (!id.matches("[1-9][0-9]{0,9}") || !"tmdb".equalsIgnoreCase(source)) return null;
            Intent result=find(new Server(origin),origin,id,item.name);
            return WatchNext.resolves(context,result) ? result : null;
        } catch (Exception unavailable) {
            return null;
        }
    }

    static final class Match {
        final String hash;
        final long stamp;
        Match(String hash,long stamp){this.hash=hash;this.stamp=stamp;}
    }

    static List<Match> matches(Reader input,String id,String name) throws Exception {
        List<Match> list=new ArrayList<>();
        JsonReader rows=new JsonReader(input);
        rows.beginArray();
        while (rows.hasNext()) {
            if (Thread.currentThread().isInterrupted()) throw new IOException();
            String hash=null,data=null;
            long time=0;
            rows.beginObject();
            while (rows.hasNext()) {
                String field=rows.nextName();
                if (rows.peek()==JsonToken.NULL) rows.skipValue();
                else if (field.equals("hash")) hash=rows.nextString();
                else if (field.equals("timestamp")) time=rows.nextLong();
                else if (field.equals("data") && rows.peek()==JsonToken.STRING) data=rows.nextString();
                else rows.skipValue();
            }
            rows.endObject();
            if (time<=0 || hash==null || data==null || data.length()>262144 || !data.contains(id)
                    || !data.contains("lampa") || !hash.matches(HASH)) continue;
            try {
                JSONObject info=new JSONObject(data);
                JSONObject movie=info.optJSONObject("movie");
                if (!info.optBoolean("lampa") || movie==null || !id.equals(movie.optString("id"))
                        || !"tmdb".equalsIgnoreCase(movie.optString("source"))
                        || !name.trim().equalsIgnoreCase(movie.optString("title").trim())
                        || movie.has("number_of_seasons") || movie.has("first_air_date")
                        || "tv".equals(movie.optString("media_type"))) continue;
                list.add(new Match(hash,time));
            } catch (JSONException ignored) { }
        }
        rows.endArray();
        if (rows.peek()!=JsonToken.END_DOCUMENT) throw new IOException();
        list.sort(Comparator.comparingLong((Match m)->m.stamp).reversed());
        return list;
    }

    interface Transport {
        Reader request(String path,String json,int limit) throws IOException;
    }

    private static String small(Reader input) throws IOException {
        StringBuilder text=new StringBuilder();
        char[] buf=new char[4096];
        for (int n;(n=input.read(buf))!=-1;) text.append(buf,0,n);
        return text.toString();
    }

    static Intent find(Transport server,String origin,String id,String name) throws Exception {
        List<Match> candidates;
        try (Reader r=server.request("/torrents","{\"action\":\"list\"}",16*MIB)) {
            candidates=matches(r,id,name);
        }
        // TorrServer timestamps indicate addition order. Never infer an episode or a file from size.
        for(int i=0;i<Math.min(candidates.size(),3);i++) {
            Match current=candidates.get(i);
            if (i+1<candidates.size() && candidates.get(i+1).stamp==current.stamp) return null;
            String hash=current.hash;
            int index;
            try (Reader r=server.request("/viewed","{\"action\":\"list\",\"hash\":\""+hash+"\"}",65536)) {
                JSONArray viewed=new JSONArray(small(r));
                if (viewed.length()==0) continue;
                if (viewed.length()!=1 || !hash.equalsIgnoreCase(viewed.getJSONObject(0).optString("hash"))) return null;
                index=viewed.getJSONObject(0).getInt("file_index");
                if (index<=0) return null;
            }
            try (Reader r=server.request("/stream/?link="+hash+"&stat",null,2*MIB)) {
                JSONObject status=new JSONObject(small(r));
                if (!hash.equalsIgnoreCase(status.optString("hash"))) return null;
                JSONArray files=status.getJSONArray("file_stats");
                for (int n=0;n<files.length();n++) {
                    JSONObject file=files.getJSONObject(n);
                    if (file.getInt("id")!=index || file.getLong("length")<=0) continue;
                    String path=file.getString("path").replace('\\','/');
                    String base=path.substring(path.lastIndexOf('/')+1);
                    if (base.length()>512 || !base.toLowerCase(Locale.ROOT).matches(".+\\.(mkv|mp4|avi|m4v|ts|m2ts|webm|mov)")) return null;
                    Uri url=Uri.parse(origin+"/stream/"+Uri.encode(base)+"?link="+hash+"&index="+index+"&play");
                    return new Intent(Intent.ACTION_VIEW).setPackage(PLAYER).setDataAndType(url,"video/*");
                }
            }
            return null;
        }
        return null;
    }

    private static final class Server implements Transport {
        final String origin;
        final long deadline=SystemClock.elapsedRealtime()+12000;
        Server(String origin){this.origin=origin;}

        private int remaining() throws IOException {
            long left=deadline-SystemClock.elapsedRealtime();
            if (left<=0 || Thread.currentThread().isInterrupted()) throw new IOException();
            return (int)left;
        }

        public Reader request(String path,String json,int limit) throws IOException {
            MediaResponse conn=MediaResponse.open(origin,origin+path,
                    json==null?null:json.getBytes(StandardCharsets.UTF_8),
                    Math.min(remaining(),2200),Math.min(remaining(),6000));
            try {
                if (conn.status!=200 || conn.stream==null || conn.length>limit) throw new IOException();
                InputStream stream=new FilterInputStream(new BufferedInputStream(conn.stream,32768)) {
                    int read;
                    @Override public int read(byte[] b,int off,int len) throws IOException {
                        remaining();
                        int n=super.read(b,off,len);
                        if (n>0 && (read+=n)>limit) throw new IOException();
                        return n;
                    }
                    @Override public int read() throws IOException {
                        remaining();
                        int b=super.read();
                        if (b!=-1 && ++read>limit) throw new IOException();
                        return b;
                    }
                    @Override public void close() throws IOException {
                        conn.close();
                    }
                };
                return new InputStreamReader(stream,StandardCharsets.UTF_8);
            } catch(IOException | RuntimeException e) {
                conn.close();
                throw e;
            }
        }
    }
}
