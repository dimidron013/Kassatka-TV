package tv.nature.home;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.TextView;

/** Overlay geometry follows the video viewport. All dimensions here are in pixels. */
final class IptvAirStyle {
    private IptvAirStyle() {}

    static void icon(TextView text,int resource,int size,int gap,int color){
        Drawable icon=text.getContext().getDrawable(resource).mutate();
        icon.setBounds(0,0,size,size);
        icon.setTintList(SoftLight.colors(color,SoftLight.INK,SoftLight.FOCUS));
        text.setCompoundDrawablesRelative(icon,null,null,null);
        text.setCompoundDrawablePadding(gap);
    }

    static void number(TextView text,String digits,String channel,boolean error,int size){
        String value=digits.isEmpty()?"—":digits;
        SpannableString line=new SpannableString(channel.isEmpty()?value:value+"   "+channel);
        line.setSpan(new AbsoluteSizeSpan(size),0,value.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int color=error?SoftLight.ERROR:digits.isEmpty()?SoftLight.SOFT:SoftLight.MINT;
        line.setSpan(new ForegroundColorSpan(color),0,value.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setText(line);
    }

    static GradientDrawable plate(int color,int radius){
        GradientDrawable shape=new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(radius);
        return shape;
    }

    static void tile(View view,int color,int radius){
        GradientDrawable shape=plate(color,radius);
        shape.setColor(SoftLight.colors(color,SoftLight.PAPER,SoftLight.FOCUS));
        view.setBackground(shape);
        view.setDefaultFocusHighlightEnabled(false);
    }
}
