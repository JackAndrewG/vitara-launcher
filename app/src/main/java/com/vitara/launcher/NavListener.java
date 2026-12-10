package com.vitara.launcher;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Lee avisos de otras apps:
 *  - Navegación (Google Maps, Waze, Organic Maps...): próxima maniobra, calle y llegada.
 *  - Música local y Radio FM: lo que está sonando, si la app lo muestra en su aviso.
 * Además habilita el acceso a las sesiones multimedia (Bluetooth, Spotify...).
 */
public class NavListener extends NotificationListenerService {
    static final Set<String> NAV_APPS = new HashSet<>(Arrays.asList(
            "com.google.android.apps.maps", "com.google.android.apps.mapslite", "com.waze",
            "app.organicmaps", "app.comaps.google", "app.comaps.fdroid", "com.mapswithme.maps.pro", "com.here.app.maps", "com.sygic.aura",
            "net.osmand", "net.osmand.plus", "ru.yandex.yandexnavi", "com.mapfactor.navigator",
            "cz.aponia.bor3", "com.navitel"));

    private static final Set<String> IGNORE = new HashSet<>(Arrays.asList(
            "android", "com.android.systemui", "com.vitara.launcher", "com.android.vending",
            "com.google.android.gms", "com.android.providers.downloads"));

    @Override
    public void onListenerDisconnected() {
        CarState.listenerConnected = false;
        CarState.log("lector de avisos desconectado: pidiendo reconexión");
        try { requestRebind(new android.content.ComponentName(this, NavListener.class)); } catch (Exception ignored) { }
    }

    @Override
    public void onListenerConnected() {
        CarState.listenerConnected = true;
        try {
            for (StatusBarNotification s : getActiveNotifications()) handle(s);
        } catch (Exception ignored) { }
        CarState.changed();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) { handle(sbn); }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        String pkg = sbn.getPackageName();
        if (pkg.equals(CarState.navPkg) && sbn.isOngoing()) {
            CarState.navActive = false;
            CarState.changed();
        }
        if (sbn.isOngoing()) CarState.clearNow(pkg);
    }

    private void handle(StatusBarNotification sbn) {
        String pkg = sbn.getPackageName();
        if (IGNORE.contains(pkg)) return;
        Notification n = sbn.getNotification();
        Bundle e = n.extras;
        String title = str(e.getCharSequence(Notification.EXTRA_TITLE));
        String text = str(e.getCharSequence(Notification.EXTRA_TEXT));
        String big = str(e.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (big.length() > text.length()) text = big;
        String sub = str(e.getCharSequence(Notification.EXTRA_SUB_TEXT));
        CarState.log("aviso " + pkg + (sbn.isOngoing() ? " (fijo)" : "") + " | " + title + " | " + text
                + (str(e.getCharSequence(Notification.EXTRA_SUB_TEXT)).isEmpty() ? "" : " | sub: " + e.getCharSequence(Notification.EXTRA_SUB_TEXT))
                + (str(e.getCharSequence(Notification.EXTRA_INFO_TEXT)).isEmpty() ? "" : " | info: " + e.getCharSequence(Notification.EXTRA_INFO_TEXT)));

        if (NAV_APPS.contains(pkg)) {
            if (!sbn.isOngoing() || (title.isEmpty() && text.isEmpty())) return;
            CarState.navPkg = pkg;
            CarState.navTitle = title;
            CarState.navText = text;
            CarState.navSub = sub;
            CarState.navIcon = n.getLargeIcon();
            CarState.navTime = System.currentTimeMillis();
            // Solo es una ruta si trae una distancia (p. ej. "64 m"); si no, es un aviso general de la app.
            CarState.navActive = (title + " " + text).matches("(?s).*\\d+(?:[.,]\\d+)?\\s*(m|km|ft|mi)\\b.*");
            CarState.changed();
            return;
        }

        if (isMediaLike(pkg, n) && !title.isEmpty()) {
            // Algunas apps (p. ej. Música local) ponen su propio nombre como título
            // y la canción en el texto: en ese caso movemos todo un lugar.
            String label = appLabel(pkg);
            String song = title, artist = text.isEmpty() ? sub : text;
            if (!text.isEmpty() && (title.equalsIgnoreCase(label) || looksLikeAppName(title))) {
                song = text;
                artist = sub.equalsIgnoreCase(label) ? "" : sub;
            }
            CarState.setActions(pkg, n.actions);
            CarState.setViews(pkg, n.bigContentView != null ? n.bigContentView : n.contentView);
            StringBuilder acts = new StringBuilder();
            if (n.actions != null) for (Notification.Action a : n.actions) acts.append('[').append(a.title).append(']');
            if (acts.length() > 0) CarState.log("botones de " + pkg + ": " + acts);
            // Música local ya avisa canción y estado exactos por sus señales de widget: su aviso fijo
            // no debe hacerla pasar al frente (si no, le quita el turno al Bluetooth).
            if (pkg.equals("com.acloud.stub.localmusic") && CarState.get(pkg) != null) return;
            CarState.setNow(pkg, song, artist, true);
        }
    }

    private static boolean isMediaLike(String pkg, Notification n) {
        if (pkg.equals(CarState.musicPkg) || pkg.equals(CarState.radioPkg)) return true;
        if (n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return true;
        if (Notification.CATEGORY_TRANSPORT.equals(n.category)) return true;
        String p = pkg.toLowerCase(Locale.ROOT);
        boolean nameLooksMedia = p.contains("music") || p.contains("radio") || p.contains(".fm")
                || p.contains("audio") || p.contains("player") || p.contains("media");
        return nameLooksMedia && (n.flags & Notification.FLAG_ONGOING_EVENT) != 0;
    }

    private String appLabel(String pkg) {
        try {
            return String.valueOf(getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0)));
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean looksLikeAppName(String t) {
        String l = t.toLowerCase(Locale.ROOT);
        return l.equals("música local") || l.equals("musica local") || l.equals("music") || l.equals("música")
                || l.equals("musica") || l.equals("radio") || l.equals("fm") || l.equals("local music");
    }

    private static String str(CharSequence c) { return c == null ? "" : c.toString(); }
}
