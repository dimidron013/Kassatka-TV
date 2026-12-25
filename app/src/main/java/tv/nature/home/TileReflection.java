package tv.nature.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;
import android.view.View;
import android.widget.LinearLayout;

/** Draw a vertically compressed mirror of the focused artwork below the shelf. */
final class TileReflection extends View {
    static final String ENABLED = "tile_reflection";
    static boolean enabled(SharedPreferences prefs) {
        return prefs.getBoolean(ENABLED, true);
    }

    private final LinearLayout shelf;
    private final Paint mask = new Paint();
    private final int topInset;
    private final int depth;

    TileReflection(Context context, LinearLayout shelf) {
        super(context);
        this.shelf = shelf;
        // The focused ring extends below the shelf. Keep the mirror inside the 30dp reflection row.
        float density = getResources().getDisplayMetrics().density;
        topInset = Math.round(8 * density);
        depth = Math.round(21 * density);
        mask.setShader(new LinearGradient(0,0,0,depth,new int[]{0x73FFFFFF,0x44FFFFFF,0},
                new float[]{0f,0.52f,1f},Shader.TileMode.CLAMP));
        mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        // Cache only the small masked reflection. Its position and alpha change each frame.
        setLayerType(LAYER_TYPE_HARDWARE,null);
        shelf.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> align());
        addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> align());
    }

    // Keep the animated layer and its damage bounds as narrow as one tile.
    void align() {
        View tile = shelf.getFocusedChild();
        if (tile != null) setX(shelf.getLeft() + tile.getLeft());
        invalidate();
    }

    // Transform the existing reflection layer without redrawing the banner on each frame.
    void followJump(View tile, float altitude) {
        if (shelf.getFocusedChild() != tile && altitude > 0) return;
        setPivotX(tile.getWidth() * .5f);
        setPivotY(topInset);
        setTranslationY(tile.getHeight() * .065f * altitude);
        setScaleX(1f - .12f * altitude);
        setScaleY(1f - .32f * altitude);
        setAlpha(1f - .58f * altitude);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (!(shelf.getFocusedChild() instanceof android.view.ViewGroup)) return;
        android.view.ViewGroup tile = (android.view.ViewGroup)shelf.getFocusedChild();
        View art = tile.getChildAt(0);
        int x = art.getLeft();
        int width = art.getWidth();
        if (width <= 0 || art.getHeight() == 0) return;
        int original = canvas.save();
        canvas.translate(0, topInset);
        int layer = canvas.saveLayer(x, 0, x + width, depth, null);
        canvas.clipRect(x,0,x+width,depth);
        canvas.save();
        canvas.translate(x,depth);
        canvas.scale(1,-depth/(float)art.getHeight());
        art.draw(canvas);
        canvas.restore();
        canvas.drawRect(x,0,x+width,depth,mask);
        canvas.restoreToCount(layer);
        canvas.restoreToCount(original);
    }
}
