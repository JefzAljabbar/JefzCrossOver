package com.jefz.yt;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.StateListAnimator;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;

/** Satu aturan gerak seluruh app: ease-out · stagger 50 ms per item · tekan 0.96 + pegas · 200–300 ms · muncul dari tombol asalnya. */
final class Motion {
    private Motion() { }

    static final Interpolator EASE = new PathInterpolator(0.23f, 1f, 0.32f, 1f);
    static final int DUR = 240, STEP = 50;

    private static AnimatorSet scale(View v, float to, int dur, Interpolator ip) {
        AnimatorSet s = new AnimatorSet();
        s.playTogether(ObjectAnimator.ofFloat(v, View.SCALE_X, to), ObjectAnimator.ofFloat(v, View.SCALE_Y, to));
        s.setDuration(dur); s.setInterpolator(ip);
        return s;
    }

    /** Tekan = mengecil 0.96, lepas = memantul seperti pegas. Memakai StateListAnimator, jadi listener sentuh yang ada tidak terganggu. */
    static void press(View v) {
        if (v.getStateListAnimator() != null) return;
        StateListAnimator a = new StateListAnimator();
        a.addState(new int[]{android.R.attr.state_pressed}, scale(v, 0.96f, 100, EASE));
        a.addState(new int[]{}, scale(v, 1f, 300, new OvershootInterpolator(3f)));
        v.setStateListAnimator(a);
    }

    /** Dipanggil penyapu view: hanya tombol kecil yang bisa diklik (area besar seperti lapisan video tidak ikut). */
    static void auto(View v) {
        int h = v.getHeight();
        if (h > 0 && h <= 120 * v.getResources().getDisplayMetrics().density && v.hasOnClickListeners()) press(v);
    }

    /** Anak-anak yang tampil masuk berurutan, jeda 50 ms. */
    static void stagger(final ViewGroup g) {
        g.post(() -> {
            float dy = 14 * g.getResources().getDisplayMetrics().density;
            for (int i = 0, n = 0; i < g.getChildCount() && n < 8; i++) {
                View c = g.getChildAt(i);
                if (c.getVisibility() != View.VISIBLE) continue;
                c.setAlpha(0f); c.setTranslationY(dy);
                c.animate().alpha(1f).translationY(0f).setStartDelay(STEP * n++).setDuration(DUR).setInterpolator(EASE)
                        .withEndAction(() -> c.animate().setStartDelay(0)).start();
            }
        });
    }

    /** Panel / menu / dialog tumbuh dari posisi tombol yang membukanya. */
    static void from(final View target, final View origin) {
        target.setAlpha(0f);
        target.post(() -> {
            int[] t = new int[2], o = new int[2];
            target.setScaleX(1f); target.setScaleY(1f);
            target.getLocationOnScreen(t); origin.getLocationOnScreen(o);
            target.setPivotX(Math.max(0, Math.min(target.getWidth(), o[0] + origin.getWidth() / 2 - t[0])));
            target.setPivotY(Math.max(0, Math.min(target.getHeight(), o[1] + origin.getHeight() / 2 - t[1])));
            target.setScaleX(0.9f); target.setScaleY(0.9f);
            target.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(DUR).setInterpolator(EASE).start();
        });
    }
}
