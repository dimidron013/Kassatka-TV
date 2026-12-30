package tv.nature.home;

import android.app.Application;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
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
public class WatchNextTest {
    Application app;
    SharedPreferences prefs;
    long now=System.currentTimeMillis();
    MatrixCursor rows;
    @Before public void init() {
        app=RuntimeEnvironment.getApplication();
        prefs=app.getSharedPreferences("MainActivity",0);
        prefs.edit().clear().commit();
        rows=new MatrixCursor(WatchNext.FIELDS);
    }
    void add(String pkg,int type,int days,long position,int shown) {
        int n=rows.getCount();
        rows.addRow(new Object[]{n,pkg,"Film"+n,null,null,"films://titles/"+n,position,120000L,
                type,now-days*86400000L,shown});
    }
    List<WatchNext.Item> read() {
        rows.moveToPosition(-1);
        return WatchNext.rows(rows,prefs,now,app.getPackageManager(),i->true);
    }
    @Test public void filterAndOrder() {
        add("ivi",0,15,60000,1);
        add(WatchNext.EVO,0,1,1000,1);
        add("ivi",2,3,2000,1);
        add("other",0,31,500,1);
        add("other",0,1,0,0);
        add("other",0,1,120000,1);
        add("emby",0,2,0,1);
        List<WatchNext.Item> items=read();
        assertEquals(2,items.size());
        assertEquals("emby",items.get(0).pkg);
        assertEquals(0,items.get(0).percent);
        assertEquals(50,items.get(1).percent);
        assertEquals(1,items.get(1).minutesLeft);
        prefs.edit().putBoolean(WatchNext.SOURCE+"ivi",false)
                .putBoolean(WatchNext.SOURCE+WatchNext.EVO,true).putInt(WatchNext.DAYS,0).commit();
        assertEquals(3,read().size());
        prefs.edit().putInt(WatchNext.DAYS,7).commit();
        assertEquals(2,read().size());
    }
    @Test public void embyKeepsDistinctPosterWhenThumbnailIsUnavailable() {
        String thumb="http://10.0.0.1:8096/thumb",poster="https://img.example/poster";
        for (String value:new String[]{thumb,poster,null}) {
            rows.addRow(new Object[]{rows.getCount(),EmbyResume.CLIENT,"Video",poster,value,
                    "embyatv://tv.emby.embyatv/play/1",0,120000L,0,now,1});
        }
        List<WatchNext.Item> items=read();
        assertEquals(thumb,items.get(0).image);
        assertFalse(WatchNext.imageAllowed(thumb,EmbyResume.CLIENT,""));
        assertEquals(poster,items.get(0).alternateImage);
        for(int i=1;i<3;i++){
            assertEquals(poster,items.get(i).image);
            assertNull(items.get(i).alternateImage);
        }
    }
    @Test public void localArtworkStaysInEmby() {
        String pkg=EmbyResume.CLIENT;
        String icon="android.resource://"+pkg+"/drawable/guide";
        assertTrue(WatchNext.embyDrawable(pkg,icon));
        assertFalse(WatchNext.embyDrawable("other",icon));
        assertFalse(WatchNext.embyDrawable(pkg,icon.replace(pkg,"other")));
        assertFalse(WatchNext.embyDrawable(pkg,icon+"/../other"));
        assertFalse(WatchNext.embyDrawable(pkg,icon.replace("drawable","raw")));
        String local="http://10.0.0.1:8096";
        String item=local+"/emby/Items/42/Images/";
        String thumb=item+"Thumb?tag=sample";
        assertEquals(item+"Primary?MaxWidth=500&MaxHeight=300&Quality=88&Format=jpg",
                WatchNext.embyPrimary(thumb,local));
        assertNull(WatchNext.embyPrimary(thumb,""));
        assertNull(WatchNext.embyPrimary(thumb,local+"1"));
        assertNull(WatchNext.embyPrimary(thumb.replace("42","%2f"),local));
        assertNull(WatchNext.embyPrimary(item+"Primary",local));
    }
    @Test public void linkAndArtworkBoundaries() {
        assertNull(WatchNext.safeLink("source","intent://a#Intent;package=evil;end"));
        assertNull(WatchNext.safeLink("source","intent://a#Intent;component=evil/.Test;end"));
        assertNull(WatchNext.safeLink("source","file:///tmp/x"));
        Intent safe=WatchNext.safeLink("source","intent://a#Intent;scheme=video;launchFlags=0x10000000;end");
        assertEquals("source",safe.getPackage());
        assertEquals(0,safe.getFlags());
        assertTrue(WatchNext.imageAllowed("https://img.example/1","source",""));
        String origin="http://10.0.0.1:8096";
        assertTrue(WatchNext.imageAllowed(origin+"/a",EmbyResume.CLIENT,origin));
        assertFalse(WatchNext.imageAllowed(origin+"/a","another",origin));
        assertFalse(WatchNext.imageAllowed(origin+"@other.example/a",EmbyResume.CLIENT,origin));
    }
    @Test public void defaultShelfAsksOnlyOnceAndRespectsOptOut() throws Exception {
        shadowOf(app).denyPermissions(WatchNext.PERMISSION);
        CatalogTest f=new CatalogTest();
        f.setupFirstHome();
        try {
            assertFalse(prefs.contains(WatchNext.ENABLED));
            assertArrayEquals(new String[]{WatchNext.PERMISSION},
                    shadowOf(f.home).getLastRequestedPermission().requestedPermissions);
            ResumeShelf shelf=getField(f.home,"resumeShelf");
            assertNull(getField(shelf,"profile"));
            f.close();
            f.open();
            assertNull(shadowOf(f.home).getLastRequestedPermission());
            f.controller.pause();
            shadowOf(app).grantPermissions(WatchNext.PERMISSION);
            f.controller.resume();
            shelf=getField(f.home,"resumeShelf");
            assertEquals("watch",getField(shelf,"profile"));
            f.close();
            prefs.edit().putBoolean(WatchNext.ENABLED,false).commit();
            f.open();
            shelf=getField(f.home,"resumeShelf");
            assertNull(getField(shelf,"profile"));
            assertNull(getField(shelf,"watch"));
        } finally { f.close(); }
    }

