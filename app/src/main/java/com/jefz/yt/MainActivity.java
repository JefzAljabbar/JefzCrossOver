package com.jefz.yt;

import android.view.ViewGroup;
import android.app.Activity;
import java.util.ArrayList;
import java.util.List;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;

import androidx.media3.common.Player;
import androidx.media3.ui.PlayerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

public class MainActivity extends Activity {
    private static final String[] CHIPS = {"All", "Music", "Mix", "Gaming", "News", "Live", "Podcasts", "Comedy", "Sports", "Learning"};
    private static final int[] TAB_ICONS = {R.drawable.ic_home, R.drawable.ic_shorts, R.drawable.ic_you, R.drawable.ic_subs, R.drawable.ic_eq};
    private static final int[] ORDER = {1, 4, 0, 2, 3};   // urutan visual: Shorts, J'EQ, Home, You, Subscriptions
    private static final String[] TAB_NAMES = {"Home", "Shorts", "You", "Subscriptions", "J'EQ"};

    private FeedList home, subs;
    private SwipeRefreshLayout sr;
    private ScrollView you;
    private LinearLayout needLogin, header, nav, mini, youBox;
    private FrameLayout stack;
    private HorizontalScrollView chipScroll, chScroll;
    private FrameLayout subsPage, subsBar, expand;
    private LinearLayout chList;
    private ImageView subsAll, bgSubs;
    private FrameLayout shortsPeek;
    private View expDim;
    private FrameLayout expPv;
    private boolean expOn;
    private float expMx, expMy, expMw;
    private int swipeNb = -1;
    private final Blur.Src subsSrc = new Blur.Src();
    private final Blur.Src chipSrc = new Blur.Src(), navSrc = new Blur.Src(), searchSrc = new Blur.Src();
    private ImageView searchBtn;
    private ImageView bgHeader, bgNav, bgMini;
    private View waterBg;   // latar air di belakang semua halaman (dari Net.wrap)
    private boolean blurPending;
    private final Runnable refresher = new Runnable() {
        @Override public void run() { scheduleBlur(); stack.postDelayed(this, 700); }
    };
    private float swX, swY;
    private boolean swipeOk;
    private ImageView amb1, amb2, miniPlay;
    private LiveAmbient homeLive;   // latar Home dari isi video yang sedang diputar
    private boolean ambVid;
    private final Web.FrameCb homeFrameCb = px -> {
        if (homeLive == null || !Ambient.video()) return;
        homeLive.setFrame(px);
        Ambient.accentFromPx(px);
        blurFor(260);
    };
    private FrameLayout miniPv;
    private TextView miniTitle;
    private final TextView[] chipViews = new TextView[CHIPS.length];
    private final LinearLayout[] tabs = new LinearLayout[5];
    private EqPanel eqPage;
    private float d;
    private int statusH, navInset, tab = 0, chip = 0, lastFirst, lastTop;
    private boolean navShown = true, wasLoggedIn, subsLoaded, resumed;
    private String ambTop = "", ambBot = "";

    private final Player.Listener miniListener = new Player.Listener() {
        @Override public void onIsPlayingChanged(boolean b) { refreshMini(); }
        @Override public void onPlaybackStateChanged(int s) { refreshMini(); }
    };

    private int dp(int v) { return Math.round(v * d); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Net.init();
        d = getResources().getDisplayMetrics().density;
        final boolean showSplash = b == null;
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);

        stack = new FrameLayout(this);
        amb1 = new ImageView(this); amb2 = new ImageView(this);
        amb2.setAlpha(0.5f);
        stack.addView(amb1, new FrameLayout.LayoutParams(-1, -1));
        stack.addView(amb2, new FrameLayout.LayoutParams(-1, -1));
        homeLive = new LiveAmbient(this);
        homeLive.setAlpha(0.85f);
        homeLive.setVisibility(View.GONE);
        stack.addView(homeLive, new FrameLayout.LayoutParams(-1, -1));

        // ---- daftar: beranda & langganan ----
        home = new FeedList(this, d);
        home.skipShorts = true;
        home.hook = scrollHook(true);
        sr = home.sr;
        stack.addView(sr, new FrameLayout.LayoutParams(-1, -1));
        subs = new FeedList(this, d);
        subs.hook = scrollHook(false);
        subsPage = new FrameLayout(this);
        subsPage.setVisibility(View.GONE);
        subsPage.addView(subs.sr, new FrameLayout.LayoutParams(-1, -1));
        buildSubsBar();
        stack.addView(subsPage, new FrameLayout.LayoutParams(-1, -1));

        needLogin = new LinearLayout(this);
        needLogin.setOrientation(LinearLayout.VERTICAL);
        needLogin.setGravity(Gravity.CENTER);
        TextView nl = new TextView(this);
        nl.setText("Log in to see your subscriptions"); nl.setTextColor(JTheme.text()); nl.setTextSize(16);
        needLogin.addView(nl);
        needLogin.addView(chipBtn("Sign in with Google", v -> startActivity(new Intent(this, LoginActivity.class))));
        needLogin.setVisibility(View.GONE);
        stack.addView(needLogin, new FrameLayout.LayoutParams(-1, -1));

        you = new ScrollView(this);
        you.setClipToPadding(false);
        youBox = new LinearLayout(this);
        youBox.setOrientation(LinearLayout.VERTICAL);
        you.addView(youBox);
        you.setVisibility(View.GONE);
        stack.addView(you, new FrameLayout.LayoutParams(-1, -1));

        eqPage = new EqPanel(this);
        eqPage.setVisibility(View.GONE);
        stack.addView(eqPage, new FrameLayout.LayoutParams(-1, -1));

        stack.addView(home.pb, home.pbParams(d));

