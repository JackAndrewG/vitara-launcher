package com.vitara.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * El Vitara animado. Se dibuja en un lienzo lógico de 300x240 que se escala a la vista.
 *  - Velocidad > 0: la carretera avanza, las ruedas giran y aparecen estelas de viento.
 *  - Velocidad 0: luces traseras encendidas.
 *  - Música sonando: notas musicales que salen del carro.
 *  - Giro próximo en el GPS: el carro se inclina hacia ese lado y parpadea la direccional.
 */
public class CarView extends View {
    private static final float W = 300f, H = 240f;

    private final Bitmap body;
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint road = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint note = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rnd = new Random();
    private final RectF r = new RectF();

    private float speedKmh = -1f;
    private boolean playing;
    private int turn;            // -1 izquierda, 0 recto, 1 derecha
    private float tilt;          // giro suavizado
    private float roadPhase, wheelPhase;
    private long lastFrame, lastNote;
    private boolean running;

    private static final class Streak { float x, y, len, v, a; boolean left; }
    private static final class Note { float x, y, vx, life; String ch; }
    private final List<Streak> streaks = new ArrayList<>();
    private final List<Note> notes = new ArrayList<>();

    public CarView(Context c) { this(c, null); }

    public CarView(Context c, AttributeSet a) {
        super(c, a);
        body = BitmapFactory.decodeResource(getResources(), R.drawable.vitara_body);
        road.setStyle(Paint.Style.STROKE);
        road.setStrokeWidth(2f);
        road.setColor(0xFF3A3A3A);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        note.setColor(0xFFF2F2F2);
        note.setTextAlign(Paint.Align.CENTER);
        note.setTypeface(Typeface.DEFAULT_BOLD);
        note.setTextSize(22f);
    }

    public void setSpeed(float kmh) { speedKmh = kmh; }
    public void setPlaying(boolean p) { playing = p; }
    public void setTurn(int t) { turn = t; }

