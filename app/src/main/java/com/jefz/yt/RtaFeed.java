package com.jefz.yt;

import android.os.Handler;
import android.os.Looper;
import org.json.JSONArray;

/** Mengambil spektrum keluaran CrossOver dari WebView selama ada layar yang membutuhkannya. */
public final class RtaFeed {
    private RtaFeed() { }
    static final float[] db = new float[96];
    private static final java.util.Set<String> users = new java.util.HashSet<>();
    private static final Handler h = new Handler(Looper.getMainLooper());
    private static final Runnable tick = new Runnable() {
        @Override public void run() {
            for (int i = 0; i < 96; i++) db[i] = Math.max(-100f, db[i] - 3f);
            com.rta.stereo.Rta.feed(db);
            Web.evalEach("window.jzRta?jzRta():null", s -> {
                if (s == null || !s.startsWith("[")) return;
                try {
                    JSONArray a = new JSONArray(s);
                    for (int i = 0; i < 96; i++) db[i] = (float) a.getDouble(i);
                } catch (Exception ignored) { }
            });
            h.postDelayed(this, 66);
        }
    };
    public static void theme() { com.rta.stereo.Rta.theme(Ambient.accent(), JTheme.bg()); }
    public static void openPlayer(android.content.Context c) {
        if (!PlayerHolder.active()) return;
        android.content.Intent i = new android.content.Intent(c, PlayerActivity.class).putExtra("selfTake", true).putExtra("fromRta", true)
                .putExtra("fromY", (int) PlayerHolder.pageY).addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        if (!PlayerHolder.url.isEmpty()) i.setData(android.net.Uri.parse(PlayerHolder.url)); else i.putExtra("keep", true);
        c.startActivity(i);
    }
    public static void need(String who, boolean on) {
        boolean was = !users.isEmpty();
        if (on) users.add(who); else users.remove(who);
        if (!was && !users.isEmpty()) { java.util.Arrays.fill(db, -100f); h.post(tick); }
        else if (users.isEmpty()) h.removeCallbacks(tick);
    }
}
