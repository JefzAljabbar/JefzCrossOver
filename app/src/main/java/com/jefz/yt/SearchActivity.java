package com.jefz.yt;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import okhttp3.Request;
import okhttp3.Response;

/** Pencarian: riwayat + saran saat mengetik (seperti YouTube), lalu hasil dengan scroll tanpa batas. */
public class SearchActivity extends Activity {
    private final List<String> sugg = new ArrayList<>();
    private final Set<String> hist = new HashSet<>();   // saran yang berasal dari riwayat (akun Google / lokal)
    private Set<String> acctHist = new HashSet<>();
    private BaseAdapter sa;
    private ListView sl;
    private FeedList fl;
    private EditText q;
    private TextView note;
    private final Handler h = new Handler(Looper.getMainLooper());
    private Runnable pending;
    private SuggestScraper scraper;
    private float d;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Net.init();
        d = getResources().getDisplayMetrics().density;
        final int p = Math.round(12 * d);

        FrameLayout stack = new FrameLayout(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setPadding(p, p / 2, p, 0);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(Net.pane(24, d));
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back);
        back.setPadding(p, p, p, p);
        back.setOnClickListener(v -> finish());
        bar.addView(back, new LinearLayout.LayoutParams(Math.round(48 * d), Math.round(48 * d)));
        q = new EditText(this);
        q.setHint("Search YouTube"); q.setHintTextColor(JTheme.sub()); q.setTextColor(JTheme.text());
        q.setBackground(null); q.setSingleLine(true); q.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        bar.addView(q, new LinearLayout.LayoutParams(0, -2, 1f));
        ImageView clear = new ImageView(this);
        clear.setImageResource(R.drawable.ic_close);
        clear.setPadding(p, p, p, p);
        clear.setOnClickListener(v -> { q.setText(""); showSuggest(); });
        bar.addView(clear, new LinearLayout.LayoutParams(Math.round(48 * d), Math.round(48 * d)));
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        note = new TextView(this);   // info status riwayat akun Google
        note.setTextColor(JTheme.sub()); note.setTextSize(12);
        note.setPadding(p, p / 2, p, 0);
        note.setVisibility(View.GONE);
        root.addView(note, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout body = new FrameLayout(this);
        sl = new ListView(this);
        sl.setDivider(null);
        sa = new BaseAdapter() {
            public int getCount() { return sugg.size(); }
            public Object getItem(int i) { return i < sugg.size() ? sugg.get(i) : ""; }
            public long getItemId(int i) { return i; }
            public View getView(int i, View cv, ViewGroup g) {
                TextView t = new TextView(SearchActivity.this);
                final String sg = i < sugg.size() ? sugg.get(i) : "";
                t.setText(sg); t.setTextColor(JTheme.text()); t.setTextSize(16);
                t.setPadding(p, Math.round(14 * d), p, Math.round(14 * d));
                t.setCompoundDrawablePadding(Math.round(16 * d));
                t.setGravity(Gravity.CENTER_VERTICAL);
                t.setCompoundDrawablesWithIntrinsicBounds(hist.contains(sg) ? R.drawable.ic_history : R.drawable.ic_search, 0, 0, 0);
                t.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(JTheme.sub()));
                return t;
            }
        };
        sl.setAdapter(sa);
        sl.setOnItemClickListener((pp, v, i, id) -> {
            // setText memicu pembaruan daftar saran (sugg jadi kosong): ambil teksnya DULU
            if (i < 0 || i >= sugg.size()) return;
            final String s = sugg.get(i);
            q.setText(s); q.setSelection(q.length()); go(s);
        });
        body.addView(sl, new FrameLayout.LayoutParams(-1, -1));
        fl = new FeedList(this, d);
        fl.lv.setPadding(0, p, 0, p);
        fl.sr.setVisibility(View.GONE);
        body.addView(fl.sr, new FrameLayout.LayoutParams(-1, -1));
        body.addView(fl.pb, fl.pbParams(d));
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
        stack.addView(root, new FrameLayout.LayoutParams(-1, -1));
        setContentView(Net.wrap(this, stack));
        if (Auth.loggedIn(this)) scraper = new SuggestScraper(this, stack);   // halaman cari YouTube sungguhan (tersembunyi): saran + riwayat akun

