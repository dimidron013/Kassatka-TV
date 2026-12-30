package tv.nature.home;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.os.Looper;
import android.view.KeyEvent;
import android.widget.FrameLayout;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.RobolectricTestRunner;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static android.view.KeyEvent.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** No actual listener, DNS or provider traffic. The same bytes reach the HTTP parser. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class IptvPhoneTest {
    private static final String HOST="192.168.8.25:34567",PEER="192.168.8.14";
    private static final String CLIENT="a".repeat(32);
    private long clock;
    private final IptvPhoneSession session=new IptvPhoneSession(HOST,()->clock);

    @Test public void noLanInterfaceRefusesAPhoneSessionAndClosesOnce() {
        android.content.Context offline=new android.content.ContextWrapper(RuntimeEnvironment.getApplication()){
            @Override public Object getSystemService(String service) {
                return CONNECTIVITY_SERVICE.equals(service)?null:super.getSystemService(service);
            }
        };
        int[] ended={0};
        IptvPhoneEndpoint endpoint=new IptvPhoneEndpoint(offline,new IptvPhoneEndpoint.Listener(){
            public void ready(IptvPhoneSession flow){fail("offline");}
            public void proposed(){fail("offline");}
            public void ended(String result){assertNull(result);ended[0]++;}
        });
        endpoint.start();
        endpoint.close();
        endpoint.start();
        assertEquals(1,ended[0]);
    }

    @Test public void phoneInterfaceRequiresPrivateIpv4AndUsableSubnet()throws Exception{
        assertFalse(IptvPhoneEndpoint.usableAddress(InetAddress.getByName("127.0.0.1"),8));
        assertFalse(IptvPhoneEndpoint.usableAddress(InetAddress.getByName("192.0.2.1"),24));
        assertFalse(IptvPhoneEndpoint.usableAddress(InetAddress.getByName("10.0.0.1"),32));
        assertFalse(IptvPhoneEndpoint.usableAddress(InetAddress.getByName(PEER),7));
        assertTrue(IptvPhoneEndpoint.usableAddress(InetAddress.getByName(PEER),24));
    }

    private String post(String body) {
        return "POST /session HTTP/1.1\r\nHost: "+HOST+"\r\nOrigin: http://"+HOST+
                "\r\nContent-Type: text/plain\r\nX-Client: "+CLIENT+"\r\nX-Session: "+
                URI.create(session.link()).getFragment()+"\r\nContent-Length: "+body.length()+"\r\n\r\n"+body;
    }
    private String send(String raw,String peer) throws IOException {
        return session.request(new ByteArrayInputStream(raw.getBytes(StandardCharsets.US_ASCII)),peer);
    }
    private String send(String raw) throws IOException {return send(raw,PEER);}

    @Test public void singleClientSingleProposalOnlyConfirmedAndCommittedSucceeds() throws Exception {
        assertEquals("page",send("GET / HTTP/1.1\r\nHost: "+HOST+"\r\n\r\n"));
        assertEquals("denied",send(post("org")));
        assertEquals("ready",send(post("claim")));
        assertEquals("denied",send(post("claim").replace(CLIENT,"b".repeat(32))));
        assertEquals("denied",send(post("claim"),"192.168.8.15"));
        assertEquals("waiting",send(post("org")));
        assertEquals("denied",send(post("drop")));
        assertEquals("waiting",send(post("org")));
        assertEquals("org",session.proposal());
        session.committed(true);
        assertEquals("waiting",send(post("state")));
        assertTrue(session.decide(true));
        assertFalse(session.decide(true));
        assertEquals("waiting",send(post("state")));
        session.committed(true);
        assertEquals("saved",send(post("state")));
        assertEquals("saved",send(post("org")));
        clock+=4001;
        assertEquals("expired",send(post("claim")));
    }

    @Test public void noRawSourceNoRedirectNoOriginConfusionAndBoundedAttempts() throws Exception {
        assertEquals("denied",send(post("claim").replace("Host: "+HOST,"Host: evil.test")));
        assertEquals("denied",send(post("claim").replace("Origin: http://"+HOST,"Origin: null")));
        assertEquals("denied",send(post("claim").replace("Origin:","X-No-Origin:")));
        assertEquals("denied",send(post("claim").replace("text/plain","application/json")));
        assertEquals("denied",send(post("claim").replace("Content-Length:","Host: "+HOST+"\r\nContent-Length:")));
        assertEquals("denied",send(post("claim").replace("Length: 5","Length: 16385")));
        assertEquals("denied",send(post("claim").replace("X-Session: ","X-Session: other")));
        assertEquals("denied",send(post("http://127.0.0.1:8080/a?token=private")));
        assertTrue(session.remaining()==0);
        assertEquals("expired",send(post("claim")));
        assertNull(session.proposal());
    }

    @Test public void pageDoesNotEmbedCredentialsAndQrRoundTrips() throws Exception {
        URI link=URI.create(session.link());
        assertNull(link.getQuery());
        assertEquals(43,link.getFragment().length());
        assertNotEquals(session.link(),new IptvPhoneSession(HOST,()->clock).link());
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        IptvPhonePage.send(buffer,RuntimeEnvironment.getApplication(),"page");
        String html=buffer.toString("UTF-8");
        assertTrue(html.contains("Cache-Control: no-store"));
        assertTrue(html.contains("Referrer-Policy: no-referrer"));
        assertTrue(html.contains("history.replaceState(null,'','/')"));
        assertTrue(html.contains("Content-Security-Policy: default-src 'none'"));
        assertFalse(html.contains("<input"));
        assertFalse(html.contains(link.getFragment()));
        assertFalse(html.contains(IptvRatings.DROP_TV));
        assertFalse(html.contains(IptvSources.ORG));
        int side=300;
        Bitmap image=IptvPhoneShare.encode(session.link(),side);
        int[] pixels=new int[side*side];
        image.getPixels(pixels,0,side,0,0,side,side);
        BinaryBitmap qr=new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(side,side,pixels)));
        assertEquals(session.link(),new QRCodeReader().decode(qr).getText());
    }

    @Test public void subnetExpiryCancellationAndStaleResult() throws Exception {
        InetAddress local=InetAddress.getByAddress(new byte[]{(byte)192,(byte)168,8,25});
        InetAddress peer=InetAddress.getByAddress(new byte[]{(byte)192,(byte)168,8,14});
        assertTrue(IptvPhoneSession.sameLan(local,24,peer));
        assertFalse(IptvPhoneSession.sameLan(local,28,peer));
        assertFalse(IptvPhoneSession.sameLan(local,24,local));
        assertFalse(IptvPhoneSession.sameLan(local,0,peer));
        assertFalse(IptvPhoneSession.sameLan(local,24,InetAddress.getLoopbackAddress()));
        send(post("claim"));
        send(post("drop"));
        clock=IptvPhoneSession.LIFETIME;
        assertFalse(session.decide(true));
        session.committed(true);
        assertEquals("expired",send(post("state")));
        assertNull(session.result());
    }

    @Test public void approvalNeedsPairedDpadKeysAndHomeRevokesLateCommit() throws Exception {
        var controller=Robolectric.buildActivity(Activity.class).setup();
        Activity activity=controller.get();
        FrameLayout root=new FrameLayout(activity);
        activity.setContentView(root);
        controller.windowFocusChanged(true);
        class Host implements IptvPhoneShare.Host {
            int calls,closed;
            BooleanSupplier cancelled;
            Consumer<Boolean> commit;
            @Override public void add(String id,BooleanSupplier cancelled,Consumer<Boolean> commit) {
                assertEquals("drop",id);
                this.cancelled=cancelled;
                this.commit=commit;
                calls++;
            }
            @Override public void closed() {closed++;}
        }
        Host host=new Host();
        IptvPhoneShare view=new IptvPhoneShare(activity,root,host);
        view.attach();
        view.ready(session);
        send(post("claim"));
        send(post("drop"));
        view.proposed();
        assertFalse(view.key(new KeyEvent(ACTION_DOWN,KEYCODE_VOLUME_UP)));
        assertTrue(view.key(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_LEFT)));
        assertTrue(view.key(new KeyEvent(ACTION_UP,KEYCODE_ENTER)));
        assertEquals(0,host.calls);
        assertTrue(view.key(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_CENTER)));
        assertTrue(view.key(new KeyEvent(ACTION_UP,KEYCODE_DPAD_CENTER)));
        assertEquals(1,host.calls);
        assertFalse(host.cancelled.getAsBoolean());
        assertEquals("waiting",send(post("state")));
        view.close();
        view.close();
        assertTrue(host.cancelled.getAsBoolean());
        assertEquals(1,host.closed);
        host.commit.accept(true);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("expired",send(post("state")));
        assertNull(session.result());
        assertNull(root.findViewWithTag("iptvPhoneShare"));
        controller.pause().stop().destroy();
    }

    @Test public void declineExposesNoDetailsToPhone() throws Exception {
        send(post("claim"));
        send(post("org"));
        assertTrue(session.decide(false));
        assertFalse(session.decide(true));
        session.committed(true);
        assertEquals("rejected",send(post("state")));
    }

    @Test public void failedCommitReportsOnlyErrorAndIgnoresRetries() throws Exception {
        send(post("claim"));
        assertEquals("denied",send(post("https://private.example/list?key=private")));
        assertNull(session.proposal());
        assertEquals("waiting",send(post("org")));
        assertTrue(session.decide(true));
        session.committed(false);
        session.committed(true);
        assertEquals("error",send(post("state")));
        assertFalse(session.decide(true));
        assertEquals("error",send(post("org")));
    }
}
