package com.jefz.yt;

import android.content.Context;

/** Pengaturan On/Off fitur (bawaan: aktif, kecuali PiP dan preload video). */
final class AppPrefs {
    private AppPrefs() { }
    static final String[][] ALL = {
        {"swipe_tabs", "Swipe between tabs"},
        {"double_tap", "Double-tap to seek 10 sec"},
        {"hold_2x", "Hold for 2x speed"},
        {"pinch_zoom", "Pinch to zoom video"},
        {"mini_player", "Mini player"},
        {"autoplay", "Autoplay next video"},
        {"pip", "Picture in picture"},
        {"bg_play", "Playing in background"},
        {"blur", "Blur effects"},
        {"anim_bg", "Background: animation & live update"},
        {"shorts_prefetch", "Shorts: preload next video"},
        {"video_prefetch", "Videos: preload top videos in list (uses data)"},
    };
    static boolean def(String k) { return !(k.equals("pip") || k.equals("video_prefetch") || k.equals("anim_bg")); }
    static boolean on(Context c, String k) { return c.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean(k, def(k)); }
    /** Sekali saat update: terapkan bawaan baru ke pemasangan lama. */
    static void migrate(Context c) {
        android.content.SharedPreferences m = c.getSharedPreferences("jmig", Context.MODE_PRIVATE);
        if (!m.getBoolean("sub173", false)) {   // suara SubBass alami: crossover 24 dB/okt, tanpa kebocoran
            c.getSharedPreferences("jeq", Context.MODE_PRIVATE).edit().remove("sharp").remove("leak").apply();
            m.edit().putBoolean("sub173", true).apply();
        }
        if (!m.getBoolean("sub180", false)) {     // SubBass kembali ke setelan 2.1.78
            c.getSharedPreferences("jeq", Context.MODE_PRIVATE).edit().remove("punch").remove("guardDb").remove("safeLim").apply();
            m.edit().putBoolean("sub180", true).apply();
        }
        if (!m.getBoolean("clean179", false)) {   // jalur bersih: tanpa Hentakan/penjaga/limiter, nilai Mixer Penuh dikosongkan
            android.content.SharedPreferences q = c.getSharedPreferences("jeq", Context.MODE_PRIVATE);
            android.content.SharedPreferences.Editor ed = q.edit().remove("punch").remove("guardDb").remove("leak");
            for (String k : q.getAll().keySet()) if (k.startsWith("mx")) ed.remove(k);
            ed.apply();
            m.edit().putBoolean("clean179", true).apply();
        }
        if (m.getBoolean("def172", false)) return;
        c.getSharedPreferences("settings", Context.MODE_PRIVATE).edit()
                .putBoolean("pip", false).putBoolean("video_prefetch", false).putBoolean("shorts_prefetch", true).apply();
        c.getSharedPreferences("jeq", Context.MODE_PRIVATE).edit().remove("enabled").remove("tnOn").remove("rvOn").apply();
        com.rta.stereo.Rta.setOn(c, false);
        m.edit().putBoolean("def172", true).apply();
    }
    static int num(Context c, String k, int d) { return c.getSharedPreferences("settings", Context.MODE_PRIVATE).getInt(k, d); }
    static void setNum(Context c, String k, int v) { c.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putInt(k, v).apply(); }
    static void set(Context c, String k, boolean v) { c.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean(k, v).apply(); }
}
