package tv.nature.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/** Small, bounded animation drawn only while the launcher is visible. */
final class WeatherParticlesView extends View {
    static final int NONE = 0;
    static final int SNOW = 1;
    static final int RAIN = 2;
    private static final int SNOW_COUNT = 60;
    private static final int RAIN_COUNT = 40;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] x = new float[SNOW_COUNT];
    private final float[] y = new float[SNOW_COUNT];
    private final float[] speed = new float[SNOW_COUNT];
    private final float[] size = new float[SNOW_COUNT];
    private int mode;
    private boolean active;
    private boolean held;

    WeatherParticlesView(Context context) {
        super(context);
        Random random = new Random(20261202L);
        for (int i = 0; i < SNOW_COUNT; i++) {
            x[i] = random.nextFloat();
            y[i] = random.nextFloat();
            speed[i] = 0.035f + random.nextFloat() * 0.07f;
            size[i] = 0.8f + random.nextFloat() * 1.8f;
        }
        setVisibility(GONE);
        setClickable(false);
    }

    void setMode(int value) {
        mode = value;
        setVisibility(active && mode != NONE ? VISIBLE : GONE);
        invalidate();
    }

    void setActive(boolean value) {
        held = false;
        active = value;
        setVisibility(active && mode != NONE ? VISIBLE : GONE);
        if (active && mode != NONE) invalidate();
    }

    void holdFrame() { held = true; }

    @Override protected void onDraw(Canvas canvas) {
        if (!active || mode == NONE || getWidth() == 0 || getHeight() == 0) return;
        float width = getWidth();
        float height = getHeight();
        float elapsed = SystemClock.uptimeMillis() / 1000f;
        paint.setColor(0xE9FFFFFF);
        paint.setStrokeWidth(Math.max(1f, width / 1450f));
        int particleCount = mode == SNOW ? SNOW_COUNT : RAIN_COUNT;
        for (int i = 0; i < particleCount; i++) {
            float rate = mode == SNOW ? speed[i] : speed[i] * 5f;
            float py = ((y[i] + elapsed * rate) % 1f) * height;
            float px = ((x[i] + (mode == SNOW ? elapsed * 0.004f : elapsed * 0.035f)) % 1f) * width;
            paint.setAlpha(mode == SNOW ? 80 + (i % 4) * 25 : 50 + (i % 3) * 15);
            if (mode == SNOW) canvas.drawCircle(px, py, size[i] * width / 1100f, paint);
            else canvas.drawLine(px, py, px - width * 0.003f,
                    py + height * (0.014f + size[i] * 0.004f), paint);
        }
        if (!held) postInvalidateOnAnimation();
    }
}
