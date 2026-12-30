package tv.nature.home;

import android.app.Application;
import android.database.MatrixCursor;
import android.os.Looper;
import java.time.Duration;
import java.util.List;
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

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ContextShelfTest {
    WatchNextTest w=new WatchNextTest();
    @Before public void init() {
        w.init();
        shadowOf(w.app).grantPermissions(WatchNext.PERMISSION);
    }
    @Test public void resumeFirstOnlyOwnBrowsableUniqueLinks() {
        w.add("ivi",0,1,1000,1);
        List<WatchNext.Item> out=w.read();
        MatrixCursor c=new MatrixCursor(ContextShelf.FIELDS);
        c.addRow(new Object[]{"other",1,"X","film://1",null,null,1});
        c.addRow(new Object[]{"ivi",2,"X","film://2",null,null,0});
        c.addRow(new Object[]{"ivi",3,"X","intent://3#Intent;scheme=film;package=other;end",null,null,1});
        c.addRow(new Object[]{"ivi",4,"Film0","film://4",null,null,1});
        c.addRow(new Object[]{"ivi",5,"Y","films://titles/0",null,null,1});
        for(int i=6;i<16;i++) c.addRow(new Object[]{"ivi",i,"Pick"+i,"film://"+i,null,"poster",1});
        ContextShelf.append(out,c,"ivi","Иви",i->!"7".equals(i.getData().getHost()));
        assertEquals(4,out.size());
        assertTrue(out.get(0).percent>0);
        assertEquals("Pick6",out.get(1).name);
        assertEquals("Pick8",out.get(2).name);
        assertEquals("poster",out.get(3).image);
        assertEquals("ivi",out.get(3).open.getPackage());
        assertEquals("Рекомендации",out.get(3).section);
    }
    @Test public void sourceAndPermission() {
        w.add(LampaChannels.PACKAGE,0,1,1000,1);
        w.add("elsewhere",0,1,1000,1);
        List<WatchNext.Item> items=w.read();
        assertEquals(1,ContextShelf.read(w.app,w.prefs,LampaChannels.PACKAGE,items).size());
        w.prefs.edit().putBoolean(WatchNext.SOURCE+LampaChannels.PACKAGE,false).apply();
        assertTrue(ContextShelf.read(w.app,w.prefs,LampaChannels.PACKAGE,items).isEmpty());
        shadowOf(w.app).denyPermissions(WatchNext.PERMISSION);
        assertTrue(ContextShelf.read(w.app,w.prefs,"elsewhere",items).isEmpty());
    }
    void advance(int ms) {shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));}
    @Test public void dwellNavigateReturnAndDisable() throws Exception {
        CatalogTest f=new CatalogTest();
        f.setup();
        try {
            f.home.onBackPressed();
            HomeTile first=(HomeTile)f.shelf74().getChildAt(0);
            HomeTile second=(HomeTile)f.shelf74().getChildAt(1);
            ResumeShelf shelf=getField(f.home,"resumeShelf");
            ExecutorService worker=getField(shelf,"worker");
            worker.submit(()->{}).get(5,TimeUnit.SECONDS);
            f.tick();
            shadowOf(w.app).grantPermissions(WatchNext.PERMISSION);
            for (int i=0;i<4;i++) w.add((String)second.getTag(),0,i,5000,1);
            setField(shelf,"items",w.read());
            setField(shelf,"watch",w.prefs);
            first.requestFocusFromTouch();
            advance(1000);
            second.requestFocusFromTouch();
            advance(1400);
            assertEquals(0,shelf.getChildCount());
            advance(150);
            worker.submit(()->{}).get(5,TimeUnit.SECONDS);
            f.tick();
            assertEquals(1,shelf.getChildCount());
            assertSame(second,f.root.findFocus());
            assertFalse(shelf.isOpen());
            android.view.View preview=shelf.getChildAt(0);
            preview.setLayerType(android.view.View.LAYER_TYPE_HARDWARE,null);
            f.press(KEYCODE_DPAD_UP);
            assertTrue(shelf.isOpen());
            assertEquals(android.view.View.LAYER_TYPE_NONE,preview.getLayerType());
            f.press(KEYCODE_DPAD_RIGHT);
            assertTrue(f.root.findFocus().getContentDescription().toString().startsWith("Film1"));
            setField(shelf,"profile","watch");
            shelf.bindWatch(w.prefs);
            worker.submit(()->{}).get(5,TimeUnit.SECONDS);
            f.tick();
            assertSame(second,getField(shelf,"owner"));
            assertTrue(f.root.findFocus().getContentDescription().toString().startsWith("Film1"));
            setField(shelf,"items",w.read());
            f.press(KEYCODE_DPAD_UP);
            assertTrue(f.root.findFocus().getContentDescription().toString().startsWith("Film0"));
            f.press(KEYCODE_DPAD_DOWN);
            assertSame(second,f.root.findFocus());
            advance(1800);
            // Rebinding invalidates the per-session cache, so wait for the fresh background query.
            worker.submit(()->{}).get(5,TimeUnit.SECONDS);
            f.tick();
            assertEquals(1,shelf.getChildCount());
            android.view.View outgoing=shelf.getChildAt(0);
            first.requestFocusFromTouch();
            assertFalse(shelf.isOpen());
            assertNull(getField(shelf,"owner"));
            // Opening the full shelf during the fade must not let late cleanup
            // of the old preview detach the newly focused cards.
            f.press(KEYCODE_DPAD_UP);
            assertTrue(shelf.isOpen());
            android.view.View selected=f.root.findFocus();
            advance(300);
            assertNull(outgoing.getParent());
            assertSame(selected,f.root.findFocus());
            assertTrue(shelf.isOpen());
            assertEquals(1,shelf.getChildCount());
            f.press(KEYCODE_DPAD_DOWN);
            assertSame(first,f.root.findFocus());
            assertEquals(0,shelf.getChildCount());
            w.prefs.edit().putBoolean(ContextShelf.ENABLED,false).apply();
            second.requestFocusFromTouch();
            advance(2000);
            assertEquals(0,shelf.getChildCount());
            f.press(KEYCODE_DPAD_UP);
            assertTrue(shelf.isOpen());
        } finally {f.close();}
    }
}
