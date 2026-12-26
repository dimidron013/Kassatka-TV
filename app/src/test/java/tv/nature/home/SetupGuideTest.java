package tv.nature.home;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.getField;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class SetupGuideTest {
    private final Application app=RuntimeEnvironment.getApplication();
    private final SharedPreferences prefs=app.getSharedPreferences("MainActivity",0);
    private LinearLayout rows;
    private static class Fake extends WeatherPlaces {
        volatile int ip,search;
        boolean offline;
        @Override JSONObject read(String url) throws Exception {
            if (offline) throw new IOException();
            if (url.equals("https://api.sypexgeo.net/json/")) {
                ip++;
                return new JSONObject("{city:{name_ru:'Москва',lat:55.75,lon:37.62},region:{name_ru:'Москва'}}");
            }
            if (url.startsWith("https://geocoding-api.open-meteo.com/")) {
                search++;
                return new JSONObject("{results:[{name:'Ростов',admin1:'Ярославская область',latitude:57.18,longitude:39.42},"
                        +"{name:'Ростов-на-Дону',admin1:'Ростовская область',latitude:47.23,longitude:39.72}]}");
            }
            if (url.startsWith("https://api.open-meteo.com/v1/forecast?"))
                return new JSONObject("{current:{temperature_2m:18.3,weather_code:2,is_day:1}}");
            throw new AssertionError(url);
        }
    }

    private View find(String prefix) {
        for(int i=0;i<rows.getChildCount();i++) {
            View v=rows.getChildAt(i);
            if (v instanceof TextView && v.getVisibility()==View.VISIBLE &&
                    ((TextView)v).getText().toString().startsWith(prefix)) return v;
        }
        return null;
    }
    private void hit(String prefix) {
        View v=find(prefix);
        if (v==null) {
            StringBuilder visible=new StringBuilder("Missing "+prefix+" in "+UiLanguage.code()+" ");
            for(int i=0;i<rows.getChildCount();i++)
                if(rows.getChildAt(i) instanceof TextView) visible.append(((TextView)rows.getChildAt(i)).getText()).append(" | ");
            fail(visible.toString());
        }
        assertTrue(v.performClick());
    }
    private void waitFor(String text) throws Exception {
        for(int i=0;i<100 && find(text)==null;i++){
            Thread.sleep(8);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20));
        }
        assertNotNull(text,find(text));
    }
    private static void preview(Activity a,String name) throws Exception {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
        View root=a.getWindow().getDecorView();
        Bitmap image=Bitmap.createBitmap(root.getWidth(),root.getHeight(),Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(image));
        try(FileOutputStream file=new FileOutputStream(new File(System.getProperty("tv.previews"),name+".png"))){
            image.compress(Bitmap.CompressFormat.PNG,100,file);
        } finally {image.recycle();}
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test public void actualLeanbackFirstRunAndSkip() throws Exception {
        Intent launch=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        var c=Robolectric.buildActivity(MainActivity.class,launch).setup();
        c.windowFocusChanged(true);
        SettingsPanel ui=getField(c.get(),"settingsPanel");
        assertNotNull(ui);
        rows=getField(ui,"options");
        preview(c.get(),"first-launch");
        assertNotNull(rows.getFocusedChild());
        View skip=find("Пропустить настройку");
        assertNotNull(skip);
        skip.requestFocusFromTouch();
        c.get().dispatchKeyEvent(new android.view.KeyEvent(0,android.view.KeyEvent.KEYCODE_DPAD_CENTER));
        c.get().dispatchKeyEvent(new android.view.KeyEvent(1,android.view.KeyEvent.KEYCODE_DPAD_CENTER));
        shadowOf(Looper.getMainLooper()).idle();
        assertNull(getField(c.get(),"settingsPanel"));
        HomeSettingsHint hint=getField(c.get(),"settingsHint");
        assertNotNull(hint);
        assertFalse(hint.hasFocus());
        preview(c.get(),"first-settings-hint");
        assertTrue(hint.isShown());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10));
        assertNull(getField(c.get(),"settingsHint"));
        c.pause().stop().destroy();
        assertFalse(prefs.contains("weather_city"));
        c=Robolectric.buildActivity(MainActivity.class,launch).setup();
        c.windowFocusChanged(true);
        assertNull(getField(c.get(),"settingsPanel"));
        assertNull(getField(c.get(),"settingsHint"));
        assertFalse(prefs.contains("weather_city"));
        c.pause().stop().destroy();
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test public void homeRoleRequiresSystemConfirmation() throws Exception {
        var roles=shadowOf(app.getSystemService(android.app.role.RoleManager.class));
        roles.addAvailableRole(android.app.role.RoleManager.ROLE_HOME);
        Intent launch=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        var c=Robolectric.buildActivity(MainActivity.class,launch).setup();
        c.windowFocusChanged(true);
        SettingsPanel ui=getField(c.get(),"settingsPanel");
        rows=getField(ui,"options");
        preview(c.get(),"setup-choose-home");
        assertSame(find("Сделать главным экраном"),rows.getFocusedChild());
        hit("Сделать главным экраном");
        var request=shadowOf(c.get()).getNextStartedActivityForResult();
        assertEquals("android.app.role.action.REQUEST_ROLE",request.intent.getAction());
        assertFalse(ui.isHome());
        roles.addHeldRole(android.app.role.RoleManager.ROLE_HOME);
        c.get().onActivityResult(request.requestCode,Activity.RESULT_OK,null);
        assertNotNull(find("Кассатка-ТВ уже выбрана"));
        assertFalse(prefs.contains("weather_city"));
        c.pause().stop().destroy();
    }

    @Test public void upgradeNoCityNoWizard() {
        prefs.edit().putBoolean("ocean_introduced",true).apply();
        Intent launch=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        var c=Robolectric.buildActivity(MainActivity.class,launch).setup();
        c.windowFocusChanged(true);
        assertNull(getField(c.get(),"settingsPanel"));
        assertFalse(prefs.contains("weather_city"));
        c.pause().stop().destroy();
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test public void manualRerunIpSuggestionCorrectionAndFinish() throws Exception {
        prefs.edit().putString("weather_city","Батайск").putBoolean("weather_visible",false).apply();
        assertFalse(SetupGuide.pending(prefs));
        var c=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=c.get();
        Fake fake=new Fake();
        a.panel.places=fake;
        rows=getField(a.panel,"options");
        rows.getChildAt(4).performClick();
        hit("Первоначальная настройка");
        preview(a,"setup-home");
        assertEquals(0,fake.ip);
        hit("Настроить кнопку Home");
        preview(a,"setup-remote");
        hit("Настройки пульта ТВ");
        assertEquals(RemoteButtonsActivity.class.getName(),shadowOf(a).getNextStartedActivity().getComponent().getClassName());
        c.pause().resume();
        a.onBackPressed();
        hit("Далее");
        waitFor("По IP");
        preview(a,"setup-detected");
        assertEquals(1,fake.ip);
        assertEquals("Батайск",prefs.getString("weather_city",""));
        assertFalse(prefs.getBoolean("weather_visible",true));
        hit("Выбрать другой город");
        ((EditText)rows.getChildAt(0)).setText("Рост");
        waitFor("Ростов-на-Дону, Ростовская область");
        preview(a,"setup-results");
        hit("Ростов-на-Дону, Ростовская область");
        waitFor("Выбрано вручную");
        assertEquals(1,fake.search);
        assertEquals("Батайск",prefs.getString("weather_city",""));
        hit("Всё верно");
        preview(a,"setup-finish");
        assertEquals("Ростов-на-Дону",prefs.getString("weather_city",""));
        assertEquals("47.23,39.72",WeatherPlaces.saved(prefs,"Ростов-на-Дону").coords());
        assertTrue(prefs.getBoolean("weather_visible",false));
        hit("Начать пользоваться");
        assertTrue(a.isFinishing());
        c.pause().stop().destroy();
    }

    @Test public void offlineSkipAndBackKeepPreviousSelection() throws Exception {
        prefs.edit().putString("weather_city","Казань").putBoolean("weather_visible",true).apply();
        var c=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=c.get();
        rows=getField(a.panel,"options");
        Fake fake=new Fake();fake.offline=true;
        a.panel.places=fake;
        rows.getChildAt(4).performClick();
        hit("Первоначальная настройка");hit("Далее");
        waitFor("Не удалось");
        hit("Ввести город вручную");
        ((EditText)rows.getChildAt(0)).setText("Мо");
        waitFor("Нет ответа");
        a.onBackPressed();a.onBackPressed();
        assertSame(rows.findViewWithTag("firstSetup"),rows.findFocus());
        assertEquals("Казань",prefs.getString("weather_city",""));
        assertTrue(prefs.getBoolean("weather_visible",false));
        c.pause().stop().destroy();
    }

    @Test public void cancelledDetectionDoesNotReplaceManualInput() throws Exception {
        var c=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=c.get();
        rows=getField(a.panel,"options");
        CountDownLatch gate=new CountDownLatch(1);
        a.panel.places=new Fake(){
            @Override Place detect() throws Exception {
                try {gate.await();} catch (InterruptedException ignored) {}
                return new Place("Москва","",55,37);
            }
        };
        rows.getChildAt(0).performClick();
        rows=getField(a.panel,"options");
        rows.getChildAt(2).performClick();
        hit("Определить город");hit("Ввести город");
        gate.countDown();
        ((EditText)rows.getChildAt(0)).setText("Рост");
        waitFor("Ростов, Ярославская");
        assertFalse(prefs.contains("weather_city"));
        a.onBackPressed();a.onBackPressed();
        assertSame(rows.getChildAt(2),rows.findFocus());
        c.pause().stop().destroy();
    }

    @Test public void offlineManualEntryAndEmptyWeatherToggle() throws Exception {
        var c=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=c.get();
        rows=getField(a.panel,"options");
        Fake fake=new Fake(); fake.offline=true;
        a.panel.places=fake;
        rows.getChildAt(0).performClick();
        rows=getField(a.panel,"options");
        hit("Показать погоду");hit("Ввести город");
        ((EditText)rows.getChildAt(0)).setText("Сочи");
        waitFor("Сохранить без проверки");
        assertFalse(prefs.contains("weather_city"));
        hit("Сохранить без проверки");
        assertEquals("Сочи",prefs.getString("weather_city",""));
        assertTrue(prefs.getBoolean("weather_visible",false));
        assertEquals(0,fake.ip);
        c.pause().stop().destroy();
    }

    @Test public void badLocationAndOutOfRangeTemperatureAreRejected() throws Exception {
        for (String invalid:new String[]{"{}", "{city:null}", "{city:{name_ru:'X',lat:99,lon:1}}",
                "{city:{name_ru:'X',lat:0,lon:200}}","{city:{lat:1,lon:1}}"}) {
            WeatherPlaces places=new WeatherPlaces(){
                @Override JSONObject read(String url) throws Exception {return new JSONObject(invalid);}
            };
            assertThrows(Exception.class,places::detect);
        }
        assertThrows(IOException.class,()->WeatherPlaces.temperature(new JSONObject("{temperature_2m:100}")));
    }

    @Config(sdk=28,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
    @Test public void oldAndroidOpensHomePickerAndCancelOffersRemote() {
        var c=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=c.get();
        shadowOf(app.getPackageManager()).clearIntentFilterForActivity(
                new android.content.ComponentName(app,MainActivity.class));
        rows=getField(a.panel,"options");
        a.panel.startSetup(false);
        hit("Сделать главным экраном");
        var request=shadowOf(a).getNextStartedActivityForResult();
        assertEquals(android.provider.Settings.ACTION_HOME_SETTINGS,request.intent.getAction());
        a.panel.onActivityResult(request.requestCode,Activity.RESULT_CANCELED,null);
        assertNotNull(find("Android не подтвердил"));
        assertNotNull(find("Настройки пульта ТВ"));
        assertTrue(RemoteButtonConfig.prefs(a).getAll().isEmpty());
        c.pause().stop().destroy();
    }

    @Test public void confirmedCityResetsCacheEvenWithSameNameAndHidingRetainsIt() throws Exception {
        prefs.edit().putString("weather_city","Москва").putLong("weather_updated_at",20L).apply();
        var c=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=c.get();
        rows=getField(a.panel,"options");
        a.panel.places=new Fake();
        rows.getChildAt(0).performClick();
        rows=getField(a.panel,"options");
        rows.getChildAt(2).performClick();
        hit("Определить город");waitFor("Всё верно");hit("Всё верно");
        assertFalse(prefs.contains("weather_updated_at"));
        hit("Скрыть погоду");
        assertFalse(prefs.getBoolean("weather_visible",true));
        assertEquals("55.75,37.62",WeatherPlaces.saved(prefs,"Москва").coords());
        assertNull(WeatherPlaces.saved(prefs,"Другой город"));
        assertFalse(SettingsCopy.encode(app).contains("55.75"));
        c.pause().stop().destroy();
    }
}
