package tv.nature.home;

import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import android.os.CancellationSignal;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import tv.nature.home.IptvStore.Channel;
import tv.nature.home.IptvStore.Program;
import tv.nature.home.IptvStore.Snapshot;

import static tv.nature.home.IptvCatalog.get;
import static tv.nature.home.IptvCatalog.put;

/** All times are UTC milliseconds. A source adjustment is applied once at query time. */
final class IptvGuide {
    enum Code { CANCELLED, TRANSPORT, STALE, SIZE, LIMIT, SPACE, INVALID, EMPTY, UNMATCHED, PARTIAL }

    static final class Problem extends IOException {
        final Code code;
        Coverage before,after;
        Problem comparison(Coverage oldValue,Coverage newValue){
            before=oldValue;
            after=newValue;
            return this;
        }
        final boolean playlistUpdated;
        final IptvHealth.Result detail;
        Problem(Code code) {this(code,false,null);}
        Problem(Code code,boolean updated) {this(code,updated,null);}
        Problem(IptvHealth.Result detail) {this(Code.TRANSPORT,false,detail);}
        private Problem(Code code,boolean updated,IptvHealth.Result detail) {
            super(code.name());this.code=code;playlistUpdated=updated;this.detail=detail;
        }
        Problem afterPlaylist(){return new Problem(code,true,detail).comparison(before,after);}

        // Keep only numeric diagnostics. Provider exceptions can contain signed URLs.
        static Problem transport(Throwable error){
            if(error instanceof Problem known)return known;
            IptvHealth.Result reason=IptvHealth.failure(error);
            return reason.reason==R.string.iptv_network || reason.reason==R.string.iptv_play_error
                    ?new Problem(Code.TRANSPORT):new Problem(reason);
        }
    }

    static final class Option {
        final String id,name;
        Option(Cursor c){id=c.getString(0);name=c.getString(1);}
    }

    static final class Hit {
        final Channel channel;
        final Program program;
        Hit(Channel channel,Program program){this.channel=channel;this.program=program;}
    }

    static class Coverage {
        final int matched,total,matchedStars,stars;
        Coverage(SQLiteDatabase db){
            total=(int)DatabaseUtils.queryNumEntries(db,"channels","enabled=1 AND owner NOT GLOB 'p:*'",null);
            matched=(int)DatabaseUtils.queryNumEntries(db,"guide_map","id NOT GLOB 'p:*'",null);
            stars=(int)DatabaseUtils.longForQuery(db,"SELECT count(*) FROM stars JOIN channels USING(id) "+
                    "WHERE enabled=1 AND owner NOT GLOB 'p:*'",null);
            matchedStars=(int)DatabaseUtils.longForQuery(db,"SELECT count(*) FROM stars JOIN guide_map USING(id) "+
                    "WHERE id NOT GLOB 'p:*'",null);
        }
    }
    static final class Info extends Coverage {
        final String source;
        final long checked,success,start,end,playlistChecked,playlistSuccess;
        final int shiftMinutes;
        Info(SQLiteDatabase db) {
            super(db);
            String address=get(db,"guide");
            source=address.isEmpty()?(IptvCatalog.protectedGuide(db)?"XMLTV":exists(db)?"USB":""):
                    URI.create(address).getHost();
            checked=number(db,"guide_checked");
            success=number(db,"guide_success");
            playlistChecked=number(db,"playlist_checked");
            playlistSuccess=number(db,"playlist_success");
            shiftMinutes=(int)number(db,"guide_shift");
            try(Cursor c=db.rawQuery("SELECT MIN(start),MAX(stop) FROM shows WHERE "+scope("tvg",""),null)) {
                c.moveToFirst();
                start=c.isNull(0)?0:c.getLong(0)+shiftMinutes*60000L;
                end=c.isNull(1)?0:c.getLong(1)+shiftMinutes*60000L;
            }

        }
    }

    private interface Query<T> {T run(SQLiteDatabase db);}
    private static <T> T read(Context context,Query<T> query) throws IOException {
        synchronized(IptvStore.class) {
            try(SQLiteDatabase db=IptvStore.open(context)) {return query.run(db);}
            catch(RuntimeException failure) {throw new IOException();}
        }
    }

