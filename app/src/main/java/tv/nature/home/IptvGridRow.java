package tv.nature.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.Collections;
import java.util.List;

import tv.nature.home.IptvTimeline.Slot;

/** A single view per row keeps even dense schedules cheap. The full title is read in the footer. */
final class IptvGridRow extends View {
    private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text=new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final String gap;
    private List<Slot> slots=Collections.emptyList();
    private String[] titles=new String[0];
    private long start,now;
    private float radius,stroke,pad,baseline;
    private Slot selected,touched;
    private final int slop;
    private float downX,downY;
    private boolean tap;

    IptvGridRow(Context context){
        super(context);
        slop=ViewConfiguration.get(context).getScaledTouchSlop();
        gap=context.getString(R.string.iptv_grid_gap);
        setFocusableInTouchMode(true);
        setDefaultFocusHighlightEnabled(false);
        text.setTypeface(SoftLight.face(context,600));
    }

    void bind(long start,List<Slot> slots){
        this.start=start;
        this.slots=slots;
        touched=null;
        tap=false;
        layoutTitles();
    }

    void update(long now,Slot selected){
        this.now=now;
        this.selected=selected;
        invalidate();
    }

    Slot slot(long time){
        for(Slot slot:slots)if(slot.contains(time))return slot;
        return null;
    }

    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        super.onSizeChanged(w,h,oldW,oldH);
        radius=h*.17f;
        stroke=Math.max(2f,h*.043f);
        pad=h*.16f;
        text.setTextSize(h*.30f);
        baseline=(h-text.descent()-text.ascent())/2;
        layoutTitles();
    }

    private float x(long time){return ((float)(time-start)/IptvTimeline.WINDOW)*getWidth();}

    private void layoutTitles(){
        if(getWidth()==0)return;
        titles=new String[slots.size()];
        for(int i=0;i<titles.length;i++){
            Slot s=slots.get(i);
            String title=s.program==null?gap:s.program.title;
            if(s.replay)title="↺ "+title;
            float space=x(s.end)-x(s.start)-pad*2;
            if(space<=0)continue;
            if(text.measureText(title)<=space)titles[i]=title;
            else{
                float room=space-text.measureText("…");
                if(room<0)continue;
                int n=text.breakText(title,true,room,null);
                if(n>0&&Character.isHighSurrogate(title.charAt(n-1)))n--;
                titles[i]=title.substring(0,n)+"…";
            }
        }
    }

    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        float h=getHeight();
        Slot active=hasFocus()?selected:null;
        for(int i=0;i<slots.size();i++){
            Slot s=slots.get(i);
            float left=x(s.start),right=x(s.end);
            if(right-left<=stroke)continue;
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(s==active?SoftLight.PAPER:s.program==null?0x08ffffff:s.contains(now)?0x2643ada9:0x16ffffff);
            canvas.drawRoundRect(left+stroke/2,0,right-stroke/2,h,radius,radius,fill);
            if(s.program!=null&&s.contains(now)){
                fill.setColor(s==active?SoftLight.SUB_INK:SoftLight.MINT);
                canvas.drawRoundRect(left+stroke*2,h-stroke*2,right-stroke*2,h-stroke,stroke,stroke,fill);
            }
            if(titles[i]!=null){
                canvas.save();
                canvas.clipRect(left+stroke,0,right-stroke,h);
                text.setColor(s==active?SoftLight.INK:s.program==null?SoftLight.SOFT:SoftLight.TEXT);
                canvas.drawText(titles[i],left+pad,baseline,text);
                canvas.restore();
            }
        }
        // Keep clips shorter than one pixel visible when selected, without enlarging their duration.
        if(active!=null){
            float left=Math.max(stroke,Math.min(x(active.start)+stroke,getWidth()-stroke*5));
            float right=Math.min(getWidth()-stroke,Math.max(left+stroke*4,x(active.end)-stroke));
            fill.setColor(SoftLight.PAPER);
            fill.setStyle(Paint.Style.STROKE);
            fill.setStrokeWidth(stroke);
            canvas.drawRoundRect(left,stroke/2,right,h-stroke/2,radius,radius,fill);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event){
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            downX=event.getX();
            downY=event.getY();
            tap=true;
        }else if(action==MotionEvent.ACTION_CANCEL||event.getPointerCount()!=1||
                Math.abs(event.getX()-downX)>slop||Math.abs(event.getY()-downY)>slop){
            tap=false;
        }else if(tap&&action==MotionEvent.ACTION_UP){
            tap=false;
            touched=slot(start+(long)(downX/Math.max(1,getWidth())*IptvTimeline.WINDOW));
            if(touched!=null)performClick();
        }
        return true;
    }

    @Override public boolean performClick(){
        boolean handled=super.performClick();
        touched=null;
        return handled;
    }

    Slot touched(){return touched;}
}
