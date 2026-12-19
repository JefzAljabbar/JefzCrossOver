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
        t.setText("Settings"); t.setTextColor(JTheme.text()); t.setTextSize(30);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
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
            row.setBackground(Net.pane(18, d));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView n = new TextView(this);
            n.setText(jt.name); n.setTextColor(JTheme.text()); n.setTextSize(15);
            n.setTypeface(null, android.graphics.Typeface.BOLD);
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
            row.setBackground(Net.pane(18, d));
            TextView l = new TextView(this);
            l.setText(it[1]); l.setTextColor(JTheme.text()); l.setTextSize(15);
            row.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
            Switch sw = new Switch(this);
            sw.setChecked(AppPrefs.on(this, it[0]));
            sw.setOnCheckedChangeListener((v, on) -> AppPrefs.set(this, it[0], on));
            row.addView(sw);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = p / 2;
            list.addView(row, lp);
        }
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        stack.addView(root, new FrameLayout.LayoutParams(-1, -1));
        setContentView(Net.wrap(this, stack));
    }
}
