package tv.nature.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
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
    private static final int WHITE=Color.WHITE, SOFT=0xffd7e4f6, MINT=0xff81ecdf;
    private final List<IptvStore.Channel> channels;
    private final long catalogRevision=IptvStore.revision();
    private final Runnable back,up;
    private final FrameLayout list,video;
    private final FrameLayout[] rows;
    private final TextView[] numbers,names,shows;
    private final TextView badge,mute,title,time,status,counter;
    private final View track,progress,fade;
    private View output;
    private final IptvLoadingRing ring;
    private static final int START_MS=500, REBUFFER_MS=1500, STALL_MS=8000;
    private boolean buffering, outputRetried, streamRetried;
    private FramePulse pulse;
    // The video thread never touches the panel. Late frames belong to their original source.
    private static final class FramePulse {
        volatile long last;
    }
    private final DateFormat clock;
    private final int w,h,vw,vh,y,x;
    private int selected,first;
    private boolean full,disposed,failed,ready,hls,recovered;
    private static final java.util.concurrent.Executor playbackLog=
            IdleWorkers.pool(1);
    private float ratio=16f/9f;
    private ExoPlayer player;
    private Player.Listener listener;
    private IptvFallback sources;
    private IptvHealth.Result primaryFailure;
    private final boolean ratingsSupported,previewOnly;
    private IptvWarmup warmup;
    private long selectedAt;
    private final Runnable tune=()->play(streamRetried || current().id.startsWith("hls:") || isHls(sources.url()),null,null);
    private final Runnable timeout=()->error(new IptvHealth.Result(R.string.iptv_timeout,0));
    private final Runnable stalled=this::resumeStream;
    private final Runnable hideInfo=()->{if(full&&ready)info(false);};
    private final Runnable tick=new Runnable() {
        @Override public void run(){
            if(disposed) return;
            updateTitles();
            postDelayed(this,15000L);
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
        channels=favorites;
        w=width; h=height;
        output=createOutput(c,Build.VERSION.SDK_INT>=34 && WallpaperCadence.applies(Build.MODEL,Build.VERSION.SDK_INT));
        if(previewOnly) {
            // The settings list owns selection and keys. Only allocate the video and its status here.
            vw=w; vh=h; x=y=0;
            list=null; rows=null; numbers=names=shows=null;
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
        vh=Math.max(px(.16f),Math.min(px(.26f),dockY-px(.117f)));
        vw=vh*16/9;
        x=w-px(.05f)-vw;
        y=Math.max(px(.079f),dockY-vh-px(.023f));
        setFocusable(true);
        setFocusableInTouchMode(true);
        setOnClickListener(v->goBack());
        setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x0004182a,0x64031022,0x88061123,0x1304182a}));
        int lw=px(.353f),head=px(.038f);
        int count=Math.min(channels.size(),vh<px(.21f)?3:4);
        int gap=px(.0058f), step=(vh-head)/count, rh=step-gap;
        list=new ChannelList(c,step);
        addView(list,at(px(.05f),y,lw,vh));
        TextView heading=text(list,c.getString(R.string.iptv_favorites),.021f,WHITE,true);
        heading.setLayoutParams(at(0,0,lw-px(.08f),head));
        counter=text(list,"",.0123f,SOFT,false);
        counter.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);
        counter.setLayoutParams(at(lw-px(.08f),0,px(.08f),head));
        rows=new FrameLayout[count];
        names=new TextView[count]; numbers=new TextView[count]; shows=new TextView[count];
        int left=px(.061f),num= Math.min(rh-px(.012f),px(.04f));
        first=Math.max(0,selected-rows.length+1);
        for(int i=0;i<count;i++){
            FrameLayout box=new FrameLayout(c);
            rows[i]=box;
            list.addView(box,at(0,head+step*i+gap,lw,rh));
            int position=i;
            box.setOnClickListener(v->{if(!full && !disposed) choose(first+position);});
            box.setBackground(rowStyle(0xf62c5279,0xcf08182b,.011f,true));
            box.setAccessibilityDelegate(new AccessibilityDelegate(){
                @Override public void onInitializeAccessibilityNodeInfo(View view,AccessibilityNodeInfo info){
                    super.onInitializeAccessibilityNodeInfo(view,info);
                    info.setCollectionItemInfo(AccessibilityNodeInfo.CollectionItemInfo.obtain(
                            first+position,1,0,1,false,view.isSelected()));
                }
            });
            numbers[i]=text(box,"",.014f,WHITE,true);
            numbers[i].setBackground(rowStyle(0xff447598,0xff1d364e,.0065f,false));
            numbers[i].setGravity(Gravity.CENTER);
            numbers[i].setLayoutParams(at((left-num)/2,(rh-num)/2,num,num));
            names[i]=text(box,"",.016f,WHITE,true);
            names[i].setLayoutParams(at(left,rh/2-px(.0175f),lw-left-gap*2,px(.019f)));
            shows[i]=text(box,"",.0126f,SOFT,false);
            shows[i].setLayoutParams(at(left,rh/2+px(.001f),lw-left-gap*2,px(.016f)));
            // Each channel is one accessible control, including its programme.
            numbers[i].setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            names[i].setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            shows[i].setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        video=new FrameLayout(c);
        video.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        video.setClipToOutline(true);
        addView(video,at(x,y,vw,vh));
        video.setOnClickListener(v->confirm());
        video.addView(output);
        fade=new View(c);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x60030b15,0x00030b15,0x02030b15,0xd9020a18}));
        video.addView(fade,new LayoutParams(-1,-1));
        badge=text(video,c.getString(R.string.iptv_on_air),.0118f,WHITE,true);
        badge.setBackground(round(0xbc041324,.006f,false));
        badge.setPadding(px(.008f),0,px(.008f),0);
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
        postDelayed(tick,15000L);
    }

    String selection() {return current().id;}
    private IptvStore.Channel current(){return channels.get(selected);}
    private int px(float ratio){return Math.round(w*ratio);}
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
        if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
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
    private StateListDrawable rowStyle(int active,int normal,float radius,boolean border){
        StateListDrawable style=new StateListDrawable();
        style.addState(new int[]{android.R.attr.state_selected},round(active,radius,border));
        style.addState(new int[0],round(normal,radius,false));
        return style;
    }
    private void updateRows(long now){
        for(int i=0;i<rows.length;i++){
            IptvStore.Channel item=channels.get(first+i);
            IptvStore.Program p=item.current(now);
            String sub=p==null?item.group:p.title;
            if(rows[i].getContentDescription()!=null && TextUtils.equals(names[i].getText(),item.name)
                    && TextUtils.equals(shows[i].getText(),sub)) continue;
            shows[i].setText(sub);
            names[i].setText(item.name);
            rows[i].setContentDescription(TextUtils.isEmpty(sub)?item.name:item.name+", "+sub);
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
        IptvStore.Channel channel=current();
        IptvStore.Program p=channel.current(now);
        String program=p==null?channel.name:p.title;
        if(!TextUtils.equals(title.getText(),program))title.setText(program);
        String details=p==null?channel.group:channel.name+"   ·   "+clock.format(new Date(p.start))+" – "+clock.format(new Date(p.end));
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
    private void resize(){
        int width=full?w:vw,height=full?h:vh;
        list.setVisibility(full?INVISIBLE:VISIBLE);
        if(!full) showSelection();
        video.setLayoutParams(at(full?0:x,full?0:y,width,height));
        video.setBackground(round(0xff06101e,full?0:.015f,false));
        int margin=px(full?.045f:.019f);
        int bottom=height-px(full?.041f:.017f);
        track.setLayoutParams(at(margin,bottom,width-2*margin,px(.003f)));
        progress.setLayoutParams(at(margin,bottom,0,px(.003f)));
        badge.setLayoutParams(at(margin,margin,-2,px(.024f)));
        mute.setLayoutParams(at(width/2,margin,width/2-margin,px(.024f)));
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(full?.033f:.0205f));
        time.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(full?.018f:.0134f));
        title.setLayoutParams(at(margin,height-px(full?.124f:.078f),width-2*margin,px(full?.045f:.029f)));
        time.setLayoutParams(at(margin,height-px(full?.077f:.048f),width-2*margin,px(full?.025f:.022f)));
        scale();
        info(true);
        setKeepScreenOn(full);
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
        boolean backup=message==R.string.iptv_backup_loading;
        boolean cover=message==R.string.iptv_tuning || backup;
        status.setBackgroundColor(cover?0xff06101e:0x9906101e);
        status.setPadding(status.getPaddingLeft(),backup?ring.getLayoutParams().height*2:0,
                status.getPaddingRight(),0);
        status.setText(backup?getContext().getText(message):"");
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
        for(int j=0;j<rows.length;j++){
            int number=first+j+1;
            String label=number<10?"0"+number:Integer.toString(number);
            numbers[j].setText(label);
            rows[j].setSelected(first+j==selected);
        }
        updateRows(System.currentTimeMillis());
    }
    private boolean showSelection(){
        return scrollToRow(Math.max(selected-rows.length+1,Math.min(first,selected)));
    }
    private void choose(int i){if(i==selected)confirm();else switchTo(i);}
    private void switchTo(int i){
        if(disposed) return;
        selected=i;
        if(!showSelection()) {
            for(int j=0;j<rows.length;j++) rows[j].setSelected(first+j==selected);
        }
        counter.setText(getContext().getString(R.string.iptv_position,selected+1,channels.size()));
        setContentDescription(current().name);
        tuneChannel();
    }
    private void tuneChannel(){
        selectedAt=SystemClock.elapsedRealtime();
        outputRetried=false;
        streamRetried=false;
        primaryFailure=null;
        sources=new IptvFallback(current(),IptvFallback.enabled(getContext()),
                ratingsSupported && IptvRatings.enabled(getContext()));
        if(sources.rankedFirst()) android.util.Log.d("KassatkaIptv","route=rating");
        // Settings has already debounced the selection before creating this panel.
        startSource(previewOnly?0:full?80:210);
    }
    private void stopSource(boolean release){
        removeCallbacks(tune); removeCallbacks(timeout);
        removeCallbacks(checkVideo);
        removeCallbacks(stalled);
        removeCallbacks(updateBuffer);
        ring.setVisibility(INVISIBLE);
        pulse=null;
        buffering=false;
        cancelWarmup();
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
            String live=getContext().getString(R.string.iptv_on_air);
            badge.setText(sources.isBackup()?getContext().getString(R.string.iptv_backup_badge,
                    live,getContext().getString(R.string.iptv_backup)):live);
        }
        showStatus(sources.isBackup()?R.string.iptv_backup_loading:R.string.iptv_tuning);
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
            buffering=false;
            if(listener!=null)player.removeListener(listener);
            hls=useHls;
            // A working mirror can be the only reachable endpoint. Retry its slow playlist
            // once before returning to a primary that has already timed out.
            IptvStartup startup=resume!=null?resume:new IptvStartup(sources.hasNext() && !sources.isBackup(),selectedAt);
            if(streamRetried) startup.reconnecting();
            listener=new Player.Listener(){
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
                    startup.frame(sources.isBackup());
                    if(!ready) {
                        sources.rendered();
                        if(!previewOnly) markPlayback(true);
                    }
                    ready=true;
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
                    if(state==Player.STATE_ENDED) {
                        error(new IptvHealth.Result(R.string.iptv_stream_ended,0));
                    } else if(buffering && ready) {
                        showStatus(R.string.iptv_buffering);
                        watchBuffer(startup.live);
                    } else if(state==Player.STATE_READY) {
                        if(ready){showStatus(0);removeCallbacks(timeout);}
                        signal.last=SystemClock.elapsedRealtime();
                        postDelayed(checkVideo,1000);
                    }
                }
                @Override public void onPlayerError(PlaybackException e){
                    if(disposed || listener!=this)return;
                    // A suspended decoder may resume after the old segments have expired.
                    // Rejoin the live edge once, without retrying a broken stream forever.
                    if((e.errorCode==PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                            e.errorCode==PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED ||
                            e.errorCode==PlaybackException.ERROR_CODE_DECODING_FAILED) && !outputRetried) {
                        restartOutput();
                    }else if(e.errorCode==PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && !recovered){
                        recovered=true;
                        ready=false;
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
                        play(true,null,startup);
                    }else if(!hls && (e.errorCode==PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                            e.errorCode==PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)){
                        play(true,null,null);
                    }else error(IptvHealth.failure(e));
                }
            };
            player.addListener(listener);
            String url=sources.url();
            MediaItem.Builder item=new MediaItem.Builder().setUri(url);
            if(hls)item.setMimeType(MimeTypes.APPLICATION_M3U8);
            IptvWarmup attempt=resume==null?IptvWarmup.forRoute(sources):null;
            warmup=attempt;
            HlsDataSourceFactory data=IptvDataSource.factory(url,resume==null && sources.fastConnect(),attempt,prepared,startup);
            MediaSource.Factory factory=hls?new HlsMediaSource.Factory(data):
                    new DefaultMediaSourceFactory(()->data.createDataSource(androidx.media3.common.C.DATA_TYPE_MEDIA));
            if(hls || sources.hasNext()) factory.setLoadErrorHandlingPolicy(startup);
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
                if(!outputRetried) restartOutput();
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
        if(live || previewOnly) postDelayed(stalled,STALL_MS);
        else postDelayed(timeout,20000);
    }

    // ExoPlayer can render a still frame while it is still waiting for a playable buffer.
    // A live playlist can be far behind the current window by the time the socket times out.
    private void resumeStream() {
        if(disposed || failed || !buffering || !ready) return;
        if(!reconnect()) timeout.run();
    }

    private boolean reconnect() {
        if(streamRetried || !hls || sources.hasNext()) return false;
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
            if(panel.sources.advance(true)) panel.startSource(0,manifest);
        });
    }
    private boolean pending(IptvWarmup attempt){
        return warmup==attempt && !disposed && !ready && !failed;
    }
    private void error(IptvHealth.Result result){
        if(disposed || failed)return;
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
        // A remembered mirror may be tried first. Keep the actual primary's error until a frame arrives.
        if(!sources.isBackup()) primaryFailure=result;
        if(sources.advance(!ready && result.reason==R.string.iptv_timeout)){
            startSource(80);
            return;
        }
        logFailure(result.reason==R.string.iptv_timeout?"timeout":
                result.reason==R.string.iptv_decoder?"decoder":"failed",result.http);
        if(!previewOnly) markPlayback(false);
        ready=false;failed=true;
        stopSource(true);
        setKeepScreenOn(false);
        showStatus(0);
        Context context=getContext();
        IptvHealth.Result cause=primaryFailure!=null?primaryFailure:result;
        String message=cause.text(context);
        if(sources.isBackup()){
            String backup=context.getString(R.string.iptv_backup_badge,
                    context.getString(R.string.iptv_backup),result.text(context));
            message=primaryFailure==null?backup:message+"\n"+backup;
        }
        message+="\n"+context.getString(previewOnly?cause.hint():R.string.iptv_retry_short);
        status.setVisibility(VISIBLE);
        status.setText(message);
        info(true);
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
    private void confirm(){
        if(disposed || previewOnly) return;
        if(failed){setKeepScreenOn(full);switchTo(selected);return;}
        full=!full;
        sound();
        resize();
    }
    void goBack(){
        if(disposed || previewOnly) return;
        if(full){full=false;sound();resize();}
        else back.run();
    }
    boolean key(KeyEvent e){
        if(disposed || previewOnly) return false;
        int key=e.getKeyCode();
        boolean down=e.getAction()==KeyEvent.ACTION_DOWN,press=down&&e.getRepeatCount()==0;
        switch(key){
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if(press)confirm();
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_BACK:
                if(press)goBack();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:case KeyEvent.KEYCODE_CHANNEL_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:case KeyEvent.KEYCODE_CHANNEL_DOWN:
                if(down){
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
        disposed=true;
        setKeepScreenOn(false);
        if(!previewOnly){
            list.animate().cancel();
            video.animate().cancel();
            removeCallbacks(tick);removeCallbacks(hideInfo);
        }
        stopSource(true);
    }
    @Override protected void onDetachedFromWindow(){dispose();super.onDetachedFromWindow();}
}
