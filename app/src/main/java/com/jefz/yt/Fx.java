package com.jefz.yt;

import android.content.Context;
import android.media.audiofx.LoudnessEnhancer;
import android.media.audiofx.Virtualizer;

/** Widener (Virtualizer) dan Tube Drive (LoudnessEnhancer) di system mix (sesi 0). */
final class Fx {
    private static Virtualizer v;
    private static LoudnessEnhancer l;
    static String status = "";
    static void apply(Context c) {
        String ws = "mati", ts = "mati";
        int m = Math.round(Eq.f(c, "virtMode", 0));
        boolean on = Eq.b(c, "master", false);
        int w = on ? Math.round(Eq.f(c, "wid", 0) * 10) : 0;
        int t = on ? Math.round(Math.max(0, Math.min(15, Eq.f(c, "tube", 0))) * 100) : 0;
        try {
            if (w > 0) {
                if (v == null) {
                    try { v = new Virtualizer(Integer.MAX_VALUE, 0); }
                    catch (Throwable e) { v = new Virtualizer(0, 0); }
                }
                if (v.getStrengthSupported()) v.setStrength((short) w);
                v.setEnabled(true);
                v.forceVirtualizationMode(m == 1 ? Virtualizer.VIRTUALIZATION_MODE_BINAURAL : m == 2 ? Virtualizer.VIRTUALIZATION_MODE_TRANSAURAL : Virtualizer.VIRTUALIZATION_MODE_AUTO);
                ws = v.getStrengthSupported() ? "diminta " + w / 10 + "%, diterapkan " + v.getRoundedStrength() / 10 + "%" : "kekuatan tidak didukung";
            } else if (v != null) { v.release(); v = null; }
        } catch (Throwable e) { v = null; ws = "tidak didukung atau kendali diambil"; }
        try {
            if (t > 0) {
                if (l == null) l = new LoudnessEnhancer(0);
                l.setTargetGain(t);
                l.setEnabled(true);
                ts = l.getTargetGain() / 100f + " dB";
            } else if (l != null) { l.release(); l = null; }
        } catch (Throwable e) { l = null; ts = "tidak didukung atau kendali diambil"; }
        status = "Widener: " + ws + "\nTube Drive: " + ts;
    }
}
