package tv.nature.home;

import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;
import static org.robolectric.util.ReflectionHelpers.callInstanceMethod;

import android.app.ActivityManager;
import android.app.Application;
import android.app.ApplicationExitInfo;
import android.os.Process;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
public class ProcessExitReaderTest {
    private static final String SID="aa11111111111111";
    private static final ExitHistory.Start S=new ExitHistory.Start(SID,10000L,1000L,180,51,"4.23",212,34);
    private static final int UID=123;

    private static ApplicationExitInfo fake(String process,int owner,int uid,byte[] summary) {
        ApplicationExitInfo info=ReflectionHelpers.callConstructor(ApplicationExitInfo.class);
        callInstanceMethod(info,"setProcessName",from(String.class,process));
        callInstanceMethod(info,"setPackageUid",from(int.class,owner));
        callInstanceMethod(info,"setRealUid",from(int.class,uid));
        callInstanceMethod(info,"setPid",from(int.class,S.pid));
        callInstanceMethod(info,"setTimestamp",from(long.class,10001L));
        callInstanceMethod(info,"setReason",from(int.class,ApplicationExitInfo.REASON_SIGNALED));
        callInstanceMethod(info,"setStatus",from(int.class,9));
        callInstanceMethod(info,"setProcessStateSummary",from(byte[].class,summary));
        callInstanceMethod(info,"setDescription",from(String.class,"https://private.invalid/secret"));
        return info;
    }

    @Test public void onlyOwnProcessAndKnownSummarySchemaAreAccepted() {
        byte[] summary=ProcessExitReader.Api30.summary(S);
        assertTrue(summary.length<=128);
        assertEquals("ktv1:"+SID+":212:start",new String(summary,StandardCharsets.US_ASCII));
        for (ApplicationExitInfo wrong:new ApplicationExitInfo[]{
                fake("home:player",UID,UID,summary),fake("helper",UID,UID,summary),
                fake("home",UID,1,summary),fake("home",1,UID,summary)}) {
            assertNull(ProcessExitReader.Api30.from(wrong,"home",UID,true));
        }
        for (byte[] unknown:new byte[][]{new byte[129],new byte[]{0x1},
                ("ktv1:"+SID+":9999999999:start").getBytes(StandardCharsets.US_ASCII)}) {
            ExitHistory.Event damaged=ProcessExitReader.Api30.from(fake("home",UID,UID,unknown),"home",UID,null);
            assertNull(damaged.sid);
            assertEquals(-1,damaged.code);
        }
        ExitHistory.Event missing=ProcessExitReader.Api30.from(fake("home",UID,UID,null),"home",UID,false);
        assertEquals(0,missing.code);
        assertNull(missing.sid);
    }

