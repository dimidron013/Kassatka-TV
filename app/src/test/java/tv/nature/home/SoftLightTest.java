package tv.nature.home;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.ExecutorService;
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
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SoftLightTest {
    @Test public void menuSelectionChangesInkAndPlateTogether() throws Exception {
        var controller=Robolectric.buildActivity(IptvSettingsActivity.class);
        IptvSettingsActivity screen=controller.get();
        IptvStore.clear(screen);
        IptvStore.importDemo(screen);
        controller.setup();
        try {
            ExecutorService worker=getField(screen,"worker");
            for(int i=0;i<3;i++) {
                worker.submit(()->{}).get(10,TimeUnit.SECONDS);
                shadowOf(Looper.getMainLooper()).idle();
            }
            ListView list=getField(screen,"list");
            View decor=screen.getWindow().getDecorView();
            int w=1920,h=1080;
            decor.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
            decor.layout(0,0,w,h);
            assertTrue(list.getChildCount()>=3);
            list.requestFocusFromTouch();
            list.setSelection(0);
            shadowOf(Looper.getMainLooper()).idle();
            decor.layout(0,0,w,h);
            View first=list.getChildAt(0);
            TextView label=getField(first,"name");
            assertEquals(screen.getString(R.string.iptv_favorites),label.getText().toString());
            assertTrue(first.isSelected());
            assertEquals(SoftLight.INK,label.getCurrentTextColor());
            int[] xy=new int[2];
            first.getLocationInWindow(xy);
            assertEquals(.055f,xy[0]/(float)w,.02f);
            assertEquals(.22f,xy[1]/(float)h,.02f);
            assertEquals(.465f,first.getWidth()/(float)w,.02f);
            assertRowGap(list);
            capture(screen,decor,"soft-iptv");
            list.setSelection(list.getCount()-1);
            shadowOf(Looper.getMainLooper()).idle();
            capture(screen,decor,"soft-iptv-back");
            assertEquals(list.getCount()-1,list.getSelectedItemPosition());
            View last=list.getSelectedView();
            TextView back=getField(last,"name");
            assertEquals(screen.getString(R.string.ui_back),back.getText().toString());
            assertTrue("Back label clipped",last.getTop()+back.getBottom()<=list.getHeight());
            assertTrue(last.getTop()>=0 && last.getBottom()<=list.getHeight());
            list.setSelection(0);
            shadowOf(Looper.getMainLooper()).idle();
            decor.layout(0,0,w,h);
            first=list.getSelectedView();
            label=getField(first,"name");
            first.setSelected(false);
            assertEquals(SoftLight.TEXT,label.getCurrentTextColor());
            first.setSelected(true);
            assertEquals(SoftLight.INK,label.getCurrentTextColor());
            assertSame(SoftLight.face(screen,600),SoftLight.face(screen,600));
            list.performItemClick(first,0,0);
            for(int i=0;i<4;i++) {
                worker.submit(()->{}).get(10,TimeUnit.SECONDS);
                shadowOf(Looper.getMainLooper()).idle();
            }
            TextView counter=getField(screen,"countLabel");
            assertEquals("4 из 4",counter.getText().toString());
            assertTrue(counter.isShown());
            assertRowGap(list);
            capture(screen,decor,"soft-channels");
        } finally {
            controller.pause().stop().destroy();
            IptvStore.clear(screen);
        }
    }

    private static void assertRowGap(ListView list) {
        assertTrue(list.isVerticalScrollBarEnabled());
        assertTrue(list.getChildCount()>0);
        int right = list.getWidth() - list.getVerticalScrollbarWidth()
                - Math.round(8 * list.getResources().getDisplayMetrics().density);
        for (int i=0; i<list.getChildCount(); i++)
            assertTrue("IPTV row reaches the scrollbar", list.getChildAt(i).getRight()<=right);
    }

    static void capture(IptvSettingsActivity screen,View decor,String name) throws Exception {
        int w=1920,h=1080;
        decor.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        decor.layout(0,0,w,h);
        Bitmap bmp=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bmp);
        Drawable poster=screen.getDrawable(R.drawable.rivendell_poster);
        poster.setBounds(0,0,w,h);
        poster.draw(canvas);
        decor.draw(canvas);
        try(FileOutputStream file=new FileOutputStream(new File(System.getProperty("tv.previews"),name+".png"))) {
            bmp.compress(Bitmap.CompressFormat.PNG,100,file);
        }
        bmp.recycle();
    }

    @Test public void menuReflowsAndRestoresColumns() {
        var c=org.robolectric.RuntimeEnvironment.getApplication();
        SoftLight.Pair row=new SoftLight.Pair(c);
        TextView name=new TextView(c),value=new TextView(c);
        name.setText("Название города");
        value.setText("Петропавловск-Камчатский");
        name.setTextSize(24);
        value.setTextSize(24);
        row.addView(name,new android.widget.LinearLayout.LayoutParams(0,-2,1));
        row.addView(value,-2,-2);
        for(int w:new int[]{1600,370,1600}) {
            row.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),0);
            row.layout(0,0,w,row.getMeasuredHeight());
            if(w==370) assertTrue(value.getTop()>=name.getBottom());
            else assertTrue(value.getLeft()>=name.getRight());
            assertEquals(0,value.getLayout().getEllipsisCount(0));
        }
    }

    @Test public void scrollGapIsStableOnBothSidesAndRespectsHiddenBars() {
        var c=org.robolectric.RuntimeEnvironment.getApplication();
        android.widget.ScrollView v=new android.widget.ScrollView(c);
        v.setPaddingRelative(5,3,7,9);
        v.setVerticalScrollBarEnabled(false);
        SoftLight.scrollGap(v);
        assertFalse(v.isVerticalScrollBarEnabled());
        assertEquals(7,v.getPaddingEnd());
        v.setVerticalScrollBarEnabled(true);
        int min=v.getVerticalScrollbarWidth()+16;
        SoftLight.scrollGap(v);
        SoftLight.scrollGap(v);
        assertEquals(min,v.getPaddingEnd());
        assertEquals(5,v.getPaddingStart());
        assertEquals(9,v.getPaddingBottom());
        v.setVerticalScrollbarPosition(View.SCROLLBAR_POSITION_LEFT);
        v.setPadding(1,2,min+2,4);
        SoftLight.scrollGap(v);
        assertEquals(min,v.getPaddingLeft());
        assertEquals(min+2,v.getPaddingRight());
        v.setVerticalScrollbarPosition(View.SCROLLBAR_POSITION_RIGHT);
        v.setPadding(5,3,7,9);
        SoftLight.scrollGap(v);
        assertEquals(5,v.getPaddingLeft());
        assertEquals(min,v.getPaddingRight());
    }
}
