package com.jefz.yt;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

/** Splash: ikon aplikasi di tengah, lebar 1/3 layar, bingkai tipis + sudut membulat, lalu memudar. */
final class Splash {
    private Splash() { }

    static void show(final Activity a) {
        final float d = a.getResources().getDisplayMetrics().density;
        int sw = a.getResources().getDisplayMetrics().widthPixels;
        int size = sw / 3;
        final FrameLayout root = new FrameLayout(a);
        root.setBackgroundColor(JTheme.bg());
        root.setClickable(true);
        FrameLayout box = new FrameLayout(a);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF000000);
        g.setCornerRadius(size * 0.22f);
        g.setStroke(Math.max(1, Math.round(d)), 0x66FFFFFF);
        box.setBackground(g);
        box.setClipToOutline(true);
        box.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), v.getWidth() * 0.22f); }
        });
        ImageView ic = new ImageView(a);
        ic.setImageResource(R.drawable.ic_launcher_fg);
        ic.setScaleX(1.5f); ic.setScaleY(1.5f);   // vektor 108dp punya ruang kosong di tepi
        box.addView(ic, new FrameLayout.LayoutParams(-1, -1));
        root.addView(box, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        a.addContentView(root, new FrameLayout.LayoutParams(-1, -1));
        box.setAlpha(0f); box.setScaleX(0.9f); box.setScaleY(0.9f);
        box.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260).start();
        root.postDelayed(() -> root.animate().alpha(0f).setDuration(280).withEndAction(() -> {
            if (root.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) root.getParent()).removeView(root);
        }).start(), 750);
    }
}
