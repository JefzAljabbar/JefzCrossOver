package com.jefz.yt;

import android.content.Context;
import android.content.SharedPreferences;
import android.webkit.CookieManager;

import org.json.*;

import java.io.IOException;
import java.security.MessageDigest;
import java.util.*;


/** Login Google (cookie dari WebView) + API internal YouTube (browse, search, next, like, subscribe). */
public final class Auth {
    private Auth() { }

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("auth", Context.MODE_PRIVATE); }
    public static String cookie(Context c) { return sp(c).getString("cookie", ""); }
    private static String lastRecQ = ""; private static long lastRecAt;

    /**
     * Catat pencarian ke riwayat akun Google: muat halaman hasil pencarian YouTube di WebView tersembunyi
     * dengan sesi login (sama seperti browser), lalu hentikan setelah beberapa detik. Gambar diblokir
     * untuk menghemat kuota. Pencarian yang sama dalam 60 detik tidak dicatat ulang.
     */
    public static void recordSearch(Context c, String q) {
        if (!loggedIn(c) || q == null || q.trim().isEmpty()) return;
        long now = System.currentTimeMillis();
        if (q.equals(lastRecQ) && now - lastRecAt < 60_000) return;
        lastRecQ = q; lastRecAt = now;
        final Context app = c.getApplicationContext();
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        main.post(() -> {
            try {
                android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
                cm.setAcceptCookie(true);
                for (String kv : cookie(app).split(";\\s*"))
                    if (kv.contains("=")) cm.setCookie("https://www.youtube.com", kv + "; Domain=.youtube.com; Path=/; Secure");
                cm.flush();
                final android.webkit.WebView wv = new android.webkit.WebView(app);
                android.webkit.WebSettings ws = wv.getSettings();
                ws.setJavaScriptEnabled(true); ws.setDomStorageEnabled(true); ws.setBlockNetworkImage(true);
                wv.setWebViewClient(new android.webkit.WebViewClient());
                wv.loadUrl("https://m.youtube.com/results?search_query=" + java.net.URLEncoder.encode(q, "UTF-8"));
                main.postDelayed(() -> { try { wv.stopLoading(); wv.destroy(); } catch (Throwable ignored) { } }, 6000);
            } catch (Throwable ignored) { }
        });
    }

    public static boolean loggedIn(Context c) { return cookie(c).contains("APISID"); }
    public static void save(Context c, String ck) { sp(c).edit().putString("cookie", ck).apply(); Cache.clear(c); ShortsPool.reset(); c.getSharedPreferences("acct_hist", Context.MODE_PRIVATE).edit().clear().apply(); }
    public static void logout(Context c) {
        sp(c).edit().clear().apply();
        Cache.clear(c);
        ShortsPool.reset();
        c.getSharedPreferences("acct_hist", Context.MODE_PRIVATE).edit().clear().apply();
        CookieManager.getInstance().removeAllCookies(null);
    }

    private static String cv(String ck, String name) {
        for (String s : ck.split(";\\s*")) if (s.startsWith(name + "=")) return s.substring(name.length() + 1);
        return null;
    }

    static String sapisidHash(String ck) throws Exception {
        String sid = cv(ck, "SAPISID");
        if (sid == null) sid = cv(ck, "__Secure-3PAPISID");
        long ts = System.currentTimeMillis() / 1000;
        byte[] h = MessageDigest.getInstance("SHA-1").digest((ts + " " + sid + " https://www.youtube.com").getBytes("UTF-8"));
        StringBuilder sb = new StringBuilder();
        for (byte x : h) sb.append(String.format("%02x", x));
        return "SAPISIDHASH " + ts + "_" + sb;
    }

    public static final class Page {
        public final List<Video> items; public final String next, title, avatar, subs;
        Page(List<Video> i, String n, String t, String a, String s) { items = i; next = n; title = t; avatar = a; subs = s; }
    }

    public static Page pageOf(List<Video> l, String n) { return new Page(l, n, null, null, null); }

    /** Panggil endpoint InnerTube dan kembalikan JSON mentah. */
    public static String raw(Context c, String endpoint, JSONObject extra, boolean needLogin) throws Exception {
        return raw(c, endpoint, extra, needLogin, "WEB");
    }

    public static String raw(Context c, String endpoint, JSONObject extra, boolean needLogin, String client) throws Exception {
        if (needLogin && !loggedIn(c)) throw new IOException("Please log in first");
        if (loggedIn(c)) syncCookies(c);
        JSONObject cl = new JSONObject().put("clientName", client).put("clientVersion", Web.clientVersion())
                .put("hl", "en").put("gl", "ID");
        JSONObject body = new JSONObject().put("context", new JSONObject().put("client", cl));
        Iterator<String> k = extra.keys();
        while (k.hasNext()) { String key = k.next(); body.put(key, extra.get(key)); }
        try {
            return Web.post(endpoint, body.toString());   // di-fetch dari dalam halaman youtube.com di WebView
        } catch (IOException e) {
            throw new IOException(e.getMessage() + (loggedIn(c) ? " (login kadaluarsa? coba login ulang)" : ""));
        }
    }

    public static Page page(Context c, String endpoint, JSONObject extra) throws Exception {
        String s = raw(c, endpoint, extra, false);
        List<Video> out = new ArrayList<>();
        String[] st = new String[5];   // 4 = token dari continuationItemRenderer (utama); 0 token, 1 judul channel, 2 avatar, 3 jumlah subscriber
        walk(new JSONObject(s), out, new HashSet<>(), st);
        // daftar playlist milik akun (tab You) tetap utuh; selain itu hanya koleksi "Mix -" yang lolos
        boolean library = "FEplaylist_aggregation".equals(extra.optString("browseId"));
        if (!library) { List<Video> keep = new ArrayList<>(); for (Video v : out) if (v.allowed()) keep.add(v); out = keep; }
        return new Page(out, st[0], st[1], st[2], st[3]);
    }

    /** Beranda MURNI akun: hanya video di grid utama (tanpa rak Shorts/Mix/promosi/iklan/channel). */
    public static Page pageHome(Context c, String endpoint, JSONObject extra) throws Exception {
        return homeOf(new JSONObject(raw(c, endpoint, extra, false)));
    }

    private static Page homeOf(JSONObject root) {
        List<Video> out = new ArrayList<>();
        String[] st = new String[6];
        st[5] = "1";
        walk(root, out, new HashSet<>(), st);
        List<Video> only = new ArrayList<>();
        for (Video v : out) if ((v.type.equals("v") || isMix(v)) && v.allowed()) only.add(v);   // video + album Mix (RD...) tetap tampil
        return new Page(only, st[0], null, null, null);
    }

    /** Album Mix yang boleh tampil di Beranda: HANYA yang judulnya berawalan "Mix -" (juga "Mix –"/"Mix —"). */
    private static boolean isMix(Video v) {
        return v.type.equals("p") && v.isAlbumMix();
    }

    /** Di dalam rak (shelf/richSection) yang dibuang dari beranda murni, ambil HANYA Mix-nya. */
    private static void mixOnly(JSONObject j, List<Video> out, Set<String> seen) {
        List<Video> tmp = new ArrayList<>();
        walk(j, tmp, new HashSet<>(seen), new String[6]);   // st[5] == null: tanpa penyaringan; salinan 'seen' agar video rak tidak memblokir grid
        for (Video v : tmp) if (isMix(v) && seen.add(v.id)) out.add(v);
    }

    private static JSONObject findKey(Object o, String key) {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            if (j.optJSONObject(key) != null) return j.optJSONObject(key);
            Iterator<String> k = j.keys();
            while (k.hasNext()) { JSONObject r = findKey(j.opt(k.next()), key); if (r != null) return r; }
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) { JSONObject r = findKey(a.opt(i), key); if (r != null) return r; }
        }
        return null;
    }

    private static String findUC(Object o) {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            if (j.optString("browseId").startsWith("UC")) return j.optString("browseId");
            Iterator<String> k = j.keys();
            while (k.hasNext()) { String r = findUC(j.opt(k.next())); if (r != null) return r; }
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) { String r = findUC(a.opt(i)); if (r != null) return r; }
        }
        return null;
    }

    /** {nama, handle, avatar, channelId} akun yang login. */
    public static String[] account(Context c) throws Exception {
        JSONObject root = new JSONObject(raw(c, "account/account_menu", new JSONObject(), true));
        JSONObject h = findKey(root, "activeAccountHeaderRenderer");
        if (h == null) return null;
        return new String[]{txt(h.optJSONObject("accountName")), txt(h.optJSONObject("channelHandle")),
                lastUrl(h.optJSONObject("accountPhoto")), findUC(h)};
    }

    public static Page browse(Context c, String browseId) throws Exception {
        return page(c, "browse", new JSONObject().put("browseId", browseId));
    }

    private static String lastUrl(JSONObject th) {
        JSONArray a = th == null ? null : th.optJSONArray("thumbnails");
        return a != null && a.length() > 0 ? a.optJSONObject(a.length() - 1).optString("url") : "";
    }

    /** id koleksi (album/playlist) yang datang sebagai kartu video: tetap tampil di Beranda sebagai kartu koleksi. */
    private static final java.util.Set<String> VID_COLL = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    private static String anyPid(Object o) {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            String pid = j.optString("playlistId");
            if (!pid.isEmpty()) return pid;
            Iterator<String> k = j.keys();
            while (k.hasNext()) { String r = anyPid(j.opt(k.next())); if (!r.isEmpty()) return r; }
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) { String r = anyPid(a.opt(i)); if (!r.isEmpty()) return r; }
        }
        return "";
    }

    /** URL gambar pertama yang ditemukan di dalam objek (array "thumbnails"), terbesar dulu. */
    private static String anyThumb(Object o) {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            JSONArray a = j.optJSONArray("thumbnails");
            if (a != null && a.length() > 0 && a.optJSONObject(0) != null && !a.optJSONObject(0).optString("url").isEmpty()) {
                String u = a.optJSONObject(a.length() - 1).optString("url");
                return u.startsWith("//") ? "https:" + u : u;
            }
            Iterator<String> k = j.keys();
            while (k.hasNext()) { String r = anyThumb(j.opt(k.next())); if (!r.isEmpty()) return r; }
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) { String r = anyThumb(a.opt(i)); if (!r.isEmpty()) return r; }
        }
        return "";
    }

    private static String ytimg(String id) { return "https://i.ytimg.com/vi/" + id + "/hqdefault.jpg"; }

    private static void walk(Object o, List<Video> out, Set<String> seen, String[] st) {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            if (st.length > 5 && st[5] != null && (j.has("richSectionRenderer") || j.has("adSlotRenderer") || j.has("displayAdRenderer")
                    || j.has("feedNudgeRenderer") || j.has("shelfRenderer") || j.has("reelShelfRenderer") || j.has("statementBannerRenderer"))) {
                mixOnly(j, out, seen);
                return;
            }
            JSONObject rr = j.optJSONObject("radioRenderer");   // format lama kartu Mix
            if (rr == null) rr = j.optJSONObject("compactRadioRenderer");
            if (rr == null) rr = j.optJSONObject("gridRadioRenderer");
            if (rr != null) {
                String id = rr.optString("playlistId");
                JSONArray tn = rr.optJSONArray("thumbnails");
                String t = tn != null && tn.length() > 0 ? lastUrl(tn.optJSONObject(0)) : lastUrl(rr.optJSONObject("thumbnail"));
                String wv = watchVid(rr);
                if (t.isEmpty() && id.startsWith("RD") && id.length() == 13) t = ytimg(id.substring(2));
                if (!id.isEmpty() && seen.add(id))
                    out.add(new Video(id, txt(rr.optJSONObject("title")), txt(rr.optJSONObject("shortBylineText")), t, txt(rr.optJSONObject("videoCountText")), wv, "p"));
                return;
            }
            JSONObject v = j.optJSONObject("videoRenderer");
            if (v == null) v = j.optJSONObject("playlistVideoRenderer");
            if (v == null) v = j.optJSONObject("playlistPanelVideoRenderer");
            if (v != null) {
                String id = v.optString("videoId");
                if (!id.isEmpty() && seen.add(id)) {
                    String ch = txt(v.optJSONObject("ownerText"));
                    if (ch.isEmpty()) ch = txt(v.optJSONObject("longBylineText"));
                    if (ch.isEmpty()) ch = txt(v.optJSONObject("shortBylineText"));
                    String meta = txt(v.optJSONObject("viewCountText"));
                    String pub = txt(v.optJSONObject("publishedTimeText"));
                    if (!pub.isEmpty()) meta += (meta.isEmpty() ? "" : " • ") + pub;
                    String t = lastUrl(v.optJSONObject("thumbnail"));
                    String d = txt(v.optJSONObject("lengthText"));
                    if (d.isEmpty()) d = durIn(v.opt("thumbnailOverlays"));
                    out.add(new Video(id, txt(v.optJSONObject("title")), ch, t.isEmpty() ? ytimg(id) : t, meta, d));
                }
                return;
            }
            JSONObject chr = j.optJSONObject("channelRenderer");
            if (chr == null) chr = j.optJSONObject("gridChannelRenderer");
            if (chr != null) {
                String id = chr.optString("channelId");
                String th = lastUrl(chr.optJSONObject("thumbnail"));
                if (th.startsWith("//")) th = "https:" + th;
                if (!id.isEmpty() && seen.add(id)) out.add(new Video(id, txt(chr.optJSONObject("title")), "", th, "", "", "c"));
                return;
            }
            JSONObject pl = j.optJSONObject("playlistRenderer");
            if (pl == null) pl = j.optJSONObject("gridPlaylistRenderer");
            if (pl == null) pl = j.optJSONObject("compactPlaylistRenderer");
            if (pl != null) {
                String id = pl.optString("playlistId");
                JSONArray tn = pl.optJSONArray("thumbnails");
                String t = tn != null && tn.length() > 0 ? lastUrl(tn.optJSONObject(0)) : anyThumb(pl);
                String wv = watchVid(pl);
                if (t.isEmpty() && !wv.isEmpty()) t = ytimg(wv);
                String vc = pl.optString("videoCount");
                if (vc.isEmpty()) vc = txt(pl.optJSONObject("videoCountText"));
                String meta = vc.isEmpty() ? "" : (vc.matches("\\d+") ? vc + " video" : vc);
                String by = txt(pl.optJSONObject("shortBylineText"));
                if (by.isEmpty()) by = txt(pl.optJSONObject("longBylineText"));
                if (!id.isEmpty() && seen.add(id))
                    out.add(new Video(id, txt(pl.optJSONObject("title")), by, t, meta, wv, "p"));
                return;
            }
            JSONObject reel = j.optJSONObject("reelItemRenderer");
            if (reel != null) {
                String id = reel.optString("videoId");
                if (!id.isEmpty() && seen.add(id))
                    out.add(new Video(id, txt(reel.optJSONObject("headline")), "", ytimg(id), txt(reel.optJSONObject("viewCountText")), "", "s"));
                return;
            }
            JSONObject sl = j.optJSONObject("shortsLockupViewModel");
            if (sl != null) {
                Object id = p(sl, "onTap", "innertubeCommand", "reelWatchEndpoint", "videoId");
                Object t = p(sl, "overlayMetadata", "primaryText", "content");
                Object vw = p(sl, "overlayMetadata", "secondaryText", "content");
                if (id != null && seen.add(id.toString()))
                    out.add(new Video(id.toString(), t == null ? "" : t.toString(), "", ytimg(id.toString()), vw == null ? "" : vw.toString(), "", "s"));
                return;
            }
            JSONObject lv = j.optJSONObject("lockupViewModel");
            if (lv != null) {
                String id = lv.optString("contentId"), ty = lv.optString("contentType");
                boolean isV = "LOCKUP_CONTENT_TYPE_VIDEO".equals(ty), isP = "LOCKUP_CONTENT_TYPE_PLAYLIST".equals(ty), isC = "LOCKUP_CONTENT_TYPE_CHANNEL".equals(ty);
                if (isC && !id.isEmpty() && seen.add(id)) {
                    Object t = p(lv, "metadata", "lockupMetadataViewModel", "title", "content");
                    Object u = p(lv, "contentImage", "decoratedAvatarViewModel", "avatar", "avatarViewModel", "image", "sources", "#0", "url");
                    out.add(new Video(id, t == null ? "" : t.toString(), "", u == null ? "" : u.toString(), "", "", "c"));
                    return;
                }
                JSONObject ci = lv.optJSONObject("contentImage");
                boolean coll = ci != null && findKey(ci, "collectionThumbnailViewModel") != null;   // gambar bertumpuk = koleksi (Mix/album/playlist)
                if (!isV && !isP && !isC && coll) isP = true;   // album, podcast, dsb.
                if (isP && id.startsWith("MPRE")) { String ap = anyPid(lv); if (!ap.isEmpty()) id = ap; }
                String vidOfMix = "";
                boolean fromVid = false;
                if (isV) {   // kartu Mix/album/playlist yang datang sebagai video: ada playlistId di endpoint-nya
                    String rd = rdPid(lv);
                    if (rd.isEmpty() && coll) rd = anyPid(lv);   // album / playlist satu channel
                    if (!rd.isEmpty()) { vidOfMix = id; id = rd; isV = false; isP = true; fromVid = true; }
                }
                if ((isV || isP) && !id.isEmpty() && seen.add(id)) {
                    Object t = p(lv, "metadata", "lockupMetadataViewModel", "title", "content");
                    Object ch = p(lv, "metadata", "lockupMetadataViewModel", "metadata", "contentMetadataViewModel",
                            "metadataRows", "#0", "metadataParts", "#0", "text", "content");
                    StringBuilder mt = new StringBuilder();
                    Object parts = p(lv, "metadata", "lockupMetadataViewModel", "metadata", "contentMetadataViewModel",
                            "metadataRows", "#1", "metadataParts");
                    if (parts instanceof JSONArray) {
                        JSONArray pa = (JSONArray) parts;
                        for (int i = 0; i < pa.length(); i++) {
                            Object x = p(pa.opt(i), "text", "content");
                            if (x != null) mt.append(mt.length() > 0 ? " • " : "").append(x);
                        }
                    }
                    String th = ytimg(id);
                    if (isP) {
                        Object u = p(lv, "contentImage", "collectionThumbnailViewModel", "primaryThumbnail", "thumbnailViewModel", "image", "sources", "#0", "url");
                        th = u != null ? u.toString() : (id.startsWith("RD") && id.length() == 13 ? ytimg(id.substring(2)) : "");
                        if (!vidOfMix.isEmpty() && (id.startsWith("RD") || th.isEmpty())) th = ytimg(vidOfMix);
                        if (th.isEmpty()) { String sv = !vidOfMix.isEmpty() ? vidOfMix : watchVid(lv); if (!sv.isEmpty()) th = ytimg(sv); }
                    }
                    if (isP && fromVid) VID_COLL.add(id);
                    out.add(new Video(id, t == null ? "" : t.toString(), ch == null ? "" : ch.toString(), th, mt.toString(), isP ? (vidOfMix.isEmpty() ? watchVid(lv) : vidOfMix) : durIn(lv.opt("contentImage")), isP ? "p" : "v"));
                }
                return;
            }
            JSONObject cm = j.optJSONObject("channelMetadataRenderer");
            if (cm != null) {
                st[1] = cm.optString("title");
                JSONObject av = cm.optJSONObject("avatar");
                if (av != null) st[2] = lastUrl(av);
            }
            if (j.has("subscriberCountText") && st[3] == null) {
                JSONObject sc = j.optJSONObject("subscriberCountText");
                if (sc != null) st[3] = txt(sc);
            }
            // token "muat lebih banyak" yang asli ada di continuationItemRenderer; token lain (chip filter, dsb.) diabaikan,
            // kalau tidak scroll beranda bisa berhenti / loncat ke feed lain
            JSONObject cir = j.optJSONObject("continuationItemRenderer");
            if (cir != null) {
                JSONObject ct = findKey(cir, "continuationCommand");
                if (ct != null && !ct.optString("token").isEmpty()) { st[0] = ct.optString("token"); st[4] = "1"; }
                return;
            }
            JSONObject cc = j.optJSONObject("continuationCommand");
            if (cc != null && !cc.optString("token").isEmpty() && st[4] == null) st[0] = cc.optString("token");
            Iterator<String> k = j.keys();
            while (k.hasNext()) walk(j.opt(k.next()), out, seen, st);
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) walk(a.opt(i), out, seen, st);
        }
    }

    private static final java.util.regex.Pattern DUR = java.util.regex.Pattern.compile("^\\d{1,2}(:\\d{2}){1,2}$");

    /** Cari teks durasi (mis. 12:34) di dalam JSON overlay thumbnail. */
    private static String durIn(Object o) {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            Iterator<String> k = j.keys();
            while (k.hasNext()) {
                String key = k.next();
                Object v = j.opt(key);
                if (v instanceof String && (key.equals("text") || key.equals("simpleText")) && DUR.matcher(((String) v).trim()).matches()) return ((String) v).trim();
                String r = durIn(v);
                if (!r.isEmpty()) return r;
            }
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) { String r = durIn(a.opt(i)); if (!r.isEmpty()) return r; }
        }
        return "";
    }

    /** Pastikan sesi login (cookie tersimpan) ada di WebView yang dipakai mesin data; tanpa ini feed jadi tidak sesuai akun. */
    public static void syncCookies(Context c) {
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            String cur = cm.getCookie("https://www.youtube.com"), ck = cookie(c);
            if (ck.isEmpty() || (cur != null && cur.contains("SAPISID"))) return;
            for (String kv : ck.split(";\\s*"))
                if (kv.contains("=")) cm.setCookie("https://www.youtube.com", kv + "; Domain=.youtube.com; Path=/; Secure");
            cm.flush();
        } catch (Throwable ignored) { }
    }

    /** Beranda akun persis seperti yang ditampilkan YouTube: ytInitialData dari halaman www.youtube.com di WebView (sesi login). */
    public static Page homeFromPage(Context c) throws Exception {
        syncCookies(c);
        return homeOf(new JSONObject(Web.pageData("https://www.youtube.com/", 14000)));
    }

    /** Cadangan: saran akun lewat OkHttp dengan cookie + SAPISIDHASH (cara lama yang terbukti jalan). */
    public static List<String> accountSuggestOk(Context c, String q) throws Exception {
        String ck = cookie(c);
        String[] variants = {
            "https://suggestqueries-clients6.youtube.com/complete/search?client=youtube&hl=id&gl=ID&gs_rn=64&gs_ri=youtube&ds=yt&cp=0&gs_id=3&xhr=t&xssi=t&q=",
            "https://suggestqueries-clients6.youtube.com/complete/search?client=youtube&hl=id&gl=ID&gs_ri=youtube&ds=yt&q=",
            "https://clients1.google.com/complete/search?client=youtube&hl=id&gl=ID&gs_ri=youtube&ds=yt&q="
        };
        String body = null, lastErr = "";
        for (String base : variants) {
            okhttp3.Request.Builder rb = new okhttp3.Request.Builder().url(base + java.net.URLEncoder.encode(q, "UTF-8"))
                    .header("User-Agent", Net.UA).header("Origin", "https://www.youtube.com").header("Referer", "https://www.youtube.com/")
                    .header("Cookie", ck).header("Authorization", sapisidHash(ck))
                    .header("X-Origin", "https://www.youtube.com").header("X-Goog-AuthUser", "0");
            try (okhttp3.Response res = Net.CLIENT.newCall(rb.build()).execute()) {
                if (!res.isSuccessful()) { lastErr = "HTTP " + res.code(); continue; }
                body = res.body().string();
                break;
            } catch (IOException e) { lastErr = String.valueOf(e.getMessage()); }
        }
        if (body == null) throw new IOException(lastErr);
        return parseSuggest(body);
    }

    static List<String> parseSuggest(String body) throws Exception {
        int a = body.indexOf('['), b = body.lastIndexOf(']');
        if (a < 0 || b <= a) throw new IOException("format tak dikenal");
        JSONArray items = new JSONArray(body.substring(a, b + 1)).optJSONArray(1);
        List<String> out = new ArrayList<>();
        if (items != null) for (int i = 0; i < items.length(); i++) {
            Object x = items.opt(i);
            String t = x instanceof JSONArray ? ((JSONArray) x).optString(0) : String.valueOf(x);
            t = t.replaceAll("<[^>]+>", "").trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    /** Saran + riwayat pencarian akun lewat WebView (InnerTube, same-origin). q kosong = riwayat pencarian akun. {teks, "1" bila dari riwayat}. */
    public static List<String[]> suggest(Context c, String q) throws Exception {
        List<String[]> out = new ArrayList<>();
        Exception last = null;
        for (String client : new String[]{"WEB", "MWEB"}) {   // web desktop lalu mobile (mobile = yang menampilkan riwayat pencarian akun)
            try {
                String s = raw(c, "search/get_search_suggestions", new JSONObject().put("input", q), false, client);
                collectSugg(new JSONObject(s), out, new HashSet<>());
                if (!out.isEmpty()) return out;
            } catch (Exception e) { last = e; }
        }
        if (out.isEmpty() && last != null) throw last;
        return out;
    }

    private static void collectSugg(Object o, List<String[]> out, Set<String> seen) {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            JSONObject r = j.optJSONObject("searchSuggestionRenderer");
            if (r != null) {
                String t = txt(r.optJSONObject("suggestion")).trim();
                if (!t.isEmpty() && seen.add(t.toLowerCase())) {
                    String rs = r.toString();
                    // "1" = penanda riwayat yang tegas; "2" = hanya feedbackToken (bisa juga saran/rekomendasi, jadi tidak dipercaya)
                    out.add(new String[]{t, (rs.contains("\"HISTORY\"") || rs.contains("historySuggestion")) ? "1" : rs.contains("feedbackToken") ? "2" : "0"});
                }
                return;
            }
            Iterator<String> k = j.keys();
            while (k.hasNext()) collectSugg(j.opt(k.next()), out, seen);
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) collectSugg(a.opt(i), out, seen);
        }
    }

    /** Saran server sesi akun dengan penanda: {teks, "1" bila entri RIWAYAT akun (tipe 143)}. Entri non-riwayat tetap dikembalikan agar pemanggil menyaring. */
    public static List<String[]> suggestFlagged(Context c, String q) throws Exception {
        String[] variants = {
            "https://suggestqueries-clients6.youtube.com/complete/search?client=youtube&hl=id&gl=ID&gs_rn=64&gs_ri=youtube&ds=yt&cp=0&gs_id=3&xhr=t&xssi=t&q=",
            "https://suggestqueries-clients6.youtube.com/complete/search?client=youtube&hl=id&gl=ID&gs_ri=youtube&ds=yt&q="
        };
        String body = null, lastErr = "";
        for (String base : variants) {
            try { body = Web.fetchPlain(base + java.net.URLEncoder.encode(q, "UTF-8")); break; }
            catch (IOException e) { lastErr = String.valueOf(e.getMessage()); }
        }
        if (body == null) throw new IOException(lastErr);
        int a = body.indexOf('['), b = body.lastIndexOf(']');
        if (a < 0 || b <= a) throw new IOException("format tak dikenal");
        JSONArray items = new JSONArray(body.substring(a, b + 1)).optJSONArray(1);
        List<String[]> out = new ArrayList<>();
        if (items != null) for (int i = 0; i < items.length(); i++) {
            Object x = items.opt(i);
            if (!(x instanceof JSONArray)) continue;
            JSONArray it = (JSONArray) x;
            String t = it.optString(0).replaceAll("<[^>]+>", "").trim();
            if (t.isEmpty()) continue;
            boolean hist = false;
            JSONArray types = it.optJSONArray(2);
            if (types != null) for (int k = 0; k < types.length(); k++) if (types.optInt(k) == 143) hist = true;
            out.add(new String[]{t, hist ? "1" : "0"});
        }
        return out;
    }

    /** Saran/riwayat pencarian personal dari akun Google (endpoint yang dipakai kotak cari youtube.com). */
    public static List<String> accountSuggest(Context c, String q) throws Exception {
        String[] variants = {
            "https://suggestqueries-clients6.youtube.com/complete/search?client=youtube&hl=id&gl=ID&gs_rn=64&gs_ri=youtube&ds=yt&cp=0&gs_id=3&xhr=t&xssi=t&q=",
            "https://suggestqueries-clients6.youtube.com/complete/search?client=youtube&hl=id&gl=ID&gs_ri=youtube&ds=yt&q=",
            "https://clients1.google.com/complete/search?client=youtube&hl=id&gl=ID&gs_ri=youtube&ds=yt&q="
        };
        String body = null, lastErr = "";
        for (String base : variants) {
            try { body = Web.fetchPlain(base + java.net.URLEncoder.encode(q, "UTF-8")); break; }
            catch (IOException e) { lastErr = String.valueOf(e.getMessage()); }
        }
        if (body == null) throw new IOException(lastErr);   // tanpa saran publik: harus milik akun
        int a = body.indexOf('['), b = body.lastIndexOf(']');
        if (a < 0 || b <= a) throw new IOException("format tak dikenal");
        JSONArray top = new JSONArray(body.substring(a, b + 1));
        JSONArray items = top.optJSONArray(1);
        List<String> out = new ArrayList<>();
        if (items != null) for (int i = 0; i < items.length(); i++) {
            Object x = items.opt(i);
            String t = x instanceof JSONArray ? ((JSONArray) x).optString(0) : String.valueOf(x);
            t = t.replaceAll("<[^>]+>", "").trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    /** playlistId berawalan RD (Mix) di dalam objek, atau "". */
    private static String rdPid(Object o) {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            String pid = j.optString("playlistId");
            if (pid.startsWith("RD")) return pid;
            Iterator<String> k = j.keys();
            while (k.hasNext()) { String r = rdPid(j.opt(k.next())); if (!r.isEmpty()) return r; }
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) { String r = rdPid(a.opt(i)); if (!r.isEmpty()) return r; }
        }
        return "";
    }

    /** videoId awal dari watchEndpoint di dalam objek (untuk Mix/playlist). */
    private static String watchVid(Object o) {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            JSONObject we = j.optJSONObject("watchEndpoint");
            if (we != null && !we.optString("videoId").isEmpty()) return we.optString("videoId");
            Iterator<String> k = j.keys();
            while (k.hasNext()) { String r = watchVid(j.opt(k.next())); if (!r.isEmpty()) return r; }
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) { String r = watchVid(a.opt(i)); if (!r.isEmpty()) return r; }
        }
        return "";
    }

    /** Antrean Mix/playlist yang benar + indeks video yang dipilih. Hasil: {List<Video>, Integer}. */
    public static Object[] playlistQueue(Context c, String pid, String start) throws Exception {
        List<Video> out = new ArrayList<>();
        int sel = 0;
        if (pid.startsWith("RD")) {
            JSONObject ex = new JSONObject().put("playlistId", pid);
            String vid = start != null && !start.isEmpty() ? start : (pid.length() == 13 ? pid.substring(2) : null);
            if (vid != null) ex.put("videoId", vid);
            JSONObject root = new JSONObject(raw(c, "next", ex, false));
            JSONObject pl = findKey(root, "playlist");
            if (pl != null && pl.optJSONObject("playlist") != null) pl = pl.optJSONObject("playlist");
            JSONArray cont = pl == null ? null : pl.optJSONArray("contents");
            if (cont != null) for (int i = 0; i < cont.length(); i++) {
                JSONObject el = cont.optJSONObject(i);
                if (el == null) continue;
                List<Video> one = new ArrayList<>();
                walk(el, one, new HashSet<>(), new String[5]);
                if (one.isEmpty()) continue;
                JSONObject r = findKey(el, "playlistPanelVideoRenderer");
                if (r != null && r.optBoolean("selected")) sel = out.size();
                out.add(one.get(0));
            }
        } else {
            for (Video v : page(c, "browse", new JSONObject().put("browseId", "VL" + pid)).items)
                if (v.type.equals("v") || v.type.equals("s")) out.add(v);
        }
        if (start != null && !start.isEmpty()) for (int i = 0; i < out.size(); i++) if (out.get(i).id.equals(start)) sel = i;
        return new Object[]{out, sel};
    }

    /** Riwayat akun Google tercatat otomatis: video diputar oleh halaman YouTube di WebView. */
    public static void markWatched(Context c, String vid) { }

    private static final java.util.regex.Pattern LIKES = java.util.regex.Pattern.compile("\"likeCount\"\\s*:\\s*\"?(\\d+)");

    /** Halaman tonton: judul, channel, deskripsi, terkait (endpoint "next" lewat WebView). */
    static Info watchInfo(Context c, String vid) throws Exception {
        String raw = raw(c, "next", new JSONObject().put("videoId", vid), false);
        JSONObject root = new JSONObject(raw);
        Info in = new Info();
        in.id = vid; in.thumb = ytimg(vid);
        JSONObject pi = findKey(root, "videoPrimaryInfoRenderer"), si = findKey(root, "videoSecondaryInfoRenderer");
        String date = "", views = "";
        if (pi != null) {
            in.name = txt(pi.optJSONObject("title"));
            date = txt(pi.optJSONObject("dateText"));
            JSONObject vc = findKey(pi.optJSONObject("viewCount"), "videoViewCountRenderer");
            views = vc == null ? "" : txt(vc.optJSONObject("viewCount"));
        }
        in.stats = views + (date.isEmpty() ? "" : (views.isEmpty() ? "" : "  •  ") + date);
        JSONObject ow = findKey(root, "videoOwnerRenderer");
        if (ow != null) {
            in.uploader = txt(ow.optJSONObject("title"));
            in.subs = txt(ow.optJSONObject("subscriberCountText"));
            in.avatar = lastUrl(ow.optJSONObject("thumbnail"));
            in.channelId = findUC(ow);
        }
        if (si != null) {
            JSONObject ad = si.optJSONObject("attributedDescription");
            in.desc = ad != null ? ad.optString("content") : txt(si.optJSONObject("description"));
        }
        if (in.name.isEmpty()) in.name = vid;
        java.util.regex.Matcher m = LIKES.matcher(raw);
        if (m.find()) { try { in.likes = Long.parseLong(m.group(1)); } catch (Exception ignored) { } }
        in.likeStatus = likeStatusOf(root, raw);
        in.subscribed = subscribedOf(root);
        List<Video> out = new ArrayList<>();
        walk(root, out, new HashSet<>(Collections.singleton(vid)), new String[5]);
        for (Video v : out) if (v.allowed()) in.related.add(v);   // hanya video + koleksi "Mix -"
        return in;
    }

    // ================= suka (sinkron akun) =================
    private static final java.util.regex.Pattern LSTAT = java.util.regex.Pattern.compile("\"likeStatus\"\\s*:\\s*\"(LIKE|DISLIKE|INDIFFERENT)\"");
    private static final Map<String, Object[]> LCACHE = new HashMap<>();   // vid -> {status, waktu}: perubahan lokal terbaru (layar lain ikut sinkron)

    /** Status suka video ini menurut akun: LIKE / DISLIKE / INDIFFERENT, "" bila tidak diketahui (belum login). */
    private static String likeStatusOf(JSONObject root, String raw) {
        try {
            JSONObject b = findKey(root, "likeButtonRenderer");
            if (b != null && !b.optString("likeStatus").isEmpty()) return b.optString("likeStatus");
            JSONObject e = findKey(root, "likeStatusEntity");
            if (e != null && !e.optString("likeStatus").isEmpty()) return e.optString("likeStatus");
        } catch (Throwable ignored) { }
        java.util.regex.Matcher m = LSTAT.matcher(raw);
        return m.find() ? m.group(1) : "";
    }

    private static boolean subscribedOf(JSONObject root) {
        try {
            JSONObject s = findKey(root, "subscribeButtonRenderer");
            return s != null && s.optBoolean("subscribed");
        } catch (Throwable e) { return false; }
    }

    /** Perubahan like lokal yang masih baru (<3 menit) menang atas data server yang mungkin belum diperbarui/ter-cache. */
    static String likeLocal(String vid) {
        synchronized (LCACHE) {
            Object[] o = LCACHE.get(vid);
            if (o != null && System.currentTimeMillis() - (Long) o[1] < 180_000) return (String) o[0];
        }
        return null;
    }

    private static final java.util.concurrent.ExecutorService LIKE_Q = java.util.concurrent.Executors.newSingleThreadExecutor();

    interface RateCb { void done(boolean ok, String err); }

    /** Kirim like/dislike/hapus ke akun YouTube. status: LIKE / DISLIKE / INDIFFERENT. Berurutan (antrean tunggal) agar ketukan cepat tidak saling menimpa. */
    static void rate(final Context c, final String vid, final String status, final RateCb cb) {
        final Context app = c.getApplicationContext();
        synchronized (LCACHE) { LCACHE.put(vid, new Object[]{status, System.currentTimeMillis()}); }
        LIKE_Q.execute(() -> {
            String err = null;
            try {
                String ep = status.equals("LIKE") ? "like/like" : status.equals("DISLIKE") ? "like/dislike" : "like/removelike";
                raw(app, ep, new JSONObject().put("target", new JSONObject().put("videoId", vid)), true);
            } catch (Throwable e) { err = e.getMessage() == null ? e.toString() : e.getMessage(); }
            final String er = err;
            if (er != null) synchronized (LCACHE) { LCACHE.remove(vid); }
            if (cb != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> cb.done(er == null, er));
        });
    }

    /** Info ringkas satu video (Shorts): channel, avatar, status suka, jumlah suka. Satu panggilan "next". */
    static final class Meta {
        String name = "", avatar = "", channelId = "", likeStatus = "";
        long likes = -1;
    }

    static Meta videoMeta(Context c, String vid) throws Exception {
        String raw = raw(c, "next", new JSONObject().put("videoId", vid), false);
        JSONObject root = new JSONObject(raw);
        Meta m = new Meta();
        JSONObject ow = findKey(root, "videoOwnerRenderer");
        if (ow != null) {
            m.name = txt(ow.optJSONObject("title"));
            m.avatar = lastUrl(ow.optJSONObject("thumbnail"));
            m.channelId = findUC(ow);
        } else {
            JSONObject rp = findKey(root, "reelPlayerHeaderRenderer");
            if (rp != null) {
                m.name = txt(rp.optJSONObject("channelTitleText"));
                m.avatar = lastUrl(rp.optJSONObject("channelThumbnail"));
                m.channelId = findUC(rp);
            }
        }
        if (m.avatar == null) m.avatar = "";
        if (m.channelId == null) m.channelId = "";
        java.util.regex.Matcher lm = LIKES.matcher(raw);
        if (lm.find()) { try { m.likes = Long.parseLong(lm.group(1)); } catch (Exception ignored) { } }
        m.likeStatus = likeStatusOf(root, raw);
        String loc = likeLocal(vid);
        if (loc != null) m.likeStatus = loc;
        return m;
    }

    /** Komentar teratas: {nama, tanggal, isi, jumlah like}. Mendukung format lama (commentRenderer) dan baru (commentEntityPayload). */
    static List<String[]> comments(Context c, String vid) throws Exception {
        JSONObject root = new JSONObject(raw(c, "next", new JSONObject().put("videoId", vid), false));
        String tok = commentToken(root);
        if (tok == null) return new ArrayList<>();
        JSONObject cr = new JSONObject(raw(c, "next", new JSONObject().put("continuation", tok), false));
        List<String[]> rows = new ArrayList<>();
        collectComments(cr, rows);
        return rows;
    }

    private static String commentToken(Object o) {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            JSONObject is = j.optJSONObject("itemSectionRenderer");
            if (is != null && "comment-item-section".equals(is.optString("sectionIdentifier"))) {
                JSONObject cc = findKey(is, "continuationCommand");
                if (cc != null && !cc.optString("token").isEmpty()) return cc.optString("token");
            }
            Iterator<String> k = j.keys();
            while (k.hasNext()) { String r = commentToken(j.opt(k.next())); if (r != null) return r; }
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) { String r = commentToken(a.opt(i)); if (r != null) return r; }
        }
        return null;
    }

    private static void collectComments(Object o, List<String[]> out) {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            JSONObject e = j.optJSONObject("commentEntityPayload");
            if (e != null) {
                JSONObject pr = e.optJSONObject("properties"), au = e.optJSONObject("author"), tb = e.optJSONObject("toolbar");
                String body = pr == null || pr.optJSONObject("content") == null ? "" : pr.optJSONObject("content").optString("content");
                if (!body.isEmpty()) out.add(new String[]{au == null ? "" : au.optString("displayName"),
                        pr.optString("publishedTime"), body, tb == null ? "" : tb.optString("likeCountNotliked")});
                return;
            }
            JSONObject r = j.optJSONObject("commentRenderer");
            if (r != null) {
                out.add(new String[]{txt(r.optJSONObject("authorText")), txt(r.optJSONObject("publishedTimeText")),
                        txt(r.optJSONObject("contentText")), txt(r.optJSONObject("voteCount"))});
                return;
            }
            Iterator<String> k = j.keys();
            while (k.hasNext()) collectComments(j.opt(k.next()), out);
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) collectComments(a.opt(i), out);
        }
    }

    private static Object p(Object o, String... ks) {
        try {
            for (String k : ks) {
                if (o == null) return null;
                o = k.startsWith("#") ? ((JSONArray) o).opt(Integer.parseInt(k.substring(1))) : ((JSONObject) o).opt(k);
            }
            return o;
        } catch (Exception e) { return null; }
    }

    private static String txt(JSONObject o) {
        if (o == null) return "";
        if (o.has("simpleText")) return o.optString("simpleText");
        JSONArray r = o.optJSONArray("runs");
        StringBuilder sb = new StringBuilder();
        if (r != null) for (int i = 0; i < r.length(); i++) sb.append(r.optJSONObject(i).optString("text"));
        return sb.toString();
    }
}
