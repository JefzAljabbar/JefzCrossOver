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
    private final List<GradientDrawable> accDr = new ArrayList<>();
    private final Runnable accL = this::applyAccent;

    private final List<GradientDrawable> panes = new ArrayList<>();
    private final List<TextView> accTx = new ArrayList<>();
    private final List<View> tgls = new ArrayList<>();

    private ImageView titleIc;

    private void applyAccent() {
        int ac = Ambient.accent();
        if (titleIc != null) titleIc.setColorFilter(ac, android.graphics.PorterDuff.Mode.SRC_IN);
        for (GradientDrawable g : accDr) g.setColor(ac);
        for (GradientDrawable g : panes) Net.tintPane(g, d);
        for (TextView t : accTx) t.setTextColor(ac);
        for (View v : tgls) v.invalidate();
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); Ambient.listen(accL); applyAccent(); }
    @Override protected void onDetachedFromWindow() { Ambient.unlisten(accL); super.onDetachedFromWindow(); }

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
        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(Math.round(64 * d), Math.round(32 * d)); }
        @Override protected void onDraw(Canvas c) {
            Gloss.draw(c, getWidth(), getHeight(), t, Ambient.accent(), d);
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

        LinearLayout titleRow = new LinearLayout(c);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleIc = new ImageView(c);
        titleIc.setImageResource(R.drawable.ic_eq);
        titleIc.setColorFilter(Ambient.accent(), android.graphics.PorterDuff.Mode.SRC_IN);
        titleRow.addView(titleIc, new LinearLayout.LayoutParams(dp(26), dp(26)));
        TextView t = new TextView(c);
        t.setText("J'EQ"); t.setTextColor(JTheme.text()); t.setTextSize(22);
        Fonts.bold(t);
        t.setPadding(dp(8), 0, 0, 0);
        titleRow.addView(t);
        titleRow.setPadding(dp(4), 0, 0, 0);
        col.addView(titleRow);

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
                toggle("Crossover tajam (anti-bocor)", "Suara tertunda ±0,1 dtk. Mati = IIR tanpa tunda FIR", "sharp", true),
                slider("Frekuensi crossover", "Di bawah titik ini = Low (bass)", "freq", 40, 500, 5, 120, false),
                toggle("Tukar kanal L / R", "Normal: Low → R, Mid/High → L", "swap", false)));
        col.addView(pane("Gain & proteksi",
                slider("Gain Low", "Sub + bass", "lowDb", -12, 12, 0.5f, 0, true),
                slider("Gain High", "Mid + high", "highDb", -12, 12, 0.5f, 0, true),
                toggle("Limiter", "Cegah suara pecah saat gain dinaikkan", "limiter", true)));
        col.addView(pane("Environmental Reverb",
                toggle("Reverb aktif", "Diproses sebelum crossover", "rvOn", true),
                slider("Room Level", "Level ruang (dB)", "rvRoom", -90, 0, 1, 0, true),
                slider("Reverb Decay", "Panjang gema (ms)", "rvDecay", 100, 7000, 1, 1651, false),
                slider("Reverb Level", "Level gema (dB)", "rvLevel", -90, 20, 1, 13, true),
                slider("HF Level", "Level frekuensi tinggi gema (dB)", "rvHf", -90, 0, 1, 0, true),
                slider("HF Damping", "Rasio luruh frekuensi tinggi", "rvRatio", 0.1f, 2f, 0.01f, 0.97f, false),
                slider("Diffusion", "Kehalusan pantulan (%)", "rvDiff", 0, 100, 1, 0, false),
                slider("Density", "Kerapatan gema (%)", "rvDens", 0, 100, 1, 100, false)));
        TextView rs = label("Reset J'EQ", 15);
        rs.setGravity(Gravity.CENTER); rs.setPadding(0, dp(12), 0, dp(12));
        rs.setOnClickListener(v -> { Eq.reset(cx); refresh(); });
        col.addView(pane("Lainnya", toggle("Blokir iklan", "Buang iklan & lompati iklan video", "adblock", true), rs));
        refresh();
    }

    private static String fmt(String key, float v, boolean db) {
        if (db) return (v > 0 ? "+" : "") + (Math.round(v * 10) / 10f) + " dB";
        if (key.equals("rvRatio")) return String.format(java.util.Locale.US, "%.2f", v);
        if (key.equals("rvDecay")) return Math.round(v) + " ms";
        if (key.equals("rvDiff") || key.equals("rvDens")) return Math.round(v) + " %";
        return Math.round(v) + " Hz";
    }

    void refresh() { for (Runnable r : redraw) r.run(); }

    private TextView label(String s, int sp) {
        TextView t = new TextView(cx);
        t.setText(s); t.setTextColor(sp >= 15 ? JTheme.text() : JTheme.sub()); t.setTextSize(sp);
        if (sp >= 14) Fonts.bold(t);
        return t;
    }

    private LinearLayout pane(String title, View... kids) {
        LinearLayout p = new LinearLayout(cx);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable pg = Net.paneAccent(20, d);
        panes.add(pg);
        p.setBackground(pg);
        TextView t = label(title, 14); t.setTextColor(Ambient.accent()); accTx.add(t);
        p.addView(t);
        for (View k : kids) p.addView(k, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        p.setLayoutParams(lp);
        return p;
    }

    /** Slider glossy sesuai contoh: kapsul gradasi aksen, bagian belum terisi redup, knob bulat putih-kebiruan. */
    private SeekBar bar() {
        GlossBar sb = new GlossBar(cx);
        tgls.add(sb);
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
        tgls.add(sw);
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
                val.setText(fmt(key, v, db));
                if (u) Eq.setF(cx, key, v);
            }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        row.addView(sb, new LinearLayout.LayoutParams(-1, -2));
        redraw.add(() -> {
            sb.setProgress(Math.round((Eq.f(cx, key, def) - min) / step));
            val.setText(fmt(key, min + sb.getProgress() * step, db));   // listener tidak terpanggil bila posisinya tetap
        });
        return row;
    }
}
