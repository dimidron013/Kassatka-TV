package tv.nature.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.widget.LinearLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={28,34})
public class LaunchMotionTest {
    @Test public void tileAndMirrorSettleBeforeHandoff() {
        Context context=RuntimeEnvironment.getApplication();
        LinearLayout row=new LinearLayout(context);
        HomeTile tile=new HomeTile(context);
        row.addView(tile);
        tile.layout(50,0,320,150);
        tile.setFocusableInTouchMode(true);
        assertTrue(tile.requestFocus());
        TileReflection mirror=new TileReflection(context,row);
        tile.reflection=mirror;
        int[] starts={0};
        ValueAnimator lift=TvMotion.jump(tile,()->starts[0]++,()->{});
        lift.start();
        lift.setCurrentFraction(0f);
        assertTrue(tile.getScaleX()>tile.getScaleY());
        lift.setCurrentFraction(.24f);
        assertTrue(tile.getScaleX()<tile.getScaleY());
        lift.setCurrentFraction(.46f);
        assertEquals(-51f,tile.getTranslationY(),.01f);
        assertEquals(9.75f,mirror.getTranslationY(),.01f);
        assertEquals(.42f,mirror.getAlpha(),.01f);
        assertEquals(.68f,mirror.getScaleY(),.01f);
        lift.setCurrentFraction(.68f);
        assertTrue(tile.getTranslationY()>-51f && tile.getTranslationY()<-10f);
        lift.setCurrentFraction(1f);
        assertTrue(tile.getScaleX()>tile.getScaleY());
        assertEquals(0,mirror.getTranslationY(),.01f);
        float contact=tile.getTranslationY();
        lift.setCurrentFraction(1.025f);
        assertTrue(tile.getTranslationY()<contact);
        assertTrue(mirror.getTranslationY()>0);
        assertEquals(0,starts[0]);
        lift.cancel();
        assertEquals(0,starts[0]);
        assertEquals(TvMotion.dockScale(tile),tile.getScaleX(),.001f);
        assertEquals(tile.getScaleX(),tile.getScaleY(),.001f);
        assertEquals(0,tile.getTranslationY(),0);
        assertEquals(0,mirror.getTranslationY(),0);
        assertEquals(1,mirror.getAlpha(),0);
        assertEquals(1,mirror.getScaleY(),0);
        tile.reflection=null;
        lift=TvMotion.jump(tile,()->starts[0]++,()->{});
        lift.start();
        lift.end();
        assertEquals(1,starts[0]);
        assertEquals(0,tile.getTranslationY(),0);
    }
}
