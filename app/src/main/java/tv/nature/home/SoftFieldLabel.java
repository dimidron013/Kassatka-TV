package tv.nature.home;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.widget.EditText;

/** Retain the native hint and input semantics. Only the public label is drawn. */
final class SoftFieldLabel extends Drawable implements TextWatcher {
    private final EditText field;
    private final TextPaint paint=new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
    private final String label;
    private String visible="";
    private boolean filled;

    static void attach(EditText field,String label) {
        SoftFieldLabel caption=new SoftFieldLabel(field,label);
        field.addTextChangedListener(caption);
        field.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if (r-l!=or-ol) caption.update();
        });
        caption.update();
    }

    private SoftFieldLabel(EditText field,String label) {
        this.field=field;
        this.label=label;
        paint.setTypeface(SoftLight.face(field.getContext(),600));
        paint.setTextSize(field.getTextSize()*.84f);
    }

    private void update() {
        filled=field.length()!=0;
        int available=field.getWidth()-field.getPaddingLeft()-field.getPaddingRight();
        if (available<=0) return;
        visible=TextUtils.ellipsize(label,paint,available*.38f,TextUtils.TruncateAt.END).toString();
        setBounds(0,0,(int)Math.ceil(paint.measureText(visible)),(int)Math.ceil(paint.getFontSpacing()));
        field.setCompoundDrawablePadding(filled?Math.round(paint.getTextSize()):0);
        field.setCompoundDrawablesRelative(filled?this:null,null,null,null);
    }

    @Override public void draw(Canvas canvas) {
        paint.setColor(field.isFocused()?SoftLight.MINT:SoftLight.SOFT);
        canvas.drawText(visible,0,getBounds().exactCenterY()-(paint.ascent()+paint.descent())/2,paint);
    }
    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    @Override public void beforeTextChanged(CharSequence text,int start,int count,int after) {}
    @Override public void onTextChanged(CharSequence text,int start,int before,int count) {}
    @Override public void afterTextChanged(Editable text) {
        if (filled!=(text.length()!=0)) update();
    }
}
