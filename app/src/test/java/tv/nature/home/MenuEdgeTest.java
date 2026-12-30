package tv.nature.home;

import android.app.Application;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={28,34},application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class MenuEdgeTest {
    private static void layout(View view,int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(640,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
        view.layout(0,0,640,height);
    }

    @Test public void onlyClippedUnselectedRowFades() {
        Context context=RuntimeEnvironment.getApplication();
        MenuScrollView view=new MenuScrollView(context);
        LinearLayout rows=new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        view.addView(rows);
        for (int i=0;i<5;i++) rows.addView(new View(context),-1,100);
        layout(view,245);
        assertEquals(0f,view.getTopFadingEdgeStrength(),0f);
        assertEquals(45f,view.getVerticalFadingEdgeLength()*view.getBottomFadingEdgeStrength(),.01f);
        View clipped=rows.getChildAt(2);
        clipped.setActivated(true);
        assertEquals(0f,view.getBottomFadingEdgeStrength(),0f);
        clipped.setActivated(false);
        clipped.setFocusableInTouchMode(true);
        assertTrue(clipped.requestFocus());
        // Focus reveals the target. Recreate an intermediate frame with the same focus.
        assertTrue(clipped.getBottom()<=view.getScrollY()+view.getHeight());
        view.scrollTo(0,0);
        assertTrue(clipped.hasFocus());
        assertEquals(0f,view.getBottomFadingEdgeStrength(),0f);
        clipped.clearFocus();
        view.scrollTo(0,55);
        assertTrue(view.canScrollVertically(1));
        assertEquals(0f,view.getBottomFadingEdgeStrength(),0f);
        view.scrollTo(0,65);
        assertEquals(10f,view.getVerticalFadingEdgeLength()*view.getBottomFadingEdgeStrength(),.01f);
        assertEquals(0f,view.getTopFadingEdgeStrength(),0f);
        view.scrollTo(0,95);
        assertTrue(view.getBottomFadingEdgeStrength()>0f);
        assertTrue(view.getBottomFadingEdgeStrength()<1f);
        view.scrollTo(0,500);
        assertEquals(0f,view.getBottomFadingEdgeStrength(),0f);
        rows.removeViews(2,3);
        layout(view,245);
        assertEquals(0f,view.getBottomFadingEdgeStrength(),0f);
    }

    @Test public void gapPressedRowAndFocusInsideChoiceNeverFade() {
        Context context=RuntimeEnvironment.getApplication();
        LinearLayout rows=new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        assertEquals(0f,EdgeScrollView.strength(rows,50,64),0f);
        rows.addView(new View(context),-1,100);
        LinearLayout choice=new LinearLayout(context);
        TextView button=new TextView(context);
        button.setFocusableInTouchMode(true);
        choice.addView(button,-1,-1);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,100);
        params.topMargin=20;
        rows.addView(choice,params);
        rows.addView(new View(context),-1,100);
        layout(rows,320);
        assertEquals(0f,EdgeScrollView.strength(rows,110,64),0f);
        assertEquals(0f,EdgeScrollView.strength(rows,120,64),0f);
        assertEquals(0f,EdgeScrollView.strength(rows,170,0),0f);
        assertEquals(1f,EdgeScrollView.strength(rows,190,64),0f);
        assertEquals(.25f,EdgeScrollView.strength(rows,216,64),0f);
        choice.setVisibility(View.INVISIBLE);
        assertEquals(0f,EdgeScrollView.strength(rows,170,64),0f);
        choice.setVisibility(View.VISIBLE);
        choice.setPressed(true);
        assertEquals(0f,EdgeScrollView.strength(rows,170,64),0f);
        choice.setPressed(false);
        choice.setSelected(true);
        assertEquals(0f,EdgeScrollView.strength(rows,170,64),0f);
        choice.setSelected(false);
        SoftLight.choice(button,true);
        assertTrue(button.isActivated());
        SoftLight.choice(button,false);
        assertFalse(button.isActivated());
        assertEquals(50f/64,EdgeScrollView.strength(rows,170,64),0f);
        assertTrue(button.requestFocus());
        assertTrue(choice.hasFocus());
        assertFalse(choice.isFocused());
        assertEquals(0f,EdgeScrollView.strength(rows,170,64),0f);
    }

    @Test public void scrollAccountsForBothInsetsAndEmptyPage() {
        Context context=RuntimeEnvironment.getApplication();
        EdgeScrollView view=new EdgeScrollView(context);
        view.setPadding(0,12,0,18);
        LinearLayout rows=new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        view.addView(rows);
        for(int i=0;i<4;i++)rows.addView(new View(context),-1,100);
        layout(view,260);
        assertEquals(64,view.getVerticalFadingEdgeLength());
        assertEquals(30f/64,view.getBottomFadingEdgeStrength(),0f);
        rows.removeAllViews();
        layout(view,260);
        assertEquals(0f,view.getBottomFadingEdgeStrength(),0f);
    }

    @Test public void recycledListFadesOnlyAtTheBottom() {
        Context context=RuntimeEnvironment.getApplication();
        EdgeScrollView.MenuList view=new EdgeScrollView.MenuList(context);
        view.setDividerHeight(0);
        view.setSelector(new android.graphics.drawable.ColorDrawable(0));
        view.setAdapter(new ArrayAdapter<String>(context,android.R.layout.simple_list_item_1,
                new String[]{"1","2","3","4","5"}) {
            @Override public View getView(int position,View convertView,ViewGroup parent) {
                TextView row=(TextView)super.getView(position,convertView,parent);
                row.setHeight(100);
                return row;
            }
        });
        layout(view,250);
        assertEquals(0,view.getCacheColorHint());
        assertEquals(64,view.getVerticalFadingEdgeLength());
        assertTrue(view.getBottomFadingEdgeStrength()>0f);
        assertEquals(0f,view.getTopFadingEdgeStrength(),0f);
        view.setSelection(4);
        layout(view,250);
        assertFalse(view.canScrollList(1));
        assertEquals(0f,view.getBottomFadingEdgeStrength(),0f);
        assertEquals(0f,view.getTopFadingEdgeStrength(),0f);
    }
}
