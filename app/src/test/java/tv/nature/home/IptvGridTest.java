package tv.nature.home;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import tv.nature.home.IptvStore.Channel;
import tv.nature.home.IptvStore.Program;

import static android.view.KeyEvent.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.getField;
import static tv.nature.home.IptvParserTest.text;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class IptvGridTest implements IptvGrid.Host {
    @org.junit.Rule public final IptvKeyRule subscriptionKeys=new IptvKeyRule();

    private ActivityController<Activity> activity;
    private IptvGrid grid;
    private final List<Channel> channels=new ArrayList<>();
    private int closed,settings,reminders;
    private Channel watched;
    private Program reminder;
    private Program archive;

    @Override public void close(){closed++;}
    @Override public void settings(){settings++;}
    @Override public void watch(Channel c){watched=c;}
    @Override public void archive(Channel c,Program p){
        assertEquals(channels.get(0).id,c.id);
        archive=p;
    }
    @Override public void reminders(Channel c,Program p){
        if(p!=null)assertEquals(channels.get(0).id,c.id);
        else assertNull(c);
        reminder=p;
        reminders++;
    }

    @Before public void setup() throws Exception {
        activity=Robolectric.buildActivity(Activity.class).setup();
        IptvStore.clear(activity.get());
    }

    @After public void cleanup() throws Exception {
        if(grid!=null)grid.dispose();
        activity.pause().stop().destroy();
    }

    private void open(boolean search) throws Exception {
        grid=new IptvGrid(activity.get(),1920,1080,channels,0,search,this);
        activity.get().setContentView(grid);
        idle();
    }

    private void idle() throws Exception {
        ThreadPoolExecutor reader=getField(grid,"reader");
        reader.submit(()->{}).get(10,TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void key(int code){
        assertTrue(grid.key(new KeyEvent(ACTION_DOWN,code)));
        assertTrue(grid.key(new KeyEvent(ACTION_UP,code)));
    }

    private View view(String name){return grid.findViewWithTag(name);}
    private static void touch(View view,int action,float x){
        MotionEvent event=MotionEvent.obtain(0,20,action,x,20,0);
        try{assertTrue(view.dispatchTouchEvent(event));}finally{event.recycle();}
    }
    private String value(String name){return ((TextView)view(name)).getText().toString();}
    private static String stamp(long time){
        return DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(time));
    }

    private void screenshot(String scene) throws Exception {
        screenshot(scene,1920,1080);
    }

    private void screenshot(String scene,int w,int h) throws Exception {
        grid.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        grid.layout(0,0,w,h);
        Bitmap frame=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(frame);
        android.widget.ImageView wall=new android.widget.ImageView(grid.getContext());
        wall.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        wall.setImageResource(R.drawable.nature_1);
        wall.layout(0,0,w,h);
        wall.draw(canvas);
        grid.draw(canvas);
        try(FileOutputStream file=new FileOutputStream(new File(System.getProperty("tv.previews"),scene+".png"))){
            assertTrue(frame.compress(Bitmap.CompressFormat.PNG,100,file));
        }finally{frame.recycle();}
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void syntheticGuideAndSearchScreens() throws Exception {
        String[] names={"Панорама","Путешествия","Кино","Стадион","Океан","Музыка"};
        String[] shows={"Новости дня","Зимние маршруты","Ночное небо","Теннис","Жизнь рифа","Вечер джаза"};
        StringBuilder list=new StringBuilder("#EXTM3U\n");
        StringBuilder xml=new StringBuilder("<tv>");
        long now=System.currentTimeMillis();
        for(int i=0;i<names.length;i++){
            list.append("#EXTINF:-1 tvg-id=\"m").append(i).append("\",").append(names[i])
                    .append("\nhttps://tv.example/").append(i).append(".m3u8\n");
            xml.append("<channel id=\"m").append(i).append("\"><display-name>")
                    .append(names[i]).append("</display-name></channel>");
            long start=now-(16+i)*60_000L;
            for(int j=0;j<4;j++){
                long end=start+(35+i*4)*60_000L;
                if(i!=3||j!=1)xml.append("<programme channel=\"m").append(i).append("\" start=\"")
                        .append(stamp(start)).append("\" stop=\"").append(stamp(end)).append("\"><title>")
                        .append(j==0?shows[i]:j==1?"Новости":"В студии").append("</title></programme>");
                start=end;
            }
        }
        xml.append("</tv>");
        IptvStore.importUrl(activity.get(),false,"https://tv.example/ch.m3u",u->text(list.toString()));
        IptvStore.importUrl(activity.get(),true,"https://tv.example/guide.xml",u->text(xml.toString()));
        channels.addAll(IptvStore.page(activity.get(),"","","",false,false,0,6).items);
        assertEquals(6,channels.size());
        open(false);
        key(KEYCODE_DPAD_DOWN);
        screenshot("iptv-grid");
        view("gridSearch").requestFocusFromTouch();
        screenshot("iptv-grid-toolbar");
        view("gridSearch").performClick();
        ((EditText)view("gridQuery")).setText("новости");
        key(KEYCODE_ENTER);
        idle();
        assertEquals(View.VISIBLE,view("gridHit4").getVisibility());
        screenshot("iptv-grid-search");
        grid.activate(channels.get(0).withArchive("2+?s={utc}&d={duration}"),
                new IptvStore.Program("Новости дня",now-600000L,now+1200000L));
        assertTrue(view("gridWatch").hasFocus());
        assertEquals(View.VISIBLE,view("gridArchive").getVisibility());
        screenshot("iptv-grid-detail");
        key(KEYCODE_BACK);
        assertTrue(view("gridHit0").hasFocus());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers="ru-w640dp-h360dp-land-xhdpi")
    public void compactSearchKeepsProgrammeOnSecondLine() throws Exception {
        String name=String.join(" ",java.util.Collections.nCopies(14,"Региональный ТВ"));
        seed("",name);
        grid=new IptvGrid(activity.get(),1280,720,channels,0,true,this);
        activity.get().setContentView(grid);
        idle();
        ((EditText)view("gridQuery")).setText("новости");
        key(KEYCODE_ENTER);
        idle();
        screenshot("air-compact-search",1280,720);
        TextView hit=(TextView)view("gridHit0");
        assertTrue(hit.hasFocus());
        assertTrue(hit.getContentDescription().toString().contains(name));
        assertEquals(2,hit.getLineCount());
        assertEquals(hit.getText().toString().indexOf("Новости"),hit.getLayout().getLineStart(1));
        assertEquals(0,hit.getLayout().getEllipsisCount(1));
        assertNull(watched);
    }

    private void seed() throws Exception {seed("");}

    private void seed(String attrs) throws Exception {
        seed(attrs,"Канал 1");
    }

    private void seed(String attrs,String name) throws Exception {
        String list="#EXTM3U\n#EXTINF:-1 tvg-id=\"s\""+attrs+","+name+"\nhttps://tv.example/one.m3u8\n";
        IptvStore.importUrl(activity.get(),false,"https://tv.example/t.m3u",u->text(list));
        Channel c=IptvStore.page(activity.get(),"","","",false,false,0,1).items.get(0);
        channels.add(c);
        IptvStore.toggle(activity.get(),c.id);
        long now=System.currentTimeMillis();
        StringBuilder xml=new StringBuilder("<tv><channel id=\"s\"><display-name>Канал 1</display-name></channel>");
        for(int i=-1;i<=7;i++){
            long start=now-300_000+i*600_000;
            xml.append("<programme channel=\"s\" start=\"").append(stamp(start))
                    .append("\" stop=\"").append(stamp(start+600_000)).append("\"><title>Новости ")
                    .append(i).append("</title></programme>");
        }
        xml.append("</tv>");
        IptvStore.importUrl(activity.get(),true,"https://tv.example/g.xml",u->text(xml.toString()));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void replayFilterExcludesFutureAndReplayIsAlwaysExplicit() throws Exception {
        seed(" catchup=\"default\" catchup-days=\"3\" catchup-source=\"https://tv.example/replay/{utc}/{duration}.m3u8\"");
        open(false);
        assertEquals(3,IptvArchive.days(channels.get(0)));
        assertTrue(value("gridStatus"),value("gridStatus").contains("Повтор"));
        key(KEYCODE_ENTER);
        assertTrue(view("gridWatch").hasFocus());
        key(KEYCODE_DPAD_RIGHT);
        assertTrue(view("gridArchive").hasFocus());
        key(KEYCODE_BACK);
        assertNull(watched);
        assertNull(archive);
        view("gridSearch").performClick();
        ((EditText)view("gridQuery")).setText("новости");
        view("gridAvailable").performClick();
        idle();
        assertTrue(view("gridAvailable").isSelected());
        assertNotNull(((android.widget.TextView)view("gridAvailable")).getCompoundDrawablesRelative()[0]);
        screenshot("finish-replays");
        assertTrue(value("gridHit0"),value("gridHit0").contains("Новости 0"));
        assertTrue(value("gridHit1"),value("gridHit1").contains("Новости -1"));
        assertEquals(View.GONE,view("gridHit2").getVisibility());
        key(KEYCODE_DPAD_DOWN);
        key(KEYCODE_DPAD_DOWN);
        key(KEYCODE_ENTER);
        assertTrue(view("gridArchive").hasFocus());
        assertNull(view("gridWatch"));
        key(KEYCODE_ENTER);
        assertEquals("Новости -1",archive.title);
        assertNull(watched);
        grid.resume();
        assertTrue(view("gridHit1").hasFocus());
    }

    @Test public void programmeNavigationDoesNotTuneBeforeExplicitOk() throws Exception {
        seed();
        open(false);
        assertTrue(value("gridStatus"),value("gridStatus").contains("Новости 0"));
        View row=view("gridRows0");
        assertTrue(row.createAccessibilityNodeInfo().isScrollable());
        assertTrue(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD,null));
        assertTrue(row.getContentDescription().toString().contains("Новости 1"));
        assertTrue(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,null));
        assertTrue(row.getContentDescription().toString().contains("Новости 0"));
        Bitmap image=Bitmap.createBitmap(1920,1080,Bitmap.Config.ARGB_8888);
        grid.draw(new Canvas(image));
        image.recycle();
        key(KEYCODE_DPAD_RIGHT);
        assertTrue(value("gridStatus").contains("Новости 1"));
        key(KEYCODE_DPAD_CENTER);
        assertEquals("Новости 1",reminder.title);
        grid.resume();
        assertNull(watched);
        key(KEYCODE_DPAD_LEFT);
        key(KEYCODE_ENTER);
        assertSame(channels.get(0),watched);
        key(KEYCODE_DPAD_UP);
        key(KEYCODE_ENTER);
        idle();
        assertTrue(value("gridStatus").contains("Новости 0"));
        assertFalse(grid.key(new KeyEvent(ACTION_DOWN,KEYCODE_MENU)));
        key(KEYCODE_DPAD_UP);
        key(KEYCODE_DPAD_RIGHT);
        key(KEYCODE_DPAD_RIGHT);
        key(KEYCODE_DPAD_CENTER);
        assertEquals(2,reminders);
        assertNull(reminder);
        key(KEYCODE_DPAD_RIGHT);
        key(KEYCODE_DPAD_CENTER);
        assertEquals(1,settings);
        key(KEYCODE_DPAD_LEFT);
        key(KEYCODE_DPAD_DOWN);
        assertFalse(grid.key(new KeyEvent(ACTION_DOWN,KEYCODE_VOLUME_UP)));
        key(KEYCODE_BACK);
        assertEquals(1,closed);
    }

    @Test public void rapidlyPageAndBrowseHundredRowsWithoutRetuningThenReturnFromSearch() throws Exception {
        for(int i=1;i<=120;i++)channels.add(new Channel("c"+i,"Канал "+i,"https://tv.example/"+i,"","",""));
        open(false);
        IptvTimeline timeline=getField(grid,"timeline");
        long selected=timeline.cursor;
        for(int i=0;i<104;i++)key(KEYCODE_DPAD_DOWN);
        key(KEYCODE_CHANNEL_UP);
        key(KEYCODE_CHANNEL_DOWN);
        idle();
        assertEquals(104,(int)getField(grid,"selected"));
        TextView hint=getField(grid,"hint");
        assertTrue(hint.getText().toString().contains("CH±"));
        assertFalse(hint.getText().toString().contains(grid.getContext().getString(R.string.iptv_add_guide)));
        assertTrue(view("gridRows4").hasFocus());
        assertEquals(selected,timeline.cursor);
        assertNull(watched);
        assertEquals(0,reminders);
        for(int i=0;i<5;i++)key(KEYCODE_DPAD_UP);
        assertTrue(view("gridNow").hasFocus());
        key(KEYCODE_DPAD_UP);
        assertEquals(99,(int)getField(grid,"selected"));
        key(KEYCODE_DPAD_DOWN);
        key(KEYCODE_DPAD_UP);
        key(KEYCODE_DPAD_RIGHT);
        key(KEYCODE_DPAD_CENTER);
        assertTrue(view("gridQuery").hasFocus());
        key(KEYCODE_BACK);
        idle();
        assertEquals(0,closed);
        assertEquals(selected,timeline.cursor);
        key(KEYCODE_DPAD_DOWN);
        for(int i=0;i<4;i++)key(KEYCODE_DPAD_DOWN);
        assertTrue(view("gridRows4").hasFocus());
        assertEquals(104,(int)getField(grid,"selected"));
        assertNull(watched);
        key(KEYCODE_ENTER);
        assertSame(channels.get(104),watched);
        View row=view("gridRows2");
        touch(row,MotionEvent.ACTION_DOWN,30);
        touch(row,MotionEvent.ACTION_MOVE,300);
        touch(row,MotionEvent.ACTION_UP,300);
        assertSame(channels.get(104),watched);
        touch(row,MotionEvent.ACTION_DOWN,50);
        touch(row,MotionEvent.ACTION_UP,50);
        assertSame(channels.get(102),watched);
    }

    @Test public void searchOrderFiltersPagingDetailsAndBackPreserveQueryAndFocus() throws Exception {
        seed();
        open(true);
        EditText query=(EditText)view("gridQuery");
        query.setText("вОст");
        key(KEYCODE_ENTER);
        idle();
        assertTrue(value("gridHit0"),value("gridHit0").contains("Новости 0"));
        assertTrue(value("gridHit1").contains("Новости 1"));
        key(KEYCODE_DPAD_DOWN);
        key(KEYCODE_DPAD_CENTER);
        assertEquals("Новости 1",reminder.title);
        key(KEYCODE_DPAD_RIGHT);
        idle();
        assertTrue(value("gridHit3"),value("gridHit3").contains("Новости -1"));
        key(KEYCODE_DPAD_DOWN);
        key(KEYCODE_DPAD_DOWN);
        key(KEYCODE_DPAD_DOWN);
        key(KEYCODE_DPAD_CENTER);
        assertTrue(view("gridBack").hasFocus());
        key(KEYCODE_BACK);
        assertEquals("вОст",query.getText().toString());
        assertTrue(view("gridHit3").hasFocus());
        key(KEYCODE_CHANNEL_UP);
        idle();
        key(KEYCODE_DPAD_UP);
        key(KEYCODE_DPAD_LEFT);
        assertTrue(view("gridScope").hasFocus());
        key(KEYCODE_DPAD_CENTER);
        idle();
        assertTrue(value("gridHit0").contains("Новости 0"));
        key(KEYCODE_DPAD_LEFT);
        key(KEYCODE_DPAD_CENTER);
        idle();
        assertEquals(View.GONE,view("gridHit1").getVisibility());
        key(KEYCODE_DPAD_DOWN);
        key(KEYCODE_DPAD_CENTER);
        assertEquals(channels.get(0).id,watched.id);
        key(KEYCODE_BACK);
        assertEquals(1,closed);
    }

    @Test public void emptyGuideStillOffersSetupAndEmptySearchNeverSwitchesAStream() throws Exception {
        open(false);
        assertTrue(view("gridNow").hasFocus());
        view("gridSettings").performClick();
        assertEquals(1,settings);
        view("gridSearch").performClick();
        key(KEYCODE_ENTER);
        assertTrue(view("gridQuery").hasFocus());
        ((EditText)view("gridQuery")).setText("Неизвестная передача");
        key(KEYCODE_ENTER);
        idle();
        assertEquals(View.VISIBLE,view("gridSearchStatus").getVisibility());
        assertNull(watched);
        grid.dispose();
        assertFalse(grid.key(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_CENTER)));
    }
}
