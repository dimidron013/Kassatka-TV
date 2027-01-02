package tv.nature.home;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.widget.FrameLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={26,34},application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class ReadabilityTest {
    private final Application app=RuntimeEnvironment.getApplication();

    @Test public void scaleHasThreeStepsAndIgnoresInvalidValues(){
        TvReadability.select(app,0);
        assertEquals(1f,TvReadability.scale(app),.001f);
        TvReadability.select(app,1);
        assertEquals(1.1f,TvReadability.scale(app),.001f);
        TvReadability.select(app,2);
        TvReadability.select(app,3);
        assertEquals(1.2f,TvReadability.scale(app),.001f);
    }

    @Test public void guideCancellationIsForwardedAndCommitIsProtected(){
        FrameLayout root=new FrameLayout(app);
        GuideProgress p=new GuideProgress(root,()->false,()->{});
        java.util.function.BooleanSupplier guard=GuideProgress.guard(p,()->false);
        GuideProgress.report(guard,GuideProgress.READ,5000);
        assertTrue(p.cancel());
        assertTrue(guard.getAsBoolean());
        p.dismiss();
        assertEquals(0,root.getChildCount());
        GuideProgress second=new GuideProgress(root,()->false,()->{});
        GuideProgress.report(GuideProgress.guard(second,()->false),GuideProgress.SAVE,6000);
        assertFalse(second.cancel());
        assertFalse(second.getAsBoolean());
        second.dismiss();
        assertEquals(0,root.getChildCount());
    }

    @Test public void backgroundRefreshReportsOnlyBeforeCancellation(){
        int[] last={0,0};
        boolean[] cancelled={false};
        GuideProgress.Background job=new GuideProgress.Background(){
            @Override public boolean getAsBoolean(){return cancelled[0];}
            @Override public void stage(int label,int count){last[0]=label;last[1]=count;}
        };
        GuideProgress.report(job,GuideProgress.READ,15000);
        assertArrayEquals(new int[]{R.string.read_parse,15000},last);
        cancelled[0]=true;
        GuideProgress.report(job,GuideProgress.MATCH,30000);
        assertArrayEquals(new int[]{R.string.read_parse,15000},last);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void onlyBrightCornerIsDimmedAndCenterIsPreserved(){
        Bitmap photo=Bitmap.createBitmap(320,180,Bitmap.Config.ARGB_8888);
        photo.eraseColor(Color.WHITE);
        WallpaperPhotos.contrast(photo);
        assertTrue(Color.red(photo.getPixel(270,12))<230);
        assertEquals(Color.WHITE,photo.getPixel(160,90));
        photo.eraseColor(0xff192838);
        WallpaperPhotos.contrast(photo);
        assertEquals(0xff192838,photo.getPixel(270,12));
    }
}
