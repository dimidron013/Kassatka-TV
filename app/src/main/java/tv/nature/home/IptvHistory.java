package tv.nature.home;

import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

import tv.nature.home.IptvStore.Channel;

/** Confirmation belongs to the active player session. Only qualified views survive it. */
final class IptvHistory {
    private static final long MIN_WATCH_MS=10_000;
    private static final int LIMIT=12;
    private static final String ENABLED="record_history";
    private static final Executor WRITES=IdleWorkers.pool(1);
    private static volatile long edits,recordingEpoch;
    private final Executor writer;
    private long revision=-1,epoch;
    private Channel current,previous;
    private long visibleMs,since=-1;
    private boolean saved;

    IptvHistory() {this(WRITES);}
    IptvHistory(Executor writer) {this.writer=writer;}

    Channel previous() {return revision==IptvStore.revision()?previous:null;}
    Channel current() {return revision==IptvStore.revision()?current:null;}

    // Supply monotonic time on playback state changes and periodically while playing.
    // The panel rejects stale listener callbacks and excludes archive/preview playback.
    void update(Context context,Channel channel,long observedRevision,boolean confirmed,boolean playing,long now) {
        if(observedRevision!=IptvStore.revision()) return;
        if(revision!=observedRevision) {
            revision=observedRevision;
            current=previous=null;
            since=-1;
        }
        if(epoch!=recordingEpoch) {
            epoch=recordingEpoch;
            since=-1;
            visibleMs=0;
            saved=false;
        }
        if(since>=0) {
            visibleMs+=Math.max(0,now-since);
            since=-1;
            if(!saved && visibleMs>=MIN_WATCH_MS) {
                saved=true;
                String id=current.id;
                long generation=edits;
                Context app=context.getApplicationContext();
                writer.execute(()->remember(app,id,observedRevision,generation));
            }
        }
        if(!confirmed || channel==null) return;
        if(current==null || !current.id.equals(channel.id)) {
            previous=current;
            current=channel;
            visibleMs=0;
            saved=false;
        }
        if(playing && !saved) since=now;
    }

    static void create(SQLiteDatabase db) {
        // IDs may come from arbitrary playlist attributes. Persist a digest, never the ID text.
        // hint is a join accelerator only: every hit is checked against the stable digest.
        db.execSQL("CREATE TABLE IF NOT EXISTS watch_history (digest TEXT PRIMARY KEY, "+
                "family TEXT NOT NULL, watched INTEGER NOT NULL, hint INTEGER)");
    }

    private static String family(String id) {
        if(id.startsWith("p:")) return IptvProviders.owner(id);
        if(id.startsWith("org:")) return "org";
        if(id.startsWith("hls:")) return "hls";
        return "primary";
    }

    private static String digest(String id) {return IptvRatings.id("watch\n"+id);}

    private static void remember(Context context,String id,long observedRevision,long generation) {
        synchronized(IptvStore.class) {
            if(observedRevision!=IptvStore.revision() || generation!=edits) return;
            try(SQLiteDatabase db=IptvStore.open(context)) {
                if("0".equals(IptvCatalog.get(db,ENABLED))) return;
                db.beginTransaction();
                try {
                    db.execSQL("INSERT OR REPLACE INTO watch_history(digest,family,watched,hint) "+
                            "SELECT ?,?,?,rowid FROM channels WHERE id=? AND enabled=1",
                            new Object[]{digest(id),family(id),System.currentTimeMillis(),id});
                    // INSERT OR REPLACE advances rowid even after a TV clock correction.
                    db.execSQL("DELETE FROM watch_history WHERE rowid NOT IN "+
                            "(SELECT rowid FROM watch_history ORDER BY rowid DESC LIMIT "+LIMIT+")");
                    db.setTransactionSuccessful();
                } finally {db.endTransaction();}
            } catch(IOException | RuntimeException ignored) {
                // Storage errors must not interrupt playback or expose provider data.
            }
        }
    }

    static void forgetPrimary(SQLiteDatabase db) {
        db.delete("watch_history","family='primary'",null);
    }

    // Replacing a playlist rebuilds channels. Capture at most 12 old identities before
    // DELETE and repair hints inside the very same transaction, before publishing it.
    static final class Links {
        private final Map<String,String> ids=new HashMap<>();
        Links(SQLiteDatabase db) {
            try(Cursor c=db.rawQuery("SELECT h.digest,c.id FROM watch_history h "+
                    "LEFT JOIN channels c ON c.rowid=h.hint",null)) {
                while(c.moveToNext()) {
                    String token=c.getString(0),id=c.getString(1);
                    ids.put(token,id!=null && token.equals(digest(id))?id:null);
                }
            }
        }