    @Config(sdk={30,34})
    @Test public void readUsesSystemHistoryAndDropsArbitraryText() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        String name=app.getPackageName();
        int uid=Process.myUid();
        ApplicationExitInfo info=fake(name,uid,uid,ProcessExitReader.Api30.summary(S));
        callInstanceMethod(info,"setPackageName",from(String.class,name));
        ActivityManager manager=app.getSystemService(ActivityManager.class);
        Shadows.shadowOf(manager).addApplicationExitInfo(info);
        List<ExitHistory.Event> events=ProcessExitReader.read(app,S);
        assertEquals(1,events.size());
        ExitHistory.Event e=events.get(0);
        assertEquals(SID,e.sid);
        assertEquals(212,e.code);
        assertEquals(9,e.status);
        ExitHistory h=new ExitHistory();
        h.events(events);
        assertFalse(h.json().toString().contains("secret"));
        h.start(S);
        h.start(new ExitHistory.Start("aaaaaaaaaaaaaaaa",11000,2000,180,52,"4.23",212,34));
        String text=h.blocks("ok",Collections.emptyMap(),Collections.emptyMap()).get(0);
        assertTrue(text.contains("match=exact source=os reason=SIGNALED raw=2"));
        assertTrue(text.contains("signal=9 name=SIGKILL"));
        assertFalse(text.contains("secret"));
        callInstanceMethod(info,"setReason",from(int.class,ApplicationExitInfo.REASON_ANR));
        assertEquals(0,ProcessExitReader.Api30.from(info,name,uid,true).status);
    }

    @Test @Config(sdk=30) public void xiaomiSignalWithoutSidOrLmkSupportIsOnlyProbable() {
        ExitHistory h=new ExitHistory();
        h.start(new ExitHistory.Start(SID,10000,1000,180,S.pid,"4.15",196,30));
        h.start(new ExitHistory.Start("aaaaaaaaaaaaaaaa",11000,2000,180,52,"4.15",196,30));
        h.events(Collections.singletonList(ProcessExitReader.Api30.from(fake("home",UID,UID,null),"home",UID,false)));
        String text=h.blocks("ok",Collections.emptyMap(),Collections.emptyMap()).get(0);
        assertTrue(text.contains("match=probable source=os reason=SIGNALED"));
        assertTrue(text.contains("name=SIGKILL"));
        assertTrue(text.contains("lmkSupported=no"));
        assertTrue(text.contains("нет замера"));
        assertFalse(text.contains("reason=LOW_MEMORY"));
    }

    @Test public void api34PackageUpdateAndMemoryExitKeepTheirOwnReasons() {
        for (int reason:new int[]{ApplicationExitInfo.REASON_PACKAGE_UPDATED,ApplicationExitInfo.REASON_LOW_MEMORY}) {
            ApplicationExitInfo info=fake("home",UID,UID,ProcessExitReader.Api30.summary(S));
            callInstanceMethod(info,"setReason",from(int.class,reason));
            callInstanceMethod(info,"setDescription",from(String.class,"ANR /data/private/trace"));
            ExitHistory h=new ExitHistory();
            h.start(S);
            h.start(new ExitHistory.Start("aaaaaaaaaaaaaaaa",11000,2000,180,52,"4.24",213,34));
            h.events(Collections.singletonList(ProcessExitReader.Api30.from(info,"home",UID,true)));
            String text=h.blocks("ok",Collections.emptyMap(),Collections.emptyMap()).get(0);
            assertTrue(text.contains(reason==3?"reason=LOW_MEMORY":"reason=PACKAGE_UPDATED"));
            assertTrue(text.contains("version=4.23") && text.contains("nextCode=213"));
            assertFalse(text.contains("ANR") || text.contains("private") || text.contains("signal="));
        }
    }

    @Test public void damagedRowsAreIsolatedAndRingRemainsBounded() throws Exception {
        ExitHistory h=new ExitHistory();
        for (int i=1;i<=16;i++) {
            String id=String.format(Locale.ROOT,"%016x",i);
            h.start(new ExitHistory.Start(id,1000+i*10,i*10,180,12,"4.23",212,34));
            h.events(Collections.singletonList(new ExitHistory.Event(id,212,12,1001+i*10,3,0,100,0,0,false)));
        }
        JSONObject json=h.json();
        assertEquals(8,json.getJSONArray("starts").length());
        assertEquals(8,json.getJSONArray("events").length());
        assertTrue(json.toString().getBytes(StandardCharsets.UTF_8).length<=12*1024);
        ExitHistory copy=ExitHistory.parse(new JSONObject(json.toString()));
        assertEquals(h.sids(),copy.sids());
        String ninth="0000000000000009";
        assertEquals(1091L,copy.endTime(ninth));
        JSONArray runs=json.getJSONArray("starts"), events=json.getJSONArray("events");
        runs.put("broken");
        runs.put(new JSONArray(runs.getJSONArray(0).toString()).put(0,SID).put(1,"100"));
        runs.put(new JSONArray(runs.getJSONArray(0).toString()).put(0,SID).put(5,"https://private.invalid/path"));
        runs.put(new JSONArray(runs.getJSONArray(0).toString()).put(0,SID).put(4,Long.MAX_VALUE));
        events.put(new JSONArray(events.getJSONArray(0).toString()).put(0,"secret"));
        events.put(new JSONArray(events.getJSONArray(0).toString()).put(0,SID).put(9,7));
        ExitHistory recovered=ExitHistory.parse(json);
        assertEquals(h.json().toString(),recovered.json().toString());
        assertTrue(ExitHistory.parse(json.put("proc","other")).sids().isEmpty());
        assertTrue(ExitHistory.parse(json.put("proc","main").put("v",2)).sids().isEmpty());
    }

    @Test public void summariesFollowTheSelectedUiLanguage() {
        Application app=RuntimeEnvironment.getApplication();
        for (String code:new String[]{"en","ru","es","de","fr","pl","pt","it","tr","uk","zh-CN","zh-TW"}) {
            app.getSharedPreferences("ui_language",0).edit().putString("locale",code).apply();
            UiLanguage.wrap(app);
            String summary=ExitClassifier.current(S,"empty",null,true);
            assertEquals("ru".equals(code),summary.startsWith("Нет сведений"));
            assertTrue(summary.contains("Current v=1 sid="+SID));
        }
    }
}
