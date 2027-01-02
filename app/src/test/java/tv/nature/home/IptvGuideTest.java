package tv.nature.home;

import android.app.Application;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import tv.nature.home.IptvGuide.Code;
import tv.nature.home.IptvGuide.Problem;
import tv.nature.home.IptvStore.Channel;
import tv.nature.home.IptvStore.Program;

import static org.junit.Assert.*;
import static tv.nature.home.IptvParserTest.text;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class)
public class IptvGuideTest {
    @org.junit.Rule public final IptvKeyRule subscriptionKeys=new IptvKeyRule();

    private static final String LIST="https://example.test/playlist.m3u", XML="https://example.test/tv.xml?key=private";
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("uuuuMMddHHmmss",Locale.ROOT)
            .withZone(ZoneOffset.UTC);
    private Application app;
    private long midnight,now;
    private File staging;
    @Before public void setup() throws Exception {
        app=RuntimeEnvironment.getApplication();
        IptvStore.clear(app);
        staging=new File(app.getNoBackupFilesDir(),"xmltv-stage");
        midnight=LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        now=System.currentTimeMillis()/1000*1000;
    }

    private static String list(int count) {
        StringBuilder s=new StringBuilder("#EXTM3U\n");
        for(int i=0;i<count;i++) s.append("#EXTINF:-1 tvg-id=\"").append(i).append("\",Channel ").append(i)
                .append("\nhttps://example.test/stream/").append(i).append('\n');
        return s.toString();
    }

    private static String date(long at) {return DATE.format(Instant.ofEpochMilli(at));}

    private static String show(String id,long start,long end,String title) {
        return "<programme channel=\""+id+"\" start=\""+date(start)+"\" stop=\""+date(end)+
                "\"><title>"+title+"</title></programme>\n";
    }

    private static String aliases(String id,String name) {
        return "<channel id=\""+id+"\"><display-name>"+name+"</display-name></channel>\n";
    }

    private String item(int id) {return show(String.valueOf(id),now-600000,now+600000,"News "+id);}

    private void playlist(int count) throws Exception {
        IptvStore.importUrl(app,false,LIST,url->text(list(count)));
    }

    private void install(String content) throws IOException {
        IptvStore.importFile(app,true,text("<tv>"+content+"</tv>"));
    }

    @Test @Config(sdk={26,34}) public void doctypeGzipProbeAndAtomicImport() throws Exception {
        playlist(1);
        String xml="<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                +"<!DOCTYPE tv SYSTEM \"https://epgx.net/xmltv.dtd\">\n<tv>"+item(0)+"</tv>";
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        try(GZIPOutputStream gz=new GZIPOutputStream(data)){gz.write(xml.getBytes(StandardCharsets.UTF_8));}
        IptvParser.guideHeader(new ByteArrayInputStream(data.toByteArray()));
        IptvStore.importFile(app,true,new ByteArrayInputStream(data.toByteArray()));
        assertEquals(1,IptvGuide.info(app).matched);
        String invalid=xml.replace("xmltv.dtd\">","xmltv.dtd\" [<!ENTITY x 'bad'>]>");
        assertEquals(Code.INVALID,assertThrows(Problem.class,
                ()->IptvStore.importFile(app,true,text(invalid))).code);
        assertEquals(1,IptvGuide.info(app).matched);
    }

    @Test public void cancelledLargeImportDiscardsCommittedStageAndKeepsCurrentGuide() throws Exception {
        playlist(1);
        install(item(0));
        StringBuilder xml=new StringBuilder("<tv>");
        for(int i=1;i<=6000;i++) {
            long start=now+i*1000L;
            xml.append(show("0",start,start+1000,"Next "+i));
        }
        xml.append("</tv>");
        AtomicInteger polls=new AtomicInteger();
        assertEquals(Code.CANCELLED,assertThrows(Problem.class,
                ()->IptvXmlStage.prepare(app,text(xml.toString()),()->polls.incrementAndGet()==10,0)).code);
        assertEquals("News 0",IptvGuide.programs(app,"id:0",now,now+1,0,1).get(0).title);
        assertEquals(0,staging.list().length);
    }

    private static final class Peak extends Thread {
        final File dir;
        final Runtime runtime=Runtime.getRuntime();
        final long before=heap();
        long bytes,used;
        Peak(File folder) {dir=folder;setDaemon(true);}
        long heap(){return runtime.totalMemory()-runtime.freeMemory();}
        long size(File dir) {
            long total=0;
            File[] files=dir.listFiles();
            if(files!=null) for(File f:files) total+=f.isDirectory()?size(f):f.length();
            return total;
        }
        @Override public void run() {
            try {
                while(!isInterrupted()) {
                    used=Math.max(used,heap());
                    bytes=Math.max(bytes,size(dir));
                    Thread.sleep(25L);
                }
            } catch(InterruptedException stopped) {interrupt();}
        }
    }

