package tv.nature.home;

import android.app.Application;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.SeekBar;
import android.widget.TextView;
import java.time.Duration;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static android.view.KeyEvent.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class HomeControlsWarmTest {
    private static void press(MainActivity home,int code) {
        home.dispatchKeyEvent(new KeyEvent(ACTION_DOWN,code));
        home.dispatchKeyEvent(new KeyEvent(ACTION_UP,code));
    }

    private static TextView value(HomeControls panel,String key) {
        TextView[] values=getField(panel,"values");
        int index=getStaticField(HomeControls.class,key);
        return values[index];
    }

    @Test public void keysDuringTheFirstSecondsDeferPreparationUntilIdle() {
        RuntimeEnvironment.getApplication().getSharedPreferences("MainActivity",0).edit()
            .putBoolean("ocean_introduced",true).putBoolean("watch_permission_introduced",true)
            .putInt("wallpaper_index",3).putString("weather_city","").apply();
        var controller=Robolectric.buildActivity(MainActivity.class).setup();
        try {
            MainActivity home=controller.get();
            controller.windowFocusChanged(true);
            var loop=shadowOf(Looper.getMainLooper());
            loop.idleFor(Duration.ofMillis(1000));
            press(home,KEYCODE_DPAD_RIGHT);
            loop.idleFor(Duration.ofMillis(400));
            press(home,KEYCODE_DPAD_LEFT);
            loop.idleFor(Duration.ofMillis(300));
            assertNull(getField(home,"preparedControls"));
            assertNull(getField(home,"preparedCatalog"));
            loop.idleFor(Duration.ofMillis(1400));
            assertNotNull(getField(home,"preparedControls"));
            assertNotNull(getField(home,"preparedCatalog"));
            controller.pause();
            assertNull(getField(home,"preparedControls"));
            assertNull(getField(home,"preparedCatalog"));
        } finally {controller.stop().destroy();}
    }

    @Test public void menuReusesPreparedPanelAndRefreshesStatusBeforeFirstFrame() {
        SharedPreferences prefs=RuntimeEnvironment.getApplication().getSharedPreferences("MainActivity",0);
        prefs.edit().putBoolean("ocean_introduced",true).putBoolean("watch_permission_introduced",true)
                .putString("hidden_builtin_wallpapers","").putLong("wallpaper_changed_at",System.currentTimeMillis())
                .putString("weather_city","").putInt("wallpaper_index",3).putInt(WallpaperOptions.DIM,20).apply();
        var controller=Robolectric.buildActivity(MainActivity.class).setup();
        try {
            MainActivity home=controller.get();
            controller.windowFocusChanged(true);
            var loop=shadowOf(Looper.getMainLooper());
            loop.idleFor(Duration.ofMillis(400));
            View root=getField(home,"root");
            View origin=root.findFocus();
            callInstanceMethod(home,"prepareControls");
            HomeControls panel=getField(home,"preparedControls");
            assertNotNull(panel);
            assertNull(panel.getParent());
            assertNull(getField(panel,"details"));
            assertSame(origin,root.findFocus());
            assertEquals(20,WallpaperOptions.read(prefs,WallpaperOptions.DIM));
            assertFalse(panel.prepare(root.getWidth()+1,root.getHeight(),getField(panel,"headerBottom")));

            AudioManager audio=home.getSystemService(AudioManager.class);
            audio.setStreamVolume(AudioManager.STREAM_MUSIC,3,0);
            prefs.edit().putInt(WallpaperOptions.DIM,40).apply();
            press(home,KEYCODE_MENU);
            assertSame(panel,getField(home,"controls"));
            assertSame(panel.settingsButton(),root.findFocus());
            assertEquals("40%",value(panel,"DIM").getText().toString());
            SeekBar volume=getField(panel,"volume");
            assertEquals(3,volume.getProgress());
            loop.idleFor(Duration.ofMillis(350));
            View card=panel.getChildAt(0);
            int left=card.getLeft(),top=card.getTop();
            press(home,KEYCODE_DPAD_DOWN);
            press(home,KEYCODE_DPAD_RIGHT);
            press(home,KEYCODE_DPAD_UP);
            press(home,KEYCODE_MENU);
            loop.idleFor(Duration.ofMillis(450));
            assertNull(panel.getParent());

            audio.setStreamVolume(AudioManager.STREAM_MUSIC,5,0);
            prefs.edit().putInt(WallpaperOptions.DIM,60).apply();
            TextView network=getField(home,"networkLabel");
            network.setText("LAN");
            value(panel,"HDMI").setText("old inputs");
            value(panel,"SCENES").setText("old scene");
            value(panel,"WALL").setText("old wallpaper");
            press(home,KEYCODE_MENU);
            assertSame(panel,getField(home,"controls"));
            assertSame(card,panel.getChildAt(0));
            assertSame(panel.settingsButton(),root.findFocus());
            assertEquals("60%",value(panel,"DIM").getText().toString());
            assertEquals(5,volume.getProgress());
            assertEquals(home.quickNetwork(),value(panel,"WIFI").getText().toString());
            assertEquals(home.getString(R.string.ui_inputs),value(panel,"HDMI").getText().toString());
            assertEquals(home.getString(R.string.ui_catalog),value(panel,"SCENES").getText().toString());
            assertEquals(home.getString(R.string.ui_tent),value(panel,"WALL").getText().toString());
            press(home,KEYCODE_DPAD_DOWN);
            assertEquals("Wi-Fi",root.findFocus().getContentDescription());
            loop.idleFor(Duration.ofMillis(350));
            assertEquals(left,card.getLeft());
            assertEquals(top,card.getTop());
            assertEquals(1f,card.getAlpha(),.001f);
            assertEquals(60,WallpaperOptions.read(prefs,WallpaperOptions.DIM));
            assertEquals(5,audio.getStreamVolume(AudioManager.STREAM_MUSIC));
        } finally {
            controller.pause().stop().destroy();
        }
    }
}
