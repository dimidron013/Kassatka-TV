package tv.nature.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import java.util.Locale;

final class UiLanguage {
    private static final String[] CODES={"auto","ru","en","zh-CN","zh-TW","es","de","fr","pt","it","tr","pl","uk"};
    private static final String[] NAMES={"","Русский","English","简体中文","繁體中文","Español",
            "Deutsch","Français","Português","Italiano","Türkçe","Polski","Українська"};
    private static volatile Resources active;

    static String resolve(String pref,Locale device) {
        for(int i=1;i<CODES.length;i++) if(CODES[i].equals(pref)) return pref;
        if("zh".equals(device.getLanguage())) {
            String script=device.getScript(), region=device.getCountry();
            boolean traditional="Hant".equals(script) || (!"Hans".equals(script)
                    && ("TW".equals(region)||"MO".equals(region)||"HK".equals(region)));
            return traditional?"zh-TW":"zh-CN";
        }
        for(String tag:CODES) if(tag.equals(device.getLanguage())) return tag;
        return "en";
    }

    private static String choice(Context c) {
        return c.getSharedPreferences("ui_language",0).getString("locale","auto");
    }

    static Context wrap(Context base) {
        Configuration config=new Configuration(base.getResources().getConfiguration());
        String code=resolve(choice(base),config.getLocales().get(0));
        config.setLocale(Locale.forLanguageTag(code));
        Context localized=base.createConfigurationContext(config);
        active=localized.getResources();
        return localized;
    }

    static String code() {
        Resources resources=active;
        return resources==null?"ru":resources.getConfiguration().getLocales().get(0).toLanguageTag();
    }

    static String text(int id,String fallback) {
        Resources resources=active;
        return resources==null?fallback:resources.getString(id);
    }

    static String label() {
        for(int i=1;i<CODES.length;i++) if(CODES[i].equals(code())) return NAMES[i];
        return "English";
    }

    static void choose(Activity host) {
        String[] names=NAMES.clone();
        names[0]=host.getString(R.string.ui_system_default);
        int selected=0;
        String old=choice(host);
        for(int i=1;i<CODES.length;i++) if(CODES[i].equals(old)) selected=i;
        new AlertDialog.Builder(host,android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.ui_choose_language)
                .setSingleChoiceItems(names,selected,(dialog,index)->{
                    dialog.dismiss();
                    if(old.equals(CODES[index])) return;
                    host.getSharedPreferences("ui_language",0).edit().putString("locale",CODES[index]).apply();
                    wrap(host.getApplicationContext());
                    host.recreate();
                }).show();
    }
}
