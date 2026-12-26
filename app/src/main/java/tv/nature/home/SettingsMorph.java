package tv.nature.home;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;

/** The button and the settings card share the same activity root on Android TV. */
final class SettingsMorph {
    static final int OPEN_MS=460, FOLD_MS=440;
    private static final AccelerateDecelerateInterpolator CURVE = new AccelerateDecelerateInterpolator();
    private final ViewGroup root;
    private final ViewGroup card;
    private final View surface;
    private final Rect button = new Rect();
    private final DolphinMark mark;
    private ValueAnimator animator;
    private float progress;
    private boolean leaving;
    private View dock, status;

    SettingsMorph(ViewGroup root, View anchor, ViewGroup card, DolphinMark mark) {
        this.root=root;
        this.card=card;
        this.mark=mark;
        surface=(View)card.getParent();
        anchor.getDrawingRect(button);
        root.offsetDescendantRectToMyCoords(anchor,button);
    }

    void open() {
        surface.setClickable(true);
        if (button.isEmpty() || !ValueAnimator.areAnimatorsEnabled()) {
            progress=1f;
            return;
        }
        card.addOnLayoutChangeListener(layout);
    }

    private final View.OnLayoutChangeListener layout=new View.OnLayoutChangeListener() {
        @Override public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob) {
            v.removeOnLayoutChangeListener(this);
            if (r>l && b>t) play(1f,OPEN_MS);
        }
    };

    // Let the renderer cache the panel while Back is held. A cancelled key
    // must not leave the mark paused or keep the layer alive.
    private boolean warmed;
    private final Runnable expireWarmup=()->clearWarmup();

    void warmClose() {
        if (leaving || warmed || animator!=null || progress!=1f || !card.isHardwareAccelerated()
                || !card.isShown() || !ValueAnimator.areAnimatorsEnabled()) return;
        warmed=true;
        mark.setTransforming(true);
        card.setLayerType(View.LAYER_TYPE_HARDWARE,null);
        card.postDelayed(expireWarmup,600L);
    }

    private void clearWarmup() {
        if (!warmed) return;
        warmed=false;
        card.removeCallbacks(expireWarmup);
        card.setLayerType(View.LAYER_TYPE_NONE,null);
        mark.setTransforming(false);
    }

    // Keep RenderNodes attached across removeViewInLayout. The outgoing page no
    // longer takes input, and we don't rebuild the whole subtree on the first frame.
    void prepareClose() {
        if (warmed) {
            warmed=false;
            card.removeCallbacks(expireWarmup);
        }
        cancel();
        if (progress<=0 || button.isEmpty() || !root.isShown() || card.getWidth()==0 || card.getHeight()==0
                || surface.getParent()!=root || !ValueAnimator.areAnimatorsEnabled()) return;
        leaving=true;
        mark.setTransforming(true);
        root.startViewTransition(surface);
    }

    private Runnable pendingReveal;

    // Reattach the controls after the first composite. A rapid key press or
    // cancellation must still restore focus before processing that input.
    void reveal() {
        Runnable task=pendingReveal;
        pendingReveal=null;
        if (task!=null) task.run();
    }

    void close(View dock,View status,Runnable restore) {
        if (!leaving) {
            restore.run();
            return;
        }
        this.dock=dock;
        this.status=status;
        if (card.isHardwareAccelerated() && progress==1f) pendingReveal=restore;
        else restore.run();
        play(0f,Math.round(progress*FOLD_MS));
    }

    private void play(float target,int duration) {
        android.util.Log.d("KassatkaMotion",leaving?"Settings fold start":"Settings expand start");
        if (!leaving) mark.setTransforming(true);
        if (card.isHardwareAccelerated()) card.setLayerType(View.LAYER_TYPE_HARDWARE,null);
        draw(progress);
        animator=ValueAnimator.ofFloat(progress,target);
        animator.setDuration(duration);
        animator.setInterpolator(CURVE);
        animator.addUpdateListener(a->draw((float)a.getAnimatedValue()));
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) {
                animator=null;
                release();
            }
        });
        animator.start();
    }

    private void draw(float t) {
        progress=t;
        float w=card.getWidth(),h=card.getHeight();
        float dx=button.exactCenterX()-card.getLeft()-w*.5f;
        float dy=button.exactCenterY()-card.getTop()-h*.5f;
        // Transform one cached layer. Fading individual labels invalidates the texture every frame.
        float remaining=1f-t;
        card.setScaleX(t+remaining*button.width()/w);
        card.setScaleY(t+remaining*button.height()/h);
        card.setTranslationX(remaining*dx);
        card.setTranslationY(remaining*dy);
        float opacity=Math.min(1f,t*2f);
        card.setAlpha(opacity*opacity*(3f-2f*opacity));
        if (leaving) {
            if (remaining>0f) reveal();
            // Reveal the status bar and dock after the first composite of the card.
            status.setAlpha(Math.max(0f,Math.min(1f,(remaining-.05f)*3f)));
            dock.setAlpha(Math.max(0f,Math.min(1f,(remaining-.24f)*2f)));
        }
    }

    void cancel() {
        clearWarmup();
        card.removeOnLayoutChangeListener(layout);
        if (animator!=null) animator.cancel();
    }

    private void release() {
        android.util.Log.d("KassatkaMotion",leaving?"Settings fold end":"Settings expand end");
        card.setLayerType(View.LAYER_TYPE_NONE,null);
        if (leaving) {
            reveal();
            status.setAlpha(1f);
            dock.setAlpha(1f);
            root.endViewTransition(surface);
        }
        else mark.setTransforming(false);
    }

    void finish() {
        cancel();
        if (!leaving && card.getWidth()>0 && card.getHeight()>0) draw(1f);
    }
}
