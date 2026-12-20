package com.jefz.yt;

import android.graphics.*;
import android.view.View;
import android.widget.ImageView;

import java.util.List;

/** Blur "kaca": isi di belakang bar digambar ke bitmap kecil lalu dikaburkan. */
final class Blur {
    private Blur() { }
    static boolean enabled = true;

    /** Bitmap blur untuk wilayah layar [top, top+h). fade=true: gelap + memudar ke transparan di bawah (tanpa tepi solid). */
    static Bitmap bitmap(List<View> srcs, int top, int h, int w, boolean fade) { return bitmapRect(srcs, 0, top, w, h, fade); }

    static Bitmap bitmapRect(List<View> srcs, int left, int top, int w, int h, boolean fade) {
        final int S = 6;
        int bw = Math.max(2, w / S), bh = Math.max(2, h / S);
        Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(JTheme.bg());
        c.scale(bw / (float) w, bh / (float) h);
        c.translate(-left, -top);
        int[] vl = new int[2];
        for (View v : srcs) {
            if (v == null || v.getVisibility() != View.VISIBLE || v.getWidth() == 0) continue;
            int sc = c.save();
            v.getLocationOnScreen(vl);
            c.translate(vl[0], vl[1]);
            if (v.getAlpha() < 1f) c.saveLayerAlpha(null, (int) (v.getAlpha() * 255));
            try { v.draw(c); } catch (Throwable ignored) { }
            c.restoreToCount(sc);
        }
        int[] a = new int[bw * bh], b = new int[bw * bh];
        bmp.getPixels(a, 0, bw, 0, 0, bw, bh);
        for (int i = 0; i < 2; i++) { pass(a, b, bw, bh, 2, true); pass(b, a, bw, bh, 2, false); }
        if (fade) {
            for (int y = 0; y < bh; y++) {
                float t = bh <= 1 ? 0 : y / (float) (bh - 1);
                float f = t < 0.45f ? 1f : Math.max(0f, 1f - (t - 0.45f) / 0.55f);
                f = f * f * (3 - 2 * f);   // halus
                for (int x = 0; x < bw; x++) {
                    int p = a[y * bw + x];
                    int r = (int) (((p >> 16) & 255) * 0.45f), g = (int) (((p >> 8) & 255) * 0.45f), bl = (int) ((p & 255) * 0.45f);
                    a[y * bw + x] = ((int) (255 * f) << 24) | (r << 16) | (g << 8) | bl;
                }
            }
        }
        bmp.setPixels(a, 0, bw, 0, 0, bw, bh);
        return bmp;
    }

    /** Blur dari beberapa view yang anak langsung satu induk (posisi = left/top-nya, translasi induk diabaikan); tanpa penggelap. */
    static Bitmap bitmapLocal(List<View> srcs, int w, int h) {
        final int S = 6;
        int bw = Math.max(2, w / S), bh = Math.max(2, h / S);
        Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(0xFF101010);
        c.scale(bw / (float) w, bh / (float) h);
        for (View v : srcs) {
            if (v == null || v.getVisibility() != View.VISIBLE || v.getWidth() == 0) continue;
            int sc = c.save();
            c.translate(v.getLeft(), v.getTop());
            if (v.getAlpha() < 1f) c.saveLayerAlpha(null, (int) (v.getAlpha() * 255));
            try { v.draw(c); } catch (Throwable ignored) { }
            c.restoreToCount(sc);
        }
        int[] a = new int[bw * bh], b = new int[bw * bh];
        bmp.getPixels(a, 0, bw, 0, 0, bw, bh);
        for (int i = 0; i < 2; i++) { pass(a, b, bw, bh, 2, true); pass(b, a, bw, bh, 2, false); }
        bmp.setPixels(a, 0, bw, 0, 0, bw, bh);
        return bmp;
    }

    /** Kaburkan bitmap kecil di tempat (box blur dua kali). */
    static void blurInPlace(Bitmap bmp, int r) {
        int bw = bmp.getWidth(), bh = bmp.getHeight();
        int[] a = new int[bw * bh], b = new int[bw * bh];
        bmp.getPixels(a, 0, bw, 0, 0, bw, bh);
        for (int i = 0; i < 2; i++) { pass(a, b, bw, bh, r, true); pass(b, a, bw, bh, r, false); }
        bmp.setPixels(a, 0, bw, 0, 0, bw, bh);
    }

    static void render(List<View> srcs, int top, int h, int w, ImageView target) {
        if (w <= 0 || h <= 0) return;
        target.setImageBitmap(bitmap(srcs, top, h, w, false));
    }

