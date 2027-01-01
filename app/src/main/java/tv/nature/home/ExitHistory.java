package tv.nature.home;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Only the main launcher process is admitted by ProcessExitReader. Insertion order,
 * not wall clock order, defines consecutive launches. */
final class ExitHistory {
    enum Role {
        MAIN("main");
        final String label;
        Role(String label) { this.label=label; }

        static Role identify(String packageName,int uid,String process,int owner,int actualUid) {
            return packageName.equals(process) && owner==uid && actualUid==uid ? MAIN : null;
        }
    }

    private static final int LIMIT=8;
    private static final long MAX_TIME=253402300799999L;
    private static final Pattern ID=Pattern.compile("[0-9a-f]{16}");
    private static final Pattern VERSION=Pattern.compile("[0-9]{1,6}(?:\\.[0-9]{1,6}){0,2}");
    private final List<Start> starts=new ArrayList<>();
    private final List<Event> exits=new ArrayList<>();

    static final class Start {
        final String sid,version;
        final long wall,elapsed;
        final int offsetMinutes,pid,code,api;

        Start(String sid,long wall,long elapsed,int offsetMinutes,int pid,String version,int code,int api) {
            this.sid=sid;
            this.wall=wall;
            this.elapsed=elapsed;
            this.offsetMinutes=offsetMinutes;
            this.pid=pid;
            this.version=version;
            this.code=code;
            this.api=api;
        }

        boolean valid() {
            return sid!=null && ID.matcher(sid).matches() && wall>0 && wall<=MAX_TIME
                    && elapsed>=0 && elapsed<=MAX_TIME && offsetMinutes>=-1080 && offsetMinutes<=1080
                    && pid>0 && code>0 && api>=26 && api<=1000 && version!=null && VERSION.matcher(version).matches();
        }
    }

    static final class Event {
        final String sid;
        final int code,pid,reason,status,importance;
        final long ended,pssKb,rssKb;
        final Boolean lmkSupported;
        final List<String> trace;

        Event(String sid,int code,int pid,long ended,int reason,int status,int importance,long pssKb,long rssKb,Boolean lmkSupported) {
            this(sid,code,pid,ended,reason,status,importance,pssKb,rssKb,lmkSupported,Collections.emptyList());
        }

        Event(String sid,int code,int pid,long ended,int reason,int status,int importance,long pssKb,long rssKb,
              Boolean lmkSupported,List<String> trace) {
            this.sid=sid;
            this.code=code;
            this.pid=pid;
            this.ended=ended;
            this.reason=reason;
            this.status=status;
            this.importance=importance;
            this.pssKb=pssKb;
            this.rssKb=rssKb;
            this.lmkSupported=lmkSupported;
            this.trace=reason==android.app.ApplicationExitInfo.REASON_ANR ? AnrTrace.safe(trace) : Collections.emptyList();
        }

        // -1 marks a present but unreadable process summary. It cannot authorize a PID match.
        boolean valid() {
            return (sid==null ? code==0 || code==-1 : ID.matcher(sid).matches() && code>0)
                    && pid>0 && ended>0 && ended<=MAX_TIME && reason>=0 && importance>=0 && importance<=10000
                    && pssKb>=0 && pssKb<=1L<<40 && rssKb>=0 && rssKb<=1L<<40;
        }
    }

    void start(Start s) {
        if (s==null || !s.valid()) return;
        for (Start old : starts) if (s.sid.equals(old.sid)) return;
        starts.add(s);
        if (starts.size()>LIMIT) starts.remove(0);
    }

    Set<String> sids() {
        Set<String> result=new LinkedHashSet<>();
        for (Start s : starts) result.add(s.sid);
        return result;
    }

    void events(List<Event> batch) {
        for (Event next:batch) {
            if (next==null || !next.valid()) continue;
            boolean found=false;
            for (int i=0;i<exits.size();i++) {
                Event old=exits.get(i);
                if (old.pid!=next.pid || old.ended!=next.ended) continue;
                if (old.sid!=null && next.sid!=null && !old.sid.equals(next.sid)) continue;
                // A later poll can refine the reason even if its summary is no longer present.
                boolean keepId=next.sid==null && (old.sid!=null || old.code==-1);
                if (keepId || (next.trace.isEmpty() && !old.trace.isEmpty())) {
                    next=new Event(keepId?old.sid:next.sid,keepId?old.code:next.code,next.pid,next.ended,next.reason,next.status,
                            next.importance,next.pssKb,next.rssKb,next.lmkSupported,next.trace.isEmpty()?old.trace:next.trace);
                }
                exits.set(i,next);
                found=true;
                break;
            }
            if (!found) exits.add(next);
        }
        exits.sort((a,b)->Long.compare(b.ended,a.ended));
        if (exits.size()>LIMIT) exits.subList(LIMIT,exits.size()).clear();
    }

    static boolean stableClock(Start a,Start b) {
        return b.elapsed>=a.elapsed && b.wall>a.wall
                && Math.abs((b.wall-a.wall)-(b.elapsed-a.elapsed))<=2000;
    }

    private int candidate(Event e) {
        int result=-1;
        for (int i=0;i+1<starts.size();i++) {
            Start a=starts.get(i), b=starts.get(i+1);
            if (e.pid!=a.pid || e.ended<a.wall || e.ended>=b.wall) continue;
            if (e.sid!=null) {
                if (a.sid.equals(e.sid) && a.code==e.code) return i;
                continue;
            }
            if (result>=0 || e.code!=0 || !stableClock(a,b)) return -1;
            result=i;
        }
        return result;
    }

