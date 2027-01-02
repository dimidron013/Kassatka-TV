package tv.nature.home;

import android.content.Context;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteFullException;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import tv.nature.home.IptvGuide.Code;
import tv.nature.home.IptvGuide.Problem;

import static tv.nature.home.IptvCatalog.get;
import static tv.nature.home.IptvCatalog.put;

/** Database access is serialized off the UI thread. Refresh downloads leave the catalog readable. */
final class IptvStore {
    private static final String DROP_VISITED="drop_tv_visited";
    static final long DAILY_MS=TimeUnit.DAYS.toMillis(1);
    static final long GUIDE_WINDOW_MS=TimeUnit.DAYS.toMillis(8);
    static final int MAGIC=0x49505401, MAX_CACHE=24*1024*1024, MAX_STARS=2000;
    private static final Snapshot EMPTY=new Snapshot(0,Collections.emptyList(),false,false,false);
    private static File cachedFile;
    private static WeakReference<Snapshot> recent=new WeakReference<>(null);
    private static volatile long revision,sourceRevision;
    private static volatile long catalogEpoch;
    private static final AtomicBoolean refreshing=new AtomicBoolean();

    static long revision() {return revision;}
    static long sourceRevision() {return sourceRevision;}
    static long catalogEpoch() {return catalogEpoch;}

    static final class Program {
        final String title;
        final long start,end;
        Program(String title,long start,long end) {this.title=title;this.start=start;this.end=end;}
    }

    static final class Channel {
        final String id,name,url,group,tvgId,alias,country,logo;
        Channel mirror(String alternate) {
            if(!alternatives.contains(alternate))throw new IllegalArgumentException();
            return new Channel(id,name,alternate,group,tvgId,alias,country,unavailable,
                    schedule,Collections.emptyList(),logo).withSourceLabel(sourceLabel);
        }
        private String sourceLabel="";
        Channel withSourceLabel(String label) {
            sourceLabel=label==null?"":label;
            return this;
        }
        String displayName() {return sourceLabel.isEmpty()?name:name+" · "+sourceLabel;}
        String archive="";
        Channel withArchive(String rule){
            archive=rule==null?"":rule;
            return this;
        }
        final boolean unavailable;
        volatile boolean hasGuide;
        final List<String> alternatives;
        private volatile List<Program> schedule;

        Channel(String id,String name,String url,String group,String tvgId,String alias) {
            this(id,name,url,group,tvgId,alias,"");
        }

        Channel(String id,String name,String url,String group,String tvgId,String alias,String country) {
            this(id,name,url,group,tvgId,alias,country,"");
        }

        Channel(String id,String name,String url,String group,String tvgId,String alias,String country,String logo) {
            this(id,name,url,group,tvgId,alias,country,false,Collections.emptyList(),Collections.emptyList(),logo);
        }

        Channel(String id,String name,String url,String group,String tvgId,String alias,String country,
                boolean unavailable,List<Program> schedule) {
            this(id,name,url,group,tvgId,alias,country,unavailable,schedule,Collections.emptyList());
        }

        Channel(String id,String name,String url,String group,String tvgId,String alias,String country,
                boolean unavailable,List<Program> schedule,List<String> alternatives) {
            this(id,name,url,group,tvgId,alias,country,unavailable,schedule,alternatives,"");
        }

        Channel(String id,String name,String url,String group,String tvgId,String alias,String country,
                boolean unavailable,List<Program> schedule,List<String> alternatives,String logo) {
            this.logo=logo;
            this.id=id;this.name=name;this.url=url;this.group=group;
            this.tvgId=tvgId;this.alias=alias;this.country=country;
            this.unavailable=unavailable;this.schedule=schedule;
            hasGuide=hasPrograms(schedule);
            this.alternatives=alternatives.isEmpty()?Collections.emptyList():
                    Collections.unmodifiableList(new ArrayList<>(alternatives));
        }
        void updateSchedule(List<Program> items) {
            schedule=Collections.unmodifiableList(items);
            hasGuide=hasPrograms(items);
        }

