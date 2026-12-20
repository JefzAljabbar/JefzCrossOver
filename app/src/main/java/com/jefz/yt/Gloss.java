package com.jefz.yt;

import android.graphics.*;

/** Kapsul "glossy" untuk slider & toggle: isi gradasi aksen + pita terang di separuh bawah + bingkai terang + knob bulat putih-kebiruan.
 *  Bagian yang belum terisi digambar versi redup; bagian terisi dipotong sampai posisi knob. */
final class Gloss {
    private Gloss() { }

    static int shade(int c, float f) {
        return 0xFF000000 | ((int) (((c >> 16) & 255) * f) << 16) | ((int) (((c >> 8) & 255) * f) << 8) | (int) ((c & 255) * f);
    }

    static int lift(int c, float f) {
        int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
        return 0xFF000000 | ((int) (r + (255 - r) * f) << 16) | ((int) (g + (255 - g) * f) << 8) | (int) (b + (255 - b) * f);
    }

    private static final Paint P = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path CAP = new Path(), BAND = new Path();
    private static final RectF RF = new RectF();

    /** Satu lapis kapsul (lebar w, tinggi h) dengan warna kiri/kanan, bingkai, dan kekuatan pita terang. */
    private static void body(Canvas c, float w, float h, float d, int cl, int cr, int rimA, int rimB, int bandAlpha) {
        float r = h / 2f, pad = 2.2f * d;
        RF.set(0, 0, w, h);
        CAP.reset(); CAP.addRoundRect(RF, r, r, Path.Direction.CW);
        P.setStyle(Paint.Style.FILL);
        P.setShader(new LinearGradient(0, 0, w, 0, cl, cr, Shader.TileMode.CLAMP));
        c.drawPath(CAP, P);
        P.setShader(null);
        // pita terang di separuh bawah, ujung kanan membulat (seperti contoh)
        c.save();
        c.clipPath(CAP);
        float bl = r, bt = h * 0.5f, bb = h - pad * 1.5f, br = w - pad * 1.5f, rad = (bb - bt) * 0.5f;
        BAND.reset();
        RF.set(bl, bt, br, bb);
        BAND.addRoundRect(RF, new float[]{0, 0, rad, rad, rad, rad, 0, 0}, Path.Direction.CW);
        P.setColor((bandAlpha << 24) | 0x00FFFFFF);
        c.drawPath(BAND, P);
        c.restore();
        // bingkai
        float sw = 1.8f * d;
        RF.set(sw / 2, sw / 2, w - sw / 2, h - sw / 2);
        P.setStyle(Paint.Style.STROKE); P.setStrokeWidth(sw);
        P.setShader(new LinearGradient(0, 0, w, 0, rimA, rimB, Shader.TileMode.CLAMP));
        c.drawRoundRect(RF, r - sw / 2, r - sw / 2, P);
        P.setShader(null);
        P.setStyle(Paint.Style.FILL);
    }

    /** Gambar kapsul + knob. fill 0..1 = posisi knob / bagian terisi. Kanvas sudah di-translate ke pojok kiri atas kapsul. */
    static void draw(Canvas c, float w, float h, float fill, int accent, float d) {
        float r = h / 2f, pad = 2.2f * d, kr = r - pad;
        float kx = r + (w - 2 * r) * Math.max(0f, Math.min(1f, fill));
        // belum terisi: redup
        body(c, w, h, d, shade(accent, 0.22f), shade(accent, 0.34f), (0x88 << 24) | (lift(accent, 0.25f) & 0xFFFFFF), (0x88 << 24) | (lift(accent, 0.4f) & 0xFFFFFF), 0x16);
        // terisi: penuh warna, dipotong di knob
        c.save();
        c.clipRect(0, 0, fill >= 0.999f ? w : kx, h);
        body(c, w, h, d, shade(accent, 0.55f), lift(accent, 0.08f), lift(accent, 0.45f), lift(accent, 0.8f), 0x45);
        c.restore();
        // knob
        float cy = h / 2f;
        P.setColor(0x40000000);
        c.drawCircle(kx, cy + 1.2f * d, kr, P);
        P.setColor(0xFFFFFFFF);
        c.drawCircle(kx, cy, kr, P);
        P.setColor(0xFFCFE3F0);
        c.drawCircle(kx, cy, kr - 1.6f * d, P);
        P.setShader(new LinearGradient(kx - kr, cy - kr, kx + kr, cy + kr, 0xFFFFFFFF, 0xFFBFD6E6, Shader.TileMode.CLAMP));
        c.drawCircle(kx, cy, kr - 2.8f * d, P);
        P.setShader(null);
    }
}
