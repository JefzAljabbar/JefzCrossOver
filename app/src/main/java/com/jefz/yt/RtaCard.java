package com.jefz.yt;

import android.content.Context;
import android.content.Intent;
import android.graphics.*;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.rta.stereo.Rta;
import com.rta.stereo.RtaActivity;

/** Kartu ringkas RTA: visual kecil, Mixer, Preset, Perbesar. */
final class RtaCard extends LinearLayout {
    private final Context cx;
    private final float d;
    RtaCard(Context c) {
        super(c);
        cx = c;
        d = c.getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
        Rta.init(c);
        reload();
    }

    private TextView text(String s, boolean accent, Runnable go) {
        TextView t = new TextView(cx);
        t.setText(s); t.setTextSize(14);
        t.setTextColor(accent ? Ambient.accent() : JTheme.text());
        t.setPadding(0, Math.round(9 * d), 0, Math.round(9 * d));
        if (go != null) { Fonts.bold(t); t.setGravity(Gravity.CENTER); t.setOnClickListener(v -> go.run()); }
        return t;
    }

    void reload() {
        removeAllViews();
        addView(new Graph(cx), new LayoutParams(-1, Math.round(170 * d)));
        addView(text("Perbesar (RTA lengkap)", true, () -> cx.startActivity(new Intent(cx, RtaActivity.class))));
        if (!Rta.unlocked()) { addView(text("Tekan Perbesar untuk membuka kunci RTA dulu.", false, null)); return; }
        boolean on = Rta.on(cx);
        addView(text(on ? "RTA ON" : "RTA OFF", on, () -> { Rta.power(cx, !on); reload(); }));
        String[] names = {"Vocal", "SubBass", "PreAmp", "Gain", "Balance"};
        int[] min = {-24, -24, -60, -60, -24}, max = {24, 24, 20, 20, 24};
        for (int i = 0; i < names.length; i++) {
            final int k = i;
            TextView label = text("", false, null);
            label.setText(names[k] + ": " + Math.round(Rta.mix(k) * 10) / 10f + " dB");
            addView(label);
            GlossBar s = new GlossBar(cx);
            s.setMax((max[k] - min[k]) * 2);
            s.setProgress(Math.round((Rta.mix(k) - min[k]) * 2));
            s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar b, int p, boolean user) {
                    if (!user) return;
                    float v = min[k] + p / 2f;
                    Rta.setMix(k, v);
                    label.setText(names[k] + ": " + v + " dB");
                }
                public void onStartTrackingTouch(SeekBar b) { }
                public void onStopTrackingTouch(SeekBar b) { Rta.save(); }
            });
            addView(s, new LayoutParams(-1, -2));
        }
        addView(text("Preset", true, null));
        String[] presets = Rta.presets();
        if (presets.length == 0) addView(text("Belum ada. Import lewat Perbesar → Preset.", false, null));
        for (int i = 0; i < presets.length; i++) {
            final int n = i;
            addView(text(presets[i], presets[i].equals(Rta.active()), () -> { Rta.apply(n); reload(); }));
        }
    }

    private static final class Graph extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Runnable tick = new Runnable() {
            @Override public void run() {
                boolean seen = hasWindowFocus() && isShown() && getGlobalVisibleRect(new Rect());
                RtaFeed.need("card", seen);
                if (seen) invalidate();
                postDelayed(this, seen ? 80 : 500);
            }
        };
        Graph(Context c) { super(c); }
        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); post(tick); }
        @Override protected void onDetachedFromWindow() { removeCallbacks(tick); RtaFeed.need("card", false); super.onDetachedFromWindow(); }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density;
            p.setStyle(Paint.Style.FILL); p.setColor(0x66000000);
            c.drawRoundRect(0, 0, w, h, 14 * d, 14 * d, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.6f * d);
            int[] col = {0xFF69F0AE, 0xFFFFEB3B, 0xFF00E5FF};
            for (int line = 0; line < 3; line++) {   // 0 = keluaran CrossOver, 1 = EQ L, 2 = EQ R
                Path path = new Path();
                for (int i = 0; i < 96; i++) {
                    float x = (i + 0.5f) / 96 * w;
                    float y = line == 0 ? -RtaFeed.db[i] / 100f * h
                            : h / 2 - Rta.curve(line - 1, (float) (20 * Math.pow(1000, i / 95.0))) / 150f * h;
                    y = Math.max(0, Math.min(h, y));
                    if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                p.setColor(col[line]); c.drawPath(path, p);
            }
            p.setStyle(Paint.Style.FILL); p.setTextSize(10 * d);
            String[] n = {"Sinyal", "EQ L", "EQ R"};
            for (int i = 0; i < 3; i++) { p.setColor(col[i]); c.drawText(n[i], (8 + 46 * i) * d, 14 * d, p); }
        }
    }
}
