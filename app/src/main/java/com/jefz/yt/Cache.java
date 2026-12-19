package com.jefz.yt;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.*;

/** Cache halaman (memori + disk): daftar langsung tampil, lalu diperbarui di latar. */
final class Cache {
    private Cache() { }
    private static final Map<String, Auth.Page> MEM = new HashMap<>();

    static synchronized Auth.Page get(Context c, String key) {
        Auth.Page p = MEM.get(key);
        if (p != null) return p;
        String s = c.getSharedPreferences("cache", Context.MODE_PRIVATE).getString(key, null);
        if (s == null) return null;
        try {
            JSONObject o = new JSONObject(s);
            JSONArray a = o.getJSONArray("i");
            List<Video> l = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) {
                JSONObject v = a.getJSONObject(i);
                l.add(new Video(v.optString("id"), v.optString("t"), v.optString("c"), v.optString("h"), v.optString("m"), v.optString("d"), v.optString("y", "v")));
            }
            String n = o.optString("n", "");
            p = Auth.pageOf(l, n.isEmpty() ? null : n);
            MEM.put(key, p);
            return p;
        } catch (Exception e) { return null; }
    }

    static synchronized void put(Context c, String key, Auth.Page p) {
        if (p == null || p.items.isEmpty()) return;
        MEM.put(key, p);
        try {
            JSONArray a = new JSONArray();
            for (int i = 0; i < Math.min(60, p.items.size()); i++) {
                Video v = p.items.get(i);
                a.put(new JSONObject().put("id", v.id).put("t", v.title).put("c", v.channel).put("h", v.thumb)
                        .put("m", v.meta).put("d", v.dur).put("y", v.type));
            }
            JSONObject o = new JSONObject().put("i", a);
            if (p.next != null) o.put("n", p.next);
            c.getSharedPreferences("cache", Context.MODE_PRIVATE).edit().putString(key, o.toString()).apply();
        } catch (Exception ignored) { }
    }

    static synchronized void clear(Context c) {
        MEM.clear();
        c.getSharedPreferences("cache", Context.MODE_PRIVATE).edit().clear().apply();
    }
}
