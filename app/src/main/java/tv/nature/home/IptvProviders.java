package tv.nature.home;

import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import tv.nature.home.IptvGuide.Code;
import tv.nature.home.IptvGuide.Problem;
import tv.nature.home.IptvStore.Channel;
import tv.nature.home.IptvStore.Download;
import tv.nature.home.IptvStore.Snapshot;

import static tv.nature.home.IptvCatalog.get;

/** Provider IDs are random, independent of names, URLs and credentials. Existing channel
 * IDs stay unchanged. Prefixes isolate private catalog, guide and fallback identities. */
final class IptvProviders {
    static final String PRIMARY="primary", ORG="org";
    private static final long DAY=86400000L;

    static final class Duplicate extends IOException {
        final String id;
        Duplicate(String id){this.id=id;}
    }

    static final class Entry {
        final String id,type,name,status;
        final boolean enabled,auto,hasGuide,offersGuide;
        final int channels,stars,reminders;
        final long success,revision;
        Entry(Cursor c,int reminders) {
            id=c.getString(0);name=c.getString(1);type=c.getString(2);enabled=c.getInt(3)==1;
            auto=c.getInt(4)==1;success=c.getLong(5);revision=c.getLong(6);status=c.getString(7);
            offersGuide=c.getInt(11)!=0;
            hasGuide=c.getInt(8)!=0;channels=c.getInt(9);stars=c.getInt(10);this.reminders=reminders;
        }
    }

    static void create(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS providers(id TEXT PRIMARY KEY,name TEXT,kind TEXT,"+
                "address TEXT DEFAULT '',fingerprint TEXT DEFAULT '',enabled INTEGER DEFAULT 1,"+
                "daily INTEGER DEFAULT 0,revision INTEGER DEFAULT 1,success INTEGER DEFAULT 0,"+
                "checked INTEGER DEFAULT 0,status TEXT DEFAULT '',guide TEXT DEFAULT '',guide_success INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE IF NOT EXISTS provider_streams(owner TEXT,id TEXT,url TEXT)");
        db.execSQL("CREATE INDEX IF NOT EXISTS provider_streams_id ON provider_streams(id)");
        boolean installed=false;
        try(Cursor c=db.rawQuery("PRAGMA table_info(channels)",null)) {
            while(c.moveToNext()) if("owner".equals(c.getString(1))) installed=true;
        }
        if(!installed) {
            db.execSQL("ALTER TABLE channels ADD COLUMN owner TEXT NOT NULL DEFAULT 'primary'");
            db.execSQL("ALTER TABLE channels ADD COLUMN enabled INTEGER NOT NULL DEFAULT 1");
            db.execSQL("UPDATE channels SET owner=id WHERE id GLOB 'hls:*'");
            db.execSQL("UPDATE channels SET owner='org' WHERE id GLOB 'org:*'");
        }
        // Some older exports kept the station column but not its lookup index.
        db.execSQL("CREATE INDEX IF NOT EXISTS station ON channels(station)");
        db.execSQL("CREATE INDEX IF NOT EXISTS provider_owner ON channels(owner)");
        db.execSQL("CREATE INDEX IF NOT EXISTS provider_active ON channels(enabled,owner)");
        db.execSQL("CREATE INDEX IF NOT EXISTS provider_names ON channels(name COLLATE NOCASE,enabled,owner)");
        db.execSQL("CREATE INDEX IF NOT EXISTS provider_labels ON providers(name COLLATE NOCASE)");
    }

    static String owner(String key) {
        if(key.startsWith("org:")) return ORG;
        if(key.startsWith("hls:")) return key;
        if(key.startsWith("p:")) {
            int end=key.indexOf(':',2);
            if(end>2) return key.substring(0,end+1);
        }
        return PRIMARY;
    }

    static boolean active(SQLiteDatabase db,String id) {
        return DatabaseUtils.queryNumEntries(db,"providers","id=? AND enabled=0",new String[]{id})==0;
    }