    @Test public void settingsPermissionAndSwitch() {
        shadowOf(app).denyPermissions(WatchNext.PERMISSION);
        var settings=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=settings.get();
        LinearLayout options=getField(a.panel,"options");
        options.getChildAt(0).performClick();
        options=getField(a.panel,"options");
        View entry=null;
        for(int i=0;i<options.getChildCount();i++)
            if(options.getChildAt(i) instanceof TextView row && row.getText().toString().equals("Продолжить просмотр"))entry=row;
        assertNotNull(entry);
        entry.performClick();
        assertTrue(options.getChildAt(0).createAccessibilityNodeInfo().isChecked());
        assertEquals("Разрешить доступ к телепрограмме",((TextView)options.getChildAt(1)).getText().toString());
        options.getChildAt(1).performClick();
        a.onRequestPermissionsResult(67,new String[]{WatchNext.PERMISSION},new int[]{-1});
        assertFalse(prefs.contains(WatchNext.ENABLED));
        shadowOf(app).grantPermissions(WatchNext.PERMISSION);
        a.onRequestPermissionsResult(67,new String[]{WatchNext.PERMISSION},new int[]{0});
        assertTrue(prefs.getBoolean(WatchNext.ENABLED,false));
        LinearLayout auto=null;
        for(int i=0;i<options.getChildCount();i++)
            if(options.getChildAt(i) instanceof LinearLayout row &&
                    "Контекстная полка".contentEquals(((TextView)row.getChildAt(0)).getText())) auto=row;
        assertNotNull(auto);
        assertTrue(auto.createAccessibilityNodeInfo().isChecked());
        assertEquals("",((TextView)auto.getChildAt(1)).getText().toString());
        auto.performClick();
        assertFalse(prefs.getBoolean(ContextShelf.ENABLED,true));
        options.getChildAt(1).performClick();
        assertEquals(90,prefs.getInt(WatchNext.DAYS,0));
        options.getChildAt(0).performClick();
        assertFalse(prefs.getBoolean(WatchNext.ENABLED,true));
        assertEquals(2,options.getChildCount());
        assertFalse(options.getChildAt(0).createAccessibilityNodeInfo().isChecked());
        assertSame(options.getChildAt(0),options.findFocus());
        options.getChildAt(0).performClick();
        assertTrue(options.getChildCount()>2);
        assertEquals(90,prefs.getInt(WatchNext.DAYS,0));
        assertFalse(prefs.getBoolean(ContextShelf.ENABLED,true));
        a.onBackPressed();
        assertEquals("Продолжить просмотр",((TextView)options.findFocus()).getText().toString());
        settings.pause().stop().destroy();
    }
    @Test public void missingCoverAndUnknownPositionKeepSourceVisible() throws Exception {
        CatalogTest f=new CatalogTest();
        f.setup();
        try {
            f.home.onBackPressed();
            shadowOf(app).grantPermissions(WatchNext.PERMISSION);
            f.wallpaper.setImageResource(R.drawable.rivendell_poster);
            HomeTile caller=(HomeTile)f.shelf74().getChildAt(1);
            caller.requestFocusFromTouch();
            ResumeShelf shelf=getField(f.home,"resumeShelf");
            ExecutorService worker=getField(shelf,"worker");
            worker.submit(()->{}).get(5,TimeUnit.SECONDS);
            f.tick();
            String[] titles={"По дороге к морю","Огни города","Линия горизонта","Планета Земля"};
            int[] sources={3,4,5,2};
            int[] minutes={64,23,0,85};
            int[] covers={R.drawable.ocean_sunset,0,R.drawable.weather_cloud_day,R.drawable.weather_snow};
            for(int i=0;i<titles.length;i++)
                rows.addRow(new Object[]{i,f.pkg(sources[i]),titles[i],null,null,"films://titles/"+i,
                        minutes[i]*60000L,6000000L,0,now-i,1});
            List<WatchNext.Item> items=read();
            assertEquals(4,items.size());
            ShelfArtwork cache=getField(shelf,"artwork");
            android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();
            options.inSampleSize=4;
            for (int i=0;i<items.size();i++) {
                WatchNext.Item item=items.get(i);
                if(covers[i]!=0) cache.put(cache.epoch(),item.artKey,
                        android.graphics.BitmapFactory.decodeResource(app.getResources(),covers[i],options));
            }
            setField(shelf,"items",items);
            setField(shelf,"watch",prefs);
            f.press(KEYCODE_DPAD_UP);
            f.press(KEYCODE_DPAD_RIGHT);
            View selected=f.root.findFocus();
            assertTrue(selected.getContentDescription().toString().contains("Иви"));
            f.tick();f.tick();
            f.screenshot("continue-sources");
            java.util.ArrayList<View> labels=new java.util.ArrayList<>();
            for(String title:titles) shelf.findViewsWithText(labels,title,View.FIND_VIEWS_WITH_TEXT);
            assertEquals(4,labels.size());
            for(View label:labels) assertEquals(labels.get(0).getTop(),label.getTop());
            f.press(KEYCODE_DPAD_RIGHT);
            View next=f.root.findFocus();
            assertTrue(next.getContentDescription().toString().contains("Lampa"));
            assertFalse(next.getContentDescription().toString().contains("осталось"));
            f.press(KEYCODE_DPAD_DOWN);
            assertSame(caller,f.root.findFocus());
        } finally {f.close();}
    }

