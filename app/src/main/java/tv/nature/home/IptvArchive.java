package tv.nature.home;

import android.database.sqlite.SQLiteDatabase;
import java.net.URI;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tv.nature.home.IptvStore.Channel;
import tv.nature.home.IptvStore.Program;

final class IptvArchive {
    private static final Pattern ATTR=Pattern.compile("(?i)(?:^|\\s)(catchup(?:-source|-days)?|tvg-rec)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s,]+))");
    private static final DateTimeFormatter XT=DateTimeFormatter.ofPattern("yyyy-MM-dd:HH-mm",Locale.ROOT)
            .withZone(ZoneOffset.UTC);
    static void create(SQLiteDatabase db){
        try(android.database.Cursor c=db.rawQuery("PRAGMA table_info(channels)",null)){
            while(c.moveToNext())if("catchup".equals(c.getString(1)))return;
        }
        db.execSQL("ALTER TABLE channels ADD COLUMN catchup TEXT NOT NULL DEFAULT ''");
    }
    static final class Rule {
        private String mode="",template="";
        private int days;
        Rule(Rule base,String line){
            if(base!=null){mode=base.mode;template=base.template;days=base.days;}
            Matcher matcher=ATTR.matcher(line);
            while(matcher.find()){
                String val=matcher.group(2)!=null?matcher.group(2):matcher.group(3)!=null?matcher.group(3):matcher.group(4);
                switch(matcher.group(1).toLowerCase(Locale.ROOT)){
                    case "catchup":mode=val.toLowerCase(Locale.ROOT);break;
                    case "catchup-source":template=val;break;
                    default:try{days=Math.min(7,Integer.parseInt(val));}catch(NumberFormatException e){days=0;}
                }
            }
        }
        String encode(){
            if(days<1 || template.length()>2048 || template.contains("\n"))return "";
            if(mode.equals("xc") && template.isEmpty())return days+"xc";
            if(!(mode.equals("default") || mode.equals("append")) ||
                    !template.contains("{utc}") || !template.contains("{duration}"))return "";
            return days+(mode.equals("append")?"+":"=")+template;
        }
    }
    static int days(Channel c){
        if(c==null || c.archive.length()<3)return 0;
        int n=c.archive.charAt(0)-'0';
        return n>0 && n<=7?n:0;
    }
    static boolean available(Channel c,Program p,long now){return url(c,p,now)!=null;}
    static String url(Channel c,Program p,long now){
        int days=days(c);
        if(days==0 || p==null || p.start<0 || p.start>=now || p.end<=p.start ||
                p.start<now-days*86400000L || p.end-p.start>86400000L)return null;
        long duration=(Math.min(now,p.end)-p.start)/1000;
        if(duration<1)return null;
        try{
            URI live=URI.create(c.url);
            if(!"https".equals(live.getScheme()) || live.getHost()==null)return null;
            String request;
            if(c.archive.substring(1).equals("xc")){
                String path=live.getRawPath();
                int at=path.indexOf("/live/");
                if(at<0 || !path.substring(at).matches("/live/[^/]+/[^/]+/[0-9]+\\.m3u8"))return null;
                int id=path.lastIndexOf('/');
                request="https://"+live.getRawAuthority()+path.substring(0,at)+"/timeshift/"+
                        path.substring(at+6,id)+"/"+((duration+59)/60)+"/"+XT.format(Instant.ofEpochMilli(p.start))+path.substring(id);
            }else{
                String rule=c.archive.substring(2);
                if(!rule.contains("{utc}") || !rule.contains("{duration}"))return null;
                String value=rule.replace("{utc}",Long.toString(p.start/1000))
                        .replace("{duration}",Long.toString(duration));
                if(value.contains("$") || value.contains("{") || value.contains("}"))return null;
                if(c.archive.charAt(1)=='+'){
                    if(!value.startsWith("?") && !value.startsWith("&"))return null;
                    request=c.url+(live.getRawQuery()==null?"?":"&")+value.substring(1);
                }else if(c.archive.charAt(1)=='=')request=live.resolve(value).toASCIIString();
                else return null;
            }
            String safe=IptvParser.url(request);
            if(safe==null || !safe.startsWith("https://"))return null;
            URI result=URI.create(safe);
            return live.getRawAuthority().equalsIgnoreCase(result.getRawAuthority()) && !safe.equals(c.url)?safe:null;
        }catch(IllegalArgumentException invalid){return null;}
    }
}
