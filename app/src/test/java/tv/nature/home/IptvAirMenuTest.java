package tv.nature.home;

import android.app.Application;
import android.view.View;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.util.LruCache;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Proxy;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import org.robolectric.annotation.GraphicsMode;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static android.view.KeyEvent.*;
import static org.robolectric.util.ReflectionHelpers.getField;
import static org.robolectric.util.ReflectionHelpers.setField;
import static org.robolectric.util.ReflectionHelpers.callInstanceMethod;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
public class IptvAirMenuTest {
    @Test public void archiveActionsRecoverToGridOrLiveAfterFailure(){
        IptvPanel p=panel();
        IptvStore.Channel c=new IptvStore.Channel("c1","C 1","https://example.org/c1.m3u8","Group","id1","")
                .withArchive("2+?s={utc}&d={duration}");
        long now=System.currentTimeMillis();
        IptvStore.Program program=new IptvStore.Program("Replay",now-180000,now-30000);
        try{
            press(p,KEYCODE_GUIDE);
            IptvGrid grid=getField(p,"grid");
            assertNotNull(grid);
            for(boolean error:new boolean[]{false,true}){
                org.robolectric.util.ReflectionHelpers.callInstanceMethod(p,"startRecording",
                    org.robolectric.util.ReflectionHelpers.ClassParameter.from(IptvStore.Channel.class,c),
                    org.robolectric.util.ReflectionHelpers.ClassParameter.from(IptvStore.Program.class,program));
                assertSame(program,getField(p,"recording"));
                assertEquals(android.view.View.GONE,grid.getVisibility());
                press(p,KEYCODE_DPAD_RIGHT);
                if(error){
                    org.robolectric.util.ReflectionHelpers.callInstanceMethod(p,"recordingActions",
                        org.robolectric.util.ReflectionHelpers.ClassParameter.from(int.class,R.string.iptv_replay_error));
                    press(p,KEYCODE_ENTER);
                    assertNull(getField(p,"grid"));
                }else{
                    press(p,KEYCODE_BACK);
                    assertNotNull(getField(p,"menu"));
                    press(p,KEYCODE_BACK);
                    assertSame(program,getField(p,"recording"));
                    press(p,KEYCODE_ENTER);
                    press(p,KEYCODE_DPAD_DOWN);
                    press(p,KEYCODE_ENTER);
                    assertEquals(android.view.View.VISIBLE,grid.getVisibility());
                }
                assertNull(getField(p,"recording"));
                assertEquals("c1",p.selection());
            }
        }finally{p.dispose();}
    }

    private void shot(IptvPanel panel,String scene) throws Exception {
        shot(panel,scene,1920,1080);
    }

    private void shot(IptvPanel panel,String scene,int w,int h) throws Exception {
        frame(panel.findViewWithTag("iptvAirMenu"),scene,w,h);
    }

    static void frame(View layer,String scene) throws Exception {
        frame(layer,scene,1920,1080);
    }

    static void frame(View layer,String scene,int w,int h) throws Exception {
        layer.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        layer.layout(0,0,w,h);
        Bitmap frame=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(frame);
        ImageView wall=new ImageView(layer.getContext());
        wall.setScaleType(ImageView.ScaleType.CENTER_CROP);
        wall.setImageResource(R.drawable.nature_1);
        wall.layout(0,0,w,h);
        wall.draw(canvas);
        layer.draw(canvas);
        try(FileOutputStream file=new FileOutputStream(new File(System.getProperty("tv.previews"),scene+".png"))){
            assertTrue(frame.compress(Bitmap.CompressFormat.PNG,100,file));
        }finally{frame.recycle();}
    }

