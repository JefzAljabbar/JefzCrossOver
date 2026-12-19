package com.jefz.yt;

import android.app.Activity;
import android.media.AudioManager;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

import java.util.ArrayList;
import java.util.List;

/** Halaman J'EQ: volume master, crossover L/R, gain Low/High, limiter, blokir iklan. Mesin audionya jalan di video WebView. */
public class EqActivity extends Activity {
    private float d;
    private final List<Runnable> redraw = new ArrayList<>();

    private int dp(int v) { return Math.round(v * d); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Net.init();
        d = getResources().getDisplayMetrics().density;
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), dp(8), dp(12), dp(24));
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setFitsSystemWindows(true);
        sv.addView(col);

        LinearLayout hd = new LinearLayout(this);
        hd.setGravity(Gravity.CENTER_VERTICAL);
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back);
        back.setPadding(dp(10), dp(10), dp(10), dp(10));
        back.setOnClickListener(v -> finish());
        hd.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView t = new TextView(this);
        t.setText("J'EQ"); t.setTextColor(JTheme.text()); t.setTextSize(22);
        hd.addView(t);
        col.addView(hd);

        // volume master (volume media HP)
        final AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        final int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        final TextView big = label("", 28);
        final SeekBar vol = new SeekBar(this);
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
        rs.setOnClickListener(v -> { Eq.reset(this); for (Runnable r : redraw) r.run(); });
        col.addView(pane("Lainnya", toggle("Blokir iklan", "Buang iklan & lompati iklan video", "adblock", true), rs));
        setContentView(Net.wrap(this, sv));
        for (Runnable r : redraw) r.run();
    }

    @Override protected void onResume() { super.onResume(); for (Runnable r : redraw) r.run(); }

    private TextView label(String s, int sp) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextColor(sp >= 15 ? JTheme.text() : JTheme.sub()); t.setTextSize(sp);
        return t;
    }

    private LinearLayout pane(String title, View... kids) {
        LinearLayout p = new LinearLayout(this);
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

    private View toggle(String lb, String sub, final String key, final boolean def) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.addView(label(lb, 16)); tx.addView(label(sub, 12));
        row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
        final Switch sw = new Switch(this);
        row.addView(sw);
        sw.setOnCheckedChangeListener((v, on) -> Eq.setB(this, key, on));
        redraw.add(() -> sw.setChecked(Eq.b(this, key, def)));
        return row;
    }

    private View slider(String lb, String sub, final String key, final float min, final float max, final float step, final float def, final boolean db) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.addView(label(lb, 16)); tx.addView(label(sub, 12));
        top.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView val = label("", 15);
        top.addView(val);
        row.addView(top);
        final SeekBar sb = new SeekBar(this);
        final int n = Math.round((max - min) / step);
        sb.setMax(n);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) {
                float v = min + p * step;
                val.setText(db ? (v > 0 ? "+" : "") + (Math.round(v * 10) / 10f) + " dB" : Math.round(v) + " Hz");
                if (u) Eq.setF(EqActivity.this, key, v);
            }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        row.addView(sb);
        redraw.add(() -> sb.setProgress(Math.round((Eq.f(this, key, def) - min) / step)));
        return row;
    }
}
