package com.jefz.yt;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.media.AudioManager;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.*;

import java.util.ArrayList;
import java.util.List;

/** Isi halaman J'EQ (dipakai sebagai tab di MainActivity): volume master, crossover L/R, gain, limiter, blokir iklan. */
public class EqPanel extends ScrollView {
    private final float d;
    private final Context cx;
    private final List<Runnable> redraw = new ArrayList<>();

    private int dp(int v) { return Math.round(v * d); }

    /** Toggle bentuk kapsul, warna mengikuti tema (aksen saat aktif). */
    static final class Tgl extends View {
        private final float d;
        private boolean on;
        private float t;   // 0..1 posisi thumb
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        interface L { void on(boolean b); }
        private L l;

        Tgl(Context c) {
            super(c);
            d = c.getResources().getDisplayMetrics().density;
            setOnClickListener(v -> { set(!on, true); if (l != null) l.on(on); });
        }
        void listen(L x) { l = x; }
        boolean isOn() { return on; }
        void set(boolean b, boolean anim) {
            if (b == on && anim) return;
            on = b;
            if (!anim) { t = b ? 1f : 0f; invalidate(); return; }
            ValueAnimator a = ValueAnimator.ofFloat(t, b ? 1f : 0f);
            a.setDuration(140);
            a.addUpdateListener(x -> { t = (float) x.getAnimatedValue(); invalidate(); });
            a.start();
        }
        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(Math.round(50 * d), Math.round(30 * d)); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = h / 2f, pad = 3 * d;
            RectF rf = new RectF(0, 0, w, h);
            p.setStyle(Paint.Style.FILL);
            p.setColor(mix(JTheme.cur().paneFill | 0xFF000000, JTheme.accent(), t));
            p.setAlpha(t > 0.5f ? 255 : 170);
            c.drawRoundRect(rf, r, r, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1f, d));
            p.setColor(mix(JTheme.cur().paneStroke, JTheme.accent(), t));
            c.drawRoundRect(new RectF(d / 2, d / 2, w - d / 2, h - d / 2), r, r, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(mix(JTheme.text(), JTheme.onAccent(), t));
            float tr = r - pad;
            c.drawCircle(r + (w - 2 * r) * t, h / 2f, tr, p);
        }
        private static int mix(int a, int b, float f) {
            int ar = (a >> 24) & 255, rr = (a >> 16) & 255, gg = (a >> 8) & 255, bb = a & 255;
            int br = (b >> 24) & 255, r2 = (b >> 16) & 255, g2 = (b >> 8) & 255, b2 = b & 255;
            return ((int) (ar + (br - ar) * f) << 24) | ((int) (rr + (r2 - rr) * f) << 16) | ((int) (gg + (g2 - gg) * f) << 8) | (int) (bb + (b2 - bb) * f);
        }
    }

    public EqPanel(Context c) {
        super(c);
        cx = c;
        d = c.getResources().getDisplayMetrics().density;
        setClipToPadding(false);
        setFillViewport(true);
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        addView(col);

        TextView t = new TextView(c);
        t.setText("J'EQ"); t.setTextColor(JTheme.text()); t.setTextSize(22);
        t.setPadding(dp(4), 0, 0, 0);
        col.addView(t);

        final AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        final int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        final TextView big = label("", 28);
        final SeekBar vol = bar();
        vol.setMax(max);
        vol.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) {
                if (u) am.setStreamVolume(AudioManager.STREAM_MUSIC, p, 0);
                big.setText(Math.round(p * 100f / max) + "%");
            }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        redraw.add(() -> { vol.setProgress(am.getStreamVolume(AudioManager.STREAM_MUSIC)); big.setText(Math.round(vol.getProgress() * 100f / max) + "%"); });
        col.addView(pane("Volume master", label("Terhubung ke volume media HP", 12), big, vol));

        col.addView(pane("Crossover",
                toggle("Crossover aktif", "Pisahkan bass dan mid/high ke kanal berbeda", "enabled", true),
                slider("Frekuensi crossover", "Di bawah titik ini = Low (bass)", "freq", 40, 500, 5, 120, false),
                toggle("Tukar kanal L / R", "Normal: Low → R, Mid/High → L", "swap", false)));
        col.addView(pane("Gain & proteksi",
                slider("Gain Low", "Sub + bass", "lowDb", -12, 12, 0.5f, 0, true),
                slider("Gain High", "Mid + high", "highDb", -12, 12, 0.5f, 0, true),
                toggle("Limiter", "Cegah suara pecah saat gain dinaikkan", "limiter", true)));
        TextView rs = label("Reset crossover", 15);
        rs.setGravity(Gravity.CENTER); rs.setPadding(0, dp(12), 0, dp(12));
        rs.setOnClickListener(v -> { Eq.reset(cx); refresh(); });
        col.addView(pane("Lainnya", toggle("Blokir iklan", "Buang iklan & lompati iklan video", "adblock", true), rs));
        refresh();
    }

    void refresh() { for (Runnable r : redraw) r.run(); }

    private TextView label(String s, int sp) {
        TextView t = new TextView(cx);
        t.setText(s); t.setTextColor(sp >= 15 ? JTheme.text() : JTheme.sub()); t.setTextSize(sp);
        return t;
    }

    private LinearLayout pane(String title, View... kids) {
        LinearLayout p = new LinearLayout(cx);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(16), dp(12), dp(16), dp(12));
        p.setBackground(Net.pane(20, d));
        TextView t = label(title, 14); t.setTextColor(JTheme.text());
        p.addView(t);
        for (View k : kids) p.addView(k, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        p.setLayoutParams(lp);
        return p;
    }

    /** SeekBar bergaya tema: trek bulat tipis, bagian terisi = aksen, thumb bulat aksen berbingkai. */
    private SeekBar bar() {
        SeekBar sb = new SeekBar(cx);
        GradientDrawable tr = new GradientDrawable();
        tr.setColor((JTheme.text() & 0x00FFFFFF) | 0x33000000); tr.setCornerRadius(dp(3));
        tr.setSize(-1, dp(6));
        GradientDrawable fg = new GradientDrawable();
        fg.setColor(JTheme.accent()); fg.setCornerRadius(dp(3));
        fg.setSize(-1, dp(6));
        LayerDrawable ld = new LayerDrawable(new android.graphics.drawable.Drawable[]{tr, new ClipDrawable(fg, Gravity.START, ClipDrawable.HORIZONTAL)});
        ld.setId(0, android.R.id.background); ld.setId(1, android.R.id.progress);
        sb.setProgressDrawable(ld);
        GradientDrawable th = new GradientDrawable();
        th.setShape(GradientDrawable.OVAL);
        th.setColor(JTheme.accent()); th.setStroke(dp(3), JTheme.text());
        th.setSize(dp(22), dp(22));
        sb.setThumb(th);
        sb.setSplitTrack(false);
        sb.setThumbOffset(0);
        sb.setPadding(dp(11), dp(8), dp(11), dp(8));
        sb.setBackground(null);
        return sb;
    }

    private View toggle(String lb, String sub, final String key, final boolean def) {
        LinearLayout row = new LinearLayout(cx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        LinearLayout tx = new LinearLayout(cx);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.addView(label(lb, 16)); tx.addView(label(sub, 12));
        row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
        final Tgl sw = new Tgl(cx);
        row.addView(sw);
        sw.listen(on -> Eq.setB(cx, key, on));
        redraw.add(() -> sw.set(Eq.b(cx, key, def), false));
        return row;
    }

    private View slider(String lb, String sub, final String key, final float min, final float max, final float step, final float def, final boolean db) {
        LinearLayout row = new LinearLayout(cx);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(8), 0, dp(4));
        LinearLayout top = new LinearLayout(cx);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tx = new LinearLayout(cx);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.addView(label(lb, 16)); tx.addView(label(sub, 12));
        top.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView val = label("", 15);
        top.addView(val);
        row.addView(top);
        final SeekBar sb = bar();
        final int n = Math.round((max - min) / step);
        sb.setMax(n);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) {
                float v = min + p * step;
                val.setText(db ? (v > 0 ? "+" : "") + (Math.round(v * 10) / 10f) + " dB" : Math.round(v) + " Hz");
                if (u) Eq.setF(cx, key, v);
            }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        row.addView(sb, new LinearLayout.LayoutParams(-1, -2));
        redraw.add(() -> sb.setProgress(Math.round((Eq.f(cx, key, def) - min) / step)));
        return row;
    }
}
