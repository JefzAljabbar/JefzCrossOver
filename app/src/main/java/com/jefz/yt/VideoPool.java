package com.jefz.yt;

import android.content.Context;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Video biasa siaga seperti Shorts: beberapa video teratas di daftar dimuat lebih dulu di WebView tersembunyi
 * (senyap, jeda, sudah buffer, resolusi rendah dulu) + infonya diambil. Saat diklik, WebView itu langsung dipakai
 * sebagai pemutar (Web.adopt) jadi tidak perlu memuat lagi.
 */
final class VideoPool {
    private VideoPool() { }

    /** Jumlah video siaga (dari yang terlihat ke bawah). Tiap video memakai satu WebView: kecilkan bila HP terasa berat. */
    static final int N = 10;
    private static final Map<String, Web.HostView> m = new LinkedHashMap<>();
    private static final List<String> queue = new ArrayList<>();
    private static Context appCtx;
    private static boolean pumping;

    /** Siapkan N video "v" dari daftar (thread utama): resolusi terendah (144p), cuma buffer sedikit. Yang tidak lagi diinginkan dibuang. */
    static void warm(Context c, List<Video> vs) {
        if (ShortsPool.parkRoot == null || !AppPrefs.on(c, "video_prefetch")) return;
        appCtx = c.getApplicationContext();
        String cur = Streams.vid(PlayerHolder.url);
        List<String> want = new ArrayList<>();
        for (Video v : vs) if ("v".equals(v.type) && want.size() < N && !v.id.equals(cur) && !want.contains(v.id)) want.add(v.id);
        for (Iterator<Map.Entry<String, Web.HostView>> it = m.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Web.HostView> e = it.next();
            if (!want.contains(e.getKey())) { it.remove(); destroy(e.getValue()); }
        }
        queue.clear();
        for (String id : want) if (!m.containsKey(id)) queue.add(id);
        if (!pumping && !queue.isEmpty()) { pumping = true; pump(); }
    }

    /** Muat satu per satu (jeda 700 ms) supaya tidak ada lonjakan jaringan/CPU. */
    private static void pump() {
        if (queue.isEmpty() || appCtx == null || ShortsPool.parkRoot == null) { pumping = false; return; }
        final String id = queue.remove(0);
        final Context app = appCtx;
        if (!m.containsKey(id)) {
            Web.HostView w = Web.mk(app, id);
            w.setAlpha(0.01f);
            ShortsPool.parkRoot.addView(w, 0, new ViewGroup.LayoutParams(-1, -1));
            m.put(id, w);
            w.loadUrl("https://m.youtube.com/watch?v=" + id + "&jzh=1&jzl=144&jzq=" + Streams.quality(app));
            new Thread(() -> { try { Streams.info(app, "https://www.youtube.com/watch?v=" + id); } catch (Throwable ignored) { } }).start();
        }
        Web.ui.postDelayed(VideoPool::pump, 700);
    }

    /** Ambil WebView siaga untuk video ini (null bila tidak ada). */
    static Web.HostView take(String id) { queue.remove(id); return m.remove(id); }

    static void dropView(android.webkit.WebView v) {
        for (Iterator<Map.Entry<String, Web.HostView>> it = m.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Web.HostView> e = it.next();
            if (e.getValue() == v) { it.remove(); destroy(e.getValue()); return; }
        }
    }

    private static void destroy(Web.HostView w) {
        try {
            if (w.getParent() instanceof ViewGroup) ((ViewGroup) w.getParent()).removeView(w);
            w.stopLoading(); w.loadUrl("about:blank"); w.destroy();
        } catch (Throwable ignored) { }
    }
}
