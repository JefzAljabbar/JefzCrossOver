package com.jefz.yt;

import android.content.Context;
import android.media.audiofx.LoudnessEnhancer;

/** Tube Drive (LoudnessEnhancer) di system mix (sesi 0). */
final class Fx {
    private static LoudnessEnhancer l;
    static String status = "";
    static void apply(Context c) {
        boolean on = Eq.b(c, "master", false);
        String ts = "mati";
        int t = on ? Math.round(Math.max(0, Math.min(15, Eq.f(c, "tube", 0))) * 100) : 0;
        try {
            if (t > 0) {
                if (l == null) l = new LoudnessEnhancer(0);
                l.setTargetGain(t);
                l.setEnabled(true);
                ts = l.getTargetGain() / 100f + " dB";
            } else if (l != null) { l.release(); l = null; }
        } catch (Throwable e) { l = null; ts = "tidak didukung atau kendali diambil"; }
        status = "Tube Drive: " + ts;
    }
}