    static void sync(SQLiteDatabase db) {
        String address=get(db,"playlist");
        if(DatabaseUtils.queryNumEntries(db,"channels","owner='primary'",null)>0) {
            String type=IptvRatings.supports(address)?"DropTV":"primary";
            db.execSQL("INSERT OR IGNORE INTO providers(id,name,kind) VALUES('primary',?,?)",
                    new String[]{"DropTV".equals(type)?type:address.isEmpty()?"USB":"M3U",type});
            db.execSQL("UPDATE providers SET kind=?,daily=?,success=?,fingerprint=?,guide_success=? WHERE id='primary'",
                    new Object[]{type,IptvGuide.number(db,"daily"),IptvGuide.number(db,"playlist_success"),
                            address.isEmpty()?"":IptvRatings.id(address),IptvGuide.number(db,"guide_success")});
        }
        if(!get(db,"org").isEmpty())
            db.execSQL("INSERT OR IGNORE INTO providers(id,name,kind,fingerprint,daily,success,checked) "+
                    "VALUES('org','iptv-org','org',?,?,?,?)",new Object[]{IptvRatings.id(IptvSources.ORG),
                            IptvGuide.number(db,"daily"),IptvGuide.number(db,"org_success"),IptvGuide.number(db,"org_success")});
        else db.delete("providers","id='org'",null);
        db.execSQL("INSERT OR IGNORE INTO providers(id,name,kind) SELECT id,name,'HLS' FROM channels WHERE id GLOB 'hls:*'");
        db.execSQL("DELETE FROM providers WHERE kind='HLS' AND id NOT IN (SELECT id FROM channels WHERE id GLOB 'hls:*')");
    }

    static List<Entry> list(Context app) throws IOException {
        synchronized(IptvStore.class) {
            try(SQLiteDatabase db=IptvStore.open(app)) {
                sync(db);
                List<Entry> rows=new ArrayList<>();
                Map<String,Integer> counts=new LinkedHashMap<>();
                for(Map.Entry<String,Integer> pair:IptvReminderStore.counts(db).entrySet())
                    counts.merge(owner(pair.getKey()),pair.getValue(),Integer::sum);
                try(Cursor c=db.rawQuery("SELECT p.id,p.name,p.kind,p.enabled,p.daily,p.success,p.revision,p.status,"+
                        "p.guide_success>0,COUNT(c.id),COUNT(s.id),"+
                        "EXISTS (SELECT 1 FROM info WHERE k=p.id||'epg_candidates' AND v<>'') FROM providers p "+
                        "LEFT JOIN channels c ON c.owner=p.id LEFT JOIN stars s ON s.id=c.id "+
                        "GROUP BY p.id ORDER BY CASE p.id WHEN 'primary' THEN 0 WHEN 'org' THEN 1 ELSE 2 END,p.rowid",null)) {
                    while(c.moveToNext()) rows.add(new Entry(c,counts.getOrDefault(c.getString(0),0)));
                }
                return rows;
            } catch(RuntimeException failure) {throw new IOException();}
        }
    }

    private static final class Token {
        final String id,type,address,guide;
        final long revision;
        // Legacy imports replace the primary catalogue outside the providers table.
        // The store generation advances for source edits but not for local star changes.
        final long sourceRevision=IptvStore.sourceRevision();
        final boolean enabled;
        Token(Cursor c) {
            id=c.getString(0);type=c.getString(1);revision=c.getLong(2);enabled=c.getInt(3)==1;
            address=c.getString(4);guide=c.getString(5);
        }
        void verify(SQLiteDatabase db) throws Problem {
            if(PRIMARY.equals(id) && sourceRevision!=IptvStore.sourceRevision()) throw new Problem(Code.STALE);
            if(DatabaseUtils.queryNumEntries(db,"providers","id=? AND revision=?",
                    new String[]{id,Long.toString(revision)})!=1) throw new Problem(Code.STALE);
        }
    }

    private static Token token(Context app,String id) throws IOException {
        synchronized(IptvStore.class) {
            try(SQLiteDatabase db=IptvStore.open(app)) {
                sync(db);
                try(Cursor c=db.rawQuery("SELECT id,kind,revision,enabled,address,guide FROM providers WHERE id=?",
                        new String[]{id})) {
                    if(!c.moveToFirst()) throw new Problem(Code.STALE);
                    return new Token(c);
                }
            } catch(RuntimeException failed) {throw new IOException();}
        }
    }

