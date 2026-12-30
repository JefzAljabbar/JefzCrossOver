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
        for (String k : sp(c).getAll().keySet()) if (!k.equals("adblock") && !k.equals("master") && !k.startsWith("hid_")) e.remove(k);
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

    private static boolean skip(String k) { return k.equals("adblock") || k.equals("master") || k.startsWith("hid_"); }
    static JSONObject export(Context c) throws org.json.JSONException {
        JSONObject o = new JSONObject();
        for (java.util.Map.Entry<String, ?> e : sp(c).getAll().entrySet()) {
            Object v = e.getValue();
            if (skip(e.getKey())) continue;
            String t = v instanceof Boolean ? "b" : v instanceof Float ? "f" : v instanceof Integer ? "i" : null;
            if (t != null) o.put(e.getKey(), new org.json.JSONArray().put(t).put(v));
        }
        return o;
    }
    static void restore(Context c, JSONObject o) throws org.json.JSONException {
        SharedPreferences.Editor ed = sp(c).edit();
        for (String k : sp(c).getAll().keySet()) if (!skip(k)) ed.remove(k);
        for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) {
            String k = it.next();
            if (skip(k)) continue;
            org.json.JSONArray a = o.getJSONArray(k);
            String t = a.getString(0);
            if (t.equals("b")) ed.putBoolean(k, a.getBoolean(1));
            else if (t.equals("f")) ed.putFloat(k, (float) a.getDouble(1));
            else ed.putInt(k, a.getInt(1));
        }
        ed.apply(); sync(c);
    }

    static String json(Context c) {
        try {
            return new JSONObject().put("satOn", b(c, "master", false) && b(c, "satOn", false)).put("drive", f(c, "drive", 3)).put("enabled", b(c, "master", false) && b(c, "enabled", false)).put("chMode", chMode(c))
                    .put("freq", f(c, "freq", 120)).put("freqH", f(c, "freqH", f(c, "freq", 120))).put("lowDb", f(c, "lowDb", 0)).put("highDb", f(c, "highDb", 0))
                    .put("mxMuteL", b(c, "mxMuteL", false)).put("mxSoloL", b(c, "mxSoloL", false)).put("mxInvL", b(c, "mxInvL", false)).put("mxCmpL", b(c, "mxCmpL", false))
                    .put("mxDlyL", f(c, "mxDlyL", 0)).put("mxThrL", f(c, "mxThrL", -12)).put("mxRatL", f(c, "mxRatL", 3)).put("mxMkL", f(c, "mxMkL", 0))
                    .put("mxMuteH", b(c, "mxMuteH", false)).put("mxSoloH", b(c, "mxSoloH", false)).put("mxInvH", b(c, "mxInvH", false)).put("mxCmpH", b(c, "mxCmpH", false))
                    .put("mxDlyH", f(c, "mxDlyH", 0)).put("mxThrH", f(c, "mxThrH", -12)).put("mxRatH", f(c, "mxRatH", 3)).put("mxMkH", f(c, "mxMkH", 0))
                    .put("mxDs", b(c, "mxDs", false)).put("mxDsF", f(c, "mxDsF", 6500)).put("mxDsT", f(c, "mxDsT", -30)).put("mxDsR", f(c, "mxDsR", 6))
                    .put("lowCut", f(c, "lowCut", 0)).put("guardDb", f(c, "guardDb", -8)).put("punch", f(c, "punch", 60)).put("safeLim", b(c, "safeLim", true)).put("sharp", b(c, "sharp", false)).put("leak", f(c, "leak", 0))
                    .put("tnOn", b(c, "master", false) && b(c, "tnOn", false)).put("paBass", f(c, "paBass", 0)).put("paTreble", f(c, "paTreble", 0))
                    .put("tnBassF", f(c, "tnBassF", 90)).put("tnTrebleF", f(c, "tnTrebleF", 10000))
                    .put("paBassQ", Math.round(f(c, "paBassQ", 0.8f) * 100) / 100.0).put("paTrebleQ", Math.round(f(c, "paTrebleQ", 0.6f) * 100) / 100.0)
                    .put("rvOn", b(c, "master", false) && b(c, "rvOn", false)).put("rvRoom", f(c, "rvRoom", 0)).put("rvHf", f(c, "rvHf", 0))
                    .put("rvDecay", f(c, "rvDecay", 1651)).put("rvRatio", Math.round(f(c, "rvRatio", 0.97f) * 100) / 100.0)
                    .put("rvLevel", f(c, "rvLevel", 13)).put("rvDiff", f(c, "rvDiff", 0)).put("rvDens", f(c, "rvDens", 100))
                    .toString();
        } catch (Exception e) { return "{}"; }
    }

    static String syncJs(Context c) {
        adblock = b(c, "adblock", true);
        return "window.jzEq&&jzEq(" + JSONObject.quote(json(c)) + ");window.jz&&(jz.ab=" + (adblock ? 1 : 0) + ")";
    }

    /** Slider SubBass/Vocal di RTA mengikuti jalur crossover (bukan tebakan dari mikrofon). -1 = kedua kanal. */
    static void route(Context c) {
        int m = chMode(c);
        boolean split = b(c, "master", false) && b(c, "enabled", false) && m != 2;
        com.rta.stereo.Rta.routeBands(split ? (m == 1 ? 0 : 1) : -1, split ? (m == 1 ? 1 : 0) : -1);
    }
    static void sync(Context c) {
        Web.evalAll(syncJs(c));
        Fx.apply(c);
        try { route(c); } catch (Throwable ignored) { }
    }
}
