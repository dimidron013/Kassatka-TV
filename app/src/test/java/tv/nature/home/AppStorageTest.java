package tv.nature.home;

import android.app.Activity;
import android.app.Application;
import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Looper;
import android.os.Process;
import android.os.storage.StorageManager;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayDeque;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, application=Application.class, qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class AppStorageTest {
    Activity activity;
    ApplicationInfo info;
    TileMenu menu;
    ArrayDeque<Runnable> jobs=new ArrayDeque<>();

    @Before public void setup() {
        activity=Robolectric.buildActivity(Activity.class).setup().get();
        PackageInfo pkg=new PackageInfo();
        info=new ApplicationInfo();
        info.packageName=pkg.packageName="tv.test.example";
        info.storageUuid=StorageManager.UUID_DEFAULT;
        info.uid=10044;
        pkg.applicationInfo=info;
        shadowOf(activity.getPackageManager()).installPackage(pkg);
        menu=new TileMenu(activity,"Example",-1,0,false,info.packageName,new TileMenu.Actions() {
            public void pin(){fail();}
            public void move(){fail();}
            public void visibility(){fail();}
            public void launch(){fail();}
            public void close(){fail();}
        },jobs::add);
        activity.setContentView(menu);
        row("properties").performClick();
    }

    TextView row(String field) { return getField(menu,field); }
    void complete() { jobs.remove().run(); shadowOf(Looper.getMainLooper()).idle(); }

    @Test public void showsActualBytesAndRejectsPackageReplacement() {
        StorageStats stats=callConstructor(StorageStats.class);
        setField(stats,"codeBytes",1280000L);
        setField(stats,"dataBytes",856000L);
        setField(stats,"cacheBytes",820000L);
        shadowOf(activity.getSystemService(StorageStatsManager.class))
            .addStorageStats(info.storageUuid,info.packageName,Process.myUserHandle(),stats);
        AppStorage disk=getField(menu,"disk");
        assertEquals(2136000,disk.read().total);
        complete();
        StorageMeter meter=getField(menu,"meter");
        assertEquals(5,meter.getChildCount());
        assertEquals(3,((LinearLayout)meter.getChildAt(1)).getChildCount());
        assertEquals(View.GONE,row("clean").getVisibility());
        ApplicationInfo stale=new ApplicationInfo(info);
        stale.uid++;
        assertNull(new AppStorage(activity,stale).read());
    }

    @Test public void missingAccessIsNotZeroAndLateResultCannotReopenMenu() {
        complete();
        assertNull(getField(menu,"meter"));
        assertTrue(row("status").isShown());
        assertEquals(View.GONE,row("clean").getVisibility());
        menu.back();
        row("properties").performClick();
        menu.back();
        complete();
        assertNull(getField(menu,"details"));
        assertSame(row("properties"),menu.findFocus());
        assertNull(shadowOf(activity).getNextStartedActivity());
    }

    private class Fake extends AppStorage {
        boolean allowed=true;
        int calls;
        Fake(){super(activity,info);}
        @Override boolean canRequestRoot(){return true;}
        @Override Sizes read(){return new Sizes(3000,4000,calls>0 && allowed ? 500 : 3000);}
        @Override boolean submit(){calls++;return allowed;}
    }

    @Test public void confirmationDefaultsToCancelAndSuccessRemeasures() {
        Fake fake=new Fake();
        setField(menu,"disk",fake);
        setField(menu,"granting",true);
        menu.resumeStorage();
        complete();complete();
        assertTrue(row("clean").isShown());
        row("clean").performClick();
        assertEquals(activity.getString(R.string.ui_cancel),((TextView)menu.findFocus()).getText());
        menu.back();
        assertEquals(0,fake.calls);
        assertSame(row("clean"),menu.findFocus());
        row("clean").performClick();
        LinearLayout confirmation=getField(menu,"confirmation");
        View accept=confirmation.getChildAt(confirmation.getChildCount()-1);
        accept.performClick();accept.performClick();
        assertTrue(menu.waitingForStorage());
        assertEquals(1,jobs.size());
        complete();
        assertFalse(menu.waitingForStorage());
        assertEquals(1,fake.calls);
        assertTrue(row("status").getText().toString().startsWith("Освобождено"));
        assertNull(shadowOf(activity).getNextStartedActivity());
    }

    @Test public void noSuccessOnDenialOrMissingAccess() {
        Fake fake=new Fake();
        fake.allowed=false;
        assertEquals(0,fake.clear().freed);
        assertEquals(1,fake.calls);
        AppStorage disk=getField(menu,"disk");
        assertEquals(0,disk.clear().freed);
    }
}
