package tv.nature.home;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import tv.nature.home.IptvStore.Download;

/** Only the HTTPS player API and live HLS subset. Provider-supplied server
 * redirects, direct_source fields and external player URLs are not followed. */
final class IptvXtream {
    enum Status { AUTH, EXPIRED, NETWORK, FORMAT, CANCELLED }
    static final class Problem extends IOException {
        final Status status;
        Problem(Status status){super(status.name());this.status=status;}
    }
    private final String base,query,user,pass;

    static String account(String host,String username,String password)throws Problem{
        String normalized=IptvParser.url(host);
        if(normalized==null || !normalized.startsWith("https://") || normalized.contains("?") ||
                username.trim().isEmpty() || password.isEmpty() || username.length()>128 || password.length()>256 ||
                invalid(username) || invalid(password))throw new Problem(Status.FORMAT);
        while(normalized.endsWith("/"))normalized=normalized.substring(0,normalized.length()-1);
        return "xtream:"+Base64.getEncoder().encodeToString((normalized+"\n"+username+"\n"+password)
                .getBytes(StandardCharsets.UTF_8));
    }
    private static boolean invalid(String field){
        return field.equals(".") || field.equals("..") || field.indexOf('/')>=0 ||
                field.indexOf('\\')>=0 || field.chars().anyMatch(Character::isISOControl);
    }
    private static String encode(String field)throws IOException{
        return URLEncoder.encode(field,"UTF-8").replace("+","%20");
    }
    private IptvXtream(String address)throws IOException{
        try{
            String[] parts=new String(Base64.getDecoder().decode(address.substring(7)),StandardCharsets.UTF_8).split("\n",-1);
            if(parts.length!=3 || !address.equals(account(parts[0],parts[1],parts[2])))throw new Problem(Status.FORMAT);
            base=parts[0];user=encode(parts[1]);pass=encode(parts[2]);
            query="?username="+user+"&password="+pass;
        }catch(RuntimeException invalid){throw new Problem(Status.FORMAT);}
    }
    static boolean sameUser(String oldAccount,String newAccount){
        if(!oldAccount.startsWith("xtream:") || !newAccount.startsWith("xtream:"))return false;
        try{
            IptvXtream old=new IptvXtream(oldAccount);
            IptvXtream next=new IptvXtream(newAccount);
            return old.base.equals(next.base) && old.user.equals(next.user);
        }catch(IOException invalid){return false;}
    }
    static String xml(String address)throws IOException{
        IptvXtream account=new IptvXtream(address);
        return account.base+"/xmltv.php"+account.query;
    }
    private static void check(BooleanSupplier cancelled)throws Problem{
        if(cancelled.getAsBoolean() || Thread.currentThread().isInterrupted())throw new Problem(Status.CANCELLED);
    }
    private static Map<String,String> object(JsonReader json)throws IOException{
        Map<String,String> result=new HashMap<>();
        json.beginObject();
        int n=0;
        while(json.hasNext()){
            if(++n>128)throw new Problem(Status.FORMAT);
            String key=json.nextName();
            if(json.peek()==JsonToken.STRING || json.peek()==JsonToken.NUMBER){
                String v=json.nextString();
                if(v.length()>4096)throw new Problem(Status.FORMAT);
                result.put(key,v);
            }else if(json.peek()==JsonToken.BOOLEAN)result.put(key,json.nextBoolean()?"1":"0");
            else json.skipValue();
        }
        json.endObject();
        return result;
    }
    private static String label(String s){
        return s==null?"":s.replaceAll("[\\p{Cntrl}\"]"," ").trim();
    }
    private static final class Limited extends FilterInputStream {
        int left=12*1024*1024;
        Limited(InputStream in){super(in);}
        @Override public int read(byte[] b,int offset,int len)throws IOException{
            if(left==0)throw new Problem(Status.FORMAT);
            int n=super.read(b,offset,Math.min(left,len));
            if(n>0)left-=n;
            return n;
        }
        @Override public int read()throws IOException{
            if(left--<=0)throw new Problem(Status.FORMAT);
            return super.read();
        }
    }
    private static void authenticate(JsonReader json)throws IOException{
        json.beginObject();
        Map<String,String> info=null;
        while(json.hasNext()){
            if(json.nextName().equals("user_info"))info=object(json);
            else json.skipValue();
        }
        json.endObject();
        if(info==null)throw new Problem(Status.FORMAT);
        String status=info.getOrDefault("status","");
        String expires=info.getOrDefault("exp_date","");
        if("Expired".equalsIgnoreCase(status) || !expires.isEmpty() && !"0".equals(expires) &&
                Long.parseLong(expires)<=System.currentTimeMillis()/1000)throw new Problem(Status.EXPIRED);
        if(!"1".equals(info.get("auth")) || !status.isEmpty() && !"active".equalsIgnoreCase(status))
            throw new Problem(Status.AUTH);
    }
    static InputStream playlist(String address,Download download,BooleanSupplier cancelled)throws IOException{
        IptvXtream xc=new IptvXtream(address);
        Map<String,String> groups=new HashMap<>();
        StringBuilder m3u=new StringBuilder("#EXTM3U\n");
        int count=0;
        for(String action:new String[]{"","&action=get_live_categories","&action=get_live_streams"}){
            check(cancelled);
            String api=xc.base+"/player_api.php"+xc.query+action;
            try(InputStream input=download.open(api);
                JsonReader json=new JsonReader(new InputStreamReader(new Limited(input),StandardCharsets.UTF_8))){
                if(action.isEmpty())authenticate(json);
                else {
                    json.beginArray();
                    while(json.hasNext()){
                        check(cancelled);
                        Map<String,String> fields=object(json);
                        String group=fields.getOrDefault("category_id","");
                        if(action.endsWith("categories")){
                            if(groups.size()>=3000)throw new Problem(Status.FORMAT);
                            groups.put(group,label(fields.get("category_name")));
                            continue;
                        }
                        String id=fields.getOrDefault("stream_id","");
                        String name=label(fields.get("name"));
                        if(!id.matches("[0-9]{1,14}") || name.isEmpty())throw new Problem(Status.FORMAT);
                        if(++count>IptvParser.MAX_CHANNELS)throw new Problem(Status.FORMAT);
                        String guide=label(fields.get("epg_channel_id"));
                        m3u.append("#EXTINF:-1 tvg-id=\"").append(guide.isEmpty()?id:guide)
                                .append("\" group-title=\"").append(groups.getOrDefault(group,"")).append('"');
                        String logo=fields.get("stream_icon");
                        if(logo!=null && IptvLogos.allowed(logo))m3u.append(" tvg-logo=\"").append(logo).append('"');
                        String days=fields.getOrDefault("tv_archive_duration","");
                        if("1".equals(fields.get("tv_archive")) && days.matches("[1-9][0-9]?"))
                            m3u.append(" catchup=\"xc\" catchup-days=\"").append(days).append('"');
                        m3u.append(',').append(name).append('\n').append(xc.base).append("/live/")
                                .append(xc.user).append('/').append(xc.pass).append('/').append(id).append(".m3u8\n");
                        if(m3u.length()>8*1024*1024)throw new Problem(Status.FORMAT);
                    }
                    json.endArray();
                }
                if(json.peek()!=JsonToken.END_DOCUMENT)throw new Problem(Status.FORMAT);
            }catch(Problem issue){throw issue;}
            catch(android.util.MalformedJsonException | java.io.EOFException | RuntimeException invalid){
                throw new Problem(Status.FORMAT);
            }catch(IOException unavailable){throw new Problem(Status.NETWORK);}
        }
        if(count==0)throw new Problem(Status.FORMAT);
        return new ByteArrayInputStream(m3u.toString().getBytes(StandardCharsets.UTF_8));
    }
}
