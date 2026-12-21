package com.jefz.yt;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

/** Pengaturan J'EQ (crossover L/R, gain, limiter, blokir iklan). Disimpan lokal & didorong ke engine audio di halaman video. */
final class Eq {
    private Eq() { }
    static boolean adblock = true;

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("jeq", Context.MODE_PRIVATE); }
    static boolean b(Context c, String k, boolean d) { return sp(c).getBoolean(k, d); }
    static float f(Context c, String k, float d) { return sp(c).getFloat(k, d); }
    static void setB(Context c, String k, boolean v) { sp(c).edit().putBoolean(k, v).apply(); sync(c); }
    static void setF(Context c, String k, float v) { sp(c).edit().putFloat(k, v).apply(); sync(c); }
    static void reset(Context c) { boolean ad = b(c, "adblock", true); sp(c).edit().clear().putBoolean("adblock", ad).apply(); sync(c); }

    static String json(Context c) {
        try {
            return new JSONObject().put("enabled", b(c, "enabled", true)).put("swap", b(c, "swap", false))
                    .put("freq", f(c, "freq", 120)).put("lowDb", f(c, "lowDb", 0)).put("highDb", f(c, "highDb", 0))
                    .put("limiter", b(c, "limiter", true)).put("sharp", b(c, "sharp", true))
                    .put("rvOn", b(c, "rvOn", true)).put("rvRoom", f(c, "rvRoom", 0)).put("rvHf", f(c, "rvHf", 0))
                    .put("rvDecay", f(c, "rvDecay", 1651)).put("rvRatio", Math.round(f(c, "rvRatio", 0.97f) * 100) / 100.0)
                    .put("rvLevel", f(c, "rvLevel", 13)).put("rvDiff", f(c, "rvDiff", 0)).put("rvDens", f(c, "rvDens", 100))
                    .toString();
        } catch (Exception e) { return "{}"; }
    }

    static String syncJs(Context c) {
        adblock = b(c, "adblock", true);
        return "window.jzEq&&jzEq(" + JSONObject.quote(json(c)) + ");window.jz&&(jz.ab=" + (adblock ? 1 : 0) + ")";
    }

    static void sync(Context c) { Web.evalAll(syncJs(c)); }
}
