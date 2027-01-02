package tv.nature.home;

import android.app.Activity;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Build;
import android.content.ContextWrapper;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import android.widget.TextView;
import android.widget.Toast;

import java.util.function.IntConsumer;

final class SettingsPanel extends ContextWrapper {
    static final int CLOSE=0, OPEN_TIMERS=1, OPEN_VISIBILITY=2, FIRST_HOME=3;
    private final Activity host;
    private final IntConsumer exit;
    private boolean closed, secureAdded, goingBack;
    private static final int HOME_REQUEST = 1;
    private static final int EXPORT = 31, IMPORT = 32;
    private final String[] sections = {UiLanguage.text(R.string.ui_home_screen,"Главный экран"),UiLanguage.text(R.string.ui_screensaver,"Заставка"),UiLanguage.text(R.string.ui_remote,"Пульт"),"HDMI",UiLanguage.text(R.string.ui_system,"Система")};
    private LinearLayout card, options;
    private TextView title, description;
    private DolphinMark dolphins;
    private MenuScrollView scroll;
    private int page = -1;
    private View returnFocus;
    private SettingsCopy.Plan importPlan;
    private HdmiInputs.Port editingPort;
    private boolean busy, usbMode;
    static final int CONFIRM_UPDATE=33;
    private int updatesRow;
    private int statsRow;
    private int diagnosticsRow;
    private boolean diagnosticsPage;
    private boolean readingDiagnostics;
    private boolean statsPage;
    private boolean statsPolicy;
    private Updates updates;
    private int usbRow;
    private int watchRow;
    private static final int WATCH_PERMISSION = 67;
    private boolean watchPage, sourcesPage;
    private boolean saverExclusions;
    private int exclusionsRow;
    private int sourceRequest;
    private boolean embyPage, embyBusy;
    private MediaServer editingServer;
    private int serverRow;
    private UsbSettings.Drive usbDrive;
    private String usbFocus;
    private SetupGuide setup;
    private LinearLayout setupProgress;
    private int setupRow,cityRow;
    private boolean automaticSetup;
    WeatherPlaces places=new WeatherPlaces();
    private LinearLayout weatherSceneToggle;
    private TextView homeStatus;
    private TextView homeValue, buttonsValue;
    private int homeRow;
    private String homePath;
    private long homeStarted;
    private boolean homePaused;
    private DocumentProbe documents;
    private TextView homeButtonValue;
    private View contentRoot;

    SettingsPanel(Activity host, IntConsumer exit) {
        super(host);
        this.host=host;
        this.exit=exit;
    }

    LinearLayout motionCard() { return card; }
    DolphinMark motionMark() { return dolphins; }
    boolean atRoot() { return page<0 && setup==null && languages==null && !busy; }

    private Configuration preparedConfig;
    private String preparedLanguage;

