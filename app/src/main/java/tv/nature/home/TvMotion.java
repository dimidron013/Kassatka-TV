package tv.nature.home;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.SharedPreferences;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;

/** Short visual transitions. Focus and navigation never wait for an animation listener. */
final class TvMotion {
    static final PathInterpolator EASE = new PathInterpolator(.2f,0f,.2f,1f);
    // Let the old labels fade before the new ones become readable.
    private static final PathInterpolator ARRIVE = new PathInterpolator(.4f,0f,.22f,1f);
    private static final PathInterpolator OUT = new PathInterpolator(.16f,.34f,.45f,1f);
    static final int JUMP_MS = 720;
    static final int FOCUS_MS = 155;
    static final int RETURN_MS = 235;
    static final int PAGE_MS = 255;
    static final int CATALOG_CLOSE_MS = 340;
    static final int PANEL_CLOSE_MS = 160;
    static final PathInterpolator FLOW = new PathInterpolator(.36f,0f,.20f,1f);
    static final String MODE="tile_launch_motion";
    static final int SYSTEM=0, ALWAYS=1, OFF=2;

    static int mode(SharedPreferences prefs) {
        int mode=prefs.getInt(MODE,SYSTEM);
        return mode==ALWAYS || mode==OFF ? mode : SYSTEM;
    }

    static String label(int mode) {
        return mode==ALWAYS ? UiLanguage.text(R.string.ui_always,"Всегда")
                : mode==OFF ? UiLanguage.text(R.string.ui_off_64,"Выкл")
                : UiLanguage.text(R.string.ui_follow_android,"Авто");
    }
    private static final PathInterpolator RISE = new PathInterpolator(.24f,.68f,.48f,1f);
    private static final PathInterpolator FALL = new PathInterpolator(.42f,0f,.78f,.48f);
    private static final PathInterpolator SOFT = new PathInterpolator(.42f,0f,.58f,1f);

    static void focus(View view,float scale) {
        view.animate().scaleX(scale).scaleY(scale).translationY(0).setDuration(FOCUS_MS).setInterpolator(EASE).start();
    }

    static void enter(View view) { reveal(view,15,215); }
    static void page(View view) { reveal(view,12,RETURN_MS); }

    static int direction(View view, boolean back) {
        return (view.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL) ^ back ? -1 : 1;
    }

    // Only the list moves. The surrounding glass and the background stay at native resolution.
    static void slide(View view, boolean back) {
        view.animate().cancel();
        view.setTranslationX(0);
        view.setScaleX(1);
        view.setScaleY(1);
        view.setAlpha(1);
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        view.setTranslationX(direction(view,back)*32*view.getResources().getDisplayMetrics().density);
        view.setAlpha(.08f);
        view.animate().translationX(0).alpha(1).setDuration(PAGE_MS).setInterpolator(FLOW)
                .withStartAction(()->android.util.Log.d("KassatkaMotion","Settings page start"))
                .withEndAction(()->android.util.Log.d("KassatkaMotion","Settings page end")).start();
    }

    static void pop(View view) {
        view.animate().cancel();
        view.setTranslationX(0);
        view.setScaleX(1);
        view.setScaleY(1);
        view.setAlpha(1);
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        view.setScaleX(.91f);
        view.setScaleY(.91f);
        view.setAlpha(0f);
        view.animate().scaleX(1).scaleY(1).alpha(1).setDuration(220).setInterpolator(FLOW).start();
    }

    // The catalog and the shortcut share the root. Resolve the pivot before the dock
    // becomes invisible, including when Down opens the grid directly from a favorite.
    static void catalog(ViewGroup root, View panel, View shortcut,CatalogScrollView scroll) {
        if (!ValueAnimator.areAnimatorsEnabled() || !shortcut.isLaidOut()
                || !shortcut.isAttachedToWindow()) { enter(panel); return; }
        android.graphics.Rect bounds=new android.graphics.Rect();
        shortcut.getDrawingRect(bounds);
        root.offsetDescendantRectToMyCoords(shortcut,bounds);
        panel.setPivotX(bounds.exactCenterX());
        panel.setPivotY(bounds.exactCenterY());
        panel.setScaleX(.12f);
        panel.setScaleY(.12f);
        panel.setAlpha(.01f);
        // A temporary texture avoids rerasterizing all the rounded cards at
        // every scale. Bound the allocation on UHD windows and low-RAM boxes.
        boolean xiaomi=WallpaperCadence.isXiaomi(android.os.Build.MODEL,android.os.Build.VERSION.SDK_INT);
        android.view.ViewPropertyAnimator opening=panel.animate().scaleX(1).scaleY(1).alpha(1)
                .setDuration(390).setInterpolator(xiaomi ? SOFT : FLOW);
        if (scroll.beginOpening()) {
            opening.withEndAction(scroll::finishOpening).start();
            return;
        }
        android.app.ActivityManager am=root.getContext().getSystemService(android.app.ActivityManager.class);
        if (root.isHardwareAccelerated() && (long)root.getWidth()*root.getHeight()<=1920L*1080
                && am!=null && !am.isLowRamDevice()) {
            // withLayer() synchronously builds the texture on the opening frame.
            // Let the renderer populate it during normal drawing instead. MiTV
            // also needs this texture for the return animation.
            panel.setLayerType(View.LAYER_TYPE_HARDWARE,null);
            if (!xiaomi)
                opening.withEndAction(()->panel.setLayerType(View.LAYER_TYPE_NONE,null));
        }
        opening.start();
    }

