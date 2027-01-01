package tv.nature.home;

import android.content.Context;
import android.content.ComponentCallbacks2;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;
import java.lang.ref.WeakReference;
import java.util.concurrent.ExecutorService;

/** Third-party resources and icon decoding must not block remote navigation. */
final class AppIconLoader {
    private final Context app;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = IdleWorkers.pool(1);
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap bitmap) { return bitmap.getByteCount(); }
    };
    private volatile boolean closed;
    private final int bannerWidth,iconSize,catalogIconSize;
    private final boolean phone;
    AppIconLoader(Context context) {
        app = context.getApplicationContext();
        phone=PhoneLayout.active(context);
        android.util.DisplayMetrics metrics=context.getResources().getDisplayMetrics();
        int span=Math.max(metrics.widthPixels,metrics.heightPixels);
        // Six tiles across with headroom for focus and launch transforms.
        bannerWidth=16*Math.max(16,Math.min(30,(span+79)/80));
        iconSize=Math.max(160,Math.min(320,span/12));
        // The small icon occupies 30dp, even when the studio source is a full-size vector.
        catalogIconSize=Math.max(64,Math.min(phone?240:160,Math.round(60*metrics.density)));
    }

    CatalogIndex catalogIndex(Runnable changed) { return new CatalogIndex(app,worker,ui,changed); }

    void afterArtwork(Runnable ready) {
        worker.execute(()->{
            if (!closed) ui.post(()->{ if (!closed) ready.run(); });
        });
    }

    // The Picture is finished before it crosses threads. Keep just one GPU
    // texture, without a second full page of pixels in the native heap.
    @androidx.annotation.RequiresApi(28)
    void renderPage(android.graphics.Picture drawing,java.util.function.Consumer<Bitmap> ready) {
        worker.execute(()->{
            if (closed) return;
            Bitmap image;
            try {
                image=Bitmap.createBitmap(drawing,drawing.getWidth(),drawing.getHeight(),Bitmap.Config.HARDWARE);
            } catch (RuntimeException | OutOfMemoryError unavailable) {
                return; // Normal live drawing works without this optional surface.
            }
            if (image!=null && !closed) ui.post(()->{ if (!closed) ready.accept(image); });
        });
    }

    void trimMemory(int level) {
        if (level>=ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                (level<ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && level>=ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)) {
            cache.evictAll();
            catalog.evictAll();
        } else if (level==ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            cache.trimToSize(2*1024*1024);
        }
    }

    void checkShelf(java.util.List<String> packages,java.util.List<String> shown,Runnable changed) {
        worker.execute(()->{
            if (closed) return;
            java.util.List<String> available=new java.util.ArrayList<>();
            try {
                for (String pkg:packages)
                    if (launchIntent(app.getPackageManager(),pkg)!=null) available.add(pkg);
            } catch (RuntimeException unavailable) {
                return; // A transient PackageManager failure must not clear the shelf.
            }
            if (!available.equals(shown)) ui.post(()->{ if (!closed) changed.run(); });
        });
    }

    void loadBanner(HomeTile tile, String pkg) {
        WeakReference<HomeTile> target = new WeakReference<>(tile);
        worker.execute(() -> {
            if (closed) return;
            Bitmap artwork = readBanner(pkg);
            ui.post(() -> {
                HomeTile card = target.get();
                if (!closed && card != null) card.showArtwork(pkg, artwork, this);
            });
        });
    }

    private Bitmap readBanner(String pkg) {
        try {
            PackageManager packages = app.getPackageManager();
            Intent launch = launchIntent(packages, pkg);
            ActivityInfo activity = launch == null || launch.getComponent() == null ? null
                    : packages.getActivityInfo(launch.getComponent(), 0);
            ApplicationInfo appInfo = activity == null ? packages.getApplicationInfo(pkg, 0)
                    : activity.applicationInfo;
            int resource = activity != null && activity.banner != 0 ? activity.banner : appInfo.banner;
            if (resource == 0) return null;
            String key = "banner:" + pkg + ":" + resource + ":" + packages.getPackageInfo(pkg, 0).lastUpdateTime;
            Bitmap cached = cache.get(key);
            if (cached != null) return cached;
            Drawable source = packages.getDrawable(pkg, resource, appInfo);
            if (source == null || source.getIntrinsicWidth() <= source.getIntrinsicHeight()) return null;
            Bitmap bitmap = render(source, bannerWidth, bannerWidth*9/16, true);
            cache.put(key, bitmap);
            return bitmap;
        } catch (RuntimeException | PackageManager.NameNotFoundException failure) {
            return null;
        }
    }

    static Bitmap render(Drawable source, int maxWidth, int maxHeight) {
        return render(source,maxWidth,maxHeight,false);
    }

    private static Bitmap render(Drawable source, int maxWidth, int maxHeight, boolean banner) {
        int width = source.getIntrinsicWidth();
        int height = source.getIntrinsicHeight();
        // Avoid enlarging a raster into the cache only to shrink it again in ImageView.
        // Drawable intrinsic sizes may already include Android density scaling.
        if (source instanceof BitmapDrawable) {
            Bitmap original = ((BitmapDrawable) source).getBitmap();
            if (original != null) {
                width = original.getWidth();
                height = original.getHeight();
                maxWidth = Math.min(maxWidth, width);
                maxHeight = Math.min(maxHeight, height);
            }
        }
        if (width > 0 && height > 0) {
            float scale = Math.min((float) maxWidth / width, (float) maxHeight / height);
            width = Math.max(1, Math.round(width * scale));
            height = Math.max(1, Math.round(height * scale));
        } else {
            width = maxWidth;
            height = maxHeight;
        }
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        source.setBounds(0, 0, width, height);
        source.setFilterBitmap(true);
        source.draw(new Canvas(bitmap));
        if (banner) markOpaqueBanner(bitmap);
        bitmap.prepareToDraw();
        return bitmap;
    }

    // Rasterizing into ARGB_8888 loses the source's opacity flag. Check once on
    // the icon worker, before caching, including resources with transparent logos.
    static void markOpaqueBanner(Bitmap bitmap) {
        int w=bitmap.getWidth(), h=bitmap.getHeight();
        if (!bitmap.hasAlpha()) return;
        int[] strip=new int[w*16];
        for(int y=0;y<h;y+=16) {
            int rows=Math.min(16,h-y);
            bitmap.getPixels(strip,0,w,0,y,w,rows);
            for(int i=0;i<w*rows;i++) if ((strip[i]>>>24)!=255) return;
        }
        bitmap.setHasAlpha(false);
    }

    // The result belongs to one press. Never wait for the icon queue or reuse it across launches.
    static final class LaunchTarget {
        private volatile Intent intent;
        Intent ready() { return intent; }
    }

    LaunchTarget prepareLaunch(String pkg) {
        LaunchTarget target=new LaunchTarget();
        worker.execute(()->{
            if (closed) return;
            try { target.intent=targetIntent(app.getPackageManager(),pkg); }
            catch (RuntimeException unavailable) { /* Retry through the normal launch path. */ }
        });
        return target;
    }

    Intent targetIntent(PackageManager packages,String pkg) {
        if (phone) {
            Intent touch=packages.getLaunchIntentForPackage(pkg);
            if (touch!=null) return touch;
        }
        return launchIntent(packages,pkg);
    }

    static Intent launchIntent(PackageManager packages, String pkg) {
        Intent tv = packages.getLeanbackLaunchIntentForPackage(pkg);
        return tv == null ? packages.getLaunchIntentForPackage(pkg) : tv;
    }

    private Bitmap readIcon(PackageManager packages, ApplicationInfo info, Intent launch,
                                   boolean catalog) {
        int size = catalog ? catalogIconSize : iconSize;
        if (launch != null && launch.getComponent() != null) {
            try {
                ActivityInfo activity = packages.getActivityInfo(launch.getComponent(), 0);
                if (activity.icon != 0 && (!catalog || activity.icon != android.R.drawable.sym_def_app_icon)) {
                    Drawable icon = packages.getDrawable(info.packageName, activity.icon, info);
                    if (icon != null) {
                        Bitmap bitmap = render(icon, size, size);
                        if (!catalog || prepareCatalogIcon(bitmap)) return bitmap;
                    }
                }
            } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
                // An updated activity alias may disappear before its icon is decoded.
            }
        }
        if (catalog && (info.icon == 0 || info.icon == android.R.drawable.sym_def_app_icon))
            return null;
        Bitmap bitmap = render(packages.getApplicationIcon(info), size, size);
        return !catalog || prepareCatalogIcon(bitmap) ? bitmap : null;
    }

    // Keep an index into the existing bitmap cache, not a second set of images.
    // A warm tile can be measured with its artwork on the very first layout.
    private static final class CatalogArt {
        final WeakReference<Bitmap> bitmap;
        final boolean wide;
        final int color;

        CatalogArt(Bitmap image,boolean wide,int color) {
            this.bitmap=new WeakReference<>(image);
            this.wide=wide;
            this.color=color;
        }
    }
    private final LruCache<String,CatalogArt> catalog=new LruCache<>(96);

    // Two rows on a TV, minus the Settings tile. Use the existing bitmap budget.
    void preloadCatalog(CatalogPreferences visibility,java.util.List<CatalogIndex.Entry> entries) {
        worker.execute(() -> {
            if (closed) return;
            try {
                int remaining=11;
                for (CatalogIndex.Entry item : entries) {
                    if (closed || remaining == 0) break;
                    if (visibility.hidden(item.pkg,item.name)) continue;
                    remaining--;
                    String key=item.key;
                    if (key==null) continue;
                    CatalogArt known=catalog.get(key);
                    if (known!=null && known.bitmap.get()!=null) continue;
                    loadArtwork(item.pkg,key,null);
                }
            } catch (RuntimeException unavailable) {
                // A normal catalog open will query PackageManager again.
            }
        });
    }

    static String catalogKey(ActivityInfo activity) {
        if (activity==null || activity.applicationInfo==null) return null;
        ApplicationInfo app=activity.applicationInfo;
        if (app.sourceDir==null) return null;
        return activity.packageName+":"+activity.name+":"+app.sourceDir+":"+activity.banner+":"+activity.icon
                +":"+app.banner+":"+app.icon;
    }

    void loadCatalogTile(CatalogTile target, String pkg, ActivityInfo activity) {
        loadIndexedTile(target,pkg,catalogKey(activity));
    }

    void loadIndexedTile(CatalogTile target,String pkg,String key) {
        CatalogArt previous=key==null ? null : catalog.get(key);
        Bitmap image=previous==null ? null : previous.bitmap.get();
        if (image!=null && !image.isRecycled()) {
            target.show(previous.wide ? image : null,previous.wide ? null : image,previous.color);
            return;
        }
        WeakReference<CatalogTile> view = new WeakReference<>(target);
        worker.execute(() -> loadArtwork(pkg,key,view));
    }

    private void loadArtwork(String pkg,String key,WeakReference<CatalogTile> view) {
        if (closed) return;
        // A preload or a previous opening may have completed while this request was queued.
        CatalogArt known=key==null?null:catalog.get(key);
        Bitmap cached=known==null?null:known.bitmap.get();
        if (cached!=null && !cached.isRecycled()) {
            if (view!=null) ui.post(()->{
                CatalogTile tile=view.get();
                if (!closed && tile!=null) tile.show(known.wide?cached:null,known.wide?null:cached,known.color);
            });
            return;
        }
        Bitmap banner = phone?null:readBanner(pkg);
        Bitmap fallback = banner == null ? cachedIcon(pkg, true) : null;
        int color = fallback == null ? CatalogTile.NEUTRAL : catalogColor(pkg, fallback);
        if (closed) return;
        Bitmap loaded=banner!=null ? banner : fallback;
        if (key!=null && loaded!=null) catalog.put(key,new CatalogArt(loaded,banner!=null,color));
        if (view!=null) ui.post(() -> {
            CatalogTile tile = view.get();
            if (!closed && tile != null) tile.show(banner, fallback, color);
        });
    }

    private int catalogColor(String pkg, Bitmap bitmap) {
        try {
            int flags = app.getPackageManager().getApplicationInfo(pkg, 0).flags;
            if ((flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0)
                return CatalogTile.NEUTRAL;
        } catch (PackageManager.NameNotFoundException | RuntimeException missing) {
            return CatalogTile.NEUTRAL;
        }
        // Prefer a prevalent saturated hue. Keep white labels readable even on bright icons.
        int[] bins = new int[24];
        int best = 0;
        float[] hsv = new float[3];
        for (int y = 0; y < 12; y++) {
            for (int x = 0; x < 12; x++) {
                int pixel = bitmap.getPixel((2*x+1)*bitmap.getWidth()/24, (2*y+1)*bitmap.getHeight()/24);
                if (Color.alpha(pixel) < 160) continue;
                Color.colorToHSV(pixel, hsv);
                if (hsv[1] < .3f || hsv[2] < .25f) continue;
                int bin = Math.round(hsv[0] / 15f) % bins.length;
                if (++bins[bin] > bins[best]) best = bin;
            }
        }
        return bins[best] < 5 ? CatalogTile.NEUTRAL
                : Color.HSVToColor(new float[]{best * 15f, .55f, .40f});
    }

    private Bitmap cachedIcon(String pkg, boolean catalog) {
        try {
            PackageManager packages = app.getPackageManager();
            Intent launch = targetIntent(packages, pkg);
            String key = (catalog ? "catalog:" : "icon:") + pkg + ":" + (launch == null ? null : launch.getComponent())
                    + ":" + packages.getPackageInfo(pkg, 0).lastUpdateTime;
            Bitmap bitmap = cache.get(key);
            if (bitmap == null) {
                ApplicationInfo info = packages.getApplicationInfo(pkg, 0);
                bitmap = readIcon(packages, info, launch, catalog);
                if (bitmap != null) cache.put(key, bitmap);
            }
            return bitmap;
        } catch (RuntimeException | PackageManager.NameNotFoundException failure) {
            DiagnosticLog.add(app, "App icon failed: " + failure.getClass().getSimpleName());
            return null;
        }
    }

    void load(ImageView target, String pkg) {
        target.setImageResource(android.R.drawable.sym_def_app_icon);
        WeakReference<ImageView> view = new WeakReference<>(target);
        worker.execute(() -> {
            if (closed) return;
            Bitmap loaded = cachedIcon(pkg, false);
            if (loaded == null) return;
            ui.post(() -> {
                ImageView icon = view.get();
                if (!closed && icon != null) icon.setImageBitmap(loaded);
            });
        });
    }

    // Sample once on the worker, before caching. Keep dark transparent glyphs
    // legible against the catalog without tinting the application's artwork.
    private static boolean prepareCatalogIcon(Bitmap image) {
        int size = image.getWidth();
        int height = image.getHeight();
        int visible = 0;
        int bright = 0;
        int green = 0;
        int white = 0;
        for (int y = 0; y < 20; y++) {
            for (int x = 0; x < 20; x++) {
                int pixel = image.getPixel((2 * x + 1) * size / 40, (2 * y + 1) * height / 40);
                if (Color.alpha(pixel) >= 32) {
                    visible++;
                    if (Color.red(pixel) + Color.green(pixel) + Color.blue(pixel) > 300) bright++;
                }
                if (Color.alpha(pixel) < 225) continue;
                if (Color.red(pixel) < 110 && Color.green(pixel) > 160
                        && Color.blue(pixel) >= 70 && Color.blue(pixel) < 170) green++;
                if (x >= 6 && x < 14 && y >= 8 && y < 12
                        && Color.red(pixel) > 240 && Color.green(pixel) > 240
                        && Color.blue(pixel) > 240) white++;
            }
        }
        if (visible == 0) return false;
        // Default Android Studio robot: green grid, white head and two green eyes.
        if (size == height && green >= 235 && white >= 24
                && Color.red(image.getPixel(size * 35 / 100, size * 52 / 100)) < 130
                && Color.red(image.getPixel(size * 65 / 100, size * 52 / 100)) < 130) return false;
        if (visible < 300 && bright == 0) {
            Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
            base.setColor(0xFFCBD8E6);
            base.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OVER));
            float radius = Math.min(size, height) * 0.22f;
            new Canvas(image).drawRoundRect(0, 0, size, height, radius, radius, base);
        }
        return true;
    }
    void close() {
        closed = true;
        worker.shutdownNow();
        ui.removeCallbacksAndMessages(null);
        cache.evictAll();
        catalog.evictAll();
    }
}
