package tv.nature.home;

import android.content.Context;
import android.os.Build;
import org.json.JSONException;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.UUID;
import java.util.regex.Pattern;

/** One reviewed snapshot, one request ID, identical bytes on manual retry. */
final class DiagnosticReport {
    static final int MAX_LOG=96*1024, MAX_BODY=192*1024;
    private static String trimmed() { return (UiLanguage.text(R.string.ui_showing_recent_log_entries,"Показаны последние события журнала.") + "\n"); }
    private static final String NAME="[a-zA-Z_$][a-zA-Z0-9_$.]*";
    private static final Pattern TIMESTAMP=Pattern.compile("\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d ");
    // Accept only events produced by the launcher. Old user-defined HDMI labels stay local.
    private static final Pattern EVENT=Pattern.compile(
            "App started [0-9.]+ \\(\\d+\\), SDK=\\d+|Application launch unavailable"
            +"|Stock Home appeared: "+NAME+"|Home retry after Google TV"
            +"|Home state (?:startup|sleep|wake|settled) (?:default=(?:launcher|other|unavailable)"
            +"|role=(?:launcher|other|unavailable) resolved=(?:launcher|other|unavailable))"
            +" buttons=(?:connected|disabled|disconnected|unknown) key=(?:system|home|default|custom|unknown) visible=(?:true|false)"
            +"|Service disconnected"
            +"|Motion mode=(?:system|always|off) android=(?:true|false) scale=-?[0-9.]{1,12}"
            +"|UI stall delayMs=\\d+|Launch toPauseMs=\\d+"
            +"|Launch (?:home|catalog) path=(?:system|always|off|disabled) result=(?:(?:sent|failed) toIntentMs=\\d+ callMs=\\d+|cancelled elapsedMs=\\d+)"
            +"|Frames (?:jump|focus) fps=\\d+ intervals=\\d+ missed=\\d+ lost=\\d+"
            +"|IPTV (?:restart|reconnect|playlist|timeout|decoder|failed) output=(?:surface|texture) frame=(?:true|false) http=(?:0|[1-5][0-9]{2})"
            +"|Service connected; companion=(?:true|false); homePackages=\\d+"
            +"|Key code=-?\\d+ scan=-?\\d+|Button learned; code=-?\\d+; scan=-?\\d+"
            +"|Button learning (?:timed out|blocked; serviceEnabled=(?:true|false)); serviceConnected=(?:true|false)"
            +"|Home action changed: (?:Kassatka|system)"
            +"|Home request started|Home role fallback (?:missing|denied|error)"
            +"|Home request path=(?:check|role|settings) result=(?:already|confirmed|unconfirmed|interrupted)"
            +" callback=(?:none|ok|cancel|other|resume|closed|missing|denied|error) elapsedMs=\\d+"
            +" role=(?:launcher|other|unavailable) resolved=(?:launcher|other|unavailable)"
            +" buttons=(?:connected|disabled|disconnected|unknown) key=(?:system|home|default|custom|unknown)"
            +"|Screensaver started: (?:preview|wake|idle-(?:home|app) minutes=\\d{1,2})"
            +"|Screensaver skipped: (?:hdmi|home-only|unknown|panel|excluded|tv-input|playback|dream)"
            +"|HDMI (?:selected|list empty|ports visible: \\d+|overlay opened; ports=\\d+|port unavailable"
            +"|list unavailable|video unavailable, reason=-?\\d+|video available|connection failed)"
            +"|(?:App icon|HDMI tune|Weather request|Screensaver|Home|Wallpaper playback|Wallpaper import) failed: "+NAME
            +"|(?:Accessibility|TV) settings unavailable: "+NAME
            +"|Document picker unavailable; using local browser|Wallpaper playback error=-?\\d+/-?\\d+"
            +"|Wallpaper browser (?:usb=\\d+|permission denied|folder unavailable|picker empty)"
            +"|Scene (?:download|catalog|playback) (?:"+NAME+"|error=-?\\d+/-?\\d+)"
            +"|Update check (?:started (?:manual|auto) v[0-9.]+|no update|available \\d+|failed "+NAME+")"
            +"|Update (?:feed|feed-failed|selected|attempt|verified|failed|fallback) (?:s3|github)"
            +"|Update conflict \\d+"
            +"|CRASH [0-9.]+ SDK=\\d+ "+NAME+"|Caused by "+NAME
            +"|  at [\\w.$<>-]+\\((?:[\\w.$-]+(?::-?\\d+)?|Unknown Source|Native Method)\\)");
    final String header, log;
    final byte[] body;

