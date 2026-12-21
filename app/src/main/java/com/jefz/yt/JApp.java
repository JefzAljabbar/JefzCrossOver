package com.jefz.yt;

import android.app.Activity;
import android.app.Application;
import android.os.Build;
import android.os.Bundle;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.util.Map;
import java.util.WeakHashMap;
import java.io.StringWriter;

/** Menyimpan log crash supaya bisa ditampilkan saat aplikasi dibuka lagi. */
public class JApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        Net.ctx = this;
        Fonts.init(this);
        Web.init(this);
        PlayerHolder.get(this);   // pasang autoplay global sejak proses hidup (tidak bergantung pada layar pemutar)
        JTheme.load(this);
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            private final Map<Activity, String> seen = new WeakHashMap<>();
            private int started;
            private boolean skip(Activity a) { return a instanceof PlayerActivity || a instanceof ShortsActivity; }
            @Override public void onActivityCreated(Activity a, Bundle b) { seen.put(a, JTheme.cur().id); }
            @Override public void onActivityResumed(final Activity a) {
                if (skip(a)) return;
                String prev = seen.get(a);
                String now = JTheme.cur().id;
                if (prev != null && !prev.equals(now)) {
                    seen.put(a, now);
                    a.getWindow().getDecorView().post(a::recreate);
                }
            }
            @Override public void onActivityStarted(Activity a) { started++; }
            @Override public void onActivityPaused(Activity a) { }
            @Override public void onActivityStopped(Activity a) {
                // app keluar dari layar (termasuk PiP ditutup / layar mati) + "Playing in background" off => jeda
                if (--started <= 0 && !AppPrefs.on(JApp.this, "bg_play") && PlayerHolder.player != null) {
                    started = 0;
                    PlayerHolder.player.pause();
                }
            }
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
            @Override public void onActivityDestroyed(Activity a) { }
        });
        final Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                StringWriter sw = new StringWriter();
                e.printStackTrace(new PrintWriter(sw));
                String s = Build.MANUFACTURER + " " + Build.MODEL + " / Android " + Build.VERSION.RELEASE
                        + "\nThread: " + t.getName() + "\n\n" + sw;
                try (FileOutputStream o = new FileOutputStream(new File(getFilesDir(), "crash.txt"))) {
                    o.write(s.getBytes("UTF-8"));
                }
            } catch (Throwable ignored) { }
            if (old != null) old.uncaughtException(t, e);
        });
    }
}
