package tv.nature.home;

import android.app.Application;
import android.content.pm.PackageManager;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.getField;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-sw420dp-w420dp-h895dp-port-xxhdpi-finger")
public class PhoneHomeTest {
    @Test public void controlsOpenSearchWithoutTvButtonsOrHiddenPackages() throws Exception {
        CatalogTest f=new CatalogTest();
        shadowOf(f.context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_TOUCHSCREEN,true);
        shadowOf(f.context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_TELEPHONY,true);
        f.addApps();
        f.prefs.edit().putBoolean("ocean_introduced",true).putBoolean("watch_permission_introduced",true)
                .putString("weather_city","Москва").putInt("weather_temperature",7)
                .putInt("weather_code",1).putLong("weather_updated_at",System.currentTimeMillis()).commit();
        new CatalogPreferences(f.prefs).setHidden(f.pkg(2),true);
        try {
            f.controller=Robolectric.buildActivity(MainActivity.class).setup();
            f.home=f.controller.get();
            f.controller.windowFocusChanged(true);
            AppIconLoader icons=getField(f.home,"iconLoader");
            ExecutorService worker=getField(icons,"worker");
            for(int i=0;i<3;i++){
                worker.submit(()->{}).get(10,TimeUnit.SECONDS);
                f.tick();
            }
            ViewGroup clock=getField(f.home,"phoneClock");
            TextView weather=getField(f.home,"weatherStatus");
            assertSame(clock,weather.getParent());
            assertTrue(weather.getText().toString().contains("Москва"));
            View button=getField(f.home,"centerButton");
            assertTrue(button.performClick());
            f.tick();
            HomeControls controls=getField(f.home,"controls");
            View[] rows=getField(controls,"rows");
            View apps=null;
            for(View row:rows) if(row!=null) {
                assertNotEquals("HDMI",row.getContentDescription());
                assertNotEquals(f.home.getString(R.string.ui_remote),row.getContentDescription());
                if(f.home.getString(R.string.ui_all_apps).contentEquals(row.getContentDescription())) apps=row;
            }
            assertNotNull(apps);
            assertTrue(apps.performClick());
            shadowOf(Looper.getMainLooper()).idleFor(500,TimeUnit.MILLISECONDS);
            Object catalog=getField(f.home,"catalogVisibility");
            PhoneCatalogSearch search=getField(catalog,"search");
            EditText field=getField(search,"field");
            CatalogScrollView scroll=getField(catalog,"scroll");
            int count=scroll.grid.getChildCount();
            assertTrue(count>10);
            field.setText("youtubE");
            assertEquals(0,scroll.grid.getChildCount());
            field.setText("киноп");
            assertEquals(1,scroll.grid.getChildCount());
            assertEquals(f.pkg(3),scroll.grid.getChildAt(0).getTag());
            assertTrue(scroll.grid.getChildAt(0).performLongClick());
            TileMenu menu=getField(f.home,"tileMenu");
            TextView properties=getField(menu,"properties");
            assertTrue(properties.performClick());
            ViewGroup details=getField(menu,"details");
            assertTrue(details.isShown());
            f.home.onBackPressed();
            assertSame(menu,getField(f.home,"tileMenu"));
            f.home.onBackPressed();
            assertNull(getField(f.home,"tileMenu"));
            assertEquals("киноп",field.getText().toString());
            assertEquals(f.pkg(3),scroll.grid.getChildAt(0).getTag());
            field.setText("");
            assertEquals(count,scroll.grid.getChildCount());
            field.setText("play");
            f.home.onBackPressed();
            assertEquals(0,field.length());
            assertEquals(1f,clock.getAlpha(),0);
        } finally { f.close(); }
    }
}
