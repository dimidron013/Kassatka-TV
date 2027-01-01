package tv.nature.home;

import static android.app.ApplicationExitInfo.*;

import java.time.Instant;
import java.util.Locale;

import tv.nature.home.ExitHistory.Event;
import tv.nature.home.ExitHistory.Start;

/** Localized conclusions are generated from enumerated fields, never from system descriptions. */
final class ExitClassifier {
    private ExitClassifier() { }

    static String reason(int code) {
        return switch (code) {
            case REASON_UNKNOWN -> "UNKNOWN";
            case REASON_EXIT_SELF -> "EXIT_SELF";
            case REASON_SIGNALED -> "SIGNALED";
            case REASON_LOW_MEMORY -> "LOW_MEMORY";
            case REASON_CRASH -> "CRASH";
            case REASON_CRASH_NATIVE -> "CRASH_NATIVE";
            case REASON_ANR -> "ANR";
            case REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE";
            case REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE";
            case REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE";
            case REASON_USER_REQUESTED -> "USER_REQUESTED";
            case REASON_USER_STOPPED -> "USER_STOPPED";
            case REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED";
            case REASON_OTHER -> "OTHER";
            case REASON_FREEZER -> "FREEZER";
            case REASON_PACKAGE_STATE_CHANGE -> "PACKAGE_STATE_CHANGE";
            case REASON_PACKAGE_UPDATED -> "PACKAGE_UPDATED";
            default -> "UNKNOWN";
        };
    }

    private static final int NONE=17;
    private static final int RESTART=18;
    private static final int LOCAL=19;
    private static final int OOM=20;
    private static final int UNLINKED=21;
    private static final int PROBABLE=22;
    private static final int EXACT=23;
    private static final int CONFLICT=24;
    private static final int UPDATE_HINT=25;
    private static final int MEMORY_HINT=26;
    private static final int NO_SAMPLE=27;
    private static final int UNAVAILABLE=28;
    private static final int PENDING=29;
    private static final int EMPTY=30;
    private static final int DENIED=31;
    private static final int ERROR=32;

    private static String text(int id) {
        return switch (id) {
            case 0 -> UiLanguage.text(R.string.proc_exit_unknown,"Android не уточнил причину завершения.");
            case 1 -> UiLanguage.text(R.string.proc_exit_exit_self,"Процесс завершился самостоятельно.");
            case 2 -> UiLanguage.text(R.string.proc_exit_signaled,"Процесс завершён сигналом %1$d. Источник сигнала не установлен.");
            case 3 -> UiLanguage.text(R.string.proc_exit_low_memory,"Android завершил процесс из-за нехватки памяти.");
            case 4 -> UiLanguage.text(R.string.proc_exit_crash,"Необработанное исключение Java.");
            case 5 -> UiLanguage.text(R.string.proc_exit_crash_native,"Нативный сбой процесса.");
            case 6 -> UiLanguage.text(R.string.proc_exit_anr,"Android завершил процесс из-за отсутствия ответа.");
            case 7 -> UiLanguage.text(R.string.proc_exit_initialization_failure,"Не удалось инициализировать процесс.");
            case 8 -> UiLanguage.text(R.string.proc_exit_permission_change,"Изменились разрешения приложения.");
            case 9 -> UiLanguage.text(R.string.proc_exit_excessive_resource_usage,"Android выявил чрезмерное использование ресурсов.");
            case 10 -> UiLanguage.text(R.string.proc_exit_user_requested,"Android сообщил об остановке по запросу пользователя.");
            case 11 -> UiLanguage.text(R.string.proc_exit_user_stopped,"Остановлен профиль пользователя.");
            case 12 -> UiLanguage.text(R.string.proc_exit_dependency_died,"Завершился процесс, от которого зависит лаунчер.");
            case 13 -> UiLanguage.text(R.string.proc_exit_other,"Android указал другую причину без уточнения.");
            case 14 -> UiLanguage.text(R.string.proc_exit_freezer,"Android завершил процесс при работе механизма заморозки.");
            case 15 -> UiLanguage.text(R.string.proc_exit_package_state_change,"Изменилось состояние пакета или компонента.");
            case 16 -> UiLanguage.text(R.string.proc_exit_package_updated,"Android обновил приложение.");
            case 17 -> UiLanguage.text(R.string.proc_exit_none,"Нет сведений о предыдущем завершении процесса.");
            case 18 -> UiLanguage.text(R.string.proc_exit_restart,"Обнаружен повторный запуск. Причина завершения предыдущего процесса неизвестна.");
            case 19 -> UiLanguage.text(R.string.proc_exit_local,"Лаунчер зарегистрировал необработанное исключение.");
            case 20 -> UiLanguage.text(R.string.proc_exit_oom,"Не удалось выделить память в приложении.");
            case 21 -> UiLanguage.text(R.string.proc_exit_unlinked,"Отдельная запись Android. Связь с запуском не установлена.");
            case 22 -> UiLanguage.text(R.string.proc_exit_probable,"Связь с запуском вероятна.");
            case 23 -> UiLanguage.text(R.string.proc_exit_exact,"Запуск определён точно.");
            case 24 -> UiLanguage.text(R.string.proc_exit_conflict,"Сведения расходятся. Обе записи сохранены.");
            case 25 -> UiLanguage.text(R.string.proc_exit_update_hint,"На этой версии Android так могло отображаться и обновление приложения.");
            case 26 -> UiLanguage.text(R.string.proc_exit_memory_hint,"Нехватка памяти возможна, но не подтверждена.");
            case 27 -> UiLanguage.text(R.string.proc_exit_no_sample,"нет замера");
            case 28 -> UiLanguage.text(R.string.proc_exit_unavailable,"На этом Android история завершений недоступна.");
            case 29 -> UiLanguage.text(R.string.proc_exit_pending,"Ожидается ответ Android.");
            case 30 -> UiLanguage.text(R.string.proc_exit_empty,"Android не предоставил подходящей записи.");
            case 31 -> UiLanguage.text(R.string.proc_exit_denied,"Android запретил доступ к истории.");
            case 32 -> UiLanguage.text(R.string.proc_exit_error,"Не удалось прочитать историю Android.");
            default -> throw new IllegalArgumentException();
        };
    }

