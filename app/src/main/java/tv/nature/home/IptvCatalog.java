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

import tv.nature.home.IptvStore.Channel;

/** Only the visible page and the starred channels cross the database boundary. */
final class IptvCatalog {
    private static final String COLUMNS="c.id,c.name,c.url,c.category,c.tvg,c.alias,c.country,c.failed,"+
            "COALESCE(NULLIF(c.logo,''),(SELECT logo FROM org_channels WHERE target=c.id AND logo<>'' LIMIT 1),''),"+
            "c.owner,c.catchup,"+
            "CASE WHEN EXISTS (SELECT 1 FROM channels other WHERE other.name=c.name COLLATE NOCASE "+
                    "AND other.enabled=1 AND other.owner<>c.owner) THEN "+
                "(SELECT CASE WHEN p.kind='HLS' THEN 'HLS #'||p.rowid "+
                    "WHEN EXISTS(SELECT 1 FROM providers q WHERE q.name=p.name COLLATE NOCASE AND q.id<>p.id) "+
                    "THEN p.name||' #'||p.rowid ELSE p.name END FROM providers p WHERE p.id=c.owner) END";
    private static final String STARRED=" FROM stars s JOIN channels c ON c.id=s.id AND c.enabled=1";
    private static final long ERROR_AGE=24*60*60*1000L;
    private static final int MAX_ALTERNATIVES=3;

