package tv.nature.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import tv.nature.home.IptvReminderStore.Item;
import tv.nature.home.IptvReminderStore.Pending;

/** Foreground only. The handler never wakes the TV or starts a service or activity. */
final class IptvReminderHost {
    private final FrameLayout root;
    private final BooleanSupplier available;
    private final Consumer<IptvStore.Channel> watch;
    private final Executor worker;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Runnable check=this::refresh;
    private final Runnable autoClose=this::dismiss;
    private final BroadcastReceiver clock=new BroadcastReceiver() {
        @Override public void onReceive(Context context,Intent intent) {
            hide();
            IptvReminders editor=root.findViewWithTag("iptvReminders");
            if(editor!=null)editor.clockChanged();
            refresh();
        }
    };
    private int generation,pressed;
    private boolean running;
    private LinearLayout card;
    private View origin,open,close;

    IptvReminderHost(FrameLayout root,BooleanSupplier available,Consumer<IptvStore.Channel> watch,Executor worker) {
        this.root=root;
        this.available=available;
        this.watch=watch;
        this.worker=worker;
    }

    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag") // Legacy overload on Android 8–12.
    void resume() {
        if(running)return;
        running=true;
        IntentFilter filter=new IntentFilter(Intent.ACTION_TIME_CHANGED);
        filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        if(Build.VERSION.SDK_INT>=33)root.getContext().registerReceiver(clock,filter,Context.RECEIVER_NOT_EXPORTED);
        else root.getContext().registerReceiver(clock,filter);
        refresh();
    }

    void pause() {
        if(!running)return;
        running=false;
        root.getContext().unregisterReceiver(clock);
        generation++;
        ui.removeCallbacks(check);
        hide();
    }

    void focus(boolean focused) {
        if(focused)refresh();
        else {
            generation++;
            ui.removeCallbacks(check);
            hide();
        }
    }

    void refresh() {
        ui.removeCallbacks(check);
        if(!running || !root.hasWindowFocus() || card!=null)return;
        int token=++generation;
        Context app=root.getContext().getApplicationContext();
        long revision=IptvStore.revision();
        worker.execute(()->{
            try {
                Pending pending=IptvReminderStore.pending(app,System.currentTimeMillis());
                ui.post(()->{
                    if(token!=generation || !running || !root.hasWindowFocus())return;
                    if(revision!=IptvStore.revision()){refresh();return;}
                    long now=System.currentTimeMillis();
                    if(pending.due!=null) {
                        if(now>=pending.due.end || now<pending.due.due()){refresh();return;}
                        if(available.getAsBoolean()) show(pending.due,revision);
                        else ui.postDelayed(check,3000);
                    } else if(pending.next!=Long.MAX_VALUE)ui.postDelayed(check,Math.max(1,pending.next-now));
                });
            } catch(IOException e) {
                ui.post(()->{if(token==generation && running)ui.postDelayed(check,60_000);});
            }
        });
    }

