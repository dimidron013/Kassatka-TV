package tv.nature.home;

import android.app.Application;
import android.content.*;
import android.view.*;
import android.widget.*;
import android.os.Looper;
import java.io.*;
import java.util.*;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, application=Application.class, qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class OptionsTest {
    Application context = RuntimeEnvironment.getApplication();
    SharedPreferences p=context.getSharedPreferences("MainActivity",0);
    SettingsCopy.Plan parse(String json) throws Exception {
        return SettingsCopy.decode(context,new ByteArrayInputStream(json.getBytes("UTF-8")));
    }
    @Before public void seed(){
        p.edit().putString("weather_city","Батайск").putBoolean("weather_visible",false)
        .putString("favorite_packages","sample.two,sample.one").putInt("wallpaper_index",6)
        .putBoolean("catalog_hidden.sample.two",true).putBoolean("catalog_hidden.mediatek.factorymenu.ui",false)
        .putBoolean("ocean_introduced",true).putString("custom_wallpapers","/private/secret.mp4").commit();
        ScreenSaverPrefs.get(context).edit().putInt("minutes",15).putInt("volume",20).commit();
    }
    @Test public void wallpaperCopySupportsPreviousAndCurrentSettings() throws Exception {
        p.edit().putInt(WallpaperOptions.DIM,60).putInt(WallpaperOptions.MINUTES,180).apply();
        JSONObject data = new JSONObject(SettingsCopy.encode(context));
        p.edit().remove(WallpaperOptions.DIM).remove(WallpaperOptions.MINUTES).apply();
        parse(data.toString()).apply(context);
        assertEquals(60,p.getInt(WallpaperOptions.DIM,-1));
        assertEquals(180,p.getInt(WallpaperOptions.MINUTES,-1));
        data.remove(WallpaperOptions.DIM);
        data.remove(WallpaperOptions.MINUTES);
        parse(data.toString()).apply(context);
        assertEquals(60,p.getInt(WallpaperOptions.DIM,-1));
        assertEquals(180,p.getInt(WallpaperOptions.MINUTES,-1));
        try {
            parse(data.put(WallpaperOptions.DIM,110).toString());
            fail("Invalid dim");
        } catch (java.io.IOException expected) {}
    }

    @Test public void copyRoundTrip() throws Exception {
        String data=SettingsCopy.encode(context);
        assertFalse(data.contains("secret"));
        assertFalse(data.contains("custom_wallpapers"));
        p.edit().putString("weather_city","Сочи").putString("favorite_packages","old.first")
            .putBoolean("catalog_hidden.sample.new",true).commit();
        ScreenSaverPrefs.get(context).edit().putInt("volume",0).commit();
        var before=p.getAll();
        SettingsCopy.Plan plan=parse(data);
        assertEquals(before,p.getAll());
        plan.apply(context);
        assertEquals("Батайск",p.getString("weather_city",""));
        assertEquals("sample.two,sample.one",p.getString("favorite_packages",""));
        assertEquals(2,plan.missing);
        assertEquals(20,ScreenSaverPrefs.volume(context));
        assertEquals("/private/secret.mp4",p.getString("custom_wallpapers",""));
        CatalogPreferences catalog=new CatalogPreferences(p);
        assertTrue(catalog.hidden("sample.two"));
        assertFalse(catalog.hidden("mediatek.factorymenu.ui"));
        assertFalse(catalog.hidden("sample.new"));
    }
    @Test public void incompatibleDevice() throws Exception {
        p.edit().putString("hdmi_name.A","Игры").commit();
        RemoteButtonConfig.setAction(context,"home","home");
        JSONObject data=new JSONObject(SettingsCopy.encode(context));
        data.put("firmware","different");
        RemoteButtonConfig.setAction(context,"home","system");
        p.edit().putString("hdmi_name.A","Кино").commit();
        SettingsCopy.Plan plan=parse(data.toString());
        assertEquals(1,plan.skippedKeys);assertEquals(1,plan.skippedPorts);
        plan.apply(context);
        assertEquals("system",RemoteButtonConfig.action(context,"home"));
        assertEquals("Кино",p.getString("hdmi_name.A",""));
    }
    @Test public void badInputNeverApplies() throws Exception {
        String json=SettingsCopy.encode(context);
        var before=p.getAll();
        for(String bad:new String[]{"", "{}", json+"x",json.replaceFirst("\\{","{\\\"version\\\":1,"),
                new JSONObject(json).put("version",3).toString(),
                new JSONObject(json).put(WatchNext.DAYS,17).toString(),
                new JSONObject(json).put(WatchNext.SOURCE+"../bad",true).toString(),
                new JSONObject(json).put(ScreenSaverPrefs.EXCLUDE+"sample.bad","yes").toString(),
                new JSONObject(json).put(ScreenSaverPrefs.HOME_ONLY,1).toString(),
                new JSONObject(json).put("volume",900).toString(),
                new JSONObject(json).put("minutes","30").toString(),
                new JSONObject(json).put("weather_visible",1).toString(),
                new JSONObject(json).put("remote.93:1:24:5","timers").toString(),
                new JSONObject(json).put("favorite_packages","foo,foo").toString(),
                new JSONObject(json).put("custom_wallpapers","file").toString(),
                new String(new char[SettingsCopy.LIMIT+1])}){
            assertThrows(IOException.class,()->parse(bad));
            assertEquals(before,p.getAll());
        }
    }
    @Test public void extendedCopyRestoresShelvesAndSaverWithoutPrivateData() throws Exception {
        p.edit().putBoolean(WatchNext.ENABLED,false).putBoolean(WatchNext.SYSTEM,true)
                .putBoolean(ContextShelf.ENABLED,false).putBoolean(TileReflection.ENABLED,false)
                .putBoolean(WatchNext.SOURCE+"sample.one",false).putInt(WatchNext.DAYS,7)
                .putBoolean(LampaChannels.Group.HISTORY.key,true).putString("password","PRIVATE").commit();
        SharedPreferences saver=ScreenSaverPrefs.get(context);
        saver.edit().putBoolean(ScreenSaverPrefs.HOME_ONLY,true)
                .putBoolean(ScreenSaverPrefs.EXCLUDE+"sample.two",true).commit();
        String data=SettingsCopy.encode(context);
        assertEquals(2,new JSONObject(data).getInt("version"));
        assertFalse(data.contains("PRIVATE"));
        p.edit().clear().putBoolean(WatchNext.SOURCE+"sample.other",false).commit();
        saver.edit().clear().putBoolean(ScreenSaverPrefs.EXCLUDE+"sample.other",true).commit();
        parse(data).apply(context);
        assertFalse(WatchNext.enabled(p));
        assertFalse(TileReflection.enabled(p));
        assertFalse(p.getBoolean(ContextShelf.ENABLED,true));
        assertTrue(p.getBoolean(WatchNext.SYSTEM,false));
        assertTrue(LampaChannels.Group.HISTORY.enabled(p));
        assertEquals(7,p.getInt(WatchNext.DAYS,30));
        assertFalse(WatchNext.included(p,"sample.one"));
        assertTrue(WatchNext.included(p,"sample.other"));
        assertTrue(ScreenSaverPrefs.homeOnly(context));
        assertTrue(ScreenSaverPrefs.excluded(context,"sample.two"));
        assertFalse(ScreenSaverPrefs.excluded(context,"sample.other"));
    }

    @Test public void oldBackupDoesNotResetNewSettings() throws Exception {
        JSONObject data=new JSONObject(SettingsCopy.encode(context)).put("version",1);
        for (String k:new String[]{WatchNext.ENABLED,WatchNext.SYSTEM,WatchNext.DAYS,ContextShelf.ENABLED,
                TileReflection.ENABLED,ScreenSaverPrefs.HOME_ONLY}) data.remove(k);
        for (LampaChannels.Group group:LampaChannels.Group.values()) data.remove(group.key);
        p.edit().putBoolean(WatchNext.SOURCE+"sample.hide",false).putBoolean(TileReflection.ENABLED,false)
                .putBoolean(ContextShelf.ENABLED,false).putBoolean(WatchNext.ENABLED,false).commit();
        ScreenSaverPrefs.get(context).edit().putBoolean(ScreenSaverPrefs.HOME_ONLY,true)
                .putBoolean(ScreenSaverPrefs.EXCLUDE+"sample.hide",true).commit();
        parse(data.toString()).apply(context);
        assertFalse(WatchNext.included(p,"sample.hide"));
        assertFalse(WatchNext.enabled(p));
        assertFalse(TileReflection.enabled(p));
        assertFalse(p.getBoolean(ContextShelf.ENABLED,true));
        assertTrue(ScreenSaverPrefs.homeOnly(context));
        assertTrue(ScreenSaverPrefs.excluded(context,"sample.hide"));
    }

    @Test public void hdmiState() {
        var a=new HdmiInputs.Port("A","HDMI 1",true);
        var b=new HdmiInputs.Port("B","HDMI 2",false);
        var inputs=Arrays.asList(a,b);
        p.edit().putBoolean(HdmiInputs.HIGHLIGHT,true).putString("hdmi_name.A","Компьютер").commit();
        assertEquals("Компьютер · нет сигнала",a.display(context));
        assertEquals("HDMI 2",b.display(context));
        HdmiInputs.videoReady(context,"B","wrong");
        assertEquals(0,HdmiInputs.initial(context,inputs));
        HdmiInputs.videoReady(context,"B","B");
        assertEquals(1,HdmiInputs.initial(context,inputs));
        assertEquals(0,HdmiInputs.initial(context,Collections.singletonList(a)));
        assertEquals(0,HdmiInputs.initial(context,Collections.emptyList()));
        p.edit().putBoolean(HdmiInputs.HIGHLIGHT,false).commit();
        assertEquals(0,HdmiInputs.initial(context,inputs));
    }
    @Test public void navigationAndLegacy() throws Exception {
        var before=p.getAll();
        var controller=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var activity=controller.get();
        controller.windowFocusChanged(true);
        LinearLayout rows=getField(activity.panel,"options");
        assertEquals(6,rows.getChildCount());
        for(int i=0;i<5;i++){
            View item=rows.getChildAt(i);
            assertTrue(item.requestFocusFromTouch());
            item.performClick();
            rows=getField(activity.panel,"options");
            assertEquals(i,(int)getField(activity.panel,"page"));
            TextView back=(TextView)rows.getChildAt(rows.getChildCount()-1);
            assertEquals("Назад",back.getText().toString());
            assertEquals(android.view.Gravity.CENTER,back.getGravity());
            assertTrue(back.performClick());
            assertSame(rows.getChildAt(i),rows.findFocus());
        }
        assertEquals(before,p.getAll());
        assertEquals(15,ScreenSaverPrefs.minutes(context));
        assertEquals(20,ScreenSaverPrefs.volume(context));
        rows.getChildAt(1).performClick();
        rows.getChildAt(0).performClick();
        assertEquals(SceneLibraryActivity.class.getName(),
                shadowOf(activity).getNextStartedActivity().getComponent().getClassName());
        controller.pause().resume();
        SceneLibraryTest.installSample(context);
        rows.getChildAt(4).performClick();
        Intent preview=shadowOf(activity).getNextStartedActivity();
        assertTrue(preview.getBooleanExtra(WakeVideoActivity.EXTRA_SCREENSAVER,false));
        assertEquals(20,preview.getIntExtra("wake_video_volume",-1));
        controller.pause().resume();
        activity.onBackPressed();
        rows.getChildAt(4).performClick();
        rows.getChildAt(4).performClick();
        Intent picker=shadowOf(activity).getNextStartedActivity();
        assertEquals(Intent.ACTION_CREATE_DOCUMENT,picker.getAction());
        rows.getChildAt(5).performClick();
        assertEquals(Intent.ACTION_OPEN_DOCUMENT,shadowOf(activity).getNextStartedActivity().getAction());
        activity.onActivityResult(32,0,null);
        assertEquals(before,p.getAll());
        controller.pause().stop().destroy();
    }
    @Test public void cancelImport() throws Exception {
        String data=SettingsCopy.encode(context);
        p.edit().putString("weather_city","Москва").commit();
        var controller=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var activity=controller.get();
        LinearLayout rows=getField(activity.panel,"options");
        rows.getChildAt(4).performClick();
        callInstanceMethod(activity.panel,"confirmImport",ClassParameter.from(SettingsCopy.Plan.class,parse(data)));
        rows.getChildAt(1).performClick();
        assertEquals("Москва",p.getString("weather_city",""));
        assertNull(getField(activity.panel,"importPlan"));
        controller.pause().stop().destroy();
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void longRemoteBindingWrapsAndSharesFocusWithBothLabels() {
        String key="2:3:4:5";
        RemoteButtonConfig.prefs(context).edit()
            .putString("label_"+key,"Очень длинное название физической кнопки на телевизионном пульте")
            .putString("action_"+key,"app:example.application.with.a.long.name.for.remote.assignment")
            .apply();
        var ctrl=Robolectric.buildActivity(RemoteButtonsActivity.class).setup();
        try {
            LinearLayout rows=getField(ctrl.get(),"rows");
            LinearLayout binding=rows.findViewWithTag(key);
            assertNotNull(binding);
            View root=ctrl.get().findViewById(android.R.id.content);
            root.measure(View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY));
            root.layout(0,0,1920,1080);
            assertEquals(LinearLayout.VERTICAL,binding.getOrientation());
            TextView physical=(TextView)binding.getChildAt(0);
            TextView assigned=(TextView)binding.getChildAt(1);
            assertTrue(physical.getBottom()<=assigned.getTop());
            assertTrue(assigned.getBottom()<=binding.getHeight());
            assertNotNull(assigned.getCompoundDrawablesRelative()[2]);
            assertTrue(binding.requestFocusFromTouch());
            assertEquals(SoftLight.INK,physical.getCurrentTextColor());
            assertEquals(SoftLight.SUB_INK,assigned.getCurrentTextColor());
            assertTrue(rows.getChildAt(0).requestFocusFromTouch());
            assertEquals(SoftLight.TEXT,physical.getCurrentTextColor());
            assertEquals(SoftLight.SOFT,assigned.getCurrentTextColor());
        } finally {
            ctrl.pause().stop().destroy();
        }
    }

    @Test public void weatherWallpaperRotationCanReceiveAndLoseFocus() {
        p.edit().putBoolean("auto_weather_wallpaper",true).apply();
        var ctrl=Robolectric.buildActivity(WallpaperLibraryActivity.class).setup();
        try {
            var activity=ctrl.get();
            LinearLayout rows=getField(activity,"rows");
            TextView subtitle=getField(activity,"subtitle");
            CharSequence hint=subtitle.getText();
            View rotation=rows.getChildAt(2);
            assertTrue(rotation.requestFocusFromTouch());
            assertEquals(activity.getString(R.string.ui_turn_off_weather_scenes_to),subtitle.getText().toString());
            assertTrue(rows.getChildAt(1).requestFocusFromTouch());
            assertEquals(hint.toString(),subtitle.getText().toString());
            assertTrue(p.getBoolean("auto_weather_wallpaper",false));
            ScrollView scroll=(ScrollView)rows.getParent();
            assertTrue(scroll.isVerticalScrollBarEnabled());
            int gap=Math.round(8*activity.getResources().getDisplayMetrics().density);
            assertTrue(scroll.getPaddingEnd()-scroll.getVerticalScrollbarWidth() >= gap);
        } finally {
            ctrl.pause().stop().destroy();
        }
    }

    @Test public void actualChooserAndCallbacks() {
        var ctrl=Robolectric.buildActivity(InputSourceActivity.class).setup();
        var activity=ctrl.get();
        var ports=Arrays.asList(new HdmiInputs.Port("a","HDMI 1",true),
                new HdmiInputs.Port("b","HDMI 2",false));
        p.edit().putBoolean(HdmiInputs.HIGHLIGHT,true).commit();
        LinearLayout rows=getField(activity,"rows");
        LinearLayout card=getField(activity,"card");
        card.requestFocusFromTouch();
        callInstanceMethod(activity,"showPorts",ClassParameter.from(List.class,ports),
                ClassParameter.from(String.class,"missing"));
        assertNull(getField(activity,"tvView"));
        assertTrue(((TextView)rows.getChildAt(0)).getText().toString().contains("нет сигнала"));
        android.media.tv.TvView.TvInputCallback events=getField(activity,"videoEvents");
        setField(activity,"lastButton",rows.getChildAt(1));
        setField(activity,"selectedInput","b");
        events.onVideoUnavailable("b",0);
        events.onVideoAvailable("a");
        assertEquals(0,HdmiInputs.initial(context,ports));
        assertEquals(View.VISIBLE,card.getVisibility());
        events.onVideoAvailable("b");
        assertEquals(1,HdmiInputs.initial(context,ports));
        assertEquals(View.GONE,card.getVisibility());
        assertEquals(View.GONE,((View)card.getParent()).getVisibility());
        events.onDisconnected("a");
        events.onVideoUnavailable("a",0);
        assertEquals(View.GONE,((View)card.getParent()).getVisibility());
        events.onVideoUnavailable("b",0);
        assertEquals(View.VISIBLE,((View)card.getParent()).getVisibility());
        assertSame(rows.getChildAt(1),rows.findFocus());
        events.onVideoAvailable("b");
        assertEquals(View.GONE,((View)card.getParent()).getVisibility());
        activity.onBackPressed();
        assertEquals(View.VISIBLE,card.getVisibility());
        assertEquals(View.VISIBLE,((View)card.getParent()).getVisibility());
        callInstanceMethod(activity,"showPorts",ClassParameter.from(List.class,ports),
                ClassParameter.from(String.class,null));
        rows.getChildAt(1).requestFocusFromTouch();
        callInstanceMethod(activity,"showPorts",ClassParameter.from(List.class,ports),
                ClassParameter.from(String.class,null));
        assertSame(rows.getChildAt(1),rows.findFocus());
        assertNull(getField(activity,"tvView"));
        assertNull(getField(activity,"selectedInput"));
        setField(activity,"selectedInput","b");
        events.onVideoAvailable("b");
        events.onDisconnected("b");
        assertNull(getField(activity,"selectedInput"));
        assertEquals(View.VISIBLE,((View)card.getParent()).getVisibility());
        ctrl.pause().stop().destroy();
    }

    @Test public void aliasAndReset() {
        var ctrl=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=ctrl.get();
        LinearLayout rows=getField(a.panel,"options");
        rows.getChildAt(3).performClick();
        HdmiInputs.Port port=new HdmiInputs.Port("a","HDMI 1",true);
        callInstanceMethod(a.panel,"editInput",ClassParameter.from(HdmiInputs.Port.class,port));
        ((EditText)rows.getChildAt(0)).setText("Игра");
        rows.getChildAt(1).performClick();
        assertEquals("Игра · нет сигнала",port.display(context));
        callInstanceMethod(a.panel,"editInput",ClassParameter.from(HdmiInputs.Port.class,port));
        rows.getChildAt(2).performClick();
        assertEquals("HDMI 1 · нет сигнала",port.display(context));
        ctrl.pause().stop().destroy();
    }

    @Test public void compatibleHome() throws Exception {
        org.robolectric.shadows.ShadowBuild.setFingerprint("test-system");
        RemoteButtonConfig.setAction(context,"home","system");
        String json=SettingsCopy.encode(context);
        RemoteButtonConfig.setAction(context,"home","home");
        SettingsCopy.Plan plan=parse(json);
        assertEquals(0,plan.skippedKeys);
        assertEquals("home",RemoteButtonConfig.action(context,"home"));
        plan.apply(context);
        assertEquals("system",RemoteButtonConfig.action(context,"home"));
    }

    private void waitFile(SettingsTestActivity activity) throws Exception {
        for(int i=0;i<200 && (boolean)getField(activity.panel,"busy");i++) {
            Thread.sleep(10);
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertFalse((boolean)getField(activity.panel,"busy"));
    }
    @Test public void filePickerRoundTrip() throws Exception {
        var ctrl=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=ctrl.get();
        LinearLayout rows=getField(a.panel,"options");
        rows.getChildAt(4).performClick();
        rows.getChildAt(4).performClick();
        assertEquals(Intent.ACTION_CREATE_DOCUMENT,shadowOf(a).getNextStartedActivity().getAction());
        android.net.Uri uri=android.net.Uri.parse("content://local.test/backup.json");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        var resolver=shadowOf(a.getContentResolver());
        resolver.registerOutputStream(uri,out);
        Intent data=new Intent().setData(uri);
        a.onActivityResult(31,-1,data);
        waitFile(a);
        assertTrue(out.size()>0);
        p.edit().putString("weather_city","Пермь").commit();
        rows.getChildAt(5).performClick();
        assertEquals(Intent.ACTION_OPEN_DOCUMENT,shadowOf(a).getNextStartedActivity().getAction());
        resolver.registerInputStream(uri,new ByteArrayInputStream(out.toByteArray()));
        a.onActivityResult(32,-1,data);
        waitFile(a);
        assertNotNull(getField(a.panel,"importPlan"));
        assertEquals("Пермь",p.getString("weather_city",""));
        rows.getChildAt(2).performClick();
        waitFile(a);
        assertEquals("Батайск",p.getString("weather_city",""));
        resolver.registerInputStream(uri,new ByteArrayInputStream(new byte[]{1,2,3}));
        var before=p.getAll();
        a.onActivityResult(32,-1,data);
        waitFile(a);
        assertNull(getField(a.panel,"importPlan"));
        assertEquals(before,p.getAll());
        ctrl.pause().stop().destroy();
    }

    @Test public void internalWindowWaitsForItsOwnFirstFrameAndIgnoresLateCallbacks() {
        var ctrl=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=ctrl.get();
        SettingsPanel panel=a.panel;
        LinearLayout rows=getField(panel,"options");
        rows.getChildAt(0).performClick();
        View origin=rows.getChildAt(0);
        origin.requestFocusFromTouch();
        origin.performClick();
        Intent child=shadowOf(a).getNextStartedActivity();
        assertTrue(child.getBooleanExtra(SettingsPanel.FROM_SETTINGS,false));
        ctrl.pause();
        View surface=getField(panel,"contentRoot");
        panel.nestedWindowReady(new ComponentName(a,DiagnosticsActivity.class));
        assertEquals(View.VISIBLE,surface.getVisibility());
        panel.nestedWindowReady(child.getComponent());
        shadowOf(Looper.getMainLooper()).idleFor(500,java.util.concurrent.TimeUnit.MILLISECONDS);
        assertEquals(View.INVISIBLE,surface.getVisibility());
        ctrl.resume().visible();
        panel.nestedWindowReady(child.getComponent());
        shadowOf(Looper.getMainLooper()).idleFor(500,java.util.concurrent.TimeUnit.MILLISECONDS);
        assertEquals(View.VISIBLE,surface.getVisibility());
        assertEquals(1f,panel.motionCard().getAlpha(),.001f);
        assertSame(origin,rows.findFocus());
        ctrl.pause().stop().destroy();
    }

    @Test public void nestedReturn() {
        var ctrl=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=ctrl.get();
        LinearLayout rows=getField(a.panel,"options");
        int[] tabs={0,1,2,4};
        int[] children={0,0,0,3};
        for(int i=0;i<tabs.length;i++){
            rows.getChildAt(tabs[i]).performClick();
            View caller=rows.getChildAt(children[i]);
            caller.requestFocusFromTouch();
            caller.performClick();
            assertNotNull(shadowOf(a).getNextStartedActivity());
            ctrl.pause().stop().restart().start().resume().visible();
            assertSame(caller,rows.findFocus());
            a.onBackPressed();
            assertSame(rows.getChildAt(tabs[i]),rows.findFocus());
        }
        ctrl.pause().stop().destroy();
    }

    @Rule public org.junit.rules.TemporaryFolder folder=new org.junit.rules.TemporaryFolder();
    @Test public void removableRoundTrip() throws Exception {
        File root=folder.newFolder().getCanonicalFile();
        var drive=new UsbSettings.Drive("test","USB",root,null,true);
        var copy=UsbSettings.export(context,drive);
        assertEquals(1,UsbSettings.copies(context,drive).size());
        byte[] data=java.nio.file.Files.readAllBytes(copy.file.toPath());
        assertFalse(new String(data,"UTF-8").contains("secret"));
        try {
            UsbSettings.saveFile(context,drive,copy.folder,copy.name,new byte[]{1});
            fail("overwritten");
        } catch (IOException expected) {}
        assertArrayEquals(data,java.nio.file.Files.readAllBytes(copy.file.toPath()));
        p.edit().putString("weather_city","Пермь").commit();
        try (InputStream source=UsbSettings.copies(context,drive).get(0).open(context)) {
            var plan=SettingsCopy.decode(context,source);
            assertEquals("Пермь",p.getString("weather_city",""));
            plan.apply(context);
        }
        assertEquals("Батайск",p.getString("weather_city",""));
        var before=p.getAll();
        java.nio.file.Files.write(copy.file.toPath(),new byte[]{1});
        try (InputStream source=copy.open(context)) {
            SettingsCopy.decode(context,source);
            fail("bad input");
        } catch (IOException expected) {}
        assertEquals(before,p.getAll());
    }
    @Test public void usbGuards() throws Exception {
        File root=folder.newFolder().getCanonicalFile();
        var drive=new UsbSettings.Drive("test","USB",root,null,true);
        assertTrue(new File(root,"unrelated.json").createNewFile());
        assertTrue(new File(root,"Kassatka-TV.json").createNewFile());
        assertEquals(1,UsbSettings.copies(context,drive).size());
        try {UsbSettings.export(context,new UsbSettings.Drive("ro","RO",root,null,false)); fail();} catch (IOException expected) {}
        try {UsbSettings.saveFile(context,drive,"Download/Kassatka-TV/","../Kassatka-TV.json",new byte[0]); fail();} catch (IOException expected) {}
        try {UsbSettings.current(context,"unplugged"); fail();} catch (IOException expected) {}
        assertEquals(2,root.list().length);
    }
    @Test public void usbNavigation() throws Exception {
        var ctrl=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=ctrl.get();
        LinearLayout rows=getField(a.panel,"options");
        rows.getChildAt(4).performClick();
        int i=getField(a.panel,"usbRow");
        rows.getChildAt(i).requestFocusFromTouch();
        rows.getChildAt(i).performClick();
        waitFile(a);
        assertEquals("Обновить список",((TextView)rows.getChildAt(0)).getText().toString());
        rows.getChildAt(0).performClick();
        waitFile(a);
        a.onBackPressed();
        assertSame(rows.getChildAt(i),rows.findFocus());
        ctrl.pause().stop().destroy();
    }

    @Test public void jumpSwitchAndCopy() throws Exception {
        assertEquals(TvMotion.SYSTEM,TvMotion.mode(p));
        for (int mode:new int[]{TvMotion.ALWAYS,TvMotion.OFF,TvMotion.SYSTEM}) {
            var ctrl=Robolectric.buildActivity(SettingsTestActivity.class).setup();
            LinearLayout rows=getField(ctrl.get().panel,"options");
            rows.getChildAt(0).performClick();
            LinearLayout toggle=rows.findViewWithTag("jumpMode");
            assertEquals(context.getString(R.string.ui_launch_bounce),((TextView)toggle.getChildAt(0)).getText().toString());
            toggle.performClick();
            assertEquals(mode,TvMotion.mode(p));
            assertEquals(TvMotion.label(mode),((TextView)toggle.getChildAt(1)).getText().toString());
            ctrl.pause().stop().destroy();
            JSONObject data=new JSONObject(SettingsCopy.encode(context));
            p.edit().remove(TvMotion.MODE).apply();
            parse(data.toString()).apply(context);
            assertEquals(mode,TvMotion.mode(p));
            data.remove(TvMotion.MODE);
            parse(data.toString()).apply(context);
            assertEquals(mode,TvMotion.mode(p));
            try { parse(data.put(TvMotion.MODE,99).toString()); fail(); }
            catch (java.io.IOException expected) {}
        }
    }

    @Test public void tileReflectionSwitch() {
        assertFalse(p.contains("tile_reflection"));
        for (boolean enabled : new boolean[]{true,false}) {
            var ctrl=Robolectric.buildActivity(SettingsTestActivity.class).setup();
            LinearLayout rows=getField(ctrl.get().panel,"options");
            rows.getChildAt(0).performClick();
            LinearLayout toggle=(LinearLayout)rows.getChildAt(rows.getChildCount()-2);
            TextView state=(TextView)toggle.getChildAt(1);
            assertEquals("Отражение выбранной плитки",((TextView)toggle.getChildAt(0)).getText().toString());
            assertEquals("",state.getText().toString());
            assertTrue(toggle.createAccessibilityNodeInfo().isCheckable());
            assertEquals(enabled,toggle.createAccessibilityNodeInfo().isChecked());
            assertNotNull(state.getCompoundDrawablesRelative()[2]);
            toggle.performClick();
            assertEquals("",state.getText().toString());
            assertNotNull(state.getCompoundDrawablesRelative()[2]);
            assertEquals(!enabled,toggle.createAccessibilityNodeInfo().isChecked());
            assertEquals(!enabled,p.getBoolean("tile_reflection",enabled));
            ctrl.pause().stop().destroy();
        }
    }
}
