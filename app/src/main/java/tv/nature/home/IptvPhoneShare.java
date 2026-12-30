package tv.nature.home;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.net.URI;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** TV owns confirmation. A phone cannot supply an address or replace an existing source. */
final class IptvPhoneShare implements IptvPhoneEndpoint.Listener,AutoCloseable {
    interface Host {
        void add(String publicId,BooleanSupplier cancelled,Consumer<Boolean> committed);
        void closed();
    }
    interface Encoder {Bitmap bitmap(String value,int side) throws WriterException;}

    private final Activity activity;
    private final FrameLayout root;
    private final Host host;
    private final Encoder encoder;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Runnable tick=this::count;
    private final int unit;
    private final View origin;
    private final FrameLayout shade;
    private final TextView hint,time,add,cancel;
    private final ImageView code;
    private IptvPhoneEndpoint endpoint;
    private IptvPhoneSession flow;
    private int pressed;
    private volatile boolean closed;

    IptvPhoneShare(Activity activity,FrameLayout root,Host host) {
        this(activity,root,host,IptvPhoneShare::encode);
    }

    IptvPhoneShare(Activity activity,FrameLayout root,Host host,Encoder encoder) {
        this.activity=activity;
        this.root=root;
        this.host=host;
        this.encoder=encoder;
        unit=Math.min(activity.getResources().getDisplayMetrics().widthPixels,
                Math.round(activity.getResources().getDisplayMetrics().heightPixels*1.78f));
        origin=root.findFocus();
        shade=new FrameLayout(activity);
        shade.setTag("iptvPhoneShare");
        shade.setBackgroundColor(0x9a030a13);
        shade.setOnClickListener(v->back());
        LinearLayout box=new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setClickable(true);
        box.setPadding(px(18),px(14),px(18),px(14));
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(0xf9102033);
        bg.setCornerRadius(px(19));
        box.setBackground(bg);
        shade.addView(box,new FrameLayout.LayoutParams(px(580),-2,Gravity.CENTER));
        TextView title=label(22,SoftLight.TEXT);
        title.setText(R.string.iptv_phone);
        SoftLight.type(title,700);
        IptvAirStyle.icon(title,R.drawable.soft_qr,px(24),px(9),SoftLight.MINT);
        box.addView(title,-2,px(36));
        hint=label(16,SoftLight.SOFT);
        hint.setText(R.string.iptv_phone_hint);
        hint.setPadding(0,px(6),0,px(14));
        hint.setLineSpacing(px(2),1f);
        box.addView(hint,-1,-2);
        code=new ImageView(activity);
        code.setContentDescription(activity.getText(R.string.iptv_phone));
        code.setScaleType(ImageView.ScaleType.CENTER);
        box.addView(code,px(245),px(245));
        time=label(18,SoftLight.MINT);
        time.setFontFeatureSettings("tnum");
        SoftLight.type(time,700);
        box.addView(time,-1,px(38));
        LinearLayout actions=new LinearLayout(activity);
        box.addView(actions,-1,px(48));
        add=button(actions,R.string.iptv_phone_add,()->decide(true));
        add.setVisibility(View.GONE);
        cancel=button(actions,R.string.ui_cancel,this::cancel);
    }

