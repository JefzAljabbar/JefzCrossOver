package com.jefz.yt;

import android.app.Activity;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.*;

/** Login Google lewat halaman resmi; hanya cookie yang disimpan, password tidak pernah dibaca aplikasi. */
public class LoginActivity extends Activity {
    private boolean done;
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        WebView w = new WebView(this);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true);
        // UA browser biasa (tanpa "wv") supaya Google mengizinkan login
        s.setUserAgentString("Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36");
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true); cm.setAcceptThirdPartyCookies(w, true);
        w.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView v, String url, Bitmap f) { check(url); }
            @Override public void onPageFinished(WebView v, String url) { check(url); }
            private void check(String url) {
                // Halaman bisa m.youtube.com / www.youtube.com; yang penting sudah di youtube.com (bukan accounts.google.com)
                String host = url == null ? "" : Uri.parse(url).getHost();
                if (host != null && host.endsWith("youtube.com")) {
                    String ck = CookieManager.getInstance().getCookie("https://www.youtube.com");
                    if (!done && ck != null && ck.contains("APISID")) {
                        done = true;
                        // beri waktu sebentar supaya semua cookie sesi (SAPISID, __Secure-*) selesai ditulis,
                        // baru simpan cookie yang lengkap; kalau terlalu cepat, feed Home kosong
                        h.postDelayed(() -> {
                            CookieManager.getInstance().flush();
                            String full = CookieManager.getInstance().getCookie("https://www.youtube.com");
                            Auth.save(LoginActivity.this, full != null && full.contains("APISID") ? full : ck);
                            Cache.clear(LoginActivity.this);
                            finish();
                        }, 1500);
                    }
                }
            }
        });
        setContentView(w);
        Fonts.watch(w);
        w.loadUrl("https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fwww.youtube.com%2F");
    }
}
