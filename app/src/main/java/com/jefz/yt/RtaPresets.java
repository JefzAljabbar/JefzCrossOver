package com.jefz.yt;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Pustaka preset dalam format file JefzRTA: {name, L:[{f,g,q,t}], R:[...], settings:{...}}. L = High, R = Low. */
final class RtaPresets {
    private RtaPresets() { }
    static int rev = 0;
    private static final String[] T = {"PEAK", "LOWSHELF", "HIGHSHELF", "HIGHPASS", "LOWPASS", "BANDPASS"};
    private static final String[] ENH = {"enhSub", "enhPunch", "enhMud", "enhTak", "enhPres", "enhAir", "enhSubsonic"};
    private static final double[] ENH_DEF = {7, 4.5, -3.5, 4, 2.5, 2, 25};

    static JSONArray list(Context c) {
        try { return new JSONArray(c.getSharedPreferences("rta_presets", Context.MODE_PRIVATE).getString("lib", "[]")); }
        catch (JSONException e) { return new JSONArray(); }
    }
    private static void store(Context c, JSONArray a) {
        c.getSharedPreferences("rta_presets", Context.MODE_PRIVATE).edit().putString("lib", a.toString()).apply();
        rev++;
    }
    static void remove(Context c, int i) { JSONArray a = list(c); a.remove(i); store(c, a); }

    /** Menerima file satu preset maupun {presets:[...]}. Mengembalikan jumlah yang masuk. */
    static int add(Context c, String text) throws JSONException {
        JSONObject o = new JSONObject(text.replace("\uFEFF", "").trim());
        JSONArray in = o.optJSONArray("presets");
        if (in == null) in = new JSONArray().put(o);
        JSONArray lib = list(c);
        int n = 0;
        for (int i = 0; i < in.length(); i++) {
            JSONObject p = in.getJSONObject(i);
            if (!p.has("L") && !p.has("R") && !p.has("settings")) continue;
            lib.put(p); n++;
        }
        store(c, lib);
        if (n == 1) apply(c, lib.getJSONObject(lib.length() - 1));
        return n;
    }

    private static JSONArray points(JSONArray in) throws JSONException {
        JSONArray out = new JSONArray();
        for (int i = 0; in != null && i < in.length(); i++) {
            JSONObject q = in.getJSONObject(i);
            int t = 0;
            for (int k = 0; k < T.length; k++) if (T[k].equals(q.optString("t"))) t = k;
            out.put(new JSONArray().put(q.getDouble("f")).put(q.optDouble("g", 0)).put(q.optDouble("q", 0)).put(t));
        }
        return out;
    }

    static void apply(Context c, JSONObject p) {
        try {
            JSONObject s = p.optJSONObject("settings");
            if (s == null) s = new JSONObject();
            JSONObject old = Eq.rta(c), m = new JSONObject();
            boolean stereo = s.optBoolean("stereo", true);
            JSONArray tone = s.optJSONArray("tone");
            for (int side = 0; side < 2; side++) {
                int ch = stereo ? side : 0;
                JSONObject o = new JSONObject().put("p", points(p.optJSONArray(ch == 0 ? "L" : "R")));
                if (tone != null && tone.optJSONArray(ch) != null) o.put("b", tone.getJSONArray(ch));
                m.put(side == 0 ? "H" : "L", o);
            }
            m.put("voc", s.optDouble("vocalDb", 0)).put("sub", s.optDouble("subDb", 0)).put("bal", s.optDouble("balance", 0))
             .put("pre", s.optDouble("pre", 0) + s.optDouble("gain", 0))
             .put("enh", s.optBoolean("enhOn", false)).put("dyn", s.optDouble("enhDyn", 0.7));
            JSONArray e = new JSONArray();
            for (int i = 0; i < ENH.length; i++) e.put(s.optDouble(ENH[i], ENH_DEF[i]));
            m.put("e", e).put("anti", s.optBoolean("antiClip", false)).put("ceil", s.optDouble("limCeil", -1));
            JSONObject v = old.optJSONObject("v");
            if (v == null) v = new JSONObject();
            if (s.has("hold")) v.put("hold", s.optBoolean("hold")).put("decay", s.optDouble("hdecay", 12));
            if (s.has("cvColor")) v.put("co", s.getJSONArray("cvColor"));
            m.put("v", v);
            Eq.setRta(c, m);
            Eq.setB(c, "rtaOn", true);
            rev++;
        } catch (JSONException ignored) { }
    }

    static void save(Context c, JSONObject m) {
        try {
            JSONObject s = new JSONObject().put("stereo", true).put("vocalDb", m.optDouble("voc", 0)).put("subDb", m.optDouble("sub", 0))
                    .put("balance", m.optDouble("bal", 0)).put("pre", m.optDouble("pre", 0)).put("gain", 0)
                    .put("antiClip", m.optBoolean("anti")).put("limCeil", m.optDouble("ceil", -1)).put("enhOn", m.optBoolean("enh")).put("enhDyn", m.optDouble("dyn", 0.7));
            JSONArray e = m.optJSONArray("e");
            for (int i = 0; i < ENH.length; i++) s.put(ENH[i], e == null ? ENH_DEF[i] : e.optDouble(i, ENH_DEF[i]));
            JSONArray lib = list(c), tone = new JSONArray();
            JSONObject p = new JSONObject().put("app", "JefzRTAStereo").put("version", 2).put("name", "CrossOver " + (lib.length() + 1));
            for (String k : new String[]{"H", "L"}) {
                JSONObject o = m.optJSONObject(k);
                JSONArray in = o == null ? null : o.optJSONArray("p"), out = new JSONArray(), b = o == null ? null : o.optJSONArray("b");
                for (int i = 0; in != null && i < in.length(); i++) {
                    JSONArray q = in.getJSONArray(i);
                    out.put(new JSONObject().put("f", q.getDouble(0)).put("g", q.getDouble(1)).put("q", q.getDouble(2)).put("t", T[q.getInt(3)]));
                }
                p.put(k.equals("H") ? "L" : "R", out);
                tone.put(b == null ? new JSONArray("[0,0,0,0,0]") : b);
            }
            lib.put(p.put("settings", s.put("tone", tone)));
            store(c, lib);
        } catch (JSONException ignored) { }
    }
}
