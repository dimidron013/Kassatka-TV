package tv.nature.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import java.io.File;
import java.io.FileOutputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 34})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class BrandResourcesTest {
    @Test public void settingsKeepRotationAcrossSectionsAndStopInBackground() {
        var host = org.robolectric.Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var panel = host.get().panel;
        var mark = panel.motionMark();
        mark.onVisibilityAggregated(true);
        android.animation.ObjectAnimator swim =
                org.robolectric.util.ReflectionHelpers.getField(mark, "swim");
        android.widget.LinearLayout rows =
                org.robolectric.util.ReflectionHelpers.getField(panel, "options");
        assertTrue(swim.isStarted());
        swim.setCurrentPlayTime(1500);
        for (int i=0; i<5; i++) {
            rows.getChildAt(i).performClick();
            assertFalse(panel.atRoot());
            assertTrue(swim.isStarted());
            assertEquals(-90f, mark.getRotation(), 0.1f);
            panel.onBackPressed();
            assertTrue(panel.atRoot());
            assertEquals(-90f, mark.getRotation(), 0.1f);
        }
        host.pause();
        assertFalse(swim.isStarted());
        host.resume();
        assertTrue(swim.isStarted());
        host.pause().stop().destroy();
        assertFalse(swim.isStarted());
    }

    @Test public void onlyVisibleMarkRotatesAndStopsWhenHidden() {
        DolphinMark mark = new DolphinMark(RuntimeEnvironment.getApplication());
        android.animation.ObjectAnimator swim =
                org.robolectric.util.ReflectionHelpers.getField(mark, "swim");
        mark.onVisibilityAggregated(true);
        assertFalse(swim.isStarted());
        mark.setSwimming(true);
        assertTrue(swim.isStarted());
        assertEquals(6000L, swim.getDuration());
        // Robolectric caps infinite animators at one repeat in its simulated clock.
        org.robolectric.shadows.ShadowValueAnimator shadow = org.robolectric.shadow.api.Shadow.extract(swim);
        assertEquals(android.animation.ValueAnimator.INFINITE, shadow.getActualRepeatCount());
        swim.setCurrentPlayTime(1500);
        assertEquals(-90f, mark.getRotation(), 0.1f);
        mark.onVisibilityAggregated(false);
        assertFalse(swim.isStarted());
        assertEquals(0f, mark.getRotation(), 0f);
        assertFalse(mark.isFocusable());
        mark.onVisibilityAggregated(true);
        assertTrue(swim.isStarted());
        mark.onDetachedFromWindow();
        assertFalse(swim.isStarted());
    }

    @Test public void markAndBannerLeaveWallpaperVisible() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        Drawable mark = context.getDrawable(context.getApplicationInfo().icon);
        Drawable banner = context.getDrawable(context.getApplicationInfo().banner);
        assertEquals(mark.getIntrinsicWidth(), mark.getIntrinsicHeight());
        assertEquals(16f / 9, (float)banner.getIntrinsicWidth()/banner.getIntrinsicHeight(), 0.02f);
        for (Drawable d : new Drawable[]{mark, banner}) {
            boolean wide = d == banner;
            Bitmap image = Bitmap.createBitmap(wide ? 320 : 136, wide ? 180 : 136, Bitmap.Config.ARGB_8888);
            d.setBounds(0,0,image.getWidth(),image.getHeight());
            d.draw(new Canvas(image));
            int x = image.getWidth()/2;
            assertEquals(0, Color.alpha(image.getPixel(1,1)));
            assertTrue(Color.alpha(image.getPixel(x,68)) < 10);
            assertTrue(Color.alpha(image.getPixel(x-27,68)) > 240);
            assertTrue(Color.alpha(image.getPixel(x+27,68)) > 240);
            if (wide) {
                int text = 0;
                int cool = 0, warm = 0;
                for(int y=136;y<163;y++) for(int i=70;i<250;i++)
                    if(Color.alpha(image.getPixel(i,y))>150) {
                        int pixel = image.getPixel(i,y);
                        text++;
                        if(Color.blue(pixel)-Color.red(pixel)>80) cool++;
                        if(Color.red(pixel)-Color.blue(pixel)>80) warm++;
                    }
                assertTrue(text>300);
                assertTrue(cool>60 && warm>60);
                try(FileOutputStream file = new FileOutputStream(new File(System.getProperty("tv.previews"),
                        "tv-banner-"+android.os.Build.VERSION.SDK_INT+".png"))) {
                    image.compress(Bitmap.CompressFormat.PNG,100,file);
                }
            }
        }
    }
}
