package tv.nature.home;

import android.content.SharedPreferences;
import android.net.Uri;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** IP lookup is interactive only. Refreshes use the confirmed city centre. */
class WeatherPlaces {
    static final String COORDS = "weather_coords";
    static final String REGION = "weather_region";

    static final class Place {
        final String name, region;
        final double lat, lon;
        Place(String name, String region, double lat, double lon) {
            if (name.isEmpty() || name.length()>64 || !Double.isFinite(lat) || Math.abs(lat)>90
                    || !Double.isFinite(lon) || Math.abs(lon)>180) throw new IllegalArgumentException();
            this.name=name;
            this.region=region;
            this.lat=lat;
            this.lon=lon;
        }
        String coords() { return lat+","+lon; }
        String label() { return region.isEmpty() || name.equals(region) ? name : name+", "+region; }
        void save(SharedPreferences prefs) {
            prefs.edit().putString("weather_city",name).putBoolean("weather_visible",true)
                    .putString("weather_location_city",name).putString(COORDS,coords())
                    .putString(REGION,region).remove("weather_temperature").remove("weather_updated_at")
                    .remove("weather_code").remove("weather_is_day").apply();
        }
    }

    static Place saved(SharedPreferences prefs, String name) {
        if (!name.equals(prefs.getString("weather_location_city",""))) return null;
        String[] parts=prefs.getString(COORDS,"").split(",");
        if (parts.length!=2) return null;
        try {
            return new Place(name,prefs.getString(REGION,""),Double.parseDouble(parts[0]),Double.parseDouble(parts[1]));
        } catch (IllegalArgumentException invalid) { return null; }
    }

    private static String text(JSONObject obj,String key) {
        if (obj==null || !(obj.opt(key) instanceof String)) return "";
        String s=obj.optString(key).trim();
        return s.length()>96 || s.matches("(?s).*\\p{Cntrl}.*") ? "" : s;
    }

    private static String placeName(JSONObject item) {
        String local=text(item,"name_"+UiLanguage.code().split("-")[0]);
        if(local.isEmpty()) local=text(item,"name_en");
        return local.isEmpty()?text(item,"name_ru"):local;
    }

    Place detect() throws Exception {
        JSONObject data=read("https://api.sypexgeo.net/json/");
        JSONObject city=data.getJSONObject("city");
        return new Place(placeName(city),placeName(data.optJSONObject("region")),
                city.getDouble("lat"),city.getDouble("lon"));
    }

    List<Place> search(String query) throws Exception {
        JSONObject data=read("https://geocoding-api.open-meteo.com/v1/search?name="
                +Uri.encode(query)+"&count=5&language="+UiLanguage.code().split("-")[0]+"&format=json");
        JSONArray items=data.optJSONArray("results");
        List<Place> places=new ArrayList<>();
        if (items!=null) for (int i=0;i<Math.min(5,items.length());i++) {
            JSONObject item=items.optJSONObject(i);
            if (item==null) continue;
            String region=text(item,"admin1"), country=text(item,"country");
            if (region.isEmpty()) region=country;
            else if (!country.isEmpty() && !"RU".equals(text(item,"country_code"))) region+=", "+country;
            try {
                places.add(new Place(text(item,"name"),region,item.optDouble("latitude"),item.optDouble("longitude")));
            } catch (IllegalArgumentException ignored) { }
        }
        return places;
    }

    JSONObject forecast(Place place) throws Exception {
        return read("https://api.open-meteo.com/v1/forecast?latitude="+place.lat+"&longitude="+place.lon
                +"&current=temperature_2m,weather_code,is_day&timezone=auto").getJSONObject("current");
    }

    static int temperature(JSONObject current) throws Exception {
        double measured=current.getDouble("temperature_2m");
        if (!Double.isFinite(measured) || measured < -90 || measured > 70) throw new IOException();
        return (int)Math.round(measured);
    }

    JSONObject read(String address) throws Exception {
        HttpURLConnection connection=(HttpURLConnection)new URL(address).openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(8000);
        try {
            if (connection.getResponseCode()!=200) throw new IOException();
            try (BufferedReader reader=new BufferedReader(new InputStreamReader(
                    connection.getInputStream(),StandardCharsets.UTF_8))) {
                StringBuilder body=new StringBuilder();
                char[] buffer=new char[2048];
                int length;
                while ((length=reader.read(buffer))!=-1) {
                    body.append(buffer,0,length);
                    if (body.length()>65536) throw new IOException();
                }
                return new JSONObject(body.toString());
            }
        } finally { connection.disconnect(); }
    }
}
