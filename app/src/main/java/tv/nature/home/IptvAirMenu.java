package tv.nature.home;

import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;

/** A single input layer over the existing video. No window, surface or player of its own. */
final class IptvAirMenu {
    private final FrameLayout owner,shade;
    private final LinearLayout box,body;
    private final TextView heading;
    private TextView number;
    private final List<View> buttons=new ArrayList<>();
    private final List<ImageView> logos=new ArrayList<>();
    private final int unit;
    private final Runnable back;
    private int index,columns=1;
    private boolean shelf;
    private int left=-1,right=-1,strip;

    IptvAirMenu(FrameLayout owner,int w,int h,String title,boolean wide,Runnable back){
        this.owner=owner;
        this.back=back;
        boolean portrait=PhoneLayout.portrait(owner.getContext());
        unit=portrait?Math.round(Math.min(w*2.35f,920*owner.getResources().getDisplayMetrics().density))
                :Math.min(w,Math.round(h*1.78f));
        shade=new FrameLayout(owner.getContext());
        shade.setTag("iptvAirMenu");
        shade.setBackgroundColor(0x99030a13);
        shade.setOnClickListener(v->back.run());
        box=new LinearLayout(owner.getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClickable(true);
        box.setPadding(px(15),px(13),px(15),px(13));
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(0xf9102033);
        bg.setCornerRadius(px(19));
        box.setBackground(bg);
        int width=wide?w-px(96):Math.min(w-px(38),Math.max(px(440),Math.round(w*.46f)));
        if(portrait) width=w-px(28);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(width,-2,Gravity.CENTER_VERTICAL|Gravity.START);
        lp.setMarginStart(portrait?px(14):wide?px(48):px(32));
        lp.topMargin=lp.bottomMargin=px(28);
        shade.addView(box,lp);
        heading=label(title,22);
        SoftLight.type(heading,700);
        heading.setMaxLines(2);
        box.addView(heading,-1,-2);
        ScrollView scroll=new EdgeScrollView(owner.getContext());
        SoftLight.scrollGap(scroll);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        body=new LinearLayout(owner.getContext());
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body,-1,-2);
        box.addView(scroll,new LinearLayout.LayoutParams(-1,-2));
        owner.addView(shade,new FrameLayout.LayoutParams(-1,-1));
    }

