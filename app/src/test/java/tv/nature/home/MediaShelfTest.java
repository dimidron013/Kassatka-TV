package tv.nature.home;

import android.app.Application;
import android.content.Intent;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static android.view.KeyEvent.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.getField;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MediaShelfTest {
    private static InputStream body(String json) {
        return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
    }
    @Test public void resumeAndFallbacks() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        List<EmbyResume> items=EmbyResume.read(id->app.getAssets().open("emby-resume.json"),"demo");
        if (BuildConfig.DEBUG) {
            assertEquals(4,items.size());
            assertEquals(43,items.get(0).minutesLeft);
            assertEquals(59,items.get(0).percent);
        } else {
            assertTrue(items.isEmpty());
            assertFalse(java.util.Arrays.asList(app.getAssets().list("")).contains("emby-resume.json"));
        }
        assertTrue(EmbyResume.read(null,null).isEmpty());
        assertTrue(EmbyResume.read(id->{throw new IOException();},"x").isEmpty());
        assertTrue(EmbyResume.read(id->body("bad"),"x").isEmpty());
        assertTrue(EmbyResume.read(id->body("{Items:[]}"),"x").isEmpty());
        String video="{Id:'A',MediaType:'Video',Name:'Title',RunTimeTicks:60,UserData:{PlaybackPositionTicks:45}}";
        String all="{Items:["+video.replace("Video","Audio")+","+video.replace("45","0")+","+
                video.replace("45","65")+","+video.replace("45","45,Played:true")+","+video+","+video+"]}";
        assertEquals(1,EmbyResume.read(id->body(all),"x").size());
    }

    @Test public void linksPreserveOnlyTheItemId() throws Exception {
        String item="{Id:'518',Name:'Title',MediaType:'Video',RunTimeTicks:6000000000,"
                +"ImageTags:{Thumb:'wide'},UserData:{PlaybackPositionTicks:1200000000}}";
        EmbyResume video = EmbyResume.read(id->body("{Items:["+item+"]}"),"profile").get(0);
        assertEquals(20,video.percent);
        assertTrue(video.thumb);
        assertEquals(8,video.minutesLeft);
        Intent link=video.details();
        assertEquals("tv.emby.embyatv",link.getPackage());
        assertEquals(Intent.ACTION_VIEW,link.getAction());
        assertEquals("embyatv://tv.emby.embyatv/play/518",link.getDataString());
        assertTrue(EmbyResume.read(id->body("{Items:["+item.replace("518","../other?token")+"]}"),"profile").isEmpty());
        assertFalse(EmbyServer.configured(RuntimeEnvironment.getApplication()));
    }

    private void waitForWorker(ResumeShelf shelf,CatalogTest f) throws Exception {
        ExecutorService worker=getField(shelf,"worker");
        worker.submit(()->{}).get(5,TimeUnit.SECONDS);
        f.tick();f.tick();f.tick();
    }

    @Test public void lateCoversKeepSelectionAndReturnToSameCard() throws Exception {
        CatalogTest f=new CatalogTest();
        f.setup();
        CountDownLatch release=new CountDownLatch(1);
        try {
            f.home.onBackPressed();
            f.tick();f.tick();f.tick();
            HomeTile caller=(HomeTile)f.shelf74().getChildAt(1);
            assertTrue(caller.requestFocusFromTouch());
            f.wallpaper.setImageResource(R.drawable.rivendell_poster);
            ResumeShelf shelf=getField(f.home,"resumeShelf");
            shelf.bind("preview",profile->body("{Items:["+
                    video(1,"За перевалом",59)+","+video(2,"Город дождя",32)+","+
                    video(3,"Северный ветер · Дорога через снежный перевал",85)+","+
                    video(4,"Последний рейс",8)+"]}"));
            waitForWorker(shelf,f);
            ExecutorService worker=getField(shelf,"worker");
            Future<Boolean> gate=worker.submit(()->release.await(20,TimeUnit.SECONDS));
            assertTrue(shelf.show(caller));
            f.tick();
            f.press(KEYCODE_DPAD_RIGHT);
            View selected=f.root.findFocus();
            String description=selected.getContentDescription().toString();
            assertTrue(description,description.startsWith("Город дождя"));
            ImageView image=(ImageView)((ViewGroup)((ViewGroup)selected).getChildAt(0)).getChildAt(0);
            f.screenshot("continue-pending");
            assertNotNull(image.getDrawable());
            assertEquals(ImageView.ScaleType.CENTER_INSIDE,image.getScaleType());
            int width=selected.getWidth(),height=selected.getHeight();
            release.countDown();
            assertTrue(gate.get(5,TimeUnit.SECONDS));
            waitForWorker(shelf,f);
            assertTrue(image.getDrawable() instanceof android.graphics.drawable.BitmapDrawable);
            assertEquals(ImageView.ScaleType.CENTER_CROP,image.getScaleType());
            assertEquals(width,selected.getWidth());
            assertEquals(height,selected.getHeight());
            assertSame(selected,f.root.findFocus());
            f.screenshot("continue-ready");
            f.press(KEYCODE_DPAD_DOWN);
            assertSame(caller,f.root.findFocus());
            assertTrue(shelf.show(caller));
            waitForWorker(shelf,f);
            assertEquals(description,f.root.findFocus().getContentDescription());
            f.screenshot("continue-return");
            f.controller.windowFocusChanged(false);
            f.controller.windowFocusChanged(true);
            f.tick();
            assertEquals(description,f.root.findFocus().getContentDescription());
        } finally {
            release.countDown();
            f.close();
        }
    }

    private static String video(int id,String name,int minutes) {
        return "{Id:'"+id+"',Name:'"+name+"',MediaType:'Video',RunTimeTicks:60000000000,"+
                "UserData:{PlaybackPositionTicks:"+(minutes*600000000L)+"}}";
    }

    @Test public void settingsNavigationAndPreview() throws Exception {
        CatalogTest f=new CatalogTest();
        f.setup();
        try {
            f.home.onBackPressed();
            HomeTile caller=(HomeTile)f.shelf74().getChildAt(1);
            caller.requestFocus();
            ResumeShelf shelf=getField(f.home,"resumeShelf");
            f.press(KEYCODE_DPAD_UP);
            assertEquals(0,shelf.getChildCount());
            assertEquals("Центр управления",f.root.findFocus().getContentDescription());
            f.press(KEYCODE_DPAD_DOWN);
            assertSame(caller,f.root.findFocus());
            f.controller.pause();
            var settings=Robolectric.buildActivity(SettingsTestActivity.class).setup();
            settings.windowFocusChanged(true);
            LinearLayout rows=getField(settings.get().panel,"options");
            rows.getChildAt(0).performClick();
            TextView toggle=null;
            for (int i=0;i<rows.getChildCount();i++) {
                if (rows.getChildAt(i) instanceof TextView row &&
                        row.getText().toString().contains("демо Emby")) {
                    toggle=row;
                    break;
                }
            }
            if (!BuildConfig.DEBUG) {
                assertNull(toggle);
                settings.pause().stop().destroy();
                f.prefs.edit().putBoolean(EmbyResume.DEMO,true).commit();
                f.controller.resume();
                assertTrue(WatchNext.enabled(f.prefs));
                assertNotNull(getField(shelf,"watch"));
                return;
            }
            assertNotNull(toggle);
            assertTrue(toggle.requestFocusFromTouch());
            toggle.performClick();
            assertTrue(f.prefs.getBoolean(EmbyResume.DEMO,false));
            settings.pause().stop().destroy();
            f.controller.resume();
            waitForWorker(shelf,f);
            assertTrue(f.root.findFocus() instanceof HomeTile);
            assertTrue(caller.requestFocusFromTouch());
            assertSame(caller,f.root.findFocus());
            f.wallpaper.setImageResource(R.drawable.rivendell_poster);
            View fire=getField(f.home,"campfireMotion");
            fire.setVisibility(View.INVISIBLE);
            int top=((View)getField(f.home,"homeDock")).getTop();
            f.press(KEYCODE_DPAD_UP);
            waitForWorker(shelf,f);
            assertEquals(1,shelf.getChildCount());
            assertTrue(shelf.hasFocus());
            f.press(KEYCODE_DPAD_LEFT);
            assertTrue(f.root.findFocus().getContentDescription().toString().startsWith("За перевалом"));
            f.press(KEYCODE_DPAD_RIGHT);
            View selected=f.root.findFocus();
            assertTrue(selected.getContentDescription().toString().startsWith("Город дождя"));
            assertEquals(top,((View)getField(f.home,"homeDock")).getTop());
            f.tick();f.tick();
            f.screenshot("continue");
            f.press(KEYCODE_DPAD_CENTER);
            Intent launch=shadowOf(f.home).getNextStartedActivity();
            assertNotNull(launch);
            assertEquals(EmbyResume.CLIENT,launch.getComponent().getPackageName());
            f.controller.windowFocusChanged(false);
            f.controller.pause().stop().restart().start().resume().visible();
            f.controller.windowFocusChanged(true);
            f.tick();
            assertSame(selected,f.root.findFocus());
            shadowOf(android.os.Looper.getMainLooper()).idleFor(21,TimeUnit.SECONDS);
            assertFalse(shelf.isShown());
            f.press(KEYCODE_DPAD_CENTER);
            assertTrue(shelf.isShown());
            assertSame(selected,f.root.findFocus());
            assertNull(shadowOf(f.home).getNextStartedActivity());
            f.press(KEYCODE_DPAD_DOWN);
            assertSame(caller,f.root.findFocus());
            f.press(KEYCODE_DPAD_UP);
            f.press(KEYCODE_BACK);
            assertSame(caller,f.root.findFocus());
            f.press(KEYCODE_DPAD_UP);
            shelf.bind("other",profile->body("{Items:[]}"));
            assertSame(caller,f.root.findFocus());
            waitForWorker(shelf,f);
            f.press(KEYCODE_DPAD_UP);
            assertEquals(0,shelf.getChildCount());
        } finally {f.close();}
    }
}
