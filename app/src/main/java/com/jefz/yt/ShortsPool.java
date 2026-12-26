package com.jefz.yt;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Kolam Shorts: daftar video akun + beberapa WebView yang sudah memuat video berikutnya dalam keadaan siaga
 * (senyap, jeda, sudah buffer) supaya geser terasa seketika. Disiapkan saat aplikasi dibuka.
 */
final class ShortsPool {
    private ShortsPool() { }

    static final Handler ui = new Handler(Looper.getMainLooper());
    static final List<Video> list = new ArrayList<>();
    static String token;
    static boolean feedStarted, feedBusy;
    static ViewGroup parkRoot;   // tempat WebView siaga menempel selagi Shorts belum dibuka
    private static final Set<String> seen = new HashSet<>();
    private static final List<Runnable> waiters = new ArrayList<>();
    private static final Map<String, Slot> slots = new LinkedHashMap<>();

    static final class Slot {
        final String vid; final Web.HostView wv; volatile boolean ready, playing, wantFrames, ext; volatile String title = ""; Runnable onReady, onPlaying;
        /** Posisi/durasi terakhir dari halaman (detik), kapan diterima, dan apakah sedang jalan: untuk slider durasi. */
        volatile double cur, dur; volatile boolean pl; volatile long stAt;
        Slot(String vid, Web.HostView wv) { this.vid = vid; this.wv = wv; }
        void js(String code) { wv.evaluateJavascript("window.jz&&" + code, null); }
    }

    private static final class Bridge {
        final Slot s;
        Bridge(Slot s) { this.s = s; }
        @JavascriptInterface public boolean fm() { return s.wantFrames && Web.frameCb != null; }
        @JavascriptInterface public void fr(String str) {
            final Web.FrameCb cb = Web.frameCb;
            if (!s.wantFrames || cb == null) return;
            try {
                String[] t = str.split(",");
                final int[] px = new int[t.length];
                for (int i = 0; i < t.length; i++) px[i] = Integer.parseInt(t[i]);
                ui.post(() -> { Web.FrameCb c2 = Web.frameCb; if (c2 != null) c2.on(px); });
            } catch (Throwable ignored) { }
        }
        @JavascriptInterface public void st(String json) {
            try {
                JSONObject j = new JSONObject(json);
                s.cur = j.optDouble("c", 0); s.dur = j.optDouble("d", 0); s.pl = j.optBoolean("p"); s.stAt = android.os.SystemClock.uptimeMillis();
                String tt = j.optString("t", "").replace(" - YouTube", "").trim();
                if (!tt.isEmpty() && !tt.equals("YouTube")) s.title = tt;
                s.ext = j.optInt("x") == 1;
                if (!s.playing && j.optBoolean("p") && j.optDouble("c", 0) > 0.12) {   // frame pertama benar-benar sudah tampil
                    s.playing = true;
                    ui.post(() -> { Runnable r = s.onPlaying; if (r != null) r.run(); });
                }
                if (!s.ready && j.optInt("rs") >= 3 && j.optDouble("d", 0) > 0) {
                    s.ready = true;
                    ui.post(() -> { Runnable r = s.onReady; if (r != null) r.run(); });
                }
            } catch (Throwable ignored) { }
        }
    }

