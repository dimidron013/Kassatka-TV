package tv.nature.home;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.SystemClock;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.Log;
import java.io.*;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

/** Short-lived observations. A historical quality score alone never means live TV works now. */
final class IptvAvailability {
    static final String ENDPOINT=UpdateFeed.BASE+"iptv/availability-v1.json";
    static final int UNKNOWN=0, UP=1, DOWN=-1;
    private static final long TTL=900;
    private static final Pattern ID=Pattern.compile("[0-9a-f]{64}");
    private static final Map<String,Long> local=new LinkedHashMap<>();
    private static Map<String,Long> remote=Collections.emptyMap();
    private static long epoch=-1, nextPoll, generation;
    private IptvAvailability(){}

    static int color(int status){
        return status==UP?0xff40dcb4:status==DOWN?0xffff796f:0xff9aaec3;
    }

    static int label(int status){
        return status==UP?R.string.iptv_ok_source:status==DOWN?R.string.iptv_unstable:R.string.iptv_unchecked;
    }

    // A positive deadline means success, a negative one failure. Expiry is monotonic.
    private static void sync(){
        long revision=IptvStore.sourceRevision();
        if(epoch!=revision){
            epoch=revision;
            local.clear();
            clearRemote();
        }
    }

    static synchronized void clearRemote(){
        remote=Collections.emptyMap();
        nextPoll=0;
        generation++;
    }

    static synchronized void observe(String id,boolean ok,long revision){
        if(revision!=IptvStore.revision())return;
        sync();
        local.remove(id);
        if(local.size()>=512)local.remove(local.keySet().iterator().next());
        local.put(id,(ok?1:-1)*(SystemClock.elapsedRealtime()+TTL*1000));
    }

    private static int status(String id,long now){
        long time=local.getOrDefault(id,0L);
        if(Math.abs(time)<=now)time=remote.getOrDefault(id,0L);
        return Math.abs(time)<=now?UNKNOWN:time>0?UP:DOWN;
    }

    static synchronized int state(String id){
        sync();
        return status(id,SystemClock.elapsedRealtime());
    }

    static Set<String> working(){return matching(UP);}
    static Set<String> unavailable(){return matching(DOWN);}

    private static synchronized Set<String> matching(int wanted){
        sync();
        long now=SystemClock.elapsedRealtime();
        Set<String> ids=new HashSet<>(remote.keySet());
        ids.addAll(local.keySet());
        ids.removeIf(id->status(id,now)!=wanted);
        return ids;
    }

    static synchronized boolean available(){
        sync();
        long now=SystemClock.elapsedRealtime();
        for(long deadline:remote.values())if(Math.abs(deadline)>now)return true;
        return false;
    }

    // Only make a group claim for independent channels on the same host. A
    // working sibling or a recovery immediately cancels that claim.
    static String warning(Context context,List<IptvStore.Channel> channels,String selected){
        Map<String,Integer> counts=new LinkedHashMap<>();
        Set<String> good=new HashSet<>();
        String current="";
        for(IptvStore.Channel c:channels){
            int state=state(c.id);
            if(state==UNKNOWN||!c.alternatives.isEmpty())continue;
            String host;
            try{host=URI.create(c.url).getHost();}catch(IllegalArgumentException ignored){continue;}
            if(host==null)continue;
            host=host.toLowerCase(Locale.ROOT);
            if(c.id.equals(selected))current=host;
            if(state==UP)good.add(host);
            else counts.put(host,counts.getOrDefault(host,0)+1);
        }
        for(Map.Entry<String,Integer> e:counts.entrySet()){
            if(e.getValue()>=3&&!good.contains(e.getKey())&&(selected==null||current.equals(e.getKey())))
                return context.getString(R.string.iptv_source_outage,e.getKey(),e.getValue());
        }
        return "";
    }

    private static void require(boolean valid)throws IOException{
        if(!valid)throw new IOException("invalid availability feed");
    }
    private static long number(JsonReader in)throws IOException{
        require(in.peek()==JsonToken.NUMBER);
        String s=in.nextString();
        require(s.length()>0&&s.length()<=11);
        for(int i=0;i<s.length();i++)require(s.charAt(i)>='0'&&s.charAt(i)<='9');
        return Long.parseLong(s);
    }

