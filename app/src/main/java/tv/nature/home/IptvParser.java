package tv.nature.home;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.FilterInputStream;
import java.io.FilterReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;

import tv.nature.home.IptvStore.Channel;

/** UTF-8 playlists and XMLTV. Reading metadata never opens a URL supplied inside a feed. */
final class IptvParser {
    static final int MAX_CHANNELS=30000, MAX_PROGRAMS=300000, MAX_NAMES=60000;
    private static final int MAX_URL=4096, MB=1024*1024;
    private static final Pattern ATTRIBUTE=Pattern.compile(
            "(?:^|\\s)(tvg-id|tvg-name|tvg-logo|group-title|tvg-country|country)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s,]+))",
            Pattern.CASE_INSENSITIVE);
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("uuuuMMddHHmmss",Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);

    static String url(String value) {
        return url(value,true);
    }

    static boolean localHost(String host) {
        if(host==null || host.isEmpty()) return false;
        if(host.charAt(0)=='[') {
            String s=host.toLowerCase(Locale.ROOT);
            return s.equals("[::1]") || s.equals("[::]") || s.startsWith("[::ffff:")
                    || s.startsWith("[fc") || s.startsWith("[fd") || s.startsWith("[fe80:");
        }
        if(host.endsWith(".")) host=host.substring(0,host.length()-1);
        if(!host.isEmpty() && Character.isDigit(host.charAt(0))
                && (MediaServer.privateIp(host) || host.startsWith("169.254.") || host.startsWith("0.")))
            return true;
        String s=host.toLowerCase(Locale.ROOT);
        return s.equals("localhost") || s.endsWith(".localhost") || s.endsWith(".local");
    }

    static String url(String value,boolean allowLan) {
        if(value==null || value.length()>MAX_URL) return null;
        try {
            URI u=URI.create(value.trim());
            String host=u.getHost();
            int port=u.getPort();
            if(host==null || u.getRawUserInfo()!=null || u.getRawFragment()!=null || port==0 || port>65535 ||
                    !u.getRawAuthority().equals(host+(port<0?"":":"+port))) return null;
            boolean tls="https".equalsIgnoreCase(u.getScheme());
            if(!allowLan && (!tls || localHost(host))) return null;
            if(!tls && !("http".equalsIgnoreCase(u.getScheme()) && MediaServer.privateIp(host))) return null;
            String path=u.getRawPath();
            if(path.startsWith("//")) return null;
            String result=URI.create((tls?"https://":"http://")+u.getRawAuthority()+(path.isEmpty()?"/":path)
                    +(u.getRawQuery()==null?"":"?"+u.getRawQuery())).toASCIIString();
            return result.length()<=MAX_URL?result:null;
        } catch(IllegalArgumentException invalid) { return null; }
    }

    // Older exported lists can point to an HTTP endpoint even when the provider serves
    // HLS securely. Try only HTTPS on the original DNS host. Never fall back to cleartext.
    private static String secureFileStream(String value) {
        if(!value.regionMatches(true,0,"http://",0,7)) return null;
        try {
            URI u=URI.create(value);
            String host=u.getHost();
            if(host==null || !host.contains(".") || localHost(host) || u.getRawUserInfo()!=null ||
                    u.getRawFragment()!=null || !u.getRawPath().toLowerCase(Locale.ROOT).endsWith(".m3u8") ||
                    !(host.equals(u.getRawAuthority()) || (host+":80").equals(u.getRawAuthority()))) return null;
            return url("https://"+host+u.getRawPath()+(u.getRawQuery()==null?"":"?"+u.getRawQuery()),false);
        } catch(IllegalArgumentException invalid) {return null;}
    }

