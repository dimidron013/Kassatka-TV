package tv.nature.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.LinearLayout;

/** Focus is immediate. Only its background travels, even on a held D-pad key. */
final class SettingsList extends LinearLayout {
    private final Drawable idle, selected;
    private final ValueAnimator slide=MenuScrollView.motion();
    private View target;
    private float fromTop,fromBottom;

    SettingsList(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setWillNotDraw(false);
        idle=context.getDrawable(R.drawable.timer_overlay_idle);
        selected=context.getDrawable(R.drawable.timer_overlay_focus);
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
            if (move) {
                float fraction=slide.isStarted()?slide.getAnimatedFraction():1f;
                fromTop+=(previous.getTop()-fromTop)*fraction;
                fromBottom+=(previous.getBottom()-fromBottom)*fraction;
            }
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
        for(int i=0;i<getChildCount();i++) {
            View row=getChildAt(i);
            if (!action(row) || row.getVisibility()!=VISIBLE) continue;
            idle.setBounds(row.getLeft(),row.getTop(),row.getRight(),row.getBottom());
            idle.draw(canvas);
        }
        if (!action(active)) return;
        float fraction=slide.isStarted()?slide.getAnimatedFraction():1f;
        int top=Math.round(fromTop+(active.getTop()-fromTop)*fraction);
        int bottom=Math.round(fromBottom+(active.getBottom()-fromBottom)*fraction);
        selected.setBounds(active.getLeft(),top,active.getRight(),bottom);
        selected.draw(canvas);
    }
}
