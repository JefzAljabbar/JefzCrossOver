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
        if (!Auth.loggedIn(this)) Store.addSearch(this, text); else addHist(java.util.Collections.singletonList(text), true);   // riwayat akun dicatat YouTube sendiri (Auth.recordSearch)
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        im.hideSoftInputFromWindow(q.getWindowToken(), 0);
        sl.setVisibility(View.GONE); fl.sr.setVisibility(View.VISIBLE);
        fl.load(FeedList.search(this, text, null));
    }

    private volatile List<String> histCache = new ArrayList<>();   // riwayat akun (disimpan di perangkat supaya langsung siap saat halaman dibuka)
    private int hgen;

    private List<String> loadPersist() {
        List<String> r = new ArrayList<>();
        try { JSONArray a = new JSONArray(getSharedPreferences("acct_hist", MODE_PRIVATE).getString("h", "[]")); for (int i = 0; i < a.length(); i++) r.add(a.getString(i)); }
        catch (Throwable ignored) { }
        return r;
    }

    private synchronized void addHist(java.util.Collection<String> xs, boolean front) {
        LinkedHashSet<String> n = new LinkedHashSet<>();
        if (front) n.addAll(xs);
        n.addAll(histCache);
        if (!front) n.addAll(xs);
        List<String> l = new ArrayList<>(n);
        if (l.size() > 80) l = new ArrayList<>(l.subList(0, 80));
        histCache = l;
        JSONArray a = new JSONArray();
        for (String x : l) a.put(x);
        getSharedPreferences("acct_hist", MODE_PRIVATE).edit().putString("h", a.toString()).apply();
    }

    private void showSuggest() {
        sl.setVisibility(View.VISIBLE); fl.sr.setVisibility(View.GONE);
        final String s = q.getText().toString().trim();
        final String low = s.toLowerCase();
        final boolean in = Auth.loggedIn(this);
        note.setVisibility(View.GONE);
        hgen++;
        if (pending != null) h.removeCallbacks(pending);
        if (!in) {   // tamu: riwayat lokal + saran umum
            final List<String> local = new ArrayList<>();
            for (String x : Store.searches(this)) if (s.isEmpty() || x.toLowerCase().contains(low)) local.add(x);
            acctHist = new HashSet<>();
            applySuggest(new ArrayList<String>(), local, new ArrayList<String>(), s.isEmpty());
            if (!s.isEmpty()) { pending = () -> loadAccount(s, 0); h.postDelayed(pending, 150); }
            return;
        }
        if (histCache.isEmpty()) histCache = loadPersist();
        // riwayat akun langsung tampil (dari simpanan), lalu diperbarui dari YouTube
        List<String> cached = new ArrayList<>();
        for (String x : histCache) if (s.isEmpty() || x.toLowerCase().contains(low)) cached.add(x);
        acctHist = new HashSet<>(cached);
        applySuggest(cached, new ArrayList<String>(), new ArrayList<String>(), s.isEmpty());
        pending = () -> loadAccount(s, 0);
        h.postDelayed(pending, s.isEmpty() ? 0 : 150);
    }

    /** Riwayat akun (kotak kosong): beberapa jalur, semua memakai sesi akun. */
    private LinkedHashSet<String> histChain(StringBuilder err) {
        LinkedHashSet<String> got = new LinkedHashSet<>();
        try { for (String[] x : Auth.suggest(this, "")) if (x[1].equals("1")) got.add(x[0]); }
        catch (Throwable e) { err.append("InnerTube: ").append(e.getMessage()); }
        if (got.isEmpty()) try { got.addAll(Auth.accountSuggest(this, "")); }
        catch (Throwable e) { err.append(" | WebView: ").append(e.getMessage()); }
        return got;
    }

    /** Kotak kosong = riwayat akun. Mengetik = riwayat akun yang cocok dulu, lalu saran global YouTube. */
    private void loadAccount(final String s, final int attempt) {
        final int g = hgen;
        if (scraper == null || !Auth.loggedIn(this)) { loadChain(s, attempt); return; }
        // sumber utama: tampilan pencarian YouTube sendiri (riwayat akun + saran global, urutannya persis YouTube)
        scraper.query(s, rows -> {
            if (g != hgen || !q.getText().toString().trim().equals(s)) return;
            List<String> r = new ArrayList<>(); Set<String> hh = new HashSet<>(); List<String> fl = new ArrayList<>();
            for (String[] x : rows) { r.add(x[0]); if (s.isEmpty() || x[1].equals("1")) { hh.add(x[0]); fl.add(x[0]); } }
            if (r.isEmpty()) {
                if (s.isEmpty() && attempt < 2) h.postDelayed(() -> { if (g == hgen) loadAccount(s, attempt + 1); }, 1200);
                else loadChain(s, attempt);
                return;
            }
            if (!fl.isEmpty()) addHist(fl, false);
            acctHist = hh;
            applySuggest(r, new ArrayList<String>(), new ArrayList<String>(), s.isEmpty());
            note.setVisibility(View.GONE);
        });
    }

    /** Cadangan bila tampilan YouTube tak memberi baris: jalur server (riwayat akun + saran global). */
    private void loadChain(final String s, final int attempt) {
        final int g = hgen;
        final boolean in = Auth.loggedIn(this);
        new Thread(() -> {
            final LinkedHashSet<String> hist = new LinkedHashSet<>();
            final List<String> glob = new ArrayList<>();
            final StringBuilder err = new StringBuilder();
            if (!s.isEmpty()) {
                try { for (String[] x : Auth.suggestFlagged(this, s)) { if (x[1].equals("1")) hist.add(x[0]); else glob.add(x[0]); } }
                catch (Throwable e) { err.append("Suggest: ").append(e.getMessage()); }
                if (in) try { for (String[] x : Auth.suggest(this, s)) { if (x[1].equals("1")) hist.add(x[0]); else glob.add(x[0]); } } catch (Throwable ignored) { }
                if (glob.isEmpty() && hist.isEmpty()) try { glob.addAll(Auth.accountSuggest(this, s)); } catch (Throwable e) { err.append(" | ").append(e.getMessage()); }
                if (in && histCache.isEmpty()) { LinkedHashSet<String> hc = histChain(err); if (!hc.isEmpty()) addHist(hc, false); }
                if (in && !hist.isEmpty()) addHist(hist, false);
            } else if (in) {
                LinkedHashSet<String> hc = histChain(err);
                if (!hc.isEmpty()) addHist(hc, false);
                if (histCache.isEmpty() && attempt == 2 && g == hgen) harvest(g);   // cadangan: kumpulkan dari awalan huruf
            }
            runOnUiThread(() -> {
                if (g != hgen || !q.getText().toString().trim().equals(s)) return;
                if (s.isEmpty() && in && histCache.isEmpty() && attempt < 3) {   // WebView data bisa belum siap saat halaman baru dibuka: coba lagi
                    h.postDelayed(() -> { if (g == hgen) loadChain(s, attempt + 1); }, 1500);
                    return;
                }
                showAccount(s, hist, glob, err.toString());
            });
        }).start();
    }

    /** Kumpulkan riwayat akun dengan menanyakan awalan a-z ke server (entri bertanda riwayat saja). Hasil disimpan. */
    private void harvest(final int g) {
        final String letters = "abcdefghijklmnopqrstuvwxyz";
        for (int i = 0; i < letters.length(); i++) {
            if (g != hgen || isDestroyed()) return;
            final String c = String.valueOf(letters.charAt(i));
            List<String> f = new ArrayList<>();
            try { for (String[] x : Auth.suggestFlagged(this, c)) if (x[1].equals("1")) f.add(x[0]); } catch (Throwable ignored) { }
            if (f.isEmpty()) try { for (String[] x : Auth.suggest(this, c)) if (x[1].equals("1")) f.add(x[0]); } catch (Throwable ignored) { }
            if (!f.isEmpty()) addHist(f, false);
            if (i % 6 == 5) runOnUiThread(() -> {
                if (g != hgen || !q.getText().toString().trim().isEmpty()) return;
                showAccount("", new LinkedHashSet<String>(), new ArrayList<String>(), "");
            });
        }
    }

    private void showAccount(String s, Set<String> hist, List<String> glob, String err) {
        final String low = s.toLowerCase();
        List<String> out = new ArrayList<>(hist);
        Set<String> have = new HashSet<>();
        for (String x : out) have.add(x.toLowerCase());
        for (String x : histCache) if ((s.isEmpty() || x.toLowerCase().contains(low)) && have.add(x.toLowerCase())) out.add(x);
        acctHist = new HashSet<>(out);
        applySuggest(out, new ArrayList<String>(), glob, s.isEmpty());
        if (out.isEmpty() && glob.isEmpty()) { note.setText("Tidak ada riwayat akun" + (err.isEmpty() ? "" : " — " + err)); note.setVisibility(View.VISIBLE); }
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

    @Override protected void onDestroy() { if (scraper != null) scraper.destroy(); super.onDestroy(); }
}
