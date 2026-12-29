package tv.nature.home;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Transparent overlay for the preview. Only rotate the view when progress is unknown. */
final class IptvLoadingRing extends View {
    private final Paint outline = stroke(0x8704162A);
    private final Paint track = stroke(0x50E5F5FF);
    private final Paint arc = stroke(0xFFFFFFFF);
    private final ObjectAnimator spin = ObjectAnimator.ofFloat(this, ROTATION, 0f, 360f);
    private int progress = -1;
    private boolean visible;
    private float cx, cy, radius;

    IptvLoadingRing(Context context) {
        super(context);
        arc.setStrokeCap(Paint.Cap.ROUND);
        spin.setInterpolator(new LinearInterpolator());
        spin.setDuration(1150);
        spin.setRepeatCount(ValueAnimator.INFINITE);
    }

    private static Paint stroke(int color) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(color);
        return paint;
    }

    void setProgress(int percent) {
        int next = Math.max(-1, Math.min(100, percent));
        if (next == progress) return;
        progress = next;
        updateMotion();
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float size = Math.min(w, h);
        cx = w * .5f;
        cy = h * .5f;
        outline.setStrokeWidth(size * .115f);
        track.setStrokeWidth(size * .065f);
        arc.setStrokeWidth(track.getStrokeWidth());
        radius = (size - outline.getStrokeWidth()) * .5f - .5f;
        if (radius > 0) {
            arc.setShader(new LinearGradient(cx - radius * .5f, cy - radius,
                    cx + radius * .8f, cy + radius * .6f,
                    0xFF75BCFF, 0xFF81ECDF, Shader.TileMode.CLAMP));
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (radius <= 0) return;
        canvas.drawCircle(cx, cy, radius, outline);
        canvas.drawCircle(cx, cy, radius, track);
        if (progress != 0) {
            float sweep = progress < 0 ? 108f : 360f * progress / 100f;
            canvas.drawArc(cx - radius, cy - radius, cx + radius, cy + radius,
                    -90f, sweep, false, arc);
        }
    }

    @Override public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        visible = isVisible;
        updateMotion();
    }

    private void updateMotion() {
        if (visible && isAttachedToWindow() && progress < 0 && ValueAnimator.areAnimatorsEnabled()) {
            if (!spin.isStarted()) spin.start();
        } else if (spin.isStarted()) {
            spin.cancel();
            setRotation(0f);
        }
    }

    @Override protected void onDetachedFromWindow() {
        visible = false;
        updateMotion();
        super.onDetachedFromWindow();
    }
}
