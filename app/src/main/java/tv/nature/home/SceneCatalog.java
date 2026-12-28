package tv.nature.home;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.*;
import java.util.*;

/** A catalog may describe media only. Paths never select an origin or a local filename. */
final class SceneCatalog {
    static final String BASE = "https://download.kassatka.online/Kassatka-TV/screensavers/";
    static final int LIMIT = 128 * 1024;
    static final int MAX_ITEMS = 64;
    static final long MAX_VIDEO = 256L * 1024 * 1024;
    private static final java.util.regex.Pattern ID=java.util.regex.Pattern.compile("[a-z0-9][a-z0-9_-]{0,47}");

    static final class Scene {
        String displayTitle() {
            switch(title) {
                case "Ривенделл": return UiLanguage.text(R.string.ui_rivendell,title);
                case "Окна в сумерках": return UiLanguage.text(R.string.scene_dusk,title);
                case "Лондон за стеклом": return UiLanguage.text(R.string.scene_london,title);
                case "Бирюзовое небо": return UiLanguage.text(R.string.scene_sky,title);
                case "Выше облаков": return UiLanguage.text(R.string.scene_clouds,title);
                case "Скала у воды": return UiLanguage.text(R.string.scene_rock,title);
                default: return title;
            }
        }
        String id, title, video, preview, sha, previewSha;
        long bytes;
        int seconds;
        boolean audio;
        Set<String> times, weather;
        String metadata;

        File file(android.content.Context c) {
            return new File(SceneStore.directory(c), id + "-" + sha + ".mp4");
        }

        boolean ready(android.content.Context c) {
            return file(c).length() == bytes;
        }
    }

    private static void require(boolean valid) throws IOException {
        if (!valid) throw new IOException("Invalid screensaver catalog");
    }

    static boolean validId(String id) {
        return id != null && ID.matcher(id).matches();
    }

    private static String text(JsonReader reader) throws IOException {
        require(reader.peek()==JsonToken.STRING);
        return reader.nextString();
    }

    private static int number(JsonReader reader, long max) throws IOException {
        require(reader.peek()==JsonToken.NUMBER);
        String digits = reader.nextString();
        require(digits.matches("[1-9][0-9]{0,8}"));
        int n = Integer.parseInt(digits);
        require(n<=max);
        return n;
    }

    private static Set<String> tags(JsonReader reader, String... allowed) throws IOException {
        Set<String> values = new HashSet<>();
        reader.beginArray();
        while (reader.hasNext()) {
            String tag = text(reader);
            require(Arrays.asList(allowed).contains(tag) && values.add(tag));
        }
        reader.endArray();
        return values;
    }

    private static Scene readScene(JsonReader r,String storedMetadata) throws IOException {
        Scene item = new Scene();
        Set<String> fields = new HashSet<>();
        r.beginObject();
        while (r.hasNext()) {
            String field = r.nextName();
            require(fields.add(field));
            switch (field) {
                case "id": item.id=text(r); break;
                case "title": item.title=text(r); break;
                case "video": item.video=text(r); break;
                case "preview": item.preview=text(r); break;
                case "sizeBytes": item.bytes=number(r,MAX_VIDEO); break;
                case "durationSeconds": item.seconds=number(r,3600); break;
                case "hasAudio":
                    require(r.peek()==JsonToken.BOOLEAN);
                    item.audio=r.nextBoolean(); break;
                case "sha256": item.sha=text(r); break;
                case "previewSha256": item.previewSha=text(r); break;
                case "times": item.times=tags(r,"morning","day","evening","night"); break;
                case "weather": item.weather=tags(r,"clear","cloudy","rain","snow"); break;
                default: throw new IOException("Unknown scene field");
            }
        }
        r.endObject();
        require(fields.size()==11 && validId(item.id) && item.title.equals(item.title.trim())
                && !item.title.isEmpty() && item.title.length()<=48
                && !item.title.matches("(?s).*[\\p{Cc}\\p{Cf}].*")
                && item.video.equals(item.id+"/video.mp4")
                && item.preview.equals(item.id+"/preview.webp")
                && item.sha.matches("[0-9a-f]{64}") && item.previewSha.matches("[0-9a-f]{64}"));
        if (storedMetadata!=null) {
            item.metadata=storedMetadata;
            return item;
        }
        try {
            item.metadata = new org.json.JSONObject().put("id",item.id).put("title",item.title)
                    .put("video",item.video).put("preview",item.preview)
                    .put("sizeBytes",item.bytes).put("durationSeconds",item.seconds)
                    .put("hasAudio",item.audio).put("sha256",item.sha).put("previewSha256",item.previewSha)
                    .put("times",new org.json.JSONArray(item.times))
                    .put("weather",new org.json.JSONArray(item.weather)).toString();
        } catch (org.json.JSONException e) { throw new IOException(e); }
        return item;
    }

    static List<Scene> parse(String json) throws IOException {
        List<Scene> result = new ArrayList<>();
        Set<String> ids = new HashSet<>(), keys = new HashSet<>();
        try (JsonReader r = new JsonReader(new StringReader(json))) {
            r.beginObject();
            while (r.hasNext()) {
                String name = r.nextName();
                require(keys.add(name));
                if ("schemaVersion".equals(name)) number(r,1);
                else if ("items".equals(name)) {
                    r.beginArray();
                    while (r.hasNext()) {
                        require(result.size()<MAX_ITEMS);
                        Scene scene=readScene(r,null);
                        require(ids.add(scene.id));
                        result.add(scene);
                    }
                    r.endArray();
                } else throw new IOException("Unknown catalog field");
            }
            r.endObject();
            require(keys.size()==2 && r.peek()==JsonToken.END_DOCUMENT);
        } catch (RuntimeException e) { throw new IOException(e); }
        return result;
    }

    static Scene fromMetadata(String value) throws IOException {
        try (JsonReader r=new JsonReader(new StringReader(value))) {
            Scene scene=readScene(r,value);
            require(r.peek()==JsonToken.END_DOCUMENT);
            return scene;
        } catch (RuntimeException e) { throw new IOException(e); }
    }
}
