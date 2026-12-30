package tv.nature.home;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.ScrollView;

/** Fade only the visible fragment of a row cut by the bottom of a menu. */
public class EdgeScrollView extends ScrollView {
    EdgeScrollView(Context context) {
        this(context,null);
    }

    public EdgeScrollView(Context context,AttributeSet attrs) {
        super(context,attrs);
        enableFade(this);
    }

    private static void enableFade(View view) {
        view.setFadingEdgeLength(Math.round(32 * view.getResources().getDisplayMetrics().density));
        view.setVerticalFadingEdgeEnabled(true);
    }

    @Override protected float getTopFadingEdgeStrength() { return 0f; }

    @Override protected float getBottomFadingEdgeStrength() {
        if (!(getChildAt(0) instanceof ViewGroup rows) || !canScrollVertically(1)) return 0f;
        int edge=getScrollY()+getHeight()-getPaddingBottom()-rows.getTop();
        return strength(rows,edge,getVerticalFadingEdgeLength());
    }

    static float strength(ViewGroup rows,int edge,int length) {
        if (length<=0) return 0f;
        for (int i=rows.getChildCount()-1;i>=0;i--) {
            View row=rows.getChildAt(i);
            if (row.getVisibility()!=VISIBLE || row.getTop()>=edge) continue;
            if (row.getBottom()<=edge || row.hasFocus() || row.isSelected() || row.isActivated()
                    || row.isPressed()) return 0f;
            // Taper the fade as the last few pixels enter, keeping the previous row intact.
            return Math.min(1f,Math.min((edge-row.getTop())/(float)length,
                    (row.getBottom()-edge)*4f/length));
        }
        return 0f;
    }

    static final class MenuList extends ListView {
        MenuList(Context context) {
            super(context);
            setCacheColorHint(0);
            enableFade(this);
        }

        @Override protected float getTopFadingEdgeStrength() { return 0f; }

        @Override protected float getBottomFadingEdgeStrength() {
            return canScrollList(1) ? strength(this,getHeight()-getPaddingBottom(),
                    getVerticalFadingEdgeLength()) : 0f;
        }
    }
}
