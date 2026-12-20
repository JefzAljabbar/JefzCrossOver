package com.jefz.yt;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.EditText;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Pencarian: riwayat + saran saat mengetik (seperti YouTube), lalu hasil dengan scroll tanpa batas. */
public class SearchActivity extends Activity {
    private final List<String> sugg = new ArrayList<>();
    private final Set<String> hist = new HashSet<>();   // saran yang berasal dari riwayat (akun Google / lokal)
    private final Map<String, List<String>> pubCache = new HashMap<>();   // saran global per teks ketikan
    private BaseAdapter sa;
    private ListView sl;
    private FeedList fl;
    private EditText q;
    private ImageView clear;
    private TextView note;
    private final Handler h = new Handler(Looper.getMainLooper());
    private Runnable pending;
    private float d;

    private boolean showingResults;   // true: yang tampil adalah hasil pencarian (bukan daftar saran)
    private boolean suppress;         // true: perubahan teks datang dari kode, bukan dari pengetikan
    private String lastGo = "";
    private long lastGoAt;
    private String noteMsg = "";
    private boolean fallbackBusy;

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
        back.setClickable(true);
        back.setOnClickListener(v -> onBackPressed());
        bar.addView(back, new LinearLayout.LayoutParams(Math.round(48 * d), Math.round(48 * d)));
        q = new EditText(this);
        q.setHint("Search YouTube"); q.setHintTextColor(JTheme.sub()); q.setTextColor(JTheme.text());
        q.setBackground(null); q.setSingleLine(true); q.setTextSize(16);
        q.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        bar.addView(q, new LinearLayout.LayoutParams(0, -2, 1f));
        clear = new ImageView(this);
        clear.setImageResource(R.drawable.ic_close);
        clear.setPadding(p, p, p, p);
        clear.setClickable(true);
        clear.setContentDescription("Clear");
        clear.setVisibility(View.INVISIBLE);
        clear.setOnClickListener(v -> { setQuery(""); showSuggest(); showKeyboard(); });
        bar.addView(clear, new LinearLayout.LayoutParams(Math.round(48 * d), Math.round(48 * d)));
        ImageView go = new ImageView(this);
        go.setImageResource(R.drawable.ic_search);
        go.setPadding(p, p, p, p);
        go.setClickable(true);
        go.setContentDescription("Search");
        go.setOnClickListener(v -> go(q.getText().toString()));   // cadangan bila keyboard tidak mengirim aksi "cari"
        bar.addView(go, new LinearLayout.LayoutParams(Math.round(48 * d), Math.round(48 * d)));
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
            if (i < 0 || i >= sugg.size()) return;
            go(sugg.get(i));   // go() mengisi kotak tanpa memicu pembaruan saran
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
        if (Auth.loggedIn(this)) { stackHost = stack; loadSavedHist(); histVerified = !histCache.isEmpty(); }   // halaman Aktivitas Google (tersembunyi): riwayat akun

