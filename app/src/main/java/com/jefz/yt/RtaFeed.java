package com.jefz.yt;

import android.os.Handler;
import android.os.Looper;

/** Mengambil PCM sumber dari WebView untuk kurva In selama ada layar yang membutuhkannya. */
public final class RtaFeed {
    private RtaFeed() { }
    private static final java.util.Set<String> users = new java.util.HashSet<>();
    private static final Handler h = new Handler(Looper.getMainLooper());
    private static long got;
    private static final Runnable tick = new Runnable() {
        @Override public void run() {
            // tidak ada yang diputar: isi senyap supaya kurva turun wajar (bukan membeku)
            if (android.os.SystemClock.elapsedRealtime() - got > 250) com.rta.stereo.Rta.feedPcm(new float[2400], 0f, 0f);
            Web.evalEach("window.jzRta?jzRta():null", s -> {
                if (s == null || !s.startsWith("\"")) return;
                try {
                    String[] a = s.substring(1, s.length() - 1).replace("\\/", "/").split("\\|");
                    byte[] b = android.util.Base64.decode(a[0], android.util.Base64.DEFAULT);
                    float[] pcm = new float[b.length / 2];
                    for (int i = 0; i < pcm.length; i++) pcm[i] = (short) ((b[2 * i] & 255) | (b[2 * i + 1] << 8)) / 32767f;
                    got = android.os.SystemClock.elapsedRealtime();
                    com.rta.stereo.Rta.feedPcm(pcm, Float.parseFloat(a[1]), Float.parseFloat(a[2]));
                } catch (Exception ignored) { }
            });
            h.postDelayed(this, 50);
        }
    };
    public static void theme() { com.rta.stereo.Rta.theme(Ambient.accent(), JTheme.bg()); }
    public static void openPlayer(android.content.Context c) {
        if (!PlayerHolder.active()) return;
        android.content.Intent i = new android.content.Intent(c, PlayerActivity.class).putExtra("selfTake", true)
                .putExtra("fromY", (int) PlayerHolder.pageY).addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        if (!PlayerHolder.url.isEmpty()) i.setData(android.net.Uri.parse(PlayerHolder.url)); else i.putExtra("keep", true);
        c.startActivity(i);
    }
    public static void need(String who, boolean on) {
        boolean was = !users.isEmpty();
        if (on) users.add(who); else users.remove(who);
        if (!was && !users.isEmpty()) { h.post(tick); }
        else if (users.isEmpty()) h.removeCallbacks(tick);
    }
}
