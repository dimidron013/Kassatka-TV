package tv.nature.home;

import android.content.Context;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.URI;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import static tv.nature.home.IptvCatalog.get;
import static tv.nature.home.IptvCatalog.put;

/** Database access is serialized off the UI thread. Refresh downloads leave the catalog readable. */
final class IptvStore {
    private static final String DROP_VISITED="drop_tv_visited";
    private static final long DAILY_MS=TimeUnit.DAYS.toMillis(1);
    private static final int MAGIC=0x49505401, MAX_CACHE=24*1024*1024, MAX_STARS=2000;
    private static final Snapshot EMPTY=new Snapshot(0,Collections.emptyList(),false,false,false);
    private static File cachedFile;
    private static WeakReference<Snapshot> recent=new WeakReference<>(null);
    private static volatile long revision;
    private static final AtomicBoolean refreshing=new AtomicBoolean();

    static long revision() {return revision;}

    static final class Program {
        final String title;
        final long start,end;
        Program(String title,long start,long end) {this.title=title;this.start=start;this.end=end;}
    }

    static final class Channel {
        final String id,name,url,group,tvgId,alias,country;
        final boolean unavailable;
        final List<String> alternatives;
        private final List<Program> schedule;

        Channel(String id,String name,String url,String group,String tvgId,String alias) {
            this(id,name,url,group,tvgId,alias,"");
        }

        Channel(String id,String name,String url,String group,String tvgId,String alias,String country) {
            this(id,name,url,group,tvgId,alias,country,false,Collections.emptyList());
        }

        Channel(String id,String name,String url,String group,String tvgId,String alias,String country,
                boolean unavailable,List<Program> schedule) {
            this(id,name,url,group,tvgId,alias,country,unavailable,schedule,Collections.emptyList());
        }

        Channel(String id,String name,String url,String group,String tvgId,String alias,String country,
                boolean unavailable,List<Program> schedule,List<String> alternatives) {
            this.id=id;this.name=name;this.url=url;this.group=group;
            this.tvgId=tvgId;this.alias=alias;this.country=country;
            this.unavailable=unavailable;this.schedule=schedule;
            this.alternatives=alternatives.isEmpty()?Collections.emptyList():
                    Collections.unmodifiableList(new ArrayList<>(alternatives));
        }
        private int after(long now) {
            int low=0,high=schedule.size();
            while(low<high) {
                int mid=(low+high)>>>1;
                if(schedule.get(mid).start<=now) low=mid+1;
                else high=mid;
            }
            return low;
        }
        Program current(long nowMs) {
            int i=after(nowMs)-1;
            return i>=0 && nowMs<schedule.get(i).end?schedule.get(i):null;
        }
        Program next(long nowMs) {
            int i=after(nowMs);
            return i<schedule.size()?schedule.get(i):null;
        }
        List<Program> upcoming(long nowMs) {
            int first=after(nowMs);
            if(first>0 && schedule.get(first-1).end>nowMs) first--;
            return Collections.unmodifiableList(schedule.subList(first,schedule.size()));
        }
    }

    static final class Snapshot {
        final int count;
        final List<Channel> favorites;
        final boolean hasGuide,canRefresh,autoRefresh,ratingsSupported;

        Snapshot(int count,List<Channel> favorites,boolean hasGuide,boolean canRefresh,boolean autoRefresh) {
            this(count,favorites,hasGuide,canRefresh,autoRefresh,false);
        }

        Snapshot(int count,List<Channel> favorites,boolean hasGuide,boolean canRefresh,boolean autoRefresh,
                 boolean ratingsSupported) {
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

    private static File file(Context context) {
        return new File(context.getNoBackupFilesDir(),"iptv-v2.db");
    }

    private static File legacy(Context context) {
        return new File(context.getNoBackupFilesDir(),"iptv-v1.bin");
    }

    private static SQLiteDatabase open(Context context) throws IOException {
        SQLiteDatabase db=SQLiteDatabase.openDatabase(file(context).getPath(),null,
                SQLiteDatabase.CREATE_IF_NECESSARY|SQLiteDatabase.NO_LOCALIZED_COLLATORS);
        try {
            int version=db.getVersion();
            if(version==0 || version==1) {
                db.beginTransaction();
                try {
                    if(version==0) {
                        IptvCatalog.create(db);
                        File previous=legacy(context);
                        if(previous.isFile()) migrate(db,previous);
                    } else IptvCatalog.addSources(db);
                    db.setVersion(2);
                    db.setTransactionSuccessful();
                } finally {db.endTransaction();}
            } else if(version!=2) throw new IOException();
            return db;
        } catch(IOException | RuntimeException e) {
            db.close();
            throw new IOException();
        }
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
        try(SQLiteDatabase db=open(context)) {
            return IptvCatalog.page(db,query,country,group,availableOnly,favoritesOnly,offset,limit,
                    context.getResources().getConfiguration().getLocales().get(0));
        } catch(SQLiteException failed) {throw new IOException();}
    }

    static synchronized Channel preview(Context context,String id) throws IOException {
        try(SQLiteDatabase db=open(context)) {
            return IptvCatalog.preview(db,id);
        } catch(SQLiteException failed) {throw new IOException();}
    }

    static synchronized List<String> facets(Context context,boolean countries,String country) throws IOException {
        try(SQLiteDatabase db=open(context)) {
            return IptvCatalog.facets(db,countries,country);
        } catch(SQLiteException failed) {throw new IOException();}
    }

    private interface Change { void apply(SQLiteDatabase db) throws IOException; }

    private static synchronized Snapshot write(Context context,Change change) throws IOException {
        // A request cancelled while waiting for the store lock must not start a download.
        if(Thread.currentThread().isInterrupted()) throw new IOException();
        try(SQLiteDatabase db=open(context)) {
            db.beginTransaction();
            Snapshot result;
            try {
                change.apply(db);
                result=IptvCatalog.snapshot(db);
                if(Thread.currentThread().isInterrupted()) throw new IOException();
                db.setTransactionSuccessful();
            } finally {db.endTransaction();}
            revision++;
            return remember(context,result);
        } catch(IOException | RuntimeException failed) {
            // Neither SQLite binding values nor exception messages may expose private URLs.
            throw new IOException();
        }
    }

    interface Download { InputStream open(String url) throws IOException; }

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
        prefs.edit().putBoolean(DROP_VISITED,true).apply();
        return true;
    }

