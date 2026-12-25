package tv.nature.home;

import android.content.Context;
import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.View;
import android.widget.GridLayout;
import android.widget.ScrollView;

/** Fit complete rows into the space left by the header and optional editor. */
final class CatalogScrollView extends ScrollView {
    final GridLayout grid;
    private final int gap;
    private int rowHeight;
    private int columnWidth;

    CatalogScrollView(Context context) {
        super(context);
        setFocusable(false);
        setSmoothScrollingEnabled(false);
        setVerticalScrollBarEnabled(false);
        setVerticalFadingEdgeEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        gap = dp(2);
        grid = new GridLayout(context);
        grid.setColumnCount(getResources().getConfiguration().screenWidthDp >= 800 ? 6 : 5);
        addView(grid, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    void addTile(View tile) {
        columnWidth = 0; // Recalculate bounds after a visibility change, even at the same viewport size.
        int index = grid.getChildCount();
        GridLayout.LayoutParams params = new GridLayout.LayoutParams();
        params.setMargins(gap, gap, gap, gap);
        grid.addView(tile, params);
        tile.setOnKeyListener((v, key, event) ->
                event.getAction() == KeyEvent.ACTION_DOWN && move(index, key));
    }

    private boolean move(int index, int key) {
        int columns = grid.getColumnCount();
        int count = grid.getChildCount();
        int next;
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (index % columns == 0) return true;
                next = index - 1;
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if ((index + 1) % columns == 0 || index + 1 == count) return true;
                next = index + 1;
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (index < columns) return false; // Follow the header/editor focus links.
                next = index - columns;
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (index / columns == (count - 1) / columns) return true;
                next = Math.min(index + columns, count - 1);
                break;
            default:
                return false;
        }
        return grid.getChildAt(next).requestFocus();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int available = MeasureSpec.getSize(heightSpec);
        int rows = Math.max(1, Math.min(4, available / dp(101)));
        int height = Math.max(dp(101), available / rows);
        int width = MeasureSpec.getSize(widthSpec) / grid.getColumnCount();
        if (width > 2 * gap && (rowHeight != height || columnWidth != width)) {
            rowHeight = height;
            columnWidth = width;
            for (int i = 0; i < grid.getChildCount(); i++) {
                View tile = grid.getChildAt(i);
                GridLayout.LayoutParams params = (GridLayout.LayoutParams) tile.getLayoutParams();
                params.width = width - 2 * gap;
                params.height = height - 2 * gap;
                tile.setLayoutParams(params);
            }
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
        if (rowHeight == 0) return super.computeScrollDeltaToGetChildRectOnScreen(rect);
        int top = rect.top / rowHeight * rowHeight;
        if (top < getScrollY()) return top - getScrollY();
        if (top + rowHeight > getScrollY() + getHeight()) {
            int visibleRows = Math.max(1, getHeight() / rowHeight);
            return top - (visibleRows - 1) * rowHeight - getScrollY();
        }
        return 0;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
