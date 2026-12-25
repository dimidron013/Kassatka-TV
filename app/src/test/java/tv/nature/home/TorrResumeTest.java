package tv.nature.home;

import android.app.Application;
import android.content.Intent;
import java.io.StringReader;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=Application.class)
public class TorrResumeTest {
    String hash="abcdeabcdeabcdeabcdeabcdeabcdeabcdeabcde";
    String older="1234512345123451234512345123451234512345";
    String origin="http://192.168.1.1:8090";
    JSONArray rows=new JSONArray();
    String viewed,stat;
    List<String> queries=new ArrayList<>();
    @Before public void setup() throws Exception {
        viewed="[{\"hash\":\""+hash+"\",\"file_index\":2,\"timecode\":0}]";
        stat="{\"hash\":\""+hash+"\",\"file_stats\":[{\"id\":1,\"path\":\"first.mkv\",\"length\":55},{\"id\":2,\"path\":\"dir/Film #1.mkv\",\"length\":13}]}";
    }
    void add(String h,long time,String id,String name,boolean series) throws Exception {
        JSONObject movie=new JSONObject().put("source","tmdb").put("id",id).put("title",name);
        if(series)movie.put("number_of_seasons",1);
        String data=new JSONObject().put("lampa",true).put("movie",movie).toString();
        rows.put(new JSONObject().put("data",data).put("timestamp",time).put("hash",h));
    }
    Intent runQuery() throws Exception {
        return TorrResume.find((path,body,limit)->{
            queries.add(path);
            if(path.equals("/torrents")) return new StringReader(rows.toString());
            if(path.equals("/viewed")) {assertTrue(body.contains(hash));return new StringReader(viewed);}
            assertEquals("/stream/?link="+hash+"&stat",path);
            assertNull(body);
            return new StringReader(stat);
        },origin,"23","Movie");
    }
    @Test public void exactFileAndPlayer() throws Exception {
        add(older,1,"23","Movie",false);
        add(hash,2,"23","Movie",false);
        Intent i=runQuery();
        assertEquals(Intent.ACTION_VIEW,i.getAction());
        assertEquals("net.gtvbox.vimuhd",i.getPackage());
        assertEquals("video/*",i.getType());
        assertEquals(origin+"/stream/Film%20%231.mkv?link="+hash+"&index=2&play",i.getDataString());
    }
    @Test public void wrongMovieOrUntrustedHash() throws Exception {
        add(hash,1,"23","Movie",true);
        add(hash,2,"23","Another",false);
        add(hash,3,"123","Movie",false);
        add("bad&play",4,"23","Movie",false);
        assertNull(runQuery());
        assertEquals(1,queries.size());
    }
    @Test public void ambiguousTimes() throws Exception {
        add(hash,5,"23","Movie",false);
        add(older,5,"23","Movie",false);
        assertNull(runQuery());
        assertEquals(1,queries.size());
    }
    @Test public void noPlaybackOrMultipleFiles() throws Exception {
        add(hash,5,"23","Movie",false);
        viewed=viewed.replace("]",",{}]");
        assertNull(runQuery());
        viewed="[]";
        assertNull(runQuery());
        assertEquals(4,queries.size());
    }
    @Test public void wrongHashAndMissingIndex() throws Exception {
        add(hash,5,"23","Movie",false);
        stat=stat.replace(hash,older);
        assertNull(runQuery());
        stat=stat.replace(older,hash).replace("\"id\":2","\"id\":3");
        assertNull(runQuery());
    }
    @Test public void disabledByDefault() {
        Application app=RuntimeEnvironment.getApplication();
        assertFalse(app.getSharedPreferences("MainActivity",0).getBoolean(TorrResume.KEY,false));
        assertFalse(TorrResume.configured(app));
    }
}
