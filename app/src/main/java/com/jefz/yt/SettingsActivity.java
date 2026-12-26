package com.jefz.yt;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.*;

/** Pengaturan: saklar On/Off untuk semua fitur. */
public class SettingsActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        final float d = getResources().getDisplayMetrics().density;
        final int p = Math.round(12 * d);
        FrameLayout stack = new FrameLayout(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back);
        back.setPadding(p, p, p, p);
        back.setOnClickListener(v -> finish());
        top.addView(back, new LinearLayout.LayoutParams(Math.round(52 * d), Math.round(52 * d)));
        root.addView(top);
        TextView t = new TextView(this);
        t.setText("Settings"); t.setTextColor(JTheme.text()); t.setTextSize(30); Fonts.bold(t);
        Fonts.bold(t);
        t.setPadding(p + 4, 0, p, p);
        root.addView(t);
        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(p, 0, p, p);
        TextView th = new TextView(this);
        th.setText("Theme"); th.setTextColor(JTheme.sub()); th.setTextSize(13);
        th.setPadding(p + 4, p / 2, p, p / 2);
        list.addView(th);
        for (final JTheme jt : JTheme.ALL) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(p + 4, p, p, p);
            row.setBackground(Net.paneAccent(18, d));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView n = new TextView(this);
            n.setText(jt.name); n.setTextColor(JTheme.text()); n.setTextSize(15); Fonts.bold(n);
            Fonts.bold(n);
            TextView ds = new TextView(this);
            ds.setText(jt.desc); ds.setTextColor(JTheme.sub()); ds.setTextSize(12);
            col.addView(n); col.addView(ds);
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView ck = new TextView(this);
            ck.setText(jt == JTheme.cur() ? "\u2713" : ""); ck.setTextColor(JTheme.text()); ck.setTextSize(20);
            row.addView(ck);
            row.setOnClickListener(v -> {
                if (jt == JTheme.cur()) return;
                JTheme.set(this, jt);
                recreate();
            });
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
            tp.bottomMargin = p / 2;
            list.addView(row, tp);
        }
        TextView ft = new TextView(this);
        ft.setText("Features"); ft.setTextColor(JTheme.sub()); ft.setTextSize(13);
        ft.setPadding(p + 4, p, p, p / 2);
        list.addView(ft);
        for (final String[] it : AppPrefs.ALL) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(p + 4, p, p, p);
            row.setBackground(Net.paneAccent(18, d));
            TextView l = new TextView(this);
            l.setText(it[1]); l.setTextColor(JTheme.text()); l.setTextSize(15); Fonts.bold(l);
            row.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
            EqPanel.Tgl sw = new EqPanel.Tgl(this);
            sw.set(AppPrefs.on(this, it[0]), false);
            sw.listen(on -> { AppPrefs.set(this, it[0], on); if (it[0].equals("video_prefetch")) VideoPool.refresh(this); if (it[0].equals("anim_bg")) { Ambient.live = on; recreate(); } });
            row.addView(sw);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = p / 2;
            list.addView(row, lp);
        }
        LinearLayout acBox = new LinearLayout(this);
        acBox.setOrientation(LinearLayout.VERTICAL);
        acBox.setPadding(p + 4, p, p, p);
        acBox.setBackground(Net.paneAccent(18, d));
        LinearLayout acRow = new LinearLayout(this);
        acRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView acL = new TextView(this);
        acL.setText("Manual accent color (runs cooler)"); acL.setTextColor(JTheme.text()); acL.setTextSize(15); Fonts.bold(acL);
        acRow.addView(acL, new LinearLayout.LayoutParams(0, -2, 1f));
        EqPanel.Tgl acSw = new EqPanel.Tgl(this);
        acSw.set(Ambient.manual, false);
        acRow.addView(acSw);
        acBox.addView(acRow);
        final LinearLayout dots = new LinearLayout(this);
        dots.setPadding(0, p, 0, 0);
        dots.setVisibility(Ambient.manual ? android.view.View.VISIBLE : android.view.View.GONE);
        final android.view.View[] dv = new android.view.View[Ambient.COLORS.length];
        final Runnable mark = () -> {
            for (int i = 0; i < dv.length; i++) {
                android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
                g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                g.setColor(Ambient.COLORS[i]);
                if (Ambient.COLORS[i] == Ambient.color) g.setStroke(Math.round(3 * d), JTheme.text());
                dv[i].setBackground(g);
            }
        };
        for (int i = 0; i < dv.length; i++) {
            final int col = Ambient.COLORS[i];
            dv[i] = new android.view.View(this);
            dv[i].setOnClickListener(v -> { Ambient.setManual(this, true, col); mark.run(); });
            FrameLayout cell = new FrameLayout(this);
            cell.addView(dv[i], new FrameLayout.LayoutParams(Math.round(28 * d), Math.round(28 * d), Gravity.CENTER));
            dots.addView(cell, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        mark.run();
        acSw.listen(on -> { Ambient.setManual(this, on, Ambient.color); dots.setVisibility(on ? android.view.View.VISIBLE : android.view.View.GONE); });
        acBox.addView(dots);
        LinearLayout.LayoutParams acLp = new LinearLayout.LayoutParams(-1, -2);
        acLp.bottomMargin = p / 2;
        list.addView(acBox, acLp);
        LinearLayout adRow = new LinearLayout(this);
        adRow.setGravity(Gravity.CENTER_VERTICAL);
        adRow.setPadding(p + 4, p, p, p);
        adRow.setBackground(Net.paneAccent(18, d));
        LinearLayout adTx = new LinearLayout(this);
        adTx.setOrientation(LinearLayout.VERTICAL);
        TextView adL = new TextView(this);
        adL.setText("Block ads"); adL.setTextColor(JTheme.text()); adL.setTextSize(15); Fonts.bold(adL);
        TextView adS = new TextView(this);
        adS.setText("Remove ads & skip video ads"); adS.setTextColor(JTheme.sub()); adS.setTextSize(12);
        adTx.addView(adL); adTx.addView(adS);
        adRow.addView(adTx, new LinearLayout.LayoutParams(0, -2, 1f));
        EqPanel.Tgl adSw = new EqPanel.Tgl(this);
        adSw.set(Eq.b(this, "adblock", true), false);
        adSw.listen(on -> Eq.setB(this, "adblock", on));
        adRow.addView(adSw);
        LinearLayout.LayoutParams adLp = new LinearLayout.LayoutParams(-1, -2);
        adLp.bottomMargin = p / 2;
        list.addView(adRow, adLp);
        TextView vt = new TextView(this);
        vt.setText("Video preload (when the switch above is on)"); vt.setTextColor(JTheme.sub()); vt.setTextSize(13);
        vt.setPadding(p + 4, p, p, p / 2);
        list.addView(vt);
        int[] cn = VideoPool.COUNTS, rs = VideoPool.RES, gp = VideoPool.GAPS;
        String[] cnN = new String[cn.length], rsN = new String[rs.length];
        for (int i = 0; i < cn.length; i++) cnN[i] = cn[i] + " videos";
        for (int i = 0; i < rs.length; i++) rsN[i] = rs[i] + "p";
        list.addView(opt("Videos to preload", cnN, cn, "vp_count", 10, d, p), optLp(p));
        list.addView(opt("Quality per video (lower = less data)", rsN, rs, "vp_res", 144, d, p), optLp(p));
        list.addView(opt("Load speed (delay between videos)", new String[]{"Fast", "Normal", "Slow"}, gp, "vp_gap", 700, d, p), optLp(p));
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        stack.addView(root, new FrameLayout.LayoutParams(-1, -1));
        setContentView(Net.wrap(this, stack));
        Motion.stagger(list);
    }

    private LinearLayout.LayoutParams optLp(int p) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = p / 2;
        return lp;
    }

    /** Baris pilihan: ketuk untuk berganti ke nilai berikutnya, lalu video siaga disiapkan ulang. */
    private LinearLayout opt(String label, final String[] names, final int[] vals, final String key, int def, float d, int p) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(p + 4, p, p, p);
        row.setBackground(Net.paneAccent(18, d));
        TextView l = new TextView(this);
        l.setText(label); l.setTextColor(JTheme.text()); l.setTextSize(15); Fonts.bold(l);
        row.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView val = new TextView(this);
        val.setTextColor(JTheme.text()); val.setTextSize(15); Fonts.bold(val);
        Fonts.bold(val);
        int cur = AppPrefs.num(this, key, def), ci = 0;
        for (int i = 0; i < vals.length; i++) if (vals[i] == cur) ci = i;
        val.setText(names[ci]);
        row.addView(val);
        row.setOnClickListener(v -> {
            int c0 = AppPrefs.num(this, key, def), k = 0;
            for (int i = 0; i < vals.length; i++) if (vals[i] == c0) k = i;
            k = (k + 1) % vals.length;
            AppPrefs.setNum(this, key, vals[k]);
            val.setText(names[k]);
            VideoPool.refresh(this);
        });
        return row;
    }
}
