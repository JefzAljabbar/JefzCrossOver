package com.jefz.yt;

import android.content.Context;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * SF Pro (gaya iOS) untuk seluruh aplikasi.
 * Tiga lapis supaya pasti terpakai: (1) tema android:fontFamily, (2) Fonts.bold()/regular() menggantikan
 * setTypeface(null, BOLD) yang diam-diam jatuh ke Roboto, (3) Fonts.watch() menyapu pohon view dan mengoreksi sisanya.
 */
final class Fonts {
    private Fonts() { }

    static Typeface REG = Typeface.DEFAULT, BOLD = Typeface.DEFAULT_BOLD;
    private static boolean loaded;

    static void init(Context c) {
        if (loaded) return;
        try {
            Typeface r = c.getResources().getFont(R.font.sf_pro);
            Typeface b = c.getResources().getFont(R.font.sf_pro_bold);
            if (r != null) REG = r;
            if (b != null) BOLD = b;
            loaded = true;
        } catch (Throwable ignored) { }
    }

    static void bold(TextView t) { t.setTypeface(BOLD); }
    static void regular(TextView t) { t.setTypeface(REG); }

    /** Terapkan ke satu TextView: tebal tetap tebal, selain itu reguler. */
    static void fix(TextView t) {
        Typeface cur = t.getTypeface();
        if (cur == REG || cur == BOLD || cur == Typeface.MONOSPACE) return;
        boolean b = cur != null && (cur.isBold() || (android.os.Build.VERSION.SDK_INT >= 28 && cur.getWeight() >= 600));
        t.setTypeface(b ? BOLD : REG);
    }

    /** Sapu seluruh pohon view sekali. */
    static void apply(View v) {
        if (v instanceof TextView) fix((TextView) v);
        Motion.auto(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) apply(g.getChildAt(i));
        }
    }

    /** Sapu sekarang dan setiap kali tata letak berubah (item list baru, panel baru), dibatasi ±250 ms. */
    static void watch(final View root) {
        apply(root);
        final long[] last = {0};
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            long n = android.os.SystemClock.uptimeMillis();
            if (n - last[0] < 250) return;
            last[0] = n;
            apply(root);
        });
    }
}