    // XML 1.0 cannot produce this separator. Legacy XMLTV keys remain byte-for-byte unchanged.
    static String prefix(String owner) {return owner.startsWith("p:")?"\u0001"+owner:"";}
    static String scope(String column,String owner) {
        String prefix=prefix(owner);
        return prefix.isEmpty()?"substr("+column+",1,1)<>char(1)":
                "substr("+column+",1,"+prefix.length()+")="+DatabaseUtils.sqlEscapeString(prefix);
    }

    static boolean exists(SQLiteDatabase db) {return exists(db,"");}
    static boolean exists(SQLiteDatabase db,String owner) {
        return DatabaseUtils.longForQuery(db,"SELECT EXISTS(SELECT 1 FROM shows WHERE "+scope("tvg",owner)+")",null)!=0;
    }

    static long number(SQLiteDatabase db,String key) {
        try {return Long.parseLong(get(db,key));}
        catch(NumberFormatException missing) {return 0;}
    }

    static void create(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS guide_map(id TEXT PRIMARY KEY,tvg TEXT NOT NULL)");
        db.execSQL("CREATE INDEX IF NOT EXISTS guide_map_tvg ON guide_map(tvg)");
        db.execSQL("CREATE TABLE IF NOT EXISTS guide_manual(id TEXT PRIMARY KEY,tvg TEXT NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS guide_options(tvg TEXT PRIMARY KEY,name TEXT,norm TEXT)");
        db.execSQL("CREATE TABLE IF NOT EXISTS guide_alias(norm TEXT PRIMARY KEY,tvg TEXT)");
        try(Cursor c=db.rawQuery("SELECT * FROM shows LIMIT 0",null)) {
            if(c.getColumnIndex("search")>=0) return;
        }
        db.execSQL("ALTER TABLE shows ADD COLUMN search TEXT");
        // Apply Unicode case folding in Java. SQLite's built-in lower only handles ASCII.
        try(Cursor c=db.rawQuery("SELECT rowid,name FROM shows",null);
                SQLiteStatement update=db.compileStatement("UPDATE shows SET search=? WHERE rowid=?")) {
            while(c.moveToNext()) {
                update.bindString(1,c.getString(1).toLowerCase(Locale.ROOT));
                update.bindLong(2,c.getLong(0));
                update.executeUpdateDelete();
            }
        }
        migrateAliases(db);
    }

    static void migrateAliases(SQLiteDatabase db) {
        db.execSQL("INSERT OR REPLACE INTO guide_options SELECT tvg,tvg,'' FROM shows GROUP BY tvg");
        db.execSQL("CREATE TEMP TABLE legacy_names(norm TEXT,tvg TEXT)");
        try(Cursor c=db.rawQuery("SELECT name,tvg FROM guide_names UNION ALL SELECT tvg,tvg FROM guide_options",null);
                SQLiteStatement insert=db.compileStatement("INSERT INTO legacy_names VALUES(?,?)")) {
            while(c.moveToNext()) {
                insert.bindString(1,norm(c.getString(0)));
                insert.bindString(2,c.getString(1));
                insert.executeInsert();
            }
        }
        aliases(db,"legacy_names");
        db.execSQL("DROP TABLE legacy_names");
        relink(db);
    }

    static void aliases(SQLiteDatabase db,String table) {
        db.execSQL("INSERT OR REPLACE INTO guide_alias SELECT norm,"+
                "CASE WHEN MIN(tvg)=MAX(tvg) THEN MIN(tvg) END FROM "+table+" GROUP BY norm");
    }

    private static final Pattern SPACES=Pattern.compile("[\\s\\u00a0]+");
    static String norm(String text) {
        return SPACES.matcher(text.toLowerCase(Locale.ROOT)).replaceAll("");
    }

