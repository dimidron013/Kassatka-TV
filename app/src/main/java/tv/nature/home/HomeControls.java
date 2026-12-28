package tv.nature.home;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.concurrent.FutureTask;

import static android.view.KeyEvent.*;

/** In-window panel on Home. The service overlays still own the remote over other apps. */
@android.annotation.SuppressLint("ViewConstructor") // Created only by MainActivity with its measured bounds.
final class HomeControls extends FrameLayout {
    private static final int ICE=0xFF8EE6FF, MUTED=0xFFBED0E4;
    private static final int CLOSE=0,WIFI=1,BT=2,HDMI=3,SLEEP=4,WALL=5,SCENES=6,
            REMOTE=7,ANDROID=8,VOLUME=9,DIM=10,SETTINGS=11;
    private final MainActivity host;
    private final SharedPreferences prefs;
    private final AudioManager audio;
    private final LinearLayout card;
    private final int windowWidth,windowHeight,headerBottom;
    private final View[] rows=new View[12];
    private final ImageView[] icons=new ImageView[12];
    private final TextView[] values=new TextView[12];
    private final float scale;
    final int leftEdge;
    private SeekBar volume, dim;
    private int column;
    private boolean adjusting;
    private boolean parked;
    private FutureTask<Void> details;
    private int detailsGeneration;
    private final Runnable poll=new Runnable() {
        public void run() {
            if (!isShown()) return;
            if(!adjusting) readVolume();
            setSubtitle(WIFI,host.quickNetwork());
            postDelayed(this,2000);
        }
    };

