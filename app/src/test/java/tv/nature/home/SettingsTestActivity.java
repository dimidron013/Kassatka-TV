package tv.nature.home;

import android.content.Intent;
import android.os.Bundle;
import android.widget.FrameLayout;

/** Isolate settings forms from Home's media, weather and package discovery in unit tests. */
public final class SettingsTestActivity extends LocalizedActivity {
    SettingsPanel panel;
    RuntimeException homePickerFailure;
    @Override public void startActivityForResult(Intent intent,int code) {
        if (homePickerFailure!=null && android.provider.Settings.ACTION_HOME_SETTINGS.equals(intent.getAction()))
            throw homePickerFailure;
        super.startActivityForResult(intent,code);
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        FrameLayout root=new FrameLayout(this);
        setContentView(root);
        panel=new SettingsPanel(this,action->finish());
        panel.show(root,false);
    }

    @Override public void onBackPressed() { panel.onBackPressed(); }
    @Override protected void onResume() { super.onResume(); panel.resume(); }
    @Override protected void onPause() { panel.pause(); super.onPause(); }
    @Override protected void onStop() { panel.stop(); super.onStop(); }
    @Override protected void onDestroy() { panel.dispose(); super.onDestroy(); }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results) {
        super.onRequestPermissionsResult(code,names,results);
        panel.onRequestPermissionsResult(code,names,results);
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        panel.onActivityResult(request,result,data);
    }
}
