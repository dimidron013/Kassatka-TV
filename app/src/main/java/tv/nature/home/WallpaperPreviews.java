package tv.nature.home;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.BitmapDrawable;
import android.media.MediaMetadataRetriever;
import android.os.*;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.*;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.concurrent.ThreadPoolExecutor;

/** Local stills only. Moving focus must never change playback or wallpaper preferences. */
final class WallpaperPreviews {
    private static final int[] ART={R.drawable.nature_1,R.drawable.nature_2,R.drawable.nature_3,
            R.drawable.tenet_inspired_camp,R.drawable.ocean_sunset,0,R.drawable.rivendell_poster};
    private final Context app;
    private final SceneCatalog.Scene home;
    private final int applied;
    private final ThreadPoolExecutor worker=IdleWorkers.pool(1);
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ArrayList<Sample> samples=new ArrayList<>();
    private final int width;
    private LinearLayout card;
    private ImageView image;
    private TextView title,caption;
    private Sample current;
    private ScrollView viewport;
    private volatile int generation;
    private boolean active;
    private final Runnable loadCurrent=this::loadLarge;

    WallpaperPreviews(FrameLayout root,SceneCatalog.Scene home,int applied,int panelEnd) {
        Context c=root.getContext();
        app=c.getApplicationContext();
        this.home=home;
        this.applied=applied;
        int available=c.getResources().getConfiguration().screenWidthDp-panelEnd-52;
        int height=c.getResources().getConfiguration().screenHeightDp;
        width=dp(Math.min(Math.min(available,480),(height-150)*16/9));
        if (width<dp(180)) return;
        card=new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(SoftLight.plate(c,0xec091624,16));
        int gap=dp(6);
        card.setPadding(gap,gap,gap,dp(14));
        TileSurface photo=new TileSurface(c,dp(11),SoftLight.plate(c,0xff15293b,11));
        image=new ImageView(c);
        photo.addView(image,new FrameLayout.LayoutParams(-1,-1));
        card.addView(photo,new LinearLayout.LayoutParams(width,width*9/16));
        title=new TextView(c);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextSize(21);
        SoftLight.type(title,700);
        title.setTextColor(SoftLight.TEXT);
        title.setPadding(dp(12),dp(10),dp(12),0);
        card.addView(title);
        caption=new TextView(c);
        caption.setGravity(Gravity.CENTER_VERTICAL);
        caption.setCompoundDrawablePadding(dp(7));
        caption.setPadding(dp(12),dp(3),dp(12),0);
        caption.setTextSize(14);
        SoftLight.type(caption,600);
        card.addView(caption);
        FrameLayout.LayoutParams box=new FrameLayout.LayoutParams(width+2*gap,-2,Gravity.CENTER_VERTICAL|Gravity.END);
        box.setMarginEnd(dp(28)+(dp(available)-width)/2);
        root.addView(card,box);
    }

    private int dp(int n) { return Math.round(n*app.getResources().getDisplayMetrics().density); }

    private final class Sample {
        final int index;
        final WallpaperLibrary.Entry entry;
        final TextView label;
        final int icon;
        volatile boolean visible;

        Sample(LinearLayout row,int index,WallpaperLibrary.Entry entry) {
            this.index=index;
            this.entry=entry;
            label=(TextView)row.getChildAt(0);
            label.setMaxLines(2);
            label.setEllipsize(TextUtils.TruncateAt.END);
            icon=(entry!=null ? entry.video : index==ART.length-1 && home!=null)
                    ? R.drawable.quick_play : R.drawable.quick_pic;
            label.setCompoundDrawablePadding(dp(12));
            thumb(null);
            if (index==applied) {
                TextView check=(TextView)row.getChildAt(1);
                check.setContentDescription(row.getContext().getString(R.string.ui_on_home));
                check.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.soft_check,0,0,0);
                check.setCompoundDrawableTintList(SoftLight.colors(SoftLight.MINT,0xff155655,SoftLight.FOCUS));
            }
            row.setMinimumHeight(dp(56));
            row.setBackground(SoftLight.posterRow(row.getContext()));
            row.setPadding(dp(16),dp(8),dp(16),dp(8));
            row.setOnFocusChangeListener((v,focus)->{ if (focus) show(this); });
        }

        void thumb(Bitmap b) {
            android.graphics.drawable.Drawable art=b==null ? label.getContext().getDrawable(icon).mutate()
                    : new BitmapDrawable(label.getResources(),b);
            if (b==null) {
                art.setTintList(SoftLight.colors(SoftLight.SOFT,SoftLight.INK,SoftLight.FOCUS));
                art=new android.graphics.drawable.InsetDrawable(art,dp(24),dp(8),dp(24),dp(8));
            }
            art.setBounds(0,0,dp(72),dp(40));
            label.setCompoundDrawablesRelative(art,null,null,null);
        }

