package com.jefz.yt;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** RTA + EQ per jalur. Data grafik dibaca dari engine audio (eq.js), tanpa rekam layar / mic. */
final class RtaPanel extends LinearLayout {
    private static final String[] TYPES = {"Peak", "Low shelf", "High shelf", "High pass", "Low pass", "Band pass"};
    private final Context cx;
    private final boolean full;
    private final float d;
    private final Graph graph;
    private final LinearLayout body;
    private JSONObject m;
    private String path = "H";
    private int tab = 0, sel = -1;

    RtaPanel(Context c, boolean full) {
        super(c);
        cx = c; this.full = full;
        d = c.getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
        m = Eq.rta(c);
        graph = new Graph(c);
        addView(graph, new LayoutParams(-1, Math.round((full ? 320 : 220) * d)));
        body = new LinearLayout(c);
        body.setOrientation(VERTICAL);
        addView(body);
        build();
    }

    void reload() { m = Eq.rta(cx); sel = -1; build(); graph.invalidate(); }
    private void save() { Eq.setRta(cx, m); graph.eqCache.clear(); graph.invalidate(); }

    private JSONObject side() {
        JSONObject o = m.optJSONObject(path);
        if (o == null) { o = new JSONObject(); try { m.put(path, o); } catch (Exception ignored) { } }
        return o;
    }
    private JSONArray arr(JSONObject o, String k, double... def) {
        JSONArray a = o.optJSONArray(k);
        if (a == null) {
            a = new JSONArray();
            try { for (double v : def) a.put(v); o.put(k, a); } catch (Exception ignored) { }
        }
        return a;
    }
    private JSONArray pts() { return arr(side(), "p"); }

