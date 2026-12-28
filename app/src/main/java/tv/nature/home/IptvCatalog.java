package tv.nature.home;

import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import tv.nature.home.IptvStore.Channel;
import tv.nature.home.IptvStore.Program;

/** Only the visible page and the starred channels cross the database boundary. */
final class IptvCatalog {
    private static final String COLUMNS="c.id,c.name,c.url,c.category,c.tvg,c.alias,c.country,c.failed";
    private static final String STARRED=" FROM stars s JOIN channels c ON c.id=s.id";
    private static final long ERROR_AGE=24*60*60*1000L;
    private static final int MAX_ALTERNATIVES=3;

    static void create(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE info (k TEXT PRIMARY KEY, v TEXT NOT NULL)");
        db.execSQL("CREATE TABLE channels (id TEXT UNIQUE NOT NULL, name TEXT, url TEXT, category TEXT, "+
                "tvg TEXT, alias TEXT, country TEXT, search TEXT, failed INTEGER DEFAULT 0)");
        db.execSQL("CREATE INDEX regions ON channels(country,category)");
        db.execSQL("CREATE TABLE stars (id TEXT UNIQUE NOT NULL)");
        db.execSQL("CREATE TABLE guide_names (name TEXT PRIMARY KEY, tvg TEXT)");
        db.execSQL("CREATE TABLE shows (tvg TEXT, name TEXT, start INTEGER, stop INTEGER)");
        db.execSQL("CREATE INDEX schedule ON shows(tvg,start)");
        addSources(db);
    }

    static void addSources(SQLiteDatabase db) {
        // Keep a plain index for SQLite versions without expression indexes. In 4.2
        // the first line of search already used Locale.ROOT, including Cyrillic.
        db.execSQL("ALTER TABLE channels ADD COLUMN station TEXT");
        db.execSQL("UPDATE channels SET station=replace(replace(substr(search,1,instr(search,char(10))-1),' ',''),char(160),'')");
        db.execSQL("CREATE INDEX station ON channels(station)");
        db.execSQL("CREATE TABLE mirrors(station TEXT, country TEXT, url TEXT, UNIQUE(station,country,url))");
        db.execSQL("CREATE INDEX mirror_order ON mirrors(station)");
    }

    private static String station(String name) {
        return name.toLowerCase(Locale.ROOT).replace(" ","").replace("\u00a0","");
    }

    static String get(SQLiteDatabase db,String k) {
        try(Cursor c=db.rawQuery("SELECT v FROM info WHERE k=?",new String[]{k})) {
            return c.moveToFirst()?c.getString(0):"";
        }
    }

    static void put(SQLiteDatabase db,String k,String v) {
        db.execSQL("INSERT OR REPLACE INTO info VALUES(?,?)",new Object[]{k,v});
    }

    static int count(SQLiteDatabase db) {
        return (int)DatabaseUtils.queryNumEntries(db,"channels");
    }

    static final class Writer implements AutoCloseable, IptvParser.ChannelSink {
        private final SQLiteStatement insert,rename,mirror;
        private int mirrors;
        Writer(SQLiteDatabase db) {
            insert=db.compileStatement("INSERT INTO channels(id,name,url,category,tvg,alias,country,search,station) "+
                    "VALUES(?,?,?,?,?,?,?,?,?)");
            rename=db.compileStatement("UPDATE channels SET id=? WHERE id=?");
            mirror=db.compileStatement("INSERT OR IGNORE INTO mirrors(station,country,url) VALUES(?,?,?)");
        }
        @Override public void add(Channel c) throws IOException {
            if(Thread.currentThread().isInterrupted()) throw new IOException();
            insert.bindString(1,c.id);
            insert.bindString(2,c.name);
            insert.bindString(3,c.url);
            insert.bindString(4,c.group);
            insert.bindString(5,c.tvgId);
            insert.bindString(6,c.alias);
            insert.bindString(7,c.country);
            insert.bindString(8,(c.name+"\n"+c.group+"\n"+c.country).toLowerCase(Locale.ROOT));
            insert.bindString(9,station(c.name));
            insert.executeInsert();
        }
        @Override public void rename(String from,String to) throws IOException {
            rename.bindString(1,to);
            rename.bindString(2,from);
            if(rename.executeUpdateDelete()!=1) throw new IOException();
        }
        @Override public void duplicate(String name,String country,String address) {
            if(mirrors>=IptvParser.MAX_CHANNELS) return;
            mirror.bindString(1,station(name));
            mirror.bindString(2,country);
            mirror.bindString(3,address);
            if(mirror.executeInsert()!=-1) mirrors++;
        }
        @Override public void close() {
            insert.close();
            rename.close();
            mirror.close();
        }
    }

