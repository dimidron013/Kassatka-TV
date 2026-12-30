package tv.nature.home;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.SparseArray;
import android.view.View;
import android.widget.TextView;

/** Shared TV palette. A light row and its ink must change on the same frame. */
final class SoftLight {
    static final int PAPER=0xfff3f8fc, INK=0xff07121e, SUB_INK=0xff263d51;
    static final int TEXT=0xfff6f9ff, SOFT=0xffc7d7e5, MINT=0xff89e7da;
    static final int GOLD=0xffffd080, ERROR=0xffffb6ae, ERROR_INK=0xff842d2b;
    static final int[] FOCUS={android.R.attr.state_focused};
    static final int[] SELECTED={android.R.attr.state_selected};
    private static final int[] PRESS={android.R.attr.state_pressed};
    private static final int[] REST={};
    private static final SparseArray<Typeface> fonts=new SparseArray<>();

    private SoftLight() {}

    static synchronized Typeface face(Context context,int weight) {
        Typeface f=fonts.get(weight);
        if(f==null) {
            f=new Typeface.Builder(context.getAssets(),"fonts/manrope.ttf")
                    .setFontVariationSettings("'wght' "+weight).setWeight(weight).build();
            if(f==null) f=Typeface.create(weight>=600?"sans-serif-medium":"sans-serif",Typeface.NORMAL);
            fonts.put(weight,f);
        }
        return f;
    }

    static void type(TextView view,int weight) {
        view.setTypeface(face(view.getContext(),weight));
    }

    static ColorStateList colors(int normal,int active,int[] state) {
        return new ColorStateList(new int[][]{state,PRESS,REST},new int[]{active,active,normal});
    }

    static GradientDrawable plate(Context c,int fill,int radius) {
        GradientDrawable d=new GradientDrawable();
        d.setCornerRadius(radius*c.getResources().getDisplayMetrics().density);
        d.setColor(fill);
        return d;
    }

    static StateListDrawable row(Context c,int[] state) {
        StateListDrawable d=new StateListDrawable();
        d.addState(state,plate(c,PAPER,10));
        d.addState(PRESS,plate(c,PAPER,10));
        d.addState(REST,plate(c,Color.TRANSPARENT,10));
        return d;
    }

