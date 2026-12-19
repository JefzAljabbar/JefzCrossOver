package com.jefz.yt;

import android.app.Activity;
import android.os.Bundle;
import android.widget.FrameLayout;

/** Cadangan: J'EQ kini tab di MainActivity; activity ini hanya membungkus panel yang sama. */
public class EqActivity extends Activity {
    private EqPanel p;
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Net.init();
        float d = getResources().getDisplayMetrics().density;
        p = new EqPanel(this);
        p.setFitsSystemWindows(true);
        p.setPadding(Math.round(12 * d), Math.round(8 * d), Math.round(12 * d), Math.round(24 * d));
        setContentView(Net.wrap(this, p));
    }
    @Override protected void onResume() { super.onResume(); if (p != null) p.refresh(); }
}
