package com.jefz.yt;

/** type: "v" video, "p" playlist/mix, "s" short, "d" unduhan lokal (id = path file). */
public final class Video {
    public final String id, title, channel, thumb, meta, dur, type;
    public Video(String id, String title, String channel, String thumb) { this(id, title, channel, thumb, "", "", "v"); }
    public Video(String id, String title, String channel, String thumb, String meta, String dur) { this(id, title, channel, thumb, meta, dur, "v"); }
    public Video(String id, String title, String channel, String thumb, String meta, String dur, String type) {
        this.id = id; this.title = title; this.channel = channel; this.thumb = thumb; this.meta = meta; this.dur = dur; this.type = type;
    }
    /** Mix/playlist, atau video berjudul "Mix - ..." / "Mix – ..." (kartu Mix YouTube kadang datang sebagai video biasa). */
    public boolean isMix() { return type.equals("p") || title.trim().matches("(?is)^mix\\s*[-\u2013\u2014:].*"); }
    public String url() { return "https://www.youtube.com/watch?v=" + id; }
}
