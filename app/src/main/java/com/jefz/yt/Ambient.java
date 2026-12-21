package com.jefz.yt;

import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/** Latar ambient Home yang dipakai bersama semua halaman + warna aksen turunannya (dipakai slider J'EQ dll). */
final class Ambient {
    private Ambient() { }

    static String top = "", bot = "";
    private static int accent = 0;   // 0 = pakai aksen tema
    private static final List<Runnable> ls = new ArrayList<>();

    private static long lastPx;
    /** Aksen dari frame video 16x9 (throttle ~1 dtk). */
    static void accentFromPx(int[] px) {
        long n = android.os.SystemClock.uptimeMillis();
        if (px == null || px.length != 144 || n - lastPx < 900) return;
        lastPx = n;
        int[] a = new int[144];
        for (int i = 0; i < 144; i++) a[i] = 0xFF000000 | px[i];
        accentFrom(Bitmap.createBitmap(a, 16, 9, Bitmap.Config.ARGB_8888));
    }

    /** Ada video biasa yang diputar: latar & aksen seluruh app (termasuk Home) mengikuti halaman pemutar. Shorts tidak termasuk. */
    static boolean video() { return PlayerHolder.active() && PlayerHolder.thumb != null && !PlayerHolder.thumb.isEmpty(); }

    static int accent() { return accent != 0 ? accent : JTheme.accent(); }
    static void listen(Runnable r) { if (!ls.contains(r)) ls.add(r); }
    static void unlisten(Runnable r) { ls.remove(r); }

    /** Hitung warna aksen dari thumbnail kecil (20x12): rata-rata berbobot kejenuhan, lalu dicerahkan. */
    static void accentFrom(Bitmap b) {
        if (b == null || b.getWidth() == 0 || b.getHeight() == 0) return;
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        float[] hsv = new float[3];
        double r = 0, g = 0, bl = 0, sw = 0;
        for (int p : px) {
            Color.colorToHSV(p, hsv);
            double wt = hsv[1] * hsv[2];
            wt *= wt;
            r += Color.red(p) * wt; g += Color.green(p) * wt; bl += Color.blue(p) * wt; sw += wt;
        }
        int na;
        if (sw < 0.02) na = 0xFFEDEDED;   // thumbnail abu-abu: aksen putih lembut
        else {
            Color.colorToHSV(Color.rgb((int) (r / sw), (int) (g / sw), (int) (bl / sw)), hsv);
            hsv[1] = Math.min(1f, Math.max(hsv[1], 0.55f));
            hsv[2] = 0.95f;
            na = Color.HSVToColor(hsv);
        }
        ui.post(() -> fadeTo(na));
    }

    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static ValueAnimator anim;
    private static int target;

    /** Aksen berganti bertahap (rona berputar lewat jalur terpendek), bukan loncat. */
    private static void fadeTo(final int na) {
        if (na == target || (target != 0 && near(na, target))) return;
        target = na;
        if (anim != null) anim.cancel();
        final float[] a = new float[3], b = new float[3], m = new float[3];
        Color.colorToHSV(accent(), a);
        Color.colorToHSV(na, b);
        if (a[1] < 0.08f) a[0] = b[0];   // abu-abu tidak punya rona: pakai rona lawannya
        if (b[1] < 0.08f) b[0] = a[0];
        final float dh = ((b[0] - a[0] + 540f) % 360f) - 180f;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(900);
        anim.addUpdateListener(v -> {
            float t = (float) v.getAnimatedValue();
            m[0] = (a[0] + dh * t + 360f) % 360f;
            m[1] = a[1] + (b[1] - a[1]) * t;
            m[2] = a[2] + (b[2] - a[2]) * t;
            accent = t >= 1f ? na : Color.HSVToColor(m);
            for (Runnable x : new ArrayList<>(ls)) x.run();
        });
        anim.start();
    }

    /** Selisih sangat kecil (frame video berurutan) diabaikan supaya tidak menggambar ulang terus. */
    private static boolean near(int x, int y) {
        return Math.abs(Color.red(x) - Color.red(y)) + Math.abs(Color.green(x) - Color.green(y)) + Math.abs(Color.blue(x) - Color.blue(y)) < 12;
    }
}