        q.setOnEditorActionListener((v, id, e) -> {
            if (e != null && e.getAction() != KeyEvent.ACTION_DOWN) return true;   // Enter dikirim DOWN+UP: proses sekali
            go(q.getText().toString());
            return true;
        });
        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable e) {
                if (suppress) return;
                updateClear();
                showSuggest();   // mengetik = kembali ke daftar saran (seperti YouTube)
            }
        });
        showSuggest();
        startActivityHistory();
        q.requestFocus();
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    }

    // ---------- keyboard / kotak cari ----------

    private void showKeyboard() {
        q.requestFocus();
        h.postDelayed(() -> {
            if (destroyed) return;
            InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (im != null) im.showSoftInput(q, InputMethodManager.SHOW_IMPLICIT);
        }, 80);
    }

    private void hideKeyboard() {
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(q.getWindowToken(), 0);
    }

    private void updateClear() { clear.setVisibility(q.length() > 0 ? View.VISIBLE : View.INVISIBLE); }

    /** Ubah isi kotak dari kode tanpa memicu pembaruan daftar saran. */
    private void setQuery(String t) {
        suppress = true;
        try { q.setText(t); q.setSelection(q.length()); } finally { suppress = false; }
        updateClear();
    }

    @Override public void onBackPressed() {
        if (showingResults) { showSuggest(); showKeyboard(); }   // dari hasil: kembali ke saran dulu
        else super.onBackPressed();
    }

    // ---------- menjalankan pencarian ----------

    private void go(String text) {
        text = text.trim();
        if (text.isEmpty()) return;
        long now = SystemClock.uptimeMillis();
        if (text.equalsIgnoreCase(lastGo) && now - lastGoAt < 600) return;   // aksi ganda (Enter + tombol) = satu pencarian
        lastGo = text; lastGoAt = now;

        Store.addSearch(this, text);   // selalu dicatat lokal: tetap ada walau riwayat akun belum/ gagal dimuat
        if (Auth.loggedIn(this)) {     // langsung teratas & disimpan (riwayat akun dicatat YouTube sendiri lewat Auth.recordSearch)
            mergeHist(new ArrayList<String>());
            saveHist();
        }
        setQuery(text);
        showingResults = true;
        if (pending != null) h.removeCallbacks(pending);
        hideKeyboard();
        sl.setVisibility(View.GONE); fl.sr.setVisibility(View.VISIBLE);
        note.setVisibility(View.GONE);
        fl.load(FeedList.search(this, text, null));
    }

    // ---------- riwayat akun ----------

    private volatile List<String> histCache = new ArrayList<>();   // riwayat akun terakhir yang berhasil dimuat
    private volatile boolean destroyed;
    private static final String DEEP_KEY = "acct_search_hist4", DEEP_TS = "acct_search_hist4_ts";
    private static final int MAX_HIST = 50;                       // batas riwayat yang disimpan
    private static final int MAX_HIST_TYPING = 6;                 // riwayat yang tampil saat mengetik (sisanya saran YouTube)
    private static final int MAX_PUBLIC = 8;
    private static final long FRESH_MS = 60_000L;                 // riwayat tersimpan dianggap segar 1 menit
    private FrameLayout stackHost;
    private volatile boolean histVerified;   // true: histCache berasal dari Aktivitas Google / simpanan sebelumnya
    private MyActivityScraper act;

    private android.content.SharedPreferences store() { return getSharedPreferences("store", MODE_PRIVATE); }

    /**
     * Gabung tanpa menghapus: pencarian dari aplikasi ini (paling baru) di depan, lalu data baru dari server
     * (urutan terbaru dulu), lalu sisa daftar lama. Tanpa duplikat, maks MAX_HIST. Tidak pernah mengecilkan daftar.
     */
    private synchronized void mergeHist(java.util.Collection<String> fresh) {
        LinkedHashSet<String> m = new LinkedHashSet<>();
        Set<String> low = new HashSet<>();
        for (String x : Store.searches(this)) if (low.add(x.toLowerCase())) m.add(x);
        for (String x : fresh) if (low.add(x.toLowerCase())) m.add(x);
        for (String x : histCache) if (low.add(x.toLowerCase())) m.add(x);
        List<String> out = new ArrayList<>(m);
        histCache = out.size() > MAX_HIST ? new ArrayList<>(out.subList(0, MAX_HIST)) : out;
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
        List<String> c = histCache;
        if (c.isEmpty()) return;   // jangan pernah menimpa simpanan dengan daftar kosong
        JSONArray a = new JSONArray();
        for (int i = 0; i < c.size() && i < MAX_HIST; i++) a.put(c.get(i));
        store().edit().putString(DEEP_KEY, a.toString()).apply();
    }

    /** Muat riwayat pencarian asli dari Aktivitas Google (maks 50). Dilewati bila daftar tersimpan masih segar. */
    private void startActivityHistory() {
        if (stackHost == null || destroyed) return;
        boolean fresh = histVerified && !histCache.isEmpty() && System.currentTimeMillis() - store().getLong(DEEP_TS, 0) < FRESH_MS;
        if (fresh) return;
        if (act != null) { act.destroy(); act = null; }
        act = new MyActivityScraper(this, stackHost);
        act.start(this, MAX_HIST, (items, done, status) -> {
            if (destroyed) return;
            if (!items.isEmpty()) {
                List<String> before = histCache;
                mergeHist(items);   // digabung, BUKAN mengganti: hasil parsial tidak menghapus riwayat
                histVerified = true;
                if (!histCache.equals(before) && !showingResults) refreshList(false);
                if (done) { saveHist(); store().edit().putLong(DEEP_TS, System.currentTimeMillis()).apply(); }
            }
            if (done) {
                if (act != null) { act.destroy(); act = null; }   // bebaskan WebView berat setelah selesai
                if (items.isEmpty() && histCache.isEmpty() && !status.isEmpty()) {
                    noteMsg = "Aktivitas Google: " + status;
                    if (!showingResults) refreshList(false);
                }
            }
        });
    }

    /** Cadangan sementara (sebelum Aktivitas Google selesai): saran server kotak kosong. */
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

    /** Kotak kosong + belum ada riwayat sama sekali: coba jalur server (koneksi bisa belum siap saat halaman baru dibuka). */
    private void loadFallbackHistory(final int attempt) {
        if (fallbackBusy || destroyed) return;
        fallbackBusy = true;
        new Thread(() -> {
            final StringBuilder err = new StringBuilder();
            final LinkedHashSet<String> got = histChain(err);
            runOnUiThread(() -> {
                fallbackBusy = false;
                if (destroyed) return;
                if (!got.isEmpty()) {
                    mergeHist(got); saveHist();
                    if (!showingResults) refreshList(false);
                } else if (attempt < 3) {
                    h.postDelayed(() -> { if (!destroyed && histCache.isEmpty()) loadFallbackHistory(attempt + 1); }, 1500);
                } else if (histCache.isEmpty()) {
                    noteMsg = "Tidak ada riwayat akun" + (err.length() == 0 ? "" : " — " + err);
                    if (!showingResults) refreshList(false);
                }
            });
        }).start();
    }

    // ---------- daftar saran ----------

    /** Dipanggil dari pengguna (mengetik / X / Back): tampilkan daftar saran, sembunyikan hasil. */
    private void showSuggest() {
        showingResults = false;
        sl.setVisibility(View.VISIBLE); fl.sr.setVisibility(View.GONE); fl.pb.setVisibility(View.GONE);
        refreshList(true);
    }

    /** Hanya memperbarui ISI daftar (tidak mengubah mana yang tampil). allowFetch: boleh memuat saran global. */
    private void refreshList(boolean allowFetch) {
        final String s = q.getText().toString().trim();
        final String low = s.toLowerCase();
        final boolean in = Auth.loggedIn(this);
        List<String> mine = new ArrayList<>();
        List<String> source = in ? histCache : Store.searches(this);
        for (String x : source) {
            if (s.isEmpty() || x.toLowerCase().contains(low)) mine.add(x);
            if (!s.isEmpty() && mine.size() >= MAX_HIST_TYPING) break;
        }
        List<String> pub = s.isEmpty() ? null : pubCache.get(low);
        applySuggest(mine, pub == null ? new ArrayList<String>() : pub);

        boolean empty = s.isEmpty() && mine.isEmpty();
        note.setText(noteMsg);
        note.setVisibility(empty && !noteMsg.isEmpty() ? View.VISIBLE : View.GONE);

        if (!allowFetch) return;
        if (pending != null) h.removeCallbacks(pending);
        if (!s.isEmpty() && pub == null) {
            pending = () -> fetchPublic(s);
            h.postDelayed(pending, 150);
        } else if (s.isEmpty() && in && histCache.isEmpty() && !histVerified) {
            pending = () -> loadFallbackHistory(0);
            h.post(pending);
        }
    }

    /** Saran global YouTube untuk teks yang diketik (muncul setelah riwayat yang cocok). */
    private void fetchPublic(final String s) {
        final String key = s.toLowerCase();
        new Thread(() -> {
            final List<String> got = new ArrayList<>();
            try { for (String[] x : Auth.suggest(this, s)) got.add(x[0]); } catch (Throwable ignored) { }
            if (got.isEmpty()) try { for (String[] x : Auth.suggestFlagged(this, s)) got.add(x[0]); } catch (Throwable ignored) { }
            runOnUiThread(() -> {
                if (destroyed || got.isEmpty()) return;
                pubCache.put(key, got);
                if (!showingResults && q.getText().toString().trim().equals(s)) refreshList(false);
            });
        }).start();
    }

    /** Susun daftar: riwayat dulu (ikon jam), lalu saran global (ikon kaca pembesar), tanpa duplikat. */
    private void applySuggest(List<String> mine, List<String> pub) {
        sugg.clear(); hist.clear();
        Set<String> seen = new HashSet<>();
        for (String x : mine) if (seen.add(x.toLowerCase())) { sugg.add(x); hist.add(x); }
        int n = 0;
        for (String x : pub) if (n < MAX_PUBLIC && seen.add(x.toLowerCase())) { sugg.add(x); n++; }
        sa.notifyDataSetChanged();
    }

    // ---------- siklus hidup ----------

    @Override protected void onResume() {
        super.onResume();
        if (!showingResults) refreshList(false);   // riwayat terbaru langsung tampil saat kembali ke halaman ini
    }

    @Override protected void onStop() {
        if (Auth.loggedIn(this)) saveHist();
        super.onStop();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        h.removeCallbacksAndMessages(null);
        if (act != null) act.destroy();
        super.onDestroy();
    }
}
