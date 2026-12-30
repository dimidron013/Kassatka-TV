package tv.nature.home;

import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import tv.nature.home.IptvStore.Channel;

import static tv.nature.home.IptvCatalog.get;
import static tv.nature.home.IptvCatalog.put;

/** A second, independently removable public playlist. Never replace the primary provider's IDs. */
final class IptvSources {
    static final String ORG="https://iptv-org.github.io/iptv/languages/rus.m3u";
    static final String GUIDE="https://storage.yandexcloud.net/kassatka-tv-iptv/Kassatka-TV/iptv/guide-ru-v1.xml.gz";
    private static final String LEGACY_GUIDE=UpdateFeed.BASE+"iptv/guide-ru-v1.xml.gz";

    static String guideAddress(String address) {
        return LEGACY_GUIDE.equals(address)?GUIDE:address;
    }
    private static final int LIMIT=2500;
    private static final int SHARED=0, ADDED=1, BACKUP=2;
    private IptvSources() {}

    static final class Status {
        static final Status EMPTY=new Status(0,0,0,false,false);
        final int channels,added,backups;
        final boolean stale,primary;
        Status(int channels,int added,int backups,boolean stale,boolean primary) {
            this.channels=channels;
            this.added=added;
            this.backups=backups;
            this.stale=stale;
            this.primary=primary;
        }
    }

    static void create(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE channels ADD COLUMN logo TEXT NOT NULL DEFAULT ''");
        db.execSQL("CREATE INDEX channel_address ON channels(url)");
        db.execSQL("CREATE INDEX channel_guide ON channels(tvg)");
        db.execSQL("CREATE INDEX mirror_address ON mirrors(url)");
        db.execSQL("CREATE TABLE IF NOT EXISTS org_channels (id TEXT PRIMARY KEY, name TEXT, url TEXT UNIQUE,"+
                "category TEXT, tvg TEXT, alias TEXT, country TEXT, logo TEXT, target TEXT, kind INTEGER)");
        db.execSQL("CREATE INDEX IF NOT EXISTS org_target ON org_channels(target,kind)");
    }

    static Status status(SQLiteDatabase db,String playlist) {
        if(ORG.equals(playlist)) return new Status(0,0,0,false,true);
        if(get(db,"org").isEmpty()) return Status.EMPTY;
        try(Cursor c=db.rawQuery("SELECT count(DISTINCT target),sum(kind=1),sum(kind=2) FROM org_channels",null)) {
            c.moveToFirst();
            return new Status(c.getInt(0),c.getInt(1),c.getInt(2),"1".equals(get(db,"org_stale")),false);
        }
    }

    // Reject invalid or oversized additions before touching the last working pair of lists.
    static List<Channel> parse(InputStream input) throws IOException {
        List<Channel> entries=new ArrayList<>();
        Map<String,Integer> positions=new HashMap<>();
        IptvParser.playlist(input,ORG,new IptvParser.ChannelSink() {
            @Override public void add(Channel c) throws IOException {
                if(entries.size()>=LIMIT) throw new IOException();
                positions.put(c.id,entries.size());
                entries.add(c);
            }
            @Override public void duplicate(Channel c) throws IOException {
                if(c.tvgId.contains("@")) add(new Channel("mirror:"+IptvRatings.id(c.url),c.name,c.url,
                        c.group,c.tvgId,c.alias,c.country,c.logo));
            }
            @Override public void rename(String from,String to) {
                int position=positions.remove(from);
                Channel c=entries.get(position);
                entries.set(position,new Channel(to,c.name,c.url,c.group,c.tvgId,c.alias,c.country,c.logo));
            }
        });
        return entries;
    }

