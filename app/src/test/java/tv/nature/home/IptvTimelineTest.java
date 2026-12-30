package tv.nature.home;

import org.junit.Test;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import tv.nature.home.IptvStore.Program;
import tv.nature.home.IptvTimeline.Slot;
import static org.junit.Assert.*;
import static tv.nature.home.IptvTimeline.*;

public class IptvTimelineTest {
    private static long at(String time){return Instant.parse(time).toEpochMilli();}
    private static final ZoneId BERLIN=ZoneId.of("Europe/Berlin");

    @Test public void repeatedHourAndShortDayAreLocalCalendarRanges(){
        long summer=at("2026-10-25T00:39:05Z"),winter=at("2026-10-25T01:39:05Z");
        assertEquals(at("2026-10-25T00:30:00Z"),new IptvTimeline(summer,BERLIN).start);
        assertEquals(at("2026-10-25T01:30:00Z"),new IptvTimeline(winter,BERLIN).start);
        assertArrayEquals(new long[]{at("2026-10-24T22:00:00Z"),at("2026-10-25T23:00:00Z")},
                range(TODAY,summer,BERLIN));
        assertArrayEquals(new long[]{at("2026-03-28T23:00:00Z"),at("2026-03-29T22:00:00Z")},
                range(TOMORROW,at("2026-03-28T13:00:00Z"),BERLIN));
        assertArrayEquals(new long[]{summer,summer+1},range(NOW,summer,BERLIN));
        assertArrayEquals(new long[]{0,Long.MAX_VALUE},range(ALL,summer,BERLIN));
    }

    @Test public void midnightGapsOverlapsWindowBoundsAndTinyInsertsRemainSelectable(){
        long now=at("2027-01-03T22:55:00Z"),after=at("2027-01-03T23:05:00Z");
        IptvTimeline t=new IptvTimeline(now,BERLIN);
        Program film=new Program("Film",now-HALF,after);
        Program ad=new Program("Insert",now+1,now+2);
        Program live=new Program("Live",after+HALF,after+WINDOW);
        List<Slot> list=t.slots(Arrays.asList(live,new Program("Broken",after,after-1),ad,film));
        assertEquals(5,list.size());
        assertSame(film,list.get(0).program);
        assertSame(ad,list.get(1).program);
        assertSame(film,list.get(2).program);
        assertNull(list.get(3).program);
        assertSame(live,list.get(4).program);
        assertTrue(list.get(0).contains(now));
        assertFalse(list.get(0).contains(now+1));
        assertTrue(list.get(1).contains(now+1));
        assertEquals(t.start,list.get(0).start);
        assertEquals(t.start+WINDOW,list.get(4).end);
        t.step(list.get(0),1,now,BERLIN);
        assertEquals(now+1,t.cursor);
        t.step(list.get(2),1,now,BERLIN);
        assertEquals(after,t.cursor);
        t.step(list.get(3),-1,now,BERLIN);
        assertEquals(after-1,t.cursor);
        long start=t.start;
        t.step(list.get(4),1,now,BERLIN);
        assertEquals(start+WINDOW,t.cursor);
        assertEquals(start+2*HALF,t.start);
        t.step(t.slots(Collections.emptyList()).get(0),-1,now,BERLIN);
        assertEquals(start,t.start);
    }

    @Test public void pastAndFutureStopAtLocalDayBoundaries(){
        long now=at("2026-10-25T00:39:05Z");
        IptvTimeline t=new IptvTimeline(now,BERLIN);
        for(int i=0;i<80;i++)t.step(t.slots(Collections.emptyList()).get(0),-1,now,BERLIN);
        assertEquals(day(now,BERLIN,-1),t.cursor);
        for(int i=0;i<260;i++)t.step(t.slots(Collections.emptyList()).get(0),1,now,BERLIN);
        assertEquals(day(now,BERLIN,8)-1,t.cursor);
        assertEquals(t.cursor+1,t.start+WINDOW);
    }
}