    static void replace(SQLiteDatabase db,boolean guide,String url,InputStream data) throws IOException {
        if(guide) {
            storeGuide(db,IptvParser.guide(data));
        } else {
            // A provider can reuse another provider's names and guide IDs. On a source
            // change carry over only streams with an identical address, in star order.
            boolean changedSource=!url.equals(get(db,"playlist"));
            if(changedSource) {
                db.execSQL("CREATE TEMP TABLE previous_stars AS SELECT s.rowid AS position,c.url,c.id"+
                        STARRED+" ORDER BY s.rowid");
                db.execSQL("CREATE INDEX temp.star_address ON previous_stars(url)");
            }
            // Direct HLS links belong to the user, independently of the current provider.
            db.execSQL("DELETE FROM channels WHERE id NOT GLOB 'hls:*'");
            db.execSQL("DELETE FROM mirrors");
            try(Writer sink=new Writer(db)) {
                IptvParser.playlist(data,url,sink);
            }
            if(changedSource) {
                db.execSQL("DELETE FROM stars");
                db.execSQL("INSERT OR IGNORE INTO stars SELECT c.id FROM channels c JOIN previous_stars p"+
                        " ON c.url=p.url AND (c.id=p.id OR (p.id NOT GLOB 'hls:*' AND c.id NOT GLOB 'hls:*'))"+
                        " GROUP BY p.position HAVING count(*)=1 ORDER BY p.position");
                db.execSQL("DROP TABLE previous_stars");
            }
        }
        put(db,guide?"guide":"playlist",url);
    }

    static void addHls(SQLiteDatabase db,String name,String url,int maxStars) throws IOException {
        String id;
        try(Cursor c=db.rawQuery("SELECT id FROM channels WHERE id GLOB 'hls:*' AND url=?",new String[]{url})) {
            id=c.moveToFirst()?c.getString(0):null;
        }
        if(id==null) {
            if(count(db)>=IptvParser.MAX_CHANNELS) throw new IOException();
            id="hls:"+java.util.UUID.randomUUID();
            // Exclude personal links from name-based fallback between public channels.
            db.execSQL("INSERT INTO channels(id,name,url,category,tvg,alias,country,search,station) "+
                    "VALUES(?,?,?,'HLS','','','',?,'')",new String[]{id,name,url,name.toLowerCase(Locale.ROOT)+"\nhls"});
        }
        db.execSQL("INSERT OR IGNORE INTO stars(id) VALUES(?)",new String[]{id});
        if(DatabaseUtils.queryNumEntries(db,"stars")>maxStars) throw new IOException();
    }

    static void storeGuide(SQLiteDatabase db,IptvParser.Guide g) throws IOException {
        db.execSQL("DELETE FROM shows");
        db.execSQL("DELETE FROM guide_names");
        try(SQLiteStatement names=db.compileStatement("INSERT INTO guide_names VALUES(?,?)");
            SQLiteStatement programs=db.compileStatement("INSERT INTO shows VALUES(?,?,?,?)")) {
            for(Map.Entry<String,String> alias:g.aliases.entrySet()) {
                names.bindString(1,alias.getKey());
                names.bindString(2,alias.getValue());
                names.executeInsert();
            }
            for(Map.Entry<String,List<Program>> schedule:g.programs.entrySet()) {
                programs.bindString(1,schedule.getKey());
                for(Program p:schedule.getValue()) {
                    if(Thread.currentThread().isInterrupted()) throw new IOException();
                    programs.bindString(2,p.title);
                    programs.bindLong(3,p.start);
                    programs.bindLong(4,p.end);
                    programs.executeInsert();
                }
            }
        }
    }

