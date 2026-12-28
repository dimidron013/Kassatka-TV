package tv.nature.home;

import android.app.Application;
import android.content.Intent;
import android.media.MediaPlayer;
import android.view.KeyEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
public class WakeVideoTest {
    private final Application app=RuntimeEnvironment.getApplication();

    private void info(WakeVideoActivity a,MediaPlayer source,int event) {
        callInstanceMethod(a,"videoInfo",ClassParameter.from(MediaPlayer.class,source),
                ClassParameter.from(int.class,event),ClassParameter.from(int.class,0));
    }

    @Test public void onlyFirstFrameFromCurrentPlayerReleasesPosterAndControlsRemain() throws Exception {
        SceneLibraryTest.installSample(app);
        var ctrl=Robolectric.buildActivity(WakeVideoActivity.class).create();
        WakeVideoActivity a=ctrl.get();
        ImageView poster=getField(a,"poster");
        SurfaceView video=getField(a,"video");
        ViewGroup root=(ViewGroup)poster.getParent();
        assertSame(video,root.getChildAt(0));
        assertSame(poster,root.getChildAt(1));
        assertEquals(3,root.getChildCount());
        MediaPlayer current=new MediaPlayer(),old=new MediaPlayer();
        setField(a,"player",current);
        info(a,old,MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START);
        old.release();
        info(a,current,MediaPlayer.MEDIA_INFO_BUFFERING_START);
        assertNotNull(poster.getDrawable());
        info(a,current,MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START);
        assertEquals(View.GONE,poster.getVisibility());
        assertNull(poster.getDrawable());
        assertEquals(View.VISIBLE,root.getChildAt(2).getVisibility());
        callInstanceMethod(a,"failedVideo",ClassParameter.from(String.class,"test"));
        assertNotNull(poster.getDrawable());
        assertEquals(View.VISIBLE,poster.getVisibility());
        assertEquals(View.GONE,video.getVisibility());
        assertNull(getField(a,"player"));
        assertFalse((boolean)getField(a,"chime"));
        ctrl.destroy();
    }

    @Test public void noDownloadStillProvidesOfflineWakeButNeverSoundsAnIdleSaver() {
        Intent wake=new Intent(app,WakeVideoActivity.class).putExtra("wake_video_volume",25);
        var ctrl=Robolectric.buildActivity(WakeVideoActivity.class,wake).create();
        WakeVideoActivity a=ctrl.get();
        assertNull(getField(a,"video"));
        assertTrue((boolean)getField(a,"chime"));
        assertNotNull(((ImageView)getField(a,"poster")).getDrawable());
        ctrl.destroy();
        Intent idle=IdleSaver.intent(app,"home").putExtra("wake_video_volume",25);
        var saver=Robolectric.buildActivity(WakeVideoActivity.class,idle).create();
        assertFalse((boolean)getField(saver.get(),"chime"));
        assertTrue(WakeVideoActivity.isScreensaverShowing());
        assertTrue(saver.get().dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_LEFT)));
        assertTrue(saver.get().isFinishing());
        saver.destroy();
        assertFalse(WakeVideoActivity.isScreensaverShowing());
    }

    @Test public void previewBuildsOnlyTheSurfaceAndPosterAndDoesNotAdvancePlaylist() throws Exception {
        SceneCatalog.Scene sample=SceneLibraryTest.installSample(app);
        SceneStore store=new SceneStore(app);
        store.prefs.edit().putInt("mode",1).apply();
        Intent preview=new Intent(app,WakeVideoActivity.class).putExtra(WakeVideoActivity.EXTRA_PREVIEW,sample.id);
        var ctrl=Robolectric.buildActivity(WakeVideoActivity.class,preview).create();
        ImageView poster=getField(ctrl.get(),"poster");
        assertEquals(2,((ViewGroup)poster.getParent()).getChildCount());
        assertFalse(store.prefs.contains("last"));
        assertFalse(WakeVideoActivity.isScreensaverShowing());
        ctrl.destroy();
    }
}
