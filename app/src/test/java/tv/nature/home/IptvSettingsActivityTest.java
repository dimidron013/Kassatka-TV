package tv.nature.home;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.getField;
import static org.robolectric.util.ReflectionHelpers.setField;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class IptvSettingsActivityTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private ActivityController<IptvSettingsActivity> screen;
    private IptvSettingsActivity activity;
    private ListView list;

    @Before public void setup() throws Exception {
        KeyStore keys=KeyStore.getInstance("JCEKS");
        keys.load(null,null);
        IptvSecrets.testKeys(keys);
        screen=Robolectric.buildActivity(IptvSettingsActivity.class);
        activity=screen.get();
        IptvStore.clear(activity);
        screen.setup();
        list=getField(activity,"list");
        settle();
    }

    @After public void close() {
        try {
            if(screen!=null)screen.pause().stop().destroy();
        } finally {
            IptvSecrets.testKeys(null);
        }
    }

    private void settle() throws Exception {
        ExecutorService worker=getField(activity,"worker");
        // Imports and favorite changes may enqueue a page read from their UI callback.
        for (int attempt=0;attempt<4;attempt++) {
            worker.submit(()->{}).get(8,TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
            if (!((boolean)getField(activity,"busy")) && getField(activity,"pageRequest")==null) return;
        }
        fail("IPTV UI did not settle");
    }

    private void choose(int index) {
        View row=list.getAdapter().getView(index,null,list);
        assertTrue(list.performItemClick(row,index,index));
    }

    private void chooseRow(String name) throws Exception {
        for(int i=0;i<list.getCount();i++)if(name.equals(rowName(i))) {
            choose(i);
            settle();
            return;
        }
        fail("Missing IPTV menu entry "+name);
    }

    private void document(int request,String text) throws Exception {
        Uri uri=Uri.parse("content://example.iptv/stream/"+request);
        shadowOf(activity.getContentResolver()).registerInputStream(uri,
                new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
        activity.onActivityResult(request,Activity.RESULT_OK,new Intent().setData(uri));
        settle();
    }

    @Test public void returningFromChannelsClearsCounterAndRecycledActionsLoseIcons() throws Exception {
        document(1,playlist());
        TextView count=getField(activity,"countLabel");
        assertEquals(View.VISIBLE,count.getVisibility());
        assertEquals("0 из 32",count.getText().toString());
        activity.onBackPressed();
        assertEquals(View.GONE,count.getVisibility());
        assertEquals("",count.getText().toString());
        assertEquals("0 из 32",rowValue(0));

        View row=list.getAdapter().getView(0,null,list);
        TextView name=getField(row,"name"),value=getField(row,"value");
        assertNotNull(name.getCompoundDrawablesRelative()[0]);
        assertNotNull(value.getCompoundDrawablesRelative()[2]);
        assertSame(row,list.getAdapter().getView(list.getCount()-1,row,list));
        assertNull(name.getCompoundDrawablesRelative()[0]);
        assertNull(value.getCompoundDrawablesRelative()[2]);
        assertEquals(View.GONE,value.getVisibility());
        assertEquals(activity.getString(R.string.ui_back),name.getText().toString());
    }

    @Test public void largeCountUsesGroupingInTheCurrentLocale() throws Exception {
        IptvStore.Snapshot snapshot=new IptvStore.Snapshot(12345,java.util.Collections.emptyList(),false,false,false);
        setField(activity,"data",snapshot);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(activity,"home");
        java.util.Locale locale=activity.getResources().getConfiguration().getLocales().get(0);
        String expected=java.text.NumberFormat.getIntegerInstance(locale).format(snapshot.count);
        assertEquals("0 из "+expected,rowValue(0));
    }

    @Test public void epgSuggestionNeedsAnExplicitChoiceAndDoesNotLeakQuery() throws Exception {
        java.util.concurrent.atomic.AtomicInteger hits=new java.util.concurrent.atomic.AtomicInteger();
        IptvStore.Download transport=url->{hits.incrementAndGet();throw new IOException();};
        setField(activity,"dropSource",transport);
        document(1,playlist().replace("#EXTM3U","#EXTM3U x-tvg-url=\"https://epg.example/x?k=SECRET,https://b.example/y\""));
        assertEquals(activity.getString(R.string.iptv_probe_xml),rowName(0));
        assertEquals(activity.getString(R.string.ui_select),rowName(1));
        assertFalse(((TextView)getField(activity,"hint")).getText().toString().contains("SECRET"));
        assertEquals(0,hits.get());
        choose(2); settle();
        assertFalse(IptvGuideLinks.read(activity).ask);
        assertEquals("TV 0",rowName(0));
        activity.onBackPressed();
        choose(2);settle();
        assertEquals(activity.getString(R.string.iptv_found),rowName(3));
        choose(3);
        assertEquals("1 · epg.example",rowName(0));
        assertEquals("2 · b.example",rowName(1));
        choose(1);settle();
        assertEquals(1,hits.get());
        assertFalse(IptvStore.readChecked(activity).hasGuide);
    }

    @Test public void epgProbeShowsTimeoutBeforeOfferingToReplaceTheGuide() throws Exception {
        String header="#EXTM3U x-tvg-url=\"https://epgshare01.online/epgshare01/epg_ripper_UK1.xml.gz?k=SECRET\"";
        document(1,playlist().replace("#EXTM3U",header));
        assertEquals("1 · epgshare01.online · UK",((TextView)getField(activity,"hint")).getText().toString());
        setField(activity,"dropSource",(IptvStore.Download)url->{throw new java.net.SocketTimeoutException(url);});
        choose(0);settle();
        assertEquals(activity.getString(R.string.iptv_timeout),((TextView)getField(activity,"hint")).getText().toString());
        assertEquals(activity.getString(R.string.iptv_probe_xml),rowName(0));
        AtomicInteger hits=new AtomicInteger();
        setField(activity,"dropSource",(IptvStore.Download)url->{
            hits.incrementAndGet();
            return new ByteArrayInputStream("<tv><channel id='0'/></tv>".getBytes(StandardCharsets.UTF_8));
        });
        choose(0);settle();
        assertEquals(activity.getString(R.string.iptv_connect),rowName(0));
        assertEquals(1,hits.get());
        assertFalse(IptvStore.readChecked(activity).hasGuide);
        choose(0);settle();
        assertEquals(2,hits.get());
        assertEquals(activity.getString(R.string.iptv_xml_empty),((TextView)getField(activity,"hint")).getText().toString());
        assertFalse(IptvStore.readChecked(activity).hasGuide);
        activity.onBackPressed();
        assertTrue(rowName(0).endsWith(" · UK"));
    }

    @Test public void defaultHidesFailuresButNeverLosesAStarOrAnUnknownChannel() throws Exception {
        document(1,playlist());
        IptvStore.Page page=IptvStore.page(activity,"","","",false,false,0,5);
        choose(0); settle();
        IptvAvailability.observe(page.items.get(0).id,false,IptvStore.revision());
        click("filterButton");
        assertEquals(activity.getString(R.string.read_except),rowValue(0));
        chooseRow(activity.getString(R.string.ui_apply));
        assertEquals(31,(int)getField(activity,"total"));
        assertEquals("TV 1",rowName(0));
        click("starButton");settle();
        assertEquals(1,(int)getField(activity,"total"));
        assertEquals("TV 0",rowName(0));
        click("starButton");settle();
        click("filterButton");
        chooseRow(activity.getString(R.string.read_availability));
        chooseRow(activity.getString(R.string.iptv_all));
        assertEquals(activity.getString(R.string.iptv_all),rowValue(0));
        chooseRow(activity.getString(R.string.ui_apply));
        assertEquals(32,(int)getField(activity,"total"));
        assertFalse(activity.getSharedPreferences("iptv",0).getBoolean("hide_failed",true));
    }

    private String playlist() {
        StringBuilder text=new StringBuilder("#EXTM3U\n");
        for (int i=0;i<32;i++)
            text.append("#EXTINF:-1 tvg-id=\"").append(i).append("\" group-title=\"")
                    .append(i==30?"Sports":"Local").append("\",TV ").append(i)
                    .append("\nhttps://example.test/").append(i).append(".m3u8\n");
        return text.toString();
    }

    @Test @Config(qualifiers="ru-w533dp-h853dp-port-hdpi")
    public void dolphinsStayInHeaderAcrossPagesAndPauseWithActivity() {
        DolphinMark mark=getField(activity,"dolphins");
        android.animation.ObjectAnimator swim=getField(mark,"swim");
        android.widget.LinearLayout panel=getField(activity,"panel");
        assertSame(panel.getChildAt(0),mark.getParent());
        assertFalse(mark.isFocusable());
        mark.onVisibilityAggregated(true);
        assertTrue(swim.isStarted());
        choose(1);
        choose(0);
        assertSame(panel.getChildAt(0),mark.getParent());
        assertSame(getField(activity,"field"),panel.getChildAt(1));
        assertSame(list,panel.getChildAt(2));
        assertTrue(swim.isStarted());
        screen.pause();
        assertFalse(swim.isStarted());
        screen.resume();
        mark.onVisibilityAggregated(true);
        assertTrue(swim.isStarted());
        activity.onBackPressed();
        assertSame(list,panel.getChildAt(1));
    }

    private void reopen(IptvStore.Download source,boolean firstVisit) {
        screen.pause().stop().destroy();
        if(firstVisit) activity.getApplicationContext().getSharedPreferences("iptv",0).edit().clear().apply();
        screen=Robolectric.buildActivity(IptvSettingsActivity.class);
        activity=screen.get();
        setField(activity,"dropSource",source);
        screen.setup();
        list=getField(activity,"list");
    }

    private ByteArrayInputStream sampleDrop(String address) {
        assertEquals(IptvRatings.DROP_TV,address);
        return new ByteArrayInputStream(playlist().getBytes(StandardCharsets.UTF_8));
    }

    private void awaitRefresh() throws Exception {
        ExecutorService downloads=getField(activity,"downloads");
        downloads.submit(()->{}).get(8,TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
        settle();
        assertFalse((boolean)getField(activity,"refreshing"));
        assertEquals(View.GONE,((View)getField(activity,"refreshStatus")).getVisibility());
    }

    @Test public void refreshKeepsSavedChannelsAndStarEditsAvailableWhileProviderIsSlow() throws Exception {
        IptvStore.importUrl(activity,false,IptvRatings.DROP_TV,this::sampleDrop);
        CountDownLatch started=new CountDownLatch(1),release=new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger hits=new java.util.concurrent.atomic.AtomicInteger();
        reopen(url->{
            hits.incrementAndGet();
            started.countDown();
            try {
                if(!release.await(10,TimeUnit.SECONDS)) throw new IOException();
            } catch(InterruptedException stopped) {throw new IOException();}
            return IptvParserTest.text(playlist()+"#EXTINF:-1,New station\nhttps://example.test/added\n");
        },false);
        settle();
        assertEquals(activity.getString(R.string.ui_update),rowName(3));
        list.setSelection(3);
        choose(3);
        try {
            assertEquals(View.VISIBLE,((View)getField(activity,"refreshStatus")).getVisibility());
            assertEquals(View.GONE,((View)getField(activity,"hint")).getVisibility());
            assertEquals(0,list.getSelectedItemPosition());
            assertTrue(started.await(3,TimeUnit.SECONDS));
            assertFalse(list.getAdapter().isEnabled(3));
            assertTrue(list.getAdapter().isEnabled(0));
            choose(3);
            choose(0);
            settle();
            assertEquals(32,(int)getField(activity,"total"));
            assertEquals(5,list.getCount());
            list.setSelection(1);
            choose(1);
            settle();
            assertEquals("TV 1",IptvStore.readChecked(activity).favorites.get(0).name);
            assertEquals(1L,release.getCount());
            assertTrue((boolean)getField(activity,"refreshing"));
        } finally {release.countDown();}
        awaitRefresh();
        assertEquals(1,hits.get());
        assertEquals(33,(int)getField(activity,"total"));
        assertEquals(5,list.getCount());
        assertEquals(1,list.getSelectedItemPosition());
        assertEquals("TV 1",IptvStore.readChecked(activity).favorites.get(0).name);
        activity.onBackPressed();
        assertEquals("1 из 33",rowValue(0));
        assertTrue(list.getAdapter().isEnabled(3));
        setField(activity,"dropSource",(IptvStore.Download)url->{throw new IOException(url);});
        choose(3);
        awaitRefresh();
        assertEquals(activity.getString(R.string.iptv_refresh_error),((TextView)getField(activity,"hint")).getText().toString());
        assertEquals("1 из 33",rowValue(0));
    }

    @Test public void favoritesShortcutClearsSearchAndAllowsRemovingTheLastStarAndGoingBack() throws Exception {
        choose(2);
        settle();
        choose(0);
        settle();
        EditText search=getField(activity,"field");
        search.requestFocusFromTouch();
        assertTrue(search.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_DOWN)));
        assertTrue(list.hasFocus());
        search.setText("unmatched-query");
        settle();
        assertEquals(0,list.getCount());
        click("starButton");
        settle();
        assertEquals(4,list.getCount());
        assertTrue(list.hasFocus());
        for(int count=3;count>=0;--count) {
            choose(0);
            settle();
            assertEquals(count,list.getCount());
        }
        assertTrue(((View)getField(activity,"starButton")).hasFocus());
        click("starButton");
        settle();
        assertEquals(4,list.getCount());
        assertTrue(IptvStore.readChecked(activity).favorites.isEmpty());
    }

    private static final String ONE_STREAM="#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\npart.ts\n";

    @Test public void singleHlsLinkAsksForNameAndNeverReplacesCatalogOrExposesToken() throws Exception {
        choose(2);
        settle();
        String link="https://example.test/tv.m3u8?ticket=private";
        setField(activity,"dropSource",(IptvStore.Download)url->{
            assertEquals(link,url);
            return IptvParserTest.text(ONE_STREAM);
        });
        choose(1);
        choose(0);
        for(int i=0;i<2;i++) {
            ((EditText)getField(activity,"field")).setText(link);
            choose(0);
            settle();
            assertEquals(activity.getString(R.string.iptv_hls_title),((TextView)getField(activity,"heading")).getText().toString());
            assertEquals(4,IptvStore.readChecked(activity).count);
            if(i==0) activity.onBackPressed();
        }
        EditText name=getField(activity,"field");
        assertEquals(activity.getString(R.string.iptv_hls_default),name.getText().toString());
        name.setText("   ");
        choose(0);
        assertEquals(4,IptvStore.readChecked(activity).count);
        name.setText("Вечерний эфир");
        choose(0);
        settle();
        assertEquals(5,list.getCount());
        assertEquals(4,list.getSelectedItemPosition());
        assertEquals("Вечерний эфир",rowName(4));
        assertEquals(link,IptvStore.readChecked(activity).favorites.get(4).url);
        assertTrue((boolean)getField(activity,"favoritesOnly"));
        assertTrue(list.getOnItemLongClickListener().onItemLongClick(list,null,0,0));
        settle();
        assertEquals(activity.getString(R.string.iptv_guide),rowName(0));
        activity.onBackPressed();
        settle();
        for(int i=0;i<2;i++) {
            assertTrue(list.getOnItemLongClickListener().onItemLongClick(list,null,4,4));
            assertEquals(activity.getString(R.string.ui_cancel),rowName(0));
            assertEquals(activity.getString(R.string.ui_delete),rowName(1));
            if(i==0) activity.onBackPressed();
            else choose(1);
            settle();
            assertEquals(i==0?5:4,list.getCount());
        }
        assertEquals(4,IptvStore.readChecked(activity).favorites.size());
    }

    @Test public void hlsDocumentExplainsNeedForLiveUrlAndOrdinaryM3u8LinkRemainsAList() throws Exception {
        choose(2);
        settle();
        document(1,ONE_STREAM);
        assertEquals(activity.getString(R.string.iptv_hls_file_hint),((TextView)getField(activity,"hint")).getText().toString());
        assertEquals(4,IptvStore.readChecked(activity).count);
        setField(activity,"dropSource",(IptvStore.Download)url->IptvParserTest.text(playlist()));
        choose(1);
        choose(0);
        ((EditText)getField(activity,"field")).setText("https://example.test/tv.m3u8");
        choose(0);
        settle();
        // Adding a playlist preserves the four demo channels and their stars.
        assertEquals(36,(int)getField(activity,"total"));
        assertEquals(5,list.getCount());
        java.util.List<IptvProviders.Entry> sources=IptvProviders.list(activity);
        assertEquals(2,sources.size());
        assertEquals(4,sources.get(0).stars);
        IptvProviders.Entry added=sources.get(1);
        assertTrue(added.id.startsWith("p:"));
        assertEquals("M3U",added.type);
        assertEquals(32,added.channels);
        activity.onBackPressed();
        settle();
        chooseRow(activity.getString(R.string.iptv_providers));
        assertEquals(sources.get(0).name,rowName(2));
        assertEquals(added.name,rowName(3));
        chooseRow(added.name);
        AtomicInteger requests=new AtomicInteger();
        setField(activity,"dropSource",(IptvStore.Download)url->{
            if(!"https://example.test/tv.m3u8".equals(url))throw new IOException();
            requests.incrementAndGet();
            return IptvParserTest.text(playlist());
        });
        chooseRow(activity.getString(R.string.ui_update));
        assertEquals(1,requests.get());
        assertEquals(added.name,rowName(list.getSelectedItemPosition()));
        assertTrue(IptvProviders.list(activity).get(1).revision>added.revision);
        IptvStore.Snapshot updated=IptvStore.readChecked(activity);
        assertEquals(36,updated.count);
        assertEquals(4,updated.favorites.size());
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void filtersSelectProviderAfterOrgAndResetWithoutLosingChannels() throws Exception {
        IptvStore.importUrl(activity,false,IptvRatings.DROP_TV,this::sampleDrop);
        IptvStore.supplement(activity,true,url->IptvParserTest.text(
                "#EXTINF:-1 tvg-id=Demo.ru@SD,Supplement\nhttps://fixture.example/extra\n"),()->false);
        IptvProviders.addUrl(activity,"Север","https://fixture.example/personal.m3u",url->IptvParserTest.text(
                "#EXTM3U\n#EXTINF:-1,Маяк\nhttps://fixture.example/beacon\n"),()->false);
        reopen(url->{throw new IOException();},false);
        settle();
        chooseRow(activity.getString(R.string.iptv_favorites));
        assertEquals(34,(int)getField(activity,"total"));
        click("filterButton");
        assertEquals(activity.getString(R.string.iptv_starred_only),rowName(3));
        assertEquals(activity.getString(R.string.iptv_org_only),rowName(4));
        assertEquals(activity.getString(R.string.iptv_providers),rowName(5));
        assertEquals(activity.getString(R.string.iptv_all),rowValue(5));
        choose(4);
        choose(5);
        settle();
        assertSelectedFilter(0,"");
        chooseRow("Север");
        assertEquals(5,list.getSelectedItemPosition());
        assertEquals("Север",rowValue(5));
        assertToggle(4,false);
        chooseRow(activity.getString(R.string.ui_apply));
        assertEquals(1,(int)getField(activity,"total"));
        assertEquals("Маяк",rowName(0));
        capture("filtered");
        click("filterButton");
        choose(5);
        settle();
        assertEquals("Север",rowName(list.getSelectedItemPosition()));
        assertSelectedFilter(list.getSelectedItemPosition(),"1");
        capture("source-filter");
        activity.onBackPressed();
        assertEquals(5,list.getSelectedItemPosition());
        chooseRow(activity.getString(R.string.iptv_reset));
        assertEquals(activity.getString(R.string.iptv_all),rowValue(5));
        chooseRow(activity.getString(R.string.ui_apply));
        assertEquals(34,(int)getField(activity,"total"));
        assertEquals(activity.getString(R.string.iptv_filters),
                ((TextView)getField(activity,"filterButton")).getText().toString());
    }

    @Test @Config(qualifiers="ru-sw420dp-w420dp-h933dp-port-xxhdpi-finger")
    public void phoneTouchPreviewsButOnlyStarChangesFavorites() throws Exception {
        shadowOf(activity.getPackageManager()).setSystemFeature(android.content.pm.PackageManager.FEATURE_TOUCHSCREEN,true);
        shadowOf(activity.getPackageManager()).setSystemFeature(android.content.pm.PackageManager.FEATURE_TELEPHONY,true);
        reopen(this::sampleDrop,false);
        settle();
        document(1,playlist());
        assertTrue(PhoneLayout.portrait(activity));
        assertTrue((boolean)getField(activity,"verticalPhone"));
        assertEquals("CHANNELS",getField(activity,"page").toString());
        assertNull(getField(activity,"preview"));
        choose(1);
        assertNotNull("touch selection",getField(activity,"tappedChannel"));
        assertNotNull("preview request",getField(activity,"previewId"));
        waitForPreviewRead();
        assertNotNull("preview request still active",getField(activity,"previewId"));
        assertNotNull("preview panel",getField(activity,"preview"));
        assertTrue(IptvStore.readChecked(activity).favorites.isEmpty());
        choose(1);
        assertNull(getField(activity,"preview"));
        android.view.View row=list.getAdapter().getView(1,null,list);
        android.view.View star=getField(row,"star");
        assertTrue(star.performClick());
        settle();
        assertEquals(1,IptvStore.readChecked(activity).favorites.size());
    }

    @Test public void previewFollowsFocusWithoutStarringAndStopsOnExit() throws Exception {
        reopen(this::sampleDrop,true);
        settle();
        list.requestFocusFromTouch();
        list.setSelection(1);
        shadowOf(Looper.getMainLooper()).idleFor(100,TimeUnit.MILLISECONDS);
        assertNull(getField(activity,"preview"));
        list.setSelection(2);
        shadowOf(Looper.getMainLooper()).idleFor(310,TimeUnit.MILLISECONDS);
        settle();
        IptvPanel first=getField(activity,"preview");
        assertNotNull(first);
        assertEquals(rowName(2),((TextView)getField(activity,"previewTitle")).getText().toString());
        assertTrue(list.hasFocus());
        assertTrue(IptvStore.readChecked(activity).favorites.isEmpty());
        screen.pause();
        assertNull(getField(activity,"preview"));
        assertNull(first.getParent());
        screen.resume();
        shadowOf(Looper.getMainLooper()).idleFor(290,TimeUnit.MILLISECONDS);
        settle();
        assertNotNull(getField(activity,"preview"));
        activity.onBackPressed();
        assertNull(getField(activity,"preview"));
        assertTrue(IptvStore.readChecked(activity).favorites.isEmpty());
    }

    @Test public void failedPreviewHasActionsAndBackKeepsSelectionAndStars() throws Exception {
        document(1,playlist());
        list.requestFocusFromTouch();
        list.setSelection(1);
        waitForPreviewRead();
        IptvPanel preview=getField(activity,"preview");
        assertNotNull(preview);
        org.robolectric.util.ReflectionHelpers.setField(preview,"accessDenied",true);
        holdOk();
        assertNotNull(getField(activity,"failureActions"));
        assertTrue(list.getRootView().findViewWithTag("iptvAirMenu").isShown());
        activity.onBackPressed();
        assertNull(getField(activity,"failureActions"));
        assertTrue(list.hasFocus());
        assertEquals(1,list.getSelectedItemPosition());
        assertTrue(IptvStore.readChecked(activity).favorites.isEmpty());
    }

    @Test public void acceleratedTurnRespectsPageBoundariesAndNormalKeyStillMovesFive() throws Exception {
        document(1,playlist());
        int right=KeyEvent.KEYCODE_DPAD_RIGHT;
        list.dispatchKeyEvent(new KeyEvent(1,800,KeyEvent.ACTION_DOWN,right,6));
        assertEquals(10,(int)getField(activity,"offset"));
        list.dispatchKeyEvent(new KeyEvent(1,1600,KeyEvent.ACTION_DOWN,right,15));
        assertEquals(30,(int)getField(activity,"offset"));
        dpad(KeyEvent.KEYCODE_DPAD_LEFT);
        assertEquals(25,(int)getField(activity,"offset"));
    }

    @Test public void hiddenChannelIsExcludedBeforePagingWithoutDeletingIt() throws Exception {
        document(1,playlist());
        IptvStore.Page all=IptvStore.page(activity,"","","",false,false,0,5);
        IptvStore.Page subset=IptvStore.page(activity,"","","",false,false,false,0,5,"",false,false,
                java.util.Collections.singletonList(all.items.get(0).id));
        assertEquals(all.total-1,subset.total);
        assertEquals(5,subset.items.size());
        assertEquals(all.items.get(1).id,subset.items.get(0).id);
        assertEquals(all.total,IptvStore.page(activity,"","","",false,false,0,5).total);
    }

    private void waitForPreviewRead() throws Exception {
        shadowOf(Looper.getMainLooper()).idleFor(310,TimeUnit.MILLISECONDS);
        settle();
    }

    private AtomicInteger failPreviewReads(int failures) throws Exception {
        // Import and layout can advance the virtual clock past the initial debounce.
        // Start counting at a fresh preview session with all import work drained.
        document(1,playlist());
        screen.pause();
        settle();
        AtomicInteger calls=new AtomicInteger();
        setField(activity,"previewReader",(IptvSettingsActivity.PreviewReader)id->{
            int attempt=calls.incrementAndGet();
            if(attempt==1) throw new IOException("transient read failure");
            if(attempt<=failures) return null;
            return IptvStore.preview(activity,id);
        });
        screen.resume();
        return calls;
    }

    @Test public void previewRetriesOneFailedReadWithoutMovingFocus() throws Exception {
        AtomicInteger calls=failPreviewReads(1);
        waitForPreviewRead();
        assertEquals(1,calls.get());
        assertNull(getField(activity,"preview"));
        assertNotNull(getField(activity,"previewId"));
        assertEquals(View.GONE,((View)getField(activity,"previewCard")).getVisibility());
        waitForPreviewRead();
        assertEquals(2,calls.get());
        assertNotNull(getField(activity,"preview"));
        assertEquals(rowName(0),((TextView)getField(activity,"previewTitle")).getText().toString());
        assertTrue(list.hasFocus());
    }

    @Test public void missingPreviewStopsAfterOneRetryAndRecoversOnResume() throws Exception {
        AtomicInteger calls=failPreviewReads(2);
        String selection=getField(activity,"previewId");
        assertNotNull(selection);
        waitForPreviewRead();
        assertEquals(1,calls.get());
        assertEquals(View.GONE,((View)getField(activity,"previewCard")).getVisibility());
        waitForPreviewRead();
        assertEquals(2,calls.get());
        View card=getField(activity,"previewCard"),host=getField(activity,"previewHost");
        TextView info=getField(activity,"previewInfo");
        assertEquals(selection,getField(activity,"previewId"));
        assertNull(getField(activity,"preview"));
        assertEquals(View.VISIBLE,card.getVisibility());
        assertEquals(View.GONE,host.getVisibility());
        assertEquals(activity.getString(R.string.iptv_read_error),info.getText().toString());
        int pos=list.getSelectedItemPosition();
        list.getOnItemSelectedListener().onItemSelected(list,list.getSelectedView(),pos,list.getSelectedItemId());
        waitForPreviewRead();
        assertEquals(2,calls.get());
        assertNull(getField(activity,"preview"));
        assertEquals(View.VISIBLE,card.getVisibility());
        assertEquals(activity.getString(R.string.iptv_read_error),info.getText().toString());
        screen.pause();
        assertEquals(View.GONE,card.getVisibility());
        screen.resume();
        waitForPreviewRead();
        assertEquals(3,calls.get());
        assertNotNull(getField(activity,"preview"));
        assertEquals(View.VISIBLE,host.getVisibility());
        assertEquals(activity.getString(R.string.ui_muted),info.getText().toString());
    }

    @Test public void stalePreviewAndItsRetryCannotFollowSelectionOrPageChange() throws Exception {
        AtomicInteger calls=failPreviewReads(1);
        waitForPreviewRead();
        assertEquals(1,calls.get());
        dpad(KeyEvent.KEYCODE_DPAD_DOWN);
        shadowOf(Looper.getMainLooper()).idleFor(100,TimeUnit.MILLISECONDS);
        dpad(KeyEvent.KEYCODE_DPAD_RIGHT);
        shadowOf(Looper.getMainLooper()).idleFor(180,TimeUnit.MILLISECONDS);
        settle();
        assertNull(getField(activity,"preview"));
        shadowOf(Looper.getMainLooper()).idleFor(130,TimeUnit.MILLISECONDS);
        settle();
        assertEquals(2,calls.get());
        assertEquals("TV 6",((TextView)getField(activity,"previewTitle")).getText().toString());
        IptvPanel video=getField(activity,"preview");
        assertNotNull(video);
        dpad(KeyEvent.KEYCODE_DPAD_DOWN);
        screen.pause();
        assertNull(video.getParent());
        waitForPreviewRead();
        assertNull(getField(activity,"preview"));
        screen.resume();
    }

    @Test public void firstVisitLoadsDropTvOnlyOnceAndDailyCanBeDisabled() throws Exception {
        reopen(this::sampleDrop,true);
        settle();
        assertEquals(32,(int)getField(activity,"total"));
        assertEquals(5,list.getCount());
        assertTrue(IptvStore.read(activity).ratingsSupported);
        assertTrue(IptvStore.read(activity).autoRefresh);
        activity.onBackPressed();
        assertEquals(activity.getString(R.string.iptv_daily),rowName(4));
        assertToggle(4,true);
        choose(4);
        settle();
        assertToggle(4,false);
        assertFalse(IptvStore.read(activity).autoRefresh);
        IptvStore.Download unexpected=url->{throw new AssertionError("Unexpected DropTV download");};
        reopen(unexpected,false);
        settle();
        assertFalse(IptvStore.read(activity).autoRefresh);
        choose(5);
        choose(1);
        settle();
        reopen(unexpected,false);
        settle();
        assertEquals(0,IptvStore.read(activity).count);
        assertEquals("DropTV · IPTVMIR",rowName(0));
        assertEquals("GitVerse",rowValue(0));
    }

    private void assertEmptyMenu() {
        assertEquals(5,list.getCount());
        assertEquals(activity.getString(R.string.iptv_drop_name),rowName(0));
        assertEquals(activity.getString(R.string.iptv_playlist),rowName(1));
        assertEquals(activity.getString(R.string.iptv_demo),rowName(2));
        assertEquals(activity.getString(R.string.iptv_providers),rowName(3));
        assertEquals(activity.getString(R.string.ui_back),rowName(4));
    }

    @Test public void failureLeavesManualRetryAndNoAutomaticRequestOnReopen() throws Exception {
        reopen(url->{throw new IOException();},true);
        settle();
        assertEquals(activity.getString(R.string.iptv_import_error),
                ((TextView)getField(activity,"hint")).getText().toString());
        assertEquals(activity.getString(R.string.iptv_playlist),rowName(1));
        reopen(this::sampleDrop,false);
        settle();
        assertEmptyMenu();
        choose(0);
        settle();
        assertEquals(32,IptvStore.read(activity).count);
    }

    @Test public void firstVisitCanCancelIntoOwnSourceEvenIfTransportConsumesInterrupt() throws Exception {
        CountDownLatch started=new CountDownLatch(1);
        reopen(url->{
            started.countDown();
            try { new CountDownLatch(1).await(5,TimeUnit.SECONDS); }
            catch(InterruptedException ignored) { }
            return sampleDrop(url);
        },true);
        // Finish the initial read, then let its callback start the blocking fake request.
        for(int i=0;i<100 && started.getCount()>0;i++) {
            shadowOf(Looper.getMainLooper()).idle();
            started.await(20,TimeUnit.MILLISECONDS);
        }
        assertEquals(0L,started.getCount());
        assertEquals(activity.getString(R.string.ui_cancel),rowName(0));
        assertEquals(activity.getString(R.string.iptv_playlist),rowName(1));
        choose(1);
        settle();
        assertEquals(activity.getString(R.string.ui_add_from_url),rowName(0));
        assertEquals(0,IptvStore.read(activity).count);
        activity.onBackPressed();
        assertEquals(1,list.getSelectedItemPosition());
    }

    @Test public void backAfterCommitShowsSavedListWithoutOpeningChannels() throws Exception {
        IptvStore.Download source=this::sampleDrop;
        setField(activity,"dropSource",source);
        choose(0);
        ExecutorService worker=getField(activity,"worker");
        worker.submit(()->{}).get(8,TimeUnit.SECONDS);
        assertEquals(32,IptvStore.read(activity).count);
        activity.onBackPressed();
        settle();
        assertEquals(activity.getString(R.string.iptv_favorites),rowName(0));
        assertEquals("0 из 32",rowValue(0));
    }

    @Test public void replacementRequiresConfirmationAndPreservesDemoOnError() throws Exception {
        choose(2);
        settle();
        reopen(url->{throw new IOException();},true);
        settle();
        assertEquals(4,IptvStore.read(activity).favorites.size());
        choose(1);
        assertEquals("DropTV · IPTVMIR",rowName(2));
        choose(2);
        assertEquals(activity.getString(R.string.ui_cancel),rowName(0));
        assertEquals(0,list.getSelectedItemPosition());
        choose(0);
        assertEquals(2,list.getSelectedItemPosition());
        choose(2);
        choose(1);
        settle();
        assertEquals(4,IptvStore.read(activity).favorites.size());
        assertFalse(IptvStore.read(activity).autoRefresh);
        IptvStore.Download source=this::sampleDrop;
        setField(activity,"dropSource",source);
        choose(1);
        choose(2);
        choose(1);
        settle();
        assertEquals(32,(int)getField(activity,"total"));
        assertEquals(5,list.getCount());
        assertTrue(IptvStore.read(activity).autoRefresh);
    }

    @Test public void demoAddsOrderedFavoritesOnceAndCanBeRemoved() throws Exception {
        assertEquals(0,IptvStore.read(activity).count);
        choose(2);
        settle();
        IptvStore.Snapshot demo=IptvStore.read(activity);
        assertEquals(4,demo.count);
        assertEquals(4,demo.favorites.size());
        IptvStore.Page page=IptvStore.page(activity,"","","",false,false,0,100);
        assertEquals(4,page.items.size());
        for (int i=0;i<4;i++) assertEquals(page.items.get(i).id,demo.favorites.get(i).id);
        assertFalse(demo.canRefresh);
        assertFalse(demo.hasGuide);
        for(IptvStore.Channel c:demo.favorites) {
            assertTrue(c.url.startsWith("https://"));
            assertFalse(c.url.contains("?"));
            assertFalse(c.group.isEmpty());
        }
        choose(0);
        settle();
        choose(1);
        settle();
        assertEquals(3,IptvStore.read(activity).favorites.size());
        assertThrows(IOException.class,()->IptvStore.importDemo(activity));
        assertEquals(3,IptvStore.read(activity).favorites.size());
        activity.onBackPressed();
        choose(3);
        choose(1);
        settle();
        assertEquals(0,IptvStore.read(activity).count);
        assertEmptyMenu();
        choose(2);
        settle();
        assertEquals(4,IptvStore.read(activity).favorites.size());
    }

    @Test public void channelSearchRemotePagingStarsAndConfirmBeforeDeleting() throws Exception {
        assertEmptyMenu();
        choose(1);
        choose(1);
        settle();
        document(1,playlist());
        assertEquals(32,(int)getField(activity,"total"));
        assertEquals(5,list.getCount());
        assertTrue(list.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_RIGHT)));
        assertEquals("TV 5",rowName(0));
        assertEquals(0,list.getSelectedItemPosition());
        EditText search=getField(activity,"field");
        search.setText("sPORT");
        settle();
        assertEquals(1,list.getCount());
        choose(0);
        settle();
        assertEquals("TV 30",IptvStore.read(activity).favorites.get(0).name);
        assertEquals(activity.getString(R.string.soft_channels),
                ((TextView)getField(activity,"heading")).getText().toString());
        assertEquals("1 из 32",((TextView)getField(activity,"countLabel")).getText().toString());
        assertThrows(IOException.class,()->IptvStore.importDemo(activity));
        assertEquals("TV 30",IptvStore.read(activity).favorites.get(0).name);
        search.setText("Missing");
        settle();
        assertEquals(0,list.getCount());
        search.setText("TV 30");
        settle();
        assertEquals(1,list.getCount());
        choose(0);
        settle();
        assertTrue(IptvStore.read(activity).favorites.isEmpty());
        activity.onBackPressed();
        choose(3);
        assertEquals(2,list.getCount());
        choose(0);
        assertEquals(32,IptvStore.read(activity).count);
        choose(3);
        choose(1);
        settle();
        assertEquals(0,IptvStore.read(activity).count);
        assertEmptyMenu();
    }

    private void click(String name) {
        View button=getField(activity,name);
        assertTrue(button.isEnabled());
        assertTrue(button.performClick());
    }

    private void dpad(int code) {
        View target=list.getRootView().findFocus();
        assertNotNull(target);
        target.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,code));
        target.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,code));
    }

    private void holdOk() {
        int key=KeyEvent.KEYCODE_DPAD_CENTER;
        list.dispatchKeyEvent(new KeyEvent(100,100,KeyEvent.ACTION_DOWN,key,0));
        list.dispatchKeyEvent(new KeyEvent(100,1200,KeyEvent.ACTION_UP,key,0));
    }

    @Test public void screenKeysReachBothBarsAndKeepTheSelectedChannel() throws Exception {
        document(1,playlist());
        assertEquals("+5",((TextView)getField(activity,"nextPage")).getText().toString());
        assertEquals("−5",((TextView)getField(activity,"previousPage")).getText().toString());
        dpad(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals("TV 5",rowName(0));
        dpad(KeyEvent.KEYCODE_DPAD_UP);
        assertSame(getField(activity,"field"),list.getRootView().findFocus());
        dpad(KeyEvent.KEYCODE_DPAD_DOWN);
        assertTrue(list.hasFocus());
        for(int i=1;i<5;i++) {
            dpad(KeyEvent.KEYCODE_DPAD_DOWN);
            assertEquals(i,list.getSelectedItemPosition());
        }
        dpad(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals("TV 10",rowName(0));
        assertEquals(4,list.getSelectedItemPosition());
        dpad(KeyEvent.KEYCODE_DPAD_LEFT);
        assertEquals("TV 5",rowName(0));
        assertEquals(4,list.getSelectedItemPosition());
        dpad(KeyEvent.KEYCODE_DPAD_DOWN);
        assertSame(getField(activity,"guideButton"),list.getRootView().findFocus());
        dpad(KeyEvent.KEYCODE_DPAD_UP);
        assertEquals(4,list.getSelectedItemPosition());
        for(int i=3;i>=0;i--) {
            dpad(KeyEvent.KEYCODE_DPAD_UP);
            assertEquals(i,list.getSelectedItemPosition());
        }
        assertTrue(IptvStore.readChecked(activity).favorites.isEmpty());
        dpad(KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(1,list.getSelectedItemPosition());
        holdOk();
        settle();
        assertEquals("TV 6",((TextView)getField(activity,"heading")).getText().toString());
        activity.onBackPressed();
        settle();
        assertEquals(1,list.getSelectedItemPosition());
        assertTrue(IptvStore.readChecked(activity).favorites.isEmpty());
        dpad(KeyEvent.KEYCODE_DPAD_CENTER);
        settle();
        assertEquals("TV 6",IptvStore.readChecked(activity).favorites.get(0).name);
        assertEquals(1,list.getSelectedItemPosition());
        dpad(KeyEvent.KEYCODE_DPAD_LEFT);
        assertEquals("TV 0",rowName(0));
        for(int i=0;i<4;i++) dpad(KeyEvent.KEYCODE_DPAD_DOWN);
        assertSame(getField(activity,"guideButton"),list.getRootView().findFocus());
        click("guideButton");
        settle();
        assertEquals(activity.getString(R.string.iptv_add_guide),((TextView)getField(activity,"hint")).getText().toString());
        assertEquals(activity.getString(R.string.iptv_guide),rowName(0));
        activity.onBackPressed();
        settle();
        assertEquals("TV 0",rowName(0));
        assertTrue(list.hasFocus());
    }

    @Test public void scheduleIncludesCurrentAndNextRowsWithoutHistoryOrStarEdits() throws Exception {
        openGuideSample();
        holdOk();
        settle();
        assertEquals(5,list.getCount());
        assertEquals(activity.getString(R.string.iptv_epg_match),rowName(4));
        assertTrue(rowName(0).contains("Title 0"));
        assertTrue(rowName(1).contains("Title 1"));
        assertTrue(rowName(3).contains("Title 3"));
        assertTrue(rowValue(0).contains("–"));
        assertTrue(IptvStore.readChecked(activity).favorites.isEmpty());
        activity.onBackPressed();
        settle();
        assertEquals("TV 5",rowName(0));
        dpad(KeyEvent.KEYCODE_DPAD_LEFT);
        holdOk();
        settle();
        assertEquals(activity.getString(R.string.iptv_no_shows),((TextView)getField(activity,"hint")).getText().toString());
    }

    private long openGuideSample() throws Exception {
        document(1,playlist());
        activity.onBackPressed();
        choose(2);
        StringBuilder xml=new StringBuilder("<tv>");
        java.text.SimpleDateFormat date=new java.text.SimpleDateFormat("yyyyMMddHHmmss Z",java.util.Locale.ROOT);
        long now=System.currentTimeMillis();
        for(int i=-1;i<4;i++) {
            long start=now-300000L+3600000L*i;
            xml.append("<programme channel='5' start='").append(date.format(new java.util.Date(start)))
                .append("' stop='").append(date.format(new java.util.Date(start+3600000L)))
                .append("'><title>Title ").append(i).append("</title></programme>");
        }
        document(2,xml.append("</tv>").toString());
        choose(0);
        settle();
        dpad(KeyEvent.KEYCODE_DPAD_RIGHT);
        return now;
    }

    @Test public void guideIndicatorIsRecycledAndFilterResetsWithoutEditingFavorites() throws Exception {
        openGuideSample();
        String label=activity.getString(R.string.iptv_has_guide);
        View row=list.getAdapter().getView(0,null,list);
        TextView value=getField(row,"value");
        assertNotNull(value.getCompoundDrawablesRelative()[2]);
        assertTrue(value.getContentDescription().toString().contains(label));
        list.getAdapter().getView(1,row,list);
        assertNull(value.getCompoundDrawablesRelative()[2]);
        assertNull(value.getContentDescription());
        click("filterButton");
        chooseRow(label);
        assertToggle(4,true);
        chooseRow(activity.getString(R.string.ui_apply));
        assertEquals(1,(int)getField(activity,"total"));
        assertEquals("TV 5",rowName(0));
        assertEquals(label,((TextView)getField(activity,"heading")).getText().toString());
        click("filterButton");
        chooseRow(activity.getString(R.string.iptv_reset));
        assertToggle(4,false);
        chooseRow(activity.getString(R.string.ui_apply));
        assertEquals(32,(int)getField(activity,"total"));
        assertTrue(IptvStore.readChecked(activity).favorites.isEmpty());
    }

    @Test public void captionRefreshKeepsTheSamePlayerAndStopsWhenPaused() throws Exception {
        openGuideSample();
        list.requestFocusFromTouch();
        list.setSelection(0);
        waitForPreviewRead();
        IptvPanel player=getField(activity,"preview");
        assertNotNull(player);
        TextView caption=getField(activity,"previewInfo");
        assertTrue(caption.getText().toString().contains("Title 0"));
        View card=getField(activity,"previewCard");
        int width=getField(activity,"previewWidth");
        assertEquals(width,card.getLayoutParams().width-card.getPaddingLeft()-card.getPaddingRight());
        assertEquals(2,caption.getMaxLines());
        IptvStore.Channel channel=getField(activity,"previewChannel");
        long now=System.currentTimeMillis();
        channel.updateSchedule(java.util.Collections.singletonList(new IptvStore.Program("Next",now-1000,now+60000)));
        Runnable tick=getField(activity,"advancePreview");
        tick.run();
        assertTrue(caption.getText().toString().contains("Next"));
        settle();
        assertTrue(caption.getText().toString().contains("Title 0"));
        assertSame(player,getField(activity,"preview"));
        screen.pause();
        tick.run();
        settle();
        assertNull(getField(activity,"previewChannel"));
        assertNull(getField(activity,"preview"));
        screen.resume();
    }

    @Test public void scheduleRollsOverWithoutLosingFutureSelectionOrReopeningAfterBack() throws Exception {
        long now=openGuideSample();
        holdOk();
        settle();
        list.setSelectionFromTop(2,list.getHeight()/3);
        shadowOf(Looper.getMainLooper()).idle();
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(activity,"refreshSchedule",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(long.class,now+3600000L));
        settle();
        assertEquals(4,list.getCount());
        assertTrue(rowName(0).contains("Title 1"));
        assertTrue(rowName(0).contains(activity.getString(R.string.iptv_guide_now)));
        assertTrue(rowName(1).contains("Title 2"));
        assertEquals(1,list.getSelectedItemPosition());
        assertEquals(0,list.getFirstVisiblePosition());
        Runnable oldTick=getField(activity,"advanceSchedule");
        activity.onBackPressed();
        oldTick.run();
        settle();
        assertEquals("TV 5",rowName(0));
        assertNull(getField(activity,"scheduleChannel"));
        assertTrue(IptvStore.readChecked(activity).favorites.isEmpty());
    }

    @Test @Config(qualifiers="ru-w533dp-h853dp-port-hdpi")
    public void pagingAcrossBoundaryAndReturningFromFiltersKeepsFocus() throws Exception {
        StringBuilder input=new StringBuilder("#EXTM3U\n");
        for (int i=0;i<207;i++) input.append("#EXTINF:-1,Station ").append(i)
                .append("\nhttps://example.test/").append(i).append(".m3u8\n");
        document(1,input.toString());
        assertEquals(207,(int)getField(activity,"total"));
        assertEquals(5,list.getCount());
        for(int i=0;i<19;i++) dpad(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals(95,(int)getField(activity,"offset"));
        click("nextPage");
        settle();
        assertEquals(100,(int)getField(activity,"offset"));
        assertTrue(list.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_LEFT)));
        settle();
        assertEquals("Station 95",rowName(0));
        assertEquals(0,list.getSelectedItemPosition());
        assertTrue(list.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_RIGHT)));
        settle();
        assertEquals(100,(int)getField(activity,"offset"));
        for(int i=0;i<19;i++) dpad(KeyEvent.KEYCODE_DPAD_RIGHT);
        click("nextPage");
        settle();
        assertEquals(5,list.getCount());
        assertEquals("Station 200",rowName(0));
        for(int i=0;i<4;i++) dpad(KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(4,list.getSelectedItemPosition());
        dpad(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals(2,list.getCount());
        assertEquals(1,list.getSelectedItemPosition());
        assertEquals("206–207 / 207",((TextView)getField(activity,"range")).getText().toString());
        list.setSelection(1);
        click("filterButton");
        activity.onBackPressed();
        settle();
        assertEquals(1,list.getSelectedItemPosition());
        choose(1);
        settle();
        assertEquals("Station 206",IptvStore.read(activity).favorites.get(0).name);
        click("previousPage");
        settle();
        assertEquals(200,(int)getField(activity,"offset"));
        EditText search=getField(activity,"field");
        search.setText("Station 2");
        search.setText("Station 206");
        settle();
        assertEquals(1,list.getCount());
        search.setText("");
        activity.onBackPressed();
        settle();
        assertEquals(9,list.getCount());
        assertEquals(activity.getString(R.string.iptv_check_favorites),rowName(4));
        assertEquals(activity.getString(R.string.iptv_folders),rowName(6));
        assertEquals(activity.getString(R.string.iptv_providers),rowName(7));
        assertEquals(activity.getString(R.string.ui_back),rowName(8));
    }

    @Test public void backOnThirdPageAlsoWorksImmediatelyAfterStarring() throws Exception {
        StringBuilder input=new StringBuilder("#EXTM3U\n");
        for(int i=0;i<205;i++) input.append("#EXTINF:-1,Station ").append(i)
                .append("\nhttp://tv.example/").append(i).append(".m3u8\n");
        document(1,input.toString());
        click("nextPage");
        settle();
        click("nextPage");
        settle();
        assertEquals("Station 10",rowName(0));
        list.setSelection(3);
        choose(3);
        activity.onBackPressed();
        settle();
        assertEquals("1 из 205",rowValue(0));
        assertEquals("https://tv.example/13.m3u8",IptvStore.readChecked(activity).favorites.get(0).url);
        choose(0);
        settle();
        assertEquals(10,(int)getField(activity,"offset"));
        assertEquals(3,list.getSelectedItemPosition());
        activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_BACK));
        activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_BACK));
        settle();
        assertEquals("1 из 205",rowValue(0));
    }

    @Test public void optionalSourceBrowsingDoesNotSelectOrChangeFavorites() throws Exception {
        reopen(address->IptvParserTest.text(address.equals(IptvSources.ORG)?
                "#EXTINF:-1 tvg-id=Demo.ru@SD,Supplement\nhttps://tv.example/s\n":playlist()),true);
        settle();
        assertEquals(32,(int)getField(activity,"total"));
        activity.onBackPressed();
        choose(1);
        assertEquals(activity.getString(R.string.iptv_org_name),rowName(2));
        choose(2);
        choose(0);
        settle();
        assertEquals(activity.getString(R.string.iptv_org_only),rowName(0));
        choose(0);
        settle();
        assertEquals(1,list.getCount());
        assertEquals("Supplement",rowName(0));
        TextView heading=getField(activity,"heading");
        assertEquals(activity.getString(R.string.iptv_org_only),heading.getText().toString());
        assertEquals("1",((TextView)getField(activity,"countLabel")).getText().toString());
        activity.onBackPressed();
        choose(0);
        settle();
        assertEquals(33,(int)getField(activity,"total"));
        activity.onBackPressed();
        choose(1);
        choose(2);
        choose(1);
        settle();
        assertEquals(activity.getString(R.string.iptv_org_enable),rowName(0));
        assertEquals(32,IptvStore.read(activity).count);
        assertTrue(IptvStore.read(activity).favorites.isEmpty());
        activity.onBackPressed();
        activity.onBackPressed();
        choose(2);
        choose(2);
        assertEquals(activity.getString(R.string.ui_cancel),rowName(0));
        activity.onBackPressed();
        choose(2);
        setField(activity,"dropSource",(IptvStore.Download)url->{
            assertEquals(IptvSources.GUIDE,url);
            throw new IOException();
        });
        choose(1);
        settle();
        assertEquals(activity.getString(R.string.iptv_guide_fail),
                ((TextView)getField(activity,"hint")).getText().toString());
        assertFalse(IptvStore.read(activity).hasGuide);
    }

    private String rowName(int position) {
        View row=list.getAdapter().getView(position,null,list);
        return ((TextView)getField(row,"name")).getText().toString();
    }

    private void assertSelectedFilter(int position,String count) {
        View row=list.getAdapter().getView(position,null,list);
        TextView value=getField(row,"value");
        assertEquals(count,value.getText().toString());
        assertNotNull(value.getCompoundDrawablesRelative()[0]);
        assertEquals(activity.getString(R.string.soft_selected)+(count.isEmpty()?"":" · "+count),
                value.getContentDescription());
        assertSame(row,list.getAdapter().getView(list.getCount()-1,row,list));
        assertNull(value.getCompoundDrawablesRelative()[0]);
        assertNull(value.getContentDescription());
    }

    private void assertToggle(int position,boolean enabled) {
        View row=list.getAdapter().getView(position,null,list);
        TextView value=getField(row,"value");
        assertEquals(View.VISIBLE,value.getVisibility());
        assertEquals("",value.getText().toString());
        assertEquals(0,value.getCompoundDrawablePadding());
        assertNotNull(value.getCompoundDrawablesRelative()[2]);
        assertEquals(activity.getString(enabled?R.string.ui_on:R.string.ui_off_64),value.getContentDescription());
        assertSame(row,list.getAdapter().getView(list.getCount()-1,row,list));
        assertNull(value.getContentDescription());
        assertNull(value.getCompoundDrawablesRelative()[2]);
    }

    private String rowValue(int position) {
        View row=list.getAdapter().getView(position,null,list);
        return ((TextView)getField(row,"value")).getText().toString();
    }

    @Test @Config(qualifiers="ru-w533dp-h853dp-port-hdpi")
    public void ratingsRequireSupportedPlaylistAndBackupAndKeepRemoteFocus() throws Exception {
        IptvFallback.setEnabled(activity,true);
        IptvRatings.setEnabled(activity,true);
        document(1,playlist());
        activity.onBackPressed();
        settle();
        assertEquals(activity.getString(R.string.iptv_use_backup),rowName(4));
        assertEquals(activity.getString(R.string.iptv_folders),rowName(5));
        assertEquals(activity.getString(R.string.iptv_providers),rowName(6));
        assertEquals(activity.getString(R.string.ui_back),rowName(7));

        // Simulate a supported catalog with no favorites. Never contact an external service.
        setField(activity,"data",new IptvStore.Snapshot(32,java.util.Collections.emptyList(),
                false,true,false,true));
        choose(1);
        activity.onBackPressed();
        settle();
        assertEquals(activity.getString(R.string.iptv_use_backup),rowName(6));
        assertToggle(6,true);
        assertEquals(activity.getString(R.string.iptv_use_ratings),rowName(7));
        assertEquals(activity.getString(R.string.ui_on)+" · "+activity.getString(R.string.iptv_ratings_local),
                rowValue(7));
        choose(7);
        settle();
        assertFalse(IptvRatings.enabled(activity));
        assertEquals(activity.getString(R.string.ui_off_64),rowValue(7));
        assertEquals(7,list.getSelectedItemPosition());
        choose(6);
        settle();
        assertFalse(IptvFallback.enabled(activity));
        assertToggle(6,false);
        assertEquals(activity.getString(R.string.iptv_folders),rowName(7));
        assertEquals(activity.getString(R.string.iptv_providers),rowName(8));
        assertEquals(activity.getString(R.string.ui_back),rowName(9));
        assertEquals(6,list.getSelectedItemPosition());
        choose(6);
        settle();
        assertEquals(activity.getString(R.string.ui_off_64),rowValue(7));
        choose(7);
        settle();
        assertTrue(IptvRatings.enabled(activity));
        assertEquals(7,list.getSelectedItemPosition());
    }

    @Test @Config(qualifiers="ru-w533dp-h853dp-port-hdpi")
    public void healthChecksFavoritesAndBackupsWithoutMarkingPlayback() throws Exception {
        document(1,"#EXTM3U\n"+
                "#EXTINF:-1 tvg-id=a,Первый\nhttps://tv.example/a\n"+
                "#EXTINF:-1 tvg-id=a,Первый\nhttps://tv.example/reserve\n"+
                "#EXTINF:-1 tvg-id=b,Второй\nhttps://tv.example/b\n"+
                "#EXTINF:-1 tvg-id=c,Третий\nhttps://tv.example/c\n");
        choose(0);
        settle();
        choose(1);
        settle();
        activity.onBackPressed();
        assertEquals(activity.getString(R.string.iptv_check_favorites),rowName(4));
        assertEquals(activity.getString(R.string.iptv_use_backup),rowName(5));
        IptvFallback.setEnabled(activity,true);
        choose(5);
        assertFalse(IptvFallback.enabled(activity));
        java.util.Set<String> calls=java.util.concurrent.ConcurrentHashMap.newKeySet();
        Function<String,IptvHealth.Result> fake=url->{
            calls.add(url);
            return url.endsWith("/reserve") ? new IptvHealth.Result(0,0) :
                    new IptvHealth.Result(R.string.iptv_gone,410);
        };
        setField(activity,"probe",fake);
        choose(4);
        for(int i=0;i<200 && getField(activity,"checks")!=null;i++) {
            Thread.sleep(5);
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertNull(getField(activity,"checks"));
        assertEquals(3,calls.size());
        assertFalse(calls.contains("https://tv.example/c"));
        assertEquals(activity.getString(R.string.iptv_check_summary,1,2,1),
                ((TextView)getField(activity,"hint")).getText().toString());
        assertEquals("Первый",rowName(0));
        View row=list.getAdapter().getView(0,null,list);
        TextView value=getField(row,"value");
        assertTrue(value.getText().toString().contains("410"));
        assertTrue(value.getText().toString().contains(activity.getString(R.string.iptv_ok_source)));
        assertTrue(value.getText().toString().contains(activity.getString(R.string.iptv_sources_count,1)));
        row.measure(View.MeasureSpec.makeMeasureSpec(655,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        row.layout(0,0,row.getMeasuredWidth(),row.getMeasuredHeight());
        assertTrue(value.getLineCount()>0);
        for(int i=0;i<value.getLineCount();i++) assertEquals(0,value.getLayout().getEllipsisCount(i));
        assertFalse(IptvStore.page(activity,"","","",false,false,0,10).items.get(1).unavailable);
        assertEquals(activity.getString(R.string.iptv_check_again),rowName(2));
        activity.onBackPressed();
        settle();
        assertEquals(4,list.getSelectedItemPosition());
        assertEquals(2,IptvStore.read(activity).favorites.size());
        IptvFallback.setEnabled(activity,true);
    }

    @Test public void successfulCheckRoutesNextPreviewToTheMatchingMirror() throws Exception {
        document(1,"#EXTM3U\n"+
                "#EXTINF:-1 tvg-id=a,News\nhttps://tv.example/main\n"+
                "#EXTINF:-1 tvg-id=a,News\nhttps://tv.example/slow\n"+
                "#EXTINF:-1 tvg-id=a,News\nhttps://tv.example/working\n");
        choose(0);
        settle();
        activity.onBackPressed();
        IptvFallback.setEnabled(activity,true);
        Function<String,IptvHealth.Result> fake=url->new IptvHealth.Result(
                url.endsWith("/working")?0:R.string.iptv_timeout,0);
        setField(activity,"probe",fake);
        choose(4);
        for(int i=0;i<200 && getField(activity,"checks")!=null;i++) {
            Thread.sleep(5);
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertNull(getField(activity,"checks"));
        activity.onBackPressed();
        settle();
        IptvStore.Channel ch=IptvStore.read(activity).favorites.get(0);
        assertEquals("https://tv.example/working",new IptvFallback(ch,true).url());
        assertEquals("https://tv.example/main",ch.url);
        choose(5);
        assertFalse(new IptvFallback(ch,true).isBackup());
        IptvFallback.setEnabled(activity,true);
    }

    @Test public void leavingHealthInterruptsNetworkAndDiscardsOldResults() throws Exception {
        document(1,playlist());
        choose(0);
        settle();
        activity.onBackPressed();
        for (boolean pause:new boolean[]{false,true}) {
            CountDownLatch started=new CountDownLatch(1),interrupted=new CountDownLatch(1);
            Function<String,IptvHealth.Result> fake=url->{
                started.countDown();
                try { new CountDownLatch(1).await(5,TimeUnit.SECONDS); }
                catch (InterruptedException stopped) { interrupted.countDown(); }
                return new IptvHealth.Result(0,0);
            };
            setField(activity,"probe",fake);
            choose(4);
            assertTrue(started.await(2,TimeUnit.SECONDS));
            if (pause) screen.pause().resume();
            else activity.onBackPressed();
            assertTrue(interrupted.await(2,TimeUnit.SECONDS));
            settle();
            assertNull(getField(activity,"checks"));
            assertEquals(activity.getString(R.string.iptv_check_favorites),rowName(4));
            assertEquals(4,list.getSelectedItemPosition());
        }
    }

    @Test public void russianRegionFirstThenLocalizedAlphabetAndRemoteFacetJumps() throws Exception {
        String[] regions={"DE","US","RU","AT","IT","BR","CA","ES","FR","CN","JP","IN",""};
        StringBuilder input=new StringBuilder("#EXTM3U\n");
        for(int i=0;i<regions.length;i++)
            input.append("#EXTINF:-1 tvg-country=\"").append(regions[i]).append("\" group-title=\"Group ")
                .append(i).append("\",Demo ").append(i).append("\nhttps://example.test/").append(i).append(".m3u8\n");
        document(1,input.toString());
        click("filterButton");
        chooseRow(activity.getString(R.string.iptv_country));
        settle();
        assertEquals(activity.getString(R.string.iptv_all),rowName(0));
        assertEquals("Россия",rowName(1));
        assertEquals("Австрия",rowName(2));
        assertEquals(activity.getString(R.string.iptv_unknown),rowName(list.getCount()-2));
        for(int choice=0;choice<2;choice++){
            if(choice==1) {
                activity.onBackPressed();
                choose(1);
                settle();
            }
            assertTrue(list.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_RIGHT)));
            assertEquals(10,list.getSelectedItemPosition());
            assertTrue(list.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_LEFT)));
            assertEquals(0,list.getSelectedItemPosition());
        }
    }

    @Test @Config(qualifiers="ru-w533dp-h853dp-port-hdpi")
    public void countrySearchByLocalizedNameAndCodePreservesChannelQueryAndSelection() throws Exception {
        document(1,"#EXTM3U\n"+
                "#EXTINF:-1 tvg-country=RU,Эфир 1\nhttps://example.test/1\n"+
                "#EXTINF:-1 tvg-country=US,Эфир 2\nhttps://example.test/2\n"+
                "#EXTINF:-1 tvg-country=US,Другой\nhttps://example.test/3\n");
        EditText channels=getField(activity,"field");
        channels.setText("Эфир");
        settle();
        assertEquals(2,list.getCount());
        click("filterButton");
        chooseRow(activity.getString(R.string.iptv_country));
        settle();
        EditText countries=getField(activity,"field");
        assertEquals("",countries.getText().toString());
        String usa=rowName(2);
        assertTrue(list.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_MENU)));
        assertTrue(countries.hasFocus());
        for (String query:new String[]{"оссИ","rU"}) {
            countries.setText(query);
            settle();
            assertEquals(1,list.getCount());
            assertEquals("Россия",rowName(0));
        }
        countries.setText("uS");
        settle();
        assertEquals(1,list.getCount());
        assertEquals(usa,rowName(0));
        countries.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        assertTrue(list.hasFocus());
        choose(0);
        chooseRow(activity.getString(R.string.ui_apply));
        assertEquals("Эфир",((EditText)getField(activity,"field")).getText().toString());
        assertEquals(1,list.getCount());
        assertEquals("Эфир 2",rowName(0));

        click("filterButton");
        chooseRow(activity.getString(R.string.iptv_country));
        settle();
        countries=getField(activity,"field");
        assertEquals("",countries.getText().toString());
        assertEquals(usa,rowName(list.getSelectedItemPosition()));
        countries.setText("нет такой страны");
        settle();
        assertEquals(0,list.getCount());
        assertEquals(activity.getString(R.string.iptv_no_countries),
                ((TextView)getField(activity,"hint")).getText().toString());
        android.widget.LinearLayout bar=getField(activity,"searchBar");
        assertTrue(bar.getChildAt(1).performClick());
        settle();
        assertEquals("",countries.getText().toString());
        assertEquals(View.GONE,bar.getChildAt(1).getVisibility());
        assertEquals(4,list.getCount());
        assertEquals(activity.getString(R.string.iptv_all),rowName(0));
        assertEquals(usa,rowName(list.getSelectedItemPosition()));
        assertEquals(activity.getString(R.string.ui_back),rowName(3));
        countries.setText("RU");
        settle();
        activity.onBackPressed();
        assertEquals(activity.getString(R.string.iptv_country),rowName(1));
        activity.onBackPressed();
        settle();
        assertEquals("Эфир",((EditText)getField(activity,"field")).getText().toString());
        assertEquals(1,list.getCount());
        assertEquals("Эфир 2",rowName(0));
    }

    @Test public void categorySearchUsesCountryAndKeepsChannelQueryAfterSelection() throws Exception {
        document(1,"#EXTM3U\n"+
                "#EXTINF:-1 tvg-country=RU group-title=\"Местный спорт\",Дон 1\nhttps://example.test/1\n"+
                "#EXTINF:-1 tvg-country=RU group-title=\"Местный спорт\",Волга\nhttps://example.test/2\n"+
                "#EXTINF:-1 tvg-country=RU group-title=\"Новости\",Дон 2\nhttps://example.test/3\n"+
                "#EXTINF:-1 tvg-country=US group-title=\"Другой спорт\",Дон 3\nhttps://example.test/4\n");
        EditText channels=getField(activity,"field");
        channels.setText("Дон");
        settle();
        assertEquals(3,list.getCount());
        click("filterButton");
        chooseRow(activity.getString(R.string.iptv_country));
        settle();
        assertEquals("",((EditText)getField(activity,"field")).getText().toString());
        assertEquals("Россия",rowName(1));
        choose(1);
        chooseRow(activity.getString(R.string.iptv_category));
        settle();
        EditText categories=getField(activity,"field");
        assertEquals("",categories.getText().toString());
        assertTrue(list.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_MENU)));
        assertTrue(categories.hasFocus());
        categories.setText("сПоР");
        settle();
        assertEquals(1,list.getCount());
        assertEquals("Местный спорт",rowName(0));
        categories.setText("не существует");
        settle();
        assertEquals(0,list.getCount());
        assertEquals(activity.getString(R.string.iptv_no_categories),
                ((TextView)getField(activity,"hint")).getText().toString());
        android.widget.LinearLayout bar=getField(activity,"searchBar");
        assertTrue(bar.getChildAt(1).performClick());
        settle();
        assertEquals("",categories.getText().toString());
        assertEquals(View.GONE,bar.getChildAt(1).getVisibility());
        assertEquals(4,list.getCount());
        assertEquals(activity.getString(R.string.iptv_all),rowName(0));
        assertEquals("Местный спорт",rowName(1));
        assertEquals("Новости",rowName(2));
        assertEquals(activity.getString(R.string.ui_back),rowName(3));
        categories.setText("СпОр");
        settle();
        categories.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        assertTrue(list.hasFocus());
        choose(0);
        chooseRow(activity.getString(R.string.ui_apply));
        assertEquals("Дон",((EditText)getField(activity,"field")).getText().toString());
        assertEquals(1,list.getCount());
        assertEquals("Дон 1",rowName(0));
    }

    @Test @Config(qualifiers="ru-w533dp-h853dp-port-hdpi")
    public void backFromCategorySearchPreservesAppliedCategoryAndChannelText() throws Exception {
        document(1,playlist());
        EditText channels=getField(activity,"field");
        channels.setText("TV 3");
        settle();
        assertEquals(3,list.getCount());
        click("filterButton");
        chooseRow(activity.getString(R.string.iptv_category));
        settle();
        choose(2); // Sports
        chooseRow(activity.getString(R.string.ui_apply));
        assertEquals(1,list.getCount());
        assertEquals("TV 30",rowName(0));
        click("filterButton");
        chooseRow(activity.getString(R.string.iptv_category));
        settle();
        EditText categories=getField(activity,"field");
        categories.setText("oCa");
        settle();
        assertEquals(1,list.getCount());
        assertEquals("Local",rowName(0));
        activity.onBackPressed();
        assertEquals(activity.getString(R.string.iptv_category),rowName(2));
        chooseRow(activity.getString(R.string.iptv_category));
        settle();
        assertEquals("",((EditText)getField(activity,"field")).getText().toString());
        assertEquals("Sports",rowName(list.getSelectedItemPosition()));
        activity.onBackPressed();
        activity.onBackPressed();
        settle();
        assertEquals("TV 3",((EditText)getField(activity,"field")).getText().toString());
        assertEquals(1,list.getCount());
        assertEquals("TV 30",rowName(0));
    }

    @Test public void filtersCombineAndFailedChannelsCanBeShownAgain() throws Exception {
        document(1,"#EXTM3U\n#EXTINF:-1 tvg-country=RU group-title=Sports,R1\nhttps://example.test/1\n"+
                "#EXTINF:-1 tvg-country=RU group-title=Sports,R2\nhttps://example.test/2\n"+
                "#EXTINF:-1 tvg-country=RU group-title=News,R3\nhttps://example.test/3\n"+
                "#EXTINF:-1 tvg-country=US group-title=Sports,U4\nhttps://example.test/4\n");
        choose(0);
        settle();
        IptvStore.playback(activity,IptvStore.read(activity).favorites.get(0),false,IptvStore.revision());
        click("filterButton");
        chooseRow(activity.getString(R.string.iptv_country));
        settle();
        choose(1); // RU
        chooseRow(activity.getString(R.string.iptv_category));
        settle();
        choose(2); // Sports
        chooseRow(activity.getString(R.string.ui_apply));
        assertEquals(1,list.getCount());
        assertEquals("R2",rowName(0));
        assertEquals(activity.getString(R.string.iptv_filters)+" · 3",
                ((TextView)getField(activity,"filterButton")).getText().toString());
        click("filterButton");
        assertEquals(activity.getString(R.string.read_except),rowValue(0));
        chooseRow(activity.getString(R.string.read_availability));
        chooseRow(activity.getString(R.string.iptv_all));
        chooseRow(activity.getString(R.string.ui_apply));
        assertEquals(2,list.getCount());
        click("filterButton");
        chooseRow(activity.getString(R.string.read_availability));
        chooseRow(activity.getString(R.string.read_except));
        choose(3);
        chooseRow(activity.getString(R.string.ui_apply));
        assertEquals(0,list.getCount());
        click("filterButton");
        chooseRow(activity.getString(R.string.read_availability));
        chooseRow(activity.getString(R.string.iptv_all));
        chooseRow(activity.getString(R.string.ui_apply));
        assertEquals(1,list.getCount());
        choose(0);
        settle();
        assertEquals(0,list.getCount());
        click("filterButton");
        chooseRow(activity.getString(R.string.iptv_reset));
        chooseRow(activity.getString(R.string.ui_apply));
        assertEquals(4,list.getCount());
    }

    @Test public void workingFilterRequiresPositiveDataAndResetRestoresCatalog() throws Exception {
        document(1,"#EXTM3U\n#EXTINF:-1,One\nhttps://example.test/1\n"+
                "#EXTINF:-1,Two\nhttps://example.test/2\n#EXTINF:-1,Three\nhttps://example.test/3\n");
        IptvStore.Page all=IptvStore.page(activity,"","","",false,false,0,5);
        IptvAvailability.observe(all.items.get(0).id,false,IptvStore.revision());
        IptvAvailability.observe(all.items.get(2).id,true,IptvStore.revision());
        click("filterButton");
        chooseRow(activity.getString(R.string.read_availability));
        chooseRow(activity.getString(R.string.iptv_working_only));
        assertFalse((boolean)getField(activity,"availableOnly"));
        chooseRow(activity.getString(R.string.ui_apply));
        assertEquals(1,list.getCount());
        assertEquals("Three",rowName(0));
        click("filterButton");
        chooseRow(activity.getString(R.string.iptv_reset));
        chooseRow(activity.getString(R.string.ui_apply));
        assertEquals(3,list.getCount());
    }

    @Test public void secondUsbFileAddsAListWithoutReplacingTheFirst()throws Exception{
        document(1,playlist());
        try(android.database.sqlite.SQLiteDatabase db=IptvStore.open(activity)){
            assertEquals(0,android.database.DatabaseUtils.queryNumEntries(db,"channels","url LIKE '%example.test%'",null));
        }
        choose(0);settle();
        activity.onBackPressed();
        document(1,"#EXTM3U\n#EXTINF:-1 tvg-id=own,Мой канал\nhttps://local.example/live/one.m3u8\n");
        assertEquals(33,(int)getField(activity,"total"));
        assertEquals(2,IptvProviders.list(activity).size());
        assertEquals("TV 0",IptvStore.readChecked(activity).favorites.get(0).name);
    }

    @Test public void ownPlaylistFromPickerSurvivesReopeningAndFailedDropTvReplacement() throws Exception {
        reopen(this::sampleDrop,true);
        settle();
        activity.onBackPressed();
        ResolveInfo picker=new ResolveInfo();
        picker.activityInfo=new ActivityInfo();
        picker.activityInfo.name="Picker";
        picker.activityInfo.packageName="example.picker";
        picker.activityInfo.exported=true;
        shadowOf(activity.getPackageManager()).addResolveInfoForIntent(
                new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),
                picker);
        chooseRow(activity.getString(R.string.iptv_providers));
        chooseRow("DropTV");
        chooseRow(activity.getString(R.string.iptv_provider_replace));
        choose(1);
        settle();
        choose(0);
        var request=shadowOf(activity).getNextStartedActivityForResult();
        assertNotNull(request);
        assertEquals(Intent.ACTION_OPEN_DOCUMENT,request.intent.getAction());
        String stream="https://example.test/live/one.m3u8?key=sample&quality=hd";
        document(request.requestCode,"#EXTM3U\n#EXTINF:-1 tvg-id=own,Мой канал\n"+stream+"\n");
        assertEquals(1,list.getCount());
        assertEquals("Мой канал",rowName(0));
        choose(0);
        settle();
        reopen(url->IptvParserTest.text(playlist()+"#EXTINF:-1,Truncated\n"),false);
        settle();
        assertEquals("1 из 1",rowValue(0));
        choose(1);
        assertEquals("DropTV · IPTVMIR",rowName(2));
        choose(2);
        choose(1);
        settle();
        assertEquals(activity.getString(R.string.iptv_import_error),
                ((TextView)getField(activity,"hint")).getText().toString());
        reopen(url->{throw new AssertionError("Unexpected DropTV download");},true);
        settle();
        IptvStore.Snapshot saved=IptvStore.readChecked(activity);
        assertFalse(saved.ratingsSupported);
        assertFalse(saved.canRefresh);
        assertFalse(saved.autoRefresh);
        assertEquals(stream,saved.favorites.get(0).url);
        choose(0);
        settle();
        assertEquals(1,list.getCount());
        assertEquals("Мой канал",rowName(0));
    }

    @Test public void dailyRefreshSwitchForRemoteSourcePersists() throws Exception {
        IptvStore.importUrl(activity,false,"https://example.test/list.m3u",
                url->new ByteArrayInputStream(playlist().getBytes(StandardCharsets.UTF_8)));
        screen.pause().stop().destroy();
        screen=Robolectric.buildActivity(IptvSettingsActivity.class).setup();
        activity=screen.get();
        list=getField(activity,"list");
        settle();
        assertFalse(IptvStore.read(activity).autoRefresh);
        choose(4);
        settle();
        assertTrue(IptvStore.read(activity).autoRefresh);
        choose(4);
        settle();
        assertFalse(IptvStore.read(activity).autoRefresh);
    }

    @Test public void rejectedUrlCancelledPickerAndInvalidFileKeepPriorPlaylist() throws Exception {
        document(1,playlist());
        activity.onBackPressed();
        choose(1);
        choose(0);
        EditText address=getField(activity,"field");
        address.setText("http://public.example.test/my-file?token=private");
        choose(0);
        assertFalse(((TextView)getField(activity,"hint")).getText().toString().contains("private"));
        assertFalse(address.isSaveEnabled());
        activity.onBackPressed();
        choose(1);
        settle();
        activity.onActivityResult(1,Activity.RESULT_CANCELED,null);
        assertNull(shadowOf(activity).getNextStartedActivityForResult());
        assertNull(shadowOf(activity).getLastRequestedPermission());
        document(1,"not a playlist");
        assertEquals(32,IptvStore.read(activity).count);
        assertEquals(activity.getString(R.string.iptv_import_error),
                ((TextView)getField(activity,"hint")).getText().toString());
    }

    private void capture(String name) throws Exception {
        shadowOf(Looper.getMainLooper()).idleFor(420,TimeUnit.MILLISECONDS);
        IptvAirMenuTest.frame(getField(activity,"overlay"),"finish-"+name);
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void finishSelection() throws Exception {
        setField(activity,"paused",true);
        document(1,"#EXTM3U\n"+
                "#EXTINF:-1 tvg-id=a group-title=\"Новости\",Панорама\nhttps://tv.example/a\n"+
                "#EXTINF:-1 tvg-id=a group-title=\"Новости\",Панорама\nhttps://tv.example/reserve\n"+
                "#EXTINF:-1 tvg-id=b group-title=\"Документальные\",Путешествия и приключения\nhttps://tv.example/b\n"+
                "#EXTINF:-1 tvg-id=c group-title=\"Спорт\",Арена\nhttps://tv.example/c\n"+
                "#EXTINF:-1 tvg-id=d group-title=\"Культура\",Галерея\nhttps://tv.example/d\n");
        for(int i=0;i<3;i++){choose(i);settle();}
        list.setSelection(1);
        capture("channels");
        click("filterButton");
        capture("filters");
        choose(1);
        settle();
        capture("categories");
        EditText search=getField(activity,"field");
        search.setText("zzz");
        capture("nothing");
        search.setText("");
        activity.onBackPressed();
        activity.onBackPressed();
        settle();
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(activity,"home");
        Function<String,IptvHealth.Result> fake=url->url.endsWith("/reserve") || url.endsWith("/c")
                ?new IptvHealth.Result(0,0):new IptvHealth.Result(R.string.iptv_gone,410);
        setField(activity,"probe",fake);
        chooseRow(activity.getString(R.string.iptv_check_favorites));
        for(int i=0;i<200 && getField(activity,"checks")!=null;i++) {
            Thread.sleep(5);
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertNull(getField(activity,"checks"));
        capture("health");
        IptvStore.Channel c=IptvStore.read(activity).favorites.get(0);
        long now=System.currentTimeMillis();
        java.util.List<IptvStore.Program> shows=new java.util.ArrayList<>();
        String[] names={"Погода в горах","Большое путешествие","Городские истории","Вечерние новости"};
        for(int i=0;i<names.length;i++)shows.add(new IptvStore.Program(names[i],
                now-600000L+i*1800000L,now+1200000L+i*1800000L));
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(activity,"schedule",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(String.class,c.id),
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(int.class,0));
        settle();
        capture("no-guide");
        Object rows=getField(activity,"rows");
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(rows,"clear");
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(activity,"showSchedule",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(IptvStore.Channel.class,c),
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(java.util.List.class,shows),
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(int.class,0),
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(long.class,now));
        list.setSelection(1);
        capture("schedule");
        File root=temp.newFolder("usb");
        assertTrue(new File(root,"Семейный архив").mkdir());
        assertTrue(new File(root,"Каналы для гостиной.m3u8").createNewFile());
        setField(activity,"root",root);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(activity,"files",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(File.class,root),
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(File.class,null));
        settle();
        capture("usb");
    }

    @Test public void browserFiltersFilesByTypeAndRejectsEscapingRoot() throws Exception {
        File root=temp.newFolder("usb");
        assertTrue(new File(root,"channels.M3U8").createNewFile());
        assertTrue(new File(root,"guide.xml.gz").createNewFile());
        assertTrue(new File(root,"other.json").createNewFile());
        assertEquals(1,IptvFiles.list(root,root,false).size());
        assertEquals("channels.M3U8",IptvFiles.list(root,root,false).get(0).file.getName());
        assertEquals(1,IptvFiles.list(root,root,true).size());
        assertEquals("guide.xml.gz",IptvFiles.list(root,root,true).get(0).file.getName());
        File outside=temp.newFile("outside.m3u");
        assertThrows(IOException.class,()->IptvFiles.open(root,outside,false));
        assertThrows(IOException.class,()->IptvFiles.list(root,temp.getRoot(),true));
    }
}