    // All times are Unix seconds. Never merge partial or malformed files.
    static Map<String,Long> parse(File file,long now)throws IOException{
        require(file.length()>0&&file.length()<=4*1024*1024);
        Map<String,Long> values=new HashMap<>();
        try(JsonReader in=new JsonReader(new InputStreamReader(new BufferedInputStream(
                new FileInputStream(file)),StandardCharsets.UTF_8.newDecoder()))){
            boolean version=false,rows=false;
            long generated=-1;
            in.beginObject();
            while(in.hasNext())switch(in.nextName()){
                case "schemaVersion":require(!version&&number(in)==1);version=true;break;
                case "generatedAt":require(generated<0);generated=number(in);break;
                case "sources":
                    require(!rows);rows=true;in.beginArray();
                    while(in.hasNext()){
                        require(values.size()<30000);
                        String id=null;
                        int sign=0;
                        long checked=-1;
                        in.beginObject();
                        while(in.hasNext())switch(in.nextName()){
                            case "id":
                                require(id==null&&in.peek()==JsonToken.STRING);
                                id=in.nextString();require(ID.matcher(id).matches());break;
                            case "state":
                                require(sign==0&&in.peek()==JsonToken.STRING);
                                String state=in.nextString();
                                require("up".equals(state)||"down".equals(state));
                                sign="up".equals(state)?1:-1;break;
                            case "checkedAt":require(checked<0);checked=number(in);break;
                            default:throw new IOException();
                        }
                        in.endObject();
                        require(id!=null&&sign!=0&&checked>0&&values.put(id,sign*checked)==null);
                    }
                    in.endArray();break;
                default:throw new IOException();
            }
            in.endObject();
            require(version&&rows&&generated>now-TTL&&generated<=now+120&&in.peek()==JsonToken.END_DOCUMENT);
            for(long t:values.values())require(Math.abs(t)<=generated);
            values.values().removeIf(t->Math.abs(t)<=now-TTL);
            return values;
        }catch(RuntimeException malformed){throw new IOException(malformed);}
    }

    // Mapping is local and off the UI thread. Never send the list or any station identifier.
    static Map<String,Long> match(Context context,Map<String,Long> data,long now)throws IOException{
        Map<String,Long> result=new HashMap<>();
        if(data.isEmpty())return result;
        long elapsed=SystemClock.elapsedRealtime();
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(IptvStore.file(context).getPath(),null,SQLiteDatabase.OPEN_READONLY)){
            require(IptvRatings.supports(IptvCatalog.get(db,"playlist")));
            // A server failure describes one URL. Keep stations with untested fallback routes visible.
            try(Cursor c=db.rawQuery("SELECT id,url,station FROM channels WHERE enabled=1 AND owner='primary'",null);
                android.database.sqlite.SQLiteStatement fallback=db.compileStatement(
                    "SELECT EXISTS(SELECT 1 FROM org_channels WHERE target=? AND kind=2) OR "+
                    "(?<>'' AND (EXISTS(SELECT 1 FROM mirrors WHERE station=? AND url<>?) OR "+
                    "EXISTS(SELECT 1 FROM channels WHERE station=? AND url<>? AND enabled=1 AND owner='primary')))")){
                while(c.moveToNext()){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                    String url=c.getString(1);
                    if(!IptvRatings.eligible(url))continue;
                    Long t=data.get(IptvRatings.id(url));
                    if(t==null)continue;
                    if(t<0){
                        String station=c.getString(2);
                        fallback.bindAllArgsAsStrings(new String[]{c.getString(0),station,station,url,station,url});
                        if(fallback.simpleQueryForLong()!=0)continue;
                    }
                    long remaining=TTL-Math.max(0,now-Math.abs(t));
                    if(remaining>0)result.put(c.getString(0),(t>0?1:-1)*(elapsed+remaining*1000));
                }
            }
        }
        return result;
    }

    static void refresh(Context context,IptvStore.Snapshot snapshot){
        refresh(context,snapshot,file->IptvRatings.download(
                (HttpsURLConnection)new URL(ENDPOINT).openConnection(),file,"availabilityHttp="));
    }

    static void refresh(Context context,IptvStore.Snapshot snapshot,IptvRatings.Download download){
        if(!snapshot.ratingsSupported||!IptvRatings.enabled(context)||!IptvFallback.enabled(context))return;
        long ticket;
        synchronized(IptvAvailability.class){
            sync();
            long now=SystemClock.elapsedRealtime();
            if(now<nextPoll)return;
            ticket=++generation;
            nextPoll=now+300000;
        }
        File file=null;
        try{
            file=File.createTempFile("air-health-",".tmp",context.getCacheDir());
            download.fetch(file);
            long now=System.currentTimeMillis()/1000;
            Map<String,Long> matched=match(context,parse(file,now),now);
            synchronized(IptvAvailability.class){
                sync();
                if(ticket==generation&&IptvRatings.enabled(context)&&IptvFallback.enabled(context)){
                    remote=matched;
                    Log.d("KassatkaIptv","availabilityMatched="+matched.size());
                }
            }
        }catch(IOException|RuntimeException unavailable){
            Log.d("KassatkaIptv","availability=unavailable");
        }finally{
            if(file!=null)try{Files.deleteIfExists(file.toPath());}catch(IOException ignored){}
        }
    }
}