    private int px(int n){return Math.max(1,unit*n/1000);}
    private TextView label(String name,int size){
        TextView view=new TextView(owner.getContext());
        view.setText(name);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(size)*TvReadability.scale(owner.getContext()));
        view.setTextColor(SoftLight.TEXT);
        SoftLight.type(view,600);
        view.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        view.setMaxLines(2);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setPadding(px(10),px(6),px(10),px(6));
        return view;
    }
    void title(String value){heading.setText(value);}
    void confirmRemoval(Runnable action) {
        ServiceUi.icon(heading,R.drawable.service_warning,SoftLight.GOLD,23);
        SoftLight.leading(add(heading.getContext().getString(R.string.ui_cancel),this::back),R.drawable.quick_close);
        ServiceUi.destructive(add(heading.getContext().getString(R.string.ui_delete),action));
        focus(0);
    }
    void header(int icon){
        IptvAirStyle.icon(heading,icon,px(23),px(11),SoftLight.MINT);
    }

    void keypad(){
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)box.getLayoutParams();
        lp.width=Math.min(lp.width,px(384));
        header(R.drawable.air_number);
        number=label("",16);
        number.setMaxLines(1);
        number.setFontFeatureSettings("tnum");
        number.setBackground(IptvAirStyle.plate(0x70040710,px(11)));
        LinearLayout.LayoutParams field=new LinearLayout.LayoutParams(-1,px(62));
        field.setMargins(px(2),px(6),px(2),px(9));
        box.addView(number,1,field);
        number("","",false);
        columns(3);
    }

    void number(String digits,String channel,boolean error){
        IptvAirStyle.number(number,digits,channel,error,px(30));
    }

    void padKey(String name,boolean apply,Runnable action){
        TextView key=add(name,action);
        IptvAirStyle.tile(key,apply?0x2589e7da:0x15ffffff,px(11));
        key.setHeight(px(55));
        key.setPadding(px(4),0,px(4),0);
        key.setMaxLines(1);
        if(apply){
            key.setTextColor(SoftLight.colors(SoftLight.MINT,SoftLight.INK,SoftLight.FOCUS));
            key.setAutoSizeTextTypeUniformWithConfiguration(px(11),px(16),1,TypedValue.COMPLEX_UNIT_PX);
        }else{
            key.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(24));
            key.setFontFeatureSettings("tnum");
        }
    }

    void erase(Runnable action){
        ImageView key=new ImageView(owner.getContext());
        key.setImageResource(R.drawable.player_erase);
        key.setImageTintList(SoftLight.colors(SoftLight.SOFT,SoftLight.INK,SoftLight.FOCUS));
        key.setContentDescription(owner.getContext().getString(R.string.ui_delete));
        key.setMinimumHeight(px(55));
        key.setScaleType(ImageView.ScaleType.FIT_CENTER);
        key.setPadding(0,px(16),0,px(16));
        key.setMaxHeight(px(55));
        key.setAdjustViewBounds(true);
        IptvAirStyle.tile(key,0x15ffffff,px(11));
        button(key,action,false);
    }

    void trackSection(int section){
        TextView label=label(owner.getContext().getString(section),15);
        label.setTextColor(SoftLight.MINT);
        IptvAirStyle.icon(label,section==R.string.ui_sound?R.drawable.timer_speaker:R.drawable.player_captions,
                px(19),px(9),SoftLight.MINT);
        body.addView(label,-1,-2);
    }

    void track(IptvTracks.Item item,Runnable select){
        TextView row=add(item.name,select);
        row.setContentDescription(item.label);
        row.setMinHeight(px(39));
        row.setPaddingRelative(px(16),px(5),px(12),px(5));
        if(item.checked || item.playing){
            android.graphics.drawable.Drawable mark=owner.getContext().getDrawable(
                    item.checked?R.drawable.soft_check:R.drawable.player_play).mutate();
            int size=px(item.checked?19:16);
            mark.setBounds(0,0,size,size);
            mark.setTintList(SoftLight.colors(item.checked?SoftLight.MINT:SoftLight.SOFT,SoftLight.INK,SoftLight.FOCUS));
            row.setCompoundDrawablePadding(px(10));
            row.setCompoundDrawablesRelative(null,null,mark,null);
        }
    }

    void reminders(){
        header(R.drawable.air_bell);
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)box.getLayoutParams();
        lp.width=Math.min(lp.width,px(662));
        lp.gravity=Gravity.CENTER;
        lp.setMarginStart(0);
    }

    private LinearLayout program(String when,String title,boolean interactive){
        LinearLayout details=new LinearLayout(owner.getContext());
        details.setOrientation(LinearLayout.VERTICAL);
        details.setDuplicateParentStateEnabled(interactive);
        TextView meta=label(when,14);
        meta.setFontFeatureSettings("tnum");
        meta.setMaxLines(1);
        meta.setPadding(0,0,0,0);
        TextView name=label(title,interactive?17:19);
        name.setMaxLines(interactive?1:2);
        name.setPadding(0,px(1),0,0);
        if(interactive){
            SoftLight.child(meta,true);
            SoftLight.child(name,false);
        }else{
            meta.setTextColor(SoftLight.SOFT);
            SoftLight.type(name,700);
        }
        details.addView(meta,-1,-2);
        details.addView(name,-1,-2);
        return details;
    }

    void summary(String when,String title){
        LinearLayout details=program(when,title,false);
        details.setBackground(IptvAirStyle.plate(0x10ffffff,px(11)));
        details.setPadding(px(12),px(9),px(12),px(9));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.setMargins(px(2),px(6),px(2),px(8));
        body.addView(details,lp);
    }

    void reminder(String when,String title,Runnable remove){
        LinearLayout row=new LinearLayout(owner.getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(11),px(6),px(11),px(6));
        IptvAirStyle.tile(row,0x0affffff,px(11));
        row.addView(program(when,title,true),new LinearLayout.LayoutParams(0,-2,1));
        String delete=owner.getContext().getString(R.string.ui_delete);
        TextView action=label(delete,14);
        action.setMaxWidth(px(180));
        action.setPaddingRelative(px(12),0,0,0);
        action.setDuplicateParentStateEnabled(true);
        action.setTextColor(SoftLight.colors(SoftLight.ERROR,SoftLight.ERROR_INK,SoftLight.FOCUS));
        IptvAirStyle.icon(action,R.drawable.soft_trash,px(17),px(6),SoftLight.ERROR);
        row.addView(action,-2,-2);
        row.setContentDescription(when+" · "+title+" · "+delete);
        button(row,remove,false);
    }

    void archive(boolean error){
        IptvAirStyle.icon(heading,error?R.drawable.service_warning:R.drawable.air_recent,
                px(24),px(10),error?SoftLight.ERROR:SoftLight.GOLD);
    }

    void airHeader(){
        header(R.drawable.iptv_air_menu);
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)box.getLayoutParams();
        box.setBackground(null);
        shade.setBackground(SoftLight.shade(owner.getContext(),lp.width+lp.getMarginStart()));
    }

    void recentHeader(String value){
        header(R.drawable.air_recent);
        shelf=true;
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)box.getLayoutParams();
        lp.gravity=Gravity.BOTTOM|Gravity.START;
        box.setBackground(null);
        shade.setBackground(SoftLight.gradient(true,
                new int[]{0x6007121e,0xc807121e,0xef07121e,0xfc07121e},new float[]{0,.14f,.6f,1}));
        if(value!=null){
            box.removeView(heading);
            LinearLayout line=new LinearLayout(owner.getContext());
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
            TextView counter=label(value,15);
            counter.setTextColor(SoftLight.MINT);
            counter.setFontFeatureSettings("tnum");
            counter.setMaxLines(1);
            counter.setMaxWidth(px(400));
            line.addView(counter,-2,-2);
            box.addView(line,0,new LinearLayout.LayoutParams(-1,-2));
        }
    }

    private void button(View view,Runnable action,boolean card){
        int pos=buttons.size();
        if(pos%columns==0){
            LinearLayout row=new LinearLayout(owner.getContext());
            // A partial history page keeps four visual slots but only real channels take focus.
            if(card){
                row.setWeightSum(4);
                row.setPaddingRelative(0,0,(4-columns)*2*px(5),0);
            }
            body.addView(row,-1,-2);
        }
        LinearLayout row=(LinearLayout)body.getChildAt(body.getChildCount()-1);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,card?px(142):-2,1);
        int gap=px(card?5:2);
        lp.setMargins(gap,px(card?7:3),gap,px(card?8:2));
        row.addView(view,lp);
        buttons.add(view);
        view.setTag(pos);
        view.setFocusableInTouchMode(true);
        view.setEnabled(action!=null);
        view.setAlpha(action==null?.55f:1f);
        view.setOnFocusChangeListener((v,focus)->{
            if(focus) index=pos;
        });
        if(action!=null) view.setOnClickListener(v->{ if(shade.getParent()!=null) action.run(); });
    }

    TextView add(String name,Runnable action){
        TextView view=label(name,columns>1?16:17);
        SoftLight.action(view);
        view.setMinHeight(px(48));
        if(columns>1)view.setGravity(Gravity.CENTER);
        button(view,action,false);
        return view;
    }

    void action(int icon,String name,Runnable action){
        TextView view=add(name,action);
        IptvAirStyle.icon(view,icon,px(20),px(13),SoftLight.SOFT);
        view.setMinHeight(px(shelf?39:46));
    }

    void history(String name,boolean enabled,Runnable action){
        toggle(R.drawable.soft_clock,name,enabled,action);
    }

    void toggle(int icon,String name,boolean enabled,Runnable action){
        TextView view=add(name,action);
        android.graphics.drawable.Drawable toggle=owner.getContext().getDrawable(
                enabled?R.drawable.soft_on:R.drawable.soft_off).mutate();
        toggle.setBounds(0,0,px(34),px(19));
        IptvAirStyle.icon(view,icon,px(20),px(13),SoftLight.SOFT);
        view.setCompoundDrawablesRelative(view.getCompoundDrawablesRelative()[0],null,toggle,null);
        view.setContentDescription(name+" · "+owner.getContext().getString(enabled?R.string.ui_on:R.string.ui_off_64));
        view.setMinHeight(px(39));
    }

    private void center(FrameLayout card,View child,int width,int height,int y){
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(width,height,Gravity.CENTER_HORIZONTAL);
        lp.topMargin=px(y);
        child.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(child,lp);
    }

    void recent(IptvStore.Channel channel,long now,Runnable action){
        String name=channel.displayName();
        IptvStore.Program program=channel.current(now);
        FrameLayout card=new FrameLayout(owner.getContext());
        card.setContentDescription(program==null?name:name+" · "+program.title);
        IptvAirStyle.tile(card,0xef1c3043,px(13));
        button(card,action,true);

        String shortName=channel.name.trim();
        String initial=shortName.isEmpty()?"":shortName.substring(0,shortName.offsetByCodePoints(0,1));
        TextView fallback=label(initial.toUpperCase(java.util.Locale.ROOT),23);
        fallback.setPadding(0,0,0,0);
        fallback.setGravity(Gravity.CENTER);
        fallback.setTextColor(SoftLight.MINT);
        fallback.setBackground(IptvAirStyle.plate(0xff183c4b,px(23)));
        center(card,fallback,px(46),px(46),13);
        if(!TextUtils.isEmpty(channel.logo)){
            // The opaque logo plate covers the initial only after the loader shows an image.
            ImageView image=new ImageView(owner.getContext());
            image.setBackground(IptvAirStyle.plate(0xff15283b,px(10)));
            image.setPadding(px(3),px(3),px(3),px(3));
            center(card,image,px(82),px(48),12);
            logos.add(image);
            IptvLogos.bind(image,channel.logo);
        }
        TextView title=label(name,17);
        SoftLight.child(title,false);
        title.setGravity(Gravity.CENTER);
        title.setPadding(px(8),0,px(8),0);
        title.setMaxLines(program==null?2:1);
        center(card,title,-1,px(program==null?59:29),65);
        if(program==null)return;

        TextView show=label(program.title,14);
        SoftLight.child(show,true);
        show.setGravity(Gravity.CENTER);
        show.setMaxLines(1);
        show.setPadding(px(8),0,px(8),0);
        center(card,show,-1,px(25),94);
        if(program.end<=program.start)return;
        LinearLayout track=new LinearLayout(owner.getContext());
        track.setBackground(IptvAirStyle.plate(0x508090a0,px(2)));
        track.setWeightSum(1f);
        track.setDuplicateParentStateEnabled(true);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,px(3),Gravity.BOTTOM);
        lp.setMargins(px(14),0,px(14),px(12));
        card.addView(track,lp);
        View elapsed=new View(owner.getContext());
        GradientDrawable progress=IptvAirStyle.plate(SoftLight.MINT,px(2));
        progress.setColor(SoftLight.colors(SoftLight.MINT,0xff126e68,SoftLight.FOCUS));
        elapsed.setBackground(progress);
        elapsed.setDuplicateParentStateEnabled(true);
        float fraction=(now-program.start)/(float)(program.end-program.start);
        track.addView(elapsed,new LinearLayout.LayoutParams(0,-1,fraction));
    }
    void columns(int value){columns=Math.max(1,value);if(value>1)strip=value;}
    void pageEdges(int before,int after){left=before;right=after;}
    int position(){return index;}
    void focus(int pos){
        if(buttons.isEmpty())return;
        int n=Math.max(0,Math.min(buttons.size()-1,pos));
        for(int i=0;i<buttons.size();i++){
            int candidate=(n+i)%buttons.size();
            View target=buttons.get(candidate);
            if(target.isEnabled()){
                index=candidate;
                target.requestFocusFromTouch();
                return;
            }
        }
    }
    boolean key(int key,boolean down){
        int step;
        switch(key){
            case KeyEvent.KEYCODE_DPAD_LEFT:step=-1;break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:step=1;break;
            case KeyEvent.KEYCODE_DPAD_UP:step=-columns;break;
            case KeyEvent.KEYCODE_DPAD_DOWN:step=columns;break;
            case KeyEvent.KEYCODE_CHANNEL_UP:case KeyEvent.KEYCODE_CHANNEL_DOWN:return true;
            default:return false;
        }
        if(!down)return true;
        if(key==KeyEvent.KEYCODE_DPAD_LEFT && left==index && pageLeft!=null){pageLeft.run();return true;}
        if(key==KeyEvent.KEYCODE_DPAD_RIGHT && right==index && pageRight!=null){pageRight.run();return true;}
        if(strip==3 && left==-1) {
            // The Back row has one column, so the step alone cannot identify the axis.
            if(key==KeyEvent.KEYCODE_DPAD_LEFT || key==KeyEvent.KEYCODE_DPAD_RIGHT){
                if(index>=12 || index/3!=(index+step)/3)return true;
            }else if(step<0)step=-3;
            else step=index>=9?12-index:3;
            if(step==0)return true;
        }else if(right>=0 && index<=right){
            if(key==KeyEvent.KEYCODE_DPAD_UP)return true;
            if(key==KeyEvent.KEYCODE_DPAD_DOWN)step=right+1-index;
            if(step==-1 && index==0 || key==KeyEvent.KEYCODE_DPAD_RIGHT && index==right)return true;
        }else if(key==KeyEvent.KEYCODE_DPAD_LEFT || key==KeyEvent.KEYCODE_DPAD_RIGHT)return true;
        for(int n=index+step;n>=0&&n<buttons.size();n+=step){
            if(buttons.get(n).isEnabled()){focus(n);break;}
        }
        return true;
    }
    Runnable pageLeft,pageRight;
    void confirm(){if(index<buttons.size())buttons.get(index).performClick();}
    void back(){back.run();}
    void dismiss(){
        for(ImageView image:logos) IptvLogos.unbind(image);
        owner.removeView(shade);
    }
}
