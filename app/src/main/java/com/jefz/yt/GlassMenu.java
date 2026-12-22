package com.jefz.yt;

import android.app.Activity;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

import java.util.Collections;

/** Dropdown bergaya kaca (blur + transparan) yang muncul di bawah tombolnya. */
final class GlassMenu {
    private GlassMenu() { }
    interface Pick { void on(int i); }

    static void show(final Activity a, View anchor, String[] labels, int sel, final Pick pick) {
        final float d = a.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pd = Math.round(6 * d);
        box.setPadding(pd, pd, pd, pd);
        final PopupWindow[] pw = new PopupWindow[1];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView t = new TextView(a);
            t.setText((i == sel ? "✓  " : "     ") + labels[i]);
            t.setTextColor(i == sel ? 0xFFFFFFFF : 0xFFE0E0E0); t.setTextSize(15);
            t.setPadding(Math.round(14 * d), Math.round(11 * d), Math.round(18 * d), Math.round(11 * d));
            t.setOnClickListener(v -> { pw[0].dismiss(); pick.on(idx); });
            box.addView(t);
        }
        Fonts.apply(box);
        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        int sw = a.getResources().getDisplayMetrics().widthPixels, sh = a.getResources().getDisplayMetrics().heightPixels;
        box.measure(View.MeasureSpec.makeMeasureSpec(sw, View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED);
        int w = Math.max(Math.round(170 * d), box.getMeasuredWidth());
        int h = Math.min(box.getMeasuredHeight(), Math.round(sh * 0.6f));
        int[] loc = new int[2];
        anchor.getLocationOnScreen(loc);
        int x = Math.min(loc[0], sw - w - Math.round(8 * d)), y = loc[1] + anchor.getHeight() + Math.round(4 * d);
        if (y + h > sh - Math.round(8 * d)) y = Math.max(Math.round(8 * d), loc[1] - h - Math.round(4 * d));
        x = Math.max(Math.round(8 * d), x);
        Blur.Src src = new Blur.Src();
        View decor = a.getWindow().getDecorView();
        if (Blur.enabled) src.setRect(Blur.bitmapRect(Collections.singletonList(decor), x, y, w, h, false), x, y, w, h);
        sv.setBackground(new Blur.Glass(sv, src, 16 * d, 0xCC000000, 0x44FFFFFF, d));
        pw[0] = new PopupWindow(sv, w, h, true);
        pw[0].setBackgroundDrawable(new ColorDrawable(0));
        pw[0].setOutsideTouchable(true);
        pw[0].showAtLocation(decor, Gravity.NO_GRAVITY, x, y);
        Motion.from(sv, anchor);
    }
}
