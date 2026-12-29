package com.jefz.yt;

import android.content.Context;
import android.content.SharedPreferences;

/** Penyimpanan pengaturan tampilan (tema). Saklar On/Off fitur ada di {@link AppPrefs}. */
final class Prefs {
    private Prefs() { }

    static final String THEME_WHITE = "white";
    static final String THEME_DARK  = "dark";
    static final String THEME_BLACK = "black";
    static final String THEME_GLASS = "glass";

    static final String KEY_THEME = "theme";

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    /** Id tema tersimpan; bawaan: Gelap. */
    static String theme(Context c) {
        String t = sp(c).getString(KEY_THEME, THEME_BLACK);
        return t == null ? THEME_BLACK : t;
    }

    static void setTheme(Context c, String id) {
        sp(c).edit().putString(KEY_THEME, id).apply();
    }
}
