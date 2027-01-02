package tv.nature.home;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/** Owned by one SettingsPanel. No IP or search results are persisted without a selection. */
final class SetupGuide {
    private static final String PENDING="initial_setup_pending";
    private enum Page { HOME, REMOTE, CITY, DETECT, MANUAL, CONFIRM, FINISH }
    private final SettingsPanel ui;
    private final SharedPreferences prefs;
    private final WeatherPlaces places;
    private final boolean cityOnly;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newFixedThreadPool(2);
    private Future<?> request;
    private int generation;
    private Page page;
    private TextView status;
    private TextView remoteButton;
    private boolean fromSystem;
    private String query="";
    private WeatherPlaces.Place detected;

    // Evaluate before the old launcher's wallpaper migration writes its marker.
    static boolean pending(SharedPreferences p) {
        if (!p.contains(PENDING)) {
            boolean fresh=!p.contains("ocean_introduced") && !p.contains("weather_city")
                    && !p.contains("favorite_packages") && !p.contains("wallpaper_index");
            p.edit().putBoolean(PENDING,fresh).apply();
        }
        return p.getBoolean(PENDING,false);
    }

    static void dismiss(SharedPreferences p) { p.edit().putBoolean(PENDING,false).apply(); }

    SetupGuide(SettingsPanel ui,WeatherPlaces places,boolean cityOnly) {
        this.ui=ui;
        prefs=ui.prefs();
        this.places=places;
        this.cityOnly=cityOnly;
    }

    private void cancel() {
        generation++;
        handler.removeCallbacksAndMessages(null);
        if (request!=null) request.cancel(true);
        request=null;
    }

    void dispose() { cancel(); worker.shutdownNow(); }

    private <T> void fetch(Callable<T> read,Consumer<T> receive) {
        final int token=generation;
        request=worker.submit(()->{
            T value;
            try { value=read.call(); } catch (Exception offline) { value=null; }
            T result=value;
            handler.post(()->{ if (generation==token) receive.accept(result); });
        });
    }

    private void show(Page next,String title,String hint) {
        cancel();
        page=next;
        int step=cityOnly || next==Page.REMOTE ? 0 : next==Page.HOME ? 1 : next==Page.FINISH ? 3 : 2;
        ui.setupPage(title,hint,step);
    }

    void home() {
        show(Page.HOME,UiLanguage.text(R.string.ui_home_screen,"Главный экран"),UiLanguage.text(R.string.ui_step_1_of_3_welcome,"Шаг 1 из 3   ·   Добро пожаловать в Кассатка-ТВ"));
        ui.setupButton(R.drawable.setup_language,UiLanguage.text(R.string.ui_language,"Язык") + "  ·  " + UiLanguage.label(),ui::chooseLanguage);
        status=ui.setupText("");
        String selection=HomeStatus.home(ui);
        boolean active="launcher".equals(selection);
        status.setText(active?UiLanguage.text(R.string.ui_kassatka_tv_is_already_your,"Кассатка-ТВ уже выбрана главным экраном."):
                UiLanguage.text(R.string.ui_select_kassatka_tv_in_the,"Выберите «Кассатка-ТВ» в окне Android. Если выбора нет, настройте кнопку Home."));
        SetupStyle.note(status,active?R.drawable.soft_check:R.drawable.soft_home,
                active?SoftLight.MINT:SoftLight.GOLD);
        TextView first=active?null:ui.setupButton(R.drawable.soft_home,ui.getString(R.string.ui_set_as_home)+"  ·  "+ui.homeState(selection),ui::requestHomeRole);
        ui.setupButton(R.drawable.quick_remote,UiLanguage.text(R.string.ui_set_up_home_button,"Настроить кнопку Home"),this::remote);
        ui.setupText(UiLanguage.text(R.string.ui_sypex_geo_estimates_your_city,"Sypex Geo предложит город по IP. Для прогноза Open-Meteo получит координаты города."));
        TextView next=ui.setupButton(R.drawable.setup_locate,UiLanguage.text(R.string.ui_next_detect_city_by_ip,"Далее  ·  Определить город по IP"),this::detect);
        ui.setupButton(R.drawable.setup_search,UiLanguage.text(R.string.ui_enter_city_manually,"Ввести город вручную"),this::manual);
        ui.setupButton(R.drawable.soft_next,UiLanguage.text(R.string.ui_skip_setup,"Пропустить настройку"),()->ui.endSetup(false,false));
        if (active) ui.alignSetupNotice(status,next);
        (active?next:first).requestFocusFromTouch();
    }