    static void relink(SQLiteDatabase db) {
        db.execSQL("DELETE FROM guide_map");
        if(DatabaseUtils.longForQuery(db,"SELECT EXISTS(SELECT 1 FROM shows)",null)==0) return;
        db.execSQL("CREATE TEMP TABLE guide_keys(id TEXT,raw TEXT,code TEXT,alias TEXT,name TEXT)");
        try(Cursor c=db.rawQuery("SELECT id,tvg,alias,name,owner FROM channels WHERE enabled=1",null);
                SQLiteStatement keys=db.compileStatement("INSERT INTO guide_keys VALUES(?,?,?,?,?)")) {
            while(c.moveToNext()) {
                keys.bindString(1,c.getString(0));
                String prefix=prefix(c.getString(4));
                keys.bindString(2,prefix+c.getString(1));
                for(int i=1;i<=3;i++) keys.bindString(i+2,prefix+norm(c.getString(i)));
                keys.executeInsert();
            }
        }
        // Ambiguous aliases have a row with a NULL tvg. Stop there, instead of guessing
        // a region from a lower-priority name. Stale overrides cannot select a new ID.
        db.execSQL("CREATE TEMP TABLE guide_candidates(id TEXT,matched TEXT)");
        db.execSQL("INSERT INTO guide_candidates SELECT k.id,CASE "+
                "WHEN m.id IS NOT NULL THEN chosen.tvg WHEN direct.tvg IS NOT NULL THEN direct.tvg "+
                "WHEN code.norm IS NOT NULL THEN code.tvg WHEN a.norm IS NOT NULL THEN a.tvg ELSE n.tvg END AS matched "+
                "FROM guide_keys k LEFT JOIN guide_manual m ON m.id=k.id "+
                "LEFT JOIN guide_options chosen ON chosen.tvg=m.tvg "+
                "LEFT JOIN guide_options direct ON direct.tvg=k.raw "+
                "LEFT JOIN guide_alias code ON code.norm=k.code "+
                "LEFT JOIN guide_alias a ON a.norm=k.alias LEFT JOIN guide_alias n ON n.norm=k.name");
        db.execSQL("INSERT INTO guide_map SELECT c.id,o.tvg FROM guide_candidates c "+
                "JOIN guide_options o ON o.tvg=c.matched WHERE c.matched IS NOT NULL");
        db.execSQL("DROP TABLE guide_candidates");
        db.execSQL("DROP TABLE guide_keys");
    }

    static void reset(SQLiteDatabase db) {
        reset(db,"");
        db.execSQL("DELETE FROM info WHERE k IN ('guide','guide_shift','guide_checked','guide_success',"+
                "'guide_etag','guide_modified','guide_address')");
    }

    static void reset(SQLiteDatabase db,String owner) {
        db.execSQL("DELETE FROM shows WHERE "+scope("tvg",owner));
        if(owner.isEmpty())db.execSQL("DELETE FROM guide_names");
        db.execSQL("DELETE FROM guide_map WHERE "+scope("tvg",owner));
        db.execSQL("DELETE FROM guide_manual WHERE "+scope("tvg",owner));
        db.execSQL("DELETE FROM guide_options WHERE "+scope("tvg",owner));
        db.execSQL("DELETE FROM guide_alias WHERE "+scope("norm",owner));
    }

    static Info info(Context context) throws IOException {return read(context,Info::new);}

    static List<Option> options(Context context,String query,int offset,int limit) throws IOException {
        return options(context,"",query,offset,limit);
    }

    static List<Option> options(Context context,String channelId,String query,int offset,int limit) throws IOException {
        return read(context,db->{
            List<Option> result=new ArrayList<>();
            try(Cursor c=db.rawQuery("SELECT tvg,name FROM guide_options WHERE "+scope("tvg",IptvProviders.owner(channelId))+
                    " AND instr(norm,?)>0 "+
                    "ORDER BY norm,tvg LIMIT ? OFFSET ?",new String[]{norm(query),cap(limit),page(offset)})) {
                while(c.moveToNext()) result.add(new Option(c));
            }
            return result;
        });
    }

