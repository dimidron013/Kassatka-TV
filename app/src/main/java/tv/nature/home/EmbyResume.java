package tv.nature.home;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class EmbyResume {
    static final String DEMO = "emby_resume_demo";
    static final String CLIENT = "tv.emby.embyatv";
    private static final long MINUTE = 600_000_000L;

    final String id, name, seriesId, backdropId;
    final boolean thumb, backdrop;
    final long positionTicks;
    final int percent;
    final long minutesLeft;

    private EmbyResume(JSONObject item, String id, String name, long position, long duration) {
        this.id = id;
        this.positionTicks = position;
        JSONObject images = item.optJSONObject("ImageTags");
        thumb = images != null && images.has("Thumb");
        JSONArray tags = item.optJSONArray("BackdropImageTags");
        backdrop = tags != null && tags.length() > 0;
        seriesId = item.optString("SeriesId","");
        backdropId = item.optString("ParentBackdropItemId","");
        this.name = name;
        percent = Math.max(1, Math.min(99, (int)Math.round(100.0 * position / duration)));
        minutesLeft = 1 + (duration - position - 1) / MINUTE;
    }

    interface Source {
        InputStream resume(String profile) throws IOException;
    }

    static List<EmbyResume> read(Source source, String profile) {
        List<EmbyResume> result = new ArrayList<>();
        if (source == null || profile == null || profile.isEmpty()) return result;
        try (InputStream input = source.resume(profile)) {
            if (input == null) return result;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n; (n = input.read(buffer)) != -1;) {
                if (bytes.size() + n > 256 * 1024) return result;
                bytes.write(buffer, 0, n);
            }
            JSONArray items = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8))
                    .getJSONArray("Items");
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < items.length() && result.size() < 4; i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null || !"Video".equals(item.optString("MediaType"))
                        || item.optBoolean("IsFolder") || item.isNull("Id") || item.isNull("Name")) continue;
                JSONObject data = item.optJSONObject("UserData");
                if (data == null || data.optBoolean("Played")) continue;
                long duration = item.optLong("RunTimeTicks", 0);
                long position = data.optLong("PlaybackPositionTicks", 0);
                String name = item.optString("Name").trim();
                String id = item.optString("Id").trim();
                if (position <= 0 || duration <= position || name.isEmpty() || !validId(id) || !seen.add(id)) continue;
                String series = item.optString("SeriesName", "").trim();
                result.add(new EmbyResume(item,id,series.isEmpty() ? name : series + " · " + name, position, duration));
            }
        } catch (IOException | JSONException unavailable) {
            result.clear();
        }
        return result;
    }

    static boolean validId(String id) { return id != null && id.matches("[a-zA-Z0-9_-]{1,80}"); }

    android.content.Intent details() {
        return new android.content.Intent(android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse("embyatv://" + CLIENT + "/play/" + id)).setPackage(CLIENT);
    }
}