    private LinearLayout row() { LinearLayout r = new LinearLayout(cx); body.addView(r); return r; }
    private TextView btn(LinearLayout r, String s, boolean on, Runnable go) {
        TextView t = new TextView(cx);
        t.setText(s); t.setGravity(Gravity.CENTER); t.setTextSize(13);
        t.setTextColor(on ? Ambient.accent() : JTheme.text());
        Fonts.bold(t);
        t.setPadding(0, Math.round(10 * d), 0, Math.round(10 * d));
        t.setOnClickListener(v -> go.run());
        r.addView(t, new LayoutParams(0, -2, 1f));
        return t;
    }
    private interface Set { void v(double x) throws Exception; }
    private void slider(String name, double min, double max, double step, double cur, Set set) {
        TextView t = new TextView(cx);
        t.setTextColor(JTheme.text()); t.setTextSize(13);
        t.setText(name + ": " + Math.round(cur * 10) / 10.0);
        body.addView(t);
        GlossBar s = new GlossBar(cx);
        s.setMax((int) Math.round((max - min) / step));
        s.setProgress((int) Math.round((cur - min) / step));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int p, boolean user) {
                if (!user) return;
                double x = min + p * step;
                t.setText(name + ": " + Math.round(x * 10) / 10.0);
                try { set.v(x); save(); } catch (Exception ignored) { }
            }
            public void onStartTrackingTouch(SeekBar b) { }
            public void onStopTrackingTouch(SeekBar b) { }
        });
        body.addView(s, new LayoutParams(-1, -2));
    }

    private void build() {
        body.removeAllViews();
        graph.eqCache.clear();
        LinearLayout r = row();
        for (String p : new String[]{"H", "L"})
            btn(r, p.equals("H") ? "EQ High" : "EQ Low", path.equals(p), () -> { path = p; sel = -1; build(); graph.invalidate(); });
        if (!full) btn(r, "Perbesar", false, this::open);
        else {
            LinearLayout e = row();
            btn(e, "+ Titik", false, () -> {
                JSONArray a = pts();
                try { a.put(new JSONArray().put(path.equals("H") ? 1000 : 60).put(0).put(0).put(0)); } catch (Exception ignored) { }
                sel = a.length() - 1; save(); build();
            });
            JSONArray q = sel < 0 ? null : pts().optJSONArray(sel);
            if (q != null) {
                btn(e, TYPES[q.optInt(3)], true, () -> { try { q.put(3, (q.optInt(3) + 1) % TYPES.length); } catch (Exception ignored) { } save(); build(); });
                btn(e, "Hapus", false, () -> { pts().remove(sel); sel = -1; save(); build(); });
                slider("Q (0 = otomatis)", -20, 20, 0.5, q.optDouble(2, 0), x -> q.put(2, x));
            }
        }
        LinearLayout tabs = row();
        String[] names = {"Mixer", "Band", "Enhance", "Preset", "Grafik"};
        for (int i = 0; i < names.length; i++) { final int n = i; btn(tabs, names[i], tab == i, () -> { tab = n; build(); }); }
        if (tab == 0) {
            String[][] k = {{"voc", "Vocal (High) dB"}, {"sub", "SubBass (Low) dB"}, {"pre", "PreAmp dB"}, {"bal", "Balance High/Low"}};
            for (String[] x : k) slider(x[1], x[0].equals("pre") ? -80 : -24, x[0].equals("pre") ? 20 : 24, 0.5, m.optDouble(x[0], 0), v -> m.put(x[0], v));
        } else if (tab == 1) {
            JSONArray b = arr(side(), "b", 0, 0, 0, 0, 0);
            String[] n = {"Sub", "Bass", "Mid", "Treble", "High"};
            for (int i = 0; i < 5; i++) { final int j = i; slider(n[i] + " % (-100 = mati)", -100, 100, 1, b.optDouble(i, 0), v -> b.put(j, v)); }
        } else if (tab == 2) {
            boolean on = m.optBoolean("enh");
            btn(row(), on ? "Enhance ON" : "Enhance OFF", on, () -> { try { m.put("enh", !on); } catch (Exception ignored) { } save(); build(); });
            JSONArray e = arr(m, "e", 7, 4.5, -3.5, 4, 2.5, 2, 25);
            String[] n = {"Sub 42 Hz", "Punch 85 Hz", "Mud 280 Hz", "Tak 1 kHz", "Presence 3.2 kHz", "Air 9 kHz"};
            for (int i = 0; i < 6; i++) { final int j = i; slider(n[i], -12, 12, 0.5, e.optDouble(i), v -> e.put(j, v)); }
            slider("Subsonic Hz (0 = mati)", 0, 60, 1, e.optDouble(6), v -> e.put(6, v));
        } else if (tab == 3) {
            LinearLayout f = row();
            btn(f, "Import file", false, () -> file("import"));
            btn(f, "Export semua", false, () -> file("export"));
            btn(row(), "Simpan setelan sekarang", false, () -> { RtaPresets.save(cx, m); build(); });
            btn(row(), "Tukar High \u2194 Low", false, () -> {
                Object h = m.opt("H"), l = m.opt("L");
                try { m.put("H", l); m.put("L", h); } catch (Exception ignored) { }
                sel = -1; save(); build();
            });
            JSONArray lib = RtaPresets.list(cx);
            for (int i = 0; i < lib.length(); i++) {
                final int n = i;
                JSONObject o = lib.optJSONObject(i);
                LinearLayout p = row();
                btn(p, o.optString("name", "Preset"), false, () -> { RtaPresets.apply(cx, o); reload(); });
                btn(p, "Hapus", false, () -> { RtaPresets.remove(cx, n); build(); });
            }
        } else {
            JSONObject v = m.optJSONObject("v");
            if (v == null) { v = new JSONObject(); try { m.put("v", v); } catch (Exception ignored) { } }
            final JSONObject o = v;
            btn(row(), o.optBoolean("hold") ? "Peak hold ON" : "Peak hold OFF", o.optBoolean("hold"),
                    () -> { try { o.put("hold", !o.optBoolean("hold")); } catch (Exception ignored) { } save(); build(); });
            slider("Turun peak (dB/dtk)", 2, 60, 1, o.optDouble("decay", 12), x -> o.put("decay", x));
            String[] n = {"In", "Low", "High"};
            for (int i = 0; i < 3; i++) {
                final int k = i;
                final JSONArray st = arr(o, "st", 0, 0, 0), co = arr(o, "co", 0, 1, 2);
                LinearLayout g = row();
                btn(g, n[i] + ": " + STYLES[st.optInt(i) % STYLES.length], false,
                        () -> { try { st.put(k, (st.optInt(k) + 1) % STYLES.length); } catch (Exception ignored) { } save(); build(); });
                btn(g, "Ganti warna", false, () -> {
                    int next = 0;
                    for (int j = 0; j < COLORS.length; j++) if (color(co, k) == COLORS[j]) next = (j + 1) % COLORS.length;
                    try { co.put(k, next); } catch (Exception ignored) { }
                    save(); build();
                }).setTextColor(color(co, k));
            }
        }
    }

    private static final String[] STYLES = {"Line", "Area", "Gradient", "Bars", "Step", "Dots", "Sticks"};
    private static final int[] COLORS = {0xFF69F0AE, 0xFFFF9100, 0xFFFF4081, 0xFF00E5FF, 0xFFFFEB3B, 0xFFE040FB, 0xFFFFFFFF};
    /** Nilai kecil = indeks palet; selain itu warna ARGB dari preset RTA. */
    private static int color(JSONArray a, int k) {
        int v = a == null ? k : a.optInt(k, k);
        return v >= 0 && v < COLORS.length ? COLORS[v] : v;
    }
    private void file(String mode) {
        cx.startActivity(new android.content.Intent(cx, RtaFileActivity.class).putExtra("mode", mode));
    }

    /** Layar penuh, dikunci potrait. */
    private void open() {
        final Activity a = cx instanceof Activity ? (Activity) cx : null;
        if (a == null) return;
        final int old = a.getRequestedOrientation();
        a.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        Dialog dg = new Dialog(a, android.R.style.Theme_Black_NoTitleBar);
        ScrollView s = new ScrollView(a);
        int p = Math.round(12 * d);
        s.setPadding(p, p, p, p);
        s.addView(new RtaPanel(a, true));
        dg.setContentView(s);
        dg.setOnDismissListener(x -> { a.setRequestedOrientation(old); reload(); });
        dg.show();
    }

    private final class Graph extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[][] cur = new float[3][96];
        private final float[][] peak = new float[3][96];
        private int seen = RtaPresets.rev;
        private float range() {
            float r = 18;
            JSONArray a = pts();
            for (int i = 0; i < a.length(); i++) r = (float) Math.max(r, Math.abs(a.optJSONArray(i).optDouble(1)));
            return r;
        }
        private int drag = -1;
        private final java.util.HashMap<String, Path> eqCache = new java.util.HashMap<>();
        private final Runnable poll = new Runnable() {
            @Override public void run() {
                Rect vis = new Rect();
                if (isShown() && hasWindowFocus() && getGlobalVisibleRect(vis)) {
                    for (float[] c : cur) for (int i = 0; i < 96; i++) c[i] = Math.max(-100, c[i] - 2);
                    Web.evalEach("window.jzRta?jzRta():null", s -> {
                        if (s == null || !s.startsWith("[")) return;
                        try {
                            JSONArray a = new JSONArray(s);
                            for (int k = 0; k < 3; k++) for (int i = 0; i < 96; i++) cur[k][i] = (float) a.getJSONArray(k).getDouble(i);
                        } catch (Exception ignored) { }
                    });
                    JSONObject v = m.optJSONObject("v");
                    float fall = (float) (v == null ? 12 : v.optDouble("decay", 12)) * 0.066f;
                    for (int k = 0; k < 3; k++) for (int i = 0; i < 96; i++) peak[k][i] = Math.max(cur[k][i], peak[k][i] - fall);
                    if (seen != RtaPresets.rev) { seen = RtaPresets.rev; reload(); }
                    invalidate();
                }
                postDelayed(this, isShown() && hasWindowFocus() ? 66 : 500);
            }
        };

        Graph(Context c) { super(c); for (float[] a : cur) java.util.Arrays.fill(a, -100); for (float[] a : peak) java.util.Arrays.fill(a, -100); }
        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); post(poll); }
        @Override protected void onDetachedFromWindow() { removeCallbacks(poll); super.onDetachedFromWindow(); }

        private float fx(double f) { return (float) (Math.log(f / 20) / Math.log(1000)) * getWidth(); }
        private float gy(double g) { return (float) (0.5 - g / (2 * range())) * getHeight(); }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            p.setStyle(Paint.Style.FILL); p.setColor(0x66000000);
            c.drawRoundRect(0, 0, w, h, 14 * d, 14 * d, p);
            p.setTextSize(10 * d);
            for (int f : new int[]{50, 100, 500, 1000, 5000, 10000}) {
                p.setColor(0x33FFFFFF); p.setStrokeWidth(1);
                c.drawLine(fx(f), 0, fx(f), h, p);
                p.setColor(0x99FFFFFF);
                c.drawText(f >= 1000 ? f / 1000 + "k" : "" + f, fx(f) + 2 * d, h - 4 * d, p);
            }
            float xo = fx(Eq.f(cx, "freq", 120));
            p.setColor(0xAAFFFFFF); c.drawLine(xo, 0, xo, h, p);
            JSONObject v = m.optJSONObject("v");
            JSONArray st = v == null ? null : v.optJSONArray("st"), co = v == null ? null : v.optJSONArray("co");
            for (int k = 0; k < 3; k++) {
                int style = st == null ? 0 : st.optInt(k) % STYLES.length, cl = color(co, k);
                p.setColor(cl); p.setStrokeWidth(1.6f * d);
                Path line = new Path();
                float bw = w / 96;
                for (int i = 0; i < 96; i++) {
                    float x = (i + 0.5f) * bw, y = Math.min(h, -cur[k][i] / 100 * h);
                    if (style == 3 || style == 6) {
                        p.setStyle(Paint.Style.FILL);
                        float half = style == 3 ? bw * 0.35f : d * 0.5f;
                        c.drawRect(x - half, y, x + half, h, p);
                    } else if (style == 5) { p.setStyle(Paint.Style.FILL); c.drawCircle(x, y, 1.5f * d, p); }
                    else if (style == 4) {
                        if (i == 0) line.moveTo(0, y); else line.lineTo(i * bw, y);
                        line.lineTo((i + 1) * bw, y);
                    } else if (i == 0) line.moveTo(x, y); else line.lineTo(x, y);
                }
                p.setStyle(Paint.Style.STROKE); c.drawPath(line, p);
                if (style == 1 || style == 2) {
                    line.lineTo(w, h); line.lineTo(0, h); line.close();
                    p.setStyle(Paint.Style.FILL); p.setAlpha(60);
                    if (style == 2) { p.setAlpha(150); p.setShader(new LinearGradient(0, 0, 0, h, cl, cl & 0x00FFFFFF, Shader.TileMode.CLAMP)); }
                    c.drawPath(line, p);
                    p.setShader(null); p.setAlpha(255);
                }
                if (v != null && v.optBoolean("hold")) {
                    p.setStyle(Paint.Style.FILL); p.setColor(cl);
                    for (int i = 0; i < 96; i++) c.drawCircle((i + 0.5f) * bw, Math.min(h, -peak[k][i] / 100 * h), d, p);
                }
            }
            p.setStyle(Paint.Style.FILL);
            String[] n = {"In", "Low", "High"};
            for (int k = 0; k < 3; k++) { p.setColor(color(co, k)); c.drawText(n[k], (8 + 34 * k) * d, 14 * d, p); }
            drawEq(c, v);
            JSONArray a = pts();
            for (int i = 0; i < a.length(); i++) {
                JSONArray q = a.optJSONArray(i);
                p.setColor(i == sel ? Color.WHITE : color(co, path.equals("L") ? 1 : 2));
                float px = fx(q.optDouble(0)), py = gy(q.optDouble(1));
                c.drawCircle(px, py, (full ? 7 : 4) * d, p);
                if (i == sel || a.length() <= 16) {
                    String s = (i == sel ? Math.round(q.optDouble(0)) + " Hz  " : "") + (q.optDouble(1) > 0 ? "+" : "") + Math.round(q.optDouble(1) * 10) / 10.0;
                    p.setColor(Color.WHITE);
                    c.drawText(s, Math.max(0, Math.min(w - p.measureText(s), px - p.measureText(s) / 2)), Math.max(10 * d, py - 9 * d), p);
                }
            }
        }

        /** Respon EQ (titik + Band + Enhance) satu jalur, rumus sama dengan engine. */
        private double eqDb(String k, double f) {
            JSONObject o = m.optJSONObject(k);
            JSONArray a = o == null ? null : o.optJSONArray("p"), b = o == null ? null : o.optJSONArray("b");
            double s = 0;
            double[] lo_ = {10, 60, 250, 2000, 6000}, hi_ = {60, 250, 2000, 6000, 40000};
            for (int i = 0; b != null && i < 5; i++) {
                double t = b.optDouble(i, 0);
                s += (t <= -99.5 ? -60 : t * 0.12) * bandW(lo_[i], hi_[i], f);
            }
            s += k.equals("L") ? m.optDouble("sub", 0) * bandW(20, 250, f) : m.optDouble("voc", 0) * bandW(250, 20000, f);
            int n = a == null ? 0 : a.length();
            for (int i = 0; i < n; i++) {
                JSONArray q = a.optJSONArray(i);
                double lo = i > 0 ? a.optJSONArray(i - 1).optDouble(0) : 10, hi = i < n - 1 ? a.optJSONArray(i + 1).optDouble(0) : 25000;
                double span = Math.max(0.2, Math.log(hi / lo) / Math.log(2));
                double bw = Math.min(10, Math.max(0.05, span * 0.5 * Math.pow(1.2, -q.optDouble(2))));
                double Q = Math.min(60, Math.max(0.05, 1 / (2 * Math.sinh(Math.log(2) * bw / 2))));
                s += mag(q.optInt(3), q.optDouble(0), q.optDouble(1), Q, f);
            }
            JSONArray e = m.optJSONArray("e");
            if (m.optBoolean("enh") && e != null) {
                double[][] z = {{42, .9}, {85, 1.3}, {280, 1.1}, {1000, 1.5}, {3200, 1}};
                for (int i = 0; i < 5; i++) s += mag(0, z[i][0], e.optDouble(i), z[i][1], f);
                s += mag(2, 9000, e.optDouble(5), 0.7, f);
            }
            return s;
        }
        private double bandW(double lo, double hi, double f) {
            double x = Math.max(0, Math.min(1, Math.log(f / lo) / Math.log(2) + 0.5)), y = Math.max(0, Math.min(1, Math.log(f / hi) / Math.log(2) + 0.5));
            return x * x * (3 - 2 * x) * (1 - y * y * (3 - 2 * y));
        }
        private double mag(int t, double f0, double g, double q, double f) {
            if (f0 >= 24000 || (g == 0 && t <= 2)) return 0;
            double w = 2 * Math.PI * f0 / 48000, c = Math.cos(w), al = Math.sin(w) / (2 * q);
            double A = Math.pow(10, g / 40), r = 2 * Math.sqrt(A) * al, u = A + 1, v = A - 1;
            double[] k;
            if (t == 1) k = new double[]{A * (u - v * c + r), 2 * A * (v - u * c), A * (u - v * c - r), u + v * c + r, -2 * (v + u * c), u + v * c - r};
            else if (t == 2) k = new double[]{A * (u + v * c + r), -2 * A * (v + u * c), A * (u + v * c - r), u - v * c + r, 2 * (v - u * c), u - v * c - r};
            else if (t == 3) k = new double[]{(1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + al, -2 * c, 1 - al};
            else if (t == 4) k = new double[]{(1 - c) / 2, 1 - c, (1 - c) / 2, 1 + al, -2 * c, 1 - al};
            else if (t == 5) k = new double[]{al, 0, -al, 1 + al, -2 * c, 1 - al};
            else k = new double[]{1 + al * A, -2 * c, 1 - al * A, 1 + al / A, -2 * c, 1 - al / A};
            double x = 2 * Math.PI * f / 48000, c1 = Math.cos(x), s1 = Math.sin(x), c2 = Math.cos(2 * x), s2 = Math.sin(2 * x);
            double nr = k[0] + k[1] * c1 + k[2] * c2, ni = k[1] * s1 + k[2] * s2;
            double dr = k[3] + k[4] * c1 + k[5] * c2, di = k[4] * s1 + k[5] * s2;
            return 10 * Math.log10(Math.max(1e-9, (nr * nr + ni * ni) / (dr * dr + di * di)));
        }

        private void drawEq(Canvas c, JSONObject v) {
            float w = getWidth(), h = getHeight(), r = range();
            p.setStyle(Paint.Style.FILL); p.setStrokeWidth(1); p.setTextSize(10 * d);
            for (int i = -2; i <= 2; i++) {
                float y = gy(r * i / 2.5);
                p.setColor(0x33FFFFFF); c.drawLine(0, y, w, y, p);
                p.setColor(0xCCFFFFFF);
                String s = (i > 0 ? "+" : "") + Math.round(r * i / 2.5) + " dB";
                c.drawText(s, w - p.measureText(s) - 3 * d, y - 2 * d, p);
            }
            p.setColor(0x77FFFFFF);
            for (int db = -20; db >= -80; db -= 20) c.drawText("" + db, 3 * d, -db / 100f * h, p);
            JSONArray co = v == null ? null : v.optJSONArray("co");
            for (String k : new String[]{path.equals("H") ? "L" : "H", path}) {
                String key = k + w + "x" + h + ":" + r;
                Path line = eqCache.get(key);
                if (line == null) {
                line = new Path();
                for (int i = 0; i <= 160; i++) {
                    float y = gy(Math.max(-r, Math.min(r, eqDb(k, 20 * Math.pow(1000, i / 160.0)))));
                    if (i == 0) line.moveTo(0, y); else line.lineTo(i * w / 160, y);
                }
                eqCache.put(key, line);
                }
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth((k.equals(path) ? 2.5f : 1.2f) * d);
                p.setColor(color(co, k.equals("L") ? 1 : 2)); p.setAlpha(k.equals(path) ? 255 : 110);
                p.setPathEffect(new DashPathEffect(new float[]{8 * d, 4 * d}, 0));
                c.drawPath(line, p);
                p.setPathEffect(null); p.setAlpha(255);
            }
            p.setStyle(Paint.Style.FILL);
        }

        /** Titik hanya bisa digeser di layar penuh, supaya tidak bentrok dengan scroll. */
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (!full) return false;
            JSONArray a = pts();
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                drag = -1;
                for (int i = 0; i < a.length(); i++) {
                    JSONArray q = a.optJSONArray(i);
                    if (Math.hypot(e.getX() - fx(q.optDouble(0)), e.getY() - gy(q.optDouble(1))) < 24 * d) drag = i;
                }
                if (drag < 0) return false;
                sel = drag;
                getParent().requestDisallowInterceptTouchEvent(true);
            } else if (e.getAction() == MotionEvent.ACTION_MOVE && drag >= 0) {
                try {
                    JSONArray q = a.getJSONArray(drag);
                    q.put(0, Math.round(20 * Math.pow(1000, Math.max(0, Math.min(1, e.getX() / getWidth())))));
                    q.put(1, Math.round(Math.max(-range(), Math.min(range(), (0.5 - e.getY() / getHeight()) * 2 * range())) * 10) / 10.0);
                    save();
                } catch (Exception ignored) { }
            } else if (drag >= 0) { drag = -1; build(); }
            return true;
        }
    }
}