    static final class Limited extends FilterInputStream {
        private int remaining;
        private final long start=System.nanoTime();
        Limited(InputStream stream,int limit){super(stream);remaining=limit;}
        private int count(int n) throws IOException {
            if(n>0 && (remaining-=n)<0) throw new IptvGuide.Problem(IptvGuide.Code.SIZE);
            if(System.nanoTime()-start>TimeUnit.SECONDS.toNanos(45)
                    || Thread.currentThread().isInterrupted()) throw new IOException();
            return n;
        }
        @Override public int read() throws IOException {
            int b=in.read();
            count(b<0?0:1);
            return b;
        }
        @Override public int read(byte[] b,int off,int len) throws IOException {
            return count(in.read(b,off,Math.min(len,remaining+1)));
        }
    }

    // Bound a single line before BufferedReader.readLine can allocate the whole feed.
    private static final class PlaylistReader extends FilterReader {
        int length;
        PlaylistReader(Reader in){ super(in); }
        @Override public int read(char[] chars,int off,int len) throws IOException {
            int n=super.read(chars,off,len);
            for(int i=off;i<off+n;i++) {
                if(chars[i]=='\n' || chars[i]=='\r') length=0;
                else if(++length>16384) throw new IOException();
            }
            return n;
        }
    }

    private static BufferedReader reader(InputStream stream,boolean playlist) throws IOException {
        return reader(stream,playlist,(playlist?24:64)*MB);
    }

    private static BufferedReader reader(InputStream stream,boolean playlist,int limit) throws IOException {
        BufferedInputStream data=new BufferedInputStream(stream);
        data.mark(2);
        boolean gzip=data.read()==0x1f && data.read()==0x8b;
        data.reset();
        InputStream input=gzip?new GZIPInputStream(new Limited(data,12*MB)):data;
        Reader decoded=new InputStreamReader(new Limited(input,limit),
                StandardCharsets.UTF_8.newDecoder());
        BufferedReader r=new BufferedReader(playlist?new PlaylistReader(decoded):decoded);
        r.mark(1);
        if(r.read()!=0xfeff) r.reset();
        return r;
    }

    private static String label(String s) {
        if(s==null) return "";
        s=s.trim();
        if(s.length()>256) s=s.substring(0,256);
        return s.replace('\n',' ').replace('\r',' ').replace('\t',' ');
    }

    private static String key(String s) { return s.toLowerCase(Locale.ROOT); }

    interface ChannelSink {
        void add(Channel channel) throws IOException;
        default void header(String line) throws IOException {}
        default void rename(String from,String to) throws IOException {}
        default void duplicate(String name,String country,String address) throws IOException {}
        default void duplicate(Channel c) throws IOException {duplicate(c.name,c.country,c.url);}
    }

    static List<Channel> playlist(InputStream input,String source) throws IOException {
        List<Channel> channels=new ArrayList<>();
        playlist(input,source,new ChannelSink() {
            final Map<String,Integer> positions=new HashMap<>();
            @Override public void add(Channel c) {
                positions.put(c.id,channels.size());
                channels.add(c);
            }
            @Override public void rename(String from,String to) {
                int index=positions.remove(from);
                Channel c=channels.get(index);
                channels.set(index,new Channel(to,c.name,c.url,c.group,c.tvgId,c.alias,c.country,c.logo));
            }
        });
        return channels;
    }

    // The sink writes into a transaction. A late parse error must roll back earlier rows.
    static void playlist(InputStream input,String source,ChannelSink sink) throws IOException {
        playlist(input,source,sink,false);
    }

