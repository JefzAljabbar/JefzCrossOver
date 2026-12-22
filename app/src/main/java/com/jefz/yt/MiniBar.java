package com.jefz.yt;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;

import androidx.media3.common.Player;

/** Mini player untuk semua halaman selain Home (Home punya sendiri): Search, Channel, daftar, Settings, dst. */
final class MiniBar extends LinearLayout implements Player.Listener {
    private final Activity a;
    private final float d;
    private final FrameLayout pv;
    private final TextView title;
    private final ImageView play;
    private final ViewGroup host;
    private View page;   // isi halaman di atas latar: diberi ruang bawah supaya tidak tertutup mini
    private int basePad;
    private boolean front;

    static boolean wanted(Activity a) {
        return !(a instanceof MainActivity || a instanceof PlayerActivity || a instanceof ShortsActivity
                || a instanceof LauncherActivity || a instanceof LoginActivity);
    }

    static MiniBar of(Activity a) {
        ViewGroup c = a.findViewById(android.R.id.content);
        for (int i = 0; i < c.getChildCount(); i++) if (c.getChildAt(i) instanceof MiniBar) return (MiniBar) c.getChildAt(i);
        MiniBar m = new MiniBar(a, c);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        lp.setMargins(m.dp(12), 0, m.dp(12), m.dp(8));
        c.addView(m, lp);
        return m;
    }

    private int dp(int v) { return Math.round(v * d); }

    private MiniBar(Activity act, ViewGroup content) {
        super(act);
        a = act; host = content;
        d = a.getResources().getDisplayMetrics().density;
        View w = content.getChildCount() > 0 ? content.getChildAt(0) : null;
        if (w instanceof ViewGroup && ((ViewGroup) w).getChildCount() > 0) {
            page = ((ViewGroup) w).getChildAt(((ViewGroup) w).getChildCount() - 1);
            basePad = page.getPaddingBottom();
        }
        setGravity(Gravity.CENTER_VERTICAL);
        setBackground(Net.paneAccent(16, d));
        setPadding(dp(6), dp(6), dp(6), dp(6));
        setVisibility(GONE);
        pv = new FrameLayout(a);
        pv.setBackgroundColor(0xFF000000);
        addView(pv, new LayoutParams(dp(96), dp(54)));
        title = new TextView(a);
        title.setTextColor(JTheme.text()); title.setTextSize(13); title.setMaxLines(2);
        title.setPadding(dp(10), 0, dp(6), 0);
        addView(title, new LayoutParams(0, -2, 1f));
        play = button(R.drawable.ic_pause, v -> {
            if (PlayerHolder.player != null) PlayerHolder.player.setPlayWhenReady(!PlayerHolder.player.getPlayWhenReady());
        });
        button(R.drawable.ic_close, v -> {
            if (PlayerHolder.player != null) PlayerHolder.player.stop();
            PlayerHolder.url = "";
            a.stopService(new Intent(a, PlaybackService.class));
            refresh();
        });
        setOnClickListener(v -> open());
        Motion.press(this);
        Fonts.apply(this);
        content.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> publish());
    }

    private ImageView button(int res, OnClickListener l) {
        ImageView v = new ImageView(a);
        v.setImageResource(res);
        v.setColorFilter(JTheme.text(), android.graphics.PorterDuff.Mode.SRC_IN);
        v.setPadding(dp(10), dp(10), dp(10), dp(10));
        v.setOnClickListener(l);
        Motion.press(v);
        addView(v, new LayoutParams(dp(44), dp(44)));
        return v;
    }

    void resume() {
        front = true;
        if (PlayerHolder.player != null) PlayerHolder.player.addListener(this);
        refresh();
        publish();
    }

    void pause() {
        front = false;
        if (PlayerHolder.player != null) PlayerHolder.player.removeListener(this);
    }

    @Override public void onIsPlayingChanged(boolean b) { refresh(); }
    @Override public void onPlaybackStateChanged(int s) { refresh(); }

    private void refresh() {
        if (!front) return;   // jangan rebut WebView dari halaman yang sedang tampil
        boolean show = !(a instanceof com.rta.stereo.RtaActivity)   // di RTA tidak ditampilkan, video hanya dititipkan
                && AppPrefs.on(a, "mini_player") && PlayerHolder.active();
        if (show && getVisibility() != VISIBLE) { setTranslationY(dp(20)); setAlpha(0f); animate().translationY(0).alpha(1f).setDuration(Motion.DUR).setInterpolator(Motion.EASE).start(); }
        setVisibility(show ? VISIBLE : GONE);
        int pad = basePad + (show ? dp(80) : 0);
        if (page != null && page.getPaddingBottom() != pad) page.setPadding(page.getPaddingLeft(), page.getPaddingTop(), page.getPaddingRight(), pad);
        if (show) {
            title.setText(PlayerHolder.title);
            play.setImageResource(PlayerHolder.player.getPlayWhenReady() ? R.drawable.ic_pause : R.drawable.ic_play);
            android.util.DisplayMetrics dm = a.getResources().getDisplayMetrics();
            Web.attachMini(pv, Math.min(dm.widthPixels, dm.heightPixels), dp(96));
        } else if (!(a instanceof com.rta.stereo.RtaActivity) || Web.loose()) Web.park(host);   // WebView tetap menempel ke layar yang tampil, supaya video tidak terhenti
    }

    /** Posisi video mini di halaman ini, dipakai pemutar untuk animasi membesar / mengecil. */
    private void publish() {
        if (!front || host.getHeight() <= host.getWidth() / 2) return;
        int[] o = new int[2];
        host.getLocationOnScreen(o);
        PlayerHolder.pageY = o[1] + host.getHeight() - dp(68);
        PlayerHolder.miniX = dp(18); PlayerHolder.miniW = dp(96);
    }

    private void open() {
        Intent i = new Intent(a, PlayerActivity.class).putExtra("selfTake", true).putExtra("fromY", (int) PlayerHolder.pageY)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);   // pemutar yang sudah ada dimajukan, tidak dibuat ganda
        if (!PlayerHolder.url.isEmpty()) i.setData(Uri.parse(PlayerHolder.url)); else i.putExtra("keep", true);
        a.startActivity(i);
        a.overridePendingTransition(0, 0);
    }
}