    static void styleHomeIcon(ImageView icon, int radius, boolean apps) {
        GradientDrawable light=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{apps?0xAD55BDFF:0x705D9DCC,apps?0x6249ABFF:0x354A93CF,0x0049ABFF});
        light.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        light.setGradientRadius(radius);
        light.setAlpha(0);
        icon.setBackground(light);
        icon.setImageTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_focused},{}},
                new int[]{apps?0xFFF2FBFF:Color.WHITE,0xE2E9F1F7}));
    }

    static void focusHomeIcon(ImageView icon, boolean focused) {
        icon.getBackground().setAlpha(focused?255:0);
        TvMotion.focus(icon,focused?1.12f:1f);
    }

    static ImageView trigger(Context context) {
        ImageView v=new ImageView(context);
        v.setId(View.generateViewId());
        v.setContentDescription(UiLanguage.text(R.string.ui_control_center,"Центр управления"));
        v.setImageResource(R.drawable.quick_control);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setDefaultFocusHighlightEnabled(false);
        v.setFocusable(true);
        styleHomeIcon(v,Math.round(20*context.getResources().getDisplayMetrics().density),false);
        v.setOnFocusChangeListener((view,focus)->focusHomeIcon(v,focus));
        return v;
    }

    HomeControls(MainActivity host,int width,int height,int headerBottom) {
        super(host);
        this.host=host;
        windowWidth=width;
        windowHeight=height;
        this.headerBottom=headerBottom;
        prefs=host.getPreferences(Context.MODE_PRIVATE);
        audio=host.getSystemService(AudioManager.class);
        scale=Math.min(Math.min(width/695f,height/1080f),(height-headerBottom)/915f);
        int right=Math.round(Math.min(width*.05f,60*scale));
        leftEdge=width-right-px(608);
        setClickable(true);
        setFocusable(false);
        setOnClickListener(v->host.closeControls());
        card=line(true);
        card.setClickable(true);
        card.setFocusable(false);
        card.setPadding(px(32),px(26),px(32),px(26));
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xF020344B,0xE4132B45,0xF1091D33});
        bg.setCornerRadius(px(38));
        card.setBackground(bg);
        LayoutParams pos=new LayoutParams(px(608),-2,Gravity.TOP|Gravity.END);
        pos.topMargin=Math.max(headerBottom+px(14),px(144));
        pos.rightMargin=right;
        addView(card,pos);

        LinearLayout head=line(false);
        head.setPadding(px(6),0,0,px(14));
        head.addView(label(UiLanguage.text(R.string.ui_control_center,"Центр управления"),38,Color.WHITE,true),weighted());
        ImageView close=icon(R.drawable.quick_close,30,MUTED);
        close.setPadding(px(12),px(12),px(12),px(12));
        close.setScaleType(ImageView.ScaleType.FIT_CENTER);
        head.addView(close,px(54),px(54));
        button(close,CLOSE,UiLanguage.text(R.string.ui_close,"Закрыть"),close,null,null,MUTED);
        card.addView(head,-1,px(72));
        divider();
        LinearLayout settings=line(false);
        settings.setPadding(px(11),0,px(6),0);
        ImageView gear=icon(R.drawable.dock_settings,36,Color.WHITE);
        settings.addView(gear);
        TextView text=label(UiLanguage.text(R.string.ui_all_kassatka_tv_settings,"Все настройки Кассатка-ТВ"),25,Color.WHITE,true);
        text.setPadding(px(18),0,0,0);
        settings.addView(text,weighted());
        settings.addView(icon(R.drawable.quick_more,28,MUTED));
        button(settings,SETTINGS,text.getText().toString(),gear,text,null,Color.WHITE);
        card.addView(settings,-1,px(74));
        divider();
        pair(WIFI,"Wi-Fi","",R.drawable.quick_wifi,0xFF69C5FF,
             "Bluetooth",UiLanguage.text(R.string.ui_devices,"Устройства"),R.drawable.quick_bt,0xFF81BEFF);
        pair(HDMI,"HDMI",UiLanguage.text(R.string.ui_inputs,"Входы"),R.drawable.quick_hdmi,0xFF87E9E3,
             UiLanguage.text(R.string.ui_sleep_timer,"Таймер сна"),UiLanguage.text(R.string.ui_set_up,"Настроить"),R.drawable.quick_sleep,0xFFC2ADFF);
        pair(WALL,UiLanguage.text(R.string.ui_wallpapers,"Обои"),"",R.drawable.quick_pic,0xFFA0E9C2,
             UiLanguage.text(R.string.ui_screensavers,"Заставки"),UiLanguage.text(R.string.ui_catalog,"Каталог"),R.drawable.quick_play,0xFFFFCC92);
        pair(REMOTE,UiLanguage.text(R.string.ui_remote,"Пульт"),UiLanguage.text(R.string.ui_buttons,"Кнопки"),R.drawable.quick_remote,0xFFA4CEFF,
             "Android TV",UiLanguage.text(R.string.ui_settings,"Настройки"),R.drawable.quick_device,0xFFC8D6E7);
        divider();
        volume=slider(VOLUME,UiLanguage.text(R.string.ui_volume,"Громкость"),R.drawable.quick_volume);
        divider();
        dim=slider(DIM,UiLanguage.text(R.string.ui_wallpaper_dimming,"Затемнение обоев"),R.drawable.quick_dim);
        dim.setMax(WallpaperOptions.LEVELS.length-1);
    }

    // During exit TvMotion owns the detached card in the window overlay.
    // Never steal it from a running exit or from a parked settings transition.
    boolean prepare(int width,int height,int headerBottom) {
        if (width!=windowWidth || height!=windowHeight || headerBottom!=this.headerBottom
                || getParent()!=null) return false;
        if (card.getParent()==this) return true;
        if (card.getParent()!=null) return false;
        TvMotion.reset(card);
        for (ImageView icon : icons) {
            icon.animate().cancel();
            icon.setScaleX(1f);
            icon.setScaleY(1f);
        }
        addView(card);
        setVisibility(VISIBLE);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        parked=false;
        column=0;
        adjusting=false;
        return true;
    }

    private void setSubtitle(int index,String value) {
        if (!TextUtils.equals(values[index].getText(),value)) values[index].setText(value);
    }

    private void refresh(String wallpaper) {
        setSubtitle(WALL,wallpaper);
        setSubtitle(WIFI,host.quickNetwork());
        setSubtitle(HDMI,UiLanguage.text(R.string.ui_inputs,"Входы"));
        setSubtitle(SCENES,UiLanguage.text(R.string.ui_catalog,"Каталог"));
        readDim();
        readVolume();
        postDelayed(poll,2000);
    }

    private void readDim() {
        int percent=WallpaperOptions.read(prefs,WallpaperOptions.DIM);
        for(int i=0;i<WallpaperOptions.LEVELS.length;i++)
            if(WallpaperOptions.LEVELS[i]==percent) dim.setProgress(i);
        setValue(DIM,percent+"%");
    }

    private void loadDetails() {
        int generation=++detailsGeneration;
        details=new FutureTask<>(()->{
            int count=HdmiInputs.list(host).size();
            SceneStore store=new SceneStore(host);
            int mode=store.mode();
            SceneCatalog.Scene scene=mode==0?store.forRole(SceneStore.IDLE):null;
            String name=mode!=0?SceneStore.modes()[mode]:scene==null?UiLanguage.text(R.string.ui_catalog,"Каталог"):scene.displayTitle();
            host.runOnUiThread(()->{
                if(!isAttachedToWindow() || generation!=detailsGeneration) return;
                if(count>0) setSubtitle(HDMI,host.getString(R.string.quick_hdmi_count,count));
                setSubtitle(SCENES,name);
            });
            return null;
        });
        new Thread(details,"quick-status").start();
    }

    void show(String wallpaper) {
        refresh(wallpaper);
        rows[SETTINGS].requestFocusFromTouch();
        TvMotion.enter(card);
        post(reloadDetails);
    }

    View settingsButton() { return rows[SETTINGS]; }

    View detachCard() {
        removeView(card);
        return card;
    }

    void park() {
        dispose();
        parked=rows[SETTINGS].isFocused();
        TvMotion.reset(card);
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if(android.animation.ValueAnimator.areAnimatorsEnabled()) {
            card.animate().alpha(0f).setDuration(125).withEndAction(()->setVisibility(INVISIBLE)).start();
        } else setVisibility(INVISIBLE);
    }

    void resumeSettings(String wallpaper) {
        TvMotion.reset(card);
        refresh(wallpaper);
        setVisibility(VISIBLE);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        rows[SETTINGS].requestFocusFromTouch();
        parked=false;
        if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
            card.setAlpha(0f);
            card.animate().alpha(1f).setStartDelay(0).setDuration(SettingsMorph.FOLD_MS)
                    .setInterpolator(new android.view.animation.PathInterpolator(.45f,0f,.65f,1f)).start();
        }
        postDelayed(reloadDetails,SettingsMorph.FOLD_MS+40);
    }

    private final Runnable reloadDetails=this::loadDetails;

    void dispose() {
        removeCallbacks(reloadDetails);
        removeCallbacks(poll);
        ++detailsGeneration;
        if(details!=null) details.cancel(true);
        details=null;
        card.animate().cancel();
    }

    private int px(int n) { return Math.round(n*scale); }
    private LinearLayout.LayoutParams weighted(){ return new LinearLayout.LayoutParams(0,-2,1); }
    private LinearLayout line(boolean vertical){
        LinearLayout line=new LinearLayout(host);
        line.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        // The focused icon expands into the row's padding without resizing the cells.
        line.setClipToPadding(false);
        line.setClipChildren(false);
        line.setGravity(Gravity.CENTER_VERTICAL);
        return line;
    }
    private TextView label(String name,int size,int color,boolean bold) {
        TextView text=new TextView(host);
        text.setText(name);
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(size));
        text.setTextColor(color);
        text.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        text.setSingleLine();
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setIncludeFontPadding(false);
        return text;
    }
    private ImageView icon(int art,int size,int tint) {
        ImageView image=new ImageView(host);
        image.setImageResource(art);
        image.setColorFilter(tint);
        image.setLayoutParams(new LinearLayout.LayoutParams(px(size),px(size)));
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return image;
    }
    private void divider(){
        View rule=new View(host);
        rule.setBackgroundColor(0x38D5EBFF);
        card.addView(rule,-1,Math.max(1,px(1)));
    }
    private void button(View view,int index,String name,ImageView icon,TextView title,TextView sub,int tint){
        rows[index]=view;
        icons[index]=icon;
        view.setContentDescription(name);
        view.setFocusable(true);
        view.setDefaultFocusHighlightEnabled(false);
        view.setOnClickListener(v->activate(index));
        view.setOnFocusChangeListener((v,active)->{
            if (parked && index==SETTINGS) return;
            icon.setColorFilter(active?ICE:tint);
            TvMotion.focus(icon,active?1.38f:1f);
            // Keep the text metrics stable while the icon moves.
            if(title!=null) title.setTextColor(active?ICE:Color.WHITE);
            if(sub!=null) sub.setTextColor(active?ICE:MUTED);
        });
    }
    private void pair(int id,String a,String av,int ai,int ac,String b,String bv,int bi,int bc) {
        LinearLayout row=line(false);
        cell(row,id,a,av,ai,ac);
        cell(row,id+1,b,bv,bi,bc);
        card.addView(row,-1,px(107));
    }
    private void cell(LinearLayout row,int id,String name,String value,int art,int tint) {
        LinearLayout cell=line(false);
        cell.setPadding(px(11),0,px(5),0);
        ImageView image=icon(art,40,tint);
        cell.addView(image);
        LinearLayout labels=line(true);
        labels.setPadding(px(18),0,0,0);
        TextView title=label(name,27,Color.WHITE,true);
        labels.addView(title);
        TextView subtitle=label(value,21,MUTED,false);
        subtitle.setPadding(0,px(5),0,0);
        labels.addView(subtitle);
        values[id]=subtitle;
        cell.addView(labels,weighted());
        button(cell,id,name,image,title,subtitle,tint);
        row.addView(cell,new LinearLayout.LayoutParams(0,-1,1));
    }

    private void setValue(int index,String value) {
        if (TextUtils.equals(values[index].getText(),value)) return;
        values[index].setText(value);
        rows[index].setContentDescription((index==DIM?UiLanguage.text(R.string.ui_wallpaper_dimming,"Затемнение обоев"):UiLanguage.text(R.string.ui_volume,"Громкость"))+", "+value);
    }
    private SeekBar slider(int index,String name,int art){
        LinearLayout row=line(true);
        row.setPadding(px(11),0,px(8),0);
        LinearLayout header=line(false);
        ImageView image=icon(art,29,Color.WHITE);
        header.addView(image);
        TextView title=label(name,24,Color.WHITE,true);
        title.setPadding(px(13),0,0,0);
        header.addView(title,weighted());
        TextView value=label("",23,0xFFD9ECFF,true);
        values[index]=value;
        header.addView(value);
        row.addView(header,-1,px(48));
        SeekBar seek=new SeekBar(host);
        seek.setPadding(px(14),0,px(14),0);
        seek.setFocusable(false);
        seek.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        seek.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        seek.setProgressTintList(ColorStateList.valueOf(0xFF96D8FF));
        seek.setProgressBackgroundTintList(ColorStateList.valueOf(0x609AB6D9));
        seek.setSplitTrack(false);
        row.addView(seek,-1,px(42));
        row.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        button(row,index,name,image,title,value,Color.WHITE);
        row.setOnClickListener(v->{
            if (!seek.isEnabled()) { activate(VOLUME); return; }
            row.requestFocusFromTouch();
            Toast.makeText(host,UiLanguage.text(R.string.ui_adjust,"←  →   Изменить значение"),Toast.LENGTH_SHORT).show();
        });
        row.setOnKeyListener((v,key,e)->{
            if(key!=KEYCODE_DPAD_LEFT && key!=KEYCODE_DPAD_RIGHT) return false;
            if(seek.isEnabled() && e.getAction()==KeyEvent.ACTION_DOWN) {
                int next=Math.max(0,Math.min(seek.getMax(),seek.getProgress()+(key==KEYCODE_DPAD_LEFT?-1:1)));
                setProgress(index,next,seek);
            }
            return true;
        });
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){ adjusting=true; }
            public void onStopTrackingTouch(SeekBar s){ adjusting=false; }
            public void onProgressChanged(SeekBar s,int progress,boolean user) {
                if(user) setProgress(index,progress,s);
            }
        });
        card.addView(row,-1,px(114));
        return seek;
    }

    private void setProgress(int index,int progress,SeekBar seek) {
        if(index==DIM){
            int percent=WallpaperOptions.LEVELS[progress];
            prefs.edit().putInt(WallpaperOptions.DIM,percent).apply();
            MainActivity.previewWallpaperDim(percent);
            seek.setProgress(progress);
            setValue(DIM,percent+"%");
        } else {
            try {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC,progress,0);
                readVolume();
            } catch(RuntimeException denied) { fixedVolume(); }
        }
    }

    private void fixedVolume(){
        volume.setEnabled(false);
        volume.setProgress(0);
        setValue(VOLUME,UiLanguage.text(R.string.ui_tv_settings,"Настройки ТВ"));
    }

    private void readVolume(){
        try{
            if(audio==null || audio.isVolumeFixed()){fixedVolume();return;}
            int max=audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            if(max<=0) {fixedVolume();return;}
            volume.setEnabled(true);
            volume.setMax(max);
            int level=audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            volume.setProgress(level);
            setValue(VOLUME,Math.round(level*100f/max)+"%");
        }catch(RuntimeException denied){fixedVolume();}
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int key=e.getKeyCode();
        if (key==KEYCODE_VOLUME_UP || key==KEYCODE_VOLUME_DOWN || key==KEYCODE_VOLUME_MUTE) {
            removeCallbacks(poll);
            postDelayed(poll,120);
            return super.dispatchKeyEvent(e);
        }
        if(key!=KEYCODE_DPAD_LEFT && key!=KEYCODE_DPAD_RIGHT && key!=KEYCODE_DPAD_UP && key!=KEYCODE_DPAD_DOWN)
            return super.dispatchKeyEvent(e);
        if(e.getAction()!=KeyEvent.ACTION_DOWN) return true;
        int i=0;
        while(i<rows.length && !rows[i].isFocused()) i++;
        int next=i;
        if(i==rows.length) next=SETTINGS;
        else if(i==CLOSE) { if(key==KEYCODE_DPAD_DOWN) next=SETTINGS; }
        else if(i==SETTINGS){
            if(key==KEYCODE_DPAD_UP) next=CLOSE;
            if(key==KEYCODE_DPAD_DOWN) next=WIFI+column;
        }
        else if(i<=ANDROID){
            column=(i-1)%2;
            if(key==KEYCODE_DPAD_UP) next=i<=BT?SETTINGS:i-2;
            if(key==KEYCODE_DPAD_DOWN) next=Math.min(VOLUME,i+2);
            if(key==KEYCODE_DPAD_LEFT && column==1) next--;
            if(key==KEYCODE_DPAD_RIGHT && column==0) next++;
        }else if(key==KEYCODE_DPAD_UP) next=i==VOLUME?REMOTE+column:i-1;
        else if(key==KEYCODE_DPAD_DOWN) next=Math.min(DIM,i+1);
        else if(i==VOLUME || i==DIM) return super.dispatchKeyEvent(e);
        if(next!=i) rows[next].requestFocusFromTouch();
        return true;
    }

    private void activate(int index){
        switch(index){
            case CLOSE:host.closeControls();return;
            case WIFI:case BT:case VOLUME:case ANDROID:
                int action=index==WIFI?0:index==BT?1:index==VOLUME?2:3;
                ControlCenter.open(host,action,false,host::closeControls);
                return;
            case SLEEP: host.quickTimers();return;
            case SETTINGS: host.quickSettings();return;
            default:
                Class<?> screen=index==HDMI?InputSourceActivity.class:
                        index==WALL?WallpaperLibraryActivity.class:
                        index==SCENES?SceneLibraryActivity.class:RemoteButtonsActivity.class;
                try {
                    host.startActivity(new Intent(host,screen));
                    host.closeControls();
                }catch(RuntimeException unavailable){
                    Toast.makeText(host,UiLanguage.text(R.string.ui_unavailable_83,"Раздел недоступен"),Toast.LENGTH_SHORT).show();
                }
        }
    }
}
