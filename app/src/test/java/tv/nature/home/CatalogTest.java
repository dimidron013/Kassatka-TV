package tv.nature.home;

import android.app.Application;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.BitmapDrawable;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static android.view.KeyEvent.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, application=Application.class, qualifiers="ru-w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CatalogTest {
    Application context = RuntimeEnvironment.getApplication();
    String[] names = {"Google Play","Настройки","YouTube","Кинопоиск","Иви","Lampa",
        "Триколор Кино и ТВ","Emby","EVO TV","FX","im","Трансляция экрана",
        "Приложения","Защита","Системный сервис","Видео","Обновление системы","Помощь","Медиаплеер",
        "Приложение с длинным названием","Галерея","Поиск","Музыка","Часы",
        "Проигрыватель","Управление ТВ","Справка и поддержка","Factory Menu","HMagicBoard","HKCFactoryAT"};
    String[] packages={"com.android.vending","local.settings","com.google.android.youtube.tv",
        "ru.kinopoisk.tv","ru.ivi.client","top.rootu.lampa","com.gsgroup.tricoloronline","tv.emby.embyatv"};
    String pkg(int n) {
        if(n==27) return "mediatek.factorymenu.ui";
        if(n==28) return "com.haier.tv.hmagicboard";
        if(n==29) return "com.haier.hkcfac";
        return n<packages.length ? packages[n] : String.format(java.util.Locale.US,"local.app%02d",n);
    }
    String favorites = String.join(",",pkg(6),pkg(5),pkg(2),pkg(3),pkg(4),pkg(7));
    SharedPreferences prefs = context.getSharedPreferences("MainActivity",0);
    MainActivity home;
    ActivityController<MainActivity> controller;
    ViewGroup root;
    ViewGroup chrome;
    ImageView wallpaper;
    android.graphics.drawable.Drawable original;
    CatalogScrollView scroll;
    GridLayout grid;
    private static Bitmap artwork(int width,int height,int index) {
        Bitmap image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        image.eraseColor(Color.HSVToColor(new float[]{(index*53)%360,0.65f,0.75f}));
        if(width>height && index<8) {
            String[] examples={"Store","Setup","Films","Cinema","Radio","Live","Music","TV"};
            Paint text=new Paint(Paint.ANTI_ALIAS_FLAG);
            text.setColor(Color.WHITE);
            text.setTextSize(height*.28f);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            new Canvas(image).drawText(examples[index],width*.5f,height*.5f-(text.ascent()+text.descent())*.5f,text);
        }
        return image;
    }
    void addApps() {
        int[] banners={0x7f0801f1,0,0x7f08007a,0x7f110002,0x7f0800c8,0x7f0700b4,0x7f080158,0x7f080054};
        int[] icons = {android.R.drawable.ic_media_play,android.R.drawable.ic_menu_manage,
                android.R.drawable.ic_menu_help,android.R.drawable.ic_media_ff,0,
                android.R.drawable.ic_menu_gallery,android.R.drawable.ic_menu_search,
                android.R.drawable.ic_media_next,android.R.drawable.ic_lock_idle_alarm};
        for(int i=0;i<names.length;i++){
            PackageInfo info=new PackageInfo();
            info.packageName=pkg(i);
            if (i==2) info.versionName="5.10.2";
            ApplicationInfo ai=new ApplicationInfo();
            ai.nonLocalizedLabel=names[i];
            ai.packageName=info.packageName;
            ai.sourceDir="/data/app/"+info.packageName+"/base.apk";
            if(i==1 || i>=15) ai.flags |= ApplicationInfo.FLAG_SYSTEM;
            if(i<banners.length) ai.banner=banners[i];
            ai.icon=i<15? android.R.drawable.ic_menu_camera:icons[(i-15)%icons.length];
            if(i>=27) ai.icon=0;
            info.applicationInfo=ai;
            ActivityInfo a=new ActivityInfo();
            a.packageName=info.packageName;
            a.name=info.packageName+".Main";
            a.applicationInfo=ai;
            a.exported=true;
            a.nonLocalizedLabel=names[i];
            info.activities=new ActivityInfo[]{a};
            var pm=shadowOf(context.getPackageManager());
            pm.installPackage(info);
            if(ai.banner!=0) {
                Bitmap banner=i==0 ? artwork(267,150,i) : artwork(254,143,i);
                pm.addDrawableResolution(pkg(i),ai.banner,new BitmapDrawable(context.getResources(),banner));
            }
            ResolveInfo result=new ResolveInfo();
            result.activityInfo=a;
            result.isDefault=true;
            result.nonLocalizedLabel=names[i];
            Intent query=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            pm.addResolveInfoForIntent(query,result);
            pm.addResolveInfoForIntent(new Intent(query).setPackage(pkg(i)),result);
            if(i<15){
                Bitmap icon=artwork(184,184,i);
                if (i==14) {
                    // Simulate the stock green robot so the placeholder classifier is exercised.
                    icon.eraseColor(0xFF39C784);
                    Canvas canvas=new Canvas(icon);
                    Paint paint=new Paint();
                    paint.setColor(Color.WHITE);
                    canvas.drawRect(45,65,139,115,paint);
                    paint.setColor(0xFF39C784);
                    canvas.drawCircle(64,96,7,paint);
                    canvas.drawCircle(120,96,7,paint);
                }
                pm.setApplicationIcon(pkg(i),new BitmapDrawable(context.getResources(),icon));
            } else if(ai.icon!=0) pm.setApplicationIcon(pkg(i),context.getDrawable(ai.icon));
        }
    }
    void tick(){ shadowOf(Looper.getMainLooper()).idleFor(80,TimeUnit.MILLISECONDS); }
    private void awaitCatalog() {
        AppIconLoader loader=org.robolectric.util.ReflectionHelpers.getField(home,"iconLoader");
        java.util.concurrent.ExecutorService worker=org.robolectric.util.ReflectionHelpers.getField(loader,"worker");
        try {
            // A package broadcast can supersede an in-flight scan. Flush its UI response as well.
            for(int i=0;i<2;i++) {
                worker.submit(()->{}).get(10,TimeUnit.SECONDS);
                shadowOf(Looper.getMainLooper()).idle();
            }
        } catch (Exception failure) { throw new AssertionError(failure); }
    }
    void press(int code) {
        boolean handled=home.dispatchKeyEvent(new KeyEvent(ACTION_DOWN,code));
        if(!handled && code>=19 && code<=22){
            int direction=new int[]{View.FOCUS_UP,View.FOCUS_DOWN,View.FOCUS_LEFT,View.FOCUS_RIGHT}[code-19];
            View next=home.getCurrentFocus().focusSearch(direction);
            if(next!=null) next.requestFocus(direction);
        }
        home.dispatchKeyEvent(new KeyEvent(ACTION_UP,code));
        tick();
    }
    void screenshot(String file) throws Exception {
        AppIconLoader loader=org.robolectric.util.ReflectionHelpers.getField(home,"iconLoader");
        java.util.concurrent.ExecutorService worker=org.robolectric.util.ReflectionHelpers.getField(loader,"worker");
        worker.submit(() -> {}).get(10,TimeUnit.SECONDS);
        tick();
        Bitmap b=Bitmap.createBitmap(root.getWidth(),root.getHeight(),Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(b));
        try(FileOutputStream s=new FileOutputStream(new File(System.getProperty("tv.previews"),file+".png"))){
            b.compress(Bitmap.CompressFormat.PNG,100,s);
        }
    }
    @Before public void setup() throws Exception {
        // Catalog tests start after onboarding and track every activity launched by the remote.
        prefs.edit().putBoolean("watch_permission_introduced",true).commit();
        setupFirstHome();
    }
    void setupFirstHome() throws Exception {
        addApps();
        prefs.edit().putString("favorite_packages",favorites).putBoolean("ocean_introduced",true)
            .putString("weather_city","").putString("hidden_builtin_wallpapers","")
            .putInt("wallpaper_index",3).putLong("wallpaper_changed_at",System.currentTimeMillis()).commit();
        open();
        assertEquals(28,grid.getChildCount());
    }
    void open() {
        controller=Robolectric.buildActivity(MainActivity.class).setup();
        home=controller.get();
        controller.windowFocusChanged(true);
        root=org.robolectric.util.ReflectionHelpers.getField(home,"root");
        // ShadowActivity keeps its own focus field independent of the window.
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((oldView, view) ->
            shadowOf(home).setCurrentFocus(view));
        shadowOf(home).setCurrentFocus(root.findFocus());
        tick();
        ViewGroup dock=org.robolectric.util.ReflectionHelpers.getField(home,"homeDock");
        chrome=org.robolectric.util.ReflectionHelpers.getField(home,"homeContent");
        wallpaper=org.robolectric.util.ReflectionHelpers.getField(home,"wallpaper");
        original=wallpaper.getDrawable();
        assertNotNull(original);
        assertTrue(chrome.isShown());
        if(!dock.isShown()) press(19);
        View allApps=dock.getChildAt(dock.getChildCount()-1);
        assertTrue("all apps "+root+" "+dock+" "+allApps,allApps.requestFocusFromTouch());
        assertEquals(home.getString(R.string.ui_all_apps),allApps.getContentDescription());
        assertSame(allApps,home.getCurrentFocus());
        press(KEYCODE_DPAD_CENTER);
        awaitCatalog();
        shadowOf(Looper.getMainLooper()).idleFor(180,TimeUnit.MILLISECONDS);
        checkBackground(false);
        ViewGroup panel=(ViewGroup)root.getChildAt(root.getChildCount()-1);
        scroll=(CatalogScrollView)panel.getChildAt(panel.getChildCount()-1);
        grid=scroll.grid;
        assertEquals(home.getResources().getConfiguration().screenWidthDp>=800?6:5,grid.getColumnCount());
    }
    @Test @Config(qualifiers="pl-w720dp-h405dp-land-xhdpi")
    public void narrowCatalogWithLargeTextKeepsLastRowAndActionsVisible() throws Exception {
        close();
        controller=null;
        RuntimeEnvironment.setFontScale(1.3f);
        open();
        assertEquals(1.3f,home.getResources().getConfiguration().fontScale,.01f);
        assertEquals("pl",home.getResources().getConfiguration().getLocales().get(0).getLanguage());
        assertEquals(5,grid.getColumnCount());
        assertFalse(scroll.isVerticalFadingEdgeEnabled());
        ViewGroup header=(ViewGroup)((ViewGroup)scroll.getParent()).getChildAt(0);
        int right=0;
        for(int i=0;i<header.getChildCount();i++){
            View action=header.getChildAt(i);
            if(action.getVisibility()!=View.VISIBLE) continue;
            assertTrue(action.getLeft()>=right && action.getWidth()>0);
            assertTrue(action.getRight()<=header.getWidth() && action.getBottom()<=header.getHeight());
            right=action.getRight();
        }
        at(0);
        for(int i=5;i<=25;i+=5){press(KEYCODE_DPAD_DOWN);at(i);}
        press(KEYCODE_DPAD_RIGHT);
        press(KEYCODE_DPAD_RIGHT);
        at(27);
        press(KEYCODE_DPAD_RIGHT);
        at(27);
        screenshot("catalog-narrow");
    }
    void checkBackground(boolean homeShown) {
        assertSame(root,org.robolectric.util.ReflectionHelpers.getField(home,"root"));
        assertSame(wallpaper,org.robolectric.util.ReflectionHelpers.getField(home,"wallpaper"));
        assertSame(original,wallpaper.getDrawable());
        assertTrue(wallpaper.isShown());
        assertEquals(homeShown,chrome.isShown());
        View dock=org.robolectric.util.ReflectionHelpers.getField(home,"homeDock");
        View status=org.robolectric.util.ReflectionHelpers.getField(home,"homeStatus");
        assertEquals(homeShown,dock.isShown());
        assertEquals(homeShown,status.isShown());
    }
    @Test public void bannerNamesAreAccessibleWithoutOutsideLabels() throws Exception {
        AppIconLoader loader=org.robolectric.util.ReflectionHelpers.getField(home,"iconLoader");
        java.util.concurrent.ExecutorService worker=org.robolectric.util.ReflectionHelpers.getField(loader,"worker");
        worker.submit(()->{}).get(10,TimeUnit.SECONDS);
        tick();
        ViewGroup item=grid.findViewWithTag(pkg(2));
        assertTrue(item.requestFocus());
        assertEquals(2,item.getChildCount());
        home.onBackPressed();
        HomeTile tile=(HomeTile)shelf74().getChildAt(2);
        assertTrue(tile.requestFocus());
        ImageView art=(ImageView)((ViewGroup)tile.getChildAt(0)).getChildAt(0);
        Bitmap banner=((BitmapDrawable)art.getDrawable()).getBitmap();
        assertEquals(254,banner.getWidth());
        assertEquals(143,banner.getHeight());
        assertEquals("YouTube",tile.getContentDescription().toString());
        ViewGroup dock=org.robolectric.util.ReflectionHelpers.getField(home,"homeDock");
        ViewGroup mirrors=(ViewGroup)dock.getChildAt(1);
        for (int i=0;i<shelf74().getChildCount();i++) {
            HomeTile app=(HomeTile)shelf74().getChildAt(i);
            assertTrue(app.requestFocusFromTouch());
            assertNotNull(app.getContentDescription());
            assertEquals(1,app.getChildCount());
            for(int j=0;j<mirrors.getChildCount();j++) assertTrue(mirrors.getChildAt(j) instanceof TileReflection);
        }
    }

    @Test public void oceanOnlyWhileSelected() {
        home.onBackPressed();
        View ocean=org.robolectric.util.ReflectionHelpers.getField(home,"oceanMotion");
        assertEquals(View.GONE,ocean.getVisibility());
        for(int index:new int[]{4,3,4,6}) {
            controller.pause();
            prefs.edit().putInt("wallpaper_index",index).apply();
            controller.resume();tick();
            assertEquals(index==4?View.VISIBLE:View.GONE,ocean.getVisibility());
            if(index==4) {
                Bitmap image=((BitmapDrawable)wallpaper.getDrawable()).getBitmap();
                assertEquals(1672,image.getWidth());
                Bitmap out=Bitmap.createBitmap(ocean.getWidth(),ocean.getHeight(),Bitmap.Config.ARGB_8888);
                ocean.draw(new Canvas(out));
                assertTrue(Color.alpha(out.getPixel(out.getWidth()/2,out.getHeight()*3/4))>0);
            }
        }
    }
    @Test public void lightScene() throws Exception {
        home.onBackPressed();
        checkBackground(true);
        wallpaper.setImageResource(R.drawable.weather_cloud_day);
        original=wallpaper.getDrawable();
        press(KEYCODE_DPAD_CENTER);
        press(22);press(22);press(22);
        MainActivity.setTimerOverlayPending(true);
        MainActivity.setTimerOverlayPending(false);
        checkBackground(false);
        screenshot("day");
        home.onBackPressed();
        checkBackground(true);
    }
    private void checkFocusEdge(ViewGroup tile, View art, float strokeDp) {
        Bitmap frame = Bitmap.createBitmap(tile.getWidth(), tile.getHeight(), Bitmap.Config.ARGB_8888);
        tile.draw(new Canvas(frame));
        int x = art.getLeft() + art.getWidth()/2, y = art.getTop() + art.getHeight()/2;
        int stroke = Math.round(context.getResources().getDisplayMetrics().density * strokeDp);
        int gap=Math.round(context.getResources().getDisplayMetrics().density);
        for (int i=1; i<=gap+stroke; i++) {
            int color=i<=gap?SoftLight.INK:tile instanceof HomeTile?0xff92f8e9:Color.WHITE;
            assertEquals(color, frame.getPixel(art.getLeft()-i, y));
            assertEquals(color, frame.getPixel(art.getRight()+i-1, y));
            assertEquals(color, frame.getPixel(x, art.getTop()-i));
            assertEquals(color, frame.getPixel(x, art.getBottom()+i-1));
        }
        if (tile instanceof HomeTile) {
            assertEquals(art.getWidth()*9,art.getHeight()*16);
            // The first pixels inside the ring must belong to the banner.
            int banner=frame.getPixel(art.getLeft()+stroke+1,y);
            assertNotEquals(Color.WHITE,banner);
            assertEquals(banner,frame.getPixel(art.getLeft(),y));
            assertEquals(banner,frame.getPixel(art.getRight()-1,y));
            assertEquals(banner,frame.getPixel(x,art.getTop()));
            assertEquals(banner,frame.getPixel(x,art.getBottom()-1));
        }
        assertNotEquals(frame.getPixel(x,y), frame.getPixel(art.getLeft(),art.getTop()));
    }

    @Test public void bannerRatioSurvivesRoundingAtTvResolutions() {
        for(int width:new int[]{960,1280,1366,1920,3840}) {
            int slot=Math.round(width*.152945f);
            HomeTile.Geometry box=new HomeTile.Geometry(slot,Math.round(width*.018866f),Math.round(width*5f/960f));
            assertTrue(box.width<=slot);
            assertEquals((box.width-2*box.inset)*9,(box.height-2*box.verticalInset)*16);
            if(width==1920) assertEquals(256,box.width-2*box.inset);
        }
    }

    @Test public void onlyOpaqueBannersCanDropTheDarkFill() {
        Bitmap image=Bitmap.createBitmap(320,180,Bitmap.Config.ARGB_8888);
        image.eraseColor(Color.WHITE);
        image.setPixel(319,179,0xFEFFFFFF);
        AppIconLoader.markOpaqueBanner(image);
        assertTrue(image.hasAlpha());
        image.setPixel(319,179,Color.WHITE);
        AppIconLoader.markOpaqueBanner(image);
        assertFalse(image.hasAlpha());
    }

    @Test public void shelfCadenceFollowsHorizontalNavigationAndStopsAtIdle() {
        home.onBackPressed();
        ViewGroup dock=org.robolectric.util.ReflectionHelpers.getField(home,"homeDock");
        ViewGroup row=(ViewGroup)dock.getChildAt(0);
        shadowOf(Looper.getMainLooper()).idleFor(500,TimeUnit.MILLISECONDS);
        View first=row.getChildAt(0);
        assertTrue(first.requestFocus());
        first.dispatchKeyEvent(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_LEFT));
        assertEquals(0L,(long)org.robolectric.util.ReflectionHelpers.getField(row,"navigationUntil"));
        first.dispatchKeyEvent(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_RIGHT));
        assertTrue((long)org.robolectric.util.ReflectionHelpers.getField(row,"navigationUntil")>0);
        shadowOf(Looper.getMainLooper()).idleFor(1600,TimeUnit.MILLISECONDS);
        assertEquals(0L,(long)org.robolectric.util.ReflectionHelpers.getField(row,"navigationUntil"));
    }

    @Test public void rapidDockFocusSettlesOnlyOnLastTile() {
        home.onBackPressed();
        ViewGroup dock=org.robolectric.util.ReflectionHelpers.getField(home,"homeDock");
        ViewGroup row=(ViewGroup)dock.getChildAt(0);
        shadowOf(Looper.getMainLooper()).idleFor(500,TimeUnit.MILLISECONDS);
        for (int index : new int[]{0,1,2,1,0,1}) {
            View next=row.getChildAt(index);
            assertTrue(next.requestFocus());
            assertSame(next,root.findFocus());
        }
        shadowOf(Looper.getMainLooper()).idleFor(350,TimeUnit.MILLISECONDS);
        for (int i=0;i<row.getChildCount();i++) {
            View tile=row.getChildAt(i);
            assertEquals(i==1,tile.isFocused());
            float scale=i==1 ? TvMotion.dockScale(tile) : 1f;
            assertEquals(scale,tile.getScaleX(),.001f);
            assertEquals(scale,tile.getScaleY(),.001f);
            assertEquals(0f,tile.getTranslationY(),.001f);
        }
    }

    @Test public void dock() throws Exception {
        CatalogTile first=(CatalogTile)grid.getChildAt(0);
        assertTrue(first.requestFocus());
        checkFocusEdge(first, first.getChildAt(1), 2f);
        home.onBackPressed();
        ViewGroup dock=org.robolectric.util.ReflectionHelpers.getField(home,"homeDock");
        ViewGroup shelf=(ViewGroup)dock.getChildAt(0);
        ViewGroup apps=(ViewGroup)dock.getChildAt(2);
        assertTrue(shelf.getChildAt(3).requestFocus());
        shadowOf(Looper.getMainLooper()).idleFor(350,TimeUnit.MILLISECONDS);
        HomeTile selected=(HomeTile)shelf.getChildAt(3);
        checkFocusEdge(selected, selected.getChildAt(0), 2f);
        assertNull(selected.getChildAt(0).getBackground());
        shadowOf(Looper.getMainLooper()).idleFor(8,TimeUnit.SECONDS);
        screenshot("after");
        assertEquals(6,shelf.getChildCount());
        assertTrue(apps.getTop()>=shelf.getBottom());
        assertEquals(dock.getWidth()/2f,apps.getLeft()+apps.getWidth()/2f,1f);
        View icon=apps.getChildAt(0);
        assertEquals(1,apps.getChildCount());
        assertEquals("Все приложения",apps.getContentDescription());
        assertEquals(root.getWidth()*.0147f,icon.getWidth(),1f);
        assertEquals(icon.getWidth(),icon.getHeight());
        assertTrue(apps.getWidth()>icon.getWidth()*3);
        assertNull(apps.getBackground());
        assertNull(icon.getBackground());
        assertEquals(1,((ViewGroup)dock.getChildAt(1)).getChildCount());
        int[] xy=new int[2];
        ((ViewGroup)shelf.getChildAt(0)).getChildAt(0).getLocationInWindow(xy);
        assertEquals(root.getWidth()*.0506f,xy[0],3f);
        assertEquals(root.getHeight()*.7182f,xy[1],3f);
        for(int i=0;i<6;i++) {
            View tile=shelf.getChildAt(i);
            assertTrue(tile.requestFocus());
            press(19);assertEquals("Центр управления",root.findFocus().getContentDescription());
            press(20);assertSame(tile,root.findFocus());
            press(20);assertTrue(root.findFocus() instanceof CatalogTile);
            press(4);assertSame(tile,root.findFocus());
        }
        press(22);assertSame(shelf.getChildAt(5),root.findFocus());
        assertTrue(apps.requestFocusFromTouch());
        assertEquals(1,((ViewGroup)apps).getChildCount());
        assertTrue(apps.isFocused());
        tick();tick();screenshot("apps-focus");
        press(23);
        assertTrue(root.findFocus() instanceof CatalogTile);
        home.onBackPressed();tick();
        assertSame(apps,root.findFocus());
        press(19);
        View trigger=root.findFocus();
        assertEquals("Центр управления",trigger.getContentDescription());
        assertEquals(1,((ViewGroup)apps).getChildCount());
        assertNull(trigger.getBackground());
        assertTrue(trigger.isFocused());
        tick();tick();screenshot("control-focus");
        press(23);
        assertNull(trigger.getBackground());
        assertTrue(trigger.isSelected());
        assertFalse(trigger.isFocused());
        assertEquals("Все настройки Кассатка-ТВ",root.findFocus().getContentDescription());
        press(20);
        assertEquals("Wi-Fi",root.findFocus().getContentDescription());
        press(20);assertEquals("HDMI",root.findFocus().getContentDescription());
        shadowOf(Looper.getMainLooper()).idleFor(350,TimeUnit.MILLISECONDS);
        screenshot("after-hdmi");
        press(23);
        Intent intent=shadowOf(home).getNextStartedActivity();
        assertEquals(InputSourceActivity.class.getName(),intent.getComponent().getClassName());
        controller.pause();
        MainActivity.setInputSourcesVisible(true);
        assertFalse(chrome.isShown());
        controller.resume();
        MainActivity.setInputSourcesVisible(false);
        tick();
        assertSame(trigger,root.findFocus());
        press(20);assertSame(apps,root.findFocus());
        press(21);assertSame(shelf.getChildAt(5),root.findFocus());
        wallpaper.setImageResource(R.drawable.weather_cloud_day);
        View camp=org.robolectric.util.ReflectionHelpers.getField(home,"campfireMotion");
        camp.setVisibility(View.INVISIBLE);
        tick();screenshot("light");
        assertEquals(favorites,prefs.getString("favorite_packages",""));
    }
    @Test public void emptyShelfKeepsAccessibleNameWithoutCaption() throws Exception {
        home.onBackPressed();tick();
        controller.pause();
        prefs.edit().putString("favorite_packages","").commit();
        controller.resume();tick();
        assertEquals(0,shelf74().getChildCount());
        ViewGroup apps=org.robolectric.util.ReflectionHelpers.getField(home,"appsAction");
        assertTrue(apps.requestFocusFromTouch());
        press(KEYCODE_DPAD_UP);
        assertEquals("Центр управления",root.findFocus().getContentDescription());
        assertEquals("Все приложения",apps.getContentDescription());
        assertEquals(1,apps.getChildCount());
        press(KEYCODE_DPAD_DOWN);
        assertSame(apps,root.findFocus());
        assertEquals(1,apps.getChildCount());
        screenshot("empty-apps");
        press(KEYCODE_DPAD_CENTER);
        assertTrue(root.findFocus() instanceof CatalogTile);
        press(KEYCODE_BACK);
        assertSame(apps,root.findFocus());
    }

    @Test public void emptyAppShelfOpensFavoriteChannelsAndRestoresAppsFocus() {
        home.onBackPressed();tick();
        controller.pause();
        prefs.edit().putString("favorite_packages","").commit();
        controller.resume();tick();
        assertEquals(0,shelf74().getChildCount());
        View apps=org.robolectric.util.ReflectionHelpers.getField(home,"appsAction");
        assertTrue(apps.requestFocusFromTouch());
        IptvStore.Channel channel=new IptvStore.Channel("one","TV","https://example.invalid/live.m3u8","","","");
        org.robolectric.util.ReflectionHelpers.setField(home,"liveChannels",java.util.Collections.singletonList(channel));

        press(KEYCODE_DPAD_UP);
        assertTrue(root.findFocus() instanceof IptvPanel);
        press(KEYCODE_BACK);
        assertSame(apps,root.findFocus());
        assertNull(root.findViewWithTag("iptvPanel"));

        assertTrue(apps.performLongClick());
        assertTrue(root.findFocus() instanceof IptvPanel);
        press(KEYCODE_BACK);
        assertSame(apps,root.findFocus());
        assertNull(root.findViewWithTag("iptvPanel"));
    }

    @Test public void firstHomeDropTvDownloadSurvivesPauseAndBindsShortcutOnlyOnce() throws Exception {
        home.onBackPressed();tick();
        View live=org.robolectric.util.ReflectionHelpers.getField(home,"liveShortcut");
        assertEquals(View.GONE,live.getVisibility());
        var started=new java.util.concurrent.CountDownLatch(1);
        var finish=new java.util.concurrent.CountDownLatch(1);
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        IptvStore.Download source=url->{
            calls.incrementAndGet();
            started.countDown();
            try {
                if(!finish.await(10,TimeUnit.SECONDS)) throw new IOException();
            } catch(InterruptedException stopped){throw new IOException(stopped);}
            return IptvParserTest.text(IptvStoreTest.STARTER);
        };
        org.robolectric.util.ReflectionHelpers.setField(home,"liveSource",source);
        Runnable check=org.robolectric.util.ReflectionHelpers.getField(home,"checkLiveRefresh");
        org.robolectric.util.ReflectionHelpers.setField(home,"networkWasConnected",false);
        check.run();
        assertEquals(0,calls.get());
        org.robolectric.util.ReflectionHelpers.setField(home,"networkWasConnected",true);
        check.run();
        try {
            assertTrue(started.await(5,TimeUnit.SECONDS));
            controller.pause().resume();
            assertEquals(View.GONE,live.getVisibility());
        } finally { finish.countDown(); }
        for(int i=0;i<3;i++){
            assertTrue(java.util.concurrent.ForkJoinPool.commonPool().awaitQuiescence(5,TimeUnit.SECONDS));
            tick();
        }
        assertTrue(live.isShown());
        assertTrue(live.performClick());
        assertTrue(root.findFocus() instanceof IptvPanel);
        press(KEYCODE_BACK);
        check.run();
        assertTrue(java.util.concurrent.ForkJoinPool.commonPool().awaitQuiescence(5,TimeUnit.SECONDS));
        assertEquals(1,calls.get());
        IptvStore.clear(context);
        controller.pause().resume();
        assertTrue(java.util.concurrent.ForkJoinPool.commonPool().awaitQuiescence(5,TimeUnit.SECONDS));
        tick();
        assertEquals(View.GONE,live.getVisibility());
    }

    private static int shortcutBackground(View shortcut) {
        Bitmap image=Bitmap.createBitmap(shortcut.getWidth(),shortcut.getHeight(),Bitmap.Config.ARGB_8888);
        try {
            // The very first frame may not yet have been drawn by View.
            shortcut.getBackground().setBounds(0,0,image.getWidth(),image.getHeight());
            shortcut.getBackground().draw(new Canvas(image));
            return image.getPixel(image.getWidth()/2,image.getHeight()/2);
        } finally { image.recycle(); }
    }

    @Test public void homeShadeLeavesWallpaperCenterVisible() {
        android.graphics.drawable.Drawable shade=MainActivity.homeShade();
        Bitmap strip=Bitmap.createBitmap(1,1000,Bitmap.Config.ARGB_8888);
        shade.setBounds(0,0,1,1000);
        shade.draw(new Canvas(strip));
        assertEquals(196,Color.alpha(strip.getPixel(0,0)),2);
        assertEquals(0,Color.alpha(strip.getPixel(0,400)));
        assertEquals(201,Color.alpha(strip.getPixel(0,850)),2);
        assertEquals(239,Color.alpha(strip.getPixel(0,999)),2);
    }

    @Test public void homeStatusAndBannerPreview() throws Exception {
        home.onBackPressed(); tick();
        IptvStore.Channel demo=new IptvStore.Channel("one","TV","https://example.invalid/live.m3u8","","","");
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"bindLiveChannels",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(java.util.List.class,java.util.Collections.singletonList(demo)));
        android.net.ConnectivityManager manager=home.getSystemService(android.net.ConnectivityManager.class);
        shadowOf(manager).setActiveNetworkInfo(org.robolectric.shadows.ShadowNetworkInfo.newInstance(
                android.net.NetworkInfo.DetailedState.CONNECTED,android.net.ConnectivityManager.TYPE_WIFI,0,true,true));
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"updateNetworkStatus");
        wallpaper.setImageResource(R.drawable.rivendell_poster);
        View camp=org.robolectric.util.ReflectionHelpers.getField(home,"campfireMotion");
        camp.setVisibility(View.INVISIBLE);
        ViewGroup shelf=shelf74();
        assertEquals(6,shelf.getChildCount());
        HomeTile first=(HomeTile)shelf.getChildAt(0);
        assertTrue(first.requestFocusFromTouch());
        previewWeather(0,true,"Батайск",2);
        frames(24);
        View dot=org.robolectric.util.ReflectionHelpers.getField(home,"networkDot");
        TextView source=org.robolectric.util.ReflectionHelpers.getField(home,"networkLabel");
        View bars=org.robolectric.util.ReflectionHelpers.getField(home,"networkBars");
        assertTrue(dot.isShown() && source.isShown() && bars.isShown());
        assertEquals("Wi-Fi",source.getText().toString());
        assertEquals(4,((ViewGroup)bars).getChildCount());
        checkFocusEdge(first,first.getChildAt(0),2f);
        TextView weather=org.robolectric.util.ReflectionHelpers.getField(home,"weatherStatus");
        assertNotNull(weather.getCompoundDrawablesRelative()[0]);
        LinearLayout header=(LinearLayout)weather.getParent();
        LinearLayout time=(LinearLayout)header.getChildAt(header.getChildCount()-1);
        TextClock clock=(TextClock)time.getChildAt(0);
        TextView date=(TextView)time.getChildAt(1);
        assertEquals(clock.getRight(),date.getRight());
        assertTrue(clock.getTextSize()>date.getTextSize()*2);
        int[] oldPos=new int[2];
        clock.getLocationInWindow(oldPos);
        screenshot("main-day");
        previewWeather(71,true,"Петропавловск-Камчатский, Камчатский край",-27);
        assertTrue(weather.getText().toString().endsWith("-27°"));
        assertTrue(weather.getRight()<=((View)dot.getParent()).getLeft());
        int[] newPos=new int[2];
        clock.getLocationInWindow(newPos);
        assertArrayEquals(oldPos,newPos);
        screenshot("main-snow");
        // Longer than the space left by the IPTV shortcut, even on a wide screen.
        previewWeather(71,true,"Петропавловск-Камчатский, Камчатский край, Петропавловск-Камчатский",-27);
        clock.getLocationInWindow(newPos);
        assertArrayEquals(oldPos,newPos);
        android.text.Layout line=weather.getLayout();
        assertTrue(line.getEllipsisCount(0)>0);
        assertTrue(line.getEllipsisStart(0)+line.getEllipsisCount(0)<=weather.length()-4);
        assertTrue(weather.getText().toString().endsWith("-27°"));
        previewWeather(0,false,"Батайск",2);
        wallpaper.setImageResource(R.drawable.nature_1);
        screenshot("main-moon");
        previewWeather(61,true,"Ростов-на-Дону",12);
        wallpaper.setImageResource(R.drawable.weather_cloud_day);
        screenshot("main-rain");
        previewWeather(3,true,"Ростов-на-Дону",12);
        // Keep the real rounded clip and test a uniformly bright banner.
        ViewGroup surface=(ViewGroup)first.getChildAt(0);
        ImageView art=(ImageView)surface.getChildAt(0);
        art.setImageDrawable(new android.graphics.drawable.ColorDrawable(Color.WHITE));
        screenshot("main-white");
        previewWeather(-1,true,"Батайск",1);
        assertNull(weather.getCompoundDrawablesRelative()[0]);
    }

    @Test public void homeLabelsAndNotices() throws Exception {
        assertEquals(6,grid.getColumnCount());
        home.onBackPressed();
        frames(24);
        IptvStore.Channel demo=new IptvStore.Channel("one","TV","https://example.invalid/live.m3u8","","","");
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"bindLiveChannels",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(java.util.List.class,java.util.Collections.singletonList(demo)));
        wallpaper.setImageResource(R.drawable.rivendell_poster);
        View camp=org.robolectric.util.ReflectionHelpers.getField(home,"campfireMotion");
        camp.setVisibility(View.INVISIBLE);
        previewWeather(0,true,"Батайск",2);
        HomeTile first=(HomeTile)shelf74().getChildAt(0);
        assertTrue(first.requestFocusFromTouch());
        frames(18);
        TextView live=org.robolectric.util.ReflectionHelpers.getField(home,"liveShortcut");
        TextView source=org.robolectric.util.ReflectionHelpers.getField(home,"networkLabel");
        View bars=org.robolectric.util.ReflectionHelpers.getField(home,"networkBars");
        View dot=org.robolectric.util.ReflectionHelpers.getField(home,"networkDot");
        android.net.ConnectivityManager manager=home.getSystemService(android.net.ConnectivityManager.class);
        shadowOf(manager).setActiveNetworkInfo(org.robolectric.shadows.ShadowNetworkInfo.newInstance(
                android.net.NetworkInfo.DetailedState.CONNECTED,android.net.ConnectivityManager.TYPE_WIFI,0,true,true));
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"updateNetworkStatus");
        assertTrue(dot.isShown() && bars.isShown());
        assertEquals("Wi-Fi",source.getText().toString());
        assertSame(SoftLight.face(home,650),live.getTypeface());
        assertSame(SoftLight.face(home,550),source.getTypeface());
        screenshot("type-home");
        assertTrue(live.requestFocusFromTouch());
        frames(16);
        screenshot("type-focus");
        assertTrue(first.requestFocusFromTouch());
        frames(16);
        shadowOf(manager).setActiveNetworkInfo(org.robolectric.shadows.ShadowNetworkInfo.newInstance(
                android.net.NetworkInfo.DetailedState.CONNECTED,android.net.ConnectivityManager.TYPE_ETHERNET,0,true,true));
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"updateNetworkStatus");
        assertEquals("LAN",source.getText().toString());
        assertTrue(dot.isShown() && !bars.isShown());
        AppIconLoader loader=org.robolectric.util.ReflectionHelpers.getField(home,"iconLoader");
        ViewGroup surface=(ViewGroup)first.getChildAt(0);
        surface.removeAllViews();
        first.setContentDescription("Домашняя медиатека");
        first.showArtwork(pkg(11),null,loader);
        screenshot("type-tile");
        TextView label=(TextView)((ViewGroup)surface.getChildAt(0)).getChildAt(1);
        assertSame(SoftLight.face(home,650),label.getTypeface());
        assertEquals(2,label.getLineCount());
        assertEquals(0,label.getLayout().getEllipsisCount(label.getLineCount()-1));
        shadowOf(manager).setActiveNetworkInfo(null);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"updateNetworkStatus");
        assertTrue(dot.isShown() && !bars.isShown());
        assertEquals(home.getString(R.string.ui_offline_124),source.getText().toString());
        previewWeather(71,true,"Петропавловск-Камчатский",-27);
        wallpaper.setImageResource(R.drawable.weather_cloud_day);
        new SceneStore(home).prefs.edit().putStringSet("news_unread",
                new java.util.HashSet<>(java.util.Arrays.asList("a","b","c"))).remove("news_shown").apply();
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"checkVisibleHome");
        TextView news=org.robolectric.util.ReflectionHelpers.getField(home,"sceneNotice");
        assertTrue(news.isShown());
        assertEquals(home.getString(R.string.scene_news_home,3),news.getText().toString());
        assertFalse(news.isFocusable());
        assertNotNull(news.getCompoundDrawablesRelative()[0]);
        screenshot("type-news");
        assertSame(first,root.findFocus());
        int[] before=new int[2];
        first.getLocationInWindow(before);
        hold();
        press(KEYCODE_DPAD_DOWN);
        press(KEYCODE_DPAD_DOWN);
        press(KEYCODE_DPAD_CENTER);
        frames(20);
        TextView both=org.robolectric.util.ReflectionHelpers.getField(home,"undoMessage");
        assertTrue(both!=null && both.isShown() && news.isShown());
        assertTrue(both.getTop()>news.getBottom());
        assertSame(first,root.findFocus());
        int[] after=new int[2];
        first.getLocationInWindow(after);
        assertArrayEquals(before,after);
        screenshot("type-both");
        press(KEYCODE_BACK);
        assertNull(both.getParent());
        assertTrue(news.isShown());
        shadowOf(Looper.getMainLooper()).idleFor(8,TimeUnit.SECONDS);
        assertEquals(View.GONE,news.getVisibility());
        wallpaper.setImageResource(R.drawable.nature_1);
        hold();
        press(KEYCODE_DPAD_DOWN);
        press(KEYCODE_DPAD_DOWN);
        press(KEYCODE_DPAD_CENTER);
        frames(20);
        TextView undo=org.robolectric.util.ReflectionHelpers.getField(home,"undoMessage");
        assertTrue(undo.isShown());
        screenshot("type-undo");
        assertFalse(undo.isFocusable());
        shadowOf(Looper.getMainLooper()).idleFor(6,TimeUnit.SECONDS);
        assertNull(undo.getParent());
    }

    @Test @Config(qualifiers="ru-w640dp-h360dp-land-xhdpi")
    public void homeNoticesOnCompactScreen() throws Exception {
        assertEquals(5,grid.getColumnCount());
        assertEquals(1280,root.getWidth());
        assertEquals(720,root.getHeight());
        home.onBackPressed();
        frames(24);
        wallpaper.setImageResource(R.drawable.nature_1);
        HomeTile first=(HomeTile)shelf74().getChildAt(0);
        assertTrue(first.requestFocusFromTouch());
        frames(18);
        new SceneStore(home).prefs.edit().putStringSet("news_unread",
                java.util.Collections.singleton("new-scene")).remove("news_shown").apply();
        org.robolectric.util.ReflectionHelpers.setField(home,"networkWasConnected",false);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"checkVisibleHome");
        hold();
        press(KEYCODE_DPAD_DOWN);
        press(KEYCODE_DPAD_DOWN);
        press(KEYCODE_DPAD_CENTER);
        frames(20);
        TextView news=org.robolectric.util.ReflectionHelpers.getField(home,"sceneNotice");
        TextView undo=org.robolectric.util.ReflectionHelpers.getField(home,"undoMessage");
        assertTrue(news.isShown() && undo.isShown());
        int[] tile=new int[2],message=new int[2];
        first.getLocationInWindow(tile);
        undo.getLocationInWindow(message);
        assertTrue(news.getBottom()<undo.getTop());
        assertTrue(message[1]+undo.getHeight()<tile[1]);
        assertSame(first,root.findFocus());
        screenshot("type-compact");
        press(KEYCODE_BACK);
        assertNull(undo.getParent());
        assertSame(first,root.findFocus());
    }

    private void previewWeather(int code,boolean day,String city,int temperature) {
        prefs.edit().putString("weather_city",city).putBoolean("weather_visible",true)
                .putBoolean("weather_is_day",day).putInt("weather_code",code)
                .putInt("weather_temperature",temperature)
                .putLong("weather_updated_at",System.currentTimeMillis()).commit();
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"restoreCachedWeather");
        tick();
    }

    @Test public void shortcutLosesItsPlateBeforeZoomFinishes() {
        home.onBackPressed(); tick();
        TextView live=org.robolectric.util.ReflectionHelpers.getField(home,"liveShortcut");
        IptvStore.Channel demo=new IptvStore.Channel("one","TV","https://example.invalid/live.m3u8","","","");
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"bindLiveChannels",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(java.util.List.class,java.util.Collections.singletonList(demo)));
        tick();
        View first=shelf74().getChildAt(0);
        assertTrue(first.requestFocusFromTouch());
        assertEquals(Color.TRANSPARENT,shortcutBackground(live));
        int width=live.getWidth(),height=live.getHeight();
        assertTrue(live.requestFocusFromTouch());
        assertEquals(SoftLight.PAPER,shortcutBackground(live));
        assertEquals(SoftLight.INK,live.getCurrentTextColor());
        assertEquals(Color.TRANSPARENT,shortcutBackground(first));
        View apps=org.robolectric.util.ReflectionHelpers.getField(home,"appsAction");
        assertTrue(apps.requestFocusFromTouch());
        assertEquals(Color.TRANSPARENT,shortcutBackground(live));
        assertEquals(SoftLight.TEXT,live.getCurrentTextColor());
        press(KEYCODE_DPAD_UP);
        press(KEYCODE_DPAD_LEFT);
        assertSame(live,root.findFocus());
        assertEquals(width,live.getWidth());
        assertEquals(height,live.getHeight());
        press(KEYCODE_DPAD_DOWN);
        assertSame(apps,root.findFocus());
        assertEquals(Color.TRANSPARENT,shortcutBackground(live));
    }

    @Test public void iptvShortcutWorksAfterIdleAndOnlyWithFavorites() {
        home.onBackPressed();tick();
        View live=org.robolectric.util.ReflectionHelpers.getField(home,"liveShortcut");
        View center=org.robolectric.util.ReflectionHelpers.getField(home,"centerButton");
        View dock=org.robolectric.util.ReflectionHelpers.getField(home,"homeDock");
        assertEquals(View.GONE,live.getVisibility());
        IptvStore.Channel channel=new IptvStore.Channel("one","TV","https://example.invalid/live.m3u8","","","");
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"bindLiveChannels",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(java.util.List.class,java.util.Collections.singletonList(channel)));
        tick();
        assertTrue(live.isShown());
        View origin=org.robolectric.util.ReflectionHelpers.getField(home,"appsAction");
        assertTrue(origin.requestFocusFromTouch());
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"hideDockForIdle");
        shadowOf(Looper.getMainLooper()).idleFor(350,TimeUnit.MILLISECONDS);
        assertTrue(org.robolectric.util.ReflectionHelpers.<Boolean>getField(home,"dockAutoHidden"));
        assertTrue(live.isShown());
        assertTrue(live.performClick());
        assertTrue(root.findFocus() instanceof IptvPanel);
        press(KEYCODE_BACK);
        assertTrue(dock.isShown());
        assertSame(origin,root.findFocus());
        press(KEYCODE_DPAD_UP);
        assertSame(center,root.findFocus());
        press(KEYCODE_DPAD_LEFT);
        assertSame(live,root.findFocus());
        press(KEYCODE_DPAD_RIGHT);
        assertSame(center,root.findFocus());
        press(KEYCODE_DPAD_LEFT);
        press(KEYCODE_DPAD_CENTER);
        assertTrue(root.findFocus() instanceof IptvPanel);
        press(KEYCODE_BACK);
        assertSame(origin,root.findFocus());
        assertTrue(live.requestFocusFromTouch());
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"bindLiveChannels",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(java.util.List.class,java.util.Collections.emptyList()));
        assertEquals(View.GONE,live.getVisibility());
        assertSame(center,root.findFocus());
    }

    @Test public void airMenuUsesLastChannelAndReturnsFocusWithoutLaunchingAnotherActivity() throws Exception {
        home.onBackPressed(); tick();
        View tile=shelf74().getChildAt(2);
        assertTrue(tile.requestFocusFromTouch());
        press(KEYCODE_MENU);
        for(int i=0;i<5;i++) press(KEYCODE_DPAD_DOWN);
        View settings=root.findFocus();
        assertEquals(home.getString(R.string.ui_settings)+" IPTV",settings.getContentDescription());
        press(KEYCODE_DPAD_RIGHT);
        assertSame(settings,root.findFocus());
        var channels=java.util.Arrays.asList(
                new IptvStore.Channel("one","TV 1","https://example.invalid/1.m3u8","","",""),
                new IptvStore.Channel("two","TV 2","https://example.invalid/2.m3u8","","",""));
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"bindLiveChannels",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(java.util.List.class,channels));
        tick();
        assertNull(root.findViewWithTag("iptvPanel"));
        press(KEYCODE_DPAD_RIGHT);
        View menu=root.findFocus();
        assertEquals(home.getString(R.string.iptv_air_menu),menu.getContentDescription());
        assertEquals(settings.getHeight(),menu.getHeight());
        assertEquals(settings.getTop(),menu.getTop());
        assertTrue(menu.getLeft()>=settings.getRight());
        press(KEYCODE_DPAD_DOWN);
        assertTrue(root.findFocus().getContentDescription().toString().startsWith("Затемнение"));
        press(KEYCODE_DPAD_UP);
        assertSame(menu,root.findFocus());
        press(KEYCODE_DPAD_UP);
        assertEquals("Android TV",root.findFocus().getContentDescription());
        press(KEYCODE_DPAD_DOWN);
        assertSame(menu,root.findFocus());
        screenshot("iptv-center");
        press(KEYCODE_DPAD_CENTER);
        IptvPanel first=(IptvPanel)root.findViewWithTag("iptvPanel");
        assertNotNull(first);
        assertNotNull(first.findViewWithTag("iptvAirMenu"));
        screenshot("iptv-air");
        assertEquals("one",first.selection());
        assertEquals(Boolean.FALSE,org.robolectric.util.ReflectionHelpers.getField(first,"full"));
        press(KEYCODE_BACK);
        assertSame(first,root.findFocus());
        screenshot("soft-live");
        View[] channelRows=org.robolectric.util.ReflectionHelpers.getField(first,"rows");
        int previewHeight=org.robolectric.util.ReflectionHelpers.getField(first,"vh");
        assertEquals(2,channelRows.length);
        assertTrue(channelRows[0].getHeight()>0 && channelRows[0].getHeight()<=previewHeight/3);
        assertEquals(channelRows[0].getHeight(),channelRows[1].getHeight());
        press(KEYCODE_DPAD_UP);
        TextView header=org.robolectric.util.ReflectionHelpers.getField(first,"more");
        assertSame(header,root.findFocus());
        assertEquals(home.getString(R.string.iptv_menu_button),header.getText().toString());
        screenshot("soft-live-menu-focus");
        press(KEYCODE_DPAD_CENTER);
        assertNotNull(first.findViewWithTag("iptvAirMenu"));
        press(KEYCODE_BACK);
        assertSame(header,root.findFocus());
        press(KEYCODE_DPAD_DOWN);
        assertSame(first,root.findFocus());
        assertEquals("one",first.selection());
        press(KEYCODE_DPAD_DOWN);
        assertEquals("two",first.selection());
        press(KEYCODE_MENU);
        assertNull(root.findViewWithTag("iptvPanel"));
        for(int i=0;i<5;i++) press(KEYCODE_DPAD_DOWN);
        press(KEYCODE_DPAD_RIGHT);
        assertTrue(root.findFocus().performClick());
        tick();
        IptvPanel second=(IptvPanel)root.findViewWithTag("iptvPanel");
        assertEquals("two",second.selection());
        assertNotNull(second.findViewWithTag("iptvAirMenu"));
        press(KEYCODE_MENU);
        assertNull(root.findViewWithTag("iptvPanel"));
        for(int i=0;i<5;i++) press(KEYCODE_DPAD_DOWN);
        press(KEYCODE_DPAD_RIGHT);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"bindLiveChannels",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(java.util.List.class,java.util.Collections.emptyList()));
        assertEquals(home.getString(R.string.ui_settings)+" IPTV",root.findFocus().getContentDescription());
        home.onNewIntent(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME));
        assertNull(root.findViewWithTag("iptvAirMenu"));
        assertNull(org.robolectric.util.ReflectionHelpers.getField(home,"controls"));
        assertNull(shadowOf(home).getNextStartedActivity());
    }

    @Test public void videoClockDelaysOnlyTheOverlappingTickAndNeverReplaysAnOldValue() {
        DockClock clock=new DockClock(home);
        root.addView(clock);
        clock.setText("19:59");
        clock.moving();
        clock.setText("20:00");
        assertEquals("19:59",clock.getText().toString());
        frames(6);
        clock.moving();
        clock.setText("21:00");
        frames(7);
        assertEquals("21:00",clock.getText().toString());
        clock.moving();
        clock.setText("21:01");
        root.removeView(clock);
        clock.setText("22:01");
        frames(14);
        assertEquals("22:01",clock.getText().toString());
    }

    @Test public void centerExitOnlyAnimatesCardAndReopenCancelsExit() {
        enableAnimations();
        home.onBackPressed(); frames(24);
        View tile=shelf74().getChildAt(2);
        assertTrue(tile.requestFocus());
        press(KEYCODE_MENU); frames(16);
        HomeControls center=org.robolectric.util.ReflectionHelpers.getField(home,"controls");
        View card=center.getChildAt(0);
        assertTrue(card.getWidth()>0 && card.getWidth()<root.getWidth());
        TvMotion panels=org.robolectric.util.ReflectionHelpers.getField(home,"panels");
        home.closeControls();
        assertNull(center.getParent());
        assertSame(card,org.robolectric.util.ReflectionHelpers.getField(panels,"leaving"));
        frames(1);
        assertEquals(View.LAYER_TYPE_NONE,card.getLayerType());
        assertEquals("Центр управления",root.findFocus().getContentDescription());
        press(KEYCODE_MENU);
        assertNull(org.robolectric.util.ReflectionHelpers.getField(panels,"leaving"));
        assertEquals(View.LAYER_TYPE_NONE,card.getLayerType());
        frames(20);
        assertEquals("Все настройки Кассатка-ТВ",root.findFocus().getContentDescription());
        press(4); press(20);
        assertSame(tile,root.findFocus());
        frames(20);
        assertNull(org.robolectric.util.ReflectionHelpers.getField(panels,"leaving"));
        assertEquals(View.LAYER_TYPE_NONE,card.getLayerType());
    }

    private View returnFromTile() {
        enableAnimations();
        home.onBackPressed(); frames(24);
        View tile=shelf74().getChildAt(2);
        assertTrue(tile.requestFocus());
        org.robolectric.util.ReflectionHelpers.setField(home,"launchedTile",true);
        controller.windowFocusChanged(false).pause().stop();
        assertSame(tile,org.robolectric.util.ReflectionHelpers.getField(home,"lastDockFocus"));
        controller.restart().start().resume();
        assertSame(tile,root.findFocus());
        assertEquals(Boolean.TRUE,org.robolectric.util.ReflectionHelpers.getField(home,"deferStatus"));
        return tile;
    }

    @Test public void shadedPosterRestoresGradientForLiveFramesAndStaticWallpaper() {
        View scrim=org.robolectric.util.ReflectionHelpers.getField(home,"scrim");
        org.robolectric.util.ReflectionHelpers.setField(home,"shadedPoster",true);
        for (boolean visible : new boolean[]{true,false,true}) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"setPosterVisible",
                    org.robolectric.util.ReflectionHelpers.ClassParameter.from(boolean.class,visible));
            assertEquals(visible?View.VISIBLE:View.INVISIBLE,wallpaper.getVisibility());
            assertEquals(visible?View.INVISIBLE:View.VISIBLE,scrim.getVisibility());
        }
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"showWallpaper",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(int.class,3));
        assertEquals(View.VISIBLE,scrim.getVisibility());
    }

    @Test public void suspendedPreviewCannotReappearOnReturn() {
        ResumeShelf shelf=org.robolectric.util.ReflectionHelpers.getField(home,"resumeShelf");
        HomeTile tile=(HomeTile)shelf74().getChildAt(1);
        View preview=new View(home);
        shelf.addView(preview);
        org.robolectric.util.ReflectionHelpers.setField(shelf,"owner",tile);
        shelf.suspendPreview();
        assertSame(shelf,preview.getParent());
        assertEquals(View.INVISIBLE,preview.getVisibility());
        assertTrue(shelf.clearPreview(false));
        assertNull(preview.getParent());
        assertFalse(shelf.clearPreview(false));
    }

    @Test public void returnFromTileDefersQueriesUntilAnimationEnds() {
        View tile=returnFromTile();
        controller.windowFocusChanged(true);
        frames(28);
        assertEquals(Boolean.FALSE,org.robolectric.util.ReflectionHelpers.getField(home,"deferStatus"));
        assertEquals(0f,chrome.getTranslationY(),.001f);
        View dock=org.robolectric.util.ReflectionHelpers.getField(home,"homeDock");
        assertEquals(0f,dock.getTranslationY(),.001f);
        assertSame(tile,root.findFocus());
    }

    @Test public void remoteHomeStartsAtCommitEvenBeforeFocus() {
        enableAnimations();
        View dock=new View(home);
        root.addView(dock);
        TvMotion.ReturnFrame frame=new TvMotion.ReturnFrame();
        frame.start(dock,true);
        frame.windowFocus(false);
        org.robolectric.util.ReflectionHelpers.setField(frame,"commit",true);
        frame.run();
        assertTrue(frame.remainingMs()>0);
        frames(24);
        assertEquals(0f,dock.getTranslationY(),.001f);
        frame.windowFocus(true);
        assertEquals(0,frame.remainingMs());
    }

    @Test public void committedShelfAcceptsFocusBeforeNextTick() {
        enableAnimations();
        View dock=new View(home);
        root.addView(dock);
        TvMotion.ReturnFrame frame=new TvMotion.ReturnFrame();
        frame.start(dock,false);
        frame.windowFocus(false);
        org.robolectric.util.ReflectionHelpers.setField(frame,"commit",true);
        assertTrue("initial shelf offset",dock.getTranslationY()>0);
        frame.run();
        assertEquals(0,frame.remainingMs());
        assertTrue(dock.getTranslationY()>0);
        frame.windowFocus(true);
        assertTrue(frame.remainingMs()>0 && frame.remainingMs()<=TvMotion.RETURN_MS);
        frames(32);
        assertEquals(0f,dock.getTranslationY(),.001f);
    }

    @Test public void missingWindowFocusCannotLeaveAnOffsetOrReplay() {
        enableAnimations();
        View dock=new View(home);
        root.addView(dock);
        TvMotion.ReturnFrame frame=new TvMotion.ReturnFrame();
        frame.start(dock,false);
        frame.windowFocus(false);
        frame.run();
        frames(3);
        assertTrue(frame.remainingMs()>0);
        frames(20);
        assertEquals(0f,dock.getTranslationY(),.001f);
        frame.windowFocus(true);
        frame.run();
        assertEquals(0,frame.remainingMs());
    }

    @Test public void stoppedWindowIgnoresLateFrameCommit() {
        returnFromTile();
        View dock=org.robolectric.util.ReflectionHelpers.getField(home,"homeDock");
        TvMotion.ReturnFrame old=org.robolectric.util.ReflectionHelpers.getField(home,"returnFrame");
        assertEquals(1f,dock.getAlpha(),.001f);
        controller.pause().stop();
        assertEquals(0f,dock.getTranslationY(),.001f);
        dock.setTranslationY(19f);
        old.run();
        frames(30);
        assertEquals(19f,dock.getTranslationY(),.001f);
    }

    @Test @Config(sdk=28) public void firstKeyDuringSurfaceRestoreStillMovesFocus() {
        View tile=returnFromTile();
        View dock=org.robolectric.util.ReflectionHelpers.getField(home,"homeDock");
        press(KEYCODE_DPAD_LEFT);
        assertNotSame(tile,root.findFocus());
        assertNull(org.robolectric.util.ReflectionHelpers.getField(home,"returnFrame"));
        assertEquals(0f,dock.getTranslationY(),.001f);
        View next=root.findFocus();
        frames(30);
        assertSame(next,root.findFocus());
    }

    @Test public void returnFromTileUpBindsShelfImmediately() {
        returnFromTile();
        home.dispatchKeyEvent(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_UP));
        assertEquals(Boolean.FALSE,org.robolectric.util.ReflectionHelpers.getField(home,"deferStatus"));
        home.dispatchKeyEvent(new KeyEvent(ACTION_UP,KEYCODE_DPAD_UP));
    }

    @Test public void centerSettingsReturnAndReopen() {
        home.onBackPressed(); tick();
        View tile=shelf74().getChildAt(2);
        assertTrue(tile.requestFocus());
        press(KEYCODE_MENU);
        View trigger=root.findFocus();
        assertEquals("Все настройки Кассатка-ТВ",trigger.getContentDescription());
        for(int i=0;i<2;i++){
            press(23);tick();
            SettingsPanel panel=org.robolectric.util.ReflectionHelpers.getField(home,"settingsPanel");
            assertNotNull(panel);
            assertFalse(trigger.isShown());
            if(i==0){
                shadowOf(Looper.getMainLooper()).idleFor(SettingsMorph.OPEN_MS+60,TimeUnit.MILLISECONDS);
                assertEquals(1f,panel.motionCard().getScaleX(),.001f);
                press(23);press(4);
                assertTrue(panel.motionCard().isShown());
            }
            press(4);
            assertSame(trigger,root.findFocus());
            assertTrue(trigger.isShown());
        }
        press(4);press(20);
        assertSame(tile,root.findFocus());
    }

    @Test public void centerFocusHasSpaceAndSettingsMotionNeverReverses() {
        enableAnimations();
        home.onBackPressed(); frames(16);
        press(KEYCODE_MENU); frames(16);
        View gear=root.findFocus();
        for(int i=0;i<7;i++) {
            ViewGroup row=(ViewGroup)root.findFocus();
            if (i==5) assertEquals(home.getString(R.string.ui_settings)+" IPTV",row.getContentDescription().toString());
            ViewGroup holder=row.getChildAt(0) instanceof ViewGroup?(ViewGroup)row.getChildAt(0):row;
            View icon=holder.getChildAt(0);
            assertEquals(1.055f,icon.getScaleX(),.01f);
            assertEquals(SoftLight.PAPER,((android.graphics.drawable.GradientDrawable)row.getBackground()).getColor().getDefaultColor());
            assertFalse(holder.getClipChildren());
            assertFalse(row.getClipToPadding());
            if(i<6) { press(20); frames(12); }
        }
        press(20);
        assertTrue(root.findFocus().getContentDescription().toString().startsWith("Затемнение"));
        for(int i=0;i<6;i++) press(19);
        assertSame(gear,root.findFocus());
        press(23);
        SettingsPanel panel=org.robolectric.util.ReflectionHelpers.getField(home,"settingsPanel");
        View card=panel.motionCard();
        float height=0f;
        for(int i=0;i<36;i++) {
            frames(1);
            assertTrue(card.getScaleY()>=height && card.getScaleY()<=1f);
            height=card.getScaleY();
        }
        assertEquals(1f,height,.001f);
        press(4);
        for(int i=0;i<36;i++) {
            frames(1);
            assertTrue(card.getScaleY()<=height);
            height=card.getScaleY();
        }
        assertTrue(height<.2f);
        assertSame(gear,root.findFocus());
    }

    @Test public void preloadUsesVisiblePackagesAndDoesNotNeedAttachedTiles() throws Exception {
        CatalogPreferences visibility=new CatalogPreferences(prefs);
        visibility.setHidden(pkg(2),true);
        AppIconLoader loader=new AppIconLoader(context);
        try {
            loader.preloadCatalog(visibility,CatalogIndex.read(context));
            java.util.concurrent.ExecutorService worker=org.robolectric.util.ReflectionHelpers.getField(loader,"worker");
            worker.submit(()->{}).get(10,TimeUnit.SECONDS);
            android.util.LruCache<String,?> cache=org.robolectric.util.ReflectionHelpers.getField(loader,"catalog");
            assertTrue(cache.size()>0 && cache.size()<=11);
            for (String key : cache.snapshot().keySet()) assertFalse(key.startsWith(pkg(2)+":"));
            for (ResolveInfo item : MainActivity.installedApps(context)) {
                if (!cache.snapshot().containsKey(AppIconLoader.catalogKey(item.activityInfo))) continue;
                CatalogTile tile=new CatalogTile(home,item.activityInfo,"App",loader);
                assertEquals(1,((ViewGroup)tile.getChildAt(1)).getChildCount());
                return;
            }
            fail("No matching cached artwork");
        } finally {
            loader.close();
        }
    }

    @Test public void warmCatalogBindsBeforeLayoutAndInvalidatesChangedPackage() throws Exception {
        ActivityInfo activity=context.getPackageManager().getPackageInfo(pkg(2),PackageManager.GET_ACTIVITIES).activities[0];
        ApplicationInfo copy=new ApplicationInfo(activity.applicationInfo);
        activity.applicationInfo=copy;
        copy.sourceDir="/data/app/version1/base.apk";
        AppIconLoader loader=org.robolectric.util.ReflectionHelpers.getField(home,"iconLoader");
        CatalogTile first=new CatalogTile(home,activity,names[2],loader);
        java.util.concurrent.ExecutorService worker=org.robolectric.util.ReflectionHelpers.getField(loader,"worker");
        worker.submit(()->{}).get(10,TimeUnit.SECONDS);
        tick();
        assertTrue(((ViewGroup)first.getChildAt(1)).getChildAt(0) instanceof ImageView);
        CatalogTile warm=new CatalogTile(home,activity,names[2],loader);
        assertTrue(((ViewGroup)warm.getChildAt(1)).getChildAt(0) instanceof ImageView);
        copy.sourceDir="/data/app/version2/base.apk";
        CatalogTile replaced=new CatalogTile(home,activity,names[2],loader);
        assertEquals(0,((ViewGroup)replaced.getChildAt(1)).getChildCount());
    }

    @Test public void retainedCatalogReleasesLayerOnBackAndReopen() {
        enableAnimations();
        View panel=org.robolectric.util.ReflectionHelpers.getField(home,"appsPanel");
        panel.setLayerType(View.LAYER_TYPE_HARDWARE,null);
        frames(30);
        press(4);
        assertEquals(-1,root.indexOfChild(panel));
        assertFalse(panel.hasFocus());
        assertSame(org.robolectric.util.ReflectionHelpers.getField(home,"appsAction"),root.findFocus());
        press(KEYCODE_DPAD_CENTER);
        frames(30);
        assertEquals(View.LAYER_TYPE_NONE,panel.getLayerType());
        View reopened=org.robolectric.util.ReflectionHelpers.getField(home,"appsPanel");
        assertNotSame(panel,reopened);
        assertTrue(reopened.hasFocus());
        reopened.setLayerType(View.LAYER_TYPE_HARDWARE,null);
        press(4);
        frames(30);
        assertEquals(View.LAYER_TYPE_NONE,reopened.getLayerType());
    }

    @Test public void preparedCatalogNeverStealsFocusAndReopensAtStart() {
        enableAnimations();
        press(KEYCODE_BACK);
        frames(30);
        home.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW);
        assertNull(org.robolectric.util.ReflectionHelpers.getField(home,"preparedCatalog"));
        View shortcut=org.robolectric.util.ReflectionHelpers.getField(home,"appsAction");
        assertTrue(shortcut.requestFocusFromTouch());
        int count=root.getChildCount();
        shadowOf(Looper.getMainLooper()).idleFor(600,TimeUnit.MILLISECONDS);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"prepareCatalog");
        awaitCatalog();
        Object menu=org.robolectric.util.ReflectionHelpers.getField(home,"preparedCatalog");
        assertNotNull(menu);
        View panel=org.robolectric.util.ReflectionHelpers.getField(menu,"panel");
        assertTrue(panel.getMeasuredWidth()>0);
        assertNull(panel.getParent());
        assertEquals(count,root.getChildCount());
        assertSame(shortcut,root.findFocus());
        press(KEYCODE_DPAD_CENTER);
        frames(30);
        assertSame(panel,org.robolectric.util.ReflectionHelpers.getField(home,"appsPanel"));
        scroll=org.robolectric.util.ReflectionHelpers.getField(menu,"scroll");
        grid=scroll.grid;
        at(0);
        for (int i=0;i<4;i++) press(KEYCODE_DPAD_DOWN);
        assertTrue(scroll.getScrollY()>0);
        press(KEYCODE_BACK);
        frames(30);
        press(KEYCODE_DPAD_CENTER);
        frames(30);
        assertSame(panel,org.robolectric.util.ReflectionHelpers.getField(home,"appsPanel"));
        at(0);
        assertEquals(0,scroll.getScrollY());
        assertEquals(1f,panel.getScaleX(),.001f);
        press(KEYCODE_BACK);
        frames(30);
        assertSame(shortcut,root.findFocus());
        home.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN);
        assertNull(org.robolectric.util.ReflectionHelpers.getField(home,"preparedCatalog"));
    }

    @Test public void downOpenerRepeatsAndReleaseDoNotDiscardThePageButNavigationDoes() {
        enableAnimations();
        press(KEYCODE_BACK); frames(30);
        home.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW);
        assertTrue(shelf74().getChildAt(1).requestFocusFromTouch());
        shadowOf(Looper.getMainLooper()).idleFor(600,TimeUnit.MILLISECONDS);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"prepareCatalog");
        awaitCatalog();
        Object menu=org.robolectric.util.ReflectionHelpers.getField(home,"preparedCatalog");
        assertNotNull(menu);
        scroll=org.robolectric.util.ReflectionHelpers.getField(menu,"scroll");
        grid=scroll.grid;
        scroll.setPage(Bitmap.createBitmap(grid.getWidth(),scroll.getHeight(),Bitmap.Config.ARGB_8888));
        home.dispatchKeyEvent(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_DOWN));
        frames(5);
        assertSame(menu,org.robolectric.util.ReflectionHelpers.getField(home,"catalogVisibility"));
        assertEquals(Boolean.TRUE,org.robolectric.util.ReflectionHelpers.getField(scroll,"opening"));
        home.dispatchKeyEvent(new KeyEvent(0,0,ACTION_DOWN,KEYCODE_DPAD_DOWN,1));
        home.dispatchKeyEvent(new KeyEvent(ACTION_UP,KEYCODE_DPAD_DOWN));
        assertEquals(Boolean.TRUE,org.robolectric.util.ReflectionHelpers.getField(scroll,"opening"));
        at(0);
        press(KEYCODE_DPAD_RIGHT);
        assertEquals(Boolean.FALSE,org.robolectric.util.ReflectionHelpers.getField(scroll,"opening"));
        at(1);
    }

    @Test public void largeCatalogAndLowMemoryDevicesFallBackToInteractiveGrid() {
        press(KEYCODE_BACK); frames(30);
        home.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW);
        CatalogIndex index=org.robolectric.util.ReflectionHelpers.getField(home,"catalogIndex");
        var entries=index.entries();
        assertNotNull(entries);
        var manager=shadowOf(home.getSystemService(android.app.ActivityManager.class));
        manager.setIsLowRamDevice(false);
        // The size gate only needs metadata, no package installation.
        org.robolectric.util.ReflectionHelpers.setField(index,"current",
                java.util.Collections.nCopies(64,entries.get(0)));
        assertEquals(Boolean.TRUE,org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"canKeepCatalog"));
        org.robolectric.util.ReflectionHelpers.setField(index,"current",
                java.util.Collections.nCopies(65,entries.get(0)));
        assertEquals(Boolean.FALSE,org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"canKeepCatalog"));
        org.robolectric.util.ReflectionHelpers.setField(index,"current",entries);
        manager.setIsLowRamDevice(true);
        try {
            assertEquals(Boolean.FALSE,org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"canKeepCatalog"));
            assertTrue(shelf74().getChildAt(0).requestFocusFromTouch());
            press(KEYCODE_DPAD_DOWN);
            Object menu=org.robolectric.util.ReflectionHelpers.getField(home,"catalogVisibility");
            scroll=org.robolectric.util.ReflectionHelpers.getField(menu,"scroll");
            grid=scroll.grid;
            at(0);
            press(KEYCODE_DPAD_RIGHT);
            at(1);
            press(KEYCODE_BACK);
            assertNull(org.robolectric.util.ReflectionHelpers.getField(home,"preparedCatalog"));
        } finally { manager.setIsLowRamDevice(false); }
    }

    @Test public void openingPageReleasesOnInputAndMembershipChanges() {
        enableAnimations();
        Bitmap sample=Bitmap.createBitmap(20,20,Bitmap.Config.ARGB_8888);
        scroll.setPage(sample);
        assertTrue(scroll.beginOpening());
        press(KEYCODE_DPAD_RIGHT);
        assertEquals(Boolean.FALSE,org.robolectric.util.ReflectionHelpers.getField(scroll,"opening"));
        at(1);
        assertTrue(scroll.beginOpening());
        home.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW);
        assertFalse(scroll.beginOpening());
        scroll.setPage(sample);
        assertTrue(scroll.beginOpening());
        scroll.addTile(CatalogTile.settings(home));
        assertFalse(scroll.beginOpening());
    }

    @Test @Config(sdk=28) public void xiaomiCatalogFocusIsStableDuringZoomAndCanBeInterrupted() {
        org.robolectric.shadows.ShadowBuild.setModel("MiTV-MSSP1");
        enableAnimations();
        press(KEYCODE_BACK); frames(30);
        View shortcut=org.robolectric.util.ReflectionHelpers.getField(home,"appsAction");
        assertTrue(shortcut.requestFocusFromTouch());
        press(KEYCODE_DPAD_CENTER); frames(3);
        View panel=org.robolectric.util.ReflectionHelpers.getField(home,"appsPanel");
        assertEquals(1.022f,panel.findFocus().getScaleX(),.001f);
        View dock=org.robolectric.util.ReflectionHelpers.getField(home,"homeDock");
        View status=org.robolectric.util.ReflectionHelpers.getField(home,"homeStatus");
        assertEquals(1f,dock.getAlpha(),.001f);
        assertEquals(1f,status.getAlpha(),.001f);
        frames(9);
        assertEquals(1.022f,panel.findFocus().getScaleX(),.001f);
        assertTrue(panel.getAlpha()>0f && panel.getAlpha()<1f);
        assertTrue(panel.getScaleX()<1f);
        press(KEYCODE_BACK); frames(30);
        assertSame(shortcut,root.findFocus());
        press(KEYCODE_DPAD_CENTER); frames(3);
        press(KEYCODE_BACK); frames(30);
        assertSame(shortcut,root.findFocus());
        assertEquals(0f,dock.getTranslationY(),.001f);
        assertEquals(0f,status.getTranslationY(),.001f);
        assertTrue(chrome.isShown());
        assertNull(org.robolectric.util.ReflectionHelpers.getField(home,"appsPanel"));
    }

    @Test public void catalogFoldsToBottomShortcutAndRapidReopenKeepsFocus() {
        enableAnimations();
        home.onBackPressed(); frames(26);
        View shortcut=org.robolectric.util.ReflectionHelpers.getField(home,"appsAction");
        assertTrue(shortcut.requestFocusFromTouch());
        press(23); frames(2);
        View panel=org.robolectric.util.ReflectionHelpers.getField(home,"appsPanel");
        assertNotNull(panel);
        assertEquals(root.getWidth()/2f,panel.getPivotX(),3f);
        assertTrue(panel.getPivotY()>root.getHeight()*.75f);
        assertTrue(panel.getScaleX()<1f);
        press(4); press(23); frames(30);
        View reopened=org.robolectric.util.ReflectionHelpers.getField(home,"appsPanel");
        assertNotSame(panel,reopened);
        assertTrue(reopened.hasFocus());
        assertTrue((boolean)org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"holdBackdrop"));
        assertEquals(1f,reopened.getScaleX(),.001f);
        assertFalse(panel.isAttachedToWindow());
        press(4);
        assertTrue((boolean)org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"holdBackdrop"));
        frames(30);
        assertFalse((boolean)org.robolectric.util.ReflectionHelpers.callInstanceMethod(home,"holdBackdrop"));
        assertSame(shortcut,root.findFocus());
    }

    @Test public void languageListClosesInsideSettingsAndRestoresFocus() {
        enableAnimations();
        home.onBackPressed(); frames(26);
        openQuickSettings(); frames(35);
        SettingsPanel panel=org.robolectric.util.ReflectionHelpers.getField(home,"settingsPanel");
        View source=root.findFocus();
        panel.chooseLanguage(); frames(20);
        MenuScrollView languages=org.robolectric.util.ReflectionHelpers.getField(panel,"languages");
        assertTrue(languages.hasFocus());
        press(4); frames(22);
        assertFalse(languages.isAttachedToWindow());
        assertSame(source,root.findFocus());
    }

    @Test public void settingsMotionRetargetsAndReturnsToCaller() {
        enableAnimations();
        home.onBackPressed();frames(18);
        openQuickSettings();frames(34);
        SettingsPanel panel=org.robolectric.util.ReflectionHelpers.getField(home,"settingsPanel");
        SettingsList rows=org.robolectric.util.ReflectionHelpers.getField(panel,"options");
        ScrollView scroll=(ScrollView)rows.getParent();
        android.animation.ValueAnimator slide=org.robolectric.util.ReflectionHelpers.getField(rows,"slide");
        View first=rows.getChildAt(0);
        assertSame(first,root.findFocus());
        press(20);frames(3);
        assertSame(rows.getChildAt(1),root.findFocus());
        assertTrue(slide.isStarted());
        press(20);press(19);press(19);frames(15);
        assertSame(first,root.findFocus());
        assertFalse(slide.isStarted());
        press(23);frames(3);
        // The prepared page can replace the root scroller on entry.
        rows=org.robolectric.util.ReflectionHelpers.getField(panel,"options");
        scroll=(ScrollView)rows.getParent();
        assertTrue(scroll.isShown());
        assertSame(rows.getChildAt(0),root.findFocus());
        assertTrue(scroll.getTranslationX()>0f);
        assertFalse(slide.isStarted());
        press(4);frames(3);
        assertTrue(scroll.getTranslationX()<0f);
        assertSame(rows.getChildAt(0),root.findFocus());
        frames(20);
        assertEquals(1f,scroll.getAlpha(),.001f);
        assertEquals(0f,scroll.getTranslationX(),.001f);
        press(4);frames(35);
        assertFalse(rows.isAttachedToWindow());
        assertEquals("Все настройки Кассатка-ТВ",root.findFocus().getContentDescription());
    }

    @Test public void centerOpensIptvSettingsWithoutFavoritesAndBackRestoresItsShortcut() {
        home.onBackPressed(); tick();
        View origin=root.findFocus();
        press(KEYCODE_DPAD_UP);
        View trigger=root.findFocus();
        press(KEYCODE_DPAD_CENTER);
        assertEquals("Все настройки Кассатка-ТВ",root.findFocus().getContentDescription());
        for(int i=0;i<5;i++) press(KEYCODE_DPAD_DOWN);
        assertEquals(home.getString(R.string.ui_settings)+" IPTV",root.findFocus().getContentDescription());
        press(KEYCODE_DPAD_CENTER);
        assertEquals(IptvSettingsActivity.class.getName(),
                shadowOf(home).getNextStartedActivity().getComponent().getClassName());
        assertEquals(View.INVISIBLE,chrome.getVisibility());
        controller.pause().resume();
        tick();
        assertEquals(View.VISIBLE,chrome.getVisibility());
        assertEquals(home.getString(R.string.ui_settings)+" IPTV",root.findFocus().getContentDescription());
        press(KEYCODE_DPAD_DOWN);
        assertTrue(root.findFocus().getContentDescription().toString().startsWith("Затемнение"));
        press(KEYCODE_DPAD_UP);
        assertEquals(home.getString(R.string.ui_settings)+" IPTV",root.findFocus().getContentDescription());
        for(int i=0;i<5;i++) press(KEYCODE_DPAD_UP);
        assertEquals("Все настройки Кассатка-ТВ",root.findFocus().getContentDescription());
        press(KEYCODE_DPAD_DOWN);
        assertEquals("Wi-Fi",root.findFocus().getContentDescription());
        press(KEYCODE_BACK);
        assertSame(trigger,root.findFocus());
        press(KEYCODE_DPAD_DOWN);
        assertSame(origin,root.findFocus());
        assertNull(shadowOf(home).getNextStartedActivity());
    }

    @Test public void explicitHomeAfterIptvSettingsDoesNotReopenControlCenter() {
        home.onBackPressed(); tick();
        press(KEYCODE_MENU);
        for(int i=0;i<5;i++) press(KEYCODE_DPAD_DOWN);
        press(KEYCODE_DPAD_CENTER);
        assertEquals(IptvSettingsActivity.class.getName(),
                shadowOf(home).getNextStartedActivity().getComponent().getClassName());
        controller.pause();
        home.onNewIntent(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME));
        controller.resume();
        tick();
        assertNull(org.robolectric.util.ReflectionHelpers.getField(home,"controls"));
        press(KEYCODE_MENU);
        assertEquals("Все настройки Кассатка-ТВ",root.findFocus().getContentDescription());
    }

    private static final class TestTimers extends ContentProvider {
        int calls;
        long deadline;
        @Override public android.os.Bundle call(String method,String arg,android.os.Bundle data){
            assertEquals("state",method);
            assertNull(data);
            calls++;
            android.os.Bundle result=new android.os.Bundle();
            result.putLong("sleep_at",deadline);
            return result;
        }
        @Override public boolean onCreate(){return true;}
        @Override public String getType(android.net.Uri uri){throw new AssertionError();}
        @Override public android.database.Cursor query(android.net.Uri uri,String[] a,String b,String[] c,String d){throw new AssertionError();}
        @Override public int delete(android.net.Uri uri,String where,String[] args){throw new AssertionError();}
        @Override public int update(android.net.Uri uri,ContentValues values,String where,String[] args){throw new AssertionError();}
        @Override public android.net.Uri insert(android.net.Uri uri,ContentValues values){throw new AssertionError();}
    }

    private HomeControls openQuickPanel() throws Exception {
        home.onBackPressed();
        tick();tick();tick();
        wallpaper.setImageResource(R.drawable.nature_1);
        prefs.edit().putInt(WallpaperOptions.DIM,30).commit();
        press(KEYCODE_MENU);
        tick();tick();tick();tick();
        HomeControls panel=org.robolectric.util.ReflectionHelpers.getField(home,"controls");
        assertTrue(panel.getChildAt(0).getBottom()<=root.getHeight());
        assertTrue(shelf74().getChildAt(3).getAlpha()>0);
        java.util.concurrent.FutureTask<?> task=org.robolectric.util.ReflectionHelpers.getField(panel,"details");
        if(task!=null)task.get(10,TimeUnit.SECONDS);
        tick();
        assertSame(panel.settingsButton(),root.findFocus());
        return panel;
    }

    private void longSceneNames(HomeControls panel) {
        TextView[] values=org.robolectric.util.ReflectionHelpers.getField(panel,"values");
        int wall=org.robolectric.util.ReflectionHelpers.getStaticField(HomeControls.class,"WALL");
        int scenes=org.robolectric.util.ReflectionHelpers.getStaticField(HomeControls.class,"SCENES");
        values[wall].setText("Утро над горным озером");
        values[scenes].setText("Северное сияние над фьордом");
    }

    private void checkQuickNames(HomeControls panel) {
        TextView[] values=org.robolectric.util.ReflectionHelpers.getField(panel,"values");
        for(String key:new String[]{"WALL","SCENES"}) {
            int id=org.robolectric.util.ReflectionHelpers.getStaticField(HomeControls.class,key);
            android.text.Layout layout=values[id].getLayout();
            assertEquals(2,layout.getLineCount());
            assertEquals(0,layout.getEllipsisCount(1));
            assertTrue(layout.getHeight()<=values[id].getHeight());
        }
    }

    @Test public void quickPanelScreens() throws Exception {
        HomeControls panel=openQuickPanel();
        panel.liveAvailable(true);
        tick();
        screenshot("center-open");
        press(KEYCODE_DPAD_UP);
        screenshot("center-close");
        press(KEYCODE_DPAD_DOWN);
        press(KEYCODE_DPAD_DOWN);
        press(KEYCODE_DPAD_RIGHT);
        screenshot("center-bluetooth");
        long now=System.currentTimeMillis();
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(panel,"showStatus",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(int.class,android.bluetooth.BluetoothAdapter.STATE_ON),
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(long.class,now+25*60000),
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(long.class,now));
        press(KEYCODE_DPAD_DOWN);
        assertEquals("Таймер сна",root.findFocus().getContentDescription());
        screenshot("center-active");
        press(KEYCODE_DPAD_UP);
        longSceneNames(panel);
        press(KEYCODE_DPAD_DOWN);
        press(KEYCODE_DPAD_DOWN);
        screenshot("center-scenes");
        checkQuickNames(panel);
        press(KEYCODE_DPAD_DOWN);
        press(KEYCODE_DPAD_DOWN);
        assertEquals("Меню эфира",root.findFocus().getContentDescription());
        screenshot("center-air");
        panel.liveAvailable(false);
        assertEquals(home.getString(R.string.ui_settings)+" IPTV",root.findFocus().getContentDescription());
        press(KEYCODE_DPAD_DOWN);
        press(KEYCODE_DPAD_RIGHT);
        assertEquals(40,WallpaperOptions.read(prefs,WallpaperOptions.DIM));
        screenshot("center-dim");
        for(int i=0;i<6;i++)press(KEYCODE_DPAD_RIGHT);
        assertEquals(100,WallpaperOptions.read(prefs,WallpaperOptions.DIM));
        screenshot("center-max");
    }

    @Test @Config(qualifiers="ru-w1280dp-h720dp-land-mdpi")
    public void quickPanelCompact() throws Exception {
        HomeControls panel=openQuickPanel();
        longSceneNames(panel);
        press(KEYCODE_DPAD_DOWN);
        tick();
        assertTrue(panel.getChildAt(0).getBottom()<=root.getHeight());
        screenshot("center-720");
        checkQuickNames(panel);
    }

    @Test public void quickPanelReadsTimerOnceAndRestoresNeutralStatus() throws Exception {
        TestTimers timers=new TestTimers();
        ProviderInfo info=new ProviderInfo();
        info.name="TestTimers";
        info.packageName="tv.nature.volume.boot";
        info.authority=info.packageName+".timers";
        info.exported=true;
        shadowOf(context.getPackageManager()).addOrUpdateProvider(info);
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(info.authority,timers);
        timers.deadline=System.currentTimeMillis()+55_000;
        HomeControls panel=openQuickPanel();
        TextView[] values=org.robolectric.util.ReflectionHelpers.getField(panel,"values");
        int sleep=org.robolectric.util.ReflectionHelpers.getStaticField(HomeControls.class,"SLEEP");
        assertEquals(1,timers.calls);
        assertEquals("1 мин",values[sleep].getText().toString());
        assertTrue(values[sleep].isActivated());
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(panel,"updateSleep",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(long.class,timers.deadline));
        assertEquals("Настроить",values[sleep].getText().toString());
        assertFalse(values[sleep].isActivated());
        assertEquals(1,timers.calls);
    }

    @Test public void quickPanelUnavailableActionRetainsFocus() throws Exception {
        HomeControls panel=openQuickPanel();
        press(KEYCODE_DPAD_DOWN);
        press(KEYCODE_DPAD_RIGHT);
        View bt=root.findFocus();
        TextView[] values=org.robolectric.util.ReflectionHelpers.getField(panel,"values");
        int index=org.robolectric.util.ReflectionHelpers.getStaticField(HomeControls.class,"BT");
        long now=System.currentTimeMillis();
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(panel,"showStatus",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(int.class,android.bluetooth.BluetoothAdapter.STATE_OFF),
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(long.class,0L),
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(long.class,now));
        assertEquals("Выкл",values[index].getText().toString());
        screenshot("center-off");
        shadowOf(context).checkActivities(true);
        try {
            press(KEYCODE_DPAD_CENTER);
        } finally {
            shadowOf(context).checkActivities(false);
        }
        assertSame(bt,root.findFocus());
        assertTrue(bt.isEnabled());
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(panel,"showStatus",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(int.class,android.bluetooth.BluetoothAdapter.STATE_ON),
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(long.class,0L),
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(long.class,now));
        assertEquals("недоступно",bt.getStateDescription().toString());
        assertEquals("недоступно",values[index].getText().toString());
        assertEquals(SoftLight.ERROR_INK,values[index].getCurrentTextColor());
        screenshot("center-unavailable");
        press(KEYCODE_DPAD_LEFT);
        assertEquals(SoftLight.ERROR,values[index].getCurrentTextColor());
        press(KEYCODE_MENU);
        tick();tick();tick();
        press(KEYCODE_MENU);
        HomeControls reopened=org.robolectric.util.ReflectionHelpers.getField(home,"controls");
        TextView[] current=org.robolectric.util.ReflectionHelpers.getField(reopened,"values");
        assertFalse("недоступно".contentEquals(current[index].getText()));
    }

    @Test public void centerAdjustmentsAndBack() {
        home.onBackPressed(); tick();
        View tile=shelf74().getChildAt(2);
        assertTrue(tile.requestFocus());
        prefs.edit().putInt(WallpaperOptions.DIM,30).commit();
        press(KEYCODE_MENU);
        assertEquals("Все настройки Кассатка-ТВ",root.findFocus().getContentDescription());
        press(20);
        assertEquals("Wi-Fi",root.findFocus().getContentDescription());
        press(22);assertEquals("Bluetooth",root.findFocus().getContentDescription());
        press(19);assertEquals("Все настройки Кассатка-ТВ",root.findFocus().getContentDescription());
        press(19);assertEquals("Закрыть",root.findFocus().getContentDescription());
        press(20);press(20);assertEquals("Bluetooth",root.findFocus().getContentDescription());
        press(20);assertEquals("Таймер сна",root.findFocus().getContentDescription());
        press(20);assertEquals("Заставки",root.findFocus().getContentDescription());
        press(20);assertEquals("Android TV",root.findFocus().getContentDescription());
        press(20);
        assertEquals(home.getString(R.string.ui_settings)+" IPTV",root.findFocus().getContentDescription());
        android.media.AudioManager audio=home.getSystemService(android.media.AudioManager.class);
        int music=android.media.AudioManager.STREAM_MUSIC;
        audio.setStreamVolume(music,3,0);
        shadowOf(Looper.getMainLooper()).idleFor(2100,TimeUnit.MILLISECONDS);
        press(22);assertEquals(3,audio.getStreamVolume(music));
        press(21);assertEquals(3,audio.getStreamVolume(music));
        press(19);assertEquals("Android TV",root.findFocus().getContentDescription());
        press(20);assertEquals(home.getString(R.string.ui_settings)+" IPTV",root.findFocus().getContentDescription());
        press(20);press(22);
        assertEquals(40,WallpaperOptions.read(prefs,WallpaperOptions.DIM));
        press(4);assertEquals("Центр управления",root.findFocus().getContentDescription());
        press(KEYCODE_MENU);
        for(int i=0;i<6;i++) press(20);
        assertEquals("Затемнение обоев, 40%",root.findFocus().getContentDescription());
        press(21);assertEquals(30,WallpaperOptions.read(prefs,WallpaperOptions.DIM));
        press(KEYCODE_MENU);press(20);
        assertSame(tile,root.findFocus());
    }

    @Config(qualifiers="ru-w540dp-h864dp-port-237dpi")
    @Test public void portraitControls() throws Exception {
        home.onBackPressed();tick();
        View apps=root.findFocus();
        assertEquals("Все приложения",apps.getContentDescription());
        assertEquals(1,((ViewGroup)apps).getChildCount());
        screenshot("apps-portrait");
        press(19);
        View trigger=root.findFocus();
        assertTrue(trigger.performClick());
        tick();tick();tick();
        HomeControls overlay=org.robolectric.util.ReflectionHelpers.getField(home,"controls");
        View card=overlay.getChildAt(0);
        assertTrue(card.getBottom()<=root.getHeight());
        assertTrue(card.getLeft()>=0);
        screenshot("controls-portrait");
        assertTrue(overlay.performClick());
        tick();
        assertSame(trigger,root.findFocus());
        press(20);assertSame(apps,root.findFocus());
    }

    @Test public void sixVisiblePinsPreserveLongerLists() throws Exception {
        home.onBackPressed();tick();
        controller.pause();
        String nine=favorites+","+pkg(0)+","+pkg(1)+","+pkg(8);
        prefs.edit().putString("favorite_packages",nine).commit();
        controller.resume();tick();
        ViewGroup row=shelf74();
        assertEquals(9,row.getChildCount());
        assertTrue(row.getChildAt(0).requestFocusFromTouch());
        press(KEYCODE_DPAD_LEFT);
        assertSame(row.getChildAt(0),root.findFocus());
        for(int i=1;i<9;i++){
            press(KEYCODE_DPAD_RIGHT);
            assertSame(row.getChildAt(i),root.findFocus());
            int visible=0;
            for(int j=0;j<9;j++) if(row.getChildAt(j).isShown()) visible++;
            assertEquals(6,visible);
        }
        HomeTile last=(HomeTile)row.getChildAt(8);
        assertEquals(row.getLeft()+last.getLeft(),last.reflection.getX(),1f);
        press(KEYCODE_DPAD_RIGHT);
        assertSame(last,root.findFocus());
        press(KEYCODE_DPAD_DOWN);
        assertTrue(root.findFocus() instanceof CatalogTile);
        press(KEYCODE_BACK);
        assertSame(last,root.findFocus());
        for(int i=0;i<3;i++) press(KEYCODE_DPAD_LEFT);
        hold();press(KEYCODE_DPAD_DOWN);press(KEYCODE_DPAD_CENTER);
        for(int i=0;i<3;i++) press(KEYCODE_DPAD_LEFT);
        assertSame(row.getChildAt(2),root.findFocus());
        assertTrue(root.findFocus().isShown());
        press(KEYCODE_BACK);
        assertEquals(nine,prefs.getString("favorite_packages",""));
        assertSame(shelf74().getChildAt(5),root.findFocus());
    }

    @Test public void heldDownOpensCatalogOnceAndKeepsSelection() {
        home.onBackPressed();tick();
        View tile=shelf74().getChildAt(3);
        assertTrue(tile.requestFocusFromTouch());
        home.dispatchKeyEvent(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_DOWN));
        tick();
        View first=root.findFocus();
        assertTrue(first instanceof CatalogTile);
        home.dispatchKeyEvent(new KeyEvent(1,2,ACTION_DOWN,KEYCODE_DPAD_DOWN,1));
        home.dispatchKeyEvent(new KeyEvent(ACTION_UP,KEYCODE_DPAD_DOWN));
        tick();
        assertSame(first,root.findFocus());
        press(KEYCODE_BACK);
        assertSame(tile,root.findFocus());
    }

    @Test public void editedShelfFocus() {
        home.onBackPressed();
        for(int i=0;i<6;i++) press(21);
        for(int i=1;i<6;i++) press(22);
        assertEquals(pkg(7),root.findFocus().getTag());
        press(20);press(19);press(23);
        press(23);press(22);press(4);
        home.onBackPressed();
        tick();
        assertEquals(pkg(7),root.findFocus().getTag());
        assertEquals(favorites,prefs.getString("favorite_packages",""));
    }
    @After public void close(){ if(controller!=null) controller.pause().stop().destroy(); }
    void at(int index){
        assertSame("focus "+index, grid.getChildAt(index),home.getCurrentFocus());
        View tile=grid.getChildAt(index);
        assertTrue("top",tile.getTop()>=scroll.getScrollY());
        assertTrue("bottom "+index,tile.getBottom()<=scroll.getHeight()+scroll.getScrollY());
    }
    @Test public void arrows() throws Exception {
        at(0);
        press(22);press(22);press(22);
        screenshot("catalog");
        assertEquals("Настройки Кассатки",grid.getChildAt(0).getContentDescription());
        for(int i=0;i<grid.getChildCount()-1;i++){
            ViewGroup card=(ViewGroup)grid.getChildAt(i+1);
            ViewGroup surface=(ViewGroup)card.getChildAt(1);
            assertEquals(names[i],card.getContentDescription());
            assertEquals(16f/9,surface.getWidth()/(float)surface.getHeight(),.02f);
            if(i==0 || i>=2 && i<=7){
                assertTrue(names[i],surface.getChildAt(0) instanceof ImageView);
                assertEquals(2,card.getChildCount());
            } else {
                TextView label=(TextView)surface.getChildAt(0);
                assertTrue(label.getLineCount()<=2);
                if(i==1 || i==12 || i==18 || i==24) {
                    assertEquals(1,label.getLineCount());
                    assertEquals(0,label.getLayout().getEllipsisCount(0));
                }
                assertEquals(names[i],label.getText().toString());
                android.graphics.drawable.Drawable icon=label.getCompoundDrawablesRelative()[0];
                assertNotNull(icon);
                assertEquals(icon.getBounds().height(),icon.getBounds().width());
                assertTrue(icon.getBounds().width()>0);
                if(i==14 || i==19) assertFalse(icon instanceof BitmapDrawable);
            }
        }
        press(21);press(21);press(21);
        at(0);
        press(21);at(0);
        for(int i=1;i<=5;i++){press(22);at(i);}
        press(22);at(5);
        for(int i:new int[]{11,17,23,27}){press(20);at(i);}
        press(22);press(20);at(27);
        screenshot("last-row");
        press(19);at(21);
        press(21);at(20);
        ViewGroup longName=(ViewGroup)grid.getChildAt(20);
        assertEquals(names[19],longName.getContentDescription());
        assertEquals(2,longName.getChildCount());
        TextView caption=(TextView)((ViewGroup)catalogArt(20)).getChildAt(0);
        screenshot("long-name");
        assertEquals(0,caption.getLayout().getEllipsisCount(caption.getLineCount()-1));
        press(22);at(21);
        assertEquals(2,longName.getChildCount());
        for(int i:new int[]{15,9,3}){press(19);at(i);}
        press(23);
        Intent launched=shadowOf(home).getNextStartedActivity();
        assertEquals(pkg(2),launched.getComponent().getPackageName());
        controller.pause().stop().restart().start().resume().visible();
        tick();at(3);
        checkBackground(false);
        home.onBackPressed();
        checkBackground(true);
        assertEquals("Все приложения",home.getCurrentFocus().getContentDescription());
    }
    private View catalogArt(int index) {
        return ((CatalogTile)grid.getChildAt(index)).getChildAt(1);
    }
    @Test public void launchFitsTopRowBeforeAndAfterScrolling() throws Exception {
        press(KEYCODE_DPAD_RIGHT);
        checkTopRowJump(1);
        int columns=grid.getColumnCount();
        for(int i=0;i<4;i++) press(KEYCODE_DPAD_DOWN);
        assertTrue(scroll.getScrollY()>0);
        int offset=scroll.getScrollY();
        for(int i=0;i<3;i++) press(KEYCODE_DPAD_UP);
        assertEquals(offset,scroll.getScrollY());
        checkTopRowJump(columns+1);
    }

    private void checkTopRowJump(int index) throws Exception {
        at(index);
        ViewGroup tile=(ViewGroup)grid.getChildAt(index);
        View ring=tile.getChildAt(0);
        assertEquals(View.VISIBLE,ring.getVisibility());
        int y=grid.getTop()+tile.getTop()-scroll.getScrollY();
        assertTrue(y>=0 && y<tile.getHeight()/4);
        var jump=TvMotion.jump(tile,()->{},()->{});
        jump.start();
        try {
            jump.pause();
            RectF bounds=new RectF();
            float highest=Float.MAX_VALUE;
            float peak=0f;
            for(int i=0;i<=100;i++){
                jump.setCurrentFraction(i/100f);
                bounds.set(ring.getLeft(),ring.getTop(),ring.getRight(),ring.getBottom());
                tile.getMatrix().mapRect(bounds);
                if(y+bounds.top<highest){
                    highest=y+bounds.top;
                    peak=i/100f;
                }
            }
            assertTrue("tile must lift",highest<y+ring.getTop()-tile.getHeight()*.065f);
            assertTrue("clipped outline at index "+index+", top="+highest,highest>=0f);
            jump.setCurrentFraction(peak);
            screenshot(index==1?"catalog-jump":"catalog-jump-scrolled");
        } finally {
            jump.cancel();
        }
    }

    @Test public void settingsFromCatalogAndBack() throws Exception {
        at(0);
        assertEquals("Настройки Кассатки",root.findFocus().getContentDescription());
        assertNull(root.findFocus().getTag());
        screenshot("catalog-settings");
        press(KEYCODE_DPAD_CENTER);
        assertNotNull(org.robolectric.util.ReflectionHelpers.getField(home,"settingsPanel"));
        assertNull(shadowOf(home).getNextStartedActivity());
        press(KEYCODE_BACK);
        assertEquals("Настройки Кассатки",root.findFocus().getContentDescription());
        press(KEYCODE_DPAD_RIGHT);
        assertEquals(pkg(0),root.findFocus().getTag());
        press(KEYCODE_BACK);
        assertEquals("Все приложения",root.findFocus().getContentDescription());
        assertEquals(favorites,prefs.getString("favorite_packages",""));
    }

    private void checkStar(int index) {
        View tile=grid.getChildAt(index), surface=catalogArt(index);
        Bitmap frame=Bitmap.createBitmap(tile.getWidth(),tile.getHeight(),Bitmap.Config.ARGB_8888);
        tile.draw(new Canvas(frame));
        int size=Math.min(home.getDrawable(R.drawable.catalog_star).getIntrinsicWidth(),surface.getHeight()/4);
        int x=surface.getRight()-size/4-size/2, y=surface.getTop()+size/4+size/2;
        assertEquals(SoftLight.GOLD,frame.getPixel(x,y));
        assertTrue(Color.red(frame.getPixel(x,y+size*2/5))<70);
        frame.recycle();
    }

    @Test public void pinnedShadeFollowsFocusAndLongPress() {
        press(22);
        checkStar(3);
        assertNotNull(org.robolectric.util.ReflectionHelpers.getField(grid.getChildAt(3),"star"));
        assertNull(org.robolectric.util.ReflectionHelpers.getField(grid.getChildAt(1),"star"));
        assertNull(catalogArt(1).getForeground());
        assertEquals(64,catalogArt(3).getForeground().getAlpha());
        hold();press(23);
        assertNotNull(org.robolectric.util.ReflectionHelpers.getField(grid.getChildAt(1),"star"));
        checkStar(1);
        assertEquals(0,catalogArt(1).getForeground().getAlpha());
        press(22);
        assertEquals(64,catalogArt(1).getForeground().getAlpha());
        assertNull(catalogArt(2).getForeground());
        press(21);
        assertEquals(0,catalogArt(1).getForeground().getAlpha());
        hold();press(23);
        assertNull(org.robolectric.util.ReflectionHelpers.getField(grid.getChildAt(1),"star"));
        assertNull(catalogArt(1).getForeground());
        assertEquals(favorites,prefs.getString("favorite_packages",""));
    }
    @Test public void edit() throws Exception {
        press(19);press(23);
        screenshot("editor");
        TextView appLabel=(TextView)((ViewGroup)catalogArt(12)).getChildAt(0);
        assertEquals(0,appLabel.getLayout().getEllipsisCount(0));
        assertEquals(pkg(6),home.getCurrentFocus().getTag());
        press(23);press(22);
        assertNotNull(root.findFocus().getForeground());
        screenshot("editor-moving");
        assertNotEquals(favorites,prefs.getString("favorite_packages",""));
        press(4);
        assertEquals(favorites,prefs.getString("favorite_packages",""));
        press(20);
        assertTrue(grid.hasFocus());
        at(0);
        press(23);
        assertEquals(favorites+","+pkg(0),prefs.getString("favorite_packages",""));
        assertEquals(0,catalogArt(0).getForeground().getAlpha());
        press(22);
        assertEquals(64,catalogArt(0).getForeground().getAlpha());
        press(21);
        press(23);
        assertNull(catalogArt(0).getForeground());
        assertEquals(favorites,prefs.getString("favorite_packages",""));
        press(19);press(19);press(23);at(0);
        assertEquals(favorites,prefs.getString("favorite_packages",""));
        home.onBackPressed();
        tick();
        checkBackground(true);
        assertEquals("Все приложения",home.getCurrentFocus().getContentDescription());
        for(int i=0;i<6;i++) press(21);
        assertEquals(pkg(6),home.getCurrentFocus().getTag());
    }
    void manage() {
        press(19);press(21);
        assertEquals("Видимость приложений",((TextView)home.getCurrentFocus()).getText());
        press(23);at(0);
    }
    void hidden() {
        press(19);press(22);
        assertTrue(((TextView)home.getCurrentFocus()).getText().toString().startsWith("Скрытые"));
        press(23);at(0);
    }
    @Test public void visibility() throws Exception {
        screenshot("play");
        assertEquals(2,((ViewGroup)grid.getChildAt(0)).getChildCount());
        for(int i=0;i<27;i++) assertEquals(pkg(i),grid.getChildAt(i+1).getTag());
        manage();
        press(22);press(22);press(22);
        screenshot("visibility");
        press(23);at(3);
        assertEquals(pkg(4),home.getCurrentFocus().getTag());
        assertEquals(26,grid.getChildCount());
        assertEquals(favorites,prefs.getString("favorite_packages",""));
        hidden();
        screenshot("hidden");
        assertEquals(4,grid.getChildCount());
        assertEquals(pkg(3),grid.getChildAt(0).getTag());
        for(int i=1;i<=3;i++) assertEquals(pkg(26+i),grid.getChildAt(i).getTag());
        press(22);press(23);at(1);
        assertEquals(pkg(28),home.getCurrentFocus().getTag());
        assertNull(shadowOf(home).getNextStartedActivity());
        press(4);at(27);
        assertEquals(pkg(27),home.getCurrentFocus().getTag());
        close();open();
        assertEquals(28,grid.getChildCount());
        assertEquals(pkg(27),grid.getChildAt(27).getTag());
        assertEquals(pkg(4),grid.getChildAt(4).getTag());
        assertEquals(favorites,prefs.getString("favorite_packages",""));
        manage();hidden();press(23);at(0);
        assertEquals(pkg(28),home.getCurrentFocus().getTag());
        press(19);press(22);press(23);at(4);
        assertEquals(pkg(3),home.getCurrentFocus().getTag());
        assertEquals(favorites,prefs.getString("favorite_packages",""));
        assertNull(shadowOf(home).getNextStartedActivity());
    }
    @Test public void chromiumWebViewTesterUsesExactPackageAndHonorsExplicitVisibility() {
        String tester="org.chromium.webview_shell";
        CatalogPreferences visibility=new CatalogPreferences(prefs);
        assertTrue(visibility.hidden(tester,"WebView Browser Tester"));
        assertTrue(visibility.hidden(tester));
        assertFalse(visibility.hidden(tester+".other","WebView Browser Tester"));
        visibility.setHidden(tester,false);
        assertFalse(new CatalogPreferences(prefs).hidden(tester,"WebView Browser Tester"));
        assertEquals(favorites,prefs.getString("favorite_packages",""));
    }

    @Test public void serviceUtilitiesCanBeRestoredWithoutChangingFavorites() {
        CatalogPreferences visibility=new CatalogPreferences(prefs);
        assertTrue(visibility.hidden("com.google.android.webview","Custom"));
        assertTrue(visibility.hidden("com.android.webview"));
        assertTrue(visibility.hidden("com.mediatek.engineermode"));
        assertTrue(visibility.hidden("device.debug","Factory Test"));
        assertFalse(visibility.hidden("device.debug","Factory Test Player"));
        visibility.setHidden("com.mediatek.engineermode",false);
        assertFalse(visibility.hidden("com.mediatek.engineermode"));
        assertFalse(visibility.hidden("com.android.vending","TVService"));
        assertFalse(visibility.hidden("com.android.tv.settings","WebView"));
        assertFalse(visibility.hidden("local.webview","My WebView Browser"));
        assertFalse(visibility.hidden("app.player","TV Service Plus"));
        for (String label:new String[]{"Web View","Android System WebView","Disclaimer Customization","TVService"}) {
            assertTrue(visibility.hidden("vendor.service",label));
        }
        close();
        names[20]="Web View";
        names[21]="Disclaimer Customization";
        names[22]="TVService";
        shadowOf(context.getPackageManager()).setResolveInfosForIntent(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),java.util.Collections.emptyList());
        addApps();
        open();
        assertEquals(25,grid.getChildCount());
        manage();hidden();
        assertEquals(6,grid.getChildCount());
        assertEquals(pkg(20),grid.getChildAt(0).getTag());
        press(23);press(4);
        close();open();
        assertNotNull(grid.findViewWithTag(pkg(20)));
        assertNull(grid.findViewWithTag(pkg(21)));
        assertNull(grid.findViewWithTag(pkg(22)));
        assertFalse(new CatalogPreferences(prefs).hidden(pkg(20),"Web View"));
        assertEquals(favorites,prefs.getString("favorite_packages",""));
    }

    @Test public void emptyHidden() {
        manage();hidden();
        press(22);press(22);press(23);at(1);
        press(23);at(0);
        press(23);
        assertEquals(0,grid.getChildCount());
        assertTrue(((TextView)home.getCurrentFocus()).getText().toString().startsWith("Скрытые"));
        press(4);at(28);
        assertEquals(31,grid.getChildCount());
        assertNull(shadowOf(home).getNextStartedActivity());
    }
    @Test public void hideLastRow() {
        manage();
        for(int i=0;i<4;i++) press(20);
        at(24);press(22);press(22);at(26);
        press(23);at(25);
        press(23);at(24);
        press(23);at(23);
        press(4);at(24);
        assertEquals(pkg(23),home.getCurrentFocus().getTag());
        assertEquals(favorites,prefs.getString("favorite_packages",""));
        assertNull(shadowOf(home).getNextStartedActivity());
    }
    @Test public void emptyCatalog() {
        manage();
        for(int i=0;i<27;i++) press(23);
        assertEquals(0,grid.getChildCount());
        press(4);at(0);
        assertEquals("Настройки Кассатки",home.getCurrentFocus().getContentDescription());
        press(19);press(21);press(23);press(22);press(23);at(0);
        assertEquals(30,grid.getChildCount());
        press(23);press(4);at(1);
        assertEquals(pkg(0),home.getCurrentFocus().getTag());
        assertEquals(favorites,prefs.getString("favorite_packages",""));
        assertNull(shadowOf(home).getNextStartedActivity());
    }
    @Test @Config(qualifiers="ru-w960dp-h540dp-land-tvdpi")
    public void savedOrder() {
        at(0);
        for(int i:new int[]{6,12,18,24}) { press(20); at(i); }
        press(21);at(24);
        for(int i:new int[]{18,12,6,0}) { press(19); at(i); }
        press(19);press(23);
        press(23);press(22);press(23);
        String reordered=favorites.replace(pkg(6)+","+pkg(5),pkg(5)+","+pkg(6));
        assertEquals(reordered,prefs.getString("favorite_packages",""));
        press(19);press(23);at(0);
        press(19);press(23);
        assertEquals(pkg(5),home.getCurrentFocus().getTag());
        press(23);press(22);press(23);
        assertEquals(favorites,prefs.getString("favorite_packages",""));
    }

    @Test public void movingFavoritesReusesArtworkAndMaintainsFocusLinks() {
        press(KEYCODE_DPAD_UP);
        press(KEYCODE_DPAD_CENTER);
        View first=root.findFocus();
        ViewGroup strip=(ViewGroup)first.getParent();
        assertEquals(pkg(6),first.getTag());
        View second=strip.getChildAt(1);
        assertNull(first.getForeground());
        press(KEYCODE_DPAD_CENTER);
        assertNotNull(first.getForeground());
        press(KEYCODE_DPAD_LEFT);
        assertSame(first,root.findFocus());
        press(KEYCODE_DPAD_RIGHT);
        assertSame(first,root.findFocus());
        assertNotNull(first.getForeground());
        assertNull(second.getForeground());
        assertSame(second,strip.getChildAt(0));
        assertSame(first,strip.getChildAt(1));
        assertEquals(second.getId(),first.getNextFocusLeftId());
        assertEquals(View.NO_ID,second.getNextFocusLeftId());
        press(KEYCODE_DPAD_LEFT);
        press(KEYCODE_DPAD_CENTER);
        assertNull(first.getForeground());
        assertSame(first,strip.getChildAt(0));
        assertSame(second,strip.getChildAt(1));
        assertEquals(View.NO_ID,first.getNextFocusLeftId());
        assertEquals(favorites,prefs.getString("favorite_packages",""));
    }

    @Test public void menuStartsWithOpenAndExposesPropertiesOnHomeToo(){
        home.onBackPressed();tick();
        View origin=shelf74().getChildAt(1);
        assertTrue(origin.requestFocusFromTouch());
        assertTrue(origin instanceof HomeTile);
        assertTrue(origin.createAccessibilityNodeInfo().isLongClickable());
        holdOpen();
        assertEquals(home.getString(R.string.tile_open),((TextView)root.findFocus()).getText());
        for(int i=0;i<4;i++)press(20);
        assertEquals(home.getString(R.string.tile_properties),((TextView)root.findFocus()).getText());
        press(4);tick();
        assertSame(origin,root.findFocus());
    }

    void hold(){
        holdOpen();
        assertEquals(home.getString(R.string.tile_open),((TextView)root.findFocus()).getText());
        press(20); // Select Pin/Unpin, now below Open.
    }

    void holdOpen(){
        home.dispatchKeyEvent(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_CENTER));
        shadowOf(Looper.getMainLooper()).idleFor(ViewConfiguration.getLongPressTimeout()+200,TimeUnit.MILLISECONDS);
        home.dispatchKeyEvent(new KeyEvent(1,2,ACTION_DOWN,KEYCODE_DPAD_CENTER,4));
        home.dispatchKeyEvent(new KeyEvent(ACTION_UP,KEYCODE_DPAD_CENTER));
        tick();
        assertNull(shadowOf(home).getNextStartedActivity());
        assertTrue(String.valueOf(root.findFocus()),root.findFocus() instanceof TextView);
    }
    ViewGroup shelf74(){
        ViewGroup dock=org.robolectric.util.ReflectionHelpers.getField(home,"homeDock");
        return (ViewGroup)dock.getChildAt(0);
    }
    private void enableAnimations(){
        org.robolectric.util.ReflectionHelpers.callStaticMethod(android.animation.ValueAnimator.class,
                "setDurationScale",org.robolectric.util.ReflectionHelpers.ClassParameter.from(float.class,1f));
        assertTrue(android.animation.ValueAnimator.areAnimatorsEnabled());
        org.robolectric.shadows.ShadowChoreographer.setPaused(true);
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16));
    }

    // Paused Choreographer delivers one vsync per clock advance.
    private void frames(int n) {
        for(int i=0;i<n;i++) shadowOf(Looper.getMainLooper()).idleFor(16,TimeUnit.MILLISECONDS);
    }

    private void checkJumpMode(int mode,boolean systemOn,boolean expectJump) {
        press(KEYCODE_BACK);
        controller.pause();
        prefs.edit().putInt(TvMotion.MODE,mode).apply();
        controller.resume().visible();
        tick();
        View first=shelf74().getChildAt(0);
        assertTrue(first.requestFocusFromTouch());
        tick();
        enableAnimations();
        if (!systemOn) org.robolectric.util.ReflectionHelpers.callStaticMethod(android.animation.ValueAnimator.class,
                "setDurationScale",org.robolectric.util.ReflectionHelpers.ClassParameter.from(float.class,0f));
        assertEquals(systemOn,android.animation.ValueAnimator.areAnimatorsEnabled());
        press(KEYCODE_DPAD_CENTER);
        if (expectJump) {
            frames(20);
            assertNull(shadowOf(home).getNextStartedActivity());
            assertTrue(first.getTranslationY()<0f);
            assertTrue(((HomeTile)first).reflection.getTranslationY()>0);
            frames(36);
        } else {
            assertEquals(0f,first.getTranslationY(),.01f);
        }
        assertEquals(pkg(6),shadowOf(home).getNextStartedActivity().getComponent().getPackageName());
        frames(60);
        assertNull(shadowOf(home).getNextStartedActivity());
        assertEquals(systemOn,android.animation.ValueAnimator.areAnimatorsEnabled());
    }

    @Test public void alwaysEvenWhenSystemOff() { checkJumpMode(TvMotion.ALWAYS,false,true); }
    @Test public void disabledByUser() { checkJumpMode(TvMotion.OFF,true,false); }
    @Test public void systemRespectsZeroScale() { checkJumpMode(TvMotion.SYSTEM,false,false); }
    @Test public void systemNormalScale() { checkJumpMode(TvMotion.SYSTEM,true,true); }

    @Test public void localJumpAbort() {
        press(KEYCODE_BACK);
        controller.pause();
        prefs.edit().putInt(TvMotion.MODE,TvMotion.ALWAYS).apply();
        controller.resume().visible();
        tick();
        View first=shelf74().getChildAt(0);
        assertTrue(first.requestFocusFromTouch());
        enableAnimations();
        press(KEYCODE_DPAD_CENTER);
        frames(12);
        assertTrue(first.getTranslationY()<0);
        press(KEYCODE_BACK);
        HomeFrameSample sample=org.robolectric.util.ReflectionHelpers.getField(home,"frameSample");
        assertNull(org.robolectric.util.ReflectionHelpers.getField(sample,"active"));
        frames(64);
        assertNull(shadowOf(home).getNextStartedActivity());
        assertEquals(0f,first.getTranslationY(),.01f);
        assertEquals(1f,((HomeTile)first).reflection.getAlpha(),.01f);
    }

    @Test public void launchAnimationCancelsBeforeDispatchAndKeepsMovingUntilStop() {
        enableAnimations();
        press(22);
        View first=grid.getChildAt(1);
        assertSame(first,root.findFocus());
        home.dispatchKeyEvent(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_CENTER));
        home.dispatchKeyEvent(new KeyEvent(ACTION_UP,KEYCODE_DPAD_CENTER));
        controller.pause();
        tick();
        assertNull(shadowOf(home).getNextStartedActivity());
        controller.resume().visible();
        tick();
        for(int i=0;i<2;i++) {
            home.dispatchKeyEvent(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_CENTER));
            home.dispatchKeyEvent(new KeyEvent(ACTION_UP,KEYCODE_DPAD_CENTER));
        }
        frames(20);
        assertNull(shadowOf(home).getNextStartedActivity());
        assertTrue(first.getTranslationY()<0f);
        frames(44);
        assertEquals(pkg(0),shadowOf(home).getNextStartedActivity().getComponent().getPackageName());
        assertTrue("animation repeats during a slow launch",first.getTranslationY()<0f);
        home.onWindowFocusChanged(false);
        controller.pause();
        float startY=first.getTranslationY();
        frames(15);
        assertNotEquals("paused but still visible",startY,first.getTranslationY(),.1f);
        frames(30);
        assertTrue("third bounce without a second launch",first.getTranslationY()<0f);
        controller.stop();
        assertEquals(0f,first.getTranslationY(),.01f);
        assertNull(shadowOf(home).getNextStartedActivity());
    }

    @Test public void launchAnimationResetsOnReturnWithoutStop() {
        enableAnimations();
        press(22);
        View first=grid.getChildAt(1);
        press(KEYCODE_DPAD_CENTER);
        home.onWindowFocusChanged(false);
        frames(60);
        assertNull(shadowOf(home).getNextStartedActivity());
        home.onWindowFocusChanged(true);
        press(KEYCODE_DPAD_CENTER);
        frames(60);
        assertEquals(pkg(0),shadowOf(home).getNextStartedActivity().getComponent().getPackageName());
        controller.pause();
        home.onWindowFocusChanged(false);
        frames(45);
        assertTrue(first.getTranslationY()<0f);
        controller.resume().visible();
        home.onWindowFocusChanged(true);
        frames(50);
        assertEquals(0f,first.getTranslationY(),.01f);
        assertNull(shadowOf(home).getNextStartedActivity());
        assertNull(org.robolectric.util.ReflectionHelpers.getField(home,"pendingLaunch"));
    }

    @Test public void initialCatalogFocusIsReadyBeforeFirstDraw() {
        enableAnimations();
        CatalogTile first=CatalogTile.settings(home);
        assertFalse(first.isLaidOut());
        first.focusChanged(true);
        assertEquals(1.022f,first.getScaleX(),.001f);
        assertEquals(first.getScaleX(),first.getScaleY(),.001f);
        first.focusChanged(false);
        assertEquals(1f,first.getScaleX(),.001f);
        assertEquals(1f,first.getScaleY(),.001f);
    }

    @Test public void reverseCatalogTransition() {
        enableAnimations();
        for(int i=0;i<3;i++) {
            home.onBackPressed();
            assertEquals("Все приложения",root.findFocus().getContentDescription());
            home.dispatchKeyEvent(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_CENTER));
            home.dispatchKeyEvent(new KeyEvent(ACTION_UP,KEYCODE_DPAD_CENTER));
            frames(5);
            View panel=org.robolectric.util.ReflectionHelpers.getField(home,"appsPanel");
            assertTrue("alpha="+panel.getAlpha(),panel.getAlpha()>0f && panel.getAlpha()<1f);
        }
        home.onBackPressed();
        frames(25);
        assertTrue(chrome.isShown());
        assertEquals(1f,chrome.getAlpha(),.001f);
        assertEquals(0f,chrome.getTranslationY(),.001f);
        assertEquals("Все приложения",root.findFocus().getContentDescription());
        TvMotion motion=org.robolectric.util.ReflectionHelpers.getField(home,"panels");
        assertNull(org.robolectric.util.ReflectionHelpers.getField(motion,"leaving"));
        assertNull(shadowOf(home).getNextStartedActivity());
    }

    @Test public void tilePropertiesFromCatalogKeepFocusAndOpenOnlyTheSelectedPackage() throws Exception {
        press(22);press(22);press(22);at(3);
        assertEquals(pkg(2),root.findFocus().getTag());
        hold();press(20);press(20);press(20);frames(18);
        View property=root.findFocus();
        assertEquals("Свойства",((TextView)property).getText());
        screenshot("properties-actions");
        press(23);frames(18);
        assertEquals("Память и кэш",((TextView)root.findFocus()).getText());
        assertNull(shadowOf(home).getNextStartedActivity());
        screenshot("properties-storage");
        press(20);
        assertEquals("Открыть приложение",((TextView)root.findFocus()).getText());
        press(20);press(23);
        assertSame(property,root.findFocus());
        press(23);press(4);
        assertSame(property,root.findFocus());
        press(4);frames(18);at(3);
        hold();press(20);press(20);press(20);press(23);press(23);
        Intent settings=shadowOf(home).getNextStartedActivity();
        assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,settings.getAction());
        assertEquals("package:"+pkg(2),settings.getDataString());
        assertNull(shadowOf(home).getNextStartedActivity());
        controller.pause().resume();tick();at(3);
        assertEquals(favorites,prefs.getString("favorite_packages",""));
    }

    @Test public void tilePropertiesNotificationsRequireAHandlerAndCarryThePackage() {
        Intent target=new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS);
        ResolveInfo result=new ResolveInfo();
        result.activityInfo=new ActivityInfo();
        result.activityInfo.name="Settings";
        result.activityInfo.packageName="local.settings";
        result.activityInfo.exported=true;
        result.activityInfo.applicationInfo=new ApplicationInfo();
        result.activityInfo.applicationInfo.packageName="local.settings";
        result.isDefault=true;
        shadowOf(home.getPackageManager()).addResolveInfoForIntent(target,result);
        press(22);hold();press(20);press(20);press(23);
        press(20);
        assertEquals("Уведомления",((TextView)root.findFocus()).getText());
        press(23);
        Intent sent=shadowOf(home).getNextStartedActivity();
        assertEquals(target.getAction(),sent.getAction());
        assertEquals(pkg(0),sent.getStringExtra(android.provider.Settings.EXTRA_APP_PACKAGE));
    }

    @Test public void tilePropertiesCanLaunchAnUnpinnedAppWithoutChangingFavorites() {
        press(22);hold();press(20);press(20);press(23);press(20);press(23);
        frames(60);
        assertEquals(pkg(0),shadowOf(home).getNextStartedActivity().getComponent().getPackageName());
        assertEquals(favorites,prefs.getString("favorite_packages",""));
    }

    @Test @Config(qualifiers="pl-w720dp-h405dp-land-xhdpi")
    public void tilePropertiesAtLargeScaleScrollAndRestoreFocus() throws Exception {
        close();
        controller=null;
        RuntimeEnvironment.setFontScale(1.3f);
        open();
        press(22);press(22);hold();press(20);press(20);press(23);
        frames(24);
        assertEquals(home.getString(R.string.tile_storage),((TextView)root.findFocus()).getText());
        press(20);press(20);frames(24);
        View back=root.findFocus();
        assertEquals(home.getString(R.string.ui_back),((TextView)back).getText());
        Rect bounds=new Rect();
        assertTrue(back.getGlobalVisibleRect(bounds));
        assertEquals(back.getHeight(),bounds.height());
        screenshot("properties-compact");
        press(4);frames(24);
        assertEquals(home.getString(R.string.tile_properties),((TextView)root.findFocus()).getText());
        press(4);at(2);
    }

    @Test public void tilePropertiesHandleMissingPackageAndUnavailableFirmwareScreens() {
        java.util.ArrayList<String> calls=new java.util.ArrayList<>();
        Context limited=new ContextWrapper(home) {
            @Override public void startActivity(Intent intent) {
                calls.add(intent.getAction());
                if (intent.getData()!=null) throw new ActivityNotFoundException();
                throw new SecurityException();
            }
        };
        TileMenu.Actions actions=new TileMenu.Actions() {
            public void pin() { fail(); }
            public void visibility() { fail(); }
            public void move() { fail(); }
            public void launch() { fail(); }
            public void close() { fail(); }
        };
        for (String id:new String[]{"invalid.missing",pkg(0)}) {
            TileMenu menu=new TileMenu(limited,"App",-1,0,false,id,actions);
            TextView properties=org.robolectric.util.ReflectionHelpers.getField(menu,"properties");
            properties.performClick();
            LinearLayout details=org.robolectric.util.ReflectionHelpers.getField(menu,"details");
            if (id.equals(pkg(0))) {
                assertNotNull(details);
                for(int i=0;i<details.getChildCount();i++){
                    TextView child=(TextView)details.getChildAt(i);
                    if(home.getString(R.string.tile_storage).equals(child.getText())) child.performClick();
                }
                assertEquals(java.util.Arrays.asList(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.provider.Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS),calls);
            } else {
                assertNull(details);
                assertTrue(calls.isEmpty());
            }
        }
    }

    @Test public void tileHideUndo() throws Exception {
        press(22);hold();
        assertEquals("На главную",((TextView)root.findFocus()).getText());
        press(20);press(23);
        assertEquals(27,grid.getChildCount());
        assertEquals(pkg(1),root.findFocus().getTag());
        assertEquals(favorites,prefs.getString("favorite_packages",""));
        screenshot("undo");
        Object catalog=org.robolectric.util.ReflectionHelpers.getField(home,"catalogVisibility");
        TextView title=org.robolectric.util.ReflectionHelpers.getField(catalog,"heading");
        assertNotNull(title.getCompoundDrawablesRelative()[0]);
        assertSame(SoftLight.face(home,600),title.getTypeface());
        press(4);
        assertEquals(home.getString(R.string.ui_all_apps),title.getText().toString());
        assertNull(title.getCompoundDrawablesRelative()[0]);
        assertSame(SoftLight.face(home,700),title.getTypeface());
        assertEquals(28,grid.getChildCount());
        at(1);
        hold();press(23);
        assertEquals(favorites+","+pkg(0),prefs.getString("favorite_packages",""));
        hold();press(23);
        assertEquals(favorites,prefs.getString("favorite_packages",""));
        press(23);
        assertEquals(pkg(0),shadowOf(home).getNextStartedActivity().getComponent().getPackageName());
    }
    @Test public void tileMoveReturn() throws Exception {
        home.onBackPressed();tick();for(int i=0;i<6;i++) press(21);
        assertEquals(pkg(6),root.findFocus().getTag());
        hold();
        screenshot("context");
        press(4);
        assertEquals(pkg(6),root.findFocus().getTag());
        hold();press(20);press(23);
        assertSame(shelf74().getChildAt(0),root.findFocus());
        press(21);
        assertSame(shelf74().getChildAt(0),root.findFocus());
        press(22);
        assertSame(shelf74().getChildAt(1),root.findFocus());
        assertEquals(pkg(5),shelf74().getChildAt(0).getTag());
        assertEquals(favorites,prefs.getString("favorite_packages",""));
        assertNotNull(root.findFocus().getForeground());
        screenshot("move-live");
        press(4);
        assertNull(root.findFocus().getForeground());
        assertSame(shelf74().getChildAt(0),root.findFocus());
        assertEquals(favorites,prefs.getString("favorite_packages",""));
        hold();press(20);press(23);press(22);press(23);
        assertEquals(pkg(6),shelf74().getChildAt(1).getTag());
        assertNull(root.findFocus().getForeground());
        assertEquals(pkg(6),root.findFocus().getTag());
        hold();press(20);press(20);press(23);
        assertTrue(new CatalogPreferences(prefs).hidden(pkg(6)));
        assertEquals(6,shelf74().getChildCount());
        press(4);assertFalse(new CatalogPreferences(prefs).hidden(pkg(6)));
        hold();press(23);
        assertEquals(5,shelf74().getChildCount());
        assertEquals(pkg(2),root.findFocus().getTag());
        press(23);
        assertEquals(pkg(2),shadowOf(home).getNextStartedActivity().getComponent().getPackageName());
    }
    @Test public void moveFromCatalogKeepsCaller() {
        press(22);press(22);press(22);at(3);
        hold();press(20);press(23);
        assertSame(shelf74().getChildAt(2),root.findFocus());
        press(22);press(22);
        assertSame(shelf74().getChildAt(4),root.findFocus());
        press(23);at(3);
        assertEquals(favorites.replace(pkg(2)+","+pkg(3)+","+pkg(4),pkg(3)+","+pkg(4)+","+pkg(2)),
                prefs.getString("favorite_packages",""));
        home.onBackPressed();tick();
        assertEquals(pkg(2),shelf74().getChildAt(4).getTag());
    }
    private void openQuickSettings(){
        press(KeyEvent.KEYCODE_MENU);
        assertEquals("Все настройки Кассатка-ТВ",root.findFocus().getContentDescription());
        press(23);tick();
    }
    private void leaveCenterAfterSettings(){
        assertEquals("Все настройки Кассатка-ТВ",root.findFocus().getContentDescription());
        press(4);
    }
    @Test public void returnFromVisibility() {
        home.onBackPressed();tick();
        openQuickSettings();
        assertNull(shadowOf(home).getNextStartedActivity());
        press(23); tick();
        press(20); press(23); tick();
        assertTrue(root.findFocus() instanceof CatalogTile);
        press(4); tick();
        assertNull(shadowOf(home).getNextStartedActivity());
        assertEquals("Видимость приложений",((TextView)root.findFocus()).getText().toString());
        press(4); press(4);
        assertEquals("Центр управления",root.findFocus().getContentDescription());
    }
    @Test public void settingsNestedReturnAndTimer() {
        home.onBackPressed(); tick();
        openQuickSettings(); tick();
        assertFalse(chrome.isShown());
        View first=root.findFocus();
        press(23); tick();
        View wallpaperRow=root.findFocus();
        assertEquals("Обои",((TextView)wallpaperRow).getText().toString());
        press(23);
        assertEquals(WallpaperLibraryActivity.class.getName(),
                shadowOf(home).getNextStartedActivity().getComponent().getClassName());
        controller.pause();
        MainActivity.setWallpaperLibraryVisible(true);
        controller.resume();
        MainActivity.setWallpaperLibraryVisible(false);
        assertFalse(chrome.isShown());
        assertSame(wallpaperRow,root.findFocus());
        press(4); tick();
        assertEquals(first.getClass(),root.findFocus().getClass());
        assertTrue(MainActivity.closeSettingsForTimer());
        assertFalse(MainActivity.closeSettingsForTimer());
        assertFalse(chrome.isShown());
        MainActivity.setTimerOverlayPending(false);
        assertEquals("Центр управления",root.findFocus().getContentDescription());
    }

    @Test public void settingsReturnRestoresCaller() throws Exception {
        home.onBackPressed(); tick();
        View tile=shelf74().getChildAt(3);
        assertTrue(tile.requestFocus());
        press(19);
        View settings=root.findFocus();
        assertEquals("Центр управления",settings.getContentDescription());
        openQuickSettings();
        assertNull(shadowOf(home).getNextStartedActivity());
        assertFalse(chrome.isShown());
        press(4);
        assertTrue(chrome.isShown());
        leaveCenterAfterSettings();
        assertSame(settings,root.findFocus());
        press(20);
        assertSame(tile,root.findFocus());
        tick();
        assertSame(tile,root.findFocus());
        assertSame(tile,shelf74().getChildAt(3));
        shadowOf(Looper.getMainLooper()).idleFor(450,TimeUnit.MILLISECONDS);
        assertFalse(org.robolectric.util.ReflectionHelpers.<Boolean>getField(home,"deferStatus"));
        openQuickSettings();
        assertFalse(chrome.isShown());
        prefs.edit().putBoolean(TileReflection.ENABLED,false).apply();
        press(4);
        assertNull(((HomeTile)shelf74().getChildAt(3)).reflection);
        leaveCenterAfterSettings();
        assertEquals("Центр управления",root.findFocus().getContentDescription());
    }

    @Test public void settingsReturnHonorsImportedOrderAndPendingLayout() {
        home.onBackPressed(); tick();
        openQuickSettings();
        assertFalse(chrome.isShown());
        String reordered=String.join(",",pkg(5),pkg(6),pkg(2),pkg(3),pkg(4),pkg(7));
        prefs.edit().putString("favorite_packages",reordered).apply();
        root.requestLayout();
        home.onBackPressed();
        assertTrue(root.isLayoutRequested());
        tick();
        assertEquals(pkg(5),shelf74().getChildAt(0).getTag());
        assertEquals(pkg(6),shelf74().getChildAt(1).getTag());
        leaveCenterAfterSettings();
        assertEquals("Центр управления",root.findFocus().getContentDescription());
        View shelf=shelf74();
        openQuickSettings(); press(4);
        assertSame(shelf,shelf74());
        assertEquals(reordered,prefs.getString("favorite_packages",""));
    }

    @Test public void settingsRapidReopenAndHome() {
        home.onBackPressed(); tick();
        press(19);
        View settings=root.findFocus();
        int original=root.getChildCount();
        for (int i=0;i<3;i++) {
            openQuickSettings();
            assertEquals(original+2,root.getChildCount());
            assertFalse(chrome.isShown());
            press(4);
            leaveCenterAfterSettings();
            assertSame(settings,root.findFocus());
            assertEquals(original,root.getChildCount());
        }
        openQuickSettings();
        shadowOf(Looper.getMainLooper()).idleFor(500,TimeUnit.MILLISECONDS);
        assertFalse(chrome.isShown());
        assertNotNull(root.findFocus());
        home.onNewIntent(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME));
        assertSame(settings,root.findFocus());
        assertEquals(original,root.getChildCount());
        assertNull(shadowOf(home).getNextStartedActivity());
    }

    @Test public void delayedShelfCheckKeepsSettingsFocus() throws Exception {
        enableAnimations();
        home.onBackPressed(); tick();
        press(19);
        View settings=root.findFocus();
        assertEquals("Центр управления",settings.getContentDescription());
        var background=settings.getBackground();
        openQuickSettings();
        assertFalse(chrome.isShown());
        frames(22);
        assertEquals("six before disable",6,shelf74().getChildCount());
        context.getPackageManager().setApplicationEnabledSetting(pkg(3),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,0);
        long start=android.os.SystemClock.uptimeMillis();
        press(4);
        View caller=root.findFocus();
        assertEquals("Все настройки Кассатка-ТВ",caller.getContentDescription());
        var loop=shadowOf(Looper.getMainLooper());
        frames(10);
        assertSame(caller,root.findFocus());
        assertSame(background,settings.getBackground());
        assertEquals("shelf during fold at "+(android.os.SystemClock.uptimeMillis()-start),6,shelf74().getChildCount());
        frames(SettingsMorph.FOLD_MS/16+1);
        AppIconLoader loader=org.robolectric.util.ReflectionHelpers.getField(home,"iconLoader");
        java.util.concurrent.ExecutorService worker=org.robolectric.util.ReflectionHelpers.getField(loader,"worker");
        worker.submit(()->{}).get(5,TimeUnit.SECONDS);
        loop.idle();
        assertEquals(5,shelf74().getChildCount());
        assertSame(caller,root.findFocus());
        leaveCenterAfterSettings();
        assertSame(settings,root.findFocus());
        assertEquals("Центр управления",root.findFocus().getContentDescription());
        assertEquals(favorites,prefs.getString("favorite_packages",""));
    }

    @Test public void disabledFavoriteRestored() {
        home.onBackPressed();tick();
        View tile=shelf74().getChildAt(3);tile.requestFocus();
        PackageManager pm=context.getPackageManager();
        controller.pause();
        pm.setApplicationEnabledSetting(pkg(3),PackageManager.COMPONENT_ENABLED_STATE_DISABLED,0);
        controller.resume();tick();
        assertEquals(5,shelf74().getChildCount());
        assertNotNull(root.findFocus());
        assertEquals(favorites,prefs.getString("favorite_packages",""));
        controller.pause();
        pm.setApplicationEnabledSetting(pkg(3),PackageManager.COMPONENT_ENABLED_STATE_ENABLED,0);
        controller.resume();tick();
        assertEquals(6,shelf74().getChildCount());
        assertEquals(pkg(3),shelf74().getChildAt(3).getTag());
    }
    @Test public void reflectionAB() throws Exception {
        home.onBackPressed();tick();
        View flame=org.robolectric.util.ReflectionHelpers.getField(home,"campfireMotion");
        flame.setVisibility(View.INVISIBLE);
        assertFalse(prefs.contains("tile_reflection"));
        assertNotNull(((HomeTile)shelf74().getChildAt(3)).reflection);
        int left=shelf74().getChildAt(3).getLeft();
        int[] scenes={R.drawable.nature_1,R.drawable.tenet_inspired_camp};
        String[] sceneNames={"lake","night"};
        for(int mode=0;mode<2;mode++) {
            controller.pause();
            prefs.edit().putBoolean("tile_reflection",mode==1).commit();
            controller.resume();tick();
            ViewGroup shelf=shelf74();
            HomeTile tile=(HomeTile)shelf.getChildAt(3);
            assertTrue(tile.requestFocus());
            assertEquals(left,tile.getLeft());
            assertEquals(mode==1,tile.reflection!=null);
            for(int i=0;i<2;i++){
                flame.setVisibility(View.INVISIBLE);
                wallpaper.setImageResource(scenes[i]);
                shadowOf(Looper.getMainLooper()).idleFor(350,TimeUnit.MILLISECONDS);
                screenshot(sceneNames[i]+"-"+(mode==0?"A":"B"));
            }
            if(mode==1){
                assertEquals(tile.getWidth(),tile.reflection.getWidth());
                assertEquals(shelf.getLeft()+tile.getLeft(),tile.reflection.getTranslationX(),.01f);
                press(22);
                assertEquals(pkg(4),root.findFocus().getTag());
                assertEquals(shelf.getLeft()+shelf.getChildAt(4).getLeft(),tile.reflection.getTranslationX(),.01f);
                shadowOf(Looper.getMainLooper()).idleFor(300,TimeUnit.MILLISECONDS);
                screenshot("night-next");
                assertEquals(1f,tile.reflection.getAlpha(),.01f);
                assertEquals(left,tile.getLeft());
            }
        }
    }

    @Test public void disabledCatalogAndMissingLaunch() {
        PackageManager pm=context.getPackageManager();
        press(22);press(22);press(22);press(22);
        at(4);
        pm.setApplicationEnabledSetting(pkg(3),PackageManager.COMPONENT_ENABLED_STATE_DISABLED,0);
        press(23);
        awaitCatalog();
        assertNull(shadowOf(home).getNextStartedActivity());
        assertTrue(org.robolectric.shadows.ShadowToast.getTextOfLatestToast().contains("недоступно"));
        assertNull(((ViewGroup)root.getChildAt(root.getChildCount()-1)).findViewWithTag(pkg(3)));
        assertEquals(pkg(4),root.findFocus().getTag());
        controller.pause();
        pm.setApplicationEnabledSetting(pkg(3),PackageManager.COMPONENT_ENABLED_STATE_ENABLED,0);
        controller.resume();tick();
        awaitCatalog();
        assertEquals(pkg(4),root.findFocus().getTag());
        assertNotNull(((ViewGroup)root.getChildAt(root.getChildCount()-1)).findViewWithTag(pkg(3)));
        assertEquals(favorites,prefs.getString("favorite_packages",""));
    }

    @Test public void uninstallReinstall() throws Exception {
        home.onBackPressed();tick();
        var pm=context.getPackageManager();
        var shadow=shadowOf(pm);
        String pkg=pkg(5);
        var info=pm.getPackageInfo(pkg,PackageManager.GET_ACTIVITIES);
        Intent query=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Intent explicit=new Intent(query).setPackage(pkg);
        var resolved=pm.queryIntentActivities(explicit,0).get(0);
        controller.pause();
        shadow.removeResolveInfosForIntent(query,pkg);
        shadow.removeResolveInfosForIntent(explicit,pkg);
        shadow.removePackage(pkg);
        controller.resume();tick();
        assertNull(shelf74().findViewWithTag(pkg));
        assertEquals(5,shelf74().getChildCount());
        controller.pause();
        shadow.installPackage(info);
        shadow.addResolveInfoForIntent(query,resolved);
        shadow.addResolveInfoForIntent(explicit,resolved);
        controller.resume();tick();
        assertEquals(pkg,shelf74().getChildAt(1).getTag());
        assertEquals(favorites,prefs.getString("favorite_packages",""));
    }
    @Test public void lastHideUndo() {
        grid.getChildAt(27).requestFocus();
        hold();press(20);press(23);
        assertEquals(pkg(25),root.findFocus().getTag());
        press(4);
        assertEquals(pkg(26),root.findFocus().getTag());
    }
}
