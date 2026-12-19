package com.jefz.yt;

import android.content.Context;

import java.util.LinkedHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Info halaman tonton dengan cache 10 menit. Pemutaran sendiri ada di WebPlayer (WebView). */
final class Streams {
    private Streams() { }

    private static final LinkedHashMap<String, Object[]> IC = new LinkedHashMap<>();
    private static final Pattern ID = Pattern.compile("(?:v=|youtu\\.be/|shorts/|embed/|live/)([\\w-]{11})");

    static String vid(String url) {
        Matcher m = ID.matcher(url == null ? "" : url);
        return m.find() ? m.group(1) : (url == null ? "" : url.replaceAll(".*v=", ""));
    }

    static Info info(Context c, String url) throws Exception {
        final String id = vid(url);
        synchronized (IC) {
            Object[] e = IC.get(id);
            if (e != null && System.currentTimeMillis() - (Long) e[0] < 600_000) return (Info) e[1];
        }
        Info si = Auth.watchInfo(c, id);
        synchronized (IC) {
            IC.put(id, new Object[]{System.currentTimeMillis(), si});
            while (IC.size() > 16) IC.remove(IC.keySet().iterator().next());
        }
        return si;
    }

    static void invalidate(String url) { synchronized (IC) { IC.remove(vid(url)); } }

    static int quality(Context c) {
        try { return Integer.parseInt(Store.quality(c)); } catch (Exception e) { return 0; }
    }
}
