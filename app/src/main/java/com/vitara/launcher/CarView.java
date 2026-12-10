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
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.LruCache;
import android.view.MotionEvent;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * El Vitara en 3D. Se dibuja con cuadros ya renderizados (assets/car/vNNN.webp, uno cada 5°;
 * los genera tools/render_vitara.py), así que no hace falta 3D en vivo.
 *  - Inicio: el carro visto recto desde atrás; antes de un giro rota 10° (350° o 10°). Antes de un giro del GPS rota para mostrar
 *    el costado y parpadea la direccional de ese lado.
 *  - Velocidad > 0: la carretera avanza y aparecen estelas de viento. Detenido: luces de freno.
 *  - Música sonando: notas musicales que salen del carro.
 *  - Modo 360 (setInteractive): se gira arrastrando el dedo.
 */
public class CarView extends View {
    public static final float BASE_ANGLE = 0f;
    private static final float TURN_ANGLE = 10f;

    private static final class Light { boolean red; int side; float x, y, w, h, facing; }
    private static final class Frame { float[] bbox = new float[4]; final List<Light> lights = new ArrayList<>(); }
    private static final class Streak { float x, y, len, v, a; boolean left; }
    private static final class Note { float x, y, vx, life; String ch; }

    private int step = 5, frameW = 600, frameH = 480;
    private final android.util.SparseArray<Frame> meta = new android.util.SparseArray<>();
    private final LruCache<Integer, Bitmap> cache = new LruCache<Integer, Bitmap>(16 * 1024 * 1024) {
        @Override protected int sizeOf(Integer k, Bitmap b) { return b.getByteCount(); }
    };
    private final HandlerThread loaderThread = new HandlerThread("car-frames");
    private final Handler loader;

    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint road = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint note = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rnd = new Random();
    private final RectF r = new RectF();
    private final List<Streak> streaks = new ArrayList<>();
    private final List<Note> notes = new ArrayList<>();

    private float speedKmh = -1f;
    private boolean playing, interactive;
    private int turn;
    private float angle = BASE_ANGLE, target = BASE_ANGLE;
    private float roadPhase, bounce;
    private long lastFrame, lastNote;
    private boolean running, dragging;
    private float lastTouchX;
    private Runnable angleListener;

    public CarView(Context c) { this(c, null); }

    public CarView(Context c, AttributeSet a) {
        super(c, a);
        loaderThread.start();
        loader = new Handler(loaderThread.getLooper());
        loadMeta();
        road.setStyle(Paint.Style.STROKE);
        road.setColor(0xFF34363A);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        note.setColor(0xFFF2F2F2);
        note.setTextAlign(Paint.Align.CENTER);
        note.setTypeface(Typeface.DEFAULT_BOLD);
    }

    public void setSpeed(float kmh) { speedKmh = kmh; }
    public void setPlaying(boolean p) { playing = p; }

    /** -1 izquierda, 0 recto, 1 derecha. Gira el carro para que se vea el costado. */
    public void setTurn(int t) {
        turn = t;
        if (!interactive) target = BASE_ANGLE + (t > 0 ? -TURN_ANGLE : t < 0 ? TURN_ANGLE : 0);
    }

    /** Vista 360: el dedo gira el carro. */
    public void setInteractive(boolean on) { interactive = on; }

    public void rotateTo(float deg) { target = deg; invalidate(); }

    public float getAngle() { return norm(angle); }

    public void setOnAngleChanged(Runnable r) { angleListener = r; }

    // ---------------------------------------------------------------- cuadros

    private void loadMeta() {
        try (InputStream in = getContext().getAssets().open("car/meta.json")) {
            byte[] buf = new byte[in.available()];
            int n = 0;
            while (n < buf.length) { int k = in.read(buf, n, buf.length - n); if (k < 0) break; n += k; }
            JSONObject m = new JSONObject(new String(buf, 0, n, "UTF-8"));
            step = m.optInt("step", 5);
            frameW = m.optInt("w", 600);
            frameH = m.optInt("h", 480);
            JSONObject fr = m.getJSONObject("frames");
            for (Iterator<String> it = fr.keys(); it.hasNext(); ) {
                String k = it.next();
                JSONObject o = fr.getJSONObject(k);
                Frame f = new Frame();
                JSONArray b = o.getJSONArray("bbox");
                for (int i = 0; i < 4; i++) f.bbox[i] = (float) b.getDouble(i);
                JSONArray ls = o.getJSONArray("lights");
                for (int i = 0; i < ls.length(); i++) {
                    JSONObject l = ls.getJSONObject(i);
                    Light li = new Light();
                    li.red = "red".equals(l.getString("kind"));
                    li.side = l.getInt("side");
                    li.x = (float) l.getDouble("x"); li.y = (float) l.getDouble("y");
                    li.w = (float) l.getDouble("w"); li.h = (float) l.getDouble("h");
                    li.facing = (float) l.getDouble("facing");
                    f.lights.add(li);
                }
                meta.put(Integer.parseInt(k), f);
            }
        } catch (Exception e) {
            CarState.log("carro: sin meta " + e);
        }
    }

