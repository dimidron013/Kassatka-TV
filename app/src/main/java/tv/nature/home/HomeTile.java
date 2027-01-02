package tv.nature.home;

import android.content.Context;
import android.graphics.Color;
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
    private TileSurface surface;
    private int tileWidth;

    HomeTile(Context context) {
        super(context);
    }

    static final class Geometry {
        final int width, height, inset, verticalInset;

        Geometry(int square,int inset) {
            width=height=square;
            this.inset=verticalInset=inset;
        }

        Geometry(int slot, int gap, int inset) {
            this.inset=inset;
            verticalInset=Math.round(inset * 9f / 16f);
            // Round the artwork first. Independent rounding of the slot and the
            // margins can leave a strip of background beside a FIT_CENTER banner.
            int units=Math.max(1,Math.min((slot-2*inset)/16,Math.round((slot-gap)/16f)));
            width=16*units+2*inset;
            height=9*units+2*verticalInset;
        }
    }

    void bind(String pkg, String name, Geometry geometry, AppIconLoader loader) {
        tileWidth = geometry.width;
        setContentDescription(name);
        surface = addSurface(this, geometry, dp(2));
        if (geometry.width==geometry.height) {
            ImageView image=new ImageView(getContext());
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            surface.addView(image,new LayoutParams(-1,-1));
            loader.load(image,pkg);
        } else loader.loadBanner(this, pkg);
    }

    private static TileSurface addSurface(FrameLayout tile, Geometry geometry, int ringWidth) {
        int inset=geometry.inset, verticalInset=geometry.verticalInset;
        int radius = Math.max(0, Math.round(geometry.width * 0.095f) - inset);
        if(geometry.width==geometry.height) radius=Math.round((geometry.width-2*inset)*.27f);
        // The banner margins preserve 16:9. Grow the focus shape from the artwork
        // equally on every side, independent of the surrounding slot.
        int stroke = Math.min(ringWidth, verticalInset);
        // Fit a dark separator inside the existing margins, keeping the banner at 16:9.
        int gap = Math.min(Math.max(1, ringWidth / 2), verticalInset - stroke);
        int outset = stroke + gap;
        GradientDrawable ring = new GradientDrawable();
        ring.setColor(SoftLight.INK);
        ring.setStroke(stroke, geometry.width==geometry.height ? Color.WHITE : 0xff92f8e9);
        ring.setCornerRadius(radius + gap + stroke / 2f);
        StateListDrawable focus = new StateListDrawable();
        focus.addState(new int[]{android.R.attr.state_focused}, new InsetDrawable(ring,
                inset - outset, verticalInset - outset, inset - outset, verticalInset - outset));
        tile.setBackground(focus);
        // InsetDrawable also reports the inset as padding. The artwork owns its margins.
        tile.setPadding(0, 0, 0, 0);
        tile.setDefaultFocusHighlightEnabled(false);

        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF28394E, 0xFF101B2C});
        TileSurface surface = new TileSurface(tile.getContext(), radius, background);
        LayoutParams artwork = new LayoutParams(-1, -1);
        artwork.setMargins(inset, verticalInset, inset, verticalInset);
        tile.addView(surface, artwork);
        return surface;
    }

    void showArtwork(String pkg, Bitmap artwork, AppIconLoader loader) {
        if (artwork != null) {
            // Allow one source pixel of aspect rounding. Wider or narrower
            // images still need a fill around their fitted bounds.
            if (!artwork.hasAlpha() && Math.abs(artwork.getWidth()*9-artwork.getHeight()*16)<=9)
                surface.removeUnderlay();
            ImageView banner = new ImageView(getContext());
            banner.setScaleType(ImageView.ScaleType.FIT_CENTER);
            banner.setImageBitmap(artwork);
            surface.addView(banner, new LayoutParams(-1, -1));
            if (isFocused() && reflection != null) reflection.invalidate();
            return;
        }

        int width = tileWidth;
        LinearLayout fallback = new LinearLayout(getContext());
        fallback.setGravity(Gravity.CENTER);
        fallback.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(width * 0.06f);
        fallback.setPadding(padding, 0, padding, 0);
        surface.addView(fallback, new LayoutParams(-1, -1));
        if (isFocused() && reflection != null) reflection.invalidate();

        ImageView icon = new ImageView(getContext());
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int size = Math.round(width * 0.245f);
        fallback.addView(icon, new LinearLayout.LayoutParams(size, size));

        TextView label = new TextView(getContext());
        label.setText(getContentDescription());
        label.setTextColor(Color.WHITE);
        SoftLight.type(label,650);
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(2);
        label.setIncludeFontPadding(false);
        label.setEllipsize(TextUtils.TruncateAt.END);
        int maxSize = Math.round(width * 0.115f);
        label.setAutoSizeTextTypeUniformWithConfiguration(
                Math.max(1, maxSize / 2), maxSize, 1, TypedValue.COMPLEX_UNIT_PX);
        // Leave room for two Manrope lines before auto-size starts shrinking the title.
        fallback.addView(label, new LinearLayout.LayoutParams(-1, Math.round(width * 0.245f)));
        loader.load(icon, pkg);
    }

    void refreshReflection() {
        if (reflection != null && isFocused()) {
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
