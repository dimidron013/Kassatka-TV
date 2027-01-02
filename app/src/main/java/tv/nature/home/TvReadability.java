package tv.nature.home;

import android.content.Context;
import android.content.SharedPreferences;

final class TvReadability {
    private TvReadability() {}
    static final int[] LABELS={R.string.read_normal,R.string.read_large,R.string.read_extra};
    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("readability",Context.MODE_PRIVATE);
    }
    static int index(Context context) {
        return Math.max(0,Math.min(2,prefs(context).getInt("size",0)));
    }
    static void select(Context context,int value) {
        if(value>=0 && value<LABELS.length) prefs(context).edit().putInt("size",value).apply();
    }
    static float scale(Context context) {
        return 1f+index(context)*.1f;
    }
    static void describe(android.view.View view,boolean pinned) {
        view.setAccessibilityDelegate(new android.view.View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(android.view.View v,
                        android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(v,info);
                info.setClassName(android.widget.Button.class.getName());
                info.setContentDescription(v.getContentDescription()+" · "+
                        (pinned?v.getContext().getString(R.string.ui_home_screen)+" · ":"")+
                        v.getContext().getString(R.string.read_tile));
                info.addAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK);
                info.setLongClickable(true);
            }
        });
    }
}