        q.setOnEditorActionListener((v, id, e) -> { go(q.getText().toString()); return true; });
        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable e) { showSuggest(); }
        });
        showSuggest();
        q.requestFocus();
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    }

    private void go(String text) {
        text = text.trim();
        if (text.isEmpty()) return;
        if (!Auth.loggedIn(this)) Store.addSearch(this, text);   // riwayat akun dicatat YouTube sendiri (Auth.recordSearch)
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        im.hideSoftInputFromWindow(q.getWindowToken(), 0);
        sl.setVisibility(View.GONE); fl.sr.setVisibility(View.VISIBLE);
        fl.load(FeedList.search(this, text, null));
    }

    private void showSuggest() {
        sl.setVisibility(View.VISIBLE); fl.sr.setVisibility(View.GONE);
        final String s = q.getText().toString().trim();
        final String low = s.toLowerCase();
        final boolean in = Auth.loggedIn(this);
        final List<String> local = new ArrayList<>();   // riwayat lokal HANYA untuk mode tamu; akun Google = murni dari YouTube
        if (!in) for (String x : Store.searches(this)) if (s.isEmpty() || x.toLowerCase().contains(low)) local.add(x);
        applySuggest(new ArrayList<String>(), local, new ArrayList<String>(), s.isEmpty());
        if (pending != null) h.removeCallbacks(pending);
        note.setVisibility(View.GONE);
        final boolean empty = s.isEmpty();
        if (empty && !in) return;
        if (empty) { fallbackSuggest(s, local); return; }   // riwayat kosong-ketik: jalur akun langsung (cepat); halaman YouTube jadi cadangan
        if (scraper != null) {   // sumber utama: tampilan pencarian YouTube di WebView
            pending = () -> scraper.query(s, rows -> {
                if (!q.getText().toString().trim().equals(s)) return;
                final List<String> acct = new ArrayList<>(); final Set<String> hh = new HashSet<>();
                for (String[] x : rows) { acct.add(x[0]); if (empty || x[1].equals("1")) hh.add(x[0]); }
                if (acct.isEmpty()) { fallbackSuggest(s, local); return; }
                acctHist = hh;
                applySuggest(acct, new ArrayList<String>(), new ArrayList<String>(), empty);
                note.setVisibility(View.GONE);
            });
            h.postDelayed(pending, empty ? 0 : 120);
            return;
        }
        if (empty) return;
        fallbackSuggest(s, local);
    }

    /** Cadangan bila halaman cari YouTube tidak memberi baris: jalur API lama. */
    private void fallbackSuggest(final String s, final List<String> local) {
        final boolean empty = s.isEmpty();
        pending = () -> new Thread(() -> {
            final List<String> acct = new ArrayList<>(), pub = new ArrayList<>();
            final Set<String> hh = new HashSet<>();
            final StringBuilder err = new StringBuilder();
            if (empty) {   // riwayat pencarian akun: beberapa jalur, semuanya memakai sesi login akun
                try { for (String[] x : Auth.suggest(this, "")) if (x[1].equals("1")) { acct.add(x[0]); hh.add(x[0]); } }
                catch (Throwable e) { err.append("InnerTube: ").append(e.getMessage()); }
                if (acct.isEmpty()) try { for (String x : Auth.accountSuggest(this, "")) { acct.add(x); hh.add(x); } }
                catch (Throwable e) { err.append(" | WebView: ").append(e.getMessage()); }
                if (acct.isEmpty()) try { for (String x : Auth.accountSuggestOk(this, "")) { acct.add(x); hh.add(x); } }
                catch (Throwable e) { err.append(" | OkHttp: ").append(e.getMessage()); }
                runOnUiThread(() -> {
                    if (!q.getText().toString().trim().isEmpty()) return;
                    acctHist = hh;
                    applySuggest(acct, new ArrayList<String>(), pub, true);
                    if (acct.isEmpty() && scraper != null) {   // cadangan terakhir: baca overlay pencarian YouTube di WebView
                        scraper.query("", rows -> {
                            if (!q.getText().toString().trim().isEmpty()) return;
                            final List<String> a2 = new ArrayList<>(); final Set<String> h2 = new HashSet<>();
                            for (String[] x : rows) { a2.add(x[0]); h2.add(x[0]); }
                            acctHist = h2;
                            applySuggest(a2, new ArrayList<String>(), new ArrayList<String>(), true);
                            if (a2.isEmpty()) { note.setText("Riwayat akun tidak terbaca" + (err.length() > 0 ? " — " + err : " (kosong)")); note.setVisibility(View.VISIBLE); }
                            else note.setVisibility(View.GONE);
                        });
                    } else if (acct.isEmpty()) { note.setText("Riwayat akun tidak terbaca" + (err.length() > 0 ? " — " + err : " (kosong)")); note.setVisibility(View.VISIBLE); }
                    else note.setVisibility(View.GONE);
                });
                return;
            }
            // 1) WebView (GET polos, sesi login)  2) OkHttp + cookie akun  3) InnerTube lewat WebView
            try { acct.addAll(Auth.accountSuggest(this, s)); } catch (Throwable e) { err.append("WebView: ").append(e.getMessage()); }
            if (acct.isEmpty()) try { acct.addAll(Auth.accountSuggestOk(this, s)); } catch (Throwable e) { err.append(" | OkHttp: ").append(e.getMessage()); }
            if (acct.isEmpty()) try { for (String[] x : Auth.suggest(this, s)) { acct.add(x[0]); if (x[1].equals("1")) hh.add(x[0]); } } catch (Throwable e) { err.append(" | InnerTube: ").append(e.getMessage()); }
            runOnUiThread(() -> {
                if (!q.getText().toString().trim().equals(s)) return;
                acctHist = hh;
                applySuggest(acct, new ArrayList<String>(), pub, s.isEmpty());
                if (acct.isEmpty() && err.length() > 0) { note.setText("Riwayat akun gagal dimuat — " + err); note.setVisibility(View.VISIBLE); }
                else note.setVisibility(View.GONE);
            });
        }).start();
        h.postDelayed(pending, s.isEmpty() ? 0 : 120);
    }

    /** Susun daftar: akun Google dulu, lalu riwayat lokal, lalu saran umum (tanpa duplikat). */
    private void applySuggest(List<String> acct, List<String> local, List<String> pub, boolean emptyQuery) {
        sugg.clear(); hist.clear();
        Set<String> seen = new HashSet<>();
        Set<String> lowLocal = new HashSet<>();
        for (String x : local) lowLocal.add(x.toLowerCase());
        for (String x : acct) if (seen.add(x.toLowerCase())) { sugg.add(x); if (acctHist.contains(x)) hist.add(x); }
        for (String x : local) if (seen.add(x.toLowerCase())) { sugg.add(x); hist.add(x); }
        for (String x : pub) if (seen.add(x.toLowerCase())) sugg.add(x);
        sa.notifyDataSetChanged();
    }

    /** Ambil teks semua searchSuggestionRenderer dari balasan InnerTube. */
    private static void collect(Object o, List<String> out) {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            JSONObject r = j.optJSONObject("searchSuggestionRenderer");
            if (r != null) {
                JSONObject sg = r.optJSONObject("suggestion");
                if (sg != null) {
                    String t = sg.optString("simpleText");
                    if (t.isEmpty()) {
                        JSONArray runs = sg.optJSONArray("runs");
                        StringBuilder sb = new StringBuilder();
                        if (runs != null) for (int i = 0; i < runs.length(); i++) sb.append(runs.optJSONObject(i).optString("text"));
                        t = sb.toString();
                    }
                    t = t.trim();
                    if (!t.isEmpty()) out.add(t);
                }
                return;
            }
            Iterator<String> k = j.keys();
            while (k.hasNext()) collect(j.opt(k.next()), out);
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) collect(a.opt(i), out);
        }
    }

    @Override protected void onDestroy() { if (scraper != null) scraper.destroy(); super.onDestroy(); }
}