    private Event[] matches() {
        Event[] mapped=new Event[starts.size()];
        int[] rank=new int[starts.size()];
        for (Event event:exits) {
            int index=candidate(event);
            if (index<0) continue;
            int strength=event.sid==null?1:2;
            if (strength>=rank[index]) {
                // A single launch cannot end twice. A conflicting pair stays unlinked.
                mapped[index]=strength==rank[index]?null:event;
                rank[index]=strength;
            }
        }
        return mapped;
    }

    boolean waiting() {
        Event[] matched=matches();
        for (int i=0;i+1<starts.size();i++) if (matched[i]==null) return true;
        return false;
    }

    long endTime(String sid) {
        Event[] matched=matches();
        for (int i=0;i<matched.length;i++)
            if (matched[i]!=null && starts.get(i).sid.equals(sid)) return matched[i].ended;
        return 0;
    }

    List<String> blocks(String status,Map<String,String> crashes,Map<String,String> contexts) {
        List<String> out=new ArrayList<>();
        Event[] matches=matches();
        List<Event> unlinked=new ArrayList<>(exits);
        for (Event match:matches) if (match!=null) unlinked.remove(match);
        int current=starts.size()-1;
        for (int i=current-1;i>=0;i--) {
            Start start=starts.get(i);
            String linkStatus=status;
            if (matches[i]==null && !unlinked.isEmpty()) linkStatus="ambiguous";
            out.add(ExitClassifier.block(start,starts.get(i+1),matches[i],linkStatus,
                    crashes.get(start.sid),contexts.get(start.sid)));
        }
        Set<String> known=sids();
        for (Event e:unlinked)
            out.add(ExitClassifier.block(null,null,e,"ambiguous",null,null)
                    +(known.contains(e.sid)?ExitClassifier.discrepancy(e.sid):""));
        if (current>=0) {
            Start active=starts.get(current);
            out.add(Math.min(1,out.size()),ExitClassifier.current(active,status,contexts.get(active.sid),out.isEmpty()));
        }
        return out;
    }

    JSONObject json() throws JSONException {
        JSONArray runs=new JSONArray(), events=new JSONArray();
        for (Start s:starts)
            runs.put(new JSONArray().put(s.sid).put(s.wall).put(s.elapsed).put(s.offsetMinutes)
                    .put(s.pid).put(s.version).put(s.code).put(s.api));
        for (Event e:exits) {
            JSONArray row=new JSONArray().put(e.sid==null?"":e.sid).put(e.code).put(e.pid).put(e.ended)
                    .put(e.reason).put(e.status).put(e.importance).put(e.pssKb).put(e.rssKb)
                    .put(e.lmkSupported==null?-1:e.lmkSupported?1:0);
            if (!e.trace.isEmpty()) row.put(new JSONArray(e.trace));
            events.put(row);
        }
        return new JSONObject().put("v",1).put("proc",Role.MAIN.label).put("starts",runs).put("events",events);
    }

    private static long number(JSONArray row,int i) {
        Object value=row.opt(i);
        if (!(value instanceof Long || value instanceof Integer)) throw new IllegalArgumentException();
        return ((Number)value).longValue();
    }

    private static int integer(JSONArray row,int i) {
        return Math.toIntExact(number(row,i));
    }

    static ExitHistory parse(JSONObject data) {
        ExitHistory history=new ExitHistory();
        if (data==null || !Integer.valueOf(1).equals(data.opt("v")) || !Role.MAIN.label.equals(data.opt("proc"))) return history;
        JSONArray runs=data.optJSONArray("starts"), events=data.optJSONArray("events");
        if (runs!=null) for (int i=0;i<Math.min(16,runs.length());i++) {
            JSONArray a=runs.optJSONArray(i);
            if (a==null || a.length()!=8 || !(a.opt(0) instanceof String sid) || !(a.opt(5) instanceof String version)) continue;
            try {
                history.start(new Start(sid,number(a,1),number(a,2),integer(a,3),integer(a,4),version,integer(a,6),integer(a,7)));
            } catch (IllegalArgumentException | ArithmeticException ignored) { }
        }
        if (events!=null) for (int i=0;i<Math.min(16,events.length());i++) {
            JSONArray a=events.optJSONArray(i);
            if (a==null || (a.length()!=10 && a.length()!=11) || !(a.opt(0) instanceof String sid)) continue;
            try {
                int lmk=integer(a,9);
                if (lmk < -1 || lmk>1) continue;
                JSONArray frames=a.optJSONArray(10);
                List<String> trace=new ArrayList<>();
                if (frames!=null) for (int j=0;j<Math.min(AnrTrace.FRAMES,frames.length());j++)
                    if (frames.opt(j) instanceof String line) trace.add(line);
                history.events(Collections.singletonList(new Event(sid.isEmpty()?null:sid,integer(a,1),integer(a,2),
                        number(a,3),integer(a,4),integer(a,5),integer(a,6),number(a,7),number(a,8),lmk<0?null:lmk==1,trace)));
            } catch (IllegalArgumentException | ArithmeticException ignored) { }
        }
        return history;
    }
}
