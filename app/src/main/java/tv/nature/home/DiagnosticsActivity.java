package tv.nature.home;

import android.content.Context;
import android.view.KeyEvent;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.lang.ref.WeakReference;
import java.util.concurrent.Executor;

public final class DiagnosticsActivity extends LocalizedActivity implements DiagnosticUploader.Observer {
    private static final String MAILBOX = "log_tv@kassatka.online";
    // Reserve part of the two-second preparation window for local filtering.
    private static final int HISTORY_WAIT_MS=1800;
    private static final Executor READER=IdleWorkers.pool(1);
    private static final Handler UI=new Handler(Looper.getMainLooper());

    private DiagnosticUploader uploader;
    private int generation;
    private long waitUntil;
    private boolean volumeFinished;
    private final Runnable prepare=this::prepareReport;
    private TextView status, primary, secondary, back, volume, body, serviceState;
    private ScrollView scroll;
    private LinearLayout decision,tools;
    private TextView prompt;
    private boolean compact;
    private VolumeProbe probe;
    private final Runnable tick=new Runnable() {
        @Override public void run() {
            if (probe==null) return;
            if (probe.remaining()==0) { stopProbe(true); return; }
            probe.sample();
            status.setText(probe.live());
            status.postDelayed(this,150);
        }
    };
    private boolean confirming;
    private final Runnable refresh=this::changed;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        compact=getResources().getConfiguration().screenHeightDp<480;
        int inset=dp(compact?10:22);
        card.setPadding(dp(22), inset, dp(22), inset);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(dp(680), -1,
                Gravity.START | Gravity.TOP);
        cp.leftMargin = dp(30);
        cp.topMargin = cp.bottomMargin = dp(compact?10:24);
        SoftLight.menu(root,card,cp);
        TextView title = label(UiLanguage.text(R.string.ui_diagnostic_log,"Журнал диагностики"), 30);
        if (compact) title.setTextSize(24);
        else title.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.glass_menu_title_text));
        SoftLight.type(title,700);
        ServiceUi.icon(title,R.drawable.service_log,SoftLight.MINT,28);
        card.addView(title);
        Object retained=getLastNonConfigurationInstance();
        uploader=retained instanceof DiagnosticUploader?(DiagnosticUploader)retained:DiagnosticUploader.active();
        serviceState=label("",14);
        serviceState.setTextColor(SoftLight.SOFT);
        serviceState.setPadding(0,dp(compact?4:8),0,0);
        card.addView(serviceState);
        scroll=new ScrollView(this);
        scroll.setFocusable(true);
        scroll.setBackgroundResource(R.drawable.soft_field);
        scroll.setDefaultFocusHighlightEnabled(false);
        SoftLight.scrollGap(scroll);
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,0,1);
        sp.topMargin=dp(compact?6:10);
        card.addView(scroll,sp);
        body=label("",14);
        body.setPadding(dp(13),dp(compact?6:10),dp(13),dp(compact?6:10));
        scroll.addView(body);
        decision=new LinearLayout(this);
        decision.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams area=new LinearLayout.LayoutParams(-1,-2);
        area.topMargin=dp(compact?4:8);
        card.addView(decision,area);
        prompt=label(getString(R.string.ui_send_log),18);
        SoftLight.type(prompt,700);
        ServiceUi.icon(prompt,R.drawable.soft_backup,SoftLight.MINT,21);
        decision.addView(prompt);
        status=label("",14);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setPadding(0,dp(6),0,0);
        status.setGravity(Gravity.CENTER_VERTICAL);
        decision.addView(status);
        LinearLayout actions = new LinearLayout(this);
        primary=button(UiLanguage.text(R.string.ui_send_log,"Отправить журнал"),this::primaryAction);
        secondary=button(UiLanguage.text(R.string.ui_share,"Поделиться…"),this::secondaryAction);
        volume=button(UiLanguage.text(R.string.ui_test_volume,"Проверить громкость"),this::toggleProbe);
        back=button(UiLanguage.text(R.string.ui_back,"Назад"),this::onBackPressed);
        back.setGravity(Gravity.CENTER);
        SoftLight.leading(volume,R.drawable.timer_speaker);
        tools=new LinearLayout(this);
        for (TextView button:new TextView[]{primary,secondary,volume,back}) {
            LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)button.getLayoutParams();
            p.width=0;
            p.weight=1;
            if (compact) p.topMargin=dp(4);
            if (button==primary || button==volume) p.rightMargin=dp(8);
            (button==primary || button==secondary?actions:tools).addView(button);
        }
        decision.addView(actions);
        presentDecision();
        card.addView(tools);
        setContentView(root);
        if (uploader!=null) displayReport();
        else changed();
    }

    private void presentDecision() {
        prompt.setVisibility(confirming?View.VISIBLE:View.GONE);
        tools.setVisibility(confirming?View.GONE:View.VISIBLE);
        decision.setBackground(confirming?SoftLight.plate(this,0xfa14283d,14):null);
        int inset=confirming?dp(compact?8:14):0;
        decision.setPadding(inset,inset,inset,inset);
        status.setMinLines(confirming || compact?1:2);
        status.setTextColor(confirming?SoftLight.TEXT:SoftLight.SOFT);
        SoftLight.leading(primary,confirming?R.drawable.quick_close:R.drawable.service_send);
        ServiceUi.icon(secondary,confirming?R.drawable.service_send:R.drawable.service_share,
                confirming?SoftLight.MINT:SoftLight.SOFT,21);
        secondary.setTextColor(SoftLight.colors(confirming?SoftLight.MINT:SoftLight.TEXT,
                SoftLight.INK,SoftLight.FOCUS));
    }

    private void toggleProbe() {
        if (probe!=null) { stopProbe(true); return; }
        if (uploader==null || confirming || uploader.sending) return;
        status.removeCallbacks(refresh);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);
        probe=new VolumeProbe(this);
        volume.setText(UiLanguage.text(R.string.ui_finish_test,"Завершить проверку"));
        primary.setEnabled(false);
        secondary.setEnabled(false);
        primary.setFocusable(false);
        secondary.setFocusable(false);
        focus(volume);
        tick.run();
    }

    private void stopProbe(boolean display) {
        if (probe==null) return;
        status.removeCallbacks(tick);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        for (String line:probe.finish()) DiagnosticLog.add(this,line);
        probe=null;
        volume.setText(UiLanguage.text(R.string.ui_test_volume,"Проверить громкость"));
        uploader.detach(this);
        uploader=null;
        volumeFinished=display;
        waitUntil=0;
        if (display) prepareReport();
    }

    private void prepareReport() {
        if (isFinishing() || isDestroyed() || uploader!=null) return;
        uploader=DiagnosticUploader.active();
        if (uploader!=null) { displayReport(); return; }
        if (!ExitJournal.installed()) {
            uploader=DiagnosticUploader.open(this);
            displayReport();
            return;
        }
        long now=SystemClock.uptimeMillis();
        if (waitUntil==0) {
            waitUntil=now+HISTORY_WAIT_MS;
            changed();
            focus(back);
        }
        if (now<waitUntil && ExitJournal.pending()) {
            UI.postDelayed(prepare,Math.min(100,waitUntil-now));
            return;
        }
        readReport(getApplicationContext(),new WeakReference<>(this),++generation);
    }

    // Keep file I/O off the UI thread. A stopped screen cannot receive a late snapshot.
    private static void readReport(Context app,WeakReference<DiagnosticsActivity> screen,int request) {
        READER.execute(()->{
            DiagnosticUploader snapshot=DiagnosticUploader.capture(app);
            UI.post(()->{
                DiagnosticsActivity target=screen.get();
                if (target==null || target.generation!=request || target.isFinishing()
                        || target.isDestroyed() || target.uploader!=null) return;
                DiagnosticUploader active=DiagnosticUploader.active();
                target.uploader=active==null?snapshot:active;
                target.displayReport();
            });
        });
    }

    private void displayReport() {
        uploader.attach(this);
        serviceState.setText(uploader.report.header);
        boolean empty=uploader.report.log.isEmpty();
        if (empty) SoftLight.type(body,500);
        else body.setTypeface(android.graphics.Typeface.MONOSPACE);
        body.setTextSize(empty?14:13);
        body.setTextColor(empty?Color.WHITE:0xffdeedf7);
        body.setLineSpacing(empty?0:dp(3),1f);
        body.setText(empty?getString(R.string.ui_no_log_entries_yet):uploader.report.log);
        scroll.scrollTo(0,0);
        changed();
        if (volumeFinished && !uploader.sending) {
            status.setText(UiLanguage.text(R.string.ui_test_completed_result_added_to,"Проверка завершена. Результат добавлен в журнал."));
            focus(volume);
            scroll.post(()->scroll.scrollTo(0,body.getHeight()));
        } else focus(primary.isEnabled()?primary:volume.isEnabled()?volume:back);
        volumeFinished=false;
    }

    private void focus(TextView view) {
        view.setFocusableInTouchMode(true);
        view.requestFocus();
    }

    @Override public Object onRetainNonConfigurationInstance() { return uploader; }

    @Override protected void onStart() {
        super.onStart();
        if (uploader==null) { prepareReport(); return; }
        uploader.attach(this);
        changed();
    }

    @Override protected void onStop() {
        stopProbe(false);
        generation++;
        UI.removeCallbacks(prepare);
        status.removeCallbacks(refresh);
        if (uploader!=null) uploader.detach(this);
        confirming=false;
        super.onStop();
    }

    @Override public void changed() {
        status.removeCallbacks(refresh);
        if (probe!=null) return;
        if (confirming!=(prompt.getVisibility()==View.VISIBLE)) presentDecision();
        if (uploader==null) {
            status.setText(R.string.diagnostics_preparing);
            for (TextView button:new TextView[]{primary,secondary,volume}) {
                button.setEnabled(false);
                button.setFocusable(false);
                button.setAlpha(0.5f);
            }
            return;
        }
        volume.setAlpha(1f);
        volume.setEnabled(!confirming && !uploader.sending);
        volume.setFocusable(volume.isEnabled());
        DiagnosticReport report=uploader.report;
        DiagnosticUploader.Result result=uploader.result;
        long wait=uploader.waitSeconds();
        boolean canSend=report.sendable() && !uploader.sending && wait==0 && (result==null || result.retry);
        primary.setEnabled(canSend);
        primary.setFocusable(canSend);
        secondary.setEnabled(report.sendable() && !uploader.sending);
        secondary.setFocusable(secondary.isEnabled());
        primary.setText(confirming?UiLanguage.text(R.string.ui_cancel,"Отмена"):result!=null && result.retry?UiLanguage.text(R.string.ui_retry,"Повторить отправку"):UiLanguage.text(R.string.ui_send_log,"Отправить журнал"));
        secondary.setText(confirming?UiLanguage.text(R.string.ui_send,"Отправить"):UiLanguage.text(R.string.ui_share,"Поделиться…"));
        primary.setAlpha(canSend?1f:0.5f);
        secondary.setAlpha(secondary.isEnabled()?1f:0.5f);
        if (!report.sendable()) status.setText(report.log.isEmpty()?UiLanguage.text(R.string.ui_nothing_to_send,"Нет событий для отправки"):UiLanguage.text(R.string.ui_log_too_large,"Журнал слишком большой"));
        else if (uploader.sending) {
            status.setText(UiLanguage.text(R.string.ui_sending_log_leaving_this_screen,"Отправляем журнал… Выход с экрана не отменит передачу."));
            focus(back);
        } else if (confirming) {
            status.setText(getString(R.string.ui_send_this_log_to, MAILBOX,
                    getString(R.string.ui_bytes, report.body.length), getString(R.string.ui_email_retained_for_10_days)));
            focus(primary);
        } else if (result!=null) {
            status.setText(wait>0 ? getString(R.string.ui_retry_in, result.text, wait, getString(R.string.ui_s)) : result.text);
            if (wait>0) status.postDelayed(refresh,1000);
        } else status.setText(getString(R.string.ui_recipient, MAILBOX, getString(R.string.ui_bytes, report.body.length)));
    }

    private void primaryAction() {
        if (!primary.isEnabled()) return;
        confirming=!confirming;
        if (confirming) TvMotion.pop(decision);
        else TvMotion.slide(status,true);
        changed();
        focus(primary);
    }

    private void secondaryAction() {
        if (!secondary.isEnabled()) return;
        if (confirming) {
            confirming=false;
            uploader.send();
            return;
        }
        DiagnosticReport report=uploader.report;
        Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT,(UiLanguage.text(R.string.ui_kassatka_tv,"Кассатка-ТВ") + " ")+BuildConfig.VERSION_NAME+(" " + UiLanguage.text(R.string.ui_diagnostic_log_41,"· журнал диагностики")))
                .putExtra(Intent.EXTRA_TEXT,report.header+"\n\n"+report.log);
        try {
            startActivity(Intent.createChooser(send,UiLanguage.text(R.string.ui_share_log,"Поделиться журналом")));
        } catch (android.content.ActivityNotFoundException | SecurityException error) {
            Toast.makeText(this,UiLanguage.text(R.string.ui_no_sharing_app_on_this,"На ТВ нет приложения для отправки"),Toast.LENGTH_LONG).show();
        }
    }

    @Override public void onBackPressed() {
        if (probe!=null) stopProbe(true);
        else if (confirming) {
            confirming=false;
            TvMotion.slide(status,true);
            changed();
            focus(primary);
        } else finish();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        VolumeProbe.observe(event,false);
        int key=event.getKeyCode();
        if (event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()>0
                && (key==KeyEvent.KEYCODE_DPAD_CENTER || key==KeyEvent.KEYCODE_ENTER
                || key==KeyEvent.KEYCODE_NUMPAD_ENTER || key==KeyEvent.KEYCODE_BUTTON_A)) return true;
        return super.dispatchKeyEvent(event);
    }

    private TextView button(String title, Runnable action) {
        TextView view = label(title, 15);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.glass_menu_row_text));
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setPadding(dp(16), 0, dp(16), 0);
        view.setFocusable(true);
        view.setOnClickListener(v -> action.run());
        SoftLight.action(view);
        view.setMinHeight(getResources().getDimensionPixelSize(R.dimen.glass_menu_row_height));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,-2);
        p.topMargin = getResources().getDimensionPixelSize(R.dimen.glass_menu_row_gap);
        view.setLayoutParams(p);
        return view;
    }

    private TextView label(String value, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(Color.WHITE);
        SoftLight.type(view,500);
        return view;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
