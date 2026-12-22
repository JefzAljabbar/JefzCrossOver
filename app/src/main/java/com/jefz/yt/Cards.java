package com.jefz.yt;

import android.app.Activity;
import android.graphics.Outline;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.*;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.RoundedCorners;
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions;


import java.util.Locale;

/** Kartu kaca + helper blur latar. */
public final class Cards {
    private Cards() { }

    static String one(double v) {
        String s = String.format(Locale.US, "%.1f", v);
        return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
    }

    public static String count(long n) {
        if (n < 0) return "";
        if (n >= 1_000_000_000L) return one(n / 1e9) + "B";
        if (n >= 1_000_000L) return one(n / 1e6) + "M";
        if (n >= 1000) return one(n / 1e3) + "K";
        return String.valueOf(n);
    }

    public static String dur(long s) {
        if (s <= 0) return "";
        long h = s / 3600, m = (s % 3600) / 60, x = s % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, x) : String.format(Locale.US, "%d:%02d", m, x);
    }

    /** Isi ImageView dengan versi blur (diperkecil lalu dihaluskan) + transisi halus. */
    public static void blur(Activity a, String url, ImageView iv) {
        if (url == null || url.isEmpty()) return;
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setColorFilter(0x880A0A0A, PorterDuff.Mode.SRC_OVER);
        Glide.with(a).load(url).override(20, 12).centerCrop()
                .transition(DrawableTransitionOptions.withCrossFade(500)).into(iv);
    }

    /** Sama seperti blur(), tapi juga menghitung warna aksen dari gambarnya (untuk latar Home). */
    public static void blurAccent(Activity a, String url, ImageView iv) {
        if (url == null || url.isEmpty()) return;
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setColorFilter(0x880A0A0A, PorterDuff.Mode.SRC_OVER);
        Glide.with(a).load(url).override(20, 12).centerCrop()
                .listener(new com.bumptech.glide.request.RequestListener<android.graphics.drawable.Drawable>() {
                    @Override public boolean onLoadFailed(com.bumptech.glide.load.engine.GlideException e, Object m,
                            com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> t, boolean f) { return false; }
                    @Override public boolean onResourceReady(android.graphics.drawable.Drawable r, Object m,
                            com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> t,
                            com.bumptech.glide.load.DataSource ds, boolean f) {
                        if (r instanceof android.graphics.drawable.BitmapDrawable) Ambient.accentFrom(((android.graphics.drawable.BitmapDrawable) r).getBitmap());
                        return false;
                    }
                })
                .transition(DrawableTransitionOptions.withCrossFade(500)).into(iv);
    }

    /**
     * Mix/playlist = FOLDER: thumbnail ada di dalam kartu (bingkai), dan di belakangnya masih ada 2 kartu lagi yang menyembul
     * di atas. Tinggi tambahan = 2 * stepDp. Dua kartu belakang berisi potongan thumbnail yang sama (redup).
     */
    static void layers(Activity a, FrameLayout tf, float d, int stepDp, String thumb) {
        int step = Math.round(stepDp * d);
        int n = Math.max(4, Math.round(stepDp * 0.6f * d));   // bingkai kartu depan di sekeliling thumbnail
        tf.setPadding(n, step * 2 + n, n, n);
        tf.setClipToPadding(false); tf.setClipChildren(false);
        int base = JTheme.text() & 0x00FFFFFF;   // warna mengikuti tema (putih di tema gelap, hitam di tema terang)
        int[] fill = {0x66, 0xA0, 0xE0};         // kartu belakang -> tengah -> depan: makin ke depan makin pekat
        float[] inset = {2.4f, 1.2f};
        float rad = 12 * d;
        int stroke = Math.max(2, Math.round(1.5f * d));
        for (int i = 0; i < 3; i++) {
            View v = new View(a);
            GradientDrawable g = new GradientDrawable();
            g.setColor((fill[i] << 24) | base);
            g.setStroke(stroke, 0xFF000000 | (i == 2 ? 0x222222 : 0x555555));   // garis pemisah gelap antar kartu
            g.setCornerRadius(rad);
            v.setBackground(g);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -1);
            if (i < 2) {
                int m = Math.round(inset[i] * step) - n;
                lp.setMargins(m, (i - 2) * step, m, -n);   // relatif terhadap kotak berpadding: tampil di area padding atas
            } else lp.setMargins(-n, 0, -n, -n);            // kartu depan = bingkai thumbnail
            tf.addView(v, lp);
        }
    }

    /** Lencana kecil di pojok kanan bawah thumbnail (durasi / Mix). */
    static void badge(Activity a, FrameLayout tf, String text, float d) {
        TextView b = new TextView(a);
        b.setText(text); b.setTextColor(0xFFFFFFFF); b.setTextSize(11);
        b.setPadding(Math.round(5 * d), Math.round(1 * d), Math.round(5 * d), Math.round(1 * d));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xCC000000); g.setCornerRadius(5 * d);
        b.setBackground(g);
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        bp.setMargins(0, 0, Math.round(6 * d), Math.round(6 * d));
        tf.addView(b, bp);
    }

    public static View card(Activity a, Video it, float d) {
        FrameLayout f = new FrameLayout(a);
        f.setBackgroundColor(0x22121212);
        final float r = 18 * d;
        f.setClipToOutline(true);
        f.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r); }
        });
        ImageView bg = new ImageView(a);
        blur(a, it.art(), bg);
        bg.setColorFilter(0xB0050505, PorterDuff.Mode.SRC_OVER);   // lebih gelap dari blur latar biasa
        bg.setAlpha(0.55f);
        f.addView(bg, new FrameLayout.LayoutParams(-1, -1));
        View shine = new View(a);
        shine.setBackground(Net.paneAccent(18, d));   // sudah digelapkan di Net.tintPane
        f.addView(shine, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = Math.round(8 * d);
        c.setPadding(p, p, p, p);
        FrameLayout tf = new FrameLayout(a);
        boolean isP = it.isMix();
        if (isP) layers(a, tf, d, 10, it.thumb);
        ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        tf.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        if (!it.art().isEmpty())
            Glide.with(a).load(it.art()).transform(new RoundedCorners(Math.round(12 * d)))
                    .transition(DrawableTransitionOptions.withCrossFade(250)).into(iv);
        if (isP) {
            TextView mb = new TextView(a);
            mb.setText(it.meta.isEmpty() ? it.kind() : it.kind() + " • " + it.meta);
            mb.setTextColor(JTheme.text()); mb.setTextSize(11);
            mb.setPadding(Math.round(7 * d), Math.round(2 * d), Math.round(7 * d), Math.round(2 * d));
            GradientDrawable g2 = new GradientDrawable();
            g2.setColor(0xCC000000); g2.setCornerRadius(6 * d);
            mb.setBackground(g2);
            FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
            mp.setMargins(0, 0, Math.round(8 * d), Math.round(8 * d));
            tf.addView(mb, mp);
        }
        if (!it.dur.isEmpty() && !isP) {   // untuk Mix/playlist 'dur' berisi id video, jangan ditampilkan
            TextView b = new TextView(a);
            b.setText(it.dur); b.setTextColor(JTheme.text()); b.setTextSize(11);
            b.setPadding(Math.round(6 * d), Math.round(2 * d), Math.round(6 * d), Math.round(2 * d));
            GradientDrawable g = new GradientDrawable();
            g.setColor(0xCC000000); g.setCornerRadius(6 * d);
            b.setBackground(g);
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
            bp.setMargins(0, 0, p, p);
            tf.addView(b, bp);
        }
        int w = a.getResources().getDisplayMetrics().widthPixels - Math.round(56 * d);
        c.addView(tf, new LinearLayout.LayoutParams(-1, w * 9 / 16 + (isP ? Math.round(24 * d) : 0)));
        TextView t = new TextView(a);
        t.setText(it.title); t.setTextColor(JTheme.text()); t.setTextSize(15);
        Fonts.bold(t);
        t.setMaxLines(2); t.setPadding(p / 2, p, p / 2, 0);
        c.addView(t);
        TextView s = new TextView(a);
        s.setText(it.channel + (it.meta.isEmpty() ? "" : " • " + it.meta));
        s.setTextColor(JTheme.sub()); s.setTextSize(12); s.setMaxLines(1);
        s.setPadding(p / 2, 2, p / 2, 0);
        c.addView(s);
        f.addView(c, new FrameLayout.LayoutParams(-1, -2));

        GradientDrawable fg = new GradientDrawable();
        fg.setCornerRadius(r);
        fg.setStroke(Math.max(1, Math.round(d)), 0x2EFFFFFF);
        f.setForeground(fg);
        Motion.press(f);
        return f;
    }

    /** Baris Shorts geser ke samping. */
    static HorizontalScrollView shelf(Activity a, java.util.List<Video> l, float d) {
        HorizontalScrollView h = new HorizontalScrollView(a);
        h.setHorizontalScrollBarEnabled(false);
        LinearLayout r = new LinearLayout(a);
        r.setPadding(Math.round(4 * d), 0, Math.round(4 * d), 0);
        int w = Math.round(132 * d);
        final java.util.List<Video> q = new java.util.ArrayList<>(l);
        for (int i = 0; i < q.size(); i++) {
            final int idx = i;
            final Video it = q.get(i);
            LinearLayout c = new LinearLayout(a);
            c.setOrientation(LinearLayout.VERTICAL);
            ImageView iv = new ImageView(a);
            if (!it.art().isEmpty()) Glide.with(a).load(it.art())
                    .transform(new com.bumptech.glide.load.resource.bitmap.CenterCrop(), new RoundedCorners(Math.round(12 * d))).into(iv);
            c.addView(iv, new LinearLayout.LayoutParams(w, w * 16 / 9));
            TextView t = new TextView(a);
            t.setText(it.title); t.setTextColor(JTheme.text()); t.setTextSize(12); t.setMaxLines(2);
            t.setPadding(0, Math.round(4 * d), 0, 0);
            c.addView(t, new LinearLayout.LayoutParams(w, -2));
            if (!it.meta.isEmpty()) {
                TextView m = new TextView(a);
                m.setText(it.meta); m.setTextColor(JTheme.sub()); m.setTextSize(11); m.setMaxLines(1);
                c.addView(m, new LinearLayout.LayoutParams(w, -2));
            }
            c.setOnClickListener(v -> Nav.open(a, it, q, idx));
            Motion.press(c);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = Math.round(8 * d);
            r.addView(c, lp);
        }
        h.addView(r);
        return h;
    }

    /** Baris ringkas: thumbnail kiri, teks kanan (riwayat, playlist, antrean). */
    public static View row(Activity a, Video it, float d, boolean hi) {
        int p = Math.round(8 * d);
        LinearLayout r = new LinearLayout(a);
        r.setPadding(p, p / 2, p, p / 2);
        if (hi) r.setBackgroundColor(0x33FFFFFF);
        Motion.press(r);
        if (it.type.equals("c")) {   // baris channel: logo bulat + nama
            r.setGravity(Gravity.CENTER_VERTICAL);
            ImageView av = new ImageView(a);
            r.addView(av, new LinearLayout.LayoutParams(Math.round(56 * d), Math.round(56 * d)));
            if (!it.thumb.isEmpty()) Glide.with(a).load(it.thumb).transform(new com.bumptech.glide.load.resource.bitmap.CircleCrop()).into(av);
            TextView nm = new TextView(a);
            nm.setText(it.title); nm.setTextColor(JTheme.text()); nm.setTextSize(15); nm.setSingleLine(true);
            nm.setPadding(Math.round(14 * d), 0, 0, 0);
            r.addView(nm, new LinearLayout.LayoutParams(0, -2, 1f));
            return r;
        }
        FrameLayout tf = new FrameLayout(a);
        boolean isP = it.isMix();
        if (isP) layers(a, tf, d, 6, it.thumb);
        ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        tf.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        if (!it.art().isEmpty())
            Glide.with(a).load(it.art()).transform(new RoundedCorners(Math.round(8 * d))).into(iv);
        String bt = isP ? it.kind() : it.dur;
        if (!bt.isEmpty()) {
            TextView b = new TextView(a);
            b.setText(bt); b.setTextColor(JTheme.text()); b.setTextSize(11);
            b.setPadding(Math.round(5 * d), Math.round(1 * d), Math.round(5 * d), Math.round(1 * d));
            GradientDrawable g = new GradientDrawable();
            g.setColor(0xCC000000); g.setCornerRadius(5 * d);
            b.setBackground(g);
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
            bp.setMargins(0, 0, p / 2, p / 2);
            tf.addView(b, bp);
        }
        r.addView(tf, new LinearLayout.LayoutParams(Math.round(160 * d), Math.round(90 * d) + (isP ? Math.round(16 * d) : 0)));
        LinearLayout tx = new LinearLayout(a);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(p + 2, 0, 0, 0);
        TextView t = new TextView(a);
        t.setText(it.title); t.setTextColor(JTheme.text()); t.setTextSize(14); t.setMaxLines(3);
        tx.addView(t);
        TextView s = new TextView(a);
        s.setText(it.channel); s.setTextColor(JTheme.sub()); s.setTextSize(12); s.setMaxLines(1);
        s.setPadding(0, Math.round(4 * d), 0, 0);
        tx.addView(s);
        if (!it.meta.isEmpty()) {
            TextView m = new TextView(a);
            m.setText(it.meta); m.setTextColor(JTheme.sub()); m.setTextSize(12); m.setMaxLines(1);
            tx.addView(m);
        }
        r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
        return r;
    }
}
