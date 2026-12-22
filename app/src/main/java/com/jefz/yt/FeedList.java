package com.jefz.yt;

import android.app.Activity;
import android.graphics.PorterDuff;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import org.json.JSONObject;

import java.util.*;

/** Daftar kartu video dengan scroll tanpa batas, loading, dan pull-to-refresh opsional. */
final class FeedList {
    interface Loader { Auth.Page load(String token) throws Throwable; }
    interface First { Auth.Page get() throws Throwable; }
    interface OnPage { void got(Auth.Page p, boolean first); }

    final Activity a;
    final ListView lv;
    final SwipeRefreshLayout sr;
    private int emptyChain;
    final List<Video> items = new ArrayList<>();
    final List<Video> shown = new ArrayList<>();
    String q = "", typ = "", queueTitle;
    boolean rows;
    private final float dens;
    final ProgressBar pb;
    final BaseAdapter ad;
    AbsListView.OnScrollListener hook;
    OnPage onPage;
    Runnable onDone;
    boolean skipShorts;
    /** true: semua Shorts dikumpulkan jadi satu baris geser ke samping (hasil pencarian). */
    boolean shortShelf;
    private final List<Video> shorts = new ArrayList<>();
    private static final Video SHELF = new Video("shelf", "", "", "", "", "", "S");
    private int shelfX;
    private boolean enter;   // hasil baru: item masuk berurutan
    /** true: tampilkan semua koleksi apa adanya (mis. daftar playlist milik akun); false: hanya koleksi "Mix -". */
    boolean keepAllColl;
    boolean loadAllOnFilter;   // true: saat ada kata cari/filter, muat halaman berikutnya terus sampai habis
    private Loader loader;
    private String cacheKey;
    private String token;
    private boolean loading;
    private int gen;
    private final android.os.Handler wh = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable warmR = this::doWarm;
    private void doWarm() {
        if (!lv.isShown()) return;
        int f = lv.getFirstVisiblePosition();
        List<Video> vs = new ArrayList<>();
        for (int i = Math.max(0, f); i < shown.size() && vs.size() < 40; i++) vs.add(shown.get(i));   // dari yang terlihat ke bawah; VideoPool memilih N video
        VideoPool.warm(a, vs);
    }
    /** Siapkan video teratas yang terlihat setelah daftar diam sebentar. */
    void warmSoon() { wh.removeCallbacks(warmR); wh.postDelayed(warmR, 1200); }