    static void playlist(InputStream input,String source,ChannelSink sink,boolean account) throws IOException {
        try(BufferedReader in=reader(input,true)) {
            URI base=source==null||source.isEmpty()?null:URI.create(source);
            boolean allowLan=base==null || localHost(base.getHost());
            Map<String,String> firstNames=new HashMap<>();
            Set<String> variants=new HashSet<>();
            int count=0;
            String id="",name="",alias="",group="",country="",logo="";
            boolean publicLogos=account || IptvRatings.supports(source) || IptvSources.ORG.equals(source);
            boolean pending=false;
            IptvArchive.Rule defaults=null,archive=null;
            boolean firstLine=true;
            for(String raw;(raw=in.readLine())!=null;) {
                if(Thread.currentThread().isInterrupted()) throw new IOException();
                String line=raw.trim();
                if(line.isEmpty()) continue;
                if(firstLine) {
                    if(line.regionMatches(true,0,"#EXTM3U",0,7) &&
                            (line.length()==7 || Character.isWhitespace(line.charAt(7)))) {
                        sink.header(line);
                        defaults=new IptvArchive.Rule(null,line);
                    }
                    firstLine=false;
                }
                if(line.startsWith("#EXT-X-")) throw new IOException(); // HLS segments are not channels.
                if(line.startsWith("#EXTINF:")) {
                    int comma=separator(line);
                    archive=new IptvArchive.Rule(defaults,comma<0?line:line.substring(0,comma));
                    id=alias=group=country=logo="";
                    name=comma<0?"":label(line.substring(comma+1));
                    Matcher m=ATTRIBUTE.matcher(comma<0?line:line.substring(0,comma));
                    while(m.find()) {
                        String attribute=m.group(2)!=null?m.group(2):m.group(3)!=null?m.group(3):m.group(4);
                        String value=label(attribute);
                        switch(key(m.group(1))) {
                            case "tvg-id": id=value; break;
                            case "tvg-logo":
                                if(publicLogos && attribute.length()<=1024 && IptvLogos.allowed(attribute)) logo=attribute;
                                break;
                            case "tvg-name": alias=value; break;
                            case "group-title": group=value; break;
                            case "tvg-country": country=value; break;
                            case "country": if(country.isEmpty()) country=value; break;
                        }
                    }
                    pending=true;
                    continue;
                }
                if(pending && line.startsWith("#EXTGRP:")) group=label(line.substring(8));
                if(!pending || line.startsWith("#")) continue;
                pending=false;
                if(name.isEmpty()) name=alias;
                if(name.isEmpty() || line.length()>MAX_URL) continue;
                String address;
                try { address=url(base==null?line:base.resolve(line).toString(),allowLan); }
                catch(IllegalArgumentException malformed) { continue; }
                if(address==null && base==null) address=secureFileStream(line);
                if(address==null) continue;
                // Provider IDs survive a reordered list and rotated per-session stream tokens.
                String stable=id.isEmpty()?"name:"+key(alias.isEmpty()?name:alias):"id:"+id;
                String normalized=key(name);
                String first=firstNames.putIfAbsent(stable,normalized);
                boolean duplicate=first!=null && first.equals(normalized);
                if(first!=null && !duplicate) {
                    if(!first.isEmpty()) {
                        // Only a second distinct name requires variant IDs, including for row one.
                        String previous=variant(stable,first);
                        sink.rename(stable,previous);
                        variants.add(previous);
                        firstNames.put(stable,"");
                    }
                    stable=variant(stable,normalized);
                    duplicate=!variants.add(stable);
                }
                String region=countryCode(country,group,id);
                if(duplicate) {
                    // This stream is not a second catalog tile. Keep its own region and URL.
                    sink.duplicate(new Channel(stable,name,address,group,id,alias,region,logo));
                    continue;
                }
                if(++count>MAX_CHANNELS) throw new IOException();
                sink.add(new Channel(stable,name,address,group,id,alias,region,logo).withArchive(archive==null?"":archive.encode()));
            }
            if(count==0 || pending) throw new IOException();
        } catch(IptvSecrets.Locked locked) {throw locked;}
        catch(IOException | RuntimeException invalid) { throw new IOException(); }
    }

    private static String variant(String id,String normalized) {
        return "variant:"+id.length()+":"+id+":"+normalized;
    }