    @Test public void cachedEmbyPosterAndLocalIconKeepTheirAspectRatios() throws Exception {
        CatalogTest f=new CatalogTest();
        f.setup();
        try {
            f.home.onBackPressed();
            shadowOf(app).grantPermissions(WatchNext.PERMISSION);
            f.shelf74().getChildAt(0).requestFocusFromTouch();
            ResumeShelf shelf=getField(f.home,"resumeShelf");
            ExecutorService worker=getField(shelf,"worker");
            worker.submit(()->{}).get(5,TimeUnit.SECONDS);
            f.tick();
            String pkg=EmbyResume.CLIENT;
            String local="android.resource://"+pkg+"/drawable/guide";
            add(pkg,0,0,5000,1);
            rows.addRow(new Object[]{1,pkg,"Guide",local,null,"films://titles/1",0L,0L,0,now-1,1});
            add("missing.source",0,2,0,1);
            List<WatchNext.Item> items=read();
            assertEquals(3,items.size());
            ShelfArtwork cache=getField(shelf,"artwork");
            cache.put(cache.epoch(),items.get(0).artKey,Bitmap.createBitmap(20,40,Bitmap.Config.ARGB_8888));
            cache.put(cache.epoch(),items.get(1).artKey,Bitmap.createBitmap(40,20,Bitmap.Config.ARGB_8888));
            setField(shelf,"items",items);
            setField(shelf,"watch",prefs);
            f.press(KEYCODE_DPAD_UP);
            for(int i=0;i<2;i++){
                ViewGroup scene=(ViewGroup)((ViewGroup)f.root.findFocus()).getChildAt(0);
                ImageView art=(ImageView)scene.getChildAt(0);
                assertEquals(ImageView.ScaleType.FIT_CENTER,art.getScaleType());
                assertEquals(i==0?0:Math.round(51*art.getResources().getDisplayMetrics().density),art.getPaddingBottom());
                f.press(KEYCODE_DPAD_RIGHT);
            }
            ViewGroup blank=(ViewGroup)((ViewGroup)f.root.findFocus()).getChildAt(0);
            assertEquals(ImageView.ScaleType.CENTER_INSIDE,((ImageView)blank.getChildAt(0)).getScaleType());
            assertEquals(View.INVISIBLE,blank.getChildAt(1).getVisibility());
        } finally {f.close();}
    }