    private static void checkDuplicate(SQLiteDatabase db,String fingerprint,String id) throws Duplicate {
        try(Cursor c=db.rawQuery("SELECT id FROM providers WHERE fingerprint=? AND id<>?",
                new String[]{fingerprint,id})) {
            if(c.moveToFirst()) throw new Duplicate(c.getString(0));
        }
    }

    static boolean disabledPrimary(Context app) throws IOException {
        synchronized(IptvStore.class) {
            if(!IptvStore.file(app).isFile()) return false;
            try(SQLiteDatabase db=IptvStore.open(app)) {return !active(db,PRIMARY);}
            catch(RuntimeException unavailable) {throw new IOException();}
        }
    }

    static Snapshot additionalDropTv(Context app,Download source,BooleanSupplier cancelled) throws IOException {
        return load(app,null,"DropTV",IptvRatings.DROP_TV,null,source,cancelled,false);
    }

    static Snapshot addUrl(Context app,String name,String address,Download source,BooleanSupplier cancelled) throws IOException {
        if(IptvRatings.supports(address) || IptvSources.ORG.equals(address)) {
            long count;
            synchronized(IptvStore.class) {
                try(SQLiteDatabase db=IptvStore.open(app)) {
                    sync(db);
                    checkDuplicate(db,IptvRatings.id(address),"");
                    count=IptvCatalog.count(db);
                }
            }
            if(count==0 && IptvRatings.supports(address)) return IptvStore.importDropTv(app,false,source,cancelled);
            if(count>0 && IptvSources.ORG.equals(address)) return IptvStore.supplement(app,true,source,cancelled);
        }
        return load(app,null,name,address,null,source,cancelled,false);
    }

    static Snapshot addFile(Context app,String name,InputStream input,BooleanSupplier cancelled) throws IOException {
        return load(app,null,name,"",input,null,cancelled,false);
    }

    static Snapshot replaceUrl(Context app,String id,String address,Download source,BooleanSupplier cancelled) throws IOException {
        if(PRIMARY.equals(id)) {
            boolean same;
            synchronized(IptvStore.class) {
                try(SQLiteDatabase db=IptvStore.open(app)) {same=address.equals(get(db,"playlist"));}
            }
            if(same) return IptvStore.refresh(app,source,cancelled,false);
        }
        return load(app,token(app,id),"",address,null,source,cancelled,false);
    }

    static Snapshot replaceFile(Context app,String id,InputStream input,BooleanSupplier cancelled) throws IOException {
        return load(app,token(app,id),"","",input,null,cancelled,false);
    }