    static DiagnosticReport capture(Context context) {
        String home=HomeStatus.home(context);
        String buttons=HomeStatus.buttons(context);
        return new DiagnosticReport(DiagnosticLog.read(context),home,buttons);
    }

    static String device(String s,int limit) {
        String text=s==null?"":s.replaceAll("[\\p{Cc}\\p{Cf}\\p{Cs}\\u2028\\u2029]"," ").trim();
        if (text.isEmpty()) return "Unknown";
        return text.substring(0,text.offsetByCodePoints(0,Math.min(limit,text.codePointCount(0,text.length()))));
    }

    private static String filter(String raw) {
        ArrayDeque<String> lines=new ArrayDeque<>();
        int count=0;
        boolean trimmed=false;
        for (String line:raw.split("\n")) {
            if (line.length()>220 || !TIMESTAMP.matcher(line).lookingAt()) continue;
            String event=line.substring(20);
            if (event.startsWith("HDMI selected: ")) event="HDMI selected";
            else if (event.startsWith("Service connected; manufacturer=")) {
                int pos=event.lastIndexOf("; companion=");
                String suffix=pos>0?event.substring(pos):"";
                event="Service connected"+(suffix.matches("; companion=(true|false); homePackages=\\d+")?suffix:"");
            } else if (!EVENT.matcher(event).matches() && !VolumeProbe.safe(event)
                    && !(event.startsWith("TV model=") && event.equals(MotionDiagnostics.device()))) continue;
            String clean=line.substring(0,20)+event+"\n";
            count+=clean.getBytes(StandardCharsets.UTF_8).length;
            lines.add(clean);
            while(count>MAX_LOG-128) {
                count-=lines.remove().getBytes(StandardCharsets.UTF_8).length;
                trimmed=true;
            }
        }
        return (trimmed?trimmed():"")+String.join("",lines);
    }

    DiagnosticReport(String raw,String home,String buttons) {
        String brand=device(Build.MANUFACTURER,80),model=device(Build.MODEL,80);
        String android=device(Build.VERSION.RELEASE,32);
        header=(UiLanguage.text(R.string.ui_kassatka_tv,"Кассатка-ТВ") + " ")+BuildConfig.VERSION_NAME+" ("+BuildConfig.VERSION_CODE+") · Android "
                +android+" / API "+Build.VERSION.SDK_INT+("\n" + UiLanguage.text(R.string.ui_tv,"ТВ:") + " ")+brand+" "+model
                +" · Home: "+("launcher".equals(home)?UiLanguage.text(R.string.ui_kassatka_tv,"Кассатка-ТВ"):"other".equals(home)?UiLanguage.text(R.string.ui_another_launcher,"другой лаунчер"):UiLanguage.text(R.string.ui_unavailable,"недоступно"))
                +("\n" + UiLanguage.text(R.string.ui_remote_service,"Служба кнопок:") + " ")+("connected".equals(buttons)?UiLanguage.text(R.string.ui_running,"работает"):
                "disabled".equals(buttons)?UiLanguage.text(R.string.ui_off,"выключена"):UiLanguage.text(R.string.ui_allowed_not_running,"разрешена, не запущена"));
        log=filter(raw);
        try {
            body=new JSONObject().put("schemaVersion",1).put("requestId",UUID.randomUUID().toString())
                    .put("appVersion",BuildConfig.VERSION_NAME).put("versionCode",BuildConfig.VERSION_CODE)
                    .put("manufacturer",brand).put("model",model).put("androidVersion",android)
                    .put("apiLevel",Build.VERSION.SDK_INT).put("home",home).put("buttons",buttons)
                    .put("log",log).toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }

    boolean sendable() {return !log.isEmpty() && body.length<=MAX_BODY;}
}
