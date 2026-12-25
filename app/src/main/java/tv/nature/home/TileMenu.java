package tv.nature.home;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The caller owns focus restoration and commits, including cancellation of a move. */
final class TileMenu extends FrameLayout {
    interface Actions {
        void pin();
        void move();
        void visibility();
        void close();
    }

    private final LinearLayout card;
    private final Actions actions;
    TileMenu(Context context, String name, int index, int count, boolean hidden, Actions actions) {
        super(context);
        this.actions=actions;
        setBackgroundColor(0x66040D18);
        setClickable(true);
        setFocusable(false);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        card=new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_glass_card);
        card.setPadding(dp(20),dp(20),dp(20),dp(12));
        LayoutParams position=new LayoutParams(dp(378),-2,Gravity.CENTER);
        position.bottomMargin=dp(100);
        addView(card,position);
        TextView title = new TextView(context);
        title.setText(name);
        title.setTextSize(20);
        title.setTypeface(null,Typeface.BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextColor(Color.WHITE);
        title.setPadding(dp(5),0,dp(5),dp(14));
        card.addView(title);
        item(index < 0 ? UiLanguage.text(R.string.ui_pin_to_home,"На главную") : UiLanguage.text(R.string.ui_unpin_from_home,"Убрать с главной"), actions::pin);
        if (index >= 0 && count > 1) item(UiLanguage.text(R.string.ui_move,"Переместить"),actions::move);
        item(hidden ? UiLanguage.text(R.string.ui_show_in_catalog,"Показать в каталоге") : UiLanguage.text(R.string.ui_hide_from_catalog,"Скрыть из каталога"),actions::visibility);
        item(UiLanguage.text(R.string.ui_cancel,"Отмена"),actions::close);
    }

    void back() { actions.close(); }

    private TextView item(String name, Runnable action) {
        TextView row=new TextView(getContext());
        row.setText(name);
        row.setTextSize(15);
        row.setTextColor(Color.WHITE);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16),0,dp(16),0);
        row.setFocusable(true);
        row.setBackgroundResource(R.drawable.selector_timer_item);
        row.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(46));
        lp.bottomMargin=dp(8);
        card.addView(row,lp);
        return row;
    }

    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
}
