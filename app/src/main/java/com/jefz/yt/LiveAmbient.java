package com.jefz.yt;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Latar ambient LIVE: frame video 16x9 (dikirim dari halaman pemutar) dihaluskan lalu diregangkan memenuhi view; perubahan antar frame di-interpolasi. */
final class LiveAmbient extends View {
    static final int W = 16, H = 9;
    private final Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
    private final int[] cur = new int[W * H], from = new int[W * H], tgt = new int[W * H];
    private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect src = new Rect(), dst = new Rect();
    private float top = 0f, bot = 1f, fade = 0f;
    private boolean has;
    private ValueAnimator an, fadeAn;
    Runnable onFaded;
    /** false = tanpa penggelap (dipakai Shorts: gelap diberikan lapisan terpisah, supaya sumber blur bubble tetap terang). */
    boolean shade = true;
    /** Lebih kalem (Shorts, tanpa penggelap): peralihan antar frame lebih lambat & dirata-ratakan dengan frame sebelumnya, supaya tidak berkedip. */
    boolean calm = false;
    private final int[] last = new int[W * H];
    private boolean hasLast;

    LiveAmbient(Context c) { super(c); }

    /** Hanya pakai pita baris tertentu dari frame (0..1), dipakai untuk strip status bar. */
    void band(float t, float b) { top = t; bot = b; }

    private void push() {
        bmp.setPixels(cur, 0, W, 0, 0, W, H);
        Blur.blurInPlace(bmp, calm ? 2 : 1);
        invalidate();
    }

    /** Lupakan frame lama (halaman dipakai ulang untuk video lain). */
    void clear() {
        if (an != null) an.cancel();
        if (fadeAn != null) fadeAn.cancel();
        has = false; fade = 0f; hasLast = false;
        invalidate();
    }

    void setFrame(int[] px) {
        if (px == null || px.length != W * H) return;
        // frame hitam pekat = video belum/sedang memuat (bukan isi video): abaikan, tahan frame sebelumnya
        int mx = 0;
        for (int v : px) mx = Math.max(mx, Math.max((v >> 16) & 255, Math.max((v >> 8) & 255, v & 255)));
        if (mx < 8) return;
        if (calm) {   // rata-rata dengan frame sebelumnya: lonjakan warna mendadak diredam
            int[] m = new int[px.length];
            for (int i = 0; i < m.length; i++) {
                int a = px[i], b = hasLast ? last[i] : a;
                int r = (((a >> 16) & 255) + ((b >> 16) & 255)) / 2, g = (((a >> 8) & 255) + ((b >> 8) & 255)) / 2, bl = ((a & 255) + (b & 255)) / 2;
                m[i] = (r << 16) | (g << 8) | bl;
            }
            System.arraycopy(px, 0, last, 0, px.length); hasLast = true;
            px = m;
        }
        if (!has) {
            for (int i = 0; i < cur.length; i++) cur[i] = 0xFF000000 | px[i];
            has = true;
            push();
            fadeAn = ValueAnimator.ofFloat(0f, 1f);
            fadeAn.setDuration(500);
            fadeAn.addUpdateListener(a -> { fade = (float) a.getAnimatedValue(); invalidate(); });
            fadeAn.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) { if (onFaded != null) onFaded.run(); }
            });
            fadeAn.start();
            return;
        }
        System.arraycopy(cur, 0, from, 0, cur.length);
        for (int i = 0; i < tgt.length; i++) tgt[i] = 0xFF000000 | px[i];
        if (an != null) an.cancel();
        an = ValueAnimator.ofFloat(0f, 1f);
        an.setDuration(calm ? 800 : 260);
        an.setInterpolator(new LinearInterpolator());
        an.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            for (int i = 0; i < cur.length; i++) {
                int x = from[i], y = tgt[i];
                int r = (int) (((x >> 16) & 255) + (((y >> 16) & 255) - ((x >> 16) & 255)) * f);
                int g = (int) (((x >> 8) & 255) + (((y >> 8) & 255) - ((x >> 8) & 255)) * f);
                int b = (int) ((x & 255) + ((y & 255) - (x & 255)) * f);
                cur[i] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
            push();
        });
        an.start();
    }

    @Override protected void onDraw(Canvas c) {
        if (!has || getWidth() == 0 || getHeight() == 0) return;
        int r0 = Math.max(0, Math.min(H - 1, (int) (top * H))), r1 = Math.max(r0 + 1, Math.min(H, Math.round(bot * H)));
        src.set(0, r0, W, r1);
        dst.set(0, 0, getWidth(), getHeight());
        int sc = fade < 1f ? c.saveLayerAlpha(0, 0, getWidth(), getHeight(), (int) (fade * 255)) : c.save();
        c.drawBitmap(bmp, src, dst, p);
        if (shade) c.drawColor(0x880A0A0A);   // gelapkan seperti ambient thumbnail
        c.restoreToCount(sc);
    }
}
