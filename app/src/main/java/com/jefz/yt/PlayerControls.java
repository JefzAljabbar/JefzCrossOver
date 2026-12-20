package com.jefz.yt;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.*;

import androidx.media3.common.Player;

import java.util.Locale;

/** Kontrol pemutar bertema kaca: slider mentok bawah, waktu & fullscreen di atas slider, ring loading besar. */
final class PlayerControls extends FrameLayout {
    interface Cb { void minimize(); void fullscreen(); void quality(View anchor); void speed(View anchor); void next(); void prev(); }

    /** Slider tipis di dasar video. */
    static final class TimeBar extends View {
        interface Seek { void preview(long ms); void commit(long ms); }
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        long dur, pos, buf;
        boolean drag;
        Seek cb;
        private final float d = getResources().getDisplayMetrics().density;

        TimeBar(Context c) { super(c); }

        void set(long position, long buffered, long duration) {
            if (drag) return;
            pos = position; buf = buffered; dur = duration; invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), bh = (drag ? 5 : 3) * d, pad = 9 * d, y = h - pad - bh, yb = y + bh;   // naik sedikit supaya bulatan penuh
            p.setColor(0x44FFFFFF); c.drawRect(0, y, w, yb, p);
            if (dur > 0) {
                p.setColor(0x88FFFFFF); c.drawRect(0, y, w * Math.min(1f, buf / (float) dur), yb, p);
                p.setColor(0xFFFF2D55); float px = w * Math.min(1f, pos / (float) dur); c.drawRect(0, y, px, yb, p);
                c.drawCircle(px, y + bh / 2, (drag ? 8 : 5) * d, p);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (dur <= 0) return false;
            long t = (long) (Math.max(0f, Math.min(1f, e.getX() / getWidth())) * dur);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: drag = true; getParent().requestDisallowInterceptTouchEvent(true); // fallthrough
                case MotionEvent.ACTION_MOVE: pos = t; invalidate(); if (cb != null) cb.preview(t); return true;
                case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                    drag = false; pos = t; invalidate(); if (cb != null) cb.commit(t); return true;
            }
            return true;
        }
    }

    private final Player player;
    private final ImageView play, fs;
    private final TextView pos, dur, qBtn, sBtn, apBtn;
    private final TimeBar bar;
    private final View top, mid, bottom;
    final ProgressBar ring;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final float d;
    private boolean shown = true, loading;
    private final Runnable autoHide = this::hide;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!isAttachedToWindow()) return;
            long du = Math.max(0, player.getDuration() == androidx.media3.common.C.TIME_UNSET ? 0 : player.getDuration());
            if (!bar.drag) { pos.setText(fmtPos(player.getCurrentPosition())); dur.setText(" / " + fmtDur(du)); }
            bar.set(player.getCurrentPosition(), player.getBufferedPosition(), du);
            h.postDelayed(this, 400);
        }
    };
    private final Player.Listener pl = new Player.Listener() {
        @Override public void onIsPlayingChanged(boolean b) { upd(); }
        @Override public void onPlaybackStateChanged(int s) { upd(); }
        @Override public void onPlayWhenReadyChanged(boolean b, int r) { upd(); }
    };

    /** Posisi: 00:32 (atau 1:02:03). */
    static String fmtPos(long ms) {
        long s = Math.max(0, ms / 1000), hh = s / 3600, m = (s % 3600) / 60, x = s % 60;
        return hh > 0 ? String.format(Locale.US, "%d:%02d:%02d", hh, m, x) : String.format(Locale.US, "%02d:%02d", m, x);
    }

    /** Durasi: 2:04:18 atau 2:04. */
    static String fmtDur(long ms) {
        long s = Math.max(0, ms / 1000), hh = s / 3600, m = (s % 3600) / 60, x = s % 60;
        return hh > 0 ? String.format(Locale.US, "%d:%02d:%02d", hh, m, x) : String.format(Locale.US, "%d:%02d", m, x);
    }

    static String fmt(long ms) {
        long s = Math.max(0, ms / 1000), hh = s / 3600, m = (s % 3600) / 60, x = s % 60;
        return hh > 0 ? String.format(Locale.US, "%d:%02d:%02d", hh, m, x) : String.format(Locale.US, "%d:%02d", m, x);
    }

    private ImageView icon(int res, int sizeDp, int padDp) {
        ImageView i = new ImageView(getContext());
        i.setImageResource(res);
        int p = Math.round(padDp * d);
        i.setPadding(p, p, p, p);
        return i;
    }

    private GradientDrawable bubble() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x77000000); g.setStroke(Math.max(1, Math.round(d)), 0x55FFFFFF); g.setCornerRadius(14 * d);
        return g;
    }

    private TextView chip(String t) {
        TextView c = new TextView(getContext());
        c.setText(t); c.setTextColor(0xFFFFFFFF); c.setTextSize(12);
        c.setPadding(Math.round(12 * d), Math.round(6 * d), Math.round(12 * d), Math.round(6 * d));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x551C1C1C); g.setStroke(Math.round(d), 0x66FFFFFF); g.setCornerRadius(20 * d);
        c.setBackground(g);
        return c;
    }

    PlayerControls(Context c, Player p, final Cb cb) {
        super(c);
        player = p;
        d = c.getResources().getDisplayMetrics().density;

        // atas: minimize (kiri), kualitas + kecepatan (kanan)
        LinearLayout t = new LinearLayout(c);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(Math.round(6 * d), Math.round(4 * d), Math.round(10 * d), 0);
        t.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x99000000, 0x00000000}));
        ImageView min = icon(R.drawable.ic_chevron_down, 28, 8);
        min.setOnClickListener(v -> cb.minimize());
        t.addView(min, new LinearLayout.LayoutParams(Math.round(44 * d), Math.round(44 * d)));
        View sp = new View(c);
        t.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));
        qBtn = chip("Auto"); sBtn = chip("1x"); apBtn = chip("Autoplay");
        styleAp();
        apBtn.setOnClickListener(v -> { AppPrefs.set(getContext(), "autoplay", !AppPrefs.on(getContext(), "autoplay")); styleAp(); poke(); });
        qBtn.setOnClickListener(v -> { cb.quality(qBtn); poke(); });
        sBtn.setOnClickListener(v -> { cb.speed(sBtn); poke(); });
        t.addView(apBtn);
        LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(-2, -2);
        ql.leftMargin = Math.round(8 * d);
        t.addView(qBtn, ql);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, -2);
        sl.leftMargin = Math.round(8 * d);
        t.addView(sBtn, sl);
        top = t;
        addView(t, new LayoutParams(-1, -2, Gravity.TOP));

        // tengah: ring loading besar + tombol play/pause
        FrameLayout m = new FrameLayout(c);
        ring = new ProgressBar(c);
        ring.getIndeterminateDrawable().setColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN);
        ring.setVisibility(GONE);
        m.addView(ring, new FrameLayout.LayoutParams(Math.round(96 * d), Math.round(96 * d), Gravity.CENTER));
        play = icon(R.drawable.ic_pause, 30, 14);
        GradientDrawable pg = new GradientDrawable();
        pg.setShape(GradientDrawable.OVAL); pg.setColor(0x661C1C1C); pg.setStroke(Math.round(d), 0x77FFFFFF);
        play.setBackground(pg);
        play.setOnClickListener(v -> { player.setPlayWhenReady(!player.getPlayWhenReady()); poke(); });
        m.addView(play, new FrameLayout.LayoutParams(Math.round(58 * d), Math.round(58 * d), Gravity.CENTER));
        LinearLayout midRow = new LinearLayout(c);
        midRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView prev = icon(R.drawable.ic_prev, 28, 14);
        prev.setOnClickListener(v -> { cb.prev(); poke(); });
        ImageView next = icon(R.drawable.ic_next, 28, 14);
        next.setOnClickListener(v -> { cb.next(); poke(); });
        midRow.addView(prev, new LinearLayout.LayoutParams(Math.round(52 * d), Math.round(52 * d)));
        midRow.addView(m, new LinearLayout.LayoutParams(Math.round(96 * d), Math.round(96 * d)));
        midRow.addView(next, new LinearLayout.LayoutParams(Math.round(52 * d), Math.round(52 * d)));
        mid = midRow;
        addView(midRow, new LayoutParams(-2, -2, Gravity.CENTER));

        // bawah: [waktu ........ fullscreen] lalu slider mentok bawah
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xAA000000, 0x00000000}));
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Math.round(10 * d), 0, Math.round(10 * d), Math.round(3 * d));
        // waktu & layar penuh = bubble kecil tepat di atas slider
        LinearLayout tp = new LinearLayout(c);
        tp.setGravity(Gravity.CENTER_VERTICAL);
        tp.setPadding(Math.round(10 * d), Math.round(3 * d), Math.round(10 * d), Math.round(3 * d));
        tp.setBackground(bubble());
        pos = new TextView(c); dur = new TextView(c);
        pos.setTextColor(0xFFFFFFFF); pos.setTextSize(11); dur.setTextColor(0xCCFFFFFF); dur.setTextSize(11);
        pos.setText("00:00"); dur.setText(" / 0:00");
        tp.addView(pos); tp.addView(dur);
        row.addView(tp);
        View sp2 = new View(c);
        row.addView(sp2, new LinearLayout.LayoutParams(0, 1, 1f));
        fs = icon(R.drawable.ic_fullscreen, 24, 7);
        fs.setBackground(bubble());
        fs.setOnClickListener(v -> cb.fullscreen());
        row.addView(fs, new LinearLayout.LayoutParams(Math.round(32 * d), Math.round(26 * d)));
        b.addView(row, new LinearLayout.LayoutParams(-1, -2));
        bar = new TimeBar(c);
        bar.cb = new TimeBar.Seek() {
            public void preview(long ms) { pos.setText(fmtPos(ms)); }
            public void commit(long ms) { player.seekTo(ms); poke(); }
        };
        b.addView(bar, new LinearLayout.LayoutParams(-1, Math.round(26 * d)));
        bottom = b;
        addView(b, new LayoutParams(-1, -2, Gravity.BOTTOM));

        player.addListener(pl);
        upd();
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); h.post(tick); poke(); }
    @Override protected void onDetachedFromWindow() { h.removeCallbacksAndMessages(null); player.removeListener(pl); super.onDetachedFromWindow(); }

    void setLoading(boolean b) { loading = b; upd(); }
    void setFullscreen(boolean on) { fs.setImageResource(on ? R.drawable.ic_fullscreen_exit : R.drawable.ic_fullscreen); }
    void setQualityLabel(String s) { qBtn.setText(s); }

    /** Toggle autoplay (video berikutnya otomatis): terisi warna aksen saat aktif. */
    private void styleAp() {
        boolean on = AppPrefs.on(getContext(), "autoplay");
        apBtn.setText(on ? "Autoplay: On" : "Autoplay: Off");
        GradientDrawable g = new GradientDrawable();
        g.setColor(on ? ((JTheme.accent() & 0x00FFFFFF) | 0xAA000000) : 0x551C1C1C);
        g.setStroke(Math.round(d), on ? JTheme.accent() : 0x66FFFFFF);
        g.setCornerRadius(20 * d);
        apBtn.setBackground(g);
    }
    void setSpeedLabel(String s) { sBtn.setText(s); }

    private void upd() {
        boolean buffering = loading || player.getPlaybackState() == Player.STATE_BUFFERING;
        ring.setVisibility(buffering ? VISIBLE : GONE);
        play.setImageResource(player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED ? R.drawable.ic_pause : R.drawable.ic_play);
        if (buffering && !shown) show();
    }

    /** Munculkan lalu jadwalkan sembunyi otomatis (animasi cepat). */
    void show() {
        shown = true;
        for (View v : new View[]{top, mid, bottom}) { v.setVisibility(VISIBLE); v.animate().alpha(1f).setDuration(120).start(); }
        poke();
    }

    void hide() {
        if (!player.isPlaying()) return;
        shown = false;
        for (final View v : new View[]{top, mid, bottom}) v.animate().alpha(0f).setDuration(120).withEndAction(() -> { if (!shown) v.setVisibility(INVISIBLE); }).start();
    }

    void toggle() { if (shown) { shown = false; for (final View v : new View[]{top, mid, bottom}) v.animate().alpha(0f).setDuration(120).withEndAction(() -> { if (!shown) v.setVisibility(INVISIBLE); }).start(); } else show(); }
    boolean isShown2() { return shown; }

    private void poke() { h.removeCallbacks(autoHide); h.postDelayed(autoHide, 3000); }
}