    private int frameFor(float deg) {
        int k = Math.round(norm(deg) / step) * step;
        return k >= 360 ? 0 : k;
    }

    private Bitmap decode(int k) {
        try (InputStream in = getContext().getAssets().open(String.format(java.util.Locale.US, "car/v%03d.webp", k))) {
            return BitmapFactory.decodeStream(in);
        } catch (Exception e) {
            return null;
        }
    }

    private Bitmap bitmap(int k) {
        Bitmap b = cache.get(k);
        if (b == null) {
            b = decode(k);
            if (b != null) cache.put(k, b);
        }
        return b;
    }

    /** Decodifica en segundo plano los cuadros vecinos hacia donde va el giro. */
    private void prefetch(int k, int dir) {
        for (int i = 1; i <= 3; i++) {
            int n = ((k + dir * i * step) % 360 + 360) % 360;
            if (cache.get(n) != null) continue;
            loader.post(() -> {
                if (cache.get(n) != null) return;
                Bitmap b = decode(n);
                if (b != null) cache.put(n, b);
            });
        }
    }

    private static float norm(float a) { a %= 360f; return a < 0 ? a + 360f : a; }
    private static float diff(float from, float to) { return ((to - from) % 360f + 540f) % 360f - 180f; }

    // ---------------------------------------------------------------- toque (modo 360)

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!interactive) return super.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                lastTouchX = e.getX();
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - lastTouchX;
                lastTouchX = e.getX();
                angle = norm(angle - dx * 0.45f);
                target = angle;
                invalidate();
                if (angleListener != null) angleListener.run();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                target = frameFor(angle);
                invalidate();
                return true;
        }
        return true;
    }

    // ---------------------------------------------------------------- dibujo

    @Override
    protected void onWindowVisibilityChanged(int v) {
        super.onWindowVisibilityChanged(v);
        running = v == VISIBLE;
        lastFrame = 0;
        if (running) postInvalidateOnAnimation();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        loaderThread.quitSafely();
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        float v = Math.max(0f, speedKmh);
        boolean moving = v >= 3f && !interactive;
        float vw = getWidth(), vh = getHeight();

        // giro suave hacia el ángulo deseado
        float d = diff(angle, target);
        if (!dragging && Math.abs(d) > 0.05f) {
            angle = norm(angle + d * Math.min(1f, dt * (interactive ? 6f : 2.2f)));
            if (angleListener != null) angleListener.run();
        }
        int k = frameFor(angle);
        Frame f = meta.get(k);
        Frame ref = meta.get(frameFor(BASE_ANGLE));
        Bitmap b = bitmap(k);
        if (Math.abs(d) > 1f) prefetch(k, d > 0 ? 1 : -1);

        // escala: la altura del carro llena ~80 % de la vista; en 360 también cabe de costado
        float refH = ref == null ? 280f : ref.bbox[3] - ref.bbox[1];
        float refBottom = ref == null ? 436f : ref.bbox[3];
        float s = vh * (interactive ? 0.80f : 0.74f) / refH;
        if (interactive) s = Math.min(s, vw * 0.98f / frameW);
        float ox = vw / 2f - frameW / 2f * s;
        float oy = vh * 0.96f - refBottom * s;
        if (moving) {
            bounce += dt * (6f + v * 0.08f);
            oy += (float) Math.sin(bounce) * Math.min(2.5f, 0.6f + v * 0.02f);
        }

        // carro en coordenadas de la vista (para estelas y notas)
        float cx0 = f == null ? vw * 0.3f : ox + f.bbox[0] * s, cx1 = f == null ? vw * 0.7f : ox + f.bbox[2] * s;
        float cy0 = f == null ? vh * 0.2f : oy + f.bbox[1] * s, cy1 = f == null ? vh * 0.9f : oy + f.bbox[3] * s;

        if (!interactive) {
            // carretera con trazos que avanzan hacia la cámara
            roadPhase = (roadPhase + dt * (moving ? 30f + v * 2f : 0f)) % 40f;
            road.setStrokeWidth(Math.max(2f, vh / 150f));
            road.setPathEffect(new DashPathEffect(new float[]{22f, 18f}, -roadPhase));
            float top = vh * 0.02f, mid = vw / 2f;
            c.drawLine(mid - vw * 0.36f, vh, mid - vw * 0.07f, top, road);
            c.drawLine(mid + vw * 0.36f, vh, mid + vw * 0.07f, top, road);
        } else {
            // base giratoria
            fill.setShader(null);
            fill.setColor(0xFF17181A);
            float bw = Math.min(vw * 0.46f, (cx1 - cx0) * 0.7f + vw * 0.12f);
            r.set(vw / 2f - bw, cy1 - vh * 0.09f, vw / 2f + bw, cy1 + vh * 0.04f);
            c.drawOval(r, fill);
            line.setColor(0xFF2C2E31);
            line.setStrokeWidth(2f);
            r.inset(-vw * 0.04f, -vh * 0.015f);
            c.drawOval(r, line);
        }

        // estelas de viento a los lados del carro
        if (moving && streaks.size() < 4 + (int) (v / 12f) && rnd.nextFloat() < 0.25f) {
            Streak st = new Streak();
            st.left = rnd.nextBoolean();
            float gap = vw * 0.04f;
            st.x = st.left ? cx0 - gap - rnd.nextFloat() * vw * 0.10f : cx1 + gap + rnd.nextFloat() * vw * 0.10f;
            st.y = cy0 + rnd.nextFloat() * (cy1 - cy0) * 0.6f;
            st.len = vh * (0.06f + rnd.nextFloat() * 0.1f);
            st.v = vh * (0.5f + v * 0.012f);
            st.a = 1f;
            streaks.add(st);
        }
        line.setStrokeWidth(Math.max(2f, vh / 120f));
        for (Iterator<Streak> it = streaks.iterator(); it.hasNext(); ) {
            Streak st = it.next();
            st.y += st.v * dt;
            st.x += (st.left ? -1 : 1) * st.v * dt * 0.18f;
            st.a -= dt * 1.1f;
            if (st.a <= 0 || st.y > vh) { it.remove(); continue; }
            line.setColor(color(st.a * 0.55f));
            float dx = (st.left ? -1 : 1) * st.len * 0.18f;
            c.drawLine(st.x, st.y, st.x + dx, st.y + st.len, line);
        }

        // el carro
        if (b != null) {
            r.set(ox, oy, ox + frameW * s, oy + frameH * s);
            c.drawBitmap(b, null, r, bmp);
        }

        // luces: freno cuando está detenido, direccional antes de un giro
        if (f != null && !interactive) {
            boolean brake = speedKmh >= 0 && !moving;
            boolean blink = turn != 0 && (now / 400) % 2 == 0;
            for (Light l : f.lights) {
                if (l.facing < 0.2f) continue;
                float x = ox + l.x * s, y = oy + l.y * s, w = l.w * s, h = l.h * s;
                if (l.red && brake) {
                    glow(c, x, y, h * 1.4f, 0xFFFF2A2A);
                    fill.setColor(0xFFFF5A5A);
                    r.set(x - w / 2, y - h / 2, x + w / 2, y + h / 2);
                    c.drawRect(r, fill);
                } else if (!l.red && blink && l.side == turn) {
                    glow(c, x, y, h * 1.8f, 0xFFFFA000);
                    fill.setColor(0xFFFFC23A);
                    r.set(x - w / 2, y - h / 2, x + w / 2, y + h / 2);
                    c.drawRect(r, fill);
                }
            }
        }

        // notas musicales
        if (playing && !interactive && now - lastNote > 650) {
            lastNote = now;
            Note n = new Note();
            boolean left = rnd.nextBoolean();
            float cw = cx1 - cx0;
            n.x = left ? cx0 + cw * (0.1f + rnd.nextFloat() * 0.1f) : cx1 - cw * (0.1f + rnd.nextFloat() * 0.1f);
            n.y = cy0 + (cy1 - cy0) * 0.25f;
            n.vx = (left ? -1 : 1) * vw * (0.02f + rnd.nextFloat() * 0.02f);
            n.life = 1f;
            n.ch = rnd.nextBoolean() ? "♪" : "♫";
            notes.add(n);
        }
        for (Iterator<Note> it = notes.iterator(); it.hasNext(); ) {
            Note n = it.next();
            n.life -= dt / 2.4f;
            if (n.life <= 0) { it.remove(); continue; }
            n.y -= dt * vh * 0.09f;
            n.x += n.vx * dt + (float) Math.sin(n.life * 9f) * 0.6f;
            note.setAlpha((int) (255 * Math.min(1f, n.life * 1.6f)));
            note.setTextSize(vh * (0.07f + (1f - n.life) * 0.04f));
            c.drawText(n.ch, n.x, n.y, note);
        }

        boolean busy = moving || playing || turn != 0 || dragging || !streaks.isEmpty() || !notes.isEmpty()
                || Math.abs(diff(angle, target)) > 0.05f;
        if (running) {
            if (busy) postInvalidateOnAnimation();
            else postInvalidateDelayed(500); // en reposo apenas consume
        }
    }

    private void glow(Canvas c, float x, float y, float rad, int color) {
        fill.setShader(new RadialGradient(x, y, rad, (color & 0x00FFFFFF) | 0x99000000, color & 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, rad, fill);
        fill.setShader(null);
    }

    private static int color(float a) {
        int al = (int) (255 * Math.max(0, Math.min(1, a)));
        return (al << 24) | 0xE8E8E8;
    }
}
