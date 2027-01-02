package tv.nature.home;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Handler;
import android.util.DisplayMetrics;
import android.widget.ImageView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Network stalls must never block a switch to an image that is already on disk. */
final class WallpaperPhotos {
    private static final Executor disk=IdleWorkers.pool(1), downloads=IdleWorkers.pool(1);
    private volatile long generation;
    private Consumer<Boolean> onShade;

    void cancel() { generation++; onShade=null; }

    void load(ImageView target,Handler ui,File file,String url,int fallback) {
        load(target,ui,file,url,fallback,null,null);
    }

    void load(ImageView target,Handler ui,File file,String url,int fallback,Bitmap strip,Consumer<Boolean> listener) {
        long request=++generation;
        onShade=listener;
        boolean placeholder=target.getDrawable()==null;
        if (placeholder) target.setImageResource(fallback);
        DisplayMetrics metrics=target.getResources().getDisplayMetrics();
        int width=metrics.widthPixels,height=metrics.heightPixels;
        WeakReference<ImageView> view=new WeakReference<>(target);
        disk.execute(()->{
            if (request!=generation) return;
            Bitmap cached=decode(file,width,height);
            if (request!=generation) return;
            if (cached!=null || !placeholder) present(view,ui,request,cached,fallback,strip,width);
            if (cached!=null || url==null) return;
            downloads.execute(()->{
                if (request!=generation) return;
                Bitmap image=decode(file,width,height);
                if (image==null) image=download(file,url,width,height);
                if (image!=null) present(view,ui,request,image,fallback,strip,width);
            });
        });
    }

    // CENTER_CROP leaves every row intact when the decoded photo already fills the
    // display at native height. Reuse its pixels before upload, never the disk file.
    // Sample the status corner once on the decoder thread. Never read a frame
    // back from a playing surface or add another full-screen layer to the dock.
    static void contrast(Bitmap image){
        if(!image.isMutable() || image.getWidth()<16 || image.getHeight()<16)return;
        int w=image.getWidth(),h=image.getHeight(),light=0;
        for(int y=1;y<=3;y++)for(int x=1;x<=6;x++){
            int color=image.getPixel(w-x*w/14,y*h/20);
            light+=(54*android.graphics.Color.red(color)+183*android.graphics.Color.green(color)
                    +19*android.graphics.Color.blue(color))>>8;
        }
        int alpha=Math.min(105,light/18-112);
        if(alpha<=0)return;
        android.graphics.Paint ink=new android.graphics.Paint();
        float radius=Math.min(w*.48f,h*.41f);
        ink.setShader(new android.graphics.RadialGradient(w*.84f,h*.04f,radius,
                (alpha<<24)|0x061120,0x00061120,android.graphics.Shader.TileMode.CLAMP));
        new Canvas(image).drawRect(0,0,w,h,ink);
    }

    static boolean shadePhoto(Bitmap image,Bitmap strip,int width) {
        if (strip==null || image==null || !image.isMutable() || image.hasAlpha()
                || image.getConfig()!=Bitmap.Config.ARGB_8888 || image.getHeight()!=strip.getHeight()
                || image.getWidth()<width) return false;
        contrast(image);
        new Canvas(image).drawBitmap(strip,null,new Rect(0,0,image.getWidth(),image.getHeight()),null);
        return true;
    }

    private void present(WeakReference<ImageView> view,Handler ui,long request,Bitmap image,int fallback,
                         Bitmap strip,int width) {
        if (request!=generation) return;
        boolean shaded=shadePhoto(image,strip,width);
        if (image!=null) image.prepareToDraw();
        ui.post(()->{
            ImageView target=view.get();
            if (request!=generation || target==null) return;
            if (image!=null) target.setImageBitmap(image);
            else target.setImageResource(fallback);
            if (onShade!=null) onShade.accept(shaded);
        });
    }

    static Bitmap decode(File file,int width,int height) {
        if (!file.isFile()) return null;
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(file.getPath(),options);
        int w=options.outWidth,h=options.outHeight;
        if (w<=0 || h<=0) return null;
        // Preserve center-crop detail and gradients. Bound even extreme aspect ratios.
        double cropScale=Math.max(Math.max(1,width)/(double)w,Math.max(1,height)/(double)h);
        double scale=Math.min(1,Math.min(cropScale,Math.min(2560.0/Math.max(w,h),1440.0/Math.min(w,h))));
        int sample=1;
        while (sample<=1<<20 && sample*2*scale<=1) sample*=2;
        options.inJustDecodeBounds=false;
        options.inMutable=true;
        options.inSampleSize=sample;
        options.inScaled=true;
        options.inDensity=10000;
        options.inTargetDensity=Math.max(1,(int)Math.round(scale*sample*10000));
        Bitmap result=BitmapFactory.decodeFile(file.getPath(),options);
        if(result!=null) result.setDensity(Bitmap.DENSITY_NONE);
        return result;
    }

    private static Bitmap download(File file,String url,int width,int height) {
        HttpURLConnection connection=null;
        File temp=null;
        try {
            connection=(HttpURLConnection)new URL(url).openConnection();
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(10000);
            connection.setRequestProperty("User-Agent","NatureTV/1.0");
            if (connection.getResponseCode()!=200 || connection.getContentLengthLong()>5_000_000) return null;
            temp=File.createTempFile("nature-", ".tmp",file.getParentFile());
            try(InputStream in=connection.getInputStream();FileOutputStream out=new FileOutputStream(temp)) {
                byte[] buffer=new byte[8192];
                int total=0;
                for(int n;(n=in.read(buffer))!=-1;) {
                    if ((total+=n)>5_000_000) return null;
                    out.write(buffer,0,n);
                }
            }
            Bitmap image=decode(temp,width,height);
            if (image==null || !temp.renameTo(file)) return null;
            temp=null;
            return image;
        } catch(IOException | RuntimeException unavailable) {
            return null;
        } finally {
            if (connection!=null) connection.disconnect();
            if (temp!=null) temp.delete();
        }
    }
}
