package com.jefz.yt;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Dropdown komentar yang muncul dari bawah ke atas (bottom sheet).
 * Menutup: geser ke bawah (dari handle/judul, atau dari daftar yang sudah di paling atas), ketuk area kosong di atasnya,
 * tombol X, atau tombol Back.
 */
final class CommentSheet {
    private static final float HEIGHT_FRAC = 0.70f;

    private final Activity a;
    private final float d;
    private final FrameLayout root;
    private final View scrim;
    private final Panel panel;
    private final ListView list;
    private final TextView title, status;
    private final List<String[]> rows = new ArrayList<>();
    private final BaseAdapter adapter;
    private int navInset;
    private boolean open, animating;
    private String vid = "";
    private int gen;

    private static final Map<String, List<String[]>> CACHE = new LinkedHashMap<String, List<String[]>>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, List<String[]>> e) { return size() > 12; }
    };

    CommentSheet(Activity act, ViewGroup parent) {
        a = act;
        d = a.getResources().getDisplayMetrics().density;
        root = new FrameLayout(a);
        root.setVisibility(View.GONE);
        root.setClickable(true);   // menelan sentuhan: halaman di belakang tidak ikut tergeser saat sheet terbuka

        scrim = new View(a);
        scrim.setBackgroundColor(0xB0000000);
        scrim.setOnClickListener(v -> dismiss());   // ketuk area kosong = tutup
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        panel = new Panel(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        float r = 22 * d;
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2121212);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        bg.setStroke(Math.max(1, Math.round(d)), 0x26FFFFFF);
        panel.setBackground(bg);
        panel.setClickable(true);

        // handle + judul = area tarik
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.VERTICAL);
        View grab = new View(a);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(0x66FFFFFF); gd.setCornerRadius(3 * d);
        grab.setBackground(gd);
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(Math.round(38 * d), Math.round(4 * d));
        gl.gravity = Gravity.CENTER_HORIZONTAL; gl.topMargin = Math.round(10 * d); gl.bottomMargin = Math.round(6 * d);
        head.addView(grab, gl);
        LinearLayout hr = new LinearLayout(a);
        hr.setGravity(Gravity.CENTER_VERTICAL);
        title = new TextView(a);
        title.setText("Comments"); title.setTextColor(0xFFFFFFFF); title.setTextSize(16);
        Fonts.bold(title);
        title.setPadding(Math.round(18 * d), Math.round(6 * d), 0, Math.round(10 * d));
        hr.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        ImageView x = new ImageView(a);
        x.setImageResource(R.drawable.ic_close);
        x.setColorFilter(0xFFFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
        int xp = Math.round(11 * d);
        x.setPadding(xp, xp, xp, xp);
        x.setOnClickListener(v -> dismiss());
        hr.addView(x, new LinearLayout.LayoutParams(Math.round(44 * d), Math.round(44 * d)));
        head.addView(hr);
        panel.addView(head);
        panel.dragZone = head;
        View sep = new View(a);
        sep.setBackgroundColor(0x1AFFFFFF);
        panel.addView(sep, new LinearLayout.LayoutParams(-1, Math.max(1, Math.round(d))));

        FrameLayout body = new FrameLayout(a);
        list = new ListView(a);
        list.setDivider(null); list.setDividerHeight(Math.round(8 * d));
        list.setClipToPadding(false);
        list.setPadding(Math.round(12 * d), Math.round(12 * d), Math.round(12 * d), Math.round(16 * d));
        list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        adapter = new BaseAdapter() {
            public int getCount() { return rows.size(); }
            public Object getItem(int i) { return rows.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View c, ViewGroup p) { return row(rows.get(i)); }
        };
        list.setAdapter(adapter);
        body.addView(list, new FrameLayout.LayoutParams(-1, -1));
        status = new TextView(a);
        status.setTextColor(0xFFB8B8B8); status.setTextSize(14); status.setGravity(Gravity.CENTER);
        body.addView(status, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        panel.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
        panel.list = list;

        root.addView(panel, new FrameLayout.LayoutParams(-1, 100, Gravity.BOTTOM));
        parent.addView(root, new FrameLayout.LayoutParams(-1, -1));
        Fonts.apply(root);
    }

    boolean isOpen() { return open; }

    /** Tinggi bilah navigasi bawah supaya daftar tidak tertutup. */
    void setInsets(int bottom) {
        navInset = bottom;
        panel.setPadding(0, 0, 0, bottom);
    }

    private View row(String[] r) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = Math.round(12 * d);
        c.setPadding(p, Math.round(10 * d), p, Math.round(10 * d));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x14FFFFFF); g.setCornerRadius(14 * d);   // gelap & tenang, tidak mencolok
        c.setBackground(g);
        TextView n = new TextView(a);
        n.setText(r[0] + (r[1].isEmpty() ? "" : "  •  " + r[1]));
        n.setTextColor(0xFFC4C4C4); n.setTextSize(12); n.setSingleLine(true);
        Fonts.bold(n);
        c.addView(n);
        TextView b = new TextView(a);
        b.setText(r[2]); b.setTextColor(0xFFEDEDED); b.setTextSize(14);
        b.setPadding(0, Math.round(4 * d), 0, 0);
        b.setLineSpacing(0, 1.08f);
        Fonts.regular(b);
        c.addView(b);
        if (!r[3].isEmpty()) {
            TextView l = new TextView(a);
            l.setText("♥  " + r[3]); l.setTextColor(0xFF9A9A9A); l.setTextSize(12);
            l.setPadding(0, Math.round(6 * d), 0, 0);
            Fonts.regular(l);
            c.addView(l);
        }
        return c;
    }

    void show(final String videoId) {
        if (open || animating) return;
        open = true;
        boolean same = videoId.equals(vid) && !rows.isEmpty();
        vid = videoId;
        final int g = ++gen;
        int h = Math.max(root.getHeight(), a.getResources().getDisplayMetrics().heightPixels);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) panel.getLayoutParams();
        lp.height = Math.round(h * HEIGHT_FRAC) + navInset;
        panel.setLayoutParams(lp);
        root.setVisibility(View.VISIBLE);
        scrim.setAlpha(0f);
        panel.setTranslationY(lp.height);
        animating = true;
        panel.animate().translationY(0).setDuration(280).setInterpolator(new DecelerateInterpolator(1.6f))
                .setListener(new AnimatorListenerAdapter() { @Override public void onAnimationEnd(Animator an) { animating = false; panel.animate().setListener(null); } }).start();
        scrim.animate().alpha(1f).setDuration(240).start();

        if (!same) {
            rows.clear(); adapter.notifyDataSetChanged();
            title.setText("Comments");
            List<String[]> c = CACHE.get(videoId);
            if (c != null) { fill(c); return; }
            status.setText("Loading…"); status.setVisibility(View.VISIBLE);
            final Context app = a.getApplicationContext();
            new Thread(() -> {
                try {
                    final List<String[]> res = Auth.comments(app, videoId);
                    synchronized (CACHE) { CACHE.put(videoId, res); }
                    a.runOnUiThread(() -> { if (g == gen && !a.isDestroyed()) fill(res); });
                } catch (Throwable e) {
                    a.runOnUiThread(() -> { if (g == gen && !a.isDestroyed()) { status.setText("Comments unavailable"); status.setVisibility(View.VISIBLE); } });
                }
            }).start();
        }
    }

    private void fill(List<String[]> res) {
        rows.clear(); rows.addAll(res); adapter.notifyDataSetChanged();
        list.setSelection(0);
        title.setText(res.isEmpty() ? "Comments" : "Comments  " + res.size() + (res.size() >= 20 ? "+" : ""));
        status.setText(res.isEmpty() ? "No comments yet" : "");
        status.setVisibility(res.isEmpty() ? View.VISIBLE : View.GONE);
        Fonts.apply(root);
    }

    void dismiss() {
        if (!open) return;
        slideOut(panel.getTranslationY());
    }

    private void slideOut(float from) {
        open = false; animating = true; gen++;
        long dur = Math.max(140, Math.round(230 * (1f - from / Math.max(1f, panel.getHeight()))));
        panel.animate().translationY(panel.getHeight()).setDuration(dur).setInterpolator(new AccelerateInterpolator(1.2f))
                .setListener(new AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(Animator an) {
                        animating = false; panel.animate().setListener(null);
                        if (!open) root.setVisibility(View.GONE);
                    }
                }).start();
        scrim.animate().alpha(0f).setDuration(dur).start();
    }

    /** Panel yang bisa ditarik ke bawah untuk menutup. Jarak tarik dihitung dari koordinat layar (raw), jadi tidak terpengaruh panel yang ikut bergeser. */
    private final class Panel extends LinearLayout {
        View dragZone; ListView list;
        private float downRaw, startRaw;
        private boolean dragging, fromHead;
        private VelocityTracker vt;
        private final int slop = ViewConfiguration.get(a).getScaledTouchSlop();

        Panel(Context c) { super(c); }

        private boolean inHead(MotionEvent e) { return dragZone != null && e.getY() <= dragZone.getBottom(); }

        private void track(MotionEvent e) { if (vt != null) vt.addMovement(e); }

        private void endTrack() { if (vt != null) { vt.recycle(); vt = null; } }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRaw = e.getRawY(); dragging = false; fromHead = inHead(e);
                    endTrack(); vt = VelocityTracker.obtain(); track(e);
                    break;
                case MotionEvent.ACTION_MOVE: {
                    track(e);
                    float dy = e.getRawY() - downRaw;
                    boolean atTop = list == null || !list.canScrollVertically(-1);
                    if (!dragging && dy > slop && (fromHead || atTop)) {
                        dragging = true; startRaw = e.getRawY();   // mulai dari titik ini supaya tidak melompat
                        return true;
                    }
                    break;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    endTrack();
                    break;
            }
            return false;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            track(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRaw = e.getRawY(); fromHead = inHead(e);
                    if (vt == null) { vt = VelocityTracker.obtain(); track(e); }
                    return true;   // bagian panel yang tidak punya anak penerima sentuh: tetap ikut bisa ditarik
                case MotionEvent.ACTION_MOVE: {
                    float dy = e.getRawY() - downRaw;
                    if (!dragging && dy > slop) { dragging = true; startRaw = e.getRawY(); }
                    if (!dragging) return true;
                    float t = Math.max(0f, e.getRawY() - startRaw);
                    setTranslationY(t);
                    scrim.setAlpha(Math.max(0f, 1f - t / Math.max(1f, getHeight())));
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    float vy = 0;
                    if (vt != null) { vt.computeCurrentVelocity(1000); vy = vt.getYVelocity(); }
                    endTrack();
                    boolean was = dragging; dragging = false;
                    if (!was) return true;
                    boolean close = e.getActionMasked() == MotionEvent.ACTION_UP
                            && (getTranslationY() > getHeight() * 0.28f || vy > 1100);
                    if (close) slideOut(getTranslationY());
                    else {
                        animate().translationY(0).setDuration(200).setInterpolator(new DecelerateInterpolator()).start();
                        scrim.animate().alpha(1f).setDuration(200).start();
                    }
                    return true;
                }
            }
            return true;
        }
    }
}
