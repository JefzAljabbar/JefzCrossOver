package com.jefz.yt;

import android.content.Context;
import android.graphics.Canvas;
import android.widget.SeekBar;

/** Slider glossy (lihat Gloss): sentuhan & nilai tetap ditangani SeekBar, hanya gambarnya yang diganti. */
final class GlossBar extends SeekBar {
    private final float d;

    int reset = -1;                 // posisi bawaan; -1 = tanpa reset (volume)
    private OnSeekBarChangeListener ls;
    private long lastUp, downAt;
    private float downX;
    private boolean eat;
    @Override public void setOnSeekBarChangeListener(OnSeekBarChangeListener l) { ls = l; super.setOnSeekBarChangeListener(l); }
    @Override public boolean onTouchEvent(android.view.MotionEvent e) {
        int a = e.getActionMasked();
        if (a == android.view.MotionEvent.ACTION_DOWN) {
            eat = reset >= 0 && e.getEventTime() - lastUp < 320 && Math.abs(e.getX() - downX) < 56 * d;
            downAt = e.getEventTime(); downX = e.getX();
            if (eat) {
                lastUp = 0; setProgress(reset);
                if (ls != null) { ls.onProgressChanged(this, reset, true); ls.onStopTrackingTouch(this); }
            }
        }
        if (eat) return true;
        if (a == android.view.MotionEvent.ACTION_UP)
            lastUp = e.getEventTime() - downAt < 250 && Math.abs(e.getX() - downX) < 12 * d ? e.getEventTime() : 0;
        return super.onTouchEvent(e);
    }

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
