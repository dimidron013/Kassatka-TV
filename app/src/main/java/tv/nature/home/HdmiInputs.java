package tv.nature.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.text.TextUtils;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class HdmiInputs {
    static final String HIGHLIGHT = "hdmi_highlight";
    static final String ALIAS = "hdmi_name.";
    private static final String LAST = "hdmi_last_video";

    static final class Port {
        final String id, label;
        final boolean disconnected;

        Port(String id, String label, boolean disconnected) {
            this.id = id;
            this.label = label;
            this.disconnected = disconnected;
        }

        String display(Context context) {
            return prefs(context).getString(ALIAS + id, label)
                    + (disconnected ? (" " + UiLanguage.text(R.string.ui_no_signal,"· нет сигнала")) : "");
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("MainActivity", Context.MODE_PRIVATE);
    }

    static List<Port> list(Context context) {
        List<Port> ports = new ArrayList<>();
        try {
            TvInputManager manager = context.getSystemService(TvInputManager.class);
            if (manager == null) return ports;
            for (TvInputInfo input : manager.getTvInputList()) {
                if (input.getType() != TvInputInfo.TYPE_HDMI) continue;
                try {
                    CharSequence label = input.loadLabel(context);
                    ports.add(new Port(input.getId(), TextUtils.isEmpty(label) ? "HDMI" : label.toString(),
                            manager.getInputState(input.getId()) == TvInputManager.INPUT_STATE_DISCONNECTED));
                } catch (RuntimeException removed) {
                    DiagnosticLog.add(context, "HDMI port unavailable");
                }
            }
        } catch (RuntimeException denied) {
            DiagnosticLog.add(context, "HDMI list unavailable");
        }
        ports.sort(Comparator.comparing(p -> p.label));
        return ports;
    }

    static int initial(Context context, List<Port> ports) {
        SharedPreferences settings = prefs(context);
        if (!settings.getBoolean(HIGHLIGHT, false)) return 0;
        String id = settings.getString(LAST, null);
        for (int i = 0; i < ports.size(); i++)
            if (ports.get(i).id.equals(id)) return i;
        return 0;
    }

    static void videoReady(Context context, String pending, String actual) {
        if (actual != null && actual.equals(pending))
            prefs(context).edit().putString(LAST, actual).apply();
    }
}