    private static String state(String status) {
        if (status==null) return "error";
        return switch (status) {
            case "pending","ok","empty","unsupported","denied","ambiguous" -> status;
            default -> "error";
        };
    }

    private static String unavailable(String status) {
        return text(switch (status) {
            case "pending" -> PENDING;
            case "unsupported" -> UNAVAILABLE;
            case "denied" -> DENIED;
            case "error" -> ERROR;
            default -> EMPTY;
        });
    }

    private static String time(long millis) {
        return Instant.ofEpochMilli(millis).toString();
    }

    private static String run(String name,Start s) {
        return name+" v=1 sid="+s.sid+" proc=main code="+s.code+" version="+s.version+" pid="+s.pid+" api="+s.api
                +" started="+time(s.wall)+" offsetMin="+s.offsetMinutes+" elapsedMs="+s.elapsed;
    }

    static String legacyRestart() {
        return text(RESTART)+"\nExitTime sid=unknown ended=unknown source=legacy\n";
    }

    static String current(Start active,String status,String context,boolean first) {
        StringBuilder block=new StringBuilder();
        if (first) block.append(text(NONE)).append('\n').append(unavailable(state(status))).append('\n');
        block.append(run("Current",active)).append(" history=").append(state(status)).append('\n');
        block.append("Report captured=").append(time(System.currentTimeMillis())).append('\n');
        if (context!=null) block.append(context).append('\n');
        return block.toString();
    }

    private static String sample(long kb) {
        return kb>0 ? Long.toString(kb) : text(NO_SAMPLE);
    }

    private static String signal(int number) {
        return switch (number) {
            case 4 -> "SIGILL";
            case 6 -> "SIGABRT";
            case 7 -> "SIGBUS";
            case 8 -> "SIGFPE";
            case 9 -> "SIGKILL";
            case 11 -> "SIGSEGV";
            case 15 -> "SIGTERM";
            default -> "unknown";
        };
    }

