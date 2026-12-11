package com.androidcommand.voice;

import android.content.Context;
import android.content.SharedPreferences;

/** Saved settings. Stored on disk, so they survive a restart of the phone. */
final class Prefs {
    static final String DEFAULT_OFF = "phone off";
    static final String DEFAULT_ON = "phone on";
    static final int DEFAULT_SENSITIVITY = 5;

    private static final String FILE = "voice_command";

    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static String offPhrase(Context c) { return sp(c).getString("off", DEFAULT_OFF); }
    static String onPhrase(Context c) { return sp(c).getString("on", DEFAULT_ON); }
    /** 1 = harder to trigger (fewer mistakes), 10 = easier to trigger. */
    static int sensitivity(Context c) { return sp(c).getInt("sensitivity", DEFAULT_SENSITIVITY); }
    static boolean enabled(Context c) { return sp(c).getBoolean("enabled", true); }
    static boolean sound(Context c) { return sp(c).getBoolean("sound", true); }
    static boolean vibrate(Context c) { return sp(c).getBoolean("vibrate", true); }

    static void setSound(Context c, boolean on) { sp(c).edit().putBoolean("sound", on).apply(); }
    static void setVibrate(Context c, boolean on) { sp(c).edit().putBoolean("vibrate", on).apply(); }

    static void save(Context c, String off, String on, int sensitivity) {
        sp(c).edit()
                .putString("off", normalize(off))
                .putString("on", normalize(on))
                .putInt("sensitivity", sensitivity)
                .apply();
    }

    static void setEnabled(Context c, boolean enabled) {
        sp(c).edit().putBoolean("enabled", enabled).apply();
    }

    static String normalize(String phrase) {
        return phrase == null ? "" : phrase.trim().toLowerCase().replaceAll("\\s+", " ");
    }
}
