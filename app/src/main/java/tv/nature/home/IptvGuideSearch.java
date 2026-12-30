package tv.nature.home;

import android.content.Context;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.TextAppearanceSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static android.view.KeyEvent.*;
import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static tv.nature.home.IptvStore.Program;

final class IptvGuideSearch {
    final FrameLayout box;
    private static final int PAGE=5;
    private static final int[] DAYS={R.string.iptv_grid_days,R.string.iptv_guide_now,
            R.string.iptv_grid_today,R.string.iptv_grid_tomorrow};
    private final IptvGrid grid;
    private final EditText query;
    private final TextView day,scope,go,replays,status,previous,next,page;
    private final TextView[] results=new TextView[PAGE];
    private final List<View> controls=new ArrayList<>();
    private List<IptvGuide.Hit> hits=Collections.emptyList();
    private int filter,offset;
    private boolean stars,replayOnly;
    private View target;

    IptvGuideSearch(IptvGrid grid,FrameLayout panel){
        this.grid=grid;
        box=new FrameLayout(grid.getContext());
        panel.addView(box,-1,-1);
        TextView heading=grid.label(box,grid.s(R.string.iptv_grid_search),22,18,8,355,45);
        IptvAirStyle.icon(heading,R.drawable.setup_search,grid.px(22),grid.px(9),SoftLight.MINT);
        query=new EditText(grid.getContext());
        query.setTag("gridQuery");
        query.setHint(R.string.iptv_grid_title);
        query.setHintTextColor(SoftLight.SOFT);
        query.setTextColor(SoftLight.TEXT);
        query.setBackgroundResource(R.drawable.soft_field);
        query.setTextSize(TypedValue.COMPLEX_UNIT_PX,grid.px(16));
        query.setSingleLine(true);
        query.setPadding(grid.px(12),0,grid.px(12),0);
        query.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        query.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|EditorInfo.IME_FLAG_NO_FULLSCREEN);
        query.setOnEditorActionListener((v,action,e)->{
            if(action!=EditorInfo.IME_ACTION_SEARCH&&action!=EditorInfo.IME_ACTION_DONE)return false;
            find(0,true);
            return true;
        });
        grid.put(box,query,18,58,272,48);
        SoftLight.type(query,500);
        day=grid.button(box,"gridDay",DAYS[0],297,58,120,48,()->rotate(1));
        scope=grid.button(box,"gridScope",R.string.iptv_grid_all,424,58,162,48,this::toggle);
        go=grid.button(box,"gridGo",R.string.iptv_grid_search,593,58,100,48,()->find(0,true));
        replays=grid.button(box,"gridAvailable",R.string.iptv_grid_available,700,58,185,48,this::toggleReplay);
        grid.iconIfSpace(go,R.drawable.setup_search);
        Collections.addAll(controls,query,day,scope,go,replays);
        status=grid.label(box,grid.s(R.string.iptv_grid_title),16,18,114,856,42);
        status.setTag("gridSearchStatus");
        for(int i=0;i<PAGE;i++){
            int pos=i;
            TextView result=grid.button(box,"gridHit"+i,R.string.iptv_grid_gap,18,115+i*63,867,58,()->open(pos));
            result.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
            result.setTextSize(TypedValue.COMPLEX_UNIT_PX,grid.px(16));
            result.setPadding(grid.px(13),0,grid.px(13),0);
            result.setVisibility(GONE);
            results[i]=result;
            controls.add(result);
        }
        previous=grid.button(box,"gridPrev",R.string.iptv_prev_page,18,438,282,46,()->turn(-1));
        page=grid.label(box,"",17,323,438,260,46);
        page.setGravity(Gravity.CENTER);
        page.setTextColor(SoftLight.MINT);
        next=grid.button(box,"gridNext",R.string.iptv_next_page,603,438,282,46,()->turn(1));
        grid.iconIfSpace(previous,R.drawable.air_back);
        grid.iconIfSpace(next,R.drawable.air_forward);
        previous.setVisibility(GONE);
        next.setVisibility(GONE);
        Collections.addAll(controls,previous,next);
        for(View control:controls)control.setOnFocusChangeListener((v,focused)->{
            if(focused)target=v;
            if(v==query&&!focused)hideKeyboard();
        });
        target=query;
    }

    private void rotate(int n){
        filter=Math.floorMod(filter+n,DAYS.length);
        day.setText(DAYS[filter]);
        accent(day,filter!=0);
        find(0,false);
    }

    private void toggle(){
        stars=!stars;
        scope.setText(stars?R.string.iptv_favorites:R.string.iptv_grid_all);
        accent(scope,stars);
        find(0,false);
    }

    private void accent(TextView view,boolean active){
        view.setTextColor(SoftLight.colors(active?SoftLight.MINT:SoftLight.TEXT,SoftLight.INK,SoftLight.FOCUS));
    }

    private void toggleReplay(){
        replayOnly=!replayOnly;
        String title=grid.s(R.string.iptv_grid_available);
        replays.setText(title);
        if (replayOnly) {
            int side=Math.round(replays.getTextSize()*1.1f);
            IptvAirStyle.icon(replays,R.drawable.soft_check,side,side/3,SoftLight.MINT);
        } else replays.setCompoundDrawablesRelative(null,null,null,null);
        replays.setSelected(replayOnly);
        accent(replays,replayOnly);
        find(0,false);
    }

    void hideKeyboard(){
        InputMethodManager keyboard=box.getContext().getSystemService(InputMethodManager.class);
        if(keyboard!=null)keyboard.hideSoftInputFromWindow(query.getWindowToken(),0);
    }

    private void find(int at,boolean focusFirst){
        String text=query.getText().toString().trim();
        if(text.isEmpty()){
            grid.cancel();
            show(Collections.emptyList(),false,R.string.iptv_grid_title);
            if(focusFirst)query.requestFocusFromTouch();
            return;
        }
        if(focusFirst)go.requestFocusFromTouch();
        show(Collections.emptyList(),false,R.string.ui_searching);
        offset=at;
        long now=System.currentTimeMillis();
        long[] range=IptvTimeline.range(filter,now,ZoneId.systemDefault());
        boolean favorites=stars,available=replayOnly;
        Context c=box.getContext().getApplicationContext();
        grid.load(signal->{
            List<IptvGuide.Hit> data=IptvGuide.search(c,text,favorites,range[0],range[1],now,at,PAGE+1,signal,available);
            return ()->show(data,focusFirst,R.string.iptv_grid_empty);
        },()->show(Collections.emptyList(),false,R.string.iptv_read_error));
    }

    private void show(List<IptvGuide.Hit> data,boolean focusFirst,int message){
        hits=data;
        status.setVisibility(data.isEmpty()?VISIBLE:GONE);
        status.setText(message);
        for(int i=0;i<PAGE;i++)results[i].setVisibility(i<data.size()?VISIBLE:GONE);
        previous.setVisibility(offset>0&&!data.isEmpty()?VISIBLE:GONE);
        next.setVisibility(data.size()>PAGE?VISIBLE:GONE);
        page.setText(data.size()<=PAGE&&offset==0||data.isEmpty()?"":Integer.toString(offset/PAGE+1));
        labels();
        if(focusFirst&&!data.isEmpty()&&target==go)results[0].requestFocusFromTouch();
    }

    private void labels(){
        if(hits.isEmpty())return;
        long now=System.currentTimeMillis();
        TextView row=results[0];
        TextPaint meta=new TextPaint(row.getPaint());
        meta.setTextSize(grid.px(13));
        int width=row.getLayoutParams().width-row.getCompoundPaddingLeft()-row.getCompoundPaddingRight();
        for(int i=0;i<Math.min(PAGE,hits.size());i++){
            IptvGuide.Hit hit=hits.get(i);
            Program p=hit.program;
            int state=now>=p.end?R.string.iptv_grid_past:now<p.start?R.string.iptv_grid_next:R.string.iptv_guide_now;
            String replay=IptvArchive.available(hit.channel,p,now)?" · ↺ "+grid.s(R.string.iptv_grid_replay):"";
            String info=grid.s(state)+replay+"  ·  "+grid.interval(p)+"  ·  "+hit.channel.name;
            // Reserve the second line for the programme even on channels with long names.
            results[i].setContentDescription(info+"\n"+p.title);
            if(meta.measureText(info)>width){
                int end=meta.breakText(info,true,width-meta.measureText("…")-grid.px(2),null);
                info=info.substring(0,end)+"…";
            }
            SpannableString value=new SpannableString(info+"\n"+p.title);
            int tint=state==R.string.iptv_guide_now?SoftLight.MINT:SoftLight.SOFT;
            value.setSpan(new TextAppearanceSpan(null,0,grid.px(13),
                    SoftLight.colors(tint,SoftLight.SUB_INK,SoftLight.FOCUS),null),
                    0,info.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            results[i].setText(value);
        }
    }

    private void open(int pos){
        if(pos>=hits.size())return;
        IptvGuide.Hit hit=hits.get(pos);
        grid.activate(hit.channel,hit.program);
    }

    private void turn(int direction){
        if(direction<0?previous.getVisibility()==VISIBLE:next.getVisibility()==VISIBLE)find(offset+direction*PAGE,true);
    }

    void tick(boolean reload){
        if(reload&&!hits.isEmpty()&&target!=query)find(offset,true);
        else labels();
    }

    void resume(){
        if(target.getVisibility()!=VISIBLE)target=go;
        target.requestFocusFromTouch();
    }

    boolean key(KeyEvent event,boolean ok,boolean pageKey,boolean arrows){
        if(!ok&&!pageKey&&!arrows)return false;
        int key=event.getKeyCode();
        boolean left=key==KEYCODE_DPAD_LEFT,right=key==KEYCODE_DPAD_RIGHT;
        if(target==query){
            if(ok&&key==KEYCODE_DPAD_CENTER||left||right&&query.getSelectionEnd()<query.length())return false;
        }
        if(event.getAction()!=ACTION_DOWN)return true;
        boolean top=target==query||target==day||target==scope||target==go||target==replays;
        if(ok){
            if(event.getRepeatCount()==0){
                if(target==query)find(0,true);else target.performClick();
            }
        }else if(pageKey)turn(key==KEYCODE_CHANNEL_UP||key==KEYCODE_PAGE_UP?-1:1);
        else if(left||right){
            int direction=left?-1:1;
            if(top)controls.get(Math.max(0,Math.min(4,controls.indexOf(target)+direction))).requestFocusFromTouch();
            else turn(direction);
        }else if(key==KEYCODE_DPAD_UP){
            if(!top){
                int i=controls.indexOf(target);
                if(target==next||target==previous)i=5+Math.min(PAGE,hits.size());
                (target==results[0]?go:controls.get(i-1)).requestFocusFromTouch();
            }
        }else if(top){
            if(!hits.isEmpty())results[0].requestFocusFromTouch();
        }else if(target!=previous&&target!=next){
            int nextId=controls.indexOf(target)+1;
            while(nextId<controls.size()&&controls.get(nextId).getVisibility()!=VISIBLE)nextId++;
            if(nextId<controls.size())controls.get(nextId).requestFocusFromTouch();
        }
        return true;
    }
}
