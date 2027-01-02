package tv.nature.home;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.concurrent.Executor;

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
    private LinearLayout confirmation;
    private TextView storage,access,clean,status;
    private StorageMeter meter;
    private AppStorage disk;
    private boolean granting,clearing;
    private int generation;
    private final Executor worker;
    private final Handler ui=new Handler(Looper.getMainLooper());

    TileMenu(Context context, String name, int index, int count, boolean hidden, String catalogPkg, Actions actions) {
        this(context,name,index,count,hidden,catalogPkg,actions,
                task -> new Thread(task,"AppStorage").start());
    }

    TileMenu(Context context, String name, int index, int count, boolean hidden, String catalogPkg,
             Actions actions,Executor worker) {
        super(context);
        this.worker=worker;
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
        int width=Math.min(dp(400),getResources().getDisplayMetrics().widthPixels-(catalogPkg==null?0:dp(24)));
        addView(viewport,new LayoutParams(width,-2,Gravity.CENTER));
        if (!PhoneLayout.active(context)) action(context.getString(R.string.tile_open),R.drawable.player_play,actions::launch);
        TextView pin=item(index < 0 ? UiLanguage.text(R.string.ui_pin_to_home,"На главную") : UiLanguage.text(R.string.ui_unpin_from_home,"Убрать с главной"), actions::pin);
        SoftLight.leading(pin,index<0?R.drawable.soft_add:R.drawable.soft_home);
        if (index >= 0 && count > 1) {
            TextView move=item(UiLanguage.text(R.string.ui_move,"Переместить"),actions::move);
            move.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.soft_move,0,0,0);
            move.setCompoundDrawablePadding(dp(10));
            move.setCompoundDrawableTintList(SoftLight.colors(SoftLight.MINT,SoftLight.INK,SoftLight.FOCUS));
        }
        action(hidden ? UiLanguage.text(R.string.ui_show_in_catalog,"Показать в каталоге") : UiLanguage.text(R.string.ui_hide_from_catalog,"Скрыть из каталога"),R.drawable.soft_playlist,actions::visibility);
        if (catalogPkg!=null) {
            properties=item(context.getString(R.string.tile_properties),()->showProperties(catalogPkg));
            forward(properties,R.drawable.quick_device);
        }
        action(context.getString(R.string.ui_back),R.drawable.air_back,actions::close);
    }

    private void action(String label,int icon,Runnable run) {
        SoftLight.leading(item(label,run),icon);
    }

    void artwork(View tile) {
        if(PhoneLayout.active(getContext()) || tile.getWidth()==0 || tile.getHeight()==0)return;
        android.widget.ImageView image=art(tile);
        if(image==null || image.getDrawable().getConstantState()==null)return;
        android.graphics.drawable.Drawable badge=image.getDrawable().getConstantState().newDrawable(getResources()).mutate();
        badge.setBounds(0,0,dp(56),dp(32));
        TextView title=(TextView)card.getChildAt(0);
        title.setCompoundDrawablesRelative(badge,null,null,null);
        title.setCompoundDrawablePadding(dp(10));
    }

    private android.widget.ImageView art(View view){
        if(view instanceof android.widget.ImageView image && image.getDrawable()!=null)return image;
        if(view instanceof android.view.ViewGroup group){
            for(int i=0;i<group.getChildCount();i++){
                android.widget.ImageView candidate=art(group.getChildAt(i));
                if(candidate!=null)return candidate;
            }
        }
        return null;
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

    private LinearLayout page() {
        if (confirmation!=null) return confirmation;
        return details==null ? card : details;
    }

    private void switchPage(TextView focus) {
        // Keep actions as direct children of the scrolling list for smooth D-pad navigation.
        viewport.removeAllViews();
        viewport.addView(page(),new LayoutParams(-1,-2));
        viewport.scrollTo(0,0);
        focus.requestFocus();
        TvMotion.pop(viewport);
    }

    void back() {
        if (confirmation!=null) {
            confirmation=null;
            switchPage(clean);
            return;
        }
        if (details==null) { actions.close(); return; }
        generation++;
        disk=null;
        meter=null;
        granting=clearing=false;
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
        if(PhoneLayout.active(context)) note(pkg,SoftLight.SOFT,12,2);
        disk=info.applicationInfo==null ? null : new AppStorage(context,info.applicationInfo);
        status=note(context.getString(R.string.storage_loading),SoftLight.SOFT,8,Integer.MAX_VALUE);
        access=item(context.getString(R.string.read_grant),this::requestAccess);
        access.setContentDescription(context.getString(R.string.read_summary,access.getText(),context.getString(R.string.storage_access)));
        forward(access,0);
        access.setVisibility(GONE);
        clean=item(context.getString(R.string.storage_clear),this::confirmClear);
        clean.setVisibility(GONE);
        storage=item(context.getString(R.string.tile_storage),()->storage(pkg));
        forward(storage,R.drawable.soft_folder);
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
        Intent uninstall=new Intent(Intent.ACTION_DELETE,Uri.fromParts("package",pkg,null));
        if (info.applicationInfo!=null && (info.applicationInfo.flags
                & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))==0
                && !context.getPackageName().equals(pkg) && uninstall.resolveActivity(pm)!=null) {
            TextView remove=item(context.getString(R.string.storage_uninstall),()->{
                if (!start(uninstall)) storage(pkg);
            });
            forward(remove,0);
        }
        item(context.getString(R.string.ui_back),this::back).setGravity(Gravity.CENTER);
        switchPage(storage);
        refresh(false);
    }

    private Intent usageSettings() {
        Intent intent=new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
        Intent specific=new Intent(intent).setData(Uri.fromParts("package",getContext().getPackageName(),null));
        return specific.resolveActivity(getContext().getPackageManager())!=null ? specific : intent;
    }

    private void requestAccess() {
        granting=start(usageSettings());
        if (!granting) status.setText(R.string.storage_unavailable);
    }

    boolean waitingForStorage() { return granting || clearing; }

    void resumeStorage() {
        if (!granting) return;
        granting=false;
        refresh(false);
    }

    private void confirmClear() {
        if (clearing || confirmation!=null || meter==null || clean.getVisibility()!=VISIBLE) return;
        confirmation=newCard();
        note(disk.pkg,SoftLight.SOFT,10,2);
        note(getContext().getString(R.string.storage_confirm),SoftLight.TEXT,12,Integer.MAX_VALUE);
        TextView cancel=item(getContext().getString(R.string.ui_cancel),this::back);
        TextView yes=item(getContext().getString(R.string.storage_clear),()->{
            if (confirmation==null || clearing) return;
            confirmation=null;
            switchPage(storage);
            refresh(true);
        });
        yes.setFilterTouchesWhenObscured(true);
        switchPage(cancel);
    }

    private void refresh(boolean clear) {
        AppStorage source=disk;
        if (source==null) { status.setText(R.string.storage_unavailable); return; }
        int token=++generation;
        clearing=clear;
        if (clear) {
            clean.setVisibility(GONE);
            status.setVisibility(VISIBLE);
            status.setTextColor(SoftLight.SOFT);
            status.setText(R.string.storage_clearing);
        }
        worker.execute(()->{
            AppStorage.Result result=clear ? source.clear() : new AppStorage.Result(source.read(),0);
            boolean root=result.sizes!=null && result.sizes.cache>0 && source.canRequestRoot();
            ui.post(()->{
                if (token!=generation || !isAttachedToWindow()) return;
                clearing=false;
                display(result,root,clear);
            });
        });
    }

    private void display(AppStorage.Result result,boolean root,boolean clear) {
        Context c=getContext();
        if (meter!=null) { details.removeView(meter); meter=null; }
        boolean available=result.sizes!=null;
        boolean offerAccess=!available && usageSettings().resolveActivity(c.getPackageManager())!=null;
        if (!offerAccess && access.hasFocus()) storage.requestFocus();
        access.setVisibility(offerAccess ? VISIBLE : GONE);
        clean.setVisibility(root ? VISIBLE : GONE);
        storage.setText(root ? R.string.ui_system_settings : R.string.tile_storage);
        if (available) {
            meter=new StorageMeter(c);
            meter.bind(result.sizes);
            details.addView(meter,details.indexOfChild(status),new LinearLayout.LayoutParams(-1,-2));
            if (root) clean.setText(c.getString(R.string.storage_clear_size,
                    Formatter.formatFileSize(c,result.sizes.cache)));
        }
        status.setVisibility(VISIBLE);
        status.setTextColor(SoftLight.SOFT);
        if (clear) {
            status.setTextColor(result.freed>0 ? SoftLight.MINT : SoftLight.GOLD);
            status.setText(result.freed>0 ? c.getString(R.string.storage_freed,
                    Formatter.formatFileSize(c,result.freed)) : c.getString(R.string.storage_failed));
        } else if (!available) {
            status.setText(offerAccess ? c.getString(R.string.read_unknown)+"\n"+c.getString(R.string.storage_explain)
                    : c.getString(R.string.storage_unavailable));
            if(offerAccess && storage.hasFocus())access.requestFocus();
        } else if (root) status.setVisibility(GONE);
        else status.setText(R.string.tile_storage_hint);
    }

    // On standard devices Android owns the confirmation and cache management.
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

    private TextView note(String text,int color,int bottom,int lines) {
        TextView label=new TextView(getContext());
        SoftLight.type(label,500);
        label.setText(text);
        label.setTextSize(14*TvReadability.scale(getContext()));
        label.setTextColor(color);
        label.setMaxLines(lines);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setPadding(dp(5),0,dp(5),dp(bottom));
        page().addView(label,new LinearLayout.LayoutParams(-1,-2));
        return label;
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
        row.setTextSize(16*TvReadability.scale(getContext()));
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