    FeedList(Activity act, final float d) {
        a = act; dens = d;
        lv = new ListView(a);
        lv.setDivider(null); lv.setDividerHeight(Math.round(12 * d));
        lv.setClipToPadding(false);
        ad = new BaseAdapter() {
            public int getCount() { return shown.size(); }
            public Object getItem(int i) { return shown.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View cv, ViewGroup p) {
                if (shown.get(i) == SHELF) {
                    final HorizontalScrollView h = Cards.shelf(a, shorts, d);
                    h.post(() -> h.scrollTo(shelfX, 0));
                    h.setOnScrollChangeListener((v, x, y, ox, oy) -> shelfX = x);
                    return h;
                }
                return rows ? Cards.row(a, shown.get(i), d, false) : Cards.card(a, shown.get(i), d);
            }
        };
        lv.setAdapter(ad);
        lv.setOnItemClickListener((p, v, i, id) -> { if (i < shown.size() && shown.get(i) != SHELF) Nav.open(a, shown.get(i), shown, i, queueTitle); });
        lv.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView v, int s) { if (hook != null) hook.onScrollStateChanged(v, s); }
            public void onScroll(AbsListView v, int first, int vis, int total) {
                if (hook != null) hook.onScroll(v, first, vis, total);
                warmSoon();
                if (token != null && !loading && total > 0 && first + vis >= total - 3) fetch(false);
            }
        });
        sr = new SwipeRefreshLayout(a);
        sr.setColorSchemeColors(0xFFFFFFFF);
        sr.setProgressBackgroundColorSchemeColor(0xCC1C1C1C);
        sr.addView(lv, new ViewGroup.LayoutParams(-1, -1));
        sr.setOnRefreshListener(this::reload);
        pb = new ProgressBar(a);
        pb.getIndeterminateDrawable().setColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN);
        pb.setVisibility(View.GONE);
    }

    FrameLayout.LayoutParams pbParams(float d) { return new FrameLayout.LayoutParams(Math.round(44 * d), Math.round(44 * d), Gravity.CENTER); }

    void load(Loader l) { load(l, null); }

    /** key != null: tampilkan cache dulu (instan), lalu perbarui di latar. */
    void load(Loader l, String key) {
        loader = l; cacheKey = key; token = null; gen++; shelfX = 0; enter = true;
        items.clear();
        Auth.Page cp = key == null ? null : Cache.get(a, key);
        if (cp != null) {
            for (Video v : cp.items) if (!(skipShorts && v.type.equals("s")) && (keepAllColl || v.allowed())) items.add(v);
            token = cp.next;
        }
        loading = true;   // cegah applyFilter memulai muat halaman lanjutan sebelum halaman pertama
        applyFilter();
        fetch(true);
    }

    void applyFilter() {
        shown.clear(); shorts.clear();
        String lq = q.toLowerCase();
        for (Video v : items) {
            if (!typ.isEmpty() && !v.type.equals(typ)) continue;
            if (!lq.isEmpty() && !(v.title.toLowerCase().contains(lq) || v.channel.toLowerCase().contains(lq))) continue;
            if (shortShelf && v.type.equals("s")) {
                if (shorts.isEmpty()) shown.add(SHELF);
                shorts.add(v);
            } else shown.add(v);
        }
        ad.notifyDataSetChanged();
        if (enter && !shown.isEmpty()) { enter = false; Motion.stagger(lv); }
        warmSoon();
        // pencarian/filter harus menjangkau SELURUH daftar (mis. semua riwayat akun), bukan hanya halaman yang sudah dimuat
        if (loadAllOnFilter && (!lq.isEmpty() || !typ.isEmpty()) && token != null && !loading && loader != null) fetch(false);
    }

    void reload() { VideoPool.reset(); if (loader != null) load(loader, cacheKey); }

    private void fetch(final boolean first) {
        loading = true;
        if (first && items.isEmpty()) pb.setVisibility(View.VISIBLE);
        final int g = gen; final String tk = token; final Loader l = loader;
        new Thread(() -> {
            try {
                final Auth.Page p = l.load(first ? null : tk);
                a.runOnUiThread(() -> {
                    if (g != gen) return;
                    if (first) { items.clear(); if (cacheKey != null) Cache.put(a, cacheKey, p); }
                    Set<String> have = new HashSet<>();
                    for (Video v : items) have.add(v.id);
                    int added = 0;
                    for (Video v : p.items) {
                        if (skipShorts && v.type.equals("s")) continue;
                        if (!keepAllColl && !v.allowed()) continue;
                        if (have.add(v.id)) { items.add(v); added++; }
                    }
                    token = p.next; loading = false; pb.setVisibility(View.GONE);
                    applyFilter();
                    if (onPage != null) onPage.got(p, first);
                    sr.setRefreshing(false);
                    if (onDone != null) onDone.run();
                    if (loading) return;   // applyFilter sudah memulai muat halaman berikutnya
                    if (added == 0 && token != null && emptyChain++ < 5) fetch(false); else emptyChain = 0;   // halaman kosong: lanjut otomatis
                });
            } catch (Throwable e) {
                a.runOnUiThread(() -> {
                    if (g != gen) return;
                    loading = false; if (items.isEmpty()) token = null; pb.setVisibility(View.GONE); sr.setRefreshing(false);
                    if (onDone != null) onDone.run();
                    if (first && items.isEmpty()) Toast.makeText(a, "Failed to load: " + e, Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    // ---- pembuat loader ----
    static Loader mk(final Activity a, final String contEp, final First f) {
        return tk -> tk == null ? f.get() : Auth.page(a, contEp, new JSONObject().put("continuation", tk));
    }

    /** Pencarian: InnerTube di-fetch dari dalam WebView. */
    static Loader search(final Activity a, final String q, final String params) {
        return mk(a, "search", () -> {
            Auth.recordSearch(a, q);
            JSONObject ex = new JSONObject().put("query", q);
            if (params != null) ex.put("params", params);
            return Auth.page(a, "search", ex);   // lewat WebView
        });
    }

    static Loader browse(final Activity a, final String browseId, final String params) {
        return mk(a, "browse", () -> {
            JSONObject ex = new JSONObject().put("browseId", browseId);
            if (params != null) ex.put("params", params);
            return Auth.page(a, "browse", ex);
        });
    }
}
