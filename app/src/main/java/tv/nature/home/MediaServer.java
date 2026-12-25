package tv.nature.home;

import android.content.Context;
import android.content.pm.PackageManager;
import java.net.URI;
import java.util.Locale;

/** Per-TV settings. Neither the server address nor the session belongs in a settings export. */
enum MediaServer {
    EMBY("Emby", EmbyResume.CLIENT, 8096),
    TORR("TorrServer", LampaChannels.PACKAGE, 8090);

    final String label;
    private final String client;
    private final int defaultPort;

    MediaServer(String label, String client, int defaultPort) {
        this.label=label;
        this.client=client;
        this.defaultPort=defaultPort;
    }

    boolean available(Context c) {
        try { return c.getPackageManager().getApplicationInfo(client,0).enabled; }
        catch (PackageManager.NameNotFoundException | RuntimeException missing) { return false; }
    }

    String origin(Context c) {
        String value=c.getSharedPreferences("media_servers",Context.MODE_PRIVATE).getString(name(),"");
        return value.isEmpty() || !value.equals(normalize(value)) ? "" : value;
    }

    void save(Context c,String value) {
        if (!value.isEmpty() && !value.equals(normalize(value))) throw new IllegalArgumentException();
        c.getSharedPreferences("media_servers",Context.MODE_PRIVATE).edit().putString(name(),value).apply();
    }

    String normalize(String input) {
        String value=input.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty() || value.length()>512 || value.endsWith(":")) return null;
        boolean implicit=!value.contains("://");
        try {
            URI uri=URI.create(implicit ? "http://"+value : value);
            String host=uri.getHost();
            if (host==null || host.isEmpty() || uri.getRawUserInfo()!=null || uri.getRawQuery()!=null ||
                    uri.getRawFragment()!=null || uri.getRawAuthority().endsWith(":") ||
                    !(uri.getRawPath().isEmpty() || "/".equals(uri.getRawPath()))) return null;
            boolean local=privateIp(host);
            String scheme=implicit && !local ? "https" : uri.getScheme();
            if (!"https".equals(scheme) && !("http".equals(scheme) && local)) return null;
            int port=uri.getPort();
            if (port==0 || port>65535 || !uri.getRawAuthority().equals(host+(port<0?"":":"+port))) return null;
            if (implicit && local && port<0) port=defaultPort;
            return scheme+"://"+host+(port<0 || port==("https".equals(scheme)?443:80) ? "" : ":"+port);
        } catch (IllegalArgumentException invalid) { return null; }
    }

    // Plain HTTP is opt-in for a literal private or loopback IPv4 address only.
    static boolean privateIp(String host) {
        if (host==null) return false;
        String[] parts=host.split("\\.",-1);
        if (parts.length!=4) return false;
        for (String part:parts) {
            if (!part.matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(part)>255) return false;
        }
        int first=Integer.parseInt(parts[0]),second=Integer.parseInt(parts[1]);
        return first==10 || first==127 || (first==192 && second==168)
                || (first==172 && second>=16 && second<=31);
    }
}
