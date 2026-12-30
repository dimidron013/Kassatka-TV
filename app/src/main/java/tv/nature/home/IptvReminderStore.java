package tv.nature.home;

import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;

import tv.nature.home.IptvStore.Program;

/** Stored instants are UTC. No alarms, provider URLs or raw playlist identifiers. */
final class IptvReminderStore {
    static final Executor WORKER=IdleWorkers.pool(1);
    static final long EARLY=300_000L;
    private static final long SHIFT=3*60*60*1000L;
    private IptvReminderStore() {}

    static void create(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS reminders (rid INTEGER PRIMARY KEY AUTOINCREMENT,"+
                "channel TEXT NOT NULL,hint INTEGER,title TEXT NOT NULL,start INTEGER NOT NULL,"+
                "stop INTEGER NOT NULL,lead INTEGER NOT NULL,offset_ms INTEGER NOT NULL,shown INTEGER NOT NULL DEFAULT 0,"+
                "review INTEGER NOT NULL DEFAULT 0,UNIQUE(channel,title,start))");
    }

    static void clear(SQLiteDatabase db) { db.delete("reminders",null,null); }

    static Map<String,Integer> counts(SQLiteDatabase db) {
        Map<String,Integer> result=new HashMap<>();
        for(Item item:rows(db))if(item.channelId!=null && item.end>System.currentTimeMillis())
            result.merge(item.channelId,1,Integer::sum);
        return result;
    }

    static void removeChannel(SQLiteDatabase db,String id) {
        db.delete("reminders","channel=?",new String[]{key(id)});
    }

    private static String key(String id) {return IptvRatings.id("reminder\n"+id);}
    private static long offset(String channel,long primaryShift) {
        return channel!=null && channel.startsWith("p:")?0:primaryShift;
    }
    private static String title(String title) {
        return IptvRatings.id(title.trim().toLowerCase(Locale.ROOT));
    }

    static final class Item {
        final long id,start,end,lead,offset;
        final boolean review,shown,disabled;
        final String channelId,channelName,program;
        private final String digest,identity;

        Item(Cursor c) {
            id=c.getLong(0);start=c.getLong(1);end=c.getLong(2);lead=c.getLong(3);
            review=c.getInt(4)!=0;shown=c.getInt(5)!=0;
            digest=c.getString(6);identity=c.getString(7);
            channelId=!c.isNull(8) && digest.equals(key(c.getString(8)))?c.getString(8):null;
            channelName=channelId==null?"":c.getString(9);
            offset=c.getLong(10);
            disabled=channelId!=null && c.getInt(11)==0;
            program="";
        }

        private Item(Item item,String display) {
            id=item.id;start=item.start;end=item.end;lead=item.lead;
            review=item.review;shown=item.shown;offset=item.offset;disabled=item.disabled;
            channelId=item.channelId;channelName=item.channelName;
            digest=item.digest;identity=item.identity;program=display;
        }

        long due() {return start-lead;}
    }

    private interface Operation<T> {T run(SQLiteDatabase db);}
    private static <T> T access(Context context,Operation<T> operation) throws IOException {
        synchronized(IptvStore.class) {
            if(!IptvStore.file(context).isFile())throw new IOException();
            try(SQLiteDatabase db=IptvStore.open(context)) {
                return operation.run(db);
            } catch(RuntimeException failure) {throw new IOException();}
        }
    }

    // One reminder per airing, even if the viewer changes the lead time.
    static boolean save(Context context,String channel,Program p,long lead,long now) throws IOException {
        return access(context,db->{
            if(p.start<=now || p.end<=p.start || (lead!=0 && lead!=EARLY))return false;
            if(DatabaseUtils.queryNumEntries(db,"channels","id=? AND enabled=1",new String[]{channel})==0)
                return false;
            String name=title(p.title),digest=key(channel);
            for(Program live:IptvGuide.window(db,channel,p.start,p.start+1)) {
                if(live.start!=p.start || !title(live.title).equals(name))continue;
                db.execSQL("INSERT OR REPLACE INTO reminders(channel,hint,title,start,stop,lead,offset_ms) "+
                        "SELECT ?,rowid,?,?,?,?,? FROM channels WHERE id=? AND enabled=1",
                        new Object[]{digest,name,p.start,live.end,p.start-now>=EARLY?lead:0,
                                offset(channel,IptvGuide.number(db,"guide_shift")*60_000L),channel});
                return true;
            }
            return false;
        });
    }

