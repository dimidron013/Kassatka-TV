package tv.nature.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.LinearLayout;

/** Scroll follows focus without delaying the selected row. */
final class SettingsList extends LinearLayout {
    private final Drawable selected;
    private final ValueAnimator slide=MenuScrollView.motion();
    private View target;

    SettingsList(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setWillNotDraw(false);
        selected=SoftLight.plate(context,SoftLight.PAPER,10);
        slide.addUpdateListener(a->{
            if (getParent() instanceof MenuScrollView scroll) scroll.follow(a.getAnimatedFraction());
            invalidate();
        });
    }

    boolean sliding() { return slide.isStarted(); }

    private boolean action(View row) {
        return row!=null && row.isFocusable() && row.getBackground()==null;
    }

    @Override public void requestChildFocus(View child,View focused) {
        View previous=target;
        if (previous!=child) {
            boolean move=action(previous) && action(child) && previous.getParent()==this
                    && child.getHeight()>0 && previous.getHeight()>0 && isShown()
                    && ValueAnimator.areAnimatorsEnabled();
            slide.cancel();
            target=child;
            if (move) slide.start();
            invalidate();
        }
        super.requestChildFocus(child,focused);
    }

    @Override public void clearChildFocus(View child) {
        super.clearChildFocus(child);
        invalidate();
    }

    @Override public void removeAllViews() {
        slide.cancel();
        target=null;
        super.removeAllViews();
    }

    @Override protected void onDetachedFromWindow() {
        slide.cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        View active=getFocusedChild();
        if (!action(active)) return;
        // Move the scroll position only. The text and its contrasting plate switch together.
        selected.setBounds(active.getLeft(),active.getTop(),active.getRight(),active.getBottom());
        selected.draw(canvas);
    }
}
