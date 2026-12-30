package tv.nature.home;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.getField;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w853dp-h533dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MenuEdgePreviewTest {
    private void capture(View root,int h,String name)throws Exception {
        int w=1280;
        root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        root.layout(0,0,w,h);
        Bitmap frame=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(frame);
        Drawable background=root.getContext().getDrawable(R.drawable.nature_1);
        background.setBounds(0,0,w,h);
        background.draw(canvas);
        root.draw(canvas);
        try(FileOutputStream file=new FileOutputStream(new File(System.getProperty("tv.previews"),name+".png"))){
            frame.compress(Bitmap.CompressFormat.PNG,100,file);
        }
        frame.recycle();
    }

    @Test public void menuEdges()throws Exception{
        var screen=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        try {
            screen.windowFocusChanged(true);
            SettingsPanel panel=screen.get().panel;
            View root=getField(panel,"contentRoot");
            LinearLayout rows=getField(panel,"options");
            rows.getChildAt(0).performClick();
            shadowOf(Looper.getMainLooper()).idleFor(300,TimeUnit.MILLISECONDS);
            rows=getField(panel,"options");
            MenuScrollView scroll=(MenuScrollView)rows.getParent();
            rows.getChildAt(0).requestFocusFromTouch();
            capture(root,800,"home-800");
            capture(root,720,"home-720");
            int last=rows.getChildCount()-2;
            View target=rows.getChildAt(last);
            int header=root.getHeight()-scroll.getHeight();
            int cropped=header+rows.getTop()+target.getTop()+target.getHeight()/2;
            capture(root,cropped,"home-half");
            assertTrue(scroll.canScrollVertically(1));
            assertTrue(scroll.getBottomFadingEdgeStrength()>0f);
            int lower=cropped+target.getHeight()/5;
            scroll.setVerticalFadingEdgeEnabled(false);
            capture(root,lower,"home-lower-plain");
            scroll.setVerticalFadingEdgeEnabled(true);
            capture(root,lower,"home-lower");
            assertTrue(scroll.getBottomFadingEdgeStrength()>0f);
            capture(root,header+rows.getTop()+target.getBottom(),"home-whole");
            assertTrue(scroll.canScrollVertically(1));
            assertEquals(0f,scroll.getBottomFadingEdgeStrength(),0f);
            assertTrue(target.requestFocusFromTouch());
            scroll.scrollTo(0,rows.getHeight());
            capture(root,cropped,"home-focus");
            assertSame(target,rows.findFocus());
            assertTrue(target.getTop()>=scroll.getScrollY());
            assertTrue(target.getBottom()<=scroll.getScrollY()+scroll.getHeight());
            assertTrue(rows.getChildAt(last+1).requestFocusFromTouch());
            scroll.scrollTo(0,rows.getHeight());
            capture(root,cropped,"home-end");
            assertFalse(scroll.canScrollVertically(1));
            assertTrue(rows.getChildAt(last+1).getBottom()<=scroll.getScrollY()+scroll.getHeight());
            screen.get().onBackPressed();
            shadowOf(Looper.getMainLooper()).idleFor(300,TimeUnit.MILLISECONDS);
            capture(root,800,"short");
            assertFalse(scroll.canScrollVertically(1));
            assertEquals(0f,scroll.getBottomFadingEdgeStrength(),0f);
        } finally {
            screen.pause().stop().destroy();
        }
    }
}
