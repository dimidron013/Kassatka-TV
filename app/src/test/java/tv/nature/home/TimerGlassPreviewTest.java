package tv.nature.home;

import android.app.Application;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Preview only. No overrides are packaged in the launcher. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, application=Application.class, qualifiers="ru-w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class TimerGlassPreviewTest {
    final int w=1920, h=1080;
    RemoteKeyService service;
    HaierTimerOverlay menu;
    FrameLayout root;
    LinearLayout panel;
    View[] rows;
    void settle(){
        ScrollView scroll=root.findViewById(R.id.timerItemsScroll);
        for(int i=0;i<35;i++) {
            shadowOf(Looper.getMainLooper()).idleFor(16,TimeUnit.MILLISECONDS);
            scroll.computeScroll();
        }
        root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                     View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        root.layout(0,0,w,h);
    }
    void select(int code, int index) {
        menu.handleKey(code);
        settle();
        assertEquals(index,(int)ReflectionHelpers.getField(menu,"selected"));
        Rect bounds=new Rect();
        rows[index].getDrawingRect(bounds);
        root.offsetDescendantRectToMyCoords(rows[index],bounds);
        System.out.println("row "+index+" "+bounds+" panel "+panel.getTop()+".."+panel.getBottom()
            +" scrollY="+root.findViewById(R.id.timerItemsScroll).getScrollY());
        assertTrue(bounds.top>=panel.getTop() && bounds.bottom<=panel.getBottom());
    }
    Bitmap draw(int scene) {
        Bitmap frame=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        ImageView background=new ImageView(root.getContext());
        background.setScaleType(ImageView.ScaleType.CENTER_CROP);
        background.setImageResource(scene);
        background.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                     View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        background.layout(0,0,w,h);
        Canvas canvas=new Canvas(frame);
        background.draw(canvas);
        root.draw(canvas);
        return frame;
    }
    void save(String name, Bitmap b) throws Exception {
        try(FileOutputStream s=new FileOutputStream(new File(System.getProperty("tv.previews"),name+".png"))){
            b.compress(Bitmap.CompressFormat.PNG,100,s);
        }
    }
    @Test public void centerReturnsToTimerAndIgnoresRightInsideVolume() {
        var controller = Robolectric.buildService(RemoteKeyService.class).create();
        menu = new HaierTimerOverlay(controller.get());
        menu.show();
        root = ReflectionHelpers.getField(menu,"root");
        menu.handleKey(KeyEvent.KEYCODE_DPAD_DOWN);
        menu.handleKey(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals(View.VISIBLE,root.findViewById(R.id.deviceItems).getVisibility());
        assertTrue(root.findViewById(R.id.networkRow).isActivated());
        menu.handleKey(KeyEvent.KEYCODE_DPAD_DOWN);
        assertTrue(root.findViewById(R.id.bluetoothRow).isActivated());
        menu.handleKey(KeyEvent.KEYCODE_BACK);
        assertEquals(1,(int)ReflectionHelpers.getField(menu,"selected"));
        menu.handleKey(KeyEvent.KEYCODE_DPAD_CENTER);
        menu.handleKey(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertNotNull(ReflectionHelpers.getField(menu,"choiceCard"));
        assertEquals(View.GONE,root.findViewById(R.id.deviceItems).getVisibility());
        menu.hide();
        controller.destroy();
    }

    @Test public void comparison() throws Exception {
        var controller=Robolectric.buildService(RemoteKeyService.class).create();
        service=controller.get();
        menu=new HaierTimerOverlay(service);
        menu.show();
        assertTrue(menu.isShowing());
        root=ReflectionHelpers.getField(menu,"root");
        panel=root.findViewById(R.id.timerGlassCard);
        rows=ReflectionHelpers.getField(menu,"rows");
        settle();
        assertEquals(1f,panel.getAlpha(),.001f);
        for(int i=1;i<=6;i++) select(KeyEvent.KEYCODE_DPAD_DOWN,i);
        select(KeyEvent.KEYCODE_DPAD_DOWN,6);
        for(int i=5;i>=0;i--) select(KeyEvent.KEYCODE_DPAD_UP,i);
        select(KeyEvent.KEYCODE_DPAD_UP,0);
        select(KeyEvent.KEYCODE_DPAD_DOWN,1);
        select(KeyEvent.KEYCODE_DPAD_CENTER,1);
        assertNotNull(ReflectionHelpers.getField(menu,"choiceCard"));
        save("volume",draw(R.drawable.nature_1));
        select(KeyEvent.KEYCODE_BACK,1);
        assertNull(ReflectionHelpers.getField(menu,"choiceCard"));
        assertEquals(92,rows[1].getHeight());
        assertEquals(Color.WHITE,((TextView)((LinearLayout)rows[1]).getChildAt(1)).getCurrentTextColor());
        assertEquals(0xFFD0E4F9,((TextView)((LinearLayout)rows[0]).getChildAt(1)).getCurrentTextColor());
        save("timers-day",draw(R.drawable.nature_1));
        save("timers-night",draw(R.drawable.tenet_inspired_camp));
        menu.destroy();
        controller.destroy();
    }

    <T extends android.app.Activity> void preview(Class<T> type,String name) throws Exception {
        var ctrl=Robolectric.buildActivity(type).setup();
        shadowOf(Looper.getMainLooper()).idleFor(750,TimeUnit.MILLISECONDS);
        root=(FrameLayout)((ViewGroup)ctrl.get().findViewById(android.R.id.content)).getChildAt(0);
        if (type.equals(RemoteButtonsActivity.class)) {
            TextView status=ReflectionHelpers.getField(ctrl.get(),"status");
            status.setText("Служба кнопок работает");
        }
        root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                     View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        root.layout(0,0,w,h);
        assertTrue(root.getChildCount()>0);
        if(type.equals(RemoteButtonsActivity.class)) {
            LinearLayout list=ReflectionHelpers.getField(ctrl.get(),"rows");
            assertTrue(list.getChildCount()>=6);
            assertTrue(list.getChildAt(5).getBottom()<=((ScrollView)list.getParent()).getHeight());
        }
        if (type.equals(SettingsTestActivity.class)) {
            LinearLayout rows=ReflectionHelpers.getField(((SettingsTestActivity)ctrl.get()).panel,"options");
            rows.getChildAt(0).requestFocusFromTouch();
            save(name,draw(R.drawable.nature_1));
            String[] pages={"home","screensaver","remote","inputs","system"};
            for(int i=0;i<5;i++){
                rows.getChildAt(i).performClick();
                shadowOf(Looper.getMainLooper()).idleFor(300,TimeUnit.MILLISECONDS);
                save("settings-"+pages[i],draw(R.drawable.nature_1));
                ctrl.get().onBackPressed();
                shadowOf(Looper.getMainLooper()).idleFor(200,TimeUnit.MILLISECONDS);
            }
        } else if (type.equals(DiagnosticsActivity.class)) {
            save(name,draw(R.drawable.nature_1));
            TextView primary=ReflectionHelpers.getField(ctrl.get(),"primary");
            primary.performClick();
            shadowOf(Looper.getMainLooper()).idleFor(150,TimeUnit.MILLISECONDS);
            root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
            root.layout(0,0,w,h);
            save("log-confirm",draw(R.drawable.nature_1));
            ctrl.get().onBackPressed();
        } else save(name,draw(R.drawable.nature_1));
        ctrl.pause().stop().destroy();
    }
    @Test public void settings() throws Exception {preview(SettingsTestActivity.class,"settings");}
    @Test public void wallpapers() throws Exception {preview(WallpaperLibraryActivity.class,"wallpapers");}
    @Test public void hdmi() throws Exception {preview(InputSourceActivity.class,"hdmi");}
    @Test public void buttons() throws Exception {
        org.robolectric.shadows.ShadowBuild.setManufacturer("Haier");
        preview(RemoteButtonsActivity.class,"buttons");
    }
    @Test public void log() throws Exception {
        org.robolectric.shadows.ShadowBuild.setManufacturer("Haier");
        org.robolectric.shadows.ShadowBuild.setModel("MatrixTV AEL");
        for (String line:new String[]{"App started 3.84 (106), SDK=34","Update check started auto v3.84",
                "Update check no update","Key code=3 scan=172","Home retry after Google TV","HDMI list empty"})
            DiagnosticLog.add(RuntimeEnvironment.getApplication(),line);
        preview(DiagnosticsActivity.class,"log");
    }
    @Test public void fallback() throws Exception {preview(TimerMenuActivity.class,"fallback");}
}
