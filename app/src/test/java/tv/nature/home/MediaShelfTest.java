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
