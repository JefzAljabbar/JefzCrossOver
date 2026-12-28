package com.jefz.yt;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

/** Mixer Penuh: dua strip jalur (SubBass, MidHigh). Meter hanya dibaca selama layar ini tampil. */
public class MixerActivity extends Activity {
    private EqPanel p;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            Web.evalEach("window.jzMix?jzMix():null", s -> { if (s != null && s.startsWith("[")) p.meters(s); });
            h.postDelayed(this, 100);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Net.init();
        float d = getResources().getDisplayMetrics().density;
        p = new EqPanel(this, true);
        p.setFitsSystemWindows(true);
        p.setPadding(Math.round(12 * d), Math.round(8 * d), Math.round(12 * d), Math.round(24 * d));
        setContentView(Net.wrap(this, p));
    }

    @Override protected void onResume() { super.onResume(); p.refresh(); h.removeCallbacks(tick); h.post(tick); }
    @Override protected void onPause() { h.removeCallbacks(tick); super.onPause(); }
}
