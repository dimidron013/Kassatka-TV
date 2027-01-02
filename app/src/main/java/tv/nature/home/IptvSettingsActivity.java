package tv.nature.home;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.text.Collator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

public final class IptvSettingsActivity extends LocalizedActivity {
    private static final int PICK_CHANNELS=1, PICK_GUIDE=2, READ_FILES=3;
    private static final int MUTED=SoftLight.SOFT, GOLD=SoftLight.GOLD;
    // Keep database reads batched while the remote advances one visible screen.
    private static final int BATCH=100;
    private int pageSize;
    private IptvStore.Page batch;
    private boolean enterPending,enterHeld;
    private TextView guideButton;
    private enum Page { HOME, SOURCE, URL, HLS, STORAGE, FILES, CHANNELS, FILTERS, AVAILABILITY, SOURCE_FILTER, FACETS, REMOVE, HEALTH, REPLACE_DROP, LOADING_DROP, DELETE_HLS, SCHEDULE, SUPPLEMENT, GUIDE_CONFIRM, FOUND, CANDIDATES, GUIDE_READY, PARTIAL, MATCH, SHIFT, FOLDERS, PROVIDERS, PROVIDER, PROVIDER_INPUT, PROVIDER_CONFIRM }
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ExecutorService downloads=Executors.newSingleThreadExecutor();
    private final Set<String> stars=new HashSet<>();
    private final Map<String,String> countryNames=new HashMap<>();
    private IptvStore.Snapshot data;
    private DolphinMark dolphins;
    private TextView heading, hint;
    private LinearLayout refreshStatus;
    private TextView refreshMessage;
    private boolean refreshing;
    private LinearLayout panel;
    private EditText field;
    private ListView list;
    private final Rows rows=new Rows();
    private Page page;
    private boolean guide, busy, leaveAfterStar;
    private File root, folder;
    private Future<?> pending;
    private int homeIndex;
    private volatile int operation;
    private GuideProgress importProgress;
    private void finishProgress(){
        if(importProgress!=null)importProgress.dismiss();
        importProgress=null;
    }
    private boolean paused;
    private IptvStore.Download dropSource=IptvStore.HTTP;
    private LinearLayout searchBar,pager;
    private TextView filterButton,starButton,previousPage,nextPage,range;
    private String query="",country="",group="";
    private String sourceFilter="",sourceLabel="";
    private boolean availableOnly,workingOnly,favoritesOnly,orgOnly,guideOnly,openedOrg,choosingCountry;
    private static final String HIDE_FAILED="hide_failed";
    private int offset,total,selected,queryGeneration;
    private Future<?> pageRequest;
    private LinearLayout previewCard;
    private FrameLayout previewHost;
    private TextView previewTitle,previewInfo;
    private int panelWidth,channelWidth,previewWidth,previewGeneration;
    private boolean verticalPhone;
    private String tappedChannel;
    private IptvPanel preview;
    private String previewId;
    interface PreviewReader { IptvStore.Channel read(String id) throws IOException; }
    private PreviewReader previewReader=id->IptvStore.preview(this,id);
    private ExecutorService checks;
    private int nextCheck,checked,responding,rescued;
    private Function<String,IptvHealth.Result> probe=IptvHealth::check;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        availableOnly=hideFailed();
        verticalPhone=PhoneLayout.portrait(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        FrameLayout screen=new FrameLayout(this);
        overlay=screen;
        panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(null);
        panel.setPadding(dp(20),dp(18),dp(20),dp(16));
        if(verticalPhone) panel.setPadding(dp(12),dp(10),dp(12),dp(8));
        int width=verticalPhone?getResources().getDisplayMetrics().widthPixels
                :Math.min(dp(554),getResources().getDisplayMetrics().widthPixels-dp(56));
        FrameLayout.LayoutParams box=new FrameLayout.LayoutParams(width,-1,Gravity.START|Gravity.TOP);
        box.setMargins(dp(28),dp(22),dp(28),dp(22));
        if(verticalPhone) {
            box.setMargins(0,dp(8),0,dp(8));
            screen.setBackgroundColor(0xf3091626);
        } else screen.setBackground(SoftLight.shade(this,width+dp(28)));
        screen.addView(panel,box);
        preparePreview(screen,width);
        LinearLayout header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(header,-1,-2);
        dolphins=new DolphinMark(this);
        int markSize=dp(verticalPhone?40:54);
        LinearLayout.LayoutParams mark=new LinearLayout.LayoutParams(markSize,markSize);
        mark.setMarginEnd(dp(12));
        header.addView(dolphins,mark);
        captions=new LinearLayout(this);
        captions.setOrientation(LinearLayout.VERTICAL);
        header.addView(captions,new LinearLayout.LayoutParams(0,-2,1));
        brand=label(12,SoftLight.MINT);
        brand.setAllCaps(true);
        brand.setLetterSpacing(.10f);
        SoftLight.type(brand,700);
        brand.setText(R.string.ui_kassatka_tv);
        captions.addView(brand,-1,-2);
        heading=label(37,SoftLight.TEXT);
        SoftLight.type(heading,700);
        heading.setIncludeFontPadding(false);
        heading.setMaxLines(1);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout titleRow=new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        countLabel=label(15,SoftLight.MINT);
        countLabel.setFontFeatureSettings("tnum");
        countLabel.setPaddingRelative(dp(8),0,0,0);
        countLabel.setMaxWidth(channelWidth/3);
        titleRow.addView(countLabel,-2,-2);
        captions.addView(titleRow,-1,-2);
        hint=label(15,MUTED);
        hint.setMaxLines(3);
        hint.setPadding(0,dp(4),0,dp(12));
        captions.addView(hint,-1,-2);
        refreshStatus=new LinearLayout(this);
        refreshStatus.setGravity(Gravity.CENTER_VERTICAL);
        refreshStatus.setVisibility(View.GONE);
        refreshStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        refreshStatus.setPadding(0,0,0,dp(8));
        ProgressBar progress=new ProgressBar(this,null,android.R.attr.progressBarStyleSmall);
        progress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(SoftLight.MINT));
        refreshStatus.addView(progress,dp(24),dp(24));
        refreshMessage=label(16,SoftLight.MINT);
        SoftLight.type(refreshMessage,700);
        refreshMessage.setPaddingRelative(dp(8),0,0,0);
        refreshStatus.addView(refreshMessage,-1,-2);
        captions.addView(refreshStatus,-1,-2);
        int height=getResources().getConfiguration().screenHeightDp;
        pageSize=height>=530?5:height>=470?4:2;
        list=new EdgeScrollView.MenuList(this);
        list.setDefaultFocusHighlightEnabled(false);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setDivider(new ColorDrawable(Color.TRANSPARENT));
        list.setDividerHeight(dp(6));
        list.setVerticalScrollBarEnabled(true);
        SoftLight.scrollGap(list);
        list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list.setOnFocusChangeListener((v,focused)->updatePreview());
        list.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent,View view,int position,long id) {
                if(page==Page.CHANNELS && pageRequest==null && list.hasFocus()
                        && position>=0 && position<rows.getCount()) selected=offset+position;
                updatePreview();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {
                if(tappedChannel==null && failureActions==null) stopPreview();
            }
        });
        list.setOnItemClickListener((parent,v,position,id)->{
            if ((!busy || page==Page.LOADING_DROP) && pageRequest==null && position>=0 && position<rows.getCount()
                    && rows.isEnabled(position)) {
                if (page==Page.HOME) homeIndex=position;
                if(verticalPhone && page==Page.CHANNELS && rows.getItem(position).id!=null) {
                    selected=offset+position;
                    String channel=rows.getItem(position).id;
                    tappedChannel=channel.equals(tappedChannel)?null:channel;
                    hideKeyboard();
                    updatePreview();
                    return;
                }
                Runnable action=rows.getItem(position).action;
                if (action!=null) action.run();
            }
        });
        list.setOnItemLongClickListener((parent,v,position,id)->{
            if(page!=Page.CHANNELS || busy || pageRequest!=null || position<0 || position>=rows.getCount()) return false;
            holdChannel(position);
            return true;
        });
        list.setOnKeyListener((v,code,event)->{
            if(page==Page.FOLDERS&&folderEditor!=null)return !busy&&folderEditor.key(code,event);
            if (page!=Page.CHANNELS && page!=Page.FACETS && page!=Page.HEALTH) return false;
            if (code==KeyEvent.KEYCODE_MENU) {
                if (field==null) return false;
                if (event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0) {
                    if (page==Page.CHANNELS) openFilters();
                    else field.requestFocusFromTouch();
                }
                return true;
            }
            if (page==Page.CHANNELS) return channelKey(code,event);
            if (code!=KeyEvent.KEYCODE_DPAD_LEFT && code!=KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            if (event.getAction()==KeyEvent.ACTION_DOWN && rows.getCount()>0 && !busy) {
                int next=Math.max(0,list.getSelectedItemPosition())+(code==KeyEvent.KEYCODE_DPAD_LEFT?-10:10);
                list.setSelection(Math.max(0,Math.min(rows.getCount()-1,next)));
            }
            return true;
        });
        panel.addView(list,new LinearLayout.LayoutParams(-1,0,1f));
        if(verticalPhone) panel.addView(previewCard,-1,-2);
        setContentView(screen);
        begin(Page.HOME,"IPTV","");
        if (state!=null) guide=state.getBoolean("guide");
        work(()->IptvStore.firstVisit(this,state==null),initial->{
            adopt(initial.first);
            if(initial.second && !paused) loadDropTv();
            else if(getIntent().getBooleanExtra(OPEN_GUIDE,false))source(true,0);
            else if(data.count>0 && !data.hasGuide)offerGuide(this::home);
            else home();
        },R.string.iptv_read_error);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("guide",guide);
    }

    @Override protected void onResume() {
        super.onResume();
        paused=false;
        dolphins.setSwimming(true);
        updatePreview();
        if(scheduleChannel!=null) refreshSchedule(System.currentTimeMillis());
    }

    @Override protected void onPause() {
        dolphins.setSwimming(false);
        if (checks!=null) home();
        paused=true;
        suspendSchedule();
        if(phone!=null)phone.close();
        stopPreview();
        if (page==Page.LOADING_DROP) onBackPressed();
        super.onPause();
    }

    @Override protected void onDestroy() {
        finishProgress();
        ++operation;
        if(phone!=null)phone.close();
        cancelPage();
        cancelChecks();
        downloads.shutdownNow();
        worker.shutdownNow();
        super.onDestroy();
    }

    private interface Load<T> { T run() throws IOException; }

    private interface CancellableLoad<T> { T run(BooleanSupplier cancelled) throws IOException; }

    private <T> void work(Load<T> job,Consumer<T> success,int failure) {
        work(cancelled->job.run(),success,failure);
    }

    private <T> void work(CancellableLoad<T> job,Consumer<T> success,int failure) {
        work(job,success,failure,null);
    }

    private <T> void work(CancellableLoad<T> job,Consumer<T> success,int failure,Consumer<T> lateCommit) {
        int token=++operation;
        busy=true;
        CharSequence previous=hint.getText();
        if (page!=Page.CHANNELS && page!=Page.LOADING_DROP) {
            resetHint();
            hint.setText(R.string.ui_downloading);
        }
        BooleanSupplier stop=()->token!=operation;
        if(failure==R.string.iptv_guide_fail && lateCommit!=null) {
            hideKeyboard();
            importProgress=new GuideProgress(overlay,stop,this::onBackPressed);
        }
        GuideProgress progress=importProgress;
        pending=worker.submit(()->{
            T value;
            IptvGuide.Coverage after=null;
            try {
                value=job.run(progress==null?stop:progress);
                if(progress!=null && guide && !stop.getAsBoolean()){
                    try{after=IptvGuide.info(this);}catch(IOException | RuntimeException ignored){}
                }
            }
            catch (IOException | RuntimeException error) {
                // Storage providers and network errors can include private paths or access tokens.
                runOnUiThread(()->{
                    if (token!=operation || isFinishing() || isDestroyed()) return;
                    finishProgress();
                    busy=false;
                    if(page==Page.LOADING_DROP) home();
                    if(leaveAfterStar && page==Page.CHANNELS) {
                        leaveAfterStar=false;
                        home();
                    }
                    if(error instanceof IptvGuide.Problem &&
                            ((IptvGuide.Problem)error).code==IptvGuide.Code.PARTIAL && pendingPartial!=null){
                        partial(pendingPartial,(IptvGuide.Problem)error);
                        return;
                    }
                    if(error instanceof IptvProviders.Duplicate){
                        providers(((IptvProviders.Duplicate)error).id);
                        Toast.makeText(this,R.string.iptv_provider_same,Toast.LENGTH_SHORT).show();
                        return;
                    }
                    problem(failureText(error,failure));
                    if (list.getAdapter()==null) {
                        rows.clear();
                        back();
                        show(0);
                    }
                });
                return;
            }
            IptvGuide.Coverage result=after;
            runOnUiThread(()->{
                if (isFinishing() || isDestroyed()) return;
                if (token!=operation) {
                    // Back can arrive between SQLite commit and delivery of this result.
                    // Refresh only the cancelled operation, never supersede a newer job.
                    if (lateCommit!=null && token+1==operation) lateCommit.accept(value);
                    return;
                }
                finishProgress();
                busy=false;
                hint.setText(previous);
                success.accept(value);
                if(result!=null && page==Page.HOME)
                    hint.setText(getString(R.string.read_summary,getString(R.string.iptv_updated),coverage(result)));
            });
        });
    }

    private void adopt(IptvStore.Snapshot snapshot) {
        data=snapshot;
        stars.clear();
        for (IptvStore.Channel c:data.favorites) stars.add(c.id);
    }

    private TextView brand,countLabel;
    private LinearLayout captions;
    private void begin(Page next,String title,String description) {
        boolean rootPage=next==Page.HOME;
        brand.setVisibility(rootPage?View.VISIBLE:View.GONE);
        // Keep help and import errors readable without displacing the main heading.
        boolean footer=rootPage && data!=null && data.count>0;
        LinearLayout target=footer?panel:captions;
        if(hint.getParent()!=target) {
            ((LinearLayout)hint.getParent()).removeView(hint);
            if(footer) panel.addView(hint,-1,-2);
            else captions.addView(hint,captions.indexOfChild(refreshStatus),new LinearLayout.LayoutParams(-1,-2));
        }
        hint.setPadding(0,dp(footer?9:4),0,footer?0:dp(12));
        hint.setTextSize((footer?14:15)*TvReadability.scale(this));
        ((View)captions.getParent()).setPadding(0,0,0,dp(footer?15:0));
        if(rootPage) {
            heading.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE);
            heading.setTextSize(37);
            heading.setLetterSpacing(-.025f);
        } else {
            heading.setLetterSpacing(0);
            heading.setAutoSizeTextTypeUniformWithConfiguration(18,27,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        list.setDividerHeight(dp(next==Page.CHANNELS?(verticalPhone?6:4):2));
        cancelPage();
        cancelChecks();
        if(providerForm!=null){
            hideKeyboard();
            for(int i=0;i<providerForm.getChildCount();i++)((EditText)providerForm.getChildAt(i)).setText("");
            panel.removeView((View)providerForm.getParent());
            providerForm=null;
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        if (field!=null) {
            hideKeyboard();
            panel.removeView(searchBar==null?field:searchBar);
            if (pager!=null) panel.removeView(pager);
            searchBar=pager=null;
            filterButton=starButton=previousPage=nextPage=range=guideButton=null;
            batch=null;
            enterHeld=enterPending=false;
            field=null;
        }
        countLabel.setVisibility(View.GONE);
        countLabel.setText("");
        heading.setText(title);
        boolean destructive=next==Page.REMOVE || next==Page.DELETE_HLS || next==Page.PROVIDER_CONFIRM
                || next==Page.REPLACE_DROP;
        boolean decision=destructive || next==Page.GUIDE_CONFIRM || next==Page.GUIDE_READY || next==Page.PARTIAL;
        if (decision) {
            ServiceUi.icon(heading,destructive?R.drawable.service_warning:R.drawable.soft_guide,
                    destructive?SoftLight.GOLD:SoftLight.MINT,24);
        } else heading.setCompoundDrawablesRelative(null,null,null,null);
        hint.setLines(next==Page.CHANNELS?2:1);
        hint.setMaxLines(decision?6:next==Page.CHANNELS?2:3);
        resetHint();
        hint.setText(description);
        hint.setVisibility(next==Page.HOME && refreshing?View.GONE:View.VISIBLE);
        list.setAdapter(null);
        rows.clear();
        if (page!=null && next!=page) TvMotion.slide(list,next.ordinal()<page.ordinal());
        page=next;
        int width=page==Page.CHANNELS?channelWidth:panelWidth;
        if(rootPage && !verticalPhone) {
            // The target width belongs to the buttons. Reserve the scrollbar separately.
            int targetWidth=Math.round(getResources().getDisplayMetrics().widthPixels*.466f)
                    +panel.getPaddingStart()+panel.getPaddingEnd()+list.getPaddingEnd();
            width=Math.min(width,Math.max(dp(458),targetWidth));
        }
        if(panel.getLayoutParams().width!=width) {
            ((View)panel.getParent()).setBackground(SoftLight.shade(this,width+dp(28)));
            panel.getLayoutParams().width=width;
            panel.requestLayout();
        }
    }

    private void show(int selection) {
        list.setAdapter(rows);
        list.requestFocusFromTouch();
        list.setSelection(Math.max(0,Math.min(rows.getCount()-1,selection)));
    }

    private void resetHint() {
        hint.setCompoundDrawablesRelative(null,null,null,null);
        hint.setCompoundDrawablePadding(0);
        hint.setTextColor(MUTED);
    }

    private void problem(int message) { problem(getString(message)); }

    private void problem(String message) {
        ServiceUi.icon(hint,R.drawable.service_warning,SoftLight.ERROR,19);
        hint.setTextColor(SoftLight.ERROR);
        hint.setText(message);
    }

    private void back() { rows.add(getString(R.string.ui_back),"",this::onBackPressed); }

    private void home() {
        managed=null;
        providerFile=false;
        // The provider shortcut opens a temporary search, not a persistent filter for Favorites.
        if(openedOrg) {
            openedOrg=false;
            resetChannels();
        }
        boolean empty=data.count==0;
        begin(Page.HOME,"IPTV",getString(empty?R.string.iptv_intro:
                stars.isEmpty()?R.string.iptv_mark_hint:R.string.iptv_shelf_hint));
        if (empty) dropTvRow(this::loadDropTv);
        else rows.add(R.string.iptv_favorites,favoritesCount(),this::channels);
        String primary=data.ratingsSupported?"DropTV":data.sources.primary?"iptv-org":String.valueOf(data.count);
        rows.add(R.string.iptv_playlist,empty?"":data.sources.channels>0?
                (data.ratingsSupported?"DropTV":"M3U")+" + iptv-org":primary,()->source(false,0));
        if (empty) {
            rows.item(getString(R.string.iptv_demo),"",R.drawable.soft_star,0,()->work(()->IptvStore.importDemo(this),value->{
                adopt(value);
                homeIndex=0;
                home();
            },R.string.iptv_import_error));
        } else {
            rows.item(getString(R.string.iptv_guide),"",R.drawable.soft_guide,data.hasGuide?R.drawable.soft_check:R.drawable.soft_add,()->source(true,0));
            if (data.canRefresh) {
                rows.add(R.string.ui_update,"",this::refresh);
                boolean enable=!data.autoRefresh;
                rows.toggle(R.string.iptv_daily,data.autoRefresh,()->
                        work(()->IptvStore.autoRefresh(this,enable),value->{
                            adopt(value);
                            home();
                        },R.string.ui_cannot_save_settings));
            }
            rows.add(R.string.iptv_remove,"",this::confirm);
            if (!data.favorites.isEmpty())
                rows.item(getString(R.string.iptv_check_favorites),"",R.drawable.soft_check,R.drawable.soft_next,this::health);
            boolean fallback=IptvFallback.enabled(this);
            rows.toggle(R.string.iptv_use_backup,fallback,()->{
                IptvFallback.setEnabled(this,!fallback);
                home();
            });
            if (fallback && data.ratingsSupported) addRatings();
            rows.add(R.string.iptv_folders,"",()->openFolders(null));
        }
        rows.add(R.string.iptv_providers,"",this::providers);
        if(refreshing)rows.item(getString(R.string.ui_cancel),"",R.drawable.quick_close,0,()->cancelRefresh=true);
        back();
        show(homeIndex);
    }

    private FrameLayout overlay;
    private IptvPhoneShare phone;
    private IptvProviders.Entry managed;
    private boolean providerFile;
    private LinearLayout providerForm;

    private void providers(){providers(null);}
    private void providers(String select){
        providerFile=false;
        managed=null;
        guide=false;
        begin(Page.PROVIDERS,getString(R.string.iptv_providers),"IPTV");
        work(()->IptvProviders.list(this),items->{
            int pos=0;
            rows.item(getString(R.string.iptv_provider_add),"",R.drawable.soft_add,0,this::addProvider);
            rows.item(getString(R.string.iptv_phone),"",R.drawable.soft_qr,R.drawable.soft_next,this::phone);
            for(IptvProviders.Entry item:items){
                if(item.id.equals(select))pos=rows.getCount();
                boolean failed=!item.status.isEmpty();
                String state=getString(item.enabled?R.string.ui_on:R.string.ui_off_64);
                if (failed) state+=" · "+getString(R.string.soft_update_error);
                rows.item(item.name,getString(R.string.soft_channels)+" "+item.channels+"\n"+state
                                +(item.hasGuide?" · XMLTV":""),failed?R.drawable.service_warning:
                                item.enabled?R.drawable.soft_source:R.drawable.soft_power,
                        R.drawable.soft_next,()->provider(item));
            }
            back();show(pos);
        },R.string.iptv_read_error);
    }
    private void providerJob(CancellableLoad<IptvStore.Snapshot> task){
        String id=managed==null?null:managed.id;
        work(task,result->{
            if(result==null){problem(R.string.iptv_hls_file_hint);return;}
            adopt(result);resetChannels();providers(id);
        },page==Page.GUIDE_READY?R.string.iptv_guide_fail:R.string.iptv_import_error,this::lateSource);
    }
    private void addProvider(){
        managed=null;
        begin(Page.PROVIDER,getString(R.string.iptv_provider_add),"IPTV");
        rows.item("M3U · M3U8","HTTPS",R.drawable.soft_playlist,0,()->providerInput("M3U"));
        rows.item(getString(R.string.ui_choose_file),"USB",R.drawable.soft_folder,0,this::pickProviderFile);
        rows.item("Xtream Codes","HTTPS",R.drawable.soft_source,0,()->providerInput("Xtream"));
        rows.item(getString(R.string.iptv_hls_title),"HLS",R.drawable.soft_live,0,()->providerInput("HLS"));
        rows.item(getString(R.string.iptv_drop_name),"",R.drawable.soft_source,R.drawable.soft_add,()->providerJob(stop->
                IptvProviders.addUrl(this,"DropTV",IptvRatings.DROP_TV,dropSource,stop)));
        rows.item(getString(R.string.iptv_org_name),"",R.drawable.soft_globe,R.drawable.soft_add,()->providerJob(stop->
                IptvProviders.addUrl(this,"iptv-org",IptvSources.ORG,dropSource,stop)));
        back();show(0);
    }
    private void pickProviderFile(){providerFile=true;guide=false;storage(null);}
    private void provider(IptvProviders.Entry item){
        managed=item;
        boolean primary=IptvProviders.PRIMARY.equals(item.id);
        boolean personal=item.id.startsWith("p:");
        boolean hls="HLS".equals(item.type);
        boolean file="USB".equals(item.type) || primary && "USB".equals(item.name);
        String kind="primary".equals(item.type)?"M3U":item.type;
        begin(Page.PROVIDER,item.name,kind+" · "+getString(R.string.soft_channels)+" "+item.channels+
                " · "+getString(R.string.iptv_quick_favorites)+" "+item.stars+" · "+shortDate(item.success));
        if(!item.status.isEmpty()) problem(hint.getText()+"\n"+getString(R.string.soft_update_error));
        if(item.enabled && !file && !hls)
            rows.item(getString(R.string.ui_update),"",R.drawable.soft_refresh,0,()->providerJob(stop->IptvProviders.refresh(this,item.id,dropSource,stop)));
        rows.item(getString(R.string.iptv_folder_rename),"",R.drawable.soft_edit,R.drawable.soft_next,()->providerInput("name"));
        if(primary)rows.item(getString(R.string.iptv_guide),"",R.drawable.soft_guide,item.hasGuide?R.drawable.soft_check:R.drawable.soft_add,()->source(true,0));
        if(personal && item.enabled) {
            rows.item(getString(R.string.iptv_guide),"",R.drawable.soft_guide,item.hasGuide?R.drawable.soft_check:R.drawable.soft_add,()->providerInput("XMLTV"));
            if(item.offersGuide)
                rows.item(getString(R.string.iptv_found),"",R.drawable.soft_guide,R.drawable.soft_next,()->work(()->IptvGuideLinks.subscription(this,item),
                        this::candidates,R.string.iptv_read_error));
            if(item.hasGuide)rows.item(getString(R.string.watch_disable),"XMLTV",R.drawable.soft_power,0,()->providerJob(stop->
                    IptvProviders.setGuide(this,item.id,"",dropSource,stop,item.revision)));
            if("Xtream".equals(kind))
                rows.item("Xtream · XMLTV","",R.drawable.soft_guide,R.drawable.soft_next,()->providerJob(stop->IptvProviders.xtreamGuide(this,item.id,dropSource,stop)));
        }
        if(!hls && !file)rows.toggle(R.string.iptv_daily,item.auto,
                ()->providerJob(stop->IptvProviders.automatic(this,item.id,!item.auto)));
        if(primary)rows.item(getString(R.string.iptv_provider_replace),"",R.drawable.soft_edit,R.drawable.soft_next,()->source(false,0));
        if(personal){
            if(file)rows.item(getString(R.string.iptv_provider_file),"USB",R.drawable.soft_folder,0,this::pickProviderFile);
            else rows.item(getString(R.string.iptv_provider_replace),"",R.drawable.soft_edit,R.drawable.soft_next,()->providerInput(kind));
        }
        rows.item(getString(item.enabled?R.string.watch_disable:R.string.watch_enable),"",R.drawable.soft_power,0,()->
                providerJob(stop->IptvProviders.enabled(this,item.id,!item.enabled)));
        rows.add(R.string.ui_delete,"",()->{
            begin(Page.PROVIDER_CONFIRM,item.name,getString(R.string.iptv_provider_counts));
            rows.add(R.string.ui_cancel,"",()->provider(item));
            rows.add(R.string.ui_delete,item.channels+" · "+item.stars+" · "+item.reminders,
                    ()->providerJob(stop->IptvProviders.remove(this,item.id)));
            show(0);
        });
        back();show(0);
    }
    private EditText providerField(String title,boolean secret){
        return providerField(title,secret,title);
    }

    private EditText providerField(String title,boolean secret,String caption){
        EditText value=new EditText(this);
        value.setHint(title);
        value.setSingleLine(true);
        value.setHintTextColor(MUTED);
        value.setTextColor(Color.WHITE);
        value.setBackgroundResource(R.drawable.soft_field);
        value.setPadding(dp(12),0,dp(12),0);
        value.setTextSize(16);
        value.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS|
                (secret?InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_TEXT_VARIATION_NORMAL));
        SoftLight.type(value,500);
        value.setSaveEnabled(false);
        value.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        value.setImeOptions(EditorInfo.IME_ACTION_NEXT|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        value.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4097)});
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(42));
        lp.bottomMargin=dp(4);
        SoftFieldLabel.attach(value,caption);
        providerForm.addView(value,lp);
        return value;
    }
    private void providerInput(String type){
        IptvProviders.Entry item=managed;
        boolean rename="name".equals(type),xtream="Xtream".equals(type),xml="XMLTV".equals(type);
        begin(Page.PROVIDER_INPUT,getString(item==null?R.string.iptv_provider_add:
                rename?R.string.iptv_folder_rename:R.string.iptv_provider_replace),rename?item.name:type);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        providerForm=new LinearLayout(this);
        providerForm.setOrientation(LinearLayout.VERTICAL);
        // On compact screens the four Xtream fields must leave room for OK and Back.
        android.widget.ScrollView fields=new android.widget.ScrollView(this) {
            @Override protected void onMeasure(int width,int height) {
                if (MeasureSpec.getMode(height)==MeasureSpec.AT_MOST) {
                    int available=MeasureSpec.getSize(height);
                    int step=dp(42)+dp(4);
                    int limit=Math.max(available-dp(100),Math.min(available/2,step));
                    if (limit>=step) limit-=limit%step;
                    height=MeasureSpec.makeMeasureSpec(limit,MeasureSpec.AT_MOST);
                }
                super.onMeasure(width,height);
            }
        };
        fields.setFocusable(false);
        fields.setVerticalScrollBarEnabled(false);
        fields.setOverScrollMode(View.OVER_SCROLL_NEVER);
        fields.addView(providerForm,-1,-2);
        panel.addView(fields,panel.indexOfChild(list),new LinearLayout.LayoutParams(-1,-2));
        EditText name=item==null || rename?providerField(getString(R.string.iptv_provider_name),false):null;
        if(rename)name.setText(item.name);
        EditText address=rename?null:providerField("https://…",!xtream,getString(R.string.soft_address));
        EditText login=xtream?providerField(getString(R.string.iptv_provider_login),true):null;
        EditText password=xtream?providerField(getString(R.string.iptv_provider_pass),true):null;
        rows.item(getString(rename?R.string.ui_select:R.string.iptv_connect),"",R.drawable.soft_check,R.drawable.soft_next,()->{
            String label=name==null?item.name:name.getText().toString().trim();
            if(label.isEmpty()){name.requestFocus();return;}
            hideKeyboard();
            if(rename){providerJob(stop->IptvProviders.rename(this,item.id,label));return;}
            String raw=address.getText().toString().trim();
            String url;
            try{
                url=xtream?IptvXtream.account(raw,login.getText().toString(),password.getText().toString()):IptvParser.url(raw);
            }catch(IptvXtream.Problem invalid){problem(R.string.iptv_format);return;}
            if(url==null){problem(R.string.iptv_import_error);return;}
            address.setText("");
            if(xtream){login.setText("");password.setText("");}
            if(xml)providerJob(stop->IptvProviders.setGuide(this,item.id,url,dropSource,stop));
            else if("HLS".equals(type))providerJob(stop->IptvStore.addHls(this,label,url));
            else if(item==null)providerJob(stop->IptvProviders.addUrl(this,label,url,dropSource,stop));
            else providerJob(stop->IptvProviders.replaceUrl(this,item.id,url,dropSource,stop));
        });
        back();show(0);
        providerForm.getChildAt(0).requestFocusFromTouch();
    }
    private void phone(){
        if(phone!=null)return;
        phone=new IptvPhoneShare(this,overlay,new IptvPhoneShare.Host(){
            @Override public void closed(){
                phone=null;
                if(!paused && !isDestroyed() && !isFinishing() && page==Page.PROVIDERS)providers();
            }
            @Override public void add(String id,BooleanSupplier cancelled,Consumer<Boolean> committed){
                String address="org".equals(id)?IptvSources.ORG:"drop".equals(id)?IptvRatings.DROP_TV:null;
                if(address==null || cancelled.getAsBoolean()){committed.accept(false);return;}
                worker.execute(()->{
                    try{
                        IptvStore.Snapshot result=IptvProviders.addUrl(IptvSettingsActivity.this,
                                "org".equals(id)?"iptv-org":"DropTV",address,dropSource,cancelled);
                        runOnUiThread(()->{
                            if(result!=null && !isDestroyed()){adopt(result);resetChannels();}
                            committed.accept(result!=null);
                        });
                    }catch(IOException | RuntimeException ignored){runOnUiThread(()->committed.accept(false));}
                });
            }
        });
        phone.start();
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event){
        if(importProgress!=null){
            int k=event.getKeyCode();
            if(k==KeyEvent.KEYCODE_BACK || k==KeyEvent.KEYCODE_DPAD_CENTER ||
                    k==KeyEvent.KEYCODE_ENTER || k==KeyEvent.KEYCODE_NUMPAD_ENTER) {
                if(event.getAction()==KeyEvent.ACTION_UP && !event.isCanceled())onBackPressed();
                return true;
            }
            if(k>=KeyEvent.KEYCODE_DPAD_UP && k<=KeyEvent.KEYCODE_DPAD_RIGHT)return true;
        }
        if(failureActions!=null){
            boolean down=event.getAction()==KeyEvent.ACTION_DOWN;
            int k=event.getKeyCode();
            if(failureActions.key(k,down))return true;
            if(k==KeyEvent.KEYCODE_BACK || k==KeyEvent.KEYCODE_ESCAPE){
                if(!down && !event.isCanceled())dismissFailure();
                return true;
            }
            if(k==KeyEvent.KEYCODE_DPAD_CENTER || k==KeyEvent.KEYCODE_ENTER || k==KeyEvent.KEYCODE_NUMPAD_ENTER){
                if(!down && !event.isCanceled())failureActions.confirm();
                return true;
            }
        }
        if(phone!=null && phone.key(event))return true;
        return super.dispatchKeyEvent(event);
    }

    static final String OPEN_GUIDE="open_guide";
    private IptvGuideLinks guideLinks;
    private int checkedGuide;
    private Runnable returnFromLinks;
    private volatile boolean cancelRefresh;
    private Runnable pendingPartial;

    private void offerGuide(Runnable next) {
        work(()->IptvGuideLinks.read(this),links->{
            if(!links.ask){next.run();return;}
            guideLinks=links;
            returnFromLinks=next;
            begin(Page.FOUND,getString(R.string.iptv_found),links.label(0));
            rows.item(getString(R.string.iptv_probe_xml),"",R.drawable.soft_link,R.drawable.soft_next,()->probeGuide(links,0));
            if(links.addresses.size()>1)rows.item(getString(R.string.ui_select),"",R.drawable.soft_check,R.drawable.soft_next,()->candidates(links));
            rows.add(getString(R.string.iptv_later),"",this::postponeGuide);
            show(0);
        },R.string.iptv_read_error);
    }
    private void postponeGuide(){
        IptvGuideLinks found=guideLinks;
        Runnable next=returnFromLinks;
        work(()->{found.later(this);return true;},unused->next.run(),R.string.ui_cannot_save_settings);
    }
    private void candidates(IptvGuideLinks links){
        candidates(links,0);
    }
    private void candidates(IptvGuideLinks links,int focus){
        guideLinks=links;
        begin(Page.CANDIDATES,getString(R.string.iptv_found),getString(R.string.iptv_probe_hint));
        for(int i=0;i<links.addresses.size();i++){
            int index=i;
            rows.item(links.label(i),"",R.drawable.soft_link,R.drawable.soft_next,()->probeGuide(links,index));
        }
        back();
        show(focus);
    }
    private void probeGuide(IptvGuideLinks links,int index){
        work(()->{links.probe(index,dropSource);return index;},checked->{
            checkedGuide=checked;
            begin(Page.GUIDE_READY,links.label(checked),getString(R.string.iptv_probe_ok));
            rows.item(getString(R.string.iptv_connect),"",R.drawable.soft_guide,R.drawable.soft_next,
                    ()->connectGuide(links,checked,false));
            back();
            show(0);
        },R.string.iptv_guide_fail);
        hint.setText(R.string.soft_checking);
    }
    private void connectGuide(IptvGuideLinks links,int i,boolean partial){
        if(!links.owner.isEmpty()){
            providerJob(stop->links.connect(this,i,dropSource,stop,false));
            return;
        }
        guide=true;
        pendingPartial=()->connectGuide(links,i,true);
        work(cancelled->links.connect(this,i,dropSource,cancelled,partial),this::imported,
                R.string.iptv_guide_fail,this::lateSource);
    }
    private String failureText(Exception error,int fallback){
        if(error instanceof IptvGuide.Problem issue && issue.detail!=null)
            return issue.detail.text(this);
        return getString(failureMessage(error,fallback));
    }
    private int failureMessage(Exception e,int fallback){
        if(e instanceof IptvSecrets.Locked)return R.string.iptv_provider_lock;
        if(e instanceof IptvXtream.Problem){
            switch(((IptvXtream.Problem)e).status){
                case AUTH:return R.string.iptv_provider_auth;
                case EXPIRED:return R.string.iptv_provider_expired;
                case NETWORK:return R.string.iptv_network;
                case FORMAT:return R.string.iptv_format;
                default:return fallback;
            }
        }
        if(!(e instanceof IptvGuide.Problem))return fallback;
        IptvGuide.Problem issue=(IptvGuide.Problem)e;
        boolean xml=fallback==R.string.iptv_guide_fail || issue.playlistUpdated;
        switch(issue.code){
            case EMPTY:return xml?R.string.iptv_xml_empty:fallback;
            case INVALID:return xml?R.string.iptv_xml_invalid:fallback;
            case UNMATCHED:return R.string.iptv_epg_unmatched;
            case SIZE:return R.string.iptv_epg_size;
            case LIMIT:return R.string.iptv_epg_limit;
            case SPACE:return R.string.iptv_epg_space;
            default:return fallback;
        }
    }
    private String coverage(IptvGuide.Coverage n){
        return n.matched+"/"+n.total+"   ·   "+getString(R.string.iptv_quick_favorites)+" "+n.matchedStars+"/"+n.stars;
    }
    private void partial(Runnable retry,IptvGuide.Problem issue){
        String message=getString(R.string.iptv_epg_partial);
        if(issue.before!=null && issue.after!=null){
            IptvGuide.Coverage old=issue.before,fresh=issue.after;
            message+="\n"+getString(R.string.iptv_grid)+"   "+old.matched+" → "+fresh.matched+
                    "\n"+getString(R.string.iptv_quick_favorites)+"   "+old.matchedStars+"/"+old.stars+
                    " → "+fresh.matchedStars+"/"+fresh.stars;
        }
        begin(Page.PARTIAL,getString(R.string.iptv_guide),message);
        hint.setMaxLines(6);
        rows.add(R.string.ui_keep,"",this::onBackPressed);
        rows.item(getString(R.string.iptv_epg_apply),"",R.drawable.soft_guide,R.drawable.soft_next,retry);
        show(0);
    }
    private void updateGuide(boolean partial){
        pendingPartial=()->updateGuide(true);
        work(cancelled->IptvStore.refreshGuide(this,dropSource,cancelled,partial),this::imported,
                R.string.iptv_guide_fail,this::lateSource);
    }
    private String shortDate(long time){
        if(time<=0)return "—";
        return new java.text.SimpleDateFormat("dd.MM HH:mm",getResources().getConfiguration()
                .getLocales().get(0)).format(new java.util.Date(time));
    }
    private void guideDetails(){
        int generation=operation;
        worker.execute(()->{
            try{
                IptvGuide.Info info=IptvGuide.info(this);
                IptvGuideLinks links=IptvGuideLinks.read(this);
                runOnUiThread(()->{
                    if(page!=Page.SOURCE || !guide || isDestroyed() || isFinishing() || generation!=operation)return;
                    int focus=list.getSelectedItemPosition();
                    rows.removeBack();
                    if(!links.addresses.isEmpty())rows.item(getString(R.string.iptv_found),"",R.drawable.soft_guide,R.drawable.soft_next,()->candidates(links));
                    if(data.hasGuide){
                        hint.setText(String.format(java.util.Locale.ROOT,"%s  ·  %d/%d  ·  %s %d/%d",
                                info.source,info.matched,info.total,getString(R.string.iptv_quick_favorites),
                                info.matchedStars,info.stars));
                        rows.add(getString(R.string.iptv_epg_range),shortDate(info.start)+" – "+shortDate(info.end),null);
                        rows.add(getString(R.string.iptv_epg_success),shortDate(info.success),null);
                        if(!"USB".equals(info.source))rows.item(getString(R.string.ui_update),"",R.drawable.soft_refresh,0,()->updateGuide(false));
                        rows.add(getString(R.string.iptv_epg_shift),Integer.toString(info.shiftMinutes),
                                ()->shiftGuide(info.shiftMinutes));
                        rows.add(R.string.iptv_epg_clear,"",()->work(()->IptvGuide.disconnect(this),
                                this::imported,R.string.ui_cannot_save_settings));
                    }
                    back();rows.notifyDataSetChanged();
                    if(focus>=0)list.setSelection(focus);
                });
            }catch(IOException ignored){/* Keep URL, file and built-in options available. */}
        });
    }
    private void shiftGuide(int value){
        begin(Page.SHIFT,getString(R.string.iptv_epg_shift),"-720 … +840");
        EditText input=editor("0",null);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        input.setText(String.format(Locale.ROOT,"%d",value));
        rows.add(getString(R.string.ui_select),"",()->{
            int minutes;
            try{minutes=Integer.parseInt(input.getText().toString().trim());}
            catch(NumberFormatException e){input.requestFocus();return;}
            if(minutes< -720 || minutes>840){input.requestFocus();return;}
            hideKeyboard();
            work(()->IptvGuide.shift(this,minutes),this::imported,R.string.ui_cannot_save_settings);
        });
        back();show(0);input.requestFocusFromTouch();
    }

    private void refresh() {
        if(refreshing) return;
        refreshing=true;
        cancelRefresh=false;
        refreshMessage.setText(R.string.iptv_refreshing);
        refreshStatus.setOnClickListener(v->cancelRefresh=true);
        refreshStatus.setContentDescription(getString(R.string.ui_cancel));
        hint.setVisibility(View.GONE);
        refreshStatus.setVisibility(View.VISIBLE);
        rows.items.add(rows.getCount()-1,new Entry(getString(R.string.ui_cancel),"",null,()->cancelRefresh=true,"",R.drawable.quick_close,0));
        rows.notifyDataSetChanged();
        // Otherwise ListView selects Back when the focused update row becomes disabled.
        list.setSelectionFromTop(0,0);
        downloads.execute(()->{
            GuideProgress.Background job=new GuideProgress.Background(){
                @Override public boolean getAsBoolean(){return cancelRefresh;}
                @Override public void stage(int label,int count){
                    runOnUiThread(()->{
                        if(!refreshing || isFinishing() || isDestroyed() || cancelRefresh)return;
                        refreshMessage.setText(count>0?getString(R.string.read_total,getString(label),count):getString(label));
                    });
                }
            };
            try { IptvStore.refresh(this,dropSource,job,false); }
            catch(IptvGuide.Problem problem){
                IptvStore.Snapshot fresh=IptvStore.read(this);
                runOnUiThread(()->{
                    if(isDestroyed() || isFinishing())return;
                    refreshFinished(problem.playlistUpdated?fresh:null);
                    if(page!=Page.HOME)return;
                    if(problem.code==IptvGuide.Code.PARTIAL)partial(()->updateGuide(true),problem);
                    else if(problem.code==IptvGuide.Code.CANCELLED)home();
                    else {
                        String detail=failureText(problem,R.string.iptv_refresh_error);
                        problem(problem.playlistUpdated?getString(R.string.ui_toggle_caption,
                                getString(R.string.iptv_epg_updated),detail):detail);
                    }
                });
                return;
            }
            catch(IOException failed) {
                runOnUiThread(()->refreshFinished(null));
                return;
            }
            // Read in the same queue as star edits, so a late download cannot undo their UI state.
            runOnUiThread(()->{
                if(isDestroyed() || isFinishing()) return;
                worker.execute(()->{
                    try {
                        IptvStore.Snapshot latest=IptvStore.readChecked(this);
                        runOnUiThread(()->refreshFinished(latest));
                    } catch(IOException failed) {runOnUiThread(()->refreshFinished(null));}
                });
            });
        });
    }

    private void refreshFinished(IptvStore.Snapshot latest) {
        if(isDestroyed() || isFinishing()) return;
        refreshing=false;
        refreshStatus.setVisibility(View.GONE);
        int message=latest==null?R.string.iptv_refresh_error:
                latest.sources.stale?R.string.iptv_org_stale:R.string.iptv_updated;
        if(latest!=null) adopt(latest);
        if(page==Page.HOME) {
            int position=list.getSelectedItemPosition();
            if(position>=0) homeIndex=position;
            home();
            if (message==R.string.iptv_updated) hint.setText(message);
            else problem(message);
        } else {
            if(!paused) Toast.makeText(this,message,Toast.LENGTH_SHORT).show();
            if(latest!=null && page==Page.CHANNELS) {
                if(pageRequest==null) rememberSelection();
                loadPage(selected,list.hasFocus());
            }
        }
    }

    private String ratingsStatus(boolean enabled) {
        if(enabled&&IptvAvailability.available())return getString(R.string.iptv_monitor_active);
        if (!enabled) return onOff(false);
        return onOff(true)+" · "+getString(!data.favorites.isEmpty() && IptvRatings.available()
                ?R.string.iptv_ratings_available:R.string.iptv_ratings_local);
    }

    private void addRatings() {
        boolean enabled=IptvRatings.enabled(this);
        int index=rows.getCount();
        Entry entry=new Entry(getString(R.string.iptv_use_ratings),ratingsStatus(enabled),null,()->{
            IptvRatings.setEnabled(this,!enabled);
            home();
        });
        rows.add(entry);
        if (!enabled || data.favorites.isEmpty()) return;
        IptvRatings.refreshAsync(this,data,()->{
            // A delayed response must not replace another menu or move the selection.
            if (isFinishing() || isDestroyed() || page!=Page.HOME ||
                    index>=rows.getCount() || rows.getItem(index)!=entry) return;
            String value=ratingsStatus(IptvRatings.enabled(this));
            if (!entry.value.equals(value)) {
                rows.items.set(index,new Entry(entry.name,value,null,entry.action));
                rows.notifyDataSetChanged();
            }
        });
    }

    private void cancelChecks() {
        if (checks!=null) checks.shutdownNow();
        checks=null;
    }

    private void health() {
        List<IptvStore.Channel> favorites=data.favorites;
        if (favorites.isEmpty()) return;
        begin(Page.HEALTH,getString(R.string.iptv_check_progress,0,favorites.size()),
                getString(R.string.iptv_check_hint));
        nextCheck=checked=responding=rescued=0;
        for (IptvStore.Channel channel:favorites) rows.item(channel.displayName(),getString(R.string.soft_checking),R.drawable.soft_clock,0,null);
        back();
        show(0);
        // Keep only in-flight probes queued, independent of imports and favorite writes.
        int parallel=Math.min(3,favorites.size());
        checks=Executors.newFixedThreadPool(parallel);
        for (int i=0;i<parallel;i++) probeNext(checks);
    }

    private void probeNext(ExecutorService pool) {
        if (nextCheck>=data.favorites.size()) return;
        int index=nextCheck++;
        IptvStore.Channel channel=data.favorites.get(index);
        long revision=IptvStore.revision();
        pool.execute(()->{
            IptvHealth.Result primary=probe.apply(channel.url);
            IptvHealth.Result result=primary;
            int attempted=0;
            while (result.reason!=0 && attempted<channel.alternatives.size()) {
                if (pool.isShutdown()) return;
                result=probe.apply(channel.alternatives.get(attempted++));
            }
            if (pool.isShutdown()) return;
            IptvHealth.Result last=result;
            int source=attempted;
            runOnUiThread(()->{
                if (pool!=checks || isFinishing() || isDestroyed()) return;
                int count=channel.alternatives.size();
                IptvAvailability.observe(channel.id,last.reason==0 && (primary.reason==0 || IptvFallback.enabled(this)),revision);
                String status=primary.text(this);
                if (last.reason==0) {
                    responding++;
                    if (IptvFallback.enabled(this)) IptvFallback.remember(channel,source,revision);
                }
                if (count>0) {
                    status+="  ·  "+getString(R.string.iptv_sources_count,count);
                    if (primary.reason!=0) {
                        if (last.reason==0) rescued++;
                        status+="\n"+getString(R.string.iptv_backup)+" · "+last.text(this);
                    }
                } else if (primary.reason!=0) {
                    status+="  ·  "+getString(R.string.iptv_no_backups);
                }
                int icon=last.reason!=0?R.drawable.service_warning:
                        primary.reason==0?R.drawable.soft_check:R.drawable.soft_backup;
                rows.items.set(index,new Entry(channel.displayName(),status,null,null,"",icon,0));
                int total=data.favorites.size();
                if (++checked==total) {
                    pool.shutdown();
                    checks=null;
                    heading.setText(R.string.iptv_favorites);
                    String summary=getString(R.string.iptv_check_summary,responding,total,rescued);
                    String warning=IptvAvailability.warning(this,data.favorites,null);
                    hint.setText(warning.isEmpty()?summary:summary+" · "+warning);
                    rows.items.add(total,new Entry(getString(R.string.iptv_check_again),"",null,this::health,"",R.drawable.soft_refresh,0));
                } else {
                    heading.setText(getString(R.string.iptv_check_progress,checked,total));
                    probeNext(pool);
                }
                rows.notifyDataSetChanged();
            });
        });
    }

    private void confirm() {
        begin(Page.REMOVE,getString(R.string.iptv_remove),getString(R.string.iptv_confirm));
        rows.add(R.string.ui_cancel,"",this::home);
        rows.add(R.string.ui_delete,"",()->work(()->{
            IptvStore.clear(this);
            return IptvStore.read(this);
        },value->{ adopt(value); resetChannels(); homeIndex=0; home(); },R.string.ui_cannot_save_settings));
        show(0);
    }

    private void dropTvRow(Runnable action) {
        rows.add(getString(R.string.iptv_drop_name),getString(R.string.iptv_drop_provider),action);
    }

    private void confirmDropTv() {
        begin(Page.REPLACE_DROP,getString(R.string.iptv_drop_name),getString(R.string.iptv_drop_confirm));
        rows.add(R.string.ui_cancel,"",this::onBackPressed);
        rows.add(getString(R.string.iptv_drop_replace),getString(R.string.iptv_drop_provider),this::loadDropTv);
        show(0);
    }

    private void loadDropTv() {
        guide=false;
        boolean replace=data.count>0;
        begin(Page.LOADING_DROP,getString(R.string.iptv_drop_name),getString(R.string.iptv_drop_loading));
        rows.add(R.string.ui_cancel,"",this::onBackPressed);
        if(!replace) rows.item(getString(R.string.iptv_playlist),"",R.drawable.soft_playlist,R.drawable.soft_next,()->{
            cancelWork();
            homeIndex=1;
            source(false,0);
        });
        show(0);
        work(cancelled->IptvStore.importDropTv(this,replace,dropSource,cancelled),
                this::imported,R.string.iptv_import_error,snapshot->{
                    adopt(snapshot);
                    resetChannels();
                    if (page==Page.HOME) home();
                    else if (page==Page.SOURCE) source(guide,0);
                });
    }

    private String sourceName() { return getString(guide?R.string.iptv_guide:R.string.iptv_playlist); }

    private void source(boolean guide,int focus) {
        this.guide=guide;
        boolean replacing=guide?data.hasGuide:data.count>0;
        String help=guide && replacing?getString(R.string.iptv_replace):
                !guide && managed!=null?managed.name+" · "+getString(R.string.iptv_hls_replace):formats();
        begin(Page.SOURCE,sourceName(),help);
        rows.item(getString(R.string.ui_add_from_url),"",R.drawable.soft_link,R.drawable.soft_next,this::url);
        rows.item(getString(R.string.ui_choose_file)+" · USB","",R.drawable.soft_folder,R.drawable.soft_next,()->storage(null));
        if(guide) rows.item(getString(R.string.iptv_guide_beta),"",R.drawable.soft_guide,R.drawable.soft_next,this::confirmGuide);
        if(!guide && replacing && !data.ratingsSupported) dropTvRow(this::confirmDropTv);
        if(!guide && replacing && !data.sources.primary)
            rows.item(getString(R.string.iptv_org_name),data.sources.channels>0?String.valueOf(data.sources.channels):"",
                    R.drawable.soft_globe,data.sources.channels>0?R.drawable.soft_next:R.drawable.soft_add,
                    this::supplement);
        back();
        show(focus);
        if(guide)guideDetails();
    }

    private void supplement() {
        IptvSources.Status status=data.sources;
        boolean enable=status.channels==0;
        String stats=getString(R.string.iptv_org_stats,status.channels,status.added,status.backups);
        begin(Page.SUPPLEMENT,getString(R.string.iptv_org_name),enable?getString(R.string.iptv_org_hint):
                stats+"\n"+getString(status.stale?R.string.iptv_org_stale:R.string.iptv_org_paused));
        if(!enable) rows.item(getString(R.string.iptv_org_only),"",R.drawable.soft_globe,R.drawable.soft_next,()->{
            resetChannels();
            orgOnly=true;
            openedOrg=true;
            channels();
        });
        rows.item(getString(enable?R.string.iptv_org_enable:R.string.iptv_org_disable),"",R.drawable.soft_power,0,()->
                work(cancelled->IptvStore.supplement(this,enable,dropSource,cancelled),value->{
                    adopt(value);
                    resetChannels();
                    supplement();
                },R.string.iptv_org_fail,this::lateSource));
        back();
        show(0);
    }

    private void lateSource(IptvStore.Snapshot value) {
        adopt(value);
        resetChannels();
        if(page==Page.SOURCE) source(guide,0);
        else if(page==Page.HOME) home();
    }

    private void confirmGuide() {
        begin(Page.GUIDE_CONFIRM,getString(R.string.iptv_guide_beta),getString(R.string.iptv_guide_confirm));
        rows.add(R.string.ui_cancel,"",this::onBackPressed);
        rows.add(R.string.ui_update,"XMLTV",()->importAddress(true,IptvSources.GUIDE,false));
        show(0);
    }

    private String formats() { return guide?"XMLTV · .xml, .xmltv, .xml.gz, .xmltv.gz":"M3U · .m3u, .m3u8"; }

    private EditText editor(String placeholder,TextView trailingButton) {
        boolean url=trailingButton==null;
        EditText input=new EditText(this);
        input.setSingleLine(true);
        input.setHint(placeholder);
        input.setHintTextColor(MUTED);
        input.setTextColor(Color.WHITE);
        input.setBackgroundResource(R.drawable.soft_field);
        input.setTextSize(17);
        input.setPadding(dp(14),0,dp(14),0);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                |(url?InputType.TYPE_TEXT_VARIATION_URI:InputType.TYPE_TEXT_VARIATION_NORMAL));
        SoftLight.type(input,500);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(url?4097:120)});
        input.setSaveEnabled(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                |EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setOnEditorActionListener((v,action,event)->{
            if (action!=EditorInfo.IME_ACTION_DONE) return false;
            hideKeyboard();
            if (rows.getCount()>0) {
                list.requestFocusFromTouch();
                list.setSelection(0);
            }
            return true;
        });
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,dp(52));
        params.bottomMargin=dp(10);
        if (url) panel.addView(input,panel.indexOfChild(list),params);
        else {
            searchBar=new LinearLayout(this);
            input.setOnKeyListener((v,code,event)->{
                if(code!=KeyEvent.KEYCODE_DPAD_DOWN || event.getAction()!=KeyEvent.ACTION_DOWN
                        || rows.getCount()==0 || pageRequest!=null) return false;
                hideKeyboard();
                list.requestFocusFromTouch();
                list.setSelection(0);
                return true;
            });
            searchBar.addView(input,new LinearLayout.LayoutParams(0,-1,1));
            LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(-2,-1);
            right.leftMargin=dp(8);
            searchBar.addView(trailingButton,right);
            panel.addView(searchBar,panel.indexOfChild(list),params);
        }
        field=input;
        return input;
    }

    private void hideKeyboard() {
        InputMethodManager keyboard=getSystemService(InputMethodManager.class);
        if (keyboard!=null) keyboard.hideSoftInputFromWindow(panel.getWindowToken(),0);
    }

    private void url() {
        begin(Page.URL,sourceName(),getString(guide?R.string.iptv_address_hint:R.string.iptv_hls_url_hint));
        EditText input=editor(guide?"https://…/tv.xml.gz":"https://…/tv.m3u",null);
        SoftFieldLabel.attach(input,getString(R.string.soft_address));
        rows.item(getString(R.string.ui_download_and_add),"",R.drawable.soft_link,0,()->{
            String address=input.getText().toString().trim();
            if (IptvParser.url(address)==null) {
                input.setText("");
                problem(address.isEmpty()?R.string.ui_enter_file_url:R.string.iptv_import_error);
                input.requestFocus();
                return;
            }
            hideKeyboard();
            input.setText("");
            boolean epg=guide;
            importAddress(epg,address,false);
        });
        back();
        show(0);
        input.requestFocusFromTouch();
    }

    private void importAddress(boolean epg,String address,boolean partial){
        pendingPartial=epg?()->importAddress(true,address,true):null;
        IptvProviders.Entry target=managed;
        work(cancelled->{
            if(epg)return IptvStore.importUrl(this,true,address,dropSource,cancelled,partial);
            if(target!=null)return IptvProviders.replaceUrl(this,target.id,address,dropSource,cancelled);
            return IptvProviders.addUrl(this,"M3U",address,dropSource,cancelled);
        },value->{
            if(value==null) nameHls(address);
            else imported(value);
        },epg?R.string.iptv_guide_fail:R.string.iptv_import_error,this::lateSource);
    }

    private void nameHls(String address) {
        begin(Page.HLS,getString(R.string.iptv_hls_title),getString(R.string.iptv_hls_hint));
        EditText name=editor(getString(R.string.iptv_hls_name),null);
        SoftFieldLabel.attach(name,getString(R.string.iptv_hls_name));
        name.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
        name.setText(R.string.iptv_hls_default);
        name.selectAll();
        rows.item(getString(R.string.iptv_hls_add),"",R.drawable.soft_star,0,()->{
            String title=name.getText().toString().trim();
            if(title.isEmpty()) {
                name.requestFocusFromTouch();
                return;
            }
            hideKeyboard();
            work(()->IptvStore.addHls(this,title,address),value->{
                adopt(value);
                resetChannels();
                favoritesOnly=true;
                homeIndex=0;
                for(int i=0;i<value.favorites.size();i++) {
                    IptvStore.Channel c=value.favorites.get(i);
                    if(c.id.startsWith("hls:") && c.url.equals(IptvParser.url(address))) {
                        selected=i;
                        break;
                    }
                }
                channels();
            },R.string.ui_cannot_save_settings);
        });
        back();
        show(0);
        name.requestFocusFromTouch();
    }

    private void deleteHls(Entry channel) {
        begin(Page.DELETE_HLS,getString(R.string.iptv_hls_delete),channel.name);
        rows.add(R.string.ui_cancel,"",this::channels);
        rows.add(R.string.ui_delete,"",()->work(()->IptvStore.removeHls(this,channel.id),value->{
            adopt(value);
            if(value.count==0) {
                resetChannels();
                home();
            } else channels();
        },R.string.ui_cannot_save_settings));
        show(0);
    }

    private void document(boolean epg,Load<InputStream> open,boolean partial){
        if(providerFile && !epg){
            IptvProviders.Entry entry=managed;
            providerJob(stop->{
                try(InputStream input=open.run()){
                    if(input==null)throw new IOException();
                    return entry==null?IptvProviders.addFile(this,"USB",input,stop):
                            IptvProviders.replaceFile(this,entry.id,input,stop);
                }
            });
            return;
        }
        pendingPartial=epg?()->document(true,open,true):null;
        IptvProviders.Entry target=managed;
        boolean add=data.count>0 && target==null;
        work(cancelled->{
            try(InputStream input=open.run()){
                if(input==null)throw new IOException();
                if(epg)return IptvStore.importFile(this,true,input,cancelled,partial);
                return importPlaylist(input,cancelled,target,add);
            }
        },this::imported,epg?R.string.iptv_guide_fail:R.string.iptv_import_error,this::lateSource);
    }

    private IptvStore.Snapshot importPlaylist(InputStream input,BooleanSupplier cancelled,
            IptvProviders.Entry target,boolean add) throws IOException {
        java.io.BufferedInputStream buffered=new java.io.BufferedInputStream(input);
        if(IptvHealth.singleChannel(buffered,"")) return null;
        if(target!=null)return IptvProviders.replaceFile(this,target.id,buffered,cancelled);
        if(add)return IptvProviders.addFile(this,"USB",buffered,cancelled);
        return new IptvUpdates(this,IptvStore.HTTP,System.currentTimeMillis(),cancelled,false).firstFile(buffered);
    }

    private void imported(IptvStore.Snapshot snapshot) {
        if(snapshot==null) {
            problem(R.string.iptv_hls_file_hint);
            return;
        }
        adopt(snapshot);
        homeIndex=guide?2:0;
        pendingPartial=null;
        if (!guide) {
            resetChannels();
            offerGuide(this::channels);
        }
        else {
            home();
            hint.setText(R.string.iptv_updated);
        }
    }

    private TextView button(String title,Runnable action) {
        TextView view=label(17,Color.WHITE);
        view.setText(title);
        view.setSingleLine();
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(14),0,dp(14),0);
        SoftLight.action(view);
        view.setFocusable(true);
        view.setOnClickListener(v->{ if (!busy) action.run(); });
        return view;
    }

    private void resetChannels() {
        query="";
        resetFilters();
        availableOnly=hideFailed();
    }

    private boolean hideFailed(){
        return getSharedPreferences("iptv",MODE_PRIVATE).getBoolean(HIDE_FAILED,true);
    }

    private void saveVisibility(boolean hide){
        availableOnly=hide;
        getSharedPreferences("iptv",MODE_PRIVATE).edit().putBoolean(HIDE_FAILED,hide).apply();
    }

    private void resetFilters() {
        selected=0;
        country=group=sourceFilter=sourceLabel="";
        availableOnly=workingOnly=favoritesOnly=orgOnly=guideOnly=false;
    }

    private void channels() {
        begin(Page.CHANNELS,getString(orgOnly?R.string.iptv_org_only:R.string.iptv_favorites),getString(R.string.iptv_keys));
        filterButton=button(getString(R.string.iptv_filters),this::openFilters);
        filterButton.setMaxWidth(dp(156));
        String searchHint=getString(R.string.iptv_search);
        EditText search=editor(searchHint,filterButton);
        search.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if (r-l==or-ol) return;
            int width=r-l-search.getCompoundPaddingStart()-search.getCompoundPaddingEnd();
            String hintText=search.getPaint().measureText(searchHint)<=width
                    ?searchHint:getString(R.string.iptv_grid_search);
            if (!TextUtils.equals(search.getHint(),hintText)) search.setHint(hintText);
        });
        starButton=button(getString(favoritesOnly?R.string.iptv_all:R.string.iptv_quick_favorites),()->{
            boolean showStars=!favoritesOnly;
            resetChannels();
            favoritesOnly=showStars;
            if(showStars)availableOnly=false;
            channels();
        });
        starButton.setContentDescription(getString(favoritesOnly?R.string.iptv_all:R.string.iptv_starred_only));
        starButton.setTextColor(SoftLight.colors(favoritesOnly?SoftLight.TEXT:GOLD,
                favoritesOnly?SoftLight.INK:0xff875500,SoftLight.FOCUS));
        starButton.setMaxWidth(dp(156));
        starButton.setPadding(dp(9),0,dp(9),0);
        if(!favoritesOnly) {
            ServiceUi.icon(starButton,R.drawable.soft_star_on,GOLD,19);
            if(channelWidth<dp(450)) {
                starButton.setText("");
                starButton.setCompoundDrawablePadding(0);
            }
        }
        LinearLayout.LayoutParams shortcut=new LinearLayout.LayoutParams(-2,-1);
        shortcut.setMarginStart(dp(8));
        searchBar.addView(starButton,1,shortcut);
        search.setText(query);
        search.setSelection(query.length());
        int filters=(country.isEmpty()?0:1)+(group.isEmpty()?0:1)+(favoritesOnly?1:0)
                +(orgOnly?1:0)+(guideOnly?1:0)+(sourceFilter.isEmpty()?0:1)+(workingOnly || availableOnly?1:0);
        if(!hiddenHere.isEmpty())filters++;
        if (filters>0) {
            filterButton.setText(getString(R.string.iptv_active_filters,getString(R.string.iptv_filters),filters));
            filterButton.setTextColor(SoftLight.colors(SoftLight.MINT,SoftLight.INK,SoftLight.FOCUS));
            filterButton.setContentDescription(filterButton.getText());
        }
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (field!=search) return;
                query=s.toString();
                loadPage(0,false);
            }
        });
        pager=new LinearLayout(this);
        previousPage=button("−"+pageSize,()->turn(-pageSize));
        previousPage.setContentDescription(getString(R.string.iptv_prev_page));
        nextPage=button("+"+pageSize,()->turn(pageSize));
        nextPage.setContentDescription(getString(R.string.iptv_next_page));
        range=label(15,MUTED);
        range.setGravity(Gravity.CENTER);
        range.setFontFeatureSettings("tnum");
        range.setSingleLine();
        range.setAutoSizeTextTypeUniformWithConfiguration(10,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        for(TextView jump:new TextView[]{previousPage,nextPage}) jump.setPadding(0,0,0,0);
        pager.addView(previousPage,dp(verticalPhone?46:56),-1);
        pager.addView(range,new LinearLayout.LayoutParams(0,-1,1));
        pager.addView(nextPage,dp(verticalPhone?46:56),-1);
        guideButton=button(getString(R.string.iptv_programs),this::openSchedule);
        guideButton.setPadding(dp(6),0,dp(6),0);
        guideButton.setAutoSizeTextTypeUniformWithConfiguration(11,17,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        LinearLayout.LayoutParams guideParams=new LinearLayout.LayoutParams(Math.min(dp(132),channelWidth/4),-1);
        guideParams.setMarginStart(dp(6));
        pager.addView(guideButton,guideParams);
        TextView folders=button(getString(R.string.iptv_folders),()->{
            if(pageRequest!=null||rows.getCount()==0)return;
            rememberSelection();
            openFolders(rows.getItem(Math.max(0,Math.min(rows.getCount()-1,selected-offset))));
        });
        folders.setPadding(dp(4),0,dp(4),0);
        folders.setAutoSizeTextTypeUniformWithConfiguration(10,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        LinearLayout.LayoutParams folderParams=new LinearLayout.LayoutParams(Math.min(dp(98),channelWidth/5),-1);
        folderParams.setMarginStart(dp(5));
        pager.addView(folders,folderParams);
        search.setOnKeyListener((v,key,e)->{
            if(key==KeyEvent.KEYCODE_DPAD_RIGHT && search.getSelectionStart()==search.length()
                    && search.getSelectionEnd()==search.length()) {
                if(e.getAction()==KeyEvent.ACTION_DOWN) starButton.requestFocusFromTouch();
                return true;
            }
            return returnToList(key,e,KeyEvent.KEYCODE_DPAD_DOWN);
        });
        for(View header:new View[]{starButton,filterButton})
            header.setOnKeyListener((v,key,e)->returnToList(key,e,KeyEvent.KEYCODE_DPAD_DOWN));
        for(View footer:new View[]{previousPage,nextPage,guideButton,folders})
            footer.setOnKeyListener((v,key,e)->returnToList(key,e,KeyEvent.KEYCODE_DPAD_UP));
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,dp(46));
        params.topMargin=dp(8);
        panel.addView(pager,params);
        loadPage(selected,true);
    }

    private boolean returnToList(int key,KeyEvent event,int direction) {
        if(key!=direction) return false;
        if(event.getAction()==KeyEvent.ACTION_DOWN && rows.getCount()>0 && pageRequest==null) {
            hideKeyboard();
            list.requestFocusFromTouch();
            list.setSelection(Math.max(0,selected-offset));
        }
        return true;
    }

    private IptvAirMenu failureActions;
    private final java.util.Set<String> hiddenHere=new java.util.LinkedHashSet<>();

    private void dismissFailure(){
        if(failureActions==null)return;
        int position=list.getSelectedItemPosition();
        failureActions.dismiss();
        list.requestFocusFromTouch();
        if(position>=0)list.setSelection(position);
        failureActions=null;
    }

    private void failedChannel(Entry row){
        IptvStore.Channel c=previewChannel;
        if(c==null || !row.id.equals(c.id))return;
        FrameLayout screen=overlay;
        failureActions=new IptvAirMenu(screen,screen.getWidth(),screen.getHeight(),
                c.displayName()+" · 403",false,this::dismissFailure);
        failureActions.summary(getString(R.string.read_denied),getString(R.string.read_provider));
        failureActions.action(R.drawable.soft_refresh,getString(R.string.read_retry),()->{
            stopPreview();
            updatePreview();
        });
        if(!c.alternatives.isEmpty())failureActions.action(R.drawable.soft_source,getString(R.string.read_other),()->{
            String backup=c.alternatives.get(0);
            stopPreview();
            if(previewSelection()!=row)return;
            previewId=c.id;
            showPreview(row,previewGeneration,c.mirror(backup),true);
        });
        failureActions.action(R.drawable.soft_guide,getString(R.string.iptv_programs),()->{
            dismissFailure();
            openSchedule();
        });
        if(c.id.startsWith("hls:"))failureActions.action(R.drawable.soft_trash,getString(R.string.ui_delete),()->{
            dismissFailure();
            deleteHls(row);
        });
        failureActions.action(R.drawable.soft_off,getString(R.string.read_hide),()->{
            dismissFailure();
            if(hiddenHere.size()>=200)hiddenHere.remove(hiddenHere.iterator().next());
            hiddenHere.add(c.id);
            loadPage(Math.max(0,Math.min(selected,total-2)),true);
        });
        failureActions.focus(0);
    }

    private void holdChannel(int position) {
        selected=offset+position;
        Entry channel=rows.getItem(position);
        if(preview!=null && preview.denied() && channel.id.equals(previewId) && !verticalPhone) failedChannel(channel);
        else if(channel.id.startsWith("hls:")) deleteHls(channel);
        else openSchedule();
    }

    private boolean channelKey(int key,KeyEvent e) {
        boolean enter=key==KeyEvent.KEYCODE_DPAD_CENTER || key==KeyEvent.KEYCODE_ENTER ||
                key==KeyEvent.KEYCODE_NUMPAD_ENTER;
        boolean horizontal=key==KeyEvent.KEYCODE_DPAD_LEFT || key==KeyEvent.KEYCODE_DPAD_RIGHT;
        boolean up=key==KeyEvent.KEYCODE_DPAD_UP;
        if(!enter && !horizontal && !up && key!=KeyEvent.KEYCODE_DPAD_DOWN) return false;
        if(pageRequest!=null || rows.getCount()==0) return true;
        if(enter) {
            if(e.getAction()==KeyEvent.ACTION_DOWN) {
                if(e.getRepeatCount()==0) {
                    enterPending=!busy;
                    enterHeld=false;
                }
                if(e.isLongPress()) enterHeld=true;
            } else if(enterPending) {
                enterPending=false;
                int pos=list.getSelectedItemPosition();
                if(!busy && !e.isCanceled() && pos>=0 && pos<rows.getCount()) {
                    if(enterHeld || e.getEventTime()-e.getDownTime()>=android.view.ViewConfiguration.getLongPressTimeout())
                        holdChannel(pos);
                    else toggle(rows.getItem(pos).id);
                }
            }
            return true;
        }
        if(e.getAction()!=KeyEvent.ACTION_DOWN) return true;
        enterPending=false;
        if(horizontal) {
            if(!busy) {
                int pages=e.getRepeatCount()>=12?5:e.getRepeatCount()>=5?2:1;
                int dest=Math.max(0,Math.min((total-1)/pageSize,offset/pageSize+
                        (key==KeyEvent.KEYCODE_DPAD_LEFT?-pages:pages)));
                if(dest!=offset/pageSize) turn(dest*pageSize-offset);
            }
            return true;
        }
        int pos=Math.max(0,list.getSelectedItemPosition());
        int dest=pos+(up?-1:1);
        if(dest>=0 && dest<rows.getCount()) {
            selected=offset+dest;
            list.setSelection(dest);
        } else {
            rememberSelection();
            (up?field:guideButton).requestFocusFromTouch();
        }
        return true;
    }

    private void turn(int by) {
        if(busy || pageRequest!=null || total==0) return;
        int next=offset+by;
        if(next<0 || next>=total) return;
        if(list.hasFocus()) rememberSelection();
        int target=Math.min(total-1,next+Math.max(0,selected-offset));
        if(batch!=null && target>=batch.offset && target<batch.offset+batch.items.size()) {
            stopPreview();
            display(batch,target,true);
        } else loadPage(target,true);
    }

    private void openSchedule() {
        int position=selected-offset;
        if(pageRequest!=null || position<0 || position>=rows.getCount()) return;
        Entry entry=rows.getItem(position);
        schedule(entry.id,0);
    }

    private void pickBinding(IptvStore.Channel c,String term,int start){
        begin(Page.MATCH,getString(R.string.iptv_epg_match),c.displayName());
        EditText search=editor(getString(R.string.iptv_grid_search),null);
        search.setText(term);
        work(()->IptvGuide.options(this,c.id,term,start,21),items->{
            rows.item(getString(R.string.iptv_grid_search),"",R.drawable.setup_search,R.drawable.soft_next,()->{
                hideKeyboard();
                pickBinding(c,search.getText().toString().trim(),0);
            });
            rows.add(getString(R.string.iptv_epg_clear_match),"",()->mapChannel(c,""));
            for(int i=0;i<Math.min(20,items.size());i++){
                IptvGuide.Option choice=items.get(i);
                rows.add(choice.name,Integer.toString(start+i+1),()->mapChannel(c,choice.id));
            }
            if(start>0)rows.item(getString(R.string.iptv_prev_page),"",R.drawable.air_back,0,()->pickBinding(c,term,start-20));
            if(items.size()>20)rows.item(getString(R.string.iptv_next_page),"",R.drawable.air_forward,0,()->pickBinding(c,term,start+20));
            back();show(0);
        },R.string.iptv_read_error);
    }
    private void mapChannel(IptvStore.Channel c,String id){
        work(()->IptvGuide.bind(this,c.id,id),snap->{adopt(snap);schedule(c.id,0);},
                R.string.ui_cannot_save_settings);
    }
    private IptvStore.Channel scheduleChannel;
    private List<IptvStore.Program> scheduleRows=java.util.Collections.emptyList();
    private int schedulePage,scheduleGeneration;
    private final Runnable advanceSchedule=()->refreshSchedule(System.currentTimeMillis());

    private void suspendSchedule() {
        ++scheduleGeneration;
        list.removeCallbacks(advanceSchedule);
    }

    private void refreshSchedule(long now) {
        IptvStore.Channel channel=scheduleChannel;
        if(paused || page!=Page.SCHEDULE || channel==null || isFinishing() || isDestroyed()) return;
        suspendSchedule();
        int generation=scheduleGeneration,start=schedulePage;
        worker.execute(()->{
            try {
                List<IptvStore.Program> programs=IptvGuide.programs(this,channel.id,now,
                        now+IptvStore.GUIDE_WINDOW_MS,start,21);
                runOnUiThread(()->{
                    if(generation==scheduleGeneration && !isFinishing() && !isDestroyed())
                        showSchedule(channel,programs,start,now);
                });
            } catch(IOException | RuntimeException failure) {
                runOnUiThread(()->{
                    if(generation==scheduleGeneration && !isFinishing() && !isDestroyed())
                        list.postDelayed(advanceSchedule,30000);
                });
            }
        });
    }

    private void schedule(String id,int start){
        begin(Page.SCHEDULE,getString(R.string.iptv_programs),"");
        long now=System.currentTimeMillis();
        work(()->{
            IptvStore.Channel c=IptvStore.preview(this,id);
            return new android.util.Pair<>(c,c==null?java.util.Collections.<IptvStore.Program>emptyList():
                    IptvGuide.programs(this,id,now,now+IptvStore.GUIDE_WINDOW_MS,start,21));
        },pageData->showSchedule(pageData.first,pageData.second,start,now),R.string.iptv_read_error);
    }

    private void showSchedule(IptvStore.Channel channel,List<IptvStore.Program> programs,int startIndex,long now) {
        boolean refresh=scheduleChannel!=null && list.getAdapter()==rows;
        int selectedRow=list.getSelectedItemPosition();
        int oldSize=Math.min(20,scheduleRows.size());
        int action=refresh && selectedRow>=oldSize && selectedRow<rows.getCount()?rows.getItem(selectedRow).icon:0;
        long selectedStart=refresh && selectedRow>=0 && selectedRow<oldSize?scheduleRows.get(selectedRow).start:Long.MIN_VALUE;
        int focus=0;
        scheduleChannel=channel;
        scheduleRows=programs;
        schedulePage=startIndex;
        rows.clear();
        java.util.Calendar midnight=java.util.Calendar.getInstance();
        midnight.setTimeInMillis(now);
        midnight.add(java.util.Calendar.DAY_OF_MONTH,1);
        midnight.set(java.util.Calendar.HOUR_OF_DAY,0);
        midnight.set(java.util.Calendar.MINUTE,0);
        midnight.set(java.util.Calendar.SECOND,0);
        midnight.set(java.util.Calendar.MILLISECOND,0);
        long boundary=midnight.getTimeInMillis();
        Locale locale=getResources().getConfiguration().getLocales().get(0);
        java.text.SimpleDateFormat clock=new java.text.SimpleDateFormat("HH:mm",locale);
        java.text.SimpleDateFormat day=new java.text.SimpleDateFormat("EEE, d MMM",locale);
        String today=day.format(new java.util.Date(now));
        if(channel!=null) {
            heading.setText(channel.displayName());
            int days=IptvArchive.days(channel);
            String details=days==0?today:today+" · "+getString(R.string.iptv_replay_days)+" "+days;
            hint.setText(getString(R.string.ui_toggle_caption,getString(R.string.iptv_programs),details));
            for(IptvStore.Program program:programs.subList(0,Math.min(20,programs.size()))) {
                java.util.Date start=new java.util.Date(program.start);
                String date=day.format(start);
                String title=(date.equals(today)?"":date+"  ·  ")+program.title;
                String time=clock.format(start)+" – "+clock.format(new java.util.Date(program.end));
                boolean live=program.start<=now && now<program.end;
                if(program.start==selectedStart)focus=rows.getCount();
                if(program.end>now)boundary=Math.min(boundary,live?program.end:program.start);
                if(live) title=getString(R.string.iptv_guide_now)+"  ·  "+program.title;
                rows.item(title,time,live?R.drawable.soft_live:R.drawable.soft_clock,0,null);
            }
        }
        if(rows.getCount()==0) {
            hint.setText(data.hasGuide?R.string.iptv_no_shows:R.string.iptv_add_guide);
            rows.item(getString(R.string.iptv_guide),"",R.drawable.soft_guide,R.drawable.soft_next,()->source(true,0));
        }
        if(channel!=null && data.hasGuide){
            if(startIndex>0)rows.item(getString(R.string.iptv_prev_page),"",R.drawable.air_back,0,()->schedule(channel.id,startIndex-20));
            if(programs.size()>20)rows.item(getString(R.string.iptv_next_page),"",R.drawable.air_forward,0,()->schedule(channel.id,startIndex+20));
            rows.item(getString(R.string.iptv_epg_match),"",R.drawable.soft_link,R.drawable.soft_next,()->pickBinding(channel,"",0));
        }
        if(refresh) {
            // Preserve a selected future airing or footer action when the expired row disappears.
            if(action!=0)for(int i=0;i<rows.getCount();i++)if(rows.getItem(i).icon==action)focus=i;
            View anchor=list.getSelectedView();
            int top=anchor==null || focus==0?0:Math.max(0,anchor.getTop()-list.getListPaddingTop());
            rows.notifyDataSetChanged();
            list.setSelectionFromTop(focus,top);
        } else show(0);
        list.removeCallbacks(advanceSchedule);
        if(!paused && channel!=null && !programs.isEmpty())
            list.postDelayed(advanceSchedule,Math.max(50,boundary-System.currentTimeMillis()+25));
    }

    private void preparePreview(FrameLayout screen,int width) {
        panelWidth=channelWidth=width;
        int available=getResources().getDisplayMetrics().widthPixels-dp(72);
        if(verticalPhone) {
            previewWidth=Math.min(width-dp(48),dp(Math.min(304,getResources().getConfiguration().screenHeightDp/3)));
        } else {
            if(available<dp(540)) return;
            channelWidth=Math.min(width,Math.max(dp(340),available*63/100));
            previewWidth=Math.min(dp(456),available-channelWidth)-dp(24);
        }
        previewCard=new LinearLayout(this);
        previewCard.setOrientation(LinearLayout.VERTICAL);
        previewCard.setBackgroundResource(R.drawable.bg_glass_card);
        previewCard.setPadding(dp(12),dp(12),dp(12),dp(12));
        previewCard.setVisibility(View.GONE);
        previewHost=new FrameLayout(this);
        previewCard.addView(previewHost,previewWidth,previewWidth*9/16);
        previewTitle=label(19,Color.WHITE);
        SoftLight.type(previewTitle,700);
        previewTitle.setPadding(0,dp(9),0,dp(3));
        previewTitle.setSingleLine();
        previewTitle.setEllipsize(TextUtils.TruncateAt.END);
        previewCard.addView(previewTitle,-1,-2);
        previewInfo=label(15,MUTED);
        previewInfo.setMaxLines(2);
        previewInfo.setEllipsize(TextUtils.TruncateAt.END);
        previewCard.addView(previewInfo,-1,-2);
        if(verticalPhone) {
            previewCard.setGravity(Gravity.CENTER_HORIZONTAL);
            previewCard.setPadding(dp(12),dp(6),dp(12),dp(6));
            previewTitle.setTextSize(15);
            previewTitle.setPadding(0,dp(4),0,0);
            previewInfo.setMaxLines(1);
            previewInfo.setTextSize(13);
            return;
        }
        // Measure the caption at the video width on the first pass, before wrapping its height.
        int cardWidth=previewWidth+previewCard.getPaddingLeft()+previewCard.getPaddingRight();
        FrameLayout.LayoutParams box=new FrameLayout.LayoutParams(cardWidth,-2,Gravity.END|Gravity.CENTER_VERTICAL);
        box.setMarginEnd(dp(28));
        screen.addView(previewCard,box);
    }

    private void stopPreview() {
        list.removeCallbacks(loadPreview);
        list.removeCallbacks(retryPreview);
        list.removeCallbacks(advancePreview);
        dismissFailure();
        previewChannel=null;
        ++previewGeneration;
        previewId=null;
        if(preview!=null) {
            preview.dispose();
            previewHost.removeAllViews();
            preview=null;
        }
        if(previewCard!=null) previewCard.setVisibility(View.GONE);
    }

    private Entry previewSelection() {
        int pos=list.getSelectedItemPosition();
        if(paused || page!=Page.CHANNELS || pageRequest!=null || previewCard==null) return null;
        if(verticalPhone) {
            // A touch ListView has no selected position. Keep the explicit selection on this page only.
            if(tappedChannel==null) return null;
            for(int i=0;i<rows.getCount();i++)
                if(tappedChannel.equals(rows.getItem(i).id)) return rows.getItem(i);
            return null;
        }
        if(!list.hasFocus() || pos<0 || pos>=rows.getCount()) return null;
        return rows.getItem(pos);
    }

    private void updatePreview() {
        if(failureActions!=null)return;
        Entry row=previewSelection();
        if(row!=null && row.id!=null && row.id.equals(previewId)) return;
        stopPreview();
        if(row!=null && row.id!=null) {
            previewId=row.id;
            list.postDelayed(loadPreview,250);
        }
    }

    // Load the guide and mirrors only for a settled selection, never for a whole page.
    private final Runnable loadPreview=()->readPreview(false);
    private final Runnable retryPreview=()->readPreview(true);

    private void readPreview(boolean retry) {
        Entry row=previewSelection();
        if(row==null || previewId==null || !previewId.equals(row.id)) return;
        int generation=previewGeneration;
        worker.submit(()->{
            IptvStore.Channel result;
            try { result=previewReader.read(row.id); }
            catch(IOException | RuntimeException failure) { result=null; }
            IptvStore.Channel channel=result;
            runOnUiThread(()->showPreview(row,generation,channel,retry));
        });
    }

    private IptvStore.Channel previewChannel;
    private final Runnable advancePreview=this::refreshPreview;

    private void previewCaption(IptvStore.Channel channel,long now) {
        IptvStore.Program program=channel.current(now),next=channel.next(now);
        String mute=getString(R.string.ui_muted);
        String info=program==null?IptvHealth.restriction(this,channel.name):program.title;
        previewInfo.setText(info.isEmpty()?mute:TextUtils.join(" · ",new String[]{mute,info}));
        long boundary=program==null?Long.MAX_VALUE:program.end;
        if(next!=null)boundary=Math.min(boundary,next.start);
        list.removeCallbacks(advancePreview);
        if(boundary!=Long.MAX_VALUE)list.postDelayed(advancePreview,boundary-now+25);
    }

    private void refreshPreview() {
        IptvStore.Channel channel=previewChannel;
        if(channel==null || paused || isFinishing() || isDestroyed())return;
        int generation=previewGeneration;
        previewCaption(channel,System.currentTimeMillis());
        // Refill the two-program window without recreating the stream or its surface.
        worker.execute(()->{
            try { IptvGuide.updatePanel(this,java.util.Collections.singletonList(channel)); }
            catch(IOException | RuntimeException failure) {
                runOnUiThread(()->{
                    if(generation==previewGeneration && !isFinishing() && !isDestroyed()){
                        list.removeCallbacks(advancePreview);
                        list.postDelayed(advancePreview,30000);
                    }
                });
                return;
            }
            runOnUiThread(()->{
                if(generation==previewGeneration && !isFinishing() && !isDestroyed())
                    previewCaption(channel,System.currentTimeMillis());
            });
        });
    }

    private void showPreview(Entry row,int generation,IptvStore.Channel channel,boolean retry) {
        if(generation!=previewGeneration || isFinishing() || isDestroyed() || row!=previewSelection()) return;
        if(channel==null) {
            if(!retry) {
                list.postDelayed(retryPreview,250);
                return;
            }
            // A layout pass can reselect the same row. Only a new selection or resume
            // should restart the two reads after a terminal error.
            previewTitle.setText(row.name);
            previewInfo.setText(R.string.iptv_read_error);
            previewHost.setVisibility(View.GONE);
            previewCard.setVisibility(View.VISIBLE);
            return;
        }
        previewTitle.setText(channel.displayName());
        previewChannel=channel;
        previewCaption(channel,System.currentTimeMillis());
        MainActivity.prepareIptvPreview();
        if(Build.VERSION.SDK_INT==34 && WallpaperCadence.applies(Build.MODEL,Build.VERSION.SDK_INT)) {
            android.view.Display display=list.getDisplay();
            float hz=display==null?0:display.getRefreshRate();
            android.view.WindowManager.LayoutParams params=getWindow().getAttributes();
            if(hz>=59 && hz<=61 && params.preferredRefreshRate==0) {
                params.preferredRefreshRate=hz;
                getWindow().setAttributes(params);
            }
        }
        preview=IptvPanel.preview(this,channel,data.ratingsSupported,previewWidth,previewWidth*9/16);
        preview.onAvailabilityChanged(()->{
            if(page!=Page.CHANNELS || previewChannel!=channel)return;
            for(int i=0;i<list.getChildCount();i++){
                View child=list.getChildAt(i);
                int at=list.getFirstVisiblePosition()+i;
                if(child instanceof Row visible && at>=0 && at<rows.getCount() && channel.id.equals(rows.getItem(at).id))
                    visible.signal(channel.id);
            }
        });
        previewHost.addView(preview,-1,-1);
        previewHost.setVisibility(View.VISIBLE);
        previewCard.setVisibility(View.VISIBLE);
        preview.onDenied(()->{
            if(generation==previewGeneration && previewChannel==channel)
                previewInfo.setText(R.string.read_actions);
        });
        preview.start();
    }

    // Keep searches cancellable independently from star writes queued on the same worker.
    private void cancelPage() {
        tappedChannel=null;
        suspendSchedule();
        scheduleChannel=null;
        scheduleRows=java.util.Collections.emptyList();
        stopPreview();
        ++queryGeneration;
        if (pageRequest!=null) pageRequest.cancel(true);
        pageRequest=null;
    }

    private void loadPage(int target,boolean focus) {
        cancelPage();
        int generation=queryGeneration;
        String text=query.trim(),region=country,category=group,owner=sourceFilter;
        boolean available=availableOnly,favorites=favoritesOnly,org=orgOnly,guided=guideOnly,working=workingOnly;
        java.util.List<String> excluded=new ArrayList<>(hiddenHere);
        pageRequest=worker.submit(()->{
            IptvStore.Page result;
            try {
                result=IptvStore.page(this,text,region,category,available,favorites,org,
                        target/BATCH*BATCH,BATCH,owner,guided,working,excluded);
            } catch (IOException | RuntimeException failure) {
                result=null;
            }
            IptvStore.Page ready=result;
            runOnUiThread(()->{
                if (generation!=queryGeneration || isFinishing() || isDestroyed()) return;
                pageRequest=null;
                display(ready,target,focus);
            });
        });
    }

    private void display(IptvStore.Page result,int target,boolean focus) {
        if(verticalPhone) {
            tappedChannel=null;
            stopPreview();
        }
        rows.clear();
        total=result==null?0:result.total;
        batch=result;
        selected=Math.min(target,Math.max(0,total-1));
        offset=selected/pageSize*pageSize;
        for(int i=offset;i<Math.min(offset+pageSize,total);i++) {
            IptvStore.Channel channel=result.items.get(i-result.offset);
            String region=countryName(channel.country);
            String subtitle=channel.group.isEmpty()?region:region.isEmpty() || region.equals(channel.group)
                    ?channel.group:region+" · "+channel.group;
            String id=channel.id;
            rows.add(new Entry(channel.displayName(),subtitle,id,()->toggle(id),channel.logo,
                    channel.unavailable?R.drawable.service_warning:0,channel.hasGuide?R.drawable.soft_guide:0));
        }
        updateCount();
        hint.setText(result==null?R.string.iptv_read_error:total==0?
                (workingOnly?R.string.iptv_working_empty:availableOnly?R.string.iptv_hidden_hint:R.string.iptv_no_matches):R.string.iptv_keys);
        if(!verticalPhone && total>0 && pageSize==5)hint.setText(R.string.read_keys);
        if(verticalPhone && total>0) {
            hint.setLines(1);
            hint.setText(getString(R.string.phone_preview_actions,getString(R.string.ui_preview),getString(R.string.iptv_quick_favorites)));
        }
        pager.setVisibility(total>0?View.VISIBLE:View.GONE);
        previousPage.setVisibility(total>pageSize?View.VISIBLE:View.GONE);
        nextPage.setVisibility(total>pageSize?View.VISIBLE:View.GONE);
        previousPage.setEnabled(offset>0);
        previousPage.setAlpha(previousPage.isEnabled()?1f:.3f);
        nextPage.setEnabled(offset+rows.getCount()<total);
        nextPage.setAlpha(nextPage.isEnabled()?1f:.3f);
        range.setText(total>0?getString(R.string.iptv_range,offset+1,offset+rows.getCount(),total):"");
        if (list.getAdapter()==null) list.setAdapter(rows);
        else rows.notifyDataSetChanged();
        if (focus) {
            if (rows.getCount()>0) list.requestFocusFromTouch();
            else (favoritesOnly?starButton:filterButton).requestFocusFromTouch();
        }
        if (rows.getCount()>0) list.setSelection(Math.max(0,selected-offset));
        updatePreview();
    }

    private String countryName(String code) {
        if (code.length()!=2) return code;
        return countryNames.computeIfAbsent(code,key->new Locale("",key)
                .getDisplayCountry(getResources().getConfiguration().getLocales().get(0)));
    }

    private String onOff(boolean enabled) { return getString(enabled?R.string.ui_on:R.string.ui_off_64); }

    private String facetName(String value,boolean countries) {
        if (value.isEmpty()) return getString(R.string.iptv_all);
        if (value.equals("?")) return getString(R.string.iptv_unknown);
        return countries?countryName(value):value;
    }

    private void rememberSelection() {
        int position=list.getSelectedItemPosition();
        // A tap on the footer clears ListView selection before the click reaches us.
        if(position>=0 && position<rows.getCount()) selected=offset+position;
    }

    private void openFilters() {
        if (busy) return;
        rememberSelection();
        filters(0);
    }

    private int[] availabilityLabels(){
        return new int[]{R.string.iptv_all,R.string.read_except,R.string.iptv_working_only};
    }

    private int availabilityIndex(){return workingOnly?2:availableOnly?1:0;}

    private void availability(){
        begin(Page.AVAILABILITY,getString(R.string.read_availability),getString(R.string.iptv_failed_hint));
        int choice=availabilityIndex();
        int[] labels=availabilityLabels();
        for(int i=0;i<labels.length;i++){
            int index=i;
            rows.item(getString(labels[i]),"",choice==i?R.drawable.soft_check:0,0,()->{
                selected=0;
                workingOnly=index==2;
                if(workingOnly)availableOnly=false;
                else saveVisibility(index==1);
                filters(0);
            });
        }
        show(choice);
    }

    private void filters(int focus) {
        begin(Page.FILTERS,getString(R.string.iptv_filters),getString(R.string.iptv_failed_hint));
        rows.item(getString(R.string.read_availability),getString(availabilityLabels()[availabilityIndex()]),
                R.drawable.soft_check,R.drawable.soft_next,this::availability);
        rows.item(getString(R.string.iptv_country),facetName(country,true),R.drawable.soft_globe,R.drawable.soft_next,()->facets(true));
        rows.item(getString(R.string.iptv_category),facetName(group,false),R.drawable.soft_tag,R.drawable.soft_next,()->facets(false));
        rows.toggle(R.string.iptv_starred_only,favoritesOnly,()->{
            selected=0;
            favoritesOnly=!favoritesOnly;
            filters(3);
        });
        if(data.sources.channels>0) rows.toggle(R.string.iptv_org_only,orgOnly,()->{
            selected=0;
            sourceFilter=sourceLabel="";
            orgOnly=!orgOnly;
            filters(4);
        });
        if(data.multipleSources)rows.add(R.string.iptv_providers,
                sourceFilter.isEmpty()?getString(R.string.iptv_all):sourceLabel,this::chooseSource);
        if(data.hasGuide || guideOnly) {
            int guideRow=rows.getCount();
            rows.toggle(R.string.iptv_has_guide,guideOnly,()->{
                selected=0;
                guideOnly=!guideOnly;
                filters(guideRow);
            });
        }
        rows.item(getString(R.string.iptv_reset),"",R.drawable.air_previous,0,()->{
            resetFilters();
            hiddenHere.clear();
            saveVisibility(false);
            filters(0);
        });
        rows.item(getString(R.string.ui_apply),"",R.drawable.soft_check,0,this::channels);
        show(focus);
    }

    private int sourceRow(){return data.sources.channels>0?5:4;}
    private void selectSource(String owner,String name){
        selected=0;
        sourceFilter=owner;
        sourceLabel=name;
        orgOnly=false;
        filters(sourceRow());
    }
    private void chooseSource(){
        begin(Page.SOURCE_FILTER,getString(R.string.iptv_providers),getString(R.string.iptv_filters));
        work(()->IptvProviders.list(this),items->{
            rows.item(getString(R.string.iptv_all),"",0,sourceFilter.isEmpty()?R.drawable.soft_check:0,()->selectSource("",""));
            int focus=0;
            for(IptvProviders.Entry item:items)if(item.enabled){
                boolean match=item.id.equals(sourceFilter);
                if(match)focus=rows.getCount();
                rows.item(item.name,String.valueOf(item.channels),R.drawable.soft_source,match?R.drawable.soft_check:0,()->selectSource(item.id,item.name));
            }
            back();
            show(focus);
        },R.string.iptv_read_error);
    }
    private void facets(boolean countries) {
        choosingCountry=countries;
        String region=country,current=countries?region:group,owner=sourceFilter;
        Locale locale=getResources().getConfiguration().getLocales().get(0);
        begin(Page.FACETS,getString(countries?R.string.iptv_country:R.string.iptv_category),"");
        work(()->{
            List<String> options=new ArrayList<>(IptvStore.facets(this,countries,region,owner));
            boolean unknown=options.remove("");
            if (countries) {
                String preferred="ru".equals(locale.getLanguage())?"RU":locale.getCountry();
                boolean pinned=options.remove(preferred);
                Map<String,String> labels=new HashMap<>();
                for (String code:options) labels.put(code,new Locale("",code).getDisplayCountry(locale));
                Collator collator=Collator.getInstance(locale);
                options.sort((a,b)->collator.compare(labels.get(a),labels.get(b)));
                if (pinned) options.add(0,preferred);
            }
            if (unknown) options.add("");
            return options;
        },items->{
            int focus=0;
            for (int i=-1;i<items.size();i++) {
                String value=i<0?"":items.get(i).isEmpty()?"?":items.get(i);
                boolean active=current.equals(value);
                if (active) focus=rows.getCount();
                rows.item(facetName(value,countries),"",0,active?R.drawable.soft_check:0,()->{
                    if (!active) {
                        selected=0;
                        if (countries) { country=value; group=""; }
                        else group=value;
                    }
                    filters(countries?1:2);
                });
            }
            back();
            facetSearch(focus,countries,items);
            show(focus);
        },R.string.iptv_read_error);
    }

    private void facetSearch(int active,boolean countries,List<String> values) {
        TextView clear=button("",()->{
            field.requestFocusFromTouch();
            field.setText("");
        });
        ServiceUi.icon(clear,R.drawable.quick_close,SoftLight.SOFT,20);
        clear.setCompoundDrawablePadding(0);
        clear.setPadding(dp(16),0,dp(16),0);
        clear.setContentDescription(getString(R.string.iptv_clear_search));
        clear.setVisibility(View.GONE);
        clear.setMinWidth(dp(52));
        EditText search=editor(getString(countries?R.string.iptv_country_search:R.string.iptv_category_search),clear);
        int emptyHint=countries?R.string.iptv_no_countries:R.string.iptv_no_categories;
        List<Entry> options=new ArrayList<>(rows.items);
        // The unfiltered list wraps the selectable values between All and Back.
        String[] keys=new String[values.size()];
        for (int i=0;i<keys.length;i++) keys[i]=options.get(i+1).name.toLowerCase(Locale.ROOT);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (field!=search) return;
                String needle=s.toString().trim().toLowerCase(Locale.ROOT);
                clear.setVisibility(s.length()==0?View.GONE:View.VISIBLE);
                rows.clear();
                if (needle.isEmpty()) rows.items.addAll(options);
                else for (int i=0;i<keys.length;i++) {
                    if (keys[i].contains(needle) || (countries && values.get(i).equalsIgnoreCase(needle)))
                        rows.add(options.get(i+1));
                }
                hint.setText(rows.getCount()==0?getString(emptyHint):"");
                rows.notifyDataSetChanged();
                if (rows.getCount()>0) list.setSelection(needle.isEmpty()?active:0);
            }
        });
    }

    private String favoritesCount() {
        java.text.NumberFormat numbers=java.text.NumberFormat.getIntegerInstance(getResources().getConfiguration().getLocales().get(0));
        return getString(R.string.iptv_favorites_count,numbers.format(stars.size()),numbers.format(data.count));
    }

    private void updateCount() {
        heading.setText(guideOnly?R.string.iptv_has_guide:orgOnly?R.string.iptv_org_only:favoritesOnly?R.string.iptv_favorites:R.string.soft_channels);
        countLabel.setText(orgOnly || guideOnly?java.text.NumberFormat.getIntegerInstance(
                getResources().getConfiguration().getLocales().get(0)).format(total):favoritesCount());
        countLabel.setVisibility(View.VISIBLE);
    }

    private IptvFolderEditor folderEditor;
    private IptvFolderEditor makeEditor(String id,String label){
        return folderEditor=new IptvFolderEditor(this,new IptvFolderEditor.Host(){
            public void begin(String title,String description){
                IptvSettingsActivity.this.begin(Page.FOLDERS,title,description);
            }
            public void row(String name,String badge,Runnable action){rows.add(name,badge,action);}
            public void row(String name,String value,int icon,int marker,Runnable action){
                rows.add(new Entry(name,value,null,action,"",icon,marker));
            }
            public void row(int title,String badge,Runnable action){rows.add(title,badge,action);}
            public void show(int at){IptvSettingsActivity.this.show(at);}
            public EditText editor(){
                EditText name=IptvSettingsActivity.this.editor(getString(R.string.iptv_folder_name),null);
                name.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
                name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(64)});
                return name;
            }
            public <T> void request(IptvFolderEditor.Job<T> job,Consumer<T> success,int failure){
                work(()->job.run(),success,failure);
            }
            public void adopted(IptvStore.Snapshot snapshot){adopt(snapshot);}
        },id,label,()->{
            folderEditor=null;
            if(id==null)home();else channels();
        });
    }

    private void openFolders(Entry item){
        makeEditor(item==null?null:item.id,item==null?getString(R.string.iptv_folder_hint):item.name).open();
    }

    private void toggle(String id) {
        for(int i=0;i<rows.getCount();i++) {
            if(id.equals(rows.getItem(i).id)){selected=offset+i;break;}
        }
        if(stars.contains(id)){
            String label=rows.getCount()==0?getString(R.string.iptv_favorites):
                    rows.getItem(Math.max(0,Math.min(rows.getCount()-1,selected-offset))).name;
            work(()->IptvFolders.memberships(this,id),count->{
                if(count==0)toggleConfirmed(id);
                else if(leaveAfterStar){leaveAfterStar=false;home();}
                else makeEditor(id,label).confirmUnstar(count);
            },R.string.iptv_read_error);
        }else toggleConfirmed(id);
    }

    private void toggleConfirmed(String id){
        work(()->IptvStore.toggle(this,id),value->{
            adopt(value);
            if(leaveAfterStar) {
                leaveAfterStar=false;
                home();
                return;
            }
            updateCount();
            if (favoritesOnly && pageRequest==null) loadPage(selected,true);
            else rows.notifyDataSetChanged();
        },R.string.ui_cannot_save_settings);
    }

    private void storage(File returning) {
        begin(Page.STORAGE,sourceName(),formats());
        work(()->IptvFiles.roots(this),roots->{
            int focus=0;
            if (picker(Intent.ACTION_OPEN_DOCUMENT)!=null || picker(Intent.ACTION_GET_CONTENT)!=null)
                rows.item(getString(R.string.ui_choose_file)+" · Android","",R.drawable.soft_folder,R.drawable.soft_next,this::openPicker);
            for (Map.Entry<File,String> item:roots.entrySet()) {
                File file=item.getKey();
                if (file.equals(returning)) focus=rows.getCount();
                rows.item(item.getValue(),"",R.drawable.soft_folder,R.drawable.soft_next,()->openRoot(file));
            }
            rows.item(getString(R.string.ui_refresh_list)+" · USB","",R.drawable.soft_refresh,0,()->storage(null));
            back();
            show(focus);
        },R.string.iptv_storage_error);
    }

    private Intent picker(String action) {
        Intent intent=new Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return intent.resolveActivity(getPackageManager())!=null?intent:null;
    }

    private void openPicker() {
        for (String action:new String[]{Intent.ACTION_OPEN_DOCUMENT,Intent.ACTION_GET_CONTENT}) {
            try {
                Intent intent=picker(action);
                if (intent==null) continue;
                startActivityForResult(intent,guide?PICK_GUIDE:PICK_CHANNELS);
                return;
            } catch (ActivityNotFoundException | SecurityException ignored) {
                // Some TV firmwares advertise a disabled or private picker.
            }
        }
        problem(R.string.ui_no_file_picker_installed);
    }

    @Override protected void onActivityResult(int request,int result,Intent intent) {
        super.onActivityResult(request,result,intent);
        if ((request!=PICK_CHANNELS && request!=PICK_GUIDE) || result!=RESULT_OK) return;
        Uri uri=intent==null?null:intent.getData();
        if (uri==null || !"content".equals(uri.getScheme())) {
            problem(R.string.iptv_import_error);
            return;
        }
        boolean epg=request==PICK_GUIDE;
        guide=epg;
        document(epg,()->getContentResolver().openInputStream(uri),false);
    }

    private void openRoot(File file) {
        root=file;
        if (Build.VERSION.SDK_INT<=32 && checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                !=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE},READ_FILES);
        } else files(root,null);
    }

    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        if (code!=READ_FILES || root==null || isFinishing() || isDestroyed()) return;
        if (results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED) files(root,null);
        else problem(R.string.ui_allow_tv_file_access_to);
    }

    private void files(File directory,File returning) {
        folder=directory;
        boolean epg=guide;
        File selectedRoot=root;
        begin(Page.FILES,sourceName(),formats());
        work(()->IptvFiles.list(selectedRoot,directory,epg),items->{
            int focus=0;
            if (items.isEmpty()) hint.setText(R.string.ui_no_supported_files_here);
            for (IptvFiles.Item item:items) {
                if (item.file.equals(returning)) focus=rows.getCount();
                rows.item(item.file.getName(),"",item.folder?R.drawable.soft_folder:R.drawable.soft_file,
                        item.folder?R.drawable.soft_next:0,()->{
                    if (item.folder) files(item.file,null);
                    else document(epg,()->IptvFiles.open(selectedRoot,item.file,epg),false);
                });
            }
            back();
            show(focus);
        },R.string.iptv_storage_error);
    }

    private void cancelWork() {
        ++operation;
        pending.cancel(true);
        busy=false;
    }

    @Override public void onBackPressed() {
        if(importProgress!=null){
            if(!importProgress.cancel())return;
            cancelWork();
            finishProgress();
            pendingPartial=null;
            home();
            hint.setText(R.string.ui_download_canceled);
            return;
        }
        if(failureActions!=null){dismissFailure();return;}
        if(phone!=null && phone.back())return;
        if(page==Page.FOLDERS&&folderEditor!=null){
            if(!busy)folderEditor.back();
            return;
        }
        if (busy) {
            if (page==Page.CHANNELS) {
                // A Back press immediately after OK must not cancel the pending star write.
                leaveAfterStar=true;
                return;
            }
            if (page==Page.REMOVE || page==Page.DELETE_HLS) return;
            cancelWork();
        }
        switch (page) {
            case PROVIDER_INPUT:
            case PROVIDER_CONFIRM:
                if(managed==null)addProvider();else provider(managed);
                break;
            case PROVIDER: providers(managed==null?null:managed.id);break;
            case PROVIDERS: home();break;
            case FOUND: postponeGuide();break;
            case GUIDE_READY: candidates(guideLinks,checkedGuide);break;
            case CANDIDATES:
                if(guideLinks!=null && !guideLinks.owner.isEmpty() && managed!=null)provider(managed);
                else source(true,0);
                break;
            case SHIFT: source(true,0);break;
            case MATCH: channels(); break;
            case PARTIAL: pendingPartial=null;home();break;
            case SUPPLEMENT: source(false,data.ratingsSupported?2:3); break;
            case GUIDE_CONFIRM: source(true,2); break;
            case REPLACE_DROP: source(false,2); break;
            case LOADING_DROP:
                if(data.count>0) source(false,2);
                else home();
                break;
            case CHANNELS:
                if(!openedOrg) rememberSelection();
                home();
                break;
            case SCHEDULE:
            case DELETE_HLS:
            case FILTERS: channels(); break;
            case AVAILABILITY: filters(0); break;
            case SOURCE_FILTER: filters(sourceRow()); break;
            case HLS: url(); break;
            case FACETS: filters(choosingCountry?1:2); break;
            case URL: source(guide,0); break;
            case FILES:
                if (root.equals(folder)) storage(root);
                else files(folder.getParentFile(),folder);
                break;
            case STORAGE:
                if(providerFile){
                    providerFile=false;
                    if(managed==null)addProvider();else provider(managed);
                } else source(guide,1);
                break;
            case HOME: finish(); break;
            default: home(); break;
        }
    }

    private final class Rows extends BaseAdapter {
        private final List<Entry> items=new ArrayList<>();
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int position) {
            // Browsing, star edits and Back remain available while the provider responds.
            return !refreshing || page!=Page.HOME || position==0 || position>=getCount()-2;
        }
        void removeBack() { if(!items.isEmpty())items.remove(items.size()-1); }
        void clear() { items.clear(); }
        void add(Entry item) { items.add(item); }
        void add(String name,String value,Runnable action) { add(new Entry(name,value,null,action)); }
        void item(String name,String value,int icon,int glyph,Runnable action) {
            add(new Entry(name,value,null,action,"",icon,glyph));
        }
        void add(int title,String value,Runnable action) {
            int glyph=title==R.string.iptv_favorites || title==R.string.iptv_playlist || title==R.string.iptv_guide
                    || title==R.string.iptv_folders || title==R.string.iptv_providers ? R.drawable.soft_next:0;
            add(new Entry(getString(title),value,null,action,"",menuIcon(title),glyph));
        }
        void toggle(int title,boolean enabled,Runnable action) {
            add(new Entry(getString(title),onOff(enabled),null,action,"",menuIcon(title),
                    enabled?R.drawable.soft_on:R.drawable.soft_off));
        }
        @Override public int getCount() { return items.size(); }
        @Override public Entry getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position,View convertView,ViewGroup parent) {
            boolean detail=page==Page.HEALTH;
            Row row=convertView==null?new Row(detail):(Row)convertView;
            row.setAlpha(isEnabled(position)?1f:.5f);
            Entry item=items.get(position);
            boolean channel=item.id!=null, favorite=channel && stars.contains(item.id);
            if(row.logo!=null) {
                ((View)row.logo.getParent()).setVisibility(channel?View.VISIBLE:View.GONE);
                if(channel) IptvLogos.bind(row.logo,item.logo);
                else IptvLogos.unbind(row.logo);
            }
            row.star.setVisibility(channel?View.VISIBLE:View.GONE);
            if (channel) {
                row.star.setCompoundDrawablesRelativeWithIntrinsicBounds(
                        favorite?R.drawable.soft_star_on:R.drawable.soft_star,0,0,0);
                row.star.setCompoundDrawableTintList(SoftLight.colors(favorite?GOLD:MUTED,
                        favorite?0xff875500:SoftLight.SUB_INK,SoftLight.SELECTED));
            }
            row.star.setContentDescription(channel?getString(R.string.iptv_quick_favorites)+" · "+onOff(favorite):null);
            if(verticalPhone && page==Page.CHANNELS && channel) {
                row.star.setOnClickListener(v->{
                    if(!busy && pageRequest==null && page==Page.CHANNELS && position<getCount()
                            && getItem(position)==item && isEnabled(position)) IptvSettingsActivity.this.toggle(item.id);
                });
                row.star.setFocusable(false);
            }
            boolean wrap=page==Page.FILES || page==Page.STORAGE || page==Page.SCHEDULE
                    || page==Page.FILTERS || page==Page.FACETS || detail || page==Page.HOME
                    || page==Page.PROVIDERS || page==Page.PROVIDER || page==Page.PROVIDER_CONFIRM
                    || page==Page.SOURCE || page==Page.FOLDERS;
            int lines=wrap?Integer.MAX_VALUE:channel && (verticalPhone || page!=Page.CHANNELS)?4:2;
            row.name.setMaxLines(lines);
            row.value.setMaxLines(lines);
            row.name.setText(item.name);
            row.name.setCompoundDrawablesRelativeWithIntrinsicBounds(item.icon,0,0,0);
            // Keep counts and positions aligned even when only one row has a marker.
            boolean member=item.glyph==R.drawable.soft_check;
            boolean moving=item.glyph==R.drawable.soft_reorder;
            boolean marker=member || moving;
            boolean guided=channel && item.glyph==R.drawable.soft_guide;
            row.value.setCompoundDrawablesRelativeWithIntrinsicBounds(marker?item.glyph:0,0,marker?0:item.glyph,0);
            row.value.setCompoundDrawableTintList(guided || marker || item.glyph==R.drawable.soft_next
                    ?SoftLight.colors(member || guided?SoftLight.MINT:SoftLight.SOFT,SoftLight.INK,SoftLight.SELECTED):null);
            boolean warning=item.icon==R.drawable.soft_trash
                    || item.icon==R.drawable.service_warning && page!=Page.FILTERS;
            boolean live=page==Page.SCHEDULE && item.icon==R.drawable.soft_live;
            boolean good=live || item.icon==R.drawable.soft_check
                    || page==Page.PROVIDERS && item.icon==R.drawable.soft_source;
            boolean backup=detail && item.icon==R.drawable.soft_backup;
            int accent=warning?SoftLight.ERROR:good?SoftLight.MINT:backup?GOLD:SoftLight.SOFT;
            int ink=warning?SoftLight.ERROR_INK:SoftLight.INK;
            row.name.setCompoundDrawableTintList(SoftLight.colors(accent,ink,SoftLight.SELECTED));
            row.name.setTextColor(SoftLight.colors(warning || live?accent:SoftLight.TEXT,ink,SoftLight.SELECTED));
            row.name.setContentDescription(null);
            if(channel && page==Page.CHANNELS)row.signal(item.id);
            boolean toggle=item.glyph==R.drawable.soft_on || item.glyph==R.drawable.soft_off;
            row.value.setText(toggle?"":item.value);
            row.value.setContentDescription(member && page==Page.FOLDERS?getString(R.string.iptv_folder_member_count,item.value)
                    :member?getString(R.string.soft_selected)+(item.value.isEmpty()?"":" · "+item.value)
                    :moving && !item.value.isEmpty()?getString(R.string.ui_move)+" · "+item.value
                    :guided?getString(R.string.iptv_has_guide)+(item.value.isEmpty()?"":" · "+item.value)
                    :toggle?item.value:null);
            row.value.setCompoundDrawablePadding(toggle || item.value.isEmpty()?0:dp(9));
            row.value.setTextColor(SoftLight.colors(page==Page.SCHEDULE && !live?GOLD:
                    detail || live || page==Page.PROVIDERS?accent:SoftLight.SOFT,
                    SoftLight.SUB_INK,SoftLight.SELECTED));
            row.value.setTextSize((page==Page.SCHEDULE?16:14)*TvReadability.scale(IptvSettingsActivity.this));
            row.value.setVisibility(item.value.isEmpty() && item.glyph==0?View.GONE:View.VISIBLE);
            row.name.setGravity(item.name.equals(getString(R.string.ui_back)) && !channel
                    ?Gravity.CENTER:Gravity.START|Gravity.CENTER_VERTICAL);
            return row;
        }
    }

    private static final class Entry {
        final String name,value,id,logo;
        final int icon,glyph;
        final Runnable action;
        Entry(String name,String value,String id,Runnable action) {
            this(name,value,id,action,"");
        }
        Entry(String name,String value,String id,Runnable action,String logo) {
            this(name,value,id,action,logo,0,0);
        }
        Entry(String name,String value,String id,Runnable action,String logo,int icon,int glyph) {
            this.name=name; this.value=value; this.id=id; this.action=action; this.logo=logo;
            this.icon=icon; this.glyph=glyph;
        }
    }

    private static int menuIcon(int title) {
        if(title==R.string.iptv_hide_failed) return R.drawable.service_warning;
        if(title==R.string.iptv_starred_only) return R.drawable.soft_star;
        if(title==R.string.iptv_org_only) return R.drawable.soft_globe;
        if(title==R.string.iptv_favorites) return R.drawable.soft_star;
        if(title==R.string.iptv_playlist) return R.drawable.soft_playlist;
        if(title==R.string.iptv_providers) return R.drawable.soft_source;
        if(title==R.string.iptv_folders) return R.drawable.soft_folder;
        if(title==R.string.iptv_guide || title==R.string.iptv_has_guide) return R.drawable.soft_guide;
        if(title==R.string.ui_cancel) return R.drawable.quick_close;
        if(title==R.string.ui_update) return R.drawable.soft_refresh;
        if(title==R.string.iptv_daily) return R.drawable.soft_clock;
        if(title==R.string.iptv_remove || title==R.string.iptv_epg_clear || title==R.string.ui_delete) return R.drawable.soft_trash;
        if(title==R.string.iptv_check_favorites || title==R.string.iptv_working_only) return R.drawable.soft_check;
        if(title==R.string.iptv_use_backup) return R.drawable.soft_backup;
        return 0;
    }

    private final class Row extends LinearLayout {
        void signal(String id) {
            int state=IptvAvailability.state(id);
            android.graphics.drawable.GradientDrawable dot=new android.graphics.drawable.GradientDrawable();
            dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            dot.setSize(dp(10),dp(10));
            dot.setColor(IptvAvailability.color(state));
            dot.setStroke(dp(1),0xff385065);
            name.setCompoundDrawableTintList(null);
            name.setCompoundDrawablesRelativeWithIntrinsicBounds(dot,null,null,null);
            name.setContentDescription(name.getText()+", "+getContext().getString(IptvAvailability.label(state)));
        }
        final TextView star=label(22,MUTED), name=label(17,Color.WHITE), value=label(14,MUTED);
        final android.widget.ImageView logo;
        Row(boolean detail) {
            super(IptvSettingsActivity.this);
            setOrientation(detail?VERTICAL:HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(page==Page.CHANNELS?44:48));
            if(page==Page.CHANNELS && !verticalPhone){
                // Two-line names must fit a five-channel page at 960 x 540 dp.
                setPadding(dp(15),dp(1),dp(15),dp(1));
                name.setIncludeFontPadding(false);
                value.setIncludeFontPadding(false);
            } else setPadding(dp(15),dp(6),dp(15),dp(6));
            if(verticalPhone && page==Page.CHANNELS) {
                setPadding(dp(5),dp(2),dp(8),dp(2));
                star.setMinimumHeight(dp(48));
                star.setPaddingRelative(dp(10),0,0,0);
                star.setGravity(Gravity.CENTER_VERTICAL);
            }
            setBackground(SoftLight.row(getContext(),SoftLight.SELECTED));
            name.setDuplicateParentStateEnabled(true);
            value.setDuplicateParentStateEnabled(true);
            star.setDuplicateParentStateEnabled(true);
            name.setCompoundDrawablePadding(dp(13));
            SoftLight.type(name,600);
            addView(star,dp(verticalPhone?48:38),-2);
            if(page==Page.CHANNELS) {
                logo=new android.widget.ImageView(IptvSettingsActivity.this);
                logo.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
                logo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                LayoutParams params=new LayoutParams(dp(36),dp(29));
                params.setMarginEnd(dp(8));
                FrameLayout placeholder=new FrameLayout(IptvSettingsActivity.this);
                placeholder.addView(logo,-1,-1);
                addView(placeholder,params);
            } else logo=null;
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            addView(name,detail?new LayoutParams(-1,-2):new LayoutParams(0,-2,1));
            if (!detail) value.setMaxWidth(Math.min(dp(156),panel.getLayoutParams().width/3));
            value.setPaddingRelative(dp(detail?35:8),0,0,0);
            value.setGravity((detail?Gravity.START:Gravity.END)|Gravity.CENTER_VERTICAL);
            value.setFontFeatureSettings("tnum");
            value.setMaxLines(1);
            value.setEllipsize(TextUtils.TruncateAt.END);
            addView(value,-2,-2);
        }
    }

    private TextView label(int size,int color) {
        TextView text=new TextView(this);
        SoftLight.type(text,500);
        text.setTextColor(color);
        text.setTextSize(size*TvReadability.scale(this));
        return text;
    }
    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
}