    // Keep an ISO code independent of the UI language. A VPN hint, channel name or stream
    // domain says nothing about the broadcaster's country.
    private static final class Countries {
        static final Map<String,String> codes=new HashMap<>();
        static final Pattern GUIDE_ID=Pattern.compile("[a-z0-9_+-]+\\.([a-z]{2})(?:@[-a-z0-9_]+)?",
                Pattern.CASE_INSENSITIVE);
        static {
            Locale ru=Locale.forLanguageTag("ru");
            for(String code:Locale.getISOCountries()) {
                Locale country=new Locale("",code);
                codes.put(key(code),code);
                codes.put(key(country.getDisplayCountry(Locale.ENGLISH)),code);
                codes.put(key(country.getDisplayCountry(ru)),code);
            }
            codes.put("uk","GB");
            codes.put("usa","US");
            codes.put("rus","RU");
            codes.put("рф","RU");
            codes.put("российская федерация","RU");
            codes.put("russian federation","RU");
            codes.remove("");
        }
    }

    static String countryCode(String tag,String group,String id) {
        Map<String,String> codes=Countries.codes;
        if(!tag.isEmpty()) return codes.getOrDefault(key(tag),"");
        String label=key(group);
        String flag="";
        if(label.length()>=4) {
            int a=label.codePointAt(0)-0x1f1e6, b=label.codePointAt(2)-0x1f1e6;
            if(a>=0 && a<26 && b>=0 && b<26) {
                flag=""+(char)('a'+a)+(char)('a'+b);
                label=label.substring(4).trim();
                if(label.isEmpty()) label=flag;
            }
        }
        if(label.startsWith("streams-") && label.length()==10) label=label.substring(8);
        String country=codes.get(label);
        if(country!=null) return flag.isEmpty() || flag.equals(key(country))?country:"";
        Matcher m=Countries.GUIDE_ID.matcher(id);
        return m.matches()?codes.getOrDefault(key(m.group(1)),""):"";
    }

    private static int separator(String line) {
        char quote=0;
        for(int i=8;i<line.length();i++) {
            char c=line.charAt(i);
            if(quote!=0) { if(c==quote) quote=0; }
            else if(c=='"' || c=='\'') quote=c;
            else if(c==',') return i;
        }
        return -1;
    }

    interface GuideSink {
        void alias(String id,String name) throws IptvGuide.Problem;
        void show(String id,String title,long start,long end) throws IptvGuide.Problem;
    }

    // Android's SAX implementation does not consistently support disallow-doctype-decl.
    // Reject declarations before they reach SAX, including across reader boundaries.
    private static final class SafeXml extends FilterReader {
        private static final String DECLARATION="<!DOCTYPE";
        private int prefix;
        SafeXml(Reader in){super(in);}
        private void check(int c) throws IOException {
            if(c==DECLARATION.charAt(prefix)) {
                if(++prefix==DECLARATION.length()) throw new IOException();
            } else prefix=c=='<'?1:0;
        }
        @Override public int read() throws IOException {
            int c=in.read();
            check(c);
            return c;
        }
        @Override public int read(char[] chars,int off,int len) throws IOException {
            int n=in.read(chars,off,len);
            for(int i=0;i<n;i++) check(chars[off+i]);
            return n;
        }
    }

    private static void parseXml(Reader source,DefaultHandler handler)
            throws SAXException,ParserConfigurationException,IOException {
        SAXParserFactory factory=SAXParserFactory.newInstance();
        factory.setValidating(false);
        XMLReader xml=factory.newSAXParser().getXMLReader();
        xml.setFeature("http://xml.org/sax/features/external-general-entities",false);
        xml.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
        xml.setEntityResolver((pub,sys)->{throw new SAXException();});
        xml.setContentHandler(handler);
        xml.setErrorHandler(handler);
        xml.parse(new InputSource(source));
    }

    // Only inspect the start of XMLTV. Mapping and dates are checked during the full import.
    private static final class Header extends DefaultHandler {
        boolean root,record;
        @Override public void startElement(String uri,String local,String tag,Attributes attributes) throws SAXException {
            if(!root && "tv".equals(tag)){root=true;return;}
            record=root && ("channel".equals(tag) || "programme".equals(tag));
            throw new SAXException();
        }
    }

    static void guideHeader(InputStream input) throws IOException {
        Header handler=new Header();
        try(Reader source=new SafeXml(reader(new Limited(input,65536),false,65536))) {
            parseXml(source,handler);
            throw new IptvGuide.Problem(IptvGuide.Code.EMPTY);
        } catch(SAXException | ParserConfigurationException | IOException error) {
            if(handler.record)return;
            throw xmlFailure(error);
        }
    }