    void openingHome() {
        if (page==Page.HOME) {
            status.setText(R.string.home_opening);
            SetupStyle.note(status,R.drawable.soft_clock,SoftLight.SOFT);
        }
    }

    void afterHomeRequest() {
        if (page!=Page.HOME) return;
        if (ui.isHome()) home(); else remote(true);
    }

    void remote() {
        remote(false);
    }

    void homeHelp() {
        fromSystem=true;
        remote(true);
    }

    private void remote(boolean unconfirmed) {
        show(Page.REMOTE,ui.getString(R.string.ui_home_button),ui.getString(R.string.home_button_scope));
        if (unconfirmed) SetupStyle.note(ui.setupText(ui.getString(R.string.home_not_confirmed)),
                R.drawable.service_warning,SoftLight.GOLD);
        status=ui.setupText("");
        SetupStyle.note(status,R.drawable.soft_check,SoftLight.MINT);
        TextView instructions=ui.setupText((UiLanguage.text(R.string.ui_1_open_remote_buttons_and,"1. Откройте «Настройки пульта ТВ» и выберите «Настроить службу кнопок».") + "\n")
                +(UiLanguage.text(R.string.ui_2_open_system_or_device,"2. На ТВ откройте «Система» или «Настройки устройства» → «Специальные возможности».") + "\n")
                +UiLanguage.text(R.string.ui_3_enable_kassatka_tv_remote,"3. Включите «Кассатка-ТВ: кнопки пульта» и вернитесь сюда."));
        SetupStyle.instructions(instructions);
        instructions.setVisibility(View.GONE);
        remoteButton=ui.setupButton(R.drawable.quick_remote,"",()->ui.nested(new Intent(ui,RemoteButtonsActivity.class)));
        refresh();
        remoteButton.requestFocusFromTouch();
        if (!RemoteButtonConfig.HOME.equals(RemoteButtonConfig.action(ui,"home")))
            ui.setupButton(R.drawable.soft_home,UiLanguage.text(R.string.ui_assign_kassatka_to_home,"Назначить Кассатку на Home"),()->{
                RemoteButtonConfig.setAction(ui,"home",RemoteButtonConfig.HOME);
                DiagnosticLog.add(ui,"Home action changed: Kassatka");
                remote(unconfirmed);
            });
        ui.setupButton(R.drawable.quick_device,ui.getString(R.string.read_why),()->{
            boolean expand=instructions.getVisibility()!=View.VISIBLE;
            instructions.setVisibility(expand?View.VISIBLE:View.GONE);
            if(expand)instructions.post(()->instructions.requestRectangleOnScreen(
                    new android.graphics.Rect(0,0,instructions.getWidth(),instructions.getHeight())));
        });
        if (fromSystem) ui.backButton(this::back);
        else ui.setupButton(0,ui.getString(R.string.ui_return_to_setup),this::home);
    }

    void refresh() {
        if (page==Page.REMOTE) {
            boolean connected=RemoteKeyService.isConnected();
            status.setVisibility(connected?View.VISIBLE:View.GONE);
            if (connected) status.setText(ui.homeActionLabel());
            remoteButton.setText(ui.getString(R.string.setup_home_status,
                    ui.getString(R.string.ui_remote_buttons),HomeStatus.buttonsLabel(ui)));
        }
        if (page==Page.HOME && ui.isHome()) home();
    }

    private void cityPage(Page step,String title) {
        show(step,title,(cityOnly?UiLanguage.text(R.string.ui_weather_436,"Погода"):UiLanguage.text(R.string.ui_step_2_of_3_weather,"Шаг 2 из 3   ·   Погода"))+"   ·   Open-Meteo");
    }

    void cityChoice() {
        cityPage(Page.CITY,UiLanguage.text(R.string.ui_weather_city,"Город для погоды"));
        String city=prefs.getString("weather_city","");
        WeatherPlaces.Place current=WeatherPlaces.saved(prefs,city);
        String label=current!=null?current.label():city;
        if (!city.isEmpty()) {
            SetupStyle.savedCity(ui.setupText(""),UiLanguage.text(R.string.ui_selected_city,"Сейчас выбран город"),label);
        }
        ui.setupText(UiLanguage.text(R.string.ui_sypex_geo_uses_your_ip,"Sypex Geo определяет город по IP. VPN может повлиять на результат. Для поиска и прогноза Open-Meteo получает название или координаты города."));
        ui.setupButton(R.drawable.setup_locate,UiLanguage.text(R.string.ui_detect_city_by_ip,"Определить город по IP"),this::detect).requestFocusFromTouch();
        ui.setupButton(R.drawable.setup_search,UiLanguage.text(R.string.ui_enter_city_manually,"Ввести город вручную"),this::manual);
        cityActions();
    }

