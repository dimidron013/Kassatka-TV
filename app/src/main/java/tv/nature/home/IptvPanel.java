package tv.nature.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewOutlineProvider;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.hls.HlsDataSourceFactory;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import java.lang.ref.WeakReference;
import java.text.DateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Keep the same player and video output when expanding a preview to full screen. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class IptvPanel extends FrameLayout {
    private static final int WHITE=SoftLight.TEXT, SOFT=SoftLight.SOFT, MINT=SoftLight.MINT;
    private List<IptvStore.Channel> channels;
    private final long catalogRevision=IptvStore.revision();
    private final Runnable back,up;
    private final FrameLayout list,video;
    private final FrameLayout[] rows;
    private final TextView[] numbers,names,shows;
    private final ImageView[] logos;
    private final TextView badge,mute,title,time,status,counter;
    private final View track,progress,fade;
    private View output;
    private final IptvLoadingRing ring;
    private static final int START_MS=500, REBUFFER_MS=1500, STALL_MS=8000;
    private boolean buffering, outputRetried, streamRetried, partialStream;
    private IptvStartup activeStartup;
    private FramePulse pulse;
    // The video thread never touches the panel. Late frames belong to their original source.
    private static final class FramePulse {
        volatile long last;
    }
    private final DateFormat clock;
    private final int w,h,vw,vh,y,x,unit;
    private int selected,first;
    private boolean full,disposed,failed,ready,hls,recovered;
    private int recentPlayerError;
    private static final java.util.concurrent.Executor playbackLog=
            IdleWorkers.pool(1);
    private float ratio=16f/9f;
    private ExoPlayer player;
    private Player.Listener listener;
    private IptvFallback sources;
    private IptvHealth.Result primaryFailure;
    private final boolean ratingsSupported,previewOnly;
    private View[] signals;
    private List<IptvStore.Channel> unfiltered;
    private Runnable availabilityChanged;

    private Runnable deniedListener;
    private boolean accessDenied;
    void onDenied(Runnable listener){deniedListener=listener;}
    boolean denied(){return accessDenied;}
    void onAvailabilityChanged(Runnable callback){availabilityChanged=callback;}
    private IptvWarmup warmup;
    private long selectedAt;
    private final Runnable tune=this::playCurrent;
    private void playCurrent(){
        play(recording!=null?isHls(recordingUrl):
                streamRetried || current().id.startsWith("hls:") || isHls(sources.url()),null,null);
    }
    private final Runnable timeout=()->error(new IptvHealth.Result(R.string.iptv_timeout,0));
    private final Runnable stalled=this::resumeStream;
    private final Runnable hideInfo=()->{if(full&&ready)info(false);};
    private long panelMinute=Long.MIN_VALUE,guideBoundary=Long.MAX_VALUE;
    private void refreshVisiblePrograms(){
        long minute=System.currentTimeMillis()/60000L;
        if(previewOnly || panelMinute==minute)return;
        panelMinute=minute;
        List<IptvStore.Channel> visible=new java.util.ArrayList<>(
                channels.subList(first,Math.min(first+rows.length,channels.size())));
        playbackLog.execute(()->{
            try{IptvGuide.updatePanel(getContext(),visible);}
            catch(java.io.IOException unavailable){return;}
            post(()->{if(!disposed && minute==panelMinute){updateTitles();scheduleTick();}});
        });
    }
    private void scheduleTick(){
        if(disposed || previewOnly)return;
        long now=System.currentTimeMillis();
        guideBoundary=Long.MAX_VALUE;
        for(int i=first;i<first+rows.length && i<channels.size();i++){
            IptvStore.Channel item=channels.get(i);
            IptvStore.Program current=item.current(now),next=item.next(now);
            if(current!=null)guideBoundary=Math.min(guideBoundary,current.end);
            if(next!=null)guideBoundary=Math.min(guideBoundary,next.start);
        }
        removeCallbacks(tick);
        postDelayed(tick,Math.min(15000L,guideBoundary-now)+25);
    }
    private final Runnable tick=new Runnable() {
        @Override public void run(){
            if(disposed) return;
            if(System.currentTimeMillis()>=guideBoundary)panelMinute=Long.MIN_VALUE;
            updateTitles();
            refreshVisiblePrograms();
            scheduleTick();
        }
    };

    static IptvPanel preview(Context context,IptvStore.Channel channel,boolean ratingsSupported,int width,int height) {
        return new IptvPanel(context,width,height,0,Collections.singletonList(channel),
                channel.id,null,null,ratingsSupported,true);
    }

    IptvPanel(Context c,int width,int height,int dockY,List<IptvStore.Channel> favorites,
              String previous,Runnable back,Runnable up) {
        this(c,width,height,dockY,favorites,previous,back,up,false);
    }

    IptvPanel(Context c,int width,int height,int dockY,List<IptvStore.Channel> favorites,
              String previous,Runnable back,Runnable up,boolean ratingsSupported) {
        this(c,width,height,dockY,favorites,previous,back,up,ratingsSupported,false);
    }

    private IptvPanel(Context c,int width,int height,int dockY,List<IptvStore.Channel> favorites,
                      String previous,Runnable back,Runnable up,boolean ratingsSupported,boolean previewOnly) {
        super(c);
        this.ratingsSupported=ratingsSupported;
        this.previewOnly=previewOnly;
        setTag(previewOnly?"iptvPreview":"iptvPanel");
        this.back=back;
        this.up=up;
        channels=this.favorites=favorites;
        w=width; h=height;
        boolean stacked=!previewOnly && PhoneLayout.portrait(c);
        unit=stacked?Math.round(Math.min(w*2.35f,920*getResources().getDisplayMetrics().density)):w;
        output=createOutput(c,Build.VERSION.SDK_INT>=34 && WallpaperCadence.applies(Build.MODEL,Build.VERSION.SDK_INT));
        if(previewOnly) {
            // The settings list owns selection and keys. Only allocate the video and its status here.
            vw=w; vh=h; x=y=0;
            list=null; rows=null; logos=null; numbers=names=shows=null;
            badge=mute=title=time=counter=null; track=progress=fade=null; clock=null;
            video=this;
            setFocusable(false);
            setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            setBackground(round(0xff06101e,.026f,false));
            setClipToOutline(true);
            addView(output);
            scale();
            status=videoStatus(.045f);
            status.setBackgroundColor(0x9906101e);
            status.setAutoSizeTextTypeUniformWithConfiguration(11,18,1,TypedValue.COMPLEX_UNIT_SP);
            ring=addRing();
            return;
        }
        for(int i=0;i<channels.size();i++) if(channels.get(i).id.equals(previous)) selected=i;
        clock=android.text.format.DateFormat.getTimeFormat(c);
        if(stacked) {
            x=px(.016f);
            vw=w-2*x;
            vh=vw*9/16;
            y=px(.025f);
        } else {
            vh=Math.max(px(.16f),Math.min(px(.26f),dockY-px(.117f)));
            vw=vh*16/9;
            x=w-px(.05f)-vw;
            y=Math.max(px(.079f),dockY-vh-px(.023f));
        }
        setFocusable(true);
        setFocusableInTouchMode(true);
        setOnClickListener(v->goBack());
        setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x0004182a,0x64031022,0x88061123,0x1304182a}));
        if(stacked) setBackgroundColor(0xf3091626);
        int lw=stacked?vw:px(.353f),head=px(stacked?.056f:.038f);
        int listTop=stacked?y+vh+px(.012f):y;
        int available=stacked?Math.max(px(.063f),h-listTop-head-px(.02f)):vh-head;
        // One or two favourites keep the same density as a full list.
        int capacity=stacked?Math.max(1,Math.min(9,available/px(.069f))):vh<px(.21f)?3:4;
        int count=Math.min(channels.size(),capacity);
        int gap=px(.0058f), step=stacked?Math.min(px(.08f),available/capacity):available/capacity, rh=step-gap;
        list=new ChannelList(c,step);
        addView(list,at(stacked?x:px(.05f),listTop,lw,stacked?head+step*count:vh));
        TextView heading=folderHeading=text(list,c.getString(R.string.iptv_favorites),.021f,WHITE,true);
        heading.setLayoutParams(at(0,0,lw-px(.154f),head));
        counter=text(list,"",.0123f,SOFT,false);
        counter.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);
        counter.setFontFeatureSettings("tnum");
        counter.setLayoutParams(at(lw-px(.065f),0,px(.065f),head));
        rows=new FrameLayout[count];
        signals=new View[count];
        logos=new ImageView[count];
        names=new TextView[count]; numbers=new TextView[count]; shows=new TextView[count];
        int left=px(.061f),num= Math.min(rh-px(.012f),px(.04f));
        first=Math.max(0,selected-rows.length+1);
        for(int i=0;i<count;i++){
            FrameLayout box=new FrameLayout(c);
            rows[i]=box;
            list.addView(box,at(0,head+step*i+gap,lw,rh));
            int position=i;
            box.setOnClickListener(v->{if(!full && !disposed) choose(first+position);});
            box.setBackground(rowStyle(SoftLight.PAPER,0xe107121e,.011f,false));
            box.setAccessibilityDelegate(new AccessibilityDelegate(){
                @Override public void onInitializeAccessibilityNodeInfo(View view,AccessibilityNodeInfo info){
                    super.onInitializeAccessibilityNodeInfo(view,info);
                    info.setCollectionItemInfo(AccessibilityNodeInfo.CollectionItemInfo.obtain(
                            first+position,1,0,1,false,view.isSelected()));
                }
            });
            numbers[i]=text(box,"",.014f,WHITE,true);
            numbers[i].setBackground(rowStyle(0x1607121e,0x24ffffff,.0065f,false));
            selectedInk(numbers[i],WHITE,SoftLight.INK);
            numbers[i].setGravity(Gravity.CENTER);
            numbers[i].setFontFeatureSettings("tnum");
            numbers[i].setLayoutParams(at((left-num)/2,(rh-num)/2,num,num));
            View signal=signals[i]=new View(c);
            signal.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            int dot=px(.0095f);
            box.addView(signal,at((left+num-dot)/2,(rh+num-dot)/2,dot,dot));
            names[i]=text(box,"",.016f,WHITE,true);
            selectedInk(names[i],WHITE,SoftLight.INK);
            names[i].setLayoutParams(at(left,rh/2-px(.0175f),lw-left-gap*2,px(.019f)));
            shows[i]=text(box,"",.0126f,SOFT,false);
            selectedInk(shows[i],SOFT,SoftLight.SUB_INK);
            shows[i].setLayoutParams(at(left,rh/2+px(.001f),lw-left-gap*2,px(.016f)));
            logos[i]=new ImageView(c);
            int logoWidth=px(.055f);
            logos[i].setBackground(round(0x24ffffff,.0065f,false));
            logos[i].setPadding(gap,gap/2,gap,gap/2);
            box.addView(logos[i],at(lw-logoWidth-gap*2,(rh-num)/2,logoWidth,num));
            // Each channel is one accessible control, including its programme.
            logos[i].setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            numbers[i].setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            names[i].setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            shows[i].setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        more=text(list,str(R.string.iptv_menu_button),.015f,MINT,true);
        more.setGravity(Gravity.CENTER);
        more.setFocusableInTouchMode(true);
        more.setBackground(rowStyle(SoftLight.PAPER,0xcc07121e,.011f,false));
        more.setTextColor(SoftLight.colors(MINT,SoftLight.INK,SoftLight.SELECTED));
        more.setShadowLayer(0,0,0,0);
        more.setOnClickListener(v->openMenu());
        more.setContentDescription(str(R.string.iptv_air_menu));
        more.setLayoutParams(at(lw-px(.152f),px(.002f),px(.085f),head-px(.004f)));
        video=new FrameLayout(c);
        video.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        video.setClipToOutline(true);
        addView(video,1,at(x,y,vw,vh));
        numberOverlay=text(this,"",.017f,SoftLight.TEXT,true);
        numberOverlay.setSingleLine(false);
        numberOverlay.setMaxLines(1);
        numberOverlay.setMaxWidth(px(.55f));
        LayoutParams numberParams=new LayoutParams(-2,px(.062f),Gravity.CENTER_HORIZONTAL|Gravity.TOP);
        numberParams.topMargin=px(.028f);
        numberOverlay.setLayoutParams(numberParams);
        numberOverlay.setBackground(round(0xf5102033,.016f,false));
        numberOverlay.setPadding(px(.019f),0,px(.019f),0);
        numberOverlay.setFontFeatureSettings("tnum");
        numberOverlay.setGravity(Gravity.CENTER);
        numberOverlay.setVisibility(GONE);
        video.setOnClickListener(v->confirm());
        video.addView(output);
        fade=new View(c);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x60030b15,0x00030b15,0x02030b15,0xd9020a18}));
        video.addView(fade,new LayoutParams(-1,-1));
        tracks=new IptvTracks(video,w,h);
        badge=text(video,c.getString(R.string.iptv_on_air),.0118f,WHITE,true);
        mute=text(video,c.getString(R.string.ui_muted),.0125f,WHITE,false);
        mute.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);
        status=videoStatus(.015f);
        title=text(video,"",.0205f,WHITE,true);
        time=text(video,"",.0134f,WHITE,false);
        track=new View(c);progress=new View(c);
        track.setBackgroundColor(0x56ffffff);
        progress.setBackgroundColor(MINT);
        video.addView(track);video.addView(progress);
        ring=addRing();
        bindRows();
        resize();
    }

    private static View createOutput(Context context,boolean separate) {
        if(separate && Build.VERSION.SDK_INT>=34) {
            // Let the compositor present the stream independently of the translucent menu.
            SurfaceView surface=new SurfaceView(context);
            surface.setZOrderMediaOverlay(true);
            surface.setSurfaceLifecycle(SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT);
            return surface;
        }
        TextureView texture=new TextureView(context);
        texture.setOpaque(false);
        return texture;
    }

    private IptvLoadingRing addRing() {
        IptvLoadingRing indicator=new IptvLoadingRing(getContext());
        int side=Math.min(Math.round(26*getResources().getDisplayMetrics().density),vh/4);
        indicator.setContentDescription(getContext().getText(R.string.ui_downloading));
        indicator.setVisibility(INVISIBLE);
        video.addView(indicator,new LayoutParams(side,side,Gravity.CENTER));
        return indicator;
    }

    void start() {
        if(disposed) return;
        if(previewOnly) {
            if(sources==null) tuneChannel();
            return;
        }
        requestFocusFromTouch();
        if(ValueAnimator.areAnimatorsEnabled()){
            list.setTranslationX(-px(.026f)); list.setAlpha(0f);
            list.animate().translationX(0).alpha(1).setDuration(235).start();
            video.setAlpha(0f);video.animate().alpha(1).setDuration(235).start();
        }
        switchTo(selected);
        scheduleTick();
    }

    String selection() {return current().id;}
    private IptvStore.Channel current(){return channels.get(selected);}
    private int px(float ratio){return Math.round(unit*ratio);}
    private LayoutParams at(int x,int y,int width,int height){
        LayoutParams p=new LayoutParams(width,height,Gravity.TOP|Gravity.LEFT);
        p.leftMargin=x; p.topMargin=y; return p;
    }
    private TextView videoStatus(float size){
        TextView label=text(video,"",size,WHITE,true);
        label.setSingleLine(false);
        label.setMaxLines(previewOnly?5:3);
        int padding=px(previewOnly?.04f:.012f);
        label.setPadding(padding,0,padding,0);
        label.setGravity(Gravity.CENTER);
        label.setLayoutParams(new LayoutParams(-1,-1));
        return label;
    }
    private TextView text(FrameLayout parent,String value,float size,int color,boolean bold){
        TextView t=new TextView(getContext());
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(size)); t.setTextColor(color);
        t.setSingleLine(); t.setEllipsize(TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false); t.setText(value);
        t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        SoftLight.type(t,bold?650:500);
        t.setShadowLayer(3f,0f,1f,0x99000913);
        parent.addView(t);
        return t;
    }
    private GradientDrawable round(int color,float radius,boolean focused) {
        GradientDrawable d=new GradientDrawable();
        d.setCornerRadius(px(radius)); d.setColor(color);
        if(focused)d.setStroke(Math.max(2,px(.00235f)),WHITE);
        return d;
    }
    private static void selectedInk(TextView label,int idle,int selected){
        label.setDuplicateParentStateEnabled(true);
        label.setTextColor(SoftLight.colors(idle,selected,SoftLight.SELECTED));
        label.setShadowLayer(0,0,0,0);
    }
    private StateListDrawable rowStyle(int active,int normal,float radius,boolean border){
        StateListDrawable style=new StateListDrawable();
        style.addState(new int[]{android.R.attr.state_selected},round(active,radius,border));
        style.addState(new int[]{android.R.attr.state_pressed},round(active,radius,border));
        style.addState(new int[0],round(normal,radius,false));
        return style;
    }
    private void updateRows(long now){
        for(int i=0;i<rows.length && first+i<channels.size();i++){
            IptvStore.Channel item=channels.get(first+i);
            IptvStore.Program p=item.current(now);
            String sub=p==null?item.group:p.title;
            int state=IptvAvailability.state(item.id);
            boolean changed=!Integer.valueOf(state).equals(signals[i].getTag());
            if(changed){
                signals[i].setTag(state);
                GradientDrawable dot=new GradientDrawable();
                dot.setShape(GradientDrawable.OVAL);
                dot.setColor(IptvAvailability.color(state));
                dot.setStroke(Math.max(1,px(.001f)),0xff102338);
                signals[i].setBackground(dot);
            }
            if(!changed && rows[i].getContentDescription()!=null && TextUtils.equals(names[i].getText(),item.displayName())
                    && TextUtils.equals(shows[i].getText(),sub)) continue;
            shows[i].setText(sub);
            names[i].setText(item.displayName());
            String label=TextUtils.isEmpty(sub)?item.displayName():item.displayName()+", "+sub;
            rows[i].setContentDescription(state==IptvAvailability.UNKNOWN?label:label+", "+str(IptvAvailability.label(state)));
            FrameLayout.LayoutParams lp=(LayoutParams)names[i].getLayoutParams();
            int top=TextUtils.isEmpty(sub)?(rows[i].getLayoutParams().height-lp.height)/2:
                    rows[i].getLayoutParams().height/2-px(.0175f);
            if(lp.topMargin!=top){lp.topMargin=top;names[i].setLayoutParams(lp);}
        }
    }
    private void updateTitles(){
        long now=System.currentTimeMillis();
        updateRows(now);
        updatePreview(now);
    }
    private void updatePreview(long now){
        if(recording!=null){recordingLabels();return;}
        IptvStore.Channel channel=current();
        IptvStore.Program p=channel.current(now);
        String program=p==null?channel.displayName():p.title;
        if(!TextUtils.equals(title.getText(),program))title.setText(program);
        String details=p==null?channel.group:channel.displayName()+"   ·   "+clock.format(new Date(p.start))+" – "+clock.format(new Date(p.end));
        IptvStore.Program next=channel.next(now);
        if(next!=null) details+=(TextUtils.isEmpty(details)?"":"     ")+"→  "+clock.format(new Date(next.start))+"  "+next.title;
        if(!TextUtils.equals(time.getText(),details))time.setText(details);
        boolean guide=p!=null&&p.end>p.start;
        boolean draw=guide && fade.getVisibility()==VISIBLE;
        if(draw){
            int width=Math.round(track.getLayoutParams().width*((float)(now-p.start)/(p.end-p.start)));
            LayoutParams params=(LayoutParams)progress.getLayoutParams();
            if(params.width!=width){params.width=width;progress.setLayoutParams(params);}
        }
        track.setVisibility(draw?VISIBLE:INVISIBLE);
        progress.setVisibility(draw?VISIBLE:INVISIBLE);
    }
    String diagnosticScreen() {return full?"iptv_player":"iptv";}
    private void diagnostic(String phase,int http) {
        ExitContext.player(phase,output instanceof SurfaceView,ready,http,recentPlayerError);
    }

    private void resize(){
        if(!previewOnly && !disposed) ExitContext.screen(diagnosticScreen());
        int width=full?w:vw,height=full?h:vh;
        if(full) focusMenuButton(false);
        list.setVisibility(full?INVISIBLE:VISIBLE);
        if(!full) showSelection();
        video.setLayoutParams(at(full?0:x,full?0:y,width,height));
        video.setBackground(round(0xff06101e,full?0:.015f,false));
        int margin=px(full?.045f:.019f);
        int bottom=height-px(full?.041f:.017f);
        track.setLayoutParams(at(margin,bottom,width-2*margin,px(.003f)));
        progress.setLayoutParams(at(margin,bottom,0,px(.003f)));
        layoutBadge(margin);
        mute.setLayoutParams(at(width/2,margin,width/2-margin,px(.024f)));
        status.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(full?.019f:.015f));
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(full?.033f:.0205f));
        time.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(full?.018f:.0134f));
        title.setLayoutParams(at(margin,height-px(full?.124f:.078f),width-2*margin,px(full?.045f:.029f)));
        time.setLayoutParams(at(margin,height-px(full?.077f:.048f),width-2*margin,px(full?.025f:.022f)));
        scale();
        info(true);
        setKeepScreenOn(full);
    }
    private void layoutBadge(int margin){
        boolean archive=recording!=null;
        badge.setBackground(round(archive?0xee102033:0xbc041324,archive?.010f:.006f,false));
        badge.setTextColor(archive?SoftLight.GOLD:WHITE);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(archive?.015f:.0118f));
        badge.setPadding(px(archive?.012f:.008f),0,px(archive?.012f:.008f),0);
        if(archive)IptvAirStyle.icon(badge,R.drawable.air_recent,px(.018f),px(.007f),SoftLight.GOLD);
        else badge.setCompoundDrawablesRelative(null,null,null,null);
        badge.setLayoutParams(at(margin,margin,-2,px(archive?.035f:.024f)));
    }
    @Override protected void onSizeChanged(int width,int height,int oldWidth,int oldHeight){
        super.onSizeChanged(width,height,oldWidth,oldHeight);
        if(previewOnly && !disposed && width>0 && height>0) scale();
    }
    private void scale(){
        int width=previewOnly && getWidth()>0?getWidth():full?w:vw;
        int height=previewOnly && getHeight()>0?getHeight():full?h:vh;
        int tw=Math.min(width,Math.round(height*ratio)),th=Math.min(height,Math.round(width/ratio));
        LayoutParams params=(LayoutParams)output.getLayoutParams();
        if(params.width==tw && params.height==th && params.gravity==Gravity.CENTER) return;
        params.width=tw; params.height=th; params.gravity=Gravity.CENTER;
        output.setLayoutParams(params);
    }
    private void showStatus(int message){
        removeCallbacks(updateBuffer);
        boolean caption=message==R.string.iptv_backup_loading || message==R.string.iptv_reconnecting;
        boolean cover=message==R.string.iptv_tuning || caption;
        status.setBackgroundColor(cover?0xff0a1624:0x9906101e);
        status.setTextColor(caption?SoftLight.MINT:SoftLight.TEXT);
        status.setLineSpacing(0,1.12f);
        status.setPadding(status.getPaddingLeft(),caption?ring.getLayoutParams().height*2:0,
                status.getPaddingRight(),0);
        status.setText(caption?getContext().getText(message):"");
        status.setVisibility(cover?VISIBLE:INVISIBLE);
        ring.setProgress(-1);
        ring.setVisibility(message==0?INVISIBLE:VISIBLE);
        if(message!=0) postDelayed(updateBuffer,180);
    }
    private final Runnable updateBuffer=new Runnable() {
        @Override public void run() {
            if(disposed || failed || ring.getVisibility()!=VISIBLE) return;
            long ms=player==null?0:player.getTotalBufferedDuration();
            int goal=ready?REBUFFER_MS:START_MS;
            ring.setProgress(ms<=0 || ms>=goal?-1:(int)(ms*100/goal));
            postDelayed(this,180);
        }
    };
    private void info(boolean visible){
        if(previewOnly) return;
        tracks.layout(full,visible);
        removeCallbacks(hideInfo);
        int v=visible?VISIBLE:INVISIBLE;
        fade.setVisibility(v);title.setVisibility(v);time.setVisibility(v);
        badge.setVisibility(visible&&ready?VISIBLE:INVISIBLE);
        mute.setVisibility(!full&&ready?VISIBLE:INVISIBLE);
        updatePreview(System.currentTimeMillis());
        if(visible && full && ready) postDelayed(hideInfo,3200);
    }
    // Scrolling only moves the visible rows. A tap or remote key selects a channel.
    private final class ChannelList extends FrameLayout {
        private final int slop,step;
        private float startX,startY;
        private int startRow;
        private boolean scrolling,cancelled;

        ChannelList(Context context,int step) {
            super(context);
            this.step=Math.max(1,step);
            slop=ViewConfiguration.get(context).getScaledTouchSlop();
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            int action=event.getActionMasked();
            if (action==MotionEvent.ACTION_DOWN) {
                startX=event.getX();
                startY=event.getY();
                startRow=first;
                scrolling=cancelled=false;
            } else if (action==MotionEvent.ACTION_POINTER_DOWN || (!scrolling && startRow!=first)) {
                cancelled=true;
            } else if (action==MotionEvent.ACTION_MOVE || action==MotionEvent.ACTION_UP) {
                if(Math.abs(startY-event.getY())>slop) scrolling=true;
                else if(!scrolling && Math.abs(startX-event.getX())>slop) cancelled=true;
            }
            // Let ViewGroup cancel the child's pending click before recycling its row.
            super.dispatchTouchEvent(event);
            if(scrolling && !cancelled && !disposed && !full &&
                    (action==MotionEvent.ACTION_MOVE || action==MotionEvent.ACTION_UP))
                scrollToRow(startRow+Math.round((startY-event.getY())/step));
            return true;
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            return scrolling || cancelled;
        }

        @Override public CharSequence getAccessibilityClassName(){return ListView.class.getName();}

        @Override public boolean canScrollVertically(int direction){
            return !disposed && !full && rows!=null &&
                    (direction<0 ? first>0 : direction>0 && first+rows.length<channels.size());
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){
            super.onInitializeAccessibilityNodeInfo(info);
            info.setCollectionInfo(AccessibilityNodeInfo.CollectionInfo.obtain(channels.size(),1,false,
                    AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_SINGLE));
            boolean up=canScrollVertically(-1),down=canScrollVertically(1);
            info.setScrollable(up || down);
            if(up){
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP);
            }
            if(down){
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN);
            }
        }

        @Override public void onInitializeAccessibilityEvent(AccessibilityEvent event){
            super.onInitializeAccessibilityEvent(event);
            event.setScrollable(canScrollVertically(-1) || canScrollVertically(1));
            event.setItemCount(channels.size());
            event.setFromIndex(first);
            event.setToIndex(first+rows.length-1);
        }

        @Override public boolean performAccessibilityAction(int action,Bundle args){
            if(action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ||
                    action==AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.getId())
                return canScrollVertically(1) && scrollToRow(first+rows.length);
            if(action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD ||
                    action==AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.getId())
                return canScrollVertically(-1) && scrollToRow(first-rows.length);
            return super.performAccessibilityAction(action,args);
        }
    }

    private boolean scrollToRow(int target){
        int next=Math.max(0,Math.min(channels.size()-rows.length,target));
        if(first==next) return false;
        for(View row:rows) row.cancelPendingInputEvents();
        first=next;
        bindRows();
        list.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SCROLLED);
        return true;
    }

    private void bindRows(){
        focusMenuButton(false);
        for(int j=0;j<rows.length;j++){
            if(first+j>=channels.size()){
                rows[j].setVisibility(GONE);
                IptvLogos.unbind(logos[j]);
                continue;
            }
            rows[j].setVisibility(VISIBLE);
            int number=first+j+1;
            String label=number<10?"0"+number:Integer.toString(number);
            numbers[j].setText(label);
            String logo=channels.get(first+j).logo;
            int reserve=TextUtils.isEmpty(logo)?0:logos[j].getLayoutParams().width+px(.008f);
            names[j].setPadding(0,0,reserve,0);
            shows[j].setPadding(0,0,reserve,0);
            IptvLogos.bind(logos[j],logo);
            rows[j].setSelected(first+j==selected);
        }
        updateRows(System.currentTimeMillis());
        scheduleTick();
    }
    private boolean showSelection(){
        return scrollToRow(Math.max(selected-rows.length+1,Math.min(first,selected)));
    }
    // The header can own focus without changing the tuned channel or its playback history.
    private void focusMenuButton(boolean active){
        if(more.isSelected()==active)return;
        more.setSelected(active);
        int row=selected-first;
        if(row>=0 && row<rows.length)rows[row].setSelected(!active);
        if(menu==null && grid==null && !disposed)restorePanelFocus();
    }
    private void restorePanelFocus(){
        if(more.isSelected())more.requestFocusFromTouch();
        else requestFocusFromTouch();
    }
    private void choose(int i){
        if(menu!=null || i>=channels.size())return;
        if(i==selected)confirm();else switchTo(i);
    }
    private void switchTo(int i){
        if(disposed) return;
        focusMenuButton(false);
        if(previousLoading){request++;previousPending=previousLoading=false;}
        stopWatch();
        selected=i;
        if(!showSelection()) {
            for(int j=0;j<rows.length;j++) rows[j].setSelected(first+j==selected);
        }
        counter.setText(getContext().getString(R.string.iptv_position,selected+1,channels.size()));
        setContentDescription(current().displayName());
        tuneChannel();
    }
    private void tuneChannel(){
        ExitContext.begin("channel");
        recentPlayerError=0;
        selectedAt=SystemClock.elapsedRealtime();
        outputRetried=false;
        streamRetried=false;
        partialStream=false;
        primaryFailure=null;
        sources=new IptvFallback(current(),IptvFallback.enabled(getContext()),
                ratingsSupported && IptvRatings.enabled(getContext()));
        if(sources.rankedFirst()) android.util.Log.d("KassatkaIptv","route=rating");
        // Settings has already debounced the selection before creating this panel.
        startSource(previewOnly?0:full?80:210);
        ExitContext.finish("channel","end");
    }
    private void stopSource(boolean release){
        removeCallbacks(tune); removeCallbacks(timeout);
        removeCallbacks(checkVideo);
        removeCallbacks(stalled);
        removeCallbacks(updateBuffer);
        ring.setVisibility(INVISIBLE);
        pulse=null;
        activeStartup=null;
        buffering=false;
        cancelWarmup();
        stopWatch();
        if(tracks!=null)tracks.detach();
        Player.Listener old=listener;
        listener=null;
        if(player!=null && old!=null) player.removeListener(old);
        if(release){
            // Drop the decoder's last buffer before a retry or a channel change.
            if(player!=null) player.release();
            player=null;
            video.removeView(output);
        }else if(player!=null) {
            player.stop();
            player.clearMediaItems();
        }
    }
    private void startSource(int delay){
        startSource(delay,null);
    }
    private void startSource(int delay,IptvWarmup.Manifest prepared){
        stopSource(false);
        ready=false;failed=false;recovered=false;
        setKeepScreenOn(full);
        if(output.getParent()==null) {
            video.addView(output,0);
            scale();
        }
        if(!previewOnly){
            String live=getContext().getString(recording==null?R.string.iptv_on_air:R.string.iptv_replay);
            badge.setText(recording==null && sources.isBackup()?getContext().getString(R.string.iptv_backup_badge,
                    live,getContext().getString(R.string.iptv_backup)):live);
        }
        showStatus(streamRetried?R.string.iptv_reconnecting:
                recording==null && sources.isBackup()?R.string.iptv_backup_loading:R.string.iptv_tuning);
        info(true);
        if(prepared!=null) play(true,prepared,null);
        else postDelayed(tune,delay);
    }
    private static boolean isHls(String url){
        String path=String.valueOf(android.net.Uri.parse(url).getPath()).toLowerCase(Locale.ROOT);
        return path.endsWith(".m3u8")||path.endsWith(".m3u");
    }
    private void cancelWarmup(){
        if(warmup!=null) warmup.cancel();
        warmup=null;
    }
    private void play(boolean useHls,IptvWarmup.Manifest prepared,IptvStartup resume){
        if(disposed || !isAttachedToWindow())return;
        ExitContext.begin("player");
        recentPlayerError=0;
        diagnostic("prepare",0);
        cancelWarmup();
        try {
            if(player==null) {
                player=new ExoPlayer.Builder(getContext()).setLoadControl(new DefaultLoadControl.Builder()
                        .setBufferDurationsMs(3500,12000,START_MS,REBUFFER_MS).setTargetBufferBytes(12*1024*1024)
                        .setPrioritizeTimeOverSizeThresholds(false).build()).build();
                if(previewOnly) {
                    // The Haier can pace the entire settings window at 50 Hz for a 25 fps feed.
                    // The full-screen player should still be free to match the video.
                    if(output instanceof SurfaceView)
                        player.setVideoChangeFrameRateStrategy(androidx.media3.common.C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF);
                    // This card cannot expand or play sound. Keep single-variant channels playable.
                    player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                            .setMaxVideoSize(1280,720)
                            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO,true).build());
                }
                if(output instanceof SurfaceView surface) player.setVideoSurfaceView(surface);
                else player.setVideoTextureView((TextureView)output);
            }
            FramePulse signal=new FramePulse();
            pulse=signal;
            player.setVideoFrameMetadataListener((presentationUs,releaseNs,format,mediaFormat)->
                    signal.last=SystemClock.elapsedRealtime());
            removeCallbacks(checkVideo);
            removeCallbacks(stalled);
            buffering=false;
            if(listener!=null)player.removeListener(listener);
            hls=useHls;
            // A working mirror can be the only reachable endpoint. Retry its slow playlist
            // once before returning to a primary that has already timed out.
            IptvStartup startup=resume!=null?resume:new IptvStartup(recording==null && sources.hasNext() && !sources.isBackup(),selectedAt);
            activeStartup=startup;
            if(streamRetried) startup.reconnecting();
            listener=new Player.Listener(){
                @Override public void onIsPlayingChanged(boolean playing){
                    if(!disposed && listener==this)syncWatch();
                }
                @Override public void onTimelineChanged(androidx.media3.common.Timeline timeline,int reason){
                    if(!disposed && listener==this && !timeline.isEmpty())
                        startup.live=player.isCurrentMediaItemLive();
                }
                @Override public void onVideoSizeChanged(VideoSize size){
                    if(disposed || listener!=this)return;
                    if(size.width>0&&size.height>0){
                        ratio=size.width*size.pixelWidthHeightRatio/size.height;
                        scale();
                    }
                }
                @Override public void onRenderedFirstFrame(){
                    if(disposed || listener!=this || failed)return;
                    primaryFailure=null;
                    cancelWarmup();
                    startup.frame(recording==null && sources.isBackup());
                    if(!ready && recording==null) {
                        sources.rendered();
                        observe(true);
                        if(!previewOnly) markPlayback(true);
                    }
                    ready=true;
                    recentPlayerError=0;
                    diagnostic(buffering?"buffering":"playing",0);
                    ExitContext.finish("player","end");
                    previousPending=false;
                    syncWatch();
                    signal.last=SystemClock.elapsedRealtime();
                    removeCallbacks(timeout);
                    if(buffering) watchBuffer(startup.live);
                    showStatus(buffering?R.string.iptv_buffering:0);
                    info(true);
                }
                @Override public void onPlaybackStateChanged(int state){
                    if(disposed || listener!=this)return;
                    removeCallbacks(checkVideo);
                    removeCallbacks(stalled);
                    buffering=state==Player.STATE_BUFFERING;
                    if(buffering) diagnostic("buffering",0);
                    else if(ready && state==Player.STATE_READY) diagnostic("playing",0);
                    syncWatch();
                    if(state==Player.STATE_ENDED) {
                        if(recording!=null)recordingActions(R.string.iptv_replay_ended);
                        else error(new IptvHealth.Result(R.string.iptv_stream_ended,0));
                    } else if(buffering) {
                        if(ready) {
                            showStatus(R.string.iptv_buffering);
                            watchBuffer(startup.live);
                        } else if(recording==null && hls) postDelayed(stalled,STALL_MS);
                    } else if(state==Player.STATE_READY) {
                        if(ready){showStatus(0);removeCallbacks(timeout);}
                        signal.last=SystemClock.elapsedRealtime();
                        postDelayed(checkVideo,1000);
                    }
                }
                @Override public void onPlayerError(PlaybackException e){
                    if(disposed || listener!=this)return;
                    recentPlayerError=e.errorCode;
                    IptvHealth.Result failure=IptvHealth.failure(e);
                    diagnostic("error",failure.http);
                    ExitContext.finish("player","error");
                    if(recording!=null){recordingActions(R.string.iptv_replay_error);return;}
                    // A suspended decoder may resume after the old segments have expired.
                    // Rejoin the live edge once, without retrying a broken stream forever.
                    if((e.errorCode==PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                            e.errorCode==PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED ||
                            e.errorCode==PlaybackException.ERROR_CODE_DECODING_FAILED) && !outputRetried) {
                        restartOutput();
                    }else if(e.errorCode==PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && !recovered){
                        diagnostic("retry",failure.http);
                        ExitContext.begin("player");
                        recovered=true;
                        ready=false;
                        syncWatch();
                        removeCallbacks(checkVideo);
                        removeCallbacks(stalled);
                        showStatus(R.string.iptv_tuning);
                        info(true);
                        removeCallbacks(timeout);
                        postDelayed(timeout,20000);
                        player.seekToDefaultPosition();
                        player.prepare();
                        player.play();
                    }else if(hls && !ready && startup.refreshWindow(e)){
                        diagnostic("retry",failure.http);
                        play(true,null,startup);
                    }else if(!hls && (e.errorCode==PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                            e.errorCode==PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)){
                        diagnostic("retry",failure.http);
                        play(true,null,null);
                    }else error(failure);
                }
            };
            if(tracks!=null)tracks.attach(player);
            player.addListener(listener);
            String url=recording==null?sources.url():recordingUrl;
            MediaItem.Builder item=new MediaItem.Builder().setUri(url);
            if(hls)item.setMimeType(MimeTypes.APPLICATION_M3U8);
            IptvWarmup attempt=recording==null && resume==null?IptvWarmup.forRoute(sources):null;
            warmup=attempt;
            HlsDataSourceFactory data=IptvDataSource.factory(url,recording==null && resume==null && sources.fastConnect(),
                    attempt,prepared,startup,recording!=null || current().id.startsWith("p:") && url.contains("/live/"));
            MediaSource.Factory factory=hls?new HlsMediaSource.Factory(data):
                    new DefaultMediaSourceFactory(()->data.createDataSource(androidx.media3.common.C.DATA_TYPE_MEDIA));
            if(recording==null && (hls || sources.hasNext())) factory.setLoadErrorHandlingPolicy(startup);
            player.setMediaSource(factory.createMediaSource(item.build()));
            sound();
            if(resume==null) {removeCallbacks(timeout);postDelayed(timeout,20000);}
            if(attempt!=null) startWarmup(attempt);
            player.prepare();
            player.play();
        }catch(RuntimeException unavailable){error(IptvHealth.failure(unavailable));}
    }
    // READY alone does not guarantee new video frames. Do not retry paused or buffering streams.
    private final Runnable checkVideo=new Runnable() {
        @Override public void run() {
            if(disposed || failed || buffering || player==null || pulse==null) return;
            long now=SystemClock.elapsedRealtime();
            if(!player.isPlaying()) pulse.last=now;
            long gap=now-pulse.last;
            if(gap>=STALL_MS) {
                if(recording==null && !outputRetried) restartOutput();
                else error(new IptvHealth.Result(R.string.iptv_timeout,0));
                return;
            }
            if(ready && gap>=2500 && ring.getVisibility()!=VISIBLE) showStatus(R.string.iptv_buffering);
            if(ready && gap<2500 && ring.getVisibility()==VISIBLE) showStatus(0);
            postDelayed(this,1000);
        }
    };

    private void watchBuffer(boolean live) {
        removeCallbacks(timeout);
        removeCallbacks(stalled);
        if(recording==null && (live || previewOnly)) postDelayed(stalled,STALL_MS);
        else postDelayed(timeout,20000);
    }

    // ExoPlayer can render a still frame while it is still waiting for a playable buffer.
    // A live playlist can be far behind the current window by the time the socket times out.
    private void resumeStream() {
        if(disposed || failed || !buffering || recording!=null) return;
        // A playlist may keep refreshing while its media request has gone silent.
        // Keep the hard first-frame deadline even when data trickles in.
        if(!ready && activeStartup!=null) {
            long wait=STALL_MS-activeStartup.idleMs();
            if(wait>0) {postDelayed(stalled,wait);return;}
        }
        timeout.run();
    }

    private boolean reconnect() {
        if(streamRetried || !hls || sources.hasNext() || recording!=null) return false;
        streamRetried=true;
        logFailure("reconnect",0);
        startSource(80);
        return true;
    }

    private void restartOutput() {
        outputRetried=true;
        logFailure("restart",0);
        stopSource(true);
        output=createOutput(getContext(),false);
        startSource(180);
    }

    private void logFailure(String event,int http) {
        diagnostic("reconnect".equals(event) || "restart".equals(event)?"retry":"error",http);
        ExitContext.finish("player","error");
        String text="IPTV "+event+" output="+(output instanceof SurfaceView?"surface":"texture")+
                " frame="+ready+" http="+http;
        DiagnosticLog.add(getContext(),text);
        android.util.Log.d("KassatkaIptv",text);
    }
    // Cancelling a network task need not unblock a socket read straight away.
    // Neither callback held by the loader may keep an old panel and Activity alive.
    private void startWarmup(IptvWarmup attempt){
        WeakReference<IptvPanel> owner=new WeakReference<>(this);
        attempt.start(manifest->{
            IptvPanel panel=owner.get();
            if(panel==null || !panel.pending(attempt) || !panel.isAttachedToWindow())return;
            // Preserve the full retry of a slow primary if this mirror cannot render.
            if(panel.sources.advance(true)) {
                panel.diagnostic("retry",0);
                ExitContext.finish("player","cancel");
                panel.startSource(0,manifest);
            }
        });
    }
    private boolean pending(IptvWarmup attempt){
        return warmup==attempt && !disposed && !ready && !failed;
    }
    private void error(IptvHealth.Result result){
        if(disposed || failed)return;
        if(recording!=null){recordingActions(R.string.iptv_replay_error);return;}
        IptvWarmup attempt=warmup;
        if(!ready && result.reason==R.string.iptv_timeout && attempt!=null) {
            WeakReference<IptvPanel> owner=new WeakReference<>(this);
            if(attempt.join(()->{
                IptvPanel panel=owner.get();
                if(panel!=null && panel.pending(attempt)) panel.advanceOrFail(result);
            })) {
                android.util.Log.d("KassatkaIptv","warmup=join");
                return;
            }
        }
        advanceOrFail(result);
    }
    private void advanceOrFail(IptvHealth.Result result) {
        if(result.reason==R.string.iptv_playlist_stalled) {
            logFailure("playlist",0);
            if(reconnect()) return;
        }
        boolean network=result.http==0 && (result.reason==R.string.iptv_timeout ||
                result.reason==R.string.iptv_network) && (!outputRetried || buffering);
        if(network && hls && (ready || partialStream || activeStartup!=null && activeStartup.receivedMedia())) {
            partialStream=true;
            result=new IptvHealth.Result(R.string.iptv_unstable,0);
        }
        // A remembered mirror may be tried first. Keep the actual primary's error until a frame arrives.
        if(!sources.isBackup()) primaryFailure=result;
        if(sources.advance(!ready && (result.reason==R.string.iptv_timeout || result.reason==R.string.iptv_unstable))){
            partialStream=false;
            diagnostic("retry",result.http);
            ExitContext.finish("player","error");
            startSource(80);
            return;
        }
        if(network && reconnect()) return;
        logFailure(result.reason==R.string.iptv_unstable?"unstable":result.reason==R.string.iptv_timeout?"timeout":
                result.reason==R.string.iptv_decoder?"decoder":"failed",result.http);
        if(recording==null)observe(false);
        if(!previewOnly) markPlayback(false);
        boolean returning=previousPending;
        previousPending=false;
        ready=false;failed=true;
        stopSource(true);
        setKeepScreenOn(false);
        showStatus(0);
        Context context=getContext();
        IptvHealth.Result cause=primaryFailure!=null?primaryFailure:result;
        accessDenied=cause.http==403 || result.http==403;
        if(accessDenied && deniedListener!=null)deniedListener.run();
        String message=cause.text(context);
        if(sources.isBackup()){
            String backup=context.getString(R.string.iptv_backup_badge,
                    context.getString(R.string.iptv_backup),result.text(context));
            message=primaryFailure==null?backup:message+"\n"+backup;
        }
        if(!previewOnly && recording==null){
            String warning=IptvAvailability.warning(context,favorites,current().id);
            if(!warning.isEmpty())message=warning+"\n"+message;
        }
        message+="\n"+context.getString(previewOnly?cause.hint(current().name):R.string.iptv_retry_short);
        playbackError(message);
        info(true);
        if(returning && menu==null && history.current()!=null) {
            IptvStore.Channel prior=history.current();
            IptvAirMenu view=layer(message,false,this::dismiss);
            view.add(str(R.string.iptv_back_to_live)+" · "+prior.displayName(),()->launch(prior,false));
            view.add(str(R.string.ui_back),this::dismiss);
            view.focus(0);
        }
    }
    private void playbackError(String message) {
        android.text.SpannableString notice=new android.text.SpannableString(message);
        int action=message.lastIndexOf('\n')+1;
        if (action>0) {
            notice.setSpan(new android.text.style.ForegroundColorSpan(SoftLight.ERROR),0,action-1,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            notice.setSpan(new android.text.style.RelativeSizeSpan(.89f),action,message.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        status.setBackgroundColor(0xde091521);
        status.setText(notice);
        status.setVisibility(VISIBLE);
    }

    private void observe(boolean playable){
        IptvAvailability.observe(current().id,playable,catalogRevision);
        if(!previewOnly)updateRows(System.currentTimeMillis());
        else if(availabilityChanged!=null)availabilityChanged.run();
    }

    private void markPlayback(boolean playable) {
        IptvStore.Channel selectedChannel=current();
        Context context=getContext().getApplicationContext();
        long revision=catalogRevision;
        playbackLog.execute(()->IptvStore.playback(context,selectedChannel,playable,revision));
    }

    private void sound(){
        if(player==null)return;
        player.setVolume(full?1f:0f);
        player.setAudioAttributes(AudioAttributes.DEFAULT,full);
    }

    private final IptvHistory history=new IptvHistory();
    private IptvAirMenu menu;
    private IptvTracks tracks;
    private IptvStore.Channel recordingChannel;
    private IptvStore.Program recording;
    private String recordingUrl;
    private boolean wasFull;
    private final Runnable recordingProgress=new Runnable(){
        @Override public void run(){
            if(disposed || recording==null || failed)return;
            if(title.getVisibility()==VISIBLE)recordingLabels();
            postDelayed(this,1000);
        }
    };
    private void recordingLabels(){
        long position=player==null?0:Math.max(0,player.getCurrentPosition())/1000;
        long duration=player==null?0:player.getDuration()/1000;
        recordingLabels(position,duration);
    }
    private String recordingWhen(){
        return IptvReminders.when(getContext(),recording.start,recordingChannel.name);
    }
    private static String elapsed(long seconds){
        return seconds<3600?String.format(Locale.getDefault(),"%d:%02d",seconds/60,seconds%60):
                String.format(Locale.getDefault(),"%d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60);
    }
    private void recordingLabels(long position,long duration){
        title.setText(recording.title);
        String clock=elapsed(position)+(duration>0?" / "+elapsed(duration):"");
        time.setText(String.format(Locale.getDefault(),"%s   ·   OK  %s   ·   %s",
                clock,str(R.string.iptv_more),recordingWhen()));
        badge.setText(str(R.string.iptv_replay));
        boolean visible=duration>0 && fade.getVisibility()==VISIBLE;
        track.setVisibility(visible?VISIBLE:INVISIBLE);
        progress.setVisibility(visible?VISIBLE:INVISIBLE);
        if(visible){
            progress.getLayoutParams().width=(int)(track.getLayoutParams().width*Math.min(1d,position/(double)duration));
            progress.requestLayout();
        }
    }
    private void startRecording(IptvStore.Channel channel,IptvStore.Program program){
        if(disposed || recording!=null || grid==null)return;
        String url=IptvArchive.url(channel,program,System.currentTimeMillis());
        if(url==null || catalogRevision!=IptvStore.revision()){
            android.widget.Toast.makeText(getContext(),R.string.iptv_replay_error,android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        wasFull=full;
        stopSource(false);
        recordingChannel=channel;
        recording=program;
        recordingUrl=url;
        grid.setVisibility(GONE);
        full=true;
        resize();
        selectedAt=SystemClock.elapsedRealtime();
        outputRetried=false;
        streamRetried=false;
        startSource(0);
        recordingProgress.run();
    }
    private void recordingActions(int message){
        if(disposed || recording==null)return;
        if(message!=0){
            stopSource(false);
            failed=true;ready=false;
            showStatus(0);
            info(false);
            setKeepScreenOn(false);
        }
        IptvAirMenu actions=layer(str(message==0?R.string.iptv_replay:message),false,()->{
            if(message!=0)finishRecording(true);else dismiss();
        });
        actions.archive(message==R.string.iptv_replay_error);
        actions.summary(recordingWhen(),recording.title);
        actions.action(R.drawable.quick_play,str(R.string.iptv_replay_live),()->finishRecording(false));
        actions.action(R.drawable.soft_guide,str(R.string.iptv_grid),()->finishRecording(true));
        if(message==0)actions.action(R.drawable.air_back,str(R.string.ui_back),this::dismiss);
        actions.focus(0);
    }
    private void finishRecording(boolean returnToGrid){
        if(recording==null)return;
        IptvStore.Channel target=recordingChannel;
        stopSource(false);
        removeCallbacks(recordingProgress);
        recording=null;recordingUrl=null;recordingChannel=null;
        dismiss();
        failed=true;ready=false;
        full=wasFull;
        resize();
        if(returnToGrid && grid!=null){
            grid.setVisibility(VISIBLE);
            grid.resume();
            list.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            video.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            tuneChannel();
        }else{
            closeGuide(false);
            if(catalogRevision==IptvStore.revision())launch(target,false);
            else tuneChannel();
        }
    }
    private boolean recordingKey(KeyEvent event,int key,boolean press){
        if(key==KeyEvent.KEYCODE_BACK || key==KeyEvent.KEYCODE_GUIDE){
            if(press)goBack();
            return true;
        }
        if(key==KeyEvent.KEYCODE_ENTER || key==KeyEvent.KEYCODE_NUMPAD_ENTER || key==KeyEvent.KEYCODE_DPAD_CENTER){
            if(press){
                if(menu!=null)menu.confirm();
                else recordingActions(0);
            }
            return true;
        }
        if(menu!=null)return menu.key(key,event.getAction()==KeyEvent.ACTION_DOWN);
        if(key==KeyEvent.KEYCODE_DPAD_LEFT || key==KeyEvent.KEYCODE_DPAD_RIGHT){
            if(press && player!=null && player.isCurrentMediaItemSeekable()){
                long pos=Math.max(0,player.getCurrentPosition()+(key==KeyEvent.KEYCODE_DPAD_LEFT?-10000:10000));
                if(player.getDuration()>0)pos=Math.min(pos,player.getDuration());
                player.seekTo(pos);
            }
            if(press)info(true);
            return true;
        }
        return key==KeyEvent.KEYCODE_DPAD_UP || key==KeyEvent.KEYCODE_DPAD_DOWN ||
                key==KeyEvent.KEYCODE_CHANNEL_UP || key==KeyEvent.KEYCODE_CHANNEL_DOWN;
    }

    private IptvGrid grid;
    private IptvReminders reminders;
    private int guideOrigin=-1;

    private void guide(boolean search,int origin){
        if(previewOnly || disposed || grid!=null || reminders!=null)return;
        dismiss();
        guideOrigin=origin;
        list.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        video.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        grid=new IptvGrid(getContext(),w,h,channels,selected,search,new IptvGrid.Host(){
            public void close(){closeGuide(true);}
            public void settings(){
                getContext().startActivity(new android.content.Intent(getContext(),IptvSettingsActivity.class)
                        .putExtra(IptvSettingsActivity.OPEN_GUIDE,true));
            }
            public void watch(IptvStore.Channel c){
                closeGuide(false);
                launch(c,false);
            }
            public void archive(IptvStore.Channel c,IptvStore.Program p){startRecording(c,p);}
            public void reminders(IptvStore.Channel c,IptvStore.Program p){showReminders(c,p);}
        });
        addView(grid,-1,-1);
    }
    boolean reminderReady(){return recording==null && heldKey<0 && numericList==null && reminders==null;}
    void watchReminder(IptvStore.Channel c){
        if(previewOnly || disposed || c==null)return;
        closeGuide(false);
        dismiss();
        launch(c,false);
    }
    private void closeGuide(boolean restore){
        if(reminders!=null){reminders.dispose();removeView(reminders);reminders=null;}
        if(grid==null)return;
        grid.dispose();removeView(grid);grid=null;
        if(!restore && disposed)return;
        list.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        video.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        if(restore && guideOrigin>=0)air(guideOrigin);
        else restorePanelFocus();
    }
    private void showReminders(IptvStore.Channel c,IptvStore.Program p){
        if(reminders!=null || grid==null)return;
        grid.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        reminders=new IptvReminders(getContext(),c==null?null:c.id,c==null?null:c.displayName(),p,this::hideReminders);
        addView(reminders,-1,-1);
    }
    private void hideReminders(){
        if(reminders==null)return;
        reminders.dispose();
        removeView(reminders);
        reminders=null;
        if(grid!=null){
            grid.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            grid.resume();
        }
    }

    private TextView more,numberOverlay;
    private final List<IptvStore.Channel> favorites;
    private boolean previousPending,previousLoading,returnRecent;
    private int recentPosition,heldKey=-1;
    private long request;
    private String digits="";
    private List<IptvStore.Channel> numericList;
    private boolean keypad;
    private final Runnable hold=()->{
        if(heldKey!=-1 && !disposed && menu==null && numericList==null){
            heldKey=-1;
            openMenu();
        }
    };
    private final Runnable applyDigits=this::finishNumber;
    private final Runnable hideNumber=()->numberOverlay.setVisibility(GONE);
    private final Runnable viewed=new Runnable(){
        @Override public void run(){
            record();
            if(!disposed && full && ready) postDelayed(this,1000);
        }
    };

    private void record(){
        if(previewOnly || recording!=null)return;
        boolean confirmed=full && ready && !failed && !disposed;
        history.update(getContext(),current(),catalogRevision,confirmed,
                confirmed && !buffering && player!=null && player.isPlaying(),SystemClock.elapsedRealtime());
    }
    private void syncWatch(){
        if(previewOnly || recording!=null)return;
        removeCallbacks(viewed);
        viewed.run();
    }
    private void stopWatch(){
        if(previewOnly)return;
        removeCallbacks(viewed);
        history.update(getContext(),current(),catalogRevision,false,false,SystemClock.elapsedRealtime());
    }
    private String str(int id){return getContext().getString(id);}
    private IptvAirMenu layer(String title,boolean wide,Runnable close){
        cancelPress();
        if(menu!=null)menu.dismiss();
        list.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        video.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        return menu=new IptvAirMenu(this,w,h,title,wide,close);
    }
    private void dismiss(){
        request++;
        if(previousLoading)previousPending=previousLoading=false;
        cancelPress();
        cancelNumber();
        if(menu==null)return;
        menu.dismiss();
        menu=null;
        list.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        video.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        if(!disposed)restorePanelFocus();
    }
    void openMenu(){air(0);}
    private void air(int pos){
        if(disposed || previewOnly)return;
        cancelNumber();
        IptvAirMenu view=layer(str(R.string.iptv_air_menu),false,this::dismiss);
        view.airHeader();
        IptvStore.Channel previous=history.previous();
        view.action(R.drawable.air_previous,str(R.string.iptv_previous)+(previous==null?"":" · "+previous.name),
                previous==null || previousPending?null:this::previous);
        view.action(R.drawable.air_recent,str(R.string.iptv_recent),()->recent(0,null));
        view.action(R.drawable.air_number,str(R.string.iptv_enter_number),this::keypad);
        view.action(R.drawable.soft_guide,str(R.string.iptv_grid),()->guide(false,3));
        view.action(R.drawable.setup_search,str(R.string.iptv_grid_search),()->guide(true,4));
        if(full && tracks.available()) view.action(R.drawable.timer_speaker,str(R.string.iptv_tracks),this::chooseTracks);
        view.action(R.drawable.soft_folder,str(R.string.iptv_folders),this::folders);
        view.toggle(R.drawable.soft_check,str(R.string.iptv_working_only),unfiltered!=null,()->toggleWorking(view));
        view.action(R.drawable.air_back,str(R.string.ui_back),this::dismiss);
        view.focus(pos);
    }
    private TextView folderHeading;
    private IptvFolders.Selection folder;
    private boolean restoreChoice;

    // Keep a stable slice during navigation. A failed tune must not move focus or
    // start a different channel under the viewer's hands.
    private void toggleWorking(IptvAirMenu view){
        if(menu!=view || disposed || catalogRevision!=IptvStore.revision())return;
        String id=selection();
        List<IptvStore.Channel> target;
        if(unfiltered==null){
            target=new java.util.ArrayList<>();
            for(IptvStore.Channel c:channels)if(IptvAvailability.state(c.id)==IptvAvailability.UP)target.add(c);
            if(target.isEmpty()){view.title(str(R.string.iptv_working_empty));return;}
            unfiltered=channels;
        }else{
            target=unfiltered;
            unfiltered=null;
        }
        int next=0;
        for(int i=0;i<target.size();i++)if(target.get(i).id.equals(id)){next=i;break;}
        boolean same=target.get(next).id.equals(id)&&!failed;
        dismiss();
        if(!same)stopWatch();
        channels=target;
        selected=next;
        first=Math.max(0,selected-rows.length+1);
        folderHeading.setText(unfiltered!=null?str(R.string.iptv_working_only):
                folder!=null&&channels==folder.channels&&folder.id!=IptvFolders.ALL?folder.name:str(R.string.iptv_favorites));
        bindRows();
        if(!same)switchTo(next);
        else counter.setText(getContext().getString(R.string.iptv_position,selected+1,channels.size()));
    }

    void restoreFolder(IptvFolders.Selection choice){
        restoreChoice=true;
        if(choice==null||choice.channels.isEmpty())return;
        applyFolder(choice);
        bindRows();
    }

    private void applyFolder(IptvFolders.Selection choice){
        unfiltered=null;
        folder=choice;
        channels=choice.channels;
        selected=0;
        for(int i=0;i<channels.size();i++)if(channels.get(i).id.equals(choice.focus)){selected=i;break;}
        first=Math.max(0,selected-rows.length+1);
        folderHeading.setText(choice.id==IptvFolders.ALL?str(R.string.iptv_favorites):choice.name);
    }

    IptvFolders.Selection folderSelection(){
        if(!restoreChoice||folder==null&&channels!=favorites||folder!=null&&channels!=folder.channels)return null;
        return new IptvFolders.Selection(folder==null?IptvFolders.ALL:folder.id,
                folder==null?null:folder.name,channels,selection());
    }

    private void rememberFolder(){
        IptvFolders.Selection choice=folderSelection();
        if(choice==null)return;
        Context app=getContext().getApplicationContext();
        playbackLog.execute(()->{
            try{IptvFolders.remember(app,choice.id,choice.focus);}
            catch(java.io.IOException unavailable){/* Active playback must remain unaffected. */}
        });
    }

    private void folders(){
        int origin=menu.position();
        IptvAirMenu view=layer(str(R.string.iptv_folders),false,()->air(origin));
        view.add(str(R.string.iptv_folder_all),()->chooseFolder(IptvFolders.ALL,view));
        view.focus(0);
        Context app=getContext().getApplicationContext();
        playbackLog.execute(()->{
            try{
                List<IptvFolders.Entry> choices=IptvFolders.list(app,null);
                post(()->{
                    if(disposed||menu!=view)return;
                    int focus=0;
                    for(int i=0;i<choices.size();i++){
                        IptvFolders.Entry entry=choices.get(i);
                        if(folder!=null&&folder.id==entry.id)focus=i+1;
                        view.add(entry.name+" · "+entry.count,()->{
                            if(entry.count==0)view.title(str(R.string.iptv_folder_empty));
                            else chooseFolder(entry.id,view);
                        });
                    }
                    view.add(str(R.string.ui_back),view::back);
                    view.focus(focus);
                });
            }catch(java.io.IOException failed){post(()->{if(!disposed&&menu==view)problem();});}
        });
    }

    private void chooseFolder(long id,IptvAirMenu view){
        rememberFolder();
        long token=++request;
        Context app=getContext().getApplicationContext();
        playbackLog.execute(()->{
            try{
                IptvFolders.Selection choice=IptvFolders.choose(app,id,favorites);
                post(()->{
                    if(disposed||menu!=view||request!=token)return;
                    if(choice.channels.isEmpty()){view.title(str(R.string.iptv_folder_empty));return;}
                    if(catalogRevision!=IptvStore.revision()){problem();return;}
                    boolean same=choice.focus.equals(selection())&&!failed;
                    dismiss();
                    if(!same)stopWatch();
                    restoreChoice=true;
                    applyFolder(choice);
                    returnRecent=false;
                    bindRows();
                    if(!same)switchTo(selected);
                    else counter.setText(getContext().getString(R.string.iptv_position,selected+1,channels.size()));
                });
            }catch(java.io.IOException failed){post(()->{if(!disposed&&menu==view)problem();});}
        });
    }

    private void chooseTracks(){
        List<IptvTracks.Item> items=tracks.items();
        if(items.isEmpty()){air(0);return;}
        IptvAirMenu view=layer(str(R.string.iptv_tracks),false,()->air(5));
        int section=0;
        for(IptvTracks.Item item:items){
            if(section!=item.section){
                section=item.section;
                view.trackSection(section);
            }
            view.track(item,()->{item.action.run();dismiss();});
        }
        view.action(R.drawable.air_back,str(R.string.ui_back),view::back);
        view.focus(0);
    }
    private void previous(){
        IptvStore.Channel target=history.previous();
        if(target==null || previousPending)return;
        previousPending=true;
        launch(target,false);
    }
    private void launch(IptvStore.Channel target,boolean recent){
        if(catalogRevision!=IptvStore.revision()){previousPending=false;problem();return;}
        if(folder!=null)for(IptvStore.Channel c:folder.channels)if(c.id.equals(target.id)){
            launchIn(folder.channels,target.id,recent);
            return;
        }
        for(IptvStore.Channel c:favorites)if(c.id.equals(target.id)){
            launchIn(favorites,target.id,recent);
            return;
        }
        previousLoading=previousPending;
        IptvAirMenu origin=menu;
        long token=++request;
        playbackLog.execute(()->{
            List<IptvStore.Channel> found;
            try {found=IptvHistory.nearby(getContext(),target.id,catalogRevision);}
            catch(java.io.IOException e){found=Collections.emptyList();}
            List<IptvStore.Channel> result=found;
            post(()->{
                if(!disposed && request==token && (!recent || menu==origin))launchIn(result,target.id,recent);
            });
        });
    }
    private void launchIn(List<IptvStore.Channel> context,String id,boolean recent){
        previousLoading=false;
        if(IptvStore.revision()==catalogRevision)for(int i=0;i<context.size();i++){
            if(!id.equals(context.get(i).id)) continue;
            boolean same=current().id.equals(id)&&!failed;
            dismiss();
            returnRecent=recent;
            if(!same)stopWatch();
            if(channels!=context)unfiltered=null;
            channels=context;
            folderHeading.setText(folder!=null&&folder.channels==context&&folder.id!=IptvFolders.ALL
                    ?folder.name:str(R.string.iptv_favorites));
            selected=i;
            first=Math.max(0,i-rows.length+1);
            bindRows();
            full=true;
            resize();
            if(!same)switchTo(i);
            else {previousPending=false;sound();syncWatch();}
            return;
        }
        previousPending=false;
        problem();
    }
    private void problem(){
        if(menu!=null)menu.title(str(R.string.iptv_read_error));
        else android.widget.Toast.makeText(getContext(),R.string.iptv_read_error,android.widget.Toast.LENGTH_SHORT).show();
    }
    private interface Edit { void run() throws java.io.IOException; }
    private void recent(int pos,Edit edit){
        IptvAirMenu view=layer(str(R.string.iptv_recent),true,()->air(1));
        view.recentHeader(null);
        view.action(R.drawable.air_back,str(R.string.ui_back),view::back);
        view.focus(0);
        playbackLog.execute(()->{
            try {
                if(edit!=null)edit.run();
                List<IptvStore.Channel> items=IptvHistory.recent(getContext());
                boolean enabled=IptvHistory.enabled(getContext());
                post(()->{if(!disposed && view==menu) recentPage(items,pos,enabled);});
            }catch(java.io.IOException error){post(()->{if(view==menu)problem();});}
        });
    }
    private void recentPage(List<IptvStore.Channel> items,int pos,boolean enabled){
        int safe=Math.max(0,Math.min(items.size()-1,pos)),start=safe/4*4,end=Math.min(items.size(),start+4);
        IptvAirMenu view=layer(str(R.string.iptv_recent),true,()->air(1));
        view.recentHeader(items.isEmpty()?str(R.string.ui_no_data):(start+1)+"–"+end+" / "+items.size());
        long now=System.currentTimeMillis();
        int size=end-start;
        view.columns(size);
        for(int i=start;i<end;i++){
            int index=i;
            IptvStore.Channel c=items.get(i);
            view.recent(c,now,()->{recentPosition=index;launch(c,true);});
        }
        view.pageEdges(0,size-1);
        if(start>0)view.pageLeft=()->recentPage(items,start-1,enabled);
        if(end<items.size())view.pageRight=()->recentPage(items,end,enabled);
        view.columns(1);
        if(start>0)view.action(R.drawable.air_back,str(R.string.iptv_prev_page),view.pageLeft);
        if(end<items.size())view.action(R.drawable.air_forward,str(R.string.iptv_next_page),view.pageRight);
        if(size>0){
            view.action(R.drawable.quick_close,str(R.string.iptv_remove_recent),()->{
                IptvAirMenu remove=layer(str(R.string.iptv_remove_recent),false,()->recentPage(items,safe,enabled));
                remove.header(R.drawable.quick_close);
                for(int i=start;i<end;i++){
                    String id=items.get(i).id;
                    remove.add(items.get(i).name,()->recent(safe,()->IptvHistory.remove(getContext(),id)));
                }
                remove.action(R.drawable.air_back,str(R.string.ui_cancel),remove::back);
                remove.focus(safe-start);
            });
            view.action(R.drawable.soft_trash,str(R.string.iptv_clear_recent),()->{
                IptvAirMenu confirm=layer(str(R.string.iptv_clear_recent),false,()->recentPage(items,safe,enabled));
                confirm.confirmRemoval(()->recent(0,()->IptvHistory.clear(getContext())));
            });
        }
        view.history(str(R.string.iptv_log_recent),enabled,
                ()->recent(safe,()->IptvHistory.setEnabled(getContext(),!enabled)));
        view.action(R.drawable.air_back,str(R.string.ui_back),view::back);
        view.focus(safe-start);
    }
    private void keypad(){
        cancelNumber();
        keypad=true;
        numericList=channels;
        IptvAirMenu view=layer(str(R.string.iptv_enter_number),false,()->{cancelNumber();air(2);});
        view.keypad();
        for(int i=1;i<=9;i++){int digit=i;view.padKey(String.valueOf(i),false,()->digit(digit));}
        view.erase(()->{if(!digits.isEmpty())digits=digits.substring(0,digits.length()-1);showNumber();});
        view.padKey("0",false,()->digit(0));
        view.padKey(str(R.string.ui_apply),true,this::finishNumber);
        view.columns(1);
        view.action(R.drawable.air_back,str(R.string.ui_back),view::back);
        view.focus(0);
    }
    private void digit(int n){
        if(numericList==null)numericList=channels;
        removeCallbacks(applyDigits);
        if(digits.length()<6)digits+=n;
        showNumber();
        if(!keypad)postDelayed(applyDigits,1500);
    }
    private int numericIndex(){
        int n=digits.isEmpty()?0:Integer.parseInt(digits);
        return n>0 && n<=channels.size()?n-1:-1;
    }
    private void showNumber(){
        int idx=numericIndex();
        boolean error=!digits.isEmpty() && idx<0;
        String name=digits.isEmpty()?"":error?str(R.string.iptv_invalid_number):channels.get(idx).displayName();
        if(keypad){menu.number(digits,name,error);return;}
        removeCallbacks(hideNumber);
        IptvAirStyle.number(numberOverlay,digits,name,error,px(.031f));
        numberOverlay.setVisibility(VISIBLE);
    }
    private void finishNumber(){
        if(numericList==null)return;
        if(numericList!=channels || catalogRevision!=IptvStore.revision()){dismiss();return;}
        int index=numericIndex();
        if(index<0){
            if(keypad){menu.number(digits,str(R.string.iptv_invalid_number),true);digits="";}
            else{numericList=null;digits="";postDelayed(hideNumber,1000);}
            return;
        }
        dismiss();
        if(index!=selected || failed)switchTo(index);
    }
    private void cancelNumber(){
        removeCallbacks(applyDigits);
        removeCallbacks(hideNumber);
        digits="";numericList=null;keypad=false;
        if(numberOverlay!=null)numberOverlay.setVisibility(GONE);
    }
    private void cancelPress(){heldKey=-1;removeCallbacks(hold);}
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(!focused){
            cancelPress();
            if(!keypad)cancelNumber();
        }
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(!previewOnly && event.getActionMasked()==MotionEvent.ACTION_DOWN){
            cancelPress();
            if(!keypad)cancelNumber();
        }
        return super.dispatchTouchEvent(event);
    }
    private boolean ok(KeyEvent e){
        int code=e.getKeyCode();
        if(e.getAction()==KeyEvent.ACTION_DOWN){
            if(e.getRepeatCount()==0){
                cancelPress();
                heldKey=code;
                if(menu==null && numericList==null)postDelayed(hold,600);
            } else if(heldKey==code && e.isLongPress())hold.run();
        }else if(e.getAction()==KeyEvent.ACTION_UP && heldKey==code){
            cancelPress();
            if(e.isCanceled())return true;
            if(menu!=null)menu.confirm();
            else if(numericList!=null)finishNumber();
            else if(more.isSelected() || e.getEventTime()-e.getDownTime()>=600)openMenu();
            else confirm();
        }
        return true;
    }


    private void confirm(){
        if(recording!=null){recordingActions(0);return;}
        if(disposed || previewOnly || menu!=null) return;
        if(failed){setKeepScreenOn(full);switchTo(selected);return;}
        full=!full;
        syncWatch();
        sound();
        resize();
    }
    void goBack(){
        if(disposed || previewOnly) return;
        if(recording!=null){
            if(menu==null)recordingActions(0);else menu.back();
            return;
        }
        if(reminders!=null){hideReminders();return;}
        if(grid!=null){grid.back();return;}
        if(menu!=null){menu.back();return;}
        if(numericList!=null){cancelNumber();return;}
        if(full){
            full=false;syncWatch();sound();resize();
            if(returnRecent){returnRecent=false;recent(recentPosition,null);}
        } else back.run();
    }
    boolean key(KeyEvent e){
        if(disposed || previewOnly) return false;
        int key=e.getKeyCode();
        boolean down=e.getAction()==KeyEvent.ACTION_DOWN,press=down&&e.getRepeatCount()==0;
        if(e.isCtrlPressed() || e.isAltPressed() || e.isMetaPressed()){cancelPress();return false;}
        if(recording!=null)return recordingKey(e,key,press);
        if(reminders!=null)return reminders.key(e);
        if(grid!=null)return grid.key(e);
        if(key==KeyEvent.KEYCODE_GUIDE){
            if(press)guide(false,menu==null?-1:3);
            return true;
        }
        if(key==KeyEvent.KEYCODE_DPAD_CENTER || key==KeyEvent.KEYCODE_NUMPAD_ENTER || key==KeyEvent.KEYCODE_ENTER)
            return ok(e);
        if(down)cancelPress();
        if(key==KeyEvent.KEYCODE_BACK){
            if(press)goBack();
            return true;
        }
        int number=key>=KeyEvent.KEYCODE_0 && key<=KeyEvent.KEYCODE_9?key-KeyEvent.KEYCODE_0:
                key>=KeyEvent.KEYCODE_NUMPAD_0 && key<=KeyEvent.KEYCODE_NUMPAD_9?key-KeyEvent.KEYCODE_NUMPAD_0:-1;
        if(number>=0){
            if(press && (menu==null || keypad))digit(number);
            return true;
        }
        if(menu!=null)return menu.key(key,down) || key==KeyEvent.KEYCODE_LAST_CHANNEL;
        if(key==KeyEvent.KEYCODE_LAST_CHANNEL){
            if(press){cancelNumber();previous();}
            return true;
        }
        if(down && (key>=KeyEvent.KEYCODE_DPAD_UP && key<=KeyEvent.KEYCODE_DPAD_RIGHT ||
                key==KeyEvent.KEYCODE_CHANNEL_UP || key==KeyEvent.KEYCODE_CHANNEL_DOWN))cancelNumber();
        switch(key){
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if(press){
                    if(more.isSelected())openMenu();
                    else confirm();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if(press)goBack();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:case KeyEvent.KEYCODE_CHANNEL_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:case KeyEvent.KEYCODE_CHANNEL_DOWN:
                if(down){
                    if(key==KeyEvent.KEYCODE_DPAD_DOWN && more.isSelected()){
                        focusMenuButton(false);
                        return true;
                    }
                    if(key==KeyEvent.KEYCODE_DPAD_UP && !full && selected==0){
                        if(!more.isSelected()){
                            showSelection();
                            focusMenuButton(true);
                        }else if(press)up.run();
                        return true;
                    }
                    int next=selected+((key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_CHANNEL_UP)?-1:1);
                    if(next>=0&&next<channels.size())switchTo(next);
                    else if(full) switchTo((next+channels.size())%channels.size());
                    else if(press){if(next<0)up.run();else back.run();}
                }
                return true;
            default:return false;
        }
    }
    void dispose(){
        if(disposed)return;
        deniedListener=null;
        diagnostic("stop",0);
        ExitContext.finish("player","cancel");
        if(!previewOnly)rememberFolder();
        disposed=true;
        removeCallbacks(recordingProgress);
        recording=null;recordingUrl=null;recordingChannel=null;
        closeGuide(false);
        dismiss();
        setKeepScreenOn(false);
        if(!previewOnly){
            for(ImageView logo:logos) IptvLogos.unbind(logo);
            list.animate().cancel();
            video.animate().cancel();
            removeCallbacks(tick);removeCallbacks(hideInfo);
        }
        stopSource(true);
    }
    @Override protected void onDetachedFromWindow(){dispose();super.onDetachedFromWindow();}
}