    static void remove(Context context,long id) throws IOException {
        access(context,db->db.delete("reminders","rid=?",new String[]{Long.toString(id)}));
    }

    static void shown(Context context,Item row) throws IOException {
        access(context,db->{
            db.execSQL("UPDATE reminders SET shown=1 WHERE rid=? AND start=? AND channel=? AND title=?",
                    new Object[]{row.id,row.start,row.digest,row.identity});
            return null;
        });
    }

    private static List<Item> rows(SQLiteDatabase db) {
        List<Item> items=new ArrayList<>();
        try(Cursor c=db.rawQuery("SELECT r.rid,r.start,r.stop,r.lead,r.review,r.shown,r.channel,r.title,"+
                "c.id,c.name,r.offset_ms,c.enabled FROM reminders r LEFT JOIN channels c ON c.rowid=r.hint "+
                "ORDER BY r.start,r.rid",null)) {
            while(c.moveToNext())items.add(new Item(c));
        }
        return items;
    }

    private static void expire(SQLiteDatabase db,long now) {
        db.delete("reminders","stop<=?",new String[]{Long.toString(now)});
    }

    private static Item display(SQLiteDatabase db,Item item) {
        if(item.channelId!=null) {
            for(Program p:IptvGuide.window(db,item.channelId,item.start,item.start+1)) {
                if(item.start==p.start && item.identity.equals(title(p.title)))return new Item(item,p.title);
            }
        }
        return item;
    }

    static List<Item> list(Context context,long now) throws IOException {
        return access(context,db->{
            expire(db,now);
            List<Item> items=rows(db);
            items.removeIf(item->item.disabled);
            for(int i=0;i<items.size();i++)items.set(i,display(db,items.get(i)));
            return items;
        });
    }

    static final class Pending {
        long next=Long.MAX_VALUE;
        Item due;
    }

    static Pending pending(Context context,long now) throws IOException {
        if(!IptvStore.file(context).isFile())return new Pending();
        return access(context,db->{
            expire(db,now);
            Pending result=new Pending();
            for(Item row:rows(db)) {
                result.next=Math.min(result.next,row.end);
                if(row.shown || row.review || row.channelId==null || row.disabled) continue;
                if(row.due()>now) result.next=Math.min(result.next,row.due());
                else if(result.due==null)result.due=display(db,row);
            }
            return result;
        });
    }

    // Called inside the transaction that changed the guide or rebuilt channels.
    static void reconcile(SQLiteDatabase db,long now) {
        List<Item> rows=rows(db);
        Map<String,String> stale=new HashMap<>();
        for(Item item:rows)if(item.channelId==null)stale.put(item.digest,null);
        if(!stale.isEmpty()) {
            try(Cursor c=db.rawQuery("SELECT id,rowid,enabled FROM channels",null)) {
                while(c.moveToNext()) {
                    String channel=c.getString(0),digest=key(channel);
                    if(stale.containsKey(digest)) {
                        stale.put(digest,c.getInt(2)==0?null:channel);
                        db.execSQL("UPDATE reminders SET hint=? WHERE channel=?",new Object[]{c.getLong(1),digest});
                    }
                }
            }
        }
        long primaryShift=IptvGuide.number(db,"guide_shift")*60_000L;
        for(Item item:rows) {
            if(item.disabled)continue;
            String channel=item.channelId!=null?item.channelId:stale.get(item.digest);
            long offset=offset(channel,primaryShift);
            long expected=item.start+offset-item.offset;
            Program match=null;
            if(channel!=null) {
                int matches=0;
                for(Program p:IptvGuide.window(db,channel,expected-SHIFT,expected+SHIFT+1)) {
                    if(Math.abs(p.start-expected)>SHIFT || !item.identity.equals(title(p.title)))continue;
                    match=p;
                    matches++;
                    if(p.start==expected) {matches=1;break;}
                }
                if(matches!=1)match=null;
            }
            if(match==null) {
                db.execSQL("UPDATE reminders SET review=1 WHERE rid=?",new Object[]{item.id});
                continue;
            }
            // Never merge two distinct reminders into the same broadcast by guessing.
            db.execSQL("UPDATE OR IGNORE reminders SET start=?,stop=?,offset_ms=?,review=0 WHERE rid=?",
                    new Object[]{match.start,match.end,offset,item.id});
            db.execSQL("UPDATE reminders SET review=1 WHERE rid=? AND start<>?",new Object[]{item.id,match.start});
        }
        expire(db,now);
    }
}