    // ---------------- WebView siaga ----------------
    @SuppressLint("SetJavaScriptEnabled")
    static Slot slot(Context c, Video v) {
        Slot ex = slots.get(v.id);
        if (ex != null) return ex;
        final Context app = c.getApplicationContext();
        final Web.HostView w = new Web.HostView(app);
        final Slot s = new Slot(v.id, w);
        w.setBackgroundColor(0);   // transparan: latar blur live di belakang video (mode utuh) ikut terlihat
        w.setOverScrollMode(View.OVER_SCROLL_NEVER);
        w.setFocusable(false); w.setFocusableInTouchMode(false);
        WebSettings st = w.getSettings();
        st.setJavaScriptEnabled(true); st.setDomStorageEnabled(true);
        st.setMediaPlaybackRequiresUserGesture(false);
        st.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        st.setUserAgentString(st.getUserAgentString().replace("; wv", "").replace(" Version/4.0", ""));
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
        w.addJavascriptInterface(new Bridge(s), "JP");
        Web.views.add(w);
        final String pre = "window.__JZ_HOLD=1;";
        boolean doc = false;
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addDocumentStartJavaScript(w, pre + Web.script() + "\n;" + TR,
                        new HashSet<>(Arrays.asList("https://m.youtube.com", "https://www.youtube.com")));
                doc = true;
            }
        } catch (Throwable ignored) { }
        final boolean docF = doc;
        w.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest r) {
                String h = r.getUrl().getHost();
                return h == null || !(h.endsWith("youtube.com") || h.endsWith("google.com"));
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest r) {
                return Eq.adblock && Web.isAd(r.getUrl())
                        ? new WebResourceResponse("text/plain", "utf-8", 204, "No Content", new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]))
                        : null;
            }
            @Override public void onPageStarted(WebView view, String url, Bitmap f) {
                if (!docF) view.evaluateJavascript(pre + Web.script() + "\n;" + TR, null);
            }
            @Override public void onPageFinished(WebView view, String url) {
                view.evaluateJavascript(Web.script(), null);
                view.evaluateJavascript(TR, null);
                view.evaluateJavascript(Eq.syncJs(app) + ";window.jz&&(jz.vid=" + JSONObject.quote(s.vid) + ");window.jz&&" + qjs(app) + ";window.jz&&" + fitJs(), null);
            }
            @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail d) {
                drop(s.vid); return true;
            }
        });
        w.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override public Bitmap getDefaultVideoPoster() { return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888); }
        });
        slots.put(v.id, s);
        w.loadUrl("https://m.youtube.com/watch?v=" + v.id);
        if (parkRoot != null) { w.setAlpha(0.01f); parkRoot.addView(w, 0, new ViewGroup.LayoutParams(-1, -1)); }
        return s;
    }

    /** Halaman & video transparan (latar hitam bawaan dibuang) supaya blur live native terlihat di balik video utuh. Aman dijalankan berulang. */
    private static final String TR = "(function(){if(window.__jzTr)return;var S=document.createElement('style');"
            + "S.textContent='html,html body,body{background:transparent!important;background-color:transparent!important}video.jz-k,html body video.jz-k{background:transparent!important;background-color:transparent!important}';"
            + "(document.head||document.documentElement).appendChild(S);window.__jzTr=1})()";

    /** Kualitas Shorts: auto = adaptif dengan batas bawah 480p (bukan tebakan awal YouTube yang rendah), angka = tetap. */
    static String qjs(Context c) {
        int h = 0;
        try { h = Integer.parseInt(Store.shortsQuality(c)); } catch (Exception ignored) { }
        return h > 0 ? "jz.q(" + h + ")" : "jz.qa()";
    }

    /** Mode tampil Shorts: true = isi layar (crop, tembus status bar), false = utuh (contain, latar blur live terlihat). */
    static boolean cover;

    static String fitJs() { return "jz.fit('" + (cover ? "cover" : "contain") + "')"; }

    static void applyFit(boolean on) {
        cover = on;
        String j = fitJs();
        for (Slot s : slots.values()) s.js(j);
    }

    static void applyQuality(Context c) {
        String j = qjs(c);
        for (Slot s : slots.values()) s.js(j);
    }

    private static void destroy(Slot s) {
        try {
            ViewParent p = s.wv.getParent();
            if (p instanceof ViewGroup) ((ViewGroup) p).removeView(s.wv);
            s.wv.stopLoading(); s.wv.loadUrl("about:blank"); s.wv.destroy();
        } catch (Throwable ignored) { }
    }

    static void drop(String id) { Slot s = slots.remove(id); if (s != null) destroy(s); }

    static void trim(Set<String> keep) {
        for (Iterator<Map.Entry<String, Slot>> it = slots.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Slot> e = it.next();
            if (!keep.contains(e.getKey())) { it.remove(); destroy(e.getValue()); }
        }
    }

    /** Tempelkan WebView siaga yang belum punya induk ke layar utama (tersembunyi) supaya tetap memuat/buffer. */
    static void park() {
        if (parkRoot == null) return;
        for (Slot s : slots.values()) {
            if (s.wv.getParent() == null) { s.wv.setAlpha(0.01f); parkRoot.addView(s.wv, 0, new ViewGroup.LayoutParams(-1, -1)); }
        }
    }

    /** Buang video yang sudah ditonton (indeks 0..upto); yang siaga tetap untuk pembukaan berikutnya. */
    static void consume(int upto) {
        for (int i = 0; i <= upto && !list.isEmpty(); i++) {
            Video v = list.remove(0);
            Slot s = slots.remove(v.id);
            if (s != null) destroy(s);
        }
    }

    /** Login/logout: buang daftar & WebView siaga lama (mis. daftar tamu) supaya Shorts dibuat ulang dari akun. */
    static void reset() {
        ui.post(() -> {
            for (Slot sl : new ArrayList<>(slots.values())) destroy(sl);
            slots.clear(); list.clear(); seen.clear(); token = null; feedStarted = false;
        });
    }

    // ---------------- daftar ----------------
    /** Isi daftar sampai minimal n item lalu panggil done (di thread utama). Aman dipanggil berulang. */
    @SuppressWarnings("unchecked")
    static void fill(final Context c, final int n, final Runnable done) {
        if (done != null) waiters.add(done);
        if (feedBusy) return;
        feedBusy = true;
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            final List<Video> got = new ArrayList<>();
            String tk = token; boolean st = feedStarted;
            try {
                int have = list.size();
                for (int g = 0; g < 4 && have + got.size() < n && (!st || tk != null); g++) {
                    Object[] r = feedPage(app, st ? tk : null, seen);
                    got.addAll((List<Video>) r[0]);
                    tk = (String) r[1]; st = true;
                }
            } catch (Throwable ignored) { }
            final String ftk = tk; final boolean fst = st;
            ui.post(() -> {
                for (Video gv : got) { try { com.bumptech.glide.Glide.with(app).load(gv.thumb).preload(); } catch (Throwable ignored) { } }   // thumbnail sudah ada sebelum digeser
                list.addAll(got); token = ftk; feedStarted = fst; feedBusy = false;
                List<Runnable> w = new ArrayList<>(waiters); waiters.clear();
                for (Runnable r : w) r.run();
            });
        }).start();
    }

    /** Siapkan semuanya: daftar + 3 video pertama sudah dimuat siaga. Panggil dari thread utama. */
    static void warm(final Context c) {
        final Context app = c.getApplicationContext();
        final Runnable make = () -> {
            for (int i = 0; i < Math.min(3, list.size()); i++) slot(app, list.get(i));
            park();
        };
        if (list.size() >= 4) { make.run(); return; }
        fill(app, 8, make);
    }

    /** Satu halaman Shorts: {List<Video>, tokenBerikutnya}. Login = feed akun, tamu = pencarian umum. */
    private static void scanReel(Object o, List<String> ids, String[] sp, String[] tok) {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            JSONObject r = j.optJSONObject("reelWatchEndpoint");
            if (r != null) {
                String id = r.optString("videoId");
                if (!id.isEmpty() && !ids.contains(id)) ids.add(id);
                if (sp[0] == null && !r.optString("sequenceParams").isEmpty()) sp[0] = r.optString("sequenceParams");
            }
            JSONObject cc = j.optJSONObject("continuationCommand");
            if (cc != null && tok[0] == null && !cc.optString("token").isEmpty()) tok[0] = cc.optString("token");
            java.util.Iterator<String> k = j.keys();
            while (k.hasNext()) scanReel(j.opt(k.next()), ids, sp, tok);
        } else if (o instanceof org.json.JSONArray) {
            org.json.JSONArray a = (org.json.JSONArray) o;
            for (int i = 0; i < a.length(); i++) scanReel(a.opt(i), ids, sp, tok);
        }
    }

    private static Video shortOf(String id) {
        return new Video(id, "", "", "https://i.ytimg.com/vi/" + id + "/hqdefault.jpg", "", "", "s");
    }

    /** Shorts persis seperti halaman m.youtube.com/shorts (akun yang sama): id awal dari halaman, lanjutannya dari reel_watch_sequence. */
    private static Object[] reelFeed(Context c, String token, Set<String> seen) throws Exception {
        List<String> ids = new ArrayList<>();
        String[] sp = new String[1], tok = new String[1];
        if (token == null) {
            scanReel(new JSONObject(Web.pageData("https://m.youtube.com/shorts", 15000, true)), ids, sp, tok);
            if (ids.isEmpty() && sp[0] == null) throw new java.io.IOException("Halaman Shorts kosong");
            if (sp[0] != null) {   // satu langkah lagi supaya daftar langsung beberapa video
                String[] sp2 = new String[1], tok2 = new String[1];
                Exception err = null;
                for (String client : new String[]{"MWEB", "WEB"}) {
                    try {
                        scanReel(new JSONObject(Auth.raw(c, "reel/reel_watch_sequence", new JSONObject().put("sequenceParams", sp[0]), false, client)), ids, sp2, tok2);
                        err = null; break;
                    } catch (Exception e) { err = e; }
                }
                if (err != null && ids.isEmpty()) throw err;
                tok[0] = tok2[0] != null ? tok2[0] : tok[0];
            }
        } else {
            Exception err = null;
            for (String client : new String[]{"MWEB", "WEB"}) {
                try {
                    scanReel(new JSONObject(Auth.raw(c, "reel/reel_watch_sequence", new JSONObject().put("continuation", token), false, client)), ids, sp, tok);
                    err = null; break;
                } catch (Exception e) { err = e; }
            }
            if (err != null) throw err;
        }
        List<Video> add = new ArrayList<>();
        for (String id : ids) if (seen.add(id)) add.add(shortOf(id));
        if (add.isEmpty() && token == null) throw new java.io.IOException("Shorts kosong");
        return new Object[]{add, tok[0]};
    }

    static Object[] feedPage(Context c, String token, Set<String> seen) throws Exception {
        boolean in = Auth.loggedIn(c);
        if (in) Auth.syncCookies(c);
        for (int t = 0; t < (in ? 3 : 1); t++) {   // akun: coba beberapa kali (cookie bisa belum siap) sebelum cadangan
            try {
                Object[] r = reelFeed(c, token, seen);
                if (!((List<?>) r[0]).isEmpty() || token != null) return r;
            } catch (Exception ignored) { }
            try { Thread.sleep(1000); } catch (InterruptedException ignored) { }
        }
        return feedPageOld(c, token, seen);
    }

    static Object[] feedPageOld(Context c, String token, Set<String> seen) throws Exception {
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
}