    private static LinearLayout focusedDetails(CatalogTest f) {
        ViewGroup scene=(ViewGroup)((ViewGroup)f.root.findFocus()).getChildAt(0);
        return (LinearLayout)scene.getChildAt(scene.getChildCount()-1);
    }

    @Test public void pageAndReturn() throws Exception {
        CatalogTest f=new CatalogTest();
        f.setup();
        try {
            f.home.onBackPressed();
            shadowOf(app).grantPermissions(WatchNext.PERMISSION);
            for(int i=0;i<6;i++)add("ivi",0,i,i==0?5000:0,1);
            HomeTile caller=(HomeTile)f.shelf74().getChildAt(0);
            caller.requestFocusFromTouch();
            ResumeShelf shelf=getField(f.home,"resumeShelf");
            ExecutorService worker=getField(shelf,"worker");
            worker.submit(()->{}).get(5,TimeUnit.SECONDS);
            f.tick();
            setField(shelf,"items",read());
            setField(shelf,"watch",prefs);
            f.press(KEYCODE_DPAD_UP);
            assertEquals(3,focusedDetails(f).getChildCount());
            int bottom=focusedDetails(f).getPaddingBottom();
            for(int i=0;i<5;i++){ f.press(KEYCODE_DPAD_RIGHT);f.tick(); }
            assertTrue(f.root.findFocus().getContentDescription().toString().startsWith("Film5"));
            assertEquals(2,focusedDetails(f).getChildCount());
            assertEquals(bottom,focusedDetails(f).getPaddingBottom());
            f.press(KEYCODE_DPAD_LEFT);
            f.press(KEYCODE_DPAD_LEFT);
            assertTrue(f.root.findFocus().getContentDescription().toString().startsWith("Film3"));
            assertEquals(2,focusedDetails(f).getChildCount());
            float scale=f.home.getResources().getDisplayMetrics().density;
            assertEquals(bottom+Math.round(3*scale)+Math.round(7*scale),focusedDetails(f).getPaddingBottom());
            f.press(KEYCODE_BACK);
            assertSame(caller,f.root.findFocus());
        } finally {f.close();}
    }
}
