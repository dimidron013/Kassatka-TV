package tv.nature.home;

import android.app.Application;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.getField;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={28,34}, application=Application.class, qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class VolumeKeyWindowTest {
    final Application app=RuntimeEnvironment.getApplication();
    int pauses,returns;
    boolean busy,fail;
    final VolumeKeyWindow window=new VolumeKeyWindow(new VolumeKeyWindow.Filter(){
        public boolean busy(){return busy;}
        public boolean request(boolean enabled){if(enabled) returns++; else pauses++;return !fail;}
    },new Handler(Looper.getMainLooper()));
    void advance(int millis){shadowOf(Looper.getMainLooper()).idleFor(millis,TimeUnit.MILLISECONDS);}
    @After public void cleanup(){window.destroy(app);}
    @Test public void disabledByDefaultAndOnlyMusic(){
        Intent signal=new Intent(VolumeKeyWindow.ACTION).putExtra(VolumeKeyWindow.STREAM,AudioManager.STREAM_MUSIC);
        window.configure(app);
        window.onReceive(app,signal);
        assertEquals(0,pauses);
        RemoteButtonConfig.prefs(app).edit().putBoolean(VolumeKeyWindow.ENABLED,true).apply();
        window.configure(app);
        window.onReceive(app,new Intent(VolumeKeyWindow.ACTION).putExtra(VolumeKeyWindow.STREAM,4));
        busy=true;
        window.onReceive(app,signal);
        assertEquals(0,pauses);
        busy=false;
        window.onReceive(app,signal);
        assertEquals(1,pauses);
        advance(1200);
        window.onReceive(app,signal);
        advance(1400);
        assertEquals(0,returns);
        advance(410);
        assertEquals(1,returns);
        assertEquals(1,pauses);
    }
    @Test public void testReturnsAtTimeout(){
        assertTrue(window.startTest());
        window.onVolumeChange();
        advance(59999);
        assertTrue(window.testing());
        advance(1);
        assertEquals(1,returns);
        assertFalse(window.testing());
        window.restore();
        assertEquals(1,returns);
    }
    @Test public void retryAndLimit(){
        for(int i=0;i<12;i++){
            window.onVolumeChange();
            if(i==11) fail=true;
            advance(1000);
        }
        assertEquals(1,pauses);
        assertEquals(1,returns);
        fail=false;
        advance(1010);
        assertEquals(2,returns);
        window.onVolumeChange();
        window.close(app);
        assertEquals(3,returns);
        advance(3000);
        assertEquals(3,returns);
    }
    @Test public void menuPreservesAssignments(){
        RemoteButtonConfig.setAction(app,"home","home");
        RemoteButtonConfig.setAction(app,"93:1:265:165","timers");
        var ctrl=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=ctrl.get();
        LinearLayout rows=getField(a.panel,"options");
        rows.getChildAt(2).performClick();
        assertFalse(VolumeKeyWindow.enabled(a));
        rows.getChildAt(2).performClick();
        assertTrue(VolumeKeyWindow.enabled(a));
        rows.getChildAt(2).performClick();
        assertFalse(VolumeKeyWindow.enabled(a));
        assertEquals("home",RemoteButtonConfig.action(a,"home"));
        assertEquals("timers",RemoteButtonConfig.action(a,"93:1:265:165"));
        ctrl.pause().stop().destroy();
    }
}
