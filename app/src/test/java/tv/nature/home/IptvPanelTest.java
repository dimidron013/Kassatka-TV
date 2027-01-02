package tv.nature.home;

import android.app.Application;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.TextureView;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.content.Context;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.exoplayer.ExoPlayer;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static android.view.KeyEvent.*;
import static org.robolectric.util.ReflectionHelpers.getField;
import static org.robolectric.util.ReflectionHelpers.getStaticField;
import static org.robolectric.util.ReflectionHelpers.setField;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class IptvPanelTest {
    private static void press(IptvPanel panel,int code){
        assertTrue(panel.key(new KeyEvent(ACTION_DOWN,code)));
        assertTrue(panel.key(new KeyEvent(ACTION_UP,code)));
    }

    private static void touch(View view,int action,float y){
        MotionEvent event=MotionEvent.obtain(0,10,action,100,y,0);
        try { assertTrue(view.dispatchTouchEvent(event)); } finally { event.recycle(); }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    }

    @Test public void accessibilityPagesAndClicksKeepRemoteSelectionAndFocusSeparate(){
        List<IptvStore.Channel> channels=new ArrayList<>();
        for(int i=1;i<=9;i++) channels.add(new IptvStore.Channel("ch"+i,"Channel "+i,
                "https://example.org/c"+i+".m3u8","Group","id"+i,""));
        var host=org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup();
        IptvPanel panel=new IptvPanel(host.get(),800,1280,1120,channels,"ch1",
                ()->fail("Unexpected back"),()->fail("Unexpected focus change"));
        host.get().setContentView(panel);
        panel.start();
        ViewGroup list=(ViewGroup)panel.getChildAt(0);
        View first=list.getChildAt(2),last=list.getChildAt(5);
        int next=AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
        int previous=AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD;
        AccessibilityNodeInfo node=list.createAccessibilityNodeInfo();
        assertTrue(node.isScrollable());
        assertEquals(9,node.getCollectionInfo().getRowCount());
        assertTrue(node.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD));
        assertFalse(node.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD));
        assertFalse(list.performAccessibilityAction(previous,null));
        assertTrue(first.createAccessibilityNodeInfo().getCollectionItemInfo().isSelected());
        assertTrue(list.performAccessibilityAction(next,null));
        assertEquals(4,first.createAccessibilityNodeInfo().getCollectionItemInfo().getRowIndex());
        assertTrue(list.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.getId(),null));
        assertFalse(list.performAccessibilityAction(next,null));
        AccessibilityEvent scroll=AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_SCROLLED);
        list.onInitializeAccessibilityEvent(scroll);
        assertEquals(5,scroll.getFromIndex());
        assertEquals(8,scroll.getToIndex());
        assertEquals(9,scroll.getItemCount());
        assertEquals("Channel 9, Group",last.getContentDescription());
        assertEquals("ch1",panel.selection());
        assertTrue(panel.isFocused());
        assertFalse(panel.getKeepScreenOn());
        assertTrue(last.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null));
        assertEquals("ch9",panel.selection());
        assertTrue(last.isSelected());
        assertFalse(panel.getKeepScreenOn());
        assertTrue(list.performAccessibilityAction(previous,null));
        assertTrue(list.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.getId(),null));
        assertEquals("ch9",panel.selection());
        press(panel,KEYCODE_DPAD_UP);
        assertEquals("ch8",panel.selection());
        assertTrue(last.isSelected());
        assertTrue(list.performAccessibilityAction(previous,null));
        press(panel,KEYCODE_DPAD_CENTER);
        assertTrue(panel.getKeepScreenOn());
        assertFalse(list.performAccessibilityAction(next,null));
        press(panel,KEYCODE_BACK);
        assertTrue(last.isSelected());
        assertTrue(panel.isFocused());
        panel.dispose();
        assertFalse(list.performAccessibilityAction(previous,null));
        host.pause().stop().destroy();
    }

    @Test public void touchScrollReachesLastFavoriteWithoutChangingPreview() {
        List<IptvStore.Channel> channels=new ArrayList<>();
        for(int i=1;i<=7;i++) channels.add(new IptvStore.Channel("ch"+i,"Channel "+i,
                "https://example.org/c"+i+".m3u8","Group","id"+i,""));
        var host=org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup();
        IptvPanel panel=new IptvPanel(host.get(),800,1280,1120,channels,"ch1",
                ()->fail("Scrolling closed the panel"),()->fail("Scrolling opened Control Center"));
        host.get().setContentView(panel);
        panel.start();
        panel.measure(View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1280,View.MeasureSpec.EXACTLY));
        panel.layout(0,0,800,1280);
        View list=panel.getChildAt(0);
        // A fast swipe can deliver only DOWN and UP. Releasing at another row is not a tap.
        touch(list,MotionEvent.ACTION_DOWN,185);
        touch(list,MotionEvent.ACTION_UP,48);
        assertEquals("ch1",panel.selection());
        assertFalse(panel.getKeepScreenOn());
        touch(list,MotionEvent.ACTION_DOWN,185);
        touch(list,MotionEvent.ACTION_MOVE,95);
        touch(list,MotionEvent.ACTION_UP,185);
        assertEquals("ch1",panel.selection());
        touch(list,MotionEvent.ACTION_DOWN,185);
        touch(list,MotionEvent.ACTION_CANCEL,185);
        assertEquals("ch1",panel.selection());
        touch(list,MotionEvent.ACTION_DOWN,50);
        touch(list,MotionEvent.ACTION_MOVE,150);
        touch(list,MotionEvent.ACTION_UP,195);
        touch(list,MotionEvent.ACTION_DOWN,185);
        touch(list,MotionEvent.ACTION_MOVE,95);
        touch(list,MotionEvent.ACTION_UP,48);
        assertEquals("ch1",panel.selection());
        assertFalse(panel.getKeepScreenOn());
        touch(list,MotionEvent.ACTION_DOWN,185);
        touch(list,MotionEvent.ACTION_UP,185);
        assertEquals("ch7",panel.selection());
        touch(list,MotionEvent.ACTION_DOWN,50);
        touch(list,MotionEvent.ACTION_MOVE,150);
        touch(list,MotionEvent.ACTION_UP,195);
        assertEquals("ch7",panel.selection());
        touch(list,MotionEvent.ACTION_DOWN,50);
        touch(list,MotionEvent.ACTION_UP,50);
        assertEquals("ch1",panel.selection());
        panel.dispose();
        host.pause().stop().destroy();
    }

    @Test public void keysAndFullscreenReuseSamePreview() {
        List<IptvStore.Channel> channels=new ArrayList<>();
        for(int i=1;i<=7;i++) channels.add(new IptvStore.Channel("ch"+i,"Channel "+i,
                "https://example.org/c"+i+".m3u8","Group","id"+i,""));
        Context c=RuntimeEnvironment.getApplication();
        int[] callbacks={0,0};
        IptvPanel panel=new IptvPanel(c,1280,720,510,channels,"ch2",()->callbacks[0]++,()->callbacks[1]++);
        panel.start();
        ViewGroup preview=(ViewGroup)panel.getChildAt(1);
        View texture=preview.getChildAt(0);
        assertTrue(texture instanceof TextureView);
        assertEquals("ch2",panel.selection());
        press(panel,KEYCODE_DPAD_UP);
        press(panel,KEYCODE_DPAD_UP);
        assertEquals(0,callbacks[1]);
        assertTrue(((View)getField(panel,"more")).isSelected());
        press(panel,KEYCODE_DPAD_UP);
        assertEquals(1,callbacks[1]);
        press(panel,KEYCODE_DPAD_DOWN);
        assertEquals("ch1",panel.selection());
        for(int i=0;i<6;i++) press(panel,KEYCODE_DPAD_DOWN);
        assertEquals("ch7",panel.selection());
        assertFalse(panel.key(new KeyEvent(ACTION_DOWN,KEYCODE_VOLUME_UP)));
        press(panel,KEYCODE_DPAD_CENTER);
        assertEquals(1280,preview.getLayoutParams().width);
        assertTrue(panel.getKeepScreenOn());
        assertSame(texture,preview.getChildAt(0));
        press(panel,KEYCODE_DPAD_DOWN);
        assertEquals("ch1",panel.selection());
        press(panel,KEYCODE_BACK);
        assertEquals(0,callbacks[0]);
        assertFalse(panel.getKeepScreenOn());
        assertTrue(preview.getLayoutParams().width<1280);
        press(panel,KEYCODE_BACK);
        assertEquals(1,callbacks[0]);
        panel.dispose();
    }

    @Test public void menuButtonKeepsPreviewAndRestoresFocusEvenWithOnlyOneFavorite(){
        var host=org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup();
        var channel=new IptvStore.Channel("one","TV","https://example.org/a","","","");
        IptvPanel panel=new IptvPanel(host.get(),1920,1080,760,List.of(channel),"one",
                ()->fail("Unexpected back"),()->fail("Unexpected exit above header"));
        try {
            host.get().setContentView(panel);
            panel.start();
            TextView button=getField(panel,"more");
            View[] rows=getField(panel,"rows");
            Object route=getField(panel,"sources");
            assertNotNull(route);
            assertEquals("⋯ Меню",button.getText().toString());
            assertEquals("Меню эфира",button.getContentDescription());
            assertTrue(rows[0].isSelected());
            press(panel,KEYCODE_DPAD_UP);
            assertTrue(button.isFocused());
            assertTrue(button.isSelected());
            assertEquals(SoftLight.INK,button.getCurrentTextColor());
            assertFalse(rows[0].isSelected());
            assertTrue(panel.key(new KeyEvent(1,50,ACTION_DOWN,KEYCODE_DPAD_UP,1)));
            press(panel,KEYCODE_DPAD_CENTER);
            assertNotNull(panel.findViewWithTag("iptvAirMenu"));
            assertFalse(panel.getKeepScreenOn());
            press(panel,KEYCODE_BACK);
            assertTrue(button.isFocused());
            press(panel,KEYCODE_DPAD_DOWN);
            assertTrue(panel.isFocused());
            assertFalse(button.isSelected());
            assertTrue(rows[0].isSelected());
            assertEquals("one",panel.selection());
            assertSame(route,getField(panel,"sources"));
            assertTrue(button.performClick());
            assertNotNull(panel.findViewWithTag("iptvAirMenu"));
            press(panel,KEYCODE_BACK);
            press(panel,KEYCODE_ENTER);
            assertTrue(panel.getKeepScreenOn());
            press(panel,KEYCODE_DPAD_UP);
            assertFalse(button.isSelected());
            assertTrue(panel.getKeepScreenOn());
        } finally {
            panel.dispose();
            host.pause().stop().destroy();
        }
    }

    @Test public void releasedFullscreenIgnoresQueuedClicksAndNavigation(){
        Context context=RuntimeEnvironment.getApplication();
        List<IptvStore.Channel> channels=List.of(
                new IptvStore.Channel("1","One","https://example.org/a","","",""),
                new IptvStore.Channel("2","Two","https://example.org/b","","",""));
        IptvPanel panel=new IptvPanel(context,1280,720,510,channels,"1",
                ()->fail("stale back"),()->fail("stale up"));
        panel.start();
        press(panel,KEYCODE_DPAD_CENTER);
        assertTrue(panel.getKeepScreenOn());
        panel.dispose();
        assertFalse(panel.getKeepScreenOn());
        assertFalse(panel.key(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_DOWN)));
        panel.getChildAt(1).performClick();
        panel.performClick();
        panel.start();
        assertEquals("1",panel.selection());
        assertFalse(panel.getKeepScreenOn());
        panel.dispose();
    }

    private static void trackPlayer(IptvPanel panel,List<String> events) {
        ExoPlayer player=(ExoPlayer)Proxy.newProxyInstance(ExoPlayer.class.getClassLoader(),
                new Class<?>[]{ExoPlayer.class},(proxy,method,args)->{
                    events.add(method.getName());
                    return null;
                });
        setField(panel,"player",player);
        setField(panel,"listener",new Player.Listener(){});
    }

    private static ExoPlayer playing(long bufferedMs) {
        return (ExoPlayer)Proxy.newProxyInstance(ExoPlayer.class.getClassLoader(),
                new Class<?>[]{ExoPlayer.class},(proxy,method,args)->switch(method.getName()){
                    case "getTotalBufferedDuration" -> bufferedMs;
                    case "isPlaying", "isCurrentMediaItemLive" -> true;
                    default -> null;
                });
    }

    @Test public void staleHlsReconnectsOnceThenExplainsTheFailureWithoutTheUrl() {
        var host=org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup();
        var item=new IptvStore.Channel("1","One","https://example.test/one.m3u8","","","");
        IptvPanel p=IptvPanel.preview(host.get(),item,false,640,360);
        host.get().setContentView(p);
        var main=org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper());
        var url=android.net.Uri.parse("https://example.test/secret");
        try {
            p.start();
            setField(p,"player",playing(250));
            main.idleFor(200,TimeUnit.MILLISECONDS);
            Player.Listener first=getField(p,"listener");
            first.onRenderedFirstFrame();
            first.onPlayerError(new androidx.media3.common.PlaybackException("secret",
                    new androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker.PlaylistStuckException(url),
                    androidx.media3.common.PlaybackException.ERROR_CODE_IO_UNSPECIFIED));
            main.idleFor(100,TimeUnit.MILLISECONDS);
            Player.Listener second=getField(p,"listener");
            assertNotSame(first,second);
            second.onPlayerError(new androidx.media3.common.PlaybackException("secret",
                    new androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker.PlaylistResetException(url),
                    androidx.media3.common.PlaybackException.ERROR_CODE_IO_UNSPECIFIED));
            assertTrue((boolean)getField(p,"failed"));
            android.widget.TextView message=getField(p,"status");
            assertTrue(message.getText().toString().contains(host.get().getString(R.string.iptv_playlist_stalled)));
            assertFalse(message.getText().toString().contains("secret"));
            assertNull(getField(p,"player"));
        } finally {
            p.dispose();
            host.pause().stop().destroy();
        }
    }

    @Test public void silentStartupReopensOnceAfterLastMediaBytesThenShowsUnstable() {
        var host=org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup();
        var item=new IptvStore.Channel("1","One","https://example.test/secret.m3u8","","","");
        IptvPanel p=IptvPanel.preview(host.get(),item,false,640,360);
        host.get().setContentView(p);
        var main=org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper());
        try {
            p.start();
            setField(p,"player",playing(0));
            main.idleFor(100,TimeUnit.MILLISECONDS);
            Player.Listener old=getField(p,"listener");
            old.onPlaybackStateChanged(Player.STATE_BUFFERING);
            main.idleFor(5100,TimeUnit.MILLISECONDS);
            IptvStartup first=getField(p,"activeStartup");
            first.mediaBytes();
            main.idleFor(7800,TimeUnit.MILLISECONDS);
            assertSame(old,getField(p,"listener"));
            main.idleFor(400,TimeUnit.MILLISECONDS);
            IptvStartup next=getField(p,"activeStartup");
            assertNotSame(first,next);
            assertTrue(next.refreshManifest());
            TextView status=getField(p,"status");
            assertEquals(View.VISIBLE,status.getVisibility());
            assertEquals(host.get().getString(R.string.iptv_reconnecting),status.getText().toString());
            old.onRenderedFirstFrame();
            assertFalse((boolean)getField(p,"ready"));
            Player.Listener current=getField(p,"listener");
            current.onPlaybackStateChanged(Player.STATE_BUFFERING);
            main.idleFor(8100,TimeUnit.MILLISECONDS);
            assertTrue((boolean)getField(p,"failed"));
            assertNull(getField(p,"player"));
            assertTrue(status.getText().toString().contains(host.get().getString(R.string.iptv_unstable)));
            assertFalse(status.getText().toString().contains("secret"));
        } finally {
            p.dispose();
            host.pause().stop().destroy();
        }
    }

    @Test public void startupTimeoutCanRecoverButNeverRetriesAccessDenials() {
        var host=org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup();
        var item=new IptvStore.Channel("1","One","https://example.test/one.m3u8","","","");
        var main=org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper());
        try {
            for(int code:new int[]{0,403,429}) {
                IptvPanel p=IptvPanel.preview(host.get(),item,false,640,360);
                host.get().setContentView(p);
                p.start();
                setField(p,"player",playing(0));
                main.idleFor(100,TimeUnit.MILLISECONDS);
                Player.Listener first=getField(p,"listener");
                first.onPlayerError(new androidx.media3.common.PlaybackException("secret",
                        code==0?new java.net.SocketTimeoutException():new IptvDataSource.HttpFailure(code),
                        androidx.media3.common.PlaybackException.ERROR_CODE_IO_UNSPECIFIED));
                main.idleFor(100,TimeUnit.MILLISECONDS);
                assertEquals(code==0,(boolean)getField(p,"streamRetried"));
                if(code==0) {
                    Player.Listener current=getField(p,"listener");
                    assertNotSame(first,current);
                    current.onPlaybackStateChanged(Player.STATE_BUFFERING);
                    current.onPlaybackStateChanged(Player.STATE_READY);
                    current.onRenderedFirstFrame();
                    assertTrue((boolean)getField(p,"ready"));
                    assertEquals(View.INVISIBLE,((TextView)getField(p,"status")).getVisibility());
                } else {
                    assertTrue((boolean)getField(p,"failed"));
                    assertNull(getField(p,"listener"));
                }
                p.dispose();
                main.idleFor(21000,TimeUnit.MILLISECONDS);
                assertNull(getField(p,"player"));
            }
        } finally {host.pause().stop().destroy();}
    }

    @Test public void mirrorPrecedesReconnectAndCancelsPendingStartupWatch() {
        var host=org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup();
        var item=new IptvStore.Channel("p:1","One","https://example.test/one.m3u8",
                "","","","",false,List.of(),List.of("https://example.test/b.m3u8"));
        IptvPanel p=IptvPanel.preview(host.get(),item,false,640,360);
        host.get().setContentView(p);
        var main=org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper());
        try {
            p.start();
            setField(p,"player",playing(0));
            main.idleFor(100,TimeUnit.MILLISECONDS);
            Player.Listener first=getField(p,"listener");
            first.onPlaybackStateChanged(Player.STATE_BUFFERING);
            ((IptvStartup)getField(p,"activeStartup")).mediaBytes();
            main.idleFor(8100,TimeUnit.MILLISECONDS);
            assertTrue(((IptvFallback)getField(p,"sources")).isBackup());
            assertFalse((boolean)getField(p,"streamRetried"));
            Player.Listener next=getField(p,"listener");
            next.onRenderedFirstFrame();
            main.idleFor(21000,TimeUnit.MILLISECONDS);
            assertTrue((boolean)getField(p,"ready"));
            assertSame(next,getField(p,"listener"));
        } finally {
            p.dispose();
            host.pause().stop().destroy();
        }
    }

    @Test public void initialFrameDuringBufferingStillHasADeadlineAndOneReconnect() {
        var host=org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup();
        var item=new IptvStore.Channel("1","One","https://example.test/one.m3u8","","","");
        IptvPanel p=IptvPanel.preview(host.get(),item,false,640,360);
        host.get().setContentView(p);
        var main=org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper());
        try {
            p.start();
            setField(p,"player",playing(250));
            main.idleFor(200,TimeUnit.MILLISECONDS);
            Player.Listener old=getField(p,"listener");
            IptvLoadingRing ring=getField(p,"ring");
            assertEquals(50,(int)getField(ring,"progress"));
            old.onPlaybackStateChanged(Player.STATE_BUFFERING);
            old.onRenderedFirstFrame();
            assertEquals(View.VISIBLE,ring.getVisibility());
            main.idleFor(8100,TimeUnit.MILLISECONDS);
            assertTrue((boolean)getField(p,"streamRetried"));
            Player.Listener next=getField(p,"listener");
            assertNotSame(old,next);
            old.onRenderedFirstFrame();
            assertFalse((boolean)getField(p,"ready"));
            next.onRenderedFirstFrame();
            next.onPlaybackStateChanged(Player.STATE_BUFFERING);
            main.idleFor(500,TimeUnit.MILLISECONDS);
            next.onPlaybackStateChanged(Player.STATE_READY);
            assertEquals(View.INVISIBLE,ring.getVisibility());
            main.idleFor(1000,TimeUnit.MILLISECONDS);
            assertFalse((boolean)getField(p,"failed"));
            next.onPlaybackStateChanged(Player.STATE_BUFFERING);
            main.idleFor(8100,TimeUnit.MILLISECONDS);
            assertTrue((boolean)getField(p,"failed"));
            assertEquals(View.INVISIBLE,ring.getVisibility());
            assertNull(getField(p,"player"));
        } finally {
            p.dispose();
            host.pause().stop().destroy();
        }
    }

    @Test public void haierPlayingWithoutFramesReplacesSurfaceOnceAndIgnoresOldCallbacks() {
        org.robolectric.shadows.ShadowBuild.setModel("Haier MatrixTV AEL");
        var host=org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup();
        var item=new IptvStore.Channel("1","One","https://example.test/one.m3u8","","","");
        IptvPanel p=IptvPanel.preview(host.get(),item,false,640,360);
        host.get().setContentView(p);
        var main=org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper());
        try {
            View original=p.getChildAt(0);
            assertTrue(original instanceof android.view.SurfaceView);
            p.start();
            setField(p,"player",playing(0));
            main.idleFor(50,TimeUnit.MILLISECONDS);
            Player.Listener old=getField(p,"listener");
            old.onRenderedFirstFrame();
            old.onPlaybackStateChanged(Player.STATE_READY);
            main.idleFor(8050,TimeUnit.MILLISECONDS);
            assertTrue((boolean)getField(p,"outputRetried"));
            assertNull(original.getParent());
            assertTrue(p.getChildAt(0) instanceof TextureView);
            setField(p,"player",playing(2000));
            main.idleFor(200,TimeUnit.MILLISECONDS);
            old.onRenderedFirstFrame();
            assertFalse((boolean)getField(p,"ready"));
            Player.Listener next=getField(p,"listener");
            next.onPlaybackStateChanged(Player.STATE_READY);
            main.idleFor(8100,TimeUnit.MILLISECONDS);
            assertTrue((boolean)getField(p,"failed"));
            assertNull(getField(p,"player"));
            assertEquals(View.INVISIBLE,((View)getField(p,"ring")).getVisibility());
        } finally {
            p.dispose();
            host.pause().stop().destroy();
        }
    }

    @Test public void settingsPreviewLeavesFocusAndStopsBeforeDelayedTune(){
        var host=org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup();
        FrameLayout screen=new FrameLayout(host.get());
        View row=new View(host.get());
        row.setFocusableInTouchMode(true);
        screen.addView(row);
        host.get().setContentView(screen);
        assertTrue(row.requestFocus());
        IptvStore.Channel item=new IptvStore.Channel("1","One","https://example.test/a.m3u8","","","");
        IptvPanel panel=IptvPanel.preview(host.get(),item,false,640,360);
        screen.addView(panel,640,360);
        panel.start();
        assertEquals(3,panel.getChildCount());
        assertTrue(panel.getChildAt(0) instanceof TextureView);
        assertEquals("",((TextView)panel.getChildAt(1)).getText().toString());
        assertEquals(View.VISIBLE,panel.getChildAt(2).getVisibility());
        assertFalse(panel.isFocusable());
        assertFalse(panel.performClick());
        assertFalse(panel.key(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_CENTER)));
        assertFalse(panel.key(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_RIGHT)));
        assertFalse(panel.key(new KeyEvent(ACTION_DOWN,KEYCODE_BACK)));
        panel.goBack();
        assertTrue(row.hasFocus());
        assertFalse(panel.getKeepScreenOn());
        assertNull(getField(panel,"player"));
        screen.removeView(panel);
        assertTrue((boolean)getField(panel,"disposed"));
        panel.start();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(1,TimeUnit.SECONDS);
        assertNull(getField(panel,"player"));
        assertEquals(2,panel.getChildCount());
        assertEquals(View.INVISIBLE,panel.getChildAt(1).getVisibility());
        host.pause().stop().destroy();
    }

    @Test public void settingsPreviewIsMutedAndOnlyUpdatesTemporaryAvailability() throws Exception {
        var host=org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup();
        Context context=host.get();
        IptvStore.clear(context);
        IptvStore.importFile(context,false,IptvParserTest.text("#EXTM3U\n#EXTINF:-1,One\nhttps://example.test/one.m3u8\n"));
        IptvStore.Channel item=IptvStore.page(context,"","","",false,false,0,1).items.get(0);
        IptvStore.playback(context,item,false,IptvStore.revision());
        IptvPanel panel=IptvPanel.preview(context,item,true,640,360);
        host.get().setContentView(panel,new FrameLayout.LayoutParams(640,360));
        List<String> events=new ArrayList<>();
        ExoPlayer player=(ExoPlayer)Proxy.newProxyInstance(ExoPlayer.class.getClassLoader(),
                new Class<?>[]{ExoPlayer.class},(proxy,method,args)->{
                    switch(method.getName()){
                        case "getTotalBufferedDuration": return 200L;
                        case "setVolume": events.add("volume="+args[0]); break;
                        case "setAudioAttributes": events.add("focus="+args[1]); break;
                        case "play": case "release": events.add(method.getName()); break;
                    }
                    return null;
                });
        try {
            panel.start();
            setField(panel,"player",player);
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(250,TimeUnit.MILLISECONDS);
            assertEquals(List.of("volume=0.0","focus=false","play"),events);
            Player.Listener listener=getField(panel,"listener");
            listener.onVideoSizeChanged(new VideoSize(640,480));
            View texture=panel.getChildAt(0);
            assertEquals(480,texture.getLayoutParams().width);
            assertEquals(360,texture.getLayoutParams().height);
            setField(panel,"primaryFailure",new IptvHealth.Result(R.string.iptv_denied,403));
            listener.onRenderedFirstFrame();
            assertNull(getField(panel,"primaryFailure"));
            assertEquals(1f,texture.getAlpha(),0f);
            ExecutorService log=getStaticField(IptvPanel.class,"playbackLog");
            log.submit(()->{}).get(5,TimeUnit.SECONDS);
            assertEquals(IptvAvailability.UP,IptvAvailability.state(item.id));
            assertTrue(IptvStore.page(context,"","","",false,false,0,1).items.get(0).unavailable);
            assertEquals(0,IptvStore.page(context,"","","",true,false,0,1).total);
            IptvStore.playback(context,item,true,IptvStore.revision());
            listener.onPlaybackStateChanged(Player.STATE_ENDED);
            log.submit(()->{}).get(5,TimeUnit.SECONDS);
            assertEquals(IptvAvailability.DOWN,IptvAvailability.state(item.id));
            assertFalse(IptvStore.page(context,"","","",false,false,0,1).items.get(0).unavailable);
            assertEquals(0,IptvStore.page(context,"","","",true,false,0,1).total);
            org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(16));
            assertEquals(IptvAvailability.UNKNOWN,IptvAvailability.state(item.id));
            assertEquals(1,IptvStore.page(context,"","","",true,false,0,1).total);
            assertTrue(IptvStore.read(context).favorites.isEmpty());
            TextView status=getField(panel,"status");
            assertEquals(context.getString(R.string.iptv_stream_ended)+"\n"+
                    context.getString(R.string.iptv_hint_later),status.getText().toString());
            panel.dispose();
            listener.onRenderedFirstFrame();
            assertNull(texture.getParent());
            assertNull(getField(panel,"player"));
            assertEquals(List.of("volume=0.0","focus=false","play","release"),events);
        } finally {
            panel.dispose();
            host.pause().stop().destroy();
        }
    }

    @Test public void settingsPreviewExplainsBothFailuresAndDoesNotOfferOkToRetry() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        IptvStore.Channel item=new IptvStore.Channel("preview","One","https://example.test/a",
                "","","","",false,List.of(),List.of("https://example.test/b"));
        IptvPanel panel=IptvPanel.preview(context,item,false,640,360);
        java.lang.reflect.Method error=IptvPanel.class.getDeclaredMethod("error",IptvHealth.Result.class);
        error.setAccessible(true);
        try {
            panel.start();
            error.invoke(panel,IptvHealth.failure(new IptvDataSource.HttpFailure(403)));
            TextView status=getField(panel,"status");
            assertEquals(context.getString(R.string.iptv_backup_loading),status.getText().toString());
            error.invoke(panel,IptvHealth.failure(new IptvDataSource.HttpFailure(503)));
            String text=status.getText().toString();
            assertTrue(text.startsWith(context.getString(R.string.iptv_denied,403)));
            assertTrue(text.contains(context.getString(R.string.iptv_server_error,503)));
            assertTrue(text.endsWith(context.getString(R.string.iptv_hint_access)));
            assertFalse(text.contains(context.getString(R.string.iptv_retry_short)));
            assertFalse(text.contains("example.test"));
        } finally {
            panel.dispose();
        }
    }

    @Test public void switchesReuseOutputAndTerminalFailureReleasesItUntilRetry() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        List<IptvStore.Channel> channels=List.of(
                new IptvStore.Channel("1","One","https://example.org/a","","",""),
                new IptvStore.Channel("2","Two","https://example.org/b","","",""));
        IptvPanel panel=new IptvPanel(context,1280,720,510,channels,"1",()->{},()->{});
        List<String> events=new ArrayList<>();
        panel.start();
        ViewGroup preview=(ViewGroup)panel.getChildAt(1);
        View texture=preview.getChildAt(0);
        trackPlayer(panel,events);
        press(panel,KEYCODE_DPAD_DOWN);
        assertEquals(List.of("removeListener","stop","clearMediaItems"),events);
        assertSame(texture,preview.getChildAt(0));
        assertNotNull(getField(panel,"player"));
        events.clear();
        setField(panel,"listener",new Player.Listener(){});
        java.lang.reflect.Method error=IptvPanel.class.getDeclaredMethod("error",IptvHealth.Result.class);
        error.setAccessible(true);
        error.invoke(panel,new IptvHealth.Result(R.string.iptv_gone,410));
        assertEquals(List.of("removeListener","release"),events);
        assertNull(getField(panel,"player"));
        assertNull(getField(panel,"listener"));
        assertNull(texture.getParent());
        assertFalse(panel.getKeepScreenOn());
        assertEquals("2",panel.selection());
        press(panel,KEYCODE_DPAD_CENTER);
        assertSame(texture,preview.getChildAt(0));
        assertFalse(panel.getKeepScreenOn());
        events.clear();
        trackPlayer(panel,events);
        panel.dispose();
        panel.dispose();
        assertEquals(List.of("removeListener","release"),events);
        assertNull(texture.getParent());
        assertNull(getField(panel,"player"));
        assertNull(getField(panel,"listener"));
    }

    @Test public void lateMirrorTimeoutCannotRetuneAfterClose() throws Exception {
        IptvStore.Channel channel=new IptvStore.Channel("1","One","https://example.org/a.m3u8",
                "","","","",false,List.of(),List.of("https://example.org/b.m3u8"));
        IptvPanel panel=new IptvPanel(RuntimeEnvironment.getApplication(),1280,720,510,
                List.of(channel),"1",()->{},()->{});
        panel.start();
        IptvFallback route=new IptvFallback(channel,true);
        IptvWarmup attempt=IptvWarmup.forRoute(route);
        assertNotNull(attempt);
        setField(panel,"sources",route);
        setField(panel,"warmup",attempt);
        setField(attempt,"loading",true);
        setField(attempt,"deadline",android.os.SystemClock.elapsedRealtime()+2500L);
        java.lang.reflect.Method error=IptvPanel.class.getDeclaredMethod("error",IptvHealth.Result.class);
        error.setAccessible(true);
        error.invoke(panel,new IptvHealth.Result(R.string.iptv_timeout,0));
        Runnable fallback=getField(attempt,"fallback");
        assertNotNull(fallback);
        panel.dispose();
        fallback.run();
        assertEquals(channel.url,route.url());
        assertNull(getField(panel,"warmup"));
        assertNull(getField(panel,"player"));
    }

    @Test public void hlsOnlyLoadsHttpOnSelectedLanOrigin(){
        String origin="http://10.0.2.2:18410";
        assertTrue(IptvDataSource.allowed(origin,origin+"/segment.ts"));
        assertTrue(IptvDataSource.allowed(origin,"https://edge.example.org/path?sig=value"));
        for(String bad:new String[]{"file:///private","content://media/1","http://localhost/list",
                "http://127.0.0.1/list","http://10.0.2.2:18411/list",
                "http://10.0.2.2:18410@10.0.2.1/list","http://example.org/list"}){
            assertFalse(IptvDataSource.allowed(origin,bad));
        }
        assertFalse(IptvDataSource.allowed("https://cdn.example.org",origin+"/private.ts"));
        assertFalse(IptvDataSource.allowed("https://cdn.example.org","https://127.0.0.1/local.ts"));
    }

    @Test public void sourceFailuresKeepIdentityAndStopUntilExplicitRetry() throws Exception {
        Context c=RuntimeEnvironment.getApplication();
        IptvStore.Channel ch=new IptvStore.Channel("ch","News","https://example.org/a","Local","epg","","RU",
                false,List.of(),List.of("https://example.org/b","https://example.org/c"));
        IptvStore.Channel other=new IptvStore.Channel("two","Sports","https://example.org/d","","","");
        IptvPanel panel=new IptvPanel(c,800,1280,1120,List.of(ch,other),"ch",()->{},()->{});
        java.lang.reflect.Field field=IptvPanel.class.getDeclaredField("sources");
        field.setAccessible(true);
        java.lang.reflect.Method error=IptvPanel.class.getDeclaredMethod("error",IptvHealth.Result.class);
        error.setAccessible(true);
        IptvHealth.Result gone=new IptvHealth.Result(R.string.iptv_gone,410);
        try {
            assertTrue(IptvFallback.enabled(c));
            panel.start();
            IptvFallback attempt=(IptvFallback)field.get(panel);
            assertEquals(ch.url,attempt.url());
            for (String backup:ch.alternatives) {
                assertTrue(attempt.hasNext());
                error.invoke(panel,gone);
                assertEquals(backup,attempt.url());
                assertEquals("ch",panel.selection());
                assertFalse(panel.getKeepScreenOn());
            }
            assertFalse(attempt.hasNext());
            error.invoke(panel,gone);
            assertFalse(attempt.advance(false));
            ArrayList<View> errors=new ArrayList<>();
            panel.findViewsWithText(errors,"410",View.FIND_VIEWS_WITH_TEXT);
            assertEquals(1,errors.size());
            press(panel,KEYCODE_DPAD_CENTER);
            assertNull(getField(panel,"primaryFailure"));
            assertEquals(ch.url,((IptvFallback)field.get(panel)).url());
            assertFalse(panel.getKeepScreenOn());
            error.invoke(panel,gone);
            press(panel,KEYCODE_DPAD_DOWN);
            assertNull(getField(panel,"primaryFailure"));
            assertEquals(other.url,((IptvFallback)field.get(panel)).url());
            IptvFallback.setEnabled(c,false);
            press(panel,KEYCODE_DPAD_UP);
            error.invoke(panel,gone);
            assertEquals(ch.url,((IptvFallback)field.get(panel)).url());
            assertFalse(((IptvFallback)field.get(panel)).advance(false));
        } finally {
            panel.dispose();
            IptvFallback.setEnabled(c,true);
        }
    }
}
