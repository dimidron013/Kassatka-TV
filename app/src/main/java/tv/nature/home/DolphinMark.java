package tv.nature.home;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.AttributeSet;
import android.view.animation.LinearInterpolator;
import android.widget.ImageView;

/** Rotate only the transparent mark. The adjacent title stays still. */
final class DolphinMark extends ImageView {
    private static Bitmap thumbnail;
    private boolean visible, requested, transforming;
    private final ObjectAnimator swim = ObjectAnimator.ofFloat(this, ROTATION, 0f, -360f);

    DolphinMark(Context context) { this(context, null); }

    DolphinMark(Context context, AttributeSet attrs) {
        super(context, attrs);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (thumbnail == null) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 4;
            thumbnail = BitmapFactory.decodeResource(getResources(), R.drawable.kassatka_tv_icon, options);
        }
        setImageBitmap(thumbnail);
        setScaleType(ScaleType.FIT_CENTER);
        swim.setDuration(6000);
        swim.setInterpolator(new LinearInterpolator());
        swim.setRepeatCount(ValueAnimator.INFINITE);
    }

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        this.visible = visible;
        updateMotion();
    }

    void setSwimming(boolean requested) {
        this.requested = requested;
        updateMotion();
    }

    // Rotating a child would redraw the entire cached settings card every frame.
    void setTransforming(boolean value) {
        transforming=value;
        updateMotion();
    }

    private void updateMotion() {
        if (visible && requested && ValueAnimator.areAnimatorsEnabled()) {
            if (transforming) {
                if (swim.isStarted()) swim.pause();
                return;
            }
            if (swim.isPaused()) swim.resume();
            if (!swim.isStarted()) swim.start();
        } else {
            stopSwimming();
        }
    }

    private void stopSwimming() {
        swim.cancel();
        if (!transforming) setRotation(0f);
    }

    @Override protected void onDetachedFromWindow() {
        visible = false;
        stopSwimming();
        super.onDetachedFromWindow();
    }
}
