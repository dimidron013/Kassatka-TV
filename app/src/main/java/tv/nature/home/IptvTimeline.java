package tv.nature.home;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

import tv.nature.home.IptvStore.Program;

/** Half-open UTC intervals. Only calendar boundaries and clock labels use TV local time. */
final class IptvTimeline {
    static final long HALF=30*60_000L, WINDOW=4*HALF;
    static final int ALL=0, NOW=1, TODAY=2, TOMORROW=3;
    long start,cursor;
    int historyDays=1;

    IptvTimeline(long now,ZoneId zone){now(now,zone);}

    void now(long time,ZoneId zone){
        cursor=time;
        ZonedDateTime point=Instant.ofEpochMilli(time).atZone(zone);
        start=point.withMinute(point.getMinute()/30*30).withSecond(0).withNano(0).toInstant().toEpochMilli();
    }

    static long day(long now,ZoneId zone,int offset){
        LocalDate date=Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        return date.plusDays(offset).atStartOfDay(zone).toInstant().toEpochMilli();
    }

    static long[] range(int filter,long now,ZoneId zone){
        if(filter==NOW)return new long[]{now,now+1};
        if(filter==ALL)return new long[]{0,Long.MAX_VALUE};
        int offset=filter==TOMORROW?1:0;
        return new long[]{day(now,zone,offset),day(now,zone,offset+1)};
    }

    void step(Slot slot,int direction,long now,ZoneId zone){
        long next=direction>0?slot.end:slot.start-1;
        if(next<start||next>=start+WINDOW){
            long first=day(now,zone,-historyDays),last=day(now,zone,8)-1;
            next=Math.max(first,Math.min(last,next));
            if(next<start)start=Math.max(first,start-2*HALF);
            if(next>=start+WINDOW)start=Math.min(last+1-WINDOW,start+2*HALF);
        }
        cursor=next;
    }

    static final class Slot {
        final long start;
        long end;
        final Program program;
        boolean replay;

        Slot(long start,long end,Program program){
            this.start=start;
            this.end=end;
            this.program=program;
        }
        boolean contains(long time){return time>=start&&time<end;}
    }

    /** Latest start wins an overlap. Resume the underlying programme after a short insert. */
    List<Slot> slots(List<Program> programs){
        long stop=start+WINDOW;
        List<Program> sorted=new ArrayList<>(programs.size());
        for(Program p:programs)if(p.start<stop&&p.end>start&&p.end>p.start)sorted.add(p);
        sorted.sort(Comparator.comparingLong(p->p.start));
        PriorityQueue<Program> active=new PriorityQueue<>(Comparator
                .comparingLong((Program p)->p.start).reversed().thenComparingLong(p->p.end)
                .thenComparing(p->p.title));
        List<Slot> slots=new ArrayList<>();
        int i=0;
        for(long point=start;point<stop;){
            while(i<sorted.size()&&sorted.get(i).start<=point)active.add(sorted.get(i++));
            while(!active.isEmpty()&&active.peek().end<=point)active.remove();
            Program current=active.peek();
            long end=current==null?stop:Math.min(current.end,stop);
            if(i<sorted.size())end=Math.min(end,sorted.get(i).start);
            if(!slots.isEmpty()&&slots.get(slots.size()-1).program==current)slots.get(slots.size()-1).end=end;
            else slots.add(new Slot(point,end,current));
            point=end;
        }
        return slots;
    }
}
