package tv.nature.home;

import android.app.Activity;
import android.view.KeyEvent;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public final class DiagnosticsActivity extends LocalizedActivity implements DiagnosticUploader.Observer {
    private static final String MAILBOX = "log_tv@kassatka.online";

    private DiagnosticUploader uploader;
    private TextView status, primary, secondary, back, volume, body, serviceState;
    private ScrollView scroll;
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
        card.setPadding(dp(22), dp(22), dp(22), dp(22));
        card.setBackgroundResource(R.drawable.bg_glass_card);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(dp(680), -1,
                Gravity.START | Gravity.TOP);
        cp.leftMargin = dp(30);
        cp.topMargin = dp(24);
        cp.bottomMargin = dp(24);
        root.addView(card, cp);
        TextView title = label(UiLanguage.text(R.string.ui_diagnostic_log,"Журнал диагностики"), 30);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.glass_menu_title_text));
        title.setTypeface(null, Typeface.BOLD);
        card.addView(title);
        Object retained=getLastNonConfigurationInstance();
        uploader=retained instanceof DiagnosticUploader?(DiagnosticUploader)retained:DiagnosticUploader.open(this);
        DiagnosticReport report=uploader.report;
        serviceState=label(report.header,14);
        serviceState.setTextColor(0xFFD4E3F3);
        serviceState.setPadding(0,dp(8),0,0);
        card.addView(serviceState);
        scroll=new ScrollView(this);
        scroll.setFocusable(true);
        scroll.setBackgroundResource(R.drawable.selector_timer_item);
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,0,1);
        sp.topMargin=dp(10);
        card.addView(scroll,sp);
        body=label(report.log.isEmpty()?UiLanguage.text(R.string.ui_no_log_entries_yet,"Журнал пока пуст"):report.log,14);
        body.setPadding(dp(13),dp(10),dp(13),dp(10));
        scroll.addView(body);
        status=label("",14);
        status.setTextColor(0xFFBFE4FF);
        status.setPadding(0,dp(6),0,0);
        status.setLines(2);
        status.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(status);
        LinearLayout actions = new LinearLayout(this);
        primary=button(UiLanguage.text(R.string.ui_send_log,"Отправить журнал"),this::primaryAction);
        secondary=button(UiLanguage.text(R.string.ui_share,"Поделиться…"),this::secondaryAction);
        volume=button(UiLanguage.text(R.string.ui_test_volume,"Проверить громкость"),this::toggleProbe);
        back=button(UiLanguage.text(R.string.ui_back,"Назад"),this::onBackPressed);
        back.setGravity(Gravity.CENTER);
        LinearLayout tools=new LinearLayout(this);
        for (TextView button:new TextView[]{primary,secondary,volume,back}) {
            LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)button.getLayoutParams();
            p.width=0;
            p.weight=1;
            if (button==primary || button==volume) p.rightMargin=dp(8);
            (button==primary || button==secondary?actions:tools).addView(button);
        }
        card.addView(actions);
        card.addView(tools);
        setContentView(root);
        changed();
        focus(primary.isEnabled()?primary:volume.isEnabled()?volume:back);
    }

    private void toggleProbe() {
        if (probe!=null) { stopProbe(true); return; }
        if (confirming || uploader.sending) return;
        status.removeCallbacks(refresh);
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
        for (String line:probe.finish()) DiagnosticLog.add(this,line);
        probe=null;
        volume.setText(UiLanguage.text(R.string.ui_test_volume,"Проверить громкость"));
        uploader.detach(this);
        uploader=DiagnosticUploader.open(this);
        uploader.attach(this);
        serviceState.setText(uploader.report.header);
        body.setText(uploader.report.log);
        changed();
        if (display) {
            status.setText(UiLanguage.text(R.string.ui_test_completed_result_added_to,"Проверка завершена. Результат добавлен в журнал."));
            focus(volume);
            scroll.post(()->scroll.scrollTo(0,body.getHeight()));
        }
    }

    private void focus(TextView view) {
        view.setFocusableInTouchMode(true);
        view.requestFocus();
    }

    @Override public Object onRetainNonConfigurationInstance() { return uploader; }

    @Override protected void onStart() {
        super.onStart();
        uploader.attach(this);
        changed();
    }

    @Override protected void onStop() {
        stopProbe(false);
        status.removeCallbacks(refresh);
        uploader.detach(this);
        confirming=false;
        super.onStop();
    }

    @Override public void changed() {
        status.removeCallbacks(refresh);
        if (probe!=null) return;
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
            status.setText((UiLanguage.text(R.string.ui_send_this_log_to,"Отправить этот журнал на") + " ")+MAILBOX+"?  ·  "+report.body.length+(" " + UiLanguage.text(R.string.ui_bytes,"байт") + "\n")
                    +UiLanguage.text(R.string.ui_email_retained_for_10_days,"Письмо хранится 10 дней."));
            focus(primary);
        } else if (result!=null) {
            status.setText(result.text+(wait>0?("\n" + UiLanguage.text(R.string.ui_retry_in,"Повтор через") + " ")+wait+(" " + UiLanguage.text(R.string.ui_s,"с")):""));
            if (wait>0) status.postDelayed(refresh,1000);
        } else status.setText((UiLanguage.text(R.string.ui_recipient,"Получатель —") + " ")+MAILBOX+"  ·  "+report.body.length+(" " + UiLanguage.text(R.string.ui_bytes,"байт")));
    }

    private void primaryAction() {
        if (!primary.isEnabled()) return;
        confirming=!confirming;
        if (confirming) TvMotion.pop(status);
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
        view.setBackgroundResource(R.drawable.timer_overlay_idle);
        view.setOnFocusChangeListener((v, focus) -> view.setBackgroundResource(focus
                ? R.drawable.timer_overlay_focus : R.drawable.timer_overlay_idle));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,
                getResources().getDimensionPixelSize(R.dimen.glass_menu_row_height));
        p.topMargin = getResources().getDimensionPixelSize(R.dimen.glass_menu_row_gap);
        view.setLayoutParams(p);
        return view;
    }

    private TextView label(String value, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(Color.WHITE);
        return view;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