        subs.rows = true;
        subs.lv.setDividerHeight(dp(4));
        bgHeader = bgView(); stack.addView(bgHeader, new FrameLayout.LayoutParams(-1, dp(120), Gravity.TOP));
        bgHeader.clearColorFilter();
        buildHeader();
        bgMini = bgView(); stack.addView(bgMini, new FrameLayout.LayoutParams(-1, dp(66), Gravity.BOTTOM));
        bgMini.setVisibility(View.GONE);
        bgMini.setClipToOutline(true);
        bgMini.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), 16 * d); }
        });
        buildMini();
        bgNav = bgView(); stack.addView(bgNav, new FrameLayout.LayoutParams(-1, dp(58), Gravity.BOTTOM));
        bgNav.setVisibility(View.GONE);
        buildNav();

        buildExpand();
        buildPeek();
        View wrapped = Net.wrap(this, stack);
        waterBg = ((android.view.ViewGroup) wrapped).getChildAt(0);
        setContentView(wrapped);
        if (showSplash) Splash.show(this);
        getWindow().getDecorView().setOnApplyWindowInsetsListener((v, ins) -> {
            statusH = ins.getSystemWindowInsetTop(); navInset = ins.getSystemWindowInsetBottom();
            layoutBars();
            return ins;
        });
        getWindow().getDecorView().requestApplyInsets();
        wasLoggedIn = Auth.loggedIn(this);
        loadHome();
        prefetchAll();
        ShortsPool.parkRoot = stack;
        ShortsPool.warm(this);   // daftar + beberapa video Shorts siaga sejak aplikasi dibuka
    }

    // ---------------- header ----------------
    /** Latar blur untuk bar (diisi oleh Blur.render). */
    private ImageView bgView() {
        ImageView v = new ImageView(this);
        v.setScaleType(ImageView.ScaleType.FIT_XY);
        v.setColorFilter(0xA6000000, android.graphics.PorterDuff.Mode.SRC_OVER);
        return v;
    }

    private void buildHeader() {
        header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackground(null);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), 0, dp(12), 0);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_logo);
        logo.setColorFilter(new android.graphics.ColorMatrixColorFilter(new android.graphics.ColorMatrix()));   // warna asli (tidak diwarnai tema terang)
        row.addView(logo, new LinearLayout.LayoutParams(dp(34), dp(34)));
        TextView name = new TextView(this);
        name.setText("JefzYT"); name.setTextColor(JTheme.text()); name.setTextSize(21);
        Fonts.bold(name);
        name.setPadding(dp(6), 0, 0, 0);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        ImageView sIcon = new ImageView(this);
        sIcon.setImageResource(R.drawable.ic_search);
        sIcon.setPadding(dp(10), dp(10), dp(10), dp(10));
        searchBtn = sIcon; sIcon.setBackground(new Blur.Glass(sIcon, searchSrc, 26 * d, 0x88000000, 0x66FFFFFF, d));
        sIcon.setOnClickListener(v -> openSearch());
        row.addView(sIcon, new LinearLayout.LayoutParams(dp(46), dp(46)));
        header.addView(row, new LinearLayout.LayoutParams(-1, dp(54)));

        chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout cr = new LinearLayout(this);
        cr.setPadding(dp(12), dp(2), dp(12), dp(8));
        for (int i = 0; i < CHIPS.length; i++) {
            final int idx = i;
            TextView t = new TextView(this);
            t.setText(CHIPS[i]); t.setTextSize(13);
            t.setPadding(dp(14), dp(7), dp(14), dp(7));
            t.setOnClickListener(v -> selectChip(idx));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(8);
            cr.addView(t, lp);
            chipViews[i] = t;
        }
        chipScroll.addView(cr);
        chipScroll.setOnScrollChangeListener((v, sx, sy, ox, oy) -> {   // geser chip ke samping: gambar ulang blur tiap bubble sesuai posisi barunya
            for (TextView c : chipViews) if (c != null) c.invalidate();
            scheduleBlur();
        });
        header.addView(chipScroll, new LinearLayout.LayoutParams(-1, dp(46)));
        stack.addView(header, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        header.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, or, ob) -> {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) bgHeader.getLayoutParams();
            if (lp.height != bt - t) { lp.height = bt - t; bgHeader.setLayoutParams(lp); }
            bgHeader.setPivotY(0);
        });
        styleChips();
    }

    private void styleChips() {
        for (int i = 0; i < chipViews.length; i++) {
            if (i == chip) {
                GradientDrawable g = new GradientDrawable();
                g.setColor(JTheme.accent()); g.setCornerRadius(30 * d);
                chipViews[i].setBackground(g); chipViews[i].setTextColor(JTheme.onAccent());
            } else {
                chipViews[i].setBackground(new Blur.Glass(chipViews[i], chipSrc, 30 * d, 0x88000000, 0x66FFFFFF, d)); chipViews[i].setTextColor(JTheme.text());
            }
        }
    }

    private void selectChip(int i) {
        chip = i; styleChips();
        selectTab(0);
        loadHome();
    }

    private void buildSubsBar() {
        subsBar = new FrameLayout(this);
        bgSubs = bgView();   // blur memudar yang mentok sampai atas layar (di bawah status bar), seperti beranda
        bgSubs.clearColorFilter();
        subsPage.addView(bgSubs, new FrameLayout.LayoutParams(-1, dp(100), Gravity.TOP));
        chScroll = new HorizontalScrollView(this);
        chScroll.setHorizontalScrollBarEnabled(false);
        chList = new LinearLayout(this);
        chList.setPadding(dp(10), dp(4), dp(58), dp(4));
        chScroll.addView(chList);
        chScroll.setOnScrollChangeListener((v, sx, sy, ox, oy) -> { subsAll.invalidate(); scheduleBlur(); });
        subsBar.addView(chScroll, new FrameLayout.LayoutParams(-1, dp(92), Gravity.TOP));
        subsAll = new ImageView(this);   // tombol di tepi kanan: semua channel (vertikal)
        subsAll.setImageResource(R.drawable.ic_playlist);
        subsAll.setPadding(dp(10), dp(10), dp(10), dp(10));
        subsAll.setBackground(new Blur.Glass(subsAll, subsSrc, 22 * d, 0x99000000, 0x66FFFFFF, d));
        subsAll.setOnClickListener(v -> ListActivity.start(this, "All subscriptions", "browse", "FEchannels"));
        FrameLayout.LayoutParams ap = new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.END | Gravity.TOP);
        ap.rightMargin = dp(8); ap.topMargin = dp(24);
        subsBar.addView(subsAll, ap);
        subsPage.addView(subsBar, new FrameLayout.LayoutParams(-1, dp(92), Gravity.TOP));
    }

    private View channelItem(final Video v) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView iv = new ImageView(this);
        c.addView(iv, new LinearLayout.LayoutParams(dp(56), dp(56)));
        if (!v.art().isEmpty()) com.bumptech.glide.Glide.with(this).load(v.art())
                .transform(new com.bumptech.glide.load.resource.bitmap.CircleCrop()).into(iv);
        TextView t = new TextView(this);
        t.setText(v.title); t.setTextColor(JTheme.text()); t.setTextSize(11); t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END); t.setGravity(Gravity.CENTER);
        c.addView(t, new LinearLayout.LayoutParams(dp(64), -2));
        c.setOnClickListener(x -> startActivity(new Intent(this, ChannelActivity.class)
                .putExtra("id", v.id).putExtra("name", v.title).putExtra("avatar", v.thumb)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(68), -2);
        lp.rightMargin = dp(4);
        c.setLayoutParams(lp);
        return c;
    }

    private void fillChannels(Auth.Page p) {
        chList.removeAllViews();
        for (Video v : p.items) if (v.type.equals("c")) chList.addView(channelItem(v));
    }

    private void loadChannelsBar() {
        Auth.Page cp = Cache.get(this, "browse:FEchannels");
        if (cp != null) fillChannels(cp);
        new Thread(() -> {
            try {
                final Auth.Page p = Auth.browse(this, "FEchannels");
                Cache.put(this, "browse:FEchannels", p);
                runOnUiThread(() -> fillChannels(p));
            } catch (Throwable ignored) { }
        }).start();
    }

    private void loadHome() {
        ambTop = ""; ambBot = "";
        String c = CHIPS[chip];
        if (chip == 0) home.load(Auth.loggedIn(this) ? homeLoader() : FeedList.search(this, "trending", null), "home4:" + Auth.loggedIn(this));
        else if (c.equals("Mix")) home.load(FeedList.search(this, "mix", "EgIQAw=="));
        else if (c.equals("Live")) home.load(FeedList.search(this, "live", "EgJAAQ=="));
        else home.load(FeedList.search(this, c.toLowerCase(), null));
    }

    private String homeEp = "browse";

    /** Beranda akun Google. Baru login: cookie bisa belum siap sehingga browse kosong, jadi coba lagi, lalu cadangan pencarian. */
    private FeedList.Loader homeLoader() {
        return tk -> {
            if (tk != null) return Auth.pageHome(this, homeEp, new org.json.JSONObject().put("continuation", tk));
            homeEp = "browse";
            Auth.Page p = null;
            Throwable last = null;
            try { Auth.Page hp = Auth.homeFromPage(this); if (!hp.items.isEmpty()) return hp; } catch (Throwable e) { last = e; }   // persis isi beranda akun di WebView
            for (int i = 0; i < 5; i++) {
                try { p = Auth.pageHome(this, "browse", new org.json.JSONObject().put("browseId", "FEwhat_to_watch")); last = null; } catch (Throwable e) { p = null; last = e; }
                if (p != null && !p.items.isEmpty()) return p;
                try { Thread.sleep(1200); } catch (InterruptedException ignored) { }
            }
            // rekomendasi WAJIB dari akun: tidak ada cadangan 'trending' yang bukan milik akun
            throw new java.io.IOException(last != null ? String.valueOf(last.getMessage()) : "Beranda akun belum termuat, tarik untuk muat ulang");
        };
    }

    // ---------------- mini player ----------------
    private void buildMini() {
        mini = new LinearLayout(this);
        mini.setGravity(Gravity.CENTER_VERTICAL);
        mini.setBackground(Net.paneAccent(16, d));
        mini.setPadding(dp(6), dp(6), dp(6), dp(6));
        mini.setVisibility(View.GONE);
        miniPv = new FrameLayout(this);   // WebView pemutar dipasang di sini: mini menampilkan video
        miniPv.setBackgroundColor(0xFF000000);
        mini.addView(miniPv, new LinearLayout.LayoutParams(dp(96), dp(54)));
        miniTitle = new TextView(this);
        miniTitle.setTextColor(JTheme.text()); miniTitle.setTextSize(13); miniTitle.setMaxLines(2);
        miniTitle.setPadding(dp(10), 0, dp(6), 0);
        mini.addView(miniTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        miniPlay = new ImageView(this);
        miniPlay.setImageResource(R.drawable.ic_pause);
        miniPlay.setPadding(dp(10), dp(10), dp(10), dp(10));
        miniPlay.setOnClickListener(v -> {
            if (PlayerHolder.player != null) PlayerHolder.player.setPlayWhenReady(!PlayerHolder.player.getPlayWhenReady());
        });
        mini.addView(miniPlay, new LinearLayout.LayoutParams(dp(44), dp(44)));
        ImageView close = new ImageView(this);
        close.setImageResource(R.drawable.ic_close);
        close.setPadding(dp(10), dp(10), dp(10), dp(10));
        close.setOnClickListener(v -> {
            if (PlayerHolder.player != null) { PlayerHolder.player.stop(); }
            PlayerHolder.url = "";
            stopService(new Intent(this, PlaybackService.class));
            refreshMini();
        });
        mini.addView(close, new LinearLayout.LayoutParams(dp(44), dp(44)));
        mini.setOnClickListener(v -> expandFromMini());   // ketuk = animasi yang SAMA dengan tarik (halus), bukan buka layar mendadak
        mini.setOnTouchListener(new View.OnTouchListener() {   // video mini membesar mengikuti jari sampai penuh
            float y0, p; boolean drag;
            public boolean onTouch(View v, android.view.MotionEvent e) {
                switch (e.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN: y0 = e.getRawY(); drag = false; return false;
                    case android.view.MotionEvent.ACTION_MOVE: {
                        float dy = y0 - e.getRawY();
                        if (!drag && dy > dp(8)) { drag = true; startExpand(); }
                        if (drag) { p = Math.max(0f, Math.min(1f, dy / expTravel())); applyExpand(p); }
                        return drag;
                    }
                    case android.view.MotionEvent.ACTION_UP: case android.view.MotionEvent.ACTION_CANCEL: {
                        if (!drag) return false;
                        drag = false;
                        boolean open = e.getActionMasked() == android.view.MotionEvent.ACTION_UP && p > 0.35f;
                        animateExpand(p, open ? 1f : 0f, open);
                        return true;
                    }
                }
                return false;
            }
        });
        mini.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, or, ob) -> {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) bgMini.getLayoutParams();
            if (lp.height != bt - t) { lp.height = bt - t; bgMini.setLayoutParams(lp); }
        });
        stack.addView(mini, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
    }

    private void openShorts() { openShorts(false); }

    private void openShorts(boolean fromRight) {
        ShortsActivity.onLeave = t -> selectTab(t, false);   // tab di belakang berganti selagi Shorts meluncur keluar
        startActivityForResult(new Intent(this, ShortsActivity.class).putExtra("fromRight", fromRight), 7);
        overridePendingTransition(0, 0);   // gerakan masuk dikerjakan ShortsActivity sendiri
    }

    // ---- mini -> pemutar: video di mini membesar mengikuti jari (lalu pemutar dibuka tanpa animasi lagi) ----
    private void buildExpand() {
        expand = new FrameLayout(this);
        expand.setVisibility(View.GONE);
        expDim = new View(this);
        expDim.setBackgroundColor(JTheme.bg());
        expand.addView(expDim, new FrameLayout.LayoutParams(-1, -1));
        expPv = new FrameLayout(this);
        expPv.setBackgroundColor(0xFF000000);
        expand.addView(expPv, new FrameLayout.LayoutParams(-2, -2));
        stack.addView(expand, new FrameLayout.LayoutParams(-1, -1));
    }

    private float expTravel() { return Math.max(1f, expMy - statusH); }

    private void startExpand() {
        int[] mp = new int[2];
        miniPv.getLocationOnScreen(mp);
        expMx = mp[0]; expMy = mp[1]; expMw = Math.max(1, miniPv.getWidth());
        int w = stack.getWidth();
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) expPv.getLayoutParams();
        lp.width = w; lp.height = w * 9 / 16; expPv.setLayoutParams(lp);
        expPv.setPivotX(0f); expPv.setPivotY(0f);
        expand.setVisibility(View.VISIBLE); expOn = true;
        Web.attach(expPv);
        mini.setVisibility(View.INVISIBLE); bgMini.setVisibility(View.INVISIBLE);
        applyExpand(0f);
    }

    private void applyExpand(float p) {
        float w = stack.getWidth(), s0 = expMw / w, s = s0 + p * (1f - s0);
        expPv.setScaleX(s); expPv.setScaleY(s);
        expPv.setTranslationX(expMx * (1f - p)); expPv.setTranslationY(expMy + p * (statusH - expMy));
        expDim.setAlpha(p);
    }

    /** Ketuk mini player: video membesar ke pemutar dengan jalur yang sama seperti ditarik (PlayerActivity dibangun tanpa WebView, dipindah sekali di akhir). */
    private void expandFromMini() {
        if (expOn) return;
        if (PlayerHolder.player == null || !PlayerHolder.active()) { openPlayer(); return; }
        startExpand();
        animateExpand(0f, 1f, true, 260, Motion.EASE);
    }

    private void animateExpand(float from, float to, final boolean open) {
        animateExpand(from, to, open, open ? 220 : 200, Motion.EASE);
    }

    private void animateExpand(float from, float to, final boolean open, long dur, android.view.animation.Interpolator ip) {
        android.animation.ValueAnimator an = android.animation.ValueAnimator.ofFloat(from, to);
        an.setDuration(dur);
        an.setInterpolator(ip);
        an.addUpdateListener(x -> applyExpand((float) x.getAnimatedValue()));
        if (open) {   // PlayerActivity dibangun SELAGI animasi jalan, tanpa WebView: video tetap diputar di sini (tidak tersendat oleh pembuatan layar)
            PlayerHolder.released = false; PlayerHolder.takeOver = null;
            PlayerHolder.onTaken = () -> expand.postDelayed(MainActivity.this::endExpand, 350);
            Intent i = new Intent(MainActivity.this, PlayerActivity.class).putExtra("noIntro", true).putExtra("defer", true);
            if (!PlayerHolder.url.isEmpty()) i.setData(android.net.Uri.parse(PlayerHolder.url)); else i.putExtra("keep", true);
            startActivity(i);
            overridePendingTransition(0, 0);
        }
        an.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                if (open) {
                    PlayerHolder.released = true;
                    Runnable t = PlayerHolder.takeOver;
                    if (t != null) t.run();   // belum dibangun? PlayerActivity memeriksa `released` sendiri di akhir onCreate
                    expand.postDelayed(MainActivity.this::endExpand, 3000);   // pengaman; normalnya endExpand dipanggil setelah pemindahan
                } else endExpand();
            }
        });
        an.start();
    }

    private void endExpand() {
        if (!expOn) return;
        expOn = false;
        expand.setVisibility(View.GONE);
        mini.setVisibility(View.VISIBLE); bgMini.setVisibility(View.VISIBLE);
        refreshMini();
    }

    /** Beri tahu PlayerActivity posisi video mini player (untuk transisi mengecil yang presisi). */
    private void publishMini() {
        int hh = stack.getHeight();
        if (hh == 0) return;
        int navH = dp(58) + navInset;
        float miniTop = hh - (navH + dp(6)) - dp(66) + (navShown ? 0 : dp(58));
        PlayerHolder.miniX = dp(12) + dp(6); PlayerHolder.miniY = miniTop + dp(6); PlayerHolder.miniW = dp(96);
        if (hh > stack.getWidth()) PlayerHolder.miniNavInset = navInset;   // hanya nilai potret yang dipercaya
        PlayerHolder.miniNavShown = navShown;
        if (resumed) PlayerHolder.pageY = -1;
    }

    @Override protected void onDestroy() {
        ShortsActivity.onLeave = null;
        super.onDestroy();
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        shortsPeek.setVisibility(View.GONE);
        if (req == 7 && res == RESULT_OK && data != null) selectTab(data.getIntExtra("tab", 0), false);   // dari Shorts geser kiri/kanan
    }

    private void openPlayerFrom(int fromY) {
        Intent i = new Intent(this, PlayerActivity.class).putExtra("fromY", fromY);
        if (!PlayerHolder.url.isEmpty()) i.setData(android.net.Uri.parse(PlayerHolder.url)); else i.putExtra("keep", true);
        startActivity(i);
    }

    private void openPlayer() {
        Intent i = new Intent(this, PlayerActivity.class);
        if (!PlayerHolder.url.isEmpty()) i.setData(android.net.Uri.parse(PlayerHolder.url)); else i.putExtra("keep", true);
        startActivity(i);
    }

    private void refreshMini() {
        boolean show = AppPrefs.on(this, "mini_player") && PlayerHolder.active();
        mini.setVisibility(show ? View.VISIBLE : View.GONE);
        bgMini.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            miniTitle.setText(PlayerHolder.title);
            miniPlay.setImageResource(PlayerHolder.player.getPlayWhenReady() ? R.drawable.ic_pause : R.drawable.ic_play);
            // hanya saat Main tampil di depan; kalau tidak, jangan rebut WebView dari pemutar utama
            if (resumed && !expOn) {
                android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
                Web.attachMini(miniPv, Math.min(dm.widthPixels, dm.heightPixels), dp(96));
            }
        } else if (resumed && !expOn) Web.park(stack);
        syncVideoAmb();
        layoutBars();
    }

    // ---------------- tab bawah ----------------
    private void buildNav() {
        nav = new LinearLayout(this);
        nav.setPadding(dp(9), dp(4), dp(9), dp(4));
        for (int slot = 0; slot < 5; slot++) {
            final int i = ORDER[slot];
            final int idx = i;
            LinearLayout t = new LinearLayout(this);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setGravity(Gravity.CENTER);
            ImageView ic = new ImageView(this);
            ic.setImageResource(TAB_ICONS[i]);
            t.addView(ic, new LinearLayout.LayoutParams(dp(22), dp(22)));
            TextView tx = new TextView(this);
            tx.setText(TAB_NAMES[i]); tx.setTextColor(JTheme.text()); tx.setTextSize(10);
            tx.setGravity(Gravity.CENTER); tx.setSingleLine(true);
            tx.setPadding(0, dp(2), 0, 0);
            t.addView(tx, new LinearLayout.LayoutParams(-1, -2));
            t.setOnClickListener(v -> {
                if (idx == 1) { openShorts(); return; }
                if (idx == tab && idx == 0) { home.lv.smoothScrollToPosition(0); setNav(true); return; }
                selectTab(idx);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
            lp.setMargins(dp(3), 0, dp(3), 0);
            nav.addView(t, lp);
            tabs[i] = t;
        }
        stack.addView(nav, new FrameLayout.LayoutParams(-1, dp(58), Gravity.BOTTOM));
        styleTabs();
    }

    /** Gelembung kaca; tab aktif lebih terang. */
    private void styleTabs() {
        for (int i = 0; i < 5; i++) {
            tabs[i].setBackground(new Blur.Glass(tabs[i], navSrc, 22 * d, i == tab ? 0x44FFFFFF : 0x88000000, i == tab ? 0xAAFFFFFF : 0x55FFFFFF, d));
            tabs[i].setAlpha(1f);
        }
    }

    private void selectTab(int i) { selectTab(i, true); }

    private View contentView(int t) { return t == 0 ? sr : (t == 2 ? you : (t == 4 ? eqPage : (Auth.loggedIn(this) ? subsPage : needLogin))); }

    private void selectTab(final int i, boolean animate) {
        final int old = tab;
        tab = i; styleTabs(); setNav(true);
        sr.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
        boolean in = Auth.loggedIn(this);
        subsPage.setVisibility(i == 3 && in ? View.VISIBLE : View.GONE);
        needLogin.setVisibility(i == 3 && !in ? View.VISIBLE : View.GONE);
        you.setVisibility(i == 2 ? View.VISIBLE : View.GONE);
        eqPage.setVisibility(i == 4 ? View.VISIBLE : View.GONE);
        if (i == 4) eqPage.refresh();
        header.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
        bgHeader.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
        if (i == 3 && in && !subsLoaded) loadSubs();
        if (i == 2) buildYou();
        layoutBars();
        scheduleBlur();
        if (animate && old != i) {   // halaman baru meluncur masuk
            View to = contentView(i);
            to.setAlpha(0f); to.setTranslationX(i > old ? dp(60) : -dp(60));
            blurFor(280);
            to.animate().alpha(1f).translationX(0f).setDuration(Motion.DUR).setInterpolator(Motion.EASE).start();
            if (i == 4) Motion.stagger((android.view.ViewGroup) eqPage.getChildAt(0));
            else if (i == 2) Motion.stagger(youBox);
        }
    }

    private void loadSubs() {
        subsLoaded = true;
        subs.load(FeedList.browse(this, "FEsubscriptions", null), "browse:FEsubscriptions");
        loadChannelsBar();
    }

    private void layoutBars() {
        int navH = dp(58) + navInset;
        nav.setPadding(dp(9), dp(4), dp(9), navInset + dp(4));
        FrameLayout.LayoutParams np = (FrameLayout.LayoutParams) nav.getLayoutParams();
        np.height = navH; nav.setLayoutParams(np);
        FrameLayout.LayoutParams bn = (FrameLayout.LayoutParams) bgNav.getLayoutParams();
        bn.height = navH; bgNav.setLayoutParams(bn);
        FrameLayout.LayoutParams mp = (FrameLayout.LayoutParams) mini.getLayoutParams();
        mp.setMargins(dp(12), 0, dp(12), navH + dp(6)); mini.setLayoutParams(mp);
        FrameLayout.LayoutParams bm = (FrameLayout.LayoutParams) bgMini.getLayoutParams();
        bm.setMargins(dp(12), 0, dp(12), navH + dp(6)); bgMini.setLayoutParams(bm);
        header.setPadding(0, statusH, 0, 0);
        int miniH = mini.getVisibility() == View.VISIBLE ? dp(70) : 0;
        int top = statusH + dp(54) + dp(46) + dp(6);
        home.lv.setPadding(dp(12), top, dp(12), navH + miniH + dp(12));
        subs.lv.setPadding(dp(4), statusH + dp(100), dp(4), navH + miniH + dp(12));
        FrameLayout.LayoutParams sbp = (FrameLayout.LayoutParams) subsBar.getLayoutParams();
        sbp.topMargin = 0; sbp.height = statusH + dp(92); subsBar.setLayoutParams(sbp);
        FrameLayout.LayoutParams csp = (FrameLayout.LayoutParams) chScroll.getLayoutParams();
        csp.topMargin = statusH; chScroll.setLayoutParams(csp);
        FrameLayout.LayoutParams sap = (FrameLayout.LayoutParams) subsAll.getLayoutParams();
        sap.topMargin = statusH + dp(24); subsAll.setLayoutParams(sap);
        FrameLayout.LayoutParams bsp = (FrameLayout.LayoutParams) bgSubs.getLayoutParams();
        bsp.height = statusH + dp(100); bgSubs.setLayoutParams(bsp);
        publishMini();
        you.setPadding(dp(12), statusH + dp(12), dp(12), navH + miniH + dp(12));
        eqPage.setPadding(dp(12), statusH + dp(12), dp(12), navH + miniH + dp(12));
        sr.setProgressViewOffset(false, top - dp(30), top + dp(30));
        FrameLayout.LayoutParams pp = (FrameLayout.LayoutParams) home.pb.getLayoutParams();
        pp.topMargin = top; home.pb.setLayoutParams(pp);
        scheduleBlur();
    }

    /** Tab bawah (dan mini player) ikut hilang saat scroll ke bawah & muncul lagi saat scroll ke atas. */
    private AbsListView.OnScrollListener scrollHook(final boolean isHome) {
        return new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView v, int s) { }
            public void onScroll(AbsListView v, int first, int vis, int total) {
                scheduleBlur();
                if (isHome) updateAmbient(first, first + vis - 1);
                View c = v.getChildAt(0);
                if (c == null) return;
                int top = c.getTop(), dy = first == lastFirst ? lastTop - top : (first > lastFirst ? 40 : -40);
                lastFirst = first; lastTop = top;
                if (dy > 4) setNav(false); else if (dy < -4 || (first == 0 && top >= 0)) setNav(true);
            }
        };
    }

    private boolean hdrShown = true;

    /** Bubble navigasi dan mini player selalu tampil; hanya header/chip yang menyusut saat scroll ke bawah. */
    private void setNav(boolean show) {
        if (show == hdrShown) return;
        hdrShown = show;
        blurFor(200);
        DecelerateInterpolator ip = new DecelerateInterpolator();
        if (header.getHeight() > 0) bgHeader.animate().scaleY(show ? 1f : Math.max(0.3f, (header.getHeight() - dp(46)) / (float) header.getHeight())).setDuration(140).setInterpolator(ip).start();
        if (show) {
            chipScroll.setVisibility(View.VISIBLE);
            chipScroll.animate().alpha(1f).translationY(0).setDuration(140).setInterpolator(ip).setListener(null).start();
        } else {
            chipScroll.animate().alpha(0f).translationY(-dp(14)).setDuration(140).setInterpolator(ip)
                    .withEndAction(() -> { if (!hdrShown) chipScroll.setVisibility(View.INVISIBLE); }).start();
        }
    }

    /** Video diputar: Home memakai latar + aksen video (thumbnail dulu, lalu frame live); selesai: kembali ke thumbnail Home. */
    private void syncVideoAmb() {
        boolean v = Ambient.video();
        if (v) {
            String t = PlayerHolder.thumb;
            if (!t.equals(ambTop)) { ambTop = t; Ambient.top = t; Cards.blurAccent(this, t, amb1); }
            if (!t.equals(ambBot)) { ambBot = t; Ambient.bot = t; Cards.blur(this, t, amb2); }
        }
        if (v != ambVid) {
            ambVid = v;
            homeLive.clear();
            homeLive.setVisibility(v ? View.VISIBLE : View.GONE);
            if (!v) { ambTop = ""; ambBot = ""; if (home != null && !home.items.isEmpty()) updateAmbient(0, 0); }
            scheduleBlur();
        }
    }

    private void updateAmbient(int first, int last) {
        if (Ambient.video()) { syncVideoAmb(); return; }
        if (home.items.isEmpty()) return;
        int a = Math.max(0, Math.min(first, home.items.size() - 1)), z = Math.max(0, Math.min(last, home.items.size() - 1));
        String t = home.items.get(a).thumb, bt = home.items.get(z).thumb;
        if (!t.equals(ambTop)) { ambTop = t; Ambient.top = t; Cards.blurAccent(this, t, amb1); }
        if (!bt.equals(ambBot)) { ambBot = bt; Ambient.bot = bt; Cards.blur(this, bt, amb2); }
    }

    private boolean swiping;

    /** Panel hitam berikon Shorts yang meluncur mengikuti jari saat menggeser menuju Shorts. */
    private void buildPeek() {
        shortsPeek = new FrameLayout(this);
        shortsPeek.setBackgroundColor(0xFF000000);
        shortsPeek.setVisibility(View.GONE);
        ImageView ic = new ImageView(this);
        ic.setImageResource(R.drawable.ic_shorts);
        ic.setColorFilter(0xFFFFFFFF);
        shortsPeek.addView(ic, new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER));
        stack.addView(shortsPeek, new FrameLayout.LayoutParams(-1, -1));
    }

    private boolean shortsPair(int np) { return np == 1; }

    private void launchShorts(boolean fromRight) {
        ShortsActivity.onLeave = t -> selectTab(t, false);
        ShortsActivity.onShown = () -> shortsPeek.setVisibility(View.GONE);
        startActivityForResult(new Intent(this, ShortsActivity.class).putExtra("fromRight", fromRight).putExtra("instant", true), 7);
        overridePendingTransition(0, 0);
        stack.postDelayed(() -> shortsPeek.setVisibility(View.GONE), 1500);   // jaga-jaga
    }

    private boolean pairOk(int np) { return np >= 0 && np != 1 && tab != 1; }

    /** Tab tetangga menurut urutan visual (-1 bila di ujung): J'EQ tidak pernah dilompati. */
    private int neighbor(float dx) {
        int p = 0;
        for (int k = 0; k < ORDER.length; k++) if (ORDER[k] == tab) p = k;
        p += dx < 0 ? 1 : -1;
        return p < 0 || p >= ORDER.length ? -1 : ORDER[p];
    }

    private void followSwipe(float dx) {
        int np = neighbor(dx);
        int w = stack.getWidth();
        if (swipeNb == 1 && !shortsPair(np)) { shortsPeek.setVisibility(View.GONE); swipeNb = -1; }
        if (shortsPair(np)) {
            if (swipeNb != 1) { swipeNb = 1; shortsPeek.setTranslationX(dx < 0 ? w : -w); shortsPeek.setVisibility(View.VISIBLE); }
            shortsPeek.setTranslationX(dx < 0 ? w + dx : -w + dx);
            scheduleBlur();
            return;
        }
        if (!pairOk(np)) return;
        View cur = contentView(tab), nb = contentView(np);
        if (swipeNb != np) {
            swipeNb = np;
            if (np == 2) buildYou();
            nb.setVisibility(View.VISIBLE);
            if (np == 3 && Auth.loggedIn(this) && !subsLoaded) loadSubs();
            layoutBars();
        }
        cur.setTranslationX(dx);
        nb.setTranslationX(dx < 0 ? w + dx : -w + dx);
        scheduleBlur();
    }

    /** true bila swipe ditangani (pindah antar You/Subscriptions mengikuti jari). */
    private boolean endSwipe(float dx) {
        final int np = neighbor(dx);
        int w = stack.getWidth();
        if (swipeNb == 1 && shortsPair(np)) {
            swipeNb = -1;
            final boolean fromRight = dx < 0;
            android.view.animation.Interpolator ip0 = Motion.EASE;
            if (Math.abs(dx) > w * 0.25f) {
                shortsPeek.animate().translationX(0f).setDuration(220).setInterpolator(ip0).withEndAction(() -> launchShorts(fromRight)).start();
            } else {
                shortsPeek.animate().translationX(fromRight ? w : -w).setDuration(220).setInterpolator(ip0)
                        .withEndAction(() -> shortsPeek.setVisibility(View.GONE)).start();
            }
            return true;
        }
        blurFor(300);
        boolean handled = swipeNb == np && pairOk(np);
        if (handled) {
            final View cur = contentView(tab), nb = contentView(np);
            android.view.animation.Interpolator ip = Motion.EASE;
            if (Math.abs(dx) > w * 0.25f) {
                cur.animate().translationX(dx < 0 ? -w : w).setDuration(220).setInterpolator(ip).start();
                nb.animate().translationX(0).setDuration(220).setInterpolator(ip)
                        .withEndAction(() -> { cur.setTranslationX(0); selectTab(np, false); }).start();
            } else {
                cur.animate().translationX(0).setDuration(220).setInterpolator(ip).start();
                final float to = dx < 0 ? w : -w;
                nb.animate().translationX(to).setDuration(220).setInterpolator(ip)
                        .withEndAction(() -> { nb.setVisibility(View.GONE); nb.setTranslationX(0); }).start();
            }
        }
        swipeNb = -1;
        return handled;
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        int a = ev.getActionMasked();
        if (a == android.view.MotionEvent.ACTION_DOWN) {
            swX = ev.getRawX(); swY = ev.getRawY(); swiping = false; swipeNb = -1;
            swipeOk = AppPrefs.on(this, "swipe_tabs") && !expOn && !inHScroll(getWindow().getDecorView(), (int) swX, (int) swY);
        } else if (swipeOk && !swiping && a == android.view.MotionEvent.ACTION_MOVE) {
            float dx = ev.getRawX() - swX, dy = ev.getRawY() - swY;
            if (Math.abs(dx) > dp(24) && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                swiping = true;   // batalkan sentuhan di item supaya tidak terbuka sebagai klik
                android.view.MotionEvent c = android.view.MotionEvent.obtain(ev);
                c.setAction(android.view.MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(c);
                c.recycle();
            }
        }
        if (swiping) {
            float dx = ev.getRawX() - swX, dy = ev.getRawY() - swY;
            if (a == android.view.MotionEvent.ACTION_MOVE) followSwipe(dx);
            else if (a == android.view.MotionEvent.ACTION_UP) {
                swiping = false;
                if (!endSwipe(dx) && Math.abs(dx) > dp(90) && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                    int np = neighbor(dx);
                    if (np == 1) openShorts(dx < 0);
                    else if (np >= 0) selectTab(np);
                }
            } else if (a == android.view.MotionEvent.ACTION_CANCEL) { swiping = false; endSwipe(0); }
            return true;
        }
        return super.dispatchTouchEvent(ev);
    }

    private boolean inHScroll(View v, int x, int y) {
        if (v.getVisibility() != View.VISIBLE) return false;
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        if (x < loc[0] || x > loc[0] + v.getWidth() || y < loc[1] || y > loc[1] + v.getHeight()) return false;
        if (v instanceof HorizontalScrollView || v instanceof SeekBar || v instanceof EqPanel.Tgl || v instanceof ToneKnob) return true;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (inHScroll(g.getChildAt(i), x, y)) return true;
        }
        return false;
    }

    // ---------------- blur bar ----------------
    private List<View> sources() {
        List<View> l = new ArrayList<>();
        if (waterBg != null) l.add(waterBg);   // latar air + ambient Home + semua halaman yang sedang tampil (termasuk saat digeser) => blur global
        View[] all = {amb1, amb2, homeLive, sr, subs == null ? null : subs.sr, needLogin, you, eqPage};
        for (View v : all) if (v != null && v.isShown()) l.add(v);
        return l;
    }

    /** Render ulang blur tiap frame selama ms (animasi/slide), supaya bubble mengikuti isi halaman sama mulusnya seperti scroll vertikal. */
    private void blurFor(long ms) {
        final long end = android.os.SystemClock.uptimeMillis() + ms;
        stack.postOnAnimation(new Runnable() {
            @Override public void run() {
                scheduleBlur();
                if (android.os.SystemClock.uptimeMillis() < end) stack.postOnAnimation(this);
            }
        });
    }

    private void scheduleBlur() {
        if (blurPending || stack == null) return;
        blurPending = true;
        stack.postOnAnimation(() -> { blurPending = false; renderBlurs(); });
    }

    private void renderBlurs() {
        int w = stack.getWidth(), h = stack.getHeight();
        if (w == 0 || h == 0) return;
        List<View> src = sources();
        if (header.getVisibility() == View.VISIBLE && header.getHeight() > 0) {   // area di atas chip: blur memudar, tanpa tepi solid
            bgHeader.setImageBitmap(Blur.bitmap(src, 0, header.getHeight(), w, true));
            if (searchBtn != null && searchBtn.getHeight() > 0) {
                int[] sl = new int[2];
                searchBtn.getLocationInWindow(sl);
                int st = Math.max(0, sl[1] - dp(4)), sh = searchBtn.getHeight() + dp(8);
                searchSrc.set(Blur.bitmap(src, st, sh, w, false), st, w, sh);
                searchBtn.invalidate();
            }
            if (chipScroll.getVisibility() == View.VISIBLE && chipScroll.getHeight() > 0) {   // tiap chip = bubble blur
                int[] loc = new int[2];
                chipScroll.getLocationInWindow(loc);
                chipSrc.set(Blur.bitmap(src, loc[1], chipScroll.getHeight(), w, false), loc[1], w, chipScroll.getHeight());
                for (TextView c : chipViews) c.invalidate();
            }
        }
        if (navShown && nav.getHeight() > 0) {   // tiap tab = bubble blur
            int top = h - nav.getHeight();
            navSrc.set(Blur.bitmap(src, top, nav.getHeight(), w, false), top, w, nav.getHeight());
            for (LinearLayout t : tabs) t.invalidate();
        }
        if (subsPage.getVisibility() == View.VISIBLE && subsBar.getHeight() > 0) {
            List<View> ss = src;
            int bh = statusH + dp(100);
            bgSubs.setImageBitmap(Blur.bitmap(ss, 0, bh, w, true));
            int[] lo = new int[2];
            subsBar.getLocationOnScreen(lo);
            subsSrc.set(Blur.bitmap(ss, lo[1], subsBar.getHeight(), w, false), lo[1], w, subsBar.getHeight());
            subsAll.invalidate();
        }
        if (mini.getVisibility() == View.VISIBLE && mini.getHeight() > 0) Blur.render(src, (int) mini.getY(), mini.getHeight(), w, bgMini);
    }

    // ---------------- tab "You" ----------------
    private TextView chipBtn(String t, View.OnClickListener l) {
        TextView c = new TextView(this);
        c.setText(t); c.setTextColor(JTheme.text()); c.setTextSize(13);
        c.setPadding(dp(14), dp(9), dp(14), dp(9));
        c.setBackground(Net.pane(22, d));
        c.setOnClickListener(l);
        return c;
    }

    private TextView section(String t, View.OnClickListener l) {
        TextView c = new TextView(this);
        c.setText(t + "  ›"); c.setTextColor(JTheme.text()); c.setTextSize(21);
        Fonts.bold(c);
        c.setPadding(dp(4), dp(18), dp(4), dp(8));
        c.setOnClickListener(l);
        return c;
    }

    private View hcard(final Video v, final java.util.List<Video> list, final int idx, final boolean openList) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        FrameLayout tf = new FrameLayout(this);
        boolean isP = v.isMix();
        if (isP) Cards.layers(this, tf, d, 6, v.thumb);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        tf.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        if (!v.art().isEmpty()) com.bumptech.glide.Glide.with(this).load(v.art())
                .transform(new com.bumptech.glide.load.resource.bitmap.RoundedCorners(dp(10))).into(iv);
        String bt = isP ? v.kind() : v.dur;
        if (!bt.isEmpty()) Cards.badge(this, tf, bt, d);
        c.addView(tf, new LinearLayout.LayoutParams(dp(176), dp(99) + (isP ? dp(16) : 0)));
        TextView t = new TextView(this);
        t.setText(v.title); t.setTextColor(JTheme.text()); t.setTextSize(14); t.setMaxLines(2);
        t.setPadding(0, dp(6), 0, 0);
        c.addView(t, new LinearLayout.LayoutParams(dp(176), -2));
        TextView s = new TextView(this);
        s.setText(v.channel.isEmpty() ? v.meta : v.channel); s.setTextColor(JTheme.sub()); s.setTextSize(12); s.setSingleLine(true);
        c.addView(s, new LinearLayout.LayoutParams(dp(176), -2));
        c.setOnClickListener(x -> {
            if (openList && v.type.equals("p")) ListActivity.start(this, v.title, "playlist", v.id);
            else Nav.open(this, v, list, idx);
        });
        return c;
    }

    private View squareCard(int icon, String name, String sub, View.OnClickListener l) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        ImageView iv = new ImageView(this);
        iv.setImageResource(icon);
        int p = dp(34);
        iv.setPadding(p, p, p, p);
        iv.setBackground(Net.pane(10, d));
        c.addView(iv, new LinearLayout.LayoutParams(dp(176), dp(99)));
        TextView t = new TextView(this);
        t.setText(name); t.setTextColor(JTheme.text()); t.setTextSize(14);
        t.setPadding(0, dp(6), 0, 0);
        c.addView(t);
        TextView s = new TextView(this);
        s.setText(sub); s.setTextColor(JTheme.sub()); s.setTextSize(12);
        c.addView(s);
        c.setOnClickListener(l);
        return c;
    }

    private HorizontalScrollView hrow(LinearLayout inner) {
        HorizontalScrollView h = new HorizontalScrollView(this);
        h.setHorizontalScrollBarEnabled(false);
        h.addView(inner);
        return h;
    }

    private void spacer(LinearLayout row) {
        row.addView(new View(this), new LinearLayout.LayoutParams(dp(12), 1));
    }

    private void listRow(int icon, String text, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextColor(JTheme.text()); t.setTextSize(16);
        t.setCompoundDrawablePadding(dp(20));
        t.setCompoundDrawablesWithIntrinsicBounds(icon, 0, 0, 0);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(6), dp(16), dp(6), dp(16));
        t.setOnClickListener(l);
        youBox.addView(t);
    }

    private void buildYou() {
        youBox.removeAllViews();
        final boolean in = Auth.loggedIn(this);
        final ImageView av = new ImageView(this);
        final TextView nameT = new TextView(this), handleT = new TextView(this);
        final String[] chId = {null};
        LinearLayout prof = new LinearLayout(this);
        prof.setGravity(Gravity.CENTER_VERTICAL);
        prof.setPadding(0, dp(10), 0, dp(10));
        av.setBackground(Net.pane(60, d));
        prof.addView(av, new LinearLayout.LayoutParams(dp(84), dp(84)));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(dp(16), 0, 0, 0);
        nameT.setText(in ? "Loading…" : "Not signed in"); nameT.setTextColor(JTheme.text()); nameT.setTextSize(26);
        Fonts.bold(nameT);
        handleT.setTextColor(JTheme.sub()); handleT.setTextSize(13);
        tx.addView(nameT); tx.addView(handleT);
        prof.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
        youBox.addView(prof);

        HorizontalScrollView cs = new HorizontalScrollView(this);
        cs.setHorizontalScrollBarEnabled(false);
        LinearLayout cr = new LinearLayout(this);
        cr.addView(chipBtn("Settings", v -> startActivity(new Intent(this, SettingsActivity.class))));
        if (in) cr.addView(chipBtn("Log out", v -> { Auth.logout(this); subsLoaded = false; onResume(); buildYou(); }), mlp());
        else cr.addView(chipBtn("Sign in with Google", v -> startActivity(new Intent(this, LoginActivity.class))), mlp());
        cs.addView(cr);
        youBox.addView(cs);

        // History
        final LinearLayout hRow = new LinearLayout(this);
        youBox.addView(section("History", v -> {
            if (in) ListActivity.start(this, "History", "browse", "FEhistory"); else ListActivity.start(this, "History", "history", "");
        }));
        youBox.addView(hrow(hRow));
        // Playlists
        final LinearLayout pRow = new LinearLayout(this);
        youBox.addView(section("Playlists", v -> needLoginThen(() -> ListActivity.start(this, "Playlists", "browse", "FEplaylist_aggregation"))));
        youBox.addView(hrow(pRow));
        addStaticPlaylists(pRow, false, false);

        final java.util.List<Video> local = Store.list(this, "history");
        if (!in) for (int i = 0; i < Math.min(12, local.size()); i++) { hRow.addView(hcard(local.get(i), local, i, false)); spacer(hRow); }

        listRow(R.drawable.ic_download, "Downloads", v -> ListActivity.start(this, "Downloads", "downloads", ""));
        listRow(R.drawable.ic_play, "Your videos", v -> {
            if (chId[0] != null) startActivity(new Intent(this, ChannelActivity.class).putExtra("id", chId[0]).putExtra("name", nameT.getText().toString()));
            else needLoginThen(() -> Toast.makeText(this, "Channel not available", Toast.LENGTH_SHORT).show());
        });
        nameHandleClick(handleT, chId, nameT);

        if (in) {
            Auth.Page hc = Cache.get(this, "browse:FEhistory");
            if (hc != null) fillHistory(hRow, hc);
            Auth.Page pc = Cache.get(this, "browse:FEplaylist_aggregation");
            if (pc != null) fillPlaylists(pRow, pc);
        }
        if (!in) return;
        new Thread(() -> {
            try {
                final String[] acc = Auth.account(this);
                if (acc != null) runOnUiThread(() -> {
                    nameT.setText(acc[0]); handleT.setText(acc[1] + (acc[3] != null ? "  •  View channel ›" : ""));
                    chId[0] = acc[3];
                    if (!acc[2].isEmpty()) com.bumptech.glide.Glide.with(this).load(acc[2])
                            .transform(new com.bumptech.glide.load.resource.bitmap.CircleCrop()).into(av);
                });
            } catch (Throwable ignored) { runOnUiThread(() -> nameT.setText("Signed in")); }
            try {
                final Auth.Page h = Auth.browse(this, "FEhistory");
                Cache.put(this, "browse:FEhistory", h);
                runOnUiThread(() -> { hRow.removeAllViews(); fillHistory(hRow, h); });
            } catch (Throwable ignored) { }
            try {
                final Auth.Page pl = Auth.browse(this, "FEplaylist_aggregation");
                Cache.put(this, "browse:FEplaylist_aggregation", pl);
                runOnUiThread(() -> fillPlaylists(pRow, pl));
            } catch (Throwable ignored) { }
        }).start();
    }

    private void fillHistory(LinearLayout row, Auth.Page h) {
        List<Video> l = new ArrayList<>();
        for (Video v : h.items) if (!v.type.equals("p")) l.add(v);
        for (int i = 0; i < Math.min(12, l.size()); i++) { row.addView(hcard(l.get(i), l, i, false)); spacer(row); }
    }

    private void addStaticPlaylists(LinearLayout row, boolean hasWL, boolean hasLL) {
        if (!hasWL) {
            row.addView(squareCard(R.drawable.ic_history, "Watch later", "Private", v -> needLoginThen(() -> ListActivity.start(this, "Watch later", "browse", "VLWL"))));
            spacer(row);
        }
        if (!hasLL) {
            row.addView(squareCard(R.drawable.ic_like, "Liked videos", "Private", v -> needLoginThen(() -> ListActivity.start(this, "Liked videos", "browse", "VLLL"))));
            spacer(row);
        }
    }

    /** Isi baris playlist: Watch later / Liked videos dari YouTube dipakai bila ada, kalau tidak pakai kartu bawaan. */
    private void fillPlaylists(LinearLayout row, Auth.Page pl) {
        row.removeAllViews();
        boolean wl = false, ll = false;
        for (Video v : pl.items) { if (v.id.equals("WL")) wl = true; if (v.id.equals("LL")) ll = true; }
        addStaticPlaylists(row, wl, ll);
        for (Video v : pl.items) if (v.type.equals("p")) { row.addView(hcard(v, null, -1, true)); spacer(row); }
    }

    private void nameHandleClick(final TextView handle, final String[] chId, final TextView name) {
        handle.setOnClickListener(v -> {
            if (chId[0] != null) startActivity(new Intent(this, ChannelActivity.class).putExtra("id", chId[0]).putExtra("name", name.getText().toString()));
        });
    }

    private LinearLayout.LayoutParams mlp() {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, -2);
        l.leftMargin = dp(8);
        return l;
    }

    private void needLoginThen(Runnable r) {
        if (Auth.loggedIn(this)) r.run(); else { Toast.makeText(this, "Please log in first", Toast.LENGTH_SHORT).show(); startActivity(new Intent(this, LoginActivity.class)); }
    }

    /** Muat di latar & simpan: History, Playlist, Langganan, dll jadi langsung tampil saat dibuka. */
    private void prefetchAll() {
        if (!Auth.loggedIn(this)) return;
        new Thread(() -> {
            for (String id : new String[]{"FEhistory", "FEplaylist_aggregation", "FEsubscriptions", "FEchannels", "VLWL", "VLLL"}) {
                try { Cache.put(this, "browse:" + id, Auth.browse(this, id)); } catch (Throwable ignored) { }
            }
        }).start();
    }

    // ---------------- siklus hidup ----------------
    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        boolean in = Auth.loggedIn(this);
        if (in != wasLoggedIn) { wasLoggedIn = in; subsLoaded = false; loadHome(); if (tab == 2 || tab == 3) selectTab(tab, false); }
        if (PlayerHolder.player != null) PlayerHolder.player.addListener(miniListener);
        Blur.enabled = AppPrefs.on(this, "blur");
        Web.frameCb = homeFrameCb;
        if (tab == 4) eqPage.refresh();   // nilai bisa berubah dari Mixer Penuh
        refreshMini();
        publishMini();
        ShortsPool.parkRoot = stack;
        ShortsPool.park();
        ShortsPool.warm(this);
        stack.removeCallbacks(refresher); stack.postDelayed(refresher, 400);
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        if (Web.frameCb == homeFrameCb) Web.frameCb = null;
        if (PlayerHolder.player != null) PlayerHolder.player.removeListener(miniListener);
        stack.removeCallbacks(refresher);
    }

    private SearchDrop drop;
    private void openSearch() {
        if (drop != null) return;
        drop = new SearchDrop(this, this::closeSearch);
        ((ViewGroup) findViewById(android.R.id.content)).addView(drop, new FrameLayout.LayoutParams(-1, -1));
    }
    private void closeSearch() {
        if (drop == null) return;
        drop.close();
        ((ViewGroup) drop.getParent()).removeView(drop);
        drop = null;
    }
    /** Membuka layar lain (video, channel, dll.) menutup dropdown, jadi Back tidak kembali ke pencarian. */
    @Override public void startActivityForResult(Intent i, int code, android.os.Bundle o) {
        closeSearch();
        super.startActivityForResult(i, code, o);
    }

    @Override public void onBackPressed() {
        if (drop != null) closeSearch();
        else if (tab != 0) selectTab(0); else super.onBackPressed();
    }
}
