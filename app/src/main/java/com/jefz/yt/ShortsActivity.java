package com.jefz.yt;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Shorts: tiga halaman (sebelum / sekarang / berikutnya) yang bergeser mengikuti jari seperti pager.
 * Setiap halaman membawa SEMUANYA sendiri (latar blur live, video, tombol suka/komentar/bagikan, bubble channel,
 * caption, slider durasi), jadi semuanya ikut tergeser bersama videonya. Yang diam hanya baris atas (back, kualitas, fullscreen).
 * Geser kiri = keluar ke tab J'EQ.
 */
public class ShortsActivity extends Activity {
    interface LeaveListener { void onLeave(int tab); }
    static LeaveListener onLeave;
    static Runnable onShown;

    /** Kaca ikon Shorts: hanya blur + kilap tipis (tidak digelapkan, tidak ikut warna aksen). */
    private static final int GLASS_TINT = 0x26FFFFFF, GLASS_STROKE = 0x40FFFFFF;

    private final List<Video> list = ShortsPool.list;
    private int cur = -1;
    private FrameLayout box, holder;
    private TextView msg, qChip;
    private float d, dx0, dy0, off;
    private int mode;
    private final Blur.Src topSrc = new Blur.Src();           // sumber blur untuk baris atas (yang diam)
    private final List<View> topGlass = new ArrayList<>();
    private final java.util.Map<String, String[]> oembed = new java.util.HashMap<>();
    private final java.util.Map<String, Auth.Meta> metas = java.util.Collections.synchronizedMap(new java.util.HashMap<String, Auth.Meta>());
    private final Set<String> metaBusy = java.util.Collections.synchronizedSet(new HashSet<String>());
    private Web.FrameCb frameCb;

    // tata letak
    private int topInset, botInset;
    private LinearLayout topRow;
    private View topShade;
    private ImageView fsBtn, backBtn;
    private boolean cover;                 // true = isi layar (crop), false = utuh (latar blur live terlihat)
    private CommentSheet sheet;

    private boolean paused, animating, started, fetching, consumed, active;
    private VelocityTracker vt;
    private final Pg[] pg = new Pg[3];   // 0 sebelum, 1 sekarang, 2 berikutnya

    // ---------------- slider durasi ----------------
    interface OnSeek { void on(float frac); }

    /** Garis tipis di dasar halaman (seperti contoh): ketuk/seret untuk loncat ke posisi lain. */
    private final class SeekLine extends View {
        private final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final OnSeek cb;
        float frac;
        boolean drag;

        SeekLine(Context c, OnSeek cb) { super(c); this.cb = cb; }

        void set(float f) {
            f = Math.max(0f, Math.min(1f, f));
            if (Math.abs(f - frac) < 0.0004f) return;
            frac = f; invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), cy = getHeight() / 2f, th = (drag ? 4f : 2.5f) * d;
            pt.setStyle(Paint.Style.FILL);
            pt.setColor(0x4DFFFFFF);
            c.drawRect(0, cy - th / 2, w, cy + th / 2, pt);
            pt.setColor(0xFFFFFFFF);
            c.drawRect(0, cy - th / 2, w * frac, cy + th / 2, pt);
            if (drag) c.drawCircle(w * frac, cy, 7 * d, pt);
        }

