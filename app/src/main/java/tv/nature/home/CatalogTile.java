package tv.nature.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Keep the banner, focus outline and vertical spacing stable while navigating. */
final class CatalogTile extends FrameLayout {
    static final int NEUTRAL = 0xFF2C4158;
    private final FrameLayout surface;
    private final View outline;
    private final boolean compact;
    private final int stroke;
    private ColorDrawable pinShade;
    private Drawable star;

    CatalogTile(Context context, String pkg, String name, boolean compact, AppIconLoader loader) {
        super(context);
        this.compact = compact;
        setId(View.generateViewId());
        setFocusable(true);
        setDefaultFocusHighlightEnabled(false);
        setClickable(true);
        setContentDescription(name);
        int radius = dp(compact ? 7 : 10);
        outline = new View(context);
        GradientDrawable ring = new GradientDrawable();
        stroke = dp(2.5f);
        ring.setColor(Color.WHITE);
        ring.setCornerRadius(radius + stroke);
        outline.setBackground(ring);
        outline.setVisibility(INVISIBLE);
        LayoutParams frame = new LayoutParams(-1, -1, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        frame.topMargin = dp(4) - stroke;
        addView(outline, frame);
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(NEUTRAL);
        surface = new TileSurface(context, radius, fill);
        LayoutParams art = new LayoutParams(-1, -1, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        art.topMargin = dp(4);
        addView(surface, art);
        loader.loadCatalogTile(this, pkg);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int border = 2 * dp(4);
        int available = MeasureSpec.getSize(heightSpec) - border - (compact ? 0 : dp(24));
        int width = Math.max(1, Math.min(MeasureSpec.getSize(widthSpec) - border,
                Math.round(available * 16f / 9f)));
        int height = Math.round(width * 9f / 16f);
        surface.getLayoutParams().width = width;
        surface.getLayoutParams().height = height;
        outline.getLayoutParams().width = width + 2 * stroke;
        outline.getLayoutParams().height = height + 2 * stroke;
        super.onMeasure(widthSpec, heightSpec);
    }

    void show(Bitmap artwork, Bitmap fallback, int color) {
        ImageView image = new ImageView(getContext());
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (artwork != null) {
            image.setImageBitmap(artwork);
            surface.addView(image, new LayoutParams(-1, -1));
            refreshFocus();
            return;
        }
        ((GradientDrawable) surface.getBackground()).setColor(color);
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        int pad = dp(compact ? 6 : 8);
        row.setPadding(pad, 0, pad, 0);
        surface.addView(row, new LayoutParams(-1, -1));
        if (fallback == null) image.setImageResource(R.drawable.catalog_placeholder);
        else image.setImageBitmap(fallback);
        int size = dp(compact ? 23 : 30);
        row.addView(image, new LinearLayout.LayoutParams(size, size));
        TextView label = new TextView(getContext());
        label.setText(getContentDescription());
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        label.setTextColor(Color.WHITE);
        label.setMaxLines(getContentDescription().toString().contains(" ") ? 2 : 1);
        label.setIncludeFontPadding(false);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setAutoSizeTextTypeUniformWithConfiguration(compact ? 9 : 11, compact ? 12 : 14,
                1, TypedValue.COMPLEX_UNIT_DIP);
        LinearLayout.LayoutParams text = new LinearLayout.LayoutParams(0, -1, 1);
        text.leftMargin = dp(compact ? 5 : 7);
        row.addView(label, text);
    }

    void setPinned(boolean pinned) {
        if (compact || pinned == (pinShade != null)) return;
        pinShade = pinned ? new ColorDrawable(Color.BLACK) : null;
        surface.setForeground(pinShade);
        star = pinned ? getContext().getDrawable(R.drawable.catalog_star) : null;
        invalidate();
        if (android.os.Build.VERSION.SDK_INT >= 30) setStateDescription(pinned ? UiLanguage.text(R.string.ui_on_home,"На главной") : null);
        refreshFocus();
    }

    void refreshFocus() {
        if (pinShade != null) pinShade.setColor(isFocused() ? Color.TRANSPARENT : 0x40000000);
        outline.setVisibility(isFocused() ? VISIBLE : INVISIBLE);
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (star == null) return;
        int size = Math.min(star.getIntrinsicWidth(), surface.getHeight() / 4);
        int inset = size / 4;
        int right = surface.getRight() - inset, top = surface.getTop() + inset;
        star.setBounds(right - size, top, right, top + size);
        star.draw(canvas);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