    static InputStream download(String url) throws IOException {
        URI uri=URI.create(url);
        String origin=uri.getScheme()+"://"+uri.getRawAuthority();
        MediaResponse response=MediaResponse.open(origin,url,null,6000,10000);
        if(response.status!=200 || response.stream==null) {
            response.close();
            throw new IOException();
        }
        return new FilterInputStream(response.stream) {
            @Override public void close() throws IOException {
                try {super.close();} finally {response.close();}
            }
        };
    }

    // A null result requests a channel name from the UI. No catalog changes precede confirmation.
    static Snapshot importUrl(Context context,boolean guide,String url,Download source) throws IOException {
        String address=IptvParser.url(url);
        if(address==null) throw new IOException();
        if(guide) return write(context,db->importSource(db,true,address,source));
        try(BufferedInputStream input=new BufferedInputStream(new IptvParser.Limited(source.open(address),MAX_CACHE))) {
            if(IptvHealth.singleChannel(input,address)) return null;
            return write(context,db->importSource(db,false,address,ignored->input));
        } catch(IOException | RuntimeException failed) {throw new IOException();}
    }

    static Snapshot addHls(Context context,String name,String url) throws IOException {
        String address=IptvParser.url(url);
        if(address==null || name.trim().isEmpty() || name.length()>80 || name.contains("\n") || name.contains("\r"))
            throw new IOException();
        return write(context,db->IptvCatalog.addHls(db,name.trim(),address,MAX_STARS));
    }

    static Snapshot removeHls(Context context,String id) throws IOException {
        if(!id.startsWith("hls:")) throw new IOException();
        return write(context,db->{
            if(db.delete("channels","id=?",new String[]{id})!=1) throw new IOException();
            db.delete("stars","id=?",new String[]{id});
        });
    }

    private static void importSource(SQLiteDatabase db,boolean guide,String address,Download source) throws IOException {
        if(!address.equals(get(db,guide?"guide":"playlist")))
            put(db,"daily",!guide && IptvRatings.supports(address)?"1":"0");
        update(db,guide,address,source);
        put(db,"checked",Long.toString(System.currentTimeMillis()));
    }

    static Snapshot importDropTv(Context context,boolean replace,Download source,BooleanSupplier cancelled) throws IOException {
        return write(context,db->{
            if(cancelled.getAsBoolean() || (IptvCatalog.count(db)>0)!=replace) throw new IOException();
            importSource(db,false,IptvRatings.DROP_TV,source);
            if(!replace) IptvCatalog.seedDropTv(db);
            // Some transports consume the interrupt while closing a cancelled request.
            if(cancelled.getAsBoolean()) throw new IOException();
        });
    }

    private static void update(SQLiteDatabase db,boolean guide,String address,Download source) throws IOException {
        if(Thread.currentThread().isInterrupted()) throw new IOException();
        try(InputStream data=source.open(address)) {
            IptvCatalog.replace(db,guide,address,data);
        }
    }

    static Snapshot importFile(Context context,boolean guide,InputStream data) throws IOException {
        return write(context,db->IptvCatalog.replace(db,guide,"",data));
    }

    static Snapshot importDemo(Context context) throws IOException {
        return write(context,db->{
            if(IptvCatalog.count(db)>0 || !get(db,"guide").isEmpty() ||
                    DatabaseUtils.queryNumEntries(db,"shows")!=0) throw new IOException();
            try(InputStream input=context.getResources().openRawResource(R.raw.iptv_demo)) {
                IptvCatalog.replace(db,false,"",input);
            }
            db.execSQL("INSERT INTO stars SELECT id FROM channels ORDER BY rowid");
        });
    }

