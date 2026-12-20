package com.jefz.yt;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;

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
    private boolean blurPend;
    private final java.util.Map<String, String[]> oembed = new java.util.HashMap<>();
    private final java.util.Map<String, Auth.Meta> metas = java.util.Collections.synchronizedMap(new java.util.HashMap<String, Auth.Meta>());
    private long lastBlur;
    private Web.FrameCb frameCb;

    // tata letak
    private int topInset, botInset;
    private LinearLayout topRow, actCol, chBubble;
    private View topShade, botShade;
    private ImageView fsBtn, likeBtn, chAvatar;
    private TextView chName, likeLbl;
    private boolean cover;                 // true = isi layar (crop), false = utuh (latar blur live terlihat)
    private CommentSheet sheet;

    // suka (sinkron akun)
    private String likeSt = "";            // LIKE / DISLIKE / INDIFFERENT / "" (belum diketahui)
    private long likeCount = -1;
    private boolean likeTouched;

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
            thumb.setScaleType(cover ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
            root.addView(thumb, new FrameLayout.LayoutParams(-1, -1));
            cap = new TextView(ShortsActivity.this);
            cap.setTextColor(0xFFFFFFFF); cap.setTextSize(15); cap.setMaxLines(2);
            cap.setEllipsize(android.text.TextUtils.TruncateAt.END);
            cap.setShadowLayer(8, 0, 1, 0xCC000000);
            capPad(cap);
            root.addView(cap, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        }
    }

    /** Caption: kiri 16dp, kanan menyisakan ruang kolom tombol, bawah di atas bilah navigasi. */
    private void capPad(TextView cap) {
        cap.setPadding(Math.round(16 * d), 0, Math.round(84 * d), botInset + Math.round(26 * d));
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Net.init();
        d = getResources().getDisplayMetrics().density;
        if (PlayerHolder.player != null && PlayerHolder.active()) PlayerHolder.player.pause();   // video biasa berhenti, Shorts yang main
        cover = AppPrefs.num(this, "shorts_cover", 0) == 1;
        ShortsPool.cover = cover;

        // gambar tembus ke belakang status bar & bilah navigasi (termasuk area poni/notch)
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams wl = getWindow().getAttributes();
            wl.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(wl);
        }
        getWindow().setStatusBarColor(0); getWindow().setNavigationBarColor(0);
        if (Build.VERSION.SDK_INT >= 29) getWindow().setNavigationBarContrastEnforced(false);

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

        // peredam gelap tipis di atas (ikon status bar tetap terbaca) dan di bawah (teks caption)
        topShade = new View(this);
        topShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x80000000, 0x00000000}));
        box.addView(topShade, new FrameLayout.LayoutParams(-1, Math.round(96 * d), Gravity.TOP));
        botShade = new View(this);
        botShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0x99000000, 0x00000000}));
        box.addView(botShade, new FrameLayout.LayoutParams(-1, Math.round(240 * d), Gravity.BOTTOM));

        View touch = new View(this);
        touch.setOnTouchListener((v, e) -> onTouchPage(e));
        box.addView(touch, new FrameLayout.LayoutParams(-1, -1));

        int sbH = 0, rid = getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (rid > 0) sbH = getResources().getDimensionPixelSize(rid);
        topInset = Math.max(sbH, Math.round(24 * d));   // nilai awal; yang akurat datang dari insets

        buildActions();
        buildTop();
        sheet = new CommentSheet(this, box);   // paling atas: menutupi semuanya saat terbuka

        setContentView(box);
        Fonts.watch(box);
        box.setOnApplyWindowInsetsListener((vw, ins) -> {
            int t = ins.getSystemWindowInsetTop(), bt = ins.getSystemWindowInsetBottom();
            if (t != topInset || bt != botInset) { topInset = t; botInset = bt; applyInsets(); }
            return ins;
        });
        box.requestApplyInsets();
        applyInsets();
        box.addOnLayoutChangeListener((vw, a, t, c2, bt, e1, e2, e3, e4) -> { if (started && !animating && mode == 0) setOff(0); });
        Runnable r0 = onShown; onShown = null;
        if (r0 != null) r0.run();
        if (!list.isEmpty()) start();
        else { msg.setText("Loading…"); ShortsPool.fill(this, 6, this::start); }
    }

    /** Sesuaikan semua posisi dengan tinggi status bar & bilah navigasi sebenarnya. */
    private void applyInsets() {
        if (topRow == null) return;
        FrameLayout.LayoutParams tl = (FrameLayout.LayoutParams) topRow.getLayoutParams();
        tl.topMargin = topInset + Math.round(6 * d);   // tepat di bawah status bar
        topRow.setLayoutParams(tl);
        FrameLayout.LayoutParams sl = (FrameLayout.LayoutParams) topShade.getLayoutParams();
        sl.height = topInset + Math.round(72 * d);
        topShade.setLayoutParams(sl);
        FrameLayout.LayoutParams al = (FrameLayout.LayoutParams) actCol.getLayoutParams();
        al.bottomMargin = botInset + Math.round(26 * d);
        actCol.setLayoutParams(al);
        FrameLayout.LayoutParams bl = (FrameLayout.LayoutParams) chBubble.getLayoutParams();
        bl.bottomMargin = botInset + Math.round(26 * d + 54 * d);   // tepat di atas caption (maks 2 baris)
        chBubble.setLayoutParams(bl);
        for (Pg p : pg) if (p != null) capPad(p.cap);
        if (sheet != null) sheet.setInsets(botInset);
        scheduleBlur();
    }

    private void scheduleBlur() {
        if (blurPend) return;
        blurPend = true;
        box.postDelayed(() -> { blurPend = false; renderBlur(); }, 160);
    }

    /** Blur live di belakang semua bubble: latar (live + thumbnail blur) dikaburkan lalu dipotong per bubble.
     *  Mulai dari tepi atas layar sebenarnya, jadi ikut menembus status bar. */
    private void renderBlur() {
        int w = box.getWidth(), h = box.getHeight();
        if (w <= 0 || h <= 0 || isDestroyed()) return;
        int[] bl = new int[2];
        box.getLocationOnScreen(bl);
        java.util.List<View> src = new java.util.ArrayList<>();
        src.add(live); src.add(pg[1].bgBlur);
        shSrc.set(Blur.bitmap(src, bl[1], h, w, false), bl[1], w, h);
        for (View v : glassViews) v.invalidate();
    }

    private ImageView glassIcon(int res, int sizeDp, int padDp, android.view.View.OnClickListener l) {
        ImageView iv = new ImageView(this);
        iv.setImageResource(res);
        int p = Math.round(padDp * d);
        iv.setPadding(p, p, p, p);
        iv.setColorFilter(0xFFFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
        iv.setBackground(new Blur.Glass(iv, shSrc, sizeDp / 2f * d, 0x88000000, 0x33FFFFFF, d));
        glassViews.add(iv);
        iv.setOnClickListener(l);
        return iv;
    }

    private Video curVideo() { return cur >= 0 && cur < list.size() ? list.get(cur) : null; }

    /** Fullscreen: isi layar penuh sampai ke status bar (crop) / kembali utuh dengan latar blur live. */
    private void setCover(boolean on, boolean save) {
        cover = on;
        if (save) AppPrefs.setNum(this, "shorts_cover", on ? 1 : 0);
        fsBtn.setImageResource(on ? R.drawable.ic_fullscreen_exit : R.drawable.ic_fullscreen);
        ShortsPool.applyFit(on);
        for (Pg p : pg) if (p != null) p.thumb.setScaleType(on ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        scheduleBlur();
    }

    /** Baris atas, tepat di bawah status bar: [Quality] [Fullscreen] (sama tinggi). */
    private void buildTop() {
        final int h = 34;
        topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        qChip = new TextView(this);
        qChip.setTextColor(0xFFFFFFFF); qChip.setTextSize(12.5f); qChip.setGravity(Gravity.CENTER);
        Fonts.bold(qChip);
        qChip.setPadding(Math.round(14 * d), 0, Math.round(14 * d), 0);
        qChip.setBackground(new Blur.Glass(qChip, shSrc, h / 2f * d, 0x88000000, 0x33FFFFFF, d));
        glassViews.add(qChip);
        qChip.setText(qLabel());
        qChip.setOnClickListener(v -> pickQuality());
        topRow.addView(qChip, new LinearLayout.LayoutParams(-2, Math.round(h * d)));
        fsBtn = glassIcon(cover ? R.drawable.ic_fullscreen_exit : R.drawable.ic_fullscreen, h, 8, v -> setCover(!cover, true));
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(Math.round(h * d), Math.round(h * d));
        fl.leftMargin = Math.round(8 * d);
        topRow.addView(fsBtn, fl);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        tl.topMargin = topInset + Math.round(6 * d); tl.rightMargin = Math.round(12 * d);
        box.addView(topRow, tl);
    }

    private LinearLayout actItem(ImageView btn, TextView lbl) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        int sz = Math.round(48 * d);
        c.addView(btn, new LinearLayout.LayoutParams(sz, sz));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-2, -2);
        ll.topMargin = Math.round(4 * d);
        c.addView(lbl, ll);
        return c;
    }

    private TextView actLabel(String t) {
        TextView l = new TextView(this);
        l.setText(t); l.setTextColor(0xFFFFFFFF); l.setTextSize(11.5f); l.setSingleLine(true);
        l.setShadowLayer(6, 0, 1, 0xCC000000);
        return l;
    }

    private void buildActions() {
        actCol = new LinearLayout(this);
        actCol.setOrientation(LinearLayout.VERTICAL);
        int gap = Math.round(16 * d);

        likeBtn = glassIcon(R.drawable.ic_like, 48, 12, v -> toggleLike());
        likeLbl = actLabel("Like");
        ImageView cm = glassIcon(R.drawable.ic_comment, 48, 12, v -> openComments());
        ImageView sh = glassIcon(R.drawable.ic_share, 48, 12, v -> {
            Video v0 = curVideo();
            if (v0 == null) return;
            Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "https://www.youtube.com/shorts/" + v0.id);
            startActivity(Intent.createChooser(i, null));
        });
        LinearLayout[] items = {actItem(likeBtn, likeLbl), actItem(cm, actLabel("Comments")), actItem(sh, actLabel("Share"))};
        for (int i = 0; i < items.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.topMargin = i == 0 ? 0 : gap;
            actCol.addView(items[i], lp);
        }
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        cl.rightMargin = Math.round(12 * d); cl.bottomMargin = botInset + Math.round(26 * d);
        box.addView(actCol, cl);

        // bubble channel: ikon (avatar) + nama, di atas caption
        chBubble = new LinearLayout(this);
        chBubble.setOrientation(LinearLayout.HORIZONTAL);
        chBubble.setGravity(Gravity.CENTER_VERTICAL);
        int pp = Math.round(5 * d);
        chBubble.setPadding(pp, pp, Math.round(14 * d), pp);
        chBubble.setBackground(new Blur.Glass(chBubble, shSrc, 22 * d, 0x88000000, 0x33FFFFFF, d));
        glassViews.add(chBubble);
        chAvatar = new ImageView(this);
        chAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        chAvatar.setImageResource(R.drawable.ic_you);
        chAvatar.setColorFilter(0xCCFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
        int as = Math.round(30 * d);
        chBubble.addView(chAvatar, new LinearLayout.LayoutParams(as, as));
        chName = new TextView(this);
        chName.setTextColor(0xFFFFFFFF); chName.setTextSize(14); chName.setSingleLine(true);
        chName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chName.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels * 0.52f));
        Fonts.bold(chName);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-2, -2);
        nl.leftMargin = Math.round(8 * d);
        chBubble.addView(chName, nl);
        chBubble.setVisibility(View.GONE);
        chBubble.setOnClickListener(v -> openChannel());
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        bl.leftMargin = Math.round(14 * d); bl.bottomMargin = botInset + Math.round(80 * d);
        box.addView(chBubble, bl);
    }

    private void openChannel() {
        Video v = curVideo();
        Auth.Meta m = v == null ? null : metas.get(v.id);
        if (m == null || m.channelId.isEmpty()) { Toast.makeText(this, "Channel unavailable", Toast.LENGTH_SHORT).show(); return; }
        startActivity(new Intent(this, ChannelActivity.class).putExtra("id", m.channelId)
                .putExtra("name", m.name).putExtra("avatar", m.avatar));
    }

    private void openComments() {
        Video v = curVideo();
        if (v != null) sheet.show(v.id);
    }

    // ---------------- suka (sinkron akun) ----------------
    private void updateLikeUi(boolean pop) {
        boolean on = "LIKE".equals(likeSt);
        likeBtn.setColorFilter(on ? Ambient.accent() : 0xFFFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
        likeLbl.setText(likeCount >= 0 ? Cards.count(likeCount) : "Like");
        if (pop && on) likeBtn.animate().scaleX(1.18f).scaleY(1.18f).setDuration(110)
                .withEndAction(() -> likeBtn.animate().scaleX(1f).scaleY(1f).setDuration(140).start()).start();
    }

    private void toggleLike() {
        final Video v = curVideo();
        if (v == null) return;
        if (!Auth.loggedIn(this)) { Toast.makeText(this, "Log in via the You tab", Toast.LENGTH_SHORT).show(); return; }
        final String prev = likeSt; final long pc = likeCount;
        final String now = "LIKE".equals(prev) ? "INDIFFERENT" : "LIKE";
        likeTouched = true;
        likeSt = now;
        if (likeCount >= 0) likeCount = Math.max(0, pc + ("LIKE".equals(now) ? 1 : 0) - ("LIKE".equals(prev) ? 1 : 0));
        final Auth.Meta m = metas.get(v.id);
        if (m != null) { m.likeStatus = now; m.likes = likeCount; }
        updateLikeUi(true);
        Auth.rate(this, v.id, now, (ok, err) -> {
            if (ok || isDestroyed()) return;
            if (m != null) { m.likeStatus = prev; m.likes = pc; }   // gagal: kembali seperti di akun
            Video cv = curVideo();
            if (cv != null && cv.id.equals(v.id)) { likeSt = prev; likeCount = pc; updateLikeUi(false); }
            Toast.makeText(this, "Failed: " + err, Toast.LENGTH_SHORT).show();
        });
    }

    // ---------------- channel + status akun ----------------
    private String[] oembedFetch(String id) {
        String[] c = oembed.get(id);
        if (c != null) return c;
        try {
            java.net.HttpURLConnection u = (java.net.HttpURLConnection) new java.net.URL(
                    "https://www.youtube.com/oembed?format=json&url=https://www.youtube.com/watch?v=" + id).openConnection();
            u.setConnectTimeout(8000); u.setReadTimeout(8000);
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            try (java.io.InputStream in = u.getInputStream()) { byte[] b = new byte[4096]; int n; while ((n = in.read(b)) > 0) o.write(b, 0, n); }
            org.json.JSONObject j = new org.json.JSONObject(o.toString("UTF-8"));
            c = new String[]{j.optString("author_name"), j.optString("title")};
            oembed.put(id, c);
            return c;
        } catch (Throwable ignored) { return null; }
    }

    /** Channel (avatar + nama) + status suka dari akun untuk video ini; hasil di-cache per video. */
    private void loadMeta(final Video v, final boolean show) {
        if (v == null) return;
        Auth.Meta m = metas.get(v.id);
        if (m != null) { if (show) showMeta(v.id, m); return; }
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            Auth.Meta mm = null;
            try { mm = Auth.videoMeta(app, v.id); } catch (Throwable ignored) { }
            if (mm == null) mm = new Auth.Meta();
            if (mm.name.isEmpty()) {
                String[] c = oembedFetch(v.id);
                if (c != null) mm.name = c[0];
            }
            if (mm.name.isEmpty()) mm.name = v.channel == null ? "" : v.channel;
            metas.put(v.id, mm);
            final Auth.Meta f = mm;
            if (show) runOnUiThread(() -> showMeta(v.id, f));
        }).start();
    }

    private void showMeta(String id, Auth.Meta m) {
        Video cv = curVideo();
        if (isDestroyed() || cv == null || !cv.id.equals(id)) return;
        if (!m.name.isEmpty()) {
            chName.setText("@" + m.name.replace(" ", ""));
            if (!m.avatar.isEmpty()) {
                chAvatar.clearColorFilter();
                try { Glide.with(this).load(m.avatar).transform(new CircleCrop()).into(chAvatar); } catch (Throwable ignored) { }
            } else {
                chAvatar.setImageResource(R.drawable.ic_you);
                chAvatar.setColorFilter(0xCCFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
            }
            chBubble.setVisibility(View.VISIBLE);
        }
        if (!likeTouched) { likeSt = m.likeStatus; likeCount = m.likes; updateLikeUi(false); }
        scheduleBlur();
        // siapkan video berikutnya sekalian supaya bubble & status suka langsung ada saat digeser
        if (cur + 1 < list.size()) loadMeta(list.get(cur + 1), false);
    }

    private void start() {
        if (isDestroyed() || started) return;
        if (list.isEmpty()) { msg.setText("Failed to load Shorts"); return; }
        msg.setVisibility(View.GONE);
        started = true; cur = 0;
        bind(pg[0], -1); bind(pg[1], 0); bind(pg[2], 1);
        ShortsPool.applyFit(cover);   // WebView siaga yang sudah termuat sebelum Shorts dibuka ikut mode tampil terbaru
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
        p.cap.setText(v.title);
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
            likeSt = ""; likeCount = -1; likeTouched = false; updateLikeUi(false);
            loadMeta(v, true);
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

    @Override public void onBackPressed() {
        if (sheet != null && sheet.isOpen()) { sheet.dismiss(); return; }
        super.onBackPressed();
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