    @Test public void b2Streaming105000ProgramsPlainAndGzip() throws Exception {
        playlist(500);
        File xml=File.createTempFile("large-",".xml.gz",app.getCacheDir());
        try {
            try(BufferedWriter writer=new BufferedWriter(new OutputStreamWriter(
                    new GZIPOutputStream(new FileOutputStream(xml)),StandardCharsets.UTF_8))) {
                writer.write("<tv>\n");
                for(int i=0;i<500;i++) {
                    for(int j=0;j<210;j++) {
                        long at=midnight+j*48*60000L;
                        writer.write(show(Integer.toString(i),at,at+48*60000L,"Эфир "+i+"-"+j));
                    }
                }
                for(int i=0;i<500;i++) writer.write(aliases(Integer.toString(i),"Эфир "+i));
                writer.write("</tv>");
            }
            for(boolean gzip:new boolean[]{false,true}) {
                Peak peak=new Peak(app.getNoBackupFilesDir());
                long start=System.nanoTime();
                peak.start();
                try(InputStream raw=new FileInputStream(xml);InputStream in=gzip?raw:new GZIPInputStream(raw)) {
                    IptvStore.importFile(app,true,in);
                } finally {
                    peak.interrupt();
                    peak.join();
                }
                System.out.printf(Locale.ROOT,"B2 gzip=%s runtimeMs=%d heapBefore=%d peakJvmUsed=%d "+
                                "peakIptvDirBytes=%d databaseBytes=%d%n",gzip,(System.nanoTime()-start)/1000000,
                        peak.before,peak.used,peak.bytes,IptvStore.file(app).length());
                assertEquals(500,IptvGuide.info(app).matched);
                try(SQLiteDatabase db=IptvStore.open(app)) {
                    assertEquals(105000,DatabaseUtils.queryNumEntries(db,"shows"));
                }
                for(int n:new int[]{0,52500,104999}) {
                    int id=n/210,index=n%210;
                    long at=midnight+index*48*60000L;
                    List<Program> programs=IptvGuide.programs(app,"id:"+id,at,at+1,0,1);
                    assertEquals(1,programs.size());
                    assertEquals("Эфир "+id+"-"+index,programs.get(0).title);
                }
            }
        } finally {Files.deleteIfExists(xml.toPath());}
    }

    @Test public void b3CancellationStorageExhaustionCorruptionAndRecovery() throws Exception {
        playlist(2);
        install(item(0));
        String valid="<tv>"+item(1)+"</tv>";
        byte[] gzip;
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(GZIPOutputStream stream=new GZIPOutputStream(out)) {stream.write(valid.getBytes(StandardCharsets.UTF_8));}
        gzip=out.toByteArray();
        gzip[gzip.length-6]^=12;
        for(InputStream in:Arrays.asList(new ByteArrayInputStream(gzip),text("<tv>"+item(1)),
                text("<!DOCTYPE tv SYSTEM 'file:///private'>"+valid),text("<tv/>"))) {
            assertThrows(IOException.class,()->IptvStore.importFile(app,true,in));
            assertEquals("News 0",IptvGuide.programs(app,"id:0",now,now+1,0,1).get(0).title);
        }
        AtomicInteger checks=new AtomicInteger();
        assertEquals(Code.CANCELLED,assertThrows(Problem.class,
                ()->IptvStore.importFile(app,true,text(valid),()->checks.incrementAndGet()>=4,false)).code);
        assertEquals(Code.SPACE,assertThrows(Problem.class,
                ()->IptvXmlStage.prepare(app,text(valid),()->false,0,4096)).code);
        assertEquals(Code.LIMIT,assertThrows(Problem.class,
                ()->install(show("0",now,now+3600000,"X".repeat(257)))).code);
        File abandoned=new File(staging,"epg-orphan.db");
        Files.write(abandoned.toPath(),new byte[]{0,1,2});
        try(SQLiteDatabase db=IptvStore.open(app)) {assertEquals(1,DatabaseUtils.queryNumEntries(db,"shows"));}
        assertFalse(abandoned.exists());
        assertEquals(0,staging.listFiles((dir,name)->name.endsWith(".db")).length);
        assertEquals("News 0",IptvGuide.programs(app,"id:0",now,now+1,0,1).get(0).title);
    }

    private static final String OLD_GUIDE="https://download.kassatka.online/Kassatka-TV/iptv/guide-ru-v1.xml.gz";
    private static final String NEW_GUIDE="https://storage.yandexcloud.net/kassatka-tv-iptv/Kassatka-TV/iptv/guide-ru-v1.xml.gz";