    private int px(int n) {return Math.max(1,unit*n/1000);}
    private TextView label(int size,int color) {
        TextView view=new TextView(activity);
        view.setTextColor(color);
        SoftLight.type(view,500);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(size));
        view.setGravity(Gravity.CENTER);
        return view;
    }
    private TextView button(LinearLayout row,int title,Runnable action) {
        TextView view=label(16,SoftLight.TEXT);
        view.setText(title);
        view.setFocusableInTouchMode(true);
        SoftLight.action(view);
        SoftLight.type(view,600);
        view.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);
        lp.setMargins(px(3),0,px(3),0);
        row.addView(view,lp);
        return view;
    }
    static Bitmap encode(String value,int side) throws WriterException {
        BitMatrix matrix=new QRCodeWriter().encode(value,BarcodeFormat.QR_CODE,side,side);
        int[] pixels=new int[side*side];
        for(int y=0;y<side;y++)for(int x=0;x<side;x++)pixels[y*side+x]=matrix.get(x,y)?Color.BLACK:Color.WHITE;
        return Bitmap.createBitmap(pixels,side,side,Bitmap.Config.ARGB_8888);
    }

    void start() {
        if(closed || endpoint!=null)return;
        attach();
        try {
            endpoint=new IptvPhoneEndpoint(activity,this);
            endpoint.start();
        } catch(RuntimeException unavailable) {ended(null);}
    }
    void attach() {
        root.addView(shade,new FrameLayout.LayoutParams(-1,-1));
        cancel.requestFocusFromTouch();
    }

    @Override public void ready(IptvPhoneSession flow) {
        if(closed) {flow.close();return;}
        this.flow=flow;
        try {
            code.setImageBitmap(encoder.bitmap(flow.link(),px(245)));
            count();
        } catch(WriterException | RuntimeException failure) {ended(null);}
    }

    private void count() {
        if(closed)return;
        long seconds=(flow.remaining()+999)/1000;
        if(seconds==0) {ended(flow.result());return;}
        time.setText(String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60));
        ui.postDelayed(tick,1000);
    }

    private void forgetCode() {
        code.setImageDrawable(null);
        code.setVisibility(View.GONE);
        pressed=0;
    }

    @Override public void proposed() {
        if(closed || flow==null || flow.remaining()==0)return;
        boolean drop="drop".equals(flow.proposal());
        String name=activity.getString(drop?R.string.iptv_drop_name:R.string.iptv_org_name);
        String domain=URI.create(drop?IptvRatings.DROP_TV:IptvSources.ORG).getHost();
        forgetCode();
        String details=activity.getString(R.string.iptv_playlist)+"  ·  "+name+"\n"+domain+
                "\n"+activity.getString(R.string.iptv_phone_public);
        hint.setText(details);
        add.setVisibility(View.VISIBLE);
        cancel.setText(R.string.iptv_phone_reject);
        cancel.requestFocusFromTouch();
    }

    private void decide(boolean accept) {
        if(closed || !activity.hasWindowFocus() || flow==null || !flow.decide(accept))return;
        pressed=0;
        add.setVisibility(View.GONE);
        cancel.setText(R.string.ui_cancel);
        cancel.requestFocusFromTouch();
        if(!accept) {
            hint.setText(R.string.iptv_phone_rejected);
            return;
        }
        hint.setText(R.string.iptv_refreshing);
        host.add(flow.proposal(),()->closed || flow.remaining()==0,success->ui.post(()->{
            if(closed || flow.remaining()==0)return;
            flow.committed(Boolean.TRUE.equals(success));
            hint.setText(Boolean.TRUE.equals(success)?R.string.iptv_phone_saved:R.string.iptv_import_error);
        }));
    }

    @Override public void ended(String result) {
        if(closed)return;
        ui.removeCallbacks(tick);
        if(flow!=null)flow.close();
        if(endpoint!=null)endpoint.close();
        forgetCode();
        add.setVisibility(View.GONE);
        time.setVisibility(View.GONE);
        hint.setText(result==null?R.string.iptv_phone_help:
                "saved".equals(result)?R.string.iptv_phone_saved:
                "rejected".equals(result)?R.string.iptv_phone_rejected:R.string.iptv_import_error);
        cancel.setText(R.string.ui_close);
        cancel.requestFocusFromTouch();
    }

    private void cancel() {
        if(add.getVisibility()==View.VISIBLE)decide(false);
        else close();
    }
    boolean back() {
        if(closed)return false;
        close();
        return true;
    }
    boolean key(KeyEvent event) {
        if(closed || event.isAltPressed() || event.isCtrlPressed() || event.isMetaPressed())return false;
        int key=event.getKeyCode();
        boolean down=event.getAction()==KeyEvent.ACTION_DOWN;
        if(key==KeyEvent.KEYCODE_BACK) {
            if(down && event.getRepeatCount()==0)back();
            return true;
        }
        if(key>=KeyEvent.KEYCODE_DPAD_UP && key<=KeyEvent.KEYCODE_DPAD_RIGHT) {
            pressed=0;
            if(down)(key==KeyEvent.KEYCODE_DPAD_LEFT && add.getVisibility()==View.VISIBLE?add:cancel)
                    .requestFocusFromTouch();
            return true;
        }
        if(key==KeyEvent.KEYCODE_ENTER || key==KeyEvent.KEYCODE_NUMPAD_ENTER || key==KeyEvent.KEYCODE_DPAD_CENTER) {
            if(down) {
                if(event.getRepeatCount()==0)pressed=key;
            } else {
                boolean select=pressed==key && event.getAction()==KeyEvent.ACTION_UP && !event.isCanceled();
                pressed=0;
                if(select)(add.isFocused()?add:cancel).performClick();
            }
            return true;
        }
        return false;
    }

    @Override public void close() {
        if(closed)return;
        closed=true;
        ui.removeCallbacks(tick);
        if(flow!=null)flow.close();
        if(endpoint!=null)endpoint.close();
        forgetCode();
        root.removeView(shade);
        if(origin!=null && origin.isShown())origin.requestFocusFromTouch();
        host.closed();
    }
}