        private static boolean hasPrograms(List<Program> items) {
            if(items.isEmpty())return false;
            long now=System.currentTimeMillis();
            for(Program item:items)if(item.start<now+GUIDE_WINDOW_MS && item.end>now)return true;
            return false;
        }

        private static int after(List<Program> schedule,long now) {
            int low=0,high=schedule.size();
            while(low<high) {
                int mid=(low+high)>>>1;
                if(schedule.get(mid).start<=now) low=mid+1;
                else high=mid;
            }
            return low;
        }
        Program current(long nowMs) {
            List<Program> items=schedule;
            int i=after(items,nowMs)-1;
            return i>=0 && nowMs<items.get(i).end?items.get(i):null;
        }
        Program next(long nowMs) {
            List<Program> items=schedule;
            int i=after(items,nowMs);
            return i<items.size()?items.get(i):null;
        }
        List<Program> upcoming(long nowMs) {
            List<Program> items=schedule;
            int first=after(items,nowMs);
            if(first>0 && items.get(first-1).end>nowMs) first--;
            return Collections.unmodifiableList(items.subList(first,items.size()));
        }
    }

    static final class Snapshot {
        final int count;
        final List<Channel> favorites;
        final boolean hasGuide,canRefresh,autoRefresh,ratingsSupported,multipleSources;
        final IptvSources.Status sources;

        Snapshot(int count,List<Channel> favorites,boolean hasGuide,boolean canRefresh,boolean autoRefresh) {
            this(count,favorites,hasGuide,canRefresh,autoRefresh,false);
        }

        Snapshot(int count,List<Channel> favorites,boolean hasGuide,boolean canRefresh,boolean autoRefresh,
                 boolean ratingsSupported) {
            this(count,favorites,hasGuide,canRefresh,autoRefresh,ratingsSupported,IptvSources.Status.EMPTY);
        }

        Snapshot(int count,List<Channel> favorites,boolean hasGuide,boolean canRefresh,boolean autoRefresh,
                 boolean ratingsSupported,IptvSources.Status sources) {
            this(count,favorites,hasGuide,canRefresh,autoRefresh,ratingsSupported,sources,false);
        }

        Snapshot(int count,List<Channel> favorites,boolean hasGuide,boolean canRefresh,boolean autoRefresh,
                 boolean ratingsSupported,IptvSources.Status sources,boolean multipleSources) {
            this.multipleSources=multipleSources;
            this.sources=sources;
            this.count=count;
            this.favorites=Collections.unmodifiableList(favorites);
            this.hasGuide=hasGuide;
            this.canRefresh=canRefresh;
            this.autoRefresh=autoRefresh;
            this.ratingsSupported=ratingsSupported;
        }
    }

    static final class Page {
        final List<Channel> items;
        final int total,offset;

        Page(List<Channel> items,int total,int offset) {
            this.items=Collections.unmodifiableList(items);
            this.total=total;
            this.offset=offset;
        }
    }

    static File file(Context context) {
        return new File(context.getNoBackupFilesDir(),"iptv-v2.db");
    }

    private static File legacy(Context context) {
        return new File(context.getNoBackupFilesDir(),"iptv-v1.bin");
    }

    // Callers hold the IptvStore class lock, including local history operations.
    static SQLiteDatabase open(Context context) throws IOException {
        IptvXmlStage.cleanup(context);
        return IptvMigration.open(context,db->{
            IptvCatalog.create(db);
            File previous=legacy(context);
            if(previous.isFile())migrate(db,previous);
        },db->{
            IptvProviders.create(db);
            IptvFolders.create(db);
            IptvArchive.create(db);
        });
    }

    static synchronized void restoreForRollback(Context context,boolean confirmed) throws IOException {
        IptvMigration.restore(context,confirmed);
        catalogEpoch++;
        remember(context,EMPTY);
        sourceRevision++;
        revision++;
    }

