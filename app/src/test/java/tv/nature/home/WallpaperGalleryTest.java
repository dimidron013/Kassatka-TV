package tv.nature.home;

import android.app.Application;
import android.content.SharedPreferences;
import android.graphics.*;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WallpaperGalleryTest {
    private void idle() {
        shadowOf(Looper.getMainLooper()).idleFor(100,TimeUnit.MILLISECONDS);
    }
    private void shot(WallpaperLibraryActivity a,String name) throws Exception {
        View root=a.findViewById(android.R.id.content);
        for(int i=0;i<5;i++) {
            root.measure(View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY));
            root.layout(0,0,1920,1080);
            idle();
            Thread.sleep(24);
        }
        WallpaperPreviews previews=getField(a,"previews");
        if (previews!=null) {
            ImageView image=getField(previews,"image");
            for (int i=0;i<200 && !(image.getDrawable() instanceof android.graphics.drawable.BitmapDrawable d
                    && d.getBitmap().getWidth()>200);i++) {Thread.sleep(15);idle();}
            assertTrue(image.getDrawable() instanceof android.graphics.drawable.BitmapDrawable);
            assertTrue(((android.graphics.drawable.BitmapDrawable)image.getDrawable()).getBitmap().getWidth()>200);
            idle();
            idle();
        }
        Bitmap b=Bitmap.createBitmap(1920,1080,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(b);
        canvas.drawBitmap(BitmapFactory.decodeResource(a.getResources(),R.drawable.nature_1),
                null,new Rect(0,0,1920,1080),null);
        root.draw(canvas);
        try(FileOutputStream file=new FileOutputStream(new File(System.getProperty("tv.previews"),name+".png"))){
            b.compress(Bitmap.CompressFormat.PNG,100,file);
        }
    }

    @Test public void weatherAndPersonalPhotosKeepTheirState() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        SharedPreferences prefs=app.getSharedPreferences("MainActivity",0);
        prefs.edit().putString("hidden_builtin_wallpapers","3,4").putInt("wallpaper_index",0)
                .putBoolean("auto_weather_wallpaper",true).commit();
        File file=new File(app.getCacheDir(),"Летний вечер у горного озера после дождя.jpg");
        try (FileOutputStream stream=new FileOutputStream(file)) {
            assertTrue(BitmapFactory.decodeResource(app.getResources(),R.drawable.weather_cloud_day)
                    .compress(Bitmap.CompressFormat.JPEG,90,stream));
        }
        WallpaperLibrary.Entry photo=new WallpaperLibrary(app).importFile(file);
        var ctrl=Robolectric.buildActivity(WallpaperLibraryActivity.class).setup();
        try {
            ctrl.windowFocusChanged(true);
            var a=ctrl.get();
            LinearLayout rows=getField(a,"rows");
            WallpaperPreviews previews=getField(a,"previews");
            TextView title=getField(previews,"title"),caption=getField(previews,"caption");
            ImageView image=getField(previews,"image");
            assertEquals(a.getString(R.string.ui_preview),caption.getText().toString());
            LinearLayout forest=(LinearLayout)rows.getChildAt(6);
            assertNull(((TextView)forest.getChildAt(1)).getCompoundDrawablesRelative()[0]);
            assertTrue(rows.getChildAt(11).requestFocusFromTouch());
            idle();
            assertEquals(photo.name,title.getText().toString());
            shot(a,"wall-custom");
            LinearLayout photoRow=(LinearLayout)rows.getChildAt(11);
            assertEquals(LinearLayout.HORIZONTAL,photoRow.getOrientation());
            assertTrue(photoRow.getChildAt(0).getTop()>=photoRow.getPaddingTop());
            assertTrue(title.getLineCount()>0);
            assertEquals(0,title.getLayout().getEllipsisCount(title.getLineCount()-1));
            ctrl.pause().stop();
            assertNull(image.getDrawable());
            ctrl.restart().start().resume().visible();
            ctrl.windowFocusChanged(true);
            idle();
            assertTrue(rows.getChildAt(14).requestFocusFromTouch());
            idle();
            shot(a,"wall-hidden");
            assertEquals(a.getString(R.string.ui_ocean),title.getText().toString());
            assertEquals(0,prefs.getInt("wallpaper_index",-1));
            assertTrue(prefs.getBoolean("auto_weather_wallpaper",false));
            assertFalse(new WallpaperLibrary(app).isBuiltinVisible(4));
            rows.getChildAt(11).requestFocusFromTouch();
            rows.getChildAt(11).performClick();
            rows=getField(a,"rows");
            rows.getChildAt(1).performClick();
            shot(a,"wall-remove");
            rows=getField(a,"rows");
            assertTrue(rows.getChildAt(0).hasFocus());
            rows.getChildAt(0).performClick();
            assertEquals(3,(int)getField(a,"screen"));
            rows=getField(a,"rows");
            rows.getChildAt(1).performClick();
            a.onBackPressed();
            assertEquals(3,(int)getField(a,"screen"));
            assertTrue(photo.file.exists());
            assertEquals(0,prefs.getInt("wallpaper_index",-1));
            assertTrue(prefs.getBoolean("auto_weather_wallpaper",false));
            a.onBackPressed();
            assertEquals(0,(int)getField(a,"screen"));
        } finally {ctrl.pause().stop().destroy();}
    }

    @Test public void browseWithoutApplyingAndReturn() throws Exception {
        SharedPreferences prefs=RuntimeEnvironment.getApplication().getSharedPreferences("MainActivity",0);
        prefs.edit().putString("hidden_builtin_wallpapers","").putInt("wallpaper_index",0).commit();
        var ctrl=Robolectric.buildActivity(WallpaperLibraryActivity.class).setup();
        try {
            ctrl.windowFocusChanged(true);
            var a=ctrl.get();
            LinearLayout rows=getField(a,"rows");
            assertTrue(rows.getChildAt(0).requestFocusFromTouch());
            shot(a,"wall-start");
            assertTrue(rows.getChildAt(6).requestFocusFromTouch());
            idle();
            assertTrue(rows.getChildAt(8).requestFocusFromTouch());
            assertTrue(rows.getChildAt(7).requestFocusFromTouch());
            WallpaperPreviews previews=getField(a,"previews");
            TextView title=getField(previews,"title"),caption=getField(previews,"caption");
            assertEquals(a.getString(R.string.ui_mountains),title.getText().toString());
            assertEquals(a.getString(R.string.ui_preview),caption.getText().toString());
            shot(a,"wall-mountains");
            assertEquals(a.getString(R.string.ui_mountains),title.getText().toString());
            assertEquals(0,prefs.getInt("wallpaper_index",-1));
            rows.getChildAt(7).performClick();
            shot(a,"wall-detail");
            a.onBackPressed();
            idle();
            rows=getField(a,"rows");
            assertTrue(rows.getChildAt(7).hasFocus());
            assertEquals(0,prefs.getInt("wallpaper_index",-1));
            setField(a,"screen",2);
            callInstanceMethod(a,"frame",from(String.class,a.getString(R.string.ui_files)),from(String.class,"USB  /  Альбом"));
            List<WallpaperFiles.Item> files=new ArrayList<>();
            for(String file:new String[]{"Природа","Северное сияние.jpg","Океан на закате.mp4","Зимний лес.png"})
                files.add(new WallpaperFiles.Item(new File(file),!file.contains(".")));
            callInstanceMethod(a,"appendFiles",from(List.class,files),from(int.class,0),from(File.class,null));
            rows=getField(a,"rows");
            assertTrue(rows.getChildAt(1).requestFocusFromTouch());
            assertNull(getField(a,"previews"));
            shot(a,"wall-files");
        } finally {ctrl.pause().stop().destroy();}
    }

    @Test @Config(qualifiers="de-w600dp-h360dp-land-xhdpi")
    public void narrowLibraryHidesAndRestoresWithoutApplyingUntilConfirmed() {
        Application app=RuntimeEnvironment.getApplication();
        SharedPreferences prefs=app.getSharedPreferences("MainActivity",0);
        prefs.edit().putString("hidden_builtin_wallpapers","").putInt("wallpaper_index",0)
                .putBoolean("auto_weather_wallpaper",true).commit();
        var ctrl=Robolectric.buildActivity(WallpaperLibraryActivity.class).setup();
        try {
            ctrl.windowFocusChanged(true);
            var a=ctrl.get();
            idle();
            assertEquals("de",UiLanguage.code());
            WallpaperPreviews previews=getField(a,"previews");
            assertNull(getField(previews,"card"));
            LinearLayout rows=getField(a,"rows");
            ScrollView scroll=(ScrollView)rows.getParent();
            assertTrue(scroll.getPaddingEnd()>scroll.getVerticalScrollbarWidth());
            assertTrue(rows.getChildAt(0).requestFocusFromTouch());
            assertTrue(rows.getChildAt(rows.getChildCount()-1).requestFocusFromTouch());
            assertTrue(rows.getChildAt(7).requestFocusFromTouch());
            rows.getChildAt(7).performClick();
            LinearLayout actions=getField(a,"rows");
            actions.getChildAt(1).performClick();
            assertFalse(new WallpaperLibrary(app).isBuiltinVisible(1));
            rows=getField(a,"rows");
            LinearLayout hidden=(LinearLayout)rows.getChildAt(rows.getChildCount()-1);
            assertTrue(hidden.requestFocusFromTouch());
            assertEquals(a.getString(R.string.ui_mountains),((TextView)hidden.getChildAt(0)).getText().toString());
            assertEquals("+",((TextView)hidden.getChildAt(1)).getText().toString());
            hidden.performClick();
            assertTrue(new WallpaperLibrary(app).isBuiltinVisible(1));
            assertEquals(0,prefs.getInt("wallpaper_index",-1));
            assertTrue(prefs.getBoolean("auto_weather_wallpaper",false));
            rows=getField(a,"rows");
            rows.getChildAt(7).performClick();
            actions=getField(a,"rows");
            actions.getChildAt(0).performClick();
            assertTrue(a.isFinishing());
            assertEquals(1,prefs.getInt("wallpaper_index",-1));
            assertFalse(prefs.getBoolean("auto_weather_wallpaper",true));
        } finally {ctrl.pause().stop().destroy();}
    }

    @Test public void brokenLocalMediaKeepsActionsAndCancelRetainsBothFiles() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        SharedPreferences prefs=app.getSharedPreferences("MainActivity",0);
        File local=new File(app.getFilesDir(),"user_wallpapers");
        assertTrue(local.isDirectory() || local.mkdirs());
        org.json.JSONArray items=new org.json.JSONArray();
        for(boolean video:new boolean[]{false,true}) {
            String id=UUID.randomUUID().toString();
            assertTrue(new File(local,id+(video?".mp4":".jpg")).createNewFile());
            items.put(new org.json.JSONObject().put("id",id).put("video",video)
                    .put("name",video?"Видео":"Фото"));
        }
        prefs.edit().putString("custom_wallpapers",items.toString())
                .putString("hidden_builtin_wallpapers","3,4").putInt("wallpaper_index",0).commit();
        var ctrl=Robolectric.buildActivity(WallpaperLibraryActivity.class).setup();
        try {
            ctrl.windowFocusChanged(true);
            var a=ctrl.get();
            for(int index:new int[]{11,12}) {
                LinearLayout rows=getField(a,"rows");
                WallpaperPreviews previews=getField(a,"previews");
                assertTrue(rows.getChildAt(index).requestFocusFromTouch());
                idle();
                java.util.concurrent.ThreadPoolExecutor worker=getField(previews,"worker");
                worker.submit(()->{}).get(5,TimeUnit.SECONDS);
                idle();
                ImageView image=getField(previews,"image");
                assertNotNull(image.getDrawable());
                assertEquals(ImageView.ScaleType.CENTER,image.getScaleType());
                rows.getChildAt(index).performClick();
                LinearLayout actions=getField(a,"rows");
                actions.getChildAt(1).performClick();
                assertSame(previews,getField(a,"previews"));
                assertTrue(image.isAttachedToWindow());
                LinearLayout confirm=getField(a,"rows");
                confirm.getChildAt(0).performClick();
                a.onBackPressed();
                assertTrue(worker.isShutdown());
                assertEquals(2,new WallpaperLibrary(app).list().size());
                assertEquals(0,prefs.getInt("wallpaper_index",-1));
            }
        } finally {ctrl.pause().stop().destroy();}
    }
}
