package tv.nature.home;

import android.content.Context;
import android.text.format.Formatter;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The three segments and their labels use the same palette. */
final class StorageMeter extends LinearLayout {
    private static final int BLUE=0xffa4caff;

    StorageMeter(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setPadding(dp(5),0,dp(5),dp(10));
    }

    void bind(AppStorage.Sizes sizes) {
        removeAllViews();
        line(R.string.storage_total,sizes.total,SoftLight.TEXT,true);
        LinearLayout bar=new LinearLayout(getContext());
        bar.setBackground(SoftLight.plate(getContext(),0x33ffffff,4));
        bar.setClipToOutline(true);
        LayoutParams lp=new LayoutParams(-1,dp(7));
        lp.setMargins(0,dp(6),0,dp(6));
        addView(bar,lp);
        segment(bar,sizes.code,BLUE);
        segment(bar,sizes.data,SoftLight.MINT);
        segment(bar,sizes.cache,SoftLight.GOLD);
        line(R.string.storage_app,sizes.code,BLUE,false);
        line(R.string.storage_data,sizes.data,SoftLight.MINT,false);
        line(R.string.storage_cache,sizes.cache,SoftLight.GOLD,false);
    }

    private void segment(LinearLayout bar,long bytes,int color) {
        if (bytes<=0) return;
        View part=new View(getContext());
        part.setBackgroundColor(color);
        bar.addView(part,new LayoutParams(0,-1,(float)bytes));
    }

    private void line(int label,long bytes,int color,boolean bold) {
        SoftLight.Pair pair=new SoftLight.Pair(getContext());
        TextView name=new TextView(getContext());
        TextView value=new TextView(getContext());
        for (TextView t : new TextView[]{name,value}) {
            t.setTextSize((bold?16:14)*TvReadability.scale(getContext()));
            t.setTextColor(color);
            SoftLight.type(t,bold?700:550);
        }
        name.setText(label);
        name.setPaddingRelative(0,0,dp(6),0);
        value.setText(Formatter.formatFileSize(getContext(),bytes));
        pair.addView(name,new LayoutParams(0,-2,1));
        pair.addView(value,new LayoutParams(-2,-2));
        addView(pair,new LayoutParams(-1,-2));
    }

    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
}
