package com.jefz.yt;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

/** Pengaturan J'EQ (tone, crossover L/R, gain, limiter, reverb) + blokir iklan. Disimpan lokal & didorong ke engine audio di halaman video. */
final class Eq {
    private Eq() { }
    static boolean adblock = true;

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("jeq", Context.MODE_PRIVATE); }
    static boolean b(Context c, String k, boolean d) { return sp(c).getBoolean(k, d); }
    static float f(Context c, String k, float d) { return sp(c).getFloat(k, d); }
    static void setB(Context c, String k, boolean v) { sp(c).edit().putBoolean(k, v).apply(); sync(c); }
    static void setF(Context c, String k, float v) { sp(c).edit().putFloat(k, v).apply(); sync(c); }
    static int i(Context c, String k, int d) { return sp(c).getInt(k, d); }
    static void setI(Context c, String k, int v) { sp(c).edit().putInt(k, v).apply(); sync(c); }
    /** Mode kanal: 0 Normal, 1 Swap, 2 Mono. Setelan lama "swap" (tukar L/R) dibaca sebagai Swap. */
    static int chMode(Context c) { return i(c, "chMode", b(c, "swap", false) ? 1 : 0); }
    /** Reset Master: semua setelan J'EQ kembali bawaan. Blokir iklan & keadaan tampil/sembunyi kartu tidak ikut. */
    static void reset(Context c) {
        SharedPreferences.Editor e = sp(c).edit();
        for (String k : sp(c).getAll().keySet()) if (!k.equals("adblock") && !k.startsWith("hid_")) e.remove(k);
        e.apply(); sync(c);
    }
    /** Reset satu kartu: hanya kunci miliknya yang kembali bawaan. */
    static void resetKeys(Context c, String... ks) {
        SharedPreferences.Editor e = sp(c).edit();
        for (String k : ks) e.remove(k);
        e.apply(); sync(c);
    }
    /** Kartu disembunyikan (hanya saklar utamanya tampil). Bawaan: tersembunyi. */
    static boolean hidden(Context c, String card) { return sp(c).getBoolean("hid_" + card, true); }
    static void setHidden(Context c, String card, boolean v) { sp(c).edit().putBoolean("hid_" + card, v).apply(); }

    static JSONObject rta(Context c) {
        try { return new JSONObject(sp(c).getString("rta", "{}")); } catch (Exception e) { return new JSONObject(); }
    }
    static void setRta(Context c, JSONObject o) { sp(c).edit().putString("rta", o.toString()).apply(); sync(c); }

    static String json(Context c) {
        try {
            return new JSONObject().put("rtaOn", b(c, "rtaOn", true)).put("rta", rta(c)).put("enabled", b(c, "enabled", true)).put("chMode", chMode(c))
                    .put("freq", f(c, "freq", 120)).put("lowDb", f(c, "lowDb", 0)).put("highDb", f(c, "highDb", 0))
                    .put("limiter", b(c, "limiter", false)).put("sharp", b(c, "sharp", true)).put("leak", f(c, "leak", 15))
                    .put("tnOn", b(c, "tnOn", true)).put("tnBass", f(c, "tnBass", 0)).put("tnTreble", f(c, "tnTreble", 0))
                    .put("tnBassF", f(c, "tnBassF", 90)).put("tnTrebleF", f(c, "tnTrebleF", 10000))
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
