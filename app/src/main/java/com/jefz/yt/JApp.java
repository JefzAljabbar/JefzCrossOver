package com.jefz.yt;

import android.app.Activity;
import android.app.Application;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.util.Map;
import java.util.WeakHashMap;
import java.io.StringWriter;

/** Menyimpan log crash supaya bisa ditampilkan saat aplikasi dibuka lagi. */
public class JApp extends Application {
    private Activity front;

    private static void redraw(View v) {
        if (v.getVisibility() != View.VISIBLE || v instanceof WebView) return;
        v.invalidate();
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) redraw(((ViewGroup) v).getChildAt(i));
    }

    @Override public void onCreate() {
        super.onCreate();
        AppPrefs.migrate(this);
        try { com.rta.stereo.Rta.boot(this); Eq.route(this); } catch (Throwable ignored) { }
        Net.ctx = this;
        Fonts.init(this);
        Web.init(this);
        PlayerHolder.get(this);   // pasang autoplay global sejak proses hidup (tidak bergantung pada layar pemutar)
        JTheme.load(this);
        Ambient.load(this);
        Ambient.listen(() -> { if (front != null) redraw(front.getWindow().getDecorView()); });   // gradasi aksen terlihat di semua halaman
        com.jefz.locker.LockerManager.watch(this, () -> {
            if (PlayerHolder.player != null) PlayerHolder.player.pause();
            stopService(new android.content.Intent(this, PlaybackService.class));
        });
        SysBal.refresh(this);
        Fx.apply(this);
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            private final Map<Activity, String> seen = new WeakHashMap<>();
            private int started;
            private boolean skip(Activity a) { return a instanceof PlayerActivity || a instanceof ShortsActivity; }
            @Override public void onActivityCreated(Activity a, Bundle b) { seen.put(a, JTheme.cur().id); }
            @Override public void onActivityResumed(final Activity a) {
                front = a;
                if (MiniBar.wanted(a)) MiniBar.of(a).resume();
                if (skip(a)) return;
                String prev = seen.get(a);
                String now = JTheme.cur().id;
                if (prev != null && !prev.equals(now)) {
                    seen.put(a, now);
                    a.getWindow().getDecorView().post(a::recreate);
                }
            }
            @Override public void onActivityStarted(Activity a) { started++; Web.front = true; }
            @Override public void onActivityPaused(Activity a) {
                if (front == a) front = null;
                if (MiniBar.wanted(a)) MiniBar.of(a).pause();
            }
            @Override public void onActivityStopped(Activity a) {
                // app keluar dari layar (termasuk PiP ditutup / layar mati) + "Playing in background" off => jeda
                if (--started <= 0 && !AppPrefs.on(JApp.this, "bg_play") && PlayerHolder.player != null) {
                    started = 0;
                    PlayerHolder.player.pause();
                }
                Web.front = started > 0;
                if (started <= 0 && AppPrefs.on(JApp.this, "bg_play")) Web.revive();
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
