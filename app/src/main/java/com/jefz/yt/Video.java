package com.jefz.yt;

import java.util.regex.Pattern;

/** type: "v" video, "p" playlist/mix, "s" short, "d" unduhan lokal (id = path file). */
public final class Video {
    private static final Pattern KIND = Pattern.compile("(?is)^\\s*(mix|album)\\s*[-\u2013\u2014:\u2022\u00B7|].*");
    private static final Pattern ALBUM = Pattern.compile("(?is)^\\s*album\\s*[-\u2013\u2014:\u2022\u00B7|].*");

    public final String id, title, channel, thumb, meta, dur, type;
    public Video(String id, String title, String channel, String thumb) { this(id, title, channel, thumb, "", "", "v"); }
    public Video(String id, String title, String channel, String thumb, String meta, String dur) { this(id, title, channel, thumb, meta, dur, "v"); }
    public Video(String id, String title, String channel, String thumb, String meta, String dur, String type) {
        this.id = id; this.title = title; this.channel = channel; this.thumb = thumb; this.meta = meta; this.dur = dur; this.type = type;
    }
    /** Mix/playlist, atau video berjudul "Mix - ..." / "Album - ..." (kartu Mix & Album YouTube kadang datang sebagai video biasa). Semuanya bergaya kartu bertumpuk. */
    public boolean isMix() { return type.equals("p") || KIND.matcher(title).matches(); }
    /** Judul berawalan "Album - ...". */
    public boolean isAlbum() { return ALBUM.matcher(title).matches(); }
    /** Teks lencana: "Album" atau "Mix". */
    public String kind() { return isAlbum() ? "Album" : "Mix"; }
    public String url() { return "https://www.youtube.com/watch?v=" + id; }
}
