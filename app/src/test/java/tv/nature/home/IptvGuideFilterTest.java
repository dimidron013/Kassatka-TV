package tv.nature.home;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import tv.nature.home.IptvStore.Channel;
import tv.nature.home.IptvStore.Page;

import static org.junit.Assert.*;
import static tv.nature.home.IptvParserTest.text;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class)
public class IptvGuideFilterTest {
    @Rule public final IptvKeyRule subscriptionKeys=new IptvKeyRule();
    private static final long HOUR=3600000L;
    private Application app;
    private long now;

    @Before public void setup() throws Exception {
        app=RuntimeEnvironment.getApplication();
        IptvStore.clear(app);
        now=System.currentTimeMillis();
        StringBuilder list=new StringBuilder("#EXTM3U\n");
        for(int i=1;i<=12;i++) list.append("#EXTINF:-1 tvg-country=RU group-title=\"News\" tvg-id=\"S")
                .append(i).append("\",Station ").append(i).append("\nhttps://tv.example/").append(i).append(".m3u8\n");
        IptvStore.importFile(app,false,text(list.toString()));
    }

    private Page filtered(int offset,int size) throws IOException {
        return IptvStore.page(app,"","","",false,false,false,offset,size,"",true);
    }

    private void show(SQLiteDatabase db,String id,long start,long stop) {
        db.execSQL("INSERT OR IGNORE INTO guide_options(tvg,name,norm) VALUES(?,?,?)",
                new Object[]{id,id,IptvGuide.norm(id)});
        db.execSQL("INSERT INTO shows(tvg,name,start,stop) VALUES(?,'Show',?,?)",
                new Object[]{id,now+start,now+stop});
    }

    @Test public void badgesAndPagedTotalsUseCurrentOrUpcomingShowsOnly() throws Exception {
        assertEquals(0,filtered(80,5).total);
        try(SQLiteDatabase db=IptvStore.open(app)) {
            show(db,"S1",-HOUR,0);
            show(db,"S2",8*24*HOUR+HOUR,9*24*HOUR);
            db.execSQL("INSERT INTO guide_options VALUES('S3','No shows','noshows')");
            for(int i=4;i<=9;i++) {
                show(db,"S"+i,-HOUR,HOUR);
                show(db,"S"+i,HOUR,2*HOUR);
            }
            show(db,"S11",8*24*HOUR-HOUR,9*24*HOUR);
            IptvGuide.relink(db);
        }
        Page all=IptvStore.page(app,"","","",false,false,0,100);
        assertEquals(12,all.total);
        for(Channel c:all.items) {
            boolean expected=!IptvGuide.programs(app,c.id,now,now+8*24*HOUR,0,1).isEmpty();
            assertEquals(c.id,expected,c.hasGuide);
            assertNull(c.current(now));
        }
        Page first=filtered(0,5),last=filtered(100,5);
        assertEquals(7,first.total);
        assertEquals(5,first.items.size());
        assertEquals("id:S4",first.items.get(0).id);
        assertEquals("id:S8",first.items.get(4).id);
        assertEquals(7,last.total);
        assertEquals(5,last.offset);
        assertEquals(2,last.items.size());
        assertEquals("id:S9",last.items.get(0).id);
        assertEquals("id:S11",last.items.get(1).id);
        assertTrue(last.items.get(1).hasGuide);
        assertTrue(IptvStore.preview(app,"id:S11").hasGuide);
        assertFalse(IptvStore.preview(app,"id:S2").hasGuide);
    }

    @Test public void manualMatchesShiftAndDisconnectAffectBothModes() throws Exception {
        try(SQLiteDatabase db=IptvStore.open(app)) {
            show(db,"S1",-2*HOUR,-HOUR);
            show(db,"alternate",-HOUR,HOUR);
            IptvGuide.relink(db);
        }
        assertEquals(0,filtered(0,1).total);
        IptvGuide.bind(app,"id:S1","alternate");
        assertEquals(1,filtered(0,1).total);
        assertTrue(IptvStore.page(app,"station 1","RU","News",false,false,0,1).items.get(0).hasGuide);
        IptvGuide.bind(app,"id:S1","");
        assertEquals(0,filtered(0,1).total);
        IptvGuide.shift(app,120);
        assertEquals("id:S1",filtered(0,1).items.get(0).id);
        assertTrue(IptvStore.page(app,"","","",false,false,0,1).items.get(0).hasGuide);
        IptvGuide.disconnect(app);
        assertEquals(0,filtered(0,1).total);
        assertFalse(IptvStore.page(app,"","","",false,false,0,1).items.get(0).hasGuide);
    }

