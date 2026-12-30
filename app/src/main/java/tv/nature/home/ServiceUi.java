package tv.nature.home;

import android.graphics.drawable.Drawable;
import android.widget.TextView;

/** Local accents for service panels. Never change selection, focus or the label itself. */
final class ServiceUi {
    private ServiceUi() {}

    static void icon(TextView text,int resource,int tint,int size) {
        Drawable icon=text.getContext().getDrawable(resource).mutate();
        int side=dp(text,size);
        icon.setBounds(0,0,side,side);
        text.setCompoundDrawablesRelative(icon,null,null,null);
        text.setCompoundDrawablePadding(dp(text,11));
        text.setCompoundDrawableTintList(SoftLight.colors(tint,SoftLight.INK,SoftLight.FOCUS));
    }

    static void note(TextView text,int icon,int tint) {
        text.setBackground(SoftLight.plate(text.getContext(),0xe5172b40,12));
        int x=dp(text,15),y=dp(text,12);
        text.setPadding(x,y,x,y);
        text.setLineSpacing(dp(text,2),1f);
        if (icon!=0) icon(text,icon,tint,21);
    }

    static void destructive(TextView text) {
        android.content.res.ColorStateList colors=SoftLight.colors(SoftLight.ERROR,SoftLight.ERROR_INK,SoftLight.FOCUS);
        SoftLight.leading(text,R.drawable.soft_trash);
        text.setCompoundDrawableTintList(colors);
        text.setTextColor(colors);
    }

    static void checked(TextView text) {
        text.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,R.drawable.soft_check,0);
        text.setCompoundDrawablePadding(dp(text,8));
        text.setCompoundDrawableTintList(SoftLight.colors(SoftLight.MINT,SoftLight.INK,SoftLight.FOCUS));
    }

    private static int dp(TextView view,int value) {
        return Math.round(view.getResources().getDisplayMetrics().density*value);
    }
}
