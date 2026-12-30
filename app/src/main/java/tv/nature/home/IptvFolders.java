package tv.nature.home;

import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import tv.nature.home.IptvStore.Channel;
import tv.nature.home.IptvStore.Snapshot;

/** Folder IDs are positive and never reused. Disabled sources keep stars and membership. */
final class IptvFolders {
    static final long ALL=0;
    private static final String CURRENT="active_folder";
    private static volatile long revision;
    static long revision(){return revision;}
    private IptvFolders(){}

    static final class Entry {
        final long id;
        final String name;
        final int count;
        final boolean member;
        Entry(long id,String name,int count,boolean member){
            this.id=id;
            this.name=name;
            this.count=count;
            this.member=member;
        }
    }

    static final class Selection {
        final long id;
        final String name,focus;
        final List<Channel> channels;
        Selection(long id,String name,List<Channel> channels,String focus){
            this.id=id;
            this.name=name;
            this.channels=Collections.unmodifiableList(channels);
            this.focus=focus;
        }
    }

    /** Moving arrows edit a local draft only. Persist source and destination keys on OK. */
    static final class Move<T> {
        private final List<T> original;
        final List<T> rows;
        final T key;
        int position;
        Move(List<T> keys,int selected){
            original=new ArrayList<>(keys);
            rows=new ArrayList<>(keys);
            position=selected;
            key=keys.get(selected);
        }
        void step(int direction){
            int next=Math.min(rows.size()-1,Math.max(0,position+direction));
            if(position!=next){
                rows.add(next,rows.remove(position));
                position=next;
            }
        }
        T destination(){return original.get(position);}
    }

    static void create(SQLiteDatabase db){
        db.execSQL("CREATE TABLE IF NOT EXISTS iptv_folders("+
                "id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,folded TEXT NOT NULL UNIQUE,ord INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS folder_members("+
                "folder INTEGER NOT NULL,channel TEXT NOT NULL,ord INTEGER NOT NULL,PRIMARY KEY(folder,channel))");
        db.execSQL("CREATE INDEX IF NOT EXISTS folder_members_by_channel ON folder_members(channel)");
        db.execSQL("CREATE TABLE IF NOT EXISTS folder_focus(folder INTEGER PRIMARY KEY,channel TEXT NOT NULL)");
    }

    static void removeChannel(SQLiteDatabase db,String channelId){
        String[] args={channelId};
        db.delete("folder_members","channel=?",args);
        db.delete("folder_focus","channel=?",args);
    }

    // Refresh can temporarily delete and reinsert stars. Reconcile only at transaction end.
    static void reconcile(SQLiteDatabase db){
        db.execSQL("DELETE FROM folder_members WHERE channel NOT IN (SELECT id FROM stars)");
        db.execSQL("DELETE FROM folder_focus WHERE channel NOT IN (SELECT id FROM stars) OR "+
                "folder<>0 AND NOT EXISTS(SELECT 1 FROM folder_members m WHERE m.folder=folder_focus.folder AND m.channel=folder_focus.channel)");
    }

    private interface Query<T>{T run(SQLiteDatabase db)throws IOException;}

    /** Choosing a folder or saving focus must not invalidate an active playback attempt. */
    private static <T> T data(Context app,boolean write,Query<T> query)throws IOException{
        synchronized(IptvStore.class){
            if(Thread.currentThread().isInterrupted())throw new IOException();
            try(SQLiteDatabase db=IptvStore.open(app)){
                if(!write)return query.run(db);
                db.beginTransaction();
                try{
                    T value=query.run(db);
                    if(Thread.currentThread().isInterrupted())throw new IOException();
                    db.setTransactionSuccessful();
                    revision++;
                    return value;
                }finally{db.endTransaction();}
            }catch(RuntimeException problem){throw new IOException();}
        }
    }

    private static String[] key(long id){return new String[]{Long.toString(id)};}