    @Test public void combinesFavoritesOrgMirrorsSearchCountryOwnerAndAvailability() throws Exception {
        try(SQLiteDatabase db=IptvStore.open(app)) {
            show(db,"S1",-HOUR,HOUR);
            show(db,"S2",-HOUR,HOUR);
            show(db,"S3",-HOUR,HOUR);
            IptvGuide.relink(db);
            db.execSQL("INSERT INTO stars VALUES ('id:S4'),('id:S2'),('id:S1')");
            db.execSQL("UPDATE channels SET failed=? WHERE id='id:S2'",new Object[]{now});
            db.execSQL("INSERT INTO org_channels(id,target) VALUES ('a','id:S1'),('b','id:S1'),"+
                    "('c','id:S2'),('d','id:S3'),('e','id:S4')");
        }
        Page stars=IptvStore.page(app,"STATION","RU","News",false,true,true,0,5,"primary",true);
        assertEquals(2,stars.total);
        assertEquals("id:S2",stars.items.get(0).id);
        Page ready=IptvStore.page(app,"station","RU","News",true,true,true,0,5,"primary",true);
        assertEquals(1,ready.total);
        assertEquals("id:S1",ready.items.get(0).id);
        assertEquals(0,IptvStore.page(app,"station","US","News",true,true,true,0,5,"primary",true).total);
        assertEquals(0,IptvStore.page(app,"station","RU","News",true,true,true,0,5,"org",true).total);
        Page regular=IptvStore.page(app,"STATION","RU","News",true,true,true,0,5,"primary");
        assertEquals(2,regular.total);
        assertFalse(regular.items.get(0).hasGuide);
        assertTrue(regular.items.get(1).hasGuide);
    }

    @Test public void providerWithSameXmlIdHasItsOwnGuideAndClock() throws Exception {
        try(SQLiteDatabase db=IptvStore.open(app)) {
            show(db,"S1",-HOUR,HOUR);
            IptvGuide.relink(db);
        }
        IptvProviders.addUrl(app,"Extra","https://extra.example/list.m3u",u->text(
                "#EXTM3U\n#EXTINF:-1 tvg-id=\"S1\",Extra\nhttps://extra.example/live.m3u8\n"),()->false);
        String owner=IptvProviders.owner(IptvStore.page(app,"Extra","","",false,false,0,1).items.get(0).id);
        assertTrue(owner.startsWith("p:"));
        assertEquals(1,filtered(0,5).total);
        DateTimeFormatter f=DateTimeFormatter.ofPattern("uuuuMMddHHmmss",Locale.ROOT).withZone(ZoneOffset.UTC);
        String xml="<tv><programme channel=\"S1\" start=\""+f.format(Instant.ofEpochMilli(now-HOUR))+
                "\" stop=\""+f.format(Instant.ofEpochMilli(now+HOUR))+"\"><title>Show</title></programme></tv>";
        IptvProviders.setGuide(app,owner,"https://extra.example/guide.xml",u->text(xml),()->false);
        assertEquals(2,filtered(0,5).total);
        IptvGuide.shift(app,-120);
        Page visible=filtered(0,5);
        assertEquals(1,visible.total);
        assertEquals(owner+"id:S1",visible.items.get(0).id);
        assertTrue(IptvStore.page(app,"","","",false,false,false,0,5,owner).items.get(0).hasGuide);
        assertFalse(IptvStore.page(app,"","","",false,false,false,0,5,"primary").items.get(0).hasGuide);
        IptvProviders.enabled(app,owner,false);
        assertEquals(0,filtered(0,5).total);
    }
}
