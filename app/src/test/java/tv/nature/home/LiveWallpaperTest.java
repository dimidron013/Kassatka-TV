package tv.nature.home;

import android.app.Application;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.getField;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class LiveWallpaperTest {
    private SharedPreferences prefs;
    @Before public void init() {
        prefs=RuntimeEnvironment.getApplication().getSharedPreferences("MainActivity",0);
        prefs.edit().clear().putBoolean("ocean_introduced",true).putString("weather_city","")
                .putString("hidden_builtin_wallpapers","0,1,2").putInt("wallpaper_index",3)
                .putLong("wallpaper_changed_at",System.currentTimeMillis()).commit();
    }
    private LinearLayout rows(WallpaperLibraryActivity a) { return getField(a,"rows"); }

    @Test public void backRestoresSelectedWallpaperWithoutApplyingIt() {
        var panel=Robolectric.buildActivity(WallpaperLibraryActivity.class).setup();
        var library=panel.get();
        View item=rows(library).getChildAt(6);
        assertTrue(item.requestFocusFromTouch());
        assertTrue(item.performClick());
        library.onBackPressed();
        assertTrue(rows(library).getChildAt(6).hasFocus());
        assertEquals(3,prefs.getInt("wallpaper_index",-1));
        panel.pause().stop().destroy();
    }

    @Test public void dimChangesImmediatelyWithoutChangingTheSceneOrClock() {
        var home = Robolectric.buildActivity(MainActivity.class).setup();
        ImageView photo = getField(home.get(),"wallpaper");
        var before = photo.getDrawable();
        long start = prefs.getLong("wallpaper_changed_at",0);
        home.pause();
        var panel = Robolectric.buildActivity(WallpaperLibraryActivity.class).setup();
        View level = rows(panel.get()).getChildAt(1);
        View dim = getField(home.get(),"wallpaperDim");
        assertEquals(View.GONE,dim.getVisibility());
        for (int i=0;i<10;i++) level.performClick();
        assertEquals(View.VISIBLE,dim.getVisibility());
        assertEquals(android.graphics.Color.BLACK,((android.graphics.drawable.ColorDrawable)dim.getBackground()).getColor());
        assertSame(before,photo.getDrawable());
        assertEquals(start,prefs.getLong("wallpaper_changed_at",0));
        level.performClick();
        assertEquals(View.GONE,dim.getVisibility());
        panel.pause().stop().destroy();
        home.resume().pause().stop().destroy();
    }

    @Test public void changingIntervalRestartsClockAndDisablingStopsIt() {
        var home = Robolectric.buildActivity(MainActivity.class).setup();
        home.pause();
        prefs.edit().putLong("wallpaper_changed_at",System.currentTimeMillis()-61000).apply();
        var panel = Robolectric.buildActivity(WallpaperLibraryActivity.class).setup();
        View interval = rows(panel.get()).getChildAt(2);
        interval.performClick();
        assertEquals(0,prefs.getInt(WallpaperOptions.MINUTES,-1));
        interval.performClick();
        assertEquals(1,prefs.getInt(WallpaperOptions.MINUTES,-1));
        panel.pause().stop().destroy();
        home.resume();
        assertEquals(3,(int)getField(home.get(),"wallpaperIndex"));
        home.pause();
        prefs.edit().putLong("wallpaper_changed_at",System.currentTimeMillis()-61000).apply();
        home.resume();
        assertEquals(4,(int)getField(home.get(),"wallpaperIndex"));
        home.pause();
        prefs.edit().putLong("wallpaper_changed_at",System.currentTimeMillis()-61000).apply();
        home.resume();
        assertEquals(6,(int)getField(home.get(),"wallpaperIndex"));
        home.pause();
        prefs.edit().putLong("wallpaper_changed_at",System.currentTimeMillis()-61000)
                .putInt(WallpaperOptions.MINUTES,0).apply();
        home.resume();
        assertEquals(6,(int)getField(home.get(),"wallpaperIndex"));
        home.pause().stop().destroy();
    }

    @Test public void nextWhileHomeAndSettingsPaused() {
        prefs.edit().putBoolean("auto_weather_wallpaper",true).apply();
        var home=Robolectric.buildActivity(MainActivity.class).setup();
        ImageView image=getField(home.get(),"wallpaper");
        var camp=image.getDrawable();
        home.pause();
        var settings=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        LinearLayout options=getField(settings.get().panel,"options");
        options.getChildAt(0).performClick();
        options.getChildAt(0).performClick();
        settings.pause();
        var panel=Robolectric.buildActivity(WallpaperLibraryActivity.class).setup();
        var a=panel.get();
        rows(a).getChildAt(0).performClick();
        assertFalse(a.isFinishing());
        assertSame(rows(a).getChildAt(0),rows(a).findFocus());
        assertFalse(prefs.getBoolean("auto_weather_wallpaper",true));
        assertEquals(4,(int)getField(home.get(),"wallpaperIndex"));
        assertNotSame(camp,image.getDrawable());
        var ocean=image.getDrawable();
        assertEquals(View.INVISIBLE,((View)getField(home.get(),"homeContent")).getVisibility());
        rows(a).getChildAt(0).performClick();
        assertEquals(6,(int)getField(home.get(),"wallpaperIndex"));
        assertNotSame(ocean,image.getDrawable());
        rows(a).getChildAt(0).performClick();
        assertEquals(3,(int)getField(home.get(),"wallpaperIndex"));
        assertEquals(3,prefs.getInt("wallpaper_index",-1));
        a.onBackPressed();
        panel.pause().stop().destroy();
        settings.resume();
        LinearLayout scene=getField(settings.get().panel,"weatherSceneToggle");
        assertEquals("Пейзаж по погоде",((TextView)scene.getChildAt(0)).getText().toString());
        assertFalse(scene.createAccessibilityNodeInfo().isChecked());
        TextView state=(TextView)scene.getChildAt(1);
        assertEquals("",state.getText().toString());
        assertNotNull(state.getCompoundDrawablesRelative()[2]);
        settings.pause().stop().destroy();
        home.resume().pause().stop().destroy();
    }

    @Test public void directSelectionVisibleBeforeBackToHome() {
        var home=Robolectric.buildActivity(MainActivity.class).setup();
        home.pause();
        var panel=Robolectric.buildActivity(WallpaperLibraryActivity.class).setup();
        var a=panel.get();
        rows(a).getChildAt(7).performClick();
        rows(a).getChildAt(0).performClick();
        assertTrue(a.isFinishing());
        assertEquals(4,(int)getField(home.get(),"wallpaperIndex"));
        panel.pause().stop().destroy();
        home.resume().pause().stop().destroy();
    }

    @Test public void noAlternativeExplained() {
        prefs.edit().putString("hidden_builtin_wallpapers","0,1,2,3,4").putInt("wallpaper_index",6).apply();
        var panel=Robolectric.buildActivity(WallpaperLibraryActivity.class).setup();
        var a=panel.get();
        rows(a).getChildAt(0).performClick();
        assertFalse(a.isFinishing());
        assertTrue(((TextView)getField(a,"subtitle")).getText().toString().contains("один фон"));
        panel.pause().stop().destroy();
    }
}
