package tv.nature.home;

import android.util.AtomicFile;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Owned by the serial writer. Each row is independent so a damaged row cannot erase its neighbours. */
final class ExitStore {
    private static final int LIMIT=64*1024-8*ExitCrash.LIMIT;
    final File dir;
    ExitHistory history=new ExitHistory();
    final Map<String,JSONObject> context=new HashMap<>();
    final Map<String,String> crashes=new HashMap<>();

    ExitStore(File dir) {this.dir=dir;}

    private AtomicFile file() {return new AtomicFile(new File(dir,"history"));}

    private static String read(FileInputStream in,int max) throws IOException {
        try (FileInputStream input=in) {
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] buf=new byte[2048];
            int n;
            while((n=input.read(buf))>0) {
                if (out.size()+n>max) throw new IOException();
                out.write(buf,0,n);
            }
            return out.toString("UTF-8");
        }
    }

    private void restore() throws JSONException,IOException {
        String[] lines=read(file().openRead(),LIMIT).split("\n",40);
        if (!"KTV1 main".equals(lines[0])) return;
        JSONArray starts=new JSONArray(),events=new JSONArray();
        for(int i=1;i<lines.length;i++) {
            String row=lines[i];
            if(row.length()>4700) continue;
            try {
                if (row.startsWith("S ")) starts.put(new JSONArray(row.substring(2)));
                else if (row.startsWith("E ")) events.put(new JSONArray(row.substring(2)));
                else if (row.startsWith("C ") && row.length()>19 && row.charAt(18)==' ') {
                    String sid=row.substring(2,18);
                    if(sid.matches("[0-9a-f]{16}")) context.put(sid,new JSONObject(row.substring(19)));
                }
            } catch(JSONException | RuntimeException | StackOverflowError ignored) { }
        }
        history=ExitHistory.parse(new JSONObject().put("v",1).put("proc","main")
                .put("starts",starts).put("events",events));
    }

    void open(ExitHistory.Start start) {
        try {restore();} catch (IOException | JSONException | RuntimeException ignored) { }
        List<ExitCrash> found=new ArrayList<>();
        File[] files=dir.listFiles((d,name)->name.matches("java-[0-9a-f]{16}") && !name.endsWith(start.sid));
        if (files!=null) for (File marker:files) {
            try {
                ExitCrash crash=ExitCrash.parse(read(new FileInputStream(marker),ExitCrash.LIMIT),
                        marker.getName().substring(5));
                if (crash!=null) found.add(crash);
            } catch (IOException | RuntimeException ignored) { }
        }
        found.sort(Comparator.comparingLong(c->c.start.wall));
        for (ExitCrash crash:found) {
            // A crash can beat the very first asynchronous commit.
            history.start(crash.start);
            crashes.put(crash.start.sid,crash.render());
        }
        history.start(start);
        Set<String> keep=history.sids();
        context.keySet().retainAll(keep);
        crashes.keySet().retainAll(keep);
        if (files!=null) for (File marker:files) {
            if (!crashes.containsKey(marker.getName().substring(5)) && marker.isFile()) marker.delete();
        }
    }

    boolean save() {
        AtomicFile target=file();
        FileOutputStream stream=null;
        try {
            JSONObject data=history.json();
            StringBuilder rows=new StringBuilder("KTV1 main\n");
            for (String key:new String[]{"starts","events"}) {
                JSONArray list=data.getJSONArray(key);
                for(int i=0;i<list.length();i++)
                    rows.append("starts".equals(key)?"S ":"E ").append(list.getJSONArray(i)).append('\n');
            }
            for (String sid:history.sids()) {
                JSONObject snapshot=context.get(sid);
                if(snapshot==null) continue;
                String value=snapshot.toString();
                if (value!=null && value.getBytes(StandardCharsets.UTF_8).length<=4400)
                    rows.append("C ").append(sid).append(' ').append(value).append('\n');
            }
            byte[] bytes=rows.toString().getBytes(StandardCharsets.UTF_8);
            if (bytes.length>LIMIT) return false;
            if(!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) return false;
            stream=target.startWrite();
            stream.write(bytes);
            target.finishWrite(stream);
            return true;
        } catch (IOException | JSONException | RuntimeException | StackOverflowError ignored) {
            if (stream!=null) {
                try {target.failWrite(stream);} catch (RuntimeException ignoredAgain) { }
            }
            return false;
        }
    }
}
