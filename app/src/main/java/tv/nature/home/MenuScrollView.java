package tv.nature.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Rect;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.ScrollView;

/** D-pad focus changes immediately. Retarget the viewport from its current pixels on repeats. */
final class MenuScrollView extends ScrollView {
    private final ValueAnimator pan = motion();
    private int startY, endY;
    private boolean movingFocus;
    private View destination;

    MenuScrollView(Context context) {
        super(context);
        setVerticalFadingEdgeEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        pan.addUpdateListener(a -> follow(a.getAnimatedFraction()));
    }

    static ValueAnimator motion() {
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(170);
        animator.setInterpolator(new DecelerateInterpolator(1.05f));
        return animator;
    }

    @Override public boolean arrowScroll(int direction) {
        View current = findFocus();
        if (current == null || current == this || !ValueAnimator.areAnimatorsEnabled()
                || !isLaidOut() || getChildCount() == 0) return super.arrowScroll(direction);
        View next = current.focusSearch(direction);
        View list = getChildAt(0);
        if (next == null || next.getParent() != list || next.getHeight() == 0
                || next.getHeight() > getHeight()) return super.arrowScroll(direction);

        // ScrollView's own smoothScrollBy snaps for successive requests under 250 ms apart.
        movingFocus = true;
        try {
            if (!next.requestFocus(direction)) return false;
        } finally {
            movingFocus = false;
        }
        pan.cancel();
        destination = next;
        startY = getScrollY();
        // Bring the following row into view before the highlight reaches the edge.
        int inset = Math.min(next.getHeight() / 2, (getHeight() - next.getHeight()) / 2);
        int top = list.getTop() + next.getTop() - inset;
        int bottom = list.getTop() + next.getBottom() + inset;
        endY = Math.max(0, Math.min(list.getHeight() - getHeight(),
                Math.min(top, Math.max(startY, bottom - getHeight()))));
        if (startY != endY && (!(list instanceof SettingsList)
                || !((SettingsList) list).sliding())) pan.start();
        return true;
    }

    @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
        return movingFocus ? 0 : super.computeScrollDeltaToGetChildRectOnScreen(rect);
    }

    @Override public void requestChildFocus(View child, View focused) {
        destination = null;
        pan.cancel();
        super.requestChildFocus(child, focused);
    }

    void follow(float fraction) {
        if (movingFocus || destination == null || !destination.isFocused() || startY == endY) return;
        scrollTo(0, Math.round(startY + (endY - startY) * fraction));
        if (fraction >= 1f) destination = null;
    }

    @Override protected void onDetachedFromWindow() {
        destination = null;
        pan.cancel();
        super.onDetachedFromWindow();
    }
}
