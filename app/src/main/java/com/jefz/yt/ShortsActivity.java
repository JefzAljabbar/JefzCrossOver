package com.jefz.yt;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.media3.common.Player;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Shorts: daftar diambil lewat WebView, video diputar oleh halaman YouTube di WebView. Geser atas/bawah = berikutnya/sebelumnya, kiri/kanan = keluar. */
public class ShortsActivity extends Activity {
    interface LeaveListener { void onLeave(int tab); }
    static LeaveListener onLeave;
    static Runnable onShown;

    private final List<Video> list = new ArrayList<>();
    private final Set<String> seen = new HashSet<>();
    private String token;
    private boolean loading;
    private int cur = -1;
    private WebPlayer player;
    private TextView cap;
    private FrameLayout box;
    private float dx0, dy0;
    private final Player.Listener loop = new Player.Listener() {
        @Override public void onPlaybackStateChanged(int st) { if (st == Player.STATE_ENDED) { player.seekTo(0); player.play(); } }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Net.init();
        player = PlayerHolder.get(this);
        player.addListener(loop);
        float d = getResources().getDisplayMetrics().density;
        box = new FrameLayout(this);
        box.setBackgroundColor(0xFF000000);
        Web.attach(box);
        cap = new TextView(this);
        cap.setTextColor(0xFFFFFFFF); cap.setTextSize(15); cap.setMaxLines(2);
        cap.setShadowLayer(6, 0, 0, 0xFF000000);
        cap.setPadding(Math.round(16 * d), 0, Math.round(16 * d), Math.round(36 * d));
        box.addView(cap, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back);
        back.setPadding(Math.round(14 * d), Math.round(14 * d), Math.round(14 * d), Math.round(14 * d));
        back.setOnClickListener(v -> finish());
        box.addView(back, new FrameLayout.LayoutParams(Math.round(52 * d), Math.round(52 * d), Gravity.TOP | Gravity.START));
        View touch = new View(this);   // lapisan sentuh: WebView di bawahnya tidak menerima gestur
        touch.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) { dx0 = e.getX(); dy0 = e.getY(); return true; }
            if (e.getAction() == MotionEvent.ACTION_UP) {
                float dx = e.getX() - dx0, dy = e.getY() - dy0, t = 80 * d;
                if (Math.abs(dy) > Math.abs(dx) && Math.abs(dy) > t) go(dy < 0 ? 1 : -1);
                else if (Math.abs(dx) > t) leave(dx > 0 ? 0 : 2);
                else if (Math.abs(dx) < 12 * d && Math.abs(dy) < 12 * d) player.setPlayWhenReady(!player.getPlayWhenReady());
            }
            return true;
        });
        box.addView(touch, 1, new FrameLayout.LayoutParams(-1, -1));
        setContentView(box);
        getWindow().setStatusBarColor(0); getWindow().setNavigationBarColor(0);
        Runnable r = onShown; onShown = null;
        if (r != null) r.run();
        more();
    }

    private void leave(int tab) {
        if (onLeave != null) onLeave.onLeave(tab);
        setResult(RESULT_OK, new Intent().putExtra("tab", tab));
        finish();
    }

    private void go(int dir) {
        int n = cur + dir;
        if (n < 0) return;
        if (n >= list.size()) { more(); return; }
        show(n);
        if (n >= list.size() - 3) more();
    }

    private void show(int i) {
        cur = i;
        Video v = list.get(i);
        cap.setText(v.title + "\n" + v.channel);
        PlayerHolder.url = v.url(); PlayerHolder.title = v.title; PlayerHolder.channel = v.channel; PlayerHolder.thumb = v.thumb;
        PlayerHolder.queue = null; PlayerHolder.info = null;
        player.load(v.id, 0, Streams.quality(this), 1f);
    }

    // ---- data Shorts dimuat lebih dulu (saat aplikasi dibuka) supaya Shorts langsung tampil ----
    private static List<Video> pre; private static String preTok; private static long preAt; private static boolean preBusy;

    static void prefetch(final android.content.Context c) {
        if (!Auth.loggedIn(c) || preBusy) return;
        if (pre != null && System.currentTimeMillis() - preAt < 600_000) return;
        preBusy = true;
        new Thread(() -> {
            try {
                Object[] r = feedPage(c, null, new HashSet<>());
                @SuppressWarnings("unchecked") List<Video> l = (List<Video>) r[0];
                if (!l.isEmpty()) { pre = l; preTok = (String) r[1]; preAt = System.currentTimeMillis(); }
            } catch (Throwable ignored) { }
            preBusy = false;
        }).start();
    }

    /** Satu halaman Shorts: {List<Video>, tokenBerikutnya}. Login = feed akun, tamu = pencarian umum. */
    private static Object[] feedPage(android.content.Context c, String token, Set<String> seen) throws Exception {
        final List<Video> add = new ArrayList<>();
        String nt;
        if (!Auth.loggedIn(c)) {
            Auth.Page p = token == null ? Auth.page(c, "search", new JSONObject().put("query", "#shorts"))
                    : Auth.page(c, "search", new JSONObject().put("continuation", token));
            for (Video v : p.items) if (v.type.equals("s") && seen.add(v.id)) add.add(v);
            if (add.isEmpty()) for (Video v : p.items) if (v.type.equals("v") && seen.add(v.id)) add.add(v);
            nt = p.next;
        } else if (token == null) {
            nt = null;
            for (String id : new String[]{"FEshorts", "FEwhat_to_watch"}) {
                Auth.Page p = null;
                try { p = Auth.browse(c, id); } catch (Throwable ignored) { }
                if (p == null) continue;
                for (Video v : p.items) if (v.type.equals("s") && seen.add(v.id)) add.add(v);
                nt = p.next;
                for (int n = 0; n < 4 && add.isEmpty() && nt != null; n++) {
                    Auth.Page q = Auth.page(c, "browse", new JSONObject().put("continuation", nt));
                    for (Video v : q.items) if (v.type.equals("s") && seen.add(v.id)) add.add(v);
                    nt = q.next;
                }
                if (!add.isEmpty()) break;
            }
            if (add.isEmpty()) throw new java.io.IOException("Shorts akun belum termuat, coba lagi");
        } else {
            Auth.Page p = Auth.page(c, "browse", new JSONObject().put("continuation", token));
            for (Video v : p.items) if (v.type.equals("s") && seen.add(v.id)) add.add(v);
            nt = p.next;
            for (int n = 0; n < 4 && add.isEmpty() && nt != null; n++) {
                Auth.Page q = Auth.page(c, "browse", new JSONObject().put("continuation", nt));
                for (Video v : q.items) if (v.type.equals("s") && seen.add(v.id)) add.add(v);
                nt = q.next;
            }
        }
        return new Object[]{add, nt};
    }

    private void more() {
        if (loading || (cur >= 0 && token == null)) return;
        if (cur < 0 && token == null && pre != null && !pre.isEmpty()) {   // sudah dimuat lebih dulu: langsung tampil
            List<Video> p = pre; String pt = preTok; pre = null; preTok = null;
            for (Video v : p) if (seen.add(v.id)) list.add(v);
            token = pt;
            if (!list.isEmpty()) show(0);
            return;
        }
        loading = true;
        new Thread(() -> {
            try {
                Object[] r = feedPage(this, token, seen);
                @SuppressWarnings("unchecked") final List<Video> add = (List<Video>) r[0];
                final String ntf = (String) r[1];
                runOnUiThread(() -> {
                    token = ntf; list.addAll(add); loading = false;
                    if (cur < 0 && !list.isEmpty()) show(0);
                });
            } catch (Throwable e) { runOnUiThread(() -> { loading = false; if (cur < 0) cap.setText("Failed to load: " + e.getMessage()); }); }
        }).start();
    }

    @Override protected void onDestroy() {
        prefetch(getApplicationContext());   // siapkan daftar untuk pembukaan berikutnya
        player.removeListener(loop);
        super.onDestroy();
    }
}
