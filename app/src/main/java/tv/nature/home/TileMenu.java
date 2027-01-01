package tv.nature.home;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** The caller owns focus restoration and commits, including cancellation of a move. */
final class TileMenu extends FrameLayout {
    interface Actions {
        void pin();
        void move();
        void visibility();
        void launch();
        void close();
    }

    private final LinearLayout card;
    private final MenuScrollView viewport;
    private final Actions actions;
    private final String appName;
    private LinearLayout details;
    private TextView properties;

    TileMenu(Context context, String name, int index, int count, boolean hidden, String catalogPkg, Actions actions) {
        super(context);
        this.actions=actions;
        appName=name;
        setBackgroundColor(0x66040D18);
        setClickable(true);
        setFocusable(false);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        card=newCard();
        viewport=new MenuScrollView(context);
        viewport.setFocusable(false);
        viewport.setVerticalScrollBarEnabled(false);
        viewport.addView(card,new LayoutParams(-1,-2));
        int width=Math.min(dp(378),getResources().getDisplayMetrics().widthPixels-(catalogPkg==null?0:dp(24)));
        addView(viewport,new LayoutParams(width,-2,Gravity.CENTER));
        item(index < 0 ? UiLanguage.text(R.string.ui_pin_to_home,"На главную") : UiLanguage.text(R.string.ui_unpin_from_home,"Убрать с главной"), actions::pin);
        if (index >= 0 && count > 1) {
            TextView move=item(UiLanguage.text(R.string.ui_move,"Переместить"),actions::move);
            move.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,R.drawable.soft_move,0);
            move.setCompoundDrawableTintList(SoftLight.colors(SoftLight.MINT,SoftLight.INK,SoftLight.FOCUS));
        }
        item(hidden ? UiLanguage.text(R.string.ui_show_in_catalog,"Показать в каталоге") : UiLanguage.text(R.string.ui_hide_from_catalog,"Скрыть из каталога"),actions::visibility);
        if (catalogPkg!=null) {
            properties=item(context.getString(R.string.tile_properties),()->showProperties(catalogPkg));
            forward(properties,0);
        }
        item(UiLanguage.text(R.string.ui_cancel,"Отмена"),actions::close);
    }

    private LinearLayout newCard() {
        LinearLayout page=new LinearLayout(getContext());
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundResource(R.drawable.bg_glass_card);
        page.setPadding(dp(20),dp(20),dp(20),dp(12));
        TextView title=new TextView(getContext());
        title.setText(appName);
        title.setTextSize(20);
        SoftLight.type(title,700);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextColor(Color.WHITE);
        title.setPadding(dp(5),0,dp(5),dp(14));
        page.addView(title);
        return page;
    }

    private LinearLayout page() { return details==null ? card : details; }

    private void switchPage(TextView focus) {
        // Keep actions as direct children of the scrolling list for smooth D-pad navigation.
        viewport.removeAllViews();
        viewport.addView(page(),new LayoutParams(-1,-2));
        viewport.scrollTo(0,0);
        focus.requestFocus();
        TvMotion.pop(viewport);
    }

    void back() {
        if (details==null) { actions.close(); return; }
        details=null;
        switchPage(properties);
    }

    private void showProperties(String pkg) {
        if (details!=null) return;
        Context context=getContext();
        PackageManager pm=context.getPackageManager();
        PackageInfo info;
        try {
            info=pm.getPackageInfo(pkg,0);
        } catch (PackageManager.NameNotFoundException | SecurityException missing) {
            Toast.makeText(context,R.string.ui_app_missing,Toast.LENGTH_SHORT).show();
            return;
        }
        details=newCard();
        String version=TextUtils.isEmpty(info.versionName) ? "" :
                context.getString(R.string.ui_version)+" "+info.versionName;
        if (info.applicationInfo!=null && (info.applicationInfo.flags
                & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0) {
            version+=(version.isEmpty()?"":"  ·  ")+context.getString(R.string.tile_system);
        }
        if (!version.isEmpty()) note(version,SoftLight.MINT,3,1);
        note(pkg,SoftLight.SOFT,12,2);
        TextView storage=item(context.getString(R.string.tile_storage),()->storage(pkg));
        forward(storage,R.drawable.soft_folder);
        note(context.getString(R.string.tile_storage_hint),SoftLight.SOFT,10,Integer.MAX_VALUE);
        Intent notifications=new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE,pkg);
        if (notifications.resolveActivity(pm)!=null) {
            TextView notify=item(context.getString(R.string.tile_notifications),()->{
                if (!start(notifications)) storage(pkg);
            });
            forward(notify,R.drawable.air_bell);
        }
        TextView open=item(context.getString(R.string.tile_open),actions::launch);
        open.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.player_play,0,0,0);
        open.setCompoundDrawablePadding(dp(10));
        open.setCompoundDrawableTintList(SoftLight.colors(SoftLight.MINT,SoftLight.INK,SoftLight.FOCUS));
        item(context.getString(R.string.ui_back),this::back).setGravity(Gravity.CENTER);
        switchPage(storage);
    }

    // Android owns the confirmation and the target app's storage. No data is cleared here.
    private void storage(String pkg) {
        if (start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",pkg,null)))) return;
        boolean listed=start(new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS));
        Toast.makeText(getContext(),listed ? R.string.tile_pick_app :
                R.string.ui_unavailable_open_android_settings,Toast.LENGTH_LONG).show();
    }

    private boolean start(Intent intent) {
        try {
            getContext().startActivity(intent);
            return true;
        } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
            return false;
        }
    }

    private void note(String text,int color,int bottom,int lines) {
        TextView label=new TextView(getContext());
        SoftLight.type(label,500);
        label.setText(text);
        label.setTextSize(13);
        label.setTextColor(color);
        label.setMaxLines(lines);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setPadding(dp(5),0,dp(5),dp(bottom));
        details.addView(label,new LinearLayout.LayoutParams(-1,-2));
    }

    private void forward(TextView row,int icon) {
        row.setCompoundDrawablesRelativeWithIntrinsicBounds(icon,0,R.drawable.soft_next,0);
        row.setCompoundDrawablePadding(dp(10));
        row.setCompoundDrawableTintList(SoftLight.colors(SoftLight.MINT,SoftLight.INK,SoftLight.FOCUS));
    }

    @Override protected boolean onRequestFocusInDescendants(int direction, android.graphics.Rect origin) {
        // Home requests focus immediately, before the scroll viewport has bounds.
        return page().requestFocus(direction, origin);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed,left,top,right,bottom);
        // Only the home shelf needs room below the card. Center the catalog menu.
        if (properties==null)
            viewport.offsetTopAndBottom(-Math.min(dp(100),Math.max(0,viewport.getTop()-dp(8))));
    }

    private TextView item(String name, Runnable action) {
        TextView row=new TextView(getContext());
        row.setText(name);
        row.setTextSize(15);
        row.setTextColor(Color.WHITE);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16),0,dp(16),0);
        row.setFocusable(true);
        SoftLight.action(row);
        row.setOnClickListener(v -> action.run());
        row.setMinHeight(dp(46));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin=dp(8);
        page().addView(row,lp);
        return row;
    }

    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
}
