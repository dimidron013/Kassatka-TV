package tv.nature.home;

import java.util.ArrayDeque;
import java.util.EnumMap;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Only fixed fields and bounded numbers survive a round trip through local storage. */
final class ExitTrail {
    private static final String ROLE="(?:launcher|other|unavailable)";
    private static final String BUTTONS="(?:connected|disabled|disconnected|unknown)";
    private static final String SCREEN="(?:home|catalog|settings|iptv|iptv_player|resume|screensaver|diagnostics|other)";
    private static final String ACTION="(?:catalog|settings|launch|home|channel|player)";
    private static final String MS="[0-9]{1,13}";

    enum Key {
        ui("screen="+SCREEN+" state=(?:resumed|paused|stopped|destroyed) homeVisible=(?:true|false)"),
        action("action="+ACTION+" phase=(?:begin|end|cancel|error) startMs="+MS+
                "(?: durationMs="+MS+")?(?: result=(?:sent|failed))?"),
        home("role="+ROLE+" resolved="+ROLE+" buttons="+BUTTONS),
        service("service="+BUTTONS), stock("stockHome=appeared"), returned("homeWindow=focused"),
        power("power=(?:wake|sleep)"),
        player("iptv=(?:prepare|playing|buffering|retry|stop|error) output=(?:surface|texture) frame=(?:true|false)"+
                " http=(?:0|[1-5][0-9]{2}) errorCode=[0-9]{1,5}"),
        trim("trim=[0-9]{1,3}"), low("lowMemoryCallback=true"),
        heap("heapBytes=[0-9]{1,18} maxBytes=[0-9]{1,18}"),
        ram("availBytes=[0-9]{1,18} thresholdBytes=[0-9]{1,18} lowMemory=(?:true|false)"),
        background("bgSamples=[0-9]{1,10} pssKb=[0-9]{1,10} peakPssKb=[0-9]{1,10} minAvailMb=[0-9]{1,10}"),
        remote("remoteSamples=[0-9]{1,10} maxQueueMs="+MS+" maxHandleMs="+MS+" slow=[0-9]{1,10}"),
        slowKey("remoteDelay queueMs="+MS+" handleMs="+MS),
        stall("ui=(?:warning|extended|recovered) delayMs="+MS+" action=(?:"+ACTION+"|unknown) phase=(?:begin|end|error|cancel|unknown)"),
        late("latePulseMs="+MS);
        final String pattern;
        private volatile Pattern compiled;
        Key(String pattern) { this.pattern=pattern; }
        boolean valid(String value) {
            if (value.length()>135) return false;
            if (compiled==null) compiled=Pattern.compile(pattern);
            return compiled.matcher(value).matches();
        }
    }

    private static final class Entry {
        final Key key;
        final long time;
        final String value;
        Entry(Key key,long time,String value) {this.key=key;this.time=time;this.value=value;}
        JSONArray row() { return new JSONArray().put(key.name()).put(time).put(value); }
    }

    private final EnumMap<Key,Entry> latest=new EnumMap<>(Key.class);
    private final ArrayDeque<Entry> events=new ArrayDeque<>();
    private String[] frames={};

    synchronized boolean put(Key key,long time,String value) {
        Entry old=latest.get(key);
        if (old!=null && old.value.equals(value) && (time==old.time || key==Key.ui || key==Key.player)) return false;
        Entry entry=new Entry(key,time,value);
        latest.put(key,entry);
        if (key==Key.heap || key==Key.ram || key==Key.background || key==Key.remote) return true;
        if (!events.isEmpty() && events.getLast().value.equals(value)) events.removeLast();
        if (events.size()>=12) events.removeFirst();
        events.addLast(entry);
        return true;
    }

    synchronized void frames(String[] stack) {frames=stack;}

    JSONObject snapshot() throws JSONException {
        Entry[] state,tail;
        String[] stack;
        synchronized(this) {
            state=latest.values().toArray(new Entry[0]);
            tail=events.toArray(new Entry[0]);
            stack=frames;
        }
        JSONArray values=new JSONArray(),history=new JSONArray(),main=new JSONArray();
        for (Entry entry:state) if (entry.key.valid(entry.value)) values.put(entry.row());
        for (Entry entry:tail) if (entry.key.valid(entry.value)) history.put(entry.row());
        JSONObject snapshot=new JSONObject().put("state",values).put("tail",history).put("main",main);
        // Under pressure prefer the latest measurements and stack to older transitions.
        int budget=4400-snapshot.toString().getBytes(StandardCharsets.UTF_8).length;
        int reserve=Math.min(8,stack.length)*170;
        while (budget<reserve && history.length()>0) {
            Object removed=history.remove(0);
            budget+=removed.toString().getBytes(StandardCharsets.UTF_8).length;
        }
        if (stack.length>0) {
            for (String line:stack) {
                if (main.length()==8) break;
                if (line.length()>165 || !ExitCrash.safeFrame(line)) continue;
                budget-=JSONObject.quote(line).getBytes(StandardCharsets.UTF_8).length+1;
                if (budget<0) break;
                main.put(line);
            }
        }
        return snapshot;
    }

    static String render(JSONObject data,long endTime) {
        return render(data,endTime,null);
    }

    static String render(JSONObject data,long endTime,String sid) {
        if (data==null) return "";
        String identity=sid==null?"":"sid="+sid+" ";
        StringBuilder text=new StringBuilder();
        renderRows(text,data.optJSONArray("state"),endTime,true,identity);
        renderRows(text,data.optJSONArray("tail"),endTime,false,identity);
        JSONArray stack=data.optJSONArray("main");
        if (stack!=null) for (int i=0;i<Math.min(8,stack.length());i++) {
            String frame=stack.optString(i,"");
            if (frame.length()<=165 && ExitCrash.safeFrame(frame))
                text.append("ExitMain ").append(identity).append(frame).append('\n');
        }
        return text.toString();
    }

    private static void renderRows(StringBuilder text,JSONArray rows,long endTime,boolean state,String identity) {
        if (rows==null) return;
        int n=Math.min(rows.length(),state?Key.values().length:12);
        for (int i=0;i<n;i++) {
            JSONArray row=rows.optJSONArray(i);
            if (row==null || row.length()!=3) continue;
            Key key;
            try { key=Key.valueOf(row.optString(0,"")); }
            catch (IllegalArgumentException invalid) { continue; }
            if (!(row.opt(1) instanceof Long || row.opt(1) instanceof Integer)) continue;
            long at=row.optLong(1,-1);
            String value=row.optString(2,"");
            if (at<=0 || at>9999999999999L || !key.valid(value)) continue;
            text.append(state?"ExitCtx ":"ExitEvent ").append(identity).append("atMs=").append(at).append(' ').append(value);
            if (state) text.append(" ageMs=").append(endTime>=at?Long.toString(endTime-at):"unknown");
            text.append('\n');
        }
    }
}
