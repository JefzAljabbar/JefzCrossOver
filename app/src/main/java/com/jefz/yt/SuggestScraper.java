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
 * Saran + riwayat pencarian PERSIS seperti YouTube: halaman m.youtube.com/results dimuat di WebView tersembunyi
 * (sesi login yang sama, UA mobile seperti aplikasi WebView), kotak cari diisi, lalu baris saran dibaca dari tampilan.
 */
final class SuggestScraper {
    interface CB { void done(List<String[]> rows); }   // {teks, "1" bila riwayat}

    private final WebView w;
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean ready;
    private int gen;

    @SuppressLint("SetJavaScriptEnabled")
    SuggestScraper(Context c, ViewGroup host) {
        w = new Web.HostView(c);
        w.setBackgroundColor(0xFF000000);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true);
        s.setUserAgentString(s.getUserAgentString().replace("; wv", "").replace(" Version/4.0", ""));
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
        w.setAlpha(0.01f);
        host.addView(w, 0, new ViewGroup.LayoutParams(-1, -1));   // ukuran penuh supaya tata letak halaman nyata
        w.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String url) { ready = true; }
        });
        Auth.syncCookies(c);
        w.loadUrl("https://m.youtube.com/");   // seperti v1: mulai dari beranda lalu buka overlay pencarian
    }

    void destroy() {
        gen++;
        try { w.stopLoading(); ViewGroup p = (ViewGroup) w.getParent(); if (p != null) p.removeView(w); w.destroy(); } catch (Throwable ignored) { }
    }

    /** Ambil baris saran untuk q (kosong = riwayat pencarian akun). Hasil terakhir saja yang dikirim. */
    void query(final String q, final CB cb) {
        final int g = ++gen;
        poll(g, q, cb, 0, "", 0);
    }

    private static String js(String q) {
        return "(function(q){"
            + "var i=document.querySelector('ytm-app input[type=\"search\"],ytm-app input[name=\"search_query\"],ytm-app input[type=\"text\"],ytm-app input:not([type])');"
            + "if(!i){if(Date.now()-(window.__jzT||0)>2500){window.__jzT=Date.now();"
            + "try{var tb=document.querySelector('ytm-mobile-topbar-renderer')||document.body;"
            + "var el=tb.querySelector('button[aria-label*=\"earch\" i],a[aria-label*=\"earch\" i],button[aria-label*=\"ari\" i]');if(el)el.click()}catch(e){}"
            + "setTimeout(function(){if(!document.querySelector('ytm-app input')&&!/search/i.test(location.hash)){try{location.hash='#searching'}catch(e){}}},400)}"
            + "window.__jzN=(window.__jzN||0)+1;if(window.__jzN===14&&location.pathname!=='/results'){location.assign('/results')}return JSON.stringify({s:0})}"
            + "try{i.focus()}catch(e){}"
            + "if(i.value!==q){var st=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;st.call(i,q);i.dispatchEvent(new Event('input',{bubbles:true}))}"
            + "var out=[],seen={},W=innerWidth,rb=i.getBoundingClientRect();"
            + "function add(r){var t=(r.innerText||r.textContent||'').trim().split('\\n')[0].trim();if(t.length<2||t.length>120||seen[t])return;seen[t]=1;"
            + "var hs=/history|riwayat|recent|terakhir|clock|remove|hapus/i.test(r.outerHTML||'')?1:0;out.push({t:t,h:hs})}"
            + "var c=document.querySelector('ytm-search-suggestions');"
            + "if(c){var rows=c.querySelectorAll('ytm-search-suggestion,[role=\"option\"],li');for(var k=0;k<rows.length;k++)add(rows[k])}"
            + "if(!out.length){for(var y=Math.max(rb.bottom+8,60);y<innerHeight-4;y+=22){var e=document.elementFromPoint(W/2,y),d=0;"
            + "while(e&&d<6&&e!==document.body){var r0=e.getBoundingClientRect(),pc=e.parentElement?e.parentElement.children.length:0;"
            + "if(r0.width>=W*0.9&&r0.height>=36&&r0.height<=90&&pc>=3&&!e.contains(i)){add(e);break}e=e.parentElement;d++}}}"
            + "return JSON.stringify({s:1,v:i.value,r:out})})(" + JSONObject.quote(q) + ")";
    }

    private void poll(final int g, final String q, final CB cb, final int tries, final String last, final int same) {
        if (g != gen) return;
        if (!ready || tries > 34) {
            if (tries > 34) { cb.done(new ArrayList<String[]>()); return; }
            h.postDelayed(() -> poll(g, q, cb, tries + 1, last, same), 300);
            return;
        }
        w.evaluateJavascript(js(q), r -> {
            if (g != gen) return;
            List<String[]> rows = new ArrayList<>();
            String key = "";
            try {
                Object o = new JSONTokener(r == null ? "\"\"" : r).nextValue();
                if (o instanceof String && !((String) o).isEmpty()) {
                    JSONObject j = new JSONObject((String) o);
                    JSONArray a = j.optJSONArray("r");
                    if (a != null && j.optString("v").equals(q)) for (int i = 0; i < a.length(); i++) {
                        JSONObject x = a.getJSONObject(i);
                        rows.add(new String[]{x.optString("t"), x.optInt("h") == 1 ? "1" : "0"});
                        key += x.optString("t") + "|";
                    }
                }
            } catch (Throwable ignored) { }
            final String fkey = key;
            final int s2 = (!rows.isEmpty() && fkey.equals(last)) ? same + 1 : 0;
            if (s2 >= 1 || (tries >= 24 && !rows.isEmpty())) { cb.done(rows); return; }
            h.postDelayed(() -> poll(g, q, cb, tries + 1, fkey, s2), 250);
        });
    }
}