    static List<Entry> list(Context app,String channel)throws IOException{
        return data(app,false,db->{
            List<Entry> entries=new ArrayList<>();
            String sql="SELECT f.id,f.name,COUNT(c.id),MAX(CASE WHEN c.id=? THEN 1 ELSE 0 END) "+
                    "FROM iptv_folders f LEFT JOIN folder_members m ON f.id=m.folder "+
                    "LEFT JOIN channels c ON m.channel=c.id AND c.enabled=1 GROUP BY f.id ORDER BY f.ord,f.id";
            try(Cursor c=db.rawQuery(sql,new String[]{channel==null?"":channel})){
                while(c.moveToNext())entries.add(new Entry(c.getLong(0),c.getString(1),c.getInt(2),c.getInt(3)==1));
            }
            return entries;
        });
    }

    static int memberships(Context app,String channel)throws IOException{
        return data(app,false,db->(int)DatabaseUtils.queryNumEntries(db,"folder_members","channel=?",new String[]{channel}));
    }

    private static String display(String value)throws IOException{
        String name=Normalizer.normalize(value,Normalizer.Form.NFC).replaceAll("[\\p{Z}\\s]+"," ").trim();
        if(name.isEmpty()||name.codePointCount(0,name.length())>64||name.matches(".*\\p{Cc}.*"))throw new IOException();
        return name;
    }

    private static String name(SQLiteDatabase db,long id){
        if(id<=0)return null;
        try(Cursor c=db.rawQuery("SELECT name FROM iptv_folders WHERE id=?",key(id))){
            return c.moveToFirst()?c.getString(0):null;
        }
    }

    static long add(Context app,String title)throws IOException{
        String name=display(title);
        return data(app,true,db->{
            db.execSQL("INSERT INTO iptv_folders(name,folded,ord) SELECT ?,?,COALESCE(MAX(ord),0)+1 FROM iptv_folders",
                    new Object[]{name,name.toLowerCase(Locale.ROOT)});
            return DatabaseUtils.longForQuery(db,"SELECT last_insert_rowid()",null);
        });
    }

    static void rename(Context app,long id,String title)throws IOException{
        String updated=display(title);
        data(app,true,db->{
            if(name(db,id)==null)throw new IOException();
            db.execSQL("UPDATE iptv_folders SET name=?,folded=? WHERE id=?",
                    new Object[]{updated,updated.toLowerCase(Locale.ROOT),id});
            return null;
        });
    }

    static void delete(Context app,long id)throws IOException{
        data(app,true,db->{
            if(id<=ALL||db.delete("iptv_folders","id=?",key(id))!=1)throw new IOException();
            db.delete("folder_members","folder=?",key(id));
            db.delete("folder_focus","folder=?",key(id));
            if(currentId(db)==id)IptvCatalog.put(db,CURRENT,"0");
            return null;
        });
    }

    static Snapshot member(Context app,long folder,String channel,boolean include)throws IOException{
        return IptvStore.writeLocal(app,db->{
            if(name(db,folder)==null)throw new IOException();
            if(include){
                String[] args={channel};
                if(DatabaseUtils.queryNumEntries(db,"channels","id=? AND enabled=1",args)!=1)throw new IOException();
                if(DatabaseUtils.queryNumEntries(db,"stars","id=?",args)==0){
                    if(DatabaseUtils.queryNumEntries(db,"stars")>=IptvStore.MAX_STARS)throw new IOException();
                    db.execSQL("INSERT INTO stars(id) VALUES(?)",args);
                }
                db.execSQL("INSERT OR IGNORE INTO folder_members(folder,channel,ord) "+
                        "SELECT ?,?,COALESCE(MAX(ord),0)+1 FROM folder_members WHERE folder=?",
                        new Object[]{folder,channel,folder});
            }else{
                String[] args={Long.toString(folder),channel};
                db.delete("folder_members","folder=? AND channel=?",args);
                db.delete("folder_focus","folder=? AND channel=?",args);
            }
        });
    }

