package tv.nature.home;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.view.Choreographer;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.ImageView;

/** Xiaomi stills. Prefer one display layer, keep a separate surface for stalled GL swaps. */
final class PhotoSurface implements SurfaceHolder.Callback2, Choreographer.FrameCallback {
    private final SurfaceView layer;
    private final ImageView photo;
    private boolean active;
    private boolean posted;
    private boolean cached;
    private long previous;
    private int frames, stalls;

    PhotoSurface(SurfaceView layer, ImageView photo) {
        this.layer=layer;
        this.photo=photo;
        layer.setVisibility(View.INVISIBLE);
        layer.getHolder().setFormat(PixelFormat.RGBX_8888);
        layer.getHolder().addCallback(this);
    }

    void showPhoto() {
        // A second RGB surface forces client composition on the MiTV. Cache the
        // cropped image in the window instead, with at most one Full HD texture.
        android.util.DisplayMetrics size=photo.getResources().getDisplayMetrics();
        if (active || (long)size.widthPixels*size.heightPixels > 1920L*1080) {
            show();
            return;
        }
        cached=true;
        photo.setLayerType(View.LAYER_TYPE_HARDWARE,null);
        photo.setVisibility(View.VISIBLE);
    }

    void checkMove() {
        if (!cached || frames!=0) return;
        previous=0;
        stalls=0;
        frames=10;
        Choreographer.getInstance().postFrameCallback(this);
    }

    void cancelCheck() {
        if (frames==0) return;
        frames=0;
        Choreographer.getInstance().removeFrameCallback(this);
    }

    @Override public void doFrame(long now) {
        if (frames==0) return;
        // A blocked swap on this firmware stalls several consecutive vsyncs.
        // Ignore an isolated hitch, and never retry until the wallpaper changes.
        if (previous!=0 && now-previous>=45_000_000L && ++stalls>=2) {
            show();
            return;
        }
        previous=now;
        if (--frames>0) Choreographer.getInstance().postFrameCallback(this);
    }

    private void releaseCache() {
        cancelCheck();
        if (cached) photo.setLayerType(View.LAYER_TYPE_NONE,null);
        cached=false;
    }

    void show() {
        releaseCache();
        active=true;
        posted=false;
        photo.setVisibility(View.VISIBLE);
        layer.setVisibility(View.VISIBLE);
        // A second photo can arrive without a surface recreation.
        SurfaceHolder holder=layer.getHolder();
        android.view.Surface surface=holder.getSurface();
        if (surface!=null && surface.isValid()) surfaceRedrawNeeded(holder);
    }

    void hide() {
        releaseCache();
        if (!active) return;
        active=false;
        posted=false;
        photo.setVisibility(View.VISIBLE);
        layer.setVisibility(View.INVISIBLE);
    }

    boolean posted() { return posted; }

    @Override public void surfaceCreated(SurfaceHolder holder) { }
    @Override public void surfaceChanged(SurfaceHolder holder,int format,int width,int height) { }
    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        posted=false;
        if (active) photo.setVisibility(View.VISIBLE);
    }

    @Override public void surfaceRedrawNeeded(SurfaceHolder holder) {
        if (!active) return;
        posted=draw(holder,photo);
        photo.setVisibility(posted ? View.INVISIBLE : View.VISIBLE);
    }

    static boolean draw(SurfaceHolder holder, ImageView photo) {
        if (photo.getDrawable()==null || photo.getWidth()==0 || photo.getHeight()==0) return false;
        try {
            Canvas canvas=holder.lockCanvas();
            if (canvas==null) return false;
            try {
                if (canvas.getWidth()!=photo.getWidth() || canvas.getHeight()!=photo.getHeight()) return false;
                canvas.drawColor(Color.rgb(12,20,28));
                // Use the same CENTER_CROP matrix, density and filtering as the fallback.
                photo.draw(canvas);
            } finally {
                holder.unlockCanvasAndPost(canvas);
            }
            return true;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }
}