    static void create(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE info (k TEXT PRIMARY KEY, v TEXT NOT NULL)");
        db.execSQL("CREATE TABLE channels (id TEXT UNIQUE NOT NULL, name TEXT, url TEXT, category TEXT, "+
                "tvg TEXT, alias TEXT, country TEXT, search TEXT, failed INTEGER DEFAULT 0)");
        db.execSQL("CREATE INDEX regions ON channels(country,category)");
        db.execSQL("CREATE TABLE stars (id TEXT UNIQUE NOT NULL)");
        db.execSQL("CREATE TABLE guide_names (name TEXT PRIMARY KEY, tvg TEXT)");
        db.execSQL("CREATE TABLE shows (tvg TEXT, name TEXT, start INTEGER, stop INTEGER,search TEXT)");
        db.execSQL("CREATE INDEX schedule ON shows(tvg,start)");
        addSources(db);
        IptvSources.create(db);
        IptvHistory.create(db);
        IptvGuide.create(db);
        IptvReminderStore.create(db);
        IptvProviders.create(db);
        IptvFolders.create(db);
        IptvArchive.create(db);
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

    static final String GUIDE_KEY="primary-guide";
    private static final String SEALED="sealed:";
    static final String USB_KEY="primary-usb";
    private static String readStream(String value){
        if(!value.startsWith(SEALED))return value;
        try{return IptvSecrets.reveal(USB_KEY,value.substring(SEALED.length()));}
        catch(IptvSecrets.Locked lost){return "";}
    }

    private static String raw(SQLiteDatabase db,String k) {
        try(Cursor c=db.rawQuery("SELECT v FROM info WHERE k=?",new String[]{k})) {
            return c.moveToFirst()?c.getString(0):"";
        }
    }

    private static boolean suggestion(String k) {
        return "epg_candidates".equals(k) || "epg_decision".equals(k);
    }

    static String get(SQLiteDatabase db,String k) {
        String value=stored(db,k);
        return "guide".equals(k)?IptvSources.guideAddress(value):value;
    }

    // Keep the old encrypted value until the replacement schedule commits successfully.
    private static String stored(SQLiteDatabase db,String k) {
        String value=raw(db,k);
        if(!value.startsWith(SEALED) || !("guide".equals(k) || suggestion(k)))return value;
        try {
            return IptvSecrets.reveal("guide".equals(k)?GUIDE_KEY:"primary-links",value.substring(SEALED.length()));
        } catch(IptvSecrets.Locked unavailable) {
            // A missing key disables remote requests but keeps the local schedule and playlist usable.
            return "";
        }
    }

    static boolean protectedHints(SQLiteDatabase db){
        return raw(db,"epg_candidates").startsWith(SEALED) || raw(db,"epg_decision").startsWith(SEALED);
    }

    static boolean protectedGuide(SQLiteDatabase db) {
        return raw(db,"guide").startsWith(SEALED);
    }

    static void saveGuide(SQLiteDatabase db,String address) {
        if(address.isEmpty())put(db,"guide","");
        else if(!address.equals(stored(db,"guide")))put(db,"guide",SEALED+IptvSecrets.protect(GUIDE_KEY,address));
    }

    static void put(SQLiteDatabase db,String k,String v) {
        if(suggestion(k) && !v.isEmpty()) {
            try {v=SEALED+IptvSecrets.protect("primary-links",v);}
            catch(IptvSecrets.Locked unavailable) {v="";} // Optional hints must not block playlist import.
        }
        db.execSQL("INSERT OR REPLACE INTO info VALUES(?,?)",new Object[]{k,v});
    }

    static int count(SQLiteDatabase db) {
        return (int)DatabaseUtils.queryNumEntries(db,"channels","enabled=1",null);
    }

    static final class Writer implements AutoCloseable, IptvParser.ChannelSink {
        private final SQLiteStatement insert,rename,mirror;
        private int mirrors;
        private final SQLiteDatabase catalog;
        @Override public void header(String line) {IptvGuideLinks.discover(catalog,line);}
        private final boolean protect;
        private String stream(String value){
            return protect && !value.isEmpty()?SEALED+IptvSecrets.protect(USB_KEY,value):value;
        }
        Writer(SQLiteDatabase db){this(db,false);}
        Writer(SQLiteDatabase db,boolean protect) {
            this.protect=protect;
            catalog=db;
            insert=db.compileStatement("INSERT INTO channels(id,name,url,category,tvg,alias,country,search,station,logo,owner,catchup) "+
                    "VALUES(?,?,?,?,?,?,?,?,?,?,?,?)");
            rename=db.compileStatement("UPDATE channels SET id=? WHERE id=?");
            mirror=db.compileStatement("INSERT OR IGNORE INTO mirrors(station,country,url) VALUES(?,?,?)");
        }
        @Override public void add(Channel c) throws IOException {
            if(Thread.currentThread().isInterrupted()) throw new IOException();
            insert.bindString(1,c.id);
            insert.bindString(2,c.name);
            insert.bindString(3,stream(c.url));
            insert.bindString(4,c.group);
            insert.bindString(5,c.tvgId);
            insert.bindString(6,c.alias);
            insert.bindString(7,c.country);
            insert.bindString(8,(c.name+"\n"+c.group+"\n"+c.country).toLowerCase(Locale.ROOT));
            insert.bindString(9,station(c.name));
            insert.bindString(10,c.logo);
            insert.bindString(11,IptvProviders.owner(c.id));
            insert.bindString(12,stream(c.archive));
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
            mirror.bindString(3,stream(address));
            if(mirror.executeInsert()!=-1) mirrors++;
        }
        @Override public void close() {
            insert.close();
            rename.close();
            mirror.close();
        }
    }

    static void replace(SQLiteDatabase db,boolean guide,String url,InputStream data) throws IOException {
        replace(db,guide,url,data,false);
    }

    static void replace(SQLiteDatabase db,boolean guide,String url,InputStream data,boolean personalFile) throws IOException {
        if(guide) {
            throw new IOException(); // XMLTV must be staged outside the catalog transaction.
        } else {
            // A provider can reuse another provider's names and guide IDs. On a source
            // change carry over only streams with an identical address, in star order.
            boolean changedSource=!url.equals(get(db,"playlist"));
            if(changedSource || url.isEmpty()) {
                IptvHistory.forgetPrimary(db);
                IptvGuideLinks.reset(db);
                if(DatabaseUtils.queryNumEntries(db,"channels","owner='primary'",null)>0) {
                    IptvGuide.reset(db);
                    IptvProviders.clearReminders(db,IptvProviders.PRIMARY);
                }
            }
            IptvHistory.Links history=new IptvHistory.Links(db);
            if(changedSource) {
                db.execSQL("CREATE TEMP TABLE previous_stars AS SELECT s.rowid AS position,c.url,c.id"+
                        STARRED+" WHERE c.owner='primary' ORDER BY s.rowid");
                db.execSQL("CREATE INDEX temp.star_address ON previous_stars(url)");
            }
            // Direct HLS links belong to the user, independently of the current provider.
            db.execSQL("DELETE FROM channels WHERE owner IN ('primary','org')");
            db.execSQL("DELETE FROM mirrors");
            try(Writer sink=new Writer(db,personalFile)) {
                IptvParser.playlist(data,url,sink);
            }
            IptvSources.merge(db,url);
            history.relink(db);
            IptvGuide.relink(db);
            if(changedSource) {
                db.execSQL("DELETE FROM stars WHERE id NOT GLOB 'org:*' AND id NOT GLOB 'hls:*' AND id NOT GLOB 'p:*'");
                db.execSQL("INSERT OR IGNORE INTO stars SELECT c.id FROM channels c JOIN previous_stars p"+
                        " ON c.url=p.url AND c.owner='primary'"+
                        " GROUP BY p.position HAVING count(*)=1 ORDER BY p.position");
                db.execSQL("DROP TABLE previous_stars");
            }
        }
        put(db,"private_file",personalFile?"1":"");
        put(db,guide?"guide":"playlist",url);
    }

    static void addHls(SQLiteDatabase db,String name,String url,int maxStars,String candidate) throws IOException {
        String fingerprint=IptvRatings.id(url);
        String id;
        // Legacy rows still have a direct URL. Sealed rows are matched by fingerprint, never by ciphertext.
        try(Cursor c=db.rawQuery("SELECT c.id FROM channels c LEFT JOIN providers p ON p.id=c.id "+
                "WHERE c.id GLOB 'hls:*' AND (p.fingerprint=? OR c.url=?)",new String[]{fingerprint,url})) {
            id=c.moveToFirst()?c.getString(0):null;
        }
        if(id==null) {
            if(count(db)>=IptvParser.MAX_CHANNELS) throw new IOException();
            id=candidate;
            // Exclude personal links from name-based fallback between public channels.
            db.execSQL("INSERT INTO channels(id,name,url,category,tvg,alias,country,search,station,owner) "+
                    "VALUES(?,?,?,'HLS','','','',?,'',?)",new String[]{id,name,IptvSecrets.protect(id,url),
                    name.toLowerCase(Locale.ROOT)+"\nhls",id});
            db.execSQL("INSERT INTO providers(id,name,kind,fingerprint) VALUES(?,?,'HLS',?)",
                    new String[]{id,name,fingerprint});
        } else {
            // Explicitly re-entering the address restores a lost key and upgrades a legacy row in place.
            db.execSQL("UPDATE channels SET url=?,enabled=1 WHERE id=?",new String[]{IptvSecrets.protect(id,url),id});
            db.execSQL("INSERT OR IGNORE INTO providers(id,name,kind) SELECT id,name,'HLS' FROM channels WHERE id=?",
                    new String[]{id});
            db.execSQL("UPDATE providers SET fingerprint=?,enabled=1,revision=revision+1 WHERE id=?",
                    new String[]{fingerprint,id});
        }
        db.execSQL("INSERT OR IGNORE INTO stars(id) VALUES(?)",new String[]{id});
        if(DatabaseUtils.queryNumEntries(db,"stars")>maxStars) throw new IOException();
    }

    private static List<String> alternatives(SQLiteDatabase db,String id,String name,String region,String primary) {
        String key=station(name);
        if(key.isEmpty()) return Collections.emptyList();
        URI source=URI.create(primary);
        String origin=source.getScheme()+"://"+source.getRawAuthority()+"/";
        List<String> exact=new ArrayList<>(MAX_ALTERNATIVES),possible=new ArrayList<>(MAX_ALTERNATIVES);
        if(IptvProviders.active(db,"org")) {
            try(Cursor c=db.rawQuery("SELECT url FROM org_channels WHERE target=? AND kind=2 ORDER BY rowid LIMIT 3",
                    new String[]{id})) {
                while(c.moveToNext()) exact.add(c.getString(0));
            }
        }
        if(id.startsWith("org:") || exact.size()==MAX_ALTERNATIVES) return exact;
        String known=region;
        boolean ambiguous=false;
        // Bound work even for malformed lists with thousands of identical labels.
        // The owner index alone can visit the whole playlist once per favorite.
        String sql="SELECT country,url FROM (SELECT country,url FROM channels INDEXED BY station WHERE station=? AND owner='primary' AND enabled=1 ORDER BY rowid LIMIT 33)"+
                " UNION ALL SELECT country,url FROM (SELECT country,url FROM mirrors WHERE station=? ORDER BY rowid LIMIT 33)";
        try(Cursor c=db.rawQuery(sql,new String[]{key,key})) {
            if(c.getCount()>32) ambiguous=true;
            while(c.moveToNext()) {
                String other=c.getString(0),url=readStream(c.getString(1));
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
        String owner=c.getString(9),archive=c.getString(10);
        if(archive==null)archive="";
        List<String> alternatives=Collections.emptyList();
        if(owner.startsWith("p:")) {
            try {
                url=IptvSecrets.reveal(owner,url);
                if(!archive.isEmpty()) archive=IptvSecrets.reveal(owner,archive);
                if(favoritesDb!=null) alternatives=IptvProviders.mirrors(favoritesDb,c.getString(0));
            } catch(RuntimeException missingKey) {url="";archive="";}
        } else if(owner.startsWith("hls:")) {
            if(!url.startsWith("https://") && !url.startsWith("http://")) {
                try {url=IptvSecrets.reveal(owner,url);}
                catch(IptvSecrets.Locked missingKey) {url="";}
            }
        } else {
            url=readStream(url);
            archive=readStream(archive);
            if(favoritesDb!=null && !url.isEmpty())alternatives=alternatives(favoritesDb,c.getString(0),name,country,url);
        }
        return new Channel(c.getString(0),name,url,c.getString(3),tvg,alias,
                country,url.isEmpty() || c.getLong(7)>System.currentTimeMillis()-ERROR_AGE,
                guide?IptvGuide.programs(favoritesDb,c.getString(0),System.currentTimeMillis(),Long.MAX_VALUE,0,2):Collections.emptyList(),
                alternatives,c.getString(8)).withArchive(archive).withSourceLabel(c.getString(11));
    }

    // Only on a first public import. A refresh must respect even an empty favorites list.
    static void seedFavorites(SQLiteDatabase db,String owner) {
        boolean primary=IptvProviders.PRIMARY.equals(owner);
        if(primary && !IptvRatings.supports(get(db,"playlist"))) return;
        if(DatabaseUtils.queryNumEntries(db,"stars")!=0) return;
        String[][] defaults={
                {"Russia-K HD (1080p)","Culture"},
                {"КИНОТВ (576p)","🇷🇺 Streams-RU"},
                {"Don 24 (1080p)","News"},
                {"Patefona TV (720p)","Classic;Culture"},
                {"Astrahan.Ru Sport (720p)","Sports"},
                {"Univer TV (1080p)","Undefined"},
                {"Moskva 24 (1080p)","General"},
                {"Telekanal Krasnodar (1080p)","General"},
                {"ОТР","Общественные"},
                {"VIVA Russia (1080p)","Music"},
                {"360° (1080p)","General"},
                {"TNT (576p)","🇷🇺 Streams-RU"},
                {"Samara-GIS (1080p) [Not 24/7]","Undefined"},
                {"S1 (1080p) [Not 24/7]","Undefined"}
        };
        // Only primary channels have the station index populated. Match the exact group
        // as well, so a similarly named regional or restricted variant cannot take its place.
        try(SQLiteStatement add=db.compileStatement("INSERT OR IGNORE INTO stars(id) SELECT id FROM channels "+
                "WHERE owner=? AND enabled=1 AND name=? AND category=? "+
                (primary?"AND station=? ":"")+"ORDER BY rowid LIMIT 1")) {
            add.bindString(1,owner);
            int added=0;
            for(String[] item:defaults) {
                add.bindString(2,item[0]);
                add.bindString(3,item[1]);
                if(primary) add.bindString(4,station(item[0]));
                if(add.executeInsert()!=-1 && ++added==10) break;
            }
        }
    }

    static Channel preview(SQLiteDatabase db,String id) {
        try(Cursor c=db.rawQuery("SELECT "+COLUMNS+" FROM channels c WHERE c.enabled=1 AND c.id=?",new String[]{id})) {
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
        IptvSources.Status sources=IptvSources.status(db,playlist);
        boolean remote=!playlist.isEmpty() || !get(db,"guide").isEmpty() || sources.channels>0;
        // The two ends of the active owner index avoid scanning the whole catalogue for one source.
        boolean multiple=DatabaseUtils.longForQuery(db,
                "SELECT COALESCE((SELECT owner FROM channels WHERE enabled=1 ORDER BY owner LIMIT 1)<>"+
                "(SELECT owner FROM channels WHERE enabled=1 ORDER BY owner DESC LIMIT 1),0)",null)!=0;
        return new IptvStore.Snapshot(count(db),stars,guide,remote,remote&&"1".equals(get(db,"daily")),
                IptvRatings.supports(playlist),sources,multiple);
    }

    private static String value(String filter) {return "?".equals(filter)?"":filter;}

    static List<String> facets(SQLiteDatabase db,boolean countries,String country,String owner) {
        boolean restrict=!countries&&!country.isEmpty();
        String column=countries?"country":"category";
        List<String> result=new ArrayList<>();
        List<String> args=new ArrayList<>();
        if(restrict)args.add(value(country));
        if(!owner.isEmpty())args.add(owner);
        try(Cursor c=db.rawQuery("SELECT DISTINCT "+column+" FROM channels WHERE enabled=1"+
                (restrict?" AND country=?":"")+(!owner.isEmpty()?" AND owner=?":"")+
                " ORDER BY "+column+" COLLATE NOCASE",args.toArray(new String[0]))) {
            while(c.moveToNext()) result.add(c.getString(0));
        }
        return result;
    }

    static IptvStore.Page page(SQLiteDatabase db,String query,String country,String group,
            boolean availableOnly,boolean favoritesOnly,boolean orgOnly,int offset,int limit,Locale locale,String owner) {
        return page(db,query,country,group,availableOnly,favoritesOnly,orgOnly,offset,limit,locale,owner,false);
    }

    static IptvStore.Page page(SQLiteDatabase db,String query,String country,String group,
            boolean availableOnly,boolean favoritesOnly,boolean orgOnly,int offset,int limit,Locale locale,String owner,
            boolean guideOnly) {
        return page(db,query,country,group,availableOnly,favoritesOnly,orgOnly,offset,limit,locale,owner,guideOnly,false);
    }

    static IptvStore.Page page(SQLiteDatabase db,String query,String country,String group,
            boolean availableOnly,boolean favoritesOnly,boolean orgOnly,int offset,int limit,Locale locale,String owner,
            boolean guideOnly,boolean workingOnly) {
        return page(db,query,country,group,availableOnly,favoritesOnly,orgOnly,offset,limit,locale,owner,guideOnly,workingOnly,java.util.Collections.emptyList());
    }

    static IptvStore.Page page(SQLiteDatabase db,String query,String country,String group,
            boolean availableOnly,boolean favoritesOnly,boolean orgOnly,int offset,int limit,Locale locale,String owner,
            boolean guideOnly,boolean workingOnly,java.util.List<String> excluded) {
        long now=System.currentTimeMillis();
        int size=Math.min(100,Math.max(1,limit));
        StringBuilder sql=new StringBuilder(favoritesOnly?STARRED:" FROM channels c");
        List<String> args=new ArrayList<>();
        sql.append(" WHERE c.enabled=1");
        if(!owner.isEmpty()) {sql.append(" AND c.owner=?");args.add(owner);}
        if(!excluded.isEmpty()){
            sql.append(" AND c.id NOT IN (").append(String.join(",",java.util.Collections.nCopies(excluded.size(),"?"))).append(")");
            args.addAll(excluded);
        }
        if(orgOnly) sql.append(" AND c.id IN (SELECT target FROM org_channels)");
        if(!country.isEmpty()) {sql.append(" AND c.country=?");args.add(value(country));}
        if(!group.isEmpty()) {sql.append(" AND c.category=?");args.add(value(group));}
        if(availableOnly) {sql.append(" AND c.failed<=?");args.add(Long.toString(now-ERROR_AGE));}
        if(!query.isEmpty()) {
            String needle=query.trim().toLowerCase(Locale.ROOT);
            sql.append(" AND (instr(c.search,?)>0");
            args.add(needle);
            // Look up localized country names at query time so a language change needs no reimport.
            if(needle.length()>1) {
                for(String code:facets(db,true,"",owner)) {
                    if(code.length()!=2 || !new Locale("",code).getDisplayCountry(locale)
                            .toLowerCase(Locale.ROOT).contains(needle)) continue;
                    sql.append(" OR c.country=?");
                    args.add(code);
                }
            }
            sql.append(")");
        }
        // Use the same half-open interval and provider clock as IptvGuide.programs.
        // Filter by mapped IDs before paging, or probe just the displayed rows for badges.
        long delta=IptvGuide.number(db,"guide_shift")*60000L;
        String shift=delta==0?"":"-(CASE WHEN m.id GLOB 'p:*' THEN 0 ELSE "+delta+" END)";
        String mapped="SELECT m.id FROM guide_map m WHERE "+(guideOnly?"":"m.id=c.id AND ")+
                "EXISTS (SELECT 1 FROM shows p WHERE p.tvg=m.tvg AND p.start<?"+shift+" AND p.stop>?"+shift+")";
        String to=Long.toString(now+IptvStore.GUIDE_WINDOW_MS),from=Long.toString(now);
        if(guideOnly) {
            sql.append(" AND c.id IN (").append(mapped).append(")");
            args.add(to);
            args.add(from);
        }
        // Restrict before counting and paging. Unknown stations stay visible by default.
        if(workingOnly || availableOnly){
            java.util.Set<String> ids=workingOnly?IptvAvailability.working():IptvAvailability.unavailable();
            if(workingOnly && ids.isEmpty())return new IptvStore.Page(Collections.emptyList(),0,0);
            if(!ids.isEmpty()){
                sql.append(ids.size()<400?" AND c.id":" AND c.rowid");
                sql.append(workingOnly?" IN (":" NOT IN (");
                if(ids.size()<400){
                    sql.append(String.join(",",Collections.nCopies(ids.size(),"?")));
                    args.addAll(ids);
                }else{
                    // Bound parameters cannot hold the full feed. Only database row numbers enter SQL.
                    sql.append('0');
                    try(Cursor c=db.rawQuery("SELECT rowid,id FROM channels WHERE enabled=1",null)){
                        while(c.moveToNext())if(ids.contains(c.getString(1)))sql.append(',').append(c.getLong(0));
                    }
                }
                sql.append(')');
            }
        }
        int total=(int)DatabaseUtils.longForQuery(db,"SELECT count(*)"+sql,args.toArray(new String[0]));
        int start=Math.max(0,Math.min(offset,Math.max(0,total-1)/size*size));
        String order=favoritesOnly?"s.rowid":"c.rowid";
        List<Channel> items=new ArrayList<>(size);
        String flag=guideOnly?"1":"EXISTS ("+mapped+")";
        if(!guideOnly) {
            args.add(0,from);
            args.add(0,to);
        }
        try(Cursor c=db.rawQuery("SELECT "+COLUMNS+","+flag+" AS has_guide"+sql+
                " ORDER BY "+order+" LIMIT "+size+" OFFSET "+start,args.toArray(new String[0]))) {
            int badge=c.getColumnIndexOrThrow("has_guide");
            while(c.moveToNext()) {
                Channel channel=row(c,null,false);
                channel.hasGuide=c.getInt(badge)!=0;
                items.add(channel);
            }
        }
        return new IptvStore.Page(items,total,start);
    }
}
