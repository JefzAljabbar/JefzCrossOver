package com.jefz.yt;

import android.content.Context;

/** Pengaturan On/Off semua fitur (bawaan: aktif). */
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
        {"anim_bg", "Animated background"},
        {"shorts_prefetch", "Shorts: preload next video"},
        {"video_prefetch", "Videos: preload top videos in list (uses data)"},
    };
    static boolean on(Context c, String k) { return c.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean(k, true); }
    static int num(Context c, String k, int d) { return c.getSharedPreferences("settings", Context.MODE_PRIVATE).getInt(k, d); }
    static void setNum(Context c, String k, int v) { c.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putInt(k, v).apply(); }
    static void set(Context c, String k, boolean v) { c.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean(k, v).apply(); }
}
