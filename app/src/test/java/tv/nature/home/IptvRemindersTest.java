package tv.nature.home;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Rect;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.security.KeyStore;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import tv.nature.home.IptvReminderStore.Item;
import tv.nature.home.IptvStore.Channel;
import tv.nature.home.IptvStore.Program;

import static android.view.KeyEvent.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static tv.nature.home.IptvParserTest.text;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class IptvRemindersTest {
    private static final long MINUTE=60_000L;
    private static final DateTimeFormatter XML_TIME=DateTimeFormatter.ofPattern("yyyyMMddHHmmss",Locale.ROOT)
            .withZone(ZoneOffset.UTC);
    private Application app;
    private Channel channel;
    private long now,start;

    @Before public void setup() throws Exception {
        app=RuntimeEnvironment.getApplication();
        IptvStore.clear(app);
        IptvStore.importFile(app,false,text("#EXTM3U\n#EXTINF:-1 tvg-id=\"station\",Station\n"+
                "https://example.test/stream?key=private\n"));
        channel=IptvStore.page(app,"","","",false,false,0,10).items.get(0);
        now=System.currentTimeMillis()/1000*1000;
        start=now+15*MINUTE;
    }

    private static Program show(long start) {return new Program("Новости",start,start+25*MINUTE);}
    private static String time(long stamp) {return XML_TIME.format(Instant.ofEpochMilli(stamp))+" +0000";}
    private static String schedule(Program... shows) {
        StringBuilder xml=new StringBuilder("<tv><channel id=\"station\"><display-name>Station</display-name></channel>");
        for(Program p:shows)xml.append("<programme channel=\"station\" start=\"").append(time(p.start))
                .append("\" stop=\"").append(time(p.end)).append("\"><title>").append(p.title)
                .append("</title></programme>");
        return xml.append("</tv>").toString();
    }

    private void guide(Program... shows) throws Exception {
        IptvStore.importFile(app,true,text(schedule(shows)));
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Config(sdk=34)
    public void previewReminders() throws Exception {
        IptvReminders empty=new IptvReminders(app,null,null,null,()->{},Runnable::run);
        idle();
        IptvAirMenuTest.frame(empty,"player-empty");
        empty.dispose();
        String[] names={"Новости дня","Зимние маршруты","Ночное небо","Теннис","Жизнь рифа","Вечер джаза"};
        Program[] shows=new Program[names.length];
        for(int i=0;i<shows.length;i++)shows[i]=new Program(names[i],start+i*30*MINUTE,start+(i+1)*30*MINUTE);
        guide(shows);
        for(int i=0;i<shows.length;i++)
            assertTrue(IptvReminderStore.save(app,channel.id,shows[i],i%2==0?0:5*MINUTE,now));
        IptvReminders choices=new IptvReminders(app,channel.id,"Панорама",shows[1],()->{},Runnable::run);
        IptvAirMenuTest.frame(choices,"player-choice");
        choices.dispose();
        IptvReminders list=new IptvReminders(app,null,null,null,()->{},Runnable::run);
        idle();
        assertTrue(contains(list,names[0]));
        IptvAirMenuTest.frame(list,"player-reminders");
        assertTrue(list.findViewWithTag(5).performClick());
        assertTrue(contains(list,names[5]));
        IptvAirMenuTest.frame(list,"player-last");
        list.dispose();
        FrameLayout root=new FrameLayout(app);
        root.layout(0,0,1920,1080);
        IptvReminderHost host=new IptvReminderHost(root,()->true,c->fail("unexpected launch"),r->{});
        Item first=IptvReminderStore.list(app,now).get(0);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(host,"show",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Item.class,first),
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(long.class,IptvStore.revision()));
        IptvAirMenuTest.frame(root,"player-due");
        assertTrue(host.dismiss());
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Config(sdk=34,qualifiers="ru-w640dp-h360dp-land-xhdpi")
    public void compactRemindersMiddlePageKeepsBothArrowsAndDeleteVisible() throws Exception {
        String[] names={"Новости","Дикая природа","Вечер джаза","Теннис","Кино",
                "Путешествие к вулканам Камчатки и берегам Тихого океана",
                "Наука и жизнь","Заповедники Севера","Мир коралловых рифов","Звёздное небо","Хоккей"};
        Program[] shows=new Program[names.length];
        for(int i=0;i<shows.length;i++)shows[i]=new Program(names[i],start+i*30*MINUTE,start+(i+1)*30*MINUTE);
        guide(shows);
        for(Program show:shows)assertTrue(IptvReminderStore.save(app,channel.id,show,0,now));
        IptvReminders list=new IptvReminders(app,null,null,null,()->{},Runnable::run);
        try {
            idle();
            assertTrue(list.findViewWithTag(5).performClick());
            IptvAirMenuTest.frame(list,"player-compact-reminders",1280,720);
            assertTrue(list.findViewWithTag(0).isFocused());
            IptvAirMenu menu=org.robolectric.util.ReflectionHelpers.getField(list,"menu");
            View body=org.robolectric.util.ReflectionHelpers.getField(menu,"body");
            ScrollView scroll=(ScrollView)body.getParent();
            if(scroll.isVerticalScrollBarEnabled())assertTrue(scroll.getPaddingEnd()>scroll.getVerticalScrollbarWidth());
            for(int i=0;i<5;i++){
                ViewGroup row=list.findViewWithTag(i);
                assertTrue(row.getContentDescription().toString().contains(names[i+5]));
                TextView delete=(TextView)row.getChildAt(1);
                assertEquals(app.getString(R.string.ui_delete),delete.getText().toString());
                assertTrue(row.getChildAt(0).getRight()<=delete.getLeft());
                assertActionVisible(scroll,delete);
            }
            TextView prev=list.findViewWithTag(5),next=list.findViewWithTag(6);
            assertEquals(app.getString(R.string.iptv_prev_page),prev.getText().toString());
            assertEquals(app.getString(R.string.iptv_next_page),next.getText().toString());
            assertActionVisible(scroll,prev);
            assertActionVisible(scroll,next);
            assertTrue(next.performClick());
            assertTrue(contains(list,names[10]));
            assertTrue(list.findViewWithTag(1).performClick());
            assertTrue(contains(list,names[5]));
            assertTrue(list.findViewWithTag(5).performClick());
            assertTrue(contains(list,names[0]));
        } finally {list.dispose();}
    }

    private static void assertActionVisible(ScrollView scroll,TextView action) {
        assertNotNull(action.getCompoundDrawablesRelative()[0]);
        assertEquals(0,action.getLayout().getEllipsisCount(0));
        Rect bounds=new Rect();
        action.getDrawingRect(bounds);
        scroll.offsetDescendantRectToMyCoords(action,bounds);
        assertTrue(bounds.top>=scroll.getScrollY() && bounds.bottom<=scroll.getScrollY()+scroll.getHeight());
        assertTrue(bounds.right<=scroll.getWidth()-scroll.getPaddingRight());
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Config(sdk=34,qualifiers="de-w640dp-h360dp-land-xhdpi")
    public void compactDueFitsTwoTitleLinesAndLocalizedActions() throws Exception {
        Program show=new Program("Auf den Spuren der Wale im Nordatlantik",start,start+30*MINUTE);
        guide(show);
        assertTrue(IptvReminderStore.save(app,channel.id,show,0,now));
        Item item=IptvReminderStore.list(app,now).get(0);
        FrameLayout root=new FrameLayout(app);
        root.layout(0,0,1280,720);
        IptvReminderHost host=new IptvReminderHost(root,()->true,c->fail("unexpected launch"),Runnable::run);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(host,"show",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Item.class,item),
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(long.class,IptvStore.revision()));
        try {
            IptvAirMenuTest.frame(root,"player-compact-due",1280,720);
            ViewGroup card=root.findViewWithTag("iptvReminderDue");
            TextView title=(TextView)card.getChildAt(1);
            assertEquals(show.title,title.getText().toString());
            assertEquals(2,title.getLineCount());
            assertEquals(0,title.getLayout().getEllipsisCount(1));
            assertTrue(title.getBottom()<=card.getChildAt(2).getTop());
            ViewGroup actions=(ViewGroup)card.getChildAt(3);
            TextView watch=(TextView)actions.getChildAt(0),close=(TextView)actions.getChildAt(1);
            assertEquals("Ansehen",watch.getText().toString());
            assertEquals("Schließen",close.getText().toString());
            assertTrue(Math.abs(watch.getWidth()-close.getWidth())<=1);
            for(TextView action:new TextView[]{watch,close}){
                assertNotNull(action.getCompoundDrawablesRelative()[0]);
                assertEquals(1,action.getLineCount());
                assertEquals(0,action.getLayout().getEllipsisCount(0));
            }
            assertTrue(close.isFocused());
            assertTrue(host.key(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_CENTER)));
            assertTrue(host.key(new KeyEvent(ACTION_UP,KEYCODE_DPAD_CENTER)));
            assertNull(root.findViewWithTag("iptvReminderDue"));
        } finally {host.dismiss();}
    }

    @Test public void saveReopenShiftCancelAndCleanup() throws Exception {
        Program original=show(start);
        guide(original);
        assertTrue(IptvReminderStore.save(app,channel.id,original,0,now));
        assertTrue(IptvReminderStore.save(app,channel.id,original,5*MINUTE,now));
        assertEquals(1,IptvReminderStore.list(app,now).size());
        assertEquals(start-5*MINUTE,IptvReminderStore.pending(app,now).next);
        // Reopening the database must not expose raw playlist keys or text in the reminder table.
        synchronized(IptvStore.class) {
            try(SQLiteDatabase db=IptvStore.open(app); Cursor c=db.rawQuery("SELECT * FROM reminders",null)) {
                assertTrue(c.moveToFirst());
                assertNotEquals(channel.id,c.getString(c.getColumnIndexOrThrow("channel")));
                assertNotEquals(original.title,c.getString(c.getColumnIndexOrThrow("title")));
                for(int i=0;i<c.getColumnCount();i++)assertFalse(c.getString(i).contains("private"));
            }
        }
        Program moved=show(start+10*MINUTE);
        guide(moved);
        Item item=IptvReminderStore.list(app,now).get(0);
        assertEquals(moved.start,item.start);
        assertEquals(moved.end,item.end);
        assertFalse(item.review);
        assertNull(IptvReminderStore.pending(app,start).due);
        assertNotNull(IptvReminderStore.pending(app,moved.start-5*MINUTE).due);
        IptvReminderStore.remove(app,item.id);
        assertNull(IptvReminderStore.pending(app,moved.start).due);
        assertTrue(IptvReminderStore.list(app,now).isEmpty());
        IptvStore.clear(app);
        assertNull(IptvReminderStore.pending(app,now).due);
        assertFalse(IptvStore.file(app).exists());
    }

    @Test public void missedOnceUntilEndAndNoExpiredReminders() throws Exception {
        Program p=show(start);
        guide(p);
        assertFalse(IptvReminderStore.save(app,channel.id,p,0,start));
        assertTrue(IptvReminderStore.save(app,channel.id,p,5*MINUTE,start-MINUTE));
        assertEquals(start,IptvReminderStore.pending(app,start-1).next);
        Item missed=IptvReminderStore.pending(app,start+MINUTE).due;
        assertNotNull(missed);
        assertEquals(channel.id,missed.channelId);
        assertEquals(p.title,missed.program);
        IptvReminderStore.shown(app,missed);
        assertNull(IptvReminderStore.pending(app,start+2*MINUTE).due);
        assertTrue(IptvReminderStore.list(app,p.end).isEmpty());
    }

    @Test public void ambiguousShiftIsNotAnAutomaticGuess() throws Exception {
        Program p=show(start);
        guide(p);
        assertTrue(IptvReminderStore.save(app,channel.id,p,0,now));
        guide(show(start+MINUTE),show(start+30*MINUTE));
        Item item=IptvReminderStore.list(app,now).get(0);
        assertTrue(item.review);
        assertEquals(start,item.start);
        assertNull(IptvReminderStore.pending(app,start).due);
        guide(p,show(start+30*MINUTE));
        assertFalse(IptvReminderStore.list(app,now).get(0).review);
    }

    @Test public void providerCorrectionIsAppliedOnceAndMissingGuideNeverTriggersWatch() throws Exception {
        Program p=show(start);
        guide(p);
        assertTrue(IptvReminderStore.save(app,channel.id,p,0,now));
        IptvGuide.shift(app,240);
        IptvGuide.shift(app,240);
        assertEquals(start+240*MINUTE,IptvReminderStore.list(app,now).get(0).start);
        assertNull(IptvReminderStore.pending(app,start).due);
        IptvGuide.disconnect(app);
        assertTrue(IptvReminderStore.list(app,now).get(0).review);
        assertNull(IptvReminderStore.pending(app,start+240*MINUTE).due);
    }

    @Test public void primaryCorrectionCannotMoveOrRemoveAnotherProvidersMatchingShow() throws Exception {
        KeyStore keys=KeyStore.getInstance("JCEKS");
        keys.load(null,null);
        IptvSecrets.testKeys(keys);
        try {
            Program p=show(start);
            guide(p);
            assertTrue(IptvReminderStore.save(app,channel.id,p,0,now));
            IptvGuide.shift(app,240);
            IptvProviders.addUrl(app,"Second","https://fixture.example/second.m3u",url->text(
                    "#EXTM3U\n#EXTINF:-1 tvg-id=\"station\",Station\nhttps://fixture.example/tv\n"),()->false);
            String owner=IptvProviders.list(app).get(1).id;
            String second=owner+channel.id;
            String epg="https://fixture.example/second.xml";
            IptvProviders.setGuide(app,owner,epg,url->text(schedule(p)),()->false);
            assertTrue(IptvReminderStore.save(app,second,p,0,now));
            IptvGuide.shift(app,480);
            assertEquals(2,IptvReminderStore.list(app,now).size());
            Item pending=IptvReminderStore.pending(app,start).due;
            assertNotNull(pending);
            assertEquals(second,pending.channelId);
            assertEquals(0,pending.offset);
            Program moved=show(start+10*MINUTE);
            IptvProviders.setGuide(app,owner,epg,url->text(schedule(moved)),()->false);
            assertNull(IptvReminderStore.pending(app,start).due);
            assertEquals(second,IptvReminderStore.pending(app,moved.start).due.channelId);
            IptvProviders.remove(app,owner);
            List<Item> remaining=IptvReminderStore.list(app,now);
            assertEquals(1,remaining.size());
            assertEquals(channel.id,remaining.get(0).channelId);
            assertEquals(start+480*MINUTE,remaining.get(0).start);
        } finally {
            IptvSecrets.testKeys(null);
        }
    }

    @Test public void disablingAHiddenSourcePreservesItsRemindersUntilExplicitRemoval() throws Exception {
        Program p=show(start);
        guide(p);
        assertTrue(IptvReminderStore.save(app,channel.id,p,0,now));
        IptvProviders.enabled(app,IptvProviders.PRIMARY,false);
        assertTrue(IptvReminderStore.list(app,now).isEmpty());
        assertNull(IptvReminderStore.pending(app,start).due);
        assertEquals(1,IptvProviders.list(app).get(0).reminders);
        assertFalse(IptvReminderStore.save(app,channel.id,p,0,now));
        IptvProviders.enabled(app,IptvProviders.PRIMARY,true);
        assertEquals(channel.id,IptvReminderStore.pending(app,start).due.channelId);
        IptvProviders.remove(app,IptvProviders.PRIMARY);
        assertTrue(IptvReminderStore.list(app,now).isEmpty());
    }

    private static void idle() {shadowOf(Looper.getMainLooper()).idle();}
    private static boolean contains(View root,String text) {
        if(root instanceof TextView && ((TextView)root).getText().toString().contains(text))return true;
        if(root instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++)if(contains(group.getChildAt(i),text))return true;
        }
        return false;
    }

    @Test public void remoteAndTouchUseTheSameListAndSuppressOrphanKeyUp() throws Exception {
        Program p=show(now+3*MINUTE);
        guide(p);
        var controller=Robolectric.buildActivity(Activity.class).setup();
        Activity activity=controller.get();
        int[] back={0};
        IptvReminders editor=new IptvReminders(activity,channel.id,channel.name,p,()->back[0]++,Runnable::run);
        activity.setContentView(editor);
        assertTrue(contains(editor,app.getString(R.string.iptv_remind_start)));
        assertFalse(contains(editor,app.getString(R.string.iptv_remind_early)));
        assertFalse(editor.key(new KeyEvent(ACTION_DOWN,KEYCODE_VOLUME_UP)));
        assertTrue(editor.key(new KeyEvent(ACTION_UP,KEYCODE_DPAD_CENTER)));
        assertTrue(IptvReminderStore.list(app,now).isEmpty());
        editor.key(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_CENTER));
        editor.key(new KeyEvent(ACTION_UP,KEYCODE_DPAD_CENTER));
        idle();
        assertEquals(1,back[0]);
        editor.dispose();
        IptvReminders list=new IptvReminders(activity,null,null,null,()->back[0]++,Runnable::run);
        activity.setContentView(list);
        idle();
        assertTrue(contains(list,channel.name));
        assertTrue(contains(list,p.title));
        assertTrue(contains(list,app.getString(R.string.ui_delete)));
        View remove=list.findViewWithTag(0);
        assertTrue(remove.performClick());
        idle();
        assertTrue(IptvReminderStore.list(app,now).isEmpty());
        assertTrue(contains(list,app.getString(R.string.iptv_reminders_empty)));
        list.dispose();
        controller.pause().stop().destroy();
    }

    @Test public void onlyExplicitWatchOpensChannelAfterForegroundReturn() throws Exception {
        Program p=show(now+MINUTE);
        guide(p);
        assertTrue(IptvReminderStore.save(app,channel.id,p,5*MINUTE,now-6*MINUTE));
        var controller=Robolectric.buildActivity(Activity.class).setup();
        FrameLayout root=new FrameLayout(controller.get());
        controller.get().setContentView(root);
        controller.windowFocusChanged(true);
        List<Channel> opened=new ArrayList<>();
        IptvReminderHost host=new IptvReminderHost(root,()->true,opened::add,Runnable::run);
        host.resume();
        host.pause();
        idle();
        assertNull(root.findViewWithTag("iptvReminderDue"));
        assertTrue(opened.isEmpty());
        host.resume();
        idle();
        assertNotNull(root.findViewWithTag("iptvReminderDue"));
        assertFalse(host.key(new KeyEvent(ACTION_DOWN,KEYCODE_VOLUME_DOWN)));
        assertTrue(host.key(new KeyEvent(ACTION_UP,KEYCODE_ENTER)));
        assertTrue(opened.isEmpty());
        host.key(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_LEFT));
        host.key(new KeyEvent(ACTION_DOWN,KEYCODE_ENTER));
        host.key(new KeyEvent(ACTION_UP,KEYCODE_ENTER));
        idle();
        assertEquals(1,opened.size());
        assertEquals(channel.id,opened.get(0).id);
        assertNull(root.findViewWithTag("iptvReminderDue"));
        controller.get().sendBroadcast(new Intent(Intent.ACTION_TIMEZONE_CHANGED));
        idle();
        assertNull(root.findViewWithTag("iptvReminderDue"));
        host.pause();
        controller.pause().stop().destroy();
    }
}
