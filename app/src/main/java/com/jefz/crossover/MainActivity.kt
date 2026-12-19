package com.jefz.crossover

import android.Manifest
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Environment
import android.widget.Toast
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL

// WebView yang tidak ikut "disembunyikan" saat app ke background, jadi YouTube tidak berhenti.
// inert = true: sentuhan diteruskan ke view di bawahnya (dipakai saat WebView ini jadi mini player).
// tabId: 0 Beranda, 1 Shorts, 2 You, 4 Subscriptions, -1 = pemutar video.
class BgWebView(c: Context) : WebView(c) {
    var inert = false
    var tabId = -1
    override fun onWindowVisibilityChanged(v: Int) {
        if (v != View.GONE) super.onWindowVisibilityChanged(View.VISIBLE)
    }
    override fun dispatchTouchEvent(e: MotionEvent): Boolean = if (inert) false else super.dispatchTouchEvent(e)
}

/**
 * Susunan (meniru JefzYT):
 *  - Tiap tab (Beranda / Shorts / You / Subscriptions) = satu WebView sendiri yang dimuat lebih dulu & tetap hidup,
 *    jadi pindah tab hanya menampilkan/menyembunyikan (tidak memuat ulang).
 *  - Video dibuka di WebView pemutar terpisah (seperti PlayerActivity). Tarik ke bawah / Back = mini player (pill),
 *    halaman tab di belakangnya langsung tampil apa adanya.
 */
class MainActivity : AppCompatActivity() {
    private lateinit var root: FrameLayout
    private val tabs = arrayOfNulls<BgWebView>(5)
    private var cur = 0
    private var player: BgWebView? = null
    private var playerMini = false
    private lateinit var bgView: BgView
    private lateinit var dim: View
    private lateinit var miniBg: ImageView
    private lateinit var miniBar: LinearLayout
    private lateinit var miniTitle: TextView
    private lateinit var miniPlayIv: ImageView
    private lateinit var peek: FrameLayout
    private lateinit var peekIc: ImageView
    private lateinit var peekTx: TextView
    private val miniClip = Rect()
    private var miniOff = 0f
    private var navShown = true
    private var expOn = false
    private var expL0 = 0f
    private var expT0 = 0f
    private var swNb = -1
    @Volatile private var swHandled = false
    private var nsw = false
    private var nsFrom = 0
    private var nsx = 0f
    private var lastRawX = 0f
    private var touching = false
    @Volatile private var swActive = false
    private var shortsLoaded = false
    private var bgA = ""
    private var bgB = ""
    private var spare: BgWebView? = null          // WebView pemutar yang dipakai ulang (video berikutnya = navigasi SPA, tanpa muat ulang halaman)
    private lateinit var skel: FrameLayout        // kerangka (skeleton) halaman video, tampil seketika saat video diketuk
    private lateinit var skelImg: ImageView
    private lateinit var skelBody: LinearLayout
    private var skelPulse: ValueAnimator? = null
    private lateinit var splash: FrameLayout
    private val revealRun = Runnable { revealPlayer() }
    private var insT = 0
    private var insB = 0
    private var imeB = 0
    private var cv: View? = null
    private var cvCb: WebChromeClient.CustomViewCallback? = null
    private var cvOwner: BgWebView? = null
    private val ui = Handler(Looper.getMainLooper())
    private val docStart by lazy { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }
    private var curBright = -1f         // kecerahan hasil gestur (pecahan 0..1)
    private var volAcc = 0f             // volume hasil gestur (pecahan 0..1)
    private val am by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private val js by lazy { assets.open("inject.js").bufferedReader().use { it.readText() } }

    private fun dens() = resources.displayMetrics.density
    private fun dp(v: Int) = Math.round(v * dens())

    private fun front(): BgWebView? = if (player != null && !playerMini) player else tabs[cur]
    private fun allWebs(): List<BgWebView> = listOfNotNull(tabs[0], tabs[1], tabs[2], tabs[4], player)

