package com.jefz.yt;

import android.content.Context;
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
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pencarian: riwayat + saran saat mengetik (seperti YouTube), lalu hasil dengan scroll tanpa batas.
 *
 * Kotak kosong: HANYA riwayat pencarian AKUN, tanpa daftar rekomendasi lain. Sumbernya dua, paralel: Aktivitas Google
 * (MyActivityScraper) dan WebView (InnerTube / saran sesi akun yang bertanda riwayat). Keduanya digabung; sumber yang gagal
 * tidak pernah menghapus yang sudah ada.
 * Saat mengetik: riwayat akun yang cocok DI ATAS, lalu entri riwayat dari server, lalu seluruh saran YouTube.
 */
final class SearchDrop extends FrameLayout {
    private final Activity cx;
    private final Runnable closer;
    private final List<String> sugg = new ArrayList<>();
    private final Set<String> hist = new HashSet<>();   // saran bertanda riwayat (ikon jam)
    private final Map<String, List<String[]>> srvCache = new HashMap<>();   // saran server per teks ketikan: {teks, "1" bila riwayat akun}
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

    // ---- riwayat akun ----
    private static final String ACCT_KEY = "acct_search_hist5", ACCT_TS = "acct_search_hist5_ts";   // kunci baru: simpanan lama tercampur lokal
    private static final int MAX_ACCT = 60, MAX_SHOWN = 80, MAX_HIST_TYPING = 8, MAX_PUBLIC = 10;
    private static final long FRESH_MS = 60_000L;
    private volatile List<String> acct = new ArrayList<>();   // HANYA dari akun
    private volatile boolean acctLoaded, destroyed;
    private int srcPending;
    private String errScr = "", errSrv = "";
    private FrameLayout stackHost;
    private MyActivityScraper act;