    private static Snapshot remember(Context context,Snapshot value) {
        cachedFile=file(context);
        recent=new WeakReference<>(value);
        return value;
    }

    static Snapshot read(Context context) {
        try { return readChecked(context); }
        catch (IOException unavailable) { return EMPTY; }
    }

    static synchronized Snapshot readChecked(Context context) throws IOException {
        File path=file(context);
        Snapshot saved=recent.get();
        if(saved!=null && saved!=EMPTY && path.equals(cachedFile) && path.isFile()) return saved;
        if(!path.exists() && !legacy(context).exists()) return EMPTY;
        try(SQLiteDatabase db=open(context)) {
            return remember(context,IptvCatalog.snapshot(db));
        } catch(RuntimeException unavailable) {throw new IOException();}
    }

    static synchronized Page page(Context context,String query,String country,String group,
            boolean availableOnly,boolean favoritesOnly,int offset,int limit) throws IOException {
        return page(context,query,country,group,availableOnly,favoritesOnly,false,offset,limit);
    }

    static synchronized Page page(Context context,String query,String country,String group,
            boolean availableOnly,boolean favoritesOnly,boolean orgOnly,int offset,int limit) throws IOException {
        return page(context,query,country,group,availableOnly,favoritesOnly,orgOnly,offset,limit,"");
    }

    static synchronized Page page(Context context,String query,String country,String group,
            boolean availableOnly,boolean favoritesOnly,boolean orgOnly,int offset,int limit,String owner) throws IOException {
        return page(context,query,country,group,availableOnly,favoritesOnly,orgOnly,offset,limit,owner,false);
    }

    static synchronized Page page(Context context,String query,String country,String group,
            boolean availableOnly,boolean favoritesOnly,boolean orgOnly,int offset,int limit,String owner,
            boolean guideOnly) throws IOException {
        return page(context,query,country,group,availableOnly,favoritesOnly,orgOnly,offset,limit,owner,guideOnly,false);
    }

    static synchronized Page page(Context context,String query,String country,String group,
            boolean availableOnly,boolean favoritesOnly,boolean orgOnly,int offset,int limit,String owner,
            boolean guideOnly,boolean workingOnly) throws IOException {
        return page(context,query,country,group,availableOnly,favoritesOnly,orgOnly,offset,limit,owner,guideOnly,workingOnly,java.util.Collections.emptyList());
    }

    static synchronized Page page(Context context,String query,String country,String group,
            boolean availableOnly,boolean favoritesOnly,boolean orgOnly,int offset,int limit,String owner,
            boolean guideOnly,boolean workingOnly,java.util.List<String> excluded) throws IOException {
        try(SQLiteDatabase db=open(context)) {
            return IptvCatalog.page(db,query,country,group,availableOnly,favoritesOnly,orgOnly,offset,limit,
                    context.getResources().getConfiguration().getLocales().get(0),owner,guideOnly,workingOnly,excluded);
        } catch(SQLiteException failed) {throw new IOException();}
    }

    static synchronized Channel preview(Context context,String id) throws IOException {
        try(SQLiteDatabase db=open(context)) {
            return IptvCatalog.preview(db,id);
        } catch(SQLiteException failed) {throw new IOException();}
    }

    static synchronized List<String> facets(Context context,boolean countries,String country) throws IOException {
        return facets(context,countries,country,"");
    }

    static synchronized List<String> facets(Context context,boolean countries,String country,String owner) throws IOException {
        try(SQLiteDatabase db=open(context)) {
            return IptvCatalog.facets(db,countries,country,owner);
        } catch(SQLiteException failed) {throw new IOException();}
    }

    interface Change { void apply(SQLiteDatabase db) throws IOException; }

    static Snapshot write(Context context,Change change) throws IOException {
        return write(context,null,change);
    }

