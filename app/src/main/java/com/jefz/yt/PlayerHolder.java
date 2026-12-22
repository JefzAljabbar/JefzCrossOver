package com.jefz.yt;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/** Satu pemutar untuk seluruh aplikasi, supaya tetap jalan di latar & bisa jadi mini player. */
public final class PlayerHolder {
    private PlayerHolder() { }
    public static WebPlayer player;
    static Info info;
    public static String url = "", title = "", channel = "", thumb = "";
    public static List<Video> queue;
    public static int qIndex;
    public static String queueTitle;
    public static List<Video> related;
    /** Posisi video mini player di layar (px), diisi MainActivity. */
    public static float miniX, miniY, miniW;
    /** Y video mini di halaman selain Home; -1 = sedang di Home. */
    public static float pageY = -1;
    /** Inset nav bar saat potret & apakah tab bawah sedang tampil (orientasi-independen), diisi MainActivity. */
    public static int miniNavInset = -1;
    public static boolean miniNavShown = true;
    /** Diisi PlayerActivity selagi hidup: dir = +1 berikutnya, -1 sebelumnya. */
    public static java.util.function.IntConsumer handler;
    /** Mini -> pemutar: PlayerActivity dibangun dulu TANPA WebView (video tetap jalan di MainActivity); Main memanggil takeOver saat animasi selesai. */
    public static Runnable takeOver, onTaken;
    public static boolean released;

    /** Ulangi antrean saat habis (diatur dari panel antrean, berlaku juga untuk autoplay di latar). */
    public static boolean loopQueue;
    /** Diisi PlayerActivity selagi hidup: menjalankan autoplay lewat layar (dengan UI). Kosong = autoplay jalan tanpa layar. */
    public static Runnable autoHandler;

    private static Context appCtx;
    private static final java.util.LinkedList<String> played = new java.util.LinkedList<>();
    private static String lastAutoVid = "";
    private static long lastAutoT;
    private static android.os.PowerManager.WakeLock nextLock;

    /** Autoplay GLOBAL: dipasang sekali pada pemutar, jadi tetap jalan walau PlayerActivity sudah tertutup / app di latar / layar mati. */
    private static final androidx.media3.common.Player.Listener autoL = new androidx.media3.common.Player.Listener() {
        @Override public void onPlaybackStateChanged(int st) { if (st == androidx.media3.common.Player.STATE_ENDED) autoNext(); }
    };

    static void markPlayed(String id) {
        if (id == null || id.isEmpty()) return;
        played.remove(id); played.add(id);
        while (played.size() > 30) played.removeFirst();
    }

    /** Video terkait pertama yang belum baru diputar (mencegah A -> B -> A saat autoplay beruntun). */
    static Video firstFresh(List<Video> l) {
        if (l == null) return null;
        String cur = Streams.vid(url);
        for (Video v : l) if (v.type.equals("v") && !played.contains(v.id) && !v.id.equals(cur)) return v;
        for (Video v : l) if (v.type.equals("v") && !v.id.equals(cur)) return v;
        return null;
    }

    private static void hold(Context c, long ms) {   // jaga CPU tetap bangun selama mengambil video berikutnya (layar mati)
        try {
            if (nextLock == null) {
                nextLock = ((android.os.PowerManager) c.getSystemService(Context.POWER_SERVICE))
                        .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "jefz:next");
                nextLock.setReferenceCounted(false);
            }
            nextLock.acquire(ms);
        } catch (Throwable ignored) { }
    }

    private static void autoNext() {
        final Context c = appCtx;
        if (c == null || player == null || !AppPrefs.on(c, "autoplay")) return;
        String v = player.videoId();
        long now = android.os.SystemClock.elapsedRealtime();
        if (v.equals(lastAutoVid) && now - lastAutoT < 8000) return;   // status ENDED yang terulang = satu perpindahan saja
        lastAutoVid = v; lastAutoT = now;
        hold(c, 60_000L);
        Runnable h = autoHandler;
        if (h != null) h.run(); else backgroundSkip(c, 1, true);
    }

    public static void skip(final Context ctx, final int dir) {
        if (handler != null) { handler.accept(dir); return; }
        backgroundSkip(ctx.getApplicationContext(), dir, false);
    }

    /** Pilih video tujuan dari antrean / daftar terkait. auto: boleh mengulang antrean bila loop aktif. */
    private static Video pick(int dir, boolean auto) {
        List<Video> q = queue;
        if (q != null && qIndex + dir >= 0 && qIndex + dir < q.size()) { qIndex += dir; return q.get(qIndex); }
        if (auto && dir > 0 && q != null && loopQueue && !q.isEmpty()) { qIndex = 0; return q.get(0); }
        if (dir > 0) {
            Video r = firstFresh(related);
            if (r != null) { queue = null; queueTitle = null; return r; }
        }
        return null;
    }

    /** Pindah video tanpa layar (autoplay di latar, atau tombol notifikasi saat PlayerActivity tertutup). */
    static void backgroundSkip(final Context ctx, final int dir, final boolean auto) {
        final Context app = ctx.getApplicationContext();
        final Video target = pick(dir, auto);
        if (target == null) { if (!auto && player != null) player.seekTo(0); return; }
        loadBackground(app, target, 0);
    }

    private static void loadBackground(final Context app, final Video target, final int attempt) {
        new Thread(() -> {
            try {
                final Info si = Streams.info(app, target.url());
                Web.ui.post(() -> {
                    info = si; url = target.url(); title = si.name; channel = si.uploader; thumb = si.thumb;
                    related = new ArrayList<>(si.related);   // daftar terkait ikut video baru, supaya autoplay berikutnya maju terus
                    markPlayed(si.id);
                    Store.addFront(app, "history", new Video(si.id, si.name, si.uploader, si.thumb, si.stats, ""), 100);
                    Ambient.top = si.thumb; Ambient.bot = si.thumb;
                    get(app).load(si.id, 0, Streams.quality(app), 1f);
                    Web.revive();   // bangunkan WebView pemutar bila Chromium sempat menjedanya di latar
                });
            } catch (Throwable e) {
                if (attempt < 2) Web.ui.postDelayed(() -> loadBackground(app, target, attempt + 1), 2000L * (attempt + 1));   // jaringan sesaat putus: coba lagi
            }
        }).start();
    }

    public static synchronized WebPlayer get(Context c) {
        if (player == null) {
            appCtx = c.getApplicationContext();
            player = WebPlayer.get(c);
            player.addListener(autoL);
        }
        return player;
    }

    public static boolean active() {
        return player != null && !player.idle();
    }
}
