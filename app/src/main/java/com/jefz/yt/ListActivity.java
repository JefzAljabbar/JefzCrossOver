package com.jefz.yt;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

import java.util.List;
import org.json.JSONObject;

/** Daftar seperti YouTube: judul besar, kolom cari, chip filter, baris ringkas. */
public class ListActivity extends Activity {
    static void start(Activity a, String title, String type, String id) {
        a.startActivity(new Intent(a, ListActivity.class).putExtra("title", title).putExtra("type", type).putExtra("id", id));
    }

    private FeedList fl;
    private final TextView[] chips = new TextView[3];
    private float d;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Net.init();
        d = getResources().getDisplayMetrics().density;
        final int p = Math.round(12 * d);
        final String title = getIntent().getStringExtra("title"), type = getIntent().getStringExtra("type"), id = getIntent().getStringExtra("id");
        final boolean hist = type.equals("history") || (type.equals("browse") && "FEhistory".equals(id));

        FrameLayout stack = new FrameLayout(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back);
        back.setPadding(p, p, p, p);
        back.setOnClickListener(v -> finish());
        top.addView(back, new LinearLayout.LayoutParams(Math.round(52 * d), Math.round(52 * d)));
        View sp = new View(this);
        top.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));
        if (type.equals("history") || type.equals("downloads")) {
            final String key = type.equals("history") ? "history" : "downloads";
            TextView clr = new TextView(this);
            clr.setText("Clear all"); clr.setTextColor(JTheme.sub()); clr.setTextSize(13); clr.setPadding(p, p, p, p);
            clr.setOnClickListener(v -> { Store.clear(this, key); recreate(); });
            top.addView(clr);
        }
        root.addView(top, new LinearLayout.LayoutParams(-1, -2));

        TextView t = new TextView(this);
        t.setText(title); t.setTextColor(JTheme.text()); t.setTextSize(30); Fonts.bold(t);
        Fonts.bold(t);
        t.setPadding(p + 4, 0, p, p);
        root.addView(t);

        fl = new FeedList(this, d);
        fl.rows = true;
        fl.lv.setDividerHeight(Math.round(4 * d));
        if (type.equals("playlist")) fl.queueTitle = title;
        fl.loadAllOnFilter = true;   // cari / filter jangkau semua item (seluruh riwayat akun), bukan hanya yang sudah di-scroll

        EditText q = new EditText(this);
        q.setHint(hist ? "Search watch history" : "Search in list"); q.setHintTextColor(0xAAFFFFFF); q.setTextColor(JTheme.text());
        q.setSingleLine(true); q.setTextSize(15);
        q.setPadding(p + 4, p, p, p);
        q.setBackgroundColor(0x33FFFFFF);
        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            public void onTextChanged(CharSequence s, int a, int b2, int c) { }
            public void afterTextChanged(Editable e) { fl.q = e.toString().trim(); fl.applyFilter(); }
        });
        root.addView(q, new LinearLayout.LayoutParams(-1, -2));

        if (hist) {
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout cr = new LinearLayout(this);
            cr.setPadding(p, p, p, p / 2);
            final String[] names = {"All", "Videos", "Shorts"}, vals = {"", "v", "s"};
            for (int i = 0; i < 3; i++) {
                final int idx = i;
                TextView c = new TextView(this);
                c.setText(names[i]); c.setTextSize(14); c.setPadding(p + 4, p / 2 + 2, p + 4, p / 2 + 2);
                c.setOnClickListener(v -> { fl.typ = vals[idx]; fl.applyFilter(); styleChips(idx); });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.rightMargin = p / 2;
                cr.addView(c, lp);
                chips[i] = c;
            }
            hs.addView(cr);
            root.addView(hs);
            styleChips(0);
        }

        fl.lv.setPadding(0, p / 2, 0, p);
        root.addView(fl.sr, new LinearLayout.LayoutParams(-1, 0, 1f));
        stack.addView(root, new FrameLayout.LayoutParams(-1, -1));
        stack.addView(fl.pb, fl.pbParams(d));
        setContentView(Net.wrap(this, stack));

        switch (type) {
            case "history": fl.load(tk -> Auth.pageOf(Store.list(this, "history"), null)); break;
            case "downloads": fl.load(tk -> Auth.pageOf(Store.list(this, "downloads"), null)); break;
            case "browse":
                fl.keepAllColl = "FEplaylist_aggregation".equals(id);   // daftar playlist milik akun tampil utuh
                fl.load(FeedList.browse(this, id, null), "browse:" + id); break;
            default: {   // playlist / mix
                final String pid = id;
                if (pid.startsWith("RD")) {
                    fl.load(tk -> {
                        Object[] pq = Auth.playlistQueue(this, pid, null);
                        @SuppressWarnings("unchecked") List<Video> vs = (List<Video>) pq[0];
                        return Auth.pageOf(vs, null);
                    });
                } else fl.load(FeedList.browse(this, "VL" + pid, null), "pl:" + pid);
            }
        }
    }

    private void styleChips(int sel) {
        for (int i = 0; i < 3; i++) {
            if (chips[i] == null) continue;
            if (i == sel) {
                android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
                g.setColor(JTheme.accent()); g.setCornerRadius(30 * d);
                chips[i].setBackground(g); chips[i].setTextColor(JTheme.onAccent());
            } else { chips[i].setBackground(Net.pane(30, d)); chips[i].setTextColor(JTheme.text()); }
        }
    }
}