    private static void check(BooleanSupplier cancelled) throws Problem {
        if(cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new Problem(Code.CANCELLED);
    }

    private static String safeName(String name,String fallback) {
        String label=name.trim().replace('\n',' ').replace('\r',' ');
        return label.isEmpty() || label.length()>80 || label.contains("://")?fallback:label;
    }

    private static final class Station {
        final String name,category,tvg,alias,country,url,archive,logo;
        final List<String> alternatives=new ArrayList<>(3);
        Station(String owner,Channel c) {
            name=c.name;category=c.group;tvg=c.tvgId;alias=c.alias;country=c.country;logo=c.logo;
            url=IptvSecrets.protect(owner,c.url);
            archive=c.archive.isEmpty()?"":IptvSecrets.protect(owner,c.archive);
        }
    }

    private static final class Payload implements IptvParser.ChannelSink {
        final String owner;
        final BooleanSupplier cancellation;
        final List<Station> rows=new ArrayList<>();
        final Map<String,Integer> byId=new LinkedHashMap<>();
        Payload(String owner,BooleanSupplier cancellation) {this.owner=owner;this.cancellation=cancellation;}
        String candidates="";
        @Override public void header(String line){
            candidates=String.join("\n",IptvGuideLinks.parse(line));
        }
        @Override public void add(Channel c) throws IOException {
            check(cancellation);
            byId.put(c.id,rows.size());
            rows.add(new Station(owner,c));
        }
        @Override public void rename(String from,String to) {byId.put(to,byId.remove(from));}
        @Override public void duplicate(Channel c) {
            Integer index=byId.get(c.id);
            if(index==null) return;
            List<String> addresses=rows.get(index).alternatives;
            if(addresses.size()<3) addresses.add(IptvSecrets.protect(owner,c.url));
        }
        void insert(SQLiteDatabase db,boolean enabled) throws IOException {
            try(SQLiteStatement row=db.compileStatement("INSERT INTO channels(id,name,url,category,tvg,alias,country,"+
                    "search,station,logo,owner,enabled,catchup) VALUES(?,?,?,?,?,?,?,?,'',?,?,?,?)");
                SQLiteStatement mirror=db.compileStatement("INSERT INTO provider_streams VALUES(?,?,?)")) {
                String[] ids=new String[rows.size()];
                for(Map.Entry<String,Integer> key:byId.entrySet()) ids[key.getValue()]=owner+key.getKey();
                for(int index=0;index<rows.size();index++) {
                    if(index%100==0) check(cancellation);
                    Station c=rows.get(index);
                    row.bindString(1,ids[index]);row.bindString(2,c.name);row.bindString(3,c.url);
                    row.bindString(4,c.category);row.bindString(5,c.tvg);row.bindString(6,c.alias);
                    row.bindString(7,c.country);
                    row.bindString(8,(c.name+"\n"+c.category+"\n"+c.country).toLowerCase(Locale.ROOT));
                    row.bindString(9,c.logo);row.bindString(10,owner);row.bindLong(11,enabled?1:0);
                    row.bindString(12,c.archive);row.executeInsert();
                    for(String encrypted:c.alternatives) {
                        mirror.bindString(1,owner);mirror.bindString(2,ids[index]);mirror.bindString(3,encrypted);
                        mirror.executeInsert();
                    }
                }
            }
        }
    }

    private static MessageDigest hash() {
        try {return MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException unavailable) {throw new AssertionError();}
    }

    private static Snapshot load(Context app,Token old,String name,String address,InputStream file,
                                 Download download,BooleanSupplier cancelled,boolean refresh) throws IOException {
        check(cancelled);
        boolean xtream=address.startsWith("xtream:");
        if(file==null && !xtream && IptvParser.url(address)==null) throw new Problem(Code.INVALID);
        long epoch=IptvStore.catalogEpoch();
        boolean convert=old!=null && PRIMARY.equals(old.id);
        String id=old==null || convert?"p:"+UUID.randomUUID()+":":old.id;
        if(!id.startsWith("p:")) throw new Problem(Code.INVALID);
        String kind=file!=null?"USB":xtream?"Xtream":"M3U";
        synchronized(IptvStore.class) {
            try(SQLiteDatabase db=IptvStore.open(app)) {
                sync(db);
                if(file==null) checkDuplicate(db,IptvRatings.id(address),convert?PRIMARY:id);
                if(old!=null) old.verify(db);
            }
        }
        boolean saved=false;
        Payload payload=new Payload(id,cancelled);
        try {
            MessageDigest digest=hash();
            try(InputStream raw=file!=null?file:xtream?IptvXtream.playlist(address,download,cancelled):download.open(address);
                BufferedInputStream stream=new BufferedInputStream(new IptvParser.Limited(new DigestInputStream(raw,digest),
                        IptvStore.MAX_CACHE))) {
                if(file==null && !xtream && IptvHealth.singleChannel(stream,address)) return null;
                IptvParser.playlist(stream,xtream?IptvXtream.xml(address):address,payload,xtream);
            }
            String fingerprint=file==null?IptvRatings.id(address):"file:"+android.util.Base64.encodeToString(
                    digest.digest(),android.util.Base64.NO_WRAP);
            String secret=file==null?IptvSecrets.protect(id,address):"";
            boolean enabled=old==null || old.enabled;
            check(cancelled);
            IptvStore.Change operation=db->{
                check(cancelled);
                if(epoch!=IptvStore.catalogEpoch()) throw new Problem(Code.STALE);
                if(old!=null) old.verify(db);
                checkDuplicate(db,fingerprint,convert?PRIMARY:id);
                boolean firstOrg=old==null && IptvSources.ORG.equals(address) &&
                        DatabaseUtils.queryNumEntries(db,"providers")==0 &&
                        DatabaseUtils.queryNumEntries(db,"channels")==0;
                if(convert) delete(db,PRIMARY);
                if(old==null || convert) {
                    db.execSQL("INSERT INTO providers(id,kind,name,enabled) VALUES(?,?,?,?)",
                            new Object[]{id,kind,safeName(name,kind),enabled?1:0});
                } else if(!refresh && !fingerprint.equals(fingerprint(db,id)) &&
                        !(xtream && rotatePassword(db,old,address))) {
                    clearRelations(db,id);
                    IptvGuide.reset(db,id);
                    db.execSQL("UPDATE providers SET guide='',guide_success=0 WHERE id=?",new String[]{id});
                }
                IptvHistory.Links history=new IptvHistory.Links(db);
                db.delete("channels","owner=?",new String[]{id});
                db.delete("provider_streams","owner=?",new String[]{id});
                payload.insert(db,enabled);
                if(firstOrg) IptvCatalog.seedFavorites(db,id);
                IptvGuideLinks.discover(db,id,payload.candidates);
                long now=System.currentTimeMillis();
                db.execSQL("UPDATE providers SET address=?,kind=?,fingerprint=?,checked=?,success=?,status='',"+
                        "revision=revision+1 WHERE id=?",new Object[]{secret,kind,fingerprint,now,now,id});
                history.relink(db);
                IptvGuide.relink(db);
                IptvReminderStore.reconcile(db,now);
                check(cancelled);
            };
            if(epoch!=IptvStore.catalogEpoch()) throw new Problem(Code.STALE);
            Snapshot result=convert?IptvStore.write(app,operation):IptvStore.writeLocal(app,operation);
            saved=true;
            app.getSharedPreferences("iptv",Context.MODE_PRIVATE).edit().putBoolean("drop_tv_visited",true).apply();
            return result;
        } catch(Problem | Duplicate | IptvSecrets.Locked | IptvXtream.Problem known) {throw known;}
        catch(IOException | RuntimeException failure) {
            check(cancelled);
            throw new Problem(Code.INVALID);
        } finally {
            if(!saved && !payload.rows.isEmpty()) synchronized(IptvStore.class) {
                boolean removed=old==null || convert || !IptvStore.file(app).isFile();
                if(!removed) try(SQLiteDatabase db=IptvStore.open(app)) {
                    removed=DatabaseUtils.queryNumEntries(db,"providers","id=?",new String[]{id})==0;
                }
                if(removed) IptvSecrets.forget(id);
            }
        }
    }

    // Same server and login retain channel identities. Only the account's own generated
    // XMLTV URL follows password rotation, never a manually configured external guide.
    private static boolean rotatePassword(SQLiteDatabase db,Token old,String address) throws IOException {
        if(!"Xtream".equals(old.type)) return false;
        String previous=IptvSecrets.reveal(old.id,old.address);
        if(!IptvXtream.sameUser(previous,address)) return false;
        if(!old.guide.isEmpty() && IptvXtream.xml(previous).equals(IptvSecrets.reveal(old.id,old.guide))) {
            db.execSQL("UPDATE providers SET guide=? WHERE id=?",
                    new String[]{IptvSecrets.protect(old.id,IptvXtream.xml(address)),old.id});
        }
        return true;
    }

    private static String fingerprint(SQLiteDatabase db,String id) {
        return DatabaseUtils.stringForQuery(db,"SELECT fingerprint FROM providers WHERE id=?",new String[]{id});
    }

    static List<String> mirrors(SQLiteDatabase db,String channel) {
        List<String> mirrors=new ArrayList<>(3);
        try(Cursor c=db.rawQuery("SELECT url FROM provider_streams WHERE id=? ORDER BY rowid LIMIT 3",
                new String[]{channel})) {
            while(c.moveToNext()) mirrors.add(IptvSecrets.reveal(owner(channel),c.getString(0)));
        }
        return mirrors;
    }

    static Snapshot xtreamGuide(Context app,String id,Download source,BooleanSupplier cancelled) throws IOException {
        Token account=token(app,id);
        if(!"Xtream".equals(account.type)) throw new Problem(Code.INVALID);
        return setGuide(app,id,IptvXtream.xml(IptvSecrets.reveal(id,account.address)),source,cancelled,account.revision);
    }

    static Snapshot setGuide(Context app,String id,String address,Download source,BooleanSupplier cancelled) throws IOException {
        return setGuide(app,id,address,source,cancelled,-1);
    }

    static Snapshot setGuide(Context app,String id,String address,Download source,BooleanSupplier cancelled,
                             long expectedRevision) throws IOException {
        Token token=token(app,id);
        if(!token.enabled || (expectedRevision>=0 && token.revision!=expectedRevision)) throw new Problem(Code.STALE);
        if(PRIMARY.equals(id)) return address.isEmpty()?IptvGuide.disconnect(app):
                IptvStore.importUrl(app,true,address,source,cancelled,false);
        if(!id.startsWith("p:")) throw new Problem(Code.STALE);
        if(address.isEmpty()) return IptvStore.writeLocal(app,db->{
            token.verify(db);
            IptvGuide.reset(db,id);
            db.execSQL("UPDATE providers SET guide='',guide_success=0,revision=revision+1 WHERE id=?",new String[]{id});
            IptvReminderStore.reconcile(db,System.currentTimeMillis());
        });
        String validated=IptvSources.guideAddress(IptvParser.url(address));
        if(validated==null) throw new Problem(Code.INVALID);
        check(cancelled);
        try(InputStream in=source.open(validated);
                IptvXmlStage stage=IptvXmlStage.prepare(app,in,cancelled,0)) {
            return IptvStore.writeProvider(app,stage,db->{
                token.verify(db);
                stage.publish(db,validated,false,id);
                db.execSQL("UPDATE providers SET guide=?,guide_success=?,revision=revision+1 WHERE id=?",
                        new Object[]{IptvSecrets.protect(id,validated),System.currentTimeMillis(),id});
                check(cancelled);
            });
        } catch(Problem | IptvSecrets.Locked known) {throw known;}
        catch(IOException | RuntimeException unavailable) {
            check(cancelled);
            throw new Problem(Code.TRANSPORT);
        }
    }

    static Snapshot rename(Context app,String id,String name) throws IOException {
        String label=safeName(name,"");
        if(label.isEmpty()) throw new Problem(Code.INVALID);
        return IptvStore.writeLocal(app,db->{
            db.execSQL("UPDATE providers SET name=? WHERE id=?",new String[]{label,id});
            if(id.startsWith("hls:")) db.execSQL("UPDATE channels SET name=? WHERE id=?",new String[]{label,id});
        });
    }

    static Snapshot automatic(Context app,String id,boolean auto) throws IOException {
        if(PRIMARY.equals(id)) return IptvStore.autoRefresh(app,auto);
        return IptvStore.writeLocal(app,db->db.execSQL("UPDATE providers SET daily=? WHERE id=?",
                new Object[]{auto?1:0,id}));
    }

    static Snapshot enabled(Context app,String id,boolean enabled) throws IOException {
        Token before=token(app,id);
        return IptvStore.write(app,db->{
            before.verify(db);
            db.execSQL("UPDATE providers SET enabled=?,revision=revision+1 WHERE id=?",
                    new Object[]{enabled?1:0,id});
            db.execSQL("UPDATE channels SET enabled=? WHERE owner=?",new Object[]{enabled?1:0,id});
            if(ORG.equals(id) || PRIMARY.equals(id)) {
                IptvHistory.Links history=new IptvHistory.Links(db);
                IptvSources.merge(db,get(db,"playlist"));
                history.relink(db);
            }
            IptvGuide.relink(db);
            IptvReminderStore.reconcile(db,System.currentTimeMillis());
        });
    }

    static void clearReminders(SQLiteDatabase db,String id) {
        Map<String,Integer> reminders=IptvReminderStore.counts(db);
        try(Cursor c=db.rawQuery("SELECT id FROM channels WHERE owner=?",new String[]{id})) {
            while(c.moveToNext()) {
                String channel=c.getString(0);
                if(reminders.containsKey(channel)) IptvReminderStore.removeChannel(db,channel);
            }
        }
    }

    private static void clearRelations(SQLiteDatabase db,String id) {
        clearReminders(db,id);
        db.execSQL("DELETE FROM stars WHERE id IN (SELECT id FROM channels WHERE owner=?)",new String[]{id});
        db.delete("watch_history","family=?",new String[]{id});
        if(id.startsWith("hls:"))IptvHistory.remove(db,id);
        if(ORG.equals(id)) {
            db.delete("stars","id GLOB 'org:*'",null);
            db.delete("guide_manual","id GLOB 'org:*'",null);
        }
        db.execSQL("DELETE FROM guide_manual WHERE id IN (SELECT id FROM channels WHERE owner=?)",new String[]{id});
    }

    private static void delete(SQLiteDatabase db,String id) throws IOException {
            clearRelations(db,id);
            db.delete("channels","owner=?",new String[]{id});
            db.delete("provider_streams","owner=?",new String[]{id});
            db.delete("providers","id=?",new String[]{id});
            if(id.startsWith("p:")) IptvGuideLinks.forget(db,id);
            if(PRIMARY.equals(id)) {
                db.execSQL("DELETE FROM mirrors");
                IptvGuide.reset(db);
                IptvGuideLinks.reset(db);
                db.execSQL("DELETE FROM info WHERE k LIKE 'playlist%' OR k='daily' OR k='private_file'");
                IptvSources.merge(db,"");
            } else if(ORG.equals(id)) {
                IptvSources.save(db,Collections.emptyList());
            } else if(id.startsWith("p:")) IptvGuide.reset(db,id);
            IptvGuide.relink(db);
            IptvReminderStore.reconcile(db,System.currentTimeMillis());
    }

    static Snapshot remove(Context app,String id) throws IOException {
        Token token=token(app,id);
        Snapshot result=IptvStore.write(app,db->{token.verify(db);delete(db,id);});
        if(id.startsWith("p:") || id.startsWith("hls:")) IptvSecrets.forget(id);
        app.getSharedPreferences("iptv",Context.MODE_PRIVATE).edit().putBoolean("drop_tv_visited",true).apply();
        return result;
    }

    static Snapshot refresh(Context app,String id,Download source,BooleanSupplier cancelled) throws IOException {
        Token token=token(app,id);
        if(!token.enabled) throw new Problem(Code.STALE);
        if(PRIMARY.equals(id)) return IptvStore.refresh(app,source,cancelled,false);
        if(ORG.equals(id)) return IptvStore.supplement(app,true,source,cancelled);
        if(token.address.isEmpty()) throw new Problem(Code.EMPTY);
        try {
            String address=IptvSecrets.reveal(id,token.address);
            Snapshot result=load(app,token,"",address,null,source,cancelled,true);
            if(result==null) throw new Problem(Code.INVALID);
            if(!token.guide.isEmpty()) {
                try {
                    return setGuide(app,id,IptvSecrets.reveal(id,token.guide),source,cancelled,token.revision+1);
                } catch(Problem failed) {
                    throw new Problem(failed.code,true);
                }
            }
            return result;
        } catch(IOException | RuntimeException failed) {
            synchronized(IptvStore.class) {
                try(SQLiteDatabase db=IptvStore.open(app)) {
                    db.execSQL("UPDATE providers SET status='error',checked=? WHERE id=? AND revision=?",
                            new Object[]{System.currentTimeMillis(),id,token.revision});
                }
            }
            if(failed instanceof Problem) throw (Problem)failed;
            if(failed instanceof IptvXtream.Problem) throw (IptvXtream.Problem)failed;
            if(failed instanceof IptvSecrets.Locked) throw (IptvSecrets.Locked)failed;
            throw new Problem(Code.TRANSPORT);
        }
    }

    static synchronized boolean refreshDue(Context app,Download source,long now) {
        List<String> ids=new ArrayList<>();
        synchronized(IptvStore.class) {
            if(!IptvStore.file(app).isFile()) return false;
            try(SQLiteDatabase db=IptvStore.open(app);
                Cursor c=db.rawQuery("SELECT id FROM providers WHERE (id='org' OR (id GLOB 'p:*' AND address<>'')) "+
                        "AND enabled=1 AND daily=1 AND (checked<=? OR checked>?)",
                        new String[]{Long.toString(now-DAY),Long.toString(now)})) {
                while(c.moveToNext()) ids.add(c.getString(0));
                for(String id:ids) db.execSQL("UPDATE providers SET checked=? WHERE id=?",new Object[]{now,id});
            } catch(IOException | RuntimeException failed){return false;}
        }
        boolean changed=false;
        for(String id:ids) {
            if(Thread.currentThread().isInterrupted()) break;
            try {refresh(app,id,source,()->false);changed=true;}
            catch(Problem issue) {changed|=issue.playlistUpdated;}
            catch(IOException | RuntimeException ignored) { /* Continue with independent sources. */ }
        }
        return changed;
    }
}
