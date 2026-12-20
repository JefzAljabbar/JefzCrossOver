package com.jefz.yt;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.bumptech.glide.Glide;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Shorts: tiga halaman (sebelum / sekarang / berikutnya) yang bergeser mengikuti jari seperti pager;
 * tiap halaman memegang WebView siaga dari ShortsPool, jadi video + teks bergerak bersamaan dan langsung main.
 * Geser kiri = keluar ke tab J'EQ.
 */
public class ShortsActivity extends Activity {
    interface LeaveListener { void onLeave(int tab); }
    static LeaveListener onLeave;
    static Runnable onShown;

    private final List<Video> list = ShortsPool.list;
    private int cur = -1;
    private FrameLayout box, holder;
    private TextView msg, qChip;
    private float d, dx0, dy0, off;
    private int mode;
    private LiveAmbient live;
    private final Blur.Src shSrc = new Blur.Src();
    private final java.util.List<View> glassViews = new java.util.ArrayList<>();
    private boolean unFs, blurPend;
    private TextView chBubble;
    private final java.util.Map<String, String[]> oembed = new java.util.HashMap<>();
    private long lastBlur;
    private Web.FrameCb frameCb;
    private boolean liked;
    private ImageView likeBtn;
    private boolean paused, animating, started, fetching, consumed, active;
    private VelocityTracker vt;
    private final Pg[] pg = new Pg[3];   // 0 sebelum, 1 sekarang, 2 berikutnya

    private final class Pg {
        final FrameLayout root, host;
        final ImageView thumb, bgBlur;
        final TextView cap;
        int idx = -999;
        ShortsPool.Slot slot;

