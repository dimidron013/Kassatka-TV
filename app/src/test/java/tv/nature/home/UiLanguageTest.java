package tv.nature.home;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import java.util.Locale;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
public class UiLanguageTest {
    @Test public void followsScriptAndKeepsUnsupportedDevicesInEnglish() {
        assertEquals("zh-CN",UiLanguage.resolve("auto",Locale.forLanguageTag("zh-SG")));
        assertEquals("zh-TW",UiLanguage.resolve("auto",Locale.forLanguageTag("zh-HK")));
        assertEquals("zh-TW",UiLanguage.resolve("auto",Locale.forLanguageTag("zh-Hant-CN")));
        assertEquals("zh-CN",UiLanguage.resolve("auto",Locale.forLanguageTag("zh-Hans-HK")));
        assertEquals("en",UiLanguage.resolve("auto",Locale.JAPAN));
        assertEquals("uk",UiLanguage.resolve("uk",Locale.GERMANY));
    }

    @Test @Config(sdk={28,34},application=Application.class,qualifiers="ru-w960dp-h540dp-land-xhdpi")
    public void switchesWithoutChangingHomeOrDeviceLanguage() {
        Application base=RuntimeEnvironment.getApplication();
        SharedPreferences home=base.getSharedPreferences("MainActivity",0);
        home.edit().putString("weather_city","Ростов").apply();
        SharedPreferences pref=base.getSharedPreferences("ui_language",0);
        String[] codes={"en","zh-CN","zh-TW","es","de","fr","pt","it","tr","pl","uk","ru","auto"};
        String[] captions={"Apps","应用","應用","Aplicaciones","Apps","Applications","Aplicativos","App",
                "Uygulamalar","Aplikacje","Програми","Приложения","Приложения"};
        for(int i=0;i<codes.length;i++) {
            pref.edit().putString("locale",codes[i]).apply();
            Context local=UiLanguage.wrap(base);
            assertEquals(codes[i],captions[i],local.getString(R.string.ui_apps));
            String hint=local.getString(R.string.home_settings_hint,local.getString(R.string.ui_all_kassatka_tv_settings));
            assertTrue(hint.contains(local.getString(R.string.ui_all_kassatka_tv_settings)));
            assertTrue(hint.contains("↑") && hint.contains("OK"));
            if (i<11) {
                assertNotEquals("Настройки Кассатки",local.getString(R.string.catalog_settings));
                assertFalse(hint.contains("Выберите значок"));
            }
            assertEquals(captions[i],UiLanguage.text(R.string.ui_apps,"Приложения"));
            assertEquals("Приложения",base.getString(R.string.ui_apps));
            assertTrue(local.getString(R.string.quick_hdmi_count,4).contains("4"));
            assertTrue(local.getString(R.string.stats_policy_position,1,5).contains("5"));
            assertEquals("Ростов",home.getString("weather_city",""));
        }
    }
}
