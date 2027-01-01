package tv.nature.home;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import android.os.Process;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** API 30 references stay in the nested class, including the signatures using ApplicationExitInfo. */
final class ProcessExitReader {
    private ProcessExitReader() { }

    static List<ExitHistory.Event> read(Context context, ExitHistory.Start start) {
        if (Build.VERSION.SDK_INT<30) return Collections.emptyList();
        return Api30.read(context,start);
    }

    @androidx.annotation.RequiresApi(30)
    static final class Api30 {
        private static final AtomicBoolean sent=new AtomicBoolean();
        private static final Pattern SUMMARY=Pattern.compile("ktv1:([a-f0-9]{16}):([1-9][0-9]{0,9}):start");

        static byte[] summary(ExitHistory.Start start) {
            return ("ktv1:"+start.sid+":"+start.code+":start").getBytes(StandardCharsets.US_ASCII);
        }

        static List<ExitHistory.Event> read(Context context, ExitHistory.Start start) {
            ActivityManager system=context.getSystemService(ActivityManager.class);
            if (system==null) throw new IllegalStateException();
            if (sent.compareAndSet(false,true)) {
                try { system.setProcessStateSummary(summary(start)); }
                catch (RuntimeException | LinkageError ignored) { }
            }
            List<ApplicationExitInfo> records=system.getHistoricalProcessExitReasons(context.getPackageName(),0,16);
            Boolean lmk=null;
            try { lmk=ActivityManager.isLowMemoryKillReportSupported(); }
            catch (RuntimeException | LinkageError ignored) { }
            List<ExitHistory.Event> result=new ArrayList<>();
            int uid=Process.myUid();
            for (int i=0;i<Math.min(16,records.size());i++) {
                try {
                    ExitHistory.Event event=from(records.get(i),context.getPackageName(),uid,lmk);
                    if (event!=null && event.valid()) result.add(event);
                } catch (RuntimeException ignored) {
                    // One damaged vendor record must not hide valid records in the same batch.
                }
            }
            return result;
        }

        static ExitHistory.Event from(ApplicationExitInfo info,String name,int uid,Boolean lmk) {
            if (info==null || ExitHistory.Role.identify(name,uid,info.getProcessName(),
                    info.getPackageUid(),info.getRealUid())!=ExitHistory.Role.MAIN) return null;
            byte[] data=info.getProcessStateSummary();
            String sid=null;
            int code=0;
            if (data!=null && data.length!=0) {
                code=-1;
                if (data.length<=128) {
                    Matcher parsed=SUMMARY.matcher(new String(data,StandardCharsets.US_ASCII));
                    if (parsed.matches()) {
                        long recorded=Long.parseLong(parsed.group(2));
                        if (recorded<=Integer.MAX_VALUE) {
                            code=(int)recorded;
                            sid=parsed.group(1);
                        }
                    }
                }
            }
            int reason=info.getReason();
            List<String> trace=Collections.emptyList();
            if (reason==ApplicationExitInfo.REASON_ANR) {
                try {
                    trace=AnrTrace.read(info.getTraceInputStream(),name,info.getPid());
                } catch (java.io.IOException | RuntimeException | LinkageError unavailable) {
                    // The system can evict a trace independently of the exit record.
                }
            }
            int status=reason==ApplicationExitInfo.REASON_EXIT_SELF || reason==ApplicationExitInfo.REASON_SIGNALED
                    ? info.getStatus() : 0;
            return new ExitHistory.Event(sid,code,info.getPid(),info.getTimestamp(),reason,status,
                    info.getImportance(),info.getPss(),info.getRss(),lmk,trace);
        }
    }
}
