package com.jefz.yt;

import android.content.Context;
import com.rta.stereo.Rta;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Preset lengkap: semua setelan CrossOver + RTA. Volume HP tidak ikut. */
final class Presets {
    private Presets() { }
    static int rev = 0;

    static JSONArray list(Context c) {
        try { return new JSONArray(c.getSharedPreferences("full_presets", Context.MODE_PRIVATE).getString("lib", "[]")); }
        catch (JSONException e) { return new JSONArray(); }
    }
    private static void store(Context c, JSONArray a) {
        c.getSharedPreferences("full_presets", Context.MODE_PRIVATE).edit().putString("lib", a.toString()).apply();
        rev++;
    }
    static void remove(Context c, int i) { JSONArray a = list(c); a.remove(i); store(c, a); }

    private static JSONObject now(Context c, String name) throws JSONException {
        return new JSONObject().put("name", name).put("cross", Eq.export(c))
                .put("rtaOn", Rta.on(c)).put("rta", new JSONObject(Rta.snapshot(name)));
    }
    static void add(Context c, String name) {
        try {
            JSONArray a = list(c);
            a.put(now(c, name.isEmpty() ? "Preset " + (a.length() + 1) : name));
            store(c, a);
        } catch (JSONException ignored) { }
    }
    static void apply(Context c, JSONObject o) {
        try {
            if (o.has("cross")) Eq.restore(c, o.getJSONObject("cross"));
            if (o.has("rta")) Rta.applySnapshot(o.getJSONObject("rta").toString());
            Rta.power(c, o.optBoolean("rtaOn", true));
            rev++;
        } catch (JSONException ignored) { }
    }
    static String export(Context c) throws JSONException {
        return new JSONObject().put("app", "JefzCrossOver").put("current", now(c, "Setelan dari file"))
                .put("presets", list(c)).put("rta", new JSONObject(wrap(Rta.exportAll()))).toString(2);
    }
    /** exportJson RTA mengembalikan satu objek bila hanya ada satu preset. */
    private static String wrap(String s) throws JSONException {
        JSONObject o = new JSONObject(s);
        return o.has("presets") ? s : new JSONObject().put("presets", new JSONArray().put(o)).toString();
    }
    /** Menerima file CrossOver maupun file preset JefzRTA. */
    static String add_file(Context c, String text) throws JSONException {
        String t = text.replace("\uFEFF", "").trim();
        JSONObject o = new JSONObject(t);
        if (!"JefzCrossOver".equals(o.optString("app"))) return Rta.importText(t) + " preset RTA masuk";
        JSONArray a = list(c), in = o.optJSONArray("presets");
        for (int i = 0; in != null && i < in.length(); i++) a.put(in.getJSONObject(i));
        if (o.has("current")) a.put(o.getJSONObject("current"));
        store(c, a);
        JSONObject r = o.optJSONObject("rta");
        if (r != null && r.optJSONArray("presets") != null && r.getJSONArray("presets").length() > 0) Rta.importText(r.toString());
        rev++;
        return "Preset masuk. Ketuk Muat untuk memakai.";
    }
}
