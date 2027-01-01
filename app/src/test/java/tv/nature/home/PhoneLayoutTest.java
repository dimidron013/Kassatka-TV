package tv.nature.home;

import android.app.Application;
import android.content.Context;
import android.content.pm.PackageManager;
import android.view.View;
import android.widget.TextView;
import java.util.Collections;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-sw420dp-w420dp-h933dp-port-xxhdpi-finger")
public class PhoneLayoutTest {
    private Context context;

    @Before public void setup(){
        context=RuntimeEnvironment.getApplication();
        shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_TOUCHSCREEN,true);
        shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_TELEPHONY,true);
    }

    @Test public void searchTrimsFoldsAndClearsWithoutPersistingTheQuery(){
        PhoneCatalogSearch search=new PhoneCatalogSearch(context);
        int[] changed={0};
        search.onFilter(()->changed[0]++);
        android.view.ViewGroup bar=(android.view.ViewGroup)search.getChildAt(0);
        android.widget.EditText field=(android.widget.EditText)bar.getChildAt(1);
        View tile=new View(context);
        tile.setContentDescription("Мой кошелёк");
        assertTrue(search.matches(tile));
        field.setText("  КОШЕЛЕК ");
        assertEquals(1,changed[0]);
        assertTrue(search.matches(tile));
        assertFalse(field.isSaveEnabled());
        field.setText("other");
        assertFalse(search.matches(tile));
        search.showCount(0);
        assertEquals(View.VISIBLE,search.getChildAt(1).getVisibility());
        assertTrue(bar.getChildAt(2).performClick());
        assertTrue(search.matches(tile));
        search.showCount(1);
        assertEquals(View.GONE,search.getChildAt(1).getVisibility());
        assertEquals(View.GONE,bar.getChildAt(2).getVisibility());
        assertEquals(3,changed[0]);
    }

    @Test public void phoneGridHasSquareIconsTwoLineNamesAndScrollableRows(){
        assertTrue(PhoneLayout.portrait(context));
        assertEquals(3,PhoneLayout.columns(320));
        CatalogScrollView catalog=new CatalogScrollView(context);
        assertEquals(4,catalog.grid.getColumnCount());
        for(int i=0;i<36;i++) catalog.addTile(CatalogTile.settings(context));
        int width=396*3,height=700*3;
        catalog.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
        catalog.layout(0,0,width,height);
        CatalogTile first=(CatalogTile)catalog.grid.getChildAt(0);
        View icon=first.getChildAt(1);
        TextView label=(TextView)first.getChildAt(2);
        assertEquals(54*3,icon.getWidth());
        assertEquals(icon.getWidth(),icon.getHeight());
        assertEquals(2,label.getMaxLines());
        assertTrue(label.getTop()>=icon.getBottom());
        assertEquals(first.getTop()+108*3,catalog.grid.getChildAt(4).getTop());
        assertTrue(catalog.canScrollVertically(1));
    }

    @Test public void touchOnlyBoxKeepsTvCatalogEvenInNormalUiMode(){
        shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_TELEPHONY,false);
        assertFalse(PhoneLayout.active(context));
        assertEquals(5,new CatalogScrollView(context).grid.getColumnCount());
    }

    @Test public void touchPeripheralDoesNotEnablePhoneLayoutOnLeanback(){
        shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_LEANBACK,true);
        assertFalse(PhoneLayout.active(context));
        assertEquals(5,new CatalogScrollView(context).grid.getColumnCount());
        shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_LEANBACK,false);
        shadowOf(context.getPackageManager()).setSystemFeature("android.hardware.type.television",true);
        assertFalse(PhoneLayout.active(context));
    }

    @Test @Config(qualifiers="sw540dp-w960dp-h540dp-land-television-xhdpi-finger")
    public void televisionRetainsSixColumnsAndBanners(){
        assertFalse(PhoneLayout.active(context));
        assertEquals(6,new CatalogScrollView(context).grid.getColumnCount());
        assertEquals(2,CatalogTile.settings(context).getChildCount());
    }

    @Test public void channelListIsBelowTheVideoAndInsidePortraitViewport(){
        IptvStore.Channel c=new IptvStore.Channel("one","TV","https://example.invalid/live.m3u8","","","");
        IptvPanel panel=new IptvPanel(context,1260,2720,2300,Collections.singletonList(c),"one",()->{},()->{});
        panel.measure(View.MeasureSpec.makeMeasureSpec(1260,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2720,View.MeasureSpec.EXACTLY));
        panel.layout(0,0,1260,2720);
        View list=panel.getChildAt(0),video=panel.getChildAt(1);
        assertEquals(video.getWidth()*9/16,video.getHeight());
        assertTrue(video.getWidth()>1100);
        assertTrue(video.getBottom()<list.getTop());
        assertTrue(list.getBottom()<=2720);
        panel.dispose();
    }
}
