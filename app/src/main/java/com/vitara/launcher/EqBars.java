package com.vitara.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import java.util.Random;

/** Barras de audio animadas a lo largo de la barra de progreso (ritmo simulado). */
public class EqBars extends View {
    private static final int N = 36;
    private final float[] h = new float[N], target = new float[N];
    private final Paint done = new Paint(Paint.ANTI_ALIAS_FLAG), rest = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Random rnd = new Random();
    private boolean playing, running;
    private float fraction;
    private long last, lastBeat;

    public EqBars(Context c, AttributeSet a) {
        super(c, a);
        done.setColor(0xCCF2F2F2);
        rest.setColor(0x40F2F2F2);
        for (int i = 0; i < N; i++) h[i] = 0.08f;
    }

    public void setPlaying(boolean p) { playing = p; }
    public void setFraction(float f) { fraction = f; }

    @Override
    protected void onWindowVisibilityChanged(int v) {
        super.onWindowVisibilityChanged(v);
        running = v == VISIBLE;
        if (running) postInvalidateOnAnimation();
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float dt = last == 0 ? 0.016f : Math.min(0.1f, (now - last) / 1000f);
        last = now;
        if (now - lastBeat > 110) {
            lastBeat = now;
            float beat = rnd.nextFloat() < 0.25f ? 0.35f : 0f;
            for (int i = 0; i < N; i++) {
                float bass = 1f - Math.abs(i - N * 0.3f) / N; // más fuerte hacia los graves
                target[i] = playing ? Math.min(1f, 0.2f + rnd.nextFloat() * 0.75f * (0.4f + 0.6f * bass) + beat * bass) : 0.08f;
            }
        }
        float gap = 3f, bw = (getWidth() - gap * (N - 1)) / N, H = getHeight();
        for (int i = 0; i < N; i++) {
            h[i] += (target[i] - h[i]) * Math.min(1f, dt * 14f);
            float x = i * (bw + gap), bh = Math.max(2f, h[i] * H);
            r.set(x, H - bh, x + bw, H);
            c.drawRoundRect(r, bw / 2, bw / 2, (x + bw / 2) / getWidth() <= fraction ? done : rest);
        }
        if (running) {
            if (playing) postInvalidateOnAnimation(); else postInvalidateDelayed(400);
        }
    }
}
