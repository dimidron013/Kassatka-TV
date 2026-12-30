package tv.nature.home;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import tv.nature.home.ExitHistory.Event;
import tv.nature.home.ExitHistory.Start;

public class ExitHistoryTest {
    private static final long TIME=1735689600000L;
    private static final String A="0123456789abcdef", B="1111111111111111", C="aaaaaaaaaaaaaaaa";
    private static final String CRASH="CRASH 4.22 SDK=34 java.lang.OutOfMemoryError sid="+A+" thread=main";
    private static final Map<String,String> NONE=Collections.emptyMap();
    private static final Start FIRST=new Start(A,TIME,5000,180,50,"4.22",210,33);
    private static final Start SECOND=new Start(B,TIME+1000,6000,180,50,"4.23",211,34);

    private static ExitHistory two() {
        ExitHistory h=new ExitHistory();
        h.start(FIRST);
        h.start(SECOND);
        return h;
    }

    private static Event exit(String sid,int code,int offset,int reason) {
        return new Event(sid,code,50,TIME+offset,reason,9,100,0,1234,false);
    }

    private static String report(ExitHistory h) {
        return String.join("\n",h.blocks("ok",NONE,NONE));
    }

    @Test public void initialStartAndActivityRecreationDoNotFabricateDeath() {
        ExitHistory h=new ExitHistory();
        h.start(FIRST);
        h.start(FIRST);
        String first=String.join("",h.blocks("unsupported",NONE,Collections.singletonMap(A,"Screen fore")));
        assertTrue(first.contains("Current v=1 sid="+A));
        assertTrue(first.contains("history=unsupported"));
        assertTrue(first.contains("Screen fore"));
        assertFalse(first.contains("Exit v="));
        assertFalse(h.waiting());
        h.events(Collections.singletonList(exit(null,0,-1,6)));
        assertTrue(h.blocks("ok",NONE,NONE).get(0).contains("match=unlinked source=os reason=ANR"));
        assertEquals(0,h.endTime(A));
    }

    @Test public void datesAndNumericBoundariesAreExplicitOnUpgradeWithNoLocalPredecessor() {
        ExitHistory h=new ExitHistory();
        h.start(new Start(B,0,1,0,52,"4.15",205,33));
        h.start(new Start(C,Long.MAX_VALUE,1000,0,53,"4.15",205,33));
        h.start(FIRST);
        assertEquals(1,h.sids().size());
        String first=h.blocks("empty",NONE,NONE).get(0);
        assertTrue(first.startsWith("Нет сведений о предыдущем завершении процесса."));
        assertFalse(first.contains("повторный запуск"));
        h.events(Arrays.asList(new Event(null,0,20,Long.MAX_VALUE,1,0,0,0,0,null),
                new Event(null,0,20,0L,1,0,0,0,0,null),exit(null,0,-1,2)));
        assertEquals(2,h.blocks("ok",NONE,NONE).size());
        String text=report(h);
        assertTrue(text.contains("ended=2024-12-31T23:59:59.999Z"));
        assertTrue(text.contains("match=unlinked source=os"));
        assertFalse(text.contains("gapMs="));
        assertFalse(text.contains("Нет сведений о предыдущем"));
    }

    @Test public void noEvidenceAndBadStatusAreHonest() {
        ExitHistory h=two();
        assertTrue(h.waiting());
        for (String status:Arrays.asList("pending","empty","error","denied","unsupported")) {
            String block=h.blocks(status,NONE,NONE).get(0);
            assertTrue(block.contains("source=unknown reason=UNKNOWN"));
            assertTrue(block.contains("history="+status));
            assertTrue(block.contains("ended=unknown"));
            assertFalse(block.contains("gapMs="));
        }
        assertFalse(h.blocks("secret",NONE,NONE).get(0).contains("secret"));
    }