    static void returnHome(View view) {
        // A full-screen alpha animation composites the whole shelf into an extra layer.
        // Keep the first frame readable even if the previous player is still releasing buffers.
        reset(view);
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        view.setTranslationY(12 * view.getResources().getDisplayMetrics().density);
        settle(view);
    }

    private static void settle(View view) {
        view.animate().translationY(0).setDuration(RETURN_MS).setInterpolator(ARRIVE).start();
    }

    // Draw the returning window with its real shelf and focus immediately.
    // Starting the animator in onResume spends its first frames waiting for
    // the replacement surface. No bitmap snapshot or second surface is needed.
    static final class ReturnFrame implements Runnable, android.view.ViewTreeObserver.OnPreDrawListener {
        private View target;
        private android.view.ViewTreeObserver observer;
        private boolean commit;
        private boolean ready, focused, shelfOnly;
        private long deadline;
        private final Runnable fallback=this::beginMotion;

        void start(View view,boolean shelfOnly) {
            cancel();
            reset(view);
            if (!ValueAnimator.areAnimatorsEnabled() || !view.isAttachedToWindow()) return;
            target=view;
            this.shelfOnly=shelfOnly;
            ready=false;
            focused=view.hasWindowFocus();
            view.setTranslationY(12 * view.getResources().getDisplayMetrics().density);
            observer=view.getViewTreeObserver();
            commit=android.os.Build.VERSION.SDK_INT>=29 && view.isHardwareAccelerated();
            if (commit && android.os.Build.VERSION.SDK_INT>=29) observer.registerFrameCommitCallback(this);
            else observer.addOnPreDrawListener(this);
            view.invalidate();
            // Only a missing frame callback should need the watchdog.
            view.postDelayed(fallback,120);
        }

        @Override public boolean onPreDraw() {
            if (target!=null) {
                if (observer.isAlive()) observer.removeOnPreDrawListener(this);
                target.postOnAnimation(this);
            }
            return true;
        }

        private View detach() {
            View view=target;
            if (view==null) return null;
            target=null;
            view.removeCallbacks(this);
            view.removeCallbacks(fallback);
            if (observer.isAlive()) {
                if (commit && android.os.Build.VERSION.SDK_INT>=29) observer.unregisterFrameCommitCallback(this);
                else observer.removeOnPreDrawListener(this);
            }
            observer=null;
            return view;
        }

        @Override public void run() {
            if (target==null) return;
            ready=true;
            // The pre-draw path already waited one tick. After a hardware
            // commit give focus at most that same tick, never the watchdog.
            if (shelfOnly || focused || !commit) beginMotion();
            else target.postOnAnimation(fallback);
        }

        void windowFocus(boolean value) {
            focused=value;
            if (focused && ready) beginMotion();
        }

        // A queued buffer can still be hundreds of milliseconds away from
        // presentation while the outgoing video window owns focus.
        private void beginMotion() {
            View view=detach();
            if (view==null) return;
            if (view.isShown() && view.isAttachedToWindow()) {
                deadline=android.os.SystemClock.uptimeMillis()+RETURN_MS;
                if (shelfOnly) android.util.Log.d("KassatkaMotion","Home shelf animation");
                settle(view);
            } else {
                deadline=0;
                view.setTranslationY(0);
            }
        }

        long remainingMs() {
            return Math.max(0,deadline-android.os.SystemClock.uptimeMillis());
        }

        void cancel() {
            deadline=0;
            View view=detach();
            if (view!=null) view.setTranslationY(0);
        }
    }

