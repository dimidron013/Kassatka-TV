package tv.nature.home;

import android.app.Application;
import android.content.Intent;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Looper;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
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

    @Test @Config(qualifiers="ru-w640dp-h360dp-land-xhdpi")
    public void compactChoiceAndBack() {
        var ctrl=Robolectric.buildService(RemoteKeyService.class).create();
        TimerOverlay timer=new TimerOverlay(ctrl.get(),false);
        try {
            timer.show();
            root=ReflectionHelpers.getField(timer,"root");
            timer.handleKey(KeyEvent.KEYCODE_DPAD_DOWN);
            timer.handleKey(KeyEvent.KEYCODE_DPAD_CENTER);
            shadowOf(Looper.getMainLooper()).idleFor(350,TimeUnit.MILLISECONDS);
            root.measure(View.MeasureSpec.makeMeasureSpec(1280,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(720,View.MeasureSpec.EXACTLY));
            root.layout(0,0,1280,720);
            panel=root.findViewById(R.id.timerGlassCard);
            assertEquals(View.INVISIBLE,panel.getVisibility());
            LinearLayout popup=ReflectionHelpers.getField(timer,"choiceCard");
            assertTrue(popup.getLeft()>=0 && popup.getRight()<=1280);
            assertTrue(popup.getTop()>=0 && popup.getBottom()<=720);
            assertTrue(popup.getChildAt(popup.getChildCount()-1).getBottom()<=popup.getHeight());
            timer.handleKey(KeyEvent.KEYCODE_BACK);
            assertEquals(View.VISIBLE,panel.getVisibility());
            assertTrue(root.findViewById(R.id.btnRivendell).isActivated());
        } finally { timer.destroy(); ctrl.destroy(); }
    }

    @Test public void editAndReturn() throws Exception {
        var controller=Robolectric.buildService(RemoteKeyService.class).create();
        TimerOverlay timer=new TimerOverlay(controller.get(),true);
        try {
            timer.show();
            root=ReflectionHelpers.getField(timer,"root");
            settle();
            android.os.Bundle state=new android.os.Bundle();
            state.putString("on_label","07:30 · каждый день");
            state.putInt("on_mode",1);
            state.putInt("on_hour",7);
            state.putInt("on_minute",30);
            state.putString("off_label","22:45 · один раз");
            state.putInt("off_mode",2);
            state.putString("sleep_label","через 27 мин");
            state.putLong("sleep_at",System.currentTimeMillis()+27*60000L);
            state.putBoolean("video_enabled",true);
            state.putInt("video_volume",40);
            ReflectionHelpers.setField(timer,"state",state);
            ReflectionHelpers.callInstanceMethod(timer,"renderState");
            settle();
            save("timer-active",draw(R.drawable.nature_1));
            int ok=KeyEvent.KEYCODE_DPAD_CENTER,down=KeyEvent.KEYCODE_DPAD_DOWN;
            timer.handleKey(ok);
            timer.handleKey(down);
            settle();
            TextView[] modes=ReflectionHelpers.getField(timer,"choiceRows");
            assertNotNull(modes[1].getCompoundDrawablesRelative()[2]);
            assertFalse(modes[1].isActivated());
            assertTrue(modes[2].isActivated());
            assertNull(modes[2].getCompoundDrawablesRelative()[2]);
            save("timer-mode",draw(R.drawable.tenet_inspired_camp));
            timer.handleKey(ok);
            settle();
            timer.handleKey(down);
            settle();
            LinearLayout popup=ReflectionHelpers.getField(timer,"choiceCard");
            LinearLayout digits=(LinearLayout)popup.getChildAt(0);
            assertTrue(popup.getLeft()>root.findViewById(R.id.timerGlassCard).getRight());
            int left=popup.getLeft(),width=popup.getWidth(),top=popup.getTop();
            TextView hours=(TextView)digits.getChildAt(0);
            int digitWidth=hours.getWidth();
            assertEquals("08",hours.getText().toString());
            save("timer-hour",draw(R.drawable.nature_1));
            for(int i=0;i<16;i++) timer.handleKey(down);
            settle();
            assertEquals("23",hours.getText().toString());
            assertEquals(left,popup.getLeft());
            assertEquals(width,popup.getWidth());
            assertEquals(top,popup.getTop());
            assertEquals(digitWidth,hours.getWidth());
            TextView[] rows=ReflectionHelpers.getField(timer,"choiceRows");
            assertTrue(rows[24].isActivated()); // Back follows hour 23 and keeps the last draft.
            for(int i=0;i<16;i++) timer.handleKey(KeyEvent.KEYCODE_DPAD_UP);
            assertEquals("08",hours.getText().toString());
            settle();
            timer.handleKey(ok);
            settle();
            timer.handleKey(down);
            settle();
            popup=ReflectionHelpers.getField(timer,"choiceCard");
            digits=(LinearLayout)popup.getChildAt(0);
            assertEquals("08",((TextView)digits.getChildAt(0)).getText().toString());
            assertEquals("35",((TextView)digits.getChildAt(2)).getText().toString());
            assertEquals(top,popup.getTop());
            assertEquals(left,popup.getLeft());
            save("timer-minute",draw(R.drawable.tenet_inspired_camp));
            assertEquals(7,(int)ReflectionHelpers.getField(timer,"selectedChoice"));
            timer.handleKey(KeyEvent.KEYCODE_BACK);
            assertNull(ReflectionHelpers.getField(timer,"choiceCard"));
            assertTrue(root.findViewById(R.id.btnTurnOnTv).isActivated());
            assertEquals(7,state.getInt("on_hour"));
            assertEquals(30,state.getInt("on_minute"));
            for(int i=0;i<4;i++) timer.handleKey(down);
            timer.handleKey(ok);
            settle();
            timer.handleKey(down);
            settle();
            save("timer-sleep",draw(R.drawable.nature_1));
            timer.handleKey(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue(root.findViewById(R.id.btnSleepTimer).isActivated());
        } finally { timer.destroy(); controller.destroy(); }
    }

    @Test public void localTimer() throws Exception {
        var ctrl=Robolectric.buildActivity(TimerMenuActivity.class).setup();
        try {
            ctrl.windowFocusChanged(true);
            root=(FrameLayout)((FrameLayout)ctrl.get().findViewById(android.R.id.content)).getChildAt(0);
            root.findViewById(R.id.btnTurnOnTv).requestFocusFromTouch();
            settle();
            save("timer-local",draw(R.drawable.nature_1));
        } finally { ctrl.pause().stop().destroy(); }
    }

    @Test public void fallbackOpensOnSleepAndRestoresFocusAfterQuickSettings() {
        Intent intent=new Intent(RuntimeEnvironment.getApplication(),TimerMenuActivity.class)
                .putExtra("focus_sleep",true);
        var ctrl=Robolectric.buildActivity(TimerMenuActivity.class,intent).setup();
        try {
            ctrl.windowFocusChanged(true);
            TimerMenuActivity activity=ctrl.get();
            shadowOf(Looper.getMainLooper()).idle();
            View sleep=activity.findViewById(R.id.btnSleepTimer);
            View card=activity.findViewById(R.id.timerGlassCard);
            assertSame(sleep,card.findFocus());
            assertTrue(sleep.isFocused());
            TextView value=activity.findViewById(R.id.valueSleepTimer);
            assertEquals(activity.getString(R.string.ui_tv_settings),value.getText().toString());
            activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_RIGHT));
            assertSame(activity.findViewById(R.id.networkRow),card.findFocus());
            activity.onBackPressed();
            assertSame(sleep,card.findFocus());
            assertTrue(sleep.isFocused());
            assertFalse(activity.isFinishing());
        } finally { ctrl.pause().stop().destroy(); }
    }

    @Test @Config(qualifiers="de-w960dp-h540dp-land-xhdpi")
    public void translatedOverlayPreservesPostponedDeadlineAndDisabledValue() {
        var ctrl=Robolectric.buildService(RemoteKeyService.class).create();
        TimerOverlay timer=new TimerOverlay(ctrl.get(),true);
        try {
            timer.show(true);
            root=ReflectionHelpers.getField(timer,"root");
            Bundle state=new Bundle();
            state.putString("on_label","Выкл");
            state.putInt("off_mode",1);
            state.putInt("off_hour",22);
            state.putInt("off_minute",55);
            state.putString("off_label","отложено до 23:05 · каждый день");
            ReflectionHelpers.setField(timer,"state",state);
            ReflectionHelpers.callInstanceMethod(timer,"renderState");
            settle();
            TextView sleep=root.findViewById(R.id.labelSleepTimer);
            assertEquals("de",UiLanguage.code());
            assertEquals(root.getResources().getString(R.string.ui_sleep_timer),sleep.getText().toString());
            assertTrue(root.findViewById(R.id.btnSleepTimer).isActivated());
            TextView off=root.findViewById(R.id.valueTurnOffTv);
            assertEquals("отложено до 23:05\nкаждый день",off.getText().toString());
            assertEquals(2,off.getLineCount());
            assertEquals(SoftLight.MINT,off.getCurrentTextColor());
            TextView on=root.findViewById(R.id.valueTurnOnTv);
            assertEquals("Выкл",on.getText().toString());
            assertEquals(SoftLight.SOFT,on.getCurrentTextColor());
            timer.handleKey(KeyEvent.KEYCODE_DPAD_UP);
            timer.handleKey(KeyEvent.KEYCODE_DPAD_CENTER);
            settle();
            LinearLayout menu=ReflectionHelpers.getField(timer,"choiceCard");
            TextView header=(TextView)menu.getChildAt(0);
            assertEquals(root.getResources().getString(R.string.ui_power_off_time),header.getText().toString());
            assertTrue(menu.getLeft()>root.findViewById(R.id.timerGlassCard).getRight());
            assertTrue(menu.getRight()<=root.getWidth());
            timer.handleKey(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue(root.findViewById(R.id.btnTurnOffTv).isActivated());
        } finally { timer.destroy(); ctrl.destroy(); }
    }

    @Test public void missingProviderReportsAnErrorWithoutChangingState() {
        var ctrl=Robolectric.buildService(RemoteKeyService.class).create();
        TimerOverlay timer=new TimerOverlay(ctrl.get(),true);
        try {
            var context=UiLanguage.wrap(ctrl.get().getApplicationContext());
            Bundle before=ReflectionHelpers.getField(timer,"state");
            Bundle result=ReflectionHelpers.callInstanceMethod(timer,"bridge",
                    ClassParameter.from(String.class,"state"),ClassParameter.from(Bundle.class,null));
            assertEquals(context.getString(R.string.ui_timers_unavailable),result.getString("error"));
            assertSame(before,ReflectionHelpers.getField(timer,"state"));
            assertFalse((boolean)ReflectionHelpers.getField(timer,"busy"));
        } finally { timer.destroy(); ctrl.destroy(); }
    }

    @Test public void haierAccentsOnlyValidTimes() {
        var ctrl=Robolectric.buildService(RemoteKeyService.class).create();
        menu=new HaierTimerOverlay(ctrl.get());
        try {
            var resolver=ctrl.get().getContentResolver();
            Settings.Global.putInt(resolver,"tv_timer_power_on_time_type_entry_values",1);
            Settings.Global.putInt(resolver,"tv_timer_power_off_time_type_entry_values",1);
            Settings.Global.putString(resolver,"tv_timer_power_on_timer_values","24:00");
            Settings.Global.putString(resolver,"tv_timer_power_off_timer_values","23:60");
            menu.show(true);
            root=ReflectionHelpers.getField(menu,"root");
            for(int id:new int[]{R.id.valueTurnOnTv,R.id.valueTurnOffTv}) {
                TextView value=root.findViewById(id);
                assertEquals(root.getResources().getString(R.string.ui_on),value.getText().toString());
                assertEquals(SoftLight.SOFT,value.getCurrentTextColor());
            }
            menu.hide();
            Settings.Global.putString(resolver,"tv_timer_power_on_timer_values","00:00");
            Settings.Global.putString(resolver,"tv_timer_power_off_timer_values","23:59");
            menu.show(true);
            root=ReflectionHelpers.getField(menu,"root");
            TextView on=root.findViewById(R.id.valueTurnOnTv),off=root.findViewById(R.id.valueTurnOffTv);
            assertEquals("00:00",on.getText().toString());
            assertEquals("23:59",off.getText().toString());
            assertEquals(SoftLight.MINT,on.getCurrentTextColor());
            assertEquals(SoftLight.MINT,off.getCurrentTextColor());
        } finally { menu.destroy(); ctrl.destroy(); }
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
        assertFalse(rows[1].isActivated());
        save("volume",draw(R.drawable.nature_1));
        select(KeyEvent.KEYCODE_DPAD_DOWN,1);
        TextView[] choices=ReflectionHelpers.getField(menu,"choiceRows");
        assertTrue(choices[2].isActivated());
        assertNotNull(choices[1].getCompoundDrawablesRelative()[2]);
        assertNull(choices[2].getCompoundDrawablesRelative()[2]);
        save("volume-cursor",draw(R.drawable.nature_1));
        select(KeyEvent.KEYCODE_BACK,1);
        assertNull(ReflectionHelpers.getField(menu,"choiceCard"));
        assertTrue(rows[1].isActivated());
        assertEquals(92,rows[1].getHeight());
        assertEquals(SoftLight.SUB_INK,((TextView)((LinearLayout)rows[1]).getChildAt(1)).getCurrentTextColor());
        assertEquals(SoftLight.SOFT,((TextView)((LinearLayout)rows[0]).getChildAt(1)).getCurrentTextColor());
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
            status.setText(R.string.ui_remote_service_running);
            TextView serviceValue=ReflectionHelpers.getField(ctrl.get(),"serviceValue");
            serviceValue.setText(R.string.ui_running);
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
            SettingsPanel panel=((SettingsTestActivity)ctrl.get()).panel;
            LinearLayout rows=ReflectionHelpers.getField(panel,"options");
            rows.getChildAt(0).requestFocusFromTouch();
            save(name,draw(R.drawable.nature_1));
            String[] pages={"home","screensaver","remote","inputs","system"};
            for(int i=0;i<5;i++){
                rows=ReflectionHelpers.getField(panel,"options");
                rows.getChildAt(i).performClick();
                shadowOf(Looper.getMainLooper()).idleFor(300,TimeUnit.MILLISECONDS);
                rows=ReflectionHelpers.getField(panel,"options");
                assertEquals(i,(int)ReflectionHelpers.getField(panel,"page"));
                save("settings-"+pages[i],draw(R.drawable.nature_1));
                if (i==3) {
                    View toggle=rows.getChildAt(0);
                    assertTrue(toggle.createAccessibilityNodeInfo().isCheckable());
                    boolean checked=toggle.createAccessibilityNodeInfo().isChecked();
                    toggle.performClick();
                    shadowOf(Looper.getMainLooper()).idleFor(250,TimeUnit.MILLISECONDS);
                    assertEquals(!checked,toggle.createAccessibilityNodeInfo().isChecked());
                    assertSame(toggle,rows.findFocus());
                    save("settings-inputs-toggled",draw(R.drawable.nature_1));
                    toggle.performClick();
                }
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
            assertTrue(primary.hasFocus());
            assertTrue((boolean)ReflectionHelpers.getField(ctrl.get(),"confirming"));
            LinearLayout tools=ReflectionHelpers.getField(ctrl.get(),"tools");
            assertEquals(View.GONE,tools.getVisibility());
            ctrl.get().onBackPressed();
            assertFalse((boolean)ReflectionHelpers.getField(ctrl.get(),"confirming"));
            assertTrue(primary.hasFocus());
            assertEquals(View.VISIBLE,tools.getVisibility());
            primary.performClick();
            TextView secondary=ReflectionHelpers.getField(ctrl.get(),"secondary");
            assertTrue(secondary.requestFocusFromTouch());
            ctrl.pause().stop().restart().start().resume().visible();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(View.VISIBLE,tools.getVisibility());
            assertEquals(ctrl.get().getString(R.string.ui_share),secondary.getText().toString());
            assertFalse((boolean)ReflectionHelpers.getField(ctrl.get(),"confirming"));
        } else if (type.equals(RemoteButtonsActivity.class)) {
            LinearLayout list=ReflectionHelpers.getField(ctrl.get(),"rows");
            View key=list.getChildAt(0);
            key.requestFocusFromTouch();
            save(name,draw(R.drawable.nature_1));
            String before=RemoteButtonConfig.action(ctrl.get(),(String)key.getTag());
            key.performClick();
            var dialog=org.robolectric.shadows.ShadowDialog.getLatestDialog();
            assertTrue(dialog.isShowing());
            shadowOf(Looper.getMainLooper()).idleFor(450,TimeUnit.MILLISECONDS);
            View card=((ViewGroup)dialog.findViewById(android.R.id.content)).getChildAt(0);
            int width=dialog.getWindow().getAttributes().width;
            card.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h-96,View.MeasureSpec.AT_MOST));
            card.layout(0,0,width,card.getMeasuredHeight());
            ViewGroup choices=activeChoices();
            assertSame(choices.getChildAt(0),card.findFocus());
            choices.getChildAt(1).requestFocusFromTouch();
            Bitmap frame=draw(R.drawable.nature_1);
            Canvas canvas=new Canvas(frame);
            canvas.translate(w-width-dialog.getWindow().getAttributes().x,dialog.getWindow().getAttributes().y);
            card.draw(canvas);
            save("button-choice",frame);
            assertEquals(.54f,list.getAlpha(),0f);
            choices.getChildAt(4).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            var apps=org.robolectric.shadows.ShadowDialog.getLatestDialog();
            assertNotSame(dialog,apps);
            assertTrue(apps.isShowing());
            assertEquals(.54f,list.getAlpha(),0f);
            apps.cancel();
            shadowOf(Looper.getMainLooper()).idle();
            dialog=org.robolectric.shadows.ShadowDialog.getLatestDialog();
            assertTrue(dialog.isShowing());
            assertSame(dialog,ReflectionHelpers.getField(ctrl.get(),"activePicker"));
            assertSame(activeChoices().getChildAt(4),dialog.getCurrentFocus());
            assertEquals(.54f,list.getAlpha(),0f);
            dialog.cancel();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1f,list.getAlpha(),0f);
            assertTrue(key.hasFocus());
            assertEquals(before,RemoteButtonConfig.action(ctrl.get(),(String)key.getTag()));
        } else save(name,draw(R.drawable.nature_1));
        ctrl.pause().stop().destroy();
    }
    private void capture(String name) throws Exception {
        shadowOf(Looper.getMainLooper()).idleFor(420,TimeUnit.MILLISECONDS);
        root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        root.layout(0,0,w,h);
        save(name,draw(R.drawable.nature_1));
    }

    @Test public void systemPanels() throws Exception {
        var ctrl=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        try {
            var a=ctrl.get();
            root=(FrameLayout)((ViewGroup)a.findViewById(android.R.id.content)).getChildAt(0);
            SettingsPanel panel=a.panel;
            LinearLayout rows=ReflectionHelpers.getField(panel,"options");
            rows.getChildAt(4).performClick();
            ReflectionHelpers.callInstanceMethod(panel,"showDiagnostics");
            shadowOf(MotionDiagnostics.worker().getLooper()).idle();
            capture("tv-report");
            a.onBackPressed();
            ReflectionHelpers.callInstanceMethod(panel,"showStats");
            capture("stats");
            ReflectionHelpers.callInstanceMethod(panel,"showStatsPolicy",
                    ReflectionHelpers.ClassParameter.from(int.class,0));
            capture("policy");
            a.onBackPressed();
            a.onBackPressed();
            ReflectionHelpers.setField(panel,"updates",Updates.get(a));
            ReflectionHelpers.callInstanceMethod(panel,"renderUpdates");
            capture("updates");
            a.onBackPressed();
            ReflectionHelpers.setField(panel,"usbMode",true);
            ReflectionHelpers.setField(panel,"usbFocus","Kassatka-TV/Backup/settings-2026-12-30.json");
            var plan=new SettingsCopy.Plan(2);
            plan.count=12;
            plan.missing=2;
            ReflectionHelpers.callInstanceMethod(panel,"confirmImport",
                    ReflectionHelpers.ClassParameter.from(SettingsCopy.Plan.class,plan));
            capture("restore");
            rows=ReflectionHelpers.getField(panel,"options");
            assertTrue(rows.getChildAt(1).hasFocus());
            assertEquals(a.getString(R.string.ui_cancel),((TextView)rows.getChildAt(1)).getText().toString());
            TextView description=ReflectionHelpers.getField(panel,"description");
            ReflectionHelpers.setField(panel,"usbDrive",new UsbSettings.Drive("test","USB-A",null,null,false));
            ReflectionHelpers.callInstanceMethod(panel,"confirmImport",
                    ReflectionHelpers.ClassParameter.from(SettingsCopy.Plan.class,plan));
            assertTrue(description.getText().toString().contains("USB-A"));
            assertTrue(description.getText().toString().contains("settings-2026-12-30.json"));
            capture("restore-usb");
            rows.getChildAt(1).performClick();
            assertNull(ReflectionHelpers.getField(panel,"importPlan"));
            for(int i=0;i<200 && (boolean)ReflectionHelpers.getField(panel,"busy");i++) {
                Thread.sleep(10);
                shadowOf(Looper.getMainLooper()).idle();
            }
            assertFalse((boolean)ReflectionHelpers.getField(panel,"busy"));
            assertTrue((boolean)ReflectionHelpers.getField(panel,"usbMode"));
            ReflectionHelpers.setField(panel,"usbMode",false);
            ReflectionHelpers.callInstanceMethod(panel,"confirmImport",
                    ReflectionHelpers.ClassParameter.from(SettingsCopy.Plan.class,plan));
            assertEquals(a.getString(R.string.ui_restore_settings_from_file),description.getText().toString());
            capture("restore-file");
            a.onBackPressed();
            assertNull(ReflectionHelpers.getField(panel,"importPlan"));
        } finally {ctrl.pause().stop().destroy();}
    }

    @Test @Config(qualifiers="ru-w640dp-h360dp-land-xhdpi")
    public void compactConfirmationFits() throws Exception {
        DiagnosticLog.add(RuntimeEnvironment.getApplication(),"HDMI list empty");
        var ctrl=Robolectric.buildActivity(DiagnosticsActivity.class).setup();
        try {
            var a=ctrl.get();
            root=(FrameLayout)((ViewGroup)a.findViewById(android.R.id.content)).getChildAt(0);
            TextView primary=ReflectionHelpers.getField(a,"primary");
            primary.performClick();
            shadowOf(Looper.getMainLooper()).idleFor(350,TimeUnit.MILLISECONDS);
            root.measure(View.MeasureSpec.makeMeasureSpec(1280,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(720,View.MeasureSpec.EXACTLY));
            root.layout(0,0,1280,720);
            Bitmap frame=Bitmap.createBitmap(1280,720,Bitmap.Config.ARGB_8888);
            root.draw(new Canvas(frame));
            save("log-confirm-compact",frame);
            assertTrue(primary.hasFocus());
            assertEquals(a.getString(R.string.ui_cancel),primary.getText().toString());
            ScrollView scroll=ReflectionHelpers.getField(a,"scroll");
            assertTrue(scroll.getHeight()>0);
            for (String field:new String[]{"status","primary","secondary"}) {
                TextView text=ReflectionHelpers.getField(a,field);
                Rect rect=new Rect();
                assertTrue(text.getGlobalVisibleRect(rect));
                assertEquals(text.getHeight(),rect.height());
                assertEquals(0,text.getLayout().getEllipsisCount(text.getLineCount()-1));
            }
            primary.performClick();
            assertFalse((boolean)ReflectionHelpers.getField(a,"confirming"));
            assertTrue(((View)ReflectionHelpers.getField(a,"volume")).isShown());
        } finally {ctrl.pause().stop().destroy();}
    }

    @Test public void emptyJournalAndRetryCountdownDoNotSend() throws Exception {
        var ctrl=Robolectric.buildActivity(DiagnosticsActivity.class).setup();
        try {
            var a=ctrl.get();
            TextView primary=ReflectionHelpers.getField(a,"primary"),secondary=ReflectionHelpers.getField(a,"secondary");
            TextView body=ReflectionHelpers.getField(a,"body"),status=ReflectionHelpers.getField(a,"status");
            DiagnosticUploader.Transport offline=bytes->{throw new AssertionError("Unexpected upload");};
            DiagnosticUploader empty=new DiagnosticUploader(new DiagnosticReport("","launcher","disabled"),offline);
            ReflectionHelpers.setField(a,"uploader",empty);
            ReflectionHelpers.callInstanceMethod(a,"displayReport");
            assertFalse(primary.isEnabled());
            assertFalse(secondary.isEnabled());
            assertEquals(a.getString(R.string.ui_no_log_entries_yet),body.getText().toString());
            assertEquals(a.getString(R.string.ui_nothing_to_send),status.getText().toString());
            assertNotEquals(Typeface.MONOSPACE,body.getTypeface());
            DiagnosticReport report=new DiagnosticReport("2026-01-15 12:30:16 HDMI list empty\n","launcher","disabled");
            DiagnosticUploader waiting=new DiagnosticUploader(report,offline);
            waiting.result=new DiagnosticUploader.Result("429",true,2);
            ReflectionHelpers.setField(waiting,"blockedUntil",android.os.SystemClock.elapsedRealtime()+2000);
            ReflectionHelpers.setField(a,"uploader",waiting);
            ReflectionHelpers.callInstanceMethod(a,"displayReport");
            assertEquals(Typeface.MONOSPACE,body.getTypeface());
            assertTrue(status.getText().toString().contains("429"));
            assertFalse(primary.isEnabled());
            shadowOf(Looper.getMainLooper()).idleFor(3,TimeUnit.SECONDS);
            assertTrue(primary.isEnabled());
            assertEquals(a.getString(R.string.ui_retry),primary.getText().toString());
            assertFalse(waiting.sending);
        } finally {ctrl.pause().stop().destroy();}
    }

    @Test public void cancelRecentRemovalDoesNotClearHistory() {
        FrameLayout host=new FrameLayout(RuntimeEnvironment.getApplication());
        int[] calls=new int[2];
        IptvAirMenu menu=new IptvAirMenu(host,w,h,"Test",false,()->calls[0]++);
        menu.confirmRemoval(()->calls[1]++);
        assertEquals(0,menu.position());
        assertTrue(menu.key(KeyEvent.KEYCODE_DPAD_DOWN,true));
        assertEquals(1,menu.position());
        assertArrayEquals(new int[]{0,0},calls);
        menu.key(KeyEvent.KEYCODE_DPAD_UP,true);
        menu.confirm();
        assertArrayEquals(new int[]{1,0},calls);
        menu.dismiss();
    }

    private ViewGroup activeChoices() {
        var d=org.robolectric.shadows.ShadowDialog.getLatestDialog();
        ViewGroup content=d.findViewById(android.R.id.content);
        ViewGroup card=(ViewGroup)content.getChildAt(0);
        return (ViewGroup)((ScrollView)card.getChildAt(1)).getChildAt(0);
    }

    @Test public void assignedApplicationKeptOnCancel() {
        var app=RuntimeEnvironment.getApplication();
        String pkg="org.example.tv";
        var info=new android.content.pm.ResolveInfo();
        info.activityInfo=new android.content.pm.ActivityInfo();
        info.activityInfo.name=pkg+".Main";
        info.activityInfo.packageName=pkg;
        info.activityInfo.applicationInfo=new android.content.pm.ApplicationInfo();
        info.activityInfo.applicationInfo.packageName=pkg;
        info.nonLocalizedLabel="TV Example";
        shadowOf(app.getPackageManager()).addResolveInfoForIntent(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),info);
        var ctrl=Robolectric.buildActivity(RemoteButtonsActivity.class).setup();
        try {
            LinearLayout list=ReflectionHelpers.getField(ctrl.get(),"rows");
            View binding=list.getChildAt(0);
            String key=(String)binding.getTag();
            RemoteButtonConfig.setAction(app,key,"app:"+pkg);
            binding.performClick();
            TextView choose=(TextView)activeChoices().getChildAt(4);
            assertNotNull(choose.getCompoundDrawablesRelative()[2]);
            assertSame(choose,activeChoices().findFocus());
            choose.performClick();
            shadowOf(Looper.getMainLooper()).idle();
            ViewGroup apps=activeChoices();
            int checked=0;
            for(int i=0;i<apps.getChildCount();i++) {
                TextView row=(TextView)apps.getChildAt(i);
                if (row.getCompoundDrawablesRelative()[2]==null) continue;
                checked++;
                assertEquals("TV Example",row.getText().toString());
                assertSame(row,apps.findFocus());
            }
            assertEquals(1,checked);
            for(int i=0;i<2;i++) {
                org.robolectric.shadows.ShadowDialog.getLatestDialog().cancel();
                shadowOf(Looper.getMainLooper()).idle();
            }
            assertEquals(1f,list.getAlpha(),0f);
            assertEquals("app:"+pkg,RemoteButtonConfig.action(app,key));
        } finally {ctrl.pause().stop().destroy();}
    }

    @Test public void removePlaylist() throws Exception {
        java.security.KeyStore keys=java.security.KeyStore.getInstance("JCEKS");
        keys.load(null,null);
        IptvSecrets.testKeys(keys);
        var ctrl=Robolectric.buildActivity(IptvSettingsActivity.class);
        try {
            IptvStore.clear(ctrl.get()); // Robolectric sandbox. Suppress the first-visit provider import.
            ctrl.setup();
            var a=ctrl.get();
            root=(FrameLayout)((ViewGroup)a.findViewById(android.R.id.content)).getChildAt(0);
            ListView list=ReflectionHelpers.getField(a,"list");
            java.util.concurrent.ExecutorService worker=ReflectionHelpers.getField(a,"worker");
            worker.submit(()->{}).get(8,TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse((boolean)ReflectionHelpers.getField(a,"busy"));
            assertTrue(list.getCount()>0);
            ReflectionHelpers.callInstanceMethod(a,"confirm");
            capture("playlist-remove");
            assertEquals(0,list.getSelectedItemPosition());
            View reused=list.getAdapter().getView(1,null,list);
            TextView name=ReflectionHelpers.getField(reused,"name");
            assertEquals(SoftLight.ERROR,name.getTextColors().getDefaultColor());
            assertEquals(SoftLight.ERROR_INK,name.getCompoundDrawableTintList().getColorForState(SoftLight.SELECTED,0));
            assertSame(reused,list.getAdapter().getView(0,reused,list));
            assertEquals(SoftLight.TEXT,name.getTextColors().getDefaultColor());
            assertEquals(SoftLight.SOFT,name.getCompoundDrawableTintList().getDefaultColor());
            assertEquals(SoftLight.INK,name.getCompoundDrawableTintList().getColorForState(SoftLight.SELECTED,0));
            list.performItemClick(list.getChildAt(0),0,0);
            assertEquals("HOME",ReflectionHelpers.getField(a,"page").toString());
            TextView heading=ReflectionHelpers.getField(a,"heading"),hint=ReflectionHelpers.getField(a,"hint");
            assertNull(heading.getCompoundDrawablesRelative()[0]);
            assertEquals(3,hint.getMaxLines());
        } finally {
            ctrl.pause().stop().destroy();
            IptvSecrets.testKeys(null);
        }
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
