package tv.nature.home;

import android.content.Context;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadPoolExecutor;

import tv.nature.home.IptvStore.Channel;
import tv.nature.home.IptvStore.Program;
import tv.nature.home.IptvTimeline.Slot;

import static android.view.KeyEvent.*;
import static tv.nature.home.IptvTimeline.HALF;
import static tv.nature.home.IptvTimeline.WINDOW;

/** Local guide overlay. Only explicit confirmation may ask the host to change streams. */
final class IptvGrid extends FrameLayout {
    interface Host {
        void close();
        void watch(Channel channel);
        void settings();
        void reminders(Channel channel,Program program);
        default void archive(Channel channel,Program program){}
    }

    interface Query {Runnable fetch(CancellationSignal signal) throws IOException;}

    private static final int X=225, TRACK=660;
    private final int pageSize,step;
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd.MM");
    private final int unit;
    private final Host host;
    private final List<Channel> channels;
    private final boolean direct;
    private final FrameLayout panel,schedule;
    private final TextView date,status,hint;
    private final TextView[] header=new TextView[4],hours=new TextView[4];
    private final IptvGridRow[] rows;
    private final TextView[] names;
    private final ImageView[] logos;
    private final View marker;
    private final IptvTimeline timeline;
    private final ThreadPoolExecutor reader=IdleWorkers.pool(1);
    private final Runnable tick=this::tick;
    private CancellationSignal pending;
    private int selected,first,toolbar=-1;
    private long revision=-1;
    private boolean disposed,loading,confirmHeld;
    private ZoneId zone=ZoneId.systemDefault();
    private IptvGuideSearch search;
    private FrameLayout details;
    private final List<TextView> actions=new ArrayList<>();
    private int actionIndex;

    IptvGrid(Context context){
        this(context,context.getResources().getDisplayMetrics().widthPixels,
                context.getResources().getDisplayMetrics().heightPixels,Collections.emptyList(),0,false,new Host(){
                    public void close(){}
                    public void watch(Channel channel){}
                    public void settings(){}
                    public void reminders(Channel channel,Program program){}
                });
    }

    IptvGrid(Context context,int w,int h,List<Channel> channels,int selected,boolean startSearch,Host host){
        super(context);
        boolean portrait=PhoneLayout.portrait(context);
        pageSize=portrait?6:TvReadability.index(context)==0?5:4;
        step=310/pageSize;
        rows=new IptvGridRow[pageSize];
        names=new TextView[pageSize];
        logos=new ImageView[pageSize];
        this.unit=portrait?Math.round(Math.min(900*getResources().getDisplayMetrics().density,h*1.6f))
                :Math.min(w,Math.round(h*1.78f));
        this.host=host;
        this.channels=new ArrayList<>(channels);
        this.selected=Math.max(0,Math.min(this.channels.size()-1,selected));
        this.first=this.selected/pageSize*pageSize;
        this.direct=startSearch;
        timeline=new IptvTimeline(System.currentTimeMillis(),zone);
        for(Channel c:channels)timeline.historyDays=Math.max(timeline.historyDays,IptvArchive.days(c));
        setTag("iptvGrid");
        setBackgroundColor(0x99030a13);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setOnClickListener(v->back());
        panel=new FrameLayout(context);
        panel.setClickable(true);
        panel.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(0xf9102033);
        bg.setCornerRadius(px(19));
        panel.setBackground(bg);
        if(portrait) {
            android.widget.HorizontalScrollView viewport=new android.widget.HorizontalScrollView(context);
            viewport.addView(panel,new LayoutParams(px(904),px(500)));
            addView(viewport,new LayoutParams(-1,px(500),Gravity.CENTER));
        } else addView(panel,new LayoutParams(px(904),px(500),Gravity.CENTER));
        schedule=new FrameLayout(context);
        panel.addView(schedule,-1,-1);
        TextView title=label(schedule,s(R.string.iptv_grid),21,18,8,219,52);
        IptvAirStyle.icon(title,R.drawable.soft_guide,px(22),px(9),SoftLight.MINT);
        date=label(schedule,"",15,244,8,132,52);
        date.setTextColor(SoftLight.SOFT);
        header[0]=button(schedule,"gridNow",R.string.iptv_guide_now,382,12,110,44,()->{
            timeline.now(System.currentTimeMillis(),zone);
            toolbar=-1;
            showGrid();
        });
        header[1]=button(schedule,"gridSearch",R.string.iptv_grid_search,500,12,108,44,this::showSearch);
        header[2]=button(schedule,"gridReminders",R.string.iptv_grid_reminders,616,12,158,44,()->host.reminders(null,null));
        header[3]=button(schedule,"gridSettings",R.string.iptv_grid_settings,782,12,104,44,host::settings);
        header[3].setContentDescription(s(R.string.iptv_guide));
        int[] icons={R.drawable.soft_clock,R.drawable.setup_search,R.drawable.air_bell,R.drawable.quick_control};
        for(int i=0;i<header.length;i++){
            iconIfSpace(header[i],icons[i]);
            hours[i]=label(schedule,"",14,X+i*TRACK/4,60,TRACK/4,30);
            hours[i].setTextColor(SoftLight.SOFT);
        }
        // Keep the time line behind glyphs and the solid selection.
        marker=new View(context);
        marker.setBackgroundColor(0x9589e7da);
        put(schedule,marker,X,89,2,312);
        for(int i=0;i<pageSize;i++)createRow(i);
        status=label(schedule,"",18,18,404,868,46);
        status.setTag("gridStatus");
        SoftLight.type(status,700);
        hint=label(schedule,"",15,18,443,868,48);
        hint.setTextColor(SoftLight.SOFT);
        hint.setMaxLines(2);
    }

