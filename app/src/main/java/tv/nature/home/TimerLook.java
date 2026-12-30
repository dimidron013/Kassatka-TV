package tv.nature.home;

import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The highlighted row is the remote cursor. The check is the stored choice. */
final class TimerLook {
    private static final ColorStateList ACTIVE=new ColorStateList(
            new int[][]{SoftLight.FOCUS,{android.R.attr.state_activated},{}},
            new int[]{0xff155655,0xff155655,SoftLight.MINT});

    private static int dp(View v,int n) {
        return Math.round(v.getResources().getDisplayMetrics().density*n);
    }

    static void panel(View root) {
        SoftLight.timerFonts(root);
        int[] rows={R.id.btnTurnOnTv,R.id.btnRivendell,R.id.btnWatchRivendell,R.id.btnTurnOffTv,
                R.id.btnSleepTimer,R.id.btnStockTimers,R.id.btnInputs,
                R.id.networkRow,R.id.bluetoothRow,R.id.soundRow,R.id.androidRow};
        int[] icons={R.drawable.soft_sun,R.drawable.timer_speaker,R.drawable.quick_play,
                R.drawable.timer_power,R.drawable.quick_sleep,R.drawable.soft_clock,R.drawable.quick_hdmi,
                R.drawable.quick_wifi,R.drawable.quick_bt,R.drawable.timer_speaker,R.drawable.quick_control};
        for (int i=0;i<rows.length;i++) {
            LinearLayout row=root.findViewById(rows[i]);
            row.setDefaultFocusHighlightEnabled(false);
            TextView label=(TextView)row.getChildAt(0);
            Drawable icon=root.getContext().getDrawable(icons[i]).mutate();
            int size=dp(root,21);
            icon.setBounds(0,0,size,size);
            label.setCompoundDrawablesRelative(icon,null,null,null);
            label.setCompoundDrawablePadding(dp(root,12));
            label.setCompoundDrawableTintList(root.getContext().getColorStateList(R.color.glass_value));
            label.setGravity(Gravity.CENTER_VERTICAL);
            SoftLight.type(label,600);
            if (row.getChildCount()==1) {
                Drawable more=root.getContext().getDrawable(R.drawable.soft_next).mutate();
                more.setBounds(0,0,dp(root,10),dp(root,16));
                label.setCompoundDrawablesRelative(icon,null,more,null);
            }
        }
        View panel=root.findViewById(R.id.timerGlassCard);
        int screen=root.getResources().getConfiguration().screenWidthDp;
        if (screen>100) panel.getLayoutParams().width=Math.min(panel.getLayoutParams().width,dp(root,screen-72));
    }

    static void status(TextView value,String text,boolean active) {
        value.setTextColor(active?ACTIVE:value.getContext().getColorStateList(R.color.glass_value));
        value.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        value.setTextSize(active?16:14);
        SoftLight.type(value,active?700:550);
        value.setText(text);
    }

    static void clock(TextView value,String text,boolean active) {
        int split=text.indexOf(" · ");
        if (!active || split<0) {
            status(value,text,active);
            return;
        }
        // Keep the provider's actual deadline, including any postponement.
        status(value,"",true);
        value.setSingleLine(false);
        value.setMaxLines(2);
        value.setIncludeFontPadding(false);
        String time=text.substring(0,split);
        SpannableString display=new SpannableString(time+"\n"+text.substring(split+3));
        if (time.length()==5)
            display.setSpan(new RelativeSizeSpan(1.25f),0,time.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        display.setSpan(new RelativeSizeSpan(.78f),time.length()+1,display.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        value.setText(display);
    }

    static void checked(TextView row) {
        Drawable check=row.getContext().getDrawable(R.drawable.soft_check).mutate();
        check.setTintList(ACTIVE);
        check.setBounds(0,0,dp(row,21),dp(row,21));
        row.setCompoundDrawablesRelative(row.getCompoundDrawablesRelative()[0],null,check,null);
    }

    static void place(android.widget.FrameLayout root,View panel,LinearLayout card) {
        int screen=dp(root,root.getResources().getConfiguration().screenWidthDp);
        int room=screen-root.getPaddingStart()-panel.getLayoutParams().width-dp(root,40);
        boolean compact=room<dp(root,310);
        if (compact) panel.setVisibility(View.INVISIBLE);
        int width=compact ? Math.min(dp(root,380),screen-root.getPaddingStart()-dp(root,24))
                : Math.min(dp(root,380),room);
        android.widget.FrameLayout.LayoutParams box=new android.widget.FrameLayout.LayoutParams(
                width,-2,Gravity.END|Gravity.CENTER_VERTICAL);
        box.setMarginEnd(dp(root,24));
        root.addView(card,box);
    }

    static void level(TextView row,int percent) {
        int w=dp(row,90), h=dp(row,5);
        android.graphics.drawable.GradientDrawable track=SoftLight.plate(row.getContext(),0x4091b4c5,3);
        android.graphics.drawable.GradientDrawable fill=SoftLight.plate(row.getContext(),SoftLight.MINT,3);
        fill.setColor(ACTIVE);
        android.graphics.drawable.LayerDrawable meter=new android.graphics.drawable.LayerDrawable(
                new Drawable[]{track,fill});
        meter.setLayerInset(1,0,0,w-w*percent/100,0);
        meter.setBounds(0,0,w,h);
        row.setCompoundDrawablesRelative(meter,null,null,null);
        row.setCompoundDrawablePadding(dp(row,14));
    }

    static void heading(TextView title) {
        title.setTextSize(23);
        title.setTextColor(SoftLight.TEXT);
        SoftLight.type(title,700);
    }

    /** Preview the draft without touching the timer bridge until OK on a minute. */
    static final class Clock {
        private final TextView hours,minutes,editing;
        private final boolean chooseHour;

        Clock(LinearLayout card,boolean chooseHour,int fixed) {
            this.chooseHour=chooseHour;
            TextView title=(TextView)card.getChildAt(0);
            title.setGravity(Gravity.CENTER);
            title.setTextSize(17);
            LinearLayout dial=new LinearLayout(card.getContext());
            dial.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            dial.setGravity(Gravity.CENTER);
            hours=digits(dial);
            TextView colon=digits(dial);
            colon.getLayoutParams().width=dp(card,28);
            colon.setText(":");
            colon.setTextColor(SoftLight.SOFT);
            minutes=digits(dial);
            TextView saved=chooseHour?minutes:hours;
            saved.setText(String.format(java.util.Locale.getDefault(),"%02d",fixed));
            editing=chooseHour?hours:minutes;
            editing.setTextColor(SoftLight.MINT);
            editing.setBackground(SoftLight.plate(card.getContext(),0x2289e7da,12));
            LinearLayout.LayoutParams box=new LinearLayout.LayoutParams(-1,-2);
            box.bottomMargin=dp(card,9);
            card.addView(dial,0,box);
        }

        private TextView digits(LinearLayout parent) {
            TextView v=new TextView(parent.getContext());
            SoftLight.type(v,700);
            v.setTextColor(SoftLight.TEXT);
            v.setGravity(Gravity.CENTER);
            v.setIncludeFontPadding(false);
            v.setAutoSizeTextTypeUniformWithConfiguration(24,40,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            v.setFontFeatureSettings("tnum");
            v.setSingleLine();
            parent.addView(v,new LinearLayout.LayoutParams(dp(v,80),dp(v,56)));
            return v;
        }

        void move(int index) {
            editing.setText(String.format(java.util.Locale.getDefault(),"%02d",chooseHour?index:index*5));
        }
    }
}
