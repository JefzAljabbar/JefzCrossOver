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
        if (Auth.loggedIn(this)) { loadSavedHist(); scraper = new SuggestScraper(this, stack); }   // halaman cari YouTube sungguhan (tersembunyi): saran + riwayat akun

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

    private volatile List<String> histCache = new ArrayList<>();   // riwayat akun terakhir yang berhasil dimuat (kotak kosong)
    private volatile boolean destroyed, deepRunning;
    private static final String DEEP_KEY = "acct_search_hist3";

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
            for (int i = 0; i < a.length(); i++) l.add(a.getString(i));
            mergeHist(l);
        } catch (Throwable ignored) { }
    }

    private void saveHist() {
        JSONArray a = new JSONArray();
        for (String x : histCache) a.put(x);
        store().edit().putString(DEEP_KEY, a.toString()).apply();
    }

    /**
     * Server hanya memberi ~10 riwayat untuk kotak kosong. Untuk menampilkan SEMUA riwayat pencarian akun, telusuri awalan
     * (a-z, 0-9, lalu dua huruf bila satu awalan penuh): YouTube mengembalikan entri riwayat yang cocok dengan awalan itu.
     */
    private void deepLoad(final List<String> recent) {
        if (deepRunning || destroyed || !Auth.loggedIn(this)) return;
        deepRunning = true;
        new Thread(() -> {
            java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newFixedThreadPool(4);
            try {
                final LinkedHashSet<String> col = new LinkedHashSet<>();
                final Set<String> low = new HashSet<>();
                for (String x : recent) if (low.add(x.toLowerCase())) col.add(x);
                final String chars = "abcdefghijklmnopqrstuvwxyz0123456789";
                List<String> level = new ArrayList<>();
                for (char ch : chars.toCharArray()) level.add(String.valueOf(ch));
                final java.util.concurrent.atomic.AtomicInteger fails = new java.util.concurrent.atomic.AtomicInteger();
                int calls = 0, depth = 0;
                boolean complete = true;
                while (!level.isEmpty() && depth < 3 && !destroyed) {
                    if (calls + level.size() > 400) { complete = false; level = level.subList(0, Math.max(0, 400 - calls)); if (level.isEmpty()) break; }
                    List<java.util.concurrent.Callable<Object[]>> jobs = new ArrayList<>();
                    for (final String pre : level) jobs.add(() -> {
                        List<String> hits = new ArrayList<>();
                        // HANYA entri bertipe riwayat (143) dari server; saran umum/rekomendasi tidak pernah ikut
                        try { for (String[] x : Auth.suggestFlagged(this, pre)) if (x[1].equals("1") && !hits.contains(x[0])) hits.add(x[0]); } catch (Throwable e) { fails.incrementAndGet(); }
                        return new Object[]{pre, hits};
                    });
                    calls += level.size();
                    List<String> next = new ArrayList<>();
                    for (java.util.concurrent.Future<Object[]> f : ex.invokeAll(jobs)) {
                        Object[] r = f.get();
                        @SuppressWarnings("unchecked") List<String> hits = (List<String>) r[1];
                        for (String x : hits) if (low.add(x.toLowerCase())) col.add(x);
                        if (hits.size() >= 4) for (char ch : chars.toCharArray()) next.add(r[0] + String.valueOf(ch));   // awalan penuh: perdalam
                    }
                    appendHist(col); saveHist();
                    runOnUiThread(() -> { if (!destroyed && q.getText().toString().trim().isEmpty()) showAccount("", new LinkedHashSet<>(histCache), ""); });
                    if (fails.get() > level.size() * 2 / 3 + 8) { complete = false; break; }
                    level = next; depth++;
                }
                if (complete && level.isEmpty() && !destroyed && !col.isEmpty()) {   // selesai penuh: buang entri lama yang sudah dihapus dari akun
                    histCache = new ArrayList<>(col);
                    saveHist();
                    runOnUiThread(() -> { if (!destroyed && q.getText().toString().trim().isEmpty()) showAccount("", new LinkedHashSet<>(histCache), ""); });
                }
            } catch (Throwable ignored) {
            } finally { ex.shutdownNow(); deepRunning = false; }
        }).start();
    }

    /** Tambahkan entri baru ke ujung daftar yang sudah ada (tanpa mengubah urutan yang ada). */
    private synchronized void appendHist(java.util.Collection<String> more) {
        LinkedHashSet<String> m = new LinkedHashSet<>();
        Set<String> low = new HashSet<>();
        for (String x : histCache) if (low.add(x.toLowerCase())) m.add(x);
        for (String x : more) if (low.add(x.toLowerCase())) m.add(x);
        histCache = new ArrayList<>(m);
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

    /** Riwayat akun (kotak kosong): saran server untuk query kosong = pencarian terakhir akun. Beberapa jalur, semua memakai sesi akun. */
    private volatile boolean histAuth;   // true: daftar dari client ANDROID = riwayat lengkap & berurutan (tak perlu penelusuran awalan)

    private LinkedHashSet<String> histChain(StringBuilder err) {
        LinkedHashSet<String> got = new LinkedHashSet<>();
        histAuth = false;
        try { got.addAll(Auth.suggestAndroid(this, "")); if (!got.isEmpty()) { histAuth = true; return got; } }
        catch (Throwable e) { err.append("Android: ").append(e.getMessage()); }
        try { for (String[] x : Auth.suggestFlagged(this, "")) if (x[1].equals("1")) got.add(x[0]); }
        catch (Throwable e) { err.append(" | flagged: ").append(e.getMessage()); }
        if (got.isEmpty()) try { for (String[] x : Auth.suggest(this, "")) if (x[1].equals("1")) got.add(x[0]); }
        catch (Throwable e) { err.append(" | InnerTube: ").append(e.getMessage()); }
        if (got.isEmpty()) try { got.addAll(Auth.accountSuggest(this, "")); }
        catch (Throwable e) { err.append(" | WebView: ").append(e.getMessage()); }
        if (got.isEmpty()) try { got.addAll(Auth.accountSuggestOk(this, "")); }
        catch (Throwable e) { err.append(" | OkHttp: ").append(e.getMessage()); }
        return got;
    }

    /** HANYA riwayat pencarian akun: kotak kosong = riwayat; mengetik = riwayat yang cocok (tanpa saran umum). */
    private void loadAccount(final String s, final int attempt) {
        new Thread(() -> {
            final LinkedHashSet<String> got = new LinkedHashSet<>();
            final StringBuilder err = new StringBuilder();
            if (!s.isEmpty()) {   // entri yang ditandai riwayat oleh YouTube untuk teks ini
                try { for (String[] x : Auth.suggest(this, s)) if (x[1].equals("1")) got.add(x[0]); } catch (Throwable ignored) { }
                try { for (String[] x : Auth.suggestFlagged(this, s)) if (x[1].equals("1")) got.add(x[0]); } catch (Throwable ignored) { }
            }
            if (s.isEmpty() || histCache.isEmpty()) {
                LinkedHashSet<String> hc = histChain(err);
                if (!hc.isEmpty() && histAuth) { histCache = new ArrayList<>(hc); saveHist(); }   // riwayat asli akun: ganti seluruhnya
                else if (!hc.isEmpty()) {
                    mergeHist(hc);   // gabung, jangan timpa: daftar lengkap hasil penelusuran tetap ada
                    if (s.isEmpty()) deepLoad(new ArrayList<>(hc));
                }
            }
            if (s.isEmpty()) got.addAll(histCache);
            runOnUiThread(() -> {
                if (!q.getText().toString().trim().equals(s)) return;
                if (s.isEmpty() && got.isEmpty() && attempt < 4) {   // saat halaman baru dibuka koneksi data bisa belum siap: coba lagi
                    h.postDelayed(() -> { if (q.getText().toString().trim().isEmpty()) loadAccount(s, attempt + 1); }, 1500);
                    return;
                }
                if (!got.isEmpty() || !s.isEmpty() || scraper == null) { showAccount(s, got, err.toString()); return; }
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
        List<String> out = new ArrayList<>(got);
        if (s.isEmpty()) { if (!out.isEmpty()) mergeHist(out); }
        else {   // yang diketik: tambah riwayat akun yang cocok dari daftar yang sudah dimuat
            Set<String> have = new HashSet<>();
            for (String x : out) have.add(x.toLowerCase());
            for (String x : histCache) if (x.toLowerCase().contains(low) && have.add(x.toLowerCase())) out.add(x);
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

    @Override protected void onDestroy() { destroyed = true; if (scraper != null) scraper.destroy(); super.onDestroy(); }
}
