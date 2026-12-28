package tv.nature.home;

import android.app.Application;
import android.content.ComponentCallbacks2;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import java.util.ArrayDeque;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
public class CatalogIndexTest {
    private final Application app=RuntimeEnvironment.getApplication();
    private final ArrayDeque<Runnable> queued=new ArrayDeque<>();
    private int changes;
    private final CatalogIndex index=new CatalogIndex(app,queued::add,new Handler(Looper.getMainLooper()),()->changes++);

    private void apps(String title,String sourceDir) {
        ResolveInfo result=new ResolveInfo();
        ActivityInfo info=new ActivityInfo();
        info.packageName="test.catalog";
        info.name="test.catalog.Launcher";
        info.exported=true;
        info.applicationInfo=new ApplicationInfo();
        info.applicationInfo.sourceDir=sourceDir;
        info.applicationInfo.packageName=info.packageName;
        result.activityInfo=info;
        result.isDefault=true;
        result.nonLocalizedLabel=title;
        shadowOf(app.getPackageManager()).setResolveInfosForIntent(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),List.of(result));
    }

    private void finish() {
        queued.remove().run();
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void coldLoadCoalescesAndPendingInstallCannotPublishStaleEntry() {
        apps("Original","/original.apk");
        index.ensureLoaded();
        index.ensureLoaded();
        assertNull(index.entries());
        assertEquals(1,queued.size());
        queued.remove().run();
        apps("Replacement","/replacement.apk");
        index.refresh();
        index.refresh();
        shadowOf(Looper.getMainLooper()).idle();
        assertNull(index.entries());
        assertEquals(1,queued.size());
        finish();
        assertEquals(1,changes);
        assertEquals("Replacement",index.entries().get(0).name);
        index.ensureLoaded();
        assertTrue(queued.isEmpty());
    }

    @Test public void unchangedResumeKeepsSameMetadataAndCloseDropsPendingResult() {
        apps("Original","/original.apk");
        index.refresh();
        finish();
        List<CatalogIndex.Entry> first=index.entries();
        index.refresh();
        finish();
        assertSame(first,index.entries());
        assertEquals(1,changes);
        apps("Original","/replaced.apk");
        index.refresh();
        finish();
        assertEquals(2,changes);
        apps("Updated","/replaced.apk");
        index.refresh();
        finish();
        assertEquals(3,changes);
        index.refresh();
        index.close();
        finish();
        assertNull(index.entries());
        assertEquals(3,changes);
    }

    @Test public void releasesCachedImagesWithoutRecyclingAttachedArtwork() {
        AppIconLoader loader=new AppIconLoader(app);
        try {
            LruCache<String,Bitmap> images=ReflectionHelpers.getField(loader,"cache");
            Bitmap visible=Bitmap.createBitmap(512,512,Bitmap.Config.ARGB_8888);
            for(int i=0;i<4;i++) images.put("art"+i,visible);
            loader.trimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN);
            assertTrue(images.size()<=2*1024*1024);
            loader.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW);
            assertEquals(0,images.size());
            assertFalse(visible.isRecycled());
        } finally { loader.close(); }
    }
}