    static void reset(View view) {
        view.animate().cancel();
        view.setTranslationY(0);
        view.setAlpha(1);
    }

    private static void reveal(View view,int offset,int ms) {
        if (!ValueAnimator.areAnimatorsEnabled()) { reset(view); return; }
        view.animate().cancel();
        if (view.getAlpha()>=1f) {
            view.setAlpha(0f);
            view.setTranslationY(offset*view.getResources().getDisplayMetrics().density);
        }
        view.animate().alpha(1).translationY(0).setDuration(ms).setInterpolator(ARRIVE).start();
    }

    static void hideHome(View view,View status,View dock) {
        if (!ValueAnimator.areAnimatorsEnabled()) { view.setVisibility(View.INVISIBLE); return; }
        view.animate().cancel();
        // The middle of Home is mostly empty. Fade just the two visible strips.
        status.animate().cancel();
        dock.animate().cancel();
        boolean slide=WallpaperCadence.isXiaomi(android.os.Build.MODEL,android.os.Build.VERSION.SDK_INT);
        int duration=slide?160:105;
        if (slide) {
            // Avoid two translucent offscreen layers while the catalog texture is built.
            status.animate().translationY(-status.getBottom()-view.getPaddingTop())
                    .setDuration(duration).setInterpolator(SOFT).start();
            dock.animate().translationY(view.getHeight()-dock.getTop())
                    .setDuration(duration).setInterpolator(SOFT).start();
        } else {
            status.animate().alpha(0).setDuration(duration).setInterpolator(OUT).start();
            dock.animate().alpha(0).setDuration(duration).setInterpolator(OUT).start();
        }
        view.animate().translationY(8*view.getResources().getDisplayMetrics().density)
                .setDuration(duration).setInterpolator(OUT).withEndAction(()->{
                    view.setVisibility(View.INVISIBLE);
                    reset(status);
                    reset(dock);
                    reset(view);
                }).start();
    }

    // A repeated Back or a quick reopen retires the outgoing panel synchronously.
    private View leaving;
    private boolean retained;
    void clear(ViewGroup root) {
        if (leaving==null) return;
        View panel=leaving;
        leaving=null;
        panel.animate().cancel();
        if (retained) {
            retained=false;
            root.endViewTransition(panel);
            panel.setLayerType(View.LAYER_TYPE_NONE,null);
        } else root.getOverlay().remove(panel);
    }

    void dismiss(ViewGroup root,View panel) {
        dismiss(root,panel,false);
    }

    void dismissControls(ViewGroup root,HomeControls controls) {
        // The touch catcher covers the screen. Only the card has pixels, and its
        // bounds are already in root coordinates because the catcher fills root.
        root.removeView(controls);
        animateExit(root,controls.detachCard(),false);
    }

    void dismiss(ViewGroup root,View panel,boolean catalog) {
        if (!catalog || panel.getLayerType()!=View.LAYER_TYPE_HARDWARE)
            root.removeView(panel);
        animateExit(root,panel,catalog);
    }

    private void animateExit(ViewGroup root,View panel,boolean catalog) {
        clear(root);
        panel.animate().cancel();
        if (!ValueAnimator.areAnimatorsEnabled() || !root.isShown() || panel.getAlpha()==0f) {
            if (panel.getParent()==root) root.removeView(panel);
            if (catalog) panel.setLayerType(View.LAYER_TYPE_NONE,null);
            return;
        }
        leaving=panel;
        retained=panel.getParent()==root;
        if (retained) {
            // Drop input immediately but retain the attached render node through the fold.
            View focus=panel.findFocus();
            if (focus!=null) {
                // This panel is discarded. A focus-out zoom would repaint the
                // cached grid on every frame of the first half of the fold.
                focus.setOnFocusChangeListener(null);
                focus.animate().cancel();
            }
            root.startViewTransition(panel);
            root.removeView(panel);
        } else root.getOverlay().add(panel);
        android.view.ViewPropertyAnimator exit=panel.animate().alpha(0);
        if (catalog) {
            exit.scaleX(.12f).scaleY(.12f).setInterpolator(FLOW).setDuration(CATALOG_CLOSE_MS);
        } else if (panel instanceof TileMenu) {
            exit.scaleX(.94f).scaleY(.94f).setInterpolator(FLOW).setDuration(175);
        } else {
            // Opening another activity can hide this overlay before its first draw.
            // Let HWUI draw it normally instead of pre-building an unused layer.
            exit.translationY(10*panel.getResources().getDisplayMetrics().density)
                    .setInterpolator(OUT).setDuration(PANEL_CLOSE_MS);
        }
        exit.withEndAction(()->{
                    if (leaving==panel) clear(root);
                }).start();
    }

