package com.jefz.yt;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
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

/** Isi halaman J'EQ (dipakai sebagai tab di MainActivity): volume master, tone, crossover L/R, gain, limiter, reverb. Tiap kartu punya reset; kartu tone/crossover/reverb bisa disembunyikan. */
public class EqPanel extends ScrollView {
    private final float d;
    private final Context cx;
    private final List<Runnable> redraw = new ArrayList<>();
    private final List<GradientDrawable> accDr = new ArrayList<>();
    private final Runnable accL = this::applyAccent;

    private final List<GradientDrawable> panes = new ArrayList<>();
    private final List<TextView> accTx = new ArrayList<>();
    private final List<View> tgls = new ArrayList<>();
    private final List<ImageView> accIc = new ArrayList<>();

    private ImageView titleIc;

    private void applyAccent() {
        int ac = Ambient.accent();
        if (titleIc != null) titleIc.setColorFilter(ac, android.graphics.PorterDuff.Mode.SRC_IN);
        for (GradientDrawable g : accDr) g.setColor(ac);
        for (GradientDrawable g : panes) Net.tintPane(g, d);
        for (TextView t : accTx) t.setTextColor(ac);
        for (ImageView v : accIc) v.setColorFilter(ac, android.graphics.PorterDuff.Mode.SRC_IN);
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
            a.setDuration(220); a.setInterpolator(Motion.EASE);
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

    /** Isi kartu: saat terkunci sentuhan diabaikan (scroll tetap jalan). Terkunci lagi 30 dtk setelah sentuhan terakhir. */
    static final class LockBox extends LinearLayout {
        boolean locked;
        Runnable changed;
        private final Runnable auto = () -> set(true);
        LockBox(Context c) { super(c); setOrientation(VERTICAL); set(true); }
        void set(boolean b) {
            locked = b;
            removeCallbacks(auto);
            if (!b) postDelayed(auto, 30000);
            setAlpha(b ? 0.5f : 1f);
            if (changed != null) changed.run();
        }
        @Override public boolean onInterceptTouchEvent(android.view.MotionEvent e) { return locked && !onNav(this, e.getRawX(), e.getRawY()); }
        /** Tombol buka layar (tag "nav") tetap bisa dipakai walau kartu terkunci. */
        private static boolean onNav(View v, float x, float y) {
            if ("nav".equals(v.getTag())) {
                int[] at = new int[2];
                v.getLocationOnScreen(at);
                return x >= at[0] && x < at[0] + v.getWidth() && y >= at[1] && y < at[1] + v.getHeight();
            }
            if (v instanceof android.view.ViewGroup) {
                android.view.ViewGroup g = (android.view.ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) if (onNav(g.getChildAt(i), x, y)) return true;
            }
            return false;
        }
        @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
            if (!locked) { removeCallbacks(auto); postDelayed(auto, 30000); }
            return super.dispatchTouchEvent(e);
        }
        @Override protected void onDetachedFromWindow() { set(true); super.onDetachedFromWindow(); }
    }

    private boolean mixer;
    private final MeterBar[] meterBars = new MeterBar[2];

    public EqPanel(Context c) { this(c, false); }

