package tv.nature.home;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.FilterInputStream;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;

/** Short-lived listener bound to one private Wi-Fi/Ethernet address, never INADDR_ANY. */
final class IptvPhoneEndpoint implements AutoCloseable {
    interface Listener {
        void ready(IptvPhoneSession session);
        void proposed();
        void ended(String result);
    }
    private final Context context;
    private final ConnectivityManager manager;
    private final Network network;
    private final LinkAddress local;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Listener listener;
    private volatile boolean closed;
    private volatile ServerSocket server;
    private volatile Socket active;
    private volatile IptvPhoneSession session;
    private boolean registered;
    private final ConnectivityManager.NetworkCallback changes=new ConnectivityManager.NetworkCallback() {
        private void verify() {if(!validNetwork())stop();}
        @Override public void onAvailable(Network n) {if(!n.equals(network))stop();}
        @Override public void onLost(Network n) {if(n.equals(network))stop();}
        @Override public void onCapabilitiesChanged(Network n,NetworkCapabilities capabilities) {verify();}
        @Override public void onLinkPropertiesChanged(Network n,LinkProperties properties) {verify();}
    };

    IptvPhoneEndpoint(Context context,Listener listener) {
        this.context=context;
        this.listener=listener;
        manager=context.getSystemService(ConnectivityManager.class);
        network=manager==null?null:manager.getActiveNetwork();
        local=network==null?null:select(manager.getLinkProperties(network));
    }

    static boolean usableAddress(InetAddress address,int prefix){
        return address instanceof Inet4Address && address.isSiteLocalAddress() && prefix>=8 && prefix<=30;
    }

    private static LinkAddress select(LinkProperties properties) {
        if(properties!=null)for(LinkAddress address:properties.getLinkAddresses()) {
            if(usableAddress(address.getAddress(),address.getPrefixLength()))return address;
        }
        return null;
    }

    private boolean validNetwork() {
        if(closed || local==null || !network.equals(manager.getActiveNetwork()))return false;
        NetworkCapabilities caps=manager.getNetworkCapabilities(network);
        return caps!=null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
                && local.equals(select(manager.getLinkProperties(network)));
    }

    void start() {
        if(!validNetwork()){stop();return;}
        manager.registerDefaultNetworkCallback(changes,ui);
        registered=true;
        new Thread(this::listen,"IPTV-QR").start();
    }

    private void listen() {
        try(ServerSocket socket=new ServerSocket()) {
            server=socket;
            if(!validNetwork())return;
            socket.bind(new InetSocketAddress(local.getAddress(),0),2);
            socket.setSoTimeout(1000);
            String host=local.getAddress().getHostAddress()+":"+socket.getLocalPort();
            IptvPhoneSession flow=new IptvPhoneSession(host,SystemClock::elapsedRealtime);
            session=flow;
            if(closed){flow.close();return;}
            ui.post(()->{if(!closed)listener.ready(flow);});
            while(!closed && flow.remaining()>0) {
                try(Socket client=socket.accept()) {
                    active=client;
                    if(!validNetwork())break;
                    if(!IptvPhoneSession.sameLan(local.getAddress(),local.getPrefixLength(),client.getInetAddress())) {
                        flow.reject();
                        continue;
                    }
                    client.setSoTimeout(1500);
                    long limit=SystemClock.elapsedRealtime()+3000;
                    boolean empty=flow.proposal()==null;
                    String response;
                    try {
                        response=flow.request(new FilterInputStream(new BufferedInputStream(client.getInputStream())) {
                            @Override public int read() throws IOException {
                                if(IptvPhoneEndpoint.this.closed || SystemClock.elapsedRealtime()>=limit)throw new IOException();
                                return super.read();
                            }
                        },client.getInetAddress().getHostAddress());
                    } catch(IOException invalid) {flow.reject();continue;}
                    if(empty && flow.proposal()!=null)ui.post(()->{if(!closed)listener.proposed();});
                    try {IptvPhonePage.send(client.getOutputStream(),context,response);}
                    catch(IOException disconnected) {continue;}
                    if(response.equals(flow.result()))break;
                } catch(SocketTimeoutException timeout) { /* Check the session deadline. */ }
                finally {active=null;}
            }
        } catch(IOException | RuntimeException ignored) {
            // No addresses, request headers or session data in logs.
        } finally {ui.post(this::stop);}
    }

    private void stop() {
        if(closed)return;
        String result=session==null?null:session.result();
        close();
        listener.ended(result);
    }

    private static void shut(Closeable socket) {
        if(socket==null)return;
        try {socket.close();}catch(IOException ignored){}
    }

    @Override public void close() {
        if(closed)return;
        closed=true;
        if(session!=null)session.close();
        shut(active);
        shut(server);
        if(registered)manager.unregisterNetworkCallback(changes);
    }
}