    // Keep the hierarchy detached until OK. The first layout starts the morph.
    void prepare(FrameLayout parent) {
        preparedConfig=new Configuration(getResources().getConfiguration());
        preparedLanguage=UiLanguage.code();
        buildSurface();
        display(-1,0);
        contentRoot.measure(View.MeasureSpec.makeMeasureSpec(parent.getWidth(),View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(parent.getHeight(),View.MeasureSpec.EXACTLY));
    }

    boolean matches(FrameLayout parent) {
        return preparedConfig!=null && preparedConfig.equals(getResources().getConfiguration())
                && preparedLanguage.equals(UiLanguage.code())
                && contentRoot.getMeasuredWidth()==parent.getWidth() && contentRoot.getMeasuredHeight()==parent.getHeight();
    }

    void show(FrameLayout parent, boolean visibilityReturn) {
        boolean ready=contentRoot!=null;
        if (!ready) buildSurface();
        parent.addView(contentRoot,new FrameLayout.LayoutParams(-1,-1));
        dolphins.setSwimming(true);
        if (!ready || visibilityReturn) {
            display(visibilityReturn?0:-1,visibilityReturn?1:0);
            return;
        }
        String[] states=sectionStates();
        for (int i=0;i<sections.length;i++) {
            LinearLayout row=(LinearLayout)options.getChildAt(i);
            bindText((TextView)row.getChildAt(1),states[i]);
        }
        options.getChildAt(0).requestFocus();
        options.postOnAnimationDelayed(prepareRows,80);
        probeDocuments();
    }

    private void buildSurface() {
        FrameLayout root = new FrameLayout(this);
        root.setBackground(SoftLight.shade(this,dp(540)));
        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(22), dp(22), dp(14));
        card.setClipChildren(true);
        card.setClipToPadding(true);
        card.setBackground(null);
        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(
                Math.min(dp(510),getResources().getDisplayMetrics().widthPixels-dp(60)), -1, Gravity.START | Gravity.TOP);
        cardParams.leftMargin = dp(30);
        cardParams.topMargin = dp(24);
        cardParams.bottomMargin = dp(24);
        boolean verticalPhone=PhoneLayout.portrait(this);
        if (verticalPhone) {
            cardParams.width=-1;
            cardParams.setMargins(0,dp(8),0,dp(8));
            card.setPadding(dp(14),dp(14),dp(14),dp(8));
        }
        root.addView(card, cardParams);
        contentRoot = root;

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        int markSize=dp(verticalPhone?40:54);
        LinearLayout.LayoutParams mark = new LinearLayout.LayoutParams(markSize,markSize);
        mark.setMarginEnd(dp(12));
        dolphins = new DolphinMark(this);
        header.addView(dolphins, mark);
        LinearLayout captions = new LinearLayout(this);
        captions.setOrientation(LinearLayout.VERTICAL);
        header.addView(captions, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(header, -1, -2);
        title = label(UiLanguage.text(R.string.ui_kassatka_tv_settings,"Настройки Кассатка-ТВ"), 30, SoftLight.TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.glass_menu_title_text));
        SoftLight.type(title,700);
        if (verticalPhone) title.setTextSize(21);
        captions.addView(title);
        description = label(UiLanguage.text(R.string.ui_for_this_tv,"Для этого телевизора"), 14, 0xFFD4E3F3);
        LinearLayout.LayoutParams descriptionParams = new LinearLayout.LayoutParams(-1, -2);
        descriptionParams.topMargin = dp(3);
        descriptionParams.bottomMargin = dp(8);
        captions.addView(description, descriptionParams);

        scroll = newScroller();
        // Clip the fixed viewport. Clipping scrolled content itself can hide the
        // selected bottom row even while Android reports it as fully visible.
        FrameLayout viewport=new FrameLayout(this);
        viewport.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
        viewport.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) ->
                view.setClipBounds(new Rect(0, 0, right - left, bottom - top)));
        card.addView(viewport, new LinearLayout.LayoutParams(-1, 0, 1));
        options = (SettingsList)scroll.getChildAt(0);
    }

    private MenuScrollView newScroller() {
        MenuScrollView view=new MenuScrollView(this);
        view.setVerticalScrollBarEnabled(true);
        SoftLight.scrollGap(view);
        SettingsList list=new SettingsList(this);
        list.setPadding(0, dp(4), 0, dp(8));
        view.addView(list);
        return view;
    }

    // Spare rows have no actions or tags. Any premeasured text is checked
    // against current preferences and localization when binding the page.
    private final java.util.ArrayDeque<TextView> spareRows=new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<LinearLayout> spareCategories=new java.util.ArrayDeque<>();
    private final Runnable prepareRows=new Runnable() {
        @Override public void run() {
            if (closed || page>0 || !options.isShown()) return;
            int categories = page<0 ? HOME_PAIRS : sections.length;
            int labels = page<0 ? 10 : 1;
            if (spareCategories.size()<categories) spareCategories.add(newCategory());
            else if (spareRows.size()<labels) spareRows.add(newOption());
            else {
                if (page<0 && options.getWidth()>0 && !BuildConfig.DEBUG)
                    options.postOnAnimationDelayed(prepareHome, 240);
                return;
            }
            options.postOnAnimation(this);
        }
    };

    private static void bindText(TextView view, String text) {
        if (!android.text.TextUtils.equals(view.getText(),text)) view.setText(text);
    }

    private MenuScrollView staged;
    private MenuScrollView outgoing;

    private void retirePage() {
        if (outgoing==null) return;
        outgoing.animate().cancel();
        ((FrameLayout)scroll.getParent()).getOverlay().remove(outgoing);
        outgoing=null;
    }

    private void replacePage(MenuScrollView incoming) {
        FrameLayout viewport=(FrameLayout)scroll.getParent();
        cancelPageMotion();
        MenuScrollView old=scroll;
        viewport.removeView(old);
        scroll=incoming;
        options=(SettingsList)scroll.getChildAt(0);
        scroll.setVisibility(View.VISIBLE);
        if (!android.animation.ValueAnimator.areAnimatorsEnabled() || !viewport.isShown()) return;
        // Transfer only the old list to a non-interactive overlay. It cannot
        // receive a second OK or participate in focus search during the fade.
        outgoing=old;
        viewport.getOverlay().add(old);
        old.animate().alpha(0).translationX(-TvMotion.direction(old,goingBack)*dp(22))
                .setDuration(155).setInterpolator(TvMotion.EASE).withEndAction(()->{
                    if (outgoing==old) retirePage();
                }).start();
    }

    private static final int HOME_PAIRS=5;
    private final Runnable prepareHome = () -> {
        if (closed || setup!=null || page>=0 || staged!=null || !options.isShown()
                || spareRows.size()<5 || spareCategories.size()<HOME_PAIRS) return;
        staged=newScroller();
        staged.setVisibility(View.INVISIBLE);
        SettingsList list=(SettingsList)staged.getChildAt(0);
        String city=prefs().getString("weather_city","");
        String[] labels={getString(R.string.ui_wallpapers),getString(R.string.ui_app_visibility),
                getString(R.string.ui_continue_watching),"IPTV",getString(R.string.ui_back)};
        java.util.Iterator<TextView> rows=spareRows.iterator();
        for (String text : labels) {
            TextView row=rows.next();
            bindText(row,text);
            list.addView(row,compactParams(row));
        }
        // Match the order of the paired rows in homeOptions. Attach actions only on entry.
        java.util.Iterator<LinearLayout> pairs=spareCategories.iterator();
        LinearLayout place=pairs.next(), weather=pairs.next(), scene=pairs.next(),
                jump=pairs.next(), reflection=pairs.next();
        bindCategory(place,getString(R.string.ui_weather_city),city.isEmpty()?getString(R.string.ui_select_268):city);
        bindCategory(weather,getString(R.string.ui_weather_436),"");
        bindSwitch(weather,weatherVisible());
        bindCategory(scene,getString(R.string.control_weather_scene),"");
        bindSwitch(scene,prefs().getBoolean("auto_weather_wallpaper",false));
        bindCategory(jump,getString(R.string.ui_launch_bounce),TvMotion.label(TvMotion.mode(prefs())));
        bindCategory(reflection,getString(R.string.control_reflection),"");
        bindSwitch(reflection,TileReflection.enabled(prefs()));
        list.addView(place,2,compactParams(place));
        list.addView(weather,3,compactParams(weather));
        list.addView(scene,4,compactParams(scene));
        list.addView(jump,7,compactParams(jump));
        list.addView(reflection,8,compactParams(reflection));
        ((FrameLayout)scroll.getParent()).addView(staged,-1,-1);
    };

    private LinearLayout.LayoutParams compactParams(View row) {
        row.setMinimumHeight(dp(39));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
        p.bottomMargin=dp(5);
        return p;
    }

    private boolean takeStagedHome(boolean use) {
        if (staged==null) return false;
        FrameLayout viewport=(FrameLayout)scroll.getParent();
        if (use && staged.isLaidOut()) {
            replacePage(staged);
            staged=null;
            return true;
        }
        ((SettingsList)staged.getChildAt(0)).removeAllViews();
        viewport.removeView(staged);
        staged=null;
        return false;
    }

    private String[] sectionStates() {
        String city = prefs().getString("weather_city","");
        int minutes = ScreenSaverPrefs.minutes(this);
        return new String[]{city.isEmpty() ? UiLanguage.text(R.string.ui_wallpaper_and_weather,"Обои и погода") : city,
                minutes == 0 ? UiLanguage.text(R.string.ui_off_64,"Выкл") : minutes + (" " + UiLanguage.text(R.string.ui_min,"мин")),
                serviceStatus(), UiLanguage.text(R.string.ui_input_names,"Имена входов"), BuildConfig.VERSION_NAME};
    }

    private void display(int section, int focus) {
        sizeOrigin=-1;
        if (setupProgress!=null) showSetupStep(0);
        options.removeCallbacks(prepareRows);
        options.removeCallbacks(prepareSystem);
        options.removeCallbacks(prepareHome);
        diagnosticsPage=false;
        statsPage=false;
        statsPolicy=false;
        saverExclusions=false;
        stopVolumeTest();
        if (updates!=null) updates.detach(this);
        updates=null;
        usbMode = false;
        usbDrive = null;
        usbFocus = null;
        boolean homeTransition = (page == -1 && section == 0) || (page == 0 && section == -1);
        page = section;
        editingPort = null;
        importPlan = null;
        returnFocus = null;
        homeStatus = null;
        boolean prepared=takeStagedHome(homeTransition && section==0);
        String name=page < 0 ? UiLanguage.text(R.string.ui_kassatka_tv_settings,"Настройки Кассатка-ТВ") : sections[page];
        if (!prepared) {
            // Callers retain the active scroller when changing sections. Only
            // the already laid out Home page replaces it.
            cancelPageMotion();
            options.removeAllViews();
        }
        scroll.scrollTo(0,0);
        pageTitle(name);
        if (section!=0) description.setText(PhoneLayout.portrait(this)?getString(R.string.app_name)
                :UiLanguage.text(R.string.ui_for_this_tv,"Для этого телевизора"));
        switch (section) {
            case 0: homeOptions(); break;
            case 1: saverOptions(); break;
            case 2: remoteOptions(); break;
            case 3: inputOptions(); break;
            case 4: systemOptions(); break;
            default:
                String[] states=sectionStates();
                int[] icons={R.drawable.soft_home,R.drawable.quick_play,R.drawable.quick_remote,
                        R.drawable.quick_hdmi,R.drawable.quick_device};
                for (int i=0; i<sections.length; i++) {
                    final int index = i;
                    LinearLayout category=category(sections[i],i<states.length?states[i]:"",()->display(index,0));
                    if (index==4) category.setOnFocusChangeListener((v,focused)->{
                        options.removeCallbacks(prepareSystem);
                        if (focused) options.postOnAnimationDelayed(prepareSystem,200);
                    });
                    ((TextView)category.getChildAt(0)).setTextSize(17*TvReadability.scale(this));
                    if(i<icons.length) SoftLight.leading((TextView)category.getChildAt(0),icons[i]);
                    TextView value=(TextView)category.getChildAt(1);
                    value.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,R.drawable.soft_next,0);
                    value.setCompoundDrawablePadding(dp(12));
                    value.setCompoundDrawableTintList(SoftLight.colors(SoftLight.SOFT,SoftLight.SUB_INK,SoftLight.FOCUS));
                }
                // Independent shortcut, outside the five configuration sections.
                TextView timers = option(options,UiLanguage.text(R.string.ui_control_center,"Центр управления"), () -> {
                    exit.accept(OPEN_TIMERS);
                });
                timers.setGravity(Gravity.CENTER);
                ((LinearLayout.LayoutParams)timers.getLayoutParams()).topMargin = dp(12);
        }
        if (section >= 0) backButton(this::onBackPressed);
        if (section == 4) refreshHomeStatus();
        if (!prepared && (section == 0 || section == 1 || (section == 4 && options.getChildCount()>7))) {
            // Keep long forms inside the glass panel at 540dp.
            for (int i=0;i<options.getChildCount();i++) {
                View row = options.getChildAt(i);
                if (!row.isFocusable()) continue;
                row.setLayoutParams(compactParams(row));
            }
        }
        View target = options.getChildAt(focus);
        if (target == null || !target.isFocusable()) {
            for (int i=0; i<options.getChildCount(); i++)
                if (options.getChildAt(i).isFocusable()) { target=options.getChildAt(i); break; }
        }
        if (contentRoot.getParent()==null) return;
        if (target != null) target.requestFocus();
        if (section<=0) options.postOnAnimationDelayed(prepareRows,homeTransition ? 300 : 80);
        if (section<0) probeDocuments();
    }

    private void cancelPageMotion() {
        retirePage();
        scroll.animate().cancel();
        scroll.setTranslationX(0);
        scroll.setScaleX(1);
        scroll.setScaleY(1);
        scroll.setAlpha(1);
    }

    private void serverMessage(String message,boolean error) {
        ServiceUi.icon(description,error?R.drawable.service_warning:R.drawable.soft_clock,
                error?SoftLight.ERROR:SoftLight.MINT,18);
        description.setTextColor(error?SoftLight.ERROR:SoftLight.MINT);
        description.setText(message);
    }

    private void pageTitle(String name) {
        description.setCompoundDrawablesRelative(null,null,null,null);
        description.setCompoundDrawablePadding(0);
        description.setTextColor(0xFFD4E3F3);
        if ((outgoing!=null || scroll.isLaidOut()) && !name.contentEquals(title.getText())) {
            TvMotion.slide(scroll,goingBack);
        }
        title.setText(name);
    }

    private LinearLayout newCategory() {
        LinearLayout row = new SoftLight.Pair(this);
        row.setMinimumHeight(dp(50));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16),0,dp(16),0);
        row.setFocusable(true);
        row.setDefaultFocusHighlightEnabled(false);
        TextView name=label("",15,SoftLight.TEXT);
        SoftLight.child(name,false);
        row.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        TextView state = label("",14,SoftLight.SOFT);
        SoftLight.child(state,true);
        state.setPaddingRelative(dp(10),0,0,0);
        state.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        row.addView(state);
        return row;
    }

    private void bindCategory(LinearLayout row, String name, String value) {
        // Rows for nested values may be taken from the prewarmed category pool.
        TextView title=(TextView)row.getChildAt(0);
        TextView state=(TextView)row.getChildAt(1);
        title.setCompoundDrawablesRelative(null,null,null,null);
        title.setCompoundDrawableTintList(null);
        title.setCompoundDrawablePadding(0);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(R.dimen.glass_menu_row_text)*TvReadability.scale(this));
        row.setAccessibilityDelegate(null);
        state.setCompoundDrawablesRelative(null,null,null,null);
        state.setCompoundDrawableTintList(null);
        state.setCompoundDrawablePadding(0);
        bindText(title,name);
        bindText(state,value);
    }

    private void bindSwitch(LinearLayout row,boolean on) {
        bindSwitch(row,on,0,0);
    }

    private void bindSwitch(LinearLayout row,boolean on,int onText,int offText) {
        TextView state=(TextView)row.getChildAt(1);
        int caption=on?onText:offText;
        bindText(state,caption==0?"":getString(caption));
        state.setCompoundDrawablePadding(caption==0?0:dp(10));
        state.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,on?R.drawable.soft_on:R.drawable.soft_off,0);
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host,info);
                info.setClassName(android.widget.Switch.class.getName());
                info.setText(((TextView)row.getChildAt(0)).getText());
                info.setCheckable(true);
                info.setChecked(on);
            }
        });
    }

    private LinearLayout switchRow(String title,java.util.function.BooleanSupplier checked,Runnable action) {
        return switchRow(title,0,0,checked,action);
    }

    private LinearLayout switchRow(String title,int onText,int offText,
                                   java.util.function.BooleanSupplier checked,Runnable action) {
        LinearLayout row=addPair(title,"");
        bindSwitch(row,checked.getAsBoolean(),onText,offText);
        row.setOnClickListener(v->{
            if (busy) return;
            action.run();
            // Some actions open a chooser or rebuild the list. Only update a surviving row.
            if (row.getParent()==options) bindSwitch(row,checked.getAsBoolean(),onText,offText);
        });
        return row;
    }

    private LinearLayout category(String name, String value, Runnable action) {
        LinearLayout row=addPair(name,value);
        row.setOnClickListener(v -> { if (!busy) action.run(); });
        return row;
    }

    private LinearLayout addPair(String name,String value) {
        LinearLayout row = spareCategories.isEmpty() ? newCategory() : spareCategories.removeFirst();
        bindCategory(row,name,value);
        if (row.getParent()==options) return row;
        // A discarded premeasured Home page leaves compact rows in the pool.
        row.setMinimumHeight(dp(50));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1,-2);
        params.bottomMargin=dp(8);
        options.addView(row,params);
        return row;
    }

    void nested(Intent intent) {
        if (nestedPending) return;
        returnFocus = options.findFocus();
        nestedPending=true;
        android.content.ComponentName component=intent.getComponent();
        if (component!=null && getPackageName().equals(component.getPackageName())) {
            nestedTarget=component;
            intent.putExtra(FROM_SETTINGS,true);
        }
        try {
            startActivity(intent);
        } catch (RuntimeException error) {
            nestedPending=false;
            nestedTarget=null;
            contentRoot.setVisibility(View.VISIBLE);
            if (returnFocus!=null) returnFocus.requestFocus();
            returnFocus=null;
            message(UiLanguage.text(R.string.ui_screen_unavailable_on_this_tv,"Этот экран недоступен на телевизоре"));
        }
    }

    private boolean weatherVisible() {
        return !prefs().getString("weather_city","").isEmpty() && prefs().getBoolean("weather_visible",true);
    }

    private void homeOptions() {
        option(options,UiLanguage.text(R.string.ui_wallpapers,"Обои"), () -> nested(new Intent(this,WallpaperLibraryActivity.class)));
        option(options,UiLanguage.text(R.string.ui_app_visibility,"Видимость приложений"), () -> {
            exit.accept(OPEN_VISIBILITY);
        });
        String selected=prefs().getString("weather_city","");
        LinearLayout place=category(UiLanguage.text(R.string.ui_weather_city,"Город для погоды"),selected.isEmpty()?UiLanguage.text(R.string.ui_select_268,"Выбрать"):selected,()->{
            setup=new SetupGuide(this,places,true);
            setup.cityChoice();
        });
        cityRow=options.indexOfChild(place);
        switchRow(getString(R.string.ui_weather_436),this::weatherVisible, () -> {
            if (selected.isEmpty()) {
                options.getChildAt(cityRow).performClick();
                return;
            }
            boolean visible = !prefs().getBoolean("weather_visible", true);
            prefs().edit().putBoolean("weather_visible", visible).apply();
        }).setTag("weatherToggle");
        description.setText(UiLanguage.text(R.string.ui_weather_open_meteo_cc_by,"Погода · Open-Meteo · CC BY 4.0"));
        weatherSceneToggle = switchRow(getString(R.string.control_weather_scene),
                ()->prefs().getBoolean("auto_weather_wallpaper",false), () -> {
            boolean enabled = !prefs().getBoolean("auto_weather_wallpaper", false);
            if (enabled && prefs().getString("weather_city", "").trim().isEmpty()) {
                Toast.makeText(this, UiLanguage.text(R.string.ui_save_a_city_first,"Сначала сохраните город"), Toast.LENGTH_SHORT).show();
                return;
            }
            prefs().edit().putBoolean("auto_weather_wallpaper", enabled).apply();
            MainActivity.wallpaperSelectionChanged();
        });
        watchRow=options.indexOfChild(option(options,UiLanguage.text(R.string.ui_continue_watching,"Продолжить просмотр"),()->watchOptions(0)));
        option(options,"IPTV",()->nested(new Intent(this,IptvSettingsActivity.class))).setTag("iptvSettings");
        if (BuildConfig.DEBUG && !EmbyServer.configured(this)) {
            switchRow(getString(R.string.ui_continue_watching)+" · Emby Demo",
                    ()->prefs().getBoolean(EmbyResume.DEMO,false), ()->
                    prefs().edit().putBoolean(EmbyResume.DEMO,!prefs().getBoolean(EmbyResume.DEMO,false)).apply());
        }
        LinearLayout jump=category(getString(R.string.ui_launch_bounce),TvMotion.label(TvMotion.mode(prefs())),()->{});
        jump.setTag("jumpMode");
        jump.setOnClickListener(v -> {
            int mode=(TvMotion.mode(prefs())+1)%3;
            prefs().edit().putInt(TvMotion.MODE,mode).apply();
            ((TextView)jump.getChildAt(1)).setText(TvMotion.label(mode));
        });
        switchRow(getString(R.string.control_reflection),()->TileReflection.enabled(prefs()),()->
                prefs().edit().putBoolean(TileReflection.ENABLED,!TileReflection.enabled(prefs())).apply());
    }

    private boolean directEmby() {
        return EmbyServer.configured(this) && new EmbyServer(this).connected();
    }

    private void chooseWatch() {
        if (WatchNext.granted(this)) {
            prefs().edit().putBoolean(WatchNext.SYSTEM,true).putBoolean(WatchNext.ENABLED,true)
                    .putBoolean(EmbyResume.DEMO,false).apply();
            watchOptions(0);
        } else host.requestPermissions(new String[]{WatchNext.PERMISSION},WATCH_PERMISSION);
    }

    void onRequestPermissionsResult(int code,String[] names,int[] results) {
        if (code!=WATCH_PERMISSION || !watchPage) return;
        if (WatchNext.granted(this)) chooseWatch();
        else description.setText(UiLanguage.text(R.string.ui_allow_tv_listings_access_in_279,"Нет доступа. Разрешите чтение телепрограммы в настройках Android."));
    }

    private void watchOptions(int focus) {
        watchPage=true;
        sourcesPage=false;
        sourceRequest++;
        options.removeAllViews();
        scroll.scrollTo(0,0);
        pageTitle(UiLanguage.text(R.string.ui_continue_watching,"Продолжить просмотр"));
        boolean direct=directEmby();
        boolean system=prefs().getBoolean(WatchNext.SYSTEM,!direct) || !direct;
        boolean on=WatchNext.enabled(prefs());
        boolean permitted=WatchNext.granted(this);
        description.setText(!on ? UiLanguage.text(R.string.ui_enable_the_shelf_to_see,"Включите «Продолжить просмотр», чтобы видеть недосмотренные фильмы")
                : system && !permitted ? UiLanguage.text(R.string.ui_watch_next_needs_tv_listings,"Для Watch Next нужен доступ к телепрограмме")
                : system && prefs().getBoolean(ContextShelf.ENABLED,true)
                ? UiLanguage.text(R.string.ui_focus_on_an_app_for,"Остановитесь на приложении на 1,5 с. Стрелка ↑ открывает полку")
                : UiLanguage.text(R.string.ui_select_an_app_on_home,"На главной нажмите ↑ над приложением"));
        switchRow(getString(R.string.ui_continue_watching),()->WatchNext.enabled(prefs()),()->{
            prefs().edit().putBoolean(WatchNext.ENABLED,!on).putBoolean(EmbyResume.DEMO,false).apply();
            watchOptions(0);
        });
        if (!on) {
            backButton(this::onBackPressed);
            options.getChildAt(0).requestFocusFromTouch();
            return;
        }
        if (direct) {
            category(UiLanguage.text(R.string.ui_source,"Источник"),system ? "Watch Next" : UiLanguage.text(R.string.ui_emby_server,"Сервер Emby"),()->{
                if (!system && on) { chooseWatch(); return; }
                prefs().edit().putBoolean(WatchNext.SYSTEM,!system).apply();
                watchOptions(1);
            });
        }
        if (system) {
            if (on && !permitted) option(options,UiLanguage.text(R.string.ui_allow_tv_listings_access,"Разрешить доступ к телепрограмме"),this::chooseWatch);
            int days=prefs().getInt(WatchNext.DAYS,30);
            int periodRow=options.getChildCount();
            category(UiLanguage.text(R.string.ui_period,"Период"),days==0 ? UiLanguage.text(R.string.ui_all_time,"За всё время") : days+(" " + UiLanguage.text(R.string.ui_days,"дней")),()->{
                int next=days==7 ? 30 : days==30 ? 90 : days==90 ? 0 : 7;
                prefs().edit().putInt(WatchNext.DAYS,next).apply();
                watchOptions(periodRow);
            });
            if (on && permitted) {
                option(options,UiLanguage.text(R.string.ui_choose_apps,"Выбор приложений"),this::watchSources);
                if (LampaChannels.installed(this)) option(options,"Lampa",this::lampaOptions);
                boolean auto=prefs().getBoolean(ContextShelf.ENABLED,true);
                int autoRow=options.getChildCount();
                switchRow(getString(R.string.ui_context_shelf),()->prefs().getBoolean(ContextShelf.ENABLED,true),()->{
                    prefs().edit().putBoolean(ContextShelf.ENABLED,!auto).apply();
                    watchOptions(autoRow);
                });
            }
        }
        for (MediaServer server:MediaServer.values()) {
            if (!server.available(this)) continue;
            String current=server.origin(this);
            int index=options.getChildCount();
            category(server.label,current.isEmpty()?UiLanguage.text(R.string.ui_set_address,"Указать адрес"):current,()->{
                serverRow=index;
                editServer(server);
            });
            options.getChildAt(index).setTag(server);
        }
        backButton(this::onBackPressed);
        options.getChildAt(Math.min(options.getChildCount()-1,focus)).requestFocusFromTouch();
    }

    private int sourceRow;
    private void lampaOptions() {
        sourcesPage=true;
        sourceRequest++;
        sourceRow=options.indexOfChild(options.findFocus());
        options.removeAllViews();
        scroll.scrollTo(0,0);
        pageTitle("Lampa");
        boolean direct=TorrResume.configured(this);
        description.setText(direct ? UiLanguage.text(R.string.ui_press_ok_for_vimu_if,"В истории OK откроет ViMu, если доступно. Удерживайте OK для выбора в Lampa.")
                : UiLanguage.text(R.string.ui_press_to_switch_shelves,"На полке нажмите ↑ для смены раздела."));
        for (LampaChannels.Group group : LampaChannels.Group.values()) {
            switchRow(group.display(),()->group.enabled(prefs()),()->
                    prefs().edit().putBoolean(group.key,!group.enabled(prefs())).apply());
        }
        if (direct) {
            switchRow(getString(R.string.ui_resume_directly),()->prefs().getBoolean(TorrResume.KEY,false),()->
                    prefs().edit().putBoolean(TorrResume.KEY,!prefs().getBoolean(TorrResume.KEY,false)).apply());
        }
        backButton(this::onBackPressed);
        options.getChildAt(0).requestFocusFromTouch();
    }

    private void watchSources() {
        sourcesPage=true;
        int request=++sourceRequest;
        sourceRow=options.indexOfChild(options.findFocus());
        options.removeAllViews();
        scroll.scrollTo(0,0);
        pageTitle(UiLanguage.text(R.string.ui_choose_apps,"Выбор приложений"));
        description.setText(UiLanguage.text(R.string.ui_checking_watch_next,"Проверяем Watch Next…"));
        backButton(this::onBackPressed).requestFocus();
        new Thread(()->{
            java.util.Map<String,String> sources=WatchNext.sources(getApplicationContext());
            runOnUiThread(()->{
                if (request!=sourceRequest || !sourcesPage || isDestroyed() || isFinishing()) return;
                options.removeAllViews();
                description.setText(sources.isEmpty() ? UiLanguage.text(R.string.ui_no_sources_available,"Нет доступных источников")
                        : UiLanguage.text(R.string.ui_resume_playback_and_see_recommendations,"Продолжение просмотра и рекомендации на плитках приложений"));
                for (String pkg : sources.keySet()) {
                    String app=sources.get(pkg);
                    switchRow(app,()->WatchNext.included(prefs(),pkg),()->
                            prefs().edit().putBoolean(WatchNext.SOURCE+pkg,!WatchNext.included(prefs(),pkg)).apply());
                }
                backButton(this::onBackPressed);
                options.getChildAt(0).requestFocusFromTouch();
            });
        },"WatchSources").start();
    }

    private void editServer(MediaServer server) {
        editingServer=server;
        options.removeAllViews();
        scroll.scrollTo(0,0);
        pageTitle(server.label);
        String current=server.origin(this);
        description.setText(UiLanguage.text(R.string.ui_http_is_unencrypted_use_only,"HTTP без шифрования. Используйте его только в доверенной сети."));
        EditText address=textField(UiLanguage.text(R.string.ui_ip_and_port_or_https,"IP и порт или https://…"),false);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        SoftLight.type(address,500);
        SoftFieldLabel.attach(address,getString(R.string.soft_address));
        address.setText(current);
        address.setSelection(current.length());
        TextView save=option(options,UiLanguage.text(R.string.ui_save_address,"Сохранить адрес"),()->{
            String next=server.normalize(address.getText().toString());
            if (next==null) {
                serverMessage(UiLanguage.text(R.string.ui_check_ip_and_port_or,"Проверьте IP и порт или HTTPS. Уберите путь, логин и пароль."),true);
                address.requestFocus();
                return;
            }
            saveServer(server,next);
        });
        address.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        address.setOnEditorActionListener((v,action,e)->{
            if (action!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(v.getWindowToken(),0);
            save.requestFocus();
            return true;
        });
        if (!current.isEmpty()) {
            if (server==MediaServer.EMBY) option(options,directEmby()?UiLanguage.text(R.string.ui_manage_emby,"Управление Emby"):UiLanguage.text(R.string.ui_sign_in_to_emby,"Войти в Emby"),()->{
                if (embyBusy) return;
                if (!current.equals(server.normalize(address.getText().toString())) && !directEmby()) {
                    serverMessage(UiLanguage.text(R.string.ui_save_the_address_first,"Сначала сохраните адрес."),true);
                    return;
                }
                embyOptions();
            });
            option(options,UiLanguage.text(R.string.ui_clear_address,"Очистить адрес"),()->saveServer(server,""))
                    .setTextColor(SoftLight.colors(SoftLight.ERROR,SoftLight.ERROR_INK,SoftLight.FOCUS));
        }
        backButton(this::onBackPressed);
        address.requestFocusFromTouch();
    }

    private void saveServer(MediaServer server,String next) {
        if (embyBusy) return;
        if (!server.available(this)) { onBackPressed(); return; }
        if (server==MediaServer.EMBY && !next.equals(server.origin(this)) && directEmby()) {
            description.setText(UiLanguage.text(R.string.ui_disconnect_profile_in_manage_emby,"Сначала отключите профиль в разделе «Управление Emby»."));
            return;
        }
        server.save(this,next);
        if (server==MediaServer.EMBY && !next.isEmpty() && !directEmby()) {
            embyBusy=true;
            EmbyServer client=new EmbyServer(this);
            new Thread(()->{
                client.recoverSession();
                runOnUiThread(()->{
                    embyBusy=false;
                    if (!isDestroyed() && !isFinishing() && editingServer==server) onBackPressed();
                });
            },"EmbySession").start();
        } else onBackPressed();
    }

    private EditText textField(String hint, boolean secret) {
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | (secret ? InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setSaveEnabled(false);
        field.setHint(hint);
        field.setTextSize(16);
        field.setTextColor(Color.WHITE);
        field.setHintTextColor(0xFFD4E3F3);
        field.setBackgroundResource(R.drawable.soft_field);
        SoftLight.type(field,500);
        field.setPadding(dp(16),0,dp(16),0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,dp(48));
        lp.bottomMargin = dp(8);
        options.addView(field,lp);
        return field;
    }

    private void embyOptions() {
        embyPage = true;
        options.removeAllViews();
        pageTitle(UiLanguage.text(R.string.ui_emby_server,"Сервер Emby"));
        scroll.scrollTo(0,0);
        EmbyServer server = new EmbyServer(this);
        if (server.connected()) {
            description.setText(UiLanguage.text(R.string.ui_emby_connected_press_on_an,"Emby подключён. На главной нажмите ↑ над приложением."));
            option(options,UiLanguage.text(R.string.ui_disconnect_emby_on_this_tv,"Отключить Emby на этом ТВ"), () -> embyAction(server,null,null));
            backButton(this::onBackPressed).requestFocus();
            return;
        }
        if ((host.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE)==0) {
            host.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            secureAdded=true;
        }
        String origin=MediaServer.EMBY.origin(this);
        description.setText(origin.startsWith("http://") ? getString(R.string.ui_unencrypted_http, origin) : origin);
        EditText user = textField(UiLanguage.text(R.string.ui_emby_user,"Пользователь Emby"),false);
        EditText password = textField(UiLanguage.text(R.string.ui_emby_password,"Пароль Emby"),true);
        SoftFieldLabel.attach(user,user.getHint().toString());
        SoftFieldLabel.attach(password,password.getHint().toString());
        TextView login = option(options,UiLanguage.text(R.string.ui_connect_emby,"Подключить Emby"), () -> {
            String name = user.getText().toString().trim();
            if (name.isEmpty()) { user.requestFocus(); return; }
            String pw = password.getText().toString();
            password.getText().clear();
            embyAction(server,name,pw);
        });
        password.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        password.setOnEditorActionListener((v,action,e)-> {
            if (action!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(v.getWindowToken(),0);
            login.requestFocus();
            return true;
        });
        backButton(this::onBackPressed);
        user.requestFocus();
    }

    private void embyAction(EmbyServer server,String name,String password) {
        if (embyBusy) return;
        embyBusy=true;
        serverMessage(name==null ? UiLanguage.text(R.string.ui_disconnecting,"Отключение…") : UiLanguage.text(R.string.ui_connecting_316,"Подключение…"),false);
        new Thread(() -> {
            String error = null;
            try {
                if (name==null) server.disconnect();
                else {
                    server.login(name,password);
                    server.save();
                }
            } catch (EmbyServer.Rejected denied) {
                error = UiLanguage.text(R.string.ui_emby_sign_in_failed_check,"Emby отклонил вход. Проверьте имя и пароль.");
            } catch (Exception failed) {
                error = UiLanguage.text(R.string.ui_cannot_connect_to_emby_check,"Не удалось подключить Emby. Проверьте сервер и сеть.");
            }
            String result=error;
            runOnUiThread(() -> {
                embyBusy=false;
                if (isDestroyed() || isFinishing() || !embyPage) return;
                if (result!=null) { serverMessage(result,true); return; }
                releaseSecureFlag();
                if (name!=null) {
                    prefs().edit().putBoolean(WatchNext.ENABLED,true).putBoolean(WatchNext.SYSTEM,false).apply();
                    embyOptions();
                } else {
                    if (!prefs().getBoolean(WatchNext.SYSTEM,false))
                        prefs().edit().putBoolean(WatchNext.ENABLED,false).putBoolean(WatchNext.SYSTEM,true).apply();
                    onBackPressed();
                }
            });
        },"EmbyLogin").start();
    }

    String serviceStatus() {
        switch (HomeStatus.buttons(this)) {
            case "connected": return getString(R.string.ui_service_running);
            case "disconnected": return getString(R.string.ui_service_stopped);
            case "disabled": return getString(R.string.ui_service_off);
            default: return getString(R.string.ui_no_data);
        }
    }

    String homeActionLabel() {
        String action=RemoteButtonConfig.action(this,"home");
        if (RemoteButtonConfig.SYSTEM.equals(action)) return UiLanguage.text(R.string.ui_home_system_launcher,"Кнопка Home: штатный экран");
        if (RemoteButtonConfig.TIMERS.equals(action)) return UiLanguage.text(R.string.ui_home_timers,"Кнопка Home: таймеры");
        if (action.startsWith("app:")) return UiLanguage.text(R.string.ui_home_launch_app,"Кнопка Home: запуск приложения");
        return UiLanguage.text(R.string.ui_home_kassatka_tv,"Кнопка Home: Кассатка-ТВ");
    }

    private String homeActionValue() {
        String action=RemoteButtonConfig.action(this,"home");
        if (RemoteButtonConfig.SYSTEM.equals(action)) return getString(R.string.control_home_system);
        if (RemoteButtonConfig.TIMERS.equals(action)) return getString(R.string.ui_control_center);
        if (action.startsWith("app:")) return getString(R.string.control_home_app);
        return getString(R.string.ui_kassatka_tv);
    }

    private TextView volumeTest;
    private final Runnable finishTest=this::stopVolumeTest;

    private void stopVolumeTest() {
        if (volumeTest==null) return;
        RemoteKeyService.testVolume(false);
        volumeTest.removeCallbacks(finishTest);
        volumeTest.setText(R.string.volume_filter_test);
        volumeTest=null;
    }

    private void remoteOptions() {
        description.setText(serviceStatus());
        LinearLayout remote=category(getString(R.string.ui_remote_buttons),HomeStatus.buttonsLabel(this),
                () -> nested(new Intent(this,RemoteButtonsActivity.class)));
        buttonsValue=(TextView)remote.getChildAt(1);
        LinearLayout home = category(getString(R.string.ui_home_button),homeActionValue(), () -> {
            boolean system = RemoteButtonConfig.SYSTEM.equals(
                    RemoteButtonConfig.action(this, "home"));
            RemoteButtonConfig.setAction(this, "home", system
                    ? RemoteButtonConfig.HOME : RemoteButtonConfig.SYSTEM);
            homeButtonValue.setText(homeActionValue());
            DiagnosticLog.add(this, "Home action changed: "
                    + (system ? "Kassatka" : "system"));
            if (system && !RemoteKeyService.isConnected())
                message(UiLanguage.text(R.string.ui_enable_remote_service_for_home,"Для кнопки Home включите службу кнопок"));
        });
        homeButtonValue=(TextView)home.getChildAt(1);
        switchRow(getString(R.string.control_hold),()->VolumeKeyWindow.enabled(this),()->{
            stopVolumeTest();
            boolean enabled=!VolumeKeyWindow.enabled(this);
            RemoteButtonConfig.prefs(this).edit().putBoolean(VolumeKeyWindow.ENABLED,enabled).apply();
            RemoteKeyService.refreshVolumeMode();
        });
        options.addView(label(getString(R.string.volume_hold_hint),14,0xFFD4E3F3));
        TextView test=option(options,getString(R.string.volume_filter_test),()->{});
        test.setOnClickListener(v->{
            if (volumeTest!=null) { stopVolumeTest(); return; }
            if (!RemoteKeyService.testVolume(true)) {message(UiLanguage.text(R.string.ui_check_remote_service_and_close,"Проверьте службу кнопок и закройте таймеры"));return;}
            volumeTest=test;
            test.setText(R.string.volume_filter_stop);
            test.postDelayed(finishTest,VolumeKeyWindow.TEST_MS);
        });
        if (!RemoteKeyService.isConnected())
            options.addView(label(UiLanguage.text(R.string.ui_open_tv_settings_accessibility_kassatka,"Чтобы включить службу, откройте настройки ТВ → Специальные возможности → Кассатка-ТВ: кнопки пульта."),14,0xFFD4E3F3));
    }

    private void saverOptions() {
        category(getString(R.string.ui_screensaver_catalog),"", () -> nested(new Intent(this,SceneLibraryActivity.class))).setTag("sceneCatalog");
        LinearLayout saverTime = category(getString(R.string.control_delay), "", () -> {
            int minutes = ScreenSaverPrefs.next(ScreenSaverPrefs.minutes(this),
                    ScreenSaverPrefs.MINUTES);
            ScreenSaverPrefs.get(this).edit().putInt("minutes", minutes).apply();
            updateSaverLabels();
        });
        LinearLayout saverVolume = category(getString(R.string.control_volume), "", () -> {
            int volume = ScreenSaverPrefs.next(ScreenSaverPrefs.volume(this),
                    ScreenSaverPrefs.VOLUMES);
            ScreenSaverPrefs.get(this).edit().putInt("volume", volume).apply();
            updateSaverLabels();
        });
        saverTime.setTag("saverTime");
        saverVolume.setTag("saverVolume");
        category(getString(R.string.control_rotation),"", () -> {
            SceneStore scenes=new SceneStore(this);
            int next=(scenes.mode()+1)%SceneStore.modes().length;
            scenes.prefs.edit().putInt("mode",next).apply();
            updateSaverLabels();
        }).setTag("mode");
        option(options,UiLanguage.text(R.string.ui_preview,"Предпросмотр"), () -> {
            SceneCatalog.Scene choice=new SceneStore(this).nextIdle(false);
            if (choice==null) {
                message(UiLanguage.text(R.string.ui_download_a_screensaver_or_add,"Скачайте заставку или включите её в автосмену"));
                return;
            }
            nested(new Intent(this,WakeVideoActivity.class)
                    .putExtra(WakeVideoActivity.EXTRA_PREVIEW,choice.id)
                    .putExtra(WakeVideoActivity.EXTRA_SCREENSAVER,true)
                    .putExtra("wake_video_volume",ScreenSaverPrefs.volume(this)));
        });
        switchRow(getString(R.string.ui_home_screen_only),()->ScreenSaverPrefs.homeOnly(this),()->
                ScreenSaverPrefs.get(this).edit().putBoolean(ScreenSaverPrefs.HOME_ONLY,
                        !ScreenSaverPrefs.homeOnly(this)).apply()).setTag("saverScope");
        exclusionsRow=options.getChildCount();
        option(options,UiLanguage.text(R.string.ui_app_exclusions,"Исключения для приложений"),this::showSaverExclusions).setTag("saverExclusions");
        option(options,UiLanguage.text(R.string.ui_screensaver_storage,"Память заставок"),()->nested(new Intent(this,SceneLibraryActivity.class)
                .putExtra(SceneLibraryActivity.STORAGE,true))).setTag("saverStorage");
        SharedPreferences scenePrefs=new SceneStore(this).prefs;
        switchRow(getString(R.string.control_news),()->SceneNews.enabled(scenePrefs),()->{
            SceneNews.toggle(scenePrefs);
            updateSaverLabels();
        }).setTag("sceneNews");
        updateSaverLabels();
        TextView note=label(UiLanguage.text(R.string.ui_live_tv_and_hdmi_are,"LiveTV и HDMI защищены автоматически. Для запуска поверх других приложений нужна служба кнопок."),
                13, 0xFFD4E3F3);
        note.setPadding(0,0,0,dp(10));
        options.addView(note);
    }

    private void showSaverExclusions() {
        saverExclusions=true;
        int request=++sourceRequest;
        pageTitle(UiLanguage.text(R.string.ui_exclusions,"Исключения"));
        options.removeAllViews();
        scroll.scrollTo(0,0);
        description.setText(UiLanguage.text(R.string.ui_loading_apps,"Загружаем приложения…"));
        backButton(this::onBackPressed).requestFocusFromTouch();
        new Thread(()->{
            android.content.Context app=getApplicationContext();
            java.util.Map<String,String> labels=new java.util.LinkedHashMap<>();
            java.util.Set<String> protectedApps=new java.util.HashSet<>();
            try {
                for (android.content.pm.ResolveInfo item:MainActivity.installedApps(app)) {
                    String pkg=item.activityInfo.packageName;
                    CharSequence label=item.activityInfo.loadLabel(app.getPackageManager());
                    String name=label==null ? pkg : label.toString();
                    labels.put(pkg,name);
                    if (IdleSaver.tvSource(pkg,item.activityInfo.name,name) ||
                            IdleSaver.tvSource(pkg,"",WatchNext.label(app.getPackageManager(),pkg))) protectedApps.add(pkg);
                }
            } catch (RuntimeException unavailable) { /* Packages can change during enumeration. */ }
            java.util.List<String> apps=new java.util.ArrayList<>(labels.keySet());
            apps.sort(java.util.Comparator.comparing(labels::get,String.CASE_INSENSITIVE_ORDER));
            runOnUiThread(()->{
                if (!saverExclusions || sourceRequest!=request || isDestroyed() || isFinishing()) return;
                options.removeAllViews();
                description.setText(apps.isEmpty() ? UiLanguage.text(R.string.ui_app_list_unavailable,"Список приложений недоступен") :
                        ScreenSaverPrefs.homeOnly(this) ? UiLanguage.text(R.string.ui_screensaver_currently_runs_on_home,"Сейчас заставка работает только на главном экране") :
                        UiLanguage.text(R.string.ui_press_ok_to_block_or,"OK — запретить или разрешить заставку в приложении"));
                for (String pkg:apps) {
                    LinearLayout row;
                    if (protectedApps.contains(pkg)) {
                        row=category(labels.get(pkg),getString(R.string.ui_protected),
                                ()->message(getString(R.string.ui_live_tv_and_hdmi_are_341)));
                    } else {
                        row=switchRow(labels.get(pkg),R.string.ui_excluded,R.string.ui_allowed,
                                ()->ScreenSaverPrefs.excluded(this,pkg),()->ScreenSaverPrefs.get(this).edit()
                                        .putBoolean(ScreenSaverPrefs.EXCLUDE+pkg,!ScreenSaverPrefs.excluded(this,pkg)).apply());
                    }
                    row.setTag(pkg);
                }
                backButton(this::onBackPressed);
                options.getChildAt(0).requestFocusFromTouch();
            });
        },"SaverApps").start();
    }

    private void inputOptions() {
        description.setText(UiLanguage.text(R.string.ui_select_an_input_to_rename,"Выберите вход, чтобы изменить имя"));
        switchRow(getString(R.string.control_highlight),()->prefs().getBoolean(HdmiInputs.HIGHLIGHT,false),()->
                prefs().edit().putBoolean(HdmiInputs.HIGHLIGHT,!prefs().getBoolean(HdmiInputs.HIGHLIGHT,false)).apply());
        java.util.List<HdmiInputs.Port> ports = HdmiInputs.list(this);
        if (ports.isEmpty()) options.addView(label(UiLanguage.text(R.string.ui_tv_did_not_provide_inputs,"ТВ не предоставил список входов"),14,0xFFD4E3F3));
        for (HdmiInputs.Port port : ports) {
            category(prefs().getString(HdmiInputs.ALIAS+port.id,port.label),
                    port.disconnected?getString(R.string.control_no_signal):"",()->editInput(port)).setTag(port.id);
        }
        option(options,UiLanguage.text(R.string.ui_open_hdmi_inputs,"Открыть HDMI"), () -> nested(new Intent(this,InputSourceActivity.class)));
    }

    private void editInput(HdmiInputs.Port port) {
        editingPort = port;
        TvMotion.slide(scroll,false);
        options.removeAllViews();
        scroll.scrollTo(0,0);
        description.setText(getString(R.string.ui_system_name, port.label));
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setTextColor(Color.WHITE);
        name.setTextSize(16);
        SoftLight.type(name,550);
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(32)});
        name.setBackgroundResource(R.drawable.soft_field);
        name.setPadding(dp(16),0,dp(16),0);
        String key = HdmiInputs.ALIAS + port.id;
        name.setText(prefs().getString(key,port.label));
        name.selectAll();
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1,dp(46));
        params.bottomMargin=dp(8);
        options.addView(name,params);
        option(options,UiLanguage.text(R.string.ui_save_name,"Сохранить имя"), () -> {
            String alias = name.getText().toString().trim();
            if (alias.isEmpty()) { message(UiLanguage.text(R.string.ui_enter_input_name,"Введите имя входа")); return; }
            prefs().edit().putString(key,alias).apply();
            onBackPressed();
        });
        option(options,UiLanguage.text(R.string.ui_restore_system_name,"Вернуть системное имя"), () -> {
            prefs().edit().remove(key).apply();
            onBackPressed();
        });
        backButton(this::onBackPressed);
        name.requestFocus();
    }

    // Only reuse the spare views after navigation has settled on System.
    // These are layout hints, never the source of visibility, actions or status.
    private final Runnable prepareSystem=()->{
        if (closed || page>=0 || !options.isShown() || options.getWidth()==0
                || options.getChildCount()<=4 || !options.getChildAt(4).isFocused()
                || spareRows.size()<10 || documents==null || documents.available==null) return;
        options.removeCallbacks(prepareHome);
        takeStagedHome(false);
        int[] labels={R.string.ui_system_settings,R.string.ui_diagnostic_log,
                R.string.ui_back_up_settings,R.string.ui_restore_settings,
                R.string.ui_usb_backups,R.string.ui_updates,R.string.ui_usage_statistics,
                R.string.ui_tv_diagnostics,R.string.ui_initial_setup,R.string.ui_back};
        int width=View.MeasureSpec.makeMeasureSpec(options.getWidth(),View.MeasureSpec.EXACTLY);
        java.util.Iterator<TextView> rows=spareRows.iterator();
        for (int id:labels) {
            if (!documents.available && (id==R.string.ui_back_up_settings || id==R.string.ui_restore_settings)) continue;
            TextView row=rows.next();
            bindText(row,getString(id));
            row.measure(width,View.MeasureSpec.UNSPECIFIED);
        }
    };

    private int sizeOrigin=-1;
    private void textOptions(int origin) {
        sizeOrigin=origin;
        options.removeAllViews();
        scroll.scrollTo(0,0);
        pageTitle(getString(R.string.read_size));
        description.setText(R.string.read_scope);
        int current=TvReadability.index(this);
        TextView focus=null;
        for(int i=0;i<TvReadability.LABELS.length;i++){
            int index=i;
            TextView choice=option(options,getString(TvReadability.LABELS[i]),()->{
                TvReadability.select(this,index);
                spareRows.clear();
                spareCategories.clear();
                display(4,origin);
            });
            choice.setTextSize(16*(1+index*.1f));
            if(current==i)SoftLight.leading(choice,R.drawable.soft_check);
            if(i==current)focus=choice;
        }
        TextView sample=label("20:10 – 21:00  ·  "+getString(R.string.iptv_grid),16,SoftLight.MINT);
        for(int i=0;i<TvReadability.LABELS.length;i++) {
            float preview=16*(1+i*.1f);
            options.getChildAt(i).setOnFocusChangeListener((v,selected)->{
                if(selected)sample.setTextSize(preview);
            });
        }
        sample.setGravity(Gravity.CENTER);
        sample.setPadding(0,dp(22),0,dp(8));
        options.addView(sample);
        if(focus!=null) focus.requestFocusFromTouch();
    }

    private void systemOptions() {
        description.setText(getString(R.string.ui_kassatka_tv_350, BuildConfig.VERSION_NAME));
        homeStatus = label("", 13, 0xFFD4E3F3);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
        statusParams.topMargin = dp(8);
        statusParams.bottomMargin = dp(4);
        options.addView(homeStatus, statusParams);
        homeRow=options.getChildCount();
        LinearLayout row=category(getString(R.string.ui_set_as_home),"",this::requestHomeRole);
        homeValue=(TextView)row.getChildAt(1);
        option(options,UiLanguage.text(R.string.ui_system_settings,"Системные настройки"), () -> nested(new Intent(Settings.ACTION_SETTINGS)));
        option(options,UiLanguage.text(R.string.ui_diagnostic_log,"Журнал диагностики"), () -> nested(new Intent(this,DiagnosticsActivity.class)));
        if (documentsAvailable()) {
            option(options,UiLanguage.text(R.string.ui_back_up_settings,"Сохранить копию настроек"), () -> document(EXPORT));
            option(options,UiLanguage.text(R.string.ui_restore_settings,"Загрузить копию настроек"), () -> document(IMPORT));
        }
        category(getString(R.string.ui_language),UiLanguage.label(),this::chooseLanguage).setTag("language");
        if(!PhoneLayout.active(this)){
            int index=options.getChildCount();
            category(getString(R.string.read_size),getString(TvReadability.LABELS[TvReadability.index(this)]),
                    ()->textOptions(index)).setTag("textSize");
        }
        usbRow=options.getChildCount();
        option(options,UiLanguage.text(R.string.ui_usb_backups,"Копии на USB"), () -> scanUsb(null,null));
        updatesRow=options.getChildCount();
        option(options,UiLanguage.text(R.string.ui_updates,"Обновления"), () -> {
            homeStatus=null;
            updates=Updates.get(this);
            updates.attach(this);
            renderUpdates();
        });
        statsRow=options.getChildCount();
        option(options,UiLanguage.text(R.string.ui_usage_statistics,"Статистика использования"),this::showStats).setTag("usageStats");
        diagnosticsRow=options.getChildCount();
        option(options,UiLanguage.text(R.string.ui_tv_diagnostics,"Диагностика ТВ"),this::showDiagnostics).setTag("tvDiagnostics");
        setupRow=options.getChildCount();
        option(options,UiLanguage.text(R.string.ui_initial_setup,"Первоначальная настройка"),()->startSetup(false)).setTag("firstSetup");
    }

    private TextView reading(String name,String value) {
        LinearLayout row=new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16),dp(5),dp(16),dp(5));
        if (options.getChildCount()%2==0) row.setBackground(SoftLight.plate(this,0x661e364c,9));
        row.addView(label(name,14,SoftLight.SOFT),new LinearLayout.LayoutParams(dp(132),-2));
        TextView result=label(value,14,SoftLight.TEXT);
        SoftLight.type(result,600);
        result.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        row.addView(result,new LinearLayout.LayoutParams(0,-2,1));
        options.addView(row);
        return result;
    }

    private void showDiagnostics() {
        diagnosticsPage=true;
        readingDiagnostics=false;
        homeStatus=null;
        options.removeAllViews();
        scroll.scrollTo(0,0);
        pageTitle(UiLanguage.text(R.string.ui_tv_diagnostics,"Диагностика ТВ"));
        description.setText(TvDiagnostics.model());
        reading(UiLanguage.text(R.string.ui_display_mode,"Режим экрана"),TvDiagnostics.display(contentRoot.getDisplay()));
        TextView ram=reading(UiLanguage.text(R.string.ui_launcher_ram,"ОЗУ лаунчера"),"…");
        TextView disk=reading(UiLanguage.text(R.string.ui_free_space,"Свободно на ТВ"),"…");
        TextView network=reading(UiLanguage.text(R.string.ui_connection,"Подключение"),"…");
        TextView remote=reading(UiLanguage.text(R.string.ui_remote,"Пульт"),"…");
        TextView fps=reading(UiLanguage.text(R.string.ui_animation,"Анимация"),"…");
        TextView delivery=reading(UiLanguage.text(R.string.ui_statistics,"Статистика"),"…");
        delivery.setTag("delivery");
        ((LinearLayout.LayoutParams)((View)delivery.getParent()).getLayoutParams()).bottomMargin=dp(8);
        TextView refresh=option(options,UiLanguage.text(R.string.ui_refresh_values,"Обновить показатели"),()->{});
        SoftLight.leading(refresh,R.drawable.soft_refresh);
        refresh.setTag("refreshTv");
        backButton(this::onBackPressed);
        refresh.setOnClickListener(v->{
            if (readingDiagnostics) return;
            readingDiagnostics=true;
            refresh.setAlpha(0.6f);
            UsageStats stats=UsageStats.get(this);
            fps.setText(stats.animation());
            delivery.setText(stats.deliveryDetails());
            android.content.Context app=getApplicationContext();
            MotionDiagnostics.worker().post(()->{
                String pss=TvDiagnostics.memory(), free=TvDiagnostics.space(app);
                String connection=TvDiagnostics.network(app);
                String buttons;
                try { buttons=serviceStatus(); }
                catch (RuntimeException unavailable) { buttons=UiLanguage.text(R.string.ui_no_data,"Нет данных"); }
                String status=buttons;
                runOnUiThread(()->{
                    if (!diagnosticsPage || refresh.getParent()!=options) return;
                    ram.setText(pss);
                    disk.setText(free);
                    network.setText(connection);
                    remote.setText(status);
                    readingDiagnostics=false;
                    refresh.setAlpha(1f);
                });
            });
        });
        refresh.requestFocusFromTouch();
        refresh.performClick();
    }

    private void showStats() {
        statsPage=true;
        statsPolicy=false;
        homeStatus=null;
        options.removeAllViews();
        scroll.scrollTo(0,0);
        pageTitle(UiLanguage.text(R.string.ui_usage_statistics,"Статистика использования"));
        UsageStats stats=UsageStats.get(this);
        description.setText(stats.deliveryDetails());
        TextView details=label(getString(R.string.stats_summary),14,0xFFE1EAF5);
        serviceNote(details,0,SoftLight.MINT);
        // Keep Back in view even with a two-line delivery status.
        details.setPadding(dp(13),dp(8),dp(13),dp(8));
        details.setLineSpacing(0,1f);
        details.setIncludeFontPadding(false);
        TextView toggle=option(options,stats.enabled()?UiLanguage.text(R.string.ui_disable_and_remove_id,"Отключить и удалить ID с ТВ"):UiLanguage.text(R.string.ui_enable_reporting,"Включить отправку"),()->{
            if (stats.enabled()) stats.disable();
            else stats.enable();
            showStats();
        });
        SoftLight.leading(toggle,stats.enabled()?R.drawable.soft_trash:R.drawable.service_chart);
        toggle.setTag("statsToggle");
        TextView policy=option(options,getString(R.string.stats_policy),()->showStatsPolicy(0));
        SoftLight.leading(policy,R.drawable.soft_backup);
        policy.setTag("statsPolicy");
        backButton(this::onBackPressed);
        toggle.requestFocusFromTouch();
    }

    private void showStatsPolicy(int index) {
        String[] headings=getResources().getStringArray(R.array.stats_policy_headings);
        String[] pages=getResources().getStringArray(R.array.stats_policy_pages);
        statsPolicy=true;
        options.removeAllViews();
        scroll.scrollTo(0,0);
        pageTitle(headings[index]);
        description.setText(getString(R.string.stats_policy_position,index+1,pages.length));
        TextView body=label(pages[index],15,0xFFE1EAF5);
        body.setTag("statsPolicyText");
        serviceNote(body,0,SoftLight.MINT);
        boolean last=index==pages.length-1;
        TextView next=option(options,getString(last?R.string.stats_policy_return:R.string.stats_policy_next),()->{
            if (last) onBackPressed();
            else showStatsPolicy(index+1);
        });
        next.setTag("statsPolicyNext");
        next.setGravity(Gravity.CENTER);
        next.setOnKeyListener((v,key,event)->{
            if (key!=KeyEvent.KEYCODE_DPAD_LEFT && key!=KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            if (event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0) {
                int target=index+(key==KeyEvent.KEYCODE_DPAD_RIGHT?1:-1);
                if (target>=0 && target<pages.length) showStatsPolicy(target);
            }
            return true;
        });
        next.requestFocusFromTouch();
    }

    private void serviceNote(TextView view,int icon,int tint) {
        ServiceUi.note(view,icon,tint);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
        p.bottomMargin=dp(10);
        options.addView(view,p);
    }

    void renderUpdates() {
        if (updates==null || isFinishing() || isDestroyed()) return;
        View selected=options.findFocus();
        Object tag=selected==null ? null : selected.getTag();
        options.removeAllViews();
        scroll.scrollTo(0,0);
        pageTitle(UiLanguage.text(R.string.ui_updates,"Обновления"));
        long last=updates.lastTime();
        String version=getString(R.string.ui_app_version, getString(R.string.ui_kassatka_tv), BuildConfig.VERSION_NAME);
        description.setText(last==0 ? version : getString(R.string.ui_check, version,
                new java.text.SimpleDateFormat("dd.MM.yyyy HH:mm",getResources().getConfiguration().getLocales().get(0))
                        .format(new java.util.Date(last))));
        TextView state=label(updates.status(),16,Color.WHITE);
        SoftLight.type(state,600);
        serviceNote(state,R.drawable.soft_refresh,SoftLight.MINT);
        UpdateFeed.Release release=updates.offer();
        if (release!=null) {
            String details=(UiLanguage.text(R.string.ui_version,"Версия") + " ")+release.name+"  ·  "+android.text.format.Formatter.formatFileSize(this,release.bytes);
            details+=release.github ? "  ·  GitHub" : "  ·  S3";
            if (!release.notes.isEmpty()) details+="\n"+release.notes;
            TextView notes=label(details,14,0xFFD4E3F3);
            notes.setPadding(dp(6),0,dp(6),dp(12));
            options.addView(notes);
        }
        TextView first=option(options,UiLanguage.text(R.string.ui_check_now,"Проверить сейчас"), () -> updates.check(true));
        first.setTag("check");
        // Keep focus on the initiating row during a quick check. Updates rejects repeats.
        first.setEnabled(!updates.downloading());
        first.setAlpha(updates.busy() ? 0.5f : 1f);
        if (updates.downloading()) {
            first=option(options,UiLanguage.text(R.string.ui_cancel_download,"Отменить загрузку"),updates::cancel);
            SoftLight.leading(first,R.drawable.quick_close);
            first.setTag("stop");
        } else if (release!=null && !updates.busy()) {
            if (updates.allowed()) {
                option(options,UiLanguage.text(R.string.ui_update,"Обновить"),updates::install).setTag("install");
            } else {
                TextView hint=label(UiLanguage.text(R.string.ui_allow_installs_from_this_source,"В Android разрешите установку из этого источника. Затем вернитесь и выберите «Обновить»."),14,0xFFD4E3F3);
                serviceNote(hint,R.drawable.service_warning,SoftLight.GOLD);
                option(options,UiLanguage.text(R.string.ui_android_permission,"Разрешение в Android"), () -> nested(new Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        android.net.Uri.parse("package:"+getPackageName())))).setTag("install");
            }
        }
        LinearLayout auto=switchRow(getString(R.string.control_updates),updates::auto, () -> {
            updates.toggle();
            renderUpdates();
        });
        auto.setTag("auto");
        backButton(this::onBackPressed).setTag("back");
        if ("stop".equals(tag) && !updates.downloading()) tag="install";
        View target=tag==null ? null : options.findViewWithTag(tag);
        if (target==null || !target.isEnabled()) target=first.isEnabled()?first:auto;
        target.requestFocus();
    }

    // Resolve the two TV document stubs off the input path. The probe never
    // captures the panel and cannot update a later screen after returning.
    private static final class DocumentProbe {
        volatile Boolean available;
    }
    private void probeDocuments() {
        if (documents!=null) return;
        DocumentProbe probe=new DocumentProbe();
        documents=probe;
        PackageManager manager=getApplicationContext().getPackageManager();
        MotionDiagnostics.worker().post(()->probe.available=documentsAvailable(manager));
    }

    private boolean documentsAvailable() {
        Boolean result=documents==null ? null : documents.available;
        return result!=null ? result : documentsAvailable(getPackageManager());
    }

    private static boolean documentsAvailable(PackageManager manager) {
        try {
            return !documentStub(manager,Intent.ACTION_CREATE_DOCUMENT,"application/json")
                    && !documentStub(manager,Intent.ACTION_OPEN_DOCUMENT,"*/*");
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static boolean documentStub(PackageManager manager,String action,String type) {
        Intent intent=new Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType(type);
        android.content.ComponentName target=intent.resolveActivity(manager);
        return target!=null && "com.android.tv.frameworkpackagestubs".equals(target.getPackageName());
    }

    private void scanUsb(String id,String focus) {
        if (busy) return;
        busy=true;
        usbMode=true;
        importPlan=null;
        homeStatus=null;
        pageTitle(UiLanguage.text(R.string.ui_usb_backups,"Копии на USB"));
        description.setText(UiLanguage.text(R.string.ui_finding_drives,"Поиск накопителей…"));
        options.removeAllViews();
        new Thread(() -> {
            try {
                if (id==null) {
                    java.util.List<UsbSettings.Drive> drives=UsbSettings.drives(this);
                    runOnUiThread(() -> showDrives(drives,focus,null));
                } else {
                    UsbSettings.Drive drive=UsbSettings.current(this,id);
                    listCopies(drive,focus,null);
                }
            } catch (Exception failure) {
                usbError(UiLanguage.text(R.string.ui_drive_unavailable_check_connection_and,"Накопитель недоступен. Проверьте подключение и обновите список."));
            }
        },"usb-scan").start();
    }

    private void usbError(String message) {
        runOnUiThread(() -> showDrives(java.util.Collections.emptyList(),null,message));
    }

    private void showDrives(java.util.List<UsbSettings.Drive> drives,String focus,String error) {
        busy=false;
        if (isFinishing() || isDestroyed() || !usbMode) return;
        usbDrive=null;
        options.removeAllViews();
        scroll.scrollTo(0,0);
        description.setText(error!=null ? error : drives.isEmpty() ? UiLanguage.text(R.string.ui_connect_a_usb_drive_and,"Подключите флешку и обновите список.")
                : UiLanguage.text(R.string.ui_select_a_drive_to_save,"Выберите накопитель для сохранения или восстановления настроек"));
        for (UsbSettings.Drive drive : drives) {
            category(drive.label,drive.writable?"":getString(R.string.control_read_only),
                    ()->scanUsb(drive.id,null)).setTag(drive.id);
        }
        option(options,UiLanguage.text(R.string.ui_refresh_list,"Обновить список"), () -> scanUsb(null,null));
        backButton(this::onBackPressed);
        focusUsb(focus);
    }

    private void focusUsb(String tag) {
        View target=tag==null ? null : options.findViewWithTag(tag);
        (target==null ? options.getChildAt(0) : target).requestFocus();
    }

    private void listCopies(UsbSettings.Drive drive,String focus,String status) {
        java.util.List<UsbSettings.Copy> copies=UsbSettings.copies(this,drive);
        runOnUiThread(() -> {
            busy=false;
            if (isFinishing() || isDestroyed() || !usbMode) return;
            usbDrive=drive;
            usbFocus=focus;
            options.removeAllViews();
            scroll.scrollTo(0,0);
            description.setText(status!=null ? status : drive.label+(drive.writable ? "" : (" " + UiLanguage.text(R.string.ui_read_only,"· только чтение"))));
            if (drive.writable) option(options,UiLanguage.text(R.string.ui_save_to_usb,"Сохранить на USB"), () -> transferUsb(null));
            option(options,UiLanguage.text(R.string.ui_refresh_list,"Обновить список"), () -> scanUsb(drive.id,null));
            TextView heading=label(copies.isEmpty() ? UiLanguage.text(R.string.ui_no_kassatka_tv_backups_found,"Доступных копий Кассатка-ТВ не найдено")
                    : UiLanguage.text(R.string.ui_choose_backup_to_restore,"Выберите копию для восстановления"),14,0xFFD4E3F3);
            heading.setPadding(dp(4),dp(8),0,dp(10));
            options.addView(heading);
            for (UsbSettings.Copy copy : copies) {
                TextView row=option(options,copy.name, () -> transferUsb(copy));
                row.setTag(copy.folder+copy.name);
                row.setTextSize(14);
            }
            backButton(this::onBackPressed);
            focusUsb(focus);
        });
    }

    private void transferUsb(UsbSettings.Copy selected) {
        if (busy || usbDrive==null) return;
        busy=true;
        String id=usbDrive.id;
        description.setText(selected==null ? UiLanguage.text(R.string.ui_saving_and_checking_backup,"Сохранение и проверка копии…") : UiLanguage.text(R.string.ui_checking_file,"Проверка файла…"));
        new Thread(() -> {
            try {
                UsbSettings.Drive drive=UsbSettings.current(this,id);
                if (selected==null) {
                    UsbSettings.Copy saved=UsbSettings.export(this,drive);
                    listCopies(drive,saved.folder+saved.name,(UiLanguage.text(R.string.ui_backup_verified_and_saved_to,"Копия проверена и сохранена в") + " ")+saved.folder);
                } else {
                    try (java.io.InputStream input=selected.open(this)) {
                        SettingsCopy.Plan plan=SettingsCopy.decode(this,input);
                        runOnUiThread(() -> {
                            busy=false;
                            if (isFinishing() || isDestroyed() || !usbMode) return;
                            usbFocus=selected.folder+selected.name;
                            confirmImport(plan);
                        });
                    }
                }
            } catch (Exception failure) {
                runOnUiThread(() -> {
                    busy=false;
                    if (isFinishing() || isDestroyed() || !usbMode) return;
                    description.setText(selected==null
                            ? UiLanguage.text(R.string.ui_cannot_write_check_free_space,"Запись не удалась. Проверьте свободное место и доступ к разделу или выберите другой.")
                            : UiLanguage.text(R.string.ui_file_unavailable_or_damaged_settings,"Файл недоступен или повреждён. Настройки не изменены."));
                });
            }
        },"usb-copy").start();
    }

    private void document(int request) {
        if (busy) return;
        returnFocus=options.findFocus();
        Intent picker = new Intent(request == IMPORT ? Intent.ACTION_OPEN_DOCUMENT : Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY,true)
                .setType(request == IMPORT ? "*/*" : "application/json");
        if (request == EXPORT) picker.putExtra(Intent.EXTRA_TITLE,"Kassatka-TV.json");
        try { startActivityForResult(picker,request); }
        catch (RuntimeException unavailable) { message(UiLanguage.text(R.string.ui_no_file_picker_installed,"На ТВ нет системного выбора файлов")); }
    }

    private void message(String text) {
        Toast.makeText(this,text,Toast.LENGTH_LONG).show();
    }

    void onActivityResult(int request, int result, Intent data) {
        if (request==HOME_REQUEST) {
            finishHomeRequest(result==Activity.RESULT_OK?"ok":result==Activity.RESULT_CANCELED?"cancel":"other");
            return;
        }
        if (request==CONFIRM_UPDATE && updates!=null) updates.confirmationClosed();
        if (request != EXPORT && request != IMPORT) return;
        if (result != Activity.RESULT_OK || data == null || data.getData() == null) return;
        android.net.Uri uri = data.getData();
        if (!"content".equals(uri.getScheme())) { message(UiLanguage.text(R.string.ui_select_a_local_document,"Выберите локальный документ")); return; }
        busy = true;
        description.setText(request == IMPORT ? UiLanguage.text(R.string.ui_checking_file,"Проверка файла…") : UiLanguage.text(R.string.ui_saving_backup,"Сохранение копии…"));
        new Thread(() -> {
            try {
                if (request == EXPORT) {
                    byte[] copy = SettingsCopy.encode(this).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    try (java.io.OutputStream out = getContentResolver().openOutputStream(uri,"wt")) {
                        if (out == null) throw new java.io.IOException();
                        out.write(copy);
                    }
                    completed(UiLanguage.text(R.string.ui_settings_saved,"Копия настроек сохранена"),4);
                } else {
                    SettingsCopy.Plan plan;
                    try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new java.io.IOException();
                        plan = SettingsCopy.decode(this,in);
                    }
                    runOnUiThread(() -> {
                        busy=false;
                        if (!isFinishing() && !isDestroyed() && page == 4) confirmImport(plan);
                    });
                }
            } catch (Exception failure) {
                completed(request == IMPORT ? UiLanguage.text(R.string.ui_file_unavailable_or_invalid_settings,"Файл недоступен или имеет неверный формат. Настройки сохранены без изменений.")
                        : UiLanguage.text(R.string.ui_cannot_save_backup,"Не удалось записать копию настроек"), request == EXPORT ? 4 : 5);
            }
        },"settings-document").start();
    }

    private void completed(String text,int focus) {
        runOnUiThread(() -> {
            busy=false;
            if (isFinishing() || isDestroyed()) return;
            if (usbMode && usbDrive!=null) scanUsb(usbDrive.id,usbFocus);
            else if (page == 4) display(4,focus);
            message(text);
        });
    }

    private void confirmImport(SettingsCopy.Plan plan) {
        importPlan=plan;
        pageTitle(getString(R.string.ui_restore_settings));
        TvMotion.pop(scroll);
        options.removeAllViews();
        scroll.scrollTo(0,0);
        description.setText(usbMode ? UiLanguage.text(R.string.ui_restore_settings_from_usb,"Восстановить настройки из копии на USB?") + "\n"
                + (usbDrive==null?"":usbDrive.label+" · ")+usbFocus
                : UiLanguage.text(R.string.ui_restore_settings_from_file,"Восстановить настройки из файла?"));
        String scope=plan.version==2?UiLanguage.text(R.string.ui_order_visibility_shelves_and_screensaver,"Будут заменены порядок, видимость, настройки полок и исключения заставки.")
                :UiLanguage.text(R.string.ui_an_older_backup_will_preserve,"Старая копия сохранит текущие настройки полок и исключения заставки.");
        TextView info=label(plan.summary() + "\n\n"+scope+(" " + UiLanguage.text(R.string.ui_no_apps_will_be_installed,"Приложения не устанавливаются.")),15,0xFFD4E3F3);
        serviceNote(info,R.drawable.service_warning,SoftLight.GOLD);
        TextView cancel=option(options,UiLanguage.text(R.string.ui_cancel,"Отмена"),this::onBackPressed);
        SoftLight.leading(cancel,R.drawable.quick_close);
        cancel.requestFocusFromTouch();
        TextView apply=option(options,UiLanguage.text(R.string.ui_apply,"Применить"), () -> {
            if (busy || importPlan != plan) return;
            busy=true;
            new Thread(() -> {
                try {
                    plan.apply(this);
                    completed((UiLanguage.text(R.string.ui_settings_restored,"Настройки восстановлены.") + " ") + plan.summary(),5);
                } catch (java.io.IOException error) { completed(UiLanguage.text(R.string.ui_cannot_restore_settings,"Не удалось восстановить настройки"),5); }
            },"apply-settings").start();
        });
        ServiceUi.icon(apply,R.drawable.soft_backup,SoftLight.GOLD,21);
    }

    void onBackPressed() {
        goingBack=true;
        try { back(); } finally { goingBack=false; }
    }

    private void back() {
        if(sizeOrigin>=0){display(4,sizeOrigin);return;}
        if (languages!=null) { closeLanguages(); return; }
        if (setup!=null) { setup.back(); return; }
        if (diagnosticsPage) {
            display(4,diagnosticsRow);
            options.getChildAt(diagnosticsRow).requestFocusFromTouch();
            return;
        }
        if (statsPolicy) {
            showStats();
            options.findViewWithTag("statsPolicy").requestFocusFromTouch();
            return;
        }
        if (statsPage) {
            display(4,statsRow);
            options.getChildAt(statsRow).requestFocusFromTouch();
            return;
        }
        if (saverExclusions) {
            display(1,exclusionsRow);
            options.getChildAt(exclusionsRow).requestFocusFromTouch();
            return;
        }
        if (embyPage) {
            if (embyBusy) return;
            releaseSecureFlag();
            embyPage=false;
            editServer(MediaServer.EMBY);
            options.getChildAt(2).requestFocusFromTouch();
            return;
        }
        if (editingServer!=null) {
            if (embyBusy) return;
            MediaServer server=editingServer;
            editingServer=null;
            watchOptions(serverRow);
            View row=options.findViewWithTag(server);
            if (row!=null) row.requestFocusFromTouch();
            return;
        }
        if (sourcesPage) {
            watchOptions(Math.max(0,sourceRow));
            return;
        }
        if (watchPage) {
            watchPage=false;
            display(0,watchRow);
            options.getChildAt(watchRow).requestFocusFromTouch();
            return;
        }
        if (busy) {
            message(UiLanguage.text(R.string.ui_wait_for_the_file_operation,"Дождитесь окончания операции с файлом"));
            return;
        }
        if (updates!=null) {
            display(4,updatesRow);
            return;
        }
        if (usbMode) {
            if (importPlan!=null) scanUsb(usbDrive.id,usbFocus);
            else if (usbDrive!=null) scanUsb(null,usbDrive.id);
            else display(4,usbRow);
            return;
        }
        if (editingPort != null) {
            String id = editingPort.id;
            display(3,0);
            View port = options.findViewWithTag(id);
            if (port != null) port.requestFocus();
        } else if (importPlan != null) display(4,5);
        else if (page >= 0) display(-1,page);
        else exit.accept(CLOSE);
    }

    private void releaseSecureFlag() {
        if (!secureAdded) return;
        host.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        secureAdded=false;
    }

    private boolean isFinishing() { return closed || host.isFinishing(); }
    private boolean isDestroyed() { return host.isDestroyed(); }
    boolean hasWindowFocus() { return !closed && contentRoot.isShown() && host.hasWindowFocus(); }
    void startActivityForResult(Intent intent,int code) {
        host.startActivityForResult(intent,code);
    }

    private void runOnUiThread(Runnable action) {
        host.runOnUiThread(()->{
            if (!isFinishing() && !isDestroyed()) action.run();
        });
    }

    static final String FROM_SETTINGS="tv.nature.home.FROM_SETTINGS";
    private boolean nestedPending;
    private android.content.ComponentName nestedTarget;

    // The host pauses before Android creates the next translucent window. Keep
    // this card painted until its replacement has submitted the first frame.
    void nestedWindowReady(android.content.ComponentName target) {
        if (closed || !nestedPending || !target.equals(nestedTarget)) return;
        card.animate().cancel();
        card.animate().alpha(0).setDuration(155).setInterpolator(TvMotion.EASE)
                .withEndAction(()->{
                    if (nestedPending && target.equals(nestedTarget)) contentRoot.setVisibility(View.INVISIBLE);
                }).start();
    }

    void pause() {
        documents=null;
        if (nestedPending) {
            cancelPageMotion();
            if (nestedTarget==null) contentRoot.setVisibility(View.INVISIBLE);
        }
        if (homeRequestPending()) homePaused=true;
        dolphins.setSwimming(false);
        if (updates!=null) updates.detach(this);
    }

    void stop() {
        stopVolumeTest();
    }

    void dispose() {
        if (homeRequestPending()) recordHomeResult("interrupted","closed");
        options.removeCallbacks(prepareRows);
        options.removeCallbacks(prepareSystem);
        options.removeCallbacks(prepareHome);
        spareRows.clear();
        spareCategories.clear();
        cancelPageMotion();
        if (setup!=null) setup.dispose();
        closed=true;
        sourceRequest++;
        pause();
        stop();
        if (contentRoot.getParent() instanceof FrameLayout) {
            FrameLayout parent=(FrameLayout)contentRoot.getParent();
            // This match-parent overlay does not size or position any sibling.
            // Preserve pending layout work (e.g. configuration changes), but don't
            // request another measure of Home just to reveal the existing shelf.
            if (parent.isLaidOut() && !parent.isLayoutRequested()
                    && parent.getLayoutTransition()==null) {
                parent.removeViewInLayout(contentRoot);
                parent.invalidate();
            } else {
                parent.removeView(contentRoot);
            }
        }
        releaseSecureFlag();
    }

    void resume() {
        if (atRoot()) probeDocuments();
        dolphins.setSwimming(true);
        // Some TV settings activities return without delivering a result.
        if (homeRequestPending() && homePaused) finishHomeRequest("resume");
        if (setup!=null) setup.refresh();
        if (contentRoot != null) contentRoot.setVisibility(View.VISIBLE);
        if (nestedPending) {
            nestedPending=false;
            nestedTarget=null;
            card.animate().cancel();
            card.setAlpha(1);
            TvMotion.slide(scroll,true);
        }
        if (returnFocus != null) {
            returnFocus.requestFocus();
            returnFocus = null;
        }
        if (updates!=null) {
            updates.attach(this);
            renderUpdates();
        }
        if (page == 0 && weatherSceneToggle != null && weatherSceneToggle.getParent()==options)
            bindSwitch(weatherSceneToggle,prefs().getBoolean("auto_weather_wallpaper",false));
        if (page == 1) {
            updateSaverLabels();
            LinearLayout scope=options.findViewWithTag("saverScope");
            if (scope!=null) bindSwitch(scope,ScreenSaverPrefs.homeOnly(this));
        }
        if (page == 2) {
            description.setText(serviceStatus());
            buttonsValue.setText(HomeStatus.buttonsLabel(this));
            homeButtonValue.setText(homeActionValue());
        }
        refreshHomeStatus();
    }

    String homeState(String home) {
        return getString("launcher".equals(home) ? R.string.ui_on :
                "other".equals(home) ? R.string.ui_off_64 : R.string.ui_no_data);
    }

    private void refreshHomeStatus() {
        if (homeStatus == null) return;
        String home=HomeStatus.home(this);
        homeValue.setText(homeState(home));
        homeStatus.setText(getString(R.string.setup_home_status,getString(R.string.ui_remote_buttons),serviceStatus()));
    }

    boolean inSetup() { return setup!=null; }

    void leaveHomeHelp() {
        setup.dispose();
        setup=null;
        display(4,homeRow);
        options.getChildAt(homeRow).requestFocusFromTouch();
    }

    void startSetup(boolean automatic) {
        options.removeCallbacks(prepareRows);
        options.removeCallbacks(prepareSystem);
        options.removeCallbacks(prepareHome);
        takeStagedHome(false);
        automaticSetup=automatic;
        setup=new SetupGuide(this,places,false);
        setup.home();
    }

    void endSetup(boolean cityOnly,boolean done) {
        setup.dispose();
        setup=null;
        if (!cityOnly) SetupGuide.dismiss(prefs());
        if (automaticSetup) exit.accept(FIRST_HOME);
        else if (done) exit.accept(CLOSE);
        else display(cityOnly?0:4,cityOnly?cityRow:setupRow);
    }

    private MenuScrollView languages;
    private View languageOrigin;
    private CharSequence previousTitle;

    void chooseLanguage() {
        if (languages!=null) return;
        cancelPageMotion();
        languageOrigin=scroll.findFocus();
        previousTitle=title.getText();
        title.setText(R.string.ui_choose_language);
        languages=newScroller();
        scroll.setVisibility(View.INVISIBLE);
        ((FrameLayout)scroll.getParent()).addView(languages,-1,-1);
        UiLanguage.choices(host,(LinearLayout)languages.getChildAt(0),this::closeLanguages);
        TvMotion.slide(languages,false);
    }

    private void closeLanguages() {
        languages.animate().cancel();
        ((FrameLayout)scroll.getParent()).removeView(languages);
        languages=null;
        title.setText(previousTitle);
        scroll.setVisibility(View.VISIBLE);
        if (languageOrigin!=null) languageOrigin.requestFocusFromTouch();
        languageOrigin=null;
        TvMotion.slide(scroll,true);
    }

    private void showSetupStep(int step) {
        if (step!=0 && setupProgress==null) {
            setupProgress=SetupStyle.progress(this);
            ((LinearLayout)description.getParent()).addView(setupProgress,dp(144),-2);
        }
        if (setupProgress!=null) SetupStyle.step(setupProgress,step);
        // Leave room for the optional system Home action without hiding Skip.
        card.setPadding(dp(22),dp(step==1?10:22),dp(22),dp(step==1?6:14));
    }

    void setupPage(String name,String hint,int step) {
        showSetupStep(step);
        homeStatus=null;
        options.removeAllViews();
        scroll.scrollTo(0,0);
        pageTitle(name);
        description.setText(hint);
    }

    void alignSetupNotice(TextView notice,TextView action) {
        // ScrollView may expose only the last few pixels of the Home notice above the initial focus.
        scroll.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View view,int l,int t,int r,int b,
                                                 int oldL,int oldT,int oldR,int oldB) {
                view.removeOnLayoutChangeListener(this);
                if (!action.hasFocus() || notice.getParent()!=options || view!=scroll) return;
                int top=view.getScrollY()-options.getTop();
                if (top<=notice.getTop() || top>=notice.getBottom()) return;
                int target=action.getBottom()-notice.getTop()<=view.getHeight()
                        ?notice.getTop():notice.getBottom();
                view.scrollTo(0,options.getTop()+target);
            }
        });
    }

    TextView setupText(String value) {
        TextView text=label(value,14,SoftLight.SOFT);
        text.setPadding(dp(12),dp(4),dp(12),dp(7));
        text.setLineSpacing(dp(1),1f);
        options.addView(text,new LinearLayout.LayoutParams(-1,-2));
        return text;
    }

    TextView setupButton(int icon,String value,Runnable run) {
        TextView row=option(options,value,run);
        row.setMinimumHeight(dp(38));
        ((LinearLayout.LayoutParams)row.getLayoutParams()).bottomMargin=dp(3);
        SoftLight.type(row,600);
        if (icon!=0) SoftLight.leading(row,icon);
        return row;
    }

    EditText setupInput() {
        EditText field=textField(UiLanguage.text(R.string.ui_example_london,"Например, Ростов"),false);
        field.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.setup_search,0,0,0);
        field.setCompoundDrawablePadding(dp(10));
        field.setCompoundDrawableTintList(SoftLight.colors(SoftLight.SOFT,SoftLight.MINT,SoftLight.FOCUS));
        return field;
    }

    boolean isHome() {
        return "launcher".equals(HomeStatus.home(this));
    }

    boolean homeRequestPending() { return homePath!=null; }

    private void recordHomeResult(String outcome,String callback) {
        String path=homePath;
        long elapsed=android.os.SystemClock.elapsedRealtime()-homeStarted;
        homePath=null;
        homePaused=false;
        DiagnosticLog.add(this,"Home request path="+path+" result="+outcome+" callback="+callback
                +" elapsedMs="+elapsed+" role="+HomeStatus.role(this)+" resolved="+HomeStatus.resolved(this)
                +" buttons="+HomeStatus.buttons(this)+" key="+HomeStatus.key(this));
    }

    private void finishHomeRequest(String callback) {
        if (!homeRequestPending()) return;
        // ACTION_HOME_SETTINGS has no result contract. Always re-read Home.
        boolean confirmed=isHome();
        recordHomeResult(confirmed?"confirmed":"unconfirmed",callback);
        if (setup!=null) setup.afterHomeRequest();
        else if (confirmed) {
            refreshHomeStatus();
            message(getString(R.string.ui_kassatka_tv_is_already_your));
        } else {
            setup=new SetupGuide(this,places,false);
            setup.homeHelp();
        }
    }

    private static String homeFailure(RuntimeException failure) {
        if (failure instanceof SecurityException) return "denied";
        if (failure instanceof android.content.ActivityNotFoundException) return "missing";
        return "error";
    }

    void requestHomeRole() {
        if (homeRequestPending() || closed) return;
        homeStarted=android.os.SystemClock.elapsedRealtime();
        homePath="check";
        if (isHome()) {
            recordHomeResult("already","none");
            if (setup!=null) setup.refresh();
            else refreshHomeStatus();
            message(getString(R.string.ui_kassatka_tv_is_already_home));
            return;
        }
        if (setup!=null) setup.openingHome();
        else if (homeStatus!=null) homeStatus.setText(R.string.home_opening);
        DiagnosticLog.add(this,"Home request started");
        if (Build.VERSION.SDK_INT>=29) {
            try {
                RoleManager manager=getSystemService(RoleManager.class);
                if (manager!=null && manager.isRoleAvailable(RoleManager.ROLE_HOME)) {
                    homePath="role";
                    startActivityForResult(manager.createRequestRoleIntent(RoleManager.ROLE_HOME),HOME_REQUEST);
                    return;
                }
            } catch (RuntimeException unavailable) {
                DiagnosticLog.add(this,"Home role fallback "+homeFailure(unavailable));
            }
        }
        homePath="settings";
        try {
            startActivityForResult(new Intent(Settings.ACTION_HOME_SETTINGS),HOME_REQUEST);
        } catch (RuntimeException unavailable) {
            finishHomeRequest(homeFailure(unavailable));
        }
    }


    TextView backButton(Runnable action) {
        TextView back=option(options,getString(R.string.ui_back),action);
        back.setGravity(Gravity.CENTER);
        return back;
    }

    private TextView newOption() {
        TextView row = new TextView(this);
        SoftLight.type(row,550);
        row.setTextColor(SoftLight.colors(SoftLight.TEXT,SoftLight.INK,SoftLight.FOCUS));
        row.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.glass_menu_row_text)*TvReadability.scale(this));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(16), 0);
        row.setMinimumHeight(getResources().getDimensionPixelSize(R.dimen.glass_menu_row_height));
        row.setFocusable(true);
        row.setClickable(true);
        row.setDefaultFocusHighlightEnabled(false);
        return row;
    }

    private TextView option(LinearLayout parent, String title, Runnable action) {
        TextView row=spareRows.isEmpty()?newOption():spareRows.removeFirst();
        bindText(row,title);
        row.setOnClickListener(v -> { if (!busy) action.run(); });
        if (row.getParent()==parent) return row;
        row.setMinimumHeight(getResources().getDimensionPixelSize(R.dimen.glass_menu_row_height));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1,-2);
        params.bottomMargin = getResources().getDimensionPixelSize(R.dimen.glass_menu_row_gap);
        parent.addView(row, params);
        return row;
    }

    private TextView label(String value, int size, int color) {
        TextView text = new TextView(this);
        text.setText(value);
        SoftLight.type(text,500);
        text.setTextSize(size*TvReadability.scale(this));
        text.setTextColor(color);
        return text;
    }

    SharedPreferences prefs() {
        return getSharedPreferences("MainActivity", MODE_PRIVATE);
    }

    private void updateSaverLabels() {
        SceneStore scenes=new SceneStore(this);
        LinearLayout notices=options.findViewWithTag("sceneNews");
        if (notices!=null) {
            bindSwitch(notices,SceneNews.enabled(scenes.prefs));
            int count=SceneNews.unread(scenes.prefs).size();
            saverValue("sceneCatalog").setText(count==0?"":getString(R.string.control_new,count));
        }
        TextView mode=saverValue("mode");
        if (mode!=null) {
            mode.setText(SceneStore.modes()[scenes.mode()]);
            int included=0;
            for (SceneCatalog.Scene s:scenes.local()) if (scenes.included(s)) included++;
            SceneCatalog.Scene fixed=scenes.forRole(SceneStore.IDLE);
            description.setText(scenes.mode()==0 ? (fixed==null?UiLanguage.text(R.string.ui_download_a_screensaver,"Скачайте заставку в каталоге"):fixed.displayTitle())
                    : included==0 ? getString(R.string.ui_add_videos_to_rotation_in)
                    : getString(R.string.ui_in_rotation, included));
        }
        TextView time=saverValue("saverTime"), volume=saverValue("saverVolume");
        int minutes=ScreenSaverPrefs.minutes(this);
        if (time!=null) time.setText(minutes==0 ? getString(R.string.ui_off_64)
                : minutes+" "+getString(R.string.ui_min));
        if (volume!=null) volume.setText(getString(R.string.ui_percent_value,ScreenSaverPrefs.volume(this)));
    }

    private TextView saverValue(String tag) {
        LinearLayout row=options.findViewWithTag(tag);
        return row==null?null:(TextView)row.getChildAt(1);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
