package tv.nature.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/** Keep the banner, focus outline and vertical spacing stable while navigating. */
final class CatalogTile extends FrameLayout {
    static final int NEUTRAL = 0xFF2C4158;
    private final FrameLayout surface;
    private final View outline;
    private final boolean compact;
    private final boolean phone;
    private final int stroke;
    private ColorDrawable pinShade;
    private Drawable star;
    private CatalogIndex.Entry pending;
    private boolean openingFocus;

    CatalogTile(Context context,CatalogIndex.Entry item) {
        this(context,item.name,false);
        pending=item;
    }

    // Hidden utilities need no icon requests until their tab is actually opened.
    void bindArtwork(AppIconLoader loader) {
        if (pending==null) return;
        loader.loadIndexedTile(this,pending.pkg,pending.key);
        pending=null;
    }

    CatalogTile(Context context, String pkg, String name, String key, AppIconLoader loader) {
        this(context,name,true);
        loader.loadIndexedTile(this,pkg,key);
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
        phone=PhoneLayout.active(context);
        setId(View.generateViewId());
        setFocusable(true);
        setDefaultFocusHighlightEnabled(false);
        setClickable(true);
        setContentDescription(name);
        int radius = dp(phone?compact?10:15:compact?7:10);
        outline = new View(context);
        GradientDrawable ring = new GradientDrawable();
        int line = dp(2);
        stroke = line + Math.max(1, dp(1));
        ring.setColor(SoftLight.INK);
        ring.setStroke(line, Color.WHITE);
        ring.setCornerRadius(radius + stroke - line / 2f);
        outline.setBackground(ring);
        outline.setVisibility(INVISIBLE);
        LayoutParams frame = new LayoutParams(-1, -1, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        addView(outline, frame);
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(NEUTRAL);
        surface = new TileSurface(context, radius, fill);
        LayoutParams art = new LayoutParams(-1, -1, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        addView(surface, art);
        if (phone && !compact) {
            TextView title=new TextView(context);
            title.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            title.setText(name);
            title.setTextColor(SoftLight.TEXT);
            title.setIncludeFontPadding(false);
            title.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setShadowLayer(dp(3),0,dp(1),Color.BLACK);
            SoftLight.type(title,550);
            title.setAutoSizeTextTypeUniformWithConfiguration(11,13,1,TypedValue.COMPLEX_UNIT_DIP);
            addView(title,new LayoutParams(-1,dp(35),Gravity.BOTTOM));
        }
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
                phone?dp(compact?46:54):Math.round(available * 16f / 9f)));
        int height = phone?width:Math.round(width * 9f / 16f);
        if (phone) {
            int y=compact?(slot-height)/2:dp(8);
            ((LayoutParams)surface.getLayoutParams()).topMargin=y;
            ((LayoutParams)outline.getLayoutParams()).topMargin=y-stroke;
        }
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
        if (phone) {
            ImageView image=new ImageView(getContext());
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            if(fallback==null) {
                image.setImageResource(drawable);
                int pad=dp(compact?8:11);
                image.setPadding(pad,pad,pad,pad);
            } else image.setImageBitmap(fallback);
            surface.addView(image,new LayoutParams(-1,-1));
            refreshFocus();
            return;
        }
        // A single label avoids a weighted row and an extra measure per app.
        String name=getContentDescription().toString();
        TextView label=new TextView(getContext());
        SoftLight.type(label,600);
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP,11);
        // Reserve more of the two lines for names wider than two typical 80dp text columns.
        boolean wide=label.getPaint().measureText(name)>dp(160);
        int size=dp(wide ? 20 : compact ? 23 : 24);
        Drawable icon=fallback==null ? getContext().getDrawable(drawable)
                : new BitmapDrawable(getResources(),fallback);
        int w=icon.getIntrinsicWidth(), h=icon.getIntrinsicHeight();
        if (w>0 && h>0 && w!=h) {
            float fit=size/(float)Math.max(w,h);
            int dx=size-Math.max(1,Math.round(w*fit)), dy=size-Math.max(1,Math.round(h*fit));
            icon=new InsetDrawable(icon,dx/2,dy/2,dx-dx/2,dy-dy/2);
        }
        icon.setBounds(0,0,size,size);
        int pad=dp(wide ? 4 : 6);
        label.setPadding(pad,0,pad,0);
        label.setCompoundDrawablesRelative(icon,null,null,null);
        label.setCompoundDrawablePadding(dp(wide ? 4 : 5));
        label.setText(name);
        label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        label.setTextColor(SoftLight.TEXT);
        label.setMaxLines(name.contains(" ") ? 2 : 1);
        label.setIncludeFontPadding(false);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setAutoSizeTextTypeUniformWithConfiguration(compact ? 9 : wide ? 10 : 11, compact ? 12 : 14,
                1, TypedValue.COMPLEX_UNIT_DIP);
        surface.addView(label,new LayoutParams(-1,-1));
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

    void requestOpeningFocus() {
        openingFocus=true;
        try { requestFocus(); }
        finally { openingFocus=false; }
    }

    void focusChanged(boolean focused) {
        refreshFocus();
        float scale = focused ? 1.022f : 1f;
        if (isLaidOut() && !openingFocus) {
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
        int size = phone?dp(17):Math.min(star.getIntrinsicWidth(), surface.getHeight() / 4);
        int inset = size / 4;
        int right = surface.getRight() - inset, top = surface.getTop() + inset;
        star.setBounds(right - size, top, right, top + size);
        star.draw(canvas);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
