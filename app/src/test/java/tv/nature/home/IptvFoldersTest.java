package tv.nature.home;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import tv.nature.home.IptvStore.Channel;

import static org.junit.Assert.*;
import static tv.nature.home.IptvFolders.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
public class IptvFoldersTest {
    @org.junit.Rule public final IptvKeyRule subscriptionKeys=new IptvKeyRule();

    private Application app;
    private String a,b,c;
    private long sport,news;

    @Before public void setup() throws Exception {
        app=RuntimeEnvironment.getApplication();
        IptvStore.clear(app);
        a=IptvStore.addHls(app,"Один","https://tv.example/one.m3u8").favorites.get(0).id;
        b=IptvStore.addHls(app,"Два","https://tv.example/two.m3u8").favorites.get(1).id;
        c=IptvStore.addHls(app,"Три","https://tv.example/three.m3u8").favorites.get(2).id;
        sport=add(app," Спорт  ");
        news=add(app,"Новости");
    }

    private List<Channel> stars()throws Exception{return IptvStore.readChecked(app).favorites;}

    private void order(Selection chosen,String... expected){
        List<String> ids=new ArrayList<>();
        for(Channel row:chosen.channels)ids.add(row.id);
        assertEquals(Arrays.asList(expected),ids);
    }

    @Test public void twoFoldersShareOneStarButOrderingEditingAndDeletingStayIndependent()throws Exception{
        order(current(app,stars()),a,b,c);
        member(app,sport,b,true);
        member(app,sport,c,true);
        member(app,sport,a,true);
        member(app,news,c,true);
        member(app,news,a,true);
        member(app,news,c,true);
        assertEquals(2,memberships(app,c));
        assertEquals(3,list(app,c).get(0).count);
        assertTrue(list(app,c).get(1).member);
        assertFalse(list(app,b).get(1).member);
        order(choose(app,sport,stars()),b,c,a);
        remember(app,sport,b);
        Move<String> draft=new Move<>(Arrays.asList(b,c,a),0);
        draft.step(-1);
        assertEquals(0,draft.position);
        draft.step(1);
        assertEquals(Arrays.asList(c,b,a),draft.rows);
        // Back discards the draft, never compensating for a committed write.
        order(current(app,stars()),b,c,a);
        draft.step(1);
        moveChannel(app,sport,draft.key,draft.destination());
        order(current(app,stars()),c,a,b);
        assertEquals(b,current(app,stars()).focus);
        moveChannel(app,sport,b,c);
        order(current(app,stars()),b,c,a);
        moveFolder(app,news,sport);
        assertEquals(news,list(app,null).get(0).id);
        rename(app,news,"Новости  дня");
        Selection selected=choose(app,news,stars());
        assertEquals("Новости дня",selected.name);
        order(selected,c,a);
        delete(app,news);
        assertEquals(ALL,current(app,stars()).id);
        order(current(app,stars()),a,b,c);
        assertEquals(1,memberships(app,c));
        order(choose(app,sport,stars()),b,c,a);
        assertEquals(b,current(app,stars()).focus);
    }

    @Test public void addingCreatesOneStarAndUnstarringPurgesAllMembershipsAndSavedFocus()throws Exception{
        IptvStore.toggle(app,a);
        member(app,sport,b,true);
        member(app,sport,a,true);
        member(app,news,a,true);
        assertEquals(3,stars().size());
        order(choose(app,sport,stars()),b,a);
        remember(app,sport,a);
        assertEquals(a,current(app,stars()).focus);
        member(app,news,a,false);
        assertEquals(3,stars().size());
        order(choose(app,news,stars()));
        assertEquals("",current(app,stars()).focus);
        member(app,news,a,true);
        assertEquals(2,memberships(app,a));
        IptvStore.toggle(app,a);
        assertEquals(0,memberships(app,a));
        member(app,sport,a,true);
        assertEquals(b,choose(app,sport,stars()).focus);
        IptvStore.removeHls(app,a);
        assertEquals(0,memberships(app,a));
    }

    @Test public void temporarilyUnavailableChannelsKeepMembershipAndReturnAtTheirOriginalPosition()throws Exception{
        member(app,sport,c,true);
        member(app,sport,b,true);
        choose(app,sport,stars());
        remember(app,sport,c);
        IptvStore.writeLocal(app,db->db.execSQL("UPDATE channels SET enabled=0 WHERE id=?",new Object[]{c}));
        order(current(app,stars()),b);
        assertEquals(b,current(app,stars()).focus);
        assertEquals(1,memberships(app,c));
        assertEquals(1,list(app,null).get(0).count);
        IptvStore.writeLocal(app,db->db.execSQL("UPDATE channels SET enabled=1 WHERE id=?",new Object[]{c}));
        order(current(app,stars()),c,b);
        assertEquals(c,current(app,stars()).focus);
    }

    @Test public void invalidNamesKeysAndSystemListsCannotModifyTheDatabase()throws Exception{
        assertThrows(IOException.class,()->add(app,"   "));
        assertThrows(IOException.class,()->add(app,"спорт"));
        assertThrows(IOException.class,()->rename(app,sport,"НОВОСТИ"));
        assertThrows(IOException.class,()->rename(app,-1,"Спорт 2"));
        assertThrows(IOException.class,()->delete(app,ALL));
        assertThrows(IOException.class,()->delete(app,-1));
        assertThrows(IOException.class,()->moveFolder(app,ALL,news));
        assertThrows(IOException.class,()->moveChannel(app,ALL,a,c));
        assertThrows(IOException.class,()->member(app,ALL,a,true));
        assertThrows(IOException.class,()->member(app,sport,"gone",true));
        try(SQLiteDatabase db=IptvStore.open(app)){
            create(db);
            create(db);
            removeChannel(db,"gone");
            reconcile(db);
        }
        assertEquals(2,list(app,null).size());
        assertEquals(ALL,choose(app,1234567,stars()).id);
        order(current(app,stars()),a,b,c);
    }
}
