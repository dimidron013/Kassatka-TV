package tv.nature.home;

import android.app.Activity;
import android.graphics.Color;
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
    private FrameLayout menu;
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
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(dp(500), -1,
                Gravity.START | Gravity.TOP);
        cp.leftMargin = dp(30);
        cp.topMargin = dp(24);
        cp.bottomMargin = dp(24);
        menu = new FrameLayout(this);
        root.addView(menu,-1,-1);
        SoftLight.menu(menu,card,cp);
        TextView title = label(UiLanguage.text(R.string.ui_inputs,"Входы"), 30);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.glass_menu_title_text));
        SoftLight.type(title,700);
        ServiceUi.icon(title,R.drawable.quick_hdmi,SoftLight.MINT,28);
        card.addView(title);
        status = label(UiLanguage.text(R.string.ui_tv_hdmi_inputs,"HDMI этого телевизора"), 14);
        status.setTextColor(SoftLight.SOFT);
        card.addView(status);
        ScrollView scroll = new EdgeScrollView(this);
        SoftLight.scrollGap(scroll);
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

    private void showMenu(boolean visible) {
        int visibility = visible ? View.VISIBLE : View.GONE;
        card.setVisibility(visibility);
        menu.setVisibility(visibility);
    }

    private void showPorts(List<HdmiInputs.Port> hdmi, String requestedInput) {
        rows.removeAllViews();
        if (hdmi.isEmpty()) {
            TextView missing = label(UiLanguage.text(R.string.ui_this_tv_does_not_share,"Телевизор не открыл список HDMI для приложений."), 17);
            ServiceUi.note(missing,R.drawable.service_warning,SoftLight.GOLD);
            rows.addView(missing);
            DiagnosticLog.add(this, "HDMI list empty");
        } else {
            DiagnosticLog.add(this, "HDMI ports visible: " + hdmi.size());
            for (HdmiInputs.Port input : hdmi) {
                TextView entry = button(input.display(this), () -> openInput(input));
                SoftLight.leading(entry,R.drawable.quick_hdmi);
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
                boolean wasHidden = menu.getVisibility() == View.GONE;
                showMenu(true);
                if (wasHidden && lastButton != null) lastButton.requestFocus();
            });
        }

        @Override public void onVideoAvailable(String id) {
            DiagnosticLog.add(InputSourceActivity.this, "HDMI video available");
            runOnUiThread(() -> {
                if (id == null || !id.equals(selectedInput) || isDestroyed()) return;
                HdmiInputs.videoReady(InputSourceActivity.this, selectedInput, id);
                showMenu(false);
            });
        }

        @Override public void onConnectionFailed(String id) {
            DiagnosticLog.add(InputSourceActivity.this, "HDMI connection failed");
            runOnUiThread(() -> {
                if (id == null || !id.equals(selectedInput)) return;
                selectedInput = null;
                status.setText(UiLanguage.text(R.string.ui_cannot_open_this_input_on,"Не удалось открыть вход на этом ТВ"));
                showMenu(true);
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
            showMenu(true);
        }
    }

    @Override public void onBackPressed() {
        if (menu.getVisibility() == View.GONE) {
            selectedInput = null;
            if (tvView != null) tvView.reset();
            showMenu(true);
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
        row.setMinHeight(getResources().getDimensionPixelSize(R.dimen.glass_menu_row_height));
        row.setPadding(dp(16), 0, dp(16), 0);
        row.setFocusable(true);
        row.setClickable(true);
        SoftLight.action(row);
        row.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,-2);
        p.bottomMargin = getResources().getDimensionPixelSize(R.dimen.glass_menu_row_gap);
        row.setLayoutParams(p);
        return row;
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