    @Test public void everyOsReasonAndFutureValueSurviveWithoutMisreadingStatus() {
        String[] reasons={"UNKNOWN","EXIT_SELF","SIGNALED","LOW_MEMORY","CRASH","CRASH_NATIVE",
                "ANR","INITIALIZATION_FAILURE","PERMISSION_CHANGE","EXCESSIVE_RESOURCE_USAGE",
                "USER_REQUESTED","USER_STOPPED","DEPENDENCY_DIED","OTHER","FREEZER","PACKAGE_STATE_CHANGE",
                "PACKAGE_UPDATED"};
        for (int reason=0;reason<=reasons.length;reason++) {
            int raw=reason==reasons.length?999:reason;
            ExitHistory h=two();
            h.events(Collections.singletonList(exit(A,210,100,raw)));
            String text=report(h);
            String name=raw==999?"UNKNOWN":reasons[reason];
            assertTrue(text,text.contains("match=exact source=os reason="+name+" raw="+raw));
            assertTrue(text.contains("ended=2025-01-01T00:00:00.100Z"));
            assertTrue(text.contains("gapMs=900 nextCode=211"));
            assertTrue(text.contains("pssKb=нет замера rssKb=1234 importance=100 lmkSupported=no"));
            assertEquals(raw==1,text.contains("exitCode=9"));
            assertEquals(raw==2,text.contains("signal=9 name=SIGKILL"));
            assertEquals(raw==2,text.contains("Процесс завершён сигналом 9."));
            assertEquals(raw==2,text.contains("возможна, но не подтверждена"));
            assertEquals(raw==10,text.contains("обновление приложения"));
            for (String line:text.split("\n")) assertTrue(line,line.length()<=220);
        }
    }

    @Test public void javaAndOsBecomeOneEntryAndDisagreementsAreExplicit() {
        ExitHistory h=two();
        Map<String,String> crashes=Collections.singletonMap(A,CRASH);
        assertTrue(h.blocks("empty",crashes,NONE).get(0).contains("source=java reason=JAVA_OOM raw=unknown"));
        Map<String,String> simple=Collections.singletonMap(A,CRASH.replace("OutOfMemoryError","RuntimeException"));
        assertTrue(h.blocks("empty",simple,NONE).get(0).contains("source=java reason=JAVA_EXCEPTION"));
        for (int reason:new int[]{4,5,3}) {
            h.events(Collections.singletonList(exit(A,210,100,reason)));
            List<String> blocks=h.blocks("ok",crashes,Collections.singletonMap(A,"screen=home"));
            assertEquals(2,blocks.size());
            String text=blocks.get(0);
            assertTrue(text.contains("source=os+java"));
            assertTrue(text.contains("screen=home"));
            assertTrue(text.contains("Не удалось выделить память"));
            assertEquals(reason!=4,text.contains("conflict=true"));
            assertEquals(1,text.split("CRASH 4.22",-1).length-1);
        }
    }

    @Test public void delayedAndReorderedRecordsUpdateOneOutcomePerRunDespitePidReuse() {
        ExitHistory h=two();
        h.start(new Start(C,TIME+2000,7000,180,60,"4.23",211,34));
        Event previous=exit(B,211,1300,3);
        h.events(Arrays.asList(previous,previous));
        assertTrue(h.waiting());
        assertEquals(0,h.endTime(A));
        h.events(Arrays.asList(exit(A,210,50,0),previous,exit(null,0,50,6)));
        assertFalse(h.waiting());
        assertEquals(TIME+50,h.endTime(A));
        assertEquals(TIME+1300,h.endTime(B));
        List<String> blocks=h.blocks("ok",NONE,NONE);
        assertEquals(3,blocks.size());
        assertTrue(blocks.get(0).contains("sid="+B));
        assertTrue(blocks.get(1).contains("Current v=1 sid="+C));
        assertTrue(blocks.get(2).contains("match=exact source=os reason=ANR"));
    }

    @Test public void probableRequiresOneCandidateWithoutContradictionsOrClockChanges() {
        ExitHistory h=two();
        h.events(Collections.singletonList(exit(null,0,900,2)));
        assertTrue(report(h).contains("match=probable"));
        h.events(Collections.singletonList(exit(null,0,950,2)));
        assertEquals(0,h.endTime(A));
        assertFalse(report(h).contains("match=probable"));
        for (Event e:Arrays.asList(exit(null,-1,300,3),exit(A,211,100,4),exit(C,210,100,5),
                exit(A,210,-1,6),exit(A,210,1000,7),new Event(A,210,51,TIME+100,3,0,0,0,0,null))) {
            ExitHistory uncertain=two();
            uncertain.events(Collections.singletonList(e));
            assertEquals(0,uncertain.endTime(A));
            assertTrue(report(uncertain).contains("match=unlinked source=os"));
            assertEquals(A.equals(e.sid),report(uncertain).contains("conflict=true"));
        }
        for (long rebootOrDrift:new long[]{10,10000}) {
            ExitHistory unknown=new ExitHistory();
            unknown.start(FIRST);
            unknown.start(new Start(B,TIME+1000,rebootOrDrift,180,51,"4.23",211,33));
            unknown.events(Collections.singletonList(exit(null,0,100,3)));
            assertEquals(0,unknown.endTime(A));
            unknown.events(Collections.singletonList(exit(A,210,100,3)));
            assertEquals(TIME+100,unknown.endTime(A));
            assertFalse(report(unknown).contains("gapMs="));
        }
    }
}