    static Option mapped(Context context,String channelId) throws IOException {
        return read(context,db->{
            try(Cursor c=db.rawQuery("SELECT tvg,name FROM guide_map JOIN guide_options USING(tvg) WHERE id=?",
                    new String[]{channelId})) {return c.moveToNext()?new Option(c):null;}
        });
    }

    static Snapshot bind(Context context,String channelId,String xmlId) throws IOException {
        return IptvStore.write(context,db->{
            if(DatabaseUtils.queryNumEntries(db,"channels","id=?",new String[]{channelId})==0)
                throw new Problem(Code.STALE);
            if(xmlId.isEmpty()) db.delete("guide_manual","id=?",new String[]{channelId});
            else {
                if(DatabaseUtils.queryNumEntries(db,"guide_options","tvg=? AND "+
                        scope("tvg",IptvProviders.owner(channelId)),new String[]{xmlId})==0)
                    throw new Problem(Code.STALE);
                db.execSQL("INSERT OR REPLACE INTO guide_manual VALUES(?,?)",new Object[]{channelId,xmlId});
            }
            relink(db);
            IptvReminderStore.reconcile(db,System.currentTimeMillis());
        });
    }

    static Snapshot shift(Context context,int minutes) throws IOException {
        if(Math.abs((long)minutes)>1440) throw new Problem(Code.LIMIT);
        return IptvStore.write(context,db->{
            put(db,"guide_shift",Integer.toString(minutes));
            IptvReminderStore.reconcile(db,System.currentTimeMillis());
        });
    }

    static Snapshot disconnect(Context context) throws IOException {
        return IptvStore.write(context,db->{
            reset(db);
            IptvGuideLinks.decline(db);
            IptvReminderStore.reconcile(db,System.currentTimeMillis());
        });
    }

    private static String cap(int limit) {return Integer.toString(Math.min(512,Math.max(1,limit)));}
    private static String page(int offset) {return Integer.toString(Math.max(offset,0));}
    private static String utc(long value,long shift) {
        if(value==Long.MAX_VALUE || value==Long.MIN_VALUE) return Long.toString(value);
        return Long.toString(value-shift);
    }

    private static Program show(Cursor c,long delta) {
        return new Program(c.getString(0),c.getLong(1)+delta,c.getLong(2)+delta);
    }

    static List<Program> window(SQLiteDatabase db,String id,long from,long to) {
        return programs(db,id,from,to,0,512);
    }

    static void updatePanel(Context context,List<Channel> channels) throws IOException {
        if(channels.isEmpty() || !IptvStore.file(context).isFile()) return;
        read(context,db->{
            long now=System.currentTimeMillis();
            for(Channel c:channels) c.updateSchedule(programs(db,c.id,now,Long.MAX_VALUE,0,2));
            return null;
        });
    }

    static List<Program> programs(Context context,String id,long from,long to,int offset,int limit) throws IOException {
        return read(context,db->programs(db,id,from,to,offset,limit));
    }

    static List<Program> programs(SQLiteDatabase db,String id,long from,long to,int offset,int limit) {
        long delta=id.startsWith("p:")?0:number(db,"guide_shift")*60000;
        List<Program> rows=new ArrayList<>();
        try(Cursor c=db.rawQuery("SELECT name,start,stop FROM shows WHERE tvg="+
                "(SELECT tvg FROM guide_map WHERE id=?) AND start<? AND stop>? ORDER BY start,stop LIMIT ? OFFSET ?",
                new String[]{id,utc(to,delta),utc(from,delta),cap(limit),page(offset)})) {
            while(c.moveToNext()) rows.add(show(c,delta));
        }
        return rows;
    }

    static Map<String,List<Program>> grid(Context app,List<Channel> channels,long from,long to) throws IOException {
        return grid(app,channels,from,to,null);
    }