    // Keep the focus ring inside the row so scrolling cannot cut off its edges.
    static StateListDrawable posterRow(Context c) {
        float density=c.getResources().getDisplayMetrics().density;
        int line=Math.max(1,Math.round(1.5f*density));
        GradientDrawable edge=plate(c,INK,12);
        edge.setStroke(line,PAPER);
        android.graphics.drawable.LayerDrawable active=new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{edge,plate(c,PAPER,9)});
        active.setLayerInset(1,2*line,2*line,2*line,2*line);
        active.setPaddingMode(android.graphics.drawable.LayerDrawable.PADDING_MODE_STACK);
        StateListDrawable result=new StateListDrawable();
        result.addState(FOCUS,active);
        result.addState(PRESS,plate(c,PAPER,10));
        result.addState(REST,plate(c,Color.TRANSPARENT,10));
        return result;
    }

    static void child(TextView view,boolean secondary) {
        view.setDuplicateParentStateEnabled(true);
        view.setTextColor(colors(secondary?SOFT:TEXT,secondary?SUB_INK:INK,FOCUS));
        type(view,secondary?500:600);
    }

    static void leading(TextView label,int icon) {
        label.setCompoundDrawablesRelativeWithIntrinsicBounds(icon,0,0,0);
        label.setCompoundDrawablePadding(Math.round(12*label.getResources().getDisplayMetrics().density));
        label.setCompoundDrawableTintList(colors(SOFT,INK,FOCUS));
    }

    // Keep a fixed gap even as the scrollbar fades in and out during D-pad repeats.
    static void scrollGap(View view) {
        if (!view.isVerticalScrollBarEnabled()) return;
        int gap = Math.round(8 * view.getResources().getDisplayMetrics().density);
        view.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        int reserve = view.getVerticalScrollbarWidth() + gap;
        int position = view.getVerticalScrollbarPosition();
        if (position == View.SCROLLBAR_POSITION_DEFAULT) {
            // Relative padding follows the system scrollbar on layout direction changes.
            view.setPaddingRelative(view.getPaddingStart(), view.getPaddingTop(),
                    Math.max(view.getPaddingEnd(), reserve), view.getPaddingBottom());
        } else {
            int left = view.getPaddingLeft(), right = view.getPaddingRight();
            if (position == View.SCROLLBAR_POSITION_LEFT) left = Math.max(left, reserve);
            else right = Math.max(right, reserve);
            view.setPadding(left, view.getPaddingTop(), right, view.getPaddingBottom());
        }
    }

    static void menu(android.widget.FrameLayout root,android.widget.LinearLayout panel,
                     android.widget.FrameLayout.LayoutParams box) {
        Context c=panel.getContext();
        int screen=c.getResources().getDisplayMetrics().widthPixels;
        box.width=Math.min(box.width,Math.max(1,screen-2*box.leftMargin));
        root.setBackground(shade(c,box.width+box.leftMargin));
        root.addView(panel,box);
    }

    static void timerFonts(android.view.View view) {
        if(view instanceof TextView text) {
            type(text,text.getTextSize()>22*view.getResources().getDisplayMetrics().density?700:550);
            text.setFontFeatureSettings("tnum");
        }
        if(view instanceof android.view.ViewGroup g) {
            for(int i=0;i<g.getChildCount();i++) timerFonts(g.getChildAt(i));
        }
    }

    static void choice(TextView label,boolean active) {
        label.setActivated(active);
        label.setTextColor(active?INK:TEXT);
        label.setBackgroundResource(active?R.drawable.timer_overlay_focus:R.drawable.timer_overlay_idle);
    }

    static void action(TextView label) {
        label.setDefaultFocusHighlightEnabled(false);
        label.setBackground(row(label.getContext(),FOCUS));
        label.setTextColor(colors(TEXT,INK,FOCUS));
        type(label,600);
    }

    /** Keep labels and values legible on a narrow panel or at large font scales. */
    static final class Pair extends android.widget.LinearLayout {
        Pair(Context context) {
            super(context);
            setGravity(android.view.Gravity.CENTER_VERTICAL);
        }

        private float width(TextView t) {
            return android.text.Layout.getDesiredWidth(t.getText(),t.getPaint())
                    +t.getCompoundPaddingLeft()+t.getCompoundPaddingRight();
        }

        @Override protected void onMeasure(int widthSpec,int heightSpec) {
            if(getChildCount()==2) {
                TextView name=(TextView)getChildAt(0),value=(TextView)getChildAt(1);
                int room=MeasureSpec.getSize(widthSpec)-getPaddingLeft()-getPaddingRight();
                boolean stack=room>0 && width(name)+width(value)>room;
                if(stack!=(getOrientation()==VERTICAL)) {
                    setOrientation(stack?VERTICAL:HORIZONTAL);
                    LayoutParams label=(LayoutParams)name.getLayoutParams();
                    label.width=stack?LayoutParams.MATCH_PARENT:0;
                    label.weight=stack?0f:1f;
                    ((LayoutParams)value.getLayoutParams()).width=stack?LayoutParams.MATCH_PARENT:LayoutParams.WRAP_CONTENT;
                }
            }
            super.onMeasure(widthSpec,heightSpec);
        }
    }

    // ShaderFactory uses the actual bounds, including on Android 8 and 9.
    static android.graphics.drawable.Drawable gradient(boolean vertical,int[] colors,float[] stops) {
        android.graphics.drawable.PaintDrawable d=new android.graphics.drawable.PaintDrawable();
        d.setShape(new android.graphics.drawable.shapes.RectShape());
        d.setShaderFactory(new android.graphics.drawable.ShapeDrawable.ShaderFactory() {
            @Override public android.graphics.Shader resize(int width,int height) {
                return new android.graphics.LinearGradient(0,0,vertical?0:Math.max(1,width),
                        vertical?Math.max(1,height):0,colors,stops,android.graphics.Shader.TileMode.CLAMP);
            }
        });
        return d;
    }

    static android.graphics.drawable.Drawable shade(Context context,int panelWidth) {
        int screen=context.getResources().getDisplayMetrics().widthPixels;
        float end=Math.min(.97f,Math.max(.48f,panelWidth/(float)Math.max(1,screen)));
        float tail=Math.min(1,end+.35f);
        return gradient(false,new int[]{0xfc07121e,0xf507121e,0xe807121e,0x9407121e,0x0807121e},
                new float[]{0,end*.66f,end,end+(tail-end)*.34f,tail});
    }
}