    private IptvAirMenu shelf(IptvPanel p,List<IptvStore.Channel> channels,int pos,boolean enabled){
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(p,"recentPage",
                ClassParameter.from(List.class,channels),ClassParameter.from(int.class,pos),
                ClassParameter.from(boolean.class,enabled));
        return getField(p,"menu");
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers="ru-w640dp-h360dp-land-xhdpi")
    public void compactAirMenuAndRecentLogos() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        String logo="https://i.imgur.com/air-compact-test.png";
        String name="Панорама путешествий и открытий · Специальный выпуск о природе Дальнего Востока";
        String programme="Путешествие к вулканам Камчатки и берегам Тихого океана";
        List<IptvStore.Channel> list=new ArrayList<>();
        list.add(new IptvStore.Channel("c0",name,"https://tv.example/0.m3u8","ТВ","id0","","",logo));
        list.add(new IptvStore.Channel("c1","Республика","https://tv.example/1.m3u8","ТВ","id1",""));
        list.add(new IptvStore.Channel("c2","Кино","https://tv.example/2.m3u8","ТВ","id2","","",
                "https://invalid.example/logo.png"));
        long now=System.currentTimeMillis();
        list.get(0).updateSchedule(java.util.Collections.singletonList(
                new IptvStore.Program(programme,now-300000,now+600000)));