        void relink(SQLiteDatabase db) {
            if(ids.isEmpty()) return;
            boolean orgEnabled=!IptvCatalog.get(db,"org").isEmpty() && IptvProviders.active(db,"org");
            // The supplementary list is not in channels while disconnected. Rebind its
            // hidden keys only when it returns, without storing its URLs in history.
            if(orgEnabled && ids.containsValue(null)) {
                try(Cursor c=db.rawQuery("SELECT id FROM channels WHERE id GLOB 'org:*'",null)) {
                    while(c.moveToNext()) {
                        String id=c.getString(0),token=digest(id);
                        if(ids.containsKey(token)) ids.put(token,id);
                    }
                }
            }
            for(Map.Entry<String,String> e:ids.entrySet()) {
                db.execSQL("UPDATE watch_history SET hint=(SELECT rowid FROM channels WHERE id=?) "+
                        "WHERE digest=?",new Object[]{e.getValue(),e.getKey()});
            }
            db.delete("watch_history",orgEnabled?"hint IS NULL":"hint IS NULL AND family<>'org'",null);
        }
    }

    static void remove(SQLiteDatabase db,String id) {
        db.delete("watch_history","digest=?",new String[]{digest(id)});
    }

    private interface Access<T> {T run(SQLiteDatabase db);}
    private static <T> T access(Context context,boolean edit,Access<T> operation) throws IOException {
        synchronized(IptvStore.class) {
            try(SQLiteDatabase db=IptvStore.open(context)) {
                T result=operation.run(db);
                if(edit) edits++;
                return result;
            } catch(RuntimeException failure) {throw new IOException();}
        }
    }

    static boolean enabled(Context context) throws IOException {
        return access(context,false,db->!"0".equals(IptvCatalog.get(db,ENABLED)));
    }

    static void setEnabled(Context context,boolean enabled) throws IOException {
        access(context,true,db->{
            IptvCatalog.put(db,ENABLED,enabled?"1":"0");
            recordingEpoch++;
            return null;
        });
    }

    static void clear(Context context) throws IOException {
        access(context,true,db->db.delete("watch_history",null,null));
    }

    static void remove(Context context,String id) throws IOException {
        access(context,true,db->{remove(db,id);return null;});
    }

    static Channel last(Context context) throws IOException {
        return access(context,false,db->{
            if("0".equals(IptvCatalog.get(db,ENABLED)))return null;
            try(Cursor c=db.rawQuery("SELECT h.digest,c.id FROM watch_history h JOIN channels c "+
                    "ON c.rowid=h.hint WHERE c.enabled=1 ORDER BY h.rowid DESC LIMIT 1",null)){
                if(c.moveToFirst() && digest(c.getString(1)).equals(c.getString(0)))
                    return IptvCatalog.preview(db,c.getString(1));
            }
            return null;
        });
    }

    static List<Channel> recent(Context context) throws IOException {
        return access(context,false,db->{
            List<Channel> result=new ArrayList<>(LIMIT);
            try(Cursor c=db.rawQuery("SELECT h.digest,c.id FROM watch_history h JOIN channels c "+
                    "ON c.rowid=h.hint WHERE c.enabled=1 ORDER BY h.rowid DESC LIMIT "+LIMIT,null)) {
                while(c.moveToNext()) {
                    String id=c.getString(1);
                    if(!digest(id).equals(c.getString(0))) continue;
                    Channel item=IptvCatalog.preview(db,id);
                    if(item!=null) result.add(item);
                }
            }
            return Collections.unmodifiableList(result);
        });
    }

    static List<Channel> nearby(Context context,String id,long observedRevision) throws IOException {
        return access(context,false,db->{
            if(observedRevision!=IptvStore.revision()) return Collections.emptyList();
            String source=switch(family(id)) {
                case "org" -> "id GLOB 'org:*'";
                case "hls" -> "id GLOB 'hls:*'";
                default -> "owner="+DatabaseUtils.sqlEscapeString(family(id));
            };
            source+=" AND enabled=1";
            long at=DatabaseUtils.longForQuery(db,"SELECT COALESCE((SELECT rowid FROM channels WHERE id=? AND enabled=1),0)",
                    new String[]{id});
            if(at==0) return Collections.emptyList();
            List<Channel> items=new ArrayList<>(17);
            try(Cursor c=db.rawQuery("SELECT id FROM channels WHERE "+source+" AND rowid>=("+
                    "SELECT MIN(pos) FROM (SELECT rowid AS pos FROM channels WHERE "+source+
                    " AND rowid<=? ORDER BY rowid DESC LIMIT 9)) ORDER BY rowid LIMIT 17",
                    new String[]{Long.toString(at)})) {
                while(c.moveToNext()) {
                    String key=c.getString(0);
                    Channel item=IptvCatalog.preview(db,key);
                    if(item!=null) items.add(item);
                }
            }
            return Collections.unmodifiableList(items);
        });
    }
}