    private void cityActions() {
        if (!cityOnly) {
            ui.setupButton(R.drawable.soft_cloud,UiLanguage.text(R.string.ui_hide_weather_441,"Не показывать погоду"),()->{
                prefs.edit().putBoolean("weather_visible",false).apply();
                finish();
            });
            ui.setupButton(R.drawable.soft_next,UiLanguage.text(R.string.ui_skip_without_changes,"Пропустить без изменений"),this::finish);
        }
        ui.backButton(this::back);
    }

    private void detect() {
        if (detected!=null) { confirm(detected,true); return; }
        cityPage(Page.DETECT,UiLanguage.text(R.string.ui_your_city,"Ваш город"));
        status=ui.setupText(UiLanguage.text(R.string.ui_detecting_city_by_ip,"Определяем город по IP…"));
        SetupStyle.note(status,R.drawable.setup_locate,SoftLight.MINT);
        TextView manual=ui.setupButton(R.drawable.setup_search,UiLanguage.text(R.string.ui_enter_city_manually,"Ввести город вручную"),this::manual);
        manual.requestFocusFromTouch();
        TextView retry=ui.setupButton(R.drawable.soft_refresh,UiLanguage.text(R.string.ui_search_again,"Повторить поиск"),this::detect);
        retry.setVisibility(View.GONE);
        cityActions();
        fetch(places::detect,place->{
            if (place==null) {
                status.setText(UiLanguage.text(R.string.ui_city_not_detected_check_network,"Не удалось определить город. Проверьте сеть или введите название вручную."));
                SetupStyle.note(status,R.drawable.service_warning,SoftLight.GOLD);
                retry.setVisibility(View.VISIBLE);
            } else {
                detected=place;
                confirm(place,true);
            }
        });
    }

    private static final class Forecast {
        final int temperature,icon;
        Forecast(int temperature,int icon) { this.temperature=temperature; this.icon=icon; }
    }

    private void confirm(WeatherPlaces.Place place,boolean fromNetwork) {
        cityPage(Page.CONFIRM,UiLanguage.text(R.string.ui_your_city,"Ваш город"));
        TextView city=ui.setupText("");
        status=ui.setupText(UiLanguage.text(R.string.ui_checking_temperature,"Уточняем температуру…"));
        SetupStyle.city(city,status,place);
        ui.setupButton(R.drawable.soft_check,UiLanguage.text(R.string.ui_confirm_show_weather,"Всё верно  ·  Показывать погоду"),()->{
            place.save(prefs);
            finish();
        }).requestFocusFromTouch();
        ui.setupButton(R.drawable.setup_search,UiLanguage.text(R.string.ui_choose_another_city,"Выбрать другой город"),this::manual);
        cityActions();
        fetch(()->{
            org.json.JSONObject now=places.forecast(place);
            int temperature=WeatherPlaces.temperature(now);
            int icon=MainActivity.weatherIcon(now.optInt("weather_code",-1),now.optInt("is_day",1)!=0);
            return new Forecast(temperature,icon);
        },forecast->{
            String source=fromNetwork?UiLanguage.text(R.string.ui_by_ip_sypex_geo,"По IP  ·  Sypex Geo"):UiLanguage.text(R.string.ui_selected_manually,"Выбрано вручную");
            String value=forecast==null?UiLanguage.text(R.string.ui_forecast_unavailable,"Прогноз пока недоступен")
                    :(forecast.temperature>0?"+":"")+forecast.temperature+" °C";
            SetupStyle.forecast(status,ui.getString(R.string.setup_weather_status,source,value),value,
                    forecast==null?R.drawable.service_warning:forecast.icon,forecast!=null);
        });
    }

