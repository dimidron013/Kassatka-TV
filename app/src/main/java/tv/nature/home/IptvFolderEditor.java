package tv.nature.home;

import android.content.Context;
import android.view.KeyEvent;
import android.widget.EditText;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

import tv.nature.home.IptvFolders.Entry;
import tv.nature.home.IptvFolders.Move;
import tv.nature.home.IptvStore.Channel;
import tv.nature.home.IptvStore.Snapshot;

import static android.view.KeyEvent.*;

/** Uses the existing settings list and its worker. No separate window or playback session. */
final class IptvFolderEditor {
    interface Job<T>{T run()throws IOException;}
    interface Host {
        void begin(String title,String hint);
        void row(String title,String badge,Runnable action);
        void row(String title,String value,int icon,int marker,Runnable action);
        void row(int title,String badge,Runnable action);
        void show(int at);
        EditText editor();
        <T> void request(Job<T> work,Consumer<T> success,int failure);
        void adopted(Snapshot stars);
    }
    private final Context app;
    private final Host host;
    private final String channel,label;
    private final Runnable leave;
    private Runnable back;
    private List<Entry> entries;
    private Consumer<Integer> move;
    private Runnable confirm;

    IptvFolderEditor(Context app,Host host,String channel,String label,Runnable leave){
        this.app=app;
        this.host=host;
        this.channel=channel;
        this.label=label;
        this.leave=back=leave;
    }

    private String s(int id){return app.getString(id);}

    private void begin(String title,String hint,Runnable previous){
        move=null;
        confirm=null;
        back=previous;
        host.begin(title,hint);
    }

    void back(){back.run();}

    boolean key(int key,KeyEvent e){
        if(move==null)return false;
        boolean before=key==KEYCODE_DPAD_UP||key==KEYCODE_DPAD_LEFT;
        boolean after=key==KEYCODE_DPAD_DOWN||key==KEYCODE_DPAD_RIGHT;
        boolean ok=key==KEYCODE_DPAD_CENTER||key==KEYCODE_ENTER||key==KEYCODE_NUMPAD_ENTER;
        if(!before&&!after&&!ok)return false;
        if(e.getAction()==ACTION_DOWN){
            if(!ok)move.accept(before?-1:1);
            else if(e.getRepeatCount()==0)confirm.run();
        }
        return true;
    }

    void open(){reload(0);}

    void confirmUnstar(int count){
        begin(label,app.getString(R.string.iptv_folder_unstar,count),leave);
        host.row(s(R.string.ui_cancel),"",R.drawable.quick_close,0,leave);
        host.row(s(R.string.iptv_folder_unmark),"☆",()->host.request(()->IptvStore.writeLocal(app,db->{
            db.delete("stars","id=?",new String[]{channel});
            IptvFolders.removeChannel(db,channel);
        }),snapshot->{host.adopted(snapshot);leave.run();},R.string.ui_cannot_save_settings));
        host.show(0);
    }

    private void reload(long select){
        host.request(()->IptvFolders.list(app,channel),data->{
            entries=data;
            begin(s(R.string.iptv_folders),label,leave);
            int focus=0;
            for(int i=0;i<entries.size();i++){
                Entry entry=entries.get(i);
                if(entry.id==select)focus=i;
                host.row(entry.name,Integer.toString(entry.count),R.drawable.soft_folder,
                        entry.member?R.drawable.soft_check:0,()->edit(entry));
            }
            host.row(s(R.string.iptv_folder_new),"+",()->name(null));
            host.row(s(R.string.ui_back),"",leave);
            host.show(focus);
        },R.string.iptv_read_error);
    }

    private void edit(Entry entry){
        begin(entry.name,entry.count==0?s(R.string.iptv_folder_empty):label,()->reload(entry.id));
        if(channel!=null){
            host.row(s(entry.member?R.string.iptv_folder_remove:R.string.iptv_folder_add),entry.member?"−":"+",
                    ()->host.request(()->IptvFolders.member(app,entry.id,channel,!entry.member),snapshot->{
                        host.adopted(snapshot);
                        reload(entry.id);
                    },R.string.ui_cannot_save_settings));
        }
        if(entry.count>0)host.row(s(R.string.iptv_folder_channels),Integer.toString(entry.count),()->order(entry,null));
        host.row(s(R.string.iptv_folder_rename),"",()->name(entry));
        if(entries.size()>1)host.row(s(R.string.ui_move),"",0,R.drawable.soft_reorder,()->moveFolder(entry));
        host.row(R.string.ui_delete,"",()->delete(entry));
        host.row(s(R.string.ui_back),"",this::back);
        host.show(0);
    }