        Pg() {
            root = new FrameLayout(ShortsActivity.this);
            root.setBackgroundColor(0);
            bgBlur = new ImageView(ShortsActivity.this);
            bgBlur.setScaleType(ImageView.ScaleType.CENTER_CROP);
            bgBlur.setColorFilter(0x66000000, android.graphics.PorterDuff.Mode.SRC_OVER);
            root.addView(bgBlur, new FrameLayout.LayoutParams(-1, -1));
            host = new FrameLayout(ShortsActivity.this);
            root.addView(host, new FrameLayout.LayoutParams(-1, -1));
            thumb = new ImageView(ShortsActivity.this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            root.addView(thumb, new FrameLayout.LayoutParams(-1, -1));
            cap = new TextView(ShortsActivity.this);
            cap.setTextColor(0xFFFFFFFF); cap.setTextSize(15); cap.setMaxLines(2);
            cap.setShadowLayer(6, 0, 0, 0xFF000000);
            cap.setPadding(Math.round(16 * d), 0, Math.round(16 * d), Math.round(36 * d));
            root.addView(cap, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Net.init();
        d = getResources().getDisplayMetrics().density;
        if (PlayerHolder.player != null && PlayerHolder.active()) PlayerHolder.player.pause();   // video biasa berhenti, Shorts yang main
        box = new FrameLayout(this);
        box.setBackgroundColor(0xFF000000);
        live = new LiveAmbient(this);
        live.setAlpha(0.9f);
        box.addView(live, new FrameLayout.LayoutParams(-1, -1));
        frameCb = px -> { live.setFrame(px); Ambient.accentFromPx(px); scheduleBlur(); };
        holder = new FrameLayout(this);   // WebView siaga yang belum tampil
        box.addView(holder, new FrameLayout.LayoutParams(-1, -1));
        for (int i = 0; i < 3; i++) { pg[i] = new Pg(); box.addView(pg[i].root, new FrameLayout.LayoutParams(-1, -1)); }
        msg = new TextView(this);
        msg.setTextColor(0xFFFFFFFF); msg.setTextSize(15); msg.setGravity(Gravity.CENTER);
        box.addView(msg, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        View touch = new View(this);
        touch.setOnTouchListener((v, e) -> onTouchPage(e));
        box.addView(touch, new FrameLayout.LayoutParams(-1, -1));
        int sbH = 0, rid = getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (rid > 0) sbH = getResources().getDimensionPixelSize(rid);
        sbH = Math.max(sbH, Math.round(24 * d));
        buildActions();
        qChip = new TextView(this);
        qChip.setTextColor(0xFFFFFFFF); qChip.setTextSize(12);
        qChip.setPadding(Math.round(12 * d), Math.round(6 * d), Math.round(12 * d), Math.round(6 * d));
        qChip.setBackground(new Blur.Glass(qChip, shSrc, 20 * d, 0x55000000, 0x66FFFFFF, d));
        glassViews.add(qChip);
        qChip.setText(qLabel());
        qChip.setOnClickListener(v -> pickQuality());
        FrameLayout.LayoutParams ql = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        ql.topMargin = sbH + Math.round(14 * d); ql.rightMargin = Math.round(14 * d);
        box.addView(qChip, ql);
        setContentView(box);
        getWindow().setStatusBarColor(0); getWindow().setNavigationBarColor(0);
        box.addOnLayoutChangeListener((vw, a, t, c2, bt, e1, e2, e3, e4) -> { if (started && !animating && mode == 0) setOff(0); });
        Runnable r0 = onShown; onShown = null;
        if (r0 != null) r0.run();
        if (!list.isEmpty()) start();
        else { msg.setText("Loading…"); ShortsPool.fill(this, 6, this::start); }
    }


    private void scheduleBlur() {
        if (blurPend) return;
        blurPend = true;
        box.postDelayed(() -> { blurPend = false; renderBlur(); }, 160);
    }

    /** Blur live di belakang semua bubble: latar (live + thumbnail blur) dikaburkan lalu dipotong per bubble. */
    private void renderBlur() {
        int w = box.getWidth(), h = box.getHeight();
        if (w <= 0 || h <= 0 || isDestroyed()) return;
        java.util.List<View> src = new java.util.ArrayList<>();
        src.add(live); src.add(pg[1].bgBlur);
        shSrc.set(Blur.bitmap(src, 0, h, w, false), 0, w, h);
        for (View v : glassViews) v.invalidate();
    }

    private ImageView actBtn(int res, android.view.View.OnClickListener l) {
        ImageView iv = new ImageView(this);
        iv.setImageResource(res);
        int p = Math.round(13 * d);
        iv.setPadding(p, p, p, p);
        iv.setColorFilter(0xFFFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
        iv.setBackground(new Blur.Glass(iv, shSrc, 26 * d, 0x40000000, 0x66FFFFFF, d));
        glassViews.add(iv);
        iv.setOnClickListener(l);
        return iv;
    }

    private Video curVideo() { return cur >= 0 && cur < list.size() ? list.get(cur) : null; }

    private void setUnFs(boolean on) {
        unFs = on;
        for (Pg p : pg) {
            float sc = on ? 0.78f : 1f;
            p.host.animate().scaleX(sc).scaleY(sc).setDuration(200).start();
            p.thumb.animate().scaleX(sc).scaleY(sc).setDuration(200).start();
        }
    }

    private void buildActions() {
        android.widget.LinearLayout col = new android.widget.LinearLayout(this);
        col.setOrientation(android.widget.LinearLayout.VERTICAL);
        int sz = Math.round(52 * d), gap = Math.round(14 * d);
        likeBtn = actBtn(R.drawable.ic_like, v -> {
            liked = !liked;
            likeBtn.setColorFilter(liked ? Ambient.accent() : 0xFFFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
        });
        ImageView cm = actBtn(R.drawable.ic_comment, v -> {
            Video v0 = curVideo();
            if (v0 == null) return;
            startActivity(new Intent(this, PlayerActivity.class).setData(android.net.Uri.parse(v0.url())));
        });
        ImageView sh = actBtn(R.drawable.ic_share, v -> {
            Video v0 = curVideo();
            if (v0 == null) return;
            Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "https://www.youtube.com/shorts/" + v0.id);
            startActivity(Intent.createChooser(i, null));
        });
        final ImageView fs = actBtn(R.drawable.ic_fullscreen, null);
        fs.setOnClickListener(v -> { setUnFs(!unFs); fs.setImageResource(unFs ? R.drawable.ic_fullscreen : R.drawable.ic_fullscreen_exit); });
        for (ImageView b : new ImageView[]{likeBtn, cm, sh, fs}) {
            android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(sz, sz);
            lp.topMargin = gap;
            col.addView(b, lp);
        }
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        cl.rightMargin = Math.round(12 * d); cl.bottomMargin = Math.round(90 * d);
        box.addView(col, cl);

        chBubble = new TextView(this);
        chBubble.setTextColor(0xFFFFFFFF); chBubble.setTextSize(14);
        chBubble.setTypeface(null, android.graphics.Typeface.BOLD);
        chBubble.setSingleLine(true);
        int pp = Math.round(12 * d);
        chBubble.setPadding(pp, Math.round(7 * d), pp, Math.round(7 * d));
        chBubble.setBackground(new Blur.Glass(chBubble, shSrc, 20 * d, 0x40000000, 0x66FFFFFF, d));
        glassViews.add(chBubble);
        chBubble.setVisibility(View.GONE);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        bl.leftMargin = Math.round(14 * d); bl.bottomMargin = Math.round(96 * d);
        box.addView(chBubble, bl);
    }

    /** Nama channel: dari oEmbed (judul & channel), ditampilkan di bubble kiri bawah. */
    private void loadChannel(final Video v) {
        if (v == null) return;
        String[] c = oembed.get(v.id);
        if (c != null) { showChannel(v.id, c); return; }
        new Thread(() -> {
            try {
                java.net.HttpURLConnection u = (java.net.HttpURLConnection) new java.net.URL(
                        "https://www.youtube.com/oembed?format=json&url=https://www.youtube.com/watch?v=" + v.id).openConnection();
                u.setConnectTimeout(8000); u.setReadTimeout(8000);
                java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                try (java.io.InputStream in = u.getInputStream()) { byte[] b = new byte[4096]; int n; while ((n = in.read(b)) > 0) o.write(b, 0, n); }
                org.json.JSONObject j = new org.json.JSONObject(o.toString("UTF-8"));
                final String[] r = {j.optString("author_name"), j.optString("title")};
                oembed.put(v.id, r);
                runOnUiThread(() -> showChannel(v.id, r));
            } catch (Throwable ignored) { }
        }).start();
    }

    private void showChannel(String id, String[] c) {
        Video cv = curVideo();
        if (isDestroyed() || cv == null || !cv.id.equals(id) || c[0].isEmpty()) return;
        chBubble.setText("@" + c[0].replace(" ", ""));
        chBubble.setVisibility(View.VISIBLE);
        if (pg[1].cap.getText().length() <= 1 && !c[1].isEmpty()) pg[1].cap.setText(c[1]);
        scheduleBlur();
    }

    private void start() {
        if (isDestroyed() || started) return;
        if (list.isEmpty()) { msg.setText("Failed to load Shorts"); return; }
        msg.setVisibility(View.GONE);
        started = true; cur = 0;
        bind(pg[0], -1); bind(pg[1], 0); bind(pg[2], 1);
        box.post(() -> setOff(0));
        ensureSlots();
        activate();
        if (list.size() - cur < 6) more();
    }

    // ---------------- halaman & WebView ----------------
    private boolean mine(View wv) {
        ViewParent p = wv.getParent();
        if (p == holder) return true;
        for (Pg g : pg) if (p == g.host) return true;
        return false;
    }

    private void attach(ShortsPool.Slot s, ViewGroup to) {
        ViewParent p = s.wv.getParent();
        if (p == to) return;
        if (p instanceof ViewGroup) ((ViewGroup) p).removeView(s.wv);
        s.wv.setAlpha(1f);
        to.addView(s.wv, new FrameLayout.LayoutParams(-1, -1));
    }

    private void bind(final Pg p, int idx) {
        p.idx = idx;
        p.host.removeAllViews();
        p.slot = null;
        if (idx < 0 || idx >= list.size()) {
            p.cap.setText(""); p.thumb.setImageDrawable(null); p.thumb.setVisibility(View.GONE);
            return;
        }
        Video v = list.get(idx);
        p.cap.setText(v.title.isEmpty() ? "" : v.title + "\n" + v.channel);
        p.thumb.setImageDrawable(null);
        p.thumb.setAlpha(1f); p.thumb.setVisibility(View.VISIBLE);
        try { Glide.with(this).load(v.thumb).into(p.thumb); } catch (Throwable ignored) { }
        p.bgBlur.setImageDrawable(null);
        if (!v.thumb.isEmpty()) Cards.blur(this, v.thumb, p.bgBlur);
        final ShortsPool.Slot s = ShortsPool.slot(this, v);
        p.slot = s;
        attach(s, p.host);
        s.onReady = () -> readyCb(p, s);
        s.onPlaying = () -> playCb(p, s);
        if (s.ready) readyCb(p, s);
        if (s.playing) playCb(p, s);
    }

    private void readyCb(final Pg p, final ShortsPool.Slot s) {
        if (p.slot != s) return;
        if (!s.title.isEmpty() && p.cap.getText().length() <= 1) p.cap.setText(s.title);
        if (p == pg[1] && !paused && active) { s.js("jz.go()"); box.postDelayed(() -> playCb(p, s), 2500); }   // cadangan bila frame pertama tak terdeteksi
    }

    /** Thumbnail baru dilepas setelah video benar-benar tampil (bukan sekadar siap), supaya tidak pernah ada layar hitam. */
    private void playCb(final Pg p, final ShortsPool.Slot s) {
        if (p.slot != s) return;
        p.thumb.animate().alpha(0f).setDuration(140).withEndAction(() -> { if (p.slot == s) p.thumb.setVisibility(View.GONE); }).start();
    }

    /** Pastikan video berikutnya (2 ke depan) sudah dimuat siaga; buang yang jauh. */
    private void ensureSlots() {
        Set<String> keep = new HashSet<>();
        for (int i = cur - 1; i <= cur + 2; i++) {
            if (i < 0 || i >= list.size()) continue;
            Video v = list.get(i);
            keep.add(v.id);
            ShortsPool.Slot s = ShortsPool.slot(this, v);
            if (!mine(s.wv)) attach(s, holder);
        }
        ShortsPool.trim(keep);
    }

    private void activate() {
        paused = false;
        Pg p = pg[1];
        for (Pg q : pg) if (q.slot != null) q.slot.wantFrames = (q == p);
        if (p.slot != null) p.slot.js("jz.go()");
        Video v = curVideo();
        if (v != null) {
            if (!v.thumb.isEmpty()) Cards.blurAccent(this, v.thumb, new ImageView(this));
            chBubble.setVisibility(View.GONE);
            loadChannel(v);
        }
        scheduleBlur();
    }

    private void more() {
        if (fetching) return;
        fetching = true;
        ShortsPool.fill(this, list.size() + 6, () -> {
            fetching = false;
            if (isDestroyed() || !started) return;
            if (pg[2].slot == null) bind(pg[2], cur + 1);
            ensureSlots();
        });
    }

    // ---------------- geser ----------------
    private boolean onTouchPage(MotionEvent e) {
        if (!started) return true;
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            dx0 = e.getRawX(); dy0 = e.getRawY();
            mode = animating ? -1 : 0;
            if (vt != null) vt.recycle();
            vt = VelocityTracker.obtain(); vt.addMovement(e);
            return true;
        }
        if (vt != null) vt.addMovement(e);
        if (a == MotionEvent.ACTION_MOVE) {
            if (mode == -1) return true;
            float dx = e.getRawX() - dx0, dy = e.getRawY() - dy0, slop = 10 * d;
            if (mode == 0) {
                if (Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx)) mode = 1;
                else if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.2f) mode = 2;
            }
            if (mode == 1) drag(dy);
            return true;
        }
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            float vy = 0;
            if (vt != null) { vt.computeCurrentVelocity(1000); vy = vt.getYVelocity(); vt.recycle(); vt = null; }
            float dxu = e.getRawX() - dx0, dyu = e.getRawY() - dy0;
            int m = mode; mode = 0;
            boolean cancel = a == MotionEvent.ACTION_CANCEL;
            if (m == 1) finishDrag(dyu, vy, cancel);
            else if (m == 2) { if (!cancel && dxu < -80 * d) leave(4); }
            else if (m == 0 && !cancel) toggle();
        }
        return true;
    }

