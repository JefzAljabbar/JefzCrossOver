package com.jefz.yt;

import android.app.Activity;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Window;


import okhttp3.OkHttpClient;

/** Downloader untuk NewPipeExtractor + helper tema kaca. */
public final class Net {
    public static final String UA = "Mozilla/5.0 (Windows NT 10.0; rv:128.0) Gecko/20100101 Firefox/128.0";
    public static android.content.Context ctx;
    public static final OkHttpClient CLIENT = build();

    private static OkHttpClient build() {
        okhttp3.Dispatcher dp = new okhttp3.Dispatcher();
        dp.setMaxRequests(64); dp.setMaxRequestsPerHost(16);
        return new OkHttpClient.Builder().dispatcher(dp)
                .connectionPool(new okhttp3.ConnectionPool(12, 5, java.util.concurrent.TimeUnit.MINUTES))
                .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS).build();
    }

    public static void init() { if (ctx != null) Web.init(ctx); }

    /** Latar air beranimasi di belakang konten. */
    public static android.view.View wrap(Activity a, android.view.View content) {
        final JTheme th = JTheme.cur();
        a.getWindow().setBackgroundDrawable(new ColorDrawable(th.bg));
        android.widget.FrameLayout f = new android.widget.FrameLayout(a);
        f.addView(new WaterView(a), new android.widget.FrameLayout.LayoutParams(-1, -1));
        if (!(a instanceof MainActivity)) {   // latar ambient Home dipakai juga di halaman lain (pengaturan, cari, channel, dll)
            android.widget.ImageView a1 = new android.widget.ImageView(a), a2 = new android.widget.ImageView(a);
            a2.setAlpha(0.5f);
            f.addView(a1, new android.widget.FrameLayout.LayoutParams(-1, -1));
            f.addView(a2, new android.widget.FrameLayout.LayoutParams(-1, -1));
            Cards.blur(a, Ambient.top, a1); Cards.blur(a, Ambient.bot, a2);
        }
        f.addView(content, new android.widget.FrameLayout.LayoutParams(-1, -1));
        Fonts.watch(f);   // SF Pro dipastikan terpakai di semua teks (termasuk item list yang muncul belakangan)
        // ikon status bar / nav bar gelap untuk tema terang
        android.view.View dv = a.getWindow().getDecorView();
        int fl = dv.getSystemUiVisibility();
        int light = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        dv.setSystemUiVisibility(th.light ? (fl | light) : (fl & ~light));
        // tema terang: ikon vektor putih diwarnai ulang agar tetap terlihat
        if (th.light) {
            f.getViewTreeObserver().addOnGlobalLayoutListener(() -> tintIcons(f, th.text));
        }
        return f;
    }

    private static void tintIcons(android.view.View v, int color) {
        if (v instanceof android.widget.ImageView) {
            android.widget.ImageView iv = (android.widget.ImageView) v;
            if (iv.getDrawable() instanceof android.graphics.drawable.VectorDrawable && iv.getColorFilter() == null) {
                iv.setColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN);
            }
        } else if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) tintIcons(g.getChildAt(i), color);
        }
    }

    /** Warnai kartu mengikuti aksen latar (isi tipis + garis tepi aksen). */
    static void tintPane(GradientDrawable g, float density) {
        int ac = Ambient.accent() & 0x00FFFFFF;
        int sw = Math.max(1, Math.round(density));
        if (JTheme.cur().light) {   // tema terang: tetap lembut
            g.setColor(ac | 0x14000000);
            g.setStroke(sw, ac | 0x40000000);
            return;
        }
        // gelap: isi = aksen yang digelapkan (bukan aksen terang), tepi hanya semburat tipis
        g.setColor(0xAA000000 | (Gloss.shade(ac, 0.20f) & 0x00FFFFFF));
        g.setStroke(sw, ac | 0x30000000);
    }

    /** Kartu yang warnanya mengikuti aksen latar saat ini. */
    public static GradientDrawable paneAccent(float dp, float density) {
        AccPane g = new AccPane(density);
        g.setCornerRadius(dp * density);
        return g;
    }

    /** Semua kartu & bubble memakai aksen (seperti J'EQ). */
    public static GradientDrawable pane(float dp, float density) { return paneAccent(dp, density); }

    /** Pane yang warnanya selalu mengikuti aksen saat ini (dibaca tiap digambar). */
    static final class AccPane extends GradientDrawable {
        private final float dn; private int last;
        AccPane(float density) { dn = density; }
        @Override public void draw(android.graphics.Canvas c) {
            int ac = Ambient.accent();
            if (ac != last) { last = ac; tintPane(this, dn); }
            super.draw(c);
        }
    }
}
