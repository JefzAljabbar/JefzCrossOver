package com.jefz.yt;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.ArrayList;
import java.util.List;

/**
 * Riwayat pencarian akun YANG ASLI: halaman Aktivitas Google (myactivity.google.com) dimuat di WebView tersembunyi
 * (sesi login yang sama), digulir ke bawah, lalu setiap tautan youtube.com/results?search_query=... dibaca.
 * Sumber ini hanya berisi pencarian yang benar-benar pernah dilakukan akun (urut terbaru), tanpa saran/rekomendasi YouTube.
 */
final class MyActivityScraper {
    interface CB { void update(List<String> items, boolean done, String status); }

    private static final String[] URLS = {
        "https://myactivity.google.com/page?page=youtube_search&hl=en",
        "https://myactivity.google.com/product/youtube?hl=en"
    };

    private final WebView w;
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean ready;
    private int gen, urlIdx, limit = 50;

    @SuppressLint("SetJavaScriptEnabled")
    MyActivityScraper(Context c, ViewGroup host) {
        w = new Web.HostView(c);
        w.setBackgroundColor(0xFF000000);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true);
        s.setUserAgentString(Web.DESK);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
        w.setAlpha(0.01f);
        host.addView(w, 0, new ViewGroup.LayoutParams(-1, -1));
        w.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String url) { ready = true; }
        });
    }

    void destroy() {
        gen++;
        try { w.stopLoading(); ViewGroup p = (ViewGroup) w.getParent(); if (p != null) p.removeView(w); w.destroy(); } catch (Throwable ignored) { }
    }

    void start(Context c, int limit, CB cb) {
        this.limit = limit;
        final int g = ++gen;
        Auth.syncCookies(c);
        urlIdx = 0; ready = false;
        w.loadUrl(URLS[0]);
        poll(g, cb, 0, 0, 0, new ArrayList<String>());
    }

    /** Baca semua tautan pencarian, lalu gulir semua wadah yang bisa digulir supaya halaman memuat entri yang lebih lama. */
    private static final String JS =
        "(function(){var out=[],seen={};"
        + "var as=document.querySelectorAll('a[href*=\"search_query=\"]');"
        + "for(var i=0;i<as.length;i++){var m=(as[i].href||'').match(/[?&]search_query=([^&#]*)/);if(!m)continue;"
        + "var t;try{t=decodeURIComponent(m[1].replace(/\\+/g,' '))}catch(e){t=m[1]}t=t.trim();"
        + "if(!t||seen[t.toLowerCase()])continue;seen[t.toLowerCase()]=1;out.push(t)}"
        + "try{var se=document.scrollingElement||document.documentElement;se.scrollTop=se.scrollHeight;window.scrollTo(0,document.body.scrollHeight);"
        + "var ds=document.querySelectorAll('main,[role=main],div'),n=0;"
        + "for(var k=0;k<ds.length&&n<6;k++){var e=ds[k];if(e.scrollHeight>e.clientHeight+80&&e.clientHeight>200){var oy=getComputedStyle(e).overflowY;"
        + "if(oy==='auto'||oy==='scroll'){e.scrollTop=e.scrollHeight;n++}}}}catch(e){}"
        + "return JSON.stringify({u:location.href,n:out.length,r:out,t:(document.title||'')})})()";

    private void poll(final int g, final CB cb, final int tries, final int stable, final int last, final List<String> have) {
        if (g != gen) return;
        if (!ready) {
            if (tries > 40) { cb.update(have, true, "halaman Aktivitas Google tidak termuat"); return; }
            h.postDelayed(() -> poll(g, cb, tries + 1, stable, last, have), 400);
            return;
        }
        w.evaluateJavascript(JS, r -> {
            if (g != gen) return;
            List<String> rows = new ArrayList<>();
            String url = "";
            try {
                Object o = new JSONTokener(r == null ? "\"\"" : r).nextValue();
                if (o instanceof String && !((String) o).isEmpty()) {
                    JSONObject j = new JSONObject((String) o);
                    url = j.optString("u");
                    JSONArray a = j.optJSONArray("r");
                    if (a != null) for (int i = 0; i < a.length(); i++) rows.add(a.optString(i));
                }
            } catch (Throwable ignored) { }
            if (url.contains("accounts.google.com")) { cb.update(have, true, "Aktivitas Google meminta login ulang"); return; }
            if (rows.size() > have.size()) {
                have.clear(); have.addAll(rows.size() > limit ? rows.subList(0, limit) : rows);
                if (have.size() < limit) cb.update(new ArrayList<>(have), false, "");   // yang terakhir (penuh) dikirim bersama 'done'
            }
            final int n = have.size();
            final int st = n == last ? stable + 1 : 0;
            if (n == 0 && tries == 14 && urlIdx == 0) {   // halaman khusus pencarian kosong: coba halaman aktivitas YouTube umum
                urlIdx = 1; ready = false; w.loadUrl(URLS[1]);
            }
            if ((n > 0 && (n >= limit || st >= 4)) || tries > 70) { cb.update(new ArrayList<>(have), true, n == 0 ? "tidak ada riwayat di Aktivitas Google" : ""); return; }
            h.postDelayed(() -> poll(g, cb, tries + 1, st, n, have), 600);
        });
    }
}