    private void delete(Entry entry){
        begin(entry.name,s(R.string.iptv_folder_delete),()->edit(entry));
        host.row(s(R.string.ui_cancel),"",R.drawable.quick_close,0,this::back);
        host.row(R.string.ui_delete,"",()->host.request(()->{
            IptvFolders.delete(app,entry.id);
            return 0L;
        },this::reload,R.string.ui_cannot_save_settings));
        host.show(0);
    }

    private void name(Entry entry){
        begin(s(entry==null?R.string.iptv_folder_new:R.string.iptv_folder_rename),label,
                ()->{if(entry==null)open();else edit(entry);});
        EditText title=host.editor();
        if(entry!=null)title.setText(entry.name);
        host.row(s(R.string.ui_save_name),"",()->{
            String value=title.getText().toString();
            if(value.trim().isEmpty()){title.requestFocusFromTouch();return;}
            host.request(()->{
                if(entry==null)return IptvFolders.add(app,value);
                IptvFolders.rename(app,entry.id,value);
                return entry.id;
            },this::reload,R.string.iptv_folder_invalid);
        });
        host.row(s(R.string.ui_cancel),"",R.drawable.quick_close,0,this::back);
        host.show(0);
        title.requestFocusFromTouch();
        title.selectAll();
    }

    private void moveFolder(Entry entry){
        List<Long> ids=new ArrayList<>();
        Map<Long,String> names=new HashMap<>();
        for(Entry item:entries){ids.add(item.id);names.put(item.id,item.name);}
        Move<Long> draft=new Move<>(ids,ids.indexOf(entry.id));
        renderMove(draft,names::get,()->edit(entry),()->host.request(()->{
            IptvFolders.moveFolder(app,draft.key,draft.destination());
            return entry.id;
        },this::reload,R.string.ui_cannot_save_settings));
    }

    private void order(Entry entry,String selected){
        host.request(()->IptvFolders.contents(app,entry.id),rows->{
            begin(entry.name,rows.isEmpty()?s(R.string.iptv_folder_empty):s(R.string.iptv_folder_pick),()->edit(entry));
            List<String> keys=new ArrayList<>();
            Map<String,String> labels=new HashMap<>();
            for(Channel c:rows){keys.add(c.id);labels.put(c.id,c.name);}
            for(int i=0;i<rows.size();i++){
                int pos=i;
                host.row(rows.get(i).name,Integer.toString(i+1),()->{
                    Move<String> draft=new Move<>(keys,pos);
                    renderMove(draft,labels::get,()->order(entry,draft.key),()->host.request(()->{
                        IptvFolders.moveChannel(app,entry.id,draft.key,draft.destination());
                        return draft.key;
                    },id->order(entry,id),R.string.ui_cannot_save_settings));
                });
            }
            host.row(s(R.string.ui_back),"",this::back);
            host.show(Math.max(0,keys.indexOf(selected)));
        },R.string.iptv_read_error);
    }

    private <T> void renderMove(Move<T> draft,Function<T,String> label,Runnable cancel,Runnable save){
        begin(s(R.string.ui_move),s(R.string.iptv_folder_move),cancel);
        move=direction->{
            draft.step(direction);
            renderMove(draft,label,cancel,save);
        };
        confirm=save;
        int first=Math.max(0,Math.min(draft.position-2,draft.rows.size()-5));
        for(int i=first;i<Math.min(draft.rows.size(),first+5);i++){
            int delta=i-draft.position;
            host.row(label.apply(draft.rows.get(i)),Integer.toString(i+1),0,
                    delta==0?R.drawable.soft_reorder:0,
                    ()->{if(delta==0)save.run();else move.accept(delta);});
        }
        host.show(draft.position-first);
    }
}
