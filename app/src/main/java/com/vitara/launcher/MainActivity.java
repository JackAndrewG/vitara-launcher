package com.vitara.launcher;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.ViewConfiguration;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.os.Build;
import android.view.WindowInsetsController;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.Window;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity implements CarState.Listener, LocationListener {

    // Accesos de la barra lateral: id de preferencia y palabras para detectar la app automáticamente.
    private static final String SLOT_RADIO = "radio", SLOT_MUSIC = "music", SLOT_PHONE = "phone",
            SLOT_MAPS = "maps", SLOT_CARPLAY = "carplay";

    private final Handler main = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;

    private View pager, pageCar, pageHome, pageApps;
    /** -1 = vista 360 del carro, 0 = inicio, 1 = todas las apps. */
    private int page;
    private boolean touchOnCar;
    private CarView car360;
    private TextView carAngle;
    private View content;
    private float downX, downY;
    private boolean swiping;
    private int slop;

    private TextView mediaLabel, speed, song, artist, routeLabel, routeTitle, routeText, routeSub, routeEta, routeDist;
    private ImageView routeIcon;
    private View routeCard;
    private TextView railMaps;
    private Boolean mapsDot;
    private ProgressBar progress;
    private CarView car;
    private EqBars eq;
    private ImageButton btnPlay;
    private GridView grid;

    private LocationManager location;
    private long lastFix;
    private Location prevLoc;

    private MediaSessionManager sessions;
    private MediaController controller;
    private final ComponentName listenerName = new ComponentName("com.vitara.launcher", "com.vitara.launcher.NavListener");

    private final List<AppEntry> apps = new ArrayList<>();
    private AppAdapter adapter;

    static final class AppEntry {
        final String label, pkg, cls;
        Drawable icon;
        AppEntry(String label, String pkg, String cls) { this.label = label; this.pkg = pkg; this.cls = cls; }
    }

    // ---------------------------------------------------------------- ciclo de vida

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences("launcher", MODE_PRIVATE);
        location = (LocationManager) getSystemService(LOCATION_SERVICE);
        sessions = (MediaSessionManager) getSystemService(MEDIA_SESSION_SERVICE);

        pager = findViewById(R.id.pager);
        pageCar = findViewById(R.id.pageCar);
        pageHome = findViewById(R.id.pageHome);
        car360 = findViewById(R.id.car360);
        carAngle = findViewById(R.id.carAngle);
        setupCar360();
        pageApps = findViewById(R.id.pageApps);
        speed = findViewById(R.id.speed);
        // Menú oculto de depuración: mantener presionada la velocidad.
        speed.setOnLongClickListener(v -> { showCanDebug(); return true; });
        mediaLabel = findViewById(R.id.mediaLabel);
        song = findViewById(R.id.song);
        artist = findViewById(R.id.artist);
        progress = findViewById(R.id.progress);
        car = findViewById(R.id.car);
        eq = findViewById(R.id.eq);
        btnPlay = findViewById(R.id.btnPlay);
        routeLabel = findViewById(R.id.routeLabel);
        routeTitle = findViewById(R.id.routeTitle);
        routeText = findViewById(R.id.routeText);
        routeSub = findViewById(R.id.routeSub);
        routeEta = findViewById(R.id.routeEta);
        routeDist = findViewById(R.id.routeDist);
        routeIcon = findViewById(R.id.routeIcon);
        routeCard = findViewById(R.id.routeCard);
        railMaps = findViewById(R.id.railMaps);
        grid = findViewById(R.id.grid);

        setupRail(R.id.railRadio, SLOT_RADIO);
        setupRail(R.id.railMusic, SLOT_MUSIC);
        setupRail(R.id.railPhone, SLOT_PHONE);
        setupRail(R.id.railMaps, SLOT_MAPS);
        setupRail(R.id.railCarplay, SLOT_CARPLAY);
        findViewById(R.id.railApps).setOnClickListener(v -> showPage(page == 1 ? 0 : 1));

        findViewById(R.id.mediaCard).setOnClickListener(v -> openMediaApp());
        findViewById(R.id.mediaCard).setOnLongClickListener(v -> { showDiagnostics(); return true; });
        CarState.musicPkg = prefs.getString(SLOT_MUSIC, null);
        CarState.radioPkg = prefs.getString(SLOT_RADIO, null);
        registerReceiver(metaReceiver, MetaReceiver.filter());
        IntentFilter wf = new IntentFilter();
        for (String a : new String[]{"update.widget.songname", "update.widget.playbtnstate", "update.widget.update_proBar",
                "com.android.radio.widget.freq_volue"}) wf.addAction(a);
        registerReceiver(widgetReceiver, wf);
        IntentFilter cf = new IntentFilter();
        for (String a : CAN_ACTIONS) cf.addAction(a);
        registerReceiver(canReceiver, cf);
        IntentFilter wake = new IntentFilter(Intent.ACTION_SCREEN_ON);
        wake.addAction(Intent.ACTION_USER_PRESENT);
        wake.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(wakeReceiver, wake);
        try {
            getContentResolver().registerContentObserver(Settings.System.getUriFor("fmradio_text"), false, fmObserver);
            getContentResolver().registerContentObserver(Settings.System.CONTENT_URI, true, sysObserver);
        } catch (Exception ignored) { }
        // Cada botón tiene su propia vibración: anterior = toque corto, play = doble toque, siguiente = toque largo.
        findViewById(R.id.btnPrev).setOnClickListener(v -> { pressFx(v, new long[]{0, 25}, -1f); mediaAction(KeyEvent.KEYCODE_MEDIA_PREVIOUS); });
        findViewById(R.id.btnNext).setOnClickListener(v -> { pressFx(v, new long[]{0, 70}, 1f); mediaAction(KeyEvent.KEYCODE_MEDIA_NEXT); });
        btnPlay.setOnClickListener(v -> { pressFx(v, new long[]{0, 30, 70, 30}, 0f); mediaAction(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); });
        findViewById(R.id.routeCard).setOnClickListener(v -> onRouteClick());

        adapter = new AppAdapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, pos, id) -> launchComponent(apps.get(pos)));
        grid.setOnItemLongClickListener((p, v, pos, id) -> {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", apps.get(pos).pkg, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        });

        content = findViewById(R.id.content);
        slop = ViewConfiguration.get(this).getScaledTouchSlop();
        pager.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int w = r - l;
            if (w == 0) return;
            placePages(-page * w);
        });

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(packageReceiver, f);
        loadApps();

        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 1);
        }
    }

    /** Pantalla completa: oculta la barra superior; vuelve un momento si se desliza desde el borde. */
    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        Window w = getWindow();
        w.getDecorView(); // asegura que la ventana exista antes de usar el controlador
        w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    @Override
    protected void onResume() {
        hideSystemBars();
        super.onResume();
        CarState.add(this);
        startGps();
        connectMedia();
        onNavChanged();
        main.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        CarState.remove(this);
        try { location.removeUpdates(this); } catch (Exception ignored) { }
        try { sessions.removeOnActiveSessionsChangedListener(sessionsChanged); } catch (Exception ignored) { }
        main.removeCallbacks(ticker);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(packageReceiver); } catch (Exception ignored) { }
        try { unregisterReceiver(metaReceiver); } catch (Exception ignored) { }
        try { unregisterReceiver(widgetReceiver); } catch (Exception ignored) { }
        try { unregisterReceiver(canReceiver); } catch (Exception ignored) { }
        try { unregisterReceiver(wakeReceiver); } catch (Exception ignored) { }
        try { getContentResolver().unregisterContentObserver(fmObserver); } catch (Exception ignored) { }
        try { getContentResolver().unregisterContentObserver(sysObserver); } catch (Exception ignored) { }
        setController(null);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        showPage(0); // Botón Inicio: siempre vuelve a la pantalla de inicio.
    }

    @Override
    public void onBackPressed() {
        if (page != 0) showPage(0);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        // Deslizar entre Inicio y Apps: en cuanto el dedo se mueve en horizontal, el toque
        // se cancela para las apps de abajo (así no se abre la app donde empezó el gesto).
        float scale = content.getScaleX() == 0 ? 1f : content.getScaleX();
        float w = pager.getWidth();
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getRawX();
                downY = ev.getRawY();
                swiping = false;
                // En la vista 360 el dedo sobre el carro lo gira; para volver se desliza fuera de él.
                touchOnCar = page == -1 && inside(car360, ev.getRawX(), ev.getRawY(), scale);
                break;
            case MotionEvent.ACTION_MOVE: {
                float dx = (ev.getRawX() - downX) / scale, dy = (ev.getRawY() - downY) / scale;
                if (!swiping && !touchOnCar && Math.abs(dx) > slop * 2 && Math.abs(dx) > Math.abs(dy) * 1.3f) {
                    swiping = true;
                    MotionEvent cancel = MotionEvent.obtain(ev);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    pageCar.animate().cancel();
                    pageHome.animate().cancel();
                    pageApps.animate().cancel();
                }
                if (swiping) {
                    placePages(Math.max(-w, Math.min(w, -page * w + dx)));
                    return true;
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (swiping) {
                    swiping = false;
                    float dx = (ev.getRawX() - downX) / scale;
                    int to = page;
                    if (dx < -w * 0.2f) to = Math.min(1, page + 1);
                    else if (dx > w * 0.2f) to = Math.max(-1, page - 1);
                    showPage(to);
                    return true;
                }
                break;
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        startGps();
    }

    // ---------------------------------------------------------------- páginas

    /** Coloca las tres páginas; offset = desplazamiento de la página de inicio. */
    private void placePages(float offset) {
        float w = pager.getWidth();
        pageCar.setTranslationX(offset - w);
        pageHome.setTranslationX(offset);
        pageApps.setTranslationX(offset + w);
    }

    private void showPage(int p) {
        page = p;
        float w = pager.getWidth(), off = -p * w;
        pageCar.animate().translationX(off - w).setDuration(220).start();
        pageHome.animate().translationX(off).setDuration(220).start();
        pageApps.animate().translationX(off + w).setDuration(220).start();
        if (p == 1) grid.setSelection(0);
        if (p == -1) car360.rotateTo(CarView.BASE_ANGLE);
    }

    private static boolean inside(View v, float rawX, float rawY, float scale) {
        int[] o = new int[2];
        v.getLocationOnScreen(o);
        return rawX >= o[0] && rawX <= o[0] + v.getWidth() * scale && rawY >= o[1] && rawY <= o[1] + v.getHeight() * scale;
    }

    // ---------------------------------------------------------------- vista 360

    private void setupCar360() {
        car360.setInteractive(true);
        int[] ids = {R.id.viewFront, R.id.viewSide, R.id.viewRear, R.id.viewQuarter};
        float[] angles = {180f, 90f, 0f, 40f};
        for (int i = 0; i < ids.length; i++) {
            float a = angles[i];
            findViewById(ids[i]).setOnClickListener(v -> { clickSound(0f); car360.rotateTo(a); });
        }
        car360.setOnAngleChanged(() -> {
            float a = car360.getAngle();
            carAngle.setText(Math.round(a / 5f) * 5 % 360 + "°");
            for (int i = 0; i < ids.length; i++) {
                float d = Math.abs(((a - angles[i]) % 360 + 540) % 360 - 180);
                findViewById(ids[i]).setSelected(d < 3f);
                ((TextView) findViewById(ids[i])).setTextColor(d < 3f ? 0xFF121314 : 0xFFC8C8C8);
            }
        });
    }

    // ---------------------------------------------------------------- velocidad (GPS)

    /**
     * Al apagar el carro el radio "duerme" y puede soltar el GPS, la sesión de música y el
     * lector de avisos. Al despertar (o si el vigilante detecta que algo se cayó) lo
     * volvemos a conectar todo.
     */
    private final BroadcastReceiver wakeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) return;
            CarState.log("radio despertó: reconectando GPS, música y avisos");
            main.postDelayed(MainActivity.this::reconnectAll, 1500);
            main.postDelayed(MainActivity.this::reconnectAll, 8000);
        }
    };

    /** La Radio FM guarda la emisora actual en el ajuste del sistema "fmradio_text" (p. ej. "FM  104.10"). */
    private final android.database.ContentObserver fmObserver = new android.database.ContentObserver(main) {
        @Override public void onChange(boolean self) { CarState.radioChanged(MainActivity.this, true); }
    };

    /**
     * Vigila los ajustes del sistema que cambia el radio al pasar de una fuente a otra
     * (p. ej. localmusic_activity_isrunning, btmusic) y los anota en el diagnóstico.
     */
    private final android.database.ContentObserver sysObserver = new android.database.ContentObserver(main) {
        @Override public void onChange(boolean self, android.net.Uri uri) {
            if (uri == null || uri.getLastPathSegment() == null) return;
            String key = uri.getLastPathSegment();
            String l = key.toLowerCase(Locale.ROOT);
            if (l.startsWith("volume") || l.contains("screen_brightness") || l.equals("fmradio_text")) return;
            String v;
            try { v = Settings.System.getString(getContentResolver(), key); } catch (Exception e) { return; }
            CarState.log("ajuste " + key + " = " + v);
            if (l.contains("localmusic") && "1".equals(v)) {
                String m = CarState.findPkg("localmusic");
                if (m != null) CarState.promote(m);
            }
        }
    };

    private long lastGpsRestart, lastListenerFix, lastMediaRetry;
    private final long startedAt = SystemClock.elapsedRealtime();

    private void reconnectAll() {
        restartGps();
        rebindListener(true);
        connectMedia();
        onNavChanged();
    }

    private void restartGps() {
        lastGpsRestart = SystemClock.elapsedRealtime();
        try { location.removeUpdates(this); } catch (Exception ignored) { }
        prevLoc = null;
        startGps();
    }

    private void rebindListener(boolean force) {
        if (!listenerEnabled()) return;
        if (CarState.listenerConnected && !force) return;
        lastListenerFix = SystemClock.elapsedRealtime();
        ComponentName cn = new ComponentName(this, NavListener.class);
        try { android.service.notification.NotificationListenerService.requestRebind(cn); } catch (Exception ignored) { }
        // Si una versión anterior dejó el componente apagado, lo volvemos a encender.
        try {
            getPackageManager().setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP);
        } catch (Exception ignored) { }
    }

    /** Vigilante: corre cada segundo junto al reloj. */
    private void watchdog() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastFix > 30000 && now - lastGpsRestart > 30000) restartGps();
        if (listenerEnabled() && !CarState.listenerConnected && now - lastListenerFix > 60000 && now - startedAt > 30000) {
            CarState.log("lector de avisos caído: reconectando");
            rebindListener(false);
        }
        if (CarState.navActive && System.currentTimeMillis() - CarState.navTime > 90000) {
            CarState.navActive = false; // la app de mapas dejó de actualizar: ruta terminada
            onNavChanged();
        }
        if (controller == null && listenerEnabled() && now - lastMediaRetry > 10000) {
            lastMediaRetry = now;
            connectMedia();
        }
    }

    private void startGps() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        try {
            location.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this, Looper.getMainLooper());
        } catch (Exception ignored) { }
    }

    @Override
    public void onLocationChanged(Location l) {
        lastFix = SystemClock.elapsedRealtime();
        float mps = l.hasSpeed() ? l.getSpeed() : 0f;
        // Algunos GPS de radio no reportan velocidad: la calculamos con la distancia entre lecturas.
        if ((!l.hasSpeed() || mps == 0f) && prevLoc != null) {
            float dt = (l.getElapsedRealtimeNanos() - prevLoc.getElapsedRealtimeNanos()) / 1e9f;
            if (dt > 0.5f && dt < 10f) mps = l.distanceTo(prevLoc) / dt;
        }
        prevLoc = l;
        int kmh = Math.round(mps * 3.6f);
        if (kmh < 3) kmh = 0; // el GPS "tiembla" estando detenido
        speed.setText(String.valueOf(kmh));
        car.setSpeed(kmh);
    }

    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { speed.setText("--"); car.setSpeed(-1); }
    @Override public void onStatusChanged(String p, int s, Bundle b) { }

    // ---------------------------------------------------------------- música

    private boolean listenerEnabled() {
        String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(getPackageName());
    }

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged = list -> pickController(list);

    private void connectMedia() {
        if (!listenerEnabled()) { setController(null); return; }
        try {
            try { sessions.removeOnActiveSessionsChangedListener(sessionsChanged); } catch (Exception ignored) { }
            sessions.addOnActiveSessionsChangedListener(sessionsChanged, listenerName, main);
            pickController(sessions.getActiveSessions(listenerName));
        } catch (SecurityException e) {
            setController(null);
        }
    }

    private void pickController(List<MediaController> list) {
        MediaController best = null;
        if (list != null) {
            for (MediaController c : list) {
                PlaybackState st = c.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) { best = c; break; }
                if (best == null) best = c;
            }
        }
        setController(best);
    }

    private final MediaController.Callback mediaCallback = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata m) { updateMedia(); }
        @Override public void onPlaybackStateChanged(PlaybackState s) { updateMedia(); }
        @Override public void onSessionDestroyed() { setController(null); connectMedia(); }
    };

    private void setController(MediaController c) {
        if (controller != null) controller.unregisterCallback(mediaCallback);
        controller = c;
        if (controller != null) controller.registerCallback(mediaCallback, main);
        updateMedia();
    }

    private void updateMedia() {
        MediaMetadata m = controller == null ? null : controller.getMetadata();
        String t = m == null ? null : m.getString(MediaMetadata.METADATA_KEY_TITLE);
        String a = m == null ? null : m.getString(MediaMetadata.METADATA_KEY_ARTIST);
        PlaybackState st = controller == null ? null : controller.getPlaybackState();
        boolean sessionPlaying = st != null && st.getState() == PlaybackState.STATE_PLAYING;
        String source = controller == null ? null : appLabel(controller.getPackageName());

        // Si la sesión multimedia no está sonando (o no existe), usamos lo que avisan la app
        // Música local o la Radio FM: su notificación o su señal "metachanged".
        CarState.Now now = CarState.bestNowPlaying();
        boolean infoOnly = false;
        if (sessionPlaying) sessionPlayingAt = System.currentTimeMillis();
        if ((!sessionIsActive() || t == null || t.isEmpty()) && now != null) {
            infoOnly = !canControl(now.pkg); // fuentes que no aceptan órdenes: tarjeta solo informativa
            t = now.title;
            a = now.text;
            source = appLabel(now.pkg);
        }
        if (t == null || t.isEmpty()) {
            mediaLabel.setText("En reproducción");
            song.setText("Sin reproducción");
            artist.setText(listenerEnabled() ? "Toca para abrir la música" : "Toca la tarjeta de ruta para activar");
        } else {
            mediaLabel.setText(source == null ? "En reproducción" : "En reproducción · " + source);
            song.setText(t);
            artist.setText(a == null ? "" : a);
        }
        boolean playing = sessionIsActive() ? sessionPlaying : (now != null && now.playing);
        ((View) btnPlay.getParent()).setVisibility(infoOnly ? View.GONE : View.VISIBLE);
        btnPlay.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        car.setPlaying(playing);
        eq.setPlaying(playing);
        updateProgress();
    }

    private String appLabel(String pkg) {
        if (pkg == null) return null;
        try {
            PackageManager pm = getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Exception e) {
            return null;
        }
    }

    private void openMediaApp() {
        CarState.Now now = CarState.bestNowPlaying();
        boolean sessionPlaying = controller != null && controller.getPlaybackState() != null
                && controller.getPlaybackState().getState() == PlaybackState.STATE_PLAYING;
        if (sessionPlaying && controller.getPackageName().contains("bluetooth") && openBluetoothMusic()) return;
        if (sessionPlaying && launchPackage(controller.getPackageName())) return;
        if (now != null && now.pkg != null && launchPackage(now.pkg)) return;
        openSlot(SLOT_MUSIC);
    }

    /** Música por Bluetooth: abre la app de teléfono, en su pantalla de música si la tiene. */
    private boolean openBluetoothMusic() {
        String phone = prefs.getString(SLOT_PHONE, null);
        if (phone == null) return false;
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(phone, PackageManager.GET_ACTIVITIES);
            if (pi.activities != null) for (android.content.pm.ActivityInfo a : pi.activities) {
                String n = a.name.toLowerCase(Locale.ROOT);
                if (a.exported && (n.contains("music") || n.contains("a2dp") || n.contains("audio") || n.contains("media"))) {
                    try {
                        startActivity(new Intent().setClassName(phone, a.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        return true;
                    } catch (Exception ignored) { }
                }
            }
        } catch (Exception ignored) { }
        return launchPackage(phone);
    }

    private final MetaReceiver metaReceiver = new MetaReceiver();

    /**
     * Las mismas señales que usa el launcher original del radio:
     *  - Música local avisa canción, estado y progreso con update.widget.*
     *  - Radio FM avisa la frecuencia con com.android.radio.widget.freq_volue
     */
    private boolean localMusicPlaying;
    private final BroadcastReceiver widgetReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i.getAction() == null ? "" : i.getAction();
            switch (a) {
                case "update.widget.songname": {
                    localMusicPlaying = i.getBooleanExtra("PlayState", localMusicPlaying);
                    setLocalSong(i.getStringExtra("curplaysong"), localMusicPlaying);
                    break;
                }
                case "update.widget.playbtnstate": {
                    localMusicPlaying = i.getBooleanExtra("PlayState", false);
                    CarState.Now n = findNow(LOCALMUSIC);
                    if (n != null) CarState.setNow(LOCALMUSIC, n.title, n.text, localMusicPlaying);
                    CarState.log("música local " + (localMusicPlaying ? "sonando" : "en pausa"));
                    break;
                }
                case "update.widget.update_proBar": {
                    CarState.localDur = i.getIntExtra("proBarmax", 0);
                    CarState.localPos = i.getIntExtra("proBarvalue", 0);
                    CarState.localPosAt = SystemClock.elapsedRealtime();
                    if (findNow(LOCALMUSIC) == null) setLocalSong(i.getStringExtra("curplaysong"), true);
                    break;
                }
                case "com.android.radio.widget.freq_volue": {
                    String f = i.getStringExtra("freqstr");
                    if (f == null) break;
                    f = f.trim().replace("MHZ", "MHz").replace("KHZ", "kHz");
                    if (f.matches("\\d+\\.\\d0 MHz")) f = f.replaceAll("0 MHz$", " MHz");
                    String band = i.getStringExtra("fmoram");
                    CarState.radioFreq = (band == null ? "FM" : band) + " " + f;
                    CarState.log("radio frecuencia " + CarState.radioFreq);
                    CarState.setNow(CarState.FM, CarState.radioFreq, "Radio " + (band == null ? "FM" : band), true);
                    break;
                }
            }
        }
    };

    // ---------- Menú oculto: señales del CAN bus (mantener presionada la velocidad) ----------

    private static final String[] CAN_ACTIONS = {
            "xy.auto.canbus.speed", "com.xygala.canbus.tata.speed", "com.gps.broadcasereceiver.MYRECEIVER",
            "xy.auto.canbus.light", "xy.xygala.lamplet", "xy.auto.canbus.battery"};
    /** Última señal recibida por acción: texto de sus datos y hora. */
    private final java.util.Map<String, String> canData = new java.util.LinkedHashMap<>();
    private final java.util.Map<String, Long> canTime = new java.util.HashMap<>();
    private final java.util.Map<String, Integer> canCount = new java.util.HashMap<>();

    private final BroadcastReceiver canReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (a == null) return;
            StringBuilder b = new StringBuilder();
            android.os.Bundle e = i.getExtras();
            if (e != null) for (String k : e.keySet()) {
                if (b.length() > 0) b.append(", ");
                b.append(k).append('=').append(e.get(k));
            }
            canData.put(a, b.length() == 0 ? "(sin datos)" : b.toString());
            canTime.put(a, SystemClock.elapsedRealtime());
            Integer n = canCount.get(a);
            canCount.put(a, n == null ? 1 : n + 1);
        }
    };

    private static int intExtraOf(String data, String key) {
        if (data == null) return Integer.MIN_VALUE;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b" + key + "=(-?\\d+)").matcher(data);
        return m.find() ? Integer.parseInt(m.group(1)) : Integer.MIN_VALUE;
    }

    private CharSequence canReport() {
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder();
        long nowT = SystemClock.elapsedRealtime();
        String[][] groups = {
                {"VELOCIDAD", "xy.auto.canbus.speed", "speed", "com.xygala.canbus.tata.speed", "", "com.gps.broadcasereceiver.MYRECEIVER", "GPS_CURRENT_SPEED"},
                {"LUCES", "xy.auto.canbus.light", "light", "xy.xygala.lamplet", ""},
                {"BATERÍA", "xy.auto.canbus.battery", "battery"}};
        for (String[] g : groups) {
            b.append(g[0]).append('\n');
            for (int k = 1; k + 1 < g.length + 1 && k < g.length; k += 2) {
                String act = g[k], key = g[k + 1];
                String data = canData.get(act);
                boolean on = false;
                String value;
                if (data == null) value = "sin señal";
                else {
                    int v = key.isEmpty() ? Integer.MIN_VALUE : intExtraOf(data, key);
                    on = v == Integer.MIN_VALUE || v > 0;
                    value = (v == Integer.MIN_VALUE ? data : String.valueOf(v))
                            + "   · hace " + ((nowT - canTime.get(act)) / 1000) + " s · " + canCount.get(act) + " avisos";
                }
                int start = b.length();
                b.append("  ● ");
                int color = data == null ? 0xFF555555 : on ? 0xFF4CD964 : 0xFFFF9500;
                b.setSpan(new android.text.style.ForegroundColorSpan(color), start, b.length(), 0);
                b.append(value).append('\n');
                int s2 = b.length();
                b.append("      ").append(act).append('\n');
                b.setSpan(new android.text.style.ForegroundColorSpan(0xFF888888), s2, b.length(), 0);
                b.setSpan(new android.text.style.RelativeSizeSpan(0.8f), s2, b.length(), 0);
            }
            b.append('\n');
        }
        b.append("Verde = activa / con valor · Naranja = llega en 0 · Gris = nunca llegó");
        return b;
    }

    private void showCanDebug() {
        TextView tv = new TextView(this);
        tv.setTextSize(17);
        tv.setTextColor(0xFFEEEEEE);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        tv.setPadding(pad, pad / 2, pad, 0);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(tv);
        AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Señales del CAN bus (en vivo)")
                .setView(sv)
                .setPositiveButton("Cerrar", null)
                .create();
        Runnable tick = new Runnable() {
            @Override public void run() {
                if (!d.isShowing()) return;
                tv.setText(canReport());
                main.postDelayed(this, 500);
            }
        };
        d.setOnShowListener(x -> main.post(tick));
        d.show();
    }

    private static CarState.Now findNow(String pkg) {
        CarState.Now best = CarState.bestNowPlaying();
        if (best != null && best.pkg.equals(pkg)) return best;
        return CarState.get(pkg);
    }

    private void setLocalSong(String file, boolean playing) {
        if (file == null || file.trim().isEmpty()) return;
        String name = file.trim().replaceAll("(?i)\\.(mp3|flac|wav|m4a|aac|ogg|wma|ape)$", "");
        String title = name, artist = "Música local";
        int dash = name.indexOf(" - ");
        if (dash > 0) { artist = name.substring(0, dash).trim(); title = name.substring(dash + 3).trim(); }
        CarState.setNow(LOCALMUSIC, title, artist, playing);
    }

    /** Muestra lo que el launcher ve de otras apps, para afinar la detección sin cable. */
    private void showDiagnostics() {
        StringBuilder b = new StringBuilder();
        b.append("Acceso a avisos: ").append(listenerEnabled() ? "sí" : "no").append("\n");
        b.append("Sesión multimedia: ").append(controller == null ? "ninguna" : controller.getPackageName()).append("\n");
        b.append("Botón Música: ").append(prefs.getString(SLOT_MUSIC, "-")).append("\n");
        b.append("Botón Radio: ").append(prefs.getString(SLOT_RADIO, "-")).append("\n");
        b.append("\n");
        b.append("Últimos avisos y señales:\n");
        for (String line : CarState.recentLog()) b.append("• ").append(line).append("\n");
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Diagnóstico de música")
                .setMessage(b.toString())
                .setPositiveButton("Cerrar", null)
                .setNegativeButton("Más…", (d, w) -> showMoreTools())
                .show();
    }

    private void showMoreTools() {
        String[] items = {"Señales de la radio", "Ajustes del sistema con FM/radio", "Exportar apps de Radio, Música y launcher original"};
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Herramientas")
                .setItems(items, (d, w) -> {
                    if (w == 0) showAppSignals();
                    else if (w == 1) showRadioSettings();
                    else exportApks();
                })
                .show();
    }

    /** Muchos radios guardan la frecuencia actual en los ajustes del sistema. */
    private void showRadioSettings() {
        StringBuilder b = new StringBuilder();
        for (String table : new String[]{"system", "global", "secure"}) {
            try (android.database.Cursor c = getContentResolver().query(
                    android.net.Uri.parse("content://settings/" + table), new String[]{"name", "value"}, null, null, null)) {
                while (c != null && c.moveToNext()) {
                    String n = c.getString(0), v = c.getString(1);
                    if (n == null) continue;
                    String l = n.toLowerCase(Locale.ROOT);
                    if (l.contains("fm") || l.contains("radio") || l.contains("freq") || l.contains("band")
                            || l.contains("tuner") || l.contains("music") || l.contains("source") || l.contains("audio_mode"))
                        b.append(table).append(" · ").append(n).append(" = ").append(v).append("\n");
                }
            } catch (Exception e) {
                b.append(table).append(": sin acceso\n");
            }
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Ajustes con FM / radio")
                .setMessage(b.length() == 0 ? "No encontré ninguno." : b.toString())
                .setPositiveButton("Cerrar", null)
                .show();
    }

    /**
     * Copia los APK de Radio y Música (en segundo plano, para no congelar el launcher):
     *  1) directo a cada memoria USB/SD conectada, en Android/data/com.vitara.launcher/files
     *  2) a Descargas/VitaraLauncher
     */
    private void exportApks() {
        android.app.ProgressDialog pd = new android.app.ProgressDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert);
        pd.setMessage("Copiando apps… no apagues el radio");
        pd.setCancelable(false);
        pd.show();
        new Thread(() -> {
            StringBuilder b = new StringBuilder();
            java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
            set.add(prefs.getString(SLOT_RADIO, null));
            set.add(prefs.getString(SLOT_MUSIC, null));
            set.add("com.acloud.stub.extradio");
            // Launcher del fabricante: sabe controlar Música local y la Radio, así que nos interesa estudiarlo.
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            for (android.content.pm.ResolveInfo r : getPackageManager().queryIntentActivities(home, 0))
                if (!getPackageName().equals(r.activityInfo.packageName)) set.add(r.activityInfo.packageName);
            set.remove(null);
            String[] pkgs = set.toArray(new String[0]);
            java.io.File[] dirs = getExternalFilesDirs(null);
            for (String pkg : pkgs) {
                if (pkg == null) continue;
                String src;
                try { src = getPackageManager().getApplicationInfo(pkg, 0).sourceDir; }
                catch (Exception e) { b.append("✗ ").append(pkg).append(": no instalada\n"); continue; }
                java.io.File f = new java.io.File(src);
                b.append("▶ ").append(pkg).append(" (").append(f.length() / 1024 / 1024).append(" MB)\n");
                // 1) memorias externas (USB / SD): la carpeta propia de la app no necesita permisos
                if (dirs != null) for (java.io.File d : dirs) {
                    if (d == null) continue;
                    try {
                        d.mkdirs();
                        java.io.File out = new java.io.File(d, pkg + ".apk");
                        copy(new java.io.FileInputStream(f), new java.io.FileOutputStream(out));
                        b.append("   ✓ ").append(out.getAbsolutePath()).append("\n");
                    } catch (Throwable e) {
                        b.append("   ✗ ").append(d.getAbsolutePath()).append(": ").append(e.getClass().getSimpleName()).append("\n");
                    }
                }
                // 2) Descargas
                try {
                    android.content.ContentValues cv = new android.content.ContentValues();
                    cv.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, pkg + ".apk");
                    cv.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream");
                    cv.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Download/VitaraLauncher");
                    android.net.Uri uri = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                    if (uri == null) throw new java.io.IOException("sin acceso a Descargas");
                    copy(new java.io.FileInputStream(f), getContentResolver().openOutputStream(uri));
                    b.append("   ✓ Descargas/VitaraLauncher\n");
                } catch (Throwable e) {
                    b.append("   ✗ Descargas: ").append(e.getClass().getSimpleName()).append("\n");
                }
            }
            b.append("\nSi tienes una memoria USB conectada, los archivos quedan en ella dentro de Android › data › com.vitara.launcher › files.");
            main.post(() -> {
                try { pd.dismiss(); } catch (Exception ignored) { }
                new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Exportar apps")
                        .setMessage(b.toString())
                        .setPositiveButton("Cerrar", null)
                        .show();
            });
        }).start();
    }

    private static void copy(java.io.InputStream in, java.io.OutputStream out) throws java.io.IOException {
        try (java.io.InputStream i = in; java.io.OutputStream o = out) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = i.read(buf)) > 0) o.write(buf, 0, n);
        }
    }

    /** Lista las órdenes que declaran las apps de Radio y Música (para controlarlas desde aquí). */
    private void showAppSignals() {
        StringBuilder b = new StringBuilder();
        for (String pkg : new String[]{prefs.getString(SLOT_RADIO, null), prefs.getString(SLOT_MUSIC, null)}) {
            if (pkg == null) continue;
            b.append("▶ ").append(pkg).append("\n");
            try {
                String apk = getPackageManager().getApplicationInfo(pkg, 0).sourceDir;
                for (String t : ManifestStrings.read(apk)) {
                    String l = t.toLowerCase(Locale.ROOT);
                    if (!t.contains(".") || t.startsWith("android.permission") || t.contains("/") || t.length() > 80) continue;
                    if (l.contains("action") || l.contains("radio") || l.contains("music") || l.contains("media")
                            || l.contains("key") || l.contains("fm") || l.contains("play"))
                        b.append(t).append("\n");
                }
            } catch (Exception e) {
                b.append("(no se pudo leer: ").append(e.getClass().getSimpleName()).append(")\n");
            }
            b.append("\n");
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Señales de Radio y Música")
                .setMessage(b.toString())
                .setPositiveButton("Cerrar", null)
                .show();
    }

    private void updateProgress() {
        updateProgressBar();
        eq.setFraction(progress.getProgress() / 1000f);
    }

    private void updateProgressBar() {
        CarState.Now cur = CarState.bestNowPlaying();
        boolean sessionPlaying = controller != null && controller.getPlaybackState() != null
                && controller.getPlaybackState().getState() == PlaybackState.STATE_PLAYING;
        if (!sessionPlaying && cur != null && LOCALMUSIC.equals(cur.pkg) && CarState.localDur > 0) {
            long pos = CarState.localPos + (localMusicPlaying ? SystemClock.elapsedRealtime() - CarState.localPosAt : 0);
            progress.setProgress((int) Math.max(0, Math.min(1000, pos * 1000 / CarState.localDur)));
            return;
        }
        if (controller == null) { progress.setProgress(0); return; }
        MediaMetadata m = controller.getMetadata();
        PlaybackState st = controller.getPlaybackState();
        long dur = m == null ? 0 : m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (st == null || dur <= 0) { progress.setProgress(0); return; }
        long pos = st.getPosition();
        if (st.getState() == PlaybackState.STATE_PLAYING) {
            pos += (long) ((SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime()) * st.getPlaybackSpeed());
        }
        progress.setProgress((int) Math.max(0, Math.min(1000, pos * 1000 / dur)));
    }

    private boolean localPlaying = true;
    /** Última vez que la sesión multimedia (Bluetooth, Spotify...) estuvo sonando. */
    private long sessionPlayingAt;

    private boolean sessionIsActive() {
        if (controller == null) return false;
        PlaybackState st = controller.getPlaybackState();
        if (st != null && st.getState() == PlaybackState.STATE_PLAYING) return true;
        return sessionPlayingAt > 0 && sessionPlayingAt >= CarState.lastPlayingAt;
    }

    private void mediaAction(int keyCode) {
        PlaybackState st0 = controller == null ? null : controller.getPlaybackState();
        boolean sessionActive = controller != null && st0 != null && st0.getState() != PlaybackState.STATE_NONE
                && st0.getState() != PlaybackState.STATE_STOPPED;
        CarState.Now now = CarState.bestNowPlaying();
        // La fuente que sonó más recientemente manda: pausar o adelantar rápido el Bluetooth
        // (que queda un momento en pausa o cargando) ya no le pasa el control a Música local.
        boolean useNotification = now != null && !sessionIsActive();

        if (!useNotification && controller != null) {
            MediaController.TransportControls tc = controller.getTransportControls();
            if (keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) tc.skipToNext();
            else if (keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS) tc.skipToPrevious();
            else if (st0 != null && st0.getState() == PlaybackState.STATE_PLAYING) tc.pause();
            else tc.play();
            return;
        }

        // 0) Música local y Radio FM del radio: sus órdenes internas (sacadas de sus APK).
        if (now != null && controlAcloud(now.pkg, keyCode)) {
            updateMedia();
            return;
        }
        // 1) Botones del propio aviso de la app.
        if (now != null && (fireNotificationAction(now.pkg, keyCode) || fireRemoteViewButton(now.pkg, keyCode))) {
            if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) { localPlaying = !localPlaying; updateMedia(); }
            return;
        }
        // 2) Orden clásica de reproductores Android.
        String cmd = keyCode == KeyEvent.KEYCODE_MEDIA_NEXT ? "next"
                : keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS ? "previous" : "togglepause";
        Intent i = new Intent("com.android.music.musicservicecommand").putExtra("command", cmd);
        if (now != null) i.setPackage(now.pkg);
        sendBroadcast(i);
        // 3) Tecla multimedia del sistema: solo si no hay otra sesión (si no, la recibe el Bluetooth).
        if (controller == null) {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
        } else {
            CarState.log("no envío tecla multimedia: la recibiría " + controller.getPackageName());
        }
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) { localPlaying = !localPlaying; updateMedia(); }
    }

    /** Animación al pulsar (se encoge, rebota y se desliza hacia la dirección) + vibración propia del botón. */
    private void pressFx(View v, long[] pattern, float dir) {
        v.animate().cancel();
        v.setScaleX(1f); v.setScaleY(1f); v.setTranslationX(0f);
        v.animate().scaleX(0.86f).scaleY(0.86f).translationX(dir * 10f).setDuration(70)
                .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).translationX(0f).setDuration(260)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(3f)).start())
                .start();
        clickSound(dir);
    }

    /** Clic distinto por botón: anterior = tono grave, play = doble tono medio, siguiente = tono agudo. */
    private void clickSound(float dir) {
        new Thread(() -> {
            try {
                int rate = 22050;
                double[][] beeps = dir < 0 ? new double[][]{{520, 35}}
                        : dir > 0 ? new double[][]{{1250, 35}}
                        : new double[][]{{820, 25}, {0, 35}, {820, 25}};
                int total = 0;
                for (double[] b : beeps) total += (int) (rate * b[1] / 1000);
                short[] pcm = new short[total];
                int k = 0;
                for (double[] b : beeps) {
                    int n = (int) (rate * b[1] / 1000);
                    for (int i = 0; i < n; i++, k++) {
                        double env = Math.min(1, Math.min(i, n - i) / (rate * 0.004)); // sin chasquidos
                        pcm[k] = b[0] == 0 ? 0 : (short) (Math.sin(2 * Math.PI * b[0] * i / rate) * env * 9000);
                    }
                }
                android.media.AudioTrack t = new android.media.AudioTrack.Builder()
                        .setAudioAttributes(new android.media.AudioAttributes.Builder()
                                .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                        .setAudioFormat(new android.media.AudioFormat.Builder()
                                .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(rate).setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build())
                        .setBufferSizeInBytes(pcm.length * 2)
                        .setTransferMode(android.media.AudioTrack.MODE_STATIC).build();
                t.write(pcm, 0, pcm.length);
                t.play();
                Thread.sleep(total * 1000L / rate + 150);
                t.release();
            } catch (Throwable ignored) { }
        }).start();
    }

    private static final String LOCALMUSIC = "com.acloud.stub.localmusic";

    private static boolean isRadio(String pkg) {
        return pkg != null && (pkg.equals(CarState.FM) || (pkg.startsWith("com.acloud.stub.") && pkg.contains("radio")));
    }

    private boolean canControl(String pkg) {
        if (LOCALMUSIC.equals(pkg)) return true;
        if (isRadio(pkg)) {
            try { getPackageManager().getApplicationInfo(CarState.FM, 0); return true; } catch (Exception e) { return false; }
        }
        return false;
    }

    /**
     * Música local: su servicio XYPlayerService acepta las órdenes del widget de CD
     * (xy.cdwidget.play / pause / next / prev). Radio FM (extradio): escucha
     * xy.android.fm_scan_next / fm_scan_prev y la tecla multimedia en su receptor.
     */
    private boolean controlAcloud(String pkg, int keyCode) {
        try {
            if (LOCALMUSIC.equals(pkg)) {
                // Igual que el launcher original: orden de widget al servicio de Música local.
                String a = keyCode == KeyEvent.KEYCODE_MEDIA_NEXT ? "xy.cdwidget.next"
                        : keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS ? "xy.cdwidget.prev"
                        : localMusicPlaying ? "xy.cdwidget.pause" : "xy.cdwidget.play";
                Intent i = new Intent(a).setClassName(LOCALMUSIC, "com.acloud.stub.service.XYPlayerService");
                boolean ok;
                try { ok = startForegroundService(i) != null; } catch (Exception e) { ok = startService(i) != null; }
                if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                    localMusicPlaying = !localMusicPlaying;
                    CarState.Now n = findNow(LOCALMUSIC);
                    if (n != null) CarState.setNow(LOCALMUSIC, n.title, n.text, localMusicPlaying);
                }
                CarState.log("música local ← " + a + (ok ? "" : " (servicio no encontrado)"));
                return ok;
            }
            if (isRadio(pkg)) {
                if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                    CarState.Now n = findNow(CarState.FM);
                    if (n != null && n.playing) {
                        fmService("fmradio.turnoff");
                        CarState.setNow(CarState.FM, n.title, n.text, false);
                    } else {
                        resumeRadio();
                    }
                } else {
                    fmService(keyCode == KeyEvent.KEYCODE_MEDIA_NEXT ? "fmradio.seek.next" : "fmradio.seek.previous");
                }
                return true;
            }
        } catch (Exception e) {
            CarState.log("control " + pkg + " falló: " + e);
        }
        return false;
    }

    /**
     * Radio FM solo se vuelve a encender al abrir su pantalla. La abrimos y, cuando ya sintonizó,
     * volvemos al launcher para que el cambio se sienta como un "play".
     */
    private void resumeRadio() {
        Intent i = getPackageManager().getLaunchIntentForPackage(CarState.FM);
        if (i == null) i = new Intent(Intent.ACTION_MAIN).setClassName(CarState.FM, "com.android.fmradio.FmMainActivity");
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            CarState.log("radio ← encender");
            CarState.Now n = CarState.get(CarState.FM);
            if (n != null) CarState.setNow(CarState.FM, n.title, n.text, true);
            main.postDelayed(() -> startActivity(new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)), 2500);
        } catch (Exception e) {
            CarState.log("radio ← encender falló: " + e);
        }
    }

    /** Las mismas órdenes que usan los botones del aviso de Radio FM. */
    private void fmService(String action) {
        boolean ok = false;
        try { ok = startService(new Intent(action).setClassName(CarState.FM, "com.android.fmradio.FmService")) != null; }
        catch (Exception e) { CarState.log("radio ← " + action + " falló: " + e); }
        CarState.log("radio ← " + action + (ok ? "" : " (servicio no encontrado)"));
    }

    /**
     * Muchas apps de radio de carro (como Música local) dibujan su propio aviso con botones
     * que no aparecen como "acciones". Inflamos ese aviso de forma invisible y pulsamos el botón.
     */
    private boolean fireRemoteViewButton(String pkg, int keyCode) {
        android.widget.RemoteViews rv = CarState.views(pkg);
        if (rv == null) return false;
        List<View> buttons = new ArrayList<>();
        List<String> names = new ArrayList<>();
        try {
            View root = rv.apply(this, new android.widget.FrameLayout(this));
            collectClickable(root, buttons);
            android.content.res.Resources res = createPackageContext(pkg, 0).getResources();
            for (View b : buttons) {
                String n = "";
                try { if (b.getId() != View.NO_ID) n = res.getResourceEntryName(b.getId()); } catch (Exception ignored) { }
                names.add(n.toLowerCase(Locale.ROOT));
            }
        } catch (Exception e) {
            CarState.log("no se pudo leer el aviso de " + pkg + ": " + e.getClass().getSimpleName());
            return false;
        }
        CarState.log("botones dibujados de " + pkg + ": " + names);
        String[] words = keyCode == KeyEvent.KEYCODE_MEDIA_NEXT ? new String[]{"next", "nxt", "forward", "ff", "down"}
                : keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS ? new String[]{"prev", "pre", "last", "back", "rew", "up"}
                : new String[]{"play", "pause", "toggle", "pp", "start"};
        View pick = null;
        for (int i = 0; i < buttons.size() && pick == null; i++)
            for (String w : words) if (names.get(i).contains(w)) { pick = buttons.get(i); break; }
        if (pick == null && buttons.size() >= 3) {
            int idx = keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS ? 0 : keyCode == KeyEvent.KEYCODE_MEDIA_NEXT ? 2 : 1;
            pick = buttons.get(idx);
        }
        if (pick == null) return false;
        boolean ok = pick.performClick();
        CarState.log("toque en botón del aviso de " + pkg + ": " + names.get(buttons.indexOf(pick)) + " → " + ok);
        return ok;
    }

    private static void collectClickable(View v, List<View> out) {
        if (v.hasOnClickListeners()) out.add(v);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectClickable(g.getChildAt(i), out);
        }
    }

    private boolean fireNotificationAction(String pkg, int keyCode) {
        android.app.Notification.Action[] acts = CarState.actions(pkg);
        if (acts == null || acts.length == 0) return false;
        String[] words = keyCode == KeyEvent.KEYCODE_MEDIA_NEXT ? new String[]{"next", "sig", "adelante", "forward", "▶▶", ">>"}
                : keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS ? new String[]{"prev", "ant", "atrás", "atras", "back", "<<"}
                : new String[]{"pause", "pausa", "play", "repro", "detener", "stop"};
        android.app.Notification.Action pick = null;
        for (android.app.Notification.Action a : acts) {
            String t = a.title == null ? "" : a.title.toString().toLowerCase(Locale.ROOT);
            for (String w : words) if (t.contains(w)) { pick = a; break; }
            if (pick != null) break;
        }
        if (pick == null && acts.length >= 3) {
            // Orden típico de los avisos de música: anterior, reproducir/pausa, siguiente.
            int idx = keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS ? 0 : keyCode == KeyEvent.KEYCODE_MEDIA_NEXT ? 2 : 1;
            if (acts.length >= 4 && keyCode != KeyEvent.KEYCODE_MEDIA_PREVIOUS) idx++; // a veces el 1.º es "favorito"
            pick = acts[Math.min(idx, acts.length - 1)];
        }
        if (pick == null || pick.actionIntent == null) return false;
        try {
            pick.actionIntent.send();
            CarState.log("botón enviado a " + pkg + ": " + pick.title);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- ruta

    @Override
    public void onNavChanged() {
        updateMedia();
        setMapsDot(listenerEnabled() && CarState.navActive);
        if (!listenerEnabled()) {
            car.setTurn(0);
            routeCard.setVisibility(View.VISIBLE);
            routeIcon.setScaleX(1f);
            routeIcon.setImageResource(R.drawable.ic_nav);
            routeTitle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 30);
            routeTitle.setText("Activar");
            routeText.setText("Permite leer avisos para ver la música y la ruta");
            routeSub.setText("");
            routeEta.setVisibility(View.GONE);
            routeDist.setVisibility(View.GONE);
        } else if (CarState.navActive) {
            routeCard.setVisibility(View.VISIBLE);
            showRoute(CarState.navTitle, CarState.navText, CarState.navSub);
        } else {
            car.setTurn(0);
            routeCard.setVisibility(View.GONE);
            routeEta.setVisibility(View.GONE);
            routeDist.setVisibility(View.GONE);
        }
    }

    /** Punto verde sobre el acceso de Mapas mientras hay una ruta activa. */
    private void setMapsDot(boolean on) {
        if (mapsDot != null && mapsDot == on) return;
        mapsDot = on;
        Drawable icon = getDrawable(R.drawable.ic_maps);
        if (on) {
            Drawable dot = getDrawable(R.drawable.dot_maps);
            android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(new Drawable[]{icon, dot});
            int w = icon.getIntrinsicWidth(), h = icon.getIntrinsicHeight();
            int d = dot.getIntrinsicWidth();
            ld.setLayerInset(1, w - d + d / 3, -d / 3, -d / 3, h - d + d / 3);
            icon = ld;
        }
        icon.setBounds(0, 0, icon.getIntrinsicWidth(), icon.getIntrinsicHeight());
        railMaps.setCompoundDrawables(null, icon, null, null);
    }

    private static final java.util.regex.Pattern TIME = java.util.regex.Pattern.compile("\\b(\\d{1,2}:\\d{2})\\b");
    private static final java.util.regex.Pattern ETA = java.util.regex.Pattern.compile(
            "(?i)\\b(\\d{1,2}):(\\d{2})\\s*([ap]\\.?\\s*m\\.?)?");
    private static final java.util.regex.Pattern DIST = java.util.regex.Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(km|m)\\b");

    /**
     * Ruta compacta: distancia en grande, maniobra corta + calle abreviada,
     * y abajo la hora de llegada y la distancia restante con íconos.
     */
    private void showRoute(String rawTitle, String rawText, String rawSub) {
        String title = rawTitle == null ? "" : rawTitle.trim();
        String text = rawText == null ? "" : rawText.trim();
        String sub = rawSub == null ? "" : rawSub.trim();
        String instr = "", extra = "";
        String[] parts = title.split("\\s+[•·|]\\s+", 2);
        String[] lines = text.split("\\s*\\n\\s*");
        if (parts.length == 2) {
            title = parts[0];
            instr = parts[1];
            // OsmAnd: 1.ª línea = maniobra completa con calle (+ distancia a la siguiente),
            // 2.ª línea = "591 m • <1 min • 2:32 p. m. • 0 km/h".
            int dataFrom = 0;
            if (lines.length > 0 && lines[0].matches("(?s).*[A-Za-zÁÉÍÓÚáéíóúñ]{3,}.*")
                    && !TIME.matcher(lines[0]).find()) {
                String full = lines[0].replaceAll("\\s*\\d+(?:[.,]\\d+)?\\s*(km|m)\\s*$", "").trim();
                if (full.length() >= instr.length()) instr = full;
                dataFrom = 1;
            }
            StringBuilder d = new StringBuilder();
            for (int i = dataFrom; i < lines.length; i++) d.append(lines[i]).append(" • ");
            extra = d + sub;
        }
        else if (TIME.matcher(text).find() && !text.matches(".*[a-zA-Z]{5,}.*")) { extra = text + " " + sub; }
        else { instr = text; extra = sub; }

        // "Gira a la derecha en" + "Av. Francisco de Orellana" llegan separados en algunas apps.
        if (instr.matches("(?is).*\\b(en|hacia|por|a|onto|on|toward)\\s*$")) {
            StringBuilder street = new StringBuilder(), rest = new StringBuilder();
            for (String seg : extra.split("\\s*[•·|\\n]\\s*")) {
                if (seg.trim().isEmpty()) continue;
                boolean data = TIME.matcher(seg).find() || DIST.matcher(seg).find() || seg.matches(".*\\d.*");
                if (!data && street.length() == 0) street.append(seg.trim()); else rest.append(seg).append(" • ");
            }
            if (street.length() > 0) { instr = instr.trim() + " " + street; extra = rest.toString(); }
        }
        // Si el título es la maniobra y no la distancia (Google Maps/Waze lo hacen al revés), lo intercambiamos.
        if (!DIST.matcher(title).lookingAt() && DIST.matcher(instr).lookingAt()) { String t = title; title = instr; instr = t; }

        routeTitle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, title.length() > 12 ? 26 : 40);
        routeTitle.setText(title);
        routeText.setText(shortInstruction(instr));

        java.util.regex.Matcher tm = ETA.matcher(extra), dm = DIST.matcher(extra);
        String eta = null;
        if (tm.find()) {
            int h = Integer.parseInt(tm.group(1));
            String ampm = tm.group(3) == null ? "" : tm.group(3).replaceAll("[^ap]", "");
            if (ampm.equals("p") && h < 12) h += 12;
            if (ampm.equals("a") && h == 12) h = 0;
            eta = h + ":" + tm.group(2);
        }
        // Tiempo restante del recorrido ("<1 min", "12 min", "1 h 5 min"): más útil que la hora de llegada.
        java.util.regex.Matcher dur = java.util.regex.Pattern.compile(
                "(?i)(<\\s*)?(\\d+\\s*h(?:\\s*\\d+\\s*min)?|\\d+\\s*min)").matcher(extra);
        if (dur.find()) eta = (dur.group(1) != null ? "<" : "") + dur.group(2).replaceAll("\\s+", " ").trim();
        // Distancia total que falta: la mayor del renglón de datos (no la de la próxima maniobra).
        String dist = null;
        double best = -1;
        while (dm.find()) {
            if (extra.regionMatches(true, dm.end(), "/h", 0, 2)) continue; // velocidad "0 km/h"
            double v = Double.parseDouble(dm.group(1).replace(',', '.')) * (dm.group(2).equalsIgnoreCase("km") ? 1000 : 1);
            if (v > best) { best = v; dist = dm.group(1) + " " + dm.group(2); }
        }
        if (dist != null && title.replaceAll("\\s+", "").equalsIgnoreCase(dist.replaceAll("\\s+", ""))) dist = null;
        routeEta.setText(eta);
        routeEta.setVisibility(eta == null ? View.GONE : View.VISIBLE);
        routeDist.setText(dist);
        routeDist.setVisibility(dist == null ? View.GONE : View.VISIBLE);
        routeSub.setText(eta == null && dist == null ? extra.trim() : "");

        int dir = directionOf(instr + " " + rawTitle);
        int t = upcomingTurn((rawTitle == null ? "" : rawTitle) + " " + text + " " + sub);
        Drawable d = null;
        try { if (CarState.navIcon != null) d = CarState.navIcon.loadDrawable(this); } catch (Exception ignored) { }
        routeIcon.setScaleX(1f);
        if (d != null) routeIcon.setImageDrawable(d);
        else {
            routeIcon.setImageResource(R.drawable.ic_turn);
            if (dir < 0) routeIcon.setScaleX(-1f);
        }
        car.setTurn(t);
    }

    /** "Gira a la izquierda en Avenida Francisco de Orellana" → "Gira · Av. Francisco de Orellana". */
    static String shortInstruction(String s) {
        if (s == null) return "";
        String r = s.trim();
        r = r.replaceAll("(?i)\\b(ligeramente|levemente|un poco|bruscamente|pronunciadamente)\\s+", "");
        r = r.replaceAll("(?i)\\s*\\b(a|hacia)\\s+(la|tu|su)\\s+(izquierda|derecha)\\b", "");
        r = r.replaceAll("(?i)\\s*\\ba mano (izquierda|derecha)\\b", "");
        r = r.replaceAll("(?i)\\s*\\b(left|right)\\b", "");
        String[][] ab = {{"Avenida", "Av."}, {"Calle", "C."}, {"Carrera", "Cra."}, {"Carretera", "Ctra."},
                {"Autopista", "Autop."}, {"Boulevard", "Blvd."}, {"Bulevar", "Blvd."}, {"Pasaje", "Psje."},
                {"Diagonal", "Diag."}, {"Transversal", "Tv."}, {"Panamericana", "Panam."}, {"Doctor", "Dr."},
                {"General", "Gral."}, {"Presidente", "Pdte."}, {"Santa", "Sta."}, {"San ", "S. "}};
        for (String[] p : ab) r = r.replaceAll("(?i)\\b" + p[0], p[1]);
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?i)^(.*?)\\s+(?:en|hacia|por|onto|on|toward|towards)\\s+(?:la\\s+|el\\s+)?(.+)$").matcher(r);
        if (m.find() && m.group(1).length() <= 30) r = m.group(1).trim() + " · " + m.group(2).trim();
        return r.replaceAll("\\s{2,}", " ").trim();
    }

    static int directionOf(String s) {
        if (s == null) return 0;
        String l = s.toLowerCase(Locale.ROOT);
        return l.contains("izquierda") || l.contains("left") ? -1
                : l.contains("derecha") || l.contains("right") ? 1 : 0;
    }

    /** -1 izquierda, 1 derecha, 0 nada: solo si el giro está a pocos metros (≤ 150 m). */
    static int upcomingTurn(String s) {
        if (s == null) return 0;
        String l = s.toLowerCase(Locale.ROOT);
        int dir = directionOf(l);
        if (dir == 0) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d+(?:[.,]\\d+)?)\\s*(km|m|ft|pies)\\b").matcher(l);
        if (!m.find()) return 0;
        float n = Float.parseFloat(m.group(1).replace(',', '.'));
        String u = m.group(2);
        float meters = u.equals("km") ? n * 1000f : (u.equals("ft") || u.equals("pies")) ? n * 0.3048f : n;
        return meters <= 150f ? dir : 0;
    }

    private void onRouteClick() {
        if (!listenerEnabled()) {
            try {
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        } else if (CarState.navActive && CarState.navPkg != null && launchPackage(CarState.navPkg)) {
            // abierto
        } else {
            openSlot(SLOT_MAPS);
        }
    }

    // ---------------------------------------------------------------- refresco cada segundo

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (SystemClock.elapsedRealtime() - lastFix > 5000) { speed.setText("--"); car.setSpeed(-1); }
            watchdog();
            updateProgress();
            main.postDelayed(this, 1000);
        }
    };

    // ---------------------------------------------------------------- accesos directos

    private void setupRail(int id, String slot) {
        View v = findViewById(id);
        v.setOnClickListener(x -> openSlot(slot));
        v.setOnLongClickListener(x -> { pickAppFor(slot); return true; });
    }

    private void openSlot(String slot) {
        // Al abrir la Radio mostramos su emisora aunque no se cambie (antes lo hacía el permiso de accesibilidad).
        if (SLOT_RADIO.equals(slot)) main.postDelayed(() -> CarState.radioChanged(this, false), 800);
        if (SLOT_MUSIC.equals(slot)) CarState.promote(LOCALMUSIC);
        String pkg = prefs.getString(slot, null);
        if (pkg != null && launchPackage(pkg)) return;
        pkg = autodetect(slot);
        if (pkg != null && launchPackage(pkg)) {
            prefs.edit().putString(slot, pkg).apply();
            syncSlots();
            return;
        }
        pickAppFor(slot);
    }

    private void syncSlots() {
        CarState.musicPkg = prefs.getString(SLOT_MUSIC, null);
        CarState.radioPkg = prefs.getString(SLOT_RADIO, null);
    }

    private String autodetect(String slot) {
        String[] prefer;
        String[] words;
        switch (slot) {
            case SLOT_RADIO:
                prefer = new String[]{};
                words = new String[]{"radio", "fm", "tuner", "收音"};
                break;
            case SLOT_MUSIC:
                prefer = new String[]{};
                words = new String[]{"música local", "musica local", "música", "musica", "music", "player", "audio"};
                break;
            case SLOT_PHONE:
                prefer = new String[]{};
                words = new String[]{"bluetooth", "teléfono", "telefono", "phone", "dialer", "bt"};
                break;
            case SLOT_MAPS:
                prefer = new String[]{"com.google.android.apps.maps", "com.waze"};
                words = new String[]{"maps", "mapas", "navi", "gps"};
                break;
            default:
                prefer = new String[]{};
                words = new String[]{"carplay", "zlink", "carlink", "autokit", "carbit", "android auto", "tlink", "easyconnect"};
        }
        PackageManager pm = getPackageManager();
        for (String p : prefer) if (pm.getLaunchIntentForPackage(p) != null) return p;
        synchronized (apps) {
            for (String w : words) {
                for (AppEntry a : apps) {
                    if (a.label.toLowerCase(Locale.ROOT).contains(w)) return a.pkg;
                }
            }
        }
        return null;
    }

    private void pickAppFor(String slot) {
        final List<AppEntry> list;
        synchronized (apps) { list = new ArrayList<>(apps); }
        if (list.isEmpty()) return;
        String[] labels = new String[list.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = list.get(i).label;
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("¿Qué app abre este botón?")
                .setItems(labels, (d, which) -> {
                    prefs.edit().putString(slot, list.get(which).pkg).apply();
                    syncSlots();
                    launchPackage(list.get(which).pkg);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private boolean launchPackage(String pkg) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return false;
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void launchComponent(AppEntry a) {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(new ComponentName(a.pkg, a.cls))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try { startActivity(i); } catch (Exception ignored) { }
    }

    // ---------------------------------------------------------------- lista de apps

    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { loadApps(); }
    };

    private void loadApps() {
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> found = pm.queryIntentActivities(q, 0);
            List<AppEntry> list = new ArrayList<>();
            for (ResolveInfo r : found) {
                if (r.activityInfo.packageName.equals(getPackageName())) continue;
                AppEntry a = new AppEntry(String.valueOf(r.loadLabel(pm)), r.activityInfo.packageName, r.activityInfo.name);
                a.icon = r.loadIcon(pm);
                list.add(a);
            }
            Collator col = Collator.getInstance(new Locale("es"));
            Collections.sort(list, (x, y) -> col.compare(x.label, y.label));
            main.post(() -> {
                synchronized (apps) { apps.clear(); apps.addAll(list); }
                adapter.notifyDataSetChanged();
            });
        }).start();
    }

    private final class AppAdapter extends BaseAdapter {
        @Override public int getCount() { return apps.size(); }
        @Override public Object getItem(int p) { return apps.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override
        public View getView(int p, View v, ViewGroup parent) {
            if (v == null) v = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_app, parent, false);
            AppEntry a = apps.get(p);
            ((ImageView) v.findViewById(R.id.icon)).setImageDrawable(a.icon);
            ((TextView) v.findViewById(R.id.label)).setText(a.label);
            return v;
        }
    }
}
