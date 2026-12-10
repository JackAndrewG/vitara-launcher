package com.vitara.launcher;

import android.app.Notification;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Estado compartido entre el lector de avisos, las señales del sistema y la pantalla de inicio. */
public final class CarState {
    public interface Listener { void onNavChanged(); }

    /** Lo que está sonando según una app que no usa sesión multimedia (Música local, Radio FM...). */
    public static final class Now {
        public final String pkg, title, text;
        public final boolean playing;
        public final long time;
        Now(String pkg, String title, String text, boolean playing) {
            this(pkg, title, text, playing, System.currentTimeMillis());
        }
        Now(String pkg, String title, String text, boolean playing, long time) {
            this.pkg = pkg; this.title = title; this.text = text; this.playing = playing; this.time = time;
        }
    }

    public static volatile boolean navActive;
    /** El lector de avisos está conectado (el sistema a veces lo suelta al dormir el radio). */
    public static volatile boolean listenerConnected;
    public static volatile String navPkg, navTitle, navText, navSub;
    public static volatile long navTime;
    public static volatile Icon navIcon;

    /** Apps elegidas para los botones Música y Radio (se usan para reconocer sus avisos). */
    public static volatile String musicPkg, radioPkg;
    /** La app que de verdad suena como radio en este equipo (Radio FM). */
    static final String FM = "com.android.fmradio";
    /** Última frecuencia conocida, p. ej. "FM 104.1 MHz". */
    static volatile String radioFreq;
    /** Progreso de Música local según sus avisos de widget (ms). */
    static volatile long localPos, localDur, localPosAt;
    /** Cuándo empezó a sonar por última vez una fuente propia del radio (Música local / Radio). */
    static volatile long lastPlayingAt;

    private static final Map<String, Now> NOW = new LinkedHashMap<>();
    private static final Map<String, Notification.Action[]> ACTIONS = new LinkedHashMap<>();

    private static final Map<String, android.widget.RemoteViews> VIEWS = new LinkedHashMap<>();

    static void setViews(String pkg, android.widget.RemoteViews v) {
        synchronized (VIEWS) { if (v == null) VIEWS.remove(pkg); else VIEWS.put(pkg, v); }
    }

    public static android.widget.RemoteViews views(String pkg) {
        synchronized (VIEWS) { return pkg == null ? null : VIEWS.get(pkg); }
    }

    static void setActions(String pkg, Notification.Action[] a) {
        synchronized (ACTIONS) { if (a == null) ACTIONS.remove(pkg); else ACTIONS.put(pkg, a); }
    }

    public static Notification.Action[] actions(String pkg) {
        synchronized (ACTIONS) { return pkg == null ? null : ACTIONS.get(pkg); }
    }
    private static final LinkedList<String> LOG = new LinkedList<>();
    private static final List<Listener> LISTENERS = new ArrayList<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private CarState() {}

    /** Lee la emisora de la Radio FM y la muestra como lo que suena (solo si la radio está en uso). */
    static void radioChanged(android.content.Context c, boolean fromSetting) {
        String raw;
        try { raw = android.provider.Settings.System.getString(c.getContentResolver(), "fmradio_text"); }
        catch (Exception e) { return; }
        if (raw == null || raw.trim().isEmpty()) return;
        String pkg = FM;
        // Al cambiar la emisora sabemos que la radio está sonando; si solo se abrió, también.
        String t = raw.trim().replaceAll("\\s+", " ");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)(FM|AM)?\\s*(\\d+(?:[.,]\\d+)?)").matcher(t);
        String band = "FM", freq = t;
        if (m.find()) {
            if (m.group(1) != null) band = m.group(1).toUpperCase(java.util.Locale.ROOT);
            freq = m.group(2).replace(',', '.');
            if (freq.contains(".")) freq = freq.replaceAll("0+$", "").replaceAll("\\.$", "");
        }
        log("radio " + (fromSetting ? "cambió" : "abierta") + ": " + raw);
        radioFreq = band + " " + freq + (band.equals("FM") ? " MHz" : " kHz");
        setNow(pkg, radioFreq, "Radio " + band, true);
    }

    public static void add(Listener l) { synchronized (LISTENERS) { LISTENERS.add(l); } }
    public static void remove(Listener l) { synchronized (LISTENERS) { LISTENERS.remove(l); } }

    static void setNow(String pkg, String title, String text, boolean playing) {
        // El aviso de Radio FM trae el nombre de la app o de la emisora, no la frecuencia.
        if (pkg != null && pkg.contains("fmradio") && radioFreq != null && title != null && !title.matches(".*\\d.*")) {
            String name = title.toLowerCase(java.util.Locale.ROOT).contains("radio") ? "Radio FM" : title;
            title = radioFreq; text = name;
        }
        synchronized (NOW) {
            NOW.remove(pkg);
            if (title != null && !title.isEmpty()) NOW.put(pkg, new Now(pkg, title, text, playing));
            if (playing) lastPlayingAt = System.currentTimeMillis();
            // Solo suena una fuente a la vez: la que acaba de avisar que suena pasa delante y las demás quedan en pausa.
            if (playing) for (java.util.Map.Entry<String, Now> e : NOW.entrySet()) {
                Now n = e.getValue();
                if (!n.pkg.equals(pkg) && n.playing) e.setValue(new Now(n.pkg, n.title, n.text, false, n.time));
            }
        }
        changed();
    }

    static Now get(String pkg) { synchronized (NOW) { return NOW.get(pkg); } }

    /** Vuelve a poner delante una fuente que ya conocemos (p. ej. al volver a Música local desde la Radio). */
    static void promote(String pkg) {
        Now n;
        synchronized (NOW) { n = NOW.get(pkg); }
        if (n != null) setNow(n.pkg, n.title, n.text, true);
    }

    /** La fuente conocida cuyo paquete contiene el texto dado (p. ej. "localmusic"). */
    static String findPkg(String part) {
        synchronized (NOW) { for (String p : NOW.keySet()) if (p.contains(part)) return p; }
        return null;
    }

    static void clearNow(String pkg) {
        synchronized (NOW) { if (NOW.remove(pkg) == null) return; }
        changed();
    }

    /** El más reciente que esté sonando; si ninguno suena, el más reciente. */
    public static Now bestNowPlaying() {
        synchronized (NOW) {
            Now best = null, any = null;
            for (Now n : NOW.values()) {
                if (any == null || n.time > any.time) any = n;
                if (n.playing && (best == null || n.time > best.time)) best = n;
            }
            return best != null ? best : any;
        }
    }

    static void log(String line) {
        String t = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date());
        synchronized (LOG) {
            LOG.addFirst(t + "  " + line);
            while (LOG.size() > 25) LOG.removeLast();
        }
    }

    public static List<String> recentLog() {
        synchronized (LOG) { return new ArrayList<>(LOG); }
    }

    static void changed() {
        MAIN.post(() -> {
            List<Listener> copy;
            synchronized (LISTENERS) { copy = new ArrayList<>(LISTENERS); }
            for (Listener l : copy) l.onNavChanged();
        });
    }
}
