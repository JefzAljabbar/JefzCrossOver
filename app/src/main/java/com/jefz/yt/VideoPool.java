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
    static final int[] COUNTS = {3, 5, 10, 15, 20, 30}, RES = {144, 240, 360, 480}, GAPS = {250, 700, 1500};
    static int count(Context c) { return AppPrefs.num(c, "vp_count", 10); }
    static int res(Context c) { return AppPrefs.num(c, "vp_res", 144); }
    static int gap(Context c) { return AppPrefs.num(c, "vp_gap", 700); }
    /** Batas keras jumlah WebView siaga yang dipertahankan (pengaman memori). */
    static final int CAP = 40;
    private static List<Video> last;

    /** Refresh daftar: buang semua video siaga & daftar terakhir. */
    static void reset() {
        queue.clear();
        for (Web.HostView w : new ArrayList<>(m.values())) destroy(w);
        m.clear();
        last = null;
    }

    /** Pengaturan berubah / saklar diubah: buang semua video siaga lalu siapkan ulang sesuai pengaturan. */
    static void refresh(Context c) {
        queue.clear();
        for (Web.HostView w : new ArrayList<>(m.values())) destroy(w);
        m.clear();
        if (last != null) warm(c, last);
    }
    private static final Map<String, Web.HostView> m = new LinkedHashMap<>();
    private static final List<String> queue = new ArrayList<>();
    private static Context appCtx;
    private static boolean pumping;

    /** Siapkan N video "v" dari daftar (thread utama): resolusi terendah (144p), cuma buffer sedikit. Yang tidak lagi diinginkan dibuang. */
    static void warm(Context c, List<Video> vs) {
        last = new ArrayList<>(vs);
        if (ShortsPool.parkRoot == null || !AppPrefs.on(c, "video_prefetch")) return;
        appCtx = c.getApplicationContext();
        String cur = Streams.vid(PlayerHolder.url);
        List<String> want = new ArrayList<>();
        for (Video v : vs) if ("v".equals(v.type) && want.size() < count(c) && !v.id.equals(cur) && !want.contains(v.id)) want.add(v.id);
        queue.clear();
        for (String id : want) if (!m.containsKey(id)) queue.add(id);
        // Yang sudah dimuat TIDAK dibuang saat di-scroll (supaya tak dimuat berulang); hanya dibuang saat refresh, atau bila lewat batas CAP (paling lama dulu)
        for (Iterator<Map.Entry<String, Web.HostView>> it = m.entrySet().iterator(); it.hasNext() && m.size() + queue.size() > CAP; ) {
            Map.Entry<String, Web.HostView> e = it.next();
            if (!want.contains(e.getKey())) { it.remove(); destroy(e.getValue()); }
        }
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
            w.loadUrl("https://m.youtube.com/watch?v=" + id + "&jzh=1&jzl=" + res(app) + "&jzq=" + Streams.quality(app));
            new Thread(() -> { try { Streams.info(app, "https://www.youtube.com/watch?v=" + id); } catch (Throwable ignored) { } }).start();
        }
        Web.ui.postDelayed(VideoPool::pump, gap(app));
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
