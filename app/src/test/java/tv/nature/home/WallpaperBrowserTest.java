package tv.nature.home;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Environment;
import android.os.Looper;
import android.os.storage.StorageManager;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import android.graphics.Bitmap;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.StorageVolumeBuilder;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.getField;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, application=Application.class, qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class WallpaperBrowserTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private ActivityController<WallpaperLibraryActivity> panel;
    private WallpaperLibraryActivity activity;

    @Before public void setup() {
        panel = Robolectric.buildActivity(WallpaperLibraryActivity.class).setup();
        activity = panel.get();
    }

    @After public void close() {
        panel.pause().stop().destroy();
    }

    private LinearLayout rows() { return getField(activity, "rows"); }

    private void waitForBrowser() throws Exception {
        ExecutorService browser = getField(activity, "browser");
        browser.submit(() -> {}).get(5, TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void openSources() throws Exception {
        rows().getChildAt(3).performClick();
        waitForBrowser();
        assertNull(shadowOf(activity).getNextStartedActivityForResult());
        assertNull(shadowOf(activity).getLastRequestedPermission());
    }

    private View find(String prefix) {
        for (int i = 0; i < rows().getChildCount(); i++) {
            View view = rows().getChildAt(i);
            if (view instanceof LinearLayout && ((TextView) ((LinearLayout) view).getChildAt(0))
                    .getText().toString().startsWith(prefix)) return view;
        }
        return null;
    }

    private void mount(File directory) {
        var storage = shadowOf(activity.getSystemService(StorageManager.class));
        storage.addStorageVolume(new StorageVolumeBuilder("vol", directory, "TEST",
                android.os.Process.myUserHandle(), Environment.MEDIA_MOUNTED_READ_ONLY)
                .setIsEmulated(false).setIsRemovable(true).setIsPrimary(false)
                .setFsUuid("BEAF-1234").build());
    }

    @Test public void android9ListsReadOnlyUsbAndDenialKeepsSourcesOpen() throws Exception {
        mount(temp.getRoot());
        openSources();
        assertSame(rows().getChildAt(0), find("USB · TEST"));
        rows().getChildAt(0).performClick();
        assertNotNull(shadowOf(activity).getLastRequestedPermission());
        activity.onRequestPermissionsResult(10, new String[]{Manifest.permission.READ_EXTERNAL_STORAGE},
                new int[]{PackageManager.PERMISSION_DENIED});
        assertNotNull(find("USB · TEST"));
        assertEquals(activity.getString(R.string.ui_allow_tv_file_access_to),
                ((TextView) getField(activity, "subtitle")).getText());
        activity.onBackPressed();
        assertTrue(rows().getChildAt(3).hasFocus());
    }

    @Test public void systemPickerStubOrUserCancellationNeverLoops() throws Exception {
        ResolveInfo result = new ResolveInfo();
        result.activityInfo = new ActivityInfo();
        result.activityInfo.name = "Picker";
        result.activityInfo.packageName = "example.picker";
        result.activityInfo.exported = true;
        shadowOf(activity.getPackageManager()).addResolveInfoForIntent(
                new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),
                result);
        openSources();
        View picker = find(activity.getString(R.string.ui_choose_file) + " · Android");
        assertNotNull(picker);
        picker.performClick();
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, shadowOf(activity).getNextStartedActivityForResult().intent.getAction());
        activity.onActivityResult(11, Activity.RESULT_CANCELED, null);
        activity.onActivityResult(11, Activity.RESULT_OK, new Intent());
        assertNotNull(find(activity.getString(R.string.ui_tv_downloads)));
        assertNull(shadowOf(activity).getNextStartedActivityForResult());
        assertFalse(activity.isFinishing());
    }

    @Test public void volumeListSurvivesUnavailableStorageAndDeduplicatesFallback() throws Exception {
        assertEquals("USB",WallpaperFiles.usbLabel("USB · USB"));
        assertEquals("USB · 32 GB",WallpaperFiles.usbLabel("usb · 32 GB"));
        File usb = temp.newFolder("USB1");
        temp.newFolder("emulated");
        temp.newFolder("self");
        var drives = List.of(new UsbSettings.Drive("id", "TEST", usb, null, false));
        assertEquals("USB · TEST", WallpaperFiles.usb(drives, new File(temp.getRoot(), "missing")).get(usb));
        assertEquals(1, WallpaperFiles.usb(drives, temp.getRoot()).size());
        assertTrue(WallpaperFiles.usb(List.of(), temp.getRoot()).containsKey(usb));
    }

    @Test public void browserDiagnosticsOmitFileNames() {
        String time = "2026-12-25 12:55:44 ";
        String log = new DiagnosticReport(time + "Wallpaper browser usb=1\n"
                + time + "Wallpaper browser folder unavailable\n"
                + time + "Wallpaper browser folder unavailable /storage/private/photo.jpg\n",
                "other", "connected").log;
        assertTrue(log.contains("usb=1"));
        assertTrue(log.contains("folder unavailable"));
        assertFalse(log.contains("private"));
    }

    @Test @Config(sdk=34) public void disconnectedDriveCanBeLeftWithoutLaunchingPicker() throws Exception {
        mount(new File(temp.getRoot(), "removed"));
        shadowOf(activity.getApplication()).grantPermissions(Manifest.permission.READ_MEDIA_VIDEO);
        openSources();
        find("USB · TEST").performClick();
        waitForBrowser();
        assertTrue(((TextView) getField(activity, "subtitle")).getText().toString()
                .startsWith(activity.getString(R.string.ui_cannot_open_folder)));
        rows().getChildAt(0).performClick();
        waitForBrowser();
        assertNotNull(find(activity.getString(R.string.ui_tv_pictures)));
        assertNull(shadowOf(activity).getNextStartedActivityForResult());
    }

    @Test @Config(sdk=34) public void refreshFindsNewDriveAndFilesPastTheFirstHundred() throws Exception {
        shadowOf(activity.getApplication()).grantPermissions(Manifest.permission.READ_MEDIA_IMAGES);
        openSources();
        assertNull(find("USB · TEST"));
        for (int i = 0; i < 100; i++) temp.newFile("image" + i + ".jpg");
        temp.newFile("z-last.webp");
        mount(temp.getRoot());
        find(activity.getString(R.string.ui_refresh_list)).performClick();
        waitForBrowser();
        find("USB · TEST").performClick();
        waitForBrowser();
        find("…").performClick();
        find("…").performClick();
        assertTrue(find("z-last.webp").hasFocus());
    }

    @Test @Config(sdk=34) public void importFromUsbCopiesImageAndSelectsIt() throws Exception {
        File directory = temp.newFolder("Photos");
        File image = new File(directory, "photo.jpg");
        try (FileOutputStream stream = new FileOutputStream(image)) {
            assertTrue(Bitmap.createBitmap(800, 450, Bitmap.Config.ARGB_8888)
                    .compress(Bitmap.CompressFormat.JPEG, 90, stream));
        }
        Files.createFile(new File(directory, "hidden.txt").toPath());
        mount(temp.getRoot());
        openSources();
        find("USB · TEST").performClick();
        assertEquals(10, shadowOf(activity).getNextStartedActivityForResult().requestCode);
        shadowOf(activity.getApplication()).grantPermissions(Manifest.permission.READ_MEDIA_IMAGES);
        activity.onRequestPermissionsResult(10,
                new String[]{Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO},
                new int[]{PackageManager.PERMISSION_GRANTED, PackageManager.PERMISSION_DENIED});
        waitForBrowser();
        find("Photos").performClick();
        waitForBrowser();
        assertNull(find("hidden.txt"));
        activity.onBackPressed();
        waitForBrowser();
        assertTrue(find("Photos").hasFocus());
        activity.onBackPressed();
        waitForBrowser();
        assertTrue(find("USB · TEST").hasFocus());
        assertNull(shadowOf(activity).getNextStartedActivityForResult());
        find("USB · TEST").performClick();
        waitForBrowser();
        find("Photos").performClick();
        waitForBrowser();
        find("photo.jpg").performClick();
        for (int i = 0; i < 250 && (boolean) getField(activity, "busy"); i++) {
            Thread.sleep(10);
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertTrue(((TextView) getField(activity, "subtitle")).getText().toString(), activity.isFinishing());
        var entry = new WallpaperLibrary(activity).list().get(0);
        assertNotEquals(image, entry.file);
        assertArrayEquals(Files.readAllBytes(image.toPath()), Files.readAllBytes(entry.file.toPath()));
        assertEquals(WallpaperLibrary.BUILTIN_COUNT,
                activity.getSharedPreferences("MainActivity", 0).getInt("wallpaper_index", -1));
    }
}
