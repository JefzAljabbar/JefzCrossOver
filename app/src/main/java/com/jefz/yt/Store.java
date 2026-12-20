package com.jefz.yt;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.*;

import java.io.File;
import java.util.*;

/** Penyimpanan lokal: riwayat tonton, unduhan, riwayat pencarian, pilihan kualitas. */
final class Store {
    private Store() { }
    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("store", Context.MODE_PRIVATE); }

    static String quality(Context c) { return sp(c).getString("quality", "auto"); }
    static void setQuality(Context c, String q) { sp(c).edit().putString("quality", q).apply(); }
    static String shortsQuality(Context c) { return sp(c).getString("shorts_quality", "auto"); }
    static void setShortsQuality(Context c, String q) { sp(c).edit().putString("shorts_quality", q).apply(); }

    static String shortsQuality(Context c) { return sp(c).getString("shorts_q", "auto"); }
    static void setShortsQuality(Context c, String q) { sp(c).edit().putString("shorts_q", q).apply(); }

    static List<Video> list(Context c, String key) {
        List<Video> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp(c).getString(key, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                if (key.equals("downloads") && !new File(o.optString("id")).exists()) continue;
                out.add(new Video(o.optString("id"), o.optString("title"), o.optString("channel"), o.optString("thumb"),
                        o.optString("meta"), o.optString("dur"), o.optString("type", "v")));
            }
        } catch (Exception ignored) { }
        return out;
    }

    static void addFront(Context c, String key, Video v, int max) {
        try {
            JSONArray old = new JSONArray(sp(c).getString(key, "[]"));
            JSONArray n = new JSONArray();
            n.put(new JSONObject().put("id", v.id).put("title", v.title).put("channel", v.channel).put("thumb", v.thumb)
                    .put("meta", v.meta).put("dur", v.dur).put("type", v.type));
            for (int i = 0; i < old.length() && n.length() < max; i++)
                if (!old.getJSONObject(i).optString("id").equals(v.id)) n.put(old.get(i));
            sp(c).edit().putString(key, n.toString()).apply();
        } catch (Exception ignored) { }
    }

    static void clear(Context c, String key) { sp(c).edit().remove(key).apply(); }

    static List<String> searches(Context c) {
        List<String> r = new ArrayList<>();
        try { JSONArray a = new JSONArray(sp(c).getString("searches", "[]")); for (int i = 0; i < a.length(); i++) r.add(a.getString(i)); }
        catch (Exception ignored) { }
        return r;
    }

    static void addSearch(Context c, String q) {
        List<String> l = searches(c);
        l.remove(q); l.add(0, q);
        JSONArray a = new JSONArray();
        for (int i = 0; i < Math.min(l.size(), 30); i++) a.put(l.get(i));
        sp(c).edit().putString("searches", a.toString()).apply();
    }

    static Set<String> seen(Context c) {
        Set<String> r = new LinkedHashSet<>();
        try { JSONArray a = new JSONArray(sp(c).getString("seen", "[]")); for (int i = 0; i < a.length(); i++) r.add(a.getString(i)); }
        catch (Exception ignored) { }
        return r;
    }

    static void addSeen(Context c, String id) {
        Set<String> s = seen(c);
        s.add(id);
        List<String> l = new ArrayList<>(s);
        JSONArray a = new JSONArray();
        for (int i = Math.max(0, l.size() - 600); i < l.size(); i++) a.put(l.get(i));
        sp(c).edit().putString("seen", a.toString()).apply();
    }
}
