package tv.nature.home;

import android.animation.ValueAnimator;
import android.app.Application;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowChoreographer;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, application=Application.class, qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class MenuScrollTest {
    // Debug adds the Emby demo row, so only release stages the fixed page.
    private static final int HOME_ROWS=BuildConfig.DEBUG ? 11 : 10;
    private ActivityController<SettingsTestActivity> screen;
    private LinearLayout rows;
    private ScrollView scroll;

    @Before public void openSystem() {
        screen=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        screen.windowFocusChanged(true);
        rows=getField(screen.get().panel,"options");
        scroll=(ScrollView) rows.getParent();
        rows.getChildAt(4).performClick();
        frames(24);
        rows.getChildAt(1).requestFocusFromTouch();
        frames(24);
        callStaticMethod(ValueAnimator.class,"setDurationScale",from(float.class,1f));
        ShadowChoreographer.setPaused(true);
        ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16));
    }

    @After public void close() {
        screen.pause().stop().destroy();
        callStaticMethod(ValueAnimator.class,"setDurationScale",from(float.class,0f));
    }

    private void frames(int n) {
        for(int i=0;i<n;i++) {
            shadowOf(Looper.getMainLooper()).idleFor(16,java.util.concurrent.TimeUnit.MILLISECONDS);
            scroll.computeScroll();
        }
    }

    private void key(int code) {
        scroll.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,code));
        scroll.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,code));
    }

    @Test public void repeatsDoNotSnapAndFinishWithTheLastRowFullyVisible() {
        int maxStep=0;
        for(int i=2;i<rows.getChildCount();i++) {
            int before=scroll.getScrollY();
            key(KeyEvent.KEYCODE_DPAD_DOWN);
            assertSame(rows.getChildAt(i),rows.getFocusedChild());
            assertEquals(before,scroll.getScrollY());
            for(int j=0;j<6;j++) {
                frames(1);
                int y=scroll.getScrollY();
                assertTrue(y>=before);
                maxStep=Math.max(maxStep,y-before);
                before=y;
            }
        }
        frames(14);
        assertTrue(maxStep>0 && maxStep<rows.getFocusedChild().getHeight());
        assertTrue(rows.getFocusedChild().getBottom()<=scroll.getScrollY()+scroll.getHeight());
        for(int i=rows.getChildCount()-2;i>=1;i--) {
            key(KeyEvent.KEYCODE_DPAD_UP);
            assertSame(rows.getChildAt(i),rows.getFocusedChild());
            frames(6);
        }
        frames(14);
        assertTrue(rows.getFocusedChild().getTop()>=scroll.getScrollY());
    }

    @Test public void changingPageMidScrollCancelsMotion() {
        for(int i=2;i<rows.getChildCount();i++) {
            key(KeyEvent.KEYCODE_DPAD_DOWN);
            frames(5);
        }
        assertTrue(scroll.getScrollY()>0);
        screen.get().onBackPressed();
        frames(25);
        assertEquals(0,scroll.getScrollY());
        assertSame(rows.getChildAt(4),rows.getFocusedChild());
    }

    @Test @Config(sdk={28,34}) public void quickBackAndReentryKeepHomeFocus() {
        screen.get().onBackPressed();
        frames(24);
        for (int wait : new int[]{3,24}) {
            rows.getChildAt(0).performClick();
            frames(wait);
            assertSame(rows.getChildAt(0),rows.getFocusedChild());
            assertEquals(HOME_ROWS,rows.getChildCount());
            assertSame(rows.getChildAt(6),rows.findViewWithTag("iptvSettings"));
            screen.get().onBackPressed();
            frames(wait);
            assertSame(rows.getChildAt(0),rows.getFocusedChild());
        }
        assertEquals(1f,scroll.getAlpha(),0.001f);
        assertEquals(0f,scroll.getTranslationX(),0.001f);
        assertEquals(View.LAYER_TYPE_NONE,scroll.getLayerType());
        assertEquals(0,scroll.getScrollY());
    }

    @Test public void preparedRowsBindOnlyAtEntry() {
        screen.get().onBackPressed();
        frames(65);
        java.util.ArrayDeque<LinearLayout> pending=getField(screen.get().panel,"spareCategories");
        assertEquals(2,pending.size());
        LinearLayout city=pending.peek();
        assertEquals(!BuildConfig.DEBUG,city.getMeasuredWidth()>0);
        assertFalse(city.hasOnClickListeners());
        assertFalse(city.isShown());
        assertSame(rows.getChildAt(4),rows.getFocusedChild());
        rows.getChildAt(0).requestFocusFromTouch();
        screen.get().panel.prefs().edit().putString("weather_city","Москва").commit();
        rows.getChildAt(0).performClick();
        rows=getField(screen.get().panel,"options");
        scroll=(ScrollView) rows.getParent();
        frames(40);
        assertSame(city,rows.getChildAt(2));
        assertEquals(HOME_ROWS,rows.getChildCount());
        assertSame(rows.getChildAt(0),rows.getFocusedChild());
        assertEquals(2,(int)getField(screen.get().panel,"cityRow"));
        assertEquals(5,(int)getField(screen.get().panel,"watchRow"));
        assertSame(rows.getChildAt(6),rows.findViewWithTag("iptvSettings"));
        assertSame(rows.getChildAt(7),rows.findViewWithTag("jumpMode"));
        for(int i=0;i<rows.getChildCount();i++) assertTrue(rows.getChildAt(i).hasOnClickListeners());
        assertEquals("Москва",((android.widget.TextView)city.getChildAt(1)).getText().toString());
        assertEquals(5,pending.size());
        screen.get().onBackPressed();
        assertTrue(pending.isEmpty());
        assertSame(rows.getChildAt(0),rows.getFocusedChild());
    }

    @Test public void premeasuredHomeRowsWorkInOtherSections() {
        screen.get().onBackPressed();
        frames(65);
        java.util.ArrayDeque<android.widget.TextView> pending=getField(screen.get().panel,"spareRows");
        android.widget.TextView first=pending.getFirst();
        assertEquals(!BuildConfig.DEBUG,first.getMeasuredWidth()>0);
        assertFalse(first.hasOnClickListeners());
        String old=first.getText().toString();
        rows.getChildAt(1).performClick();
        frames(24);
        assertSame(rows,first.getParent());
        assertNotEquals(old,first.getText().toString());
        assertTrue(first.hasOnClickListeners());
        screen.get().onBackPressed();
        assertSame(rows.getChildAt(1),rows.getFocusedChild());
    }

    @Test public void disabledAnimationsKeepFocusVisible() {
        callStaticMethod(ValueAnimator.class,"setDurationScale",from(float.class,0f));
        for(int i=2;i<rows.getChildCount();i++) {
            key(KeyEvent.KEYCODE_DPAD_DOWN);
            frames(20);
        }
        View last=rows.getChildAt(rows.getChildCount()-1);
        assertSame(last,rows.getFocusedChild());
        assertTrue(last.getBottom()<=scroll.getScrollY()+scroll.getHeight());
    }
}
