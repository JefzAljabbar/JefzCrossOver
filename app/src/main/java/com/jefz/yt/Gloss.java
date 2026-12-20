package com.jefz.yt;

import android.graphics.*;

/** Kapsul glossy bergradasi (sesuai contoh): isi gradasi dua rona, pita terang membulat di separuh bawah,
 *  bingkai tipis ganda (terang luar + gelap dalam, juga bergradasi), knob bulat: cincin putih + inti putih-kebiruan + bayangan. */
final class Gloss {
    private Gloss() { }

    static int shade(int c, float f) {
        return 0xFF000000 | ((int) (((c >> 16) & 255) * f) << 16) | ((int) (((c >> 8) & 255) * f) << 8) | (int) ((c & 255) * f);
    }

    static int lift(int c, float f) {
        int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
        return 0xFF000000 | ((int) (r + (255 - r) * f) << 16) | ((int) (g + (255 - g) * f) << 8) | (int) (b + (255 - b) * f);
    }

    /** Geser rona (derajat), atur kejenuhan & kecerahan. */
    static int hue(int c, float deg, float sMul, float vMul) {
        float[] h = new float[3];
        Color.colorToHSV(c, h);
        h[0] = (h[0] + deg + 360f) % 360f;
        h[1] = Math.max(0f, Math.min(1f, h[1] * sMul));
        h[2] = Math.max(0f, Math.min(1f, h[2] * vMul));
        return Color.HSVToColor(h);
    }

    private static final Paint P = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path CAP = new Path();
    private static final RectF RF = new RectF(), RB = new RectF();

    /** Satu lapis kapsul. dim=true: versi belum terisi (gelap, pudar). */
    private static void body(Canvas c, float w, float h, float d, int a, boolean dim) {
        float r = h / 2f, pad = 2.4f * d;
        int cl = hue(a, -22f, 0.95f, 1.0f), cr = hue(a, 38f, 1.0f, 0.42f);   // kiri terang hangat -> kanan gelap dingin
        int rimA = lift(hue(a, -30f, 0.8f, 1f), 0.55f), rimB = lift(hue(a, 55f, 1f, 0.9f), 0.35f);
        if (dim) { cl = shade(cl, 0.34f); cr = shade(cr, 0.55f); rimA = shade(rimA, 0.6f); rimB = shade(rimB, 0.6f); }
        RF.set(0, 0, w, h);
        CAP.reset(); CAP.addRoundRect(RF, r, r, Path.Direction.CW);
        // isi
        P.setStyle(Paint.Style.FILL);
        P.setShader(new LinearGradient(0, 0, w, 0, cl, cr, Shader.TileMode.CLAMP));
        c.drawPath(CAP, P);
        // kilau atas halus
        P.setShader(new LinearGradient(0, 0, 0, h * 0.5f, 0x26FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawPath(CAP, P);
        P.setShader(null);
        // pita terang separuh bawah (kedua ujung membulat)
        float bt = h * 0.52f, bb = h - pad * 1.2f, bl = pad * 1.4f, br = w - pad * 1.4f;
        if (br > bl + 4) {
            RB.set(bl, bt, br, bb);
            float rr = (bb - bt) / 2f;
            P.setShader(new LinearGradient(bl, 0, br, 0, dim ? 0x22FFFFFF : 0x66FFFFFF, dim ? 0x0DFFFFFF : 0x30FFFFFF, Shader.TileMode.CLAMP));
            c.drawRoundRect(RB, rr, rr, P);
            P.setShader(null);
        }
        // bingkai dalam gelap tipis
        float s1 = 1.1f * d;
        RF.set(s1 * 2.2f, s1 * 2.2f, w - s1 * 2.2f, h - s1 * 2.2f);
        P.setStyle(Paint.Style.STROKE); P.setStrokeWidth(s1);
        P.setColor(dim ? 0x33000000 : 0x40000000);
        c.drawRoundRect(RF, r - s1 * 2.2f, r - s1 * 2.2f, P);
        // bingkai luar terang bergradasi
        float s2 = 1.9f * d;
        RF.set(s2 / 2, s2 / 2, w - s2 / 2, h - s2 / 2);
        P.setStrokeWidth(s2);
        P.setShader(new LinearGradient(0, 0, w, 0, rimA, rimB, Shader.TileMode.CLAMP));
        c.drawRoundRect(RF, r - s2 / 2, r - s2 / 2, P);
        P.setShader(null);
        P.setStyle(Paint.Style.FILL);
    }

    /** Gambar kapsul + knob. fill 0..1 = posisi knob. Kanvas sudah di-translate ke pojok kiri atas kapsul. */
    static void draw(Canvas c, float w, float h, float fill, int accent, float d) {
        float r = h / 2f, pad = 2.4f * d, kr = r - pad;
        float kx = r + (w - 2 * r) * Math.max(0f, Math.min(1f, fill));
        float cy = h / 2f;
        body(c, w, h, d, accent, true);
        c.save();
        c.clipRect(0, 0, fill >= 0.999f ? w : kx, h);
        body(c, w, h, d, accent, false);
        c.restore();
        // cincin gelap tempat knob duduk
        P.setStyle(Paint.Style.STROKE); P.setStrokeWidth(1.4f * d);
        P.setShader(new LinearGradient(kx - kr, 0, kx + kr, 0, 0x55000000, 0x22000000, Shader.TileMode.CLAMP));
        c.drawCircle(kx, cy, kr + 0.8f * d, P);
        P.setShader(null); P.setStyle(Paint.Style.FILL);
        // bayangan
        P.setColor(0x55000000);
        c.drawCircle(kx - 0.6f * d, cy + 1.6f * d, kr, P);
        // cincin putih luar
        P.setShader(new LinearGradient(kx - kr, cy - kr, kx + kr, cy + kr, 0xFFFFFFFF, 0xFFE4EEF5, Shader.TileMode.CLAMP));
        c.drawCircle(kx, cy, kr, P);
        // inti putih-kebiruan (gradasi diagonal) + sorot
        float ir = kr - 3.2f * d;
        P.setShader(new LinearGradient(kx - ir, cy - ir, kx + ir, cy + ir, 0xFFF4FAFD, 0xFFB5D2E4, Shader.TileMode.CLAMP));
        c.drawCircle(kx, cy, ir, P);
        P.setShader(new RadialGradient(kx - ir * 0.35f, cy - ir * 0.4f, ir * 0.8f, 0x99FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawCircle(kx, cy, ir, P);
        P.setShader(null);
    }
}