    SearchDrop(Activity a, Runnable onClose) {
        super(a);
        cx = a; closer = onClose;
        Net.init();
        d = getResources().getDisplayMetrics().density;
        final int p = Math.round(12 * d);

        FrameLayout stack = new FrameLayout(cx);
        LinearLayout root = new LinearLayout(cx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setPadding(p, p / 2, p, 0);

        LinearLayout bar = new LinearLayout(cx);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(Net.pane(24, d));
        ImageView back = new ImageView(cx);
        back.setImageResource(R.drawable.ic_back);
        back.setPadding(p, p, p, p);
        back.setClickable(true);
        back.setOnClickListener(v -> closer.run());
        bar.addView(back, new LinearLayout.LayoutParams(Math.round(48 * d), Math.round(48 * d)));
        q = new EditText(cx);
        q.setHint("Search YouTube"); q.setHintTextColor(JTheme.sub()); q.setTextColor(JTheme.text());
        q.setBackground(null); q.setSingleLine(true); q.setTextSize(16);
        q.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        bar.addView(q, new LinearLayout.LayoutParams(0, -2, 1f));
        clear = new ImageView(cx);
        clear.setImageResource(R.drawable.ic_close);
        clear.setPadding(p, p, p, p);
        clear.setClickable(true);
        clear.setContentDescription("Clear");
        clear.setVisibility(View.INVISIBLE);
        clear.setOnClickListener(v -> { setQuery(""); showSuggest(); showKeyboard(); });
        bar.addView(clear, new LinearLayout.LayoutParams(Math.round(48 * d), Math.round(48 * d)));
        ImageView go = new ImageView(cx);
        go.setImageResource(R.drawable.ic_search);
        go.setPadding(p, p, p, p);
        go.setClickable(true);
        go.setContentDescription("Search");
        go.setOnClickListener(v -> go(q.getText().toString()));   // cadangan bila keyboard tidak mengirim aksi "cari"
        bar.addView(go, new LinearLayout.LayoutParams(Math.round(48 * d), Math.round(48 * d)));
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        note = new TextView(cx);   // status riwayat akun
        note.setTextColor(JTheme.sub()); note.setTextSize(12);
        note.setPadding(p, p / 2, p, 0);
        note.setVisibility(View.GONE);
        root.addView(note, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout body = new FrameLayout(cx);
        sl = new ListView(cx);
        sl.setDivider(null);
        sa = new BaseAdapter() {
            public int getCount() { return sugg.size(); }
            public Object getItem(int i) { return i < sugg.size() ? sugg.get(i) : ""; }
            public long getItemId(int i) { return i; }
            public View getView(int i, View cv, ViewGroup g) {
                TextView t = new TextView(cx);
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
        fl = new FeedList(cx, d);
        fl.shortShelf = true;
        fl.lv.setPadding(0, p, 0, p);
        fl.sr.setVisibility(View.GONE);
        body.addView(fl.sr, new FrameLayout.LayoutParams(-1, -1));
        body.addView(fl.pb, fl.pbParams(d));
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
        stack.addView(root, new FrameLayout.LayoutParams(-1, -1));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(JTheme.cur().bg | 0xFF000000); bg.setCornerRadii(new float[]{0, 0, 0, 0, 24 * d, 24 * d, 24 * d, 24 * d});
        stack.setBackground(bg); stack.setClickable(true);
        setBackgroundColor(0x99000000);
        setOnClickListener(v -> closer.run());   // ketuk di luar panel = tutup
        LayoutParams lp = new LayoutParams(-1, -1);
        lp.bottomMargin = Math.round(84 * d);
        addView(stack, lp);
        Fonts.apply(this);

        if (Auth.loggedIn(cx)) { stackHost = stack; loadSavedAcct(); }
        else noteMsg = "Masuk lewat tab You untuk menampilkan riwayat pencarian akun.";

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
        startAccountHistory();
        q.requestFocus();
        showKeyboard();
    }

    // ---------- keyboard / kotak cari ----------

    private void showKeyboard() {
        q.requestFocus();
        h.postDelayed(() -> {
            if (destroyed) return;
            InputMethodManager im = (InputMethodManager) cx.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (im != null) im.showSoftInput(q, InputMethodManager.SHOW_IMPLICIT);
        }, 80);
    }

    private void hideKeyboard() {
        InputMethodManager im = (InputMethodManager) cx.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(q.getWindowToken(), 0);
    }

    private void updateClear() { clear.setVisibility(q.length() > 0 ? View.VISIBLE : View.INVISIBLE); }

    /** Ubah isi kotak dari kode tanpa memicu pembaruan daftar saran. */
    private void setQuery(String t) {
        suppress = true;
        try { q.setText(t); q.setSelection(q.length()); } finally { suppress = false; }
        updateClear();
    }

    // ---------- menjalankan pencarian ----------

    private void go(String text) {
        text = text.trim();
        if (text.isEmpty()) return;
        long now = SystemClock.uptimeMillis();
        if (text.equalsIgnoreCase(lastGo) && now - lastGoAt < 600) return;   // aksi ganda (Enter + tombol) = satu pencarian
        lastGo = text; lastGoAt = now;

        if (Auth.loggedIn(cx)) { mergeAcct(java.util.Collections.singleton(text)); saveAcct(); }   // dicatat YouTube ke akun (Auth.recordSearch); di sini langsung teratas
        setQuery(text);
        showingResults = true;
        if (pending != null) h.removeCallbacks(pending);
        hideKeyboard();
        sl.setVisibility(View.GONE); fl.sr.setVisibility(View.VISIBLE);
        note.setVisibility(View.GONE);
        fl.load(FeedList.search(cx, text, null));
    }

    // ---------- riwayat akun: simpanan ----------

    private android.content.SharedPreferences store() { return cx.getSharedPreferences("store", Context.MODE_PRIVATE); }

    private void loadSavedAcct() {
        try {
            JSONArray a = new JSONArray(store().getString(ACCT_KEY, "[]"));
            List<String> l = new ArrayList<>();
            for (int i = 0; i < a.length() && l.size() < MAX_ACCT; i++) l.add(a.getString(i));
            acct = l; acctLoaded = !l.isEmpty();
        } catch (Throwable ignored) { }
    }

    private void saveAcct() {
        List<String> c = acct;
        if (c.isEmpty()) return;   // jangan pernah menimpa simpanan dengan daftar kosong
        JSONArray a = new JSONArray();
        for (int i = 0; i < c.size() && i < MAX_ACCT; i++) a.put(c.get(i));
        store().edit().putString(ACCT_KEY, a.toString()).apply();
    }

    /** Gabung tanpa menghapus: data baru (terbaru dulu) di depan, lalu sisa daftar lama. Mengembalikan true bila berubah. */
    private synchronized boolean mergeAcct(Collection<String> fresh) {
        LinkedHashSet<String> m = new LinkedHashSet<>();
        Set<String> low = new HashSet<>();
        for (String x : fresh) { String t = x == null ? "" : x.trim(); if (!t.isEmpty() && low.add(t.toLowerCase())) m.add(t); }
        for (String x : acct) if (low.add(x.toLowerCase())) m.add(x);
        List<String> out = new ArrayList<>(m);
        if (out.size() > MAX_ACCT) out = new ArrayList<>(out.subList(0, MAX_ACCT));
        boolean changed = !out.equals(acct);
        acct = out;
        if (!out.isEmpty()) { acctLoaded = true; noteMsg = ""; }
        return changed;
    }

    // ---------- riwayat akun: pengambilan (2 sumber paralel) ----------

    private void startAccountHistory() {
        if (!Auth.loggedIn(cx) || destroyed) return;
        boolean fresh = acctLoaded && System.currentTimeMillis() - store().getLong(ACCT_TS, 0) < FRESH_MS;
        if (fresh) return;
        errScr = ""; errSrv = "";
        srcPending = stackHost != null ? 2 : 1;
        startServerHistory(0);                    // cepat: saran server untuk kotak kosong
        if (stackHost != null) startScraper();    // lengkap: Aktivitas Google
    }

    private void startScraper() {
        if (act != null) { act.destroy(); act = null; }
        act = new MyActivityScraper(cx, stackHost);
        act.start(cx, MAX_ACCT, (items, done, status) -> {
            if (destroyed) return;
            if (!items.isEmpty() && mergeAcct(items) && !showingResults) refreshList(false);
            if (done) {
                if (act != null) { act.destroy(); act = null; }   // bebaskan WebView berat
                if (items.isEmpty()) errScr = status == null ? "" : status;
                sourceDone();
            }
        });
    }

    private void startServerHistory(final int attempt) {
        new Thread(() -> {
            final StringBuilder err = new StringBuilder();
            final LinkedHashSet<String> got = serverHistory(err);
            cx.runOnUiThread(() -> {
                if (destroyed) return;
                if (!got.isEmpty()) {
                    if (mergeAcct(got) && !showingResults) refreshList(false);
                    sourceDone();
                } else if (attempt < 2) {   // koneksi bisa belum siap saat halaman baru dibuka
                    h.postDelayed(() -> { if (!destroyed) startServerHistory(attempt + 1); }, 1500);
                } else { errSrv = err.toString(); sourceDone(); }
            });
        }).start();
    }

    /** Riwayat akun dari server lewat WebView: HANYA entri yang bertanda riwayat tegas (bukan rekomendasi/saran umum). */
    private LinkedHashSet<String> serverHistory(StringBuilder err) {
        LinkedHashSet<String> got = new LinkedHashSet<>();
        try { for (String[] x : Auth.suggest(cx, "")) if (x[1].equals("1")) got.add(x[0]); }
        catch (Throwable e) { err.append("InnerTube: ").append(e.getMessage()); }
        if (got.isEmpty()) try { for (String[] x : Auth.suggestFlagged(cx, "")) if (x[1].equals("1")) got.add(x[0]); }
        catch (Throwable e) { err.append(" | WebView: ").append(e.getMessage()); }
        return got;
    }

    private void sourceDone() {
        if (--srcPending > 0) return;
        if (!acct.isEmpty()) {
            saveAcct();
            store().edit().putLong(ACCT_TS, System.currentTimeMillis()).apply();
        } else {   // dua-duanya gagal dan belum ada simpanan: tampilkan alasannya
            StringBuilder sb = new StringBuilder("Riwayat akun tidak termuat");
            if (!errScr.isEmpty()) sb.append(" — Aktivitas Google: ").append(errScr);
            if (!errSrv.isEmpty()) sb.append(" — Server: ").append(errSrv);
            noteMsg = sb.toString();
        }
        if (!showingResults) refreshList(false);
    }

    // ---------- daftar saran ----------

    /** Dipanggil dari pengguna (mengetik / X / Back): tampilkan daftar saran, sembunyikan hasil. */
    private void showSuggest() {
        showingResults = false;
        sl.setVisibility(View.VISIBLE); fl.sr.setVisibility(View.GONE); fl.pb.setVisibility(View.GONE);
        refreshList(true);
    }

    /** Riwayat yang tampil: HANYA dari akun (Aktivitas Google / WebView). Tanpa riwayat lokal perangkat. */
    private List<String> combined() {
        List<String> out = new ArrayList<>(acct);
        return out.size() > MAX_SHOWN ? new ArrayList<>(out.subList(0, MAX_SHOWN)) : out;
    }

    /** Hanya memperbarui ISI daftar (tidak mengubah mana yang tampil). allowFetch: boleh memuat saran server. */
    private void refreshList(boolean allowFetch) {
        final String s = q.getText().toString().trim();
        final String low = s.toLowerCase();
        List<String> mine = new ArrayList<>();
        if (Auth.loggedIn(cx)) {
            List<String> all = combined();
            if (s.isEmpty()) mine.addAll(all);
            else {   // mengetik: awalan yang cocok dulu, baru yang mengandung teks
                for (String x : all) if (x.toLowerCase().startsWith(low) && mine.size() < MAX_HIST_TYPING) mine.add(x);
                for (String x : all) if (!x.toLowerCase().startsWith(low) && x.toLowerCase().contains(low) && mine.size() < MAX_HIST_TYPING) mine.add(x);
            }
        }
        List<String[]> srv = s.isEmpty() ? null : srvCache.get(low);   // kotak kosong: tanpa saran/rekomendasi server
        applySuggest(mine, srv == null ? new ArrayList<String[]>() : srv);

        note.setText(noteMsg);
        note.setVisibility(s.isEmpty() && !noteMsg.isEmpty() ? View.VISIBLE : View.GONE);

        if (!allowFetch) return;
        if (pending != null) h.removeCallbacks(pending);
        if (!s.isEmpty() && srv == null) {
            pending = () -> fetchServer(s);
            h.postDelayed(pending, 150);
        } else if (s.isEmpty() && Auth.loggedIn(cx) && !acctLoaded && srcPending <= 0) {
            pending = this::startAccountHistory;   // belum ada riwayat akun & tidak ada proses berjalan: coba lagi
            h.post(pending);
        }
    }

    /** Saran server untuk teks yang diketik: entri bertanda riwayat akun ikut tampil sebagai riwayat. */
    private void fetchServer(final String s) {
        final String key = s.toLowerCase();
        new Thread(() -> {
            List<String[]> got = new ArrayList<>();
            try { got = Auth.suggest(cx, s); } catch (Throwable ignored) { }
            if (got.isEmpty()) try { got = Auth.suggestFlagged(cx, s); } catch (Throwable ignored) { }
            final List<String[]> res = got;
            cx.runOnUiThread(() -> {
                if (destroyed || res.isEmpty()) return;
                srvCache.put(key, res);
                if (!showingResults && q.getText().toString().trim().equals(s)) refreshList(false);
            });
        }).start();
    }

    /** Susun daftar: riwayat akun (ikon jam) paling atas, lalu entri riwayat dari server, lalu semua saran YouTube (kaca pembesar). */
    private void applySuggest(List<String> mine, List<String[]> srv) {
        sugg.clear(); hist.clear();
        Set<String> seen = new HashSet<>();
        for (String x : mine) if (seen.add(x.toLowerCase())) { sugg.add(x); hist.add(x); }
        for (String[] x : srv) if (x[1].equals("1") && seen.add(x[0].toLowerCase())) { sugg.add(x[0]); hist.add(x[0]); }
        int n = 0;
        for (String[] x : srv) if (!x[1].equals("1") && n < MAX_PUBLIC && seen.add(x[0].toLowerCase())) { sugg.add(x[0]); n++; }
        sa.notifyDataSetChanged();
    }

    // ---------- siklus hidup ----------

    void close() {
        saveAcct();
        hideKeyboard();
        destroyed = true;
        h.removeCallbacksAndMessages(null);
        if (act != null) act.destroy();
    }
}