    private static void evidence(StringBuilder b,Event e,String sid,int api) {
        if (e.reason==REASON_SIGNALED) {
            b.append("ExitSignal sid=").append(sid).append(" signal=").append(e.status)
                    .append(" name=").append(signal(e.status)).append('\n');
            if (e.status==9 && Boolean.FALSE.equals(e.lmkSupported)) b.append(text(MEMORY_HINT)).append('\n');
        }
        if (e.reason==REASON_EXIT_SELF) b.append("ExitSelf sid=").append(sid).append(" exitCode=").append(e.status).append('\n');
        if (e.reason==REASON_USER_REQUESTED && api<34) b.append(text(UPDATE_HINT)).append('\n');
        b.append("ExitMem sid=").append(sid).append(" sample=last pssKb=").append(sample(e.pssKb))
                .append(" rssKb=").append(sample(e.rssKb)).append(" importance=").append(e.importance)
                .append(" lmkSupported=").append(e.lmkSupported==null?"unknown":e.lmkSupported?"yes":"no").append('\n');
        if (e.reason==REASON_ANR) {
            b.append("ExitAnr sid=").append(sid).append(" mainFrames=").append(e.trace.size()).append('\n');
            for (String frame:e.trace)
                b.append("ExitAnrMain sid=").append(sid).append(' ').append(frame).append('\n');
        }
    }

    static String discrepancy(String sid) {
        return text(CONFLICT)+"\nExitConflict sid="+sid+" conflict=true\n";
    }

    static String block(Start start,Start next,Event os,String status,String crash,String context) {
        boolean unlinked=start==null;
        boolean java=crash!=null && !crash.isEmpty();
        boolean oom=java && crash.contains("java.lang.OutOfMemoryError");
        String link=unlinked?"unlinked":os==null?(java?"exact":"unlinked"):os.sid==null?"probable":"exact";
        String source=os==null?(java?"java":"unknown"):(java?"os+java":"os");
        String cause=os==null?(java?(oom?"JAVA_OOM":"JAVA_EXCEPTION"):"UNKNOWN"):reason(os.reason);
        boolean conflict=java && os!=null && !"CRASH".equals(cause);
        String sid=unlinked?(os.sid==null?"unknown":os.sid):start.sid;
        String version=unlinked?"unknown":start.version;
        String code=unlinked?(os.code<=0?"unknown":Integer.toString(os.code)):Integer.toString(start.code);
        String ended=os==null?"unknown":time(os.ended);
        StringBuilder b=new StringBuilder();
        if (unlinked) b.append(text(UNLINKED)).append('\n');
        else if ("probable".equals(link)) b.append(text(PROBABLE)).append('\n');
        if (os!=null) {
            String summary=text("UNKNOWN".equals(cause)?0:os.reason);
            if (os.reason==REASON_SIGNALED) summary=String.format(Locale.ROOT,summary,os.status);
            b.append(ended).append(" · ").append(summary).append('\n');
        } else {
            b.append(text(oom?OOM:java?LOCAL:RESTART)).append('\n');
        }
        if ("exact".equals(link)) b.append(text(EXACT)).append('\n');
        if (conflict) b.append(text(CONFLICT)).append('\n');
        if (oom && os!=null) b.append(text(OOM)).append('\n');
        if (os==null) b.append(unavailable(state(status))).append('\n');
        b.append("Exit v=1 sid=").append(sid).append(" proc=main code=").append(code)
                .append(" pid=").append(unlinked?os.pid:start.pid).append(" match=").append(link)
                .append(" source=").append(source).append(" reason=").append(cause)
                .append(" raw=").append(os==null?"unknown":Integer.toString(os.reason))
                .append(" version=").append(version).append(" history=").append(state(status));
        if (conflict) b.append(" conflict=true");
        b.append("\nExitTime sid=").append(sid).append(" ended=").append(ended);
        if (!unlinked) {
            b.append(" nextStart=").append(time(next.wall));
            if (os!=null && ExitHistory.stableClock(start,next)) b.append(" gapMs=").append(next.wall-os.ended);
            if (start.code!=next.code) b.append(" nextCode=").append(next.code);
        }
        b.append('\n');
        if (!unlinked) b.append(run("Started",start)).append('\n');
        if (os!=null) evidence(b,os,sid,unlinked?0:start.api);
        if (java) b.append(crash).append('\n');
        if (context!=null) b.append(context).append('\n');
        return b.toString();
    }
}