    private val closeRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { finishAndRemoveTask() }
    }

    // Volume media berubah (tombol fisik / dari app lain) -> kabari halaman J'EQ.
    private val volObs = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { pushVolume() }
    }

    /** Jembatan JS -> aplikasi. Satu instance per WebView (owner), hanya dipanggil dari inject.js. */
    inner class Bridge(private val owner: BgWebView) {
        @JavascriptInterface
        fun getVolume(): String =
            "${am.getStreamVolume(AudioManager.STREAM_MUSIC)},${am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)}"

        @JavascriptInterface
        fun setVolume(step: Int) {
            val mx = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, step.coerceIn(0, mx), 0) }
        }

        @JavascriptInterface
        fun volumeStart() {
            val mx = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            volAcc = am.getStreamVolume(AudioManager.STREAM_MUSIC) / mx.toFloat()
        }

        @JavascriptInterface
        fun volumeBy(d: Double): Int {
            val mx = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            volAcc = (volAcc + d.toFloat()).coerceIn(0f, 1f)
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(volAcc * mx), 0) }
            return Math.round(volAcc * 100)
        }

        @JavascriptInterface
        fun brightnessBy(d: Double): Int {
            if (curBright < 0f) {
                val b = window.attributes.screenBrightness
                curBright = if (b < 0f) 0.5f else b
            }
            curBright = (curBright + d.toFloat()).coerceIn(0.02f, 1f)
            val v = curBright
            runOnUiThread { val lp = window.attributes; lp.screenBrightness = v; window.attributes = lp }
            return Math.round(v * 100)
        }

        @JavascriptInterface
        fun getInsets(): String = insetStr()

        /** Id tab milik WebView ini (0 Beranda, 1 Shorts, 2 You, 4 Subscriptions; -1 = pemutar). */
        @JavascriptInterface
        fun tabId(): Int = owner.tabId

        /** Nav bubble ditekan: pindah tab (WebView tab lain hanya ditampilkan, tidak dimuat ulang). */
        @JavascriptInterface
        fun tab(id: Int) { runOnUiThread { requestTab(id) } }

        /** Video diketuk di halaman tab -> dibuka di WebView pemutar terpisah. */
        @JavascriptInterface
        fun openVideo(url: String) { runOnUiThread { if (owner.tabId >= 0 && isYt(url)) openPlayer(url) } }

        /** Short diketuk -> buka di tab Shorts. */
        @JavascriptInterface
        fun openShort(url: String) { runOnUiThread { if (isYt(url)) openShorts(url) } }

        /** Nav bubble tampil/sembunyi (scroll) -> mini player ikut turun/naik. */
        @JavascriptInterface
        fun navVisible(show: Boolean) { runOnUiThread { if (owner === tabs[cur]) setNav(show) } }

        /** Posisi video mini player (px CSS): "x,y,lebar" - dipakai animasi mengecil agar tepat mendarat di sana. */
        @JavascriptInterface
        fun miniGeo(): String {
            val d = dens()
            val y = root.height / d - (64f + insB / d) - 66f + 6f + (if (navShown) 0f else 58f)
            return "14,$y,96"
        }

        /** Halaman video mulai ditarik ke bawah: tampilkan halaman tab di belakangnya. */
        @JavascriptInterface
        fun dragStart() { runOnUiThread { if (owner === player && !playerMini) tabs[cur]?.visibility = View.VISIBLE } }

        @JavascriptInterface
        fun dragCancel() { runOnUiThread { if (owner === player && !playerMini) { tabs[cur]?.visibility = View.VISIBLE; backBlur(true); bgView.aA = 1f } } }

        /** Geser horizontal antar tab: halaman mengikuti jari. */
        @JavascriptInterface
        fun swipeMove(from: Int, dx: Double) { }

        /** JS memutuskan geser horizontal dimulai; setelah itu gerak jari dibaca NATIVE (halus, tanpa jembatan JS). */
        @JavascriptInterface
        fun swipeBegin(from: Int, dx: Double) {
            runOnUiThread {
                if (!touching || from != cur || nextTab(from, dx.toFloat()) < 0) return@runOnUiThread
                nsw = true; swHandled = true; nsFrom = from
                nsx = lastRawX - dx.toFloat() * dens()
                followSwipe(from, dx.toFloat() * dens())
            }
        }

        /** true = swipe ditangani aplikasi (animasi selesai/batal); false = JS yang memindahkan tab. */
        @JavascriptInterface
        fun swipeEnd(from: Int, dx: Double): Boolean {
            val handled = swHandled
            swHandled = false
            return handled
        }

        /** Gambar latar (thumbnail) dari halaman di depan; "" = hanya air. */
        @JavascriptInterface
        fun bg(url: String) { runOnUiThread { if (owner === front() && owner !== player) { loadBg(url, false); loadBg("", true) } } }

        /** Ambient beranda: thumbnail teratas & terbawah yang tampak (seperti JefzYT). */
        @JavascriptInterface
        fun bg2(a: String, b: String) { runOnUiThread { if (owner === front() && owner !== player) { loadBg(a, false); loadBg(b, true) } } }

        /** Pengaturan J'EQ berubah di satu WebView -> teruskan ke WebView lain (pemutar bisa ada di WebView berbeda dengan halaman J'EQ). */
        @JavascriptInterface
        fun sync(json: String) {
            runOnUiThread {
                val q = JSONObject.quote(json)
                allWebs().forEach { if (it !== owner) it.evaluateJavascript("window.__jcApply&&window.__jcApply($q)", null) }
            }
        }

        /** Video ditarik ke bawah: jadikan WebView pemutar ini mini player (rect video dalam px CSS). */
        @JavascriptInterface
        fun minimize(l: Double, t: Double, r: Double, b: Double) {
            runOnUiThread { if (owner === player) minimizeToMini(l, t, r, b) }
        }

        /** Halaman tab ternyata masuk ke /watch (tanpa lewat klik yang dicegat): jadikan WebView itu pemutar. */
        @JavascriptInterface
        fun onWatch() { runOnUiThread { if (owner.tabId >= 0 && owner === tabs[owner.tabId]) adoptAsPlayer(owner) } }

        /** Halaman video siap (video punya frame / navigasi selesai): lepas kerangka. */
        @JavascriptInterface
        fun playerReady() { runOnUiThread { if (owner === player) revealPlayer() } }

        /** Progres tarik ke bawah (0..1): blur latar memudar halus mengikuti jari. */
        @JavascriptInterface
        fun dragProgress(p: Double) { /* blur tetap kokoh saat ditarik */ }

        @JavascriptInterface
        fun share(title: String, url: String) {
            runOnUiThread {
                runCatching {
                    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, if (title.isEmpty()) url else "$title\n$url")
                    startActivity(Intent.createChooser(i, null))
                }
            }
        }

        @JavascriptInterface
        fun copy(text: String) {
            runOnUiThread {
                runCatching {
                    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("link", text))
                    Toast.makeText(this@MainActivity, "Link disalin", Toast.LENGTH_SHORT).show()
                }
            }
        }

        /** Unduh langsung dari URL googlevideo (diambil dari data pemutar halaman) lewat DownloadManager. */
        @JavascriptInterface
        fun download(url: String, name: String, mime: String) {
            runOnUiThread {
                val host = runCatching { Uri.parse(url).host ?: "" }.getOrDefault("")
                if (!host.endsWith("googlevideo.com")) { Toast.makeText(this@MainActivity, "Download tidak tersedia", Toast.LENGTH_SHORT).show(); return@runOnUiThread }
                runCatching {
                    val r = DownloadManager.Request(Uri.parse(url))
                        .setTitle(name).setMimeType(mime)
                        .addRequestHeader("User-Agent", owner.settings.userAgentString)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                    (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(r)
                    Toast.makeText(this@MainActivity, "Mengunduh… lihat notifikasi", Toast.LENGTH_LONG).show()
                }.onFailure { Toast.makeText(this@MainActivity, "Gagal mengunduh", Toast.LENGTH_SHORT).show() }
            }
        }
    }

    private fun isYt(u: String): Boolean = runCatching {
        val h = Uri.parse(u).host ?: ""
        h.endsWith("youtube.com") || h == "youtu.be"
    }.getOrDefault(false)

    // ---------------- latar blur ----------------
    private fun loadBg(url: String, second: Boolean) {
        if (second) { if (url == bgB) return; bgB = url } else { if (url == bgA) return; bgA = url }
        if (url.isEmpty()) { if (second) bgView.setB(null) else bgView.set(null); return }
        val ok = runCatching {
            val u = URL(url)
            val h = u.host ?: ""
            u.protocol == "https" && (h.endsWith("ytimg.com") || h.endsWith("ggpht.com") || h.endsWith("googleusercontent.com"))
        }.getOrDefault(false)
        if (!ok) return
        Thread {
            val bmp = runCatching { fetchBlur(url) }.getOrNull()
            runOnUiThread {
                if (second) { if (url == bgB) bgView.setB(bmp) } else { if (url == bgA) bgView.set(bmp) }
            }
        }.start()
    }

    /** Unduh gambar -> kecilkan -> kaburkan (kecil lalu diperbesar halus = blur kuat, murah). */
    private fun fetchBlur(url: String): Bitmap? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        val raw = try { c.inputStream.use { it.readBytes() } } finally { c.disconnect() }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, o)
        var sz = 1
        while (o.outWidth / sz > 400) sz *= 2
        val d = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sz }) ?: return null
        val w = 56
        val h = Math.max(2, d.height * w / d.width)
        val sm = Bitmap.createScaledBitmap(d, w, h, true)
        val a = IntArray(w * h); val t = IntArray(w * h)
        sm.getPixels(a, 0, w, 0, 0, w, h)
        for (i in 0 until 2) { boxPass(a, t, w, h, 3, true); boxPass(t, a, w, h, 3, false) }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(a, 0, w, 0, 0, w, h)
        return out
    }

    private fun boxPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horiz: Boolean) {
        val lines = if (horiz) h else w
        val len = if (horiz) w else h
        for (line in 0 until lines) for (i in 0 until len) {
            var rr = 0; var g = 0; var bb = 0; var n = 0
            for (k in -r..r) {
                val j = i + k
                if (j < 0 || j >= len) continue
                val px = if (horiz) src[line * w + j] else src[j * w + line]
                rr += (px shr 16) and 255; g += (px shr 8) and 255; bb += px and 255; n++
            }
            val o = (0xFF shl 24) or ((rr / n) shl 16) or ((g / n) shl 8) or (bb / n)
            if (horiz) dst[line * w + i] = o else dst[i * w + line] = o
        }
    }

    // ---------------- inset (status bar / nav bar) ----------------
    /** WebView memenuhi layar (tembus ke belakang bar sistem); hanya keyboard yang mengecilkan. */
    private fun applyInsets() {
        for (w in allWebs()) {
            val lp = w.layoutParams as FrameLayout.LayoutParams
            if (lp.topMargin != 0 || lp.bottomMargin != imeB) { lp.topMargin = 0; lp.bottomMargin = imeB; w.layoutParams = lp }
        }
        layoutMiniBars()
        if (playerMini && !expOn) layoutMini()
        pushInsets()
    }

    private fun insetStr(): String {
        val d = dens()
        val b = if (imeB > 0) 0 else insB
        return "${insT / d},${b / d}"
    }

    private fun pushInsets() {
        for (w in allWebs()) w.evaluateJavascript("window.__jcInset&&window.__jcInset(${insetStr()})", null)
    }

    private fun pushVolume() {
        val f = front() ?: return
        val c = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val m = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        f.evaluateJavascript("window.__jcVol&&window.__jcVol($c,$m)", null)
    }

    /** Beri tahu halaman tab: mini player tampil (ruang ekstra di dasar daftar). */
    /** Halaman di belakang pemutar di-blur LIVE (CSS filter) selama halaman video terbuka. */
    private fun backBlur(on: Boolean) {
        tabs[cur]?.evaluateJavascript("window.__jcBack2&&window.__jcBack2(${if (on) 1 else 0})", null)
    }

    private fun pushMiniFlag(show: Boolean) {
        for (i in intArrayOf(0, 1, 2, 4)) tabs[i]?.evaluateJavascript("window.__jcMini&&window.__jcMini(${if (show) 1 else 0})", null)
    }

    // ---------------- tab ----------------
    private fun ensureTab(id: Int): BgWebView {
        tabs[id]?.let { return it }
        val w = makeWeb(id)
        root.addView(w, root.indexOfChild(dim), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { bottomMargin = imeB })
        w.visibility = if (id == cur && !(player != null && !playerMini)) View.VISIBLE else View.INVISIBLE
        tabs[id] = w
        w.loadUrl(TAB_URL[id])
        return w
    }

    /** Permintaan dari nav bubble di halaman. */
    private fun requestTab(id: Int) {
        if (player != null && !playerMini) {          // dari halaman non-video di dalam pemutar: tutup pemutar
            killPlayer(false)
            tabs[cur]?.visibility = View.VISIBLE
            bgView.waterOn = true
        }
        selectTab(id, true)
    }

    private fun selectTab(id: Int, animate: Boolean) {
        if (id == 3 || id !in 0..4) return
        val old = cur
        if (old == id) { tabs[id]?.let { it.visibility = View.VISIBLE; it.translationX = 0f; it.alpha = 1f }; return }
        tabs[old]?.evaluateJavascript("window.__jcCloseJeq&&window.__jcCloseJeq()", null)
        if (old == 1) tabs[1]?.evaluateJavascript(PAUSE_JS, null)
        val nw = ensureTab(id)
        cur = id
        for (i in intArrayOf(0, 1, 2, 4)) tabs[i]?.let { it.visibility = if (i == id) View.VISIBLE else View.INVISIBLE; it.translationX = 0f }
        nw.alpha = 1f
        if (id == 1) {
            nw.evaluateJavascript(PLAY_JS, null)
            if (playerMini) player?.evaluateJavascript(PAUSE_JS, null)   // seperti JefzYT: Shorts menjeda pemutar utama
        }
        applyInsets()
        nw.evaluateJavascript(SHOW_JS, null)
        navShown = true; miniOff = 0f; applyMiniOff()
        updateMiniUi()
        pushVolume()
        if (animate) {
            nw.alpha = 0f; nw.translationX = if (id > old) dp(60).toFloat() else -dp(60).toFloat()
            nw.animate().alpha(1f).translationX(0f).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
        }
    }

    private fun openShorts(url: String) {
        if (player != null && !playerMini) killPlayer(false)
        val w = ensureTab(1)
        if (url.contains("/shorts/")) w.loadUrl(url)
        selectTab(1, true)
    }

    // ---- geser antar tab mengikuti jari ----
    private fun nextTab(from: Int, dx: Float): Int {
        if (from == 3 || from !in 0..4) return -1
        val ord = intArrayOf(0, 1, 2, 4)
        val i = ord.indexOf(from) + (if (dx < 0) 1 else -1)
        return if (i < 0 || i >= ord.size) -1 else ord[i]
    }

    private fun followSwipe(from: Int, dx: Float) {
        if (from != cur || (player != null && !playerMini) || expOn) return
        val np = nextTab(from, dx)
        if (np < 0) return
        val w = root.width.toFloat()
        if (swNb != np) {
            swNb = np
            peekIc.setImageResource(if (np == 1) R.drawable.ic_shorts else R.drawable.ic_logo)
            peekTx.text = when (np) { 0 -> "Home"; 1 -> "Shorts"; 2 -> "You"; else -> "Subscriptions" }
            peek.translationX = if (dx < 0) w else -w; peek.visibility = View.VISIBLE
            ensureTab(np)
        }
        peek.translationX = if (dx < 0) w + dx else -w + dx
    }

    private fun endSwipe(from: Int, dx: Float) {
        swActive = false
        val np = swNb
        swNb = -1
        if (np < 0) return
        val w = root.width.toFloat()
        val ip = DecelerateInterpolator()
        if (Math.abs(dx) > w * 0.25f) {
            peek.animate().translationX(0f).setDuration(160).setInterpolator(ip).withEndAction {
                selectTab(np, false)
                ui.postDelayed({ peek.visibility = View.GONE }, if (np == 1 && !shortsLoaded) 1600L else 250L)
            }.start()
        } else {
            peek.animate().translationX(if (dx < 0) w else -w).setDuration(170).setInterpolator(ip).withEndAction { peek.visibility = View.GONE }.start()
        }
    }

    // ---------------- pemutar video ----------------
    private fun videoId(u: String): String = runCatching {
        val x = Uri.parse(u)
        x.getQueryParameter("v") ?: (x.lastPathSegment ?: "")
    }.getOrDefault("")

    /** Snapshot halaman tab yang sedang tampil, diburamkan kuat -> latar halaman video (bukan thumbnail / air). */
    private fun snapshotBlur(): Bitmap? {
        val t = tabs[cur] ?: return null
        if (t.visibility != View.VISIBLE || t.width == 0 || t.height == 0) return null
        return runCatching {
            val bw = Math.max(8, t.width / 10); val bh = Math.max(8, t.height / 10)
            val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(Color.BLACK)
            c.scale(bw / t.width.toFloat(), bh / t.height.toFloat())
            t.draw(c)
            val a = IntArray(bw * bh); val tt = IntArray(bw * bh)
            bmp.getPixels(a, 0, bw, 0, 0, bw, bh)
            for (i in 0 until 3) { boxPass(a, tt, bw, bh, 2, true); boxPass(tt, a, bw, bh, 2, false) }
            bmp.setPixels(a, 0, bw, 0, 0, bw, bh)
            bmp
        }.getOrNull()
    }

    private fun openPlayer(url: String) {
        val snap = snapshotBlur()
        killPlayer(false)
        var reused = false
        val p = spare?.also { spare = null; reused = true } ?: makeWeb(-1)
        root.addView(p, root.indexOfChild(miniBar), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { bottomMargin = imeB })
        player = p; playerMini = false
        tabs[cur]?.visibility = View.VISIBLE; backBlur(true)
        bgView.aA = 1f
        if (snap != null) bgView.set(snap)
        updateMiniUi()
        showSkeleton(url)
        p.alpha = 0f
        if (reused) {
            p.onResume()
            // video berikutnya = navigasi SPA di WebView yang sudah hangat (tanpa memuat ulang halaman)
            p.evaluateJavascript("window.__jcGo&&window.__jcGo(${JSONObject.quote(url)})") { r -> if (r != "true" && player === p) p.loadUrl(url) }
        } else p.loadUrl(url)
        ui.removeCallbacks(revealRun); ui.postDelayed(revealRun, 4500)
        pushInsets()
        pushVolume()
    }

    // ---- kerangka halaman video: muncul seketika, lalu diganti halaman asli ----
    private fun glassBox(rad: Float, fill: Int = 0x33000000, stroke: Int = 0x55FFFFFF) = GradientDrawable().apply {
        setColor(fill); cornerRadius = rad; setStroke(Math.max(1, Math.round(dens())), stroke)
    }

    private fun buildSkeleton() {
        val d = dens()
        skel = FrameLayout(this).apply { visibility = View.GONE; isClickable = true }
        skelImg = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(Color.BLACK) }
        skelBody = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        skelBody.addView(skelImg, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 10))   // tinggi diisi saat tampil
        fun bar(h: Int, rad: Float, mx: Int, mt: Int, wFrac: Float = 1f): View {
            val v = View(this); v.background = glassBox(rad * d, 0x22FFFFFF, 0x22FFFFFF); v.tag = "pulse"
            val lp = LinearLayout.LayoutParams(if (wFrac >= 1f) ViewGroup.LayoutParams.MATCH_PARENT else (resources.displayMetrics.widthPixels * wFrac).toInt(), dp(h))
            lp.setMargins(dp(mx), dp(mt), dp(mx), 0); skelBody.addView(v, lp); return v
        }
        bar(20, 6f, 14, 12); bar(14, 6f, 14, 8, 0.55f)
        bar(56, 28f, 10, 12)                       // baris channel (bubble)
        bar(44, 22f, 10, 12)                       // baris tombol aksi
        bar(64, 22f, 10, 12)                       // komentar
        bar(190, 22f, 10, 12); bar(190, 22f, 10, 12)
        skel.addView(skelBody, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(skel, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    private fun showSkeleton(url: String) {
        skel.setPadding(0, insT, 0, 0)
        (skelImg.layoutParams as LinearLayout.LayoutParams).height = Math.max(10, root.width * 9 / 16)
        skelImg.setImageDrawable(null)
        skel.alpha = 0f; skel.visibility = View.VISIBLE
        skel.translationY = dp(36).toFloat()
        skel.animate().alpha(1f).translationY(0f).setDuration(180).setInterpolator(DecelerateInterpolator()).start()
        skelPulse?.cancel()
        skelPulse = ValueAnimator.ofFloat(0.45f, 1f).apply {
            duration = 750; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE
            addUpdateListener { v -> val a = v.animatedValue as Float; for (i in 0 until skelBody.childCount) { val c = skelBody.getChildAt(i); if (c.tag == "pulse") c.alpha = a } }
            start()
        }
        val id = videoId(url)
        if (id.isNotEmpty()) Thread {
            val bmp = runCatching {
                val c = URL("https://i.ytimg.com/vi/$id/mqdefault.jpg").openConnection() as HttpURLConnection
                c.connectTimeout = 4000; c.readTimeout = 4000
                try { BitmapFactory.decodeStream(c.inputStream) } finally { c.disconnect() }
            }.getOrNull()
            runOnUiThread { if (bmp != null && skel.visibility == View.VISIBLE) skelImg.setImageBitmap(bmp) }
        }.start()
    }

    private fun revealPlayer() {
        ui.removeCallbacks(revealRun)
        val p = player
        p?.animate()?.alpha(1f)?.setDuration(160)?.start()
        if (skel.visibility == View.VISIBLE) {
            skelPulse?.cancel(); skelPulse = null
            skel.animate().alpha(0f).setDuration(180).withEndAction { skel.visibility = View.GONE }.start()
        }
    }

    /** Halaman tab masuk ke /watch sendiri: WebView itu jadi pemutar, tab-nya diganti halaman baru (kembali ke halaman sebelumnya). */
    private fun adoptAsPlayer(w: BgWebView) {
        val id = w.tabId
        if (id < 0 || cv != null) return
        killPlayer(false)
        val prev = prevUrl(w)
        val idx = root.indexOfChild(w)
        val nw = makeWeb(id)
        tabs[id] = nw
        root.addView(nw, idx, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { bottomMargin = imeB })
        nw.visibility = View.INVISIBLE
        nw.loadUrl(prev)
        root.removeView(w)
        w.tabId = -1
        root.addView(w, root.indexOfChild(miniBar), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { bottomMargin = imeB })
        player = w; playerMini = false
        bgView.waterOn = false
        updateMiniUi()
        applyInsets()
    }

    private fun prevUrl(p: WebView): String {
        val l = p.copyBackForwardList()
        var i = l.currentIndex - 1
        while (i >= 0) {
            val u = l.getItemAtIndex(i).url ?: ""
            if (u.contains("youtube.com") && !u.contains("/watch") && !u.contains("/shorts")) return u
            i--
        }
        return TAB_URL[if (cur == 3) 0 else cur].ifEmpty { "https://m.youtube.com/" }
    }

    private fun killPlayer(restore: Boolean) {
        val p = player ?: return
        player = null; playerMini = false; expOn = false
        p.evaluateJavascript(PAUSE_JS, null)
        root.removeView(p)
        // WebView pemutar disimpan (hangat) supaya video berikutnya terbuka cepat
        p.scaleX = 1f; p.scaleY = 1f; p.translationX = 0f; p.translationY = 0f; p.clipBounds = null; p.inert = false; p.alpha = 1f
        if (spare !== p) spare?.destroy()
        spare = p
        ui.removeCallbacks(revealRun)
        skelPulse?.cancel(); skelPulse = null; skel.animate().cancel(); skel.visibility = View.GONE
        dim.visibility = View.GONE
        bgView.aA = 1f; bgView.set(null)
        if (restore) {
            backBlur(false); tabs[cur]?.let { it.visibility = View.VISIBLE; it.evaluateJavascript(SHOW_JS, null) }
        }
        updateMiniUi()
    }

    // ---------------- mini player (pill seperti JefzYT) ----------------
    private fun buildMiniBar() {
        val d = dens()
        miniBg = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_XY
            setColorFilter(0x2E000000.toInt(), PorterDuff.Mode.SRC_OVER)
            setBackgroundColor(0x14000000)
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, 16 * d) }
            }
            visibility = View.GONE
        }
        root.addView(miniBg, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(66), Gravity.BOTTOM))

        miniBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { setColor(0); cornerRadius = 16 * d; setStroke(Math.max(1, Math.round(d)), 0x55FFFFFF) }
            setPadding(dp(6), dp(6), dp(6), dp(6))
            visibility = View.GONE
        }
        miniBar.addView(View(this), LinearLayout.LayoutParams(dp(96), dp(54)))    // tempat video (WebView pemutar di bawahnya)
        miniTitle = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 13f; maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(10), 0, dp(6), 0)
        }
        miniBar.addView(miniTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        miniPlayIv = ImageView(this).apply {
            setImageResource(R.drawable.ic_pause); setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { toggleMini() }
        }
        miniBar.addView(miniPlayIv, LinearLayout.LayoutParams(dp(44), dp(44)))
        val close = ImageView(this).apply {
            setImageResource(R.drawable.ic_close); setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { killPlayer(true) }
        }
        miniBar.addView(close, LinearLayout.LayoutParams(dp(44), dp(44)))
        miniBar.setOnClickListener { startExpand(); animateExpand(0f, 1f, true) }
        miniBar.setOnTouchListener(object : View.OnTouchListener {   // video mini membesar mengikuti jari sampai penuh
            var y0 = 0f; var pr = 0f; var drag = false
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { y0 = e.rawY; drag = false; return false }
                    MotionEvent.ACTION_MOVE -> {
                        val dy = y0 - e.rawY
                        if (!drag && dy > dp(8)) { drag = true; startExpand() }
                        if (drag) { pr = (dy / expTravel()).coerceIn(0f, 1f); applyExpand(pr) }
                        return drag
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (!drag) return false
                        drag = false
                        val open = e.actionMasked == MotionEvent.ACTION_UP && pr > 0.35f
                        animateExpand(pr, if (open) 1f else 0f, open)
                        return true
                    }
                }
                return false
            }
        })
        root.addView(miniBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(66), Gravity.BOTTOM))
    }

    /** Posisi pill: di atas nav (58dp + inset) + 6dp, margin 8dp - sama dengan JefzYT. */
    private fun layoutMiniBars() {
        val bm = dp(64) + insB
        for (v in arrayOf<View>(miniBg, miniBar)) {
            val lp = v.layoutParams as FrameLayout.LayoutParams
            if (lp.bottomMargin != bm || lp.leftMargin != dp(8) || lp.rightMargin != dp(8)) {
                lp.setMargins(dp(8), 0, dp(8), bm); v.layoutParams = lp
            }
        }
    }

    private fun miniTop(): Float = root.height - (dp(64) + insB).toFloat() - dp(66) + dp(6) + miniOff

    private fun layoutMini() {
        val p = player ?: return
        if (!playerMini || root.width == 0 || miniClip.width() == 0) return
        val s = dp(96).toFloat() / miniClip.width()
        val maxH = (dp(54) / s).toInt()
        p.pivotX = 0f; p.pivotY = 0f
        p.scaleX = s; p.scaleY = s
        p.translationX = dp(14) - s * miniClip.left
        p.translationY = miniTop() - s * miniClip.top
        p.clipBounds = Rect(miniClip.left, miniClip.top, miniClip.right, Math.min(miniClip.bottom, miniClip.top + maxH))
    }

    private fun applyMiniOff() {
        miniBar.translationY = miniOff; miniBg.translationY = miniOff
        if (playerMini && !expOn) layoutMini()
    }

    private fun setNav(show: Boolean) {
        if (show == navShown) return
        navShown = show
        val to = if (show) 0f else dp(58).toFloat()
        ValueAnimator.ofFloat(miniOff, to).apply {
            duration = 140; interpolator = DecelerateInterpolator()
            addUpdateListener { miniOff = it.animatedValue as Float; applyMiniOff() }
            start()
        }
    }

    private fun updateMiniUi() {
        val show = player != null && playerMini && !expOn && cur != 1
        val vis = if (show) View.VISIBLE else View.GONE
        miniBar.visibility = vis; miniBg.visibility = View.GONE   // blur mini = elemen kaca live di dalam halaman (sama dengan bubble nav)
        player?.let { if (playerMini) it.visibility = if (cur == 1) View.INVISIBLE else View.VISIBLE }
        pushMiniFlag(show)
        if (show) { layoutMiniBars(); layoutMini(); startMiniTick() }
    }

    private val miniTick = object : Runnable {
        override fun run() {
            if (player != null && playerMini && miniBar.visibility == View.VISIBLE) {
                pollMini()
                ui.postDelayed(this, 900)
            }
        }
    }

    private val blurTick = object : Runnable {
        override fun run() {
            if (player != null && playerMini && miniBar.visibility == View.VISIBLE) {
                renderMiniBlur()
                ui.postDelayed(this, 120)
            }
        }
    }

    private fun startMiniTick() { ui.removeCallbacks(miniTick); ui.post(miniTick); }

    /** Judul & status putar/jeda dibaca dari halaman pemutar. */
    private fun pollMini() {
        val p = player ?: return
        p.evaluateJavascript("(function(){var v=document.querySelector('video');return JSON.stringify([v?v.paused:true,document.title])})()") { r ->
            runCatching {
                val s = JSONTokener(r).nextValue() as? String
                if (s != null) {
                    val a = JSONArray(s)
                    miniTitle.text = a.getString(1).removeSuffix(" - YouTube")
                    miniPlayIv.setImageResource(if (a.getBoolean(0)) R.drawable.ic_play else R.drawable.ic_pause)
                }
            }
        }
    }

    private fun toggleMini() {
        player?.evaluateJavascript(
            "(function(){var v=document.querySelector('video');if(!v)return 'x';if(v.paused){v.play();return 'p'}v.pause();return 'u'})()"
        ) { r -> miniPlayIv.setImageResource(if (r != null && r.contains("\"u\"")) R.drawable.ic_play else R.drawable.ic_pause) }
    }

    /** Latar pill: isi di belakangnya digambar ke bitmap kecil lalu dikaburkan (seperti Blur.render JefzYT). */
    private fun renderMiniBlur() {
        val w = miniBar.width; val h = miniBar.height
        if (w <= 0 || h <= 0) return
        runCatching {
            val bw = Math.max(2, w / 6); val bh = Math.max(2, h / 6)
            val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(0xFF000000.toInt())
            c.scale(bw / w.toFloat(), bh / h.toFloat())
            c.translate(-miniBar.left.toFloat(), -(miniBar.top + miniOff))
            for (v in listOf<View?>(bgView, tabs[cur])) {
                if (v == null || v.visibility != View.VISIBLE) continue
                val sv = c.save()
                c.translate(v.left.toFloat(), v.top.toFloat())
                runCatching { v.draw(c) }
                c.restoreToCount(sv)
            }
            val a = IntArray(bw * bh); val t = IntArray(bw * bh)
            bmp.getPixels(a, 0, bw, 0, 0, bw, bh)
            for (i in 0 until 2) { boxPass(a, t, bw, bh, 2, true); boxPass(t, a, bw, bh, 2, false) }
            bmp.setPixels(a, 0, bw, 0, 0, bw, bh)
            miniBg.setImageBitmap(bmp)
        }
    }

    /**
     * Pemutar (WebView yang sedang di depan) mengecil jadi mini player: WebView-nya TETAP hidup & memutar,
     * hanya digeser/diskala/dipotong ke kotak video 96x54dp di dalam pill. Halaman tab di belakangnya tampil apa adanya.
     */
    private fun minimizeToMini(l: Double, t: Double, r: Double, b: Double) {
        val p = player ?: return
        if (cv != null || playerMini) return
        val d = dens()
        val rect = Rect((l * d).toInt(), (t * d).toInt(), (r * d).toInt(), (b * d).toInt())
        if (rect.width() < 50 || rect.height() < 30) return
        p.evaluateJavascript("window.scrollTo(0,0)", null)
        miniClip.set(rect)
        playerMini = true
        p.inert = true
        p.alpha = 1f
        backBlur(false); tabs[cur]?.let { it.visibility = View.VISIBLE; it.evaluateJavascript(SHOW_JS, null) }
        bgView.aA = 1f; bgView.set(null)
        updateMiniUi()
        miniBar.alpha = 0f; miniBg.alpha = 0f
        miniBar.animate().alpha(1f).setDuration(160).start(); miniBg.animate().alpha(1f).setDuration(160).start()
        pushVolume()
    }

    // ---- mini -> pemutar: video di mini membesar mengikuti jari (lalu halaman penuh terbuka) ----
    private fun expTravel(): Float = Math.max(1f, expT0 - miniClip.top)

    private fun startExpand() {
        val p = player ?: return
        if (expOn) return
        expOn = true
        expL0 = dp(14).toFloat(); expT0 = miniTop()
        miniBar.visibility = View.INVISIBLE; miniBg.visibility = View.INVISIBLE
        dim.alpha = 0f; dim.visibility = View.VISIBLE
        p.pivotX = 0f; p.pivotY = 0f
        applyExpand(0f)
    }

    private fun applyExpand(pp: Float) {
        val p = player ?: return
        val s0 = dp(96).toFloat() / Math.max(1, miniClip.width())
        val s = s0 + pp * (1f - s0)
        val maxH = (dp(54) / s0).toInt()
        val bot = (miniClip.top + maxH + pp * (miniClip.bottom - (miniClip.top + maxH))).toInt()
        p.clipBounds = Rect(miniClip.left, miniClip.top, miniClip.right, Math.min(miniClip.bottom, Math.max(bot, miniClip.top + 1)))
        val lx = (1f - pp) * expL0 + pp * miniClip.left
        val ty = expT0 + pp * (miniClip.top - expT0)
        p.scaleX = s; p.scaleY = s
        p.translationX = lx - s * miniClip.left
        p.translationY = ty - s * miniClip.top
        dim.alpha = pp
    }

    private fun animateExpand(from: Float, to: Float, open: Boolean) {
        if (!expOn) startExpand()
        ValueAnimator.ofFloat(from, to).apply {
            duration = if (open) 180 else 160
            interpolator = DecelerateInterpolator()
            addUpdateListener { applyExpand(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) { if (open) finishExpand() else cancelExpand() }
            })
            start()
        }
    }

    private fun cancelExpand() {
        expOn = false
        dim.visibility = View.GONE
        updateMiniUi()
        layoutMini()
    }

    private fun finishExpand() {
        val p = player ?: return
        playerMini = false; expOn = false
        p.inert = false
        miniBar.visibility = View.GONE; miniBg.visibility = View.GONE
        pushMiniFlag(false)
        p.scaleX = 1f; p.scaleY = 1f; p.translationX = 0f; p.translationY = 0f
        val from = Rect(miniClip.left, miniClip.top, miniClip.right, miniClip.bottom)
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 160
            addUpdateListener {
                val f = it.animatedValue as Float
                val w = Math.max(p.width, from.right); val h = Math.max(p.height, from.bottom)
                p.clipBounds = Rect((from.left * (1 - f)).toInt(), (from.top * (1 - f)).toInt(), (from.right + (w - from.right) * f).toInt(), (from.bottom + (h - from.bottom) * f).toInt())
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) { p.clipBounds = null; dim.visibility = View.GONE }
            })
            start()
        }
        val snap = snapshotBlur()
        tabs[cur]?.visibility = View.VISIBLE; backBlur(true)
        bgView.aA = 1f
        if (snap != null) bgView.set(snap)
        p.evaluateJavascript(SHOW_JS, null)
        pushVolume()
    }

    // ---------------- WebView ----------------
    @SuppressLint("SetJavaScriptEnabled")
    private fun makeWeb(tabId: Int): BgWebView {
        val w = BgWebView(this)
        w.tabId = tabId
        w.setBackgroundColor(Color.TRANSPARENT)   // latar hitam / blur tembus lewat halaman YouTube
        w.overScrollMode = View.OVER_SCROLL_NEVER   // tanpa efek "memanjang" saat ditarik
        w.isVerticalScrollBarEnabled = false; w.isHorizontalScrollBarEnabled = false
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            offscreenPreRaster = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            setSupportMultipleWindows(false)
            // Buang penanda "wv" supaya login Google lebih mungkin diterima
            userAgentString = userAgentString.replace("; wv", "").replace(" Version/4.0", "")
        }
        w.addJavascriptInterface(Bridge(w), "JcNative")
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        if (docStart) WebViewCompat.addDocumentStartJavaScript(w, js, setOf("https://m.youtube.com", "https://www.youtube.com", "https://youtube.com", "https://music.youtube.com"))

        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val u = r.url
                val h = u.host ?: return false
                if (internal(h)) return false
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                return true
            }

            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? =
                if (isAd(r.url)) WebResourceResponse("text/plain", "utf-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0))) else null

            override fun onPageStarted(v: WebView, url: String?, f: Bitmap?) {
                if (!docStart && url != null && url.contains("youtube.com")) v.evaluateJavascript(js, null)
            }

            override fun onPageFinished(v: WebView, url: String?) {
                CookieManager.getInstance().flush()
                v.evaluateJavascript("window.__jcInset&&window.__jcInset(${insetStr()})", null)
                if ((v as? BgWebView)?.tabId == 1) shortsLoaded = true
                // Tab lain dimuat berurutan di latar supaya saat dibuka sudah siap (tidak loading lagi)
                if ((v as? BgWebView)?.tabId == 0) {
                    ui.postDelayed({ hideSplash() }, 150)
                    ui.postDelayed({ if (!isDestroyed) { ensureTab(2); ui.postDelayed({ if (!isDestroyed) ensureTab(4) }, 1200) } }, 1000)
                }
            }

            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { recreate(); return true }
        }

        w.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(v: View, cb: CustomViewCallback) {
                if (cv != null) { cb.onCustomViewHidden(); return }
                cv = v; cvCb = cb; cvOwner = w
                root.addView(v, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                w.visibility = View.GONE
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                bars(false)
            }

            override fun onHideCustomView() {
                cv?.let { root.removeView(it) }
                cv = null
                cvCb?.onCustomViewHidden(); cvCb = null
                cvOwner?.visibility = View.VISIBLE; cvOwner = null
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                bars(true)
            }

            override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        }
        return w
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        // Edge-to-edge: status bar & navigation bar transparan, latar tembus sampai ke belakangnya.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) { window.isNavigationBarContrastEnforced = false; window.isStatusBarContrastEnforced = false }
        WindowInsetsControllerCompat(window, window.decorView).apply { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }

        root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        bgView = BgView(this)
        root.addView(bgView, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        dim = View(this).apply { setBackgroundColor(0xFF000000.toInt()); visibility = View.GONE }
        root.addView(dim, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        buildMiniBar()
        // panel kaca-air berikon tujuan: meluncur mengikuti jari untuk SEMUA perpindahan tab (sistem sama dengan Beranda -> Shorts)
        peek = FrameLayout(this).apply {
            visibility = View.GONE
            addView(BgView(this@MainActivity), ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            peekIc = ImageView(this@MainActivity).apply { setImageResource(R.drawable.ic_shorts); setColorFilter(Color.WHITE) }
            addView(peekIc, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER).apply { bottomMargin = dp(18) })
            peekTx = TextView(this@MainActivity).apply { setTextColor(Color.WHITE); textSize = 14f; gravity = Gravity.CENTER }
            addView(peekTx, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply { topMargin = dp(48) })
        }
        root.addView(peek, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        buildSkeleton()
        // splash: logo ikon + outline persegi bersudut (mengisi layar saat aplikasi baru dibuka, seperti YouTube)
        splash = FrameLayout(this).apply {
            setBackgroundColor(0xFF050507.toInt()); isClickable = true
            addView(ImageView(this@MainActivity).apply { setImageResource(R.drawable.ic_splash) },
                FrameLayout.LayoutParams(resources.displayMetrics.widthPixels / 2, resources.displayMetrics.widthPixels / 2, Gravity.CENTER))
        }
        root.addView(splash, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        ui.postDelayed({ hideSplash() }, 7000)
        setContentView(root)

        CookieManager.getInstance().setAcceptCookie(true)
        WebView.setWebContentsDebuggingEnabled(true)
        ensureTab(0)

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, ins ->
            val sb = ins.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = ins.getInsets(WindowInsetsCompat.Type.ime())
            insT = sb.top; insB = sb.bottom; imeB = ime.bottom
            applyInsets()
            ins
        }
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> if (playerMini && !expOn) layoutMini() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (cv != null) { cvOwner?.webChromeClient?.onHideCustomView(); return }
                if (expOn) return
                if (skel.visibility == View.VISIBLE && player != null) { killPlayer(true); return }
                val f = front() ?: return
                // J'EQ terbuka -> tutup; halaman video -> jadi mini player; selain itu mundur seperti biasa.
                f.evaluateJavascript("(window.__jcBack&&window.__jcBack())||false") { r ->
                    if (r == "true") return@evaluateJavascript
                    if (f === player) { if (f.canGoBack()) f.goBack() else killPlayer(true) }
                    else if (f.canGoBack()) f.goBack()
                    else if (cur != 0) selectTab(0, true)
                    else moveTaskToBack(true)
                }
            }
        })

        ContextCompat.registerReceiver(this, closeRx, IntentFilter(PlaybackService.ACTION_CLOSE), ContextCompat.RECEIVER_NOT_EXPORTED)

        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        ContextCompat.startForegroundService(this, Intent(this, PlaybackService::class.java))

        if (b == null) handleIntent(intent)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        lastRawX = ev.rawX
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> touching = true
            MotionEvent.ACTION_MOVE -> if (nsw) followSwipe(nsFrom, ev.rawX - nsx)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false
                if (nsw) { nsw = false; endSwipe(nsFrom, ev.rawX - nsx) }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun hideSplash() {
        if (!::splash.isInitialized || splash.visibility != View.VISIBLE) return
        splash.animate().alpha(0f).setDuration(260).withEndAction { splash.visibility = View.GONE }.start()
    }

    private fun handleIntent(i: Intent?) {
        val d: Uri = i?.data ?: return
        val h = d.host ?: return
        if (!(h.endsWith("youtube.com") || h == "youtu.be")) return
        val u = d.toString()
        when {
            u.contains("/shorts/") -> openShorts(u)
            u.contains("/watch") || h == "youtu.be" || u.contains("/live/") -> openPlayer(u)
            else -> { ensureTab(0).loadUrl(u); if (cur != 0) selectTab(0, false) }
        }
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        handleIntent(i)
    }

    // Sengaja TIDAK memanggil onPause() agar audio tetap jalan saat layar mati / app di background.
    override fun onResume() {
        super.onResume()
        allWebs().forEach { it.onResume() }
        runCatching { contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volObs) }
        pushVolume()
    }

    // Saat keluar dari app / layar mati, pastikan WebView (JS timer + audio) tetap hidup.
    override fun onPause() {
        super.onPause(); allWebs().forEach { it.onResume(); it.resumeTimers() }
        runCatching { contentResolver.unregisterContentObserver(volObs) }
    }

    override fun onStop() {
        super.onStop(); allWebs().forEach { it.onResume(); it.resumeTimers() }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(closeRx) }
        stopService(Intent(this, PlaybackService::class.java))
        ui.removeCallbacksAndMessages(null)
        val ws = allWebs()
        root.removeAllViews()
        ws.forEach { it.destroy() }
        spare?.destroy(); spare = null
        super.onDestroy()
    }

    private fun bars(show: Boolean) {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (show) show(WindowInsetsCompat.Type.systemBars()) else hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun internal(h: String) = h.endsWith("youtube.com") || h == "youtu.be" || h.endsWith("google.com") || h.contains(".google.") ||
        h.startsWith("google.") || h.endsWith("gstatic.com") || h.endsWith("googleusercontent.com") || h.endsWith("googlevideo.com") || h.endsWith("ytimg.com")

    private fun isAd(u: Uri): Boolean {
        val h = u.host ?: return false
        if (HOSTS.any { h == it || h.endsWith(".$it") }) return true
        val p = u.path ?: return false
        return h.endsWith("youtube.com") && PATHS.any { p.contains(it) }
    }

    companion object {
        val HOSTS = listOf("doubleclick.net", "googleadservices.com", "googlesyndication.com", "adservice.google.com")
        val PATHS = listOf("/pagead/", "/api/stats/ads", "/ptracking", "/get_midroll_info")
        // indeks = id tab: 0 Beranda, 1 Shorts, 2 You, (3 = J'EQ, tanpa WebView), 4 Subscriptions
        val TAB_URL = arrayOf("https://m.youtube.com/", "https://m.youtube.com/shorts", "https://m.youtube.com/feed/you", "", "https://m.youtube.com/feed/subscriptions")
        const val PAUSE_JS = "(function(){var v=document.querySelectorAll('video');for(var i=0;i<v.length;i++)v[i].pause()})()"
        const val PLAY_JS = "(function(){var v=document.querySelector('video');if(v)v.play()})()"
        const val SHOW_JS = "window.__jcShow&&window.__jcShow()"
    }
}
