package com.jefz.yt;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.TextView;

/** Font iOS (SF Pro). Taruh file SF Pro di res/font/sf_pro.ttf (+ opsional sf_pro_bold.ttf); bila tidak ada, jatuh ke sans-serif sistem. */
final class JFont {
    private JFont() { }
    private static Typeface reg, bold;
    private static final int TAG = 0x7f0f0f0f;

    private static Typeface load(Context c, String name, Typeface fb) {
        try {
            int id = c.getResources().getIdentifier(name, "font", c.getPackageName());
            if (id != 0) { Typeface t = c.getResources().getFont(id); if (t != null) return t; }
        } catch (Throwable ignored) { }
        return fb;
    }

    static void init(Context c) {
        reg = load(c, "sf_pro", Typeface.create("sans-serif", Typeface.NORMAL));
        bold = load(c, "sf_pro_bold", load(c, "sf_pro", Typeface.create("sans-serif-medium", Typeface.NORMAL)));
    }

    private static void walk(View v) {
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            Typeface cur = t.getTypeface();
            boolean b = cur != null && cur.isBold();
            Typeface want = b ? bold : reg;
            if (t.getTag(TAG) != want) {
                t.setTag(TAG, want);
                t.setTypeface(want);
            }
        }
        if (v instanceof ViewGroup) { ViewGroup g = (ViewGroup) v; for (int i = 0; i < g.getChildCount(); i++) walk(g.getChildAt(i)); }
    }

    /** Pasang ke Activity: terapkan font pada semua TextView (termasuk yang dibuat belakangan). */
    static void attach(final Activity a) {
        if (reg == null) init(a);
        final View root = a.getWindow().getDecorView();
        root.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            private boolean pending;
            @Override public void onGlobalLayout() {
                if (pending) return;
                pending = true;
                root.postDelayed(() -> { pending = false; walk(root); }, 120);
            }
        });
        walk(root);
    }
}