    private static List<Program> schedule(SQLiteDatabase db,String tvg,String alias,String name) {
        List<Program> result=new ArrayList<>();
        String[] keys={tvg,alias,name};
        for(int i=0;i<keys.length;i++) {
            String key=keys[i];
            if(key.isEmpty()) continue;
            try(Cursor c=db.rawQuery("SELECT name,start,stop FROM shows WHERE tvg=? ORDER BY start",new String[]{key})) {
                while(c.moveToNext()) result.add(new Program(c.getString(0),c.getLong(1),c.getLong(2)));
            }
            if(!result.isEmpty()) break;
            if(i==0) continue;
            try(Cursor c=db.rawQuery("SELECT name,start,stop FROM shows WHERE tvg="+
                    "(SELECT tvg FROM guide_names WHERE name=?) ORDER BY start",new String[]{key.toLowerCase(Locale.ROOT)})) {
                while(c.moveToNext()) result.add(new Program(c.getString(0),c.getLong(1),c.getLong(2)));
            }
            if(!result.isEmpty()) break;
        }
        return result;
    }

    private static List<String> alternatives(SQLiteDatabase db,String name,String region,String primary) {
        String key=station(name);
        if(key.isEmpty()) return Collections.emptyList();
        URI source=URI.create(primary);
        String origin=source.getScheme()+"://"+source.getRawAuthority()+"/";
        List<String> exact=new ArrayList<>(MAX_ALTERNATIVES),possible=new ArrayList<>(MAX_ALTERNATIVES);
        String known=region;
        boolean ambiguous=false;
        // Bound work even for malformed lists with thousands of identical labels.
        String sql="SELECT country,url FROM (SELECT country,url FROM channels WHERE station=? ORDER BY rowid LIMIT 33)"+
                " UNION ALL SELECT country,url FROM (SELECT country,url FROM mirrors WHERE station=? ORDER BY rowid LIMIT 33)";
        try(Cursor c=db.rawQuery(sql,new String[]{key,key})) {
            if(c.getCount()>32) ambiguous=true;
            while(c.moveToNext()) {
                String other=c.getString(0),url=c.getString(1);
                if(!other.isEmpty()) {
                    if(known.isEmpty()) known=other;
                    else if(!known.equals(other)) {ambiguous=true;continue;}
                }
                // Automatic fallback may only reach LAN streams on the original origin.
                if(url.equals(primary) || !url.equals(IptvParser.url(url,url.startsWith(origin)))) continue;
                List<String> matches=!region.isEmpty() && region.equals(other)?exact:possible;
                if(matches.size()<MAX_ALTERNATIVES && !matches.contains(url)) matches.add(url);
                if(exact.size()==MAX_ALTERNATIVES) break;
            }
        }
        // An unknown country is compatible only if the name identifies at most one known country.
        if(!ambiguous) for(String url:possible) {
            if(exact.size()==MAX_ALTERNATIVES) break;
            if(!exact.contains(url)) exact.add(url);
        }
        return exact;
    }

    private static Channel row(Cursor c,SQLiteDatabase favoritesDb,boolean guide) {
        String name=c.getString(1),url=c.getString(2),tvg=c.getString(4),alias=c.getString(5),country=c.getString(6);
        return new Channel(c.getString(0),name,url,c.getString(3),tvg,alias,
                country,c.getLong(7)>System.currentTimeMillis()-ERROR_AGE,
                guide?schedule(favoritesDb,tvg,alias,name):Collections.emptyList(),
                favoritesDb==null || c.getString(0).startsWith("hls:")?Collections.emptyList():alternatives(favoritesDb,name,country,url));
    }

    // Called only inside the first DropTV import. Never repopulate stars on refresh.
    static void seedDropTv(SQLiteDatabase db) {
        if(!IptvRatings.supports(get(db,"playlist")) || DatabaseUtils.queryNumEntries(db,"stars")!=0) return;
        String[][] defaults={
                {"Retrovision Movies","Кинозалы"},
                {"Retrovision Кинопанорама","Кинозалы"},
                {"ещё Сваты","ANTENNA (VPN)"},
                {"ANTENNA Российские комедии","ANTENNA (VPN)"},
                {"ANTENNA Мелодрамы","ANTENNA (VPN)"},
                {"ANTENNA Криминальные комедии","ANTENNA (VPN)"},
                {"ANTENNA Высокий рейтинг","ANTENNA (VPN)"},
                {"Москва 24","Russia"},
                {"ОТР","Общественные"},
                {"Санкт-Петербург","Wink (VPN 🇷🇺)"}
        };
        for(String[] item:defaults) {
            db.execSQL("INSERT OR IGNORE INTO stars(id) SELECT id FROM channels "+
                    "WHERE station=? AND name=? AND category=? ORDER BY rowid LIMIT 1",
                    new Object[]{station(item[0]),item[0],item[1]});
        }
    }