        // A cache hit exercises the production binder without a network request.
        IptvLogos.Loader loader=org.robolectric.util.ReflectionHelpers.getStaticField(
                Class.forName(IptvLogos.class.getName()+"$Shared"),"loader");
        LruCache<String,Bitmap> images=getField(loader,"images");
        Bitmap mark=Bitmap.createBitmap(64,48,Bitmap.Config.ARGB_8888);
        Drawable glyph=app.getDrawable(R.drawable.iptv_air_menu).mutate();
        glyph.setTint(SoftLight.MINT);
        glyph.setBounds(8,0,56,48);
        glyph.draw(new Canvas(mark));
        images.put(logo,mark);
        IptvPanel p=new IptvPanel(app,1280,720,560,list,"c1",()->fail("Closed"),()->fail("Left"));
        try{
            IptvHistory history=getField(p,"history");
            history.update(app,list.get(0),IptvStore.revision(),true,false,0);
            history.update(app,list.get(1),IptvStore.revision(),true,false,1);
            p.openMenu();
            IptvAirMenu air=getField(p,"menu");
            assertEquals(0,air.position());
            for(int i=0;i<6;i++)press(p,KEYCODE_DPAD_DOWN);
            assertEquals(6,air.position());
            View layer=p.findViewWithTag("iptvAirMenu");
            TextView filter=layer.findViewWithTag(air.position());
            assertEquals(app.getString(R.string.iptv_working_only),filter.getText().toString());
            assertTrue(filter.isFocused());
            press(p,KEYCODE_DPAD_DOWN);
            shot(p,"air-compact-menu",1280,720);
            assertEquals(7,air.position());
            TextView last=layer.findViewWithTag(air.position());
            assertEquals(app.getString(R.string.ui_back),last.getText().toString());
            assertTrue(last.isFocused());
            View body=getField(air,"body");
            ScrollView scroll=(ScrollView)body.getParent();
            Rect bounds=new Rect();
            last.getDrawingRect(bounds);
            scroll.offsetDescendantRectToMyCoords(last,bounds);
            assertTrue(bounds.top>=scroll.getScrollY() && bounds.bottom<=scroll.getScrollY()+scroll.getHeight());
            if(scroll.isVerticalScrollBarEnabled())
                assertTrue(scroll.getPaddingEnd()>scroll.getVerticalScrollbarWidth());
            press(p,KEYCODE_ENTER);
            assertNull(getField(p,"menu"));

            IptvAirMenu recent=shelf(p,list,0,true);
            shot(p,"air-compact-recent",1280,720);
            layer=p.findViewWithTag("iptvAirMenu");
            FrameLayout first=layer.findViewWithTag(0),second=layer.findViewWithTag(1),third=layer.findViewWithTag(2);
            assertTrue(first.getWidth()>0);
            assertEquals(first.getWidth(),second.getWidth());
            assertEquals(name+" · "+programme,first.getContentDescription());
            List<ImageView> logos=getField(recent,"logos");
            assertEquals(2,logos.size());
            assertEquals(View.VISIBLE,logos.get(0).getVisibility());
            assertNotNull(logos.get(0).getDrawable());
            assertEquals(ImageView.ScaleType.FIT_CENTER,logos.get(0).getScaleType());
            assertEquals("Р",((TextView)second.getChildAt(0)).getText().toString());
            assertEquals(View.GONE,logos.get(1).getVisibility());
            assertEquals("К",((TextView)third.getChildAt(0)).getText().toString());
            press(p,KEYCODE_BACK);
            assertNull(logos.get(0).getDrawable());
            assertEquals("c1",p.selection());
        }finally{
            p.dispose();
            images.remove(logo);
            mark.recycle();
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers="ru-w960dp-h540dp-land-xhdpi")
    public void previewAirAndRecentPages() throws Exception {
        String[] names={"Панорама","Путешествия","Кино","Стадион","Океан","Музыка и культура региона"};
        String[] shows={"Новости дня","Зимние маршруты","Ночное небо","Теннис","Жизнь кораллового рифа и его обитателей"};
        List<IptvStore.Channel> channels=new ArrayList<>();
        long now=System.currentTimeMillis();
        for(int i=0;i<names.length;i++){
            IptvStore.Channel c=new IptvStore.Channel("c"+i,names[i],"https://tv.example/"+i+".m3u8","ТВ","id"+i,"");
            if(i<shows.length)c.updateSchedule(java.util.Collections.singletonList(
                    new IptvStore.Program(shows[i],now-(i+1)*600000L,now+(5-i)*600000L)));
            channels.add(c);
        }
        IptvPanel p=new IptvPanel(RuntimeEnvironment.getApplication(),1920,1080,760,channels,"c1",()->{},()->{});
        try{
            p.openMenu();
            shot(p,"air-menu");
            IptvAirMenu m=shelf(p,channels,1,true);
            assertEquals(1,m.position());
            shot(p,"air-recent");
            int width=p.findViewWithTag("iptvAirMenu").findViewWithTag(0).getWidth();
            assertTrue(width>0);
            m.focus(3);
            m.key(KEYCODE_DPAD_RIGHT,true);
            IptvAirMenu last=getField(p,"menu");
            assertNotSame(m,last);
            assertEquals(0,last.position());
            shot(p,"air-last");
            assertEquals(width,p.findViewWithTag("iptvAirMenu").findViewWithTag(0).getWidth());
            last.key(KEYCODE_DPAD_LEFT,true);
            m=getField(p,"menu");
            assertEquals(3,m.position());
            m.focus(6);
            m.confirm();
            IptvAirMenu confirm=getField(p,"menu");
            assertNotSame(m,confirm);
            assertEquals(0,confirm.position());
            shot(p,"air-clear");
            confirm.back();
            for(int count=1;count<4;count++){
                IptvAirMenu tail=shelf(p,channels.subList(0,count),count-1,true);
                tail.key(KEYCODE_DPAD_RIGHT,true);
                assertEquals(count-1,tail.position());
                tail.key(KEYCODE_DPAD_DOWN,true);
                assertEquals(count,tail.position());
                tail.key(KEYCODE_DPAD_UP,true);
                assertEquals(count-1,tail.position());
            }
            List<IptvStore.Channel> full=new ArrayList<>(channels);
            for(int i=6;i<12;i++)
                full.add(new IptvStore.Channel("c"+i,"ТВ "+i,"https://tv.example/"+i+".m3u8","ТВ","id"+i,""));
            m=shelf(p,full,5,true);
            shot(p,"air-middle");
            m.key(KEYCODE_DPAD_DOWN,true);
            assertEquals(4,m.position());
            m.key(KEYCODE_DPAD_UP,true);
            assertEquals(3,m.position());
            shelf(p,java.util.Collections.emptyList(),0,false);
            shot(p,"air-empty");
            assertEquals("c1",p.selection());
        }finally{p.dispose();}
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers="ru-w960dp-h540dp-land-xhdpi")
    public void previewNumberAndArchive() throws Exception {
        List<IptvStore.Channel> list=new ArrayList<>();
        for(int i=1;i<=12;i++)list.add(new IptvStore.Channel("c"+i,i==12?"Путешествия":"Панорама",
                "https://tv.example/"+i+".m3u8","ТВ","id"+i,""));
        IptvPanel p=new IptvPanel(RuntimeEnvironment.getApplication(),1920,1080,760,list,"c1",()->{},()->{});
        try{
            setField(p,"full",true);
            setField(p,"ready",true);
            callInstanceMethod(p,"resize");
            View video=getField(p,"video"),output=getField(p,"output");
            video.setBackground(null);
            p.setBackground(null);
            output.setVisibility(View.INVISIBLE);
            callInstanceMethod(p,"info",ClassParameter.from(boolean.class,false));
            press(p,KEYCODE_1);
            press(p,KEYCODE_2);
            frame(p,"player-number");
            android.widget.TextView overlay=getField(p,"numberOverlay");
            assertTrue(overlay.getText().toString().contains("Путешествия"));
            assertTrue(overlay.getWidth()<1920/2);
            p.openMenu();
            IptvAirMenu air=getField(p,"menu");
            air.focus(2);
            air.confirm();
            shot(p,"player-keypad");
            assertEquals(View.GONE,overlay.getVisibility());
            press(p,KEYCODE_1);
            press(p,KEYCODE_2);
            IptvAirMenu menu=getField(p,"menu");
            menu.focus(11);
            shot(p,"player-apply");
            press(p,KEYCODE_9);
            shot(p,"player-invalid");
            menu.key(KEYCODE_DPAD_LEFT,true);
            menu.key(KEYCODE_DPAD_LEFT,true);
            assertEquals(9,menu.position());
            menu.confirm();
            assertEquals("12",getField(p,"digits"));
            menu.back();
            assertEquals("c1",p.selection());
            callInstanceMethod(p,"dismiss");
            long now=System.currentTimeMillis();
            setField(p,"recordingChannel",list.get(11));
            setField(p,"recording",new IptvStore.Program("Зимние маршруты",now-7200000L,now-3600000L));
            callInstanceMethod(p,"resize");
            video.setBackground(null);
            callInstanceMethod(p,"recordingLabels",ClassParameter.from(long.class,1002L),ClassParameter.from(long.class,3600L));
            frame(p,"player-archive");
            android.widget.TextView info=getField(p,"time");
            assertTrue(info.getText().toString().contains("16:42 / 1:00:00"));
            assertTrue(info.getText().toString().contains(p.getContext().getString(R.string.iptv_more)));
            View track=getField(p,"track"),progress=getField(p,"progress");
            assertTrue(progress.getWidth()>0 && progress.getWidth()<track.getWidth());
            callInstanceMethod(p,"recordingLabels",ClassParameter.from(long.class,1002L),ClassParameter.from(long.class,-1L));
            assertEquals(View.INVISIBLE,track.getVisibility());
            assertFalse(info.getText().toString().contains(" / "));
            press(p,KEYCODE_ENTER);
            shot(p,"player-actions");
            press(p,KEYCODE_BACK);
            assertNull(getField(p,"menu"));
            callInstanceMethod(p,"recordingActions",ClassParameter.from(int.class,R.string.iptv_replay_error));
            shot(p,"player-error");
            View ring=getField(p,"ring");
            assertEquals(View.INVISIBLE,ring.getVisibility());
            callInstanceMethod(p,"recordingActions",ClassParameter.from(int.class,R.string.iptv_replay_ended));
            shot(p,"player-ended");
            assertEquals(View.INVISIBLE,ring.getVisibility());
            assertEquals("c1",p.selection());
        }finally{p.dispose();}
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers="uk-w640dp-h360dp-land-xhdpi")
    public void compactKeypadKeepsSixDigitsAndReturnsToNumber() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        String name="Панорама подорожей та відкриттів · Спеціальний випуск про природу Карпат";
        List<IptvStore.Channel> list=List.of(
                new IptvStore.Channel("c1","Кіно","https://tv.example/1.m3u8","ТВ","id1",""),
                new IptvStore.Channel("c2",name,"https://tv.example/2.m3u8","ТВ","id2",""));
        IptvPanel p=new IptvPanel(app,1280,720,560,list,"c1",()->fail("Closed"),()->fail("Left"));
        try{
            p.openMenu();
            IptvAirMenu air=getField(p,"menu");
            air.focus(2);
            press(p,KEYCODE_DPAD_CENTER);
            IptvAirMenu pad=getField(p,"menu");
            assertEquals(0,pad.position());
            for(int i=0;i<5;i++)press(p,KEYCODE_0);
            press(p,KEYCODE_NUMPAD_2);
            press(p,KEYCODE_9);
            for(int i=0;i<3;i++)press(p,KEYCODE_DPAD_DOWN);
            assertEquals(9,pad.position());
            shot(p,"player-compact-keypad",1280,720);
            TextView number=getField(pad,"number");
            assertEquals("000002",getField(p,"digits"));
            assertTrue(number.getText().toString().endsWith(name));
            assertEquals(1,number.getLineCount());
            assertTrue(number.getLayout().getEllipsisStart(0)>=6);
            View layer=p.findViewWithTag("iptvAirMenu");
            ImageView erase=layer.findViewWithTag(9);
            TextView apply=layer.findViewWithTag(11);
            assertTrue(erase.isFocused());
            assertNotNull(erase.getDrawable());
            assertEquals(app.getString(R.string.ui_delete),erase.getContentDescription());
            assertEquals(app.getString(R.string.ui_apply),apply.getText().toString());
            assertEquals(0,apply.getLayout().getEllipsisCount(0));
            press(p,KEYCODE_ENTER);
            assertEquals("00000",getField(p,"digits"));
            press(p,KEYCODE_DPAD_RIGHT);
            press(p,KEYCODE_DPAD_RIGHT);
            press(p,KEYCODE_ENTER);
            assertEquals("",getField(p,"digits"));
            assertTrue(number.getText().toString().contains(app.getString(R.string.iptv_invalid_number)));
            press(p,KEYCODE_ENTER);
            assertSame(pad,getField(p,"menu"));
            press(p,KEYCODE_2);
            assertEquals("2",getField(p,"digits"));
            press(p,KEYCODE_DPAD_DOWN);
            assertEquals(12,pad.position());
            press(p,KEYCODE_ENTER);
            TextView restored=p.findViewWithTag("iptvAirMenu").findViewWithTag(2);
            assertTrue(restored.isFocused());
            assertEquals(app.getString(R.string.iptv_enter_number),restored.getText().toString());
            ((Runnable)getField(p,"applyDigits")).run();
            assertEquals("c1",p.selection());
        }finally{p.dispose();}
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers="fr-w640dp-h360dp-land-xhdpi")
    public void compactArchiveClearsBufferingAndRestoresLiveBadge() throws Exception {
        try(var host=org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup()){
            IptvStore.Channel channel=new IptvStore.Channel("c1","Voyages et découvertes autour du monde",
                    "https://tv.example/1.m3u8","TV","id1","").withArchive("2+?s={utc}&d={duration}");
            long now=System.currentTimeMillis();
            IptvStore.Program program=new IptvStore.Program(
                    "À la découverte des paysages volcaniques et des glaciers de la péninsule du Kamtchatka",
                    now-7200000L,now-3600000L);
            IptvPanel p=new IptvPanel(host.get(),1280,720,560,List.of(channel),"c1",()->{},()->{});
            try{
                host.get().setContentView(p);
                press(p,KEYCODE_GUIDE);
                setField(p,"player",Proxy.newProxyInstance(ExoPlayer.class.getClassLoader(),
                        new Class<?>[]{ExoPlayer.class},(proxy,method,args)->switch(method.getName()){
                            case "getCurrentPosition" -> 1002500L;
                            case "getDuration" -> 3600000L;
                            case "isCommandAvailable","isPlaying" -> false;
                            default -> null;
                        }));
                callInstanceMethod(p,"startRecording",ClassParameter.from(IptvStore.Channel.class,channel),
                        ClassParameter.from(IptvStore.Program.class,program));
                ((Runnable)getField(p,"tune")).run();
                Player.Listener listener=getField(p,"listener");
                listener.onRenderedFirstFrame();
                View video=getField(p,"video"),output=getField(p,"output"),ring=getField(p,"ring");
                video.setBackground(null);
                p.setBackground(null);
                output.setVisibility(View.INVISIBLE);
                listener.onPlaybackStateChanged(Player.STATE_BUFFERING);
                assertEquals(View.VISIBLE,ring.getVisibility());
                listener.onPlaybackStateChanged(Player.STATE_READY);
                assertEquals(View.INVISIBLE,ring.getVisibility());
                frame(p,"player-compact-archive",1280,720);
                TextView badge=getField(p,"badge"),time=getField(p,"time");
                assertNotNull(badge.getCompoundDrawablesRelative()[0]);
                assertTrue(time.getText().toString().startsWith("16:42 / 1:00:00"));
                assertTrue(time.getText().toString().endsWith(channel.name));
                listener.onPlaybackStateChanged(Player.STATE_BUFFERING);
                listener.onPlaybackStateChanged(Player.STATE_ENDED);
                IptvAirMenu actions=getField(p,"menu");
                TextView heading=getField(actions,"heading");
                assertEquals(p.getContext().getString(R.string.iptv_replay_ended),heading.getText().toString());
                assertEquals(0,actions.position());
                assertNull(p.findViewWithTag("iptvAirMenu").findViewWithTag(2));
                listener.onPlaybackStateChanged(Player.STATE_BUFFERING);
                for(String field:new String[]{"ring","status","title","time","badge","track","progress"})
                    assertEquals(field,View.INVISIBLE,((View)getField(p,field)).getVisibility());
                press(p,KEYCODE_BACK);
                assertEquals(View.VISIBLE,((View)getField(p,"grid")).getVisibility());
                assertNull(getField(p,"recording"));
                assertNull(badge.getCompoundDrawablesRelative()[0]);
                assertEquals(p.getContext().getString(R.string.iptv_on_air),badge.getText().toString());
            }finally{p.dispose();}
        }
    }

    private IptvPanel panel(){
        List<IptvStore.Channel> list=new ArrayList<>();
        for(int i=1;i<=12;i++)list.add(new IptvStore.Channel("c"+i,"C "+i,
                "https://example.org/c"+i+".m3u8","Group","id"+i,""));
        return new IptvPanel(RuntimeEnvironment.getApplication(),800,1280,1120,list,"c1",
                ()->fail("extra back"),()->fail("focus"));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers="ru-w960dp-h540dp-land-xhdpi")
    public void finishSignal() throws Exception {
        android.content.Context context=RuntimeEnvironment.getApplication();
        IptvStore.Channel item=new IptvStore.Channel("demo","Панорама","https://tv.example/a","ТВ","id","");
        IptvPanel p=new IptvPanel(context,1920,1080,760,java.util.Collections.singletonList(item),"demo",()->{},()->{});
        try {
            setField(p,"full",true);
            callInstanceMethod(p,"resize");
            View output=getField(p,"output");
            output.setVisibility(View.INVISIBLE);
            callInstanceMethod(p,"showStatus",ClassParameter.from(int.class,R.string.iptv_backup_loading));
            View ring=getField(p,"ring");
            assertEquals(View.VISIBLE,ring.getVisibility());
            assertEquals(-1,(int)getField(ring,"progress"));
            frame(p,"finish-backup");
            callInstanceMethod(p,"showStatus",ClassParameter.from(int.class,0));
            String message=context.getString(R.string.iptv_stream_ended)+"\n"+context.getString(R.string.iptv_retry_short);
            callInstanceMethod(p,"playbackError",ClassParameter.from(String.class,message));
            frame(p,"finish-retry");
            assertEquals(View.INVISIBLE,ring.getVisibility());
            android.widget.TextView status=getField(p,"status");
            assertEquals(message,status.getText().toString());
            callInstanceMethod(p,"showStatus",ClassParameter.from(int.class,R.string.iptv_tuning));
            assertEquals("",status.getText().toString());
            callInstanceMethod(p,"showStatus",ClassParameter.from(int.class,0));
            setField(p,"ready",true);
            View video=getField(p,"video"),fade=getField(p,"fade");
            video.setBackground(null);
            p.setBackground(null);
            callInstanceMethod(p,"info",ClassParameter.from(boolean.class,true));
            assertEquals(View.VISIBLE,fade.getVisibility());
            frame(p,"finish-info");
            callInstanceMethod(p,"info",ClassParameter.from(boolean.class,false));
            assertEquals(View.INVISIBLE,fade.getVisibility());
            assertEquals(View.INVISIBLE,status.getVisibility());
            frame(p,"finish-clean");
        } finally {p.dispose();}
    }

    private void press(IptvPanel panel,int code){
        assertTrue(panel.key(new KeyEvent(ACTION_DOWN,code)));
        assertTrue(panel.key(new KeyEvent(ACTION_UP,code)));
    }

    @Test public void backFromRecentDiscardsPendingLookup() throws Exception {
        try(var activity=org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup()){
            IptvPanel p=panel();
            activity.get().setContentView(p);
            IptvStore.Channel missing=new IptvStore.Channel("gone","Removed",
                    "https://tv.example/gone.m3u8","Group","id","");
            IptvAirMenu recent=shelf(p,java.util.Collections.singletonList(missing),0,true);
            recent.confirm();
            recent.back();
            IptvAirMenu air=getField(p,"menu");
            assertNotSame(recent,air);
            java.util.concurrent.ExecutorService worker=org.robolectric.util.ReflectionHelpers
                    .getStaticField(IptvPanel.class,"playbackLog");
            worker.submit(()->{}).get(10,java.util.concurrent.TimeUnit.SECONDS);
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            android.widget.TextView heading=getField(air,"heading");
            assertSame(air,getField(p,"menu"));
            assertEquals(p.getContext().getString(R.string.iptv_air_menu),heading.getText().toString());
            assertEquals("c1",p.selection());
        }
    }

    @Test public void heldOkOpensOnlyMenuAndLeavesSystemKeysAlone(){
        IptvPanel p=panel();
        try {
            p.key(new KeyEvent(ACTION_DOWN,KEYCODE_DPAD_CENTER));
            ((Runnable)getField(p,"hold")).run();
            p.key(new KeyEvent(ACTION_UP,KEYCODE_DPAD_CENTER));
            assertNotNull(getField(p,"menu"));
            assertFalse((boolean)getField(p,"full"));
            for(int key:new int[]{KEYCODE_VOLUME_UP,KEYCODE_MENU,KEYCODE_HOME})
                assertFalse(p.key(new KeyEvent(ACTION_DOWN,key)));
            press(p,KEYCODE_BACK);
            assertNull(getField(p,"menu"));
            press(p,KEYCODE_ENTER);
            assertTrue((boolean)getField(p,"full"));
            p.openMenu();
            press(p,KEYCODE_BACK);
            assertTrue((boolean)getField(p,"full"));
        } finally {p.dispose();}
    }

    @Test public void guideKeyStacksOnPreviewAndBackPreservesSelection(){
        IptvPanel p=panel();
        try {
            press(p,KEYCODE_GUIDE);
            assertNotNull(getField(p,"grid"));
            assertFalse((boolean)getField(p,"full"));
            assertEquals(0,(int)getField(p,"selected"));
            p.goBack();
            assertNull(getField(p,"grid"));
            p.openMenu();
            press(p,KEYCODE_DPAD_DOWN);
            press(p,KEYCODE_DPAD_DOWN);
            press(p,KEYCODE_ENTER);
            assertNotNull(getField(p,"grid"));
            assertNull(getField(p,"menu"));
            p.goBack();
            assertNotNull(getField(p,"menu"));
            p.goBack();
            assertEquals(0,(int)getField(p,"selected"));
            assertNull(getField(p,"menu"));
        } finally {p.dispose();}
    }
    @Test public void numericSelectionAndCancel(){
        IptvPanel p=panel();
        try {
            press(p,KEYCODE_1);press(p,KEYCODE_2);press(p,KEYCODE_ENTER);
            assertEquals(11,(int)getField(p,"selected"));
            for(int key:new int[]{KEYCODE_0,KEYCODE_9}){
                press(p,key);press(p,key);
                ((Runnable)getField(p,"applyDigits")).run();
                assertEquals(11,(int)getField(p,"selected"));
            }
            press(p,KEYCODE_NUMPAD_1);press(p,KEYCODE_BACK);
            ((Runnable)getField(p,"applyDigits")).run();
            assertEquals(11,(int)getField(p,"selected"));
            press(p,KEYCODE_1);
            ((Runnable)getField(p,"applyDigits")).run();
            assertEquals(0,(int)getField(p,"selected"));
        } finally {p.dispose();}
    }
}