    static Snapshot write(Context context,IptvXmlStage stage,Change change) throws IOException {
        return write(context,stage,true,change);
    }

    static Snapshot writeLocal(Context context,Change change) throws IOException {
        return write(context,null,false,change);
    }

    static Snapshot writeProvider(Context context,IptvXmlStage stage,Change change) throws IOException {
        return write(context,stage,false,change);
    }

    private static synchronized Snapshot write(Context context,IptvXmlStage stage,boolean sourceEdit,
                                               Change change) throws IOException {
        // A request cancelled while waiting for the store lock must not start a download.
        if(Thread.currentThread().isInterrupted()) throw new IOException();
        try(SQLiteDatabase db=open(context)) {
            if(stage!=null) stage.attach(db);
            boolean hadGuideKey=sourceEdit && IptvCatalog.protectedGuide(db);
            boolean hadHints=sourceEdit && IptvCatalog.protectedHints(db);
            boolean hadFile=sourceEdit && "1".equals(get(db,"private_file"));
            db.beginTransaction();
            Snapshot result;
            try {
                change.apply(db);
                IptvFolders.reconcile(db);
                result=IptvCatalog.snapshot(db);
                if(Thread.currentThread().isInterrupted()) throw new IOException();
                db.setTransactionSuccessful();
            } finally {db.endTransaction();}
            if(sourceEdit) sourceRevision++;
            revision++;
            remember(context,result);
            if(hadGuideKey && !IptvCatalog.protectedGuide(db)) IptvSecrets.forget(IptvCatalog.GUIDE_KEY);
            if(hadHints && !IptvCatalog.protectedHints(db)) IptvSecrets.forget("primary-links");
            if(hadFile && !"1".equals(get(db,"private_file"))) IptvSecrets.forget(IptvCatalog.USB_KEY);
            return result;
        } catch(Problem | IptvProviders.Duplicate | IptvSecrets.Locked known) {throw known;}
        catch(SQLiteFullException full) {throw new Problem(Code.SPACE);}
        catch(IOException | RuntimeException failed) {
            // Neither SQLite binding values nor exception messages may expose private URLs.
            throw new IOException();
        }
    }

    interface Download {
        InputStream open(String url) throws IOException;
        default IptvResource.Reply request(String url,String etag,String modified) throws IOException {
            return new IptvResource.Reply(open(url),"","");
        }
    }

    static final Download HTTP=new Download() {
        @Override public InputStream open(String url) throws IOException {return download(url);}
        @Override public IptvResource.Reply request(String url,String etag,String modified) throws IOException {
            return IptvResource.fetch(url,etag,modified);
        }
    };

    // Home and settings can race on first use. Return the snapshot and the claim under the same lock.
    static synchronized android.util.Pair<Snapshot,Boolean> firstVisit(Context context,boolean allowClaim) throws IOException {
        Snapshot current=readChecked(context);
        return android.util.Pair.create(current,allowClaim && claimDropTv(context,current));
    }

    // A failed read must never authorize replacement.
    static synchronized boolean claimDropTv(Context context,Snapshot current) {
        if(current.count!=0 || current.hasGuide || current.canRefresh ||
                (current==EMPTY && (file(context).exists() || legacy(context).exists()))) return false;
        android.content.SharedPreferences prefs=context.getSharedPreferences("iptv",Context.MODE_PRIVATE);
        if(prefs.getBoolean(DROP_VISITED,false)) return false;
        // A hidden collection is not a new installation, even when it has no visible rows.
        if(file(context).isFile()) try(SQLiteDatabase db=open(context)) {
            if(DatabaseUtils.queryNumEntries(db,"providers","enabled=0",null)!=0) return false;
        } catch(IOException | RuntimeException unavailable) {return false;}
        prefs.edit().putBoolean(DROP_VISITED,true).apply();
        return true;
    }

