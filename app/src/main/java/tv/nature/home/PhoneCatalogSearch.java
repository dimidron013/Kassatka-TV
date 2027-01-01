package tv.nature.home;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

/** Search is transient. An empty query restores the existing catalogue order and visibility. */
final class PhoneCatalogSearch extends LinearLayout {
    private final EditText field;
    private final TextView empty;
    private String query="";
    private Runnable onFilter;

    PhoneCatalogSearch(Context context) {
        super(context);
        setOrientation(VERTICAL);
        LinearLayout bar=new LinearLayout(context);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(SoftLight.plate(context,0xaa152b41,17));
        bar.setPaddingRelative(dp(15),0,0,0);
        addView(bar,-1,dp(48));
        ImageView glass=new ImageView(context);
        glass.setImageResource(R.drawable.setup_search);
        glass.setColorFilter(SoftLight.MINT);
        glass.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        bar.addView(glass,dp(21),dp(21));
        field=new EditText(context);
        field.setBackground(null);
        field.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        field.setPaddingRelative(dp(10),0,dp(4),0);
        field.setSingleLine();
        field.setTextSize(15);
        field.setTextColor(SoftLight.TEXT);
        field.setHintTextColor(SoftLight.SOFT);
        field.setHint(R.string.phone_catalog_search);
        field.setSaveEnabled(false);
        field.setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO);
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_EXTRACT_UI
                |EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        field.setOnEditorActionListener((v,action,event)->{
            if(action!=EditorInfo.IME_ACTION_SEARCH) return false;
            dismissKeyboard();
            return true;
        });
        bar.addView(field,new LayoutParams(0,-1,1));
        ImageView clear=new ImageView(context);
        clear.setImageResource(R.drawable.quick_close);
        clear.setColorFilter(SoftLight.TEXT);
        clear.setPadding(dp(13),dp(13),dp(13),dp(13));
        clear.setContentDescription(context.getString(R.string.iptv_clear_search));
        clear.setVisibility(GONE);
        clear.setOnClickListener(v->field.setText(""));
        bar.addView(clear,dp(48),dp(48));
        empty=new TextView(context);
        empty.setText(R.string.phone_catalog_empty);
        empty.setTextColor(SoftLight.TEXT);
        empty.setTextSize(16);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(0,dp(24),0,dp(6));
        empty.setVisibility(GONE);
        empty.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        addView(empty,-1,-2);
        field.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable s){
                clear.setVisibility(s.length()==0?GONE:VISIBLE);
                String next=normalize(s);
                if(next.equals(query)) return;
                query=next;
                if(onFilter!=null) onFilter.run();
            }
        });
    }

    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    void onFilter(Runnable action){onFilter=action;}
    private static String normalize(CharSequence text){
        return text.toString().trim().toLowerCase(Locale.ROOT).replace('ё','е');
    }

    boolean matches(View tile){
        return query.isEmpty() || normalize(tile.getContentDescription()).contains(query);
    }

    void showCount(int count){
        empty.setVisibility(count==0 && !query.isEmpty()?VISIBLE:GONE);
    }

    void dismissKeyboard(){
        if(!field.hasFocus()) return;
        InputMethodManager keyboard=getContext().getSystemService(InputMethodManager.class);
        if(keyboard!=null) keyboard.hideSoftInputFromWindow(field.getWindowToken(),0);
        field.clearFocus();
    }

    void reset(){
        dismissKeyboard();
        if(field.length()>0) field.setText("");
    }
}
