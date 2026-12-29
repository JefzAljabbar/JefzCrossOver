package com.jefz.yt;

import android.content.Context;
import android.os.Looper;
import android.os.PowerManager;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.SimpleBasePlayer;
import androidx.media3.common.VideoSize;

import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Player media3 yang "memutar" video lewat WebView YouTube: semua perintah (play, seek, kecepatan, kualitas)
 * diteruskan ke elemen &lt;video&gt; di halaman, dan statusnya dibaca balik tiap 400 ms.
 * Dengan begini PlayerControls, notifikasi/MediaSession, mini player dan PiP tetap memakai antarmuka Player biasa.
 */
public final class WebPlayer extends SimpleBasePlayer {
    private static WebPlayer inst;
    private final Context app;
    private boolean loaded, want;
    private int st = Player.STATE_IDLE, vw, vh;
    private long pos, dur = C.TIME_UNSET, buf;
    private float speed = 1f, reqSpeed = 1f;
    private int reqQ;
    private boolean fresh, started, extPaused;
    private long lastKick;
    private long pausedSince;
    private int sCnt, eCnt;
    private String vid = "";
    private final List<Integer> heights = new ArrayList<>();
    private PowerManager.WakeLock wl;

    private WebPlayer(Context c) { super(Looper.getMainLooper()); app = c.getApplicationContext(); }

    public static synchronized WebPlayer get(Context c) {
        if (inst == null) inst = new WebPlayer(c);
        return inst;
    }

    public boolean idle() { return !loaded || st == Player.STATE_IDLE; }
    public List<Integer> heights() { return new ArrayList<>(heights); }
    public String videoId() { return vid; }
    /** Video yang diminta sudah melapor durasinya (halaman sudah memuatnya). */
    boolean ready() { return loaded && dur != C.TIME_UNSET; }

    /** Muat video baru (thread utama). quality 0 = auto. */
    public void load(String id, long startMs, int quality, float rate) {
        vid = id; loaded = true; want = true; extPaused = false; st = Player.STATE_BUFFERING;
        pos = Math.max(0, startMs); dur = C.TIME_UNSET; buf = 0; vw = vh = 0; speed = reqSpeed = rate; reqQ = quality; fresh = true; started = false;
        heights.clear();
        Web.loadVideo(app, id, startMs, quality);
        invalidateState();
    }

    /** Pakai WebView siaga yang sudah dimuat (lihat VideoPool): tinggal dilepas, tanpa memuat halaman lagi. */
    public void adopted(String id, int quality, float rate) {
        vid = id; loaded = true; want = true; extPaused = false; st = Player.STATE_BUFFERING;
        pos = 0; dur = C.TIME_UNSET; buf = 0; vw = vh = 0; speed = reqSpeed = rate; reqQ = quality; fresh = true; started = false; sCnt = eCnt = 0;
        heights.clear();
        Web.js("jz.rel()");
        invalidateState();
    }

    public void setQuality(int h) { Web.js("jz.q(" + h + ")"); }

    void onCrash() { want = false; loaded = false; vid = ""; st = Player.STATE_IDLE; invalidateState(); }

    void onState(String json) {
        if (!loaded) return;
        try {
            JSONObject j = new JSONObject(json);
            String pid = j.optString("i", "");
            if (vid.length() == 11 && !pid.isEmpty() && !pid.equals(vid)) return;   // status dari halaman video lama: abaikan
            boolean p = j.optBoolean("p"), s = j.optBoolean("s"), e = j.optBoolean("e");
            double d = j.optDouble("d", 0);
            pos = (long) (j.optDouble("c", 0) * 1000);
            buf = (long) (j.optDouble("b", 0) * 1000);
            dur = d > 0 ? (long) (d * 1000) : C.TIME_UNSET;
            vw = j.optInt("w"); vh = j.optInt("h");
            if (fresh) {   // halaman baru siap: kirim kualitas/kecepatan/putar yang diminta (sebelum ini skrip halaman belum ada)
                fresh = false; speed = reqSpeed;
                Web.js("jz.rate(" + reqSpeed + ")"); if (want) Web.js("jz.play()");
            } else speed = (float) j.optDouble("r", 1);
            // Jangan percaya "pause" dari halaman: YouTube sering menjeda sendiri. Hanya perintah native yang mengubah `want`.
            // x = dijeda sistem/app lain: ikut jeda, jangan direbut balik. Lanjut sendiri hanya bila sistem yang melanjutkan.
            if (j.optInt("x") == 1) { if (want) { want = false; extPaused = true; } }
            else if (extPaused && p) { want = true; extPaused = false; }
            long now = System.currentTimeMillis();
            if (!(want && !p && !s && !e && !fresh)) pausedSince = 0;
            else {
                if (pausedSince == 0) pausedSince = now;
                if (now - pausedSince > 3000 && now - lastKick > 4000 && Web.mayResume(true)) { lastKick = now; Web.js("jz.play()"); }
            }
            if (p && !s && !fresh && j.optInt("rs") >= 3 && dur != C.TIME_UNSET && !started) { started = true; try { com.rta.stereo.Rta.sync(app); } catch (Throwable ignored) { } }
            if (s) sCnt++; else sCnt = 0;
            if (e) eCnt++; else eCnt = 0;
            st = (e && eCnt >= 2) ? Player.STATE_ENDED : (sCnt >= 3 || dur == C.TIME_UNSET || (want && !started)) ? Player.STATE_BUFFERING : Player.STATE_READY;
            JSONArray q = j.optJSONArray("q");
            heights.clear();
            if (q != null) for (int i = 0; i < q.length(); i++) heights.add(q.optInt(i));
            wake(p);
            invalidateState();
        } catch (Exception ignored) { }
    }

