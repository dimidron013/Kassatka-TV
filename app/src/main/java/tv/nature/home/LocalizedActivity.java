package tv.nature.home;

import android.app.Activity;
import android.content.Context;

abstract class LocalizedActivity extends Activity {
    @Override protected void onPostResume() {
        super.onPostResume();
        if (this instanceof MainActivity || !getIntent().getBooleanExtra(SettingsPanel.FROM_SETTINGS,false)) return;
        android.view.View decor=getWindow().getDecorView();
        decor.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                decor.getViewTreeObserver().removeOnPreDrawListener(this);
                decor.postOnAnimation(()->{
                    if (!isFinishing() && !isDestroyed()) MainActivity.nestedWindowReady(getComponentName());
                });
                return true;
            }
        });
    }

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(UiLanguage.wrap(base));
    }
}
