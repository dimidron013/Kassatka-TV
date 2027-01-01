package tv.nature.home;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Never persist a raw system trace. It may also describe unrelated threads or processes. */
final class AnrTrace {
    static final int FRAMES=6;
    private AnrTrace() {}

    static List<String> read(InputStream stream,String process,int pid) throws IOException {
        if (stream==null) return Collections.emptyList();
        List<String> frames=new ArrayList<>(FRAMES);
        try (BufferedReader input=new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8))) {
            boolean main=false;
            StringBuilder buffer=new StringBuilder(240);
            for (int i=0;i<65536;i++) {
                int ch=input.read();
                if (ch>=0 && ch!='\n') {
                    if (buffer.length()<=256) buffer.append((char)ch);
                    continue;
                }
                String line=buffer.toString().trim();
                boolean cut=buffer.length()>256;
                buffer.setLength(0);
                if (line.startsWith("----- end")) break;
                if (line.startsWith("----- pid ") && (main || !line.startsWith("----- pid "+pid+" "))) break;
                if (line.startsWith("Cmd line:") && !line.equals("Cmd line: "+process)) break;
                if (line.startsWith("\"")) {
                    if (main) break;
                    main=line.startsWith("\"main\" ");
                } else if (main && !cut && line.startsWith("at ")) {
                    String frame=line.substring(3);
                    if (ExitCrash.safeFrame(frame)) frames.add(frame);
                    if (frames.size()==FRAMES) break;
                }
                if (ch<0) break;
            }
        }
        return frames;
    }

    static List<String> safe(List<String> lines) {
        if (lines.isEmpty()) return Collections.emptyList();
        List<String> result=new ArrayList<>(FRAMES);
        for (String line:lines) {
            if (ExitCrash.safeFrame(line)) result.add(line);
            if (result.size()==FRAMES) break;
        }
        return Collections.unmodifiableList(result);
    }
}