    static InputStream download(String url) throws IOException {
        IptvResource.Reply reply=IptvResource.fetch(url,"","");
        if(reply.unchanged) {
            reply.close();
            throw new IOException();
        }
        return reply;
    }

    // A null result requests a channel name from the UI. No catalog changes precede confirmation.
    static Snapshot importUrl(Context context,boolean guide,String url,Download source) throws IOException {
        return importUrl(context,guide,url,source,()->false,false);
    }

    static Snapshot importUrl(Context context,boolean guide,String url,Download source,
                              BooleanSupplier cancelled,boolean confirmPartial) throws IOException {
        String address=IptvParser.url(url);
        if(address==null) throw new IOException();
        return new IptvUpdates(context,source,System.currentTimeMillis(),cancelled,confirmPartial)
                .start(address,guide,null,null);
    }

    static Snapshot addHls(Context context,String name,String url) throws IOException {
        String address=IptvParser.url(url);
        if(address==null || name.trim().isEmpty() || name.length()>80 || name.contains("\n") || name.contains("\r"))
            throw new IOException();
        String candidate="hls:"+java.util.UUID.randomUUID();
        try {
            return write(context,db->{
                IptvCatalog.addHls(db,name.trim(),address,MAX_STARS,candidate);
                IptvGuide.relink(db);
                IptvReminderStore.reconcile(db,System.currentTimeMillis());
            });
        } catch(IOException | RuntimeException error) {
            IptvSecrets.forget(candidate);
            throw error;
        }
    }

    static Snapshot removeHls(Context context,String id) throws IOException {
        if(!id.startsWith("hls:")) throw new IOException();
        return IptvProviders.remove(context,id);
    }

    static Snapshot supplement(Context context,boolean enable,Download source,BooleanSupplier cancelled) throws IOException {
        long initial=sourceRevision;
        List<Channel> extra=enable?loadSupplement(context,source):Collections.emptyList();
        return write(context,db->{
            if(cancelled.getAsBoolean() || sourceRevision!=initial || IptvCatalog.count(db)==0 ||
                    IptvSources.ORG.equals(get(db,"playlist"))) throw new IOException();
            IptvHistory.Links history=new IptvHistory.Links(db);
            IptvSources.save(db,extra);
            IptvSources.merge(db,get(db,"playlist"));
            history.relink(db);
            IptvGuide.relink(db);
            IptvReminderStore.reconcile(db,System.currentTimeMillis());
            if(cancelled.getAsBoolean()) throw new IOException();
        });
    }

    static List<Channel> loadSupplement(Context context,Download source) throws IOException {
        try(InputStream input=stage(context,source,IptvSources.ORG,2*1024*1024)) {
            return IptvSources.parse(input);
        }
    }

    static Snapshot importDropTv(Context context,boolean replace,Download source,BooleanSupplier cancelled) throws IOException {
        if(!replace && IptvProviders.disabledPrimary(context))
            return IptvProviders.additionalDropTv(context,source,cancelled);
        return new IptvUpdates(context,source,System.currentTimeMillis(),cancelled,false)
                .start(IptvRatings.DROP_TV,false,null,replace);
    }

    static Snapshot importFile(Context context,boolean guide,InputStream data) throws IOException {
        return importFile(context,guide,data,()->false,false);
    }

    static Snapshot importFile(Context context,boolean guide,InputStream data,
                               BooleanSupplier cancelled,boolean confirmPartial) throws IOException {
        return new IptvUpdates(context,HTTP,System.currentTimeMillis(),cancelled,confirmPartial)
                .start("",guide,data,null);
    }

    static Snapshot importDemo(Context context) throws IOException {
        return write(context,db->{
            if(DatabaseUtils.queryNumEntries(db,"channels")!=0 || !get(db,"guide").isEmpty() ||
                    DatabaseUtils.queryNumEntries(db,"shows")!=0) throw new IOException();
            try(InputStream input=context.getResources().openRawResource(R.raw.iptv_demo)) {
                IptvCatalog.replace(db,false,"",input);
            }
            db.execSQL("INSERT INTO stars SELECT id FROM channels ORDER BY rowid");
        });
    }

