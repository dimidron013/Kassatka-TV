package tv.nature.home;

import android.app.Activity;
import android.content.Intent;
import android.graphics.*;
import android.graphics.drawable.BitmapDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.*;
import tv.nature.home.SceneCatalog.Scene;

public class SceneLibraryActivity extends LocalizedActivity {
    static final String STORAGE="tv.nature.home.extra.STORAGE";
    private static WeakReference<SceneLibraryActivity> current=new WeakReference<>(null);
    private final ExecutorService catalogWorker=Executors.newSingleThreadExecutor();
    private final ExecutorService videoWorker=Executors.newSingleThreadExecutor();
    private final Map<String,Bitmap> images=new HashMap<>();
    private final Map<String,List<ImageView>> thumbs=new HashMap<>();
    private static final int THUMB_COUNT=24;
    private final List<Scene> sceneRows=new ArrayList<>();
    private final Set<String> wantedThumbs=new HashSet<>();
    private int thumbStart=-1;
    private int firstSceneRow;
    private volatile int windowVersion;
    private final Map<String,Scene> installed=new LinkedHashMap<>();
    private long freeable;
    private final Handler previewUi=new Handler(Looper.getMainLooper());
    private String heroKey;
    private boolean visible;
    private final Runnable decodeHero=this::decodeSelected;
    private SceneStore store;
    private List<Scene> online=new ArrayList<>();
    private SceneTransfer feed, transfer;
    private Scene active;
    private LinearLayout rows,roles;
    private ProgressBar progress;
    private ScrollView scroll;
    private ImageView hero;
    private TileSurface poster;
    private TextView percent;
    private LinearLayout breakdown, meter;
    private TextView occupied, retained, reclaimable;
    private TextView title, info, message, space, heading;
    private View lastFocus;
    private boolean details,confirm,refreshing;
    private boolean storage,confirmBulk,cleaning;
    private final Set<String> newIds=new HashSet<>();

    SceneTransfer newTransfer() { return new SceneTransfer(this); }

    static boolean closeForTimer() {
        SceneLibraryActivity a=current.get();
        if (a==null || a.isFinishing()) return false;
        MainActivity.setTimerOverlayPending(true);
        a.finish();
        MainActivity.closeSettingsForTimer();
        WallpaperLibraryActivity.closeForTimer();
        return true;
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        store=new SceneStore(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        LinearLayout root=new LinearLayout(this);
        root.setBackgroundColor(0x70030B17);
        root.setPadding(dp(32),dp(26),dp(32),dp(26));
        LinearLayout left=panel(), right=panel();
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);
        lp.rightMargin=dp(16);
        root.addView(left,lp);
        root.addView(right,new LinearLayout.LayoutParams(0,-1,1));
        title=label("",23,true);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(title);
        int heightDp=getResources().getConfiguration().screenHeightDp;
        if (heightDp<450) {
            root.setPadding(dp(22),dp(10),dp(22),dp(10));
            left.setPadding(dp(14),dp(10),dp(14),dp(10));
        }
        hero=new ImageView(this) {
            @Override protected void onMeasure(int width,int height) {
                int w=MeasureSpec.getSize(width);
                int max=dp(Math.max(72,heightDp-(heightDp<450?225:255)));
                int h=Math.min(max,Math.min(MeasureSpec.getSize(height),w*9/16));
                super.onMeasure(width,MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY));
            }
        };
        hero.setScaleType(ImageView.ScaleType.FIT_CENTER);
        poster=new TileSurface(this,dp(11),SoftLight.plate(this,SoftLight.INK,11));
        poster.addView(hero,new FrameLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams picture=new LinearLayout.LayoutParams(-1,-2);
        picture.setMargins(0,dp(14),0,dp(12));
        left.addView(poster,picture);
        breakdown=new LinearLayout(this);
        breakdown.setOrientation(LinearLayout.VERTICAL);
        breakdown.setPadding(0,dp(22),0,dp(18));
        occupied=label("",31,true);
        breakdown.addView(occupied);
        meter=new LinearLayout(this);
        LinearLayout.LayoutParams bar=new LinearLayout.LayoutParams(-1,dp(8));
        bar.setMargins(0,dp(14),0,dp(14));
        breakdown.addView(meter,bar);
        retained=label("",16,true);
        retained.setTextColor(SoftLight.MINT);
        reclaimable=label("",16,true);
        reclaimable.setPadding(0,dp(8),0,0);
        breakdown.addView(retained);
        breakdown.addView(reclaimable);
        breakdown.setVisibility(View.GONE);
        left.addView(breakdown);
        info=label("",15,false);
        info.setMaxLines(2);
        left.addView(info);
        roles=new LinearLayout(this);
        roles.setPadding(0,dp(6),0,dp(8));
        roles.setVisibility(View.GONE);
        badge(R.string.ui_wallpaper,R.drawable.soft_home);
        badge(R.string.ui_screensaver,R.drawable.soft_moon);
        badge(R.string.ui_alarm,R.drawable.soft_clock);
        left.addView(roles);
        message=label("",15,true);
        message.setLines(2);
        message.setTextColor(SoftLight.SOFT);
        left.addView(message);
        space=label("",13,false);
        left.addView(new View(this),new LinearLayout.LayoutParams(-1,0,1));
        left.addView(space);
        heading=label(UiLanguage.text(R.string.ui_screensavers,"Заставки"),25,true);
        LinearLayout header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        percent=label("",19,true);
        percent.setTextColor(SoftLight.MINT);
        percent.setFontFeatureSettings("tnum");
        header.addView(percent);
        right.addView(header);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(false);
        progress.setMax(100);
        progress.setBackground(SoftLight.plate(this,0x33496888,3));
        progress.setProgressDrawable(new android.graphics.drawable.ClipDrawable(
                SoftLight.plate(this,SoftLight.MINT,3),Gravity.START,android.graphics.drawable.ClipDrawable.HORIZONTAL));
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams track=new LinearLayout.LayoutParams(-1,dp(5));
        track.topMargin=dp(12);
        right.addView(progress,track);
        scroll=new MenuScrollView(this);
        scroll.setFocusable(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->updateThumbs());
        rows=new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(dp(3),dp(12),dp(3),dp(5));
        scroll.addView(rows);
        right.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        heading.setText(getIntent().getBooleanExtra(STORAGE,false)?R.string.ui_downloads:R.string.ui_screensaver_catalog);
        message.setText(R.string.ui_checking_catalog);
        videoWorker.execute(()->{
            List<Scene> cached=new ArrayList<>();
            try { cached.addAll(SceneCatalog.parse(store.prefs.getString("catalog",""))); }
            catch (IOException ignored) { }
            readStorage(()->{
                online=cached;
                if (getIntent().getBooleanExtra(STORAGE,false)) storage(null);
                else {
                    list(null);
                    refresh();
                }
            });
        });
    }

