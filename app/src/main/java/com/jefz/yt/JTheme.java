package com.jefz.yt;

import android.content.Context;

/** Definisi tema: Putih, Gelap, Hitam, dan Glasses Blur Water. */
final class JTheme {
    final String id, name, desc;
    final int bg;          // warna latar dasar
    final int text;        // teks utama
    final int sub;         // teks sekunder
    final int accent;      // warna chip aktif
    final int onAccent;    // teks di atas chip aktif
    final int paneFill;    // isi panel kaca
    final int paneStroke;  // garis tepi panel kaca
    final int[] blobs;     // 5 warna gumpalan latar beranimasi
    final boolean light;

    JTheme(String id, String name, String desc, int bg, int text, int sub, int accent, int onAccent,
           int paneFill, int paneStroke, int[] blobs, boolean light) {
        this.id = id; this.name = name; this.desc = desc;
        this.bg = bg; this.text = text; this.sub = sub;
        this.accent = accent; this.onAccent = onAccent;
        this.paneFill = paneFill; this.paneStroke = paneStroke;
        this.blobs = blobs; this.light = light;
    }

    public static final JTheme WHITE = new JTheme(Prefs.THEME_WHITE, "Putih", "Terang, bersih",
        0xFFF4F5F8, 0xFF111111, 0xFF55585F, 0xFF111111, 0xFFFFFFFF,
        0x14000000, 0x33000000,
        new int[] {0x55FFFFFF, 0x30B4BCD0, 0x30D4D8E4, 0x55FFFFFF, 0x30A8B0C4}, true);

    public static final JTheme DARK = new JTheme(Prefs.THEME_DARK, "Gelap", "Gelap standar YouTube",
        0xFF0F0F0F, 0xFFFFFFFF, 0xFFC8C8C8, 0xFFFFFFFF, 0xFF0F0F0F,
        0x26FFFFFF, 0x55FFFFFF,
        new int[] {0x30FFFFFF, 0x55909090, 0x66303030, 0x38C8C8C8, 0x55505050}, false);

    public static final JTheme BLACK = new JTheme(Prefs.THEME_BLACK, "Hitam", "Hitam pekat (hemat baterai layar AMOLED)",
        0xFF000000, 0xFFFFFFFF, 0xFFB8B8B8, 0xFFFFFFFF, 0xFF000000,
        0x1AFFFFFF, 0x40FFFFFF,
        new int[] {0x10FFFFFF, 0x18808080, 0x10303030, 0x0CC8C8C8, 0x14505050}, false);

    public static final JTheme GLASS = new JTheme(Prefs.THEME_GLASS, "Glasses Blur Water", "Kaca transparan, blur, nuansa air",
        0xFF04141F, 0xFFFFFFFF, 0xFFBFE3F2, 0xFFFFFFFF, 0xFF04141F,
        0x2EFFFFFF, 0x66CFF3FF,
        new int[] {0x6639B7FF, 0x5500E5FF, 0x553D5AFE, 0x4480DEEA, 0x5526C6DA}, false);

    static final JTheme[] ALL = {WHITE, DARK, BLACK, GLASS};

    private static JTheme cur = DARK;

    static JTheme cur() { return cur; }

    static JTheme byId(String id) {
        for (JTheme t : ALL) if (t.id.equals(id)) return t;
        return DARK;
    }

    /** Muat tema tersimpan (dipanggil saat aplikasi mulai). */
    static void load(Context c) { cur = byId(Prefs.theme(c)); }

    /** Pilih & simpan tema. */
    static void set(Context c, JTheme t) {
        cur = t;
        Prefs.setTheme(c, t.id);
    }

    static int bg()       { return cur.bg; }
    static int text()     { return cur.text; }
    static int sub()      { return cur.sub; }
    static int accent()   { return cur.accent; }
    static int onAccent() { return cur.onAccent; }
}
