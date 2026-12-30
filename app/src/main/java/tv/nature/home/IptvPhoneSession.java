package tv.nature.home;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;

/** One authenticated browser and one proposal. Only the two public IDs cross the wire. */
final class IptvPhoneSession {
    static final long LIFETIME=300_000;
    private static final int MAX_ERRORS=8;
    private final String authority,token;
    private final LongSupplier clock;
    private long deadline;
    private int errors,pages;
    private String client,peer,proposal,result;
    private boolean closed,approved;

    IptvPhoneSession(String authority,LongSupplier clock) {
        this.authority=authority;
        this.clock=clock;
        deadline=clock.getAsLong()+LIFETIME;
        byte[] bytes=new byte[32];
        new SecureRandom().nextBytes(bytes);
        token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    synchronized String link() {return "http://"+authority+"/#"+token;}
    synchronized long remaining() {return closed?0:Math.max(0,deadline-clock.getAsLong());}
    synchronized void close() {closed=true;}
    synchronized String proposal() {return proposal;}
    synchronized boolean decide(boolean accept) {
        if(remaining()==0 || result!=null || proposal==null || approved)return false;
        if(!accept)finish("rejected");
        else approved=true;
        return true;
    }
    synchronized void committed(boolean success) {
        if(approved && result==null && remaining()>0)finish(success?"saved":"error");
    }
    private void finish(String state) {
        result=state;
        deadline=Math.min(deadline,clock.getAsLong()+4000);
    }
    synchronized String result() {return result;}
    synchronized String reject() {
        if(++errors>=MAX_ERRORS)closed=true;
        return "denied";
    }
    private synchronized String page() {
        if(++pages>MAX_ERRORS)closed=true;
        return remaining()>0?"page":"expired";
    }

    static boolean sameLan(InetAddress local,int prefix,InetAddress remote) {
        if(prefix<8 || prefix>30 || !(local instanceof Inet4Address) || !(remote instanceof Inet4Address)
                || !local.isSiteLocalAddress() || !remote.isSiteLocalAddress() || local.equals(remote))return false;
        byte[] a=local.getAddress(),b=remote.getAddress();
        for(int i=0;i<prefix;i++)
            if(((a[i/8]^b[i/8])&(128>>(i%8)))!=0)return false;
        return true;
    }

    /** Parse before locking so a slow request cannot block Home, Cancel or expiration. */
    String request(InputStream in,String address) throws IOException {
        ByteArrayOutputStream header=new ByteArrayOutputStream();
        int tail=0;
        while(tail!=0x0d0a0d0a) {
            int b=in.read();
            if(b<0 || header.size()>=8192 || b>126 || (b<32 && b!=13 && b!=10))return reject();
            header.write(b);
            tail=(tail<<8)|b;
        }
        String[] lines=new String(header.toByteArray(),StandardCharsets.US_ASCII).split("\r\n");
        if(lines.length<2)return reject();
        Map<String,String> fields=new HashMap<>();
        for(int i=1;i<lines.length;i++) {
            int colon=lines[i].indexOf(':');
            if(colon<1 || lines[i].indexOf('\r')>=0 || lines[i].indexOf('\n')>=0)return reject();
            String key=lines[i].substring(0,colon).toLowerCase(Locale.ROOT);
            if(!key.matches("[a-z0-9-]+") || fields.put(key,lines[i].substring(colon+1).trim())!=null)
                return reject();
        }
        if(!authority.equals(fields.get("host")) || fields.containsKey("transfer-encoding")
                || fields.containsKey("expect") || fields.containsKey("upgrade"))return reject();
        String origin=fields.get("origin");
        if(origin!=null && !origin.equals("http://"+authority))return reject();
        if("GET / HTTP/1.1".equals(lines[0]) && !fields.containsKey("content-length"))
            return page();
        if(!"POST /session HTTP/1.1".equals(lines[0]) || origin==null
                || !"text/plain".equalsIgnoreCase(fields.get("content-type"))
                || !token.equals(fields.get("x-session")))return reject();
        String id=fields.get("x-client"),size=fields.get("content-length");
        if(id==null || !id.matches("[0-9a-f]{32}") || size==null || !size.matches("[345]"))return reject();
        byte[] data=new byte[Integer.parseInt(size)];
        for(int i=0;i<data.length;i++) {
            int b=in.read();
            if(b<0)return reject();
            data[i]=(byte)b;
        }
        return accept(address,id,new String(data,StandardCharsets.US_ASCII));
    }

    private synchronized String accept(String address,String id,String message) {
        if(remaining()==0)return "expired";
        if(client==null) {
            if(!"claim".equals(message))return reject();
            peer=address;
            client=id;
        }
        if(!client.equals(id) || !peer.equals(address))return reject();
        if(!"state".equals(message) && !"claim".equals(message)) {
            if(!"drop".equals(message) && !"org".equals(message))return reject();
            if(proposal!=null && !proposal.equals(message))return reject();
            proposal=message;
        }
        if(result!=null)return result;
        return proposal==null?"ready":"waiting";
    }
}
