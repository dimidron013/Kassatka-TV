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
    private final Object previous=org.robolectric.util.ReflectionHelpers.getStaticField(UiLanguage.class,"active");

    @org.junit.After public void restoreLanguage() {
        org.robolectric.util.ReflectionHelpers.setStaticField(UiLanguage.class,"active",previous);
    }

    @Test public void followsScriptAndKeepsUnsupportedDevicesInEnglish() {
        assertEquals("zh-CN",UiLanguage.resolve("auto",Locale.forLanguageTag("zh-SG")));
        assertEquals("zh-TW",UiLanguage.resolve("auto",Locale.forLanguageTag("zh-HK")));
        assertEquals("zh-TW",UiLanguage.resolve("auto",Locale.forLanguageTag("zh-Hant-CN")));
        assertEquals("zh-CN",UiLanguage.resolve("auto",Locale.forLanguageTag("zh-Hans-HK")));
        assertEquals("en",UiLanguage.resolve("auto",Locale.JAPAN));
        assertEquals("uk",UiLanguage.resolve("uk",Locale.GERMANY));
    }

    @Test @Config(sdk={28,34})
    public void formatsDiagnosticUnitsAndSettingsAcrossLanguages() {
        Application base=RuntimeEnvironment.getApplication();
        SharedPreferences pref=base.getSharedPreferences("ui_language",0);
        String[] codes={"ru","de","en","es","fr","it","pl","pt","tr","uk","zh-CN","zh-TW"};
        String[] seconds={"с","s","s","s","s","s","s","s","sn","с","秒","秒"};
        String[] bytes={"Б","B","B","B","o","B","B","B","bayt","Б","字节","位元組"};
        String[] free={"свободно","frei","free space","espacio libre","espace libre","spazio libero",
                "wolne miejsce","espaço livre","boş alan","вільно","可用空间","可用空間"};
        for (int i=0;i<codes.length;i++) {
            pref.edit().putString("locale",codes[i]).apply();
            Context local=UiLanguage.wrap(base);
            assertEquals(codes[i],seconds[i],local.getString(R.string.ui_s));
            assertEquals(codes[i],"· "+free[i],local.getString(R.string.ui_free_562));
            for (int n:new int[]{1,2,5,21}) {
                String retry=local.getString(R.string.ui_retry_in,"HTTP 429",n,local.getString(R.string.ui_s));
                assertTrue(retry,retry.startsWith("HTTP 429\n") && retry.contains(n+" "+seconds[i]));
                String size=local.getString(R.string.ui_bytes,n);
                assertEquals(codes[i],n+" "+bytes[i],size);
                String confirm=local.getString(R.string.ui_send_this_log_to,"test@example.org",size,"policy");
                assertTrue(confirm,confirm.contains("test@example.org") && confirm.contains(size) && confirm.endsWith("\npolicy"));
            }
            String volume=local.getString(R.string.ui_screensaver_sound,30);
            assertTrue(volume,volume.contains("30") && volume.indexOf('%')>=0 && volume.indexOf('%')==volume.lastIndexOf('%'));
            assertTrue(local.getString(R.string.ui_start_after,10,local.getString(R.string.ui_min)).contains("10"));
            assertTrue(local.getString(R.string.ui_move_ok_pin_back_cancel,"App 10%").contains("App 10%"));
            assertEquals("App   ✓",local.getString(R.string.ui_selected_label,"App"));
            assertEquals("App  ·  1",local.getString(R.string.ui_toggle_caption,"App","1"));
            assertEquals("App  2",local.getString(R.string.ui_catalog_count,"App",2));
        }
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
        String[] opensApps={"open all apps","打开所有应用","開啟所有應用程式","abrir todas las aplicaciones",
                "alle Apps zu öffnen","ouvrir toutes les applications","abrir todos os aplicativos",
                "aprire tutte le app","tüm uygulamaları açmak","otworzyć wszystkie aplikacje",
                "відкрити всі програми","открыть все приложения","открыть все приложения"};
        for(int i=0;i<codes.length;i++) {
            pref.edit().putString("locale",codes[i]).apply();
            Context local=UiLanguage.wrap(base);
            assertEquals(codes[i],captions[i],local.getString(R.string.ui_apps));
            String hint=local.getString(R.string.home_settings_hint,local.getString(R.string.ui_all_kassatka_tv_settings));
            assertTrue(hint.contains(local.getString(R.string.ui_all_kassatka_tv_settings)));
            assertTrue(hint.contains("↑") && hint.contains("OK"));
            String appsHint=local.getString(R.string.ui_press_for_apps_to_the);
            assertTrue(codes[i]+" "+appsHint,appsHint.contains("↓") && appsHint.contains(opensApps[i]));
            assertFalse(appsHint,appsHint.matches("(?iu).*(справа|right|右|derecha|rechts|droite|direita|destra|sağ|prawo|праворуч|QQ|\u2047|\ufffd).*"));
            if (i<11) {
                assertNotEquals("Настройки Кассатки",local.getString(R.string.catalog_settings));
                assertFalse(hint.contains("Выберите значок"));
            }
            assertEquals(captions[i],UiLanguage.text(R.string.ui_apps,"Приложения"));
            assertEquals("Приложения",base.getString(R.string.ui_apps));
            assertFalse(local.getString(R.string.quick_hdmi_input).isEmpty());
            assertTrue(local.getString(R.string.stats_policy_position,1,5).contains("5"));
            assertEquals("Ростов",home.getString("weather_city",""));
        }
    }
}
