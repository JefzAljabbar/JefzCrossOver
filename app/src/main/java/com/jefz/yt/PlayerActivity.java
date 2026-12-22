package com.jefz.yt;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PictureInPictureParams;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Html;
import android.util.Rational;
import android.view.*;
import android.widget.*;

import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;

import org.json.JSONObject;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PlayerActivity extends Activity {
    private WebPlayer player;
    private FrameLayout pv;
    private boolean zoomFill;
    private PlayerControls ctl;
    private FrameLayout box, stack;
    private LinearLayout col;
    private ListView lv, cv;
    private FrameLayout lvBox;
    private View commentsPane;
    private TextView title, stats, desc, descToggle, chName, chSubs, subBtn, cPreview, cCount, hud;
    private ImageView ambient, ambStrip, chAvatar, likeBtn, dislikeBtn;
    private LiveAmbient live, liveStrip;   // latar dari isi video (live)
    private Web.FrameCb frameCb;
    private Info info;
    private final List<Video> related = new ArrayList<>();
    private final List<String[]> comments = new ArrayList<>();
    private BaseAdapter adapter, cAdapter;
    private final Handler h = new Handler(Looper.getMainLooper());
    private float d, curSpeed = 1f, volAcc = -1, totalDy, dragY;
    private boolean fs, inPip, consumeUp, longPress, descOpen, dragging, scaling, liked, disliked, subscribed;
    private int playerH, gen;
    private WaterView water;
    private float tx1, ty1, dragDen, sMini = 0.27f, dragP;
    private boolean dragOk, rp;
    private final Blur.Src pageSrc = new Blur.Src();
    private final List<View> glassViews = new ArrayList<>();
    private final Runnable pageTick = new Runnable() { @Override public void run() { if (getWindow().getDecorView().getWindowVisibility() == View.VISIBLE) schedulePage(); h.postDelayed(this, 700); } };
    private int fromY = -1, miniRetry;
    private float zoomAcc = 1f;
    private boolean gDone;
    private FrameLayout queuePane;
    private ImageView qBg;
    private View qBar;
    private ListView qList;
    private BaseAdapter qAdapter;
    private TextView qTitle, qSub;
    private boolean wantComments, wantQueue = true;
    private float downRawX, downRawY, dragBase, lastY, vy;
    private long lastT;

    private int retry;
    private ImageView ph;

    private void showPh(String url) {
        if (ph == null) return;
        ph.animate().cancel(); ph.setAlpha(1f); ph.setImageDrawable(null); ph.setVisibility(View.VISIBLE);
        try { Glide.with(this).load(url).dontAnimate().into(ph); } catch (Throwable ignored) { }
    }

    private void hidePh() {
        if (ph == null || ph.getVisibility() != View.VISIBLE) return;
        ph.animate().alpha(0f).setDuration(220).withEndAction(() -> ph.setVisibility(View.GONE)).start();
    }
    private final Player.Listener ended = new Player.Listener() {
        @Override public void onPlaybackStateChanged(int st) { if (st == Player.STATE_READY) hidePh(); }
    };

    /**
     * Autoplay saat video selesai. Dipicu pendengar GLOBAL di PlayerHolder (jalan walau layar ini sudah tertutup);
     * selagi layar ini hidup, perpindahan lewat sini supaya UI (judul, daftar, antrean) ikut diperbarui.
     */
    private void autoAdvance() {
        List<Video> q = PlayerHolder.queue;
        if (q != null && PlayerHolder.qIndex + 1 < q.size()) { PlayerHolder.qIndex++; open(q.get(PlayerHolder.qIndex).url()); return; }
        if (q != null && PlayerHolder.loopQueue && !q.isEmpty()) { PlayerHolder.qIndex = 0; open(q.get(0).url()); return; }
        Video r = PlayerHolder.firstFresh(related);
        if (r == null) r = PlayerHolder.firstFresh(PlayerHolder.related);
        if (r != null) { PlayerHolder.queue = null; PlayerHolder.queueTitle = null; open(r.url()); }
    }

    private static final int LAYOUT_FLAGS = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;

    private int dp(int v) { return Math.round(v * d); }

    private ImageView ibtn(int res, View.OnClickListener l) {
        ImageView i = new ImageView(this);
        i.setImageResource(res);
        i.setPadding(dp(10), dp(10), dp(10), dp(10));
        i.setOnClickListener(l);
        return i;
    }

    private void glass(View v, int radiusDp, int tint) {
        v.setBackground(new Blur.Glass(v, pageSrc, radiusDp * d, tint, 0x33FFFFFF, d));
        glassViews.add(v);
    }

    private TextView pill(String t, int icon, View.OnClickListener l) {
        TextView c = new TextView(this);
        c.setText(t); c.setTextColor(0xFFFFFFFF); c.setTextSize(13); c.setGravity(Gravity.CENTER_VERTICAL);
        c.setCompoundDrawablePadding(dp(6));
        c.setCompoundDrawablesWithIntrinsicBounds(icon, 0, 0, 0);
        c.setPadding(dp(14), dp(9), dp(14), dp(9));
        glass(c, 22, 0x88000000);
        c.setOnClickListener(l);
        return c;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Net.init();
        d = getResources().getDisplayMetrics().density;
        frameCb = px -> {
            if (live == null) return;
            live.setFrame(px); liveStrip.setFrame(px);
            Ambient.accentFromPx(px);
            schedulePage();
            h.postDelayed(this::schedulePage, 130);   // blur bubble mengikuti perpindahan warna antar frame
        };
        player = PlayerHolder.get(this);
        player.addListener(ended);
        PlayerHolder.autoHandler = () -> runOnUiThread(this::autoAdvance);
        PlayerHolder.handler = dir -> runOnUiThread(() -> { if (dir > 0) nextVideo(); else prevVideo(); });
        playerH = Math.min(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels) * 9 / 16;

        getWindow().getDecorView().setSystemUiVisibility(LAYOUT_FLAGS);   // latar tembus sampai belakang status bar
        stack = new FrameLayout(this);
        water = new WaterView(this);
        stack.addView(water, new FrameLayout.LayoutParams(-1, -1));
        ambient = new ImageView(this);
        ambient.setAlpha(0.85f);
        stack.addView(ambient, new FrameLayout.LayoutParams(-1, -1));
        ambStrip = new ImageView(this);   // area status bar di atas video: pita tengah gambar ambient (bukan tepi atas yang gelap)
        ambStrip.setAlpha(0.85f);
        stack.addView(ambStrip, new FrameLayout.LayoutParams(-1, 0, Gravity.TOP));
        live = new LiveAmbient(this);
        live.setAlpha(0.85f);
        stack.addView(live, new FrameLayout.LayoutParams(-1, -1));
        liveStrip = new LiveAmbient(this);
        liveStrip.band(0.35f, 0.65f);   // pita tengah frame = warna sama dengan latar di bawah video
        liveStrip.setAlpha(0.85f);
        stack.addView(liveStrip, new FrameLayout.LayoutParams(-1, 0, Gravity.TOP));
        live.onFaded = () -> { ambient.setVisibility(View.INVISIBLE); ambStrip.setVisibility(View.INVISIBLE); };   // thumbnail hanya cadangan sampai frame live tiba

        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setFitsSystemWindows(false);   // inset dipasang manual di bawah, sama seperti MainActivity
        col.setClipChildren(false);
        stack.setClipChildren(false);

        // ---- video + kontrol ----
        pv = new FrameLayout(this);   // wadah WebView pemutar (video YouTube)
        deferAttach = getIntent().getBooleanExtra("defer", false);
        final boolean selfTake = b == null && getIntent().getBooleanExtra("selfTake", false) && !deferAttach;   // dari notifikasi / status bar
        if (selfTake) deferAttach = true;
        if (!deferAttach) Web.attach(pv);
        box = new FrameLayout(this);
        box.setBackgroundColor(0xFF000000);
        box.addView(pv, new FrameLayout.LayoutParams(-1, -1));
        ph = new ImageView(this);   // thumbnail video yang diklik, menutupi layar hitam selama video disiapkan
        ph.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ph.setVisibility(View.GONE);
        box.addView(ph, new FrameLayout.LayoutParams(-1, -1));
        ctl = new PlayerControls(this, player, new PlayerControls.Cb() {
            public void minimize() { minimizeNow(); }
            public void fullscreen() { setFs(!fs); }
            public void quality(View a) { pickQuality(a); }
            public void speed(View a) { pickSpeed(a); }
            public void next() { nextVideo(); }
            public void prev() { prevVideo(); }
        });
        box.addView(ctl, new FrameLayout.LayoutParams(-1, -1));
        hud = new TextView(this);
        hud.setTextColor(0xFFFFFFFF); hud.setTextSize(16); hud.setAlpha(0f);
        hud.setPadding(dp(18), dp(10), dp(18), dp(10));
        hud.setBackground(Net.pane(20, d));
        box.addView(hud, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        setupGestures();
        col.addView(box, new LinearLayout.LayoutParams(-1, playerH));

        // ---- header di bawah video ----
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(4), dp(10), dp(4), dp(10));
        title = new TextView(this);
        title.setTextColor(0xFFFFFFFF); title.setTextSize(17); Fonts.bold(title); title.setText("Loading…");
        header.addView(title);

        // baris channel: logo + nama + subscriber + tombol berlangganan
        LinearLayout chRow = new LinearLayout(this);
        chRow.setGravity(Gravity.CENTER_VERTICAL);
        chRow.setPadding(dp(10), dp(6), dp(10), dp(6));
        glass(chRow, 22, 0x99000000);
        chAvatar = new ImageView(this);
        chRow.addView(chAvatar, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout chTx = new LinearLayout(this);
        chTx.setOrientation(LinearLayout.VERTICAL);
        chTx.setPadding(dp(10), 0, dp(10), 0);
        chName = new TextView(this);
        chName.setTextColor(0xFFFFFFFF); chName.setTextSize(15); Fonts.bold(chName); chName.setSingleLine(true);
        chSubs = new TextView(this);
        chSubs.setTextColor(0xFFD0D0D0); chSubs.setTextSize(11);
        chTx.addView(chName); chTx.addView(chSubs);
        chTx.setOnClickListener(v -> openChannel());
        chAvatar.setOnClickListener(v -> openChannel());
        chRow.addView(chTx, new LinearLayout.LayoutParams(0, -2, 1f));
        subBtn = new TextView(this);
        subBtn.setTextSize(13);
        subBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
        setSubStyle();
        subBtn.setOnClickListener(v -> toggleSub());
        chRow.addView(subBtn);
        LinearLayout.LayoutParams crp = new LinearLayout.LayoutParams(-1, -2);
        crp.topMargin = dp(10);
        header.addView(chRow, crp);

        // statistik + tombol deskripsi (▶ / ▼)
        LinearLayout stRow = new LinearLayout(this);
        stRow.setGravity(Gravity.CENTER_VERTICAL);
        stats = new TextView(this);
        stats.setTextColor(0xFFD0D0D0); stats.setTextSize(12);
        stRow.addView(stats, new LinearLayout.LayoutParams(0, -2, 1f));
        descToggle = new TextView(this);
        descToggle.setText("Description ▶"); descToggle.setTextColor(0xFFFFFFFF); descToggle.setTextSize(13);
        descToggle.setPadding(dp(12), dp(6), dp(12), dp(6));
        descToggle.setOnClickListener(v -> {
            descOpen = !descOpen;
            descToggle.setText(descOpen ? "Description ▼" : "Description ▶");
            desc.setVisibility(descOpen ? View.VISIBLE : View.GONE);
        });
        stRow.addView(descToggle);
        header.addView(stRow);
        desc = new TextView(this);
        desc.setTextColor(0xFFEDEDED); desc.setTextSize(13); desc.setVisibility(View.GONE);
        desc.setPadding(dp(12), dp(10), dp(12), dp(10)); glass(desc, 14, 0x99000000);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, -2);
        dl.topMargin = dp(6);
        header.addView(desc, dl);

        // tombol aksi: suka, tidak suka, bagikan, unduh, mix
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout acts = new LinearLayout(this);
        TextView likeP = pill("Like", R.drawable.ic_like, v -> rate(true));
        TextView disP = pill("Dislike", R.drawable.ic_dislike, v -> rate(false));
        acts.addView(likeP); acts.addView(disP, mlp()); 
        acts.addView(pill("Share", R.drawable.ic_share, v -> share()), mlp());
        acts.addView(pill("Mix", R.drawable.ic_mix, v -> startMix()), mlp());
        acts.addView(pill("Queue", R.drawable.ic_playlist, v -> { wantQueue = true; wantComments = false; updatePanes(); Motion.from(queuePane, v); Motion.stagger(qList); }), mlp());
        hs.addView(acts);
        hs.setOnScrollChangeListener((v, sx, sy, ox, oy) -> { for (View g : glassViews) g.invalidate(); });   // geser tombol ke samping: blur tiap tombol ikut posisinya
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2);
        hl.topMargin = dp(10);
        header.addView(hs, hl);
        likeBtn = null; dislikeBtn = null;
        this.likeP = likeP; this.disP = disP;

        // kartu komentar (di tempat deskripsi lama)
        LinearLayout cc = new LinearLayout(this);
        cc.setOrientation(LinearLayout.VERTICAL);
        cc.setPadding(dp(14), dp(12), dp(14), dp(12));
        glass(cc, 16, 0x99000000);
        cCount = new TextView(this);
        cCount.setText("Comments"); cCount.setTextColor(0xFFFFFFFF); cCount.setTextSize(14); Fonts.bold(cCount);
        cPreview = new TextView(this);
        cPreview.setTextColor(0xFFD0D0D0); cPreview.setTextSize(13); cPreview.setMaxLines(2);
        cPreview.setPadding(0, dp(6), 0, 0);
        cc.addView(cCount); cc.addView(cPreview);
        cc.setOnClickListener(v -> { showComments(true); Motion.from(commentsPane, v); });
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
        cl.topMargin = dp(12);
        header.addView(cc, cl);

        lv = new ListView(this);
        lv.setDivider(null); lv.setDividerHeight(dp(12));
        lv.setClipToPadding(false); lv.setPadding(dp(12), 0, dp(12), dp(12));
        lv.addHeaderView(header, null, false);
        adapter = new BaseAdapter() {
            public int getCount() { return related.size(); }
            public Object getItem(int i) { return related.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View c, ViewGroup p) { return Cards.card(PlayerActivity.this, related.get(i), d); }
        };
        lv.setAdapter(adapter);
        lv.setOnScrollListener(new AbsListView.OnScrollListener() {   // blur ikut tiap frame saat scroll
            public void onScrollStateChanged(AbsListView v, int st) { }
            public void onScroll(AbsListView v, int f, int vis, int tot) { schedulePage(); }
        });
        lv.setOnItemClickListener((p, v, i, id) -> {
            Object o = p.getItemAtPosition(i);
            if (o instanceof Video) Nav.open(this, (Video) o, null, -1);
        });
        // pembungkus yang memotong isi list di batasnya sendiri (col tidak memotong anak), supaya thumbnail tidak menutupi video
        lvBox = new FrameLayout(this);
        lvBox.setClipChildren(true);
        lvBox.addView(lv, new FrameLayout.LayoutParams(-1, -1));
        col.addView(lvBox, new LinearLayout.LayoutParams(-1, 0, 1f));

        // ---- halaman komentar (di bawah video, video tetap) ----
        LinearLayout cp = new LinearLayout(this);
        cp.setOrientation(LinearLayout.VERTICAL);
        cp.setPadding(dp(12), 0, dp(12), 0);
        LinearLayout ch = new LinearLayout(this);
        ch.setGravity(Gravity.CENTER_VERTICAL);
        TextView ct = new TextView(this);
        ct.setText("Comments"); ct.setTextColor(0xFFFFFFFF); ct.setTextSize(17);
        ct.setPadding(dp(4), dp(12), 0, dp(12));
        ch.addView(ct, new LinearLayout.LayoutParams(0, -2, 1f));
        ch.addView(ibtn(R.drawable.ic_close, v -> showComments(false)), new LinearLayout.LayoutParams(dp(44), dp(44)));
        cp.addView(ch);
        cv = new ListView(this);
        cv.setDivider(null); cv.setDividerHeight(dp(8));
        cAdapter = new BaseAdapter() {
            public int getCount() { return comments.size(); }
            public Object getItem(int i) { return comments.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View c, ViewGroup p) {
                String[] r = comments.get(i);
                TextView tv = new TextView(PlayerActivity.this);
                tv.setText(r[0] + (r[1].isEmpty() ? "" : "  •  " + r[1]) + "\n" + r[2] + (r[3].isEmpty() ? "" : "\n👍 " + r[3]));
                tv.setTextColor(0xFFFFFFFF); tv.setTextSize(13);
                tv.setPadding(dp(12), dp(10), dp(12), dp(10)); tv.setBackground(Net.pane(14, d));
                return tv;
            }
        };
        cv.setAdapter(cAdapter);
        cv.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView v, int st) { }
            public void onScroll(AbsListView v, int f, int vis, int tot) { schedulePage(); }
        });
        cp.addView(cv, new LinearLayout.LayoutParams(-1, 0, 1f));
        commentsPane = cp;
        cp.setVisibility(View.GONE);
        col.addView(cp, new LinearLayout.LayoutParams(-1, 0, 1f));

        // ---- panel antrean (Mix / playlist): bar blur memudar di atas daftar, ikon = bubble ----
        FrameLayout qp = new FrameLayout(this);
        qList = new ListView(this);
        qList.setDivider(null);
        qList.setClipToPadding(false);
        qAdapter = new BaseAdapter() {
            public int getCount() { return PlayerHolder.queue == null ? 0 : PlayerHolder.queue.size(); }
            public Object getItem(int i) { return PlayerHolder.queue.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View c, ViewGroup p) {
                return Cards.row(PlayerActivity.this, PlayerHolder.queue.get(i), d, i == PlayerHolder.qIndex);
            }
        };
        qList.setAdapter(qAdapter);
        qList.setOnItemClickListener((p, v, i, id) -> {
            if (PlayerHolder.queue == null || i >= PlayerHolder.queue.size()) return;
            PlayerHolder.qIndex = i; open(PlayerHolder.queue.get(i).url());
        });
        qList.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView v, int st) { }
            public void onScroll(AbsListView v, int f, int vis, int tot) { schedulePage(); }
        });
        qp.setClipChildren(true);
        qp.addView(qList, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout bar = new FrameLayout(this);
        qBg = new ImageView(this);
        qBg.setScaleType(ImageView.ScaleType.FIT_XY);
        bar.addView(qBg, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout bc = new LinearLayout(this);
        bc.setOrientation(LinearLayout.VERTICAL);
        bc.setPadding(0, 0, 0, dp(16));
        LinearLayout qh = new LinearLayout(this);
        qh.setGravity(Gravity.CENTER_VERTICAL);
        qh.setPadding(dp(16), dp(8), dp(10), 0);
        LinearLayout qt = new LinearLayout(this);
        qt.setOrientation(LinearLayout.VERTICAL);
        qTitle = new TextView(this);
        qTitle.setTextColor(0xFFFFFFFF); qTitle.setTextSize(17); qTitle.setSingleLine(true);
        Fonts.bold(qTitle);
        qSub = new TextView(this);
        qSub.setTextColor(0xFFC8C8C8); qSub.setTextSize(12); qSub.setSingleLine(true);
        qt.addView(qTitle); qt.addView(qSub);
        qh.addView(qt, new LinearLayout.LayoutParams(0, -2, 1f));
        ImageView qx = ibtn(R.drawable.ic_close, v -> { wantQueue = false; updatePanes(); });
        glass(qx, 20, 0x88000000);
        qh.addView(qx, new LinearLayout.LayoutParams(dp(38), dp(38)));
        bc.addView(qh);
        LinearLayout qc = new LinearLayout(this);
        qc.setPadding(dp(14), dp(6), dp(10), 0);
        final ImageView rep = ibtn(R.drawable.ic_repeat, null);
        rep.setAlpha(PlayerHolder.loopQueue ? 1f : 0.6f);
        rep.setOnClickListener(v -> { PlayerHolder.loopQueue = !PlayerHolder.loopQueue; rep.setAlpha(PlayerHolder.loopQueue ? 1f : 0.6f); hud(PlayerHolder.loopQueue ? "Repeat on" : "Repeat off"); });
        glass(rep, 20, 0x88000000);
        LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(dp(38), dp(38));
        ql.rightMargin = dp(8);
        qc.addView(rep, ql);
        ImageView shuf = ibtn(R.drawable.ic_shuffle, v -> shuffleQueue());
        glass(shuf, 20, 0x88000000);
        qc.addView(shuf, new LinearLayout.LayoutParams(dp(38), dp(38)));
        bc.addView(qc);
        bar.addView(bc, new FrameLayout.LayoutParams(-1, -2));
        qp.addView(bar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        qBar = bar;
        bar.addOnLayoutChangeListener((v, l, t, r, bt2, ol, ot, or, ob) -> {
            int hh = bt2 - t;
            if (qList.getPaddingTop() != hh) qList.setPadding(0, hh, 0, dp(8));
        });
        queuePane = qp;
        qp.setVisibility(View.GONE);
        col.addView(qp, new LinearLayout.LayoutParams(-1, 0, 1f));

        stack.addView(col, new FrameLayout.LayoutParams(-1, -1));
        setContentView(stack);
        Fonts.watch(stack);
        getWindow().getDecorView().setOnApplyWindowInsetsListener((v, ins) -> {
            col.setPadding(ins.getSystemWindowInsetLeft(), ins.getSystemWindowInsetTop(), ins.getSystemWindowInsetRight(), ins.getSystemWindowInsetBottom());
            FrameLayout.LayoutParams sp = (FrameLayout.LayoutParams) ambStrip.getLayoutParams();
            if (sp.height != ins.getSystemWindowInsetTop()) {
                sp.height = ins.getSystemWindowInsetTop(); ambStrip.setLayoutParams(sp);
                FrameLayout.LayoutParams lp2 = (FrameLayout.LayoutParams) liveStrip.getLayoutParams();
                lp2.height = ins.getSystemWindowInsetTop(); liveStrip.setLayoutParams(lp2);
            }
            return ins;
        });
        getWindow().getDecorView().requestApplyInsets();
        stack.setAlpha(1f);
        if (deferAttach) {   // dari mini: biarkan video tetap di MainActivity (tidak tersendat selagi halaman ini dibangun), pindahkan sekali di akhir
            stack.setVisibility(View.INVISIBLE);
            PlayerHolder.takeOver = () -> runOnUiThread(this::takeOverNow);
            if (PlayerHolder.released) stack.post(this::takeOverNow);
            if (selfTake) { PlayerHolder.takeOver = null; if (!PlayerHolder.thumb.isEmpty()) showPh(PlayerHolder.thumb); }   // thumbnail menutupi kotak video selama animasi
        }

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) setFs(true);
        handle(getIntent());
        fromY = getIntent().getIntExtra("fromY", -1);
        h.postDelayed(pageTick, 500);
        if (b == null && !getIntent().getBooleanExtra("noIntro", false)) {   // video membesar dari posisi mini player
            stack.setVisibility(View.INVISIBLE);
            stack.post(() -> {
                boolean ok = box.getWidth() > 0;
                if (ok) { computeGeo(); applyP(1f); }
                stack.setVisibility(View.VISIBLE);
                final Runnable done = () -> { fromY = -1; if (selfTake) { takeOverNow(); h.postDelayed(this::hidePh, 350); } };
                if (ok) animateP(1f, 0f, 240, done); else done.run();
            });
        } else { fromY = -1; if (selfTake) stack.post(() -> { takeOverNow(); h.postDelayed(this::hidePh, 350); }); }
    }

    private boolean deferAttach;

    /** Pindahkan WebView pemutar ke halaman ini (sekali), setelah halaman siap & animasi mini selesai. */
    private void takeOverNow() {
        if (!deferAttach) return;
        deferAttach = false;
        PlayerHolder.takeOver = null; PlayerHolder.released = false;
        Web.attach(pv);
        stack.setVisibility(View.VISIBLE);
        Runnable t = PlayerHolder.onTaken; PlayerHolder.onTaken = null;
        if (t != null) t.run();
    }

    private TextView likeP, disP;

    private LinearLayout.LayoutParams mlp() {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, -2);
        l.leftMargin = dp(8);
        return l;
    }

    // ================= gestur =================
    private void setupGestures() {
        final ScaleGestureDetector sgd = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScaleBegin(ScaleGestureDetector s) {
                if (!AppPrefs.on(PlayerActivity.this, "pinch_zoom")) return false;
                zoomAcc = 1f; scaling = true; pv.animate().cancel();
                pv.setPivotX(pv.getWidth() / 2f); pv.setPivotY(pv.getHeight() / 2f);
                return true;
            }
            @Override public boolean onScale(ScaleGestureDetector s) {   // video ikut membesar/mengecil mengikuti jari
                zoomAcc = Math.max(0.6f, Math.min(3f, zoomAcc * s.getScaleFactor()));
                pv.setScaleX(zoomAcc); pv.setScaleY(zoomAcc);
                return true;
            }
            @Override public void onScaleEnd(ScaleGestureDetector s) {   // lepas: menempel ke "isi layar" atau "asli", seperti YouTube
                boolean zoomed = zoomFill;
                float f = fillFactor(), from = zoomAcc;
                if (zoomAcc > 1.1f && !zoomed) { zoomFill = true; Web.js("jz.fit('cover')"); from = zoomAcc / f; hud("Zoom to fill"); }
                else if (zoomAcc < 0.92f && zoomed) { zoomFill = false; Web.js("jz.fit('contain')"); from = zoomAcc * f; hud("Original"); }
                pv.setScaleX(from); pv.setScaleY(from);
                pv.animate().scaleX(1f).scaleY(1f).setDuration(180).start();
            }
        });
        final GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { totalDy = 0; volAcc = -1; gDone = false; return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) { ctl.toggle(); return true; }
            @Override public boolean onDoubleTap(MotionEvent e) {
                if (!AppPrefs.on(PlayerActivity.this, "double_tap")) return false;
                consumeUp = true; ctl.hide();
                boolean right = e.getX() > box.getWidth() / 2f;
                long np = player.getCurrentPosition() + (right ? 10000 : -10000);
                long du = player.getDuration();
                np = Math.max(0, du > 0 ? Math.min(np, du) : np);
                player.seekTo(np);
                hud(right ? "10 sec ⏩" : "⏪ 10 sec");
                return true;
            }
            @Override public void onLongPress(MotionEvent e) {
                if (scaling || dragging || !AppPrefs.on(PlayerActivity.this, "hold_2x")) return;
                longPress = true;
                player.setPlaybackParameters(new PlaybackParameters(2f));
                hud("⏩ 2x");
            }
            @Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                if (e1 == null || longPress || scaling || dragging || gDone || Math.abs(dy) < Math.abs(dx)) return false;
                totalDy += dy;
                if (fs) {
                    float rx = e1.getX() / Math.max(1f, box.getWidth());
                    if (rx > 0.3f && rx < 0.7f) {   // tengah: tarik ke bawah = kembali ke potret
                        if (totalDy < -dp(80)) { gDone = true; setFs(false); }
                    } else if (rx <= 0.3f) brightness(dy / box.getHeight());
                    else volume(dy / box.getHeight());
                } else if (totalDy > dp(80)) { gDone = true; setFs(true); }   // swipe up = fullscreen
                return true;
            }
        });
        box.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            sgd.onTouchEvent(e);
            gd.onTouchEvent(e);
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                scaling = false;
                if (longPress) { longPress = false; player.setPlaybackParameters(new PlaybackParameters(curSpeed)); }
            }
            return true;
        });
    }

    /** Tarik ke bawah dari area VIDEO = halaman mengecil ke mini player (animasi tetap seluruh halaman, pemicunya hanya area video). */
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            downRawX = e.getRawX(); downRawY = e.getRawY(); lastY = downRawY; lastT = e.getEventTime(); vy = 0; dragging = false;
            dragOk = !fs && !inPip && !scaling && portraitReady() && canStartDrag(e.getRawX(), e.getRawY());
        }
        if (dragOk && e.getPointerCount() == 1) {
            if (a == MotionEvent.ACTION_MOVE) {
                float dyRaw = e.getRawY() - downRawY, dxRaw = e.getRawX() - downRawX;
                long now = e.getEventTime();
                if (now > lastT) vy = 0.7f * vy + 0.3f * ((e.getRawY() - lastY) / (now - lastT) * 1000f);
                lastY = e.getRawY(); lastT = now;
                if (!dragging && !longPress && dyRaw > dp(14) && Math.abs(dyRaw) > Math.abs(dxRaw) * 1.5f) {
                    dragging = true; dragBase = dyRaw;
                    MotionEvent c = MotionEvent.obtain(e); c.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(c); c.recycle();
                    computeGeo();
                    stack.setLayerType(View.LAYER_TYPE_HARDWARE, null);
                }
                if (dragging) {
                    float ty = Math.max(0f, dyRaw - dragBase);
                    dragP = dragDen > 1f ? Math.min(1f, ty / dragDen) : 0f;
                    applyP(dragP);
                    return true;
                }
            } else if (dragging && (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL)) {
                dragging = false;
                if (dragP > 0.35f || vy > 1500f) animateP(dragP, 1f, 180, this::finishQuiet);
                else animateP(dragP, 0f, 170, null);
                return true;
            }
        }
        return super.dispatchTouchEvent(e);
    }

    /** Tarik-ke-mini HANYA dari area video (kotak pemutar). Daftar, info, komentar & antrean di bawahnya tidak memicu apa pun. */
    private boolean canStartDrag(float x, float y) {
        int[] loc = new int[2];
        box.getLocationOnScreen(loc);
        boolean inBox = x >= loc[0] && x <= loc[0] + box.getWidth() && y >= loc[1] && y <= loc[1] + box.getHeight();
        return inBox && y < loc[1] + box.getHeight() - dp(44);   // sisakan dasar kotak untuk slider durasi
    }

    // ---- transisi: SELURUH halaman mengecil ke posisi mini player (dan sebaliknya), tepat mengikuti jari ----
    private void computeGeo() {
        int[] o = new int[2];
        stack.getLocationOnScreen(o);
        float lx = box.getLeft() + col.getLeft(), ly = box.getTop() + col.getTop();
        android.graphics.Point real = new android.graphics.Point();
        getWindowManager().getDefaultDisplay().getRealSize(real);
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int realH = Math.max(real.x, real.y);   // tinggi layar saat potret (aman walau baru keluar dari landscape)
        int navInset = PlayerHolder.miniNavInset >= 0 ? PlayerHolder.miniNavInset : Math.max(0, realH - Math.max(dm.widthPixels, dm.heightPixels));
        float mx = PlayerHolder.miniX > 0 ? PlayerHolder.miniX : dp(14);
        // posisi mini dihitung dari dasar layar potret (bukan Y yang bisa basi dari layout landscape)
        float autoY = realH - (dp(58) + navInset + dp(6)) - dp(66) + (PlayerHolder.miniNavShown ? 0 : dp(58)) + dp(6);
        float my = fromY >= 0 ? fromY : (PlayerHolder.pageY >= 0 ? PlayerHolder.pageY : autoY);
        float mw = PlayerHolder.miniW > 0 ? PlayerHolder.miniW : dp(96);
        float bw = portraitReady() ? box.getWidth() : Math.min(dm.widthPixels, dm.heightPixels);
        sMini = mw / Math.max(1f, bw);
        tx1 = mx - o[0] - sMini * lx;
        ty1 = my - o[1] - sMini * ly;
        dragDen = Math.max(1f, my - (o[1] + ly));
    }

    private void applyP(float p) {
        float s = 1f - p * (1f - sMini);
        stack.setPivotX(0f); stack.setPivotY(0f);
        stack.setScaleX(s); stack.setScaleY(s);
        stack.setTranslationX(p * tx1); stack.setTranslationY(p * ty1);
        float fade = Math.max(0f, 1f - p * 1.6f);
        lv.setAlpha(fade); commentsPane.setAlpha(fade); queuePane.setAlpha(fade);
        ctl.setAlpha(Math.max(0f, 1f - p * 4f));
        float bg = Math.max(0f, 1f - p * 1.15f);
        water.setAlpha(bg); ambient.setAlpha(0.85f * bg); ambStrip.setAlpha(0.85f * bg); live.setAlpha(0.85f * bg); liveStrip.setAlpha(0.85f * bg);
    }

    private void animateP(float from, float to, long dur, final Runnable end) {
        stack.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        android.animation.ValueAnimator an = android.animation.ValueAnimator.ofFloat(from, to);
        an.setDuration(dur);
        an.setInterpolator(Motion.EASE);
        an.addUpdateListener(x -> applyP((float) x.getAnimatedValue()));
        an.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                if (end != null) end.run();
                stack.setLayerType(View.LAYER_TYPE_NONE, null);
            }
        });
        an.start();
    }

    // ---- blur bubble di halaman pemutar ----
    private void schedulePage() {
        if (rp || !Blur.enabled || dragging || stack.getScaleX() != 1f || stack.getWidth() == 0) return;
        rp = true;
        stack.postOnAnimation(() -> { rp = false; renderPageNow(); });
    }

    private void renderPageNow() {
        int w = stack.getWidth(), hgt = stack.getHeight();
        if (w == 0 || hgt == 0 || stack.getScaleX() != 1f) return;
        List<View> src = new ArrayList<>();
        src.add(water); src.add(ambient); src.add(live);
        if (lvBox.getVisibility() == View.VISIBLE) src.add(lv);
        if (queuePane.getVisibility() == View.VISIBLE) src.add(qList);
        if (commentsPane.getVisibility() == View.VISIBLE) src.add(cv);
        int[] loc = new int[2];
        stack.getLocationOnScreen(loc);
        pageSrc.setRect(Blur.bitmapRect(src, loc[0], loc[1], w, hgt, false), loc[0], loc[1], w, hgt);
        for (View v : glassViews) v.invalidate();
        if (queuePane.getVisibility() == View.VISIBLE && qBar.getWidth() > 0 && qBar.getHeight() > 0) {   // bar Mix: blur + memudar
            int[] bl = new int[2];
            qBar.getLocationOnScreen(bl);
            qBg.setImageBitmap(Blur.bitmapRect(src, bl[0], bl[1], qBar.getWidth(), qBar.getHeight(), true));
        }
    }

    private void hud(String t) {
        hud.setText(t);
        hud.animate().cancel();
        hud.setAlpha(1f);
        hud.animate().alpha(0f).setStartDelay(450).setDuration(250).start();
    }

    private void brightness(float delta) {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        float cur = lp.screenBrightness < 0 ? 0.5f : lp.screenBrightness;
        cur = Math.max(0.02f, Math.min(1f, cur + delta));
        lp.screenBrightness = cur;
        getWindow().setAttributes(lp);
        hud("☀ " + Math.round(cur * 100) + "%");
    }

    private void volume(float delta) {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        if (volAcc < 0) volAcc = am.getStreamVolume(AudioManager.STREAM_MUSIC) / (float) max;
        volAcc = Math.max(0f, Math.min(1f, volAcc + delta));
        am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(volAcc * max), 0);
        hud("🔊 " + Math.round(volAcc * 100) + "%");
    }

    /** Layout sudah benar-benar kembali ke potret (setelah keluar dari layar penuh). */
    private boolean portraitReady() {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        return !fs && box.getWidth() >= Math.min(dm.widthPixels, dm.heightPixels) - 2 && box.getHeight() == playerH;
    }

    private float fillFactor() {
        androidx.media3.common.VideoSize vs = player.getVideoSize();
        if (vs.width <= 0 || vs.height <= 0 || box.getWidth() == 0 || box.getHeight() == 0) return 1f;
        float sx = box.getWidth() / (float) vs.width, sy = box.getHeight() / (float) vs.height;
        return Math.max(sx, sy) / Math.min(sx, sy);
    }

    private void minimizeNow() {
        if (fs) { setFs(false); return; }
        if (getIntent().getBooleanExtra("fromRta", false)) {
            getIntent().removeExtra("fromRta");
            startActivity(new Intent(this, com.rta.stereo.RtaActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NO_USER_ACTION));
            return;
        }
        if (!AppPrefs.on(this, "mini_player")) { player.pause(); finishQuiet(); return; }
        if (!portraitReady() && miniRetry < 10) { miniRetry++; h.postDelayed(this::minimizeNow, 120); return; }
        miniRetry = 0;
        computeGeo();
        animateP(0f, 1f, 240, this::finishQuiet);
    }

    private void finishQuiet() {
        // dibuka dari PiP/notifikasi tanpa halaman lain di task: buka aplikasinya dulu, agar Back tidak ke launcher
        if (isTaskRoot()) startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
        finish();
        overridePendingTransition(0, 0);
    }

    /** Dari PiP / notifikasi: selalu tampilan pemutar biasa (potret), tidak pernah layar penuh. */
    private void forcePortrait() {
        if (fs) { setFs(false); return; }
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        h.postDelayed(() -> { if (!fs) setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED); }, 1500);
    }

    // ================= muat & putar =================
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); if (deferAttach) takeOverNow(); setIntent(i); forcePortrait(); wantQueue = true; wantComments = false; handle(i); }

    private void open(String url) {
        Intent i = new Intent(this, PlayerActivity.class).setData(Uri.parse(url));
        setIntent(i); handle(i);
    }

    private void handle(Intent in) {
        stack.setTranslationY(0); stack.setAlpha(1f);
        if (in.getBooleanExtra("keep", false)) { title.setText(PlayerHolder.title); ctl.setLoading(false); return; }
        final String pid = in.getStringExtra("pid");
        if (pid != null) {
            final String ptitle = in.getStringExtra("ptitle"), pstart = in.getStringExtra("pstart");
            title.setText("Loading…"); ctl.setLoading(true);
            new Thread(() -> {
                try {
                    Object[] q = Auth.playlistQueue(this, pid, pstart);
                    @SuppressWarnings("unchecked") final List<Video> vs = (List<Video>) q[0];
                    final int st = (Integer) q[1];
                    if (vs.isEmpty()) throw new Exception("Empty playlist");
                    runOnUiThread(() -> {
                        PlayerHolder.queue = vs; PlayerHolder.qIndex = Math.min(st, vs.size() - 1);
                        PlayerHolder.queueTitle = ptitle == null ? "Playlist" : ptitle;
                        wantQueue = true; refreshQueue(); open(vs.get(PlayerHolder.qIndex).url());
                    });
                } catch (Throwable e) { runOnUiThread(() -> { ctl.setLoading(false); title.setText("Failed to load: " + e); }); }
            }).start();
            return;
        }
        if (in.getStringExtra("file") != null) { Toast.makeText(this, "Offline playback is not available in WebView mode", Toast.LENGTH_LONG).show(); finish(); return; }
        String url = null;
        if (in.getData() != null) url = in.getData().toString();
        else {
            String t = in.getStringExtra(Intent.EXTRA_TEXT);
            if (t != null) { Matcher m = Pattern.compile("https?://\\S+").matcher(t); if (m.find()) url = m.group(); }
        }
        if (url == null) { finish(); return; }
        final String u = url;
        if (u.equals(PlayerHolder.url) && PlayerHolder.info != null) { bind(PlayerHolder.info, false); return; }
        final int g = ++gen;
        title.setText("Loading…");
        ctl.setLoading(true);
        // Halaman video langsung dimuat bersamaan dengan info (satu putaran loading, bukan dua berurutan)
        final String vid0 = Streams.vid(u);
        final boolean pre = !(vid0.equals(player.videoId()) && Web.isLoaded(vid0));
        if (pre) {
            String th = in.getStringExtra("thumb");
            showPh(th != null && !th.isEmpty() ? th : "https://i.ytimg.com/vi/" + vid0 + "/hqdefault.jpg");
            PlayerHolder.url = u; PlayerHolder.info = null;
            Web.HostView sb = VideoPool.take(vid0);   // video siaga (sudah dimuat & buffer): langsung dipakai tanpa memuat lagi
            if (sb != null) {
                Web.adopt(sb, vid0);
                if (!deferAttach) Web.attach(pv);
                player.adopted(vid0, Streams.quality(this), curSpeed);
            } else player.load(vid0, 0, Streams.quality(this), curSpeed);
            startSvc();
        }
        new Thread(() -> {
            try {
                final Info si = Streams.info(this, u);
                runOnUiThread(() -> { if (g != gen) return; PlayerHolder.url = u; PlayerHolder.info = si; bind(si, false); });
            } catch (Throwable e) {
                runOnUiThread(() -> { ctl.setLoading(false);
                    title.setText("Failed to load: " + e); });
            }
        }).start();
    }

    private void startSvc() {
        if (!AppPrefs.on(this, "bg_play")) return;
        Intent s = new Intent(this, PlaybackService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(s); else startService(s);
    }

    private void bind(Info si, boolean start) {
        info = si;
        // status suka & berlangganan diambil dari akun (bukan selalu "belum"); perubahan lokal terbaru menang atas data cache
        String ls = Auth.likeLocal(si.id);
        if (ls == null) ls = si.likeStatus;
        liked = "LIKE".equals(ls); disliked = "DISLIKE".equals(ls);
        likeCount = si.likes;
        subscribed = si.subscribed;
        updRate(); setSubStyle();
        title.setText(si.name);
        chName.setText(si.uploader);
        chSubs.setText(si.subs);
        if (si.avatar != null && !si.avatar.isEmpty()) Glide.with(this).load(si.avatar).transform(new CircleCrop()).into(chAvatar);
        showLikeCount();
        stats.setText(si.stats);
        desc.setText(si.desc);
        PlayerHolder.title = si.name; PlayerHolder.channel = si.uploader; PlayerHolder.thumb = si.thumb;
        PlayerHolder.markPlayed(si.id);
        Cards.blurAccent(this, si.thumb, ambient);   // aksen awal dari video ini (frame live menyusul)
        Cards.blur(this, si.thumb, ambStrip);
        Ambient.top = si.thumb; Ambient.bot = si.thumb;   // halaman lain (Search, Channel, dll) ikut latar video
        related.clear(); related.addAll(si.related);
        adapter.notifyDataSetChanged();
        PlayerHolder.related = new ArrayList<>(related);
        lv.setSelection(0);
        comments.clear(); cAdapter.notifyDataSetChanged();
        cCount.setText("Comments"); cPreview.setText("Tap to view comments");
        showComments(false);
        refreshQueue();
        loadComments();
        Store.addFront(this, "history", new Video(si.id, si.name, si.uploader, si.thumb, si.stats, ""), 100);
        if (start) { play(0); startSvc(); } else ctl.setLoading(false);
        updQualityLabel();
    }

    private void play(long pos) {
        player.load(Streams.vid(PlayerHolder.url), pos, Streams.quality(this), curSpeed);
        ctl.setLoading(false);
    }

    private void updQualityLabel() {
        String q = Store.quality(this);
        ctl.setQualityLabel(q.equals("auto") ? "Auto" : q + "p");
        ctl.setSpeedLabel(curSpeed == 1f ? "1x" : curSpeed + "x");
    }

    // ================= menu =================
    private void pickQuality(View anchor) {
        final List<String> vals = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        vals.add("auto"); labels.add("Auto (recommended)");
        TreeSet<Integer> hs = new TreeSet<>(Collections.reverseOrder());
        hs.addAll(player.heights());
        for (int hh : hs) { vals.add(String.valueOf(hh)); labels.add(hh + "p"); }
        int sel = Math.max(0, vals.indexOf(Store.quality(this)));
        GlassMenu.show(this, anchor, labels.toArray(new String[0]), sel, i -> {
            Store.setQuality(this, vals.get(i)); updQualityLabel(); player.setQuality(Streams.quality(this));
        });
    }

    private void pickSpeed(View anchor) {
        final float[] v = {0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f};
        String[] l = new String[v.length];
        int sel = 3;
        for (int i = 0; i < v.length; i++) { l[i] = v[i] == 1f ? "Normal" : v[i] + "x"; if (v[i] == curSpeed) sel = i; }
        GlassMenu.show(this, anchor, l, sel, i -> {
            curSpeed = v[i]; player.setPlaybackParameters(new PlaybackParameters(curSpeed)); updQualityLabel();
        });
    }

    private void share() {
        if (PlayerHolder.url.isEmpty()) return;
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, PlayerHolder.title + "\n" + PlayerHolder.url), "Share"));
    }

    private void nextVideo() {
        List<Video> q = PlayerHolder.queue;
        if (q != null && PlayerHolder.qIndex + 1 < q.size()) { PlayerHolder.qIndex++; open(q.get(PlayerHolder.qIndex).url()); }
        else if (PlayerHolder.firstFresh(related) != null) { Video r = PlayerHolder.firstFresh(related); PlayerHolder.queue = null; PlayerHolder.queueTitle = null; open(r.url()); }
        else hud("No next video");
    }

    private void prevVideo() {
        List<Video> q = PlayerHolder.queue;
        if (player.getCurrentPosition() > 3000 || q == null || PlayerHolder.qIndex <= 0) { player.seekTo(0); return; }
        PlayerHolder.qIndex--; open(q.get(PlayerHolder.qIndex).url());
    }

    private void startMix() {
        if (PlayerHolder.url.isEmpty()) return;
        String id = PlayerHolder.url.replaceAll(".*v=", "");
        ListActivity.start(this, "Mix – " + PlayerHolder.title, "playlist", "RD" + id);
    }

    // ================= suka / berlangganan =================
    private void updRate() {
        likeP.getBackground().setAlpha(255);
        likeP.setAlpha(liked ? 1f : 0.8f); disP.setAlpha(disliked ? 1f : 0.8f);
        likeP.setTextColor(liked ? 0xFF7FD6FF : 0xFFFFFFFF); disP.setTextColor(disliked ? 0xFF7FD6FF : 0xFFFFFFFF);
    }

    private long likeCount = -1;

    private void showLikeCount() { likeP.setText(likeCount >= 0 ? Cards.count(likeCount) : "Like"); }

    private void rate(boolean like) {
        if (!Auth.loggedIn(this)) { Toast.makeText(this, "Log in via the You tab", Toast.LENGTH_SHORT).show(); return; }
        if (PlayerHolder.url.isEmpty()) return;
        final String id = Streams.vid(PlayerHolder.url);
        final boolean pl = liked, pd = disliked; final long pc = likeCount;
        if (like) { liked = !liked; disliked = false; }
        else { disliked = !disliked; liked = false; }
        // jumlah suka ikut berubah seketika (optimistis)
        if (likeCount >= 0) likeCount = Math.max(0, pc + (liked ? 1 : 0) - (pl ? 1 : 0));
        final String st = liked ? "LIKE" : disliked ? "DISLIKE" : "INDIFFERENT";
        updRate(); showLikeCount();
        if (info != null) { info.likeStatus = st; info.likes = likeCount; }   // cache info ikut benar saat video dibuka lagi
        Auth.rate(this, id, st, (ok, err) -> {
            if (ok || isDestroyed()) return;
            if (!id.equals(Streams.vid(PlayerHolder.url))) return;
            liked = pl; disliked = pd; likeCount = pc;   // gagal: kembalikan seperti di akun
            if (info != null) { info.likeStatus = pl ? "LIKE" : pd ? "DISLIKE" : "INDIFFERENT"; info.likes = pc; }
            updRate(); showLikeCount();
            Toast.makeText(this, "Failed: " + err, Toast.LENGTH_SHORT).show();
        });
    }

    private String channelId() { return info == null ? null : info.channelId; }

    private void setSubStyle() {
        GradientDrawable2.apply(subBtn, subscribed, d);
        subBtn.setText(subscribed ? "Subscribed ✓" : "Subscribe");
    }

    private void toggleSub() {
        String cid = channelId();
        if (cid == null) return;
        if (!Auth.loggedIn(this)) { Toast.makeText(this, "Log in via the You tab", Toast.LENGTH_SHORT).show(); return; }
        final boolean target = !subscribed;
        subscribed = target; setSubStyle();
        if (info != null) info.subscribed = target;
        final String c = cid;
        new Thread(() -> {
            try { Auth.raw(this, target ? "subscription/subscribe" : "subscription/unsubscribe",
                    new JSONObject().put("channelIds", new org.json.JSONArray().put(c)), true); }
            catch (Throwable e) { runOnUiThread(() -> { subscribed = !target; if (info != null) info.subscribed = !target; setSubStyle(); Toast.makeText(this, "Failed: " + e.getMessage(), Toast.LENGTH_SHORT).show(); }); }
        }).start();
    }

    private void openChannel() {
        String cid = channelId();
        if (cid == null) { Toast.makeText(this, "Channel unavailable", Toast.LENGTH_SHORT).show(); return; }
        startActivity(new Intent(this, ChannelActivity.class).putExtra("id", cid)
                .putExtra("name", info.uploader).putExtra("avatar", info.avatar)
                .addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION));   // bukan "keluar aplikasi": jangan masuk PiP, tampil sebagai mini player
    }

    // ================= komentar =================
    private void showComments(boolean on) { wantComments = on; updatePanes(); }

    private void updatePanes() {
        boolean hasQ = PlayerHolder.queue != null && PlayerHolder.queueTitle != null;
        boolean c = wantComments && !fs && !inPip;
        boolean q = hasQ && wantQueue && !wantComments && !fs && !inPip;
        boolean l = !fs && !inPip && !c && !q;
        commentsPane.setVisibility(c ? View.VISIBLE : View.GONE);
        queuePane.setVisibility(q ? View.VISIBLE : View.GONE);
        lvBox.setVisibility(l ? View.VISIBLE : View.GONE);
    }

    private void refreshQueue() {
        List<Video> q = PlayerHolder.queue;
        if (q != null && PlayerHolder.queueTitle != null) {
            qTitle.setText(PlayerHolder.queueTitle);
            qSub.setText(PlayerHolder.queueTitle.startsWith("Mix") ? "Mixes are playlists YouTube makes for you" : q.size() + " videos");
            qAdapter.notifyDataSetChanged();
            qList.setSelection(Math.max(0, PlayerHolder.qIndex - 1));
        }
        updatePanes();
    }

    private void shuffleQueue() {
        List<Video> q = PlayerHolder.queue;
        if (q == null || q.size() < 2) return;
        q = new ArrayList<>(q);
        Video cur = q.remove(Math.max(0, Math.min(PlayerHolder.qIndex, q.size() - 1)));
        Collections.shuffle(q);
        q.add(0, cur);
        PlayerHolder.queue = q; PlayerHolder.qIndex = 0;
        refreshQueue(); hud("Shuffled");
    }

    private void loadComments() {
        final int g = gen;
        final String vid = Streams.vid(PlayerHolder.url);
        new Thread(() -> {
            try {
                final List<String[]> rows = Auth.comments(this, vid);
                runOnUiThread(() -> {
                    if (g != gen) return;
                    comments.clear(); comments.addAll(rows); cAdapter.notifyDataSetChanged();
                    cCount.setText("Comments  " + rows.size() + (rows.size() >= 20 ? "+" : ""));
                    cPreview.setText(rows.isEmpty() ? "No comments yet" : rows.get(0)[0] + ": " + rows.get(0)[2]);
                });
            } catch (Throwable e) {
                runOnUiThread(() -> { if (g == gen) cPreview.setText("Comments unavailable"); });
            }
        }).start();
    }

    // ================= layar penuh / rotasi / PiP =================
    private void setFs(boolean on) {
        if (fs == on) return;
        fs = on;
        ctl.setFullscreen(on);
        if (on) setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            h.postDelayed(() -> { if (!fs) setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED); }, 1500);
        }
        updatePanes();
        box.setLayoutParams(new LinearLayout.LayoutParams(-1, on ? -1 : playerH));
        getWindow().getDecorView().setSystemUiVisibility(on
                ? View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                : LAYOUT_FLAGS);
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (!inPip) setFs(c.orientation == Configuration.ORIENTATION_LANDSCAPE);
    }

    @Override public void onBackPressed() {
        if (fs) setFs(false);
        else if (commentsPane.getVisibility() == View.VISIBLE) showComments(false);
        else if (queuePane.getVisibility() == View.VISIBLE) { wantQueue = false; updatePanes(); }
        else minimizeNow();   // seperti YouTube: Back = jadi mini player
    }

    @Override protected void onUserLeaveHint() {
        if (Build.VERSION.SDK_INT >= 26 && player != null && player.isPlaying() && AppPrefs.on(this, "pip"))
            enterPictureInPictureMode(new PictureInPictureParams.Builder().setAspectRatio(new Rational(16, 9)).build());
        else if (player != null && !AppPrefs.on(this, "bg_play")) player.pause();
    }

    @Override public void onPictureInPictureModeChanged(boolean in, Configuration c) {
        super.onPictureInPictureModeChanged(in, c);
        inPip = in;
        if (!in) forcePortrait();
        ctl.setVisibility(in ? View.GONE : View.VISIBLE);
        updatePanes();
    }

    @Override protected void onPause() {
        if (Web.frameCb == frameCb) Web.frameCb = null;   // berhenti mengambil frame saat halaman pemutar tidak tampil
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        Web.frameCb = frameCb;
        if (!deferAttach) Web.attach(pv);   // pasang ulang WebView pemutar (pulang dari mini player / layar lain)
    }

    @Override protected void onDestroy() {
        PlayerHolder.handler = null; PlayerHolder.autoHandler = null;   // autoplay beralih ke jalur tanpa layar
        if (Web.frameCb == frameCb) Web.frameCb = null;
        h.removeCallbacks(pageTick);
        player.removeListener(ended);
        if (pv.getChildCount() > 0) pv.removeAllViews();   // WebView tetap hidup (diparkir MainActivity) untuk latar/mini player
        super.onDestroy();   // pemutar tetap jalan di latar / mini player
    }
}

/** Gaya tombol berlangganan. */
final class GradientDrawable2 {
    private GradientDrawable2() { }
    static void apply(TextView t, boolean on, float d) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(40 * d);
        g.setColor(on ? 0x55FFFFFF : 0xFFFFFFFF);
        t.setBackground(g);
        t.setTextColor(on ? 0xFFFFFFFF : 0xFF050505);
    }
}