    static Channel preview(SQLiteDatabase db,String id) {
        try(Cursor c=db.rawQuery("SELECT "+COLUMNS+" FROM channels c WHERE c.id=?",new String[]{id})) {
            return c.moveToFirst()?row(c,db,true):null;
        }
    }

    static IptvStore.Snapshot snapshot(SQLiteDatabase db) {
        List<Channel> stars=new ArrayList<>();
        boolean guide=DatabaseUtils.longForQuery(db,"SELECT EXISTS(SELECT 1 FROM shows)",null)!=0;
        try(Cursor c=db.rawQuery("SELECT "+COLUMNS+STARRED+" ORDER BY s.rowid",null)) {
            while(c.moveToNext()) stars.add(row(c,db,guide));
        }
        String playlist=get(db,"playlist");
        boolean remote=!playlist.isEmpty() || !get(db,"guide").isEmpty();
        return new IptvStore.Snapshot(count(db),stars,guide,remote,remote&&"1".equals(get(db,"daily")),
                IptvRatings.supports(playlist));
    }

    private static String value(String filter) {return "?".equals(filter)?"":filter;}

    static List<String> facets(SQLiteDatabase db,boolean countries,String country) {
        boolean restrict=!countries&&!country.isEmpty();
        String column=countries?"country":"category";
        List<String> result=new ArrayList<>();
        try(Cursor c=db.rawQuery("SELECT DISTINCT "+column+" FROM channels"+
                (restrict?" WHERE country=?":"")+" ORDER BY "+column+" COLLATE NOCASE",
                restrict?new String[]{value(country)}:null)) {
            while(c.moveToNext()) result.add(c.getString(0));
        }
        return result;
    }

    static IptvStore.Page page(SQLiteDatabase db,String query,String country,String group,
            boolean availableOnly,boolean favoritesOnly,int offset,int limit,Locale locale) {
        int size=Math.min(100,Math.max(1,limit));
        StringBuilder sql=new StringBuilder(favoritesOnly?STARRED:" FROM channels c");
        List<String> args=new ArrayList<>();
        sql.append(" WHERE 1");
        if(!country.isEmpty()) {sql.append(" AND c.country=?");args.add(value(country));}
        if(!group.isEmpty()) {sql.append(" AND c.category=?");args.add(value(group));}
        if(availableOnly) {sql.append(" AND c.failed<=?");args.add(Long.toString(System.currentTimeMillis()-ERROR_AGE));}
        if(!query.isEmpty()) {
            String needle=query.trim().toLowerCase(Locale.ROOT);
            sql.append(" AND (instr(c.search,?)>0");
            args.add(needle);
            // Look up localized country names at query time so a language change needs no reimport.
            if(needle.length()>1) {
                for(String code:facets(db,true,"")) {
                    if(code.length()!=2 || !new Locale("",code).getDisplayCountry(locale)
                            .toLowerCase(Locale.ROOT).contains(needle)) continue;
                    sql.append(" OR c.country=?");
                    args.add(code);
                }
            }
            sql.append(")");
        }
        String[] params=args.toArray(new String[0]);
        int total=(int)DatabaseUtils.longForQuery(db,"SELECT count(*)"+sql,params);
        int start=Math.max(0,Math.min(offset,Math.max(0,total-1)/size*size));
        String order=favoritesOnly?"s.rowid":"c.rowid";
        List<Channel> items=new ArrayList<>(size);
        try(Cursor c=db.rawQuery("SELECT "+COLUMNS+sql+" ORDER BY "+order+" LIMIT "+size+" OFFSET "+start,params)) {
            while(c.moveToNext()) items.add(row(c,null,false));
        }
        return new IptvStore.Page(items,total,start);
    }
}
