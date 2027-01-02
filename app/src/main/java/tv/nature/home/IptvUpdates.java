package tv.nature.home;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteFullException;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.function.BooleanSupplier;

import tv.nature.home.IptvGuide.Code;
import tv.nature.home.IptvGuide.Problem;
import tv.nature.home.IptvResource.Reply;
import tv.nature.home.IptvStore.Channel;
import tv.nature.home.IptvStore.Download;
import tv.nature.home.IptvStore.Snapshot;

import static tv.nature.home.IptvCatalog.get;
import static tv.nature.home.IptvCatalog.put;

/** A single request owns a snapshot of provider identities. Fetch and parse do not
 * block catalog reads. Each successful resource advances exactly one revision. */
final class IptvUpdates {
    private final Context app;
    private final Download source;
    private final long now;
    private final BooleanSupplier cancelled;
    private final boolean acceptPartial;
    private long revision;
    private boolean personalFile;
    Snapshot firstFile(InputStream input)throws IOException{
        if(IptvProviders.disabledPrimary(app)) return IptvProviders.addFile(app,"USB",input,cancelled);
        personalFile=true;
        return start("",false,input,false);
    }
    private String org="";
    private IptvResource list,guide;

    IptvUpdates(Context app,Download source,long now,BooleanSupplier cancelled,boolean acceptPartial) {
        this.app=app;this.source=source;this.now=now;this.cancelled=cancelled;this.acceptPartial=acceptPartial;
    }

    private void check() throws Problem {
        if(cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new Problem(Code.CANCELLED);
        if(revision!=IptvStore.sourceRevision()) throw new Problem(Code.STALE);
    }

    private Problem sanitize(Exception failure) {
        if(cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) return new Problem(Code.CANCELLED);
        if(failure instanceof Problem) return (Problem)failure;
        return failure instanceof SQLiteFullException?new Problem(Code.SPACE):Problem.transport(failure);
    }

    Snapshot start(String address,boolean xml,InputStream file,Boolean replacing) throws IOException {
        try {
            synchronized(IptvStore.class) {
                revision=IptvStore.sourceRevision();
                check();
                try(SQLiteDatabase db=IptvStore.open(app)) {
                    // A primary disabled between the UI decision and this request must remain intact.
                    if(replacing!=null && (!IptvProviders.active(db,IptvProviders.PRIMARY) ||
                            (IptvCatalog.count(db)>0)!=replacing)) throw new Problem(Code.STALE);
                    if(xml) guide=new IptvResource(db,true,IptvSources.guideAddress(address),now);
                    else list=new IptvResource(db,false,address,now);
                }
            }
            if(xml) return schedule(file);
            return playlist(file,replacing==null && file==null,Boolean.FALSE.equals(replacing));
        } catch(IOException | RuntimeException failure) {throw sanitize(failure);}
    }

    Snapshot refresh(boolean daily,boolean guideOnly) throws IOException {
        boolean updated=false;
        try {
            synchronized(IptvStore.class) {
                revision=IptvStore.sourceRevision();
                check();
                try(SQLiteDatabase db=IptvStore.open(app)) {
                    String playlist=get(db,"playlist"),xml=get(db,"guide");
                    if(!IptvProviders.active(db,"primary")) {playlist="";xml="";}
                    if(!guideOnly && IptvProviders.active(db,"org")) org=get(db,"org");
                    if(daily) {
                        if(!"1".equals(get(db,"daily"))) return null;
                        if(android.database.DatabaseUtils.queryNumEntries(db,"providers","id='org' AND daily=0",null)!=0)
                            org="";
                        long last=IptvGuide.number(db,"checked");
                        if(now>=last && now-last<IptvStore.DAILY_MS) return null;
                    }
                    if(!guideOnly) {
                        if(!playlist.isEmpty()) list=new IptvResource(db,false,playlist,now);
                        if(!org.isEmpty()) db.execSQL("UPDATE providers SET checked=? WHERE id='org'",new Object[]{now});
                        put(db,"checked",Long.toString(now));
                    }
                    if(!xml.isEmpty()) guide=new IptvResource(db,true,xml,now);
                    if(list==null && guide==null && org.isEmpty()) throw new Problem(Code.EMPTY);
                }
            }
            Snapshot result=null;
            if(list!=null || !org.isEmpty()) {
                result=playlist(null,false,false);
                revision++;
                updated=true;
            }
            if(guide==null) return result;
            check();
            return schedule(null);
        } catch(IOException | RuntimeException failure) {
            Problem issue=sanitize(failure);
            if(!updated) throw issue;
            if(daily) return IptvStore.readChecked(app);
            throw issue.afterPlaylist();
        }
    }

    private Snapshot schedule(InputStream file) throws IOException {
        check();
        GuideProgress.report(cancelled,GuideProgress.DOWNLOAD,0);
        try(Reply input=file==null?guide.request(source):new Reply(file,"","");
            IptvXmlStage stage=input.unchanged?null:IptvXmlStage.prepare(app,input,cancelled,guide.shift)) {
            check();
            return IptvStore.write(app,stage,db->{
                check();
                if(!guide.previous.equals(get(db,"guide"))) throw new Problem(Code.STALE);
                if(stage!=null) stage.publish(db,guide.address,acceptPartial);
                guide.success(db,now);
                check();
            });
        }
    }

    private List<Channel> supplement() throws IOException {
        if(org.isEmpty()) return null;
        try {return IptvStore.loadSupplement(app,source);}
        catch(IOException unavailable) {
            if(list==null && guide==null) throw unavailable;
            return null;
        }
    }

    private Snapshot playlist(InputStream file,boolean detectSingle,boolean seed) throws IOException {
        try(Reply reply=list==null || file!=null?null:list.request(source);
            InputStream saved=reply==null || reply.unchanged?file:
                    IptvStore.stage(app,ignored->reply,list.address,IptvStore.MAX_CACHE);
            BufferedInputStream input=saved==null?null:new BufferedInputStream(saved)) {
            check();
            if(detectSingle && input!=null && IptvHealth.singleChannel(input,list.address)) return null;
            List<Channel> extra=supplement();
            check();
            return IptvStore.write(app,db->{
                check();
                if(list!=null && !list.previous.equals(get(db,"playlist"))) throw new Problem(Code.STALE);
                if(extra!=null) IptvSources.save(db,extra);
                else if(!org.isEmpty()) put(db,"org_stale","1");
                if(input!=null) {
                    if(!list.address.equals(list.previous)) put(db,"daily",IptvRatings.supports(list.address)?"1":"0");
                    IptvCatalog.replace(db,false,list.address,input,personalFile);
                    if(seed) IptvCatalog.seedFavorites(db,IptvProviders.PRIMARY);
                } else if(extra!=null) {
                    IptvHistory.Links history=new IptvHistory.Links(db);
                    IptvSources.merge(db,get(db,"playlist"));
                    history.relink(db);
                    IptvGuide.relink(db);
                }
                if(list!=null) list.success(db,now);
                put(db,"checked",Long.toString(now));
                IptvReminderStore.reconcile(db,System.currentTimeMillis());
                check();
            });
        }
    }
}
