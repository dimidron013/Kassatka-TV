package tv.nature.home;

import static org.junit.Assert.*;

import android.app.Application;
import android.os.Build;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={26,28},application=Application.class)
public class ExitLegacyApiTest {
    @Test public void legacyAndroidRetainsJavaExceptionAndContextWithoutExitInfo() {
        String sid="0123456789abcdef";
        ExitHistory.Start current=new ExitHistory.Start("aaaaaaaaaaaaaaaa",2000,1100,0,40,"4.23",212,Build.VERSION.SDK_INT);
        assertTrue(ProcessExitReader.read(RuntimeEnvironment.getApplication(),current).isEmpty());
        ExitHistory h=new ExitHistory();
        h.start(new ExitHistory.Start(sid,1000,100,0,39,"4.23",212,Build.VERSION.SDK_INT));
        h.start(current);
        String report=h.blocks("unsupported",Collections.singletonMap(sid,"CRASH 4.23 SDK="+Build.VERSION.SDK_INT
                +" java.lang.IllegalStateException sid="+sid+" thread=main"),Collections.singletonMap(sid,"Screen home")).get(0);
        assertTrue(report.contains("source=java reason=JAVA_EXCEPTION"));
        assertTrue(report.contains("history=unsupported"));
        assertTrue(report.contains("Screen home"));
    }
}