    EqPanel(Context c, boolean fullMixer) {
        super(c);
        mixer = fullMixer;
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
        t.setText(mixer ? "Mixer Penuh" : "J'EQ"); t.setTextColor(JTheme.text()); t.setTextSize(22);
        Fonts.bold(t);
        t.setPadding(dp(8), 0, 0, 0);
        titleRow.addView(t);
        titleRow.setPadding(dp(4), 0, 0, 0);
        col.addView(titleRow);
        if (mixer) { buildMixer(col); refresh(); return; }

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
        final android.content.BroadcastReceiver volRx = new android.content.BroadcastReceiver() {
            @Override public void onReceive(Context x, android.content.Intent i) {
                int v = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                vol.setProgress(v); big.setText(Math.round(v * 100f / max) + "%");
            }
        };
        vol.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
                android.content.IntentFilter f = new android.content.IntentFilter("android.media.VOLUME_CHANGED_ACTION");
                if (android.os.Build.VERSION.SDK_INT >= 33) cx.getApplicationContext().registerReceiver(volRx, f, Context.RECEIVER_EXPORTED);
                else cx.getApplicationContext().registerReceiver(volRx, f);
                volRx.onReceive(cx, null);
            }
            @Override public void onViewDetachedFromWindow(View v) {
                try { cx.getApplicationContext().unregisterReceiver(volRx); } catch (Exception ignored) { }
            }
        });
        redraw.add(() -> { vol.setProgress(am.getStreamVolume(AudioManager.STREAM_MUSIC)); big.setText(Math.round(vol.getProgress() * 100f / max) + "%"); });
        final java.util.function.Consumer<View> master = from -> Ask.confirm(cx, "Reset semua setelan J'EQ ke bawaan?", "Reset", () -> { Eq.reset(cx); refresh(); });
        TextView rs = label("Reset Master", 15);
        rs.setGravity(Gravity.CENTER); rs.setPadding(0, dp(12), 0, dp(12));
        rs.setOnClickListener(master::accept);
        col.addView(pane("Volume master", "vol", false, null,
                toggle("Master ON/OFF", "Off = suara asli (Crossover, Tone, Reverb, RTA dilewati)", "master", false),
                label("Terhubung ke volume media HP", 12), big, vol, rs));

        col.addView(pane("Tone", "tone", true, cardReset("Tone", "tnOn", "paBass", "paTreble", "tnBassF", "tnTrebleF", "paBassQ", "paTrebleQ"),
                toggle("Tone aktif", "Bass → jalur SubBass · Treble → jalur MidHigh", "tnOn", false),
                row2(knob("Bass", "paBass", 0, 100, 1, 0, false, 112), knob("Treble", "paTreble", 0, 100, 1, 0, false, 112)),
                row2(knob("Bass Freq", "tnBassF", 20, 250, 1, 90, false, 84), knob("Treble Freq", "tnTrebleF", 5000, 15000, 10, 10000, false, 84)),
                row2(knob("Bass Q", "paBassQ", 0.1f, 2f, 0.05f, 0.8f, false, 84), knob("Treble Q", "paTrebleQ", 0.1f, 2f, 0.05f, 0.6f, false, 84))));
        col.addView(pane("Crossover", "xo", true, cardReset("Crossover", "enabled", "sharp", "freq", "freqH", "lowCut", "leak", "chMode", "swap"),
                toggle("Crossover aktif", "Pisahkan bass dan mid/high ke kanal berbeda", "enabled", false),
                toggle("Crossover tajam", "Mati = alami (24 dB/okt) · Nyala = brickwall, sub bisa berdengung", "sharp", false),
                freqPair(),
                slider("Potong bawah", "Opsional · Mati = semua frekuensi lewat", "lowCut", 0, 60, 1, 0, false),
                slider("Kebocoran CrossOver", "0% = anti bocor · 100% = mono", "leak", 0, 100, 1, 0, false),
                dropdown("Channel Mode", "Normal: Low → R, Mid/High → L · Swap: kebalikannya · Mono: L = R setelah crossover",
                        new String[]{"Normal", "Swap", "Mono"})));
        col.addView(pane("Gain", "gain", false, cardReset("Gain", "lowDb", "highDb"),
                slider("Gain Low", "Sub + bass", "lowDb", -12, 12, 0.5f, 0, true),
                slider("Gain High", "Mid + high", "highDb", -12, 12, 0.5f, 0, true),
                label("Puncak dijaga limiter otomatis, jadi boost tidak membuat bass pecah", 12)));
        col.addView(pane("Environmental Reverb", "rv", true, cardReset("Reverb", "rvOn", "rvRoom", "rvHf", "rvDecay", "rvRatio", "rvLevel", "rvDiff", "rvDens"),
                toggle("Reverb aktif", "Diproses sebelum crossover", "rvOn", false),
                slider("Room Level", "Level ruang (dB)", "rvRoom", -90, 0, 1, 0, true),
                slider("Reverb Decay", "Panjang gema (ms)", "rvDecay", 100, 7000, 1, 1651, false),
                slider("Reverb Level", "Level gema (dB)", "rvLevel", -90, 20, 1, 13, true),
                slider("HF Level", "Level frekuensi tinggi gema (dB)", "rvHf", -90, 0, 1, 0, true),
                slider("HF Damping", "Rasio luruh frekuensi tinggi", "rvRatio", 0.1f, 2f, 0.01f, 0.97f, false),
                slider("Diffusion", "Kehalusan pantulan (%)", "rvDiff", 0, 100, 1, 0, false),
                slider("Density", "Kerapatan gema (%)", "rvDens", 0, 100, 1, 100, false)));
        final RtaCard rta = new RtaCard(c, this::refresh);
        redraw.add(rta::reload);
        col.addView(pane("RTA", "rta", false, null, rta));
        refresh();
    }

    /** Bar level jalur + reduksi gain (kompresor / de-esser). */
    static final class MeterBar extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private float pk = -90, gr;
        MeterBar(Context c) { super(c); }
        void set(float peak, float reduction) { pk = peak; gr = reduction; invalidate(); }
        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), Math.round(34 * getResources().getDisplayMetrics().density)); }
        @Override protected void onDraw(android.graphics.Canvas c) {
            float d = getResources().getDisplayMetrics().density, w = getWidth(), top = 4 * d, bot = 14 * d;
            p.setColor(JTheme.sub()); p.setAlpha(60); c.drawRoundRect(0, top, w, bot, 5 * d, 5 * d, p);
            p.setColor(Ambient.accent()); p.setAlpha(255);
            c.drawRoundRect(0, top, w * Math.max(0f, Math.min(1f, (pk + 48f) / 48f)), bot, 5 * d, 5 * d, p);
            p.setColor(JTheme.sub()); p.setTextSize(11 * d);
            c.drawText((pk <= -89 ? "senyap" : Math.round(pk) + " dB") + (gr < -0.1f ? "  ·  reduksi " + (Math.round(gr * 10) / 10f) + " dB" : ""), 0, 30 * d, p);
        }
    }

    void meters(String json) {
        try {
            org.json.JSONArray a = new org.json.JSONArray(json);
            if (meterBars[0] != null) meterBars[0].set((float) a.getDouble(0), (float) a.getDouble(1));
            if (meterBars[1] != null) meterBars[1].set((float) a.getDouble(2), (float) (a.getDouble(3) + a.getDouble(4)));
        } catch (Exception ignored) { }
    }

    private void buildMixer(LinearLayout col) {
        col.addView(pane("Master", "mxm", true, cardReset("Master", "freq", "freqH"),
                toggle("Crossover aktif", "Strip di bawah bekerja saat Crossover aktif", "enabled", false),
                toggle("Tone aktif", "Bass → SubBass · Treble → MidHigh", "tnOn", false),
                freqPair()));
        col.addView(strip(0, "SubBass", "L"));
        col.addView(strip(1, "MidHigh", "H"));
        final android.widget.TextView st = new android.widget.TextView(col.getContext());
        st.setTextColor(0xFF9AA4B2);
        st.post(new Runnable() { public void run() { st.setText(Fx.status); st.postDelayed(this, 500); } });
        String fx = "Tube · Saturation";
        col.addView(pane(fx, "wts", true, cardReset(fx, "tube", "satOn", "drive"),
                slider("Tube Drive", "", "tube", 0, 15, 0.1f, 0, true),
                toggle("Saturation", "Hanya video di aplikasi ini", "satOn", false),
                slider("Drive", "", "drive", 1, 10, 1, 3, false),
                st));
        TextView more = label("EQ parametrik · FFT · Enhance  →  RTA Penuh", 15);
        more.setGravity(Gravity.CENTER); more.setPadding(0, dp(18), 0, dp(18));
        more.setOnClickListener(v -> cx.startActivity(new android.content.Intent(cx, com.rta.stereo.RtaActivity.class)));
        col.addView(more);
    }

    private View freqPair() {
        LinearLayout box = new LinearLayout(cx);
        box.setOrientation(LinearLayout.VERTICAL);
        String[] names = {"SubBass · kanal R", "MidHigh · kanal L", "Balance"};
        String[] subs = {"0 Hz → 25 kHz", "25 kHz → 0 Hz", "Kiri ↔ kanan"};
        final TextView[] t = new TextView[3];
        final SeekBar[] s = new SeekBar[3];
        final boolean[] held = new boolean[3];
        final Runnable show = () -> {
            SysBal.refresh(cx);
            for (int i = 0; i < 3; i++) {
                float v = i == 2 ? SysBal.get() : Eq.f(cx, i == 0 ? "freq" : "freqH", Eq.f(cx, "freq", 120));
                if (!held[i]) s[i].setProgress(freqPos(i, v));
                t[i].setText(i == 2 ? Math.round(v) + " %" : v >= 1000 ? String.format(java.util.Locale.US, "%.1f kHz", v / 1000) : Math.round(v) + " Hz");
            }
        };
        for (int i = 0; i < 3; i++) {
            final int k = i;
            LinearLayout row = new LinearLayout(cx);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, dp(8), 0, dp(4));
            LinearLayout top = new LinearLayout(cx);
            top.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout tx = new LinearLayout(cx);
            tx.setOrientation(LinearLayout.VERTICAL);
            tx.addView(label(names[i], 16)); tx.addView(label(subs[i], 12));
            top.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
            t[i] = label("", 15);
            top.addView(t[i]);
            row.addView(top);
            s[i] = bar();
            s[i].setMax(k == 2 ? 200 : 1000);
            ((GlossBar) s[i]).reset = freqPos(k, k == 2 ? 0 : 120);
            s[i].setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar b, int p, boolean user) {
                    if (!user) return;
                    if (k == 2) SysBal.set(p - 100);
                    else {
                        double x = (k == 0 ? p : 1000 - p) / 1000.0;
                        Eq.setF(cx, k == 0 ? "freq" : "freqH", Math.round(25000 * x * x * x));
                    }
                    show.run();
                }
                public void onStartTrackingTouch(SeekBar b) { held[k] = true; }
                public void onStopTrackingTouch(SeekBar b) { held[k] = false; }
            });
            row.addView(s[i], new LinearLayout.LayoutParams(-1, -2));
            box.addView(row);
        }
        box.post(new Runnable() { public void run() { show.run(); box.postDelayed(this, 500); } });
        return box;
    }

    /** Posisi slider: kanal R 0 Hz di kiri, kanal L 25 kHz di kiri; skala melengkung agar bass mudah diatur. */
    private static int freqPos(int i, float v) {
        if (i == 2) return Math.round(v) + 100;
        int p = (int) Math.round(Math.cbrt(v / 25000.0) * 1000);
        return i == 0 ? p : 1000 - p;
    }

    private View strip(int i, String name, String k) {
        boolean high = i == 1;
        List<View> v = new ArrayList<>();
        List<String> keys = new ArrayList<>(java.util.Arrays.asList(high ? "highDb" : "lowDb", high ? "paTreble" : "paBass"));
        for (String n : new String[]{"mxMute", "mxSolo", "mxInv", "mxDly", "mxCmp", "mxThr", "mxRat", "mxMk"}) keys.add(n + k);
        meterBars[i] = new MeterBar(cx);
        tgls.add(meterBars[i]);
        v.add(meterBars[i]);
        v.add(toggle("Mute", "Bisukan jalur ini", "mxMute" + k, false));
        v.add(toggle("Solo", "Hanya jalur ini yang bunyi", "mxSolo" + k, false));
        v.add(toggle("Balik fase", "Polaritas 180°, untuk menyatukan sub dan mid", "mxInv" + k, false));
        v.add(slider("Gain", "Sama dengan Gain di J'EQ", high ? "highDb" : "lowDb", -12, 12, 0.5f, 0, true));
        v.add(slider("Delay", "Menyelaraskan jarak speaker", "mxDly" + k, 0, 20, 0.1f, 0, false));
        v.add(row2(knob(high ? "Treble" : "Bass", high ? "paTreble" : "paBass", 0, 100, 1, 0, false, 96), knob("Makeup", "mxMk" + k, 0, 12, 0.5f, 0, false, 96)));
        v.add(toggle("Kompresor", "Meratakan puncak jalur ini", "mxCmp" + k, false));
        v.add(row2(knob("Threshold", "mxThr" + k, -30, 0, 1, -12, false, 84), knob("Ratio", "mxRat" + k, 1, 8, 0.5f, 3, false, 84)));
        if (!high) {
            java.util.Collections.addAll(keys, "punch", "guardDb", "safeLim", "lowCut");
            v.add(toggle("Limiter SubBass", "Menjaga SubBass tidak pecah. MidHigh tidak pernah dilimit", "safeLim", true));
            v.add(slider("Hentakan Bass", "Hanya awal pukulan yang diangkat · 0 = mati", "punch", 0, 100, 5, 60, false));
            v.add(slider("Penjaga sub", "Di bawah 45 Hz ditahan halus saat lebih keras dari ini · 0 = mati", "guardDb", -24, 0, 1, -8, false));
            v.add(slider("Potong bawah", "Opsional · Mati = semua frekuensi lewat", "lowCut", 0, 60, 1, 0, false));
        }
        if (high) {
            java.util.Collections.addAll(keys, "mxDs", "mxDsF", "mxDsT", "mxDsR");
            v.add(toggle("De-esser", "Meredam desis \"s\" hanya saat muncul", "mxDs", false));
            v.add(row2(knob("Frekuensi", "mxDsF", 4000, 10000, 100, 6500, false, 84), knob("Ambang", "mxDsT", -40, -10, 1, -30, false, 84)));
            v.add(row2(knob("Maks potong", "mxDsR", 0, 12, 0.5f, 6, false, 84), new View(cx)));
        }
        return pane(name, "mx" + k, true, cardReset(name, keys.toArray(new String[0])), v.toArray(new View[0]));
    }

    private static String fmt(String key, float v, boolean db) {
        if (key.startsWith("mxDly")) return (Math.round(v * 10) / 10f) + " ms";
        if (db) return (v > 0 ? "+" : "") + (Math.round(v * 10) / 10f) + " dB";
        if (key.equals("lowCut")) return v < 1 ? "Mati" : Math.round(v) + " Hz";
        if (key.equals("guardDb")) return v > -0.5f ? "Mati" : Math.round(v) + " dB";
        if (key.equals("rvRatio")) return String.format(java.util.Locale.US, "%.2f", v);
        if (key.equals("rvDecay")) return Math.round(v) + " ms";
        if (key.equals("rvDiff") || key.equals("rvDens") || key.equals("leak") || key.equals("punch")) return Math.round(v) + " %";
        return Math.round(v) + " Hz";
    }

    void refresh() { for (Runnable r : redraw) r.run(); }

    private TextView label(String s, int sp) {
        TextView t = new TextView(cx);
        t.setText(s); t.setTextColor(sp >= 15 ? JTheme.text() : JTheme.sub()); t.setTextSize(sp);
        if (sp >= 14) Fonts.bold(t);
        return t;
    }

    /** Reset satu kartu: hanya kunci miliknya yang kembali bawaan. */
    private java.util.function.Consumer<View> cardReset(final String name, final String... keys) {
        return from -> Ask.confirm(cx, "Reset " + name + " ke bawaan?", "Reset", () -> { Eq.resetKeys(cx, keys); refresh(); Toast.makeText(cx, name + " direset", Toast.LENGTH_SHORT).show(); });
    }

    private ImageView icon(int res, String desc) {
        ImageView v = new ImageView(cx);
        v.setImageResource(res); v.setContentDescription(desc);
        v.setPadding(dp(8), dp(8), dp(8), dp(8));
        v.setColorFilter(Ambient.accent(), android.graphics.PorterDuff.Mode.SRC_IN);
        accIc.add(v);
        return v;
    }

    /**
     * Kartu dengan ikon reset (pojok kanan atas) dan, bila hide=true, ikon tampil/sembunyi.
     * Saat disembunyikan hanya anak pertama (saklar utama) yang tampil. Bawaan: tersembunyi.
     */
    private LinearLayout pane(String title, final String card, boolean hide, final java.util.function.Consumer<View> reset, View... kids) {
        LinearLayout p = new LinearLayout(cx);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable pg = Net.paneAccent(20, d);
        panes.add(pg);
        p.setBackground(pg);
        LinearLayout head = new LinearLayout(cx);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = label(title, 14); t.setTextColor(Ambient.accent()); accTx.add(t);
        head.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        final LockBox box = card.equals("vol") ? null : new LockBox(cx);   // Mixer Penuh tanpa kunci
        if (reset != null) {
            ImageView rs = icon(R.drawable.ic_reset, "Reset " + title);
            rs.setOnClickListener(v -> {
                if (box != null && box.locked) Toast.makeText(cx, "Kartu terkunci", Toast.LENGTH_SHORT).show();
                else reset.accept(v);
            });
            head.addView(rs, new LinearLayout.LayoutParams(dp(38), dp(38)));
        }
        if (box != null) {
            final ImageView lock = icon(R.drawable.ic_lock, "Kunci " + title);
            box.changed = () -> lock.setImageResource(box.locked ? R.drawable.ic_lock : R.drawable.ic_lock_open);
            lock.setOnClickListener(v -> box.set(!box.locked));
            head.addView(lock, new LinearLayout.LayoutParams(dp(38), dp(38)));
        }
        final ImageView eye = hide ? icon(R.drawable.ic_eye, "Tampil / sembunyi") : null;
        if (eye != null) head.addView(eye, new LinearLayout.LayoutParams(dp(38), dp(38)));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2);
        hl.topMargin = reset == null && box == null ? 0 : -dp(6); hl.rightMargin = -dp(8);
        p.addView(head, hl);
        final List<View> fold = new ArrayList<>();
        for (int i = 0; i < kids.length; i++) {
            (box != null ? box : p).addView(kids[i], new LinearLayout.LayoutParams(-1, -2));
            if (hide && i > 0) fold.add(kids[i]);
        }
        if (box != null) p.addView(box, new LinearLayout.LayoutParams(-1, -2));
        if (eye != null) {
            final Runnable apply = () -> {
                boolean h = Eq.hidden(cx, card);
                for (View v : fold) v.setVisibility(h ? View.GONE : View.VISIBLE);
                eye.setImageResource(h ? R.drawable.ic_eye : R.drawable.ic_eye_off);
            };
            eye.setOnClickListener(v -> { Eq.setHidden(cx, card, !Eq.hidden(cx, card)); apply.run(); });
            apply.run();
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        p.setLayoutParams(lp);
        return p;
    }

    private LinearLayout row2(View a, View b) {
        LinearLayout r = new LinearLayout(cx);
        r.setGravity(Gravity.CENTER_HORIZONTAL);
        r.setPadding(0, dp(8), 0, dp(4));
        r.addView(a, new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(b, new LinearLayout.LayoutParams(0, -2, 1f));
        return r;
    }

    private static String kfmt(String key, float v) {
        if (key.startsWith("mxRat")) return (Math.round(v * 10) / 10f) + " : 1";
        if (key.startsWith("mxThr") || key.startsWith("mxMk") || key.equals("mxDsT") || key.equals("mxDsR")) return (Math.round(v * 10) / 10f) + " dB";
        if (key.equals("paBass") || key.equals("paTreble")) return Math.round(v) + " %";
        if (key.endsWith("Q")) return String.format(java.util.Locale.US, "Q %.2f", v);
        return v >= 1000 ? String.format(java.util.Locale.US, "%.1f kHz", v / 1000f) : Math.round(v) + " Hz";
    }

    /** Knob putar (Tone): label di atas, nilai di bawah. Ketuk 2x = bawaan, tekan lama = ketik nilai. */
    private View knob(String lb, final String key, float min, float max, float step, final float def, final boolean bip, int sizeDp) {
        LinearLayout c = new LinearLayout(cx);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView name = label(lb, 13);
        final ToneKnob k = new ToneKnob(cx);
        k.configure(min, max, def, step, bip, lb);
        tgls.add(k);
        final TextView val = label("", 14);
        k.listen((v, u) -> { val.setText(kfmt(key, v)); if (u) Eq.setF(cx, key, v); });
        redraw.add(() -> { k.set(Eq.f(cx, key, def)); val.setText(kfmt(key, k.get())); });
        c.addView(name);
        LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp));
        kp.topMargin = dp(4); kp.bottomMargin = dp(2);
        c.addView(k, kp);
        c.addView(val);
        return c;
    }

    /** Baris pilihan (dropdown bergaya kaca). Disimpan sebagai indeks bilangan bulat. */
    private View dropdown(String lb, String sub, final String[] names) {
        LinearLayout row = new LinearLayout(cx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        LinearLayout tx = new LinearLayout(cx);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.addView(label(lb, 16)); tx.addView(label(sub, 12));
        row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView pill = label("", 15);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(14), dp(8), dp(12), dp(8));
        GradientDrawable pg = Net.paneAccent(14, d);
        panes.add(pg);
        pill.setBackground(pg);
        pill.setOnClickListener(v -> {
            if (!(cx instanceof Activity)) return;
            GlassMenu.show((Activity) cx, pill, names, Eq.chMode(cx), i -> { Eq.setI(cx, "chMode", i); pill.setText(names[i] + "  \u25BE"); });
        });
        row.addView(pill, new LinearLayout.LayoutParams(-2, -2));
        redraw.add(() -> pill.setText(names[Math.max(0, Math.min(names.length - 1, Eq.chMode(cx)))] + "  \u25BE"));
        return row;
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
        sw.listen(on -> { Eq.setB(cx, key, on); if (key.equals("master")) { com.rta.stereo.Rta.sync(cx); refresh(); } });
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
        ((GlossBar) sb).reset = Math.round((def - min) / step);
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
