package tv.nature.home;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.function.BooleanSupplier;

/** One instance belongs to one import. The parser consumes the download as a stream. */
final class GuideProgress implements BooleanSupplier {
    static final int CHECK=0, DOWNLOAD=1, READ=2, MATCH=3, SAVE=4;
    private static final int[] LABELS={R.string.read_connect,R.string.read_download,R.string.read_parse,
            R.string.read_match,R.string.read_save};
    private final BooleanSupplier stopped;
    private final FrameLayout host,shade;
    private final LinearLayout panel;
    private final TextView[] rows=new TextView[LABELS.length];
    private final TextView details,cancel;
    private final View origin;
    private volatile int phase=CHECK;
    private volatile boolean cancelled;
    private int count;
    private boolean dismissed;
    private final DolphinMark mark;
    private final float scale;
    private final Context c;
    private int dp(int value){return Math.round(value*c.getResources().getDisplayMetrics().density);}
    private TextView line(String value,int sp,int weight){
        TextView t=new TextView(c);
        SoftLight.type(t,weight);
        t.setTextSize(sp*scale);
        t.setTextColor(SoftLight.TEXT);
        t.setText(value);
        t.setPadding(dp(6),dp(7),dp(6),dp(7));
        panel.addView(t,-1,-2);
        return t;
    }

    GuideProgress(FrameLayout owner,BooleanSupplier stop,Runnable back){
        c=owner.getContext();
        scale=TvReadability.scale(c);
        host=owner;
        origin=host.findFocus();
        stopped=stop;
        panel=new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(24),dp(20),dp(24),dp(20));
        panel.setBackground(SoftLight.plate(c,0xff102033,20));
        mark=new DolphinMark(c);
        panel.addView(mark,dp(42),dp(42));
        line(c.getString(R.string.iptv_guide),21,700);
        for(int i=0;i<rows.length;i++)rows[i]=line("",16,560);
        details=line("",15,500);
        details.setTextColor(SoftLight.MINT);
        cancel=line(c.getString(R.string.ui_cancel_download),16,600);
        SoftLight.action(cancel);
        cancel.setGravity(Gravity.CENTER);
        cancel.setFocusable(true);
        cancel.setFocusableInTouchMode(true);
        cancel.setOnClickListener(v->back.run());
        ScrollView scroll=new ScrollView(c);
        scroll.addView(panel,-1,-2);
        shade=new FrameLayout(c);
        shade.setTag("xmlProgress");
        shade.setClickable(true);
        shade.setBackgroundColor(0xe7081221);
        int width=Math.min(dp(490),c.getResources().getDisplayMetrics().widthPixels-dp(32));
        shade.addView(scroll,new FrameLayout.LayoutParams(width,-2,Gravity.CENTER));
        host.addView(shade,-1,-1);
        mark.setSwimming(true);
        draw(CHECK,0);
        cancel.requestFocusFromTouch();
    }

    private void draw(int step,int value){
        if(dismissed)return;
        for(int i=0;i<rows.length;i++){
            TextView t=rows[i];
            t.setText(c.getString(R.string.read_step,i<step?"✓":i==step?"●":"○",c.getString(LABELS[i])));
            t.setTextColor(i<step?SoftLight.MINT:i==step?SoftLight.TEXT:SoftLight.SOFT);
        }
        String position=c.getString(R.string.read_progress,step+1,rows.length);
        details.setText(value>0?c.getString(R.string.read_summary,position,
                c.getString(R.string.read_total,c.getString(R.string.iptv_programs),value)):position);
        if(step==SAVE){
            cancel.setText(R.string.read_save);
            cancel.setClickable(false);
        }
    }

    @Override public boolean getAsBoolean(){return cancelled || stopped.getAsBoolean();}
    synchronized boolean cancel(){
        if(phase==SAVE)return false;
        cancelled=true;
        return true;
    }
    private synchronized void report(int step,int value){
        if(step<phase || getAsBoolean())return;
        if(step==phase && value==count)return;
        phase=step;
        count=value;
        host.post(()->draw(step,value));
    }
    interface Background extends BooleanSupplier {
        void stage(int label,int count);
    }
    static void report(BooleanSupplier token,int step,int count){
        if(token instanceof GuideProgress p)p.report(step,count);
        else if(token instanceof Guard guard)report(guard.parent,step,count);
        else if(token instanceof Background job && !job.getAsBoolean())job.stage(LABELS[step],count);
    }
    private static final class Guard implements BooleanSupplier {
        final BooleanSupplier parent,invalid;
        Guard(BooleanSupplier parent,BooleanSupplier invalid){this.parent=parent;this.invalid=invalid;}
        @Override public boolean getAsBoolean(){return parent.getAsBoolean()||invalid.getAsBoolean();}
    }
    static BooleanSupplier guard(BooleanSupplier parent,BooleanSupplier invalid){return new Guard(parent,invalid);}
    void dismiss(){
        if(dismissed)return;
        dismissed=true;
        mark.setSwimming(false);
        host.removeView(shade);
        if(origin!=null && origin.isShown())origin.requestFocusFromTouch();
    }
}