    private void wake(boolean on) {
        try {
            if (on && wl == null) {
                wl = ((PowerManager) app.getSystemService(Context.POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jefz:web");
                wl.acquire(6 * 3600_000L);
            } else if (!on && wl != null) { wl.release(); wl = null; }
        } catch (Throwable ignored) { }
    }

    @Override protected State getState() {
        Commands cmds = new Commands.Builder().addAll(COMMAND_PLAY_PAUSE, COMMAND_PREPARE, COMMAND_STOP,
                COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, COMMAND_SEEK_BACK, COMMAND_SEEK_FORWARD, COMMAND_SET_SPEED_AND_PITCH,
                COMMAND_GET_CURRENT_MEDIA_ITEM, COMMAND_GET_TIMELINE, COMMAND_GET_METADATA).build();
        State.Builder b = new State.Builder().setAvailableCommands(cmds)
                .setPlayWhenReady(want, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackParameters(new PlaybackParameters(speed));
        if (!loaded) return b.setPlaybackState(Player.STATE_IDLE).build();
        MediaItemData item = new MediaItemData.Builder("web")
                .setMediaItem(new MediaItem.Builder().setMediaId(vid).build())
                .setDurationUs(dur == C.TIME_UNSET ? C.TIME_UNSET : dur * 1000)
                .setIsSeekable(true).build();
        return b.setPlaylist(ImmutableList.of(item)).setCurrentMediaItemIndex(0)
                .setPlaybackState(st)
                .setContentPositionMs(dur == C.TIME_UNSET ? pos : Math.min(pos, dur))
                .setTotalBufferedDurationMs(PositionSupplier.getConstant(Math.max(0, buf - pos)))
                .setVideoSize(new VideoSize(vw, vh)).build();
    }

    @Override protected ListenableFuture<?> handleSetPlayWhenReady(boolean p) {
        want = p; extPaused = false; Web.js(p ? "jz.play()" : "jz.pause()"); if (p) Web.revive();
        if (p && st == Player.STATE_ENDED) { st = Player.STATE_BUFFERING; pos = 0; Web.js("jz.seek(0)"); }
        return Futures.immediateVoidFuture();
    }

    @Override protected ListenableFuture<?> handleSeek(int index, long ms, int cmd) {
        pos = ms == C.TIME_UNSET ? 0 : ms; if (st == Player.STATE_ENDED) st = Player.STATE_BUFFERING;
        Web.js("jz.seek(" + (pos / 1000.0) + ")");
        return Futures.immediateVoidFuture();
    }

    @Override protected ListenableFuture<?> handlePrepare() { return Futures.immediateVoidFuture(); }

    @Override protected ListenableFuture<?> handleStop() {
        want = false; loaded = false; st = Player.STATE_IDLE; wake(false); Web.stop();
        return Futures.immediateVoidFuture();
    }

    @Override protected ListenableFuture<?> handleSetPlaybackParameters(PlaybackParameters pp) {
        speed = pp.speed; Web.js("jz.rate(" + speed + ")");
        return Futures.immediateVoidFuture();
    }

    @Override protected ListenableFuture<?> handleRelease() { wake(false); return Futures.immediateVoidFuture(); }
}
