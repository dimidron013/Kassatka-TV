package tv.nature.home;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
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
    private static final int MUTED=0xFFCEE0F0, GOLD=0xFFFFDA70;
    // Keep database reads batched while the remote advances one visible screen.
    private static final int BATCH=100;
    private int pageSize;
    private IptvStore.Page batch;
    private boolean enterPending,enterHeld;
    private TextView guideButton;
    private enum Page { HOME, SOURCE, URL, HLS, STORAGE, FILES, CHANNELS, FILTERS, FACETS, REMOVE, HEALTH, REPLACE_DROP, LOADING_DROP, DELETE_HLS, SCHEDULE }
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ExecutorService downloads=Executors.newSingleThreadExecutor();
    private final Set<String> stars=new HashSet<>();
    private final Map<String,String> countryNames=new HashMap<>();
    private IptvStore.Snapshot data;
    private DolphinMark dolphins;
    private TextView heading, hint;
    private LinearLayout refreshStatus;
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
    private boolean paused;
    private IptvStore.Download dropSource=IptvStore::download;
    private LinearLayout searchBar,pager;
    private TextView filterButton,starButton,previousPage,nextPage,range;
    private String query="",country="",group="";
    private boolean availableOnly,favoritesOnly,choosingCountry;
    private int offset,total,selected,queryGeneration;
    private Future<?> pageRequest;
    private LinearLayout previewCard;
    private FrameLayout previewHost;
    private TextView previewTitle,previewInfo;
    private int panelWidth,channelWidth,previewWidth,previewGeneration;
    private IptvPanel preview;
    private String previewId;
    interface PreviewReader { IptvStore.Channel read(String id) throws IOException; }
    private PreviewReader previewReader=id->IptvStore.preview(this,id);
    private ExecutorService checks;
    private int nextCheck,checked,responding,rescued;
    private Function<String,IptvHealth.Result> probe=IptvHealth::check;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        FrameLayout screen=new FrameLayout(this);
        panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundResource(R.drawable.bg_glass_card);
        panel.setPadding(dp(20),dp(18),dp(20),dp(16));
        int width=Math.min(dp(554),getResources().getDisplayMetrics().widthPixels-dp(56));
        FrameLayout.LayoutParams box=new FrameLayout.LayoutParams(width,-1,Gravity.START|Gravity.TOP);
        box.setMargins(dp(28),dp(22),dp(28),dp(22));
        screen.addView(panel,box);
        preparePreview(screen,width);
        LinearLayout header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(header,-1,-2);
        dolphins=new DolphinMark(this);
        LinearLayout.LayoutParams mark=new LinearLayout.LayoutParams(dp(54),dp(54));
        mark.setMarginEnd(dp(12));
        header.addView(dolphins,mark);
        LinearLayout captions=new LinearLayout(this);
        captions.setOrientation(LinearLayout.VERTICAL);
        header.addView(captions,new LinearLayout.LayoutParams(0,-2,1));
        heading=label(28,Color.WHITE);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setMaxLines(1);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        heading.setAutoSizeTextTypeUniformWithConfiguration(18,28,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        captions.addView(heading,-1,-2);
        hint=label(15,MUTED);
        hint.setMaxLines(3);
        hint.setPadding(0,dp(4),0,dp(12));
        captions.addView(hint,-1,-2);
        refreshStatus=new LinearLayout(this);
        refreshStatus.setGravity(Gravity.CENTER_VERTICAL);
        refreshStatus.setVisibility(View.GONE);
        refreshStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        refreshStatus.setPadding(0,0,0,dp(8));
        refreshStatus.addView(new ProgressBar(this,null,android.R.attr.progressBarStyleSmall),dp(24),dp(24));
        TextView message=label(16,GOLD);
        message.setTypeface(Typeface.DEFAULT_BOLD);
        message.setText(R.string.iptv_refreshing);
        message.setPaddingRelative(dp(8),0,0,0);
        refreshStatus.addView(message,-1,-2);
        captions.addView(refreshStatus,-1,-2);
        int height=getResources().getConfiguration().screenHeightDp;
        pageSize=height>=530?5:height>=470?4:2;
        list=new ListView(this);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setDivider(new ColorDrawable(Color.TRANSPARENT));
        list.setDividerHeight(dp(6));
        list.setVerticalScrollBarEnabled(true);
        list.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list.setOnFocusChangeListener((v,focused)->updatePreview());
        list.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent,View view,int position,long id) {
                updatePreview();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { stopPreview(); }
        });
        list.setOnItemClickListener((parent,v,position,id)->{
            if ((!busy || page==Page.LOADING_DROP) && pageRequest==null && position>=0 && position<rows.getCount()
                    && rows.isEnabled(position)) {
                if (page==Page.HOME) homeIndex=position;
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
        setContentView(screen);
        begin(Page.HOME,"IPTV","");
        if (state!=null) guide=state.getBoolean("guide");
        work(()->IptvStore.firstVisit(this,state==null),initial->{
            adopt(initial.first);
            if(initial.second && !paused) loadDropTv();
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
    }

    @Override protected void onPause() {
        dolphins.setSwimming(false);
        if (checks!=null) home();
        paused=true;
        stopPreview();
        if (page==Page.LOADING_DROP) onBackPressed();
        super.onPause();
    }

    @Override protected void onDestroy() {
        ++operation;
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
        if (page!=Page.CHANNELS && page!=Page.LOADING_DROP) hint.setText(R.string.ui_downloading);
        pending=worker.submit(()->{
            T value;
            try { value=job.run(()->token!=operation); }
            catch (IOException | RuntimeException error) {
                // Storage providers and network errors can include private paths or access tokens.
                runOnUiThread(()->{
                    if (token!=operation || isFinishing() || isDestroyed()) return;
                    busy=false;
                    if(page==Page.LOADING_DROP) home();
                    if(leaveAfterStar && page==Page.CHANNELS) {
                        leaveAfterStar=false;
                        home();
                    }
                    hint.setText(failure);
                    if (list.getAdapter()==null) {
                        rows.clear();
                        back();
                        show(0);
                    }
                });
                return;
            }
            runOnUiThread(()->{
                if (isFinishing() || isDestroyed()) return;
                if (token!=operation) {
                    // Back can arrive between SQLite commit and delivery of this result.
                    // Refresh only the cancelled operation, never supersede a newer job.
                    if (lateCommit!=null && token+1==operation) lateCommit.accept(value);
                    return;
                }
                busy=false;
                hint.setText(previous);
                success.accept(value);
            });
        });
    }

    private void adopt(IptvStore.Snapshot snapshot) {
        data=snapshot;
        stars.clear();
        for (IptvStore.Channel c:data.favorites) stars.add(c.id);
    }

    private void begin(Page next,String title,String description) {
        cancelPage();
        cancelChecks();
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
        heading.setText(title);
        hint.setLines(next==Page.CHANNELS?2:1);
        hint.setMaxLines(next==Page.CHANNELS?2:3);
        hint.setText(description);
        hint.setVisibility(next==Page.HOME && refreshing?View.GONE:View.VISIBLE);
        list.setAdapter(null);
        rows.clear();
        if (page!=null && next!=page) TvMotion.slide(list,next.ordinal()<page.ordinal());
        page=next;
        int width=page==Page.CHANNELS?channelWidth:panelWidth;
        if(panel.getLayoutParams().width!=width) {
            panel.getLayoutParams().width=width;
            panel.requestLayout();
        }
    }

    private void show(int selection) {
        list.setAdapter(rows);
        list.requestFocusFromTouch();
        list.setSelection(Math.max(0,Math.min(rows.getCount()-1,selection)));
    }

    private void back() { rows.add(getString(R.string.ui_back),"",this::onBackPressed); }

    private void home() {
        boolean empty=data.count==0;
        begin(Page.HOME,"IPTV",getString(empty?R.string.iptv_intro:
                stars.isEmpty()?R.string.iptv_mark_hint:R.string.iptv_shelf_hint));
        if (empty) dropTvRow(this::loadDropTv);
        else rows.add(getString(R.string.iptv_favorites),stars.size()+" / "+data.count,this::channels);
        rows.add(getString(R.string.iptv_playlist),empty?"+":String.valueOf(data.count),()->source(false,0));
        if (empty) {
            rows.add(getString(R.string.iptv_demo),"★",()->work(()->IptvStore.importDemo(this),value->{
                adopt(value);
                homeIndex=0;
                home();
            },R.string.iptv_import_error));
        } else {
            rows.add(getString(R.string.iptv_guide),data.hasGuide?"✓":"+",()->source(true,0));
            if (data.canRefresh) {
                rows.add(getString(R.string.ui_update),"↻",this::refresh);
                boolean enable=!data.autoRefresh;
                rows.add(getString(R.string.iptv_daily),onOff(data.autoRefresh),()->
                        work(()->IptvStore.autoRefresh(this,enable),value->{
                            adopt(value);
                            home();
                        },R.string.ui_cannot_save_settings));
            }
            rows.add(getString(R.string.iptv_remove),"",this::confirm);
            if (!data.favorites.isEmpty())
                rows.add(getString(R.string.iptv_check_favorites),"→",this::health);
            boolean fallback=IptvFallback.enabled(this);
            rows.add(getString(R.string.iptv_use_backup),onOff(fallback),()->{
                IptvFallback.setEnabled(this,!fallback);
                home();
            });
            if (fallback && data.ratingsSupported) addRatings();
        }
        back();
        show(homeIndex);
    }

    private void refresh() {
        if(refreshing) return;
        refreshing=true;
        hint.setVisibility(View.GONE);
        refreshStatus.setVisibility(View.VISIBLE);
        rows.notifyDataSetChanged();
        // Otherwise ListView selects Back when the focused update row becomes disabled.
        list.setSelectionFromTop(0,0);
        downloads.execute(()->{
            try { IptvStore.refresh(this,dropSource); }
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
        int message=latest==null?R.string.iptv_refresh_error:R.string.iptv_updated;
        if(latest!=null) adopt(latest);
        if(page==Page.HOME) {
            int position=list.getSelectedItemPosition();
            if(position>=0) homeIndex=position;
            home();
            hint.setText(message);
        } else {
            if(!paused) Toast.makeText(this,message,Toast.LENGTH_SHORT).show();
            if(latest!=null && page==Page.CHANNELS) {
                if(pageRequest==null) rememberSelection();
                loadPage(selected,list.hasFocus());
            }
        }
    }

    private String ratingsStatus(boolean enabled) {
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
        for (IptvStore.Channel channel:favorites) rows.add(channel.name,"…",null);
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
                String status=primary.text(this);
                if (last.reason==0) {
                    responding++;
                    if (IptvFallback.enabled(this)) IptvFallback.remember(channel,source,revision);
                }
                if (count>0) {
                    status+="  ·  "+getString(R.string.iptv_sources_count,count);
                    if (primary.reason!=0) {
                        if (last.reason==0) rescued++;
                        status+="  →  "+last.text(this);
                    }
                } else if (primary.reason!=0) {
                    status+="  ·  "+getString(R.string.iptv_no_backups);
                }
                rows.items.set(index,new Entry(channel.name,status,null,null));
                int total=data.favorites.size();
                if (++checked==total) {
                    pool.shutdown();
                    checks=null;
                    heading.setText(R.string.iptv_favorites);
                    hint.setText(getString(R.string.iptv_check_summary,responding,total,rescued));
                    rows.items.add(total,new Entry(getString(R.string.iptv_check_again),"↻",null,this::health));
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
        rows.add(getString(R.string.ui_cancel),"",this::home);
        rows.add(getString(R.string.ui_delete),"",()->work(()->{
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
        rows.add(getString(R.string.ui_cancel),"",this::onBackPressed);
        rows.add(getString(R.string.iptv_drop_replace),getString(R.string.iptv_drop_provider),this::loadDropTv);
        show(0);
    }

    private void loadDropTv() {
        guide=false;
        boolean replace=data.count>0;
        begin(Page.LOADING_DROP,getString(R.string.iptv_drop_name),getString(R.string.iptv_drop_loading));
        rows.add(getString(R.string.ui_cancel),"",this::onBackPressed);
        if(!replace) rows.add(getString(R.string.iptv_playlist),"→",()->{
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
        begin(Page.SOURCE,sourceName(),replacing?getString(guide?R.string.iptv_replace:R.string.iptv_hls_replace):formats());
        rows.add(getString(R.string.ui_add_from_url),"→",this::url);
        rows.add(getString(R.string.ui_choose_file)+" · USB","→",()->storage(null));
        if(!guide && replacing && !data.ratingsSupported) dropTvRow(this::confirmDropTv);
        back();
        show(focus);
    }

    private String formats() { return guide?"XMLTV · .xml, .xmltv, .xml.gz, .xmltv.gz":"M3U · .m3u, .m3u8"; }

    private EditText editor(String placeholder,TextView trailingButton) {
        boolean url=trailingButton==null;
        EditText input=new EditText(this);
        input.setSingleLine(true);
        input.setHint(placeholder);
        input.setHintTextColor(MUTED);
        input.setTextColor(Color.WHITE);
        input.setBackgroundResource(R.drawable.selector_timer_item);
        input.setTextSize(17);
        input.setPadding(dp(14),0,dp(14),0);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                |(url?InputType.TYPE_TEXT_VARIATION_URI:InputType.TYPE_TEXT_VARIATION_NORMAL));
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
        rows.add(getString(R.string.ui_download_and_add),"↓",()->{
            String address=input.getText().toString().trim();
            if (IptvParser.url(address)==null) {
                input.setText("");
                hint.setText(address.isEmpty()?R.string.ui_enter_file_url:R.string.iptv_import_error);
                input.requestFocus();
                return;
            }
            hideKeyboard();
            input.setText("");
            boolean epg=guide;
            work(()->IptvStore.importUrl(this,epg,address,dropSource),value->{
                if(value==null) nameHls(address);
                else imported(value);
            },R.string.iptv_import_error);
        });
        back();
        show(0);
        input.requestFocusFromTouch();
    }

    private void nameHls(String address) {
        begin(Page.HLS,getString(R.string.iptv_hls_title),getString(R.string.iptv_hls_hint));
        EditText name=editor(getString(R.string.iptv_hls_name),null);
        name.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
        name.setText(R.string.iptv_hls_default);
        name.selectAll();
        rows.add(getString(R.string.iptv_hls_add),"★",()->{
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
        rows.add(getString(R.string.ui_cancel),"",this::channels);
        rows.add(getString(R.string.ui_delete),"",()->work(()->IptvStore.removeHls(this,channel.id),value->{
            adopt(value);
            if(value.count==0) {
                resetChannels();
                home();
            } else channels();
        },R.string.ui_cannot_save_settings));
        show(0);
    }

    private IptvStore.Snapshot importDocument(boolean epg,InputStream input) throws IOException {
        if(epg) return IptvStore.importFile(this,true,input);
        java.io.BufferedInputStream buffered=new java.io.BufferedInputStream(input);
        if(IptvHealth.singleChannel(buffered,"")) return null;
        return IptvStore.importFile(this,false,buffered);
    }

    private void imported(IptvStore.Snapshot snapshot) {
        if(snapshot==null) {
            hint.setText(R.string.iptv_hls_file_hint);
            return;
        }
        adopt(snapshot);
        homeIndex=guide?2:0;
        if (!guide) {
            resetChannels();
            channels();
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
        view.setBackgroundResource(R.drawable.selector_timer_item);
        view.setFocusable(true);
        view.setOnClickListener(v->{ if (!busy) action.run(); });
        return view;
    }

    private void resetChannels() {
        query="";
        resetFilters();
    }

    private void resetFilters() {
        selected=0;
        country=group="";
        availableOnly=favoritesOnly=false;
    }

    private void channels() {
        begin(Page.CHANNELS,getString(R.string.iptv_favorites),getString(R.string.iptv_keys));
        filterButton=button(getString(R.string.iptv_filters),this::openFilters);
        filterButton.setMaxWidth(dp(156));
        EditText search=editor(getString(R.string.iptv_search),filterButton);
        starButton=button(getString(favoritesOnly?R.string.iptv_all:R.string.iptv_quick_favorites),()->{
            boolean showStars=!favoritesOnly;
            resetChannels();
            favoritesOnly=showStars;
            channels();
        });
        starButton.setContentDescription(getString(favoritesOnly?R.string.iptv_all:R.string.iptv_starred_only));
        starButton.setTextColor(favoritesOnly?Color.WHITE:GOLD);
        starButton.setMaxWidth(dp(156));
        starButton.setPadding(dp(9),0,dp(9),0);
        if(channelWidth<dp(450) && !favoritesOnly) starButton.setText("★");
        LinearLayout.LayoutParams shortcut=new LinearLayout.LayoutParams(-2,-1);
        shortcut.setMarginStart(dp(8));
        searchBar.addView(starButton,1,shortcut);
        search.setText(query);
        search.setSelection(query.length());
        int filters=(country.isEmpty()?0:1)+(group.isEmpty()?0:1)+(availableOnly?1:0)+(favoritesOnly?1:0);
        if (filters>0) filterButton.setText(getString(R.string.iptv_active_filters,getString(R.string.iptv_filters),filters));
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
        range.setSingleLine();
        range.setAutoSizeTextTypeUniformWithConfiguration(10,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        for(TextView jump:new TextView[]{previousPage,nextPage}) jump.setPadding(0,0,0,0);
        pager.addView(previousPage,dp(56),-1);
        pager.addView(range,new LinearLayout.LayoutParams(0,-1,1));
        pager.addView(nextPage,dp(56),-1);
        guideButton=button(getString(R.string.iptv_programs),this::openSchedule);
        guideButton.setPadding(dp(6),0,dp(6),0);
        guideButton.setAutoSizeTextTypeUniformWithConfiguration(11,17,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        LinearLayout.LayoutParams guideParams=new LinearLayout.LayoutParams(Math.min(dp(132),channelWidth/4),-1);
        guideParams.setMarginStart(dp(6));
        pager.addView(guideButton,guideParams);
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
        for(View footer:new View[]{previousPage,nextPage,guideButton})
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

    private void holdChannel(int position) {
        selected=offset+position;
        Entry channel=rows.getItem(position);
        if(channel.id.startsWith("hls:")) deleteHls(channel);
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
            if(!busy) turn(key==KeyEvent.KEYCODE_DPAD_LEFT?-pageSize:pageSize);
            return true;
        }
        int pos=Math.max(0,list.getSelectedItemPosition());
        int dest=pos+(up?-1:1);
        if(dest>=0 && dest<rows.getCount()) {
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
        begin(Page.SCHEDULE,getString(R.string.iptv_programs),entry.name);
        work(()->IptvStore.preview(this,entry.id),this::showSchedule,R.string.iptv_read_error);
    }

    private void showSchedule(IptvStore.Channel channel) {
        long now=System.currentTimeMillis();
        Locale locale=getResources().getConfiguration().getLocales().get(0);
        java.text.SimpleDateFormat clock=new java.text.SimpleDateFormat("HH:mm",locale);
        java.text.SimpleDateFormat day=new java.text.SimpleDateFormat("EEE, d MMM",locale);
        String today=day.format(new java.util.Date(now));
        if(channel!=null) {
            heading.setText(channel.name);
            hint.setText(getString(R.string.ui_toggle_caption,getString(R.string.iptv_programs),today));
            for(IptvStore.Program program:channel.upcoming(now)) {
                java.util.Date start=new java.util.Date(program.start);
                String date=day.format(start);
                String title=(date.equals(today)?"":date+"  ·  ")+program.title;
                String time=clock.format(start)+" – "+clock.format(new java.util.Date(program.end));
                if(program.start<=now) title=getString(R.string.iptv_guide_now)+"  ·  "+program.title;
                rows.add(title,time,null);
            }
        }
        if(rows.getCount()==0) {
            hint.setText(data.hasGuide?R.string.iptv_no_shows:R.string.iptv_add_guide);
            rows.add(getString(R.string.iptv_guide),"→",()->source(true,0));
        }
        show(0);
    }

    private void preparePreview(FrameLayout screen,int width) {
        panelWidth=channelWidth=width;
        int available=getResources().getDisplayMetrics().widthPixels-dp(72);
        if(available<dp(540)) return;
        channelWidth=Math.min(width,Math.max(dp(340),available*63/100));
        previewWidth=Math.min(dp(456),available-channelWidth)-dp(24);
        previewCard=new LinearLayout(this);
        previewCard.setOrientation(LinearLayout.VERTICAL);
        previewCard.setBackgroundResource(R.drawable.bg_glass_card);
        previewCard.setPadding(dp(12),dp(12),dp(12),dp(12));
        previewCard.setVisibility(View.GONE);
        previewHost=new FrameLayout(this);
        previewCard.addView(previewHost,previewWidth,previewWidth*9/16);
        previewTitle=label(19,Color.WHITE);
        previewTitle.setTypeface(Typeface.DEFAULT_BOLD);
        previewTitle.setPadding(0,dp(9),0,dp(3));
        previewTitle.setSingleLine();
        previewTitle.setEllipsize(TextUtils.TruncateAt.END);
        previewCard.addView(previewTitle,-1,-2);
        previewInfo=label(15,MUTED);
        previewInfo.setMaxLines(2);
        previewInfo.setEllipsize(TextUtils.TruncateAt.END);
        previewCard.addView(previewInfo,-1,-2);
        FrameLayout.LayoutParams box=new FrameLayout.LayoutParams(-2,-2,Gravity.END|Gravity.CENTER_VERTICAL);
        box.setMarginEnd(dp(28));
        screen.addView(previewCard,box);
    }

    private void stopPreview() {
        list.removeCallbacks(loadPreview);
        list.removeCallbacks(retryPreview);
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
        if(paused || page!=Page.CHANNELS || pageRequest!=null || previewCard==null ||
                !list.hasFocus() || pos<0 || pos>=rows.getCount()) return null;
        return rows.getItem(pos);
    }

    private void updatePreview() {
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
        previewTitle.setText(channel.name);
        IptvStore.Program program=channel.current(System.currentTimeMillis());
        String mute=getString(R.string.ui_muted);
        previewInfo.setText(program==null?mute:TextUtils.join(" · ",new String[]{mute,program.title}));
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
        previewHost.addView(preview,-1,-1);
        previewHost.setVisibility(View.VISIBLE);
        previewCard.setVisibility(View.VISIBLE);
        preview.start();
    }

    // Keep searches cancellable independently from star writes queued on the same worker.
    private void cancelPage() {
        stopPreview();
        ++queryGeneration;
        if (pageRequest!=null) pageRequest.cancel(true);
        pageRequest=null;
    }

    private void loadPage(int target,boolean focus) {
        cancelPage();
        int generation=queryGeneration;
        String text=query.trim(),region=country,category=group;
        boolean available=availableOnly,favorites=favoritesOnly;
        pageRequest=worker.submit(()->{
            IptvStore.Page result;
            try {
                result=IptvStore.page(this,text,region,category,available,favorites,
                        target/BATCH*BATCH,BATCH);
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
            rows.add(new Entry(channel.unavailable?"⚠ "+channel.name:channel.name,subtitle,id,()->toggle(id)));
        }
        updateCount();
        hint.setText(result==null?R.string.iptv_read_error:total==0?R.string.iptv_no_matches:R.string.iptv_keys);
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
        if (position<0) position=list.getFirstVisiblePosition();
        selected=offset+Math.max(0,position);
    }

    private void openFilters() {
        if (busy) return;
        rememberSelection();
        filters(0);
    }

    private void filters(int focus) {
        begin(Page.FILTERS,getString(R.string.iptv_filters),getString(R.string.iptv_failed_hint));
        rows.add(getString(R.string.iptv_country),facetName(country,true),()->facets(true));
        rows.add(getString(R.string.iptv_category),facetName(group,false),()->facets(false));
        rows.add(getString(R.string.iptv_hide_failed),onOff(availableOnly),()->{
            selected=0;
            availableOnly=!availableOnly;
            filters(2);
        });
        rows.add(getString(R.string.iptv_starred_only),onOff(favoritesOnly),()->{
            selected=0;
            favoritesOnly=!favoritesOnly;
            filters(3);
        });
        rows.add(getString(R.string.iptv_reset),"↺",()->{ resetFilters(); filters(0); });
        rows.add(getString(R.string.ui_apply),"",this::channels);
        show(focus);
    }

    private void facets(boolean countries) {
        choosingCountry=countries;
        String region=country,current=countries?region:group;
        Locale locale=getResources().getConfiguration().getLocales().get(0);
        begin(Page.FACETS,getString(countries?R.string.iptv_country:R.string.iptv_category),"");
        work(()->{
            List<String> options=new ArrayList<>(IptvStore.facets(this,countries,region));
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
                rows.add(facetName(value,countries),active?"✓":"",()->{
                    if (!active) {
                        selected=0;
                        if (countries) { country=value; group=""; }
                        else group=value;
                    }
                    filters(countries?0:1);
                });
            }
            back();
            facetSearch(focus,countries,items);
            show(focus);
        },R.string.iptv_read_error);
    }

    private void facetSearch(int active,boolean countries,List<String> values) {
        TextView clear=button("×",()->{
            field.requestFocusFromTouch();
            field.setText("");
        });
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

    private void updateCount() {
        heading.setText(getString(R.string.iptv_favorites_count,getString(R.string.iptv_favorites),stars.size(),data.count));
    }

    private void toggle(String id) {
        rememberSelection();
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
                rows.add(getString(R.string.ui_choose_file)+" · Android","→",this::openPicker);
            for (Map.Entry<File,String> item:roots.entrySet()) {
                File file=item.getKey();
                if (file.equals(returning)) focus=rows.getCount();
                rows.add(item.getValue(),"→",()->openRoot(file));
            }
            rows.add(getString(R.string.ui_refresh_list)+" · USB","↻",()->storage(null));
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
        hint.setText(R.string.ui_no_file_picker_installed);
    }

    @Override protected void onActivityResult(int request,int result,Intent intent) {
        super.onActivityResult(request,result,intent);
        if ((request!=PICK_CHANNELS && request!=PICK_GUIDE) || result!=RESULT_OK) return;
        Uri uri=intent==null?null:intent.getData();
        if (uri==null || !"content".equals(uri.getScheme())) {
            hint.setText(R.string.iptv_import_error);
            return;
        }
        boolean epg=request==PICK_GUIDE;
        guide=epg;
        work(()->{
            try (InputStream input=getContentResolver().openInputStream(uri)) {
                if (input==null) throw new IOException("No content");
                return importDocument(epg,input);
            }
        },this::imported,R.string.iptv_import_error);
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
        else hint.setText(R.string.ui_allow_tv_file_access_to);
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
                rows.add(item.file.getName(),item.folder?"→":"",()->{
                    if (item.folder) files(item.file,null);
                    else work(()->{
                        try (InputStream input=IptvFiles.open(selectedRoot,item.file,epg)) {
                            return importDocument(epg,input);
                        }
                    },this::imported,R.string.iptv_import_error);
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
            case REPLACE_DROP: source(false,2); break;
            case LOADING_DROP:
                if(data.count>0) source(false,2);
                else home();
                break;
            case CHANNELS: rememberSelection(); home(); break;
            case SCHEDULE:
            case DELETE_HLS:
            case FILTERS: channels(); break;
            case HLS: url(); break;
            case FACETS: filters(choosingCountry?0:1); break;
            case URL: source(guide,0); break;
            case FILES:
                if (root.equals(folder)) storage(root);
                else files(folder.getParentFile(),folder);
                break;
            case STORAGE: source(guide,1); break;
            case HOME: finish(); break;
            default: home(); break;
        }
    }

    private final class Rows extends BaseAdapter {
        private final List<Entry> items=new ArrayList<>();
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int position) {
            // Browsing, star edits and Back remain available while the provider responds.
            return !refreshing || page!=Page.HOME || position==0 || position==getCount()-1;
        }
        void clear() { items.clear(); }
        void add(Entry item) { items.add(item); }
        void add(String name,String value,Runnable action) { add(new Entry(name,value,null,action)); }
        @Override public int getCount() { return items.size(); }
        @Override public Entry getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position,View convertView,ViewGroup parent) {
            boolean detail=page==Page.HEALTH;
            Row row=convertView==null?new Row(detail):(Row)convertView;
            row.setAlpha(isEnabled(position)?1f:.5f);
            Entry item=items.get(position);
            boolean channel=item.id!=null, favorite=channel && stars.contains(item.id);
            row.star.setVisibility(channel?View.VISIBLE:View.GONE);
            row.star.setText(favorite?"★":"☆");
            row.star.setTextColor(favorite?GOLD:MUTED);
            boolean filter=page==Page.FILTERS || page==Page.FACETS || detail || page==Page.HOME;
            row.name.setMaxLines(filter?Integer.MAX_VALUE:channel?1:2);
            row.value.setMaxLines(filter?Integer.MAX_VALUE:1);
            row.name.setText(item.name);
            row.value.setText(item.value);
            if(page==Page.SCHEDULE) {
                row.value.setTextColor(GOLD);
                row.value.setTextSize(16);
            }
            row.value.setVisibility(item.value.isEmpty()?View.GONE:View.VISIBLE);
            row.name.setGravity(item.name.equals(getString(R.string.ui_back)) && !channel
                    ?Gravity.CENTER:Gravity.START|Gravity.CENTER_VERTICAL);
            return row;
        }
    }

    private static final class Entry {
        final String name,value,id;
        final Runnable action;
        Entry(String name,String value,String id,Runnable action) {
            this.name=name; this.value=value; this.id=id; this.action=action;
        }
    }

    private final class Row extends LinearLayout {
        final TextView star=label(22,MUTED), name=label(17,Color.WHITE), value=label(14,MUTED);
        Row(boolean detail) {
            super(IptvSettingsActivity.this);
            setOrientation(detail?VERTICAL:HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(page==Page.CHANNELS?44:48));
            setPadding(dp(15),dp(6),dp(15),dp(6));
            StateListDrawable background=new StateListDrawable();
            background.addState(new int[]{android.R.attr.state_selected},getDrawable(R.drawable.timer_overlay_focus));
            background.addState(new int[]{android.R.attr.state_pressed},getDrawable(R.drawable.timer_overlay_focus));
            background.addState(new int[0],getDrawable(R.drawable.timer_overlay_idle));
            setBackground(background);
            addView(star,dp(38),-2);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            addView(name,detail?new LayoutParams(-1,-2):new LayoutParams(0,-2,1));
            if (!detail) value.setMaxWidth(dp(156));
            value.setMaxLines(1);
            value.setEllipsize(TextUtils.TruncateAt.END);
            addView(value,-2,-2);
        }
    }

    private TextView label(int size,int color) {
        TextView text=new TextView(this);
        text.setTextColor(color);
        text.setTextSize(size);
        return text;
    }
    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
}
