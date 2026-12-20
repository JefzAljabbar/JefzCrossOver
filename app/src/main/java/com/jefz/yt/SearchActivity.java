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
import java.util.LinkedHashSet;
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
        if (Auth.loggedIn(this)) { stackHost = stack; loadSavedHist(); histVerified = !histCache.isEmpty(); }   // halaman cari YouTube sungguhan (tersembunyi): saran + riwayat akun

        q.setOnEditorActionListener((v, id, e) -> { go(q.getText().toString()); return true; });
        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable e) { showSuggest(); }
        });
        showSuggest();
        startActivityHistory();
        q.requestFocus();
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    }

    private void go(String text) {
        text = text.trim();
        if (text.isEmpty()) return;
        if (Auth.loggedIn(this)) {   // pencarian baru langsung masuk teratas di daftar tersimpan (tanpa perlu muat ulang)
            List<String> nl = new ArrayList<>(); nl.add(text);
            for (String x : histCache) if (!x.equalsIgnoreCase(text) && nl.size() < MAX_HIST) nl.add(x);
            histCache = nl; if (histVerified) saveHist();
        } else Store.addSearch(this, text);   // riwayat akun dicatat YouTube sendiri (Auth.recordSearch)
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        im.hideSoftInputFromWindow(q.getWindowToken(), 0);
        sl.setVisibility(View.GONE); fl.sr.setVisibility(View.VISIBLE);
        fl.load(FeedList.search(this, text, null));
    }

    private volatile List<String> histCache = new ArrayList<>();   // riwayat akun terakhir yang berhasil dimuat (kotak kosong)
    private volatile boolean destroyed;
    private static final String DEEP_KEY = "acct_search_hist4", DEEP_TS = "acct_search_hist4_ts";
    private static final int MAX_HIST = 50;                       // batas riwayat yang ditampilkan
    private static final long FRESH_MS = 5 * 60_000L;             // riwayat tersimpan dianggap segar 5 menit: tidak perlu muat ulang
    private FrameLayout stackHost;

    private android.content.SharedPreferences store() { return getSharedPreferences("store", MODE_PRIVATE); }

    /** Gabung riwayat baru (urutan server = terbaru dulu) di depan, lalu sisa daftar lama; tanpa duplikat. */
    private synchronized void mergeHist(java.util.Collection<String> fresh) {
        LinkedHashSet<String> m = new LinkedHashSet<>();
        Set<String> low = new HashSet<>();
        for (String x : fresh) if (low.add(x.toLowerCase())) m.add(x);
        for (String x : histCache) if (low.add(x.toLowerCase())) m.add(x);
        histCache = new ArrayList<>(m);
    }

    private void loadSavedHist() {
        try {
            JSONArray a = new JSONArray(store().getString(DEEP_KEY, "[]"));
            List<String> l = new ArrayList<>();
            for (int i = 0; i < a.length() && l.size() < MAX_HIST; i++) l.add(a.getString(i));
            mergeHist(l);
        } catch (Throwable ignored) { }
    }

    private void saveHist() {
        JSONArray a = new JSONArray();
        for (int i = 0; i < histCache.size() && i < MAX_HIST; i++) a.put(histCache.get(i));
        store().edit().putString(DEEP_KEY, a.toString()).apply();
    }

    private void showSuggest() {
        sl.setVisibility(View.VISIBLE); fl.sr.setVisibility(View.GONE);
        final String s = q.getText().toString().trim();
        final String low = s.toLowerCase();
        final boolean in = Auth.loggedIn(this);
        note.setVisibility(View.GONE);
        if (pending != null) h.removeCallbacks(pending);
        if (!in) {   // tamu: hanya riwayat lokal
            final List<String> local = new ArrayList<>();
            for (String x : Store.searches(this)) if (s.isEmpty() || x.toLowerCase().contains(low)) local.add(x);
            acctHist = new HashSet<>();
            applySuggest(new ArrayList<String>(), local, new ArrayList<String>(), s.isEmpty());
            return;
        }
        // akun: tampilkan dulu riwayat akun yang sudah dimuat (instan), lalu perbarui dari YouTube
        List<String> cached = new ArrayList<>();
        for (String x : histCache) if (s.isEmpty() || x.toLowerCase().contains(low)) cached.add(x);
        acctHist = new HashSet<>(cached);
        applySuggest(cached, new ArrayList<String>(), new ArrayList<String>(), s.isEmpty());
        pending = () -> loadAccount(s, 0);
        h.postDelayed(pending, s.isEmpty() ? 0 : 150);
    }

    private volatile boolean histVerified;   // true: histCache berasal dari Aktivitas Google (riwayat asli, tanpa rekomendasi)
    private MyActivityScraper act;
    private String actStatus = "";

    /** Cadangan sementara (sebelum Aktivitas Google selesai): saran server kotak kosong. Hanya penanda riwayat yang tegas, feedbackToken hanya bila tak ada yang lain. */
    private LinkedHashSet<String> histChain(StringBuilder err) {
        LinkedHashSet<String> got = new LinkedHashSet<>();
        try {
            LinkedHashSet<String> weak = new LinkedHashSet<>();
            for (String[] x : Auth.suggest(this, "")) { if (x[1].equals("1")) got.add(x[0]); else if (x[1].equals("2")) weak.add(x[0]); }
            if (got.isEmpty()) got.addAll(weak);
        } catch (Throwable e) { err.append("InnerTube: ").append(e.getMessage()); }
        if (got.isEmpty()) try { for (String[] x : Auth.suggestFlagged(this, "")) if (x[1].equals("1")) got.add(x[0]); }
        catch (Throwable e) { err.append(" | flagged: ").append(e.getMessage()); }
        if (got.isEmpty()) try { got.addAll(Auth.accountSuggest(this, "")); }
        catch (Throwable e) { err.append(" | WebView: ").append(e.getMessage()); }
        if (got.isEmpty()) try { got.addAll(Auth.accountSuggestOk(this, "")); }
        catch (Throwable e) { err.append(" | OkHttp: ").append(e.getMessage()); }
        return got;
    }

    /** Muat riwayat pencarian asli dari Aktivitas Google (maks 50). Dilewati bila daftar tersimpan masih segar. */
    private void startActivityHistory() {
        if (stackHost == null) return;
        boolean fresh = histVerified && !histCache.isEmpty() && System.currentTimeMillis() - store().getLong(DEEP_TS, 0) < FRESH_MS;
        if (fresh) return;
        if (act == null) act = new MyActivityScraper(this, stackHost);
        act.start(this, MAX_HIST, (items, done, status) -> {
            if (destroyed) return;
            if (!items.isEmpty()) {
                List<String> top = items.size() > MAX_HIST ? new ArrayList<>(items.subList(0, MAX_HIST)) : items;
                if (!top.equals(histCache)) {   // hanya gambar ulang bila isinya memang berubah (tanpa kedip)
                    histCache = new ArrayList<>(top); histVerified = true;
                    if (!q.getText().toString().trim().isEmpty()) showSuggest();
                    else showAccount("", new LinkedHashSet<String>(), "");
                }
                if (done) { saveHist(); store().edit().putLong(DEEP_TS, System.currentTimeMillis()).apply(); }
            }
            if (done) {
                actStatus = status;
                if (act != null) { act.destroy(); act = null; }   // bebaskan WebView berat setelah selesai
                if (items.isEmpty() && !status.isEmpty()) { note.setText("Aktivitas Google: " + status); note.setVisibility(View.VISIBLE); }
            }
        });
    }

    /** HANYA riwayat pencarian akun: kotak kosong = riwayat; mengetik = riwayat yang cocok (tanpa saran umum). */
    private void loadAccount(final String s, final int attempt) {
        if (histVerified) {   // riwayat asli sudah ada: tidak perlu saran server (yang bercampur rekomendasi)
            if (q.getText().toString().trim().equals(s)) showAccount(s, new LinkedHashSet<String>(), "");
            return;
        }
        new Thread(() -> {
            final LinkedHashSet<String> got = new LinkedHashSet<>();
            final StringBuilder err = new StringBuilder();
            if (!s.isEmpty()) {   // entri yang ditandai riwayat oleh YouTube untuk teks ini
                try { for (String[] x : Auth.suggest(this, s)) if (x[1].equals("1")) got.add(x[0]); } catch (Throwable ignored) { }
            }
            if (s.isEmpty()) {
                LinkedHashSet<String> hc = histChain(err);
                got.addAll(hc);
            }
            runOnUiThread(() -> {
                if (!q.getText().toString().trim().equals(s)) return;
                if (histVerified) { showAccount(s, new LinkedHashSet<String>(), ""); return; }
                if (s.isEmpty() && got.isEmpty() && attempt < 4) {   // saat halaman baru dibuka koneksi data bisa belum siap: coba lagi
                    h.postDelayed(() -> { if (q.getText().toString().trim().isEmpty()) loadAccount(s, attempt + 1); }, 1500);
                    return;
                }
                if (!got.isEmpty() || !s.isEmpty() || stackHost == null) { showAccount(s, got, err.toString()); return; }
                if (scraper == null) scraper = new SuggestScraper(this, stackHost);
                scraper.query(s, rows -> {   // cadangan terakhir untuk kotak kosong
                    if (!q.getText().toString().trim().isEmpty()) return;
                    LinkedHashSet<String> g2 = new LinkedHashSet<>();
                    for (String[] x : rows) g2.add(x[0]);
                    showAccount(s, g2, err.toString());
                });
            });
        }).start();
    }

    private void showAccount(String s, Set<String> got, String err) {
        final String low = s.toLowerCase();
        List<String> out = new ArrayList<>();
        if (histVerified) {   // sumber tunggal: riwayat asli akun
            for (String x : histCache) if (s.isEmpty() || x.toLowerCase().contains(low)) out.add(x);
        } else {
            out.addAll(got);
            if (!s.isEmpty()) {   // yang diketik: tambah riwayat akun yang cocok dari daftar yang sudah dimuat
                Set<String> have = new HashSet<>();
                for (String x : out) have.add(x.toLowerCase());
                for (String x : histCache) if (x.toLowerCase().contains(low) && have.add(x.toLowerCase())) out.add(x);
            }
        }
        acctHist = new HashSet<>(out);
        applySuggest(out, new ArrayList<String>(), new ArrayList<String>(), s.isEmpty());
        if (out.isEmpty()) { note.setText("Tidak ada riwayat akun" + (err.isEmpty() ? "" : " — " + err)); note.setVisibility(View.VISIBLE); }
        else note.setVisibility(View.GONE);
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

    @Override protected void onDestroy() { destroyed = true; if (act != null) act.destroy(); if (scraper != null) scraper.destroy(); super.onDestroy(); }
}