    private void manual() {
        cityPage(Page.MANUAL,UiLanguage.text(R.string.ui_find_city,"Поиск города"));
        EditText field=ui.setupInput();
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(64)});
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.setText(query);
        field.setSelection(query.length());
        status=ui.setupText("");
        List<TextView> rows=new ArrayList<>();
        for (int i=0;i<5;i++) {
            TextView row=ui.setupButton(R.drawable.setup_pin,"",()->{});
            row.setSingleLine(false);
            row.setMaxLines(3);
            row.setVisibility(View.GONE);
            rows.add(row);
        }
        TextView offline=ui.setupButton(R.drawable.soft_check,UiLanguage.text(R.string.ui_save_without_verification,"Сохранить без проверки"),()->{
            if (query.length()<2) return;
            if (!query.equals(prefs.getString("weather_city",""))) {
                prefs.edit().putString("weather_city",query).putBoolean("weather_visible",true)
                        .remove("weather_location_city").remove(WeatherPlaces.COORDS).remove(WeatherPlaces.REGION)
                        .remove("weather_temperature").remove("weather_updated_at")
                        .remove("weather_code").remove("weather_is_day").apply();
            } else prefs.edit().putBoolean("weather_visible",true).apply();
            finish();
        });
        ui.backButton(this::back);
        Runnable search=()->{
            cancel();
            offline.setVisibility(View.GONE);
            query=field.getText().toString().trim();
            for (TextView row:rows) row.setVisibility(View.GONE);
            SetupStyle.searchHint(status,false);
            status.setText(query.length()<2?UiLanguage.text(R.string.ui_enter_at_least_two_letters,"Введите минимум две буквы. Поиск через Open-Meteo."):UiLanguage.text(R.string.ui_searching,"Ищем…"));
            if (query.length()<2) return;
            String name=query;
            handler.postDelayed(()->fetch(()->places.search(name),matches->{
                if (matches==null || matches.isEmpty()) {
                    SetupStyle.searchHint(status,true);
                    status.setText(matches==null?UiLanguage.text(R.string.ui_open_meteo_unavailable_we_will,"Нет ответа от Open-Meteo. Проверим город при появлении сети."):UiLanguage.text(R.string.ui_city_not_found_check_spelling,"Такой город не найден. Уточните название."));
                    if (matches==null) offline.setVisibility(View.VISIBLE);
                    return;
                }
                status.setText(UiLanguage.text(R.string.ui_select_city_and_region,"Выберите город и регион"));
                for (int i=0;i<matches.size();i++) {
                    WeatherPlaces.Place place=matches.get(i);
                    TextView row=rows.get(i);
                    SetupStyle.result(row,place);
                    row.setOnClickListener(v->confirm(place,false));
                    row.setVisibility(View.VISIBLE);
                }
            }),400);
        };
        field.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c) {}
            public void onTextChanged(CharSequence s,int a,int b,int c) {}
            public void afterTextChanged(Editable s) { search.run(); }
        });
        field.setOnEditorActionListener((v,action,event)->{
            if (action!=EditorInfo.IME_ACTION_SEARCH && action!=EditorInfo.IME_ACTION_DONE) return false;
            InputMethodManager keyboard=ui.getSystemService(InputMethodManager.class);
            if (keyboard!=null) keyboard.hideSoftInputFromWindow(v.getWindowToken(),0);
            if (rows.get(0).isShown()) rows.get(0).requestFocus();
            return true;
        });
        search.run();
        field.requestFocusFromTouch();
    }

    private void finish() {
        if (cityOnly) { ui.endSetup(true,false); return; }
        show(Page.FINISH,UiLanguage.text(R.string.ui_all_set,"Всё готово"),UiLanguage.text(R.string.ui_step_3_of_3_remote,"Шаг 3 из 3   ·   Управление с пульта"));
        SetupStyle.tip(ui.setupText(UiLanguage.text(R.string.ui_hold_ok_on_a_tile,"Удерживайте OK на плитке, чтобы переместить её или изменить избранное.")),R.drawable.setup_ok);
        SetupStyle.tip(ui.setupText(UiLanguage.text(R.string.ui_press_for_apps_to_the,"На полке нажмите ↓, чтобы открыть все приложения.")),R.drawable.setup_grid);
        SetupStyle.tip(ui.setupText(UiLanguage.text(R.string.ui_press_menu_or_select_the,"Нажмите «Меню» или выберите значок у часов. В центре управления доступны HDMI, обои, заставки и все настройки.")),R.drawable.quick_control);
        ui.setupButton(R.drawable.soft_check,UiLanguage.text(R.string.ui_get_started,"Начать пользоваться"),()->ui.endSetup(false,true)).requestFocusFromTouch();
        ui.backButton(this::back);
    }

    void back() {
        switch (page) {
            case HOME: ui.endSetup(false,false); break;
            case REMOTE: if (fromSystem) ui.leaveHomeHelp(); else home(); break;
            case CITY: if(cityOnly) ui.endSetup(true,false); else home(); break;
            case FINISH: cityChoice(); break;
            case CONFIRM: case MANUAL: case DETECT:
                if (cityOnly) cityChoice(); else home();
                break;
        }
    }
}