    private String storedGuide() throws IOException {
        try(SQLiteDatabase db=IptvStore.open(app)) {
            String value=DatabaseUtils.stringForQuery(db,"SELECT v FROM info WHERE k='guide'",null);
            assertTrue(value.startsWith("sealed:"));
            return IptvSecrets.reveal(IptvCatalog.GUIDE_KEY,value.substring("sealed:".length()));
        }
    }

    @Test public void migrateBuiltInGuideOnlyAfterValidResponse() throws Exception {
        playlist(2);
        String xml="<tv>"+item(0)+item(1)+"</tv>";
        IptvStore.importUrl(app,true,NEW_GUIDE,url->text(xml));
        IptvGuide.bind(app,"id:1","0");
        IptvGuide.shift(app,30);
        try(SQLiteDatabase db=IptvStore.open(app)) {
            IptvCatalog.saveGuide(db,OLD_GUIDE);
            IptvCatalog.put(db,"guide_address",IptvRatings.id(OLD_GUIDE));
            IptvCatalog.put(db,"guide_etag","old");
            IptvCatalog.put(db,"guide_modified","Mon, 14 Jan 2024 12:00:00 GMT");
        }
        assertThrows(IOException.class,()->IptvStore.refreshGuide(app,url->{
            assertEquals(NEW_GUIDE,url);
            throw new IOException();
        },()->false,false));
        assertThrows(IOException.class,()->IptvStore.refreshGuide(app,url->{
            assertEquals(NEW_GUIDE,url);
            return text("<tv><programme");
        },()->false,false));
        assertEquals(OLD_GUIDE,storedGuide());
        assertEquals("0",IptvGuide.mapped(app,"id:1").id);
        assertEquals(30,IptvGuide.info(app).shiftMinutes);
        AtomicInteger calls=new AtomicInteger();
        IptvStore.Download transport=new IptvStore.Download() {
            @Override public InputStream open(String url) {throw new AssertionError();}
            @Override public IptvResource.Reply request(String url,String tag,String modified) {
                assertEquals(NEW_GUIDE,url);
                int n=calls.incrementAndGet();
                assertEquals(n<=2?"":"new",tag);
                assertEquals("",modified);
                // A 304 before the first full response must trigger an unconditional retry.
                return n==2?new IptvResource.Reply(text(xml),"new",""):new IptvResource.Reply(null,"","");
            }
        };
        IptvStore.refreshGuide(app,transport,()->false,false);
        assertEquals(NEW_GUIDE,storedGuide());
        IptvStore.refreshGuide(app,transport,()->false,false);
        assertEquals(3,calls.get());
        assertEquals("0",IptvGuide.mapped(app,"id:1").id);
        assertEquals(30,IptvGuide.info(app).shiftMinutes);
    }

    @Test @Config(sdk=26) public void onlyExactLegacyGuideMovesOnAndroidO() throws Exception {
        assertEquals(NEW_GUIDE,IptvSources.GUIDE);
        assertEquals("",IptvSources.guideAddress(""));
        assertEquals(OLD_GUIDE+"?custom",IptvSources.guideAddress(OLD_GUIDE+"?custom"));
        String id="Sample.ru@HD";
        IptvStore.importUrl(app,false,LIST,url->text(list(1).replace("\"0\"","\""+id+"\"")));
        String xml="<tv>"+show(id,now-60000,now+3600000,"Now")+"</tv>";
        IptvStore.importUrl(app,true,OLD_GUIDE,url->{
            assertEquals(NEW_GUIDE,url);
            return text(xml);
        });
        assertEquals(NEW_GUIDE,storedGuide());
        try(SQLiteDatabase db=IptvStore.open(app)) {
            IptvCatalog.put(db,"guide",OLD_GUIDE);
            assertEquals(NEW_GUIDE,IptvCatalog.get(db,"guide"));
        }
        IptvStore.importUrl(app,true,XML,url->{
            assertEquals(XML,url);
            return text(xml);
        });
        assertEquals(XML,storedGuide());
    }