    private LinearLayout panel() {
        LinearLayout v=new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding(dp(20),dp(19),dp(20),dp(18));
        v.setBackgroundResource(R.drawable.bg_glass_card);
        return v;
    }
    private int dp(int n) {return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView label(String name,int size,boolean bold) {
        TextView t=new TextView(this);
        t.setText(name);
        t.setTextSize(size);
        t.setTextColor(bold?Color.WHITE:0xFFD4E3F3);
        SoftLight.type(t,bold?650:500);
        return t;
    }
    private String size(long n) {
        return android.text.format.Formatter.formatFileSize(this,n);
    }
    long usableBytes() { return getFilesDir().getUsableSpace(); }

    // Serialized on videoWorker with file writes. Navigation reuses the last complete snapshot.
    private void readStorage(Runnable ready) {
        List<Scene> files=store.local();
        long free=usableBytes();
        runOnUiThread(()->{
            if (isFinishing() || isDestroyed()) return;
            installed.clear();
            for (Scene s:files) installed.put(s.id,s);
            space.setText(getString(R.string.scene_storage_summary,size(total(files)),size(free)));
            ready.run();
        });
    }

    private boolean downloaded(Scene s) {
        Scene local=installed.get(s.id);
        return local!=null && local.sha.equals(s.sha) && local.bytes==s.bytes;
    }

    private void image(ImageView target,Scene s) {
        Bitmap bitmap=images.get(s.previewSha);
        if (bitmap!=null) target.setImageDrawable(new BitmapDrawable(getResources(),bitmap));
        else target.setImageResource(R.drawable.soft_scene);
    }

    // Keep at most 24 decoded 160x90 thumbnails, including the references held by row views.
    // The compressed previews on disk are shared with the home wallpaper.
    private void updateThumbs() {
        if (!visible || sceneRows.isEmpty() || isFinishing() || isDestroyed()
                || rows.getChildCount()<firstSceneRow+sceneRows.size()) return;
        // A long title or a translated size can wrap. Follow the measured rows.
        int top=scroll.getScrollY(), low=0, high=sceneRows.size();
        while (top>0 && low<high) {
            int mid=(low+high)>>>1;
            if (rows.getChildAt(firstSceneRow+mid).getBottom()<=top) low=mid+1;
            else high=mid;
        }
        int first=Math.max(0,low-6);
        int start=Math.min(first,Math.max(0,sceneRows.size()-THUMB_COUNT));
        if (start==thumbStart) return;
        thumbStart=start;
        wantedThumbs.clear();
        List<Scene> missing=new ArrayList<>();
        for (int i=start;i<Math.min(start+THUMB_COUNT,sceneRows.size());i++) {
            Scene s=sceneRows.get(i);
            if (wantedThumbs.add(s.previewSha) && !images.containsKey(s.previewSha)) missing.add(s);
        }
        for (String key:new ArrayList<>(images.keySet())) {
            if (wantedThumbs.contains(key)) continue;
            images.remove(key);
            List<ImageView> targets=thumbs.get(key);
            if (targets!=null) for (ImageView t:targets) t.setImageResource(R.drawable.soft_scene);
        }
        int version=++windowVersion;
        if (missing.isEmpty()) return;
        SceneTransfer cache=newTransfer();
        videoWorker.execute(()->{
            for (Scene s:missing) {
                if (version!=windowVersion) return;
                try {
                    Bitmap bitmap=cache.preview(s,false,160);
                    if (bitmap!=null) runOnUiThread(()->bindThumb(s,bitmap));
                } catch (IOException ignored) { /* A missing poster does not disable offline playback. */ }
            }
        });
    }

    private void bindThumb(Scene s,Bitmap bitmap) {
        if (!visible || isFinishing() || isDestroyed() || !wantedThumbs.contains(s.previewSha)
                || images.containsKey(s.previewSha)) return;
        images.put(s.previewSha,bitmap);
        List<ImageView> targets=thumbs.get(s.previewSha);
        if (targets!=null) for (ImageView t:targets) image(t,s);
        if (active!=null && active.previewSha.equals(s.previewSha)) showSelected();
    }

    private void clearHero() {
        previewUi.removeCallbacks(decodeHero);
        heroKey=null;
        hero.setImageDrawable(null);
    }

    private void showSelected() {
        if (!visible || active==null || poster.getVisibility()!=View.VISIBLE
                || active.previewSha.equals(heroKey)) return;
        clearHero();
        image(hero,active);
        previewUi.postDelayed(decodeHero,90);
    }

    // Let fast D-pad movement settle. Only the current selection needs a large bitmap.
    private void decodeSelected() {
        Scene scene=active;
        if (!visible || scene==null || isFinishing()) return;
        SceneTransfer cache=newTransfer();
        videoWorker.execute(()->{
            Bitmap result=null;
            try { result=cache.preview(scene,false,640); }
            catch (IOException ignored) { /* Keep the thumbnail if Android evicted the file. */ }
            boolean fallback=result==null && SceneStore.DEFAULT.equals(scene.id);
            if (fallback) {
                BitmapFactory.Options options=new BitmapFactory.Options();
                options.inSampleSize=4;
                result=BitmapFactory.decodeResource(getResources(),R.drawable.rivendell_poster,options);
            }
            Bitmap bitmap=result;
            if (bitmap==null) return;
            previewUi.post(()->{
                if (!visible || isFinishing() || isDestroyed() || active==null
                        || !active.previewSha.equals(scene.previewSha) || poster.getVisibility()!=View.VISIBLE
                        || (fallback && images.containsKey(scene.previewSha))) return;
                hero.setImageDrawable(new BitmapDrawable(getResources(),bitmap));
                if (!fallback) heroKey=scene.previewSha;
            });
        });
    }
    private void select(Scene s) {
        breakdown.setVisibility(View.GONE);
        if (active!=s && !details && !refreshing) message.setText("");
        poster.setVisibility(View.VISIBLE);
        active=s;
        title.setText(s.displayTitle());
        showSelected();
        int selected=assignments(s);
        roles.setVisibility(selected==0 ? View.GONE : View.VISIBLE);
        for (int i=0;i<roles.getChildCount();i++)
            roles.getChildAt(i).setVisibility((selected & (1<<i))!=0 ? View.VISIBLE : View.GONE);
        String status=selected!=0 || transfer!=null ? "" : getString(downloaded(s)?R.string.ui_downloaded_to_tv:R.string.ui_available_to_download);
        info.setText(getString(R.string.scene_details_summary,
                String.format(Locale.ROOT,"%d:%02d",s.seconds/60,s.seconds%60),size(s.bytes),
                getString(s.audio?R.string.ui_with_sound:R.string.ui_muted),status).trim());
    }

    private static final int HOME=1, IDLE=2, ALARM=4;

    private int assignments(Scene scene) {
        if (!downloaded(scene)) return 0;
        android.content.SharedPreferences prefs=getSharedPreferences("MainActivity",MODE_PRIVATE);
        int selected=0;
        if (prefs.getInt("wallpaper_index",0)==6 && !prefs.getBoolean("auto_weather_wallpaper",false)
                && scene.id.equals(store.selected(SceneStore.HOME))) selected|=HOME;
        if (scene.id.equals(store.selected(SceneStore.IDLE)) && store.mode()==0) selected|=IDLE;
        if (scene.id.equals(store.selected(SceneStore.WAKE))) selected|=ALARM;
        return selected;
    }

    private void badge(int text,int icon) {
        boolean narrow=getResources().getConfiguration().screenWidthDp<830;
        int pad=dp(narrow?4:9);
        TextView chip=label(getString(text),13,true);
        chip.setSingleLine();
        chip.setGravity(Gravity.CENTER);
        chip.setTextColor(SoftLight.MINT);
        chip.setBackground(SoftLight.plate(this,0x2089e7da,8));
        chip.setPadding(pad,0,pad,0);
        android.graphics.drawable.Drawable art=getDrawable(icon).mutate();
        art.setTint(SoftLight.MINT);
        art.setBounds(0,0,dp(16),dp(16));
        chip.setCompoundDrawablesRelative(art,null,null,null);
        chip.setCompoundDrawablePadding(dp(narrow?2:5));
        chip.setAutoSizeTextTypeUniformWithConfiguration(10,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        LinearLayout.LayoutParams box=new LinearLayout.LayoutParams(-2,dp(28));
        box.setMarginEnd(dp(narrow?3:6));
        roles.addView(chip,box);
    }

    private int pageDepth=-1;
    private void clear(String caption) {
        int depth=confirm || confirmBulk ? 2 : details ? 1 : 0;
        if (pageDepth>=0 && depth!=pageDepth) {
            if (depth==2) TvMotion.pop(scroll);
            else TvMotion.slide(scroll,depth<pageDepth);
        }
        pageDepth=depth;
        percent.setText("");
        percent.setContentDescription(null);
        progress.setVisibility(View.GONE);
        if (!details) roles.setVisibility(View.GONE);
        breakdown.setVisibility(View.GONE);
        message.setText("");
        poster.setVisibility(View.VISIBLE);
        heading.setText(caption);
        heading.setCompoundDrawablesRelative(null,null,null,null);
        rows.removeAllViews();
        thumbs.clear();
        sceneRows.clear();
        thumbStart=-1;
        scroll.scrollTo(0,0);
    }
    private LinearLayout backRow(Runnable action) {
        return row(getString(R.string.ui_back),null,null,action);
    }

    private View deleteRow(String caption,String value,Runnable action) {
        LinearLayout row=row(caption,value,null,action);
        ServiceUi.destructive((TextView)row.getChildAt(0));
        return row;
    }

    private LinearLayout row(String caption,String value,Scene scene,Runnable action) {
        LinearLayout r=scene==null?new SoftLight.Pair(this):new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(12),dp(6),dp(12),dp(6));
        r.setBackground(scene==null ? SoftLight.row(this,SoftLight.FOCUS) : SoftLight.posterRow(this));
        r.setDefaultFocusHighlightEnabled(false);
        r.setFocusable(true);
        r.setFocusableInTouchMode(true);
        r.setOnFocusChangeListener((v,focus)->{
            if (focus && scene!=null) select(scene);
            else if (focus && storage && !details && !confirmBulk) storageSummary();
        });
        r.setOnClickListener(v -> { if (!cleaning) action.run(); });
        LinearLayout labels=r;
        if (scene!=null) {
            if (sceneRows.isEmpty()) firstSceneRow=rows.getChildCount();
            sceneRows.add(scene);
            ImageView thumb=new ImageView(this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            TileSurface tile=new TileSurface(this,dp(6),SoftLight.plate(this,SoftLight.INK,6));
            tile.addView(thumb,new FrameLayout.LayoutParams(-1,-1));
            image(thumb,scene);
            thumbs.computeIfAbsent(scene.previewSha,key->new ArrayList<>()).add(thumb);
            LinearLayout.LayoutParams thumbBox=new LinearLayout.LayoutParams(dp(96),dp(54));
            thumbBox.rightMargin=dp(12);
            r.addView(tile,thumbBox);
            labels=new SoftLight.Pair(this);
            labels.setDuplicateParentStateEnabled(true);
            r.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        }
        TextView name=label(caption,15,true);
        SoftLight.child(name,false);
        if (scene!=null) {
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
        }
        labels.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        if (value==null) {
            name.setGravity(Gravity.CENTER);
        } else {
            TextView status=label(value,13,false);
            SoftLight.child(status,true);
            status.setPadding(dp(5),0,0,0);
            if (scene!=null && assignments(scene)!=0) {
                status.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.soft_check,0,0,0);
                status.setCompoundDrawablePadding(dp(5));
                status.setCompoundDrawableTintList(SoftLight.colors(SoftLight.MINT,0xff155655,SoftLight.FOCUS));
            }
            labels.addView(status);
        }
        r.setMinimumHeight(dp(scene==null?44:74));
        LinearLayout.LayoutParams box=new LinearLayout.LayoutParams(-1,-2);
        box.bottomMargin=dp(7);
        rows.addView(r,box);
        return r;
    }
    private void focus(View target) {
        if (target!=null) target.requestFocus();
    }

    private void list(String wanted) {
        storage=false;
        details=confirm=false;
        clear(UiLanguage.text(R.string.ui_screensaver_catalog,"Каталог заставок"));
        Map<String,Scene> all=new LinkedHashMap<>();
        for (Scene s:online) all.put(s.id,s);
        for (Scene s:installed.values()) all.putIfAbsent(s.id,s);
        newIds.addAll(SceneNews.unread(store.prefs));
        SceneNews.seen(store.prefs,all.keySet());
        View initial=null;
        active=null;
        for (Scene s:all.values()) {
            String state=downloaded(s)?UiLanguage.text(R.string.ui_on_tv,"На ТВ"):installed.containsKey(s.id)?UiLanguage.text(R.string.ui_update,"Обновить"):
                    (newIds.contains(s.id)?(UiLanguage.text(R.string.ui_new,"Новинка ·") + " "):"")+size(s.bytes);
            View v=row(s.displayTitle(),state,s,()->actions(s));
            v.setTag(s.id);
            if (initial==null || s.id.equals(wanted)) {initial=v; active=s;}
        }
        if (active!=null) select(active);
        else {
            title.setText(UiLanguage.text(R.string.ui_screensavers,"Заставки"));
            info.setText(UiLanguage.text(R.string.ui_downloaded_videos_work_offline,"Скачанные ролики работают без интернета"));
            clearHero();
            hero.setImageResource(R.drawable.soft_scene);
        }
        View memory=row(UiLanguage.text(R.string.ui_screensaver_storage,"Память заставок"),"",null,()->storage(null));
        View reload=row(UiLanguage.text(R.string.ui_refresh_catalog,"Обновить каталог"),"↻",null,this::refresh);
        View back=backRow(this::finish);
        focus("@back".equals(wanted)?back:"@memory".equals(wanted)?memory:
                "@refresh".equals(wanted)||initial==null?reload:initial);
        updateThumbs();
    }

    private static long total(Collection<Scene> scenes) {
        long n=0;
        for (Scene s:scenes) n+=s.bytes;
        return n;
    }

    private void segment(long bytes,int color) {
        if (bytes<=0) return;
        View part=new View(this);
        part.setBackgroundColor(color);
        meter.addView(part,new LinearLayout.LayoutParams(0,-1,(float)bytes));
    }

    private void storageSummary() {
        roles.setVisibility(View.GONE);
        active=null;
        clearHero();
        poster.setVisibility(View.GONE);
        title.setText(UiLanguage.text(R.string.ui_screensaver_storage,"Память заставок"));
        Collection<Scene> files=installed.values();
        long used=total(files);
        occupied.setText(size(used));
        meter.removeAllViews();
        segment(used-freeable,retained.getCurrentTextColor());
        segment(freeable,reclaimable.getCurrentTextColor());
        meter.setBackgroundColor(0x33496888);
        retained.setText(getString(R.string.scene_retained,size(used-freeable)));
        reclaimable.setText(getString(R.string.scene_reclaimable,size(freeable)));
        breakdown.setVisibility(View.VISIBLE);
        info.setText(files.isEmpty()?UiLanguage.text(R.string.ui_download_a_video_from_the,"Скачайте видео в каталоге заставок."):
                UiLanguage.text(R.string.ui_keep_rivendell_selected_videos_current,"Сохраним Ривенделл, выбранные ролики, текущий погодный фон и активную автосмену."));
        message.setText("");
    }

    private void storage(String wanted) {
        storage=true;
        details=confirm=confirmBulk=false;
        clear(UiLanguage.text(R.string.ui_downloads,"Скачанные заставки"));
        freeable=total(store.removable(installed.values()));
        storageSummary();
        View target=deleteRow(UiLanguage.text(R.string.ui_clear_unused_videos,"Очистить неиспользуемые"),size(freeable),this::askClear);
        for (Scene s:installed.values()) {
            View item=row(s.displayTitle(),size(s.bytes),s,()->actions(s));
            if (s.id.equals(wanted)) target=item;
        }
        backRow(this::leaveStorage);
        focus(target);
        updateThumbs();
    }

    private void leaveStorage() {
        if (getIntent().getBooleanExtra(STORAGE,false)) finish();
        else list("@memory");
    }

    private void askClear() {
        List<Scene> approved=store.removable(installed.values());
        if (approved.isEmpty()) {
            message.setText(UiLanguage.text(R.string.ui_no_unused_screensavers,"Нет неиспользуемых заставок."));
            return;
        }
        confirmBulk=true;
        clear(UiLanguage.text(R.string.ui_clear_storage,"Очистить память?"));
        ServiceUi.icon(heading,R.drawable.service_warning,SoftLight.GOLD,24);
        poster.setVisibility(View.GONE);
        title.setText(UiLanguage.text(R.string.ui_free_up_space,"Очистка памяти"));
        info.setText(UiLanguage.text(R.string.ui_only_videos_listed_on_the,"Удалим только ролики из списка справа. Их можно снова скачать из каталога."));
        breakdown.setVisibility(View.VISIBLE);
        LinearLayout cancel=row(UiLanguage.text(R.string.ui_cancel,"Отмена"),"",null,()->storage(null));
        SoftLight.leading((TextView)cancel.getChildAt(0),R.drawable.quick_close);
        focus(cancel);
        for (Scene s:approved) {
            SoftLight.Pair line=new SoftLight.Pair(this);
            line.setPadding(dp(12),dp(7),dp(12),dp(7));
            if (rows.getChildCount()%2==1) line.setBackground(SoftLight.plate(this,0x681e364c,9));
            TextView bytes=label(size(s.bytes),14,false);
            bytes.setTextColor(SoftLight.SOFT);
            bytes.setGravity(Gravity.END);
            bytes.setPadding(dp(10),0,0,0);
            line.addView(label(s.displayTitle(),14,false),new LinearLayout.LayoutParams(0,-2,1));
            line.addView(bytes,-2,-2);
            rows.addView(line);
        }
        deleteRow(UiLanguage.text(R.string.ui_remove_from_tv,"Удалить с ТВ"),size(total(approved)),()->{
            if (cleaning) return;
            cleaning=true;
            clear(UiLanguage.text(R.string.ui_cleaning,"Очистка…"));
            poster.setVisibility(View.GONE);
            videoWorker.execute(()->{
                long freed=store.clearUnused(approved);
                readStorage(()->{
                    cleaning=false;
                    storage(null);
                    message.setText(getString(freed==total(approved)
                            ?R.string.scene_freed:R.string.scene_partial,size(freed)));
                });
            });
        });
    }

    private void returnToList(String id) {
        if (storage) storage(id); else list(id);
    }

    private void refresh() {
        if (refreshing) return;
        refreshing=true;
        message.setText(UiLanguage.text(R.string.ui_checking_catalog,"Проверяем каталог…"));
        SceneTransfer request=newTransfer();
        if (feed!=null) feed.cancelled=true;
        feed=request;
        catalogWorker.execute(()->{
            List<Scene> fetched=null;
            try { fetched=request.catalog(); }
            catch (Exception e) { DiagnosticLog.add(this,"Scene catalog "+e.getClass().getSimpleName()); }
            List<Scene> fresh=fetched;
            runOnUiThread(()->{
                if (isFinishing() || isDestroyed() || request!=feed) return;
                refreshing=false;
                if (fresh!=null) online=fresh;
                if (!details && !storage) {
                    View focused=rows.findFocus();
                    String wanted=active==null?null:active.id;
                    if (focused==rows.getChildAt(rows.getChildCount()-1)) wanted="@back";
                    else if (focused==rows.getChildAt(rows.getChildCount()-3)) wanted="@memory";
                    else if (focused==rows.getChildAt(rows.getChildCount()-2) && active!=null) wanted="@refresh";
                    list(wanted);
                    message.setText(fresh==null?UiLanguage.text(R.string.ui_network_or_catalog_unavailable_try,"Сеть или каталог недоступны. Можно повторить."):online.isEmpty()
                            ?UiLanguage.text(R.string.ui_no_new_videos,"Новых роликов в каталоге нет"):UiLanguage.text(R.string.ui_ok_for_actions,"OK — открыть действия"));
                }
            });
            if (fresh!=null) loadPreviews(request,fresh);
        });
    }

    private void loadPreviews(SceneTransfer request,List<Scene> scenes) {
        for (Scene s : scenes) {
            if (request.cancelled) return;
            if (SceneTransfer.previewFile(this,s).isFile()) continue;
            try {
                Bitmap b=request.preview(s,true,160);
                if (b==null) continue;
                runOnUiThread(()->{
                    if (request==feed) bindThumb(s,b);
                });
            } catch (Exception ignored) { /* A missing poster does not disable offline playback. */ }
        }
    }

    private void actions(Scene s) {
        details=true;
        confirm=false;
        clear(UiLanguage.text(R.string.ui_actions,"Действия"));
        select(s);
        message.setText("");
        Scene local=installed.get(s.id);
        if (!downloaded(s)) {
            row(local==null?UiLanguage.text(R.string.ui_download,"Скачать"):UiLanguage.text(R.string.ui_update_video,"Обновить видео"),size(s.bytes),null,()->download(s,false));
            if (local==null) row(UiLanguage.text(R.string.ui_download_and_watch,"Скачать и посмотреть"),size(s.bytes),null,()->download(s,true));
        }
        if (local!=null) {
            row(UiLanguage.text(R.string.ui_preview,"Предпросмотр"),local.audio?ScreenSaverPrefs.volume(this)+"%":UiLanguage.text(R.string.ui_muted,"Без звука"),null,()->play(local));
            row(UiLanguage.text(R.string.ui_set_as_wallpaper,"Установить как фон"),"",null,()->assign(local,SceneStore.HOME));
            row(UiLanguage.text(R.string.ui_set_as_screensaver,"Использовать как заставку"),"",null,()->assign(local,SceneStore.IDLE));
            if (local.audio) row(UiLanguage.text(R.string.ui_set_as_alarm,"Для будильника"),"",null,()->assign(local,SceneStore.WAKE));
            row(UiLanguage.text(R.string.ui_include_in_rotation,"Включить в автосмену"),store.included(local)?UiLanguage.text(R.string.ui_yes,"Да"):UiLanguage.text(R.string.ui_no,"Нет"),null,()->{
                store.prefs.edit().putBoolean("exclude."+local.id,store.included(local)).apply();
                actions(s);
                focus(rows.getChildAt(rows.getChildCount()-3));
            });
            deleteRow(UiLanguage.text(R.string.ui_remove_from_tv,"Удалить с ТВ"),size(local.bytes),()->remove(s,local));
        }
        backRow(()->returnToList(s.id));
        focus(rows.getChildAt(0));
    }
    private void assign(Scene s,String role) {
        cleaning=true;
        videoWorker.execute(()->{
            boolean assigned=store.assign(role,s);
            if (assigned && SceneStore.HOME.equals(role)) runOnUiThread(MainActivity::wallpaperSelectionChanged);
            if (!assigned) {
                readStorage(()->{cleaning=false;returnToList(s.id);});
                return;
            }
            runOnUiThread(()->{
                if (isFinishing() || isDestroyed()) return;
                cleaning=false;
                showAssignment(role);
            });
        });
    }
    private void showAssignment(String role) {
        select(active);
        message.setText(SceneStore.HOME.equals(role)?UiLanguage.text(R.string.ui_wallpaper_selected_weather_scenes_off,"Фон выбран. Погодный пейзаж выключен.")
                :SceneStore.IDLE.equals(role)?(ScreenSaverPrefs.minutes(this)==0?
                UiLanguage.text(R.string.ui_set_the_idle_time_in,"Выбрано. Задайте время простоя в настройках заставки."):UiLanguage.text(R.string.ui_selected_for_idle_playback,"Выбрано для показа при бездействии."))
                :UiLanguage.text(R.string.ui_alarm_selected_set_time_and,"Выбрано для будильника. Время и звук задаются в таймерах."));
    }
    private void remove(Scene listed,Scene local) {
        confirm=true;
        clear(UiLanguage.text(R.string.ui_remove_from_tv_223,"Удалить с телевизора?"));
        message.setText(UiLanguage.text(R.string.ui_selected_video_will_be_replaced,"Если ролик выбран, его заменит Ривенделл или статичный пейзаж."));
        ServiceUi.icon(heading,R.drawable.service_warning,SoftLight.GOLD,24);
        LinearLayout no=row(UiLanguage.text(R.string.ui_keep,"Оставить"),"",null,()->actions(listed));
        SoftLight.leading((TextView)no.getChildAt(0),R.drawable.quick_close);
        deleteRow(UiLanguage.text(R.string.ui_delete,"Удалить"),size(local.bytes),()->{
            cleaning=true;
            videoWorker.execute(()->{
                boolean currentBackground=local.id.equals(store.selected(SceneStore.HOME));
                boolean ok=store.remove(local);
                if (ok && currentBackground) runOnUiThread(MainActivity::wallpaperSelectionChanged);
                readStorage(()->{
                    cleaning=false;
                    returnToList(local.id);
                    message.setText(ok?R.string.ui_video_removed:R.string.ui_cannot_delete_video);
                });
            });
        });
        focus(no);
    }
    private void download(Scene s,boolean preview) {
        if (transfer!=null) return;
        SceneTransfer job=newTransfer();
        transfer=job;
        clear(UiLanguage.text(R.string.ui_downloading,"Загрузка"));
        select(s);
        progress.setProgress(0);
        progress.setVisibility(View.VISIBLE);
        message.setText(UiLanguage.text(R.string.ui_connecting,"Подключаемся…"));
        focus(row(UiLanguage.text(R.string.ui_cancel_download,"Отменить загрузку"),"",null,this::cancel));
        videoWorker.execute(()->{
            String problem=null;
            try {
                job.download(s,p->runOnUiThread(()->{
                    if (transfer!=job) return;
                    progress.setProgress(p);
                    String value=getString(R.string.ui_percent_value,p);
                    percent.setText(value);
                    percent.setContentDescription(getString(R.string.ui_downloading_233)+" "+value);
                    message.setText(p==100?UiLanguage.text(R.string.ui_verifying_video,"Проверяем видео…"):"");
                }));
            } catch (Exception e) {
                problem=e instanceof SceneTransfer.Problem?e.getMessage():UiLanguage.text(R.string.ui_download_failed_try_again,"Не удалось скачать видео. Повторите попытку.");
                if (!job.cancelled) DiagnosticLog.add(this,"Scene download "+e.getClass().getSimpleName());
            }
            String error=problem;
            readStorage(()->{
                if (job!=transfer) return;
                transfer=null;
                actions(s);
                if (error!=null) message.setText(error);
                if (preview && error==null && hasWindowFocus()) play(s);
            });
        });
    }
    private void cancel() {
        if (transfer==null) return;
        transfer.cancelled=true;
        transfer=null;
        actions(active);
        message.setText(UiLanguage.text(R.string.ui_download_canceled,"Загрузка отменена"));
    }
    private void play(Scene s) {
        lastFocus=rows.findFocus();
        startActivity(new Intent(this,WakeVideoActivity.class)
                .putExtra(WakeVideoActivity.EXTRA_PREVIEW,s.id)
                .putExtra("wake_video_volume",ScreenSaverPrefs.volume(this)));
    }
    @Override protected void onStart() {
        super.onStart();
        visible=true;
        updateThumbs();
        showSelected();
        current=new WeakReference<>(this);
        MainActivity.setSceneLibraryVisible(true);
    }
    @Override protected void onStop() {
        visible=false;
        clearHero();
        windowVersion++;
        thumbStart=-1;
        for (String key:images.keySet()) {
            List<ImageView> targets=thumbs.get(key);
            if (targets!=null) for (ImageView thumb:targets)
                thumb.setImageResource(R.drawable.soft_scene);
        }
        images.clear();
        if (current.get()==this) {
            current.clear();
            MainActivity.setSceneLibraryVisible(false);
        }
        super.onStop();
    }
    @Override protected void onResume() {
        super.onResume();
        if (lastFocus!=null) {focus(lastFocus);lastFocus=null;}
    }
    @Override public void onBackPressed() {
        if (cleaning) return;
        if (transfer!=null) cancel();
        else if (confirmBulk) storage(null);
        else if (confirm) actions(active);
        else if (details) returnToList(active.id);
        else if (storage) leaveStorage();
        else finish();
    }
    @Override protected void onDestroy() {
        if (current.get()==this) current.clear();
        if (feed!=null) feed.cancelled=true;
        if (transfer!=null) transfer.cancelled=true;
        feed=null;
        transfer=null;
        catalogWorker.shutdownNow();
        videoWorker.shutdownNow();
        previewUi.removeCallbacksAndMessages(null);
        for (List<ImageView> targets:thumbs.values())
            for (ImageView thumb:targets) thumb.setImageDrawable(null);
        thumbs.clear();
        images.clear();
        super.onDestroy();
    }
}
