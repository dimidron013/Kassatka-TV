package tv.nature.home;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.tv.TvContract;
import android.media.tv.TvView;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** Public TV Input Framework HDMI chooser; no root or model-specific input IDs. */
public final class InputSourceActivity extends LocalizedActivity {
    private static int visibleCount;
    static boolean showing() { return visibleCount>0; }
    static final String EXTRA_INPUT_ID = "tv.nature.home.extra.INPUT_ID";
    private FrameLayout root;
    private LinearLayout card;
    private TvView tvView;
    private TextView status;
    private String selectedInput;
    private View lastButton;
    private LinearLayout rows;

    @Override protected void onStart() {
        super.onStart();
        visibleCount++;
        MainActivity.setInputSourcesVisible(true);
    }

    @Override protected void onStop() {
        visibleCount--;
        MainActivity.setInputSourcesVisible(showing());
        super.onStop();
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(22), dp(22), dp(22));
        card.setBackgroundResource(R.drawable.bg_glass_card);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(dp(500), -1,
                Gravity.START | Gravity.TOP);
        cp.leftMargin = dp(30);
        cp.topMargin = dp(24);
        cp.bottomMargin = dp(24);
        root.addView(card, cp);
        TextView title = label(UiLanguage.text(R.string.ui_inputs,"Входы"), 30);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.glass_menu_title_text));
        title.setTypeface(null, Typeface.BOLD);
        card.addView(title);
        status = label(UiLanguage.text(R.string.ui_tv_hdmi_inputs,"HDMI этого телевизора"), 14);
        status.setTextColor(0xFFD4E3F3);
        card.addView(status);
        ScrollView scroll = new ScrollView(this);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, 0, 1);
        sp.topMargin = dp(14);
        card.addView(scroll, sp);
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);
        TextView back=button(getString(R.string.ui_back), this::finish);
        back.setGravity(Gravity.CENTER);
        card.addView(back);
        setContentView(root);
        showPorts(HdmiInputs.list(this),getIntent().getStringExtra(EXTRA_INPUT_ID));
    }

    private void showPorts(List<HdmiInputs.Port> hdmi, String requestedInput) {
        rows.removeAllViews();
        if (hdmi.isEmpty()) {
            TextView missing = label(UiLanguage.text(R.string.ui_this_tv_does_not_share,"Телевизор не открыл список HDMI для приложений."), 17);
            rows.addView(missing);
            DiagnosticLog.add(this, "HDMI list empty");
        } else {
            DiagnosticLog.add(this, "HDMI ports visible: " + hdmi.size());
            for (HdmiInputs.Port input : hdmi) {
                TextView entry = button(input.display(this), () -> openInput(input));
                entry.setTag(input.id);
                rows.addView(entry);
            }
        }

        if (requestedInput != null) {
            for (HdmiInputs.Port input : hdmi) {
                if (requestedInput.equals(input.id)) {
                    openInput(input);
                    return;
                }
            }
            status.setText(UiLanguage.text(R.string.ui_input_unavailable_select_another,"Выбранный вход больше не доступен. Выберите другой."));
        }
        if (!hdmi.isEmpty()) rows.getChildAt(HdmiInputs.initial(this, hdmi)).requestFocus();
        else card.getChildAt(card.getChildCount()-1).requestFocus();
    }

    private final TvView.TvInputCallback videoEvents = new TvView.TvInputCallback() {
        @Override public void onVideoUnavailable(String id, int reason) {
            DiagnosticLog.add(InputSourceActivity.this,
                    "HDMI video unavailable, reason=" + reason);
            runOnUiThread(() -> {
                if (id == null || !id.equals(selectedInput)) return;
                status.setText(UiLanguage.text(R.string.ui_no_video_press_back_to,"Нет видео на входе. Назад — выбор входа."));
                if (card != null) card.setVisibility(View.VISIBLE);
            });
        }

        @Override public void onVideoAvailable(String id) {
            DiagnosticLog.add(InputSourceActivity.this, "HDMI video available");
            runOnUiThread(() -> {
                if (id == null || !id.equals(selectedInput) || isDestroyed()) return;
                HdmiInputs.videoReady(InputSourceActivity.this, selectedInput, id);
                card.setVisibility(View.GONE);
            });
        }

        @Override public void onConnectionFailed(String id) {
            DiagnosticLog.add(InputSourceActivity.this, "HDMI connection failed");
            runOnUiThread(() -> {
                if (id == null || !id.equals(selectedInput)) return;
                selectedInput = null;
                status.setText(UiLanguage.text(R.string.ui_cannot_open_this_input_on,"Не удалось открыть вход на этом ТВ"));
                card.setVisibility(View.VISIBLE);
                showPorts(HdmiInputs.list(InputSourceActivity.this),null);
            });
        }

        @Override public void onDisconnected(String id) { onConnectionFailed(id); }
    };

    private void openInput(HdmiInputs.Port input) {
        lastButton = card.findViewWithTag(input.id);
        if (lastButton != null) lastButton.requestFocus();
        DiagnosticLog.add(this, "HDMI selected");
        selectedInput = input.id;
        try {
            if (tvView == null) {
                tvView = new TvView(this);
                tvView.setCallback(videoEvents);
                root.addView(tvView, 0, new FrameLayout.LayoutParams(-1, -1));
            }
            tvView.tune(selectedInput, TvContract.buildChannelUriForPassthroughInput(selectedInput));
            status.setText(UiLanguage.text(R.string.ui_opening_input,"Открываем вход…"));
        } catch (RuntimeException error) {
            DiagnosticLog.add(this, "HDMI tune failed: " + error.getClass().getSimpleName());
            selectedInput = null;
            status.setText(UiLanguage.text(R.string.ui_launcher_cannot_use_this_input,"Этот вход недоступен для лаунчера"));
            card.setVisibility(View.VISIBLE);
        }
    }

    @Override public void onBackPressed() {
        if (card.getVisibility() == View.GONE) {
            selectedInput = null;
            if (tvView != null) tvView.reset();
            card.setVisibility(View.VISIBLE);
            status.setText(UiLanguage.text(R.string.ui_tv_hdmi_inputs,"HDMI этого телевизора"));
            if (lastButton != null) lastButton.requestFocus();
        } else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        selectedInput = null;
        if (tvView != null) tvView.reset();
        super.onDestroy();
    }

    private TextView button(String title, Runnable action) {
        TextView row = label(title, 15);
        row.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.glass_menu_row_text));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setSingleLine(true);
        row.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        row.setPadding(dp(16), 0, dp(16), 0);
        row.setFocusable(true);
        row.setClickable(true);
        row.setBackgroundResource(R.drawable.timer_overlay_idle);
        row.setOnFocusChangeListener((v, focused) -> row.setBackgroundResource(focused
                ? R.drawable.timer_overlay_focus : R.drawable.timer_overlay_idle));
        row.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,
                getResources().getDimensionPixelSize(R.dimen.glass_menu_row_height));
        p.bottomMargin = getResources().getDimensionPixelSize(R.dimen.glass_menu_row_gap);
        row.setLayoutParams(p);
        return row;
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