    static Snapshot refresh(Context context,Download source) throws IOException {
        return refresh(context,source,System.currentTimeMillis(),false);
    }

    // Unlink the private temporary file before writing any provider URLs. The read handle
    // stays valid until the transaction finishes, even if Android trims the cache.
    private static InputStream stage(Context context,Download source,String address,int limit) throws IOException {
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

    private static Snapshot refresh(Context context,Download source,long now,boolean daily) throws IOException {
        if(Thread.currentThread().isInterrupted() || !refreshing.compareAndSet(false,true)) throw new IOException();
        try {
            String playlist,guide,checked;
            synchronized(IptvStore.class) {
                try(SQLiteDatabase db=open(context)) {
                    playlist=get(db,"playlist");
                    guide=get(db,"guide");
                    if(playlist.isEmpty() && guide.isEmpty()) throw new IOException();
                    if(daily) {
                        if(!"1".equals(get(db,"daily"))) return null;
                        long last=Long.parseLong(get(db,"checked"));
                        if(now>=last && now-last<DAILY_MS) return null;
                        // Reserve the daily attempt even if the provider is offline.
                        put(db,"checked",Long.toString(now));
                    }
                    checked=get(db,"checked");
                }
            }
            try(InputStream channels=stage(context,source,playlist,MAX_CACHE);
                InputStream programs=stage(context,source,guide,64*1024*1024)) {
                return write(context,db->{
                    // Someone may have changed the provider or deleted the list during download.
                    if(!playlist.equals(get(db,"playlist")) || !guide.equals(get(db,"guide")) ||
                            !checked.equals(get(db,"checked"))) throw new IOException();
                    if(channels!=null) IptvCatalog.replace(db,false,playlist,channels);
                    if(programs!=null) IptvCatalog.replace(db,true,guide,programs);
                    put(db,"checked",Long.toString(now));
                });
            }
        } catch(IOException | RuntimeException failed) {
            throw new IOException();
        } finally {refreshing.set(false);}
    }

    static Snapshot autoRefresh(Context context,boolean enable) throws IOException {
        return write(context,db->{
            if(enable && get(db,"playlist").isEmpty() && get(db,"guide").isEmpty()) throw new IOException();
            put(db,"daily",enable?"1":"0");
        });
    }

    static boolean refreshIfDue(Context context) {
        return refreshIfDue(context,IptvStore::download,System.currentTimeMillis());
    }

    static boolean refreshHome(Context context,Download source,long now) {
        if(Thread.currentThread().isInterrupted()) return false;
        try {
            android.util.Pair<Snapshot,Boolean> initial=firstVisit(context,true);
            if(!initial.second)
                return initial.first.autoRefresh && refreshIfDue(context,source,now);
            importDropTv(context,false,source,()->false);
            return true;
        } catch(IOException | RuntimeException failed) {return false;}
    }

    static boolean refreshIfDue(Context context,Download source,long now) {
        if(Thread.currentThread().isInterrupted() || !read(context).autoRefresh) return false;
        try {
            return refresh(context,source,now,true)!=null;
        } catch(IOException | RuntimeException failed) {return false;}
    }

    static Snapshot toggle(Context context,String id) throws IOException {
        return write(context,db->{
            String[] ids={id};
            if(DatabaseUtils.queryNumEntries(db,"channels","id=?",ids)==0) throw new IOException();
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
            db.execSQL("UPDATE channels SET failed=? WHERE id=? AND url=?",
                    new Object[]{playable?0L:System.currentTimeMillis(),channel.id,channel.url});
        } catch(IOException | RuntimeException ignored) {
            // Diagnostics must not interrupt playback.
        }
    }

    static synchronized void clear(Context context) throws IOException {
        context.getSharedPreferences("iptv",Context.MODE_PRIVATE).edit().putBoolean(DROP_VISITED,true).apply();
        File previous=legacy(context);
        Files.deleteIfExists(new File(previous.getParentFile(),previous.getName()+".tmp").toPath());
        Files.deleteIfExists(previous.toPath());
        File path=file(context);
        if(path.exists() && !SQLiteDatabase.deleteDatabase(path)) throw new IOException();
        remember(context,EMPTY);
        revision++;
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
            IptvParser.Guide guide=new IptvParser.Guide();
            for(int i=bounded(in,IptvParser.MAX_NAMES);i>0;i--) guide.aliases.put(in.readUTF(),in.readUTF());
            int remaining=IptvParser.MAX_PROGRAMS;
            for(int i=bounded(in,remaining);i>0;i--) {
                String key=in.readUTF();
                int size=bounded(in,remaining);
                remaining-=size;
                List<Program> programs=new ArrayList<>(size);
                for(int n=0;n<size;n++) programs.add(new Program(in.readUTF(),in.readLong(),in.readLong()));
                guide.programs.put(key,programs);
            }
            if(in.read()!=-1) throw new IOException();
            IptvCatalog.storeGuide(db,guide);
        }
    }
}