    private static IptvGuide.Problem xmlFailure(Exception error) {
        IptvGuide.Problem problem=IptvGuide.Problem.transport(error);
        if(problem.code!=IptvGuide.Code.TRANSPORT || problem.detail!=null || error instanceof java.net.SocketException)
            return problem;
        return new IptvGuide.Problem(IptvGuide.Code.INVALID);
    }

    static void guide(InputStream input,GuideSink sink) throws IOException {
        Listings handler=new Listings(sink);
        try(Reader source=new SafeXml(reader(input,false))) {
            parseXml(source,handler);
            if(handler.count==0) throw new IptvGuide.Problem(IptvGuide.Code.EMPTY);
        } catch(SAXException | ParserConfigurationException | IOException invalid) {
            if(handler.problem!=null) throw handler.problem;
            throw xmlFailure(invalid);
        }
    }

    // XMLTV timestamps without an offset have always meant UTC in this launcher.
    static long time(String value) {
        if(value==null || value.length()>32) return -1;
        String s=value.trim();
        int n=0;
        while(n<s.length() && Character.isDigit(s.charAt(n))) n++;
        if(n!=12 && n!=14) return -1;
        try {
            String zone=s.substring(n).trim();
            ZoneOffset offset=zone.isEmpty() || "UTC".equals(zone)?ZoneOffset.UTC:ZoneOffset.of(zone);
            String local=s.substring(0,n)+(n==12?"00":"");
            return LocalDateTime.parse(local,DATE).toInstant(offset).toEpochMilli();
        } catch(DateTimeException invalid) { return -1; }
    }

    private static final class Listings extends DefaultHandler {
        final GuideSink sink;
        IptvGuide.Problem problem;
        int depth,count,names;
        String id="",title="";
        long start,end;
        StringBuilder text;

        Listings(GuideSink sink) {this.sink=sink;}

        private SAXException limit() {
            problem=new IptvGuide.Problem(IptvGuide.Code.LIMIT);
            return new SAXException();
        }

        @Override public void startElement(String uri,String local,String tag,Attributes attrs) throws SAXException {
            if(++depth>24) throw limit();
            if(depth==1 && !"tv".equals(tag)) throw new SAXException();
            if(depth==2) {
                id="";
                String key=attrs.getValue("channel".equals(tag)?"id":"channel");
                if(key!=null && key.length()>256) throw limit();
                if("channel".equals(tag)) id=label(key);
                if("programme".equals(tag)) {
                    id=label(key);
                    start=time(attrs.getValue("start"));
                    end=time(attrs.getValue("stop"));
                    title="";
                }
            }
            if(depth==3 && !id.isEmpty() && ("title".equals(tag) || "display-name".equals(tag)))
                text=new StringBuilder();
        }
        @Override public void characters(char[] chars,int off,int len) throws SAXException {
            if(text!=null) {
                if(text.length()+len>256) throw limit();
                text.append(chars,off,len);
            }
        }
        @Override public void endElement(String uri,String local,String tag) throws SAXException {
            try {finish(tag);}
            catch(IptvGuide.Problem error) {
                problem=error;
                throw new SAXException();
            }
        }
        private void finish(String tag) throws SAXException,IptvGuide.Problem {
            if(depth==3 && text!=null) {
                String value=label(text.toString());
                if(!value.isEmpty() && "display-name".equals(tag)) {
                    if(++names>MAX_NAMES) throw limit();
                    sink.alias(id,value);
                }
                if(title.isEmpty() && "title".equals(tag)) title=value;
                text=null;
            }
            if(depth==2 && "programme".equals(tag) && !id.isEmpty() && !title.isEmpty() && start>=0 && end>start) {
                if(++count>MAX_PROGRAMS) throw limit();
                sink.show(id,title,start,end);
            }
            depth--;
        }
    }
}
