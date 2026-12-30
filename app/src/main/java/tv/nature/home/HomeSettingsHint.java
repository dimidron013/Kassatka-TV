package tv.nature.home;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Shader;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A passive first-run callout. The clock and weather can change the anchor position. */
final class HomeSettingsHint extends FrameLayout {
    private final View anchor;
    private final LinearLayout bubble;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final Rect bounds = new Rect();
    private final Rect gradientBounds = new Rect();

    HomeSettingsHint(View anchor) {
        super(anchor.getContext());
        this.anchor = anchor;
        setWillNotDraw(false);
        bubble = new LinearLayout(getContext());
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setPadding(dp(18), dp(14), dp(18), dp(15));
        TextView title = new TextView(getContext());
        title.setText(R.string.ui_control_center);
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        SoftLight.type(title,700);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setCompoundDrawablesWithIntrinsicBounds(R.drawable.quick_control, 0, 0, 0);
        title.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(SoftLight.MINT));
        title.setCompoundDrawablePadding(dp(7));
        bubble.addView(title);
        TextView body = new TextView(getContext());
        body.setPadding(0, dp(6), 0, 0);
        SoftLight.type(body,500);
        body.setTextColor(SoftLight.SOFT);
        body.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        body.setText(getResources().getString(R.string.home_settings_hint,
                getResources().getString(R.string.ui_all_kassatka_tv_settings)));
        bubble.addView(body);
        addView(bubble, new LayoutParams(-2, -2));
        setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @Override protected void onMeasure(int width, int height) {
        int w = MeasureSpec.getSize(width), h = MeasureSpec.getSize(height);
        setMeasuredDimension(w, h);
        bubble.measure(MeasureSpec.makeMeasureSpec(Math.max(1, Math.min(dp(295), w - dp(32))), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.AT_MOST));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        anchor.getDrawingRect(bounds);
        ((FrameLayout)getParent()).offsetDescendantRectToMyCoords(anchor, bounds);
        int x = bounds.centerX();
        int right = Math.min(getWidth() - dp(16), x + dp(90));
        int left = Math.max(dp(16), right - bubble.getMeasuredWidth());
        right = left + bubble.getMeasuredWidth();
        int top = bounds.bottom + dp(8), bottom = top + bubble.getMeasuredHeight();
        bubble.layout(left, top, right, bottom);
        int radius = dp(15);
        x = Math.max(left + dp(24), Math.min(right - dp(24), x));
        shape.reset();
        shape.moveTo(left + radius, top);
        shape.lineTo(x - dp(10), top);
        shape.lineTo(x, top - dp(10));
        shape.lineTo(x + dp(10), top);
        shape.arcTo(right-2*radius, top, right, top+2*radius, -90, 90, false);
        shape.arcTo(right-2*radius, bottom-2*radius, right, bottom, 0, 90, false);
        shape.arcTo(left, bottom-2*radius, left+2*radius, bottom, 90, 90, false);
        shape.arcTo(left, top, left+2*radius, top+2*radius, 180, 90, false);
        shape.close();
        if (gradientBounds.left!=left || gradientBounds.top!=top
                || gradientBounds.right!=right || gradientBounds.bottom!=bottom) {
            gradientBounds.set(left,top,right,bottom);
            updateGradient();
        }
        invalidate();
    }

    private void updateGradient() {
        paint.setShader(new LinearGradient(gradientBounds.left, gradientBounds.top,
                gradientBounds.right, gradientBounds.bottom, 0xF71B3756, 0xF50B2039, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawPath(shape, paint);
    }
}