    static Snapshot refresh(Context context,Download source) throws IOException {
        return refresh(context,source,()->false,false);
    }

    static Snapshot refresh(Context context,Download source,BooleanSupplier cancelled,
                            boolean confirmPartial) throws IOException {
        return refresh(context,source,System.currentTimeMillis(),false,false,cancelled,confirmPartial);
    }

    static Snapshot refreshGuide(Context context,Download source,BooleanSupplier cancelled,
                                 boolean confirmPartial) throws IOException {
        return refresh(context,source,System.currentTimeMillis(),false,true,cancelled,confirmPartial);
    }

    // Unlink the private temporary file before writing any provider URLs. The read handle
    // stays valid until the transaction finishes, even if Android trims the cache.
    static InputStream stage(Context context,Download source,String address,int limit) throws IOException {
        if(address.isEmpty()) return null;
        if(Thread.currentThread().isInterrupted()) throw new IOException();
        File path=File.createTempFile("iptv-", ".part",context.getCacheDir());
        FileInputStream saved=null;
        try {
            saved=new FileInputStream(path);
            try(FileOutputStream output=new FileOutputStream(path)) {
                Files.delete(path.toPath());
                try(InputStream input=new IptvParser.Limited(source.open(address),limit)) {
                    byte[] buffer=new byte[32768];
                    for(int n;(n=input.read(buffer))!=-1;) output.write(buffer,0,n);
                }
            }
            return saved;
        } catch(IOException | RuntimeException failure) {
            if(saved!=null) saved.close();
            Files.deleteIfExists(path.toPath());
            throw new IOException();
        }
    }

    private static Snapshot refresh(Context context,Download source,long now,boolean daily,boolean guideOnly,
                                    BooleanSupplier cancelled,boolean confirmPartial) throws IOException {
        if(Thread.currentThread().isInterrupted() || !refreshing.compareAndSet(false,true)) throw new IOException();
        try {return new IptvUpdates(context,source,now,cancelled,confirmPartial).refresh(daily,guideOnly);}
        finally {refreshing.set(false);}
    }

    static Snapshot autoRefresh(Context context,boolean enable) throws IOException {
        return write(context,db->{
            if(enable && get(db,"playlist").isEmpty() && get(db,"guide").isEmpty() && get(db,"org").isEmpty()) throw new IOException();
            put(db,"daily",enable?"1":"0");
        });
    }

    static boolean refreshIfDue(Context context) {
        return refreshIfDue(context,HTTP,System.currentTimeMillis());
    }

    static boolean refreshHome(Context context,Download source,long now) {
        if(Thread.currentThread().isInterrupted()) return false;
        try {
            android.util.Pair<Snapshot,Boolean> initial=firstVisit(context,true);
            if(!initial.second) {
                boolean primary=initial.first.autoRefresh && refreshIfDue(context,source,now);
                return IptvProviders.refreshDue(context,source,now) || primary;
            }
            importDropTv(context,false,source,()->false);
            return true;
        } catch(IOException | RuntimeException failed) {return false;}
    }

    static boolean refreshIfDue(Context context,Download source,long now) {
        if(Thread.currentThread().isInterrupted() || !read(context).autoRefresh) return false;
        try {
            return refresh(context,source,now,true,false,()->false,false)!=null;
        } catch(IOException | RuntimeException failed) {return false;}
    }

    static Snapshot toggle(Context context,String id) throws IOException {
        return writeLocal(context,db->{
            String[] ids={id};
            if(DatabaseUtils.queryNumEntries(db,"channels","id=? AND enabled=1",ids)==0) throw new IOException();
            if(db.delete("stars","id=?",ids)==0) {
                if(DatabaseUtils.queryNumEntries(db,"stars")>=MAX_STARS) throw new IOException();
                db.execSQL("INSERT INTO stars VALUES(?)",ids);
            }
        });
    }