    private int px(int n) {return Math.max(1,Math.min(root.getWidth(),Math.round(root.getHeight()*1.78f))*n/1000);}
    private TextView label(String name,int size,int color) {
        TextView text=new TextView(root.getContext());
        text.setText(name);
        text.setTextColor(color);
        SoftLight.type(text,500);
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(size));
        text.setMaxLines(1);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        return text;
    }
    private View button(LinearLayout row,int title,Runnable action) {
        TextView view=label(root.getContext().getString(title),15,SoftLight.TEXT);
        view.setGravity(Gravity.CENTER);
        view.setFocusableInTouchMode(true);
        SoftLight.action(view);
        IptvAirStyle.tile(view,0x14ffffff,px(10));
        IptvAirStyle.icon(view,title==R.string.ui_close?R.drawable.quick_close:R.drawable.player_play,
                px(17),px(7),SoftLight.SOFT);
        view.setPadding(px(10),0,px(10),0);
        view.setAutoSizeTextTypeUniformWithConfiguration(px(11),px(15),1,TypedValue.COMPLEX_UNIT_PX);
        view.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,px(40),1);
        lp.setMargins(px(3),px(11),px(3),0);
        row.addView(view,lp);
        return view;
    }

    private void show(Item item,long revision) {
        Context c=root.getContext(),app=c.getApplicationContext();
        origin=root.findFocus();
        card=new LinearLayout(c);
        card.setTag("iptvReminderDue");
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(px(15),px(12),px(15),px(13));
        card.setBackground(IptvAirStyle.plate(0xf9102033,px(17)));
        card.setClickable(true);
        TextView header=label(c.getString(R.string.iptv_reminders),14,SoftLight.MINT);
        IptvAirStyle.icon(header,R.drawable.air_bell,px(18),px(7),SoftLight.MINT);
        card.addView(header,-1,px(22));
        TextView title=label(item.program,20,SoftLight.TEXT);
        SoftLight.type(title,700);
        title.setMaxLines(2);
        title.setPadding(0,px(5),0,px(2));
        card.addView(title,-1,-2);
        TextView when=label(IptvReminders.when(c,item.start,item.channelName),15,SoftLight.SOFT);
        when.setFontFeatureSettings("tnum");
        card.addView(when,-1,-2);
        LinearLayout row=new LinearLayout(c);
        card.addView(row,-1,-2);
        open=button(row,R.string.iptv_reminder_watch,()->accept(item,revision));
        close=button(row,R.string.ui_close,this::dismiss);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(px(370),-2,Gravity.TOP|Gravity.END);
        lp.setMarginEnd(px(28));
        lp.topMargin=px(26);
        root.addView(card,lp);
        // Accidental OK during navigation may only dismiss the card.
        close.requestFocusFromTouch();
        ui.postDelayed(autoClose,Math.max(1,Math.min(15_000,item.end-System.currentTimeMillis())));
        worker.execute(()->{
            try {IptvReminderStore.shown(app,item);}
            catch(IOException ignored) { /* A storage error must not interrupt playback. */ }
        });
    }

    private void accept(Item item,long revision) {
        if(card==null)return;
        hide();
        int token=++generation;
        Context app=root.getContext().getApplicationContext();
        worker.execute(()->{
            IptvStore.Channel selected;
            try {selected=IptvStore.preview(app,item.channelId);}
            catch(IOException e) {selected=null;}
            IptvStore.Channel target=selected;
            ui.post(()->{
                if(!running || token!=generation)return;
                if(target!=null && root.hasWindowFocus() && available.getAsBoolean()
                        && revision==IptvStore.revision() && System.currentTimeMillis()<item.end)
                    watch.accept(target);
                refresh();
            });
        });
    }

    private void hide() {
        pressed=0;
        ui.removeCallbacks(autoClose);
        if(card==null)return;
        boolean restore=card.hasFocus();
        root.removeView(card);
        if(restore && origin!=null && origin.isShown())origin.requestFocusFromTouch();
        card=null;
        origin=open=close=null;
    }

    boolean dismiss() {
        if(card==null)return false;
        hide();
        refresh();
        return true;
    }

    boolean key(KeyEvent event) {
        if(card==null || event.isAltPressed() || event.isCtrlPressed() || event.isMetaPressed())return false;
        int code=event.getKeyCode();
        boolean down=event.getAction()==KeyEvent.ACTION_DOWN;
        if(code==KeyEvent.KEYCODE_BACK || code==KeyEvent.KEYCODE_MENU) {
            if(event.getAction()==KeyEvent.ACTION_UP && !event.isCanceled())dismiss();
            return code==KeyEvent.KEYCODE_BACK;
        }
        if(code>=KeyEvent.KEYCODE_DPAD_UP && code<=KeyEvent.KEYCODE_DPAD_RIGHT) {
            pressed=0;
            if(down)(code==KeyEvent.KEYCODE_DPAD_LEFT?open:close).requestFocusFromTouch();
            return true;
        }
        if(code==KeyEvent.KEYCODE_DPAD_CENTER || code==KeyEvent.KEYCODE_ENTER || code==KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if(down) {
                if(event.getRepeatCount()==0)pressed=code;
            } else {
                boolean select=pressed==code && event.getAction()==KeyEvent.ACTION_UP && !event.isCanceled();
                pressed=0;
                if(select)(open.isFocused()?open:close).performClick();
            }
            return true;
        }
        return false;
    }
}
