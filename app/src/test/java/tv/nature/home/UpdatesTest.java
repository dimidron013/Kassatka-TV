package tv.nature.home;

import android.app.Application;
import android.content.*;
import android.content.pm.*;
import android.os.Looper;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, application=Application.class, qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class UpdatesTest {
    Application context=RuntimeEnvironment.getApplication();
    @Before public void initializeLanguage() { UiLanguage.wrap(context); }
    final String hash="ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
    final int currentCode=BuildConfig.VERSION_CODE, nextCode=currentCode+1;
    final String current=BuildConfig.VERSION_NAME;
    final String nextName=current.substring(0,current.lastIndexOf('.')+1)
            +(Integer.parseInt(current.substring(current.lastIndexOf('.')+1))+1);
    String url=UpdateFeed.BASE+"Kassatka-TV-"+nextName+".apk";
    String empty="{\"schemaVersion\":1,\"channel\":\"stable\",\"release\":null}";
    String valid=empty.replace("null","{\"versionCode\":"+nextCode+",\"versionName\":\""+nextName+"\",\"apkUrl\":\""+url
            +"\",\"sizeBytes\":3,\"sha256\":\""+hash+"\",\"notes\":\"Проверка\"}");
    String withCode(String code) {
        return valid.replace("\"versionCode\":"+nextCode,"\"versionCode\":"+code);
    }
    InputStream data(String text) {return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));}
    @Rule public org.junit.rules.TemporaryFolder tmp=new org.junit.rules.TemporaryFolder();
    @Test @Config(sdk={26,34}) public void offlinePrimaryUsesPinnedMirrorDirectly() throws Exception {
        java.util.List<String> requests=new java.util.ArrayList<>();
        Updates client=new Updates(context,u->{
            requests.add(u);
            if (UpdateFeed.INDEX.equals(u)) throw new java.net.UnknownHostException();
            if (UpdateFeed.MIRROR.equals(u)) return data(valid);
            assertEquals(UpdateFeed.GITHUB+"download/v"+nextName+"/Kassatka-TV-"+nextName+".apk",u);
            return data("abc");
        });
        File file=tmp.newFile();
        assertTrue(client.download(client.readIndex().release,file));
        assertEquals(3,requests.size());
        assertArrayEquals("abc".getBytes(StandardCharsets.UTF_8),java.nio.file.Files.readAllBytes(file.toPath()));
    }

    @Test public void mirrorCannotOverrideWithdrawalTamperingOrCancel() throws Exception {
        assertNull(pair(empty,valid).readIndex().release);
        assertThrows(UpdateFeed.Invalid.class,()->pair("broken",valid).readIndex());
        File file=tmp.newFile();
        Updates service=new Updates(context,u->{assertEquals(url,u);return data("xyz");});
        assertThrows(UpdateInstall.Failure.class,()->service.download(UpdateFeed.parse(valid),file));
        setField(service,"cancelled",true);
        assertThrows(InterruptedIOException.class,()->service.download(UpdateFeed.parse(valid),file));
        assertFalse(UpdateFeed.unavailable(new javax.net.ssl.SSLHandshakeException("TLS")));
    }

    private Updates pair(String s3,String github) {
        return new Updates(context,u->{
            if (UpdateFeed.INDEX.equals(u)) return data(s3);
            assertEquals(UpdateFeed.MIRROR,u);
            return data(github);
        });
    }

    @Test @Config(sdk={26,28,34}) public void higherCodeWinsWithoutApkDuringCheck() throws Exception {
        String old=withCode(""+currentCode).replace(nextName,current);
        Updates client=pair(old,valid);
        client.check(true);
        waitDone(client);
        assertEquals(nextCode,client.offer().code);
        assertTrue(client.offer().github);
        assertTrue(pair(old,valid).offer().github);
        assertFalse(pair(valid,old).readIndex().release.github);
        assertFalse(pair(valid,valid).readIndex().release.github);
        assertFalse(pair(valid,empty).readIndex().release.github);
        assertFalse(pair(valid,"broken").readIndex().release.github);
        assertNull(Updates.newer(pair(old,old).readIndex().release));
        assertTrue(pair(valid,withCode(""+(nextCode+1))).readIndex().release.github);
        assertFalse(pair(withCode(""+(nextCode+1)),valid).readIndex().release.github);
        Updates offline=new Updates(context,u->{
            if (UpdateFeed.INDEX.equals(u)) return data(valid);
            throw new java.net.SocketTimeoutException();
        });
        assertFalse(offline.readIndex().release.github);
    }

    @Test public void conflictingManifestsDisableOffer() throws Exception {
        for (String mismatch:new String[]{valid.replace(hash,"0"+hash.substring(1)),
                valid.replace(nextName,"42.987"),valid.replace("Bytes\":3","Bytes\":4")}) {
            Updates service=pair(valid,mismatch);
            service.check(true);
            waitDone(service);
            assertNull(service.offer());
            assertFalse(context.getSharedPreferences("launcher_updates",0).contains("index"));
            assertTrue(service.status().contains("Некорректное"));
        }
    }

    @Test public void retryOnlySameArtifactOnceAndRestartDigest() throws Exception {
        for (boolean github:new boolean[]{false,true}) {
            UpdateFeed.Release r=UpdateFeed.parse(valid);
            r.github=github;
            String asset=UpdateFeed.mirrorApk(r);
            AtomicInteger calls=new AtomicInteger();
            Updates client=new Updates(context,u->{
                if (calls.incrementAndGet()==1) {
                    assertEquals(github?asset:url,u);
                    return new InputStream(){
                        int n;
                        @Override public int read() throws IOException {
                            if (n++==0) return 'z';
                            throw new java.net.SocketTimeoutException();
                        }
                    };
                }
                assertEquals(github?url:asset,u);
                return data("abc");
            });
            File file=tmp.newFile();
            assertEquals(!github,client.download(r,file));
            assertEquals(2,calls.get());
            assertArrayEquals("abc".getBytes(StandardCharsets.UTF_8),java.nio.file.Files.readAllBytes(file.toPath()));
            calls.set(0);
            Updates failing=new Updates(context,u->{calls.incrementAndGet();throw new java.net.UnknownHostException();});
            assertThrows(java.net.UnknownHostException.class,()->failing.download(r,file));
            assertEquals(2,calls.get());
        }
    }

    @Test public void mirrorRedirectsStayInRepository() throws Exception {
        String pinned=UpdateFeed.GITHUB+"download/v3.128/latest.json";
        String asset="https://release-assets.githubusercontent.com/github-production-release-asset/1511654933/"
                +"12345678-1234-1234-1234-123456789abc?x=1";
        assertTrue(UpdateFeed.redirectAllowed(UpdateFeed.MIRROR,pinned));
        assertTrue(UpdateFeed.redirectAllowed(pinned,asset));
        assertTrue(UpdateFeed.redirectAllowed(UpdateFeed.mirrorApk(UpdateFeed.parse(valid)),asset));
        assertFalse(UpdateFeed.redirectAllowed(UpdateFeed.INDEX,pinned));
        assertFalse(UpdateFeed.redirectAllowed(UpdateFeed.MIRROR,pinned.replace("dimidron013","other")));
        assertFalse(UpdateFeed.redirectAllowed(pinned,asset.replace("1511654933","1")));
        assertFalse(UpdateFeed.redirectAllowed(pinned,asset.replace("https:","http:")));
        assertFalse(UpdateFeed.redirectAllowed(pinned,asset.replace(".com/",".com.evil.test/")));
        assertFalse(UpdateFeed.redirectAllowed(asset,asset));
    }

    @Test public void metadata() throws Exception {
        assertNull(UpdateFeed.parse(empty));
        assertNotNull(Updates.newer(UpdateFeed.parse(valid)));
        assertNull(Updates.newer(UpdateFeed.parse(withCode(""+currentCode))));
        assertNull(Updates.newer(UpdateFeed.parse(withCode(""+(currentCode-1)))));
        assertNull(Updates.newer(UpdateFeed.parse(valid.replace(nextName,current))));
        assertNotNull(UpdateFeed.parse(valid.replace(url,UpdateFeed.BASE+"Kassatka-TV-"+nextName+"/Kassatka-TV-"+nextName+".apk")));
    }
    @Test public void rejectMalformed() throws Exception {
        for (String bad : new String[]{"", "test","{}","[]",valid+"{}",valid.replace("stable","beta"),
                withCode("1.5"),withCode("\"101\""),withCode("2147483648"),
                valid.replace("sizeBytes\":3","sizeBytes\":999999999"),
                valid.replace(nextName,nextName+"#"),valid.replace(hash,"ab"),
                withCode(nextCode+",\"versionCode\":"+nextCode),withCode(nextCode+",\"permission\":true"),
                empty.replace(":1",":2"),empty.replace("null","\"null\""),valid.replace("Проверка","a".repeat(301))}) {
            assertThrows(UpdateFeed.Invalid.class,()->UpdateFeed.parse(bad));
        }
        assertThrows(IOException.class,()->UpdateFeed.read(u->data("a".repeat(UpdateFeed.LIMIT+1))));
    }
    @Test public void rejectOrigins() {
        for(String bad:new String[]{url.replace("https://","http://"),
                url+"?url=http://evil",url+"#x",url.replace("online","online.example"),url.replace("online","online@example"),
                url.replace("/Kassatka-TV/","/Kassatka-TV/../"),url.replace("/Kassatka-TV/","/Kassatka-TV/%2e%2e/"),
                url.replace("/Kassatka-TV/","/"),"file:///tmp/x.apk",url.replace(nextName,current)}) {
            assertThrows(UpdateFeed.Invalid.class,()->UpdateFeed.parse(valid.replace(url,bad)));
        }
    }
    @Test public void downloadIntegrityAndCancel() throws Exception {
        File file=tmp.newFile();
        UpdateFeed.Release good=UpdateFeed.parse(valid);
        UpdateInstall.download(u->{assertEquals(url,u);return data("abc");},good,file,()->false);
        assertEquals(3,file.length());
        for(String bad:new String[]{"ab","abcd","abd",""}) {
            assertThrows(UpdateInstall.Failure.class,()->UpdateInstall.download(u->data(bad),good,file,()->false));
        }
        assertThrows(InterruptedIOException.class,()->UpdateInstall.download(u->data("abc"),good,file,()->true));
        assertThrows(IOException.class,()->UpdateInstall.download(u->new InputStream(){
            @Override public int read() throws IOException {throw new IOException();}
        },good,file,()->false));
    }
    private PackageInfo apk(int code,String name,String signer){
        PackageInfo apk=new PackageInfo();
        apk.packageName="tv.nature.home";
        apk.applicationInfo=new ApplicationInfo();
        apk.versionCode=code;
        apk.versionName=name;
        apk.signatures=new Signature[]{new Signature(signer)};
        if (android.os.Build.VERSION.SDK_INT>=28) {
            apk.signingInfo=new SigningInfo();
            shadowOf(apk.signingInfo).setSignatures(apk.signatures);
        }
        return apk;
    }
    @Test public void archiveCertificateFlags() {
        for (int sdk:new int[]{26,27})
            assertEquals(PackageManager.GET_SIGNATURES,UpdateInstall.archiveFlags(sdk));
        for (int sdk:new int[]{28,29,34}) {
            int flags=UpdateInstall.archiveFlags(sdk);
            assertTrue((flags&PackageManager.GET_SIGNATURES)!=0);
            assertTrue((flags&PackageManager.GET_SIGNING_CERTIFICATES)!=0);
        }
    }

    @Test @Config(sdk={28,34},application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
    public void requireCurrentSignerEvenWhenLegacyMatches() throws Exception {
        PackageInfo ours=apk(currentCode,current,"0112");
        PackageInfo next=apk(nextCode,nextName,"0203");
        UpdateFeed.Release release=UpdateFeed.parse(valid);
        next.signatures=ours.signatures;
        UpdateInstall.Failure mismatch=assertThrows(UpdateInstall.Failure.class,
                ()->UpdateInstall.verify(ours,next,release));
        assertTrue(mismatch.getMessage(),mismatch.getMessage().contains("не совпала"));
        next.signingInfo=null;
        UpdateInstall.Failure missing=assertThrows(UpdateInstall.Failure.class,
                ()->UpdateInstall.verify(ours,next,release));
        assertTrue(missing.getMessage().contains("прочитать"));
    }

    @Test @Config(sdk={26,27,28,34}) public void rejectForeignPackageSignerVersionSdk() throws Exception {
        PackageInfo ours=apk(currentCode,current,"0112");
        PackageInfo next=apk(nextCode,nextName,"0112");
        UpdateFeed.Release release=UpdateFeed.parse(valid);
        UpdateInstall.verify(ours,next,release);
        assertThrows(UpdateInstall.Failure.class,()->UpdateInstall.verify(ours,apk(nextCode,nextName,"0203"),release));
        assertThrows(UpdateInstall.Failure.class,()->UpdateInstall.verify(ours,apk(nextCode+1,nextName,"0112"),release));
        assertThrows(UpdateInstall.Failure.class,()->UpdateInstall.verify(ours,apk(nextCode,current,"0112"),release));
        next.packageName="wrong.pkg";
        assertThrows(UpdateInstall.Failure.class,()->UpdateInstall.verify(ours,next,release));
        next.packageName="tv.nature.home";
        next.applicationInfo.minSdkVersion=40;
        assertThrows(UpdateInstall.Failure.class,()->UpdateInstall.verify(ours,next,release));
    }
    @Test @Config(sdk={26,27}) public void oreoRequiresSingleReadableSignature() throws Exception {
        PackageInfo ours=apk(currentCode,current,"0112");
        PackageInfo next=apk(nextCode,nextName,"0112");
        UpdateFeed.Release release=UpdateFeed.parse(valid);
        next.signatures=new Signature[]{ours.signatures[0],new Signature("abcd")};
        assertThrows(UpdateInstall.Failure.class,()->UpdateInstall.verify(ours,next,release));
        next.signatures=null;
        assertThrows(UpdateInstall.Failure.class,()->UpdateInstall.verify(ours,next,release));
        ours.signatures=null;
        assertThrows(UpdateInstall.Failure.class,()->UpdateInstall.verify(ours,apk(nextCode,nextName,"0112"),release));
    }

    void waitDone(Updates u) throws Exception {
        for(int i=0;i<200 && u.busy();i++) {
            Thread.sleep(10);
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertFalse(u.busy());
    }
    @Test @Config(sdk={26,27,34}) public void manualDailyAndOffline() throws Exception {
        AtomicInteger hits=new AtomicInteger();
        Updates u=new Updates(context,uri->{
            if (UpdateFeed.MIRROR.equals(uri)) throw new java.net.UnknownHostException();
            assertEquals(UpdateFeed.INDEX,uri);
            int i=hits.incrementAndGet();
            if(i==3)throw new IOException();
            return data(i==1?valid:empty);
        });
        u.check(false);u.check(true);waitDone(u);
        assertNotNull(u.offer());
        assertEquals(1,hits.get());
        u.check(false);assertFalse(u.busy());
        u.check(true);waitDone(u);
        assertNull(u.offer());
        assertEquals(2,hits.get());
        u.toggle();assertFalse(u.auto());
        SharedPreferences p=context.getSharedPreferences("launcher_updates",0);
        p.edit().putLong("attempt",System.currentTimeMillis()-86500000).commit();
        u.check(false);assertFalse(u.busy());
        u.toggle();u.check(false);waitDone(u);
        assertEquals(3,hits.get());
        assertTrue(u.status().contains("недоступен"));
        u.check(false);assertFalse(u.busy());
        u.check(true);waitDone(u);
        assertEquals(4,hits.get());
    }
    @Test public void networkBackoffSurvivesRestartThenReturnsToDaily() throws Exception {
        SharedPreferences p=context.getSharedPreferences("launcher_updates",0);
        AtomicInteger hits=new AtomicInteger();
        UpdateFeed.Transport offline=url->{ hits.incrementAndGet(); throw new IOException(); };
        int i=0;
        for (long minutes:new long[]{15,60,360,1440}) {
            Updates service=new Updates(context,offline);
            service.check(false);waitDone(service);
            assertEquals(2*++i,hits.get());
            Updates restart=new Updates(context,offline);
            p.edit().putLong("attempt",System.currentTimeMillis()-minutes*60000+30000).commit();
            restart.check(false);
            assertFalse(restart.busy());
            p.edit().putLong("attempt",System.currentTimeMillis()-minutes*60000-1000).commit();
        }
        Updates recovered=new Updates(context,url->data(empty));
        recovered.check(false);waitDone(recovered);
        assertEquals("Новых версий нет",recovered.status());
        assertFalse(p.contains("failures"));
        p.edit().putLong("attempt",System.currentTimeMillis()-23*3600000L).commit();
        recovered.check(false);
        assertFalse(recovered.busy());
    }

    @Test public void restartBeforeFirstAnswer() throws Exception {
        SharedPreferences p=context.getSharedPreferences("launcher_updates",0);
        CountDownLatch gate=new CountDownLatch(1);
        Updates first=new Updates(context,url -> {
            try {gate.await(5,TimeUnit.SECONDS);} catch (InterruptedException e) {throw new IOException();}
            return data(empty);
        });
        first.check(false);
        try {
            assertTrue(first.status().contains("Проверяем"));
            assertFalse(p.contains("status"));
            assertFalse(p.contains("completed"));
            assertTrue(p.getLong("attempt",0)>0);
            Updates restarted=new Updates(context,url -> data(empty));
            assertEquals(0,restarted.lastTime());
            assertTrue(restarted.status().contains("Проверить сейчас"));
            assertNull(restarted.offer());
            restarted.check(false);
            assertFalse(restarted.busy());
        } finally { gate.countDown(); }
        waitDone(first);
        Updates done=new Updates(context,url -> data(empty));
        assertTrue(done.lastTime()>0);
        assertEquals("Новых версий нет",done.status());
        assertTrue(DiagnosticLog.read(context).contains("Update check no update"));
    }

    @Test public void oldAttemptAndManualRecovery() throws Exception {
        SharedPreferences p=context.getSharedPreferences("launcher_updates",0);
        p.edit().putString("status","Проверка прервана").putInt("installed",100)
                .putLong("attempt",System.currentTimeMillis()).putString("index",valid).commit();
        Updates upgraded=new Updates(context,url -> data(empty));
        assertEquals(0,upgraded.lastTime());
        assertFalse(upgraded.status().contains("прервана"));
        assertNull(upgraded.offer());
        p.edit().putInt("installed",BuildConfig.VERSION_CODE).commit();
        Updates recovered=new Updates(context,url -> data(empty));
        assertEquals(0,recovered.lastTime());
        assertNull(recovered.offer());
        assertFalse(recovered.status().contains("прервана"));
        recovered.check(true);
        waitDone(recovered);
        assertEquals("Новых версий нет",recovered.status());
        assertTrue(recovered.lastTime()>0);
    }

    @Test public void openingPageDuringAutoCheckKeepsRealResult() throws Exception {
        Updates service=new Updates(context,url -> data(empty));
        setStaticField(Updates.class,"instance",service);
        var ctrl=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=ctrl.get();
        LinearLayout rows=getField(a.panel,"options");
        rows.getChildAt(4).performClick();
        service.check(false);
        rows.getChildAt((int)getField(a.panel,"updatesRow")).performClick();
        assertTrue(((TextView)rows.getChildAt(0)).getText().toString().contains("Проверяем"));
        waitDone(service);
        assertEquals("Новых версий нет",((TextView)rows.getChildAt(0)).getText());
        assertNull(rows.findViewWithTag("install"));
        ctrl.pause().stop().destroy();
    }

    @Test @Config(sdk={26,27,34}) public void visiblePageAndBack() throws Exception {
        Updates service=new Updates(context,u->data(valid));
        setStaticField(Updates.class,"instance",service);
        var controller=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var activity=controller.get();
        controller.windowFocusChanged(true);
        LinearLayout rows=getField(activity.panel,"options");
        rows.getChildAt(4).requestFocusFromTouch();
        rows.getChildAt(4).performClick();
        int index=getField(activity.panel,"updatesRow");
        rows.getChildAt(index).performClick();
        assertNull(rows.findViewWithTag("install"));
        DolphinMark mark=getField(activity.panel,"dolphins");
        // The JVM test window reports GONE even when its activity has focus.
        mark.onVisibilityAggregated(true);
        android.animation.ObjectAnimator swim=getField(mark,"swim");
        assertTrue(swim.isStarted());
        rows.findViewWithTag("check").performClick();
        assertTrue(mark.isShown());
        assertTrue(swim.isStarted());
        waitDone(service);
        // Draining the JVM looper also dispatches the test window's GONE state.
        mark.onVisibilityAggregated(true);
        assertTrue(swim.isStarted());
        assertSame(rows.findViewWithTag("check"),rows.findFocus());
        assertNotNull(rows.findViewWithTag("install"));
        rows.findViewWithTag("auto").performClick();
        assertFalse(service.auto());
        activity.onBackPressed();
        assertSame(rows.getChildAt(index),rows.findFocus());
        controller.pause().stop().destroy();
    }

    @Test @Config(sdk={26,27,34}) public void withdrawalPreventsDownload() throws Exception {
        UsageStats.get(context).enable();
        AtomicInteger hits=new AtomicInteger();
        Updates service=new Updates(context,u->{
            if (UpdateFeed.MIRROR.equals(u)) return data(valid);
            assertEquals(UpdateFeed.INDEX,u);
            return data(hits.getAndIncrement()==0?valid:empty);
        });
        var ctrl=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        var a=ctrl.get();
        service.attach(a.panel);
        service.check(true);
        waitDone(service);
        assertEquals(1,hits.get());
        shadowOf(context.getPackageManager()).setCanRequestPackageInstalls(false);
        service.install();
        assertFalse(service.busy());
        assertEquals(1,hits.get());
        shadowOf(context.getPackageManager()).setCanRequestPackageInstalls(true);
        service.install();
        waitDone(service);
        assertNull(service.offer());
        assertEquals(2,hits.get());
        assertEquals(1,context.getSharedPreferences("usage_stats_v1",0).getLong("updateAttempts",0));
        assertEquals(1,context.getSharedPreferences("usage_stats_v1",0).getLong("updateFailed",0));
        ctrl.pause().stop().destroy();
    }
    @Test public void cancelledRecheckStillDropsWithdrawnOfferWithoutCountingFailure() throws Exception {
        UsageStats.get(context).enable();
        CountDownLatch mirrorStarted=new CountDownLatch(1);
        CountDownLatch releaseMirror=new CountDownLatch(1);
        AtomicInteger primary=new AtomicInteger();
        Updates service=new Updates(context,u->{
            if (UpdateFeed.INDEX.equals(u)) return data(primary.incrementAndGet()==1?valid:empty);
            assertEquals(UpdateFeed.MIRROR,u);
            if (primary.get()==2) {
                mirrorStarted.countDown();
                try {releaseMirror.await(5,TimeUnit.SECONDS);}
                catch (InterruptedException stopped) {throw new InterruptedIOException();}
            }
            return data(valid);
        });
        var ctrl=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        try {
            service.attach(ctrl.get().panel);
            service.check(true);
            waitDone(service);
            shadowOf(context.getPackageManager()).setCanRequestPackageInstalls(true);
            service.install();
            assertTrue(mirrorStarted.await(3,TimeUnit.SECONDS));
            service.cancel();
            releaseMirror.countDown();
            waitDone(service);
            assertNull(service.offer());
            assertTrue(service.status().contains("отменена"));
            SharedPreferences stats=context.getSharedPreferences("usage_stats_v1",0);
            assertEquals(1,stats.getLong("updateCancelled",0));
            assertEquals(0,stats.getLong("updateFailed",0));
            assertTrue(context.getPackageManager().getPackageInstaller().getMySessions().isEmpty());
        } finally {
            releaseMirror.countDown();
            ctrl.pause().stop().destroy();
        }
    }

    @Test @Config(sdk={26,27,34}) public void interruptedTransferAndCleanup() throws Exception {
        UsageStats.get(context).enable();
        CountDownLatch started=new CountDownLatch(1);
        CountDownLatch proceed=new CountDownLatch(1);
        Updates service=new Updates(context,u->{
            if (UpdateFeed.INDEX.equals(u) || UpdateFeed.MIRROR.equals(u))return data(valid);
            assertEquals(url,u);
            started.countDown();
            try {proceed.await(3,TimeUnit.SECONDS);} catch (InterruptedException e){throw new IOException(e);}
            return data("abc");
        });
        var ctrl=Robolectric.buildActivity(SettingsTestActivity.class).setup();
        setStaticField(Updates.class,"instance",service);
        ctrl.windowFocusChanged(true);
        shadowOf(context.getPackageManager()).setCanRequestPackageInstalls(true);
        SettingsPanel panel=ctrl.get().panel;
        LinearLayout rows=getField(panel,"options");
        rows.getChildAt(4).performClick();
        int index=getField(panel,"updatesRow");
        rows.getChildAt(index).performClick();
        DolphinMark mark=getField(panel,"dolphins");
        mark.onVisibilityAggregated(true);
        android.animation.ObjectAnimator swim=getField(mark,"swim");
        rows.findViewWithTag("check").performClick();
        waitDone(service);
        assertEquals(1,started.getCount());
        rows.findViewWithTag("install").performClick();
        mark.onVisibilityAggregated(true);
        assertTrue(swim.isStarted());
        assertTrue(started.await(2,TimeUnit.SECONDS));
        rows.findViewWithTag("stop").performClick();
        proceed.countDown();
        waitDone(service);
        mark.onVisibilityAggregated(true);
        assertTrue(swim.isStarted());
        assertTrue(service.status().contains("отменена"));
        assertEquals(1,context.getSharedPreferences("usage_stats_v1",0).getLong("updateCancelled",0));
        assertTrue(context.getPackageManager().getPackageInstaller().getMySessions().isEmpty());
        assertEquals(0,context.getCacheDir().listFiles(f->f.getName().startsWith("update-")).length);
        ctrl.pause().stop().destroy();
    }
}
