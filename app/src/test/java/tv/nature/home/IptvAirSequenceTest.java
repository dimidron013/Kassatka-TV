package tv.nature.home;

import android.app.Application;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static android.view.KeyEvent.*;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class IptvAirSequenceTest {
    private IptvPanel p;
    private List<IptvStore.Channel> channels;
    private Application app;

    @Before public void init(){
        app=RuntimeEnvironment.getApplication();
        channels=new ArrayList<>();
        for(int i=1;i<=100;i++)channels.add(new IptvStore.Channel("ch"+i,"Channel "+i,"https://tv.example/"+i,"","",""));
        p=new IptvPanel(app,1280,720,560,channels,"ch3",()->fail("Closed"),()->fail("Left"));
        p.start();
    }
    @After public void close(){p.dispose();}
    @Test public void workingSliceRestoresOrderWithoutEditingFavorites(){
        IptvAvailability.observe(channels.get(2).id,true,IptvStore.revision());
        IptvAvailability.observe(channels.get(8).id,true,IptvStore.revision());
        for(int count:new int[]{2,100}){
            p.openMenu();
            IptvAirMenu menu=getField(p,"menu");
            callInstanceMethod(p,"toggleWorking",ClassParameter.from(IptvAirMenu.class,menu));
            assertEquals(count,((List<?>)getField(p,"channels")).size());
            assertEquals("ch3",p.selection());
            assertEquals(100,channels.size());
        }
    }
    private void press(int code){
        assertTrue(p.key(new KeyEvent(ACTION_DOWN,code)));
        assertTrue(p.key(new KeyEvent(ACTION_UP,code)));
    }
    private void run(String name){((Runnable)getField(p,name)).run();}
    private boolean full(){return getField(p,"full");}
    @Test public void delayedNumberAndCancelDoNotStealMode(){
        press(KEYCODE_1);
        assertEquals("ch3",p.selection());
        press(KEYCODE_NUMPAD_2);
        press(KEYCODE_ENTER);
        assertEquals("ch12",p.selection());
        assertFalse(full());
        press(KEYCODE_DPAD_CENTER);
        press(KEYCODE_0);
        press(KEYCODE_NUMPAD_ENTER);
        assertTrue(full());
        assertEquals("ch12",p.selection());
        press(KEYCODE_9);press(KEYCODE_BACK);run("applyDigits");
        assertEquals("ch12",p.selection());
        press(KEYCODE_1);
        run("applyDigits");
        assertEquals("ch1",p.selection());
        assertTrue(full());
        press(KEYCODE_9);press(KEYCODE_9);press(KEYCODE_9);run("applyDigits");
        assertEquals("ch1",p.selection());
    }
    @Test public void holdAndCancellationPreserveVideoAndMode(){
        Object player=getField(p,"output");
        p.key(new KeyEvent(ACTION_DOWN,KEYCODE_ENTER));
        assertFalse(full());
        run("hold");
        p.key(new KeyEvent(ACTION_UP,KEYCODE_ENTER));
        assertNotNull(p.findViewWithTag("iptvAirMenu"));
        press(KEYCODE_CHANNEL_UP);
        press(KEYCODE_DPAD_DOWN);
        press(KEYCODE_DPAD_CENTER);
        assertTrue((boolean)getField(p,"keypad"));
        press(KEYCODE_NUMPAD_1);
        press(KEYCODE_2);
        run("hold");
        assertEquals("ch3",p.selection());
        press(KEYCODE_BACK);
        press(KEYCODE_BACK);
        assertNull(p.findViewWithTag("iptvAirMenu"));
        assertSame(player,getField(p,"output"));
        assertFalse(full());
        p.key(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_CENTER));
        p.onWindowFocusChanged(false);
        p.key(new KeyEvent(ACTION_UP,KEYCODE_DPAD_CENTER));
        assertFalse(full());
        p.key(new KeyEvent(ACTION_DOWN,KEYCODE_ENTER));
        p.key(KeyEvent.changeFlags(new KeyEvent(ACTION_UP,KEYCODE_ENTER),FLAG_CANCELED));
        assertFalse(full());
        assertFalse(p.key(new KeyEvent(ACTION_DOWN,KEYCODE_MENU)));
        assertFalse(p.key(new KeyEvent(ACTION_DOWN,KEYCODE_HOME)));
    }
    @Test public void lastOnlyCommitsAnotherConfirmedFrame(){
        IptvHistory h=getField(p,"history");
        setField(p,"ready",true);
        press(KEYCODE_DPAD_CENTER);
        assertEquals("ch3",h.current().id);
        press(KEYCODE_CHANNEL_DOWN);
        assertNull(h.previous());
        setField(p,"ready",true);
        run("viewed");
        assertEquals("ch3",h.previous().id);
        press(KEYCODE_LAST_CHANNEL);
        assertEquals("ch3",p.selection());
        assertEquals("ch4",h.current().id);
        press(KEYCODE_LAST_CHANNEL);
        assertEquals("ch3",p.selection());
        assertSame(channels.get(3),h.current());
        setField(p,"ready",true);
        setField(p,"previousPending",false);
        run("viewed");
        press(KEYCODE_LAST_CHANNEL);
        assertEquals("ch4",p.selection());
    }
    @Test public void hundredMovesPreserveRowIdentity(){
        ImageView[] logos=getField(p,"logos");
        View output=getField(p,"output");
        press(KEYCODE_DPAD_CENTER);
        for(int i=0;i<100;i++){
            press(KEYCODE_CHANNEL_DOWN);
            assertSame(output,getField(p,"output"));
            assertSame(logos,getField(p,"logos"));
            assertEquals("ch"+((i+3)%100+1),p.selection());
        }
        assertFalse(p.key(new KeyEvent(ACTION_DOWN,KEYCODE_VOLUME_UP)));
    }
}
