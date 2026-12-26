package tv.nature.home;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import javax.net.ssl.HttpsURLConnection;

/** Both origins use the same schema. The GitHub asset URL is derived only from a checked version. */
final class UpdateFeed {
    static final String BASE="https://download.kassatka.online/Kassatka-TV/";
    // The release APK retains the original signer on Android 8. The root feed is for old clients only.
    static final String INDEX=BASE+"release/latest.json";
    static final String GITHUB="https://github.com/dimidron013/Kassatka-TV/releases/";
    static final String MIRROR=GITHUB+"latest/download/latest.json";
    private static final String CDN="https://release-assets.githubusercontent.com/github-production-release-asset/1511654933/";
    private static final String VERSION="[0-9]{1,5}(?:\\.[0-9]{1,5}){1,2}";
    static final int LIMIT=16384;
    static final long MAX_APK=160L*1024*1024;

    interface Transport { InputStream open(String url) throws IOException; }

    static final class Release {
        int code;
        long bytes;
        String name, url, sha, notes="";
        // Local routing information, never read from the network payload.
        boolean github;
        boolean sameAs(Release other) {
            return other!=null && code==other.code && bytes==other.bytes && name.equals(other.name)
                    && url.equals(other.url) && sha.equals(other.sha);
        }
    }

    static final class Invalid extends IOException {}

    private static void require(boolean valid) throws Invalid {
        if (!valid) throw new Invalid();
    }

    private static String key(JsonReader in, Set<String> seen) throws IOException {
        String key=in.nextName();
        require(seen.add(key));
        return key;
    }

    private static String string(JsonReader in) throws IOException {
        require(in.peek()==JsonToken.STRING);
        return in.nextString();
    }

    private static long number(JsonReader in) throws IOException {
        require(in.peek()==JsonToken.NUMBER);
        String digits=in.nextString();
        require(digits.matches("[1-9][0-9]{0,9}"));
        return Long.parseLong(digits);
    }

    private static Release release(JsonReader in) throws IOException {
        if (in.peek()==JsonToken.NULL) {
            in.nextNull();
            return null;
        }
        Release r=new Release();
        Set<String> keys=new HashSet<>();
        in.beginObject();
        while (in.hasNext()) {
            switch(key(in,keys)) {
                case "versionCode":
                    long code=number(in);
                    require(code<=2100000000L);
                    r.code=(int)code; break;
                case "versionName": r.name=string(in); break;
                case "apkUrl": r.url=string(in); break;
                case "sizeBytes": r.bytes=number(in); break;
                case "sha256": r.sha=string(in); break;
                case "notes": r.notes=string(in); break;
                default: throw new Invalid();
            }
        }
        in.endObject();
        require(r.code>0 && r.bytes>0 && r.bytes<=MAX_APK);
        require(r.name!=null && r.name.matches(VERSION));
        String stem="Kassatka-TV-"+r.name;
        require((BASE+stem+".apk").equals(r.url) || (BASE+stem+"/"+stem+".apk").equals(r.url));
        require(r.sha!=null && r.sha.matches("[0-9a-f]{64}"));
        require(r.notes.length()<=300 && !r.notes.matches("(?s).*[\\p{Cc}\\p{Cf}].*"));
        return r;
    }

    static Release parse(String json) throws Invalid {
        if (json==null || json.getBytes(StandardCharsets.UTF_8).length>LIMIT) throw new Invalid();
        try (JsonReader in=new JsonReader(new StringReader(json))) {
            Set<String> keys=new HashSet<>();
            Release release=null;
            in.beginObject();
            while (in.hasNext()) {
                switch(key(in,keys)) {
                    case "schemaVersion": require(number(in)==1); break;
                    case "channel": require("stable".equals(string(in))); break;
                    case "release": release=release(in); break;
                    default: throw new Invalid();
                }
            }
            in.endObject();
            require(keys.size()==3 && in.peek()==JsonToken.END_DOCUMENT);
            return release;
        } catch (IOException | RuntimeException bad) { throw new Invalid(); }
    }

    static String read(Transport transport) throws IOException {
        try (InputStream input=transport.open(INDEX)) {
            long start=android.os.SystemClock.elapsedRealtime();
            byte[] data=new byte[LIMIT+1];
            int length=0;
            while (length<=LIMIT) {
                int n=input.read(data,length,data.length-length);
                if (n<0) break;
                require(n>0);
                if (android.os.SystemClock.elapsedRealtime()-start>20000) throw new InterruptedIOException();
                length+=n;
            }
            require(length<=LIMIT);
            return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(data,0,length)).toString();
        }
    }

    static String mirrorApk(Release r) {
        return GITHUB+"download/v"+r.name+"/Kassatka-TV-"+r.name+".apk";
    }

    static boolean unavailable(IOException e) {
        return e instanceof java.net.UnknownHostException || e instanceof java.net.SocketException
                || e instanceof java.net.SocketTimeoutException || e instanceof EOFException
                || e instanceof Unavailable;
    }

    private static final class Unavailable extends IOException {}

    static boolean redirectAllowed(String from,String to) {
        if (to==null || to.length()>8192) return false;
        if (MIRROR.equals(from)) return to.startsWith(GITHUB)
                && to.substring(GITHUB.length()).matches("download/v"+VERSION+"/latest\\.json");
        return from.startsWith(GITHUB+"download/v") && to.startsWith(CDN)
                && to.substring(CDN.length()).matches("[0-9a-fA-F-]{36}\\?[^\\s#\\\\]+");
    }

    static InputStream https(String url) throws IOException {
        boolean index=INDEX.equals(url) || MIRROR.equals(url);
        require(index || (url.startsWith(BASE) && url.substring(BASE.length()).matches(
                "(?:Kassatka-TV-"+VERSION+"/)?Kassatka-TV-"+VERSION+"\\.apk"))
                || (url.startsWith(GITHUB) && url.substring(GITHUB.length()).matches(
                "download/v("+VERSION+")/Kassatka-TV-\\1\\.apk")));
        return open(url,index,2);
    }

    private static InputStream open(String url,boolean index,int hops) throws IOException {
        HttpsURLConnection http=(HttpsURLConnection)new URL(url).openConnection();
        try {
            http.setInstanceFollowRedirects(false);
            http.setUseCaches(false);
            http.setConnectTimeout(8000);
            http.setReadTimeout(12000);
            http.setRequestProperty("Accept-Encoding","identity");
            int status=http.getResponseCode();
            if (status==301 || status==302 || status==303 || status==307 || status==308) {
                String next=http.getHeaderField("Location");
                require(hops>0 && redirectAllowed(url,next));
                http.disconnect();
                return open(next,index,hops-1);
            }
            if (status==403 || status==404 || status==408 || status==429 || status>=500) throw new Unavailable();
            require(status==200);
            long len=http.getContentLengthLong();
            require(len<=(index?LIMIT:MAX_APK));
            return new FilterInputStream(http.getInputStream()) {
                @Override public void close() throws IOException {
                    try { super.close(); } finally { http.disconnect(); }
                }
            };
        } catch (IOException | RuntimeException failed) {
            http.disconnect();
            throw failed;
        }
    }
}