    // Only real playback attempts affect the filter. A refresh or a successful retry clears it.
    static synchronized void playback(Context context,Channel channel,boolean playable,long observedRevision) {
        // Queued results may outlive a reimport with identical channel IDs and addresses.
        if(observedRevision!=revision || !file(context).isFile()) return;
        try(SQLiteDatabase db=open(context)) {
            if(channel.id.startsWith("p:") || channel.id.startsWith("hls:")) {
                db.execSQL("UPDATE channels SET failed=? WHERE id=? AND enabled=1",
                        new Object[]{playable?0L:System.currentTimeMillis(),channel.id});
            } else db.execSQL("UPDATE channels SET failed=? WHERE id=? AND (url=? OR url LIKE 'sealed:%')",
                        new Object[]{playable?0L:System.currentTimeMillis(),channel.id,channel.url});
        } catch(IOException | RuntimeException ignored) {
            // Diagnostics must not interrupt playback.
        }
    }

    static synchronized void clear(Context context) throws IOException {
        IptvMigration.discard(context);
        context.getSharedPreferences("iptv",Context.MODE_PRIVATE).edit().putBoolean(DROP_VISITED,true).apply();
        File previous=legacy(context);
        Files.deleteIfExists(new File(previous.getParentFile(),previous.getName()+".tmp").toPath());
        Files.deleteIfExists(previous.toPath());
        File path=file(context);
        if(path.exists() && !SQLiteDatabase.deleteDatabase(path)) throw new IOException();
        catalogEpoch++;
        remember(context,EMPTY);
        sourceRevision++;
        revision++;
        IptvSecrets.forgetAll();
    }

    private static int bounded(DataInputStream in,int max) throws IOException {
        int n=in.readInt();
        if(n<0 || n>max) throw new IOException();
        return n;
    }
    private static String address(DataInputStream in,boolean optional) throws IOException {
        String s=in.readUTF();
        if(optional && s.isEmpty()) return "";
        String safe=IptvParser.url(s);
        if(safe==null) throw new IOException();
        return safe;
    }

    // Read the 4.1 format exactly once, in the same transaction that creates the schema.
    private static void migrate(SQLiteDatabase db,File file) throws IOException {
        if(file.length()>MAX_CACHE) throw new IOException();
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(file)));
                IptvCatalog.Writer sink=new IptvCatalog.Writer(db)) {
            if(in.readInt()!=MAGIC) throw new IOException();
            put(db,"playlist",address(in,true));
            put(db,"guide",address(in,true));
            put(db,"checked",Long.toString(System.currentTimeMillis()));
            for(int i=bounded(in,2000);i>0;i--)
                sink.add(new Channel(in.readUTF(),in.readUTF(),address(in,false),in.readUTF(),in.readUTF(),in.readUTF()));
            for(int i=bounded(in,MAX_STARS);i>0;i--)
                db.execSQL("INSERT INTO stars VALUES(?)",new Object[]{in.readUTF()});
            for(int i=bounded(in,10000);i>0;i--)
                db.execSQL("INSERT OR REPLACE INTO guide_names VALUES(?,?)",new Object[]{in.readUTF(),in.readUTF()});
            int remaining=50000;
            for(int i=bounded(in,remaining);i>0;i--) {
                String key=in.readUTF();
                int size=bounded(in,remaining);
                remaining-=size;
                for(int n=0;n<size;n++) {
                    String title=in.readUTF();
                    db.execSQL("INSERT INTO shows VALUES(?,?,?,?,?)",
                            new Object[]{key,title,in.readLong(),in.readLong(),title.toLowerCase(Locale.ROOT)});
                }
            }
            if(in.read()!=-1) throw new IOException();
            IptvGuide.migrateAliases(db);
        }
    }
}
