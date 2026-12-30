package tv.nature.home;

import android.app.Application;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, application=Application.class, qualifiers="ru-w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DiagnosticsExitUiTest {
    private static final String EVENT="2026-01-15 12:30:18 Key code=3 scan=165\n";

    @Test public void slowHistoryTimesOutWithoutReplacingReviewedSnapshot() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        ExitHistory.Start start=new ExitHistory.Start("719bd416c39a0e23",10000L,1000L,0,4042,"4.22",999,34);
        ScheduledExecutorService writer=IdleWorkers.timer();
        File directory=Files.createTempDirectory(app.getCacheDir().toPath(),"slow-history").toFile();
        LinkedBlockingQueue<Runnable> queries=new LinkedBlockingQueue<>();
        ExitJournal journal=new ExitJournal(start,()->directory,writer,queries::add,()->{throw new SecurityException();});
        setStaticField(ExitJournal.class,"active",journal);
        journal.begin();
        Runnable delayed=queries.poll(5,TimeUnit.SECONDS);
        assertNotNull(delayed);
        DiagnosticLog.add(app,"Key code=3 scan=165");
        var closed=Robolectric.buildActivity(DiagnosticsActivity.class).setup();
        DiagnosticsActivity previous=closed.get();
        previous.onBackPressed();
        closed.pause().stop().destroy();
        var ctrl=Robolectric.buildActivity(DiagnosticsActivity.class).setup();
        DiagnosticsActivity screen=ctrl.get();
        try {
            ctrl.windowFocusChanged(true);
            TextView status=getField(screen,"status"),send=getField(screen,"primary"),share=getField(screen,"secondary");
            TextView volume=getField(screen,"volume"),body=getField(screen,"body"),back=getField(screen,"back");
            assertEquals(screen.getString(R.string.diagnostics_preparing),status.getText().toString());
            assertFalse(send.isEnabled() || share.isEnabled() || volume.isEnabled());
            assertTrue(back.isEnabled());
            shadowOf(Looper.getMainLooper()).idleFor(1000,TimeUnit.MILLISECONDS);
            assertNull(getField(screen,"uploader"));
            shadowOf(Looper.getMainLooper()).idleFor(1000,TimeUnit.MILLISECONDS);
            DiagnosticUploader original=awaitSnapshot(screen);
            assertNull(getField(previous,"uploader"));
            assertTrue(original.report.log.contains("pending"));
            assertTrue(send.isEnabled());
            send.performClick();
            delayed.run();
            writer.submit(()->{}).get(5,TimeUnit.SECONDS);
            assertFalse(ExitJournal.pending());
            DiagnosticLog.add(app,"Home action changed: system");
            shadowOf(Looper.getMainLooper()).idleFor(3,TimeUnit.SECONDS);
            assertSame(original,getField(screen,"uploader"));
            assertEquals(original.report.log,body.getText().toString());
            assertFalse(original.sending);
            screen.onBackPressed();
            volume.performClick();
            volume.performClick();
            DiagnosticUploader next=awaitSnapshot(screen);
            assertNotSame(original,next);
            assertTrue(next.report.log.contains("history=denied"));
            assertTrue(next.report.log.contains("Volume test ms="));
            assertTrue(next.report.log.contains("Home action changed: system"));
            assertEquals(next.report.log,body.getText().toString());
            assertEquals(screen.getString(R.string.ui_share),share.getText().toString());
            assertFalse(next.sending);
        } finally {
            ctrl.pause().stop().destroy();
            setStaticField(ExitJournal.class,"active",null);
            writer.shutdownNow();
        }
    }

    private static DiagnosticUploader awaitSnapshot(DiagnosticsActivity activity) throws Exception {
        for(int i=0;i<200;i++) {
            shadowOf(Looper.getMainLooper()).idle();
            DiagnosticUploader upload=getField(activity,"uploader");
            if (upload!=null) return upload;
            Thread.sleep(5);
        }
        throw new AssertionError("diagnostic report never appeared");
    }

    @Test public void reviewedExitLooksTheSameInFullHdAndExport() throws Exception {
        review("exit-log-full",1920,1080,"ru");
    }

    @Test @Config(qualifiers="en-w640dp-h360dp-land-xhdpi")
    public void compactLayoutKeepsSummaryAndActionsVisible() throws Exception {
        review("exit-log-compact",1280,720,"en");
    }

    private void review(String name,int width,int height,String language) throws Exception {
        UiLanguage.wrap(RuntimeEnvironment.getApplication());
        long end=Instant.parse("2026-01-15T12:30:16Z").toEpochMilli();
        ExitHistory.Start start=new ExitHistory.Start("719bd416c39a0e23",end-28000,10000,0,4042,"4.22",999,34);
        ExitHistory.Start next=new ExitHistory.Start("570e6d9fcf7b467e",end+2000,40000,0,4576,"4.22",999,34);
        ExitHistory.Event evidence=new ExitHistory.Event(start.sid,start.code,start.pid,end,3,0,100,87200,156400,true);
        String block=ExitClassifier.block(start,next,evidence,"ok",null,null);
        String summary=block.substring(0,block.indexOf("\nExit v="));
        assertTrue(summary.contains(UiLanguage.text(R.string.proc_exit_low_memory,"")));
        assertTrue(summary.contains(UiLanguage.text(R.string.proc_exit_exact,"")));
        DiagnosticReport report=new DiagnosticReport(EVENT.repeat(80),"other","connected",Collections.singletonList(block));
        List<byte[]> attempts=Collections.synchronizedList(new ArrayList<>());
        DiagnosticUploader test=new DiagnosticUploader(report,bytes->{
            attempts.add(bytes.clone());
            return attempts.size()==1?DiagnosticUploader.uncertain():new DiagnosticUploader.Result("OK",false,0);
        });
        var ctrl=Robolectric.buildActivity(DiagnosticsActivity.class);
        setStaticField(DiagnosticUploader.class,"active",test);
        try { ctrl.setup(); } finally { setStaticField(DiagnosticUploader.class,"active",null); }
        DiagnosticsActivity screen=ctrl.get();
        try {
            ctrl.windowFocusChanged(true);
            idle();
            assertEquals(language,UiLanguage.code());
            assertSame(test,getField(screen,"uploader"));
            TextView body=getField(screen,"body"),send=getField(screen,"primary"),share=getField(screen,"secondary");
            ScrollView scroll=getField(screen,"scroll");
            assertEquals(0,scroll.getScrollY());
            String reviewed=body.getText().toString();
            assertTrue(reviewed.startsWith(summary));
            assertEquals(report.log,reviewed);
            JSONObject json=new JSONObject(new String(report.body,StandardCharsets.UTF_8));
            assertEquals(1,json.getInt("schemaVersion"));
            assertEquals(11,json.length());
            assertEquals(reviewed,json.getString("log"));
            assertTrue(send.isEnabled());
            assertEquals(screen.getString(R.string.ui_send_log),send.getText().toString());
            preview(screen,name,width,height,summary);
            scroll.setSmoothScrollingEnabled(false);
            assertTrue(scroll.requestFocusFromTouch());
            scroll.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_DOWN));
            assertTrue(scroll.getScrollY()>0);
            send.requestFocusFromTouch();
            share.performClick();
            Intent chooser=shadowOf(screen).getNextStartedActivity();
            assertEquals(Intent.ACTION_CHOOSER,chooser.getAction());
            Intent intent=chooser.getParcelableExtra(Intent.EXTRA_INTENT);
            assertEquals(report.header+"\n\n"+reviewed,intent.getStringExtra(Intent.EXTRA_TEXT));
            assertTrue(attempts.isEmpty());
            send.performClick();
            screen.onBackPressed();
            assertFalse(screen.isFinishing());
            assertTrue(attempts.isEmpty());
            for(int i=0;i<2;i++) {
                send.performClick();
                assertEquals(i,attempts.size());
                assertEquals(screen.getString(R.string.ui_send),share.getText().toString());
                share.performClick();
                for(int n=0;n<200 && test.sending;n++) {Thread.sleep(5);idle();}
                assertFalse(test.sending);
                assertEquals(i+1,attempts.size());
                assertArrayEquals(report.body,attempts.get(i));
                assertEquals(reviewed,body.getText().toString());
            }
            File samples=new File(System.getProperty("tv.previews"),"exit-ui");
            Files.createDirectories(samples.toPath());
            Files.write(new File(samples,name+".json").toPath(),attempts.get(0));
            Files.write(new File(samples,name+".txt").toPath(),reviewed.getBytes(StandardCharsets.UTF_8));
            assertFalse(send.isEnabled());
            screen.onBackPressed();
            assertTrue(screen.isFinishing());
        } finally {ctrl.pause().stop().destroy();}
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idleFor(90,TimeUnit.MILLISECONDS);
    }

    private static void preview(DiagnosticsActivity screen,String name,int width,int height,String summary) throws Exception {
        ViewGroup content=screen.findViewById(android.R.id.content);
        ViewGroup root=(ViewGroup)content.getChildAt(0);
        int w=View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY);
        int h=View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY);
        root.measure(w,h);
        root.layout(0,0,width,height);
        TextView body=getField(screen,"body");
        ScrollView scroll=getField(screen,"scroll");
        int last=body.getLayout().getLineForOffset(summary.length()-1);
        int bottom=body.getPaddingTop()+body.getLayout().getLineBottom(last);
        assertTrue("Summary bottom "+bottom+" exceeds viewport "+scroll.getHeight(),bottom<=scroll.getHeight());
        for(String action:new String[]{"primary","secondary","volume","back"}) {
            TextView button=getField(screen,action);
            assertTrue(action,button.isFocusable() && button.isEnabled());
            Rect bounds=new Rect();
            button.getDrawingRect(bounds);
            root.offsetDescendantRectToMyCoords(button,bounds);
            assertTrue(action,!bounds.isEmpty() && new Rect(0,0,width,height).contains(bounds));
        }
        Bitmap b=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(b);
        ImageView background=new ImageView(screen);
        background.setScaleType(ImageView.ScaleType.CENTER_CROP);
        background.setImageResource(R.drawable.nature_1);
        background.measure(w,h);
        background.layout(0,0,width,height);
        background.draw(canvas);
        root.draw(canvas);
        try(FileOutputStream file=new FileOutputStream(new File(System.getProperty("tv.previews"),name+".png"))) {
            assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,file));
        } finally { b.recycle(); }
    }
}