    static void save(SQLiteDatabase db,List<Channel> entries) throws IOException {
        db.execSQL("DELETE FROM org_channels");
        try(SQLiteStatement s=db.compileStatement("INSERT OR IGNORE INTO org_channels"+
                "(id,name,url,category,tvg,alias,country,logo) VALUES(?,?,?,?,?,?,?,?)")) {
            for(Channel c:entries) {
                if(Thread.currentThread().isInterrupted()) throw new IOException();
                s.bindString(1,"org:"+c.id);
                s.bindString(2,c.name);
                s.bindString(3,c.url);
                s.bindString(4,c.group);
                s.bindString(5,c.tvgId);
                s.bindString(6,c.alias);
                s.bindString(7,c.country);
                s.bindString(8,c.logo);
                s.executeInsert();
            }
        }
        // The generation token prevents a pending refresh from undoing an explicit disconnect.
        put(db,"org",entries.isEmpty()?"":UUID.randomUUID().toString());
        put(db,"org_stale","");
        if(entries.isEmpty())db.delete("providers","id='org'",null);
        else {
            put(db,"org_success",Long.toString(System.currentTimeMillis()));
            db.execSQL("UPDATE providers SET success=?,checked=?,status='',revision=revision+1 WHERE id='org'",
                    new Object[]{System.currentTimeMillis(),System.currentTimeMillis()});
        }
    }

    private static String unique(SQLiteDatabase db,String query,String key) {
        try(Cursor c=db.rawQuery(query+" LIMIT 2",new String[]{key})) {
            return c.moveToFirst() && c.getCount()==1?c.getString(0):null;
        }
    }

    static void merge(SQLiteDatabase db,String playlist) throws IOException {
        db.execSQL("DELETE FROM channels WHERE id GLOB 'org:*'");
        if(get(db,"org").isEmpty() || !IptvProviders.active(db,"org")) return;
        if(ORG.equals(playlist)) {
            save(db,java.util.Collections.emptyList());
            return;
        }
        boolean drop=IptvRatings.supports(playlist);
        int room=IptvParser.MAX_CHANNELS-IptvCatalog.count(db);
        // Keep the original data so an update to either provider can rebuild the join offline.
        try(Cursor c=db.rawQuery("SELECT id,name,url,category,tvg,alias,country,logo FROM org_channels ORDER BY rowid",null);
            IptvCatalog.Writer writer=new IptvCatalog.Writer(db);
            SQLiteStatement link=db.compileStatement("UPDATE org_channels SET target=?,kind=? WHERE id=?")) {
            while(c.moveToNext()) {
                if(Thread.currentThread().isInterrupted()) throw new IOException();
                String id=c.getString(0),url=c.getString(2),tvg=c.getString(4),country=c.getString(6);
                String target=unique(db,"SELECT id FROM channels WHERE url=? AND owner='primary' AND enabled=1",url);
                int kind=SHARED;
                if(target==null && drop) {
                    target=unique(db,"SELECT c.id FROM mirrors m JOIN channels c ON c.station=m.station "+
                            "AND c.country=m.country WHERE m.url=? AND c.owner='primary' AND c.enabled=1",url);
                }
                // Provider-local guide IDs and similar names are not evidence of identical broadcasts.
                // Keep @feed (regional/time-shift variants) and require one unambiguous public match.
                if(target==null && drop && !tvg.isEmpty() && tvg.contains("@")) {
                    target=unique(db,"SELECT id FROM channels WHERE tvg=? AND owner='primary' AND enabled=1",tvg);
                    if(target!=null && !country.isEmpty() && DatabaseUtils.queryNumEntries(db,"channels",
                            "id=? AND country<>'' AND country<>?",new String[]{target,country})!=0) target=null;
                    if(target!=null) kind=BACKUP;
                }
                if(target==null && tvg.contains("@")) {
                    target=unique(db,"SELECT id FROM channels WHERE tvg=? AND id GLOB 'org:*'",tvg);
                    if(target!=null && !country.isEmpty() && DatabaseUtils.queryNumEntries(db,"channels",
                            "id=? AND country<>'' AND country<>?",new String[]{target,country})!=0) target=null;
                    if(target!=null) kind=BACKUP;
                }
                if(target==null) {
                    if(--room<0) throw new IOException();
                    writer.add(new Channel(id,c.getString(1),url,c.getString(3),tvg,c.getString(5),country,c.getString(7)));
                    target=id;
                    kind=ADDED;
                } else {
                    // Preserve the star's position when a previously separate station becomes shared.
                    db.execSQL("UPDATE OR IGNORE stars SET id=? WHERE id=?",new String[]{target,id});
                    db.delete("stars","id=?",new String[]{id});
                }
                link.bindString(1,target);
                link.bindLong(2,kind);
                link.bindString(3,id);
                link.executeUpdateDelete();
            }
        }
    }
}