    int px(int n){return Math.round(unit*n/1000f);}
    String s(int id){return getContext().getString(id);}
    static String clock(long millis,ZoneId zone){return CLOCK.format(Instant.ofEpochMilli(millis).atZone(zone));}
    String dated(long millis){return DATE.format(Instant.ofEpochMilli(millis).atZone(zone))+"  "+clock(millis,zone);}
    String interval(Program p){return dated(p.start)+"–"+clock(p.end,zone);}

    void put(FrameLayout parent,View v,int x,int y,int w,int h){
        LayoutParams lp=new LayoutParams(px(w),px(h));
        lp.leftMargin=px(x);
        lp.topMargin=px(y);
        parent.addView(v,lp);
    }

    TextView label(FrameLayout parent,String text,int size,int x,int y,int w,int h){
        TextView view=new TextView(getContext());
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(size)*TvReadability.scale(getContext()));
        view.setTextColor(SoftLight.TEXT);
        SoftLight.type(view,size>=20?700:500);
        view.setFontFeatureSettings("tnum");
        view.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        view.setMaxLines(1);
        view.setEllipsize(TextUtils.TruncateAt.END);
        put(parent,view,x,y,w,h);
        return view;
    }

    void iconIfSpace(TextView view,int icon){
        int space=view.getLayoutParams().width-px(17)-px(6);
        int start=(int)((space-view.getPaint().measureText(view.getText().toString()))/2);
        if(start<px(6))return;
        IptvAirStyle.icon(view,icon,px(17),px(6),SoftLight.SOFT);
        view.setPadding(start,0,px(5),0);
        view.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
    }

    TextView button(FrameLayout parent,String tag,int id,int x,int y,int w,int h,Runnable press){
        TextView v=label(parent,s(id),15,x,y,w,h);
        v.setTag(tag);
        v.setGravity(Gravity.CENTER);
        v.setPadding(px(5),0,px(5),0);
        v.setMaxLines(2);
        v.setFocusableInTouchMode(true);
        SoftLight.action(v);
        IptvAirStyle.tile(v,0x10ffffff,px(10));
        v.setOnFocusChangeListener((view,focus)->{
            if(focus&&parent==schedule){
                for(int i=0;i<header.length;i++)if(header[i]==view)toolbar=i;
                drawSelection();
            }
        });
        v.setOnClickListener(view->{view.requestFocusFromTouch();press.run();});
        return v;
    }

    private void createRow(int index){
        int y=95+index*step;
        TextView name=names[index]=label(schedule,"",15,18,y,201,step-5);
        name.setMaxLines(2);
        SoftLight.type(name,600);
        GradientDrawable band=IptvAirStyle.plate(0,px(8));
        band.setColor(SoftLight.colors(0,0x2489e7da,SoftLight.SELECTED));
        name.setBackground(band);
        name.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        name.setOnClickListener(v->select(first+index));
        ImageView logo=logos[index]=new ImageView(getContext());
        logo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        put(schedule,logo,20,y+(step-38)/2,39,33);
        IptvGridRow row=rows[index]=new IptvGridRow(getContext());
        row.setTag("gridRows"+index);
        row.setAccessibilityDelegate(new AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View view,AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(view,info);
                info.setScrollable(true);
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
            }
            @Override public boolean performAccessibilityAction(View view,int action,Bundle args){
                if(action!=AccessibilityNodeInfo.ACTION_SCROLL_FORWARD&&action!=AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                    return super.performAccessibilityAction(view,action,args);
                if(loading||disposed||first+index>=channels.size())return false;
                select(first+index);
                step(action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD?1:-1);
                return true;
            }
        });
        row.setOnClickListener(v->{
            if(loading)return;
            Slot hit=row.touched();
            if(hit!=null)timeline.cursor=hit.start+(hit.end-hit.start)/2;
            select(first+index);
            activate(channels.get(selected),row.slot(timeline.cursor).program);
        });
        put(schedule,row,X,y,TRACK,step-5);
    }

    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();
        if(disposed)return;
        if(direct)showSearch();else showGrid();
        scheduleTick();
    }

    private void scheduleTick(){postDelayed(tick,60_000-System.currentTimeMillis()%60_000+30);}
    private void tick(){
        if(disposed)return;
        if(isShown()&&details==null&&getImportantForAccessibility()!=IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS){
            boolean reload=revision!=IptvStore.revision()||!zone.equals(ZoneId.systemDefault());
            zone=ZoneId.systemDefault();
            if(search!=null){
                revision=IptvStore.revision();
                search.tick(reload);
            }
            else if(reload&&!loading)showGrid();
            else drawSelection();
        }
        scheduleTick();
    }

    void load(Query query,Runnable failed){
        cancel();
        CancellationSignal signal=new CancellationSignal();
        pending=signal;
        reader.execute(()->{
            if(signal.isCanceled())return;
            Runnable update;
            try{update=query.fetch(signal);}
            catch(OperationCanceledException ex){return;}
            catch(IOException|RuntimeException ex){update=failed;}
            Runnable accept=update;
            post(()->{
                if(signal!=pending||disposed)return;
                pending=null;
                accept.run();
            });
        });
    }

    void cancel(){
        if(pending!=null)pending.cancel();
        pending=null;
        reader.getQueue().clear();
    }

    void dispose(){
        if(disposed)return;
        disposed=true;
        removeCallbacks(tick);
        cancel();
        reader.shutdownNow();
        if(search!=null)search.hideKeyboard();
        for(ImageView logo:logos)IptvLogos.unbind(logo);
    }

    private void showGrid(){
        schedule.setVisibility(VISIBLE);
        loading=true;
        revision=IptvStore.revision();
        long from=timeline.start;
        int end=Math.min(channels.size(),first+pageSize);
        List<Channel> slice=channels.subList(Math.max(0,first-1),Math.min(channels.size(),end+1));
        for(int i=0;i<pageSize;i++){
            boolean visible=first+i<end;
            names[i].setVisibility(visible?VISIBLE:GONE);
            rows[i].setVisibility(visible?VISIBLE:GONE);
            Channel c=visible?channels.get(first+i):null;
            IptvLogos.bind(logos[i],c==null?null:c.logo);
            if(visible){
                String title=(first+i+1)+"  "+c.displayName();
                names[i].setPadding(px(TextUtils.isEmpty(c.logo)?10:47),0,px(4),0);
                names[i].setText(title);
                rows[i].setContentDescription(title);
                rows[i].bind(from,Collections.emptyList());
            }
        }
        drawSelection();
        resume();
        if(channels.isEmpty()){bind(Collections.emptyMap(),false);return;}
        Context context=getContext().getApplicationContext();
        load(signal->{
            Map<String,List<Program>> programs=IptvGuide.grid(context,slice,from-HALF,from+WINDOW+HALF,signal);
            return ()->bind(programs,false);
        },()->bind(Collections.emptyMap(),true));
    }

    private void bind(Map<String,List<Program>> programs,boolean failed){
        loading=false;
        for(int i=0;i<pageSize&&first+i<channels.size();i++){
            Channel c=channels.get(first+i);
            List<Slot> slots=timeline.slots(programs.getOrDefault(c.id,Collections.emptyList()));
            if(IptvArchive.days(c)>0){
                long now=System.currentTimeMillis();
                for(Slot slot:slots)slot.replay=IptvArchive.available(c,slot.program,now);
            }
            rows[i].bind(timeline.start,slots);
        }
        drawSelection();
        if(failed)status.setText(R.string.iptv_read_error);
    }

    private void drawSelection(){
        long now=System.currentTimeMillis();
        date.setText(dated(timeline.cursor));
        for(int i=0;i<4;i++)hours[i].setText(clock(timeline.start+i*HALF,zone));
        marker.setVisibility(now>=timeline.start&&now<timeline.start+WINDOW?VISIBLE:GONE);
        marker.setTranslationX((float)(now-timeline.start)/WINDOW*px(TRACK));
        for(int i=0;i<pageSize&&first+i<channels.size();i++){
            boolean highlight=first+i==selected;
            names[i].setSelected(highlight);
            names[i].setTextColor(highlight?SoftLight.MINT:SoftLight.TEXT);
            Slot slot=rows[i].slot(timeline.cursor);
            rows[i].update(now,highlight&&toolbar<0?slot:null);
            if(slot!=null){
                String info=channels.get(first+i).name+" · "+(slot.program==null?s(R.string.iptv_grid_gap):
                        interval(slot.program)+" · "+slot.program.title);
                rows[i].setContentDescription(slot.replay?info+" · "+s(R.string.iptv_grid_replay):info);
            }
        }
        if(channels.isEmpty()||loading){
            status.setText(channels.isEmpty()?R.string.iptv_add_guide:R.string.ui_downloading);
            hint.setText("");
            return;
        }
        Slot slot=rows[selected-first].slot(timeline.cursor);
        if(slot==null)return;
        Program p=slot.program;
        String suffix="";
        if(p!=null&&p.start<=now&&now<p.end)
            suffix=" · "+getContext().getString(R.string.iptv_grid_left,(p.end-now+59_999)/60_000);
        if(slot.replay)suffix+=" · ↺ "+getContext().getString(R.string.iptv_grid_depth,
                IptvArchive.days(channels.get(selected)));
        if(p==null)status.setText(R.string.iptv_grid_gap);
        else{
            String time=interval(p);
            SpannableString line=new SpannableString(time+" · "+p.title+suffix);
            line.setSpan(new ForegroundColorSpan(SoftLight.MINT),0,time.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if(!suffix.isEmpty())line.setSpan(new ForegroundColorSpan(SoftLight.SOFT),
                    line.length()-suffix.length(),line.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            status.setText(line);
        }
        int action=p==null||p.start<=now&&p.end>now?R.string.iptv_grid_watch
                :p.start>now?R.string.iptv_grid_remind:R.string.iptv_grid_details;
        if(slot.replay&&p.end<=now)action=R.string.iptv_grid_from_start;
        // An empty slot alone does not tell us whether XMLTV is configured.
        String help="OK · "+s(action)+"     CH± · "+s(R.string.iptv_grid_pages)
                +"     ↩ · "+s(R.string.ui_back);
        hint.setText(help);
    }

    private void select(int position){
        if(channels.isEmpty())return;
        selected=Math.max(0,Math.min(position,channels.size()-1));
        toolbar=-1;
        if(selected<first||selected>=first+pageSize){
            first=selected/pageSize*pageSize;
            showGrid();
        }else{
            rows[selected-first].requestFocusFromTouch();
            drawSelection();
        }
    }

    private void step(int direction){
        if(channels.isEmpty()||loading)return;
        long from=timeline.start;
        timeline.step(rows[selected-first].slot(timeline.cursor),direction,System.currentTimeMillis(),zone);
        if(timeline.start!=from)showGrid();else drawSelection();
    }

    private void showSearch(){
        cancel();
        revision=IptvStore.revision();
        schedule.setVisibility(GONE);
        search=new IptvGuideSearch(this,panel);
        search.resume();
    }

    void activate(Channel channel,Program program){
        long now=System.currentTimeMillis();
        boolean live=program==null||program.start<=now&&now<program.end;
        boolean replay=program!=null&&IptvArchive.available(channel,program,now);
        if(live&&!replay){host.watch(channel);return;}
        if(program.start>now){host.reminders(channel,program);return;}
        details=new FrameLayout(getContext());
        (search==null?schedule:search.box).setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        details.setBackground(IptvAirStyle.plate(0xff102033,px(19)));
        details.setClickable(true);
        panel.addView(details,-1,-1);
        TextView name=label(details,channel.displayName(),20,50,51,800,55);
        IptvAirStyle.icon(name,R.drawable.iptv_air_menu,px(22),px(10),SoftLight.MINT);
        label(details,interval(program),18,50,109,800,42).setTextColor(SoftLight.MINT);
        TextView title=label(details,program.title,25,50,162,800,166);
        title.setGravity(Gravity.TOP|Gravity.START);
        title.setMaxLines(5);
        if(live)action("gridWatch",R.string.iptv_grid_watch,()->{back();host.watch(channel);});
        if(replay)action("gridArchive",R.string.iptv_grid_from_start,()->{back();host.archive(channel,program);});
        action("gridBack",R.string.ui_back,this::back);
        actionIndex=0;
        actions.get(0).requestFocusFromTouch();
    }

    private void action(String tag,int label,Runnable press){
        TextView view=button(details,tag,label,50+actions.size()*270,352,258,54,press);
        iconIfSpace(view,label==R.string.ui_back?R.drawable.air_back:
                label==R.string.iptv_grid_from_start?R.drawable.air_recent:R.drawable.quick_play);
        actions.add(view);
    }

    void resume(){
        if(disposed)return;
        if(details!=null)actions.get(actionIndex).requestFocusFromTouch();
        else if(search!=null)search.resume();
        else if(toolbar>=0||channels.isEmpty())header[Math.max(0,toolbar)].requestFocusFromTouch();
        else rows[selected-first].requestFocusFromTouch();
    }

    void back(){
        if(details!=null){
            panel.removeView(details);
            details=null;
            actions.clear();
            (search==null?schedule:search.box).setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            resume();
        }else if(search!=null&&!direct){
            search.hideKeyboard();
            panel.removeView(search.box);
            search=null;
            showGrid();
        }else host.close();
    }

    boolean key(KeyEvent event){
        if(disposed||event.isCtrlPressed()||event.isAltPressed()||event.isMetaPressed())return false;
        int key=event.getKeyCode();
        boolean down=event.getAction()==ACTION_DOWN;
        boolean press=down&&event.getRepeatCount()==0;
        if(key==KEYCODE_BACK||key==KEYCODE_GUIDE){
            if(press)back();
            return true;
        }
        boolean ok=key==KEYCODE_ENTER||key==KEYCODE_NUMPAD_ENTER||key==KEYCODE_DPAD_CENTER;
        if(ok&&!down&&confirmHeld){
            confirmHeld=false;
            return true;
        }
        boolean page=key==KEYCODE_CHANNEL_UP||key==KEYCODE_CHANNEL_DOWN||key==KEYCODE_PAGE_UP||key==KEYCODE_PAGE_DOWN;
        boolean arrows=key>=KEYCODE_DPAD_UP&&key<=KEYCODE_DPAD_RIGHT;
        if(details!=null){
            if(ok&&press)actions.get(actionIndex).performClick();
            if(arrows&&down){
                int step=key==KEYCODE_DPAD_LEFT||key==KEYCODE_DPAD_UP?-1:1;
                actionIndex=Math.max(0,Math.min(actionIndex+step,actions.size()-1));
                actions.get(actionIndex).requestFocusFromTouch();
            }
            return ok||page||arrows;
        }
        if(search!=null)return search.key(event,ok,page,arrows);
        if(!ok&&!page&&!arrows)return false;
        if(!down)return true;
        if(page){
            int direction=key==KEYCODE_CHANNEL_UP||key==KEYCODE_PAGE_UP?-1:1;
            if(first+direction*pageSize>=0&&first+direction*pageSize<channels.size())select(selected+direction*pageSize);
        }else if(ok){
            confirmHeld=true;
            if(press){
                if(toolbar>=0)header[toolbar].performClick();
                else if(!channels.isEmpty()&&!loading)rows[selected-first].performClick();
            }
        }else if(toolbar>=0){
            if(key==KEYCODE_DPAD_UP&&first>0)select(first-1);
            if(key==KEYCODE_DPAD_DOWN)select(selected);
            if(key==KEYCODE_DPAD_LEFT&&toolbar>0)header[toolbar-1].requestFocusFromTouch();
            if(key==KEYCODE_DPAD_RIGHT&&toolbar<header.length-1)header[toolbar+1].requestFocusFromTouch();
        }else if(key==KEYCODE_DPAD_UP&&selected==first)header[0].requestFocusFromTouch();
        else if(key==KEYCODE_DPAD_UP||key==KEYCODE_DPAD_DOWN)select(selected+(key==KEYCODE_DPAD_UP?-1:1));
        else step(key==KEYCODE_DPAD_LEFT?-1:1);
        return true;
    }
}
