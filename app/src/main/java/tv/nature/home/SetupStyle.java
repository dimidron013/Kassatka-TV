package tv.nature.home;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.TextAppearanceSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Visual states of the setup wizard and the standalone weather picker. */
final class SetupStyle {
    private SetupStyle() {}

    private static int dp(View v,int n) {
        return Math.round(v.getResources().getDisplayMetrics().density*n);
    }

    static LinearLayout progress(Context c) {
        LinearLayout strip=new LinearLayout(c);
        strip.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        strip.setTag("setupProgress");
        for (int i=0;i<3;i++) {
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(strip,4),1);
            if (i>0) lp.setMarginStart(dp(strip,6));
            strip.addView(new View(c),lp);
        }
        strip.setPadding(0,0,0,dp(strip,12));
        return strip;
    }

    static void step(LinearLayout strip,int step) {
        strip.setVisibility(step==0?View.GONE:View.VISIBLE);
        if (step==0) return;
        for (int i=0;i<strip.getChildCount();i++) {
            View bar=strip.getChildAt(i);
            bar.setBackground(SoftLight.plate(strip.getContext(),i<step?SoftLight.MINT:0x40496680,3));
        }
    }

    static void note(TextView text,int icon,int tint) {
        text.setTextSize(14);
        text.setTextColor(SoftLight.TEXT);
        text.setGravity(Gravity.CENTER_VERTICAL);
        text.setBackground(SoftLight.plate(text.getContext(),0xe5172b40,12));
        int x=dp(text,14),y=dp(text,8);
        text.setPadding(x,y,x,y);
        ServiceUi.icon(text,icon,tint,21);
        ((LinearLayout.LayoutParams)text.getLayoutParams()).bottomMargin=dp(text,9);
    }

    static void tip(TextView text,int icon) {
        note(text,icon,SoftLight.MINT);
        text.setTextSize(15);
        text.setLineSpacing(dp(text,2),1f);
        text.setMinHeight(dp(text,64));
        SoftLight.type(text,550);
    }

    static void instructions(TextView text) {
        int pad=dp(text,14);
        text.setPadding(pad,dp(text,11),pad,dp(text,11));
        text.setBackground(SoftLight.plate(text.getContext(),0xe5172b40,12));
        text.setTextColor(SoftLight.TEXT);
        text.setLineSpacing(dp(text,3),1f);
        ((LinearLayout.LayoutParams)text.getLayoutParams()).bottomMargin=dp(text,10);
        SpannableString lines=new SpannableString(text.getText());
        int start=0;
        for (String line:lines.toString().split("\n")) {
            int end=start+line.length();
            if (line.length()>2 && Character.isDigit(line.charAt(0)) && line.charAt(1)=='.') {
                lines.setSpan(new ForegroundColorSpan(SoftLight.MINT),start,start+2,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                lines.setSpan(new LeadingMarginSpan.Standard(0,dp(text,16)),start,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            start=end+1;
        }
        text.setText(lines);
    }

    static void savedCity(TextView text,String caption,String place) {
        note(text,R.drawable.setup_pin,SoftLight.MINT);
        SpannableString label=new SpannableString(caption+"\n"+place);
        label.setSpan(new ForegroundColorSpan(SoftLight.SOFT),0,caption.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setSpan(new RelativeSizeSpan(1.3f),caption.length()+1,label.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setText(label);
        text.setPadding(dp(text,16),dp(text,12),dp(text,16),dp(text,12));
        SoftLight.type(text,600);
    }

    static void searchHint(TextView text,boolean warning) {
        text.setTextColor(warning?SoftLight.GOLD:SoftLight.SOFT);
        if (warning) ServiceUi.icon(text,R.drawable.service_warning,SoftLight.GOLD,19);
        else text.setCompoundDrawablesRelative(null,null,null,null);
    }

    static void result(TextView text,WeatherPlaces.Place place) {
        SpannableString name=new SpannableString(place.label());
        if (name.length()>place.name.length()) {
            ColorStateList colors=SoftLight.colors(SoftLight.SOFT,SoftLight.SUB_INK,SoftLight.FOCUS);
            name.setSpan(new TextAppearanceSpan(null,0,-1,colors,null),place.name.length(),name.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        text.setText(name);
    }

    // Keep the two existing text nodes independently accessible within one visual card.
    static void city(TextView name,TextView forecast,WeatherPlaces.Place place) {
        int pad=dp(name,16),r=dp(name,14);
        GradientDrawable top=SoftLight.plate(name.getContext(),0xf2193349,0);
        top.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        name.setBackground(top);
        name.setTextSize(22);
        SpannableString label=new SpannableString(place.label());
        if (label.length()>place.name.length()) {
            int start=place.name.length();
            label.setSpan(new RelativeSizeSpan(.70f),start,label.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            label.setSpan(new ForegroundColorSpan(SoftLight.SOFT),start,label.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        name.setText(label);
        SoftLight.type(name,700);
        name.setTextColor(SoftLight.TEXT);
        name.setPadding(pad,pad,pad,dp(name,6));
        ServiceUi.icon(name,R.drawable.setup_pin,SoftLight.MINT,25);
        GradientDrawable bottom=SoftLight.plate(name.getContext(),0xf2193349,0);
        bottom.setCornerRadii(new float[]{0,0,0,0,r,r,r,r});
        forecast.setBackground(bottom);
        forecast.setPadding(pad,0,pad,pad);
        forecast.setTextSize(15);
        forecast.setGravity(Gravity.CENTER_VERTICAL);
        forecast.setMinHeight(dp(name,50));
        ((LinearLayout.LayoutParams)forecast.getLayoutParams()).bottomMargin=dp(name,14);
        ServiceUi.icon(forecast,R.drawable.setup_temperature,SoftLight.SOFT,25);
    }

    static void forecast(TextView text,String line,String value,int icon,boolean available) {
        SpannableString label=new SpannableString(line);
        int start=line.lastIndexOf(value);
        int tint=available?SoftLight.MINT:SoftLight.GOLD;
        if (start>=0) {
            label.setSpan(new ForegroundColorSpan(tint),start,start+value.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (available) label.setSpan(new RelativeSizeSpan(1.42f),start,start+value.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        text.setText(label);
        ServiceUi.icon(text,icon==0?R.drawable.setup_temperature:icon,tint,25);
    }
}
