package tv.nature.home;

import android.app.Activity;
import android.widget.LinearLayout;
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

    static void choices(Activity host, LinearLayout list, Runnable close) {
        String old=choice(host);
        android.view.View focus=null;
        float dp=host.getResources().getDisplayMetrics().density;
        for(int i=0;i<CODES.length;i++) {
            String code=CODES[i];
            boolean selected=code.equals(old);
            android.widget.TextView row=new android.widget.TextView(host);
            String label=i==0 ? host.getString(R.string.ui_system_default) : NAMES[i];
            row.setText(selected ? host.getString(R.string.ui_selected_label,label) : label);
            row.setTextSize(16);
            row.setTextColor(android.graphics.Color.WHITE);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(Math.round(16*dp),0,Math.round(16*dp),0);
            row.setFocusable(true);
            SoftLight.action(row);
            row.setOnClickListener(v->{
                close.run();
                if(old.equals(code)) return;
                host.getSharedPreferences("ui_language",0).edit().putString("locale",code).apply();
                wrap(host.getApplicationContext());
                host.recreate();
            });
            row.setMinimumHeight(Math.round(46*dp));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
            lp.bottomMargin=Math.round(6*dp);
            list.addView(row,lp);
            if(selected) focus=row;
        }
        (focus==null?list.getChildAt(0):focus).requestFocusFromTouch();
    }
}
