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

    private static boolean skip(String k) { return k.equals("adblock") || k.startsWith("hid_"); }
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

    /** Knob tone dalam persen (-100..100). Setelan lama dalam dB dikonversi otomatis. */
    static float tone(Context c, String key, String oldDbKey, float fullDb) {
        return f(c, key, Math.max(-100, Math.min(100, f(c, oldDbKey, 0) / fullDb * 100)));
    }

    static String json(Context c) {
        try {
            return new JSONObject().put("enabled", b(c, "enabled", true)).put("chMode", chMode(c))
                    .put("freq", f(c, "freq", 120)).put("lowDb", f(c, "lowDb", 0)).put("highDb", f(c, "highDb", 0))
                    .put("limiter", b(c, "limiter", true)).put("sharp", b(c, "sharp", true)).put("leak", f(c, "leak", 15))
                    .put("tnOn", b(c, "tnOn", true)).put("tnB", tone(c, "tnB", "tnBass", 22.5f)).put("tnT", tone(c, "tnT", "tnTreble", 15))
                    .put("tnBassQ", Math.round(f(c, "tnBassQ", 0.8f) * 100) / 100.0).put("tnTrebleQ", Math.round(f(c, "tnTrebleQ", 0.6f) * 100) / 100.0)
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
