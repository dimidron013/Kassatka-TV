package tv.nature.home;

import android.app.Application;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;

import static android.view.KeyEvent.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.getField;
import static org.robolectric.util.ReflectionHelpers.getStaticField;
import static org.robolectric.util.ReflectionHelpers.setField;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class IptvFolderUiTest {
    @org.junit.Rule public final IptvKeyRule subscriptionKeys=new IptvKeyRule();

    private Application app;
    private long sport,news;
    private String a,b;
    private ActivityController<IptvSettingsActivity> screen;
    private IptvSettingsActivity settings;
    private ListView list;

    @Before public void setup()throws Exception{
        app=RuntimeEnvironment.getApplication();
        IptvStore.clear(app);
        a=IptvStore.addHls(app,"Один","https://tv.example/a.m3u8").favorites.get(0).id;
        b=IptvStore.addHls(app,"Два","https://tv.example/b.m3u8").favorites.get(1).id;
        IptvStore.addHls(app,"Три","https://tv.example/c.m3u8");
        sport=IptvFolders.add(app,"Спорт");
        news=IptvFolders.add(app,"Новости");
        IptvFolders.member(app,sport,b,true);
        IptvFolders.member(app,sport,a,true);
        IptvFolders.member(app,news,a,true);
    }

    @After public void close(){
        if(screen!=null)screen.pause().stop().destroy();
    }

    private void openSettings()throws Exception{
        screen=Robolectric.buildActivity(IptvSettingsActivity.class);
        settings=screen.get();
        setField(settings,"previewReader",(IptvSettingsActivity.PreviewReader)id->null);
        screen.setup();
        list=getField(settings,"list");
        settle();
    }

    private void settle()throws Exception{
        ExecutorService worker=getField(settings,"worker");
        for(int i=0;i<6;i++){
            worker.submit(()->{}).get(10,TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
            if(!((boolean)getField(settings,"busy"))&&getField(settings,"pageRequest")==null)return;
        }
        fail("Settings are busy");
    }

    private String name(int index){return getField(list.getAdapter().getItem(index),"name");}

    private void choose(int id)throws Exception{choose(app.getString(id));}
    private void choose(String text)throws Exception{
        for(int i=0;i<list.getCount();i++){
            if(!text.equals(name(i)))continue;
            list.setSelection(i);
            assertTrue(list.performItemClick(list.getAdapter().getView(i,null,list),i,i));
            settle();
            return;
        }
        fail("Missing item "+text);
    }

    private void key(int code)throws Exception{
        list.dispatchKeyEvent(new KeyEvent(ACTION_DOWN,code));
        list.dispatchKeyEvent(new KeyEvent(ACTION_UP,code));
        settle();
    }

    private void preview(String title,String file)throws Exception{
        int pos=0;
        while(pos<list.getCount()&&!name(pos).equals(title))pos++;
        assertTrue(title,pos<list.getCount());
        list.requestFocusFromTouch();
        list.setSelection(pos);
        shadowOf(Looper.getMainLooper()).idle();
        SoftLightTest.capture(settings,settings.getWindow().getDecorView(),file);
        assertEquals(pos,list.getSelectedItemPosition());
        assertTrue(list.getSelectedView().isSelected());
    }

    private void assertShortcut(int icon){
        int pos=list.getSelectedItemPosition();
        Object entry=list.getAdapter().getItem(pos);
        assertEquals(icon,(int)getField(entry,"icon"));
        assertEquals(R.drawable.soft_next,(int)getField(entry,"glyph"));
        View row=list.getSelectedView();
        TextView label=getField(row,"name"),value=getField(row,"value");
        assertNotNull(label.getCompoundDrawablesRelative()[0]);
        assertEquals(SoftLight.INK,label.getCurrentTextColor());
        assertEquals(View.VISIBLE,value.getVisibility());
        assertEquals("",value.getText().toString());
        assertNotNull(value.getCompoundDrawablesRelative()[2]);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void folderAndSourcePreviews()throws Exception{
        openSettings();
        assertEquals(R.drawable.soft_playlist,(int)getField(list.getAdapter().getItem(1),"icon"));
        preview(app.getString(R.string.iptv_folders),"iptv-folders");
        assertShortcut(R.drawable.soft_folder);
        preview(app.getString(R.string.iptv_providers),"iptv-sources");
        assertShortcut(R.drawable.soft_source);
        choose(R.string.iptv_folders);
        choose("Спорт");
        preview(app.getString(R.string.ui_move),"iptv-actions");
        choose(R.string.ui_move);
        key(KEYCODE_DPAD_DOWN);
        preview("Спорт","iptv-move");
        TextView position=getField(list.getSelectedView(),"value");
        assertEquals("2",position.getText().toString());
        assertNotNull(position.getCompoundDrawablesRelative()[0]);
        assertTrue(position.getContentDescription().toString().contains(app.getString(R.string.ui_move)));
        settings.onBackPressed();
        settle();
        settings.onBackPressed();
        settle();
        settings.onBackPressed();
        settle();
        choose(R.string.iptv_favorites);
        assertTrue(folderButton().performClick());
        settle();
        preview("Спорт","iptv-membership");
        View row=list.getAdapter().getView(0,null,list);
        TextView count=getField(row,"value");
        assertEquals("2",count.getText().toString());
        assertEquals(app.getString(R.string.iptv_folder_member_count,"2"),count.getContentDescription());
        assertNotNull(count.getCompoundDrawablesRelative()[0]);
        assertSame(row,list.getAdapter().getView(list.getCount()-1,row,list));
        assertNull(count.getCompoundDrawablesRelative()[0]);
        assertNull(count.getContentDescription());
        assertEquals(View.GONE,count.getVisibility());
    }

    @Test public void editFolderOrderWithCancelAndOkThenMoveAChannel()throws Exception{
        openSettings();
        choose(R.string.iptv_folders);
        choose("Спорт");
        choose(R.string.ui_move);
        key(KEYCODE_DPAD_DOWN);
        assertEquals("Новости",name(0));
        assertOnlyMoving(1);
        key(KEYCODE_DPAD_UP);
        assertOnlyMoving(0);
        key(KEYCODE_DPAD_DOWN);
        settings.onBackPressed();
        settle();
        assertEquals(sport,IptvFolders.list(app,null).get(0).id);
        choose(R.string.ui_move);
        key(KEYCODE_DPAD_DOWN);
        key(KEYCODE_DPAD_CENTER);
        assertEquals(news,IptvFolders.list(app,null).get(0).id);
        assertEquals("Спорт",name(list.getSelectedItemPosition()));
        choose("Спорт");
        choose(R.string.iptv_folder_channels);
        choose("Один");
        key(KEYCODE_DPAD_LEFT);
        assertOnlyMoving(0);
        settings.onBackPressed();
        settle();
        assertEquals("Один",name(list.getSelectedItemPosition()));
        assertEquals(b,IptvFolders.contents(app,sport).get(0).id);
        choose("Два");
        key(KEYCODE_DPAD_RIGHT);
        assertOnlyMoving(1);
        key(KEYCODE_ENTER);
        assertEquals(a,IptvFolders.contents(app,sport).get(0).id);
        assertEquals("Два",name(list.getSelectedItemPosition()));
        assertEquals(a,IptvStore.readChecked(app).favorites.get(0).id);
        settings.onBackPressed();
        settle();
        choose(R.string.iptv_folder_channels);
        assertEquals("Один",name(0));
        assertEquals("Два",name(1));
    }

    private void assertOnlyMoving(int position){
        assertEquals(position,list.getSelectedItemPosition());
        View row=null;
        for(int i=0;i<list.getCount();i++){
            row=list.getAdapter().getView(i,row,list);
            TextView value=getField(row,"value");
            assertEquals(Integer.toString(i+1),value.getText().toString());
            assertEquals(i==position,value.getCompoundDrawablesRelative()[0]!=null);
            assertNull(value.getCompoundDrawablesRelative()[2]);
            assertEquals(i==position,value.getContentDescription()!=null);
        }
    }

    @Test public void sourceArrowAndToggleResetEachOthersAppearance()throws Exception{
        openSettings();
        int source=-1,backup=-1;
        for(int i=0;i<list.getCount();i++){
            if(name(i).equals(app.getString(R.string.iptv_providers)))source=i;
            if(name(i).equals(app.getString(R.string.iptv_use_backup)))backup=i;
        }
        assertTrue(source>=0 && backup>=0);
        View row=list.getAdapter().getView(source,null,list);
        TextView value=getField(row,"value");
        for(int index:new int[]{source,backup,source}){
            assertSame(row,list.getAdapter().getView(index,row,list));
            assertEquals(View.VISIBLE,value.getVisibility());
            assertEquals("",value.getText().toString());
            assertEquals(0,value.getCompoundDrawablePadding());
            assertNull(value.getCompoundDrawablesRelative()[0]);
            assertNotNull(value.getCompoundDrawablesRelative()[2]);
            if(index==backup){
                assertNull(value.getCompoundDrawableTintList());
                assertEquals(app.getString(IptvFallback.enabled(app)?R.string.ui_on:R.string.ui_off_64),
                        value.getContentDescription());
            }else{
                assertNotNull(value.getCompoundDrawableTintList());
                assertNull(value.getContentDescription());
            }
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void longEmptyFolderKeepsCountAndBackReachable()throws Exception{
        String title="Телеканалы для семейного просмотра и путешествий по всему миру";
        IptvFolders.add(app,title);
        openSettings();
        choose(R.string.iptv_folders);
        preview(title,"iptv-long-folder");
        TextView value=getField(list.getSelectedView(),"value");
        TextView label=getField(list.getSelectedView(),"name");
        assertEquals("0",value.getText().toString());
        assertNull(value.getCompoundDrawablesRelative()[0]);
        assertTrue(label.getRight()<=value.getLeft());
        assertEquals(0,label.getLayout().getEllipsisCount(label.getLineCount()-1));
        choose(R.string.ui_back);
        assertEquals(app.getString(R.string.iptv_folders),name(list.getSelectedItemPosition()));
    }

    @Test public void createRenameDeleteFromSettingsDoesNotTouchStars()throws Exception{
        openSettings();
        choose(R.string.iptv_folders);
        choose(R.string.iptv_folder_new);
        EditText name=getField(settings,"field");
        name.setText("Детям");
        choose(R.string.ui_save_name);
        choose("Детям");
        choose(R.string.iptv_folder_rename);
        ((EditText)getField(settings,"field")).setText("Семья");
        choose(R.string.ui_save_name);
        choose("Семья");
        choose(R.string.ui_delete);
        choose(R.string.ui_cancel);
        assertEquals(3,IptvFolders.list(app,null).size());
        choose(R.string.ui_delete);
        choose(R.string.ui_delete);
        assertEquals(2,IptvFolders.list(app,null).size());
        assertEquals(3,IptvStore.readChecked(app).favorites.size());
    }

    @Test public void touchOnFolderAfterDpadUsesPreviewedChannelWhenListLosesSelection()throws Exception{
        openSettings();
        choose(R.string.iptv_favorites);
        list.requestFocusFromTouch();
        list.setSelection(0);
        assertTrue(list.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KEYCODE_DPAD_DOWN)));
        String second=getField(list.getAdapter().getItem(1),"id");
        assertEquals(1,list.getSelectedItemPosition());
        list.onTouchModeChanged(true);
        assertEquals(ListView.INVALID_POSITION,list.getSelectedItemPosition());
        assertTrue(folderButton().performClick());
        settle();
        assertEquals(second,getField(getField(settings,"folderEditor"),"channel"));
    }

    private TextView folderButton(){
        ViewGroup pager=getField(settings,"pager");
        TextView folders=null;
        for(int i=0;i<pager.getChildCount();i++){
            View v=pager.getChildAt(i);
            if(v instanceof TextView&&((TextView)v).getText().toString().equals(app.getString(R.string.iptv_folders)))
                folders=(TextView)v;
        }
        assertNotNull(folders);
        return folders;
    }

    private void assertMembership(int index,int total,boolean member){
        View row=list.getAdapter().getView(index,null,list);
        TextView count=getField(row,"value");
        assertEquals(Integer.toString(total),count.getText().toString());
        assertEquals(member,count.getCompoundDrawablesRelative()[0]!=null);
        assertEquals(member?app.getString(R.string.iptv_folder_member_count,Integer.toString(total)):null,
                count.getContentDescription());
    }

    @Test public void folderButtonAndUnstarNeedConfirmationWhenThereAreTwoMemberships()throws Exception{
        openSettings();
        choose(R.string.iptv_favorites);
        assertTrue(folderButton().performClick());
        settle();
        assertMembership(0,2,true);
        assertMembership(1,1,true);
        choose("Спорт");
        choose(R.string.iptv_folder_remove);
        assertMembership(0,1,false);
        assertMembership(1,1,true);
        assertEquals(1,IptvFolders.memberships(app,a));
        choose("Спорт");
        choose(R.string.iptv_folder_add);
        settings.onBackPressed();
        settle();
        assertEquals("Один",name(0));
        key(KEYCODE_DPAD_CENTER);
        assertEquals(app.getString(R.string.ui_cancel),name(0));
        assertEquals(2,IptvFolders.memberships(app,a));
        settings.onBackPressed();
        settle();
        assertEquals(2,IptvFolders.memberships(app,a));
        key(KEYCODE_DPAD_CENTER);
        choose(R.string.iptv_folder_unmark);
        assertEquals(0,IptvFolders.memberships(app,a));
        assertEquals(2,IptvStore.readChecked(app).favorites.size());
    }

    private static void press(MainActivity home,int code){
        home.dispatchKeyEvent(new KeyEvent(ACTION_DOWN,code));
        home.dispatchKeyEvent(new KeyEvent(ACTION_UP,code));
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void afterPanelWorker()throws Exception{
        ExecutorService worker=getStaticField(IptvPanel.class,"playbackLog");
        worker.submit(()->{}).get(10,TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void homeRestoresTheCollectionAndNumbersAndChannelKeysStayWithinIt()throws Exception{
        List<IptvStore.Channel> all=IptvStore.readChecked(app).favorites;
        IptvFolders.choose(app,sport,all);
        IptvFolders.remember(app,sport,a);
        CatalogTest fixture=new CatalogTest();
        try{
            fixture.setup();
            MainActivity home=fixture.home;
            home.onBackPressed();
            fixture.tick();
            ForkJoinPool.commonPool().awaitQuiescence(3,TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
            View shortcut=getField(home,"liveShortcut");
            assertEquals(View.VISIBLE,shortcut.getVisibility());
            assertTrue(shortcut.performClick());
            IptvPanel panel=getField(home,"iptv");
            assertNotNull(panel);
            assertEquals(sport,panel.folderSelection().id);
            assertEquals(a,panel.selection());
            home.dispatchKeyEvent(new KeyEvent(ACTION_DOWN,KEYCODE_1));
            home.dispatchKeyEvent(new KeyEvent(ACTION_UP,KEYCODE_1));
            assertEquals("1",getField(panel,"digits"));
            press(home,KEYCODE_ENTER);
            assertEquals(b,panel.selection());
            assertFalse((boolean)getField(panel,"full"));
            press(home,KEYCODE_CHANNEL_DOWN);
            assertEquals(a,panel.selection());
            press(home,KEYCODE_CHANNEL_UP);
            assertEquals(b,panel.selection());
            press(home,KEYCODE_BACK);
            assertNull(getField(home,"iptv"));
            fixture.controller.pause();
            afterPanelWorker();
            assertEquals(b,IptvFolders.current(app,all).focus);
            fixture.controller.resume();
            fixture.controller.windowFocusChanged(true);
            fixture.tick();
            ForkJoinPool.commonPool().awaitQuiescence(3,TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(shortcut.performClick());
            IptvPanel resumed=getField(home,"iptv");
            assertNotNull(resumed);
            assertNotSame(panel,resumed);
            assertEquals(sport,resumed.folderSelection().id);
            assertEquals(b,resumed.selection());
            resumed.openMenu();
            IptvAirMenu menu=getField(resumed,"menu");
            List<TextView> buttons=getField(menu,"buttons");
            for(int i=0;i<buttons.size()&&!app.getString(R.string.iptv_folders)
                    .equals(buttons.get(menu.position()).getText().toString());i++)press(home,KEYCODE_DPAD_DOWN);
            assertEquals(app.getString(R.string.iptv_folders),buttons.get(menu.position()).getText().toString());
            press(home,KEYCODE_ENTER);
            afterPanelWorker();
            press(home,KEYCODE_DPAD_DOWN);
            press(home,KEYCODE_ENTER);
            afterPanelWorker();
            assertEquals(news,resumed.folderSelection().id);
            assertEquals(a,resumed.selection());
            assertSame(resumed,fixture.root.findFocus());
            assertNull(getField(resumed,"menu"));
            assertFalse((boolean)getField(resumed,"full"));
            press(home,KEYCODE_BACK);
            assertNull(getField(home,"iptv"));
        }finally{
            if(fixture.controller!=null)fixture.controller.pause().stop().destroy();
        }
    }
}
