package tv.nature.home;

import android.content.Context;
import android.os.SystemClock;
import android.widget.TextClock;

/** Keep a minute tick from invalidating both ends of the window during a dock zoom. */
final class DockClock extends TextClock {
    private long until;
    private CharSequence pending;
    private BufferType type;
    private final Runnable commit=this::flush;

    DockClock(Context context) { super(context); }

    void moving() {
        // A held arrow must not keep postponing an already queued tick.
        if (pending==null) until=SystemClock.uptimeMillis()+TvMotion.FOCUS_MS+32L;
    }

    @Override public void setText(CharSequence text,BufferType bufferType) {
        long remaining=until-SystemClock.uptimeMillis();
        if (remaining>0 && text!=null && isAttachedToWindow()) {
            if (pending==null) postDelayed(commit,remaining);
            pending=text;
            type=bufferType;
            return;
        }
        if (pending!=null) {
            removeCallbacks(commit);
            pending=null;
        }
        super.setText(text,bufferType);
    }

    private void flush() {
        until=0;
        if (pending==null) return;
        CharSequence value=pending;
        pending=null;
        super.setText(value,type);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(commit);
        flush();
        super.onDetachedFromWindow();
    }
}
