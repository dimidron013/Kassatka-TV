package tv.nature.home;

import android.os.Looper;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** A small, independent marker survives both log rotation and a blocked history reader. */
final class ExitCrash {
    static final int LIMIT=1900;
    private static final String SPACE="(?:tv\\.nature\\.home|java|javax|android|androidx|dalvik|libcore|kotlin|kotlinx|com\\.android|com\\.google\\.android|org\\.json|org\\.apache\\.http)";
    private static final Pattern TYPE=Pattern.compile(SPACE+"(?:\\.[a-zA-Z_$][a-zA-Z0-9_$]*)+");
    private static final Pattern FRAME=Pattern.compile("("+SPACE+"(?:\\.[a-zA-Z_$][a-zA-Z0-9_$]*)+)\\.(?:[a-zA-Z_$][a-zA-Z0-9_$]*|<init>|<clinit>)\\((?:([a-zA-Z_$][a-zA-Z0-9_$]*)\\.java(?::[0-9]{1,10})?|Unknown Source|Native Method)\\)");
    final ExitHistory.Start start;
    final String type,thread;
    final long time;
    final List<String> trace=new ArrayList<>();

    private ExitCrash(ExitHistory.Start start,long time,String type,String thread) {
        this.start=start;
        this.time=time;
        this.type=type;
        this.thread=thread;
    }

    static String type(Throwable failure) {
        if (failure instanceof OutOfMemoryError) return "java.lang.OutOfMemoryError";
        String name=failure.getClass().getName();
        return validType(name) ? name : "unknown";
    }

    private static String source(String cls) {
        String simple=cls.substring(cls.lastIndexOf('.')+1);
        int nested=simple.indexOf('$');
        return nested>0?simple.substring(0,nested):simple;
    }

    static String frame(StackTraceElement element) {
        if (element==null) return "";
        String cls=element.getClassName();
        if (cls.length()>120 || !TYPE.matcher(cls).matches()) return "";
        int n=element.getLineNumber();
        // Never export a file name supplied by an exception or an external module.
        String location=element.isNativeMethod()?"Native Method":n>0?source(cls)+".java:"+n:"Unknown Source";
        String text=cls+"."+element.getMethodName()+"("+location+")";
        return safeFrame(text)?text:"";
    }

    static boolean safeFrame(String text) {
        if (text==null || text.length()>170) return false;
        java.util.regex.Matcher m=FRAME.matcher(text);
        return m.matches() && (m.group(2)==null || source(m.group(1)).equals(m.group(2)));
    }

    static ExitCrash capture(ExitHistory.Start start,Thread thread,Throwable error,long now) {
        Looper main=Looper.getMainLooper();
        String group=thread==null || main==null?"unknown":thread==main.getThread()?"main":"worker";
        ExitCrash crash=new ExitCrash(start,now,type(error),group);
        if (error instanceof OutOfMemoryError) return crash;
        try {
            for (int depth=0; depth<4 && error!=null; depth++,error=error.getCause()) {
                if (depth>0) crash.trace.add("Caused by "+type(error));
                StackTraceElement[] frames=error.getStackTrace();
                String first=null;
                for (int i=0;i<Math.min(96,frames.length);i++) {
                    if (frames[i]!=null && frames[i].getClassName().startsWith("tv.nature.home.")) {
                        String value=frame(frames[i]);
                        if (!value.isEmpty()) { first="  at "+value;break; }
                    }
                }
                int pos=crash.trace.size();
                for(int i=0;i<Math.min(20,frames.length);i++) {
                    String value=frame(frames[i]);
                    if (!value.isEmpty()) crash.trace.add("  at "+value);
                }
                if (first!=null && !crash.trace.subList(pos,crash.trace.size()).contains(first)) {
                    if(crash.trace.size()-pos==20)crash.trace.remove(crash.trace.size()-1);
                    crash.trace.add(first);
                }
            }
        } catch (Throwable ignored) { /* A broken Throwable must not prevent the marker. */ }
        return crash;
    }

    String header() {
        return "CRASH "+start.version+" SDK="+start.api+" "+type+" sid="+start.sid+" thread="+thread;
    }

    String render() {
        StringBuilder text=new StringBuilder(header()).append(" at=").append(Instant.ofEpochMilli(time));
        for (String line:trace) text.append('\n').append(line);
        return text.toString();
    }

    void write(File dir) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) throw new IOException();
        File file=new File(dir,"java-"+start.sid);
        try(FileOutputStream out=new FileOutputStream(file)){
            String header=start.sid+" "+start.wall+" "+start.elapsed+" "+start.offsetMinutes+" "+start.pid
                    +" "+start.version+" "+start.code+" "+start.api+" "+time+" "+thread+" "+type+"\n";
            out.write(header.getBytes(StandardCharsets.US_ASCII));
            if (trace.isEmpty()) return;
            int remaining=LIMIT-header.length();
            // Reserve room for the first application frame and nested exceptions before
            // filling the marker with platform frames. Preserve the actual stack order.
            int reserved=0;
            boolean found=false;
            boolean[] keep=new boolean[trace.size()];
            for(int i=0;i<trace.size();i++) {
                String s=trace.get(i);
                boolean app=s.startsWith("  at tv.nature.home.");
                if (s.startsWith("Caused by ") || (app && !found) || i==0) {
                    keep[i]=true;
                    reserved+=s.length()+1;
                }
                found|=app;
            }
            for(int i=0;i<trace.size();i++) {
                String s=trace.get(i);
                int size=s.length()+1;
                if (keep[i]) reserved-=size;
                if (size+reserved>remaining) continue;
                out.write((s+"\n").getBytes(StandardCharsets.US_ASCII));
                remaining-=size;
            }
        }
    }

    static ExitCrash parse(String text,String sid) {
        try {
            if(text.length()>LIMIT || !text.contains("\n")) return null;
            String[] lines=text.split("\n");
            String[] a=lines[0].split(" ");
            if(a.length!=11 || !a[0].equals(sid) || !a[9].matches("main|worker|unknown")
                    || !validType(a[10])) return null;
            ExitHistory.Start start=new ExitHistory.Start(a[0],Long.parseLong(a[1]),Long.parseLong(a[2]),
                    Integer.parseInt(a[3]),Integer.parseInt(a[4]),a[5],Integer.parseInt(a[6]),Integer.parseInt(a[7]));
            long time=Long.parseLong(a[8]);
            if(!start.valid() || time<=0 || time>253402300799999L) return null;
            ExitCrash crash=new ExitCrash(start,time,a[10],a[9]);
            for(int i=1;i<Math.min(lines.length,84);i++) {
                String line=lines[i];
                if (line.startsWith("  at ") && safeFrame(line.substring(5))
                        || line.startsWith("Caused by ") && validType(line.substring(10))) crash.trace.add(line);
            }
            return crash;
        } catch (IllegalArgumentException | IndexOutOfBoundsException ignored) {return null;}
    }

    static boolean validType(String value) {
        return value.length()<=90 && (TYPE.matcher(value).matches() || value.equals("unknown"));
    }
}