        Bitmap load(int w) {
            try {
                int h=w*9/16;
                if (entry!=null) return entry.video ? video(entry.file,w,h) : WallpaperPhotos.decode(entry.file,w,h);
                if (index<3) {
                    Bitmap b=WallpaperPhotos.decode(new File(app.getCacheDir(),"nature-"+index+".jpg"),w,h);
                    if (b!=null) return b;
                }
                if (index==ART.length-1 && home!=null && !SceneStore.DEFAULT.equals(home.id)) {
                    Bitmap b=new SceneTransfer(app).preview(home,false,w);
                    return b!=null ? b : video(home.file(app),w,h);
                }
                BitmapFactory.Options opts=new BitmapFactory.Options();
                opts.inJustDecodeBounds=true;
                BitmapFactory.decodeResource(app.getResources(),ART[index],opts);
                opts.inJustDecodeBounds=false;
                opts.inScaled=false;
                opts.inSampleSize=1;
                while (opts.outWidth/2/opts.inSampleSize>=w && opts.outHeight/2/opts.inSampleSize>=h)
                    opts.inSampleSize*=2;
                return BitmapFactory.decodeResource(app.getResources(),ART[index],opts);
            } catch (IOException | RuntimeException | OutOfMemoryError unavailable) {
                return null;
            }
        }
    }

    void bind(LinearLayout row,int index,WallpaperLibrary.Entry entry,int selected) {
        Sample sample=new Sample(row,index,entry);
        samples.add(sample);
        if (index==selected) show(sample);
    }

    void showIndex(int index) {
        for (Sample sample:samples) {
            if (sample.index==index) { show(sample); return; }
        }
    }

    void reattach(FrameLayout root) {
        if (card!=null) root.addView(card);
    }

    void watch(ScrollView scroll) {
        scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->refresh(scroll));
        scroll.getChildAt(0).addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->refresh(scroll));
        viewport=scroll;
    }

    private void refresh(ScrollView scroll) {
        if (!active || scroll.getHeight()==0) return;
        int start=scroll.getScrollY()-dp(60),end=scroll.getScrollY()+scroll.getHeight()+dp(60);
        for (Sample sample:samples) {
            LinearLayout row=(LinearLayout)sample.label.getParent();
            boolean near=row.getBottom()>start && row.getTop()<end;
            if (sample.visible==near) continue;
            sample.visible=near;
            if (!near) { sample.thumb(null); continue; }
            worker.execute(()->{
                if (!sample.visible) return;
                Bitmap b=sample.load(dp(72));
                if (b==null || !sample.visible) return;
                Bitmap thumb;
                try { thumb=rounded(b,dp(72),dp(40),dp(6)); }
                catch (OutOfMemoryError unavailable) { return; }
                ui.post(()->{ if (sample.visible) sample.thumb(thumb); });
            });
        }
    }

    private void show(Sample sample) {
        if (image==null || current==sample) return;
        current=sample;
        ++generation;
        boolean selected=sample.index==applied;
        int color=selected?SoftLight.MINT:SoftLight.SOFT;
        title.setText(sample.label.getText());
        caption.setText(selected?R.string.ui_on_home:R.string.ui_preview);
        caption.setTextColor(color);
        caption.setCompoundDrawablesRelativeWithIntrinsicBounds(selected?R.drawable.soft_check:sample.icon,0,0,0);
        caption.setCompoundDrawableTintList(ColorStateList.valueOf(color));
        image.animate().cancel();
        image.setAlpha(1f);
        android.graphics.drawable.Drawable art=sample.label.getCompoundDrawablesRelative()[0];
        if (art instanceof BitmapDrawable bitmap) {
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setImageBitmap(bitmap.getBitmap());
        } else {
            image.setScaleType(ImageView.ScaleType.CENTER);
            image.setImageResource(sample.icon);
        }
        ui.removeCallbacks(loadCurrent);
        if (active) ui.postDelayed(loadCurrent,85);
    }

    private void loadLarge() {
        if (current==null || !active) return;
        Sample sample=current;
        int request=generation;
        worker.execute(()->{
            if (request!=generation) return;
            Bitmap b=sample.load(Math.min(width,1080));
            ui.post(()->{
                if (!active || current!=sample || request!=generation) return;
                image.animate().cancel();
                image.setScaleType(b==null?ImageView.ScaleType.CENTER:ImageView.ScaleType.CENTER_CROP);
                if (b==null) image.setImageResource(sample.icon);
                else image.setImageBitmap(b);
                image.setAlpha(.65f);
                image.animate().alpha(1f).setDuration(165).setInterpolator(TvMotion.EASE).start();
            });
        });
    }

    void start() {
        if (active) return;
        active=true;
        loadLarge();
        refresh(viewport);
    }

    void stop() {
        active=false;
        ++generation;
        ui.removeCallbacks(loadCurrent);
        worker.getQueue().clear();
        if (image!=null) image.setImageDrawable(null);
        for (Sample sample:samples) {
            if (!sample.visible) continue;
            sample.visible=false;
            sample.thumb(null);
        }
    }

    void close() {
        stop();
        worker.shutdownNow();
    }

    private static Bitmap rounded(Bitmap b,int w,int h,int radius) {
        Bitmap result=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        BitmapShader shader=new BitmapShader(b,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
        Matrix matrix=new Matrix();
        float scale=Math.max(w/(float)b.getWidth(),h/(float)b.getHeight());
        matrix.setScale(scale,scale);
        matrix.postTranslate((w-scale*b.getWidth())/2,(h-scale*b.getHeight())/2);
        shader.setLocalMatrix(matrix);
        paint.setShader(shader);
        new Canvas(result).drawRoundRect(0,0,w,h,radius,radius,paint);
        return result;
    }

    private static Bitmap video(File file,int w,int h) throws IOException {
        MediaMetadataRetriever reader=new MediaMetadataRetriever();
        try {
            reader.setDataSource(file.getPath());
            if (Build.VERSION.SDK_INT>=27)
                return reader.getScaledFrameAtTime(-1,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,w,h);
            int x=Integer.parseInt(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            int y=Integer.parseInt(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            return x>0 && y>0 && (long)x*y<=1920*1080 ? reader.getFrameAtTime() : null;
        } finally { reader.release(); }
    }
}
