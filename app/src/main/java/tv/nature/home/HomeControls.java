package tv.nature.home;

import android.animation.ValueAnimator;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.os.Bundle;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.GradientDrawable;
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
    private static final int MUTED=SoftLight.SOFT;
    private static final Uri TIMERS=Uri.parse("content://tv.nature.volume.boot.timers");
    private static final int CLOSE=0,WIFI=1,BT=2,HDMI=3,SLEEP=4,WALL=5,SCENES=6,
            REMOTE=7,ANDROID=8,IPTV=9,DIM=10,SETTINGS=11,AIR=12;
    private final MainActivity host;
    private final SharedPreferences prefs;
    private final LinearLayout card;
    private final int windowWidth,windowHeight,headerBottom;
    private final View[] rows=new View[AIR+1];
    private final ImageView[] icons=new ImageView[rows.length];
    private final TextView[] values=new TextView[rows.length];
    private final boolean[] unavailable=new boolean[rows.length];
    private final float scale;
    final int leftEdge;
    private final boolean phone;
    private final SeekBar dim;
    private int column;
    private boolean parked;
    private FutureTask<Void> details;
    private int detailsGeneration;
    private long sleepAt;
    private final Runnable poll=new Runnable() {
        public void run() {
            if (!isShown()) return;
            setSubtitle(WIFI,host.quickNetwork());
            if(sleepAt>0) updateSleep(System.currentTimeMillis());
            postDelayed(this,2000);
        }
    };

    static ImageView trigger(Context context) {
        ImageView v=new ImageView(context);
        v.setId(View.generateViewId());
        v.setContentDescription(UiLanguage.text(R.string.ui_control_center,"Центр управления"));
        v.setImageResource(R.drawable.quick_control);
        v.setScaleType(ImageView.ScaleType.MATRIX);
        v.setDefaultFocusHighlightEnabled(false);
        v.setFocusable(true);
        v.setBackground(null);
        v.setImageTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_pressed},SoftLight.FOCUS,SoftLight.SELECTED,{}},
                new int[]{Color.WHITE,SoftLight.MINT,SoftLight.MINT,SoftLight.TEXT}));
        // Zoom the drawable inside the padding without scaling the touch target.
        Matrix matrix=new Matrix();
        ValueAnimator zoom=new ValueAnimator().setDuration(TvMotion.FOCUS_MS);
        zoom.setInterpolator(TvMotion.EASE);
        zoom.addUpdateListener(animation->{
            float scale=(float)animation.getAnimatedValue();
            matrix.setScale(scale,scale,v.getDrawable().getIntrinsicWidth()/2f,v.getDrawable().getIntrinsicHeight()/2f);
            v.setImageMatrix(matrix);
        });
        v.setOnFocusChangeListener((view,focus)->{
            zoom.cancel();
            zoom.setFloatValues(matrix.mapRadius(1f),focus?1.3f:1f);
            zoom.start();
        });
        return v;
    }

    HomeControls(MainActivity host,int width,int height,int headerBottom) {
        super(host);
        this.host=host;
        windowWidth=width;
        windowHeight=height;
        this.headerBottom=headerBottom;
        prefs=host.getPreferences(Context.MODE_PRIVATE);
        phone=PhoneLayout.active(host);
        boolean vertical=phone && height>width;
        float density=getResources().getDisplayMetrics().density;
        scale=phone?Math.min((Math.min(width,500*density)-28*density)/664f,(height-headerBottom-24*density)/880f)
                :Math.min(Math.min(width/752f,height/1164f),(height-headerBottom)/950f);
        int right=vertical?(width-px(664))/2:Math.round(Math.min(width*.05f,52*scale));
        leftEdge=width-right-px(664);
        setClickable(true);
        setFocusable(false);
        setOnClickListener(v->host.closeControls());
        card=line(true);
        card.setClickable(true);
        card.setFocusable(false);
        card.setPadding(px(28),px(24),px(28),px(26));
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xf61a3045,0xf7102033,0xf8081524});
        bg.setCornerRadius(px(34));
        card.setBackground(bg);
        LayoutParams pos=new LayoutParams(px(664),-2,Gravity.TOP|Gravity.END);
        pos.topMargin=phone?headerBottom+px(12):Math.max(headerBottom+px(14),px(144));
        pos.rightMargin=right;
        addView(card,pos);

        LinearLayout head=line(false);
        head.setPadding(px(12),0,px(6),px(16));
        head.addView(icon(R.drawable.quick_control,42,SoftLight.MINT));
        TextView heading=label(UiLanguage.text(R.string.ui_control_center,"Центр управления"),39,SoftLight.TEXT,true);
        SoftLight.type(heading,700);
        heading.setPadding(px(17),0,px(10),0);
        fit(heading,27,39);
        head.addView(heading,weighted());
        ImageView close=icon(R.drawable.quick_close,phone?80:58,MUTED);
        int padding=px(phone?20:11);
        close.setPadding(padding,padding,padding,padding);
        head.addView(close);
        button(close,CLOSE,UiLanguage.text(R.string.ui_close,"Закрыть"),close,null,null);
        card.addView(head,-1,px(phone?98:86));
        card.addView(shortcutCell(SETTINGS,UiLanguage.text(R.string.ui_all_kassatka_tv_settings,"Все настройки Кассатка-ТВ"),
                R.drawable.dock_settings),-1,px(phone?88:80));
        card.addView(new View(host),-1,px(10));
        pair(WIFI,"Wi-Fi","",R.drawable.quick_wifi,
             "Bluetooth",UiLanguage.text(R.string.ui_devices,"Устройства"),R.drawable.quick_bt);
        if(!phone) pair(HDMI,"HDMI",UiLanguage.text(R.string.quick_hdmi_input,"Вход"),R.drawable.quick_hdmi,
             UiLanguage.text(R.string.ui_sleep_timer,"Таймер сна"),UiLanguage.text(R.string.ui_set_up,"Настроить"),R.drawable.quick_sleep);
        pair(WALL,UiLanguage.text(R.string.ui_wallpapers,"Обои"),"",R.drawable.quick_pic,
             UiLanguage.text(R.string.ui_screensavers,"Заставки"),UiLanguage.text(R.string.ui_catalog,"Каталог"),R.drawable.quick_play);
        if(phone) pair(REMOTE,host.getString(R.string.ui_all_apps),host.getString(R.string.iptv_grid_search),R.drawable.dock_apps,
                "Android",host.getString(R.string.ui_settings),R.drawable.quick_device);
        else pair(REMOTE,UiLanguage.text(R.string.ui_remote,"Пульт"),UiLanguage.text(R.string.ui_buttons,"Кнопки"),R.drawable.quick_remote,
                "Android TV",UiLanguage.text(R.string.ui_settings,"Настройки"),R.drawable.quick_device);
        divider();
        LinearLayout tv=line(false);
        tv.addView(shortcutCell(IPTV,host.getString(R.string.ui_settings)+" IPTV",R.drawable.iptv_shortcut),columnParams(false));
        tv.addView(shortcutCell(AIR,host.getString(R.string.iptv_air_menu),R.drawable.iptv_air_menu),columnParams(true));
        card.addView(tv,-1,px(84));
        liveAvailable(false);
        card.addView(new View(host),-1,px(10));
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
            if(icon==null) continue;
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
        return true;
    }

    private void setSubtitle(int index,String value) {
        if(unavailable[index]) value=host.getString(R.string.ui_unavailable);
        if(!TextUtils.equals(values[index].getText(),value)) values[index].setText(value);
        if(android.os.Build.VERSION.SDK_INT>=30 && !TextUtils.equals(rows[index].getStateDescription(),value))
            rows[index].setStateDescription(value);
    }

    private void refresh(String wallpaper) {
        for(int i=0;i<unavailable.length;i++) if(unavailable[i]){
            unavailable[i]=false;
            values[i].setTextColor(rows[i].isFocused()?SoftLight.SUB_INK:MUTED);
        }
        setSubtitle(ANDROID,host.getString(R.string.ui_settings));
        setSubtitle(REMOTE,host.getString(phone?R.string.iptv_grid_search:R.string.ui_buttons));
        sleepAt=0;
        status(BT,R.string.ui_devices,false);
        if(!phone) status(SLEEP,R.string.ui_set_up,false);
        setSubtitle(WALL,wallpaper);
        setSubtitle(WIFI,host.quickNetwork());
        if(!phone) setSubtitle(HDMI,UiLanguage.text(R.string.quick_hdmi_input,"Вход"));
        setSubtitle(SCENES,UiLanguage.text(R.string.ui_catalog,"Каталог"));
        readDim();
        postDelayed(poll,2000);
    }

    private void readDim() {
        int percent=WallpaperOptions.read(prefs,WallpaperOptions.DIM);
        for(int i=0;i<WallpaperOptions.LEVELS.length;i++)
            if(WallpaperOptions.LEVELS[i]==percent) dim.setProgress(i);
        setValue(DIM,percent+"%");
    }

    private static int bluetoothState(Context context) {
        try {
            BluetoothManager manager=context.getSystemService(BluetoothManager.class);
            if(manager==null) return BluetoothAdapter.ERROR;
            BluetoothAdapter adapter=manager.getAdapter();
            return adapter==null?BluetoothAdapter.ERROR:adapter.getState();
        } catch(RuntimeException denied) {
            return BluetoothAdapter.ERROR;
        }
    }

    private static long sleepDeadline(Context context) {
        try {
            ProviderInfo provider=context.getPackageManager().resolveContentProvider(TIMERS.getAuthority(),0);
            if(provider==null || !"tv.nature.volume.boot".equals(provider.packageName)) return 0;
            Bundle data=context.getContentResolver().call(TIMERS,"state",null,null);
            return data==null || data.containsKey("error")?0:data.getLong("sleep_at",0);
        } catch(RuntimeException unavailable) {
            return 0;
        }
    }

    private int subtitleColor(int id) {
        if(unavailable[id]) return SoftLight.ERROR;
        if(id==DIM || values[id].isActivated()) return SoftLight.MINT;
        return MUTED;
    }

    private void status(int id,int label,boolean active) {
        values[id].setActivated(active);
        values[id].setTextColor(ink(id,rows[id].isFocused()));
        if(label!=0) setSubtitle(id,host.getString(label));
    }

    private int ink(int id,boolean focused) {
        if(!focused) return subtitleColor(id);
        return unavailable[id]?SoftLight.ERROR_INK:SoftLight.SUB_INK;
    }

    private void showUnavailable(int id) {
        if(values[id]==null) return;
        // A missing system activity can be temporary. Leave the command retryable.
        unavailable[id]=true;
        status(id,R.string.ui_unavailable,false);
    }

    private void updateSleep(long now) {
        if(sleepAt<=now) {
            sleepAt=0;
            status(SLEEP,R.string.ui_set_up,false);
            return;
        }
        long minutes=1+(sleepAt-now-1)/60000;
        setSubtitle(SLEEP,minutes+" "+host.getString(R.string.ui_min));
    }

    private void showStatus(int bluetooth,long deadline,long now) {
        status(BT,bluetooth==BluetoothAdapter.STATE_ON?R.string.ui_on:
                bluetooth==BluetoothAdapter.STATE_OFF?R.string.ui_off_64:R.string.ui_devices,
                bluetooth==BluetoothAdapter.STATE_ON);
        if(phone) return;
        sleepAt=deadline;
        status(SLEEP,0,deadline>now);
        updateSleep(now);
    }

    private void loadDetails() {
        int generation=++detailsGeneration;
        details=new FutureTask<>(()->{
            Context app=host.getApplicationContext();
            int bluetooth=bluetoothState(app);
            long deadline=phone?0:sleepDeadline(app);
            host.runOnUiThread(()->{
                if(isAttachedToWindow() && generation==detailsGeneration)
                    showStatus(bluetooth,deadline,System.currentTimeMillis());
            });
            SceneStore store=new SceneStore(host);
            int mode=store.mode();
            SceneCatalog.Scene scene=mode==0?store.forRole(SceneStore.IDLE):null;
            String name=mode!=0?SceneStore.modes()[mode]:scene==null?UiLanguage.text(R.string.ui_catalog,"Каталог"):scene.displayTitle();
            host.runOnUiThread(()->{
                if(!isAttachedToWindow() || generation!=detailsGeneration) return;
                setSubtitle(SCENES,name);
            });
            return null;
        });
        new Thread(details,"quick-status").start();
    }

    void show(String wallpaper,boolean focusIptv) {
        refresh(wallpaper);
        rows[focusIptv?IPTV:SETTINGS].requestFocusFromTouch();
        TvMotion.enter(card);
        postDelayed(reloadDetails,240);
    }

    void liveAvailable(boolean available) {
        if(!available && rows[AIR].hasFocus()) rows[IPTV].requestFocusFromTouch();
        rows[AIR].setVisibility(available?VISIBLE:GONE);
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
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(size)*TvReadability.scale(host));
        text.setTextColor(color);
        SoftLight.type(text,bold?650:500);
        text.setSingleLine();
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setIncludeFontPadding(false);
        return text;
    }
    private void fit(TextView text,int min,int max) {
        text.setSingleLine(false);
        text.setMaxLines(1);
        text.setAutoSizeTextTypeUniformWithConfiguration(
                Math.max(1,px(min)),Math.max(2,px(max)),1,TypedValue.COMPLEX_UNIT_PX);
    }

    private ImageView icon(int art,int size,int tint) {
        ImageView image=new ImageView(host);
        image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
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
    private GradientDrawable surface(int id,boolean focused) {
        int fill=focused?SoftLight.PAPER:id==CLOSE?0x24ffffff:id==DIM||id==SETTINGS?0x12ffffff:0;
        if(fill==0) return null;
        GradientDrawable shape=new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(px(id==CLOSE?30:19));
        return shape;
    }

    private void button(View view,int index,String name,ImageView icon,TextView title,TextView sub){
        rows[index]=view;
        icons[index]=icon;
        view.setBackground(surface(index,false));
        if(index==CLOSE) view.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        icon.setColorFilter(SoftLight.SOFT);
        view.setContentDescription(name);
        view.setFocusable(true);
        view.setDefaultFocusHighlightEnabled(false);
        view.setOnClickListener(v->activate(index));
        view.setOnFocusChangeListener((v,active)->{
            if (parked && index==SETTINGS) return;
            v.setBackground(surface(index,active));
            icon.setColorFilter(active?SoftLight.INK:SoftLight.SOFT);
            if(v instanceof LinearLayout line && line.getChildAt(line.getChildCount()-1) instanceof ImageView arrow)
                arrow.setColorFilter(active?SoftLight.SUB_INK:SoftLight.SOFT);
            if(index==DIM && dim!=null) {
                ColorStateList color=ColorStateList.valueOf(active?0xff185456:SoftLight.MINT);
                dim.setThumbTintList(color);
                dim.setProgressTintList(color);
                dim.setProgressBackgroundTintList(ColorStateList.valueOf(active?0xffbdcbd5:0x609ab6d9));
            }
            TvMotion.focus(icon,active?1.055f:1f);
            // Keep the text metrics stable while the icon moves.
            if(title!=null) title.setTextColor(active?SoftLight.INK:SoftLight.TEXT);
            if(sub!=null) sub.setTextColor(ink(index,active));
        });
    }
    private LinearLayout shortcutCell(int id,String name,int drawable) {
        LinearLayout row=line(false);
        row.setPadding(px(14),0,px(10),0);
        ImageView image=icon(drawable,40,MUTED);
        row.addView(image);
        TextView title=label(name,27,SoftLight.TEXT,true);
        title.setPadding(px(16),0,0,0);
        fit(title,20,27);
        title.setMaxLines(2);
        row.addView(title,weighted());
        row.addView(icon(R.drawable.quick_more,28,MUTED));
        button(row,id,name,image,title,null);
        return row;
    }

    private LinearLayout.LayoutParams columnParams(boolean second) {
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,-1,1);
        if(second) params.setMarginStart(px(8));
        return params;
    }

    private void pair(int id,String a,String av,int ai,String b,String bv,int bi) {
        LinearLayout row=line(false);
        row.setPadding(0,px(3),0,px(3));
        cell(row,id,a,av,ai);
        cell(row,id+1,b,bv,bi);
        card.addView(row,-1,px(109));
    }

    private void cell(LinearLayout row,int id,String name,String value,int art) {
        LinearLayout cell=line(false);
        cell.setPadding(px(14),0,px(10),0);
        ImageView image=icon(art,40,MUTED);
        cell.addView(image);
        LinearLayout labels=line(true);
        labels.setPadding(px(16),0,0,0);
        TextView title=label(name,28,SoftLight.TEXT,true);
        fit(title,21,28);
        labels.addView(title,-1,-2);
        TextView subtitle=label(value,21,MUTED,false);
        subtitle.setPadding(0,px(4),0,0);
        if(id==WALL || id==SCENES) {
            subtitle.setSingleLine(false);
            subtitle.setMaxLines(2);
            if(android.os.Build.VERSION.SDK_INT>=29)
                subtitle.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE);
            subtitle.setAutoSizeTextTypeUniformWithConfiguration(
                    Math.max(1,px(18)),Math.max(2,px(21)),1,TypedValue.COMPLEX_UNIT_PX);
        }
        labels.addView(subtitle,-1,-2);
        values[id]=subtitle;
        cell.addView(labels,weighted());
        button(cell,id,name,image,title,subtitle);
        row.addView(cell,columnParams(id%2==0));
    }

    private void setValue(int index,String value) {
        if (TextUtils.equals(values[index].getText(),value)) return;
        values[index].setText(value);
        rows[index].setContentDescription(UiLanguage.text(R.string.ui_wallpaper_dimming,"Затемнение обоев")+", "+value);
    }
    private SeekBar slider(int index,String name,int art){
        LinearLayout row=line(true);
        row.setPadding(px(14),px(10),px(16),px(8));
        LinearLayout header=line(false);
        ImageView image=icon(art,40,MUTED);
        header.addView(image);
        TextView title=label(name,26,SoftLight.TEXT,true);
        title.setPadding(px(16),0,px(6),0);
        fit(title,19,26);
        header.addView(title,weighted());
        TextView value=label("",26,SoftLight.MINT,true);
        value.setFontFeatureSettings("tnum");
        value.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        value.setMinWidth(px(88));
        values[index]=value;
        header.addView(value);
        row.addView(header,-1,px(48));
        SeekBar seek=new SeekBar(host);
        seek.setPadding(px(19),0,px(19),0);
        GradientDrawable thumb=new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setSize(px(30),px(30));
        thumb.setColor(SoftLight.MINT);
        seek.setThumb(thumb);
        seek.setThumbOffset(px(15));
        seek.setProgressDrawable(sliderTrack());
        seek.setFocusable(false);
        seek.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        seek.setThumbTintList(ColorStateList.valueOf(SoftLight.MINT));
        seek.setProgressTintList(ColorStateList.valueOf(SoftLight.MINT));
        seek.setProgressBackgroundTintList(ColorStateList.valueOf(0x609AB6D9));
        seek.setSplitTrack(false);
        row.addView(seek,-1,px(phone?68:42));
        row.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        button(row,index,name,image,title,value);
        if(!phone) row.setOnClickListener(v->{
            row.requestFocusFromTouch();
            Toast.makeText(host,UiLanguage.text(R.string.ui_adjust,"←  →   Изменить значение"),Toast.LENGTH_SHORT).show();
        });
        row.setOnKeyListener((v,key,e)->{
            if(key!=KEYCODE_DPAD_LEFT && key!=KEYCODE_DPAD_RIGHT) return false;
            if(seek.isEnabled() && e.getAction()==KeyEvent.ACTION_DOWN) {
                int next=Math.max(0,Math.min(seek.getMax(),seek.getProgress()+(key==KEYCODE_DPAD_LEFT?-1:1)));
                setDim(next,seek);
            }
            return true;
        });
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){}
            public void onProgressChanged(SeekBar s,int progress,boolean user) {
                if(user) setDim(progress,s);
            }
        });
        card.addView(row,-1,px(phone?142:116));
        return seek;
    }

    private LayerDrawable sliderTrack() {
        GradientDrawable rest=new GradientDrawable();
        rest.setColor(0x609ab6d9);
        rest.setCornerRadius(px(5));
        GradientDrawable fill=new GradientDrawable();
        fill.setColor(SoftLight.MINT);
        fill.setCornerRadius(px(5));
        LayerDrawable layers=new LayerDrawable(new Drawable[]{rest,
                new ClipDrawable(fill,Gravity.START,ClipDrawable.HORIZONTAL)});
        layers.setId(0,android.R.id.background);
        layers.setId(1,android.R.id.progress);
        for(int i=0;i<2;i++){
            layers.setLayerHeight(i,Math.max(2,px(9)));
            layers.setLayerGravity(i,Gravity.FILL_HORIZONTAL|Gravity.CENTER_VERTICAL);
        }
        return layers;
    }

    private void setDim(int progress,SeekBar seek) {
        int percent=WallpaperOptions.LEVELS[progress];
        prefs.edit().putInt(WallpaperOptions.DIM,percent).apply();
        MainActivity.previewWallpaperDim(percent);
        seek.setProgress(progress);
        setValue(DIM,percent+"%");
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int key=e.getKeyCode();
        if(key!=KEYCODE_DPAD_LEFT && key!=KEYCODE_DPAD_RIGHT && key!=KEYCODE_DPAD_UP && key!=KEYCODE_DPAD_DOWN)
            return super.dispatchKeyEvent(e);
        if(e.getAction()!=KeyEvent.ACTION_DOWN) return true;
        int i=0;
        while(i<rows.length && (rows[i]==null || !rows[i].isFocused())) i++;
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
            if(key==KEYCODE_DPAD_DOWN) next=i==ANDROID && rows[AIR].getVisibility()==VISIBLE?AIR:Math.min(IPTV,i+2);
            if(key==KEYCODE_DPAD_LEFT && column==1) next--;
            if(key==KEYCODE_DPAD_RIGHT && column==0) next++;
        }else if(i==IPTV || i==AIR){
            if(rows[AIR].getVisibility()==VISIBLE){
                column=i==AIR?1:0;
                if(key==KEYCODE_DPAD_LEFT) next=IPTV;
                if(key==KEYCODE_DPAD_RIGHT) next=AIR;
            }
            if(key==KEYCODE_DPAD_UP) next=REMOTE+column;
            if(key==KEYCODE_DPAD_DOWN) next=DIM;
        }else if(key==KEYCODE_DPAD_UP) next=column==1 && rows[AIR].getVisibility()==VISIBLE?AIR:IPTV;
        else if(key!=KEYCODE_DPAD_DOWN) return super.dispatchKeyEvent(e);
        if(phone && (next==HDMI || next==SLEEP)) next+=key==KEYCODE_DPAD_DOWN?2:-2;
        if(next!=i) rows[next].requestFocusFromTouch();
        return true;
    }

    private void activate(int index){
        if(phone && index==REMOTE) { host.quickApplications(); return; }
        switch(index){
            case CLOSE:host.closeControls();return;
            case WIFI:case BT:case ANDROID:
                int action=index==WIFI?0:index==BT?1:3;
                if(!ControlCenter.open(host,action,false,host::closeControls)) showUnavailable(index);
                return;
            case SLEEP: host.quickTimers();return;
            case SETTINGS: host.quickSettings();return;
            case AIR: host.quickLiveMenu();return;
            default:
                Class<?> screen=index==IPTV?IptvSettingsActivity.class:
                        index==HDMI?InputSourceActivity.class:
                        index==WALL?WallpaperLibraryActivity.class:
                        index==SCENES?SceneLibraryActivity.class:RemoteButtonsActivity.class;
                try {
                    host.openControlScreen(screen);
                }catch(RuntimeException unavailable){
                    showUnavailable(index);
                    Toast.makeText(host,UiLanguage.text(R.string.ui_unavailable_83,"Раздел недоступен"),Toast.LENGTH_SHORT).show();
                }
        }
    }
}
