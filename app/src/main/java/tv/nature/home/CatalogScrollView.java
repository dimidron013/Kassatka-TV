package tv.nature.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Picture;
import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.View;
import android.widget.GridLayout;
import android.widget.ScrollView;

/** Fit complete rows into the space left by the header and optional editor. */
final class CatalogScrollView extends ScrollView {
    final GridLayout grid;
    private final int gap;
    private final boolean phone;
    private int rowHeight;
    private int columnWidth;
    private Bitmap page;
    private boolean opening;
    private final Paint filter=new Paint(Paint.FILTER_BITMAP_FLAG);

    CatalogScrollView(Context context) {
        super(context);
        setFocusable(false);
        phone=PhoneLayout.active(context);
        setSmoothScrollingEnabled(phone);
        setVerticalScrollBarEnabled(false);
        setVerticalFadingEdgeEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        gap = dp(2);
        grid = new GridLayout(context) {
            @Override protected void dispatchDraw(Canvas canvas) {
                if (!opening || page==null || !canvas.isHardwareAccelerated() || getWidth()!=page.getWidth()
                        || CatalogScrollView.this.getHeight()!=page.getHeight()
                        || CatalogScrollView.this.getScrollY()!=0
                        || getChildCount()==0 || (hasFocus() && !getChildAt(0).hasFocus())) {
                    super.dispatchDraw(canvas);
                    return;
                }
                canvas.drawBitmap(page,0,0,filter);
                // The focused settings shortcut remains live during the whole transition.
                drawChild(canvas,getChildAt(0),getDrawingTime());
            }
        };
        int width=getResources().getConfiguration().screenWidthDp;
        grid.setColumnCount(phone?PhoneLayout.columns(width):width>=800?6:5);
        addView(grid, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    void addTile(View tile) {
        dropPage();
        columnWidth = 0; // Recalculate bounds after a visibility change, even at the same viewport size.
        int index = grid.getChildCount();
        GridLayout.LayoutParams params = new GridLayout.LayoutParams();
        params.setMargins(gap, gap, gap, gap);
        grid.addView(tile, params);
        tile.setOnKeyListener((v, key, event) ->
                event.getAction() == KeyEvent.ACTION_DOWN && move(index, key));
    }

    // Only the visible area, in native pixels. The rest of the grid remains
    // navigable and the first input immediately hands drawing back to it.
    Picture recordPage() {
        int w=grid.getWidth(),h=getHeight();
        if (w<=0 || h<=0 || (long)w*h>1_600_000 || grid.getChildCount()<2) return null;
        Picture picture=new Picture();
        Canvas canvas=picture.beginRecording(w,h);
        for (int i=1;i<grid.getChildCount();i++) {
            View child=grid.getChildAt(i);
            if (child.getTop()>=h) break;
            int save=canvas.save();
            canvas.translate(child.getLeft(),child.getTop());
            child.draw(canvas);
            canvas.restoreToCount(save);
        }
        picture.endRecording();
        return picture;
    }

    void setPage(Bitmap image) {
        page=image;
    }

    boolean beginOpening() {
        opening=page!=null;
        if (opening) grid.invalidate();
        return opening;
    }

    void finishOpening() {
        if (!opening) return;
        opening=false;
        grid.invalidate();
    }

    void dropPage() {
        finishOpening();
        page=null;
    }

    // TV shows up to four full rows. Phones scroll a variable number of fixed-height rows.
    void bindVisible(AppIconLoader loader) {
        int cols=grid.getColumnCount();
        int row=rowHeight>0 ? getScrollY()/rowHeight : 0;
        int first=Math.max(0,row-1)*cols;
        int ahead=phone?2+(getHeight()+dp(107))/dp(108):5;
        int end=Math.min(grid.getChildCount(),(row+ahead)*cols);
        for (int i=first;i<end;i++)
            ((CatalogTile)grid.getChildAt(i)).bindArtwork(loader);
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
        int height = phone?dp(108):Math.max(dp(101), available / rows);
        int width = MeasureSpec.getSize(widthSpec) / grid.getColumnCount();
        if (width > 2 * gap && (rowHeight != height || columnWidth != width)) {
            rowHeight = height;
            columnWidth = width;
            for (int i = 0; i < grid.getChildCount(); i++) {
                View tile = grid.getChildAt(i);
                GridLayout.LayoutParams params = (GridLayout.LayoutParams) tile.getLayoutParams();
                // The grid reads these same params during the upcoming measure. Do not
                // propagate a requestLayout for every tile from inside onMeasure.
                params.width = width - 2 * gap;
                params.height = height - 2 * gap;
                tile.forceLayout();
            }
            grid.forceLayout();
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
