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
        this(context,name,compact);
        loader.loadCatalogTile(this,pkg,null);
    }

    CatalogTile(Context context, android.content.pm.ActivityInfo activity, String name, AppIconLoader loader) {
        this(context,name,false);
        loader.loadCatalogTile(this,activity.packageName,activity);
    }

    static CatalogTile settings(Context context) {
        CatalogTile tile=new CatalogTile(context,context.getString(R.string.catalog_settings),false);
        tile.showRow(null,R.drawable.catalog_settings);
        GradientDrawable bg=(GradientDrawable)tile.surface.getBackground();
        bg.setOrientation(GradientDrawable.Orientation.TL_BR);
        bg.setColors(new int[]{0xFF315F8A,0xFF15314D});
        tile.setOnFocusChangeListener((v,focused)->tile.focusChanged(focused));
        return tile;
    }

    private CatalogTile(Context context,String name,boolean compact) {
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
        addView(outline, frame);
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(NEUTRAL);
        surface = new TileSurface(context, radius, fill);
        LayoutParams art = new LayoutParams(-1, -1, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        addView(surface, art);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int inset = dp(4);
        int border = 2 * inset;
        int slot = MeasureSpec.getSize(heightSpec);
        // The focused outline rises most during takeoff, while the tile is stretched.
        // Use the spare space below the banner so any row can jump at the scroll edge.
        int top = compact ? inset : Math.max(inset, (int) Math.ceil(slot * .125f) + stroke);
        ((LayoutParams) surface.getLayoutParams()).topMargin = top;
        ((LayoutParams) outline.getLayoutParams()).topMargin = top - stroke;
        int available = slot - Math.max(border + (compact ? 0 : dp(24)), top + inset);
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
        if (artwork != null) {
            ImageView image = new ImageView(getContext());
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setImageBitmap(artwork);
            surface.addView(image, new LayoutParams(-1, -1));
            refreshFocus();
            return;
        }
        ((GradientDrawable) surface.getBackground()).setColor(color);
        showRow(fallback,R.drawable.catalog_placeholder);
    }

    private void showRow(Bitmap fallback,int drawable) {
        ImageView image = new ImageView(getContext());
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        int pad = dp(compact ? 6 : 8);
        row.setPadding(pad, 0, pad, 0);
        surface.addView(row, new LayoutParams(-1, -1));
        if (fallback == null) image.setImageResource(drawable);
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

    void focusChanged(boolean focused) {
        refreshFocus();
        float scale = focused ? 1.022f : 1f;
        if (isLaidOut()) {
            TvMotion.focus(this, scale);
        } else {
            // The whole grid is already scaling in. Keep its first texture stable.
            animate().cancel();
            setScaleX(scale);
            setScaleY(scale);
        }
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