    static void press(View tile) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        float base = tile instanceof HomeTile ? dockScale(tile) : 1.022f;
        tile.animate().scaleX(base*1.045f).scaleY(base*.92f).translationY(tile.getHeight()*.04f)
                .setDuration(75).setInterpolator(EASE).start();
    }

    static float dockScale(View view) {
        int width = view.getWidth();
        return 1f + (width > 0 ? 2f * Math.round(width * .0275f) / width : .055f);
    }

    private static final class Pose {
        final View tile;
        final TileReflection mirror;
        final float base,height;

        Pose(View tile) {
            this.tile=tile;
            mirror=tile instanceof HomeTile ? ((HomeTile)tile).reflection : null;
            tile.animate().cancel();
            if (mirror!=null) mirror.animate().cancel();
            base=tile.isFocused() ? (tile instanceof HomeTile ? dockScale(tile) : 1.022f) : 1f;
            height=tile instanceof HomeTile ? .34f : .065f;
        }

        void reset() {
            tile.setTranslationY(0);
            tile.setScaleX(tile.isFocused() ? base : 1f);
            tile.setScaleY(tile.isFocused() ? base : 1f);
            if (mirror!=null) mirror.followJump(tile,0);
        }

        // Keep the bottom edge planted when compressing, then stretch on takeoff.
        void draw(float t) {
            float altitude = t < .46f ? RISE.getInterpolation(t / .46f)
                    : 1f - FALL.getInterpolation((t - .46f) / .54f);
            float squash;
            if (t < .16f) squash = 1f - 1.7f * SOFT.getInterpolation(t/.16f);
            else if (t < .46f) squash = -.7f * (1f - SOFT.getInterpolation((t-.16f)/.30f));
            else if (t < .84f) squash = -.42f * SOFT.getInterpolation((t-.46f)/.38f);
            else squash = -.42f + 1.42f * SOFT.getInterpolation((t-.84f)/.16f);
            tile.setScaleX(base * (1f + .045f * squash));
            tile.setScaleY(base * (1f - .08f * squash));
            tile.setTranslationY(tile.getHeight() * (.04f * squash - height * altitude));
            if (mirror != null) mirror.followJump(tile, altitude);
        }
    }

    // Explicit local opt-in only. No process-wide or system animator scale changes.
    static final class LocalJump implements Choreographer.FrameCallback {
        private final Choreographer clock=Choreographer.getInstance();
        private final Pose pose;
        private final Runnable landed,finished;
        private long origin=-1;
        private boolean sent,done;

        LocalJump(View tile,Runnable landed,Runnable finished) {
            pose=new Pose(tile);
            this.landed=landed;
            this.finished=finished;
        }

        void start() { clock.postFrameCallback(this); }

        @Override public void doFrame(long now) {
            if (done) return;
            if (origin<0) origin=now;
            long elapsed=now-origin, period=JUMP_MS*1_000_000L;
            if (elapsed>=period*13 && sent) { cancel(); return; }
            pose.draw((elapsed%period)/(float)period);
            if (!sent && elapsed>=period) {
                sent=true;
                pose.tile.post(()->{ if (!done) landed.run(); });
            }
            clock.postFrameCallback(this);
        }

        void cancel() {
            if (done) return;
            done=true;
            clock.removeFrameCallback(this);
            pose.reset();
            finished.run();
        }
    }

    static ValueAnimator jump(View tile, Runnable landed, Runnable finished) {
        Pose pose=new Pose(tile);
        ValueAnimator lift = ValueAnimator.ofFloat(0f, 1f);
        lift.setDuration(JUMP_MS);
        lift.setRepeatCount(12);
        lift.setInterpolator(null);
        lift.addUpdateListener(frame -> pose.draw(frame.getAnimatedFraction()));
        lift.addListener(new AnimatorListenerAdapter() {
            boolean cancelled, sent;
            @Override public void onAnimationRepeat(Animator animation) {
                if (!sent && !cancelled) {
                    sent = true;
                    // Finish the landing frame before entering PackageManager and ActivityTaskManager.
                    tile.post(() -> { if (!cancelled) landed.run(); });
                }
            }
            @Override public void onAnimationCancel(Animator animation) { cancelled = true; }
            @Override public void onAnimationEnd(Animator animation) {
                pose.reset();
                finished.run();
                if (!cancelled && !sent) landed.run();
            }
        });
        return lift;
    }
}