    private void setOff(float o) {
        off = o;
        int h = box.getHeight();
        pg[1].root.setTranslationY(o);
        pg[2].root.setTranslationY(h + Math.min(0f, o));
        pg[0].root.setTranslationY(-h + Math.max(0f, o));
    }

    private void drag(float dy) {
        float o = dy;
        if (dy < 0 && cur + 1 >= list.size()) o = dy * 0.25f;
        if (dy > 0 && cur <= 0) o = dy * 0.25f;
        setOff(o);
    }

    private void finishDrag(float dy, float vy, boolean cancel) {
        final int h = box.getHeight();
        boolean next = !cancel && cur + 1 < list.size() && dy < 0 && (-dy > h * 0.18f || vy < -900);
        boolean prev = !cancel && cur > 0 && dy > 0 && (dy > h * 0.18f || vy > 900);
        if (next) anim(off, -h, () -> advance(1));
        else if (prev) anim(off, h, () -> advance(-1));
        else anim(off, 0, null);
    }

    private void anim(float from, float to, final Runnable end) {
        animating = true;
        ValueAnimator va = ValueAnimator.ofFloat(from, to);
        long dur = (long) (Math.abs(to - from) / Math.max(1, box.getHeight()) * 320);
        va.setDuration(Math.max(120, Math.min(260, dur)));
        va.setInterpolator(new DecelerateInterpolator(1.4f));
        va.addUpdateListener(x -> setOff((float) x.getAnimatedValue()));
        va.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator an) { animating = false; if (end != null) end.run(); }
        });
        va.start();
    }

    private void advance(int dir) {
        Pg old = pg[1];
        if (old.slot != null) { old.slot.playing = false; old.slot.js("jz.standby()"); }
        cur += dir;
        if (dir > 0) { Pg o = pg[0]; pg[0] = pg[1]; pg[1] = pg[2]; pg[2] = o; bind(o, cur + 1); }
        else { Pg o = pg[2]; pg[2] = pg[1]; pg[1] = pg[0]; pg[0] = o; bind(o, cur - 1); }
        setOff(0);
        ensureSlots();
        activate();
        if (cur >= list.size() - 4) more();
    }

    private void toggle() {
        paused = !paused;
        Pg p = pg[1];
        if (p.slot != null) p.slot.js(paused ? "jz.pause()" : "jz.go()");
    }

    private String qLabel() {
        String q = Store.shortsQuality(this);
        return q.equals("auto") ? "Auto" : q + "p";
    }

    private void pickQuality() {
        final String[] vals = {"auto", "1080", "720", "480", "360", "240", "144"};
        String[] labels = {"Auto (recommended)", "1080p", "720p", "480p", "360p", "240p", "144p"};
        int sel = 0;
        for (int i = 0; i < vals.length; i++) if (vals[i].equals(Store.shortsQuality(this))) sel = i;
        GlassMenu.show(this, qChip, labels, sel, i -> {
            Store.setShortsQuality(this, vals[i]);
            qChip.setText(qLabel());
            ShortsPool.applyQuality(this);
        });
    }

    private void leave(int tab) {
        if (onLeave != null) onLeave.onLeave(tab);
        setResult(RESULT_OK, new Intent().putExtra("tab", tab));
        finish();
    }

    // ---------------- siklus hidup ----------------
    private void pauseCurrent() {
        if (started && pg[1].slot != null) pg[1].slot.js("jz.pause()");
    }

    /** Keluar dari Shorts: semua berhenti seketika; yang sudah ditonton dibuang, yang siaga tetap siaga (senyap, jeda). */
    private void release() {
        if (!started || consumed) return;
        consumed = true; active = false;
        for (Pg p : pg) if (p.slot != null) { p.slot.playing = false; p.slot.js("jz.standby()"); }
        for (Pg p : pg) p.host.removeAllViews();
        holder.removeAllViews();
        ShortsPool.consume(cur);   // video yang sedang diputar langsung dihancurkan = suara berhenti saat itu juga
        ShortsPool.park();
    }

    @Override public void finish() {
        release();
        super.finish();
    }

    @Override protected void onPause() {
        super.onPause();
        if (Web.frameCb == frameCb) Web.frameCb = null;
        active = false;
        pauseCurrent();
    }

    @Override protected void onStop() {
        super.onStop();
        pauseCurrent();
    }

    @Override protected void onResume() {
        super.onResume();
        Web.frameCb = frameCb;
        active = true;
        if (started && !paused && !consumed) activate();
    }

    @Override protected void onDestroy() {
        release();
        ShortsPool.park();
        ShortsPool.warm(getApplicationContext());
        super.onDestroy();
    }
}