    /** Move between stable keys. Do not infer positions from a partially visible list. */
    static void moveFolder(Context app,long id,long target)throws IOException{
        if(id<=ALL||target<=ALL)throw new IOException();
        move(app,ALL,Long.toString(id),Long.toString(target));
    }

    static void moveChannel(Context app,long folder,String id,String target)throws IOException{
        if(folder<=ALL)throw new IOException();
        move(app,folder,id,target);
    }

    private static void move(Context app,long folder,String id,String target)throws IOException{
        data(app,true,db->{
            String table=folder==ALL?"iptv_folders":"folder_members";
            String column=folder==ALL?"id":"channel";
            String scope=folder==ALL?"1":"folder="+folder;
            String sql="SELECT ord FROM "+table+" WHERE "+scope+" AND "+column+"=?";
            long from=DatabaseUtils.longForQuery(db,sql,new String[]{id});
            long to=DatabaseUtils.longForQuery(db,sql,new String[]{target});
            if(from==to)return null;
            db.execSQL("UPDATE "+table+" SET ord=ord+? WHERE "+scope+" AND ord BETWEEN ? AND ?",
                    new Object[]{from<to?-1:1,Math.min(from,to),Math.max(from,to)});
            db.execSQL("UPDATE "+table+" SET ord=? WHERE "+scope+" AND "+column+"=?",new Object[]{to,id});
            return null;
        });
    }

    private static long currentId(SQLiteDatabase db){
        String stored=IptvCatalog.get(db,CURRENT);
        try{return Long.parseLong(stored);}catch(NumberFormatException absent){return ALL;}
    }

    static Selection current(Context app,List<Channel> visibleStars)throws IOException{
        return data(app,false,db->selection(db,currentId(db),visibleStars));
    }

    static List<Channel> contents(Context app,long id)throws IOException{
        return data(app,false,db->{
            if(name(db,id)==null)throw new IOException();
            return selection(db,id,IptvCatalog.snapshot(db).favorites).channels;
        });
    }

    static Selection choose(Context app,long id,List<Channel> visibleStars)throws IOException{
        return data(app,true,db->{
            Selection selection=selection(db,id,visibleStars);
            IptvCatalog.put(db,CURRENT,Long.toString(selection.id));
            return selection;
        });
    }

    private static Selection selection(SQLiteDatabase db,long id,List<Channel> stars){
        String title=name(db,id);
        if(title==null)id=ALL;
        List<Channel> rows=new ArrayList<>(stars.size());
        if(id==ALL)rows.addAll(stars);
        else{
            Map<String,Channel> byId=new HashMap<>();
            for(Channel c:stars)byId.put(c.id,c);
            try(Cursor c=db.rawQuery("SELECT channel FROM folder_members WHERE folder=? ORDER BY ord,channel",key(id))){
                while(c.moveToNext()){
                    Channel item=byId.get(c.getString(0));
                    if(item!=null)rows.add(item);
                }
            }
        }
        String focus="";
        try(Cursor c=db.rawQuery("SELECT channel FROM folder_focus WHERE folder=?",key(id))){
            if(c.moveToFirst())focus=c.getString(0);
        }
        for(Channel row:rows)if(row.id.equals(focus))return new Selection(id,title,rows,focus);
        if(!rows.isEmpty())focus=rows.get(0).id;
        else focus="";
        return new Selection(id,title,rows,focus);
    }

    static void remember(Context app,long id,String channel)throws IOException{
        if(id<ALL||channel==null||channel.isEmpty())return;
        data(app,true,db->{
            db.execSQL("INSERT OR REPLACE INTO folder_focus(folder,channel) "+
                    "SELECT ?,s.id FROM stars s JOIN channels c ON s.id=c.id AND c.enabled=1 WHERE s.id=? AND "+
                    "(?=0 OR EXISTS(SELECT 1 FROM folder_members WHERE folder=? AND channel=s.id))",
                    new Object[]{id,channel,id,id});
            return null;
        });
    }
}
