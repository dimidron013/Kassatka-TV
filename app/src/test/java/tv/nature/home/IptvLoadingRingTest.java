package tv.nature.home;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.widget.FrameLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.getField;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 34}, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class IptvLoadingRingTest {
    @Test public void onlyAttachedVisibleUnknownProgressSpins() {
        var host = Robolectric.buildActivity(Activity.class).setup();
        FrameLayout parent = new FrameLayout(host.get());
        host.get().setContentView(parent);
        IptvLoadingRing ring = new IptvLoadingRing(host.get());
        ObjectAnimator spin = getField(ring, "spin");
        ring.onVisibilityAggregated(true);
        assertFalse(spin.isStarted());
        ring.setVisibility(View.INVISIBLE);
        parent.addView(ring, 48, 48);
        assertFalse(spin.isStarted());
        ring.setVisibility(View.VISIBLE);
        ring.onVisibilityAggregated(true);
        assertTrue(spin.isStarted());
        spin.setCurrentPlayTime(spin.getDuration() / 2);
        assertEquals(180f, ring.getRotation(), .1f);
        ring.setProgress(-1);
        assertEquals(180f, ring.getRotation(), .1f);
        ring.setProgress(0);
        assertFalse(spin.isStarted());
        assertEquals(0f, ring.getRotation(), 0f);
        ring.setProgress(75);
        assertFalse(spin.isStarted());
        ring.setProgress(-1);
        assertTrue(spin.isStarted());
        ring.onVisibilityAggregated(false);
        assertFalse(spin.isStarted());
        ring.onVisibilityAggregated(true);
        assertTrue(spin.isStarted());
        parent.removeView(ring);
        assertFalse(spin.isStarted());
        host.pause().stop().destroy();
    }

    @Test public void reducedMotionKeepsStaticSegment() {
        var host = Robolectric.buildActivity(Activity.class).setup();
        float scale = ReflectionHelpers.getStaticField(ValueAnimator.class, "sDurationScale");
        try {
            setScale(0f);
            IptvLoadingRing ring = new IptvLoadingRing(host.get());
            host.get().setContentView(ring);
            ring.onVisibilityAggregated(true);
            ObjectAnimator spin = getField(ring, "spin");
            assertFalse(spin.isStarted());
            assertTrue(litPixels(render(ring, -1)) > 0);
        } finally {
            setScale(scale);
            host.pause().stop().destroy();
        }
    }

    private static void setScale(float value) {
        ReflectionHelpers.callStaticMethod(ValueAnimator.class, "setDurationScale",
                ReflectionHelpers.ClassParameter.from(float.class, value));
    }

    @Test public void transparentCenterAndProportionalClockwiseFill() {
        IptvLoadingRing ring = new IptvLoadingRing(RuntimeEnvironment.getApplication());
        Bitmap empty = render(ring, 0);
        assertEquals(0, litPixels(empty));
        assertTrue(Color.alpha(empty.getPixel(30, 4)) > 0);
        Bitmap quarter = render(ring, 25);
        assertTrue(Color.alpha(quarter.getPixel(48, 11)) > 220);
        assertTrue(Color.alpha(quarter.getPixel(11, 48)) < 220);
        Bitmap full = render(ring, 100);
        int total = litPixels(full);
        assertTrue(total > 0);
        assertEquals(.25f, (float) litPixels(quarter) / total, .05f);
        assertEquals(.30f, (float) litPixels(render(ring, -1)) / total, .05f);
        assertEquals(total, litPixels(render(ring, 120)));
        assertEquals(0, Color.alpha(full.getPixel(30, 30)));
        assertEquals(0, Color.alpha(full.getPixel(0, 0)));
        assertTrue(Color.green(full.getPixel(48, 48)) > Color.green(full.getPixel(11, 11)));
    }

    private static Bitmap render(IptvLoadingRing ring, int progress) {
        ring.layout(0, 0, 60, 60);
        ring.setProgress(progress);
        Bitmap image = Bitmap.createBitmap(60, 60, Bitmap.Config.ARGB_8888);
        ring.draw(new Canvas(image));
        return image;
    }

    private static int litPixels(Bitmap image) {
        int count = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (Color.alpha(image.getPixel(x, y)) > 220) count++;
            }
        }
        return count;
    }
}
