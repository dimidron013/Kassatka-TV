package tv.nature.home;

import static org.junit.Assert.*;
import org.junit.Test;

public class CacheCleanerTest {
    private static final String APK="/data/app/~~r8_s-1==/tv.nature.home-0841==/base.apk";
    private static final String APP="example.app_123";

    @Test public void restrictRootToOwnerApplicationAndFixedEntryPoint() {
        assertEquals("CLASSPATH="+APK+" /system/bin/app_process /system/bin tv.nature.home.CacheCleaner "+APP+" 10065",
                CacheCleaner.command(APK,APP,10065));
        for (String id:new String[]{null,"","android","com.bad;id","a.b\n","a.123","tv.nature.home",
                "com.a/b","x.y $(cmd)","com..app","com.a*"})
            assertNull(CacheCleaner.command(APK,id,10065));
        for (int uid:new int[]{0,1000,2000,9999,20000,110065})
            assertNull(CacheCleaner.command(APK,APP,uid));
        for (String path:new String[]{null,"/data/app/test.apk","/a/../base.apk","/a b/base.apk","/a;id/base.apk"})
            assertNull(CacheCleaner.command(path,APP,10065));
    }

    public static class Legacy {
        int calls;
        public int getPackageUid(String app,int flags,int user) {
            assertEquals(APP,app);assertEquals(0,user);return 10065;
        }
        public void deleteApplicationCacheFilesAsUser(String pkg,int user,Object callback) {
            assertEquals(APP,pkg);assertEquals(0,user);assertNull(callback);calls++;
        }
    }

    public static class Current extends Legacy {
        public int getPackageUid(String app,long flags,int user) { return 10066; }
    }

    @Test public void uidIsRecheckedAndOnlyCacheMethodIsCalled() throws Exception {
        Legacy old=new Legacy();
        CacheCleaner.clearForOwner(Legacy.class,old,Object.class,APP,10065);
        assertEquals(1,old.calls);
        Current current=new Current();
        assertThrows(SecurityException.class,
                ()->CacheCleaner.clearForOwner(Current.class,current,Object.class,APP,10065));
        assertEquals(0,current.calls);
        CacheCleaner.clearForOwner(Current.class,current,Object.class,APP,10066);
        assertEquals(1,current.calls);
        assertThrows(NoSuchMethodException.class,
                ()->CacheCleaner.clearForOwner(Current.class,current,Runnable.class,APP,10066));
        assertEquals(1,current.calls);
    }

    @Test public void storageDoesNotCountCacheTwice() {
        AppStorage.Sizes s=new AppStorage.Sizes(150,270,60);
        assertEquals(420,s.total);
        assertEquals(210,s.data);
        assertEquals(60,s.cache);
        assertEquals(0,new AppStorage.Sizes(1,2,4).data);
    }
}
