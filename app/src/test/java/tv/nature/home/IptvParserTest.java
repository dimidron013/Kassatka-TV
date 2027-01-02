package tv.nature.home;

import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import tv.nature.home.IptvStore.Channel;
import tv.nature.home.IptvStore.Program;
import static org.junit.Assert.*;

public class IptvParserTest {
    static final String LIST="\ufeff#EXTM3U url-tvg=\"https://unused.invalid/guide\"\r\n"
            +"#EXTINF:-1 tvg-id=\"one\" tvg-name=\"News\" group-title=\"Новости, мир\",Первый, HD\r\n"
            +"https://tv.example/one.m3u8?auth=example\r\n"
            +"#EXTINF:-1 tvg-name='Sport',\n#EXTGRP:Спорт\nhttps://tv.example/two\n";
    static final String GUIDE="<?xml version=\"1.0\" encoding=\"UTF-8\"?><tv>"
            +"<channel id=\"other\"><display-name>Спорт</display-name><display-name>SPORT</display-name></channel>"
            +"<programme channel=\"one\" start=\"20261228063000 +0300\" stop=\"202612280400 Z\"><title>Погода</title></programme>"
            +"<programme channel=\"one\" start=\"20261228030000\" stop=\"20261228063000 +03:00\"><title>Новости &amp; мир</title></programme>"
            +"<programme channel=\"other\" start=\"20261228030000 UTC\" stop=\"20261228040000 +0000\"><title><![CDATA[Матч]]></title></programme>"
            +"</tv>";
    static final long NOW=Instant.parse("2026-12-28T03:12:00Z").toEpochMilli();
    static ByteArrayInputStream text(String data) {
        return new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8));
    }

    @Test public void metadataAndRelativeLinksRespectSource() throws Exception {
        String input=LIST+"#EXTINF:-1 tvg-id=film,Фильм\n../films/stream.m3u8\n";
        List<Channel> c=IptvParser.playlist(text(input),"https://tv.example/live/list.m3u8");
        assertEquals(3,c.size());
        assertEquals("Новости, мир",c.get(0).group);
        assertEquals("Первый, HD",c.get(0).name);
        assertEquals("https://tv.example/one.m3u8?auth=example",c.get(0).url);
        assertEquals("Sport",c.get(1).name);
        assertEquals("Спорт",c.get(1).group);
        assertEquals("https://tv.example/films/stream.m3u8",c.get(2).url);
        assertEquals(2,IptvParser.playlist(text(input),"").size());
    }

    @Test public void repeatedGuideIdsKeepBothVariantsWhenReordered() throws Exception {
        String a="#EXTINF:-1 tvg-id=0,News\nhttps://tv.example/news\n";
        String b="#EXTINF:-1 tvg-id=0,News HD\nhttps://tv.example/news-hd\n";
        List<Channel> first=IptvParser.playlist(text(a+b+a),"");
        List<Channel> second=IptvParser.playlist(text(b+a),"");
        assertEquals(2,first.size());
        assertNotEquals(first.get(0).id,first.get(1).id);
        assertEquals(first.get(0).id,second.get(1).id);
        assertEquals(first.get(1).id,second.get(0).id);
    }

    @Test public void streamRenamesOnlyFirstDistinctVariantAndPreservesOrder() throws Exception {
        String low="#EXTINF:-1 tvg-id=a,News\nhttps://tv.example/low\n";
        String high="#EXTINF:-1 tvg-id=a,News HD\nhttps://tv.example/hi\n";
        String extra="#EXTINF:-1 tvg-id=a,News UHD\nhttps://tv.example/uhd\n";
        String other="#EXTINF:-1 tvg-id=b,Show\nhttps://tv.example/show\n";
        List<String> operations=new ArrayList<>();
        List<String> duplicates=new ArrayList<>();
        IptvParser.playlist(text(low+low+other+high+extra+extra+low+high),"",new IptvParser.ChannelSink() {
            public void add(Channel c){ operations.add(c.id); }
            public void rename(String from,String to){ operations.add(from+" -> "+to); }
            public void duplicate(String name,String country,String address){ duplicates.add(name); }
        });
        assertEquals(java.util.Arrays.asList("News","News UHD","News","News HD"),duplicates);
        assertEquals(java.util.Arrays.asList("id:a","id:b","id:a -> variant:4:id:a:news",
                "variant:4:id:a:news hd","variant:4:id:a:news uhd"),operations);
    }

    @Test public void countriesFromMetadataUseStableCodesWithoutGuessingFromNames() throws Exception {
        String feed="#EXTINF:-1 country=IT tvg-country=ru group-title=USA,One\nhttps://tv.example/1\n"
                +"#EXTINF:-1 country='Российская Федерация',Two\nhttps://tv.example/2\n"
                +"#EXTINF:-1 tvg-id=News.us@SD group-title=\"🇷🇺 Streams-RU\",Three\nhttps://tv.example/3\n"
                +"#EXTINF:-1 tvg-id=Show1.ru@HD group-title=Movies,Four\nhttps://tv.example/4\n"
                +"#EXTINF:-1 group-title=\"Wink (VPN 🇷🇺)\",Россия\nhttps://tv.example.ru/5\n"
                +"#EXTINF:-1,Other\n#EXTGRP:Italy\nhttps://tv.example/6\n"
                +"#EXTINF:-1 group-title=\"🇫🇷 Streams-RU\",Unknown\nhttps://tv.example/7\n"
                +"#EXTINF:-1 tvg-country=\"RU;DE\" group-title=\"Россия\",Two countries\nhttps://tv.example/8\n";
        List<Channel> entries=IptvParser.playlist(text(feed),"");
        assertArrayEquals(new String[]{"RU","RU","RU","RU","","IT","",""},
                entries.stream().map(c->c.country).toArray(String[]::new));
        assertEquals("🇷🇺 Streams-RU",entries.get(2).group);
        assertEquals("RU",IptvParser.countryCode("","Russia",""));
        assertEquals("RU",IptvParser.countryCode("","Россия",""));
        assertEquals("RU",IptvParser.countryCode("","RUS",""));
    }

    @Test public void externalPlaylistsCannotSuggestLocalNetworkStreams() throws Exception {
        String feed="#EXTINF:-1,Web\nhttps://example.test/1\n"
                +"#EXTINF:-1,Local\nhttp://10.0.2.2:8091/two\n"
                +"#EXTINF:-1,Loopback\nhttps://127.0.0.1:8000/three\n"
                +"#EXTINF:-1,Lan\nhttps://192.168.10.2/test\n"
                +"#EXTINF:-1,Device\nhttps://localhost/ch\n"
                +"#EXTINF:-1,IPv6\nhttps://[::1]/ch\n";
        assertEquals(1,IptvParser.playlist(text(feed),"https://tv.example/list.m3u").size());
        assertEquals(6,IptvParser.playlist(text(feed),"").size());
        assertEquals(6,IptvParser.playlist(text(feed),"http://10.0.2.2/playlist.m3u").size());
        assertEquals(6,IptvParser.playlist(text(feed),"https://192.168.0.10/playlist.m3u").size());
    }

    @Test public void providerListKeepsSignedHlsLinkAndSkipsUnsupportedStreams() throws Exception {
        String entries="#EXTM3U\n#EXTINF:-1,Public HTTP\nhttp://tv.example/news\n"
                +"#EXTINF:-1,Multicast\nudp://@239.1.1.1:1234\n"
                +"#EXTINF:-1,RTSP\nrtsp://tv.example/live\n"
                +"#EXTINF:-1,Header\nhttps://tv.example/sports|User-Agent=custom\n"
                +"#EXTINF:-1,Film\n../live/film.m3u8?key=a%2Fb%3D&expires=123\n";
        List<Channel> channels=IptvParser.playlist(text(entries),"https://tv.example/lists/main.m3u");
        assertEquals(1,channels.size());
        assertEquals("Film",channels.get(0).name);
        assertEquals("https://tv.example/live/film.m3u8?key=a%2Fb%3D&expires=123",channels.get(0).url);
    }

    @Test public void exportedHlsUpgradesToHttpsOnlyInLocalFiles() throws Exception {
        String catalog="#EXTM3U\n#EXTINF:-1,One\n#EXTGRP:News\nhttp://tv.example/live/a%2Fb.M3U8?t=1%2B2\n"
                +"#EXTINF:-1,Two\nhttp://tv.example:80/stream.m3u8\n"
                +"#EXTINF:-1,Local\nhttp://192.168.1.5:8080/watch.m3u8\n"
                +"#EXTINF:-1,Odd port\nhttp://tv.example:8000/watch.m3u8\n"
                +"#EXTINF:-1,Credentials\nhttp://name@tv.example/stream.m3u8\n"
                +"#EXTINF:-1,Fragment\nhttp://tv.example/watch.m3u8#private\n"
                +"#EXTINF:-1,Plain\nhttp://tv.example/watch.ts\n"
                +"#EXTINF:-1,Existing\nhttps://tv.example/original.m3u8\n";
        List<Channel> channels=IptvParser.playlist(text(catalog),"");
        assertEquals(4,channels.size());
        assertEquals("News",channels.get(0).group);
        assertEquals("https://tv.example/live/a%2Fb.M3U8?t=1%2B2",channels.get(0).url);
        assertEquals("https://tv.example/stream.m3u8",channels.get(1).url);
        assertEquals("http://192.168.1.5:8080/watch.m3u8",channels.get(2).url);
        assertEquals(1,IptvParser.playlist(text(catalog),"https://tv.example/remote.m3u").size());
    }

    @Test public void acceptOnlyHttpsAndExplicitLocalHttp() {
        for(String url:new String[]{"http://host.example/a","http://172.32.0.1/a",
                "http://127.1/x","http://127.0.0.1@other.example/x","http://10.0.0.1:0/x",
                "https://tv.example:70000/x","https://user:pass@tv.example/x","file:///tmp/x",
                "content://tv.example/x","javascript:demo","https://tv.example/x#other",
                "https://tv.example/path\r\nHidden: value","https://tv.example/"+longString(4100)})
            assertNull(url,IptvParser.url(url));
        assertEquals("http://127.0.0.1:1234/",IptvParser.url("HTTP://127.0.0.1:1234"));
        assertEquals("http://10.0.2.2/",IptvParser.url("http://10.0.2.2/"));
        assertEquals("https://tv.example/?t=test",IptvParser.url("https://tv.example?t=test"));
    }

    @Test public void rejectBrokenListsAndHlsSegments() {
        for(String bad:new String[]{"<html>login</html>","#EXTINF:-1,A\nfile:///tmp/x",
                "#EXTM3U\n#EXT-X-TARGETDURATION:5\n#EXTINF:5,Intro\nhttps://tv.example/1.ts",
                LIST+"#EXTINF:-1,Truncated\n",LIST+longString(16500)})
            assertThrows(IOException.class,()->IptvParser.playlist(text(bad),""));
    }

    @Test public void streamingLimitCountsOnlyDistinctUsableChannels() throws Exception {
        StringBuilder feed=new StringBuilder("#EXTM3U\n");
        String prefix="#EXTINF:-1 group-title=News tvg-country=US tvg-logo=\""+longString(110)+"\",C";
        for(int i=0;i<30000;i++)
            feed.append(prefix).append(i).append("\nhttps://tv.example/").append(i).append('\n');
        feed.append("#EXTINF:-1,C0\nhttps://tv.example/duplicate\n#EXTINF:-1,Unsafe\nhttp://tv.example/1\n");
        assertTrue(feed.length()>4*1024*1024);
        int[] count={0};
        IptvParser.playlist(text(feed.toString()),"",c->count[0]++);
        assertEquals(30000,count[0]);
        feed.append("#EXTINF:-1,One more\nhttps://tv.example/last\n");
        assertThrows(IOException.class,()->IptvParser.playlist(text(feed.toString()),"",c->{}));
    }

    @Test public void compressedPlaylistHasDecodedByteLimit() throws Exception {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(GZIPOutputStream gz=new GZIPOutputStream(bytes)){
            gz.write(LIST.getBytes(StandardCharsets.UTF_8));
            byte[] comment=("#"+longString(8190)+"\n").getBytes(StandardCharsets.UTF_8);
            for(int i=0;i<3072;i++) gz.write(comment);
        }
        assertThrows(IOException.class,()->IptvParser.playlist(new ByteArrayInputStream(bytes.toByteArray()),"",c->{}));
    }

    private static final class Listings implements IptvParser.GuideSink {
        final List<Program> first=new ArrayList<>(),second=new ArrayList<>();
        final List<String> aliases=new ArrayList<>();
        @Override public void alias(String id,String name) {
            if("other".equals(id)) aliases.add(name);
        }
        @Override public void show(String id,String name,long start,long stop) {
            ("one".equals(id)?first:second).add(new Program(name,start,stop));
        }
    }

    @Test public void compressedScheduleUsesAliasesAndAbsoluteTime() throws Exception {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(GZIPOutputStream gz=new GZIPOutputStream(bytes)){gz.write(GUIDE.getBytes(StandardCharsets.UTF_8));}
        Listings parsed=new Listings();
        IptvParser.guide(new ByteArrayInputStream(bytes.toByteArray()),parsed);
        assertEquals(java.util.Arrays.asList("Спорт","SPORT"),parsed.aliases);
        List<Program> first=parsed.first;
        first.sort(java.util.Comparator.comparingLong(p->p.start));
        assertEquals(2,first.size());
        assertEquals("Новости & мир",first.get(0).title);
        assertEquals(NOW-12*60000L,first.get(0).start);
        assertEquals(NOW+18*60000L,first.get(0).end);
        assertEquals("Погода",first.get(1).title);
        assertEquals("Матч",parsed.second.get(0).title);
    }

    @Test public void acceptsOnlySimpleXmltvPrologsInBothPasses() throws Exception {
        String header="\ufeff<?xml version='1.0'?>\n<!-- metadata > -->\n<?generator data?>\n";
        String guide=GUIDE.substring(GUIDE.indexOf("<tv>"));
        for(String declaration:new String[]{"<!DOCTYPE tv SYSTEM \"https://epgx.net/xmltv.dtd\">",
                "<!DOCTYPE tv\n SYSTEM 'xmltv.dtd'>","<!DOCTYPE tv>",
                "<!DOCTYPE tv PUBLIC '-//XMLTV//DTD XMLTV//EN' 'https://example.invalid/dtd/xmltv.dtd'>"}) {
            String xml=header+" ".repeat(8188-header.length())+declaration+"\n"+guide;
            IptvParser.guideHeader(text(xml));
            Listings parsed=new Listings();
            IptvParser.guide(text(xml),parsed);
            assertEquals(2,parsed.first.size());
            assertEquals("Новости & мир",parsed.first.get(1).title);
        }
    }

    @Test public void refusesAmbiguousOrUnsafeDeclarationsInBothPasses() {
        String good=GUIDE.substring(GUIDE.indexOf("<tv>"));
        String simple="<!DOCTYPE tv SYSTEM 'xmltv.dtd'>";
        for(String prefix:new String[]{simple+simple,"<!DOCTYPE tv SYSTEM 'file:///xmltv.dtd'>",
                "<!DOCTYPE other SYSTEM 'xmltv.dtd'>","<!DOCTYPE tv SYSTEM 'other.dtd'>",
                " ".repeat(16384)+simple,"<!DOCTYPE tv SYSTEM 'xmltv.dtd' [<!ENTITY x 'unsafe'>]>",
                "<!DOCTYPE tv [<!ENTITY x SYSTEM 'file:///private'>]>","<!DOCTYPE tv SYSTEM 'xmltv.dtd\">"}) {
            assertThrows(IOException.class,()->IptvParser.guideHeader(text(prefix+good)));
            assertThrows(IOException.class,()->IptvParser.guide(text(prefix+good),new Listings()));
        }
        assertThrows(IOException.class,()->IptvParser.guide(text(good.replace("<tv>","<tv>"+simple)),new Listings()));
        assertThrows(IOException.class,()->IptvParser.guide(text(simple+good.replace("Погода","&unknown;")),new Listings()));
    }

    @Test public void fullGuideCanStreamBeyondTheOldExpandedLimit() throws Exception {
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        try(GZIPOutputStream gzip=new GZIPOutputStream(data)) {
            gzip.write("<!DOCTYPE tv SYSTEM 'xmltv.dtd'><tv>".getBytes(StandardCharsets.UTF_8));
            byte[] spaces=" ".repeat(8192).getBytes(StandardCharsets.UTF_8);
            for(int i=0;i<8193;i++)gzip.write(spaces);
            gzip.write(GUIDE.substring(GUIDE.indexOf("<channel")).getBytes(StandardCharsets.UTF_8));
        }
        byte[] bytes=data.toByteArray();
        assertThrows(IOException.class,()->IptvParser.guideHeader(new ByteArrayInputStream(bytes)));
        Listings parsed=new Listings();
        IptvParser.guide(new ByteArrayInputStream(bytes),parsed);
        assertEquals(2,parsed.first.size());
    }

    @Test public void rejectsDoctypeAcrossInputBoundariesAndMalformedSchedule() {
        String good=GUIDE.substring(GUIDE.indexOf("<tv>"));
        for(String bad:new String[]{"<tv/>","<html/>",good+"<tv>",good.replace("programme","unknown"),
                "<!DOCTYPE tv SYSTEM 'file:///does-not-exist'>"+good,
                longString(8188).replace('a',' ')+"<!DOCTYPE tv [<!ENTITY x 'unsafe'>]>"+good,
                "<!DOCTYPE tv [<!ENTITY x SYSTEM 'file:///missing'>]>"+good.replace("Погода","&x;")})
            assertThrows(IOException.class,()->IptvParser.guide(text(bad),new Listings()));
    }
    private static String longString(int length) {
        return new String(new char[length]).replace('\0','a');
    }
}
