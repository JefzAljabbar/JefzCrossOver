package com.jefz.yt;

import java.util.regex.Pattern;

/** type: "v" video, "p" playlist/mix/album, "s" short, "d" unduhan lokal (id = path file). */
public final class Video {
    private static final String SEP = "[-\u2013\u2014:\u2022\u00B7|]";
    private static final Pattern T_ANY   = Pattern.compile("(?is)^\\s*(mix|album)\\s*" + SEP + ".*");
    private static final Pattern T_ALBUM = Pattern.compile("(?is)^\\s*album\\s*" + SEP + ".*");
    private static final Pattern T_MIX   = Pattern.compile("(?is)^\\s*mix\\s*" + SEP + ".*");
    private static final Pattern M_ANY   = Pattern.compile("(?is)^\\s*(album|mix|playlist|single|ep)\\b.*");
    private static final Pattern M_ALBUM = Pattern.compile("(?is)^\\s*(album|single|ep)\\b.*");
    private static final Pattern M_COUNT = Pattern.compile("(?is)^\\s*\\d[\\d.,]*\\+?\\s*(videos?|songs?|tracks?|lagu)\\b.*");
    private static final Pattern VID11   = Pattern.compile("[A-Za-z0-9_-]{11}");
    /** Satu-satunya koleksi yang boleh tampil: judul berawalan "Mix -" (juga "Mix –", "Mix —", "Mix:" dan "Album Mix -"). */
    private static final Pattern T_ALBUM_MIX = Pattern.compile("(?is)^\\s*(album\\s+)?mix\\s*" + SEP + ".*");

    public final String id, title, channel, thumb, meta, dur, type;
    public Video(String id, String title, String channel, String thumb) { this(id, title, channel, thumb, "", "", "v"); }
    public Video(String id, String title, String channel, String thumb, String meta, String dur) { this(id, title, channel, thumb, meta, dur, "v"); }
    public Video(String id, String title, String channel, String thumb, String meta, String dur, String type) {
        this.id = id; this.title = title; this.channel = channel; this.thumb = thumb; this.meta = meta; this.dur = dur; this.type = type;
    }

    /**
     * Koleksi (Mix, Album, playlist satu channel, dsb.): semuanya SATU gaya kartu bertumpuk.
     * Dikenali dari tipe "p", judul "Mix - ..."/"Album - ...", atau keterangan ("Album • ...", "50 videos").
     */
    public boolean isMix() {
        if (type.equals("p")) return true;
        if (!type.equals("v")) return false;
        return T_ANY.matcher(title).matches() || M_ANY.matcher(meta).matches() || M_COUNT.matcher(meta).matches();
    }

    /** Album: judul "Album - ...", id OLAK5uy_ (album resmi), atau keterangan "Album/Single/EP". */
    public boolean isAlbum() {
        return T_ALBUM.matcher(title).matches() || id.startsWith("OLAK5uy_") || M_ALBUM.matcher(meta).matches();
    }

    /** Judul berawalan "Mix -" / "Album Mix -". */
    public boolean isAlbumMix() { return T_ALBUM_MIX.matcher(title).matches(); }

    /**
     * Penyaring tunggal untuk seluruh aplikasi: koleksi (album, single, EP, playlist, Mix lain) disembunyikan,
     * KECUALI yang judulnya berawalan "Mix -". Video, Shorts, channel dan unduhan tidak disentuh.
     */
    public boolean allowed() {
        boolean coll = type.equals("p") || (type.equals("v") && isMix());
        return !coll || isAlbumMix();
    }

    /** Teks lencana: "Album", "Mix", atau "Playlist". */
    public String kind() {
        if (isAlbum()) return "Album";
        if (id.startsWith("RD") || T_MIX.matcher(title).matches()) return "Mix";
        return "Playlist";
    }

    /** Thumbnail; bila kosong untuk koleksi, pakai gambar video pembuka (supaya kartu tidak pernah kosong). */
    public String art() {
        if (thumb != null && !thumb.isEmpty()) return thumb;
        if (isMix() && dur != null && VID11.matcher(dur).matches()) return "https://i.ytimg.com/vi/" + dur + "/hqdefault.jpg";
        if (type.equals("p") && id.startsWith("RD") && id.length() == 13) return "https://i.ytimg.com/vi/" + id.substring(2) + "/hqdefault.jpg";
        return "";
    }

    public String url() { return "https://www.youtube.com/watch?v=" + id; }
}