    static Map<String,List<Program>> grid(Context app,List<Channel> channels,long from,long to,
                                         CancellationSignal cancellation) throws IOException {
        if(channels.isEmpty()) return Collections.emptyMap();
        if(channels.size()>100 || to<=from) throw new Problem(Code.LIMIT);
        return read(app,db->{
            long delta=number(db,"guide_shift")*60000;
            Map<String,List<Program>> result=new LinkedHashMap<>();
            List<String> args=new ArrayList<>();
            StringBuilder in=new StringBuilder();
            for(Channel c:channels) {
                if(in.length()!=0) in.append(',');
                in.append('?');
                args.add(c.id);
                result.put(c.id,new ArrayList<>());
            }
            args.add(Long.toString(to));
            args.add(Long.toString(from));
            String shift="(CASE WHEN m.id GLOB 'p:*' THEN 0 ELSE "+delta+" END)";
            try(Cursor c=db.rawQuery("SELECT s.name,s.start,s.stop,m.id FROM guide_map m JOIN shows s USING(tvg) "+
                    "WHERE m.id IN ("+in+") AND s.start<?-"+shift+" AND s.stop>?-"+shift+
                    " ORDER BY m.id,s.start LIMIT 4096",
                    args.toArray(new String[0]),cancellation)) {
                while(c.moveToNext()) {
                    String id=c.getString(3);
                    result.get(id).add(show(c,id.startsWith("p:")?0:delta));
                }
            }
            return result;
        });
    }

    static List<Hit> search(Context app,String query,boolean stars,long from,long to,long now,
                            int offset,int limit) throws IOException {
        return search(app,query,stars,from,to,now,offset,limit,null);
    }

    static List<Hit> search(Context app,String query,boolean stars,long from,long to,long now,
                            int offset,int limit,CancellationSignal cancellation) throws IOException {
        return search(app,query,stars,from,to,now,offset,limit,cancellation,false);
    }

    static List<Hit> search(Context app,String query,boolean stars,long from,long to,long now,
                            int offset,int limit,CancellationSignal cancellation,boolean replayOnly) throws IOException {
        return read(app,db->{
            long delta=number(db,"guide_shift")*60000;
            List<Hit> rows=new ArrayList<>();
            String shift="(CASE WHEN m.id GLOB 'p:*' THEN 0 ELSE "+delta+" END)";
            String current=Long.toString(now);
            int skip=replayOnly?Math.max(0,offset):0;
            Map<String,Channel> cache=new LinkedHashMap<>();
            String sql="SELECT s.name,s.start,s.stop,m.id FROM guide_map m JOIN shows s USING(tvg) "+
                    (stars?" JOIN stars f ON m.id=f.id ":"")+
                    (replayOnly?" JOIN channels ch ON ch.id=m.id AND ch.catchup<>'' ":"")+
                    "WHERE s.start<?-"+shift+" AND s.stop>?-"+shift+" AND instr(s.search,?)>0 "+
                    (replayOnly?"AND s.start<"+now+"-"+shift+" AND s.start>="+(now-7L*86400000)+"-"+shift+" ":"")+
                    "ORDER BY CASE WHEN s.stop<=?-"+shift+" THEN 2 WHEN s.start>?-"+shift+" THEN 1 ELSE 0 END,"+
                    "CASE WHEN s.stop<=?-"+shift+" THEN -(s.start+"+shift+") ELSE s.start+"+shift+
                    " END,m.id,s.stop,s.name LIMIT ? OFFSET ?";
            try(Cursor c=db.rawQuery(sql,new String[]{Long.toString(to),Long.toString(from),
                    query.trim().toLowerCase(Locale.ROOT),current,current,current,
                    replayOnly?"-1":cap(limit),replayOnly?"0":page(offset)},cancellation)) {
                while(c.moveToNext()) {
                    if(cancellation!=null) cancellation.throwIfCanceled();
                    String id=c.getString(3);
                    Channel channel=cache.get(id);
                    if(channel==null) {
                        if(cache.size()>=256)cache.clear();
                        channel=IptvCatalog.preview(db,id);
                        if(channel==null)continue;
                        cache.put(id,channel);
                    }
                    Program program=show(c,id.startsWith("p:")?0:delta);
                    if(replayOnly && (!IptvArchive.available(channel,program,now) || skip-->0)) continue;
                    rows.add(new Hit(channel,program));
                    if(rows.size()>=Math.min(512,limit)) break;
                }
            }
            return rows;
        });
    }
}