    private static void pass(int[] src, int[] dst, int w, int h, int r, boolean horiz) {
        int lines = horiz ? h : w, len = horiz ? w : h;
        for (int line = 0; line < lines; line++) {
            for (int i = 0; i < len; i++) {
                int a = 0, rr = 0, g = 0, bb = 0, n = 0;
                for (int k = -r; k <= r; k++) {
                    int j = i + k;
                    if (j < 0 || j >= len) continue;
                    int p = horiz ? src[line * w + j] : src[j * w + line];
                    a += p >>> 24; rr += (p >> 16) & 255; g += (p >> 8) & 255; bb += p & 255; n++;
                }
                int o = ((a / n) << 24) | ((rr / n) << 16) | ((g / n) << 8) | (bb / n);
                if (horiz) dst[line * w + i] = o; else dst[i * w + line] = o;
            }
        }
    }

    /** Hasil blur satu bar (dipakai bersama oleh semua bubble di dalamnya). */
    static final class Src {
        Bitmap bmp; int left, top, w, h;
        void set(Bitmap b, int t, int ww, int hh) { bmp = b; left = 0; top = t; w = ww; h = hh; }
        void setRect(Bitmap b, int l, int t, int ww, int hh) { bmp = b; left = l; top = t; w = ww; h = hh; }
    }

    /** Latar bubble: menampilkan bagian blur yang tepat di belakang view-nya, dipotong bentuk bubble.
     *  anchor != null: posisi dihitung relatif ke anchor (induk halaman yang ikut bergeser), bukan ke layar.
     *  plain: hanya blur + kilap tipis (tanpa penggelap dan tanpa warna aksen). */
    static final class Glass extends android.graphics.drawable.Drawable {
        private final View v, anchor; private final Src s; private final float r; private final int tint; private final boolean plain;
        private final Paint bp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(), ap = new Paint(), sp = new Paint(Paint.ANTI_ALIAS_FLAG), dim = new Paint(), xp = new Paint();
        private final Path path = new Path();
        private final RectF rf = new RectF();
        private final Rect src = new Rect();
        private final int[] loc = new int[2];
        /** Warna isian tambahan di atas blur (0 = tidak ada); dipakai mis. untuk tombol suka yang aktif. */
        int extra;

        Glass(View view, Src source, float radius, int tintColor, int strokeColor, float strokeW) {
            this(view, source, radius, tintColor, strokeColor, strokeW, null, false);
        }

        Glass(View view, Src source, float radius, int tintColor, int strokeColor, float strokeW, View anchorView, boolean plainStyle) {
            v = view; s = source; r = radius; tint = tintColor; anchor = anchorView; plain = plainStyle;
            tp.setColor(tintColor);
            dim.setColor(0x38000000);
            sp.setStyle(Paint.Style.STROKE); sp.setColor(strokeColor); sp.setStrokeWidth(Math.max(1f, strokeW));
        }

        private void where() {
            if (anchor == null) { v.getLocationOnScreen(loc); return; }
            int x = 0, y = 0;
            View cur = v;
            while (cur != null && cur != anchor) {
                x += cur.getLeft(); y += cur.getTop();
                android.view.ViewParent pr = cur.getParent();
                cur = pr instanceof View ? (View) pr : null;
            }
            loc[0] = x; loc[1] = y;
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            rf.set(b.left + 0.5f, b.top + 0.5f, b.right - 0.5f, b.bottom - 0.5f);
            path.reset(); path.addRoundRect(rf, r, r, Path.Direction.CW);
            c.save();
            c.clipPath(path);
            Bitmap bm = s.bmp;
            if (enabled && bm != null && s.w > 0 && s.h > 0) {
                where();
                float sx = bm.getWidth() / (float) s.w, sy = bm.getHeight() / (float) s.h;
                int l = Math.max(0, (int) ((loc[0] - s.left) * sx)), t = Math.max(0, (int) ((loc[1] - s.top) * sy));
                int rr = Math.min(bm.getWidth(), Math.max(l + 1, (int) ((loc[0] - s.left + b.width()) * sx)));
                int bb = Math.min(bm.getHeight(), Math.max(t + 1, (int) ((loc[1] - s.top + b.height()) * sy)));
                if (t < bm.getHeight() && l < bm.getWidth()) { src.set(l, t, rr, bb); c.drawBitmap(bm, src, b, bp); }
            }
            c.drawRect(rf, tp);
            if (extra != 0) { xp.setColor(extra); c.drawRect(rf, xp); }
            int ac = 0;
            if (!plain) {
                c.drawRect(rf, dim);   // peredam: bubble tidak ikut menyala bila latarnya terang
                ac = Ambient.accent() & 0xFFFFFF;
                ap.setColor(ac | 0x14000000);
                c.drawRect(rf, ap);
            }
            c.restore();
            int oc = sp.getColor();
            if (!plain) sp.setColor(ac | 0x4D000000);
            c.drawRoundRect(rf, r, r, sp);
            sp.setColor(oc);
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
