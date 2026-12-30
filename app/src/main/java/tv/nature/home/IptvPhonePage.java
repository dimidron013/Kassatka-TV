package tv.nature.home;

import android.content.Context;
import android.text.TextUtils;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/** Static, local and deliberately incapable of collecting a private playlist or credentials. */
final class IptvPhonePage {
    private IptvPhonePage() {}

    static void send(OutputStream out,Context context,String reply) throws IOException {
        boolean page="page".equals(reply);
        byte[] bytes=new byte[18];
        new SecureRandom().nextBytes(bytes);
        String nonce=Base64.getEncoder().encodeToString(bytes);
        byte[] body=(page?html(context,nonce):reply).getBytes(StandardCharsets.UTF_8);
        String status="denied".equals(reply)?"403 Forbidden":"200 OK";
        String headers="HTTP/1.1 "+status+"\r\nConnection: close\r\nContent-Type: "+
                (page?"text/html":"text/plain")+"; charset=utf-8\r\nContent-Length: "+body.length+
                "\r\nCache-Control: no-store, max-age=0\r\nReferrer-Policy: no-referrer\r\n"+
                "X-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\n"+
                "Content-Security-Policy: default-src 'none'; script-src 'nonce-"+nonce+"'; "+
                "style-src 'nonce-"+nonce+"'; connect-src 'self'; frame-ancestors 'none'; "+
                "form-action 'none'; base-uri 'none'\r\n\r\n";
        out.write(headers.getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private static String text(Context c,int id) {return TextUtils.htmlEncode(c.getString(id));}
    static String html(Context c,String nonce) {
        String lang=c.getResources().getConfiguration().getLocales().get(0).toLanguageTag();
        return "<!DOCTYPE html><html lang=\""+TextUtils.htmlEncode(lang)+"\"><head><meta charset=utf-8>"+
                "<meta name=viewport content=\"width=device-width, initial-scale=1\">"+
                "<script nonce='"+nonce+"'>const ticket=location.hash.slice(1);"+
                "history.replaceState(null,'','/')</script><title>"+text(c,R.string.iptv_phone)+"</title>"+
                "<style nonce='"+nonce+"'>body{background:#0b1c2f;color:white;font:18px/1.4 system-ui;"+
                "max-width:28rem;margin:10vh auto;padding:1.3rem}h1{font-size:1.6rem}p{color:#d7e4f6}"+
                "button{display:block;width:100%;margin:.8rem 0;border:none;border-radius:1rem;padding:1.1rem;"+
                "background:#81ecdf;color:#06101e;font:inherit;font-weight:bold}button:focus{outline:3px solid white}"+
                "[hidden]{display:none}</style></head><body><h1>"+text(c,R.string.iptv_phone)+"</h1>"+
                "<section id='choices' hidden><p>"+text(c,R.string.iptv_phone_public)+"</p>"+
                "<button id='drop'>"+text(c,R.string.iptv_drop_name)+"</button>"+
                "<button id='org'>"+text(c,R.string.iptv_org_name)+"</button></section>"+
                "<main aria-live='polite'><p id='waiting' hidden>"+text(c,R.string.iptv_phone_wait)+"</p>"+
                "<p id='saved' hidden>"+text(c,R.string.iptv_phone_saved)+"</p>"+
                "<p id='rejected' hidden>"+text(c,R.string.iptv_phone_rejected)+"</p>"+
                "<p id='error' hidden>"+text(c,R.string.iptv_import_error)+"</p>"+
                "<p id='expired' hidden>"+text(c,R.string.iptv_phone_expired)+"</p></main>"+
                "<script nonce='"+nonce+"'>"+
                "const client=Array.from(crypto.getRandomValues(new Uint8Array(16)),b=>('0'+b.toString(16)).slice(-2)).join('');"+
                "const el=id=>document.getElementById(id);let timer=0,ended=false,request=0;"+
                "function show(id){for(const node of document.querySelectorAll('main p,section'))node.hidden=node.id!==id}"+
                "function stop(){ended=true;clearTimeout(timer);show('expired')}"+
                "async function send(id){if(ended)return;clearTimeout(timer);const serial=++request;"+
                "try{const r=await fetch('/session',{method:'POST',cache:'no-store',credentials:'omit',"+
                "referrer:'',referrerPolicy:'same-origin',mode:'same-origin',redirect:'error',headers:{'Content-Type':'text/plain',"+
                "'X-Session':ticket,'X-Client':client},body:id});const state=await r.text();if(ended||request!==serial)return;"+
                "if(state==='ready'||state==='waiting'){show(state==='ready'?'choices':'waiting');"+
                "timer=setTimeout(()=>send('state'),state==='ready'?1800:800)}"+
                "else if(['saved','rejected','error'].includes(state)){ended=true;show(state)}else stop()}"+
                "catch(e){if(serial===request)stop()}}"+
                "for(const id of ['drop','org'])el(id).onclick=()=>{show('waiting');send(id)};"+
                "addEventListener('pagehide',stop);if(ticket.length===43)send('claim');else stop()</script></body></html>";
    }
}
