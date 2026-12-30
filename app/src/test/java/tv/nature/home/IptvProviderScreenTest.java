package tv.nature.home;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.security.KeyStore;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.getField;
import static org.robolectric.util.ReflectionHelpers.setField;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class IptvProviderScreenTest {
    private static final String TITLE="Горизонт";
    private static final String ADDRESS="https://fixture.example/first.m3u?token=sample";
    private ActivityController<IptvSettingsActivity> screen;
    private IptvSettingsActivity activity;
    private ListView list;
    private final AtomicInteger hits=new AtomicInteger();

    private static void freshKeys() throws Exception {
        KeyStore keys=KeyStore.getInstance("JCEKS");
        keys.load(null,null);
        IptvSecrets.testKeys(keys);
    }

    @Before public void setup() throws Exception {
        freshKeys();
        screen=Robolectric.buildActivity(IptvSettingsActivity.class);
        activity=screen.get();
        IptvStore.clear(activity);
        setField(activity,"dropSource",(IptvStore.Download)url->{
            hits.incrementAndGet();
            return IptvParserTest.text("#EXTM3U\n#EXTINF:-1,Панорама\nhttps://fixture.example/sea.m3u8\n"
                    +"#EXTINF:-1,Север\nhttps://fixture.example/north.m3u8\n");
        });
        screen.setup();
        screen.windowFocusChanged(true);
        list=getField(activity,"list");
        settle();
        choose(R.string.iptv_providers);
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
        for(int i=0;i<6;i++) {
            worker.submit(()->{}).get(8,TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
            if(!((boolean)getField(activity,"busy")) && getField(activity,"pageRequest")==null)return;
        }
        fail("IPTV UI did not settle");
    }

    private String row(int i,String field) {
        View row=list.getAdapter().getView(i,null,list);
        return ((TextView)getField(row,field)).getText().toString();
    }

    private void choose(int label) throws Exception {choose(activity.getString(label));}

    private void choose(String label) throws Exception {
        for(int i=0;i<list.getCount();i++)if(row(i,"name").equals(label)){
            assertTrue(list.performItemClick(list.getAdapter().getView(i,null,list),i,i));
            settle();
            return;
        }
        fail("Missing IPTV menu entry "+label);
    }

    private EditText input(int index) {
        LinearLayout form=getField(activity,"providerForm");
        return (EditText)form.getChildAt(index);
    }

    private void remote(int code) throws Exception {
        activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,code));
        activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,code));
        settle();
    }

    private String hint() {return ((TextView)getField(activity,"hint")).getText().toString();}

    private void add(String name,String url) throws Exception {
        choose(R.string.iptv_provider_add);
        choose("M3U · M3U8");
        input(0).setText(name);
        EditText address=input(1);
        address.setText(url);
        choose(R.string.iptv_connect);
        assertEquals("",address.getText().toString());
        assertNull(getField(activity,"providerForm"));
        assertEquals(0,activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE);
    }

    @Test public void remoteNavigatesBetweenSourcesAndBackWithoutStartingPhoneSession() throws Exception {
        assertEquals(activity.getString(R.string.iptv_provider_add),row(0,"name"));
        assertEquals(activity.getString(R.string.iptv_phone),row(1,"name"));
        assertTrue(list.hasFocus());
        remote(KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(1,list.getSelectedItemPosition());
        remote(KeyEvent.KEYCODE_DPAD_UP);
        assertEquals(0,list.getSelectedItemPosition());
        remote(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("M3U · M3U8",row(0,"name"));
        remote(KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue(input(0).hasFocus());
        remote(KeyEvent.KEYCODE_BACK);
        assertEquals("M3U · M3U8",row(0,"name"));
        remote(KeyEvent.KEYCODE_BACK);
        assertEquals(activity.getString(R.string.iptv_provider_add),row(0,"name"));
        remote(KeyEvent.KEYCODE_BACK);
        assertEquals(activity.getString(R.string.iptv_providers),row(list.getSelectedItemPosition(),"name"));
        assertFalse(activity.isFinishing());
        assertNull(getField(activity,"phone"));
        assertEquals(0,hits.get());
    }

    @Test public void invalidPrivateInputsStayLocalAndAreClearedOnBack() throws Exception {
        choose(R.string.iptv_provider_add);
        choose("M3U · M3U8");
        assertNotEquals(0,activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE);
        EditText address=input(1);
        assertFalse(address.isSaveEnabled());
        assertEquals(InputType.TYPE_TEXT_VARIATION_PASSWORD,address.getInputType()&InputType.TYPE_MASK_VARIATION);
        input(0).setText(TITLE);
        address.setText("invalid-address");
        choose(R.string.iptv_connect);
        assertEquals(activity.getString(R.string.iptv_import_error),hint());
        remote(KeyEvent.KEYCODE_BACK);
        assertEquals("",address.getText().toString());
        choose("Xtream Codes");
        input(0).setText(TITLE);
        input(1).setText("http://fixture.example");
        EditText login=input(2),password=input(3);
        login.setText("demo");
        password.setText("sample");
        assertFalse(password.isSaveEnabled());
        assertEquals(InputType.TYPE_TEXT_VARIATION_PASSWORD,password.getInputType()&InputType.TYPE_MASK_VARIATION);
        choose(R.string.iptv_connect);
        assertEquals(activity.getString(R.string.iptv_format),hint());
        remote(KeyEvent.KEYCODE_BACK);
        assertEquals("",password.getText().toString());
        assertEquals("",login.getText().toString());
        assertEquals(0,activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE);
        assertEquals(0,hits.get());
        assertTrue(IptvProviders.list(activity).isEmpty());
    }

    @Test public void personalSourceCanBeRenamedDisabledAndDeletedAfterConfirmation() throws Exception {
        add(TITLE,ADDRESS);
        IptvProviders.Entry entry=IptvProviders.list(activity).get(0);
        assertTrue(entry.id.startsWith("p:"));
        assertEquals(2,entry.channels);
        assertEquals(1,hits.get());
        choose(TITLE);
        choose(R.string.iptv_folder_rename);
        assertEquals(TITLE,input(0).getText().toString());
        String renamed="Северный берег";
        input(0).setText(renamed);
        choose(R.string.ui_select);
        assertEquals(renamed,row(list.getSelectedItemPosition(),"name"));
        choose(renamed);
        choose(R.string.watch_disable);
        assertFalse(IptvProviders.list(activity).get(0).enabled);
        assertEquals(0,IptvStore.read(activity).count);
        choose(renamed);
        choose(R.string.watch_enable);
        assertEquals(2,IptvStore.read(activity).count);
        choose(renamed);
        choose(R.string.ui_delete);
        assertEquals(activity.getString(R.string.ui_cancel),row(list.getSelectedItemPosition(),"name"));
        assertEquals("2 · 0 · 0",row(1,"value"));
        choose(R.string.ui_cancel);
        assertEquals(entry.id,IptvProviders.list(activity).get(0).id);
        choose(R.string.ui_delete);
        choose(R.string.ui_delete);
        assertTrue(IptvProviders.list(activity).isEmpty());
        assertEquals(0,IptvStore.read(activity).count);
        assertEquals(1,hits.get());
    }

    @Test public void lostKeyRequiresReentryWithoutSendingAnInvalidRequest() throws Exception {
        add(TITLE,ADDRESS);
        choose(TITLE);
        freshKeys();
        choose(R.string.ui_update);
        assertEquals(activity.getString(R.string.iptv_provider_lock),hint());
        assertEquals(1,hits.get());
        assertEquals(2,IptvProviders.list(activity).get(0).channels);
        choose(R.string.iptv_provider_replace);
        assertEquals("",input(0).getText().toString());
        input(0).setText(ADDRESS);
        choose(R.string.iptv_connect);
        assertEquals(2,hits.get());
        choose(TITLE);
        choose(R.string.ui_update);
        assertEquals(3,hits.get());
        assertEquals("",IptvProviders.list(activity).get(0).status);
    }

    @Test public void standaloneStreamNeedsNoPlaylistDownloadAndSurvivesOnlyUntilRemoval() throws Exception {
        String link="https://fixture.example/live.m3u8?token=sample";
        choose(R.string.iptv_provider_add);
        choose(R.string.iptv_hls_title);
        input(0).setText(TITLE);
        EditText address=input(1);
        assertEquals(InputType.TYPE_TEXT_VARIATION_PASSWORD,address.getInputType()&InputType.TYPE_MASK_VARIATION);
        address.setText(link);
        choose(R.string.iptv_connect);
        assertEquals("",address.getText().toString());
        assertEquals("HLS",IptvProviders.list(activity).get(0).type);
        assertEquals(link,IptvStore.readChecked(activity).favorites.get(0).url);
        choose(TITLE);
        choose(R.string.ui_delete);
        assertEquals("1 · 1 · 0",row(1,"value"));
        choose(R.string.ui_delete);
        assertTrue(IptvProviders.list(activity).isEmpty());
        assertTrue(IptvStore.readChecked(activity).favorites.isEmpty());
        assertEquals(0,hits.get());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void syntheticProviderListPreview() throws Exception {
        add(TITLE,ADDRESS);
        add("Морской бриз","https://fixture.example/second.m3u8");
        choose("Морской бриз");
        choose(R.string.watch_disable);
        assertNull(getField(activity,"phone"));
        assertNull(getField(activity,"providerForm"));
        assertEquals(TITLE,row(2,"name"));
        assertEquals("Морской бриз",row(3,"name"));
        assertEquals(activity.getString(R.string.soft_channels)+" 2\n"+activity.getString(R.string.ui_on),row(2,"value"));
        assertEquals(activity.getString(R.string.soft_channels)+" 2\n"+activity.getString(R.string.ui_off_64),row(3,"value"));
        screenshot("iptv-providers");
        choose("Морской бриз");
        choose(R.string.ui_delete);
        assertEquals(activity.getString(R.string.ui_cancel),row(list.getSelectedItemPosition(),"name"));
        screenshot("iptv-provider-confirm");
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void finishProviders() throws Exception {
        capture("empty");
        choose(R.string.iptv_provider_add);
        capture("add");
        choose("M3U · M3U8");
        input(0).setText("Семейный");
        input(1).setText("demo.invalid");
        input(1).requestFocusFromTouch();
        capture("m3u");
        choose(R.string.iptv_connect);
        capture("invalid");
        remote(KeyEvent.KEYCODE_BACK);
        choose("Xtream Codes");
        input(0).setText("Кино и спорт");
        input(1).setText("https://tv.example");
        input(2).setText("demo");
        input(3).setText("demo");
        input(3).requestFocusFromTouch();
        capture("xtream");
        remote(KeyEvent.KEYCODE_BACK);
        remote(KeyEvent.KEYCODE_BACK);
        add(TITLE,ADDRESS);
        add("Спорт и путешествия всей семьёй","https://fixture.example/second.m3u8");
        choose("Спорт и путешествия всей семьёй");
        choose(R.string.watch_disable);
        list.setSelection(2);
        capture("providers");
        choose(TITLE);
        capture("provider");
        choose(R.string.iptv_folder_rename);
        capture("rename");
        remote(KeyEvent.KEYCODE_BACK);
        choose(R.string.iptv_guide);
        input(0).setText("invalid");
        capture("xmltv");
        remote(KeyEvent.KEYCODE_BACK);
        choose(R.string.ui_delete);
        capture("delete");
        assertEquals(activity.getString(R.string.ui_cancel),row(list.getSelectedItemPosition(),"name"));
        choose(R.string.ui_cancel);
        remote(KeyEvent.KEYCODE_BACK);
        assertEquals(2,hits.get());
        choose(TITLE);
        setField(activity,"dropSource",(IptvStore.Download)url->{throw new java.io.IOException();});
        choose(R.string.ui_update);
        settle();
        remote(KeyEvent.KEYCODE_BACK);
        settle();
        capture("failed");
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void finishOfflinePhone() throws Exception {
        android.widget.FrameLayout overlay=getField(activity,"overlay");
        IptvPhoneShare share=new IptvPhoneShare(activity,overlay,new IptvPhoneShare.Host(){
            public void closed(){}
            public void add(String id,java.util.function.BooleanSupplier cancel,java.util.function.Consumer<Boolean> done){
                fail("No import in a visual test");
            }
        },(ignored,size)->IptvPhoneShare.encode("DEMO ONLY",size));
        share.attach();
        try {
            IptvPhoneSession flow=new IptvPhoneSession("demo.invalid",()->0L);
            share.ready(flow);
            capture("qr");
            setField(flow,"proposal","org");
            share.proposed();
            capture("approval");
            assertTrue(((TextView)getField(share,"cancel")).isFocused());
            share.ended(null);
            capture("offline");
        } finally {share.close();}
    }

    private void checkFields(int w,int h) throws Exception {
        choose(R.string.iptv_provider_add);
        choose("Xtream Codes");
        input(0).setText("Familienfernsehen und Dokumentarfilme");
        input(1).setText("https://tv.example");
        input(2).setText("demo");
        input(3).setText("demo");
        input(3).requestFocusFromTouch();
        shadowOf(Looper.getMainLooper()).idleFor(500,TimeUnit.MILLISECONDS);
        View overlay=getField(activity,"overlay");
        IptvAirMenuTest.frame(overlay,"finish-size-"+w+"x"+h,w,h);
        android.graphics.Rect visible=new android.graphics.Rect();
        assertTrue(input(3).hasFocus());
        assertTrue(input(3).getGlobalVisibleRect(visible));
        assertEquals(input(3).getHeight(),visible.height());
        assertNotNull(input(3).getCompoundDrawablesRelative()[0]);
        assertTrue(input(3).getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod);
        assertTrue("No action space "+list.getHeight(),list.getHeight()>=input(3).getHeight());
        assertEquals(activity.getString(R.string.ui_back),row(list.getCount()-1,"name"));
        EditText old=input(3);
        remote(KeyEvent.KEYCODE_BACK);
        assertEquals("",old.getText().toString());
        assertNull(old.getCompoundDrawablesRelative()[0]);
        assertNull(getField(activity,"providerForm"));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(qualifiers="de-w640dp-h360dp-land-xhdpi")
    public void finishCompact() throws Exception {
        screen.pause().stop().destroy();
        screen=null;
        float old=org.robolectric.RuntimeEnvironment.getFontScale();
        try {
            org.robolectric.RuntimeEnvironment.setFontScale(1.3f);
            setup();
            checkFields(1280,720);
        } finally {org.robolectric.RuntimeEnvironment.setFontScale(old);}
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(qualifiers="ru-w960dp-h540dp-land-mdpi")
    public void finishLowResolution() throws Exception { checkFields(960,540); }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(qualifiers="ru-w1280dp-h800dp-land-mdpi")
    public void finishWide() throws Exception { checkFields(1280,800); }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(qualifiers="ru-w960dp-h540dp-land-xxxhdpi")
    public void finishUltra() throws Exception { checkFields(3840,2160); }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(qualifiers="ru-w540dp-h960dp-port-xhdpi")
    public void finishPortrait() throws Exception { checkFields(1080,1920); }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void finishLanguages() throws Exception {
        android.content.SharedPreferences prefs=activity.getSharedPreferences("ui_language",0);
        String original=prefs.getString("locale",null);
        try {
            for (String code:new String[]{"en","de","uk","pl","zh-CN","zh-TW","ru"}) {
                screen.pause().stop().destroy();
                screen=null;
                prefs.edit().putString("locale",code).commit();
                setup();
                assertEquals(code,UiLanguage.code());
                choose(R.string.iptv_provider_add);
                choose("Xtream Codes");
                input(0).setText("TV Demo");
                input(1).setText("https://tv.example");
                input(2).setText("demo");
                input(3).setText("demo");
                input(3).requestFocusFromTouch();
                shadowOf(Looper.getMainLooper()).idleFor(500,TimeUnit.MILLISECONDS);
                View overlay=getField(activity,"overlay");
                if ("en".equals(code) || "pl".equals(code)) {
                    screenshot("finish-lang-"+code,"en".equals(code)?0xfff9fafc:0xff0a1624);
                } else IptvAirMenuTest.frame(overlay,"finish-lang-"+code);
                for (int i=0;i<4;i++) {
                    assertNotNull(input(i).getCompoundDrawablesRelative()[0]);
                    assertTrue(input(i).getWidth()-input(i).getCompoundPaddingLeft()>
                            input(i).getWidth()/2);
                }
                assertEquals(2,list.getCount());
                assertEquals(activity.getString(R.string.ui_back),row(1,"name"));
                assertTrue(input(3).hasFocus());
            }
        } finally {
            prefs.edit().putString("locale",original).commit();
            UiLanguage.wrap(org.robolectric.RuntimeEnvironment.getApplication());
        }
    }

    private void capture(String name) throws Exception {
        shadowOf(Looper.getMainLooper()).idleFor(420,TimeUnit.MILLISECONDS);
        IptvAirMenuTest.frame(getField(activity,"overlay"),"finish-"+name);
    }

    private void screenshot(String scene) throws Exception { screenshot(scene,0xff38657c); }

    private void screenshot(String scene,int background) throws Exception {
        shadowOf(Looper.getMainLooper()).idleFor(500,TimeUnit.MILLISECONDS);
        View overlay=getField(activity,"overlay");
        int w=1920,h=1080;
        overlay.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        overlay.layout(0,0,w,h);
        Bitmap frame=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        frame.eraseColor(background);
        overlay.draw(new Canvas(frame));
        try(FileOutputStream file=new FileOutputStream(new File(System.getProperty("tv.previews"),scene+".png"))) {
            assertTrue(frame.compress(Bitmap.CompressFormat.PNG,100,file));
        } finally {
            frame.recycle();
        }
    }
}
