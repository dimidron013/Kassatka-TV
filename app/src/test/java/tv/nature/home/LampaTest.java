package tv.nature.home;

import android.app.Application;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.MatrixCursor;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static android.view.KeyEvent.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;
import static tv.nature.home.LampaChannels.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LampaTest {
    Application app;
    SharedPreferences preferences;
    String link;
    @Before public void setup(){
        app=RuntimeEnvironment.getApplication();
        preferences=app.getSharedPreferences("MainActivity",0);
        preferences.edit().clear().commit();
        link=new Intent("open").setClassName(PACKAGE,PACKAGE+".MainActivity").putExtra("id","123").toUri(Intent.URI_INTENT_SCHEME);
    }
    @Test public void choices(){
        MatrixCursor c=new MatrixCursor(CHANNELS);
        for(Group g:Group.values()) c.addRow(new Object[]{PACKAGE,g.ordinal(),g.label});
        c.addRow(new Object[]{"other",8,"История"});
        c.addRow(new Object[]{PACKAGE,9,"Просмотрено"});
        assertTrue(selected(c,preferences).isEmpty());
        for(Group g:Group.values()){
            preferences.edit().clear().putBoolean(g.key,true).commit();
            c.moveToPosition(-1);
            assertEquals(Map.of((long)g.ordinal(),g),selected(c,preferences));
        }
    }
    @Test public void art(){
        assertEquals("https://img.example/1",image("http://img.example/1"));
        assertNull(image("http://user@img.example/1"));
        assertNull(image("http://img.example:8080/1"));
        assertNull(image("file:///data/1"));
    }
    List<WatchNext.Item> data(){
        MatrixCursor c=new MatrixCursor(PROGRAMS);
        for(int i=0;i<7;i++)
            c.addRow(new Object[]{PACKAGE,i==0?1:0,i,"Test"+i,link,"http://image.example/a",null,i,1});
        c.addRow(new Object[]{"other",0,10,"fake",link,null,null,11,1});
        c.addRow(new Object[]{PACKAGE,0,9,"fake",link.replace(PACKAGE,"other"),null,null,12,1});
        c.addRow(new Object[]{PACKAGE,0,8,"hidden",link,null,null,13,0});
        c.addRow(new Object[]{PACKAGE,2,7,"picks",link,null,null,14,1});
        return rows(c,Map.of(0L,Group.HISTORY,1L,Group.BOOKMARKS),i->true);
    }
    @Test public void orderLinksAndNoFakeProgress(){
        List<WatchNext.Item> items=data();
        assertEquals(7,items.size());
        assertEquals("Test6",items.get(0).name);
        assertEquals("Lampa · Закладки",items.get(6).section);
        assertEquals(0,items.get(0).percent);
        assertEquals(PACKAGE,items.get(0).open.getPackage());
        assertEquals("123",items.get(0).open.getStringExtra("id"));
    }
    @Test public void navigation() throws Exception {
        CatalogTest f=new CatalogTest();
        f.setup();
        try {
            f.home.onBackPressed();
            shadowOf(app).grantPermissions(WatchNext.PERMISSION);
            HomeTile caller=(HomeTile)f.shelf74().getChildAt(0);
            caller.requestFocusFromTouch();
            ResumeShelf shelf=getField(f.home,"resumeShelf");
            ExecutorService worker=getField(shelf,"worker");
            worker.submit(()->{}).get(5,TimeUnit.SECONDS);
            f.tick();
            setField(shelf,"items",data());
            setField(shelf,"watch",preferences);
            f.press(KEYCODE_DPAD_UP);
            for(int i=0;i<6;i++){ f.press(KEYCODE_DPAD_RIGHT);f.tick(); }
            assertTrue(f.root.findFocus().getContentDescription().toString().startsWith("Test1"));
            f.press(KEYCODE_DPAD_UP);f.tick();
            assertTrue(f.root.findFocus().getContentDescription().toString().startsWith("Test0"));
            f.press(KEYCODE_DPAD_UP);f.tick();
            assertEquals("Центр управления",f.root.findFocus().getContentDescription());
            f.press(KEYCODE_DPAD_DOWN);
            assertSame(caller,f.root.findFocus());
        } finally {f.close();}
    }
}
