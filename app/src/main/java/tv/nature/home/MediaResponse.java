package tv.nature.home;

import org.apache.http.HttpEntity;
import org.apache.http.HttpResponse;
import org.apache.http.config.MessageConstraints;
import org.apache.http.entity.ByteArrayEntity;
import org.apache.http.impl.DefaultBHttpClientConnection;
import org.apache.http.message.BasicHttpEntityEnclosingRequest;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.protocol.HttpRequestExecutor;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import javax.net.ssl.HttpsURLConnection;

/** One non-redirecting media request. The rest of the app stays HTTPS-only. */
final class MediaResponse implements Closeable {
    final int status;
    final long length;
    final InputStream stream;
    final String etag,lastModified;
    private final Closeable connection;

    private MediaResponse(int status,long length,InputStream stream,Closeable connection) {
        this(status,length,stream,connection,null,null);
    }

    private MediaResponse(int status,long length,InputStream stream,Closeable connection,String etag,String modified) {
        this.status=status;
        this.length=length;
        this.stream=stream;
        this.connection=connection;
        this.etag=etag;
        this.lastModified=modified;
    }

    static MediaResponse buffered(byte[] data) {
        java.io.ByteArrayInputStream in=new java.io.ByteArrayInputStream(data);
        return new MediaResponse(200,data.length,in,in);
    }

    static MediaResponse open(String origin,String address,byte[] body,int connectMs,int readMs,
                              String... headers) throws IOException {
        // A cancelled shelf or channel can still reach a fallback after the previous read.
        if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
        URI uri;
        try { uri=URI.create(address); }
        catch (IllegalArgumentException malformed) { throw new IOException(); }
        if (uri.getHost()==null || uri.getRawUserInfo()!=null || uri.getRawFragment()!=null ||
                (headers.length>0 || body!=null) && (origin.isEmpty() || !address.startsWith(origin+"/")))
            throw new IOException();
        if ("https".equals(uri.getScheme())) {
            HttpsURLConnection c=(HttpsURLConnection)uri.toURL().openConnection();
            try {
                c.setInstanceFollowRedirects(false);
                c.setUseCaches(false);
                c.setConnectTimeout(connectMs);
                c.setReadTimeout(readMs);
                for(int i=0;i<headers.length;i+=2) c.setRequestProperty(headers[i],headers[i+1]);
                if(body!=null) {
                    c.setRequestMethod("POST");
                    c.setDoOutput(true);
                    c.setFixedLengthStreamingMode(body.length);
                    c.setRequestProperty("Content-Type","application/json; charset=utf-8");
                    try(OutputStream out=c.getOutputStream()) { out.write(body); }
                }
                int code=c.getResponseCode();
                return new MediaResponse(code,c.getContentLengthLong(),
                        code>=200 && code<300 ? c.getInputStream() : null,c::disconnect,
                        c.getHeaderField("ETag"),c.getHeaderField("Last-Modified"));
            } catch (IOException | RuntimeException e) { c.disconnect(); throw e; }
        }
        // Android's XML allowlist is static. Confine HTTP to the user-selected LAN
        // origin, with no DNS, proxies, cookies or redirects and no global opt-out.
        if (!"http".equals(uri.getScheme()) || !MediaServer.privateIp(uri.getHost()) ||
                !origin.equals("http://"+uri.getRawAuthority())) throw new IOException();
        Socket socket=new Socket(java.net.Proxy.NO_PROXY);
        try {
            socket.connect(new InetSocketAddress(uri.getHost(),uri.getPort()<0?80:uri.getPort()),connectMs);
            socket.setSoTimeout(readMs);
            DefaultBHttpClientConnection connection=new DefaultBHttpClientConnection(8192,8192,
                    null,null,MessageConstraints.custom().setMaxHeaderCount(80).setMaxLineLength(8192).build(),
                    null,null,null,null);
            connection.bind(socket);
            String target=uri.toASCIIString().substring(origin.length());
            if (!target.startsWith("/") || target.startsWith("//")) throw new IOException();
            BasicHttpEntityEnclosingRequest request=new BasicHttpEntityEnclosingRequest(
                    body==null?"GET":"POST",target);
            request.setHeader("Host",uri.getRawAuthority());
            request.setHeader("Connection","close");
            for(int i=0;i<headers.length;i+=2) request.setHeader(headers[i],headers[i+1]);
            if(body!=null) {
                request.setHeader("Content-Type","application/json; charset=utf-8");
                request.setHeader("Content-Length",Integer.toString(body.length));
                request.setEntity(new ByteArrayEntity(body));
            }
            HttpResponse response=new HttpRequestExecutor().execute(request,connection,new BasicHttpContext());
            int code=response.getStatusLine().getStatusCode();
            HttpEntity entity=response.getEntity();
            return new MediaResponse(code,entity==null ? 0 : entity.getContentLength(),
                    entity==null ? null : entity.getContent(),socket,
                    response.containsHeader("ETag")?response.getFirstHeader("ETag").getValue():null,
                    response.containsHeader("Last-Modified")?response.getFirstHeader("Last-Modified").getValue():null);
        } catch (Exception failed) {
            socket.close();
            throw new IOException();
        }
    }

    @Override public void close() throws IOException { connection.close(); }
}
