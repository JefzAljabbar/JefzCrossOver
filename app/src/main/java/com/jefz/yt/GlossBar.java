package com.jefz.yt;

import android.content.Context;
import android.graphics.Canvas;
import android.widget.SeekBar;

/** Slider glossy (lihat Gloss): sentuhan & nilai tetap ditangani SeekBar, hanya gambarnya yang diganti. */
final class GlossBar extends SeekBar {
    private final float d;

    GlossBar(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        int r = Math.round(15 * d);
        setPadding(r, 0, r, 0);   // knob bergerak di antara pusat ujung kapsul
        setBackground(null);
    }

    @Override protected synchronized void onMeasure(int w, int h) {
        setMeasuredDimension(resolveSize(getSuggestedMinimumWidth(), w), Math.round(38 * d));
    }

    @Override public synchronized void setProgress(int p) { super.setProgress(p); invalidate(); }

    @Override protected synchronized void onDraw(Canvas c) {
        float w = getWidth(), h = 30 * d;
        float fr = getMax() > 0 ? getProgress() / (float) getMax() : 0f;
        c.save();
        c.translate(0, (getHeight() - h) / 2f);
        Gloss.draw(c, w, h, fr, Ambient.accent(), d);
        c.restore();
    }
}
