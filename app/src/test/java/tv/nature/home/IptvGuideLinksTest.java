package tv.nature.home;

import android.app.Application;
import android.content.Context;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
public class IptvGuideLinksTest {
    private static ByteArrayInputStream xml(String s){
        return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));
    }

    @Test public void boundedXmlCheckRecognizesGzipAndRefusesNonGuides() throws Exception {
        String guide="<?xml version='1.0'?><tv><programme channel='one'/></tv>";
        IptvParser.guideHeader(xml(guide));
        java.io.ByteArrayOutputStream data=new java.io.ByteArrayOutputStream();
        try(java.util.zip.GZIPOutputStream gzip=new java.util.zip.GZIPOutputStream(data)){
            gzip.write(guide.getBytes(StandardCharsets.UTF_8));
        }
        IptvParser.guideHeader(new ByteArrayInputStream(data.toByteArray()));
        for(String bad:new String[]{"","<tv/>","<html><tv/></html>","<tv><garbage/></tv>",
                "<!DOCTYPE tv><tv><channel/></tv>","<tv>"+" ".repeat(70000)+"<channel/></tv>"}){
            assertThrows(IptvGuide.Problem.class,()->IptvParser.guideHeader(xml(bad)));
        }
    }
    @Test public void transportErrorsRemainSpecificWithoutKeepingTokens(){
        IptvGuide.Problem issue=IptvGuide.Problem.transport(new java.net.UnknownHostException("SECRET"));
        assertEquals(R.string.iptv_dns,issue.detail.reason);
        assertNull(issue.getCause());
        assertFalse(issue.toString().contains("SECRET"));
        assertEquals(R.string.iptv_tls,IptvGuide.Problem.transport(new javax.net.ssl.SSLHandshakeException("SECRET")).detail.reason);
        assertEquals(403,new IptvGuide.Problem(IptvHealth.httpFailure(403)).afterPlaylist().detail.http);
    }
    @org.junit.Rule public final IptvKeyRule subscriptionKeys=new IptvKeyRule();

    @Test public void headerConservesCommaInPathAndIgnoresUntrustedAddresses(){
        String a="https://example.org/a,b?x=1,2", b="https://example.org/b";
        assertEquals(Arrays.asList(a,b),IptvGuideLinks.parse("#EXTM3U X-tvg-url = \""+
                a+", "+b+"\" url-TVG='"+a+"' tvg-url="+b+" data-x-tvg-url=https://evil.example/x"));
        for(String bad:new String[]{"http://provider.net/tv","https://127.0.0.1/tv","https://host.local/tv",
                "https://192.168.10.3/tv","file:///etc/hosts","https://user@provider.net/tv"})
            assertEquals(Collections.emptyList(),IptvGuideLinks.parse("#EXTM3U tvg-url="+bad));
    }
    @Test public void noDownloadDuringDiscoveryAndLaterSurvivesRefresh() throws Exception {
        Context ctx=RuntimeEnvironment.getApplication();
        IptvStore.clear(ctx);
        String url="https://example.org/list.m3u";
        AtomicInteger downloads=new AtomicInteger();
        IptvStore.Download transport=address->{
            assertEquals(url,address);
            downloads.incrementAndGet();
            return new ByteArrayInputStream(("#EXTM3U url-tvg=\"https://guide.example/tv?key=TEST_SECRET\"\n"+
                    "#EXTINF:-1 tvg-id=\"c1\",One\nhttps://video.example/live.m3u8\n").getBytes(StandardCharsets.UTF_8));
        };
        IptvStore.importUrl(ctx,false,url,transport);
        IptvGuideLinks links=IptvGuideLinks.read(ctx);
        assertTrue(links.ask);
        assertEquals("1 · guide.example",links.label(0));
        links.later(ctx);
        IptvStore.importUrl(ctx,false,url,transport);
        assertFalse(IptvGuideLinks.read(ctx).ask);
        assertEquals(2,downloads.get());
        IptvStore.clear(ctx);
        assertTrue(IptvGuideLinks.read(ctx).addresses.isEmpty());
    }
}
