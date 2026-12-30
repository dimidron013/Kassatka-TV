package tv.nature.home;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="en-w960dp-h540dp-land-xhdpi")
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public class IptvTracksTest {
    private IptvTracks controls;
    private Player player;
    private Player.Listener listener;
    private Tracks.Group english,french,cc;
    private Tracks current;
    private TrackSelectionParameters params;
    private boolean selectable=true;
    private TextView captions;
    private ImageView image;

    private static Tracks.Group group(String id,String language,String title,boolean text,boolean supported,boolean selected) {
        Format format=new Format.Builder().setSampleMimeType(text?"text/vtt":"audio/mp4a-latm")
                .setLanguage(language).setLabel(title).build();
        return new Tracks.Group(new TrackGroup(id,format),false,
                new int[]{supported?C.FORMAT_HANDLED:C.FORMAT_UNSUPPORTED_TYPE},new boolean[]{selected});
    }

    private void update(Tracks.Group... groups) {
        current=new Tracks(Arrays.asList(groups));
        listener.onTracksChanged(current);
    }

    @Before public void setup() {
        Application context=RuntimeEnvironment.getApplication();
        FrameLayout video=new FrameLayout(context);
        controls=new IptvTracks(video,1280,720);
        image=(ImageView)video.getChildAt(0);
        captions=(TextView)video.getChildAt(1);
        english=group("en","en","Commentary",false,true,true);
        french=group("fr","fr","French",false,true,false);
        cc=group("cc","und","SDH",true,true,false);
        current=Tracks.EMPTY;
        params=new TrackSelectionParameters.Builder(context).setMaxVideoSize(1280,720).build();
        player=(Player)Proxy.newProxyInstance(Player.class.getClassLoader(),new Class<?>[]{Player.class},
                (self,method,args)->switch(method.getName()) {
                    case "getCurrentTracks" -> current;
                    case "isCommandAvailable" -> selectable;
                    case "getTrackSelectionParameters" -> params;
                    case "setTrackSelectionParameters" -> { params=(TrackSelectionParameters)args[0]; yield null; }
                    case "addListener" -> {assertNull(listener); listener=(Player.Listener)args[0]; yield null;}
                    case "removeListener" -> {assertSame(listener,args[0]); listener=null; yield null;}
                    default -> throw new AssertionError(method.getName());
                });
        controls.attach(player);
        controls.layout(true,false);
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Config(qualifiers="ru-w960dp-h540dp-land-xhdpi")
    public void previewTracks() throws Exception {
        IptvStore.Channel channel=new IptvStore.Channel("c","Панорама","https://tv.example/c.m3u8","ТВ","id","");
        IptvPanel panel=new IptvPanel(RuntimeEnvironment.getApplication(),1920,1080,760,
                Collections.singletonList(channel),"c",()->{},()->{});
        controls.detach();
        controls=org.robolectric.util.ReflectionHelpers.getField(panel,"tracks");
        try{
            controls.attach(player);
            controls.layout(true,false);
            update(group("main","ru","",false,true,true),english=group("en","en","",false,true,false),
                    group("comment","ru","Комментарии",false,true,false),
                    group("sr","ru","",true,true,false),cc=group("se","en","SDH",true,true,false));
            org.robolectric.util.ReflectionHelpers.callInstanceMethod(panel,"chooseTracks");
            IptvAirMenu menu=org.robolectric.util.ReflectionHelpers.getField(panel,"menu");
            IptvAirMenuTest.frame(panel.findViewWithTag("iptvAirMenu"),"player-tracks");
            assertTrue(controls.items().get(0).checked);
            assertTrue(controls.items().get(1).playing);
            menu.key(android.view.KeyEvent.KEYCODE_DPAD_DOWN,true);
            menu.key(android.view.KeyEvent.KEYCODE_DPAD_DOWN,true);
            assertEquals(2,menu.position());
            menu.confirm();
            assertTrue(params.overrides.containsKey(english.getMediaTrackGroup()));
            update(group("main","ru","",false,true,false),group("en","en","",false,true,true),
                    group("comment","ru","Комментарии",false,true,false),
                    group("sr","ru","",true,true,false),cc);
            org.robolectric.util.ReflectionHelpers.callInstanceMethod(panel,"chooseTracks");
            menu=org.robolectric.util.ReflectionHelpers.getField(panel,"menu");
            menu.focus(5);
            IptvAirMenuTest.frame(panel.findViewWithTag("iptvAirMenu"),"player-subtitles");
            assertTrue(controls.items().get(2).checked);
            assertFalse(controls.items().get(2).playing);
            menu.confirm();
            assertFalse(params.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
            assertTrue(params.overrides.containsKey(current.getGroups().get(3).getMediaTrackGroup()));
        }finally{controls.detach();panel.dispose();}
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Config(qualifiers="ru-w640dp-h360dp-land-xhdpi")
    public void compactTracksScrollToBackWithoutChangingPlayback() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        IptvStore.Channel channel=new IptvStore.Channel("c","Панорама","https://tv.example/c.m3u8","ТВ","id","");
        IptvPanel panel=new IptvPanel(app,1280,720,560,Collections.singletonList(channel),"c",()->{},()->{});
        controls.detach();
        controls=org.robolectric.util.ReflectionHelpers.getField(panel,"tracks");
        try {
            controls.attach(player);
            controls.layout(true,false);
            String[] languages={"en","fr","es","it","tr","de","pt","pl","fi","sv","zh","ja","uk","ru"};
            int audio=languages.length;
            Tracks.Group[] groups=new Tracks.Group[audio+2];
            for(int i=0;i<audio;i++)groups[i]=group("audio"+i,languages[i],
                    i==audio-1?"Комментарии режиссёра и участников съёмочной группы":"",
                    false,true,i==audio-1);
            groups[audio]=group("ru-cc","ru","SDH · Субтитры для слабослышащих",true,true,false);
            groups[audio+1]=group("en-cc","en","SDH",true,true,false);
            update(groups);
            TrackSelectionParameters initial=params;
            List<IptvTracks.Item> items=controls.items();
            assertEquals(audio+4,items.size());
            assertTrue(items.get(audio).playing);
            assertTrue(items.get(audio+1).checked);
            org.robolectric.util.ReflectionHelpers.callInstanceMethod(panel,"chooseTracks");
            IptvAirMenu menu=org.robolectric.util.ReflectionHelpers.getField(panel,"menu");
            for(int i=0;i<items.size();i++)menu.key(android.view.KeyEvent.KEYCODE_DPAD_DOWN,true);
            View layer=panel.findViewWithTag("iptvAirMenu");
            IptvAirMenuTest.frame(layer,"player-compact-tracks",1280,720);
            assertSame(initial,params);
            TextView back=layer.findViewWithTag(items.size());
            assertEquals(app.getString(R.string.ui_back),back.getText().toString());
            assertTrue(back.isFocused());
            View body=org.robolectric.util.ReflectionHelpers.getField(menu,"body");
            ScrollView scroll=(ScrollView)body.getParent();
            assertTrue(scroll.getScrollY()>0);
            if(scroll.isVerticalScrollBarEnabled())assertTrue(scroll.getPaddingEnd()>scroll.getVerticalScrollbarWidth());
            for(int i:new int[]{audio,audio+1,items.size()}){
                TextView row=layer.findViewWithTag(i);
                Rect bounds=new Rect();
                row.getDrawingRect(bounds);
                scroll.offsetDescendantRectToMyCoords(row,bounds);
                assertTrue(bounds.top>=scroll.getScrollY() && bounds.bottom<=scroll.getScrollY()+scroll.getHeight());
                assertTrue(bounds.right<=scroll.getWidth()-scroll.getPaddingRight());
                if(i==items.size())continue;
                assertEquals(items.get(i).label,row.getContentDescription());
                assertNotNull(row.getCompoundDrawablesRelative()[2]);
                assertTrue(row.getLayout().getWidth()<=row.getWidth()-row.getCompoundPaddingStart()-row.getCompoundPaddingEnd());
            }
            assertEquals(2,((TextView)layer.findViewWithTag(audio)).getLineCount());
        } finally {controls.detach();panel.dispose();}
    }

    @Test public void menuRequiresChoiceAndFullScreen() {
        assertTrue(controls.items().isEmpty());
        update(english,group("bad","de",null,false,false,false));
        assertFalse(controls.available());
        update(english,french);
        assertTrue(controls.available());
        controls.layout(false,true);
        assertTrue(controls.items().isEmpty());
        controls.layout(true,true);
        selectable=false;
        assertFalse(controls.available());
        controls.detach();
        assertNull(listener);
        assertTrue(controls.items().isEmpty());
    }

    @Test public void actualAudioTrackAndAutomaticModeLeaveVideoAndTextUnchanged() {
        update(english,french,cc);
        List<IptvTracks.Item> rows=controls.items();
        assertEquals(5,rows.size());
        assertTrue(rows.get(0).label.contains("Auto"));
        assertTrue(rows.get(0).label.contains("✓"));
        assertTrue(rows.get(1).label.contains("English"));
        assertTrue(rows.get(1).label.contains("Commentary"));
        assertTrue(rows.get(1).label.contains("▶"));
        assertTrue(rows.get(2).label.contains("French"));
        assertTrue(rows.get(3).label.contains("Off"));
        assertTrue(rows.get(3).label.contains("✓"));
        rows.get(2).action.run();
        assertTrue(params.overrides.containsKey(french.getMediaTrackGroup()));
        rows.get(4).action.run();
        assertEquals(2,params.overrides.size());
        assertFalse(params.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
        assertFalse(controls.items().get(0).label.contains("✓"));
        rows.get(0).action.run();
        assertEquals(1,params.overrides.size());
        assertTrue(params.overrides.containsKey(cc.getMediaTrackGroup()));
        assertEquals(1280,params.maxVideoWidth);
        assertEquals(720,params.maxVideoHeight);
    }

    @Test public void cueTextIsVisibleOnlyInFullScreenAndMovesAboveInformationPanel() {
        update(english,cc);
        CueGroup cues=new CueGroup(Arrays.asList(new Cue.Builder().setText("First line").build(),
                new Cue.Builder().setText("Second line").build()),0);
        listener.onCues(cues);
        assertEquals(View.GONE,captions.getVisibility());
        controls.items().get(1).action.run();
        listener.onCues(cues);
        assertEquals("First line\nSecond line",captions.getText().toString());
        int normal=((FrameLayout.LayoutParams)captions.getLayoutParams()).bottomMargin;
        assertTrue(normal>=720/20);
        controls.layout(true,true);
        assertTrue(((FrameLayout.LayoutParams)captions.getLayoutParams()).bottomMargin>normal);
        controls.layout(false,false);
        assertEquals(View.GONE,captions.getVisibility());
        controls.layout(true,false);
        assertEquals(View.VISIBLE,captions.getVisibility());
        listener.onCues(CueGroup.EMPTY_TIME_ZERO);
        assertEquals(View.GONE,captions.getVisibility());
        Bitmap pixels=Bitmap.createBitmap(20,12,Bitmap.Config.ARGB_8888);
        listener.onCues(new CueGroup(Collections.singletonList(new Cue.Builder().setBitmap(pixels).build()),1));
        assertEquals(View.VISIBLE,image.getVisibility());
        controls.items().get(0).action.run();
        assertNull(image.getDrawable());
        assertTrue(params.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
        listener.onCues(cues);
        assertEquals("",captions.getText().toString());
    }

    @Test public void staleCuesAndOldButtonsCannotSelectInTheNextSource() {
        update(english,french,cc);
        List<IptvTracks.Item> rows=controls.items();
        rows.get(2).action.run();
        rows.get(4).action.run();
        CueGroup previous=new CueGroup(Collections.singletonList(new Cue.Builder().setText("Old").build()),0);
        listener.onCues(previous);
        assertEquals(View.VISIBLE,captions.getVisibility());
        Player.Listener old=listener;
        controls.attach(player);
        assertNotSame(old,listener);
        assertTrue(params.overrides.isEmpty());
        rows.get(2).action.run();
        rows.get(4).action.run();
        assertTrue(params.overrides.isEmpty());
        controls.items().get(4).action.run();
        old.onCues(previous);
        old.onTracksChanged(Tracks.EMPTY);
        assertEquals("",captions.getText().toString());
        assertEquals(View.GONE,captions.getVisibility());
        controls.items().get(2).action.run();
        assertEquals(2,params.overrides.size());
        update(english);
        assertTrue(params.overrides.isEmpty());
        assertTrue(params.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
        assertTrue(controls.items().isEmpty());
    }

    @Test public void sameGroupUsesCorrectIndexAndRechecksSupport() {
        Format first=english.getTrackFormat(0);
        Format second=new Format.Builder().setSampleMimeType(first.sampleMimeType)
                .setLanguage(first.language).setLabel("Stereo").build();
        TrackGroup alternate=new TrackGroup("alternate",first,second);
        update(new Tracks.Group(alternate,false,new int[]{C.FORMAT_HANDLED,C.FORMAT_HANDLED},new boolean[]{true,false}),
                group("hidden","ru","Unsupported",true,false,false));
        List<IptvTracks.Item> menu=controls.items();
        assertEquals(3,menu.size());
        menu.get(2).action.run();
        assertEquals(Collections.singletonList(1),params.overrides.get(alternate).trackIndices);
        update(new Tracks.Group(alternate,false,new int[]{C.FORMAT_HANDLED,C.FORMAT_UNSUPPORTED_TYPE},
                new boolean[]{true,false}));
        assertTrue(params.overrides.isEmpty());
        menu.get(2).action.run();
        assertTrue(params.overrides.isEmpty());
    }
}
