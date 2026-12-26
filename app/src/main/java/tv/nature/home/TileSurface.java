package tv.nature.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.widget.FrameLayout;

/** Clip banner content to the same corners as the fill, including software previews. */
final class TileSurface extends FrameLayout {
    private final int radius;
    private Path corners;

    TileSurface(Context context, int radius, GradientDrawable fill) {
        super(context);
        this.radius = radius;
        fill.setCornerRadius(radius);
        setBackground(fill);
        setClipToOutline(true);
    }

    void removeUnderlay() {
        // Keep clipping independent of the fill. At fractional focus scales a
        // separately antialiased dark fill can show through an opaque image.
        setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(android.view.View view, android.graphics.Outline outline) {
                outline.setRoundRect(0,0,view.getWidth(),view.getHeight(),radius);
            }
        });
        setBackground(null);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        corners = null;
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        if (canvas.isHardwareAccelerated()) {
            super.dispatchDraw(canvas);
            return;
        }
        // Software canvases do not implement clipToOutline.
        if (corners == null) {
            corners = new Path();
            corners.addRoundRect(0, 0, getWidth(), getHeight(), radius, radius, Path.Direction.CW);
        }
        int save = canvas.save();
        canvas.clipPath(corners);
        super.dispatchDraw(canvas);
        canvas.restoreToCount(save);
    }
}
