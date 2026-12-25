package tv.nature.home;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.graphics.Bitmap;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Keep the focus ring outside the artwork, including on near-white banners. */
final class HomeTile extends FrameLayout {
    TileReflection reflection;
    private FrameLayout surface;
    private int tileWidth;

    HomeTile(Context context) {
        super(context);
    }

    void bind(String pkg, String name, int width, AppIconLoader loader) {
        tileWidth = width;
        setContentDescription(name);
        surface = addSurface(this, width, dp(5), dp(2), false);
        loader.loadBanner(this, pkg);
    }

    static FrameLayout addSurface(FrameLayout tile, int width, int inset, int ringWidth, boolean shortcut) {
        int verticalInset = Math.round(inset * 9f / 16f);
        int radius = Math.max(0, Math.round(width * 0.095f) - inset);
        // The banner margins preserve 16:9. Grow the focus shape from the artwork
        // equally on every side, independent of the surrounding slot.
        int stroke = Math.min(ringWidth, verticalInset);
        GradientDrawable ring = new GradientDrawable();
        ring.setColor(Color.WHITE);
        ring.setCornerRadius(radius + stroke);
        StateListDrawable focus = new StateListDrawable();
        focus.addState(new int[]{android.R.attr.state_focused}, new InsetDrawable(ring,
                inset - stroke, verticalInset - stroke, inset - stroke, verticalInset - stroke));
        tile.setBackground(focus);
        // InsetDrawable also reports the inset as padding. The artwork owns its margins.
        tile.setPadding(0, 0, 0, 0);
        tile.setDefaultFocusHighlightEnabled(false);

        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                shortcut ? new int[]{0xEA34495F, 0xF3162337} : new int[]{0xFF28394E, 0xFF101B2C});
        FrameLayout surface = new TileSurface(tile.getContext(), radius, background);
        LayoutParams artwork = new LayoutParams(-1, -1);
        artwork.setMargins(inset, verticalInset, inset, verticalInset);
        tile.addView(surface, artwork);
        return surface;
    }

    void showArtwork(String pkg, Bitmap artwork, AppIconLoader loader) {
        if (artwork != null) {
            ImageView banner = new ImageView(getContext());
            banner.setScaleType(ImageView.ScaleType.FIT_CENTER);
            banner.setImageBitmap(artwork);
            surface.addView(banner, new LayoutParams(-1, -1));
            refreshReflection();
            return;
        }

        int width = tileWidth;
        LinearLayout fallback = new LinearLayout(getContext());
        fallback.setGravity(Gravity.CENTER);
        fallback.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(width * 0.06f);
        fallback.setPadding(padding, 0, padding, 0);
        surface.addView(fallback, new LayoutParams(-1, -1));
        if (reflection != null) reflection.invalidate();

        ImageView icon = new ImageView(getContext());
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int size = Math.round(width * 0.265f);
        fallback.addView(icon, new LinearLayout.LayoutParams(size, size));

        TextView label = new TextView(getContext());
        label.setText(getContentDescription());
        label.setTextColor(Color.WHITE);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(2);
        label.setIncludeFontPadding(false);
        label.setEllipsize(TextUtils.TruncateAt.END);
        int maxSize = Math.round(width * 0.115f);
        label.setAutoSizeTextTypeUniformWithConfiguration(
                Math.max(1, maxSize / 2), maxSize, 1, TypedValue.COMPLEX_UNIT_PX);
        fallback.addView(label, new LinearLayout.LayoutParams(-1, Math.round(width * 0.20f)));
        loader.load(icon, pkg);
    }

    void refreshReflection() {
        if (reflection != null) {
            reflection.animate().cancel();
            reflection.setAlpha(0f);
            reflection.align();
            reflection.animate().alpha(1f).setDuration(155).start();
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