    @Override
    protected void onWindowVisibilityChanged(int v) {
        super.onWindowVisibilityChanged(v);
        running = v == VISIBLE;
        lastFrame = 0;
        if (running) postInvalidateOnAnimation();
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        float v = Math.max(0f, speedKmh);
        boolean moving = v >= 3f;

        float s = Math.min(getWidth() / W, getHeight() / H);
        c.save();
        c.translate((getWidth() - W * s) / 2f, (getHeight() - H * s) / 2f);
        c.scale(s, s);

        // carretera con trazos que avanzan hacia la cámara
        roadPhase = (roadPhase + dt * (moving ? 20f + v * 1.6f : 0f)) % 28f;
        road.setPathEffect(new DashPathEffect(new float[]{16f, 12f}, -roadPhase));
        c.drawLine(12, 240, 104, 0, road);
        c.drawLine(288, 240, 196, 0, road);

        // estelas de viento
        if (moving && streaks.size() < 4 + (int) (v / 12f) && rnd.nextFloat() < 0.25f) {
            Streak k = new Streak();
            k.left = rnd.nextBoolean();
            k.x = k.left ? 18 + rnd.nextFloat() * 38 : 244 + rnd.nextFloat() * 38;
            k.y = 20 + rnd.nextFloat() * 120;
            k.len = 18 + rnd.nextFloat() * 30;
            k.v = 140 + v * 3f;
            k.a = 1f;
            streaks.add(k);
        }
        line.setStrokeWidth(2.2f);
        for (Iterator<Streak> it = streaks.iterator(); it.hasNext(); ) {
            Streak k = it.next();
            k.y += k.v * dt;
            k.x += (k.left ? -1 : 1) * k.v * dt * 0.18f;
            k.a -= dt * 1.1f;
            if (k.a <= 0 || k.y > 230) { it.remove(); continue; }
            line.setColor(Color(k.a * 0.55f));
            float dx = (k.left ? -1 : 1) * k.len * 0.18f;
            c.drawLine(k.x, k.y, k.x + dx, k.y + k.len, line);
        }

        // sombra
        fill.setShader(null);
        fill.setColor(0x66000000);
        r.set(42, 214, 258, 234);
        c.drawOval(r, fill);

        // el carro, con su inclinación al girar
        tilt += (turn - tilt) * Math.min(1f, dt * 3f);
        c.save();
        c.translate(tilt * 8f, 0);
        c.rotate(tilt * 3f, 150, 210);

        // ruedas (detrás del parachoques), con la banda de rodadura moviéndose
        wheelPhase = (wheelPhase + dt * (moving ? 12f + v * 0.9f : 0f)) % 6f;
        drawWheel(c, 46, 186);
        drawWheel(c, 222, 186);

        r.set(0, 0, W, H);
        c.drawBitmap(body, null, r, bmp);

        // luces traseras encendidas cuando está detenido
        if (speedKmh >= 0 && !moving) {
            glow(c, 62, 137, 26, 0xFFFF2A2A);
            glow(c, 238, 137, 26, 0xFFFF2A2A);
            fill.setShader(null);
            fill.setColor(0xFFFF5A5A);
            r.set(57, 120, 67, 154); c.drawRoundRect(r, 2, 2, fill);
            r.set(233, 120, 243, 154); c.drawRoundRect(r, 2, 2, fill);
        }
        // direccional
        if (turn != 0 && (now / 400) % 2 == 0) {
            float x = turn < 0 ? 62 : 238;
            glow(c, x, 107, 22, 0xFFFFA000);
            fill.setShader(null);
            fill.setColor(0xFFFFC23A);
            r.set(x - 5, 98, x + 5, 117);
            c.drawRoundRect(r, 2, 2, fill);
        }
        c.restore();

        // notas musicales
        if (playing && now - lastNote > 650) {
            lastNote = now;
            Note n = new Note();
            boolean left = rnd.nextBoolean();
            n.x = left ? 70 + rnd.nextFloat() * 20 : 210 + rnd.nextFloat() * 20;
            n.y = 75 + rnd.nextFloat() * 20;
            n.vx = (left ? -1 : 1) * (14f + rnd.nextFloat() * 18f);
            n.life = 1f;
            n.ch = rnd.nextBoolean() ? "♪" : "♫";
            notes.add(n);
        }
        for (Iterator<Note> it = notes.iterator(); it.hasNext(); ) {
            Note n = it.next();
            n.life -= dt / 2.4f;
            if (n.life <= 0) { it.remove(); continue; }
            n.y -= dt * 22f;
            n.x += n.vx * dt + (float) Math.sin(n.life * 9f) * 0.4f;
            note.setAlpha((int) (255 * Math.min(1f, n.life * 1.6f)));
            note.setTextSize(18f + (1f - n.life) * 10f);
            c.drawText(n.ch, n.x, n.y, note);
        }
        c.restore();

        boolean busy = moving || playing || turn != 0 || !streaks.isEmpty() || !notes.isEmpty()
                || Math.abs(turn - tilt) > 0.01f;
        if (running) {
            if (busy) postInvalidateOnAnimation();
            else postInvalidateDelayed(500); // en reposo apenas consume
        }
    }

    private void drawWheel(Canvas c, float x, float y) {
        fill.setShader(null);
        fill.setColor(0xFF121212);
        r.set(x, y, x + 32, y + 38);
        c.drawRoundRect(r, 7, 7, fill);
        line.setColor(0xFF2E2E2E);
        line.setStrokeWidth(2f);
        c.save();
        c.clipRect(r);
        for (float ty = y - 6 + wheelPhase; ty < y + 40; ty += 6) c.drawLine(x + 4, ty, x + 28, ty, line);
        c.restore();
    }

    private void glow(Canvas c, float x, float y, float rad, int color) {
        fill.setShader(new RadialGradient(x, y, rad, (color & 0x00FFFFFF) | 0x99000000, color & 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, rad, fill);
        fill.setShader(null);
    }

    private static int Color(float a) {
        int al = (int) (255 * Math.max(0, Math.min(1, a)));
        return (al << 24) | 0xE8E8E8;
    }
}
