package com.jefz.yt;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

import java.util.ArrayList;
import java.util.List;

final class Nav {
    private Nav() { }

    static void open(Activity a, Video v, List<Video> queue, int index) { open(a, v, queue, index, null); }

    /** Playlist/Mix: langsung putar video pertama; queueTitle != null menampilkan panel antrean. */
    static void open(Activity a, Video v, List<Video> queue, int index, String queueTitle) {
        Intent i = new Intent(a, PlayerActivity.class);
        if (v.type.equals("c")) {
            a.startActivity(new Intent(a, ChannelActivity.class).putExtra("id", v.id).putExtra("name", v.title).putExtra("avatar", v.thumb));
            return;
        }
        if (v.type.equals("p")) {
            i.putExtra("pid", v.id).putExtra("ptitle", v.title).putExtra("pstart", v.dur);
        } else if (v.type.equals("d")) {
            i.putExtra("file", v.id).putExtra("title", v.title);
            PlayerHolder.queue = null; PlayerHolder.queueTitle = null;
        } else {
            i.setData(Uri.parse(v.url()));
            if (v.thumb != null && !v.thumb.isEmpty()) i.putExtra("thumb", v.thumb);
            if (queue != null && index >= 0) {
                List<Video> q = new ArrayList<>();
                for (Video x : queue) if (x.type.equals("v") || x.type.equals("s")) q.add(x);
                PlayerHolder.queue = q; PlayerHolder.qIndex = q.indexOf(v); PlayerHolder.queueTitle = queueTitle;
            } else { PlayerHolder.queue = null; PlayerHolder.queueTitle = null; }
        }
        a.startActivity(i);
    }
}
