package tv.nature.home;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static tv.nature.home.IptvCatalog.get;
import static tv.nature.home.IptvCatalog.put;

/** Header data is untrusted. Discovery never performs I/O outside the catalog. */
final class IptvGuideLinks {
    private static final Pattern ATTRIBUTE=Pattern.compile(
            "(?i)(?:^|\\s)(x-tvg-url|url-tvg|tvg-url)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s]+))");
    private static final Pattern SPLIT=Pattern.compile("(?i)\\s*,\\s*(?=https?://)|\\s+");
    private static final String FOUND="epg_candidates", LATER="epg_decision";
    final List<String> addresses;
    final boolean ask;
    private final String discovered;
    final String owner;
    private final long revision;
    private static String key(String id){return id+FOUND;}
    static void discover(SQLiteDatabase db,String id,String urls){
        if(urls.isEmpty()){forget(db,id);return;}
        put(db,key(id),IptvSecrets.protect(id,urls));
    }
    static void forget(SQLiteDatabase db,String id){
        db.delete("info","k=? OR k=?",new String[]{key(id),id+LATER});
    }
    static IptvGuideLinks subscription(Context app,IptvProviders.Entry entry)throws IOException{
        if(!entry.id.startsWith("p:") || !entry.enabled)throw new IOException();
        synchronized(IptvStore.class){
            try(SQLiteDatabase db=IptvStore.open(app)){
                return new IptvGuideLinks(db,entry);
            }
        }
    }
    private IptvGuideLinks(SQLiteDatabase db,IptvProviders.Entry entry){
        owner=entry.id;
        revision=entry.revision;
        String value=get(db,key(owner));
        discovered=value.isEmpty()?"":IptvSecrets.reveal(owner,value);
        addresses=new ArrayList<>();
        for(String url:discovered.split("\n"))if(IptvParser.url(url,false)!=null)addresses.add(url);
        ask=!entry.hasGuide && !addresses.isEmpty() && !IptvRatings.id(discovered).equals(get(db,owner+LATER));
    }

    private IptvGuideLinks(SQLiteDatabase db){
        owner="";
        revision=-1;
        discovered=get(db,FOUND);
        addresses=new ArrayList<>();
        for(String url:discovered.split("\n"))if(IptvParser.url(url,false)!=null)addresses.add(url);
        ask=!addresses.isEmpty() && !discovered.equals(get(db,LATER))
                && !addresses.contains(get(db,"guide")) && get(db,"guide").isEmpty()
                && !IptvGuide.exists(db);
    }
    static List<String> parse(String line){
        LinkedHashSet<String> found=new LinkedHashSet<>();
        if(line==null || line.length()>16384)return Collections.emptyList();
        Matcher matcher=ATTRIBUTE.matcher(line);
        while(matcher.find() && found.size()<16){
            String value=matcher.group(2)!=null?matcher.group(2):
                    matcher.group(3)!=null?matcher.group(3):matcher.group(4);
            for(String part:SPLIT.split(value)){
                String safe=IptvParser.url(part,false);
                if(safe!=null)found.add(safe);
                if(found.size()>=16)break;
            }
        }
        return new ArrayList<>(found);
    }
    static void discover(SQLiteDatabase db,String header){
        put(db,FOUND,String.join("\n",parse(header)));
    }
    static void decline(SQLiteDatabase db){put(db,LATER,get(db,FOUND));}
    static void reset(SQLiteDatabase db){put(db,FOUND,"");put(db,LATER,"");}
    static void accept(SQLiteDatabase db,String address){decline(db);}
    static IptvGuideLinks read(Context context)throws IOException{
        synchronized(IptvStore.class){
            try(SQLiteDatabase db=IptvStore.open(context)){return new IptvGuideLinks(db);}
        }
    }
    void later(Context context)throws IOException{
        synchronized(IptvStore.class){
            try(SQLiteDatabase db=IptvStore.open(context)){
                if(!owner.isEmpty()){
                    String current=get(db,key(owner));
                    if(!current.isEmpty() && discovered.equals(IptvSecrets.reveal(owner,current)))
                        put(db,owner+LATER,IptvRatings.id(discovered));
                }else if(discovered.equals(get(db,FOUND)))decline(db);
            }
        }
    }
    String label(int index){
        URI uri=URI.create(addresses.get(index));
        String label=(index+1)+" · "+uri.getHost();
        if("epgshare01.online".equalsIgnoreCase(uri.getHost())){
            Matcher region=Pattern.compile("/epgshare01/epg_ripper_(US|UK|DE|FR|ALL)1?\\.xml\\.gz")
                    .matcher(uri.getRawPath());
            if(region.matches())label+=" · "+region.group(1);
        }
        return label;
    }

    void probe(int index,IptvStore.Download source) throws IOException {
        if(index<0 || index>=addresses.size())throw new IptvGuide.Problem(IptvGuide.Code.STALE);
        String address=IptvSources.guideAddress(addresses.get(index));
        try(java.io.InputStream stream=source.open(address)){
            IptvParser.guideHeader(stream);
        }catch(IOException error){throw IptvGuide.Problem.transport(error);}
    }
    IptvStore.Snapshot connect(Context context,int index,IptvStore.Download source,
            java.util.function.BooleanSupplier cancelled,boolean allowPartial)throws IOException{
        long rev=IptvStore.revision();
        if(index<0 || index>=addresses.size())throw new IOException();
        if(!owner.isEmpty())return IptvProviders.setGuide(context,owner,addresses.get(index),source,cancelled,revision);
        if(!discovered.equals(read(context).discovered))
            throw new IOException();
        return IptvStore.importUrl(context,true,addresses.get(index),source,
                GuideProgress.guard(cancelled,()->rev!=IptvStore.revision()),allowPartial);
    }
}