        private void upd(MotionEvent e) {
            frac = Math.max(0f, Math.min(1f, e.getX() / Math.max(1, getWidth())));
            invalidate();
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                drag = true;
                ViewParent p = getParent();
                if (p != null) p.requestDisallowInterceptTouchEvent(true);
                upd(e);
            } else if (a == MotionEvent.ACTION_MOVE) {
                upd(e);
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                drag = false;
                if (a == MotionEvent.ACTION_UP) { upd(e); cb.on(frac); }
                invalidate();
            }
            return true;
        }
    }

    // ---------------- satu halaman ----------------
    private final class Pg {
        final FrameLayout root, host;
        final ImageView bgBlur, likeBtn, chAvatar;
        final LiveAmbient live;
        final TextView cap, chName, likeLbl;
        final LinearLayout info, actCol, chBubble;
        final SeekLine seek;
        final Blur.Src src = new Blur.Src();
        final List<View> glass = new ArrayList<>();
        final Blur.Glass likeGlass;
        boolean blurPend;
        String avatarUrl = "";
        int idx = -999;
        ShortsPool.Slot slot;

        Pg() {
            final Context cx = ShortsActivity.this;
            root = new FrameLayout(cx);
            root.setBackgroundColor(0);

            // latar: thumbnail dikaburkan (sebelum frame pertama) -> blur live -> peredam gelap; video di atasnya
            bgBlur = new ImageView(cx);
            bgBlur.setScaleType(ImageView.ScaleType.CENTER_CROP);
            root.addView(bgBlur, new FrameLayout.LayoutParams(-1, -1));
            live = new LiveAmbient(cx);
            live.shade = false;
            live.setAlpha(0.95f);
            root.addView(live, new FrameLayout.LayoutParams(-1, -1));
            View dim = new View(cx);
            dim.setBackgroundColor(0x880A0A0A);
            root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
            host = new FrameLayout(cx);
            root.addView(host, new FrameLayout.LayoutParams(-1, -1));

            View botShade = new View(cx);
            botShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0x66000000, 0x00000000}));
            root.addView(botShade, new FrameLayout.LayoutParams(-1, Math.round(220 * d), Gravity.BOTTOM));

            // kolom kiri-bawah: bubble channel di atas caption
            info = new LinearLayout(cx);
            info.setOrientation(LinearLayout.VERTICAL);
            chBubble = new LinearLayout(cx);
            chBubble.setOrientation(LinearLayout.HORIZONTAL);
            chBubble.setGravity(Gravity.CENTER_VERTICAL);
            int pp = Math.round(5 * d);
            chBubble.setPadding(pp, pp, Math.round(14 * d), pp);
            chBubble.setBackground(new Blur.Glass(chBubble, src, 22 * d, GLASS_TINT, GLASS_STROKE, d, root, true));
            glass.add(chBubble);
            chAvatar = new ImageView(cx);
            chAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            chAvatar.setImageResource(R.drawable.ic_you);
            chAvatar.setColorFilter(0xCCFFFFFF, PorterDuff.Mode.SRC_IN);
            int as = Math.round(30 * d);
            chBubble.addView(chAvatar, new LinearLayout.LayoutParams(as, as));
            chName = new TextView(cx);
            chName.setTextColor(0xFFFFFFFF); chName.setTextSize(14); chName.setSingleLine(true);
            chName.setEllipsize(android.text.TextUtils.TruncateAt.END);
            chName.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels * 0.52f));
            Fonts.bold(chName);
            chName.setShadowLayer(6, 0, 1, 0x99000000);
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-2, -2);
            nl.leftMargin = Math.round(8 * d);
            chBubble.addView(chName, nl);
            chBubble.setVisibility(View.GONE);
            chBubble.setOnClickListener(v -> openChannel(Pg.this));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
            bl.bottomMargin = Math.round(8 * d);
            info.addView(chBubble, bl);

            cap = new TextView(cx);
            cap.setTextColor(0xFFFFFFFF); cap.setTextSize(15); cap.setMaxLines(2);
            cap.setEllipsize(android.text.TextUtils.TruncateAt.END);
            cap.setShadowLayer(8, 0, 1, 0xCC000000);
            cap.setPadding(Math.round(4 * d), 0, 0, 0);
            info.addView(cap, new LinearLayout.LayoutParams(-1, -2));
            FrameLayout.LayoutParams il = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
            il.leftMargin = Math.round(14 * d); il.rightMargin = Math.round(76 * d);
            il.bottomMargin = botInset + Math.round(34 * d);
            root.addView(info, il);

            // kolom kanan-bawah: suka, komentar, bagikan
            actCol = new LinearLayout(cx);
            actCol.setOrientation(LinearLayout.VERTICAL);
            likeBtn = glassIcon(R.drawable.ic_like, 46, 11, v -> toggleLike(Pg.this), src, root, glass);
            likeGlass = (Blur.Glass) likeBtn.getBackground();
            likeLbl = actLabel("Like");
            ImageView cm = glassIcon(R.drawable.ic_comment, 46, 11, v -> openComments(Pg.this), src, root, glass);
            ImageView sh = glassIcon(R.drawable.ic_share, 46, 11, v -> share(Pg.this), src, root, glass);
            LinearLayout[] items = {actItem(likeBtn, likeLbl), actItem(cm, actLabel("Comments")), actItem(sh, actLabel("Share"))};
            for (int i = 0; i < items.length; i++) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.topMargin = i == 0 ? 0 : Math.round(14 * d);
                actCol.addView(items[i], lp);
            }
            FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
            cl.rightMargin = Math.round(12 * d); cl.bottomMargin = botInset + Math.round(34 * d);
            root.addView(actCol, cl);

            // slider durasi di dasar
            seek = new SeekLine(cx, f -> seekTo(Pg.this, f));
            FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-1, Math.round(32 * d), Gravity.BOTTOM);
            sl.bottomMargin = botInset;
            root.addView(seek, sl);

            // sentuhan yang tidak diambil tombol/slider = geser, ketuk (jeda/main), geser kiri (keluar)
            root.setOnTouchListener((v, e) -> onTouchPage(e));
        }

        void layout() {
            FrameLayout.LayoutParams il = (FrameLayout.LayoutParams) info.getLayoutParams();
            il.bottomMargin = botInset + Math.round(34 * d);
            info.setLayoutParams(il);
            FrameLayout.LayoutParams al = (FrameLayout.LayoutParams) actCol.getLayoutParams();
            al.bottomMargin = botInset + Math.round(34 * d);
            actCol.setLayoutParams(al);
            FrameLayout.LayoutParams sl = (FrameLayout.LayoutParams) seek.getLayoutParams();
            sl.bottomMargin = botInset;
            seek.setLayoutParams(sl);
        }
    }

    private LinearLayout actItem(ImageView btn, TextView lbl) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        int sz = Math.round(46 * d);
        c.addView(btn, new LinearLayout.LayoutParams(sz, sz));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-2, -2);
        ll.topMargin = Math.round(3 * d);
        c.addView(lbl, ll);
        return c;
    }

    private TextView actLabel(String t) {
        TextView l = new TextView(this);
        l.setText(t); l.setTextColor(0xFFFFFFFF); l.setTextSize(11.5f); l.setSingleLine(true);
        l.setShadowLayer(6, 0, 1, 0xCC000000);
        return l;
    }

    /** Ikon bulat berlatar kaca (blur saja, tanpa gelap/aksen). */
    private ImageView glassIcon(int res, int sizeDp, int padDp, View.OnClickListener l, Blur.Src s, View anchor, List<View> reg) {
        ImageView iv = new ImageView(this);
        iv.setImageResource(res);
        int p = Math.round(padDp * d);
        iv.setPadding(p, p, p, p);
        iv.setColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN);
        iv.setBackground(new Blur.Glass(iv, s, sizeDp / 2f * d, GLASS_TINT, GLASS_STROKE, d, anchor, true));
        reg.add(iv);
        if (l != null) iv.setOnClickListener(l);
        return iv;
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

        int sbH = 0, rid = getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (rid > 0) sbH = getResources().getDimensionPixelSize(rid);
        topInset = Math.max(sbH, Math.round(24 * d));   // nilai awal; yang akurat datang dari insets

        box = new FrameLayout(this);
        box.setBackgroundColor(0xFF000000);
        frameCb = px -> {
            Pg c = pg[1];
            if (c == null) return;
            c.live.setFrame(px);
            Ambient.accentFromPx(px);
            scheduleBlur(c);
        };
        holder = new FrameLayout(this);   // WebView siaga yang belum tampil
        box.addView(holder, new FrameLayout.LayoutParams(-1, -1));
        for (int i = 0; i < 3; i++) { pg[i] = new Pg(); box.addView(pg[i].root, new FrameLayout.LayoutParams(-1, -1)); }
        msg = new TextView(this);
        msg.setTextColor(0xFFFFFFFF); msg.setTextSize(15); msg.setGravity(Gravity.CENTER);
        box.addView(msg, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));

        // peredam gelap tipis di atas saja (ikon status bar tetap terbaca)
        topShade = new View(this);
        topShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x66000000, 0x00000000}));
        box.addView(topShade, new FrameLayout.LayoutParams(-1, Math.round(96 * d), Gravity.TOP));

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
        box.addOnLayoutChangeListener((vw, a, t, c2, bt, e1, e2, e3, e4) -> {
            if (started && !animating && mode == 0) setOff(0);
            if (c2 - a != e3 - e1 || bt - t != e4 - e2) for (Pg p : pg) scheduleBlur(p);
        });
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
        FrameLayout.LayoutParams bl = (FrameLayout.LayoutParams) backBtn.getLayoutParams();
        bl.topMargin = topInset + Math.round(6 * d);
        backBtn.setLayoutParams(bl);
        FrameLayout.LayoutParams sl = (FrameLayout.LayoutParams) topShade.getLayoutParams();
        sl.height = topInset + Math.round(72 * d);
        topShade.setLayoutParams(sl);
        for (Pg p : pg) if (p != null) { p.layout(); scheduleBlur(p); }
        if (sheet != null) sheet.setInsets(botInset);
    }

    // ---------------- blur kaca ----------------
    private void scheduleBlur(final Pg p) {
        if (p == null || p.blurPend || box == null) return;
        p.blurPend = true;
        box.postDelayed(() -> { p.blurPend = false; renderPage(p); }, 160);
    }

    private void renderLater(final Pg p, long ms) {
        box.postDelayed(() -> renderPage(p), ms);
    }

    /** Blur latar halaman (thumbnail kabur + blur live, tanpa peredam gelap) untuk semua bubble di halaman itu.
     *  Dihitung relatif terhadap halaman sendiri, jadi tetap pas saat halaman bergeser. */
    private void renderPage(Pg p) {
        int w = box.getWidth(), h = box.getHeight();
        if (w <= 0 || h <= 0 || isDestroyed()) return;
        List<View> src = new ArrayList<>();
        src.add(p.bgBlur); src.add(p.live);
        Bitmap bm = Blur.bitmapLocal(src, w, h);
        p.src.set(bm, 0, w, h);
        for (View v : p.glass) v.invalidate();
        if (p == pg[1]) syncTop();
    }

    /** Baris atas (diam) memakai blur halaman yang sedang tampil. */
    private void syncTop() {
        Blur.Src s1 = pg[1].src;
        if (s1.bmp == null) return;
        topSrc.set(s1.bmp, 0, s1.w, s1.h);
        for (View v : topGlass) v.invalidate();
    }

    private Video curVideo() { return cur >= 0 && cur < list.size() ? list.get(cur) : null; }
    private Video vidOf(Pg p) { return p.idx >= 0 && p.idx < list.size() ? list.get(p.idx) : null; }

    /** Fullscreen: isi layar penuh sampai ke status bar (crop) / kembali utuh dengan latar blur live. */
    private void setCover(boolean on, boolean save) {
        cover = on;
        if (save) AppPrefs.setNum(this, "shorts_cover", on ? 1 : 0);
        fsBtn.setImageResource(on ? R.drawable.ic_fullscreen_exit : R.drawable.ic_fullscreen);
        ShortsPool.applyFit(on);
    }

    /** Baris atas, tepat di bawah status bar: kiri [Back], kanan [Quality] [Fullscreen] (sama tinggi). */
    private void buildTop() {
        final int h = 34;
        backBtn = glassIcon(R.drawable.ic_back, h, 8, v -> onBackPressed(), topSrc, box, topGlass);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(Math.round(h * d), Math.round(h * d), Gravity.TOP | Gravity.START);
        bl.topMargin = topInset + Math.round(6 * d); bl.leftMargin = Math.round(12 * d);
        box.addView(backBtn, bl);

        topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        qChip = new TextView(this);
        qChip.setTextColor(0xFFFFFFFF); qChip.setTextSize(12.5f); qChip.setGravity(Gravity.CENTER);
        Fonts.bold(qChip);
        qChip.setPadding(Math.round(14 * d), 0, Math.round(14 * d), 0);
        qChip.setBackground(new Blur.Glass(qChip, topSrc, h / 2f * d, GLASS_TINT, GLASS_STROKE, d, box, true));
        topGlass.add(qChip);
        qChip.setText(qLabel());
        qChip.setOnClickListener(v -> pickQuality());
        topRow.addView(qChip, new LinearLayout.LayoutParams(-2, Math.round(h * d)));
        fsBtn = glassIcon(cover ? R.drawable.ic_fullscreen_exit : R.drawable.ic_fullscreen, h, 8, v -> setCover(!cover, true), topSrc, box, topGlass);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(Math.round(h * d), Math.round(h * d));
        fl.leftMargin = Math.round(8 * d);
        topRow.addView(fsBtn, fl);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        tl.topMargin = topInset + Math.round(6 * d); tl.rightMargin = Math.round(12 * d);
        box.addView(topRow, tl);
    }

    // ---------------- aksi ----------------
    private void share(Pg p) {
        Video v0 = vidOf(p);
        if (v0 == null) return;
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "https://www.youtube.com/shorts/" + v0.id);
        startActivity(Intent.createChooser(i, null));
    }

    private void openChannel(Pg p) {
        Video v = vidOf(p);
        Auth.Meta m = v == null ? null : metas.get(v.id);
        if (m == null || m.channelId.isEmpty()) { Toast.makeText(this, "Channel unavailable", Toast.LENGTH_SHORT).show(); return; }
        startActivity(new Intent(this, ChannelActivity.class).putExtra("id", m.channelId)
                .putExtra("name", m.name).putExtra("avatar", m.avatar));
    }

    private void openComments(Pg p) {
        Video v = vidOf(p);
        if (v != null) sheet.show(v.id);
    }

    private void seekTo(Pg p, float f) {
        ShortsPool.Slot s = p.slot;
        if (s == null || s.dur <= 0) return;
        double t = Math.round(s.dur * f * 100) / 100.0;
        s.cur = t; s.stAt = SystemClock.uptimeMillis();
        s.js("jz.seek(" + t + ")");
    }

    /** Geser slider durasi mengikuti posisi video (diinterpolasi di antara laporan halaman yang tiap 400 ms). */
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (isDestroyed() || consumed) return;
            Pg p = pg[1];
            if (started && p != null && p.slot != null && !p.seek.drag) {
                ShortsPool.Slot s = p.slot;
                double dur = s.dur;
                if (dur > 0) {
                    double pos = s.cur;
                    if (s.pl && !paused) pos += (SystemClock.uptimeMillis() - s.stAt) / 1000.0;
                    if (pos > dur) pos = pos % dur;
                    p.seek.set((float) (pos / dur));
                } else p.seek.set(0f);
            }
            box.postDelayed(this, 60);
        }
    };

    // ---------------- suka (sinkron akun) ----------------
    private void updateLikeUi(Pg p, boolean pop) {
        Video v = vidOf(p);
        Auth.Meta m = v == null ? null : metas.get(v.id);
        boolean on = m != null && "LIKE".equals(m.likeStatus);
        p.likeBtn.setColorFilter(on ? 0xFF111111 : 0xFFFFFFFF, PorterDuff.Mode.SRC_IN);   // aktif: bulat putih, ikon gelap (bukan aksen)
        p.likeGlass.extra = on ? 0xEEFFFFFF : 0;
        p.likeBtn.invalidate();
        p.likeLbl.setText(m != null && m.likes >= 0 ? Cards.count(m.likes) : "Like");
        if (pop && on) p.likeBtn.animate().scaleX(1.18f).scaleY(1.18f).setDuration(110)
                .withEndAction(() -> p.likeBtn.animate().scaleX(1f).scaleY(1f).setDuration(140).start()).start();
    }

    private void toggleLike(final Pg p) {
        final Video v = vidOf(p);
        if (v == null) return;
        if (!Auth.loggedIn(this)) { Toast.makeText(this, "Log in via the You tab", Toast.LENGTH_SHORT).show(); return; }
        final Auth.Meta m = metas.get(v.id);
        if (m == null) { Toast.makeText(this, "Loading…", Toast.LENGTH_SHORT).show(); return; }
        final String prev = m.likeStatus; final long pc = m.likes;
        final String now = "LIKE".equals(prev) ? "INDIFFERENT" : "LIKE";
        m.likeStatus = now;
        if (pc >= 0) m.likes = Math.max(0, pc + ("LIKE".equals(now) ? 1 : 0) - ("LIKE".equals(prev) ? 1 : 0));
        updateLikeUi(p, true);
        Auth.rate(this, v.id, now, (ok, err) -> {
            if (ok || isDestroyed()) return;
            m.likeStatus = prev; m.likes = pc;   // gagal: kembali seperti di akun
            for (Pg q : pg) {
                Video qv = q == null ? null : vidOf(q);
                if (qv != null && qv.id.equals(v.id)) updateLikeUi(q, false);
            }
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

    /** Channel (avatar + nama) + status suka dari akun untuk video ini; hasil di-cache per video dan langsung tampil di halamannya. */
    private void loadMeta(final Video v) {
        if (v == null || metas.containsKey(v.id) || !metaBusy.add(v.id)) return;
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
            metaBusy.remove(v.id);
            runOnUiThread(() -> { if (!isDestroyed()) refreshAll(); });
        }).start();
    }

    private void refreshAll() { for (Pg p : pg) if (p != null) refreshPage(p); }

    /** Isi bubble channel + tombol suka halaman ini dari data video yang terikat padanya. */
    private void refreshPage(Pg p) {
        Video v = vidOf(p);
        Auth.Meta m = v == null ? null : metas.get(v.id);
        if (m != null && !m.name.isEmpty()) {
            p.chName.setText("@" + m.name.replace(" ", ""));
            if (!m.avatar.isEmpty()) {
                if (!m.avatar.equals(p.avatarUrl)) {
                    p.avatarUrl = m.avatar;
                    p.chAvatar.clearColorFilter();
                    try { Glide.with(this).load(m.avatar).transform(new CircleCrop()).into(p.chAvatar); } catch (Throwable ignored) { }
                }
            } else {
                p.avatarUrl = "";
                p.chAvatar.setImageResource(R.drawable.ic_you);
                p.chAvatar.setColorFilter(0xCCFFFFFF, PorterDuff.Mode.SRC_IN);
            }
            p.chBubble.setVisibility(View.VISIBLE);
        } else p.chBubble.setVisibility(View.GONE);
        updateLikeUi(p, false);
        scheduleBlur(p);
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
        box.postDelayed(tick, 60);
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
        p.live.clear();
        p.seek.set(0f);
        p.bgBlur.setImageDrawable(null);
        if (idx < 0 || idx >= list.size()) {
            p.cap.setText("");
            refreshPage(p);
            return;
        }
        Video v = list.get(idx);
        p.cap.setText(v.title);
        // tidak ada thumbnail horizontal di depan video: hanya latar kabur, video langsung main di atasnya
        if (!v.thumb.isEmpty()) { Cards.blur(this, v.thumb, p.bgBlur); p.bgBlur.clearColorFilter(); }
        final ShortsPool.Slot s = ShortsPool.slot(this, v);
        p.slot = s;
        attach(s, p.host);
        s.onReady = () -> readyCb(p, s);
        s.onPlaying = null;
        if (s.ready) readyCb(p, s);
        loadMeta(v);
        refreshPage(p);
        renderLater(p, 450);    // setelah latar kabur selesai dimuat
        renderLater(p, 1100);
    }

    private void readyCb(final Pg p, final ShortsPool.Slot s) {
        if (p.slot != s) return;
        if (!s.title.isEmpty() && p.cap.getText().length() <= 1) p.cap.setText(s.title);
        if (p == pg[1] && !paused && active) s.js("jz.go()");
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
            loadMeta(v);
            if (cur + 1 < list.size()) loadMeta(list.get(cur + 1));   // bubble & status suka halaman berikutnya sudah siap saat digeser
        }
        refreshAll();
        syncTop();
        scheduleBlur(p);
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
