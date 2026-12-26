package com.jefz.yt;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Latar abu/hitam/putih beranimasi pelan & halus (loop mulus 60 detik). */
public class WaterView extends View {
    // x, y, radius(frac), fase, kecepatan(1/2), warna
    private static final float[][] B = {
        {.15f, .12f, .75f, 0f,   1, 0},
        {.85f, .35f, .70f, .3f,  2, 1},
        {.40f, .90f, .80f, .6f,  1, 2},
        {.90f, .85f, .60f, .15f, 2, 3},
        {.10f, .60f, .55f, .8f,  1, 4}};
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint[] ps = new Paint[B.length];
    private float t, w, h;
    private ValueAnimator an;
    private long drawn;

    public WaterView(Context c) { super(c); }

    @Override protected void onSizeChanged(int nw, int nh, int ow, int oh) {
        w = nw; h = nh;
        float m = Math.max(w, h);
        for (int i = 0; i < B.length; i++) {
            float r = B[i][2] * m;
            int col = JTheme.cur().blobs[(int) B[i][5]];
            ps[i] = new Paint(Paint.ANTI_ALIAS_FLAG);
            ps[i].setShader(new RadialGradient(0, 0, r, col, col & 0x00FFFFFF, Shader.TileMode.CLAMP));
        }
    }

    /** Animasi hanya jalan bila diizinkan di Settings dan jendelanya terlihat. */
    private void sync() {
        if (!Ambient.live || !isAttachedToWindow() || getWindowVisibility() != VISIBLE) {
            if (an != null) { an.cancel(); an = null; }
            return;
        }
        if (an != null) return;
        an = ValueAnimator.ofFloat(0f, 1f);
        an.setDuration(60000); an.setInterpolator(new LinearInterpolator());
        an.setRepeatCount(ValueAnimator.INFINITE);
        an.addUpdateListener(a -> {
            long now = android.os.SystemClock.uptimeMillis();
            if (now - drawn < 50) return;
            drawn = now; t = (float) a.getAnimatedValue(); invalidate();
        });
        float keep = t;
        an.start();
        an.setCurrentFraction(keep);
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); sync(); invalidate(); }
    @Override protected void onWindowVisibilityChanged(int v) { super.onWindowVisibilityChanged(v); sync(); }
    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); sync(); }
    @Override protected void onDetachedFromWindow() { if (an != null) { an.cancel(); an = null; } super.onDetachedFromWindow(); }

    @Override protected void onDraw(Canvas c) {
        c.drawColor(JTheme.cur().bg);
        float m = Math.max(w, h);
        for (int i = 0; i < B.length; i++) {
            if (ps[i] == null) return;
            double a = 2 * Math.PI * (t * B[i][4] + B[i][3]);
            float x = B[i][0] * w + (float) Math.sin(a) * 0.22f * w;
            float y = B[i][1] * h + (float) Math.cos(a) * 0.14f * h;
            c.save(); c.translate(x, y);
            c.drawCircle(0, 0, B[i][2] * m, ps[i]);
            c.restore();
        }
    }
}
