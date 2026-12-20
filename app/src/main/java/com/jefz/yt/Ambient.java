package com.jefz.yt;

import android.graphics.Bitmap;
import android.graphics.Color;

import java.util.ArrayList;
import java.util.List;

/** Latar ambient Home yang dipakai bersama semua halaman + warna aksen turunannya (dipakai slider J'EQ dll). */
final class Ambient {
    private Ambient() { }

    static String top = "", bot = "";
    private static int accent = 0;   // 0 = pakai aksen tema
    private static final List<Runnable> ls = new ArrayList<>();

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
        if (na == accent) return;
        accent = na;
        for (Runnable x : new ArrayList<>(ls)) x.run();
    }
}
