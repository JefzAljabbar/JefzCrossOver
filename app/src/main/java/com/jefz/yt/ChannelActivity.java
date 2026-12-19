package com.jefz.yt;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;

import org.json.JSONObject;

/** Halaman channel: avatar, nama, jumlah subscriber, tombol berlangganan, tab Video/Shorts/Live/Playlist. */
public class ChannelActivity extends Activity {
    private static final String[] TABS = {"Videos", "Shorts", "Live", "Playlists"};
    private static final String[] PARAMS = {"EgZ2aWRlb3PyBgQKAjoA", "EgZzaG9ydHPyBgUKA5oBAA==", "EgdzdHJlYW1z8gYECgJ6AA==", "EglwbGF5bGlzdHPyBgQKAkIA"};
    private FeedList fl;
    private ImageView avatar;
    private TextView name, subs, subBtn;
    private TextView[] tabViews = new TextView[4];
    private String channelId;
    private boolean subscribed;
    private float d;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Net.init();
        d = getResources().getDisplayMetrics().density;
        final int p = Math.round(12 * d);
        channelId = getIntent().getStringExtra("id");

        FrameLayout stack = new FrameLayout(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setPadding(p, p / 2, p, 0);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(p, p, p, p);
        head.setBackground(Net.pane(24, d));
        avatar = new ImageView(this);
        int av = Math.round(64 * d);
        head.addView(avatar, new LinearLayout.LayoutParams(av, av));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(p, 0, p, 0);
        name = new TextView(this);
        name.setTextColor(JTheme.text()); name.setTextSize(19); name.setMaxLines(2);
        name.setText(getIntent().getStringExtra("name"));
        subs = new TextView(this);
        subs.setTextColor(JTheme.sub()); subs.setTextSize(12);
        tx.addView(name); tx.addView(subs);
        head.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
        subBtn = new TextView(this);
        subBtn.setText("Subscribe"); subBtn.setTextColor(JTheme.onAccent()); subBtn.setTextSize(13);
        subBtn.setPadding(p + 4, p - 2, p + 4, p - 2);
        setSubStyle();
        subBtn.setOnClickListener(v -> toggleSub());
        head.addView(subBtn);
        root.addView(head, new LinearLayout.LayoutParams(-1, -2));
        String av0 = getIntent().getStringExtra("avatar");
        if (av0 != null && !av0.isEmpty()) setAvatar(av0);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout tabs = new LinearLayout(this);
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            TextView t = new TextView(this);
            t.setText(TABS[i]); t.setTextColor(JTheme.text()); t.setTextSize(14);
            t.setPadding(p + 6, p - 2, p + 6, p - 2);
            t.setOnClickListener(v -> select(idx));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMargins(0, p, p / 2, 0);
            tabs.addView(t, lp);
            tabViews[i] = t;
        }
        hs.addView(tabs);
        root.addView(hs, new LinearLayout.LayoutParams(-1, -2));

        fl = new FeedList(this, d);
        fl.rows = true;
        fl.lv.setDividerHeight(Math.round(4 * d));
        fl.lv.setPadding(0, p, 0, p);
        fl.onPage = (pg, first) -> {
            if (pg.title != null && !pg.title.isEmpty()) name.setText(pg.title);
            if (pg.avatar != null && !pg.avatar.isEmpty() && avatar.getDrawable() == null) setAvatar(pg.avatar);
            if (pg.subs != null) subs.setText(pg.subs);
        };
        root.addView(fl.sr, new LinearLayout.LayoutParams(-1, 0, 1f));
        stack.addView(root, new FrameLayout.LayoutParams(-1, -1));
        stack.addView(fl.pb, fl.pbParams(d));
        setContentView(Net.wrap(this, stack));
        select(0);
    }

    private void setAvatar(String url) { Glide.with(this).load(url).transform(new CircleCrop()).into(avatar); }

    private void select(int i) {
        for (int k = 0; k < tabViews.length; k++) {
            tabViews[k].setBackground(Net.pane(20, d));
            tabViews[k].setAlpha(k == i ? 1f : 0.6f);
        }
        fl.load(FeedList.browse(this, channelId, PARAMS[i]), "ch:" + channelId + ":" + i);
    }

    private void setSubStyle() {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(40 * d);
        g.setColor(subscribed ? 0x55FFFFFF : JTheme.accent());
        subBtn.setBackground(g);
        subBtn.setTextColor(subscribed ? JTheme.text() : JTheme.onAccent());
        subBtn.setText(subscribed ? "Subscribed ✓" : "Subscribe");
    }

    private void toggleSub() {
        if (!Auth.loggedIn(this)) { Toast.makeText(this, "Please log in first", Toast.LENGTH_SHORT).show(); return; }
        final boolean target = !subscribed;
        subscribed = target; setSubStyle();
        new Thread(() -> {
            try {
                Auth.raw(this, target ? "subscription/subscribe" : "subscription/unsubscribe",
                        new JSONObject().put("channelIds", new org.json.JSONArray().put(channelId)), true);
            } catch (Throwable e) {
                runOnUiThread(() -> { subscribed = !target; setSubStyle(); Toast.makeText(this, "Failed: " + e, Toast.LENGTH_LONG).show(); });
            }
        }).start();
    }
}
