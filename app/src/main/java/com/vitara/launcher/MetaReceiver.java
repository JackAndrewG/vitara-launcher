package com.vitara.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;

/**
 * Señales "metachanged" que envían muchos reproductores sin sesión multimedia
 * (incluidas varias apps de música de radios de carro).
 */
public class MetaReceiver extends BroadcastReceiver {
    private static final String[] PREFIXES = {
            "com.android.music", "com.android.music.musicservicecommand", "com.miui.player",
            "com.htc.music", "com.sec.android.app.music", "com.samsung.sec.android.MusicPlayer",
            "com.sonyericsson.music", "com.andrew.apollo", "com.real.IMP", "fm.last.android",
            "com.amazon.mp3", "com.rdio.android", "com.nullsoft.winamp", "com.maxmpz.audioplayer",
            "com.spotify.music", "com.syu.music", "com.syu.radio", "com.fyt.music", "com.fyt.radio",
            "com.ts.music", "com.ts.radio", "com.microntek.music", "com.microntek.radio"};

    static IntentFilter filter() {
        IntentFilter f = new IntentFilter();
        for (String p : PREFIXES) {
            f.addAction(p + ".metachanged");
            f.addAction(p + ".playstatechanged");
            f.addAction(p + ".playbackcomplete");
        }
        f.addAction("com.spotify.music.metadatachanged");
        f.addAction("com.spotify.music.playbackstatechanged");
        return f;
    }

    @Override
    public void onReceive(Context c, Intent i) {
        Bundle e = i.getExtras();
        if (e == null) return;
        String track = str(e, "track", "title", "name");
        String artist = str(e, "artist", "singer");
        boolean playing = e.getBoolean("playing", e.getBoolean("isPlaying", true));
        String action = i.getAction() == null ? "" : i.getAction();
        String pkg = action.contains(".") ? action.substring(0, action.lastIndexOf('.')) : action;
        CarState.log("señal " + action + " | " + track + " | " + artist + " | sonando=" + playing);
        if (action.endsWith("playbackcomplete")) { CarState.clearNow(pkg); return; }
        if (track != null) CarState.setNow(pkg, track, artist, playing);
    }

    private static String str(Bundle e, String... keys) {
        for (String k : keys) {
            Object v = e.get(k);
            if (v != null && !String.valueOf(v).isEmpty()) return String.valueOf(v);
        }
        return null;
    }
}
