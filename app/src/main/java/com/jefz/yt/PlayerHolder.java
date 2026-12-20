package com.jefz.yt;

import android.content.Context;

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
    /** Inset nav bar saat potret & apakah tab bawah sedang tampil (orientasi-independen), diisi MainActivity. */
    public static int miniNavInset = -1;
    public static boolean miniNavShown = true;
    /** Diisi PlayerActivity selagi hidup: dir = +1 berikutnya, -1 sebelumnya. */
    public static java.util.function.IntConsumer handler;
    /** Mini -> pemutar: PlayerActivity dibangun dulu TANPA WebView (video tetap jalan di MainActivity); Main memanggil takeOver saat animasi selesai. */
    public static Runnable takeOver, onTaken;
    public static boolean released;

    public static void skip(final Context ctx, final int dir) {
        if (handler != null) { handler.accept(dir); return; }
        backgroundSkip(ctx.getApplicationContext(), dir);
    }

    /** Pindah video tanpa layar (dari tombol notifikasi saat aplikasi di latar). */
    static void backgroundSkip(final Context ctx, final int dir) {
        final Video target;
        List<Video> q = queue;
        if (q != null && qIndex + dir >= 0 && qIndex + dir < q.size()) { qIndex += dir; target = q.get(qIndex); }
        else if (dir > 0 && related != null && !related.isEmpty()) { queue = null; queueTitle = null; target = related.get(0); }
        else { if (player != null) player.seekTo(0); return; }
        new Thread(() -> {
            try {
                final Info si = Streams.info(ctx, target.url());
                Web.ui.post(() -> {
                    info = si; url = target.url(); title = si.name; channel = si.uploader; thumb = si.thumb;
                    get(ctx).load(si.id, 0, Streams.quality(ctx), 1f);
                });
            } catch (Throwable ignored) { }
        }).start();
    }

    public static synchronized WebPlayer get(Context c) {
        if (player == null) player = WebPlayer.get(c);
        return player;
    }

    public static boolean active() {
        return player != null && !player.idle();
    }
}
