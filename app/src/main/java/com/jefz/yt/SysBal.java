package com.jefz.yt;

import android.content.Context;
import android.provider.Settings;
import com.rta.stereo.Rta;

/** Balance yang tampil = balance sistem + bagian aplikasi (-100..100). */
public final class SysBal {
    private static Context app;
    private static float sys;
    public static void refresh(Context c) { app = c.getApplicationContext(); read(); }
    private static void read() {
        if (app == null) return;
        try { sys = Settings.System.getFloat(app.getContentResolver(), "master_balance", 0f) * 100f; }
        catch (Throwable e) { sys = 0f; }
    }
    public static float get() { read(); return Math.max(-100f, Math.min(100f, sys + Rta.mix(4))); }
    public static void set(float v) {
        boolean ok = false;
        try { ok = Settings.System.putFloat(app.getContentResolver(), "master_balance", v / 100f); }
        catch (Throwable e) { /* Android menolak aplikasi biasa: dipakai balance aplikasi */ }
        if (ok) { sys = v; Rta.setMix(4, 0f); } else Rta.setMix(4, v - sys);
        Rta.save();
    }
}
