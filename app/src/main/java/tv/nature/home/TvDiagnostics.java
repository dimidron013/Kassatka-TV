package tv.nature.home;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Debug;
import android.os.StatFs;
import android.view.Display;
import java.util.Locale;

/** Local snapshot only. No probes to external services or device identifiers. */
final class TvDiagnostics {
    private TvDiagnostics() {}

    static String model() {
        return DiagnosticReport.device(Build.MANUFACTURER,24)+" "
                +DiagnosticReport.device(Build.MODEL,40)+" · Android "+Build.VERSION.RELEASE;
    }

    static String display(Display display) {
        try {
            Display.Mode mode=display.getMode();
            return String.format(Locale.getDefault(),UiLanguage.text(R.string.ui_d_d_1f_hz,"%d × %d · %.1f Гц"),
                    mode.getPhysicalWidth(),mode.getPhysicalHeight(),mode.getRefreshRate());
        } catch (RuntimeException unavailable) { return UiLanguage.text(R.string.ui_no_data,"Нет данных"); }
    }

    static String network(Context app) {
        try {
            ConnectivityManager cm=app.getSystemService(ConnectivityManager.class);
            NetworkCapabilities n=cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (n==null) return UiLanguage.text(R.string.ui_offline,"Нет подключения");
            String type=n.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)?"Ethernet":
                    n.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)?"Wi-Fi":
                    n.hasTransport(NetworkCapabilities.TRANSPORT_VPN)?"VPN":UiLanguage.text(R.string.ui_network,"Сеть");
            return type+(n.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    ?(" " + UiLanguage.text(R.string.ui_online,"· есть интернет")):(" " + UiLanguage.text(R.string.ui_internet_unverified,"· интернет не подтверждён")));
        } catch (RuntimeException unavailable) { return UiLanguage.text(R.string.ui_no_data,"Нет данных"); }
    }

    static String memory() {
        try {
            Debug.MemoryInfo info=new Debug.MemoryInfo();
            Debug.getMemoryInfo(info);
            int kb=info.getTotalPss();
            if (kb>0) return String.format(Locale.getDefault(),UiLanguage.text(R.string.ui_1f_mib_pss,"%.1f МиБ (PSS)"),kb/1024d);
        } catch (RuntimeException unavailable) { }
        return UiLanguage.text(R.string.ui_no_data,"Нет данных");
    }

    static String space(Context app) {
        try {
            StatFs fs=new StatFs(app.getDataDir().getAbsolutePath());
            return android.text.format.Formatter.formatFileSize(app,fs.getAvailableBytes());
        } catch (RuntimeException unavailable) { return UiLanguage.text(R.string.ui_no_data,"Нет данных"); }
    }
}
