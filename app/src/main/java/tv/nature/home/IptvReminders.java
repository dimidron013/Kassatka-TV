package tv.nature.home;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.KeyEvent;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.io.IOException;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Executor;

import tv.nature.home.IptvReminderStore.Item;
import tv.nature.home.IptvStore.Program;

/** The same input layer and focus treatment as the live menu. Playback stays intact. */
@android.annotation.SuppressLint("ViewConstructor") // Created only by IptvPanel with the active channel and return callback.
final class IptvReminders extends FrameLayout {
    private static final int PAGE=5;
    private final String channelId,channelName;
    private final Program program;
    private final Runnable back;
    private IptvAirMenu menu;
    private boolean disposed,busy;
    private int pressed;
    private final Executor worker;
    private final Handler ui=new Handler(Looper.getMainLooper());

    IptvReminders(Context context,String channelId,String channelName,Program program,Runnable back) {
        this(context,channelId,channelName,program,back,IptvReminderStore.WORKER);
    }

    IptvReminders(Context context,String channelId,String channelName,Program program,Runnable back,Executor worker) {
        super(context);
        this.worker=worker;
        this.channelId=channelId;
        this.channelName=channelName;
        this.program=program;
        this.back=back;
        setTag("iptvReminders");
        if(program!=null)choices();
        else {
            layer().action(R.drawable.air_back,str(R.string.ui_back),back);
            menu.focus(0);
            load(0);
        }
    }

    private String str(int id) {return getContext().getString(id);}
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if(!disposed)menu.focus(menu.position());
    }

    private IptvAirMenu layer() {
        pressed=0;
        if(menu!=null)menu.dismiss();
        DisplayMetrics display=getResources().getDisplayMetrics();
        menu=new IptvAirMenu(this,display.widthPixels,display.heightPixels,
                str(R.string.iptv_reminders),true,back);
        menu.reminders();
        return menu;
    }

    static String when(Context ctx,long start,String channel) {
        Date date=new Date(start);
        return android.text.format.DateFormat.getDateFormat(ctx).format(date)+"  "+
                android.text.format.DateFormat.getTimeFormat(ctx).format(date)+"  ·  "+channel;
    }

    private void choices() {
        IptvAirMenu view=layer();
        view.summary(when(getContext(),program.start,channelName),program.title);
        long left=program.start-System.currentTimeMillis();
        if(left>=IptvReminderStore.EARLY)
            view.action(R.drawable.soft_clock,str(R.string.iptv_remind_early),()->save(IptvReminderStore.EARLY));
        if(left>0)view.action(R.drawable.player_play,str(R.string.iptv_remind_start),()->save(0));
        view.action(R.drawable.air_back,str(R.string.ui_back),back);
        view.focus(0);
    }

    void clockChanged() {
        if(disposed || busy)return;
        if(program!=null)choices();
        else load(0);
    }

    private void save(long lead) {
        if(busy || disposed)return;
        busy=true;
        Context app=getContext().getApplicationContext();
        worker.execute(()->{
            try {
                boolean saved=IptvReminderStore.save(app,channelId,program,lead,System.currentTimeMillis());
                ui.post(()->{
                    changed();
                    if(disposed)return;
                    Toast.makeText(getContext(),saved?R.string.iptv_reminder_saved:R.string.iptv_reminder_check,
                            Toast.LENGTH_SHORT).show();
                    back.run();
                });
            } catch(IOException e) {ui.post(this::failed);}
        });
    }

    private void load(int position) {
        if(busy || disposed)return;
        busy=true;
        Context app=getContext().getApplicationContext();
        worker.execute(()->{
            try {
                List<Item> items=IptvReminderStore.list(app,System.currentTimeMillis());
                ui.post(()->show(items,position));
            } catch(IOException e) {ui.post(this::failed);}
        });
    }

    private void show(List<Item> items,int position) {
        if(disposed)return;
        busy=false;
        IptvAirMenu view=layer();
        int at=Math.max(0,Math.min(position,items.size()-1));
        int from=at/PAGE*PAGE;
        if(items.isEmpty()){
            android.widget.TextView empty=view.add(str(R.string.iptv_reminders_empty),null);
            empty.setAlpha(1f);
            empty.setTextColor(SoftLight.SOFT);
        }
        for(int i=from;i<Math.min(items.size(),from+PAGE);i++) {
            Item item=items.get(i);
            int index=i;
            String name=item.channelName.isEmpty()?str(R.string.iptv_unknown):item.channelName;
            String title=item.review || item.program.isEmpty()?str(R.string.iptv_reminder_check):item.program;
            view.reminder(when(getContext(),item.start,name),title,()->remove(item,index));
        }
        if(from>0)view.action(R.drawable.air_back,str(R.string.iptv_prev_page),()->show(items,from-PAGE));
        if(from+PAGE<items.size())view.action(R.drawable.air_forward,str(R.string.iptv_next_page),()->show(items,from+PAGE));
        view.action(R.drawable.air_back,str(R.string.ui_back),back);
        view.focus(at-from);
    }

    private void remove(Item item,int position) {
        if(busy || disposed)return;
        busy=true;
        Context app=getContext().getApplicationContext();
        worker.execute(()->{
            try {
                IptvReminderStore.remove(app,item.id);
                ui.post(()->{
                    changed();
                    busy=false;
                    load(position);
                });
            } catch(IOException e) {ui.post(this::failed);}
        });
    }

    private void changed() {
        if(getContext() instanceof MainActivity)((MainActivity)getContext()).refreshLiveReminders();
    }

    private void failed() {
        if(disposed)return;
        busy=false;
        Toast.makeText(getContext(),R.string.iptv_read_error,Toast.LENGTH_SHORT).show();
    }

    boolean key(KeyEvent event) {
        if(disposed || event.isAltPressed() || event.isCtrlPressed() || event.isMetaPressed())return false;
        int code=event.getKeyCode();
        boolean down=event.getAction()==KeyEvent.ACTION_DOWN;
        if(code==KeyEvent.KEYCODE_BACK) {
            if(down && event.getRepeatCount()==0)back.run();
            return true;
        }
        if(code==KeyEvent.KEYCODE_DPAD_CENTER || code==KeyEvent.KEYCODE_ENTER || code==KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if(down) {
                if(event.getRepeatCount()==0)pressed=code;
            } else {
                boolean confirm=pressed==code && event.getAction()==KeyEvent.ACTION_UP && !event.isCanceled();
                pressed=0;
                if(confirm)menu.confirm();
            }
            return true;
        }
        if(down)pressed=0;
        return menu.key(code,down) || code==KeyEvent.KEYCODE_LAST_CHANNEL;
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if(!focused)pressed=0;
    }

    void dispose() {
        disposed=true;
        pressed=0;
        menu.dismiss();
    }
}