    @Test public void b4ConditionalResourceCacheAndIndependentUpdates() throws Exception {
        final String stamp="Mon, 14 Jan 2024 12:00:00 GMT";
        AtomicInteger calls=new AtomicInteger();
        IptvStore.Download transport=new IptvStore.Download() {
            @Override public InputStream open(String url) {throw new AssertionError();}
            @Override public IptvResource.Reply request(String url,String tag,String modified) {
                String token=XML.equals(url)?"xml-only":"playlist-only";
                int call=calls.incrementAndGet();
                if(call<=2) {
                    assertEquals("",tag);
                    return new IptvResource.Reply(text(XML.equals(url)?"<tv>"+item(0)+"</tv>":list(2)),token,stamp);
                }
                assertEquals(token,tag);
                assertEquals(stamp,modified);
                return new IptvResource.Reply(null,"","");
            }
        };
        IptvStore.importUrl(app,false,LIST,transport);
        IptvStore.autoRefresh(app,true);
        IptvStore.importUrl(app,true,XML,transport);
        assertTrue(IptvStore.refresh(app,transport).autoRefresh);
        assertEquals(4,calls.get());
        assertEquals("example.test",IptvGuide.info(app).source);
        assertEquals("News 0",IptvGuide.programs(app,"id:0",now,now+1,0,1).get(0).title);
        Problem issue=assertThrows(Problem.class,()->IptvStore.refresh(app,url->{
            if(url.equals(XML)) throw new IOException("private");
            return text(list(3));
        }));
        assertTrue(issue.playlistUpdated);
        assertFalse(issue.toString().contains("private"));
        assertEquals(3,IptvStore.readChecked(app).count);
        assertEquals(1,IptvGuide.info(app).matched);
        assertEquals(Code.STALE,assertThrows(Problem.class,()->IptvStore.refreshGuide(app,url->{
            IptvGuide.disconnect(app);
            return text("<tv>"+item(0)+"</tv>");
        },()->false,false)).code);
        assertFalse(IptvStore.readChecked(app).hasGuide);
        AtomicInteger retries=new AtomicInteger();
        IptvStore.importUrl(app,true,XML,url->retries.getAndIncrement()==0?null:text("<tv>"+item(0)+"</tv>"));
        assertEquals(2,retries.get());
    }

    @Test public void b5UtcBoundariesRepeatingHourAndShiftApplyOnce() throws Exception {
        assertEquals(IptvParser.time("20261025010000 +0000"),IptvParser.time("20261025010000"));
        assertEquals(3600000,IptvParser.time("20261025023000 +0100")-IptvParser.time("20261025023000 +0200"));
        playlist(1);
        IptvStore.toggle(app,"id:0");
        long start=midnight-300000,stop=midnight+300000;
        String valid=show("0",start,stop,"Ночь");
        install(valid+valid+show("0",start,stop,"")+show("0",stop,start,"Negative")+
                show("0",midnight-86400000L*3,midnight-86400000L*2,"Outside"));
        Channel channel=IptvStore.preview(app,"id:0");
        for(int i=0;i<2;i++) {
            IptvGuide.shift(app,30);
            List<Program> rows=IptvGuide.grid(app,Collections.singletonList(channel),midnight+1800000,
                    midnight+2100000).get(channel.id);
            assertEquals(1,rows.size());
            assertEquals(start+1800000,rows.get(0).start);
            assertEquals(stop+1800000,rows.get(0).end);
            assertTrue(IptvGuide.programs(app,channel.id,stop+1800000,Long.MAX_VALUE,0,10).isEmpty());
            assertEquals(1,IptvGuide.search(app,"НОЧЬ",true,0,Long.MAX_VALUE,now,0,6).size());
        }
    }

    @Test public void ambiguousDisplayNamesManualBindingAndCoverageProtection() throws Exception {
        playlist(3);
        install(item(0)+item(1)+item(2));
        String partial="<tv>"+item(0)+"</tv>";
        Problem reduction=assertThrows(Problem.class,()->IptvStore.importFile(app,true,text(partial)));
        assertEquals(Code.PARTIAL,reduction.code);
        assertEquals(3,reduction.before.matched);
        assertEquals(1,reduction.after.matched);
        assertEquals(reduction.before.stars,reduction.after.stars);
        assertEquals(3,IptvGuide.info(app).matched);
        IptvStore.importFile(app,true,text(partial),()->false,true);
        assertEquals(1,IptvGuide.info(app).matched);
        assertEquals(Code.UNMATCHED,assertThrows(Problem.class,()->install(item(77))).code);
        IptvGuide.disconnect(app);
        install(item(0)+item(6)+item(7)+aliases("6","CHANNEL  1")+aliases("7","Channel 1")+
                aliases("6","CHAnnel   2"));
        assertNull(IptvGuide.mapped(app,"id:1"));
        assertEquals("6",IptvGuide.mapped(app,"id:2").id);
        assertEquals(2,IptvGuide.options(app,"channel",0,10).size());
        IptvGuide.bind(app,"id:1","7");
        assertEquals("7",IptvGuide.mapped(app,"id:1").id);
        IptvGuide.bind(app,"id:1","");
        assertNull(IptvGuide.mapped(app,"id:1"));
    }
}
