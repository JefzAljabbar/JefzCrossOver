package com.jefz.yt;

import java.util.ArrayList;
import java.util.List;

/** Data halaman tonton (judul, channel, deskripsi, terkait) dari endpoint "next" yang diambil lewat WebView. */
final class Info {
    String id = "", name = "", uploader = "", channelId, avatar, subs = "", stats = "", desc = "", thumb = "";
    long likes = -1;
    String likeStatus = "";      // LIKE / DISLIKE / INDIFFERENT dari akun ("" = tidak diketahui)
    boolean subscribed;          // status berlangganan channel dari akun
    final List<Video> related = new ArrayList<>();
}
