package tv.nature.home;

import android.app.Application;
import android.content.*;
import android.graphics.*;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;
import tv.nature.home.SceneCatalog.Scene;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class SceneLibraryTest {
    private List<Scene> seedAll() throws Exception {
        List<Scene> all=SceneCatalog.parse(fixture());
        for (Scene scene:all) sparse(app,scene);
        return all;
    }

    @Test public void metadataOnlyAndNoRepeatedNews() throws Exception {
        String first="{\"schemaVersion\":1,\"items\":["+sample().metadata+"]}";
        String all=fixture();
        SharedPreferences p=store.prefs;
        AtomicReference<String> body=new AtomicReference<>(first);
        SceneTransfer transport=new SceneTransfer(app,path->{
            assertEquals("catalog.json",path);
            return new ByteArrayInputStream(body.get().getBytes(StandardCharsets.UTF_8));
        },(f,a)->{throw new AssertionError();});
        long now=System.currentTimeMillis();
        assertTrue(SceneNews.claim(p,now));
        assertFalse(SceneNews.claim(p,now+86399999));
        assertTrue(SceneNews.claim(p,now+86400000));
        transport.catalog(true);
        assertEquals(0,SceneNews.takeNotice(p));
        body.set(all);
        int delta=transport.catalog(true).size()-1;
        assertEquals(delta,SceneNews.takeNotice(p));
        assertEquals(0,SceneNews.takeNotice(new SceneStore(app).prefs));
        transport.catalog(true);
        assertEquals(0,SceneNews.takeNotice(p));
        assertEquals(delta,SceneNews.unread(p).size());
        body.set("broken");
        assertThrows(IOException.class,()->transport.catalog(true));
        assertEquals(all,p.getString("catalog",""));
        SceneNews.seen(p,SceneNews.unread(p));
        assertTrue(SceneNews.unread(p).isEmpty());
        SceneNews.toggle(p);
        assertFalse(SceneNews.claim(p,now+2*86400000L));
        assertTrue(store.local().isEmpty());
    }

    @Test public void weatherHomeAndRotationAreIndependent() throws Exception {
        seedAll();
        assertEquals("myvatn-aurora",store.landscape(2,0).id);
        assertEquals("cape-clouds",store.landscape(8,3).id);
        assertEquals("kukup-sunset",store.landscape(20,0).id);
        assertEquals("alaska-snow",store.landscape(14,85).id);
        assertEquals("london-rain",store.landscape(23,61).id);
        assertNull(store.landscape(9,-1));
        assertFalse(store.prefs.contains("last"));
        store.prefs.edit().putInt("mode",3).apply();
        assertEquals("rivendell",store.choose(7,61,false).id);
        assertFalse(store.prefs.contains("last"));
        assertEquals("rivendell",store.choose(7,61,true).id);
        assertEquals("cape-clouds",store.choose(7,61,true).id);
        for(int h:new int[]{0,5,6,11,12,17,18,22,23})
            assertTrue(store.choose(h,71,true).times.contains(SceneStore.period(h)));
        store.prefs.edit().putInt("mode",4).apply();
        assertEquals("alaska-snow",store.choose(7,71,false).id);
        assertEquals("london-rain",store.choose(12,95,true).id);
        store.prefs.edit().putBoolean("exclude.london-rain",true).apply();
        assertNull(store.landscape(22,61));
        assertEquals("rivendell",store.forRole(SceneStore.WAKE).id);
    }

    @Test public void weatherOnRealHomeViewDoesNotChangeWallpaperPreference() throws Exception {
        seedAll();
        SharedPreferences p=app.getSharedPreferences("MainActivity",0);
        p.edit().putBoolean("ocean_introduced",true).putInt("wallpaper_index",6)
            .putString("weather_city","Батайск").putBoolean("weather_visible",false)
            .putLong("weather_updated_at",System.currentTimeMillis()).putInt("weather_code",73)
            .putBoolean("auto_weather_wallpaper",true).apply();
        var ctrl=Robolectric.buildActivity(MainActivity.class).setup();
        var home=ctrl.get();
        Scene snow=getField(home,"weatherVideo");
        assertEquals("alaska-snow",snow.id);
        assertEquals(6,p.getInt("wallpaper_index",-1));
        ctrl.pause().stop();
        store.prefs.edit().putBoolean("exclude.alaska-snow",true).apply();
        ctrl.restart().start().resume().visible();
        assertNull(getField(home,"weatherVideo"));
        assertTrue((boolean)getField(home,"weatherSceneActive"));
        ctrl.pause().stop();
        p.edit().putBoolean("auto_weather_wallpaper",false).apply();
        ctrl.restart().start().resume().visible();
        assertFalse((boolean)getField(home,"weatherSceneActive"));
        assertEquals("rivendell",store.forRole(SceneStore.HOME).id);
        ctrl.pause().stop().destroy();
    }

    @Test public void translucentSettingsPreserveVideoUnlessSelectionChanged() throws Exception {
        seedAll();
        store.assign(SceneStore.HOME,store.installed("alaska-snow"));
        app.getSharedPreferences("MainActivity",0).edit().putBoolean("ocean_introduced",true).apply();
        var ctrl=Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity home=ctrl.get();
        Scene before=getField(home,"homeVideo");
        assertEquals("alaska-snow",before.id);
        ctrl.pause().resume();
        assertSame(before,getField(home,"homeVideo"));
        ctrl.pause();
        store.assign(SceneStore.HOME,store.installed("london-rain"));
        ctrl.resume();
        Scene after=getField(home,"homeVideo");
        assertEquals("london-rain",after.id);
        ctrl.pause().stop().destroy();
    }

    @Test public void settingsEntryAndCurrentWeatherProtection() throws Exception {
        seedAll();
        SharedPreferences home=app.getSharedPreferences("MainActivity",0);
        home.edit().putBoolean("auto_weather_wallpaper",true).putInt("weather_code",71)
                .putLong("weather_updated_at",System.currentTimeMillis()).apply();
        assertFalse(store.removable().stream().anyMatch(s->s.id.equals("alaska-snow")));
        var ctrl=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=ctrl.get();
        LinearLayout rows=getField(a.panel,"options");
        rows.getChildAt(1).performClick();
        View news=rows.findViewWithTag("sceneNews");
        news.performClick();
        assertFalse(SceneNews.enabled(store.prefs));
        news.performClick();
        assertTrue(SceneNews.enabled(store.prefs));
        View button=rows.findViewWithTag("saverStorage");
        button.requestFocusFromTouch();
        button.performClick();
        Intent launch=shadowOf(a).getNextStartedActivity();
        assertEquals(SceneLibraryActivity.class.getName(),launch.getComponent().getClassName());
        assertTrue(launch.getBooleanExtra(SceneLibraryActivity.STORAGE,false));
        ctrl.pause().stop().restart().start().resume().visible();
        idle();
        assertSame(button,rows.findFocus());
        ctrl.pause().stop().destroy();
    }

    @Test public void recheckBeforeClearing() throws Exception {
        seedAll();
        List<Scene> approved=store.removable();
        assertTrue(approved.size()>=5);
        store.assign(SceneStore.HOME,store.installed("alaska-snow"));
        store.assign(SceneStore.IDLE,store.installed("london-rain"));
        store.prefs.edit().putInt("mode",3).apply();
        assertEquals(0,store.clearUnused(approved));
        store.prefs.edit().putInt("mode",0).apply();
        assertTrue(store.clearUnused(approved)>0);
        assertEquals(3,store.local().size());
        assertEquals("rivendell",store.forRole(SceneStore.WAKE).id);
        assertEquals("alaska-snow",store.forRole(SceneStore.HOME).id);
        assertEquals("london-rain",store.forRole(SceneStore.IDLE).id);
    }

    @Test public void installedMetadataIsSharedButKeysAndFilesAreRechecked() throws Exception {
        Scene original=installSample(app);
        Scene parsed=store.installed(original.id);
        assertSame(parsed,new SceneStore(app).forRole(SceneStore.WAKE));
        String old=parsed.metadata;
        Scene update=SceneCatalog.fromMetadata(old.replace(parsed.sha,"1".repeat(64)));
        sparse(app,update);
        assertFalse(original.file(app).exists());
        assertEquals(update.sha,store.installed(original.id).sha);
        assertThrows(IOException.class,()->SceneCatalog.fromMetadata(old+","+old));
        store.prefs.edit().putString("installed."+original.id,"broken").apply();
        assertNull(store.installed(original.id));
        store.prefs.edit().putString("installed."+original.id,update.metadata).apply();
        assertEquals(update.sha,store.installed(original.id).sha);
        assertTrue(update.file(app).delete());
        assertNull(store.installed(original.id));
        assertTrue(store.local().isEmpty());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void storageFlow() throws Exception {
        int count=seedAll().size();
        SceneTransfer request=transfer(app);
        for(Scene scene:request.catalog()) assertNotNull(request.preview(scene,true,640));
        var ctrl=Robolectric.buildActivity(Library.class,new Intent(app,Library.class)
                .putExtra(SceneLibraryActivity.STORAGE,true)).setup();
        var screen=ctrl.get();
        ctrl.windowFocusChanged(true);
        Map<String,Bitmap> images=getField(screen,"images");
        for(int i=0;i<200 && images.size()<count;i++){Thread.sleep(15);idle();}
        assertEquals(count,images.size());
        LinearLayout rows=getField(screen,"rows");
        draw(screen,"storage");
        rows.getChildAt(0).performClick();
        draw(screen,"storage-confirm");
        assertTrue(rows.getChildAt(0).hasFocus());
        screen.onBackPressed();
        assertEquals(count,store.local().size());
        rows.getChildAt(0).performClick();
        rows.getChildAt(rows.getChildCount()-1).performClick();
        for(int i=0;i<100 && (boolean)getField(screen,"cleaning");i++){Thread.sleep(15);idle();}
        assertEquals(1,store.local().size());
        assertTrue(store.installed("rivendell").ready(app));
        assertTrue(rows.getChildAt(0).hasFocus());
        screen.onBackPressed();
        assertTrue(screen.isFinishing());
        ctrl.pause().stop().destroy();
    }

    static final File ROOT=new File("src/test/resources/scenes");
    static final File VIDEO=new File("src/androidTest/assets/valid.mp4");
    private static InputStream fixtureStream(String path) throws IOException {
        return new FileInputStream(path.endsWith("/video.mp4") ? VIDEO : new File(ROOT,path));
    }
    Application app=RuntimeEnvironment.getApplication();
    SceneStore store=new SceneStore(app);
    static String fixture() throws IOException {
        return new String(java.nio.file.Files.readAllBytes(new File(ROOT,"catalog.json").toPath()),StandardCharsets.UTF_8);
    }
    static Scene sample() throws Exception {return SceneCatalog.parse(fixture()).stream().filter(s->s.id.equals("rivendell")).findFirst().get();}
    static Scene installSample(Context c) throws Exception {
        Scene s=sample();
        sparse(c,s);
        return s;
    }
    static void sparse(Context c,Scene s) throws Exception {
        SceneStore.directory(c).mkdirs();
        try (RandomAccessFile file=new RandomAccessFile(s.file(c),"rw")) {file.setLength(s.bytes);}
        new SceneStore(c).register(s);
    }
    static SceneTransfer transfer(Context c) {
        return new SceneTransfer(c,SceneLibraryTest::fixtureStream,(file,audio)->file.length()>0);
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void offlineCatalogAndVerifiedTransfers() throws Exception {
        SceneTransfer request=transfer(app);
        List<Scene> all=request.catalog();
        Scene s=sample();
        assertEquals(SceneCatalog.parse(fixture()).size(),all.size());
        for (Scene entry:all) if (!entry.id.equals(s.id)) {
            request.download(entry,percent->{});
            assertTrue(entry.ready(app));
            assertTrue(store.remove(entry));
        }
        assertEquals(VIDEO.length(),s.bytes);
        assertTrue(s.audio);
        assertEquals(200,s.seconds);
        assertEquals(640,request.preview(s,true,640).getWidth());
        assertEquals(360,request.preview(s,false,640).getHeight());
        assertEquals(320,request.preview(s,false,320).getWidth());
        AtomicInteger last=new AtomicInteger();
        request.download(s,p->{assertTrue(p>=last.get());last.set(p);});
        assertEquals(100,last.get());
        assertEquals(s.bytes,new SceneStore(app).forRole(SceneStore.WAKE).file(app).length());
        assertEquals(1,store.local().size());
        assertEquals(all.size(),SceneCatalog.parse(store.prefs.getString("catalog","")).size());
        assertTrue(store.remove(s));
        assertNull(store.forRole(SceneStore.WAKE));
    }
    @Test public void rejectBadCatalog() throws Exception {
        String raw=fixture();
        for(String invalid:new String[]{raw+"{}",raw.replace("rivendell/video","../video"),
          raw.replace("rivendell/preview","https://example.org/preview"),raw.replace("rivendell","../abc"),
          raw.replace(Long.toString(sample().bytes),"999999999"),raw.replace(Long.toString(sample().bytes),"-12"),
          raw.replace("morning","morning\",\"morning"),raw.replace("cloudy","strange"),
          raw.replace("true","\"yes\""),raw.replace(Long.toString(sample().bytes),"1,\"sizeBytes\":1"),
          raw.replace("\"schemaVersion\": 1","\"schemaVersion\": 2"),
          "{\"schemaVersion\":1,\"items\":["+sample().metadata+","+sample().metadata+"]}"}) {
            assertThrows(IOException.class,()->SceneCatalog.parse(invalid));
        }
    }
    @Test public void staleRemovalCannotUnregisterNewerDownload() throws Exception {
        Scene old=installSample(app);
        store.assign(SceneStore.HOME,old);
        Scene replacement=SceneCatalog.fromMetadata(old.metadata.replace(old.sha,"0".repeat(64)));
        sparse(app,replacement);
        assertFalse(store.remove(old));
        assertEquals(replacement.sha,store.installed(old.id).sha);
        assertEquals(old.id,store.prefs.getString(SceneStore.HOME,null));
        assertTrue(replacement.ready(app));
        assertTrue(store.remove(replacement));
    }

    @Test public void invalidReplacementLeavesOldUsable() throws Exception {
        Scene old=installSample(app);
        Scene s=SceneCatalog.fromMetadata(old.metadata.replace(old.sha,"0".repeat(64)).replace(Long.toString(sample().bytes),"3"));
        for(String body:new String[]{"a","abc","abcd"}){
            SceneTransfer request=new SceneTransfer(app,p->new ByteArrayInputStream(body.getBytes()),(f,a)->true);
            assertThrows(IOException.class,()->request.download(s,n->{}));
        }
        SceneTransfer cancelled=transfer(app);
        assertThrows(InterruptedIOException.class,()->cancelled.download(old,n->cancelled.cancelled=true));
        SceneTransfer badDecoder=new SceneTransfer(app,SceneLibraryTest::fixtureStream,(f,a)->false);
        assertThrows(SceneTransfer.Problem.class,()->badDecoder.download(old,n->{}));
        assertThrows(SceneTransfer.Problem.class,()->SceneTransfer.checkSpace(1024,old.bytes));
        assertEquals(0,SceneStore.directory(app).listFiles(f->f.getName().endsWith(".part")).length);
        assertEquals(old.sha,store.installed(old.id).sha);
        assertFalse(s.ready(app));
    }
    @Test public void independentChoicesAndRotation() throws Exception {
        Scene first=installSample(app);
        Scene other=SceneCatalog.fromMetadata(first.metadata.replace("rivendell","snow-lake")
                .replace("morning","night").replace("clear","snow"));
        sparse(app,other);
        SharedPreferences home=app.getSharedPreferences("MainActivity",0);
        home.edit().putBoolean("auto_weather_wallpaper",true).apply();
        store.assign(SceneStore.HOME,other);
        assertEquals(6,home.getInt("wallpaper_index",0));
        assertFalse(home.getBoolean("auto_weather_wallpaper",true));
        assertEquals(first.id,store.forRole(SceneStore.WAKE).id);
        store.assign(SceneStore.WAKE,other);
        store.assign(SceneStore.IDLE,first);
        assertEquals(first.id,store.nextIdle(false).id);
        assertEquals(other.id,SceneStore.wakePreview(app,30).getStringExtra(WakeVideoActivity.EXTRA_PREVIEW));
        store.prefs.edit().putInt("mode",1).apply();
        assertEquals(first.id,store.nextIdle(false).id);
        assertEquals(first.id,store.nextIdle(true).id);
        assertEquals(other.id,store.nextIdle(true).id);
        store.prefs.edit().putInt("mode",2).apply();
        assertEquals(first.id,store.nextIdle(true).id);
        store.prefs.edit().putInt("mode",3).apply();
        assertEquals(other.id,store.choose(23,0,false).id);
        assertEquals(first.id,store.choose(7,0,false).id);
        store.prefs.edit().putInt("mode",4).apply();
        assertEquals(other.id,store.choose(7,71,false).id);
        assertEquals(first.id,store.choose(7,0,false).id);
        store.prefs.edit().putBoolean("exclude."+other.id,true).apply();
        assertEquals(first.id,store.choose(7,71,false).id);
        assertTrue(store.remove(other));
        assertEquals(first.id,store.forRole(SceneStore.WAKE).id);
        assertEquals(first.id,store.forRole(SceneStore.HOME).id);
    }

    public static class Library extends SceneLibraryActivity {
        volatile int checks;
        volatile boolean checkedOnMain;
        @Override long usableBytes() {
            checkedOnMain|=Looper.myLooper()==Looper.getMainLooper();
            checks++;
            return super.usableBytes();
        }
        @Override SceneTransfer newTransfer() {return transfer(this);}
    }
    private void awaitWrite(Library a) throws Exception {
        for(int i=0;i<200 && (boolean)getField(a,"cleaning");i++){Thread.sleep(10);idle();}
        assertFalse((boolean)getField(a,"cleaning"));
    }

    @Test public void storageNavigationReusesWorkerSnapshotAndRechecksSelection() throws Exception {
        Scene s=seedAll().get(0);
        var ctrl=Robolectric.buildActivity(Library.class,new Intent(app,Library.class)
                .putExtra(SceneLibraryActivity.STORAGE,true)).setup();
        Library a=ctrl.get();
        LinearLayout rows=getField(a,"rows");
        for(int i=0;i<200 && rows.getChildCount()==0;i++){Thread.sleep(10);idle();}
        assertTrue(rows.getChildCount()>2);
        rows.getChildAt(1).performClick();
        rows.getChildAt(2).performClick();
        awaitWrite(a);
        assertEquals(s.id,new SceneStore(app).selected(SceneStore.IDLE));
        a.onBackPressed();
        rows.getChildAt(1).performClick();
        assertEquals(1,a.checks);
        assertTrue(s.file(app).delete());
        rows.getChildAt(1).performClick();
        awaitWrite(a);
        assertEquals(2,a.checks);
        assertFalse(a.checkedOnMain);
        assertFalse(((Map<?,?>)getField(a,"installed")).containsKey(s.id));
        ctrl.pause().stop().destroy();
    }
    private void idle() {
        shadowOf(Looper.getMainLooper()).idleFor(80,TimeUnit.MILLISECONDS);
    }
    private void awaitSelected(Library a,String sha) throws Exception {
        for(int i=0;i<200 && !sha.equals(getField(a,"heroKey"));i++){Thread.sleep(10);idle();}
        assertEquals(sha,getField(a,"heroKey"));
        ImageView hero=getField(a,"hero");
        Bitmap bitmap=((android.graphics.drawable.BitmapDrawable)hero.getDrawable()).getBitmap();
        assertEquals(640,bitmap.getWidth());
        assertEquals(360,bitmap.getHeight());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void onlySelectedPreviewIsLarge() throws Exception {
        List<Scene> all=SceneCatalog.parse(fixture());
        var ctrl=Robolectric.buildActivity(Library.class).setup();
        Library a=ctrl.get();
        ctrl.windowFocusChanged(true);
        Map<String,Bitmap> images=getField(a,"images");
        for(int i=0;i<300 && images.size()<all.size();i++){Thread.sleep(15);idle();}
        assertEquals(all.size(),images.size());
        for(Bitmap b:images.values()){
            assertEquals(160,b.getWidth());
            assertEquals(90,b.getHeight());
        }
        awaitSelected(a,all.get(0).previewSha);
        LinearLayout rows=getField(a,"rows");
        for(int row:new int[]{1,2,3,1,2}) assertTrue(rows.getChildAt(row).requestFocusFromTouch());
        awaitSelected(a,all.get(2).previewSha);
        ImageView hero=getField(a,"hero");
        Map<String,List<ImageView>> thumbnails=getField(a,"thumbs");
        ImageView thumb=thumbnails.get(all.get(0).previewSha).get(0);
        android.graphics.drawable.Drawable loaded=thumb.getDrawable();
        ctrl.pause().stop();
        assertNull(hero.getDrawable());
        assertTrue(images.isEmpty());
        assertNotNull(thumb.getDrawable());
        assertNotSame(loaded,thumb.getDrawable());
        ctrl.restart().start().resume().visible();
        awaitSelected(a,all.get(2).previewSha);
        rows.getChildAt(2).performClick();
        a.onBackPressed();
        assertTrue(rows.getChildAt(2).hasFocus());
        awaitSelected(a,all.get(2).previewSha);
        Map<?,?> thumbs=getField(a,"thumbs");
        ctrl.pause().stop().destroy();
        assertTrue(images.isEmpty());
        assertTrue(thumbs.isEmpty());
        assertNull(hero.getDrawable());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void longLibraryReleasesOffscreenThumbnailsAndReloadsOnReturn() throws Exception {
        Scene first=sample();
        List<Scene> all=new ArrayList<>();
        for (int i=0;i<32;i++) {
            Scene scene=SceneCatalog.fromMetadata(first.metadata.replace("rivendell","scene-"+i)
                    .replace(first.previewSha,String.format(Locale.ROOT,"%064x",i)));
            sparse(app,scene);
            java.nio.file.Files.copy(new File(ROOT,first.preview).toPath(),SceneTransfer.previewFile(app,scene).toPath());
            all.add(scene);
        }
        var ctrl=Robolectric.buildActivity(Library.class,new Intent(app,Library.class)
                .putExtra(SceneLibraryActivity.STORAGE,true)).setup();
        Library a=ctrl.get();
        ctrl.windowFocusChanged(true);
        LinearLayout rows=getField(a,"rows");
        for(int n=0;n<200 && rows.getChildCount()<32;n++){Thread.sleep(10);idle();}
        assertTrue(rows.getChildCount()>=32);
        View root=a.findViewById(android.R.id.content);
        root.measure(View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY));
        root.layout(0,0,1920,1080);
        ScrollView scroll=getField(a,"scroll");
        Map<String,Bitmap> images=getField(a,"images");
        for (int i:new int[]{0,31,0}) {
            scroll.scrollTo(0,i==0?0:100000);
            String sha=all.get(i).previewSha;
            for (int n=0;n<200 && !images.containsKey(sha);n++) {Thread.sleep(10);idle();}
            assertTrue(images.containsKey(sha));
            assertFalse(images.containsKey(all.get(31-i).previewSha));
            assertTrue(images.size()<=24);
        }
        ctrl.pause().stop().destroy();
    }
    private void draw(Library library,String name) throws Exception {
        View root=library.findViewById(android.R.id.content);
        root.measure(View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY));
        root.layout(0,0,1920,1080);
        Bitmap b=Bitmap.createBitmap(1920,1080,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(b);
        c.drawBitmap(BitmapFactory.decodeResource(app.getResources(),R.drawable.nature_1),null,new Rect(0,0,1920,1080),null);
        root.draw(c);
        try(FileOutputStream file=new FileOutputStream(new File(System.getProperty("tv.previews"),name+".png"))){
            b.compress(Bitmap.CompressFormat.PNG,100,file);
        }
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void libraryFlow() throws Exception {
        var ctrl=Robolectric.buildActivity(Library.class).setup();
        var a=ctrl.get();
        ctrl.windowFocusChanged(true);
        Map<String,Bitmap> images=getField(a,"images");
        int count=SceneCatalog.parse(fixture()).size();
        for (int i=0;i<400 && images.size()<count;i++){Thread.sleep(15);idle();}
        idle();
        assertEquals(count,images.size());
        LinearLayout rows=getField(a,"rows");
        awaitSelected(a,sample().previewSha);
        assertEquals("rivendell",rows.getChildAt(0).getTag());
        draw(a,"library");
        assertTrue(rows.getChildAt(0).hasFocus());
        rows.getChildAt(0).performClick();
        rows.getChildAt(0).performClick();
        for(int i=0;i<400 && getField(a,"transfer")!=null;i++){Thread.sleep(15);idle();}
        idle();
        assertNotNull(store.installed("rivendell"));
        assertEquals("",((TextView)getField(a,"message")).getText().toString());
        draw(a,"actions");
        rows.getChildAt(0).performClick();
        assertEquals("rivendell",shadowOf(a).getNextStartedActivity().getStringExtra(WakeVideoActivity.EXTRA_PREVIEW));
        ctrl.pause().stop().restart().start().resume().visible();
        idle();
        assertTrue(rows.getChildAt(0).hasFocus());
        rows.getChildAt(5).performClick();
        rows.getChildAt(0).performClick();
        assertNotNull(store.installed("rivendell"));
        rows.getChildAt(5).performClick();
        rows.getChildAt(1).performClick();
        awaitWrite(a);
        assertNull(store.installed("rivendell"));
        a.onBackPressed();
        assertTrue(a.isFinishing());
        ctrl.pause().stop().destroy();
    }
}
