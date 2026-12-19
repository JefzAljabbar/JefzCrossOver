package com.jefz.crossover

import android.Manifest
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
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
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
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL

// WebView yang tidak ikut "disembunyikan" saat app ke background, jadi YouTube tidak berhenti.
class BgWebView(c: Context) : WebView(c) {
    override fun onWindowVisibilityChanged(v: Int) {
        if (v != View.GONE) super.onWindowVisibilityChanged(View.VISIBLE)
    }
}

class MainActivity : AppCompatActivity() {
    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var bgView: BgView
    private var bgUrl = ""
    private var insT = 0
    private var insB = 0
    private var cv: View? = null
    private var cvCb: WebChromeClient.CustomViewCallback? = null
    private var docStart = false
    private var curBright = -1f         // kecerahan hasil gestur (pecahan 0..1)
    private var volAcc = 0f             // volume hasil gestur (pecahan 0..1)
    private val am by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private val js by lazy { assets.open("inject.js").bufferedReader().use { it.readText() } }

    private val closeRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { finishAndRemoveTask() }
    }

    // Volume media berubah (tombol fisik / dari app lain) -> kabari halaman J'EQ.
    private val volObs = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { pushVolume() }
    }

    /** Jembatan JS -> aplikasi. Hanya dipanggil dari inject.js (dan dicek host YouTube di sisi JS). */
    inner class Bridge {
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

        /** Gambar latar (thumbnail) dari halaman; "" = kembali hitam. Hanya host gambar YouTube/Google yang diterima. */
        @JavascriptInterface
        fun getInsets(): String = insetStr()

        @JavascriptInterface
        fun bg(url: String) { runOnUiThread { loadBg(url) } }
    }

    private fun loadBg(url: String) {
        if (url == bgUrl) return
        bgUrl = url
        if (url.isEmpty()) { bgView.set(null); return }
        val ok = runCatching {
            val u = URL(url)
            val h = u.host ?: ""
            u.protocol == "https" && (h.endsWith("ytimg.com") || h.endsWith("ggpht.com") || h.endsWith("googleusercontent.com"))
        }.getOrDefault(false)
        if (!ok) return
        Thread {
            val bmp = runCatching { fetchBlur(url) }.getOrNull()
            runOnUiThread { if (url == bgUrl) bgView.set(bmp) }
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

    private var imeB = 0

    /** WebView memenuhi layar (tembus ke belakang status bar & nav bar); hanya keyboard yang mengecilkan. */
    private fun applyInsets() {
        val lp = web.layoutParams as FrameLayout.LayoutParams
        if (lp.topMargin != 0 || lp.bottomMargin != imeB) { lp.topMargin = 0; lp.bottomMargin = imeB; web.layoutParams = lp }
        pushInsets()
    }

    // Tinggi status bar / nav bar (px CSS) untuk halaman: dipakai menggeser bilah YouTube & menggambar kaca blur di belakang bar sistem.
    private fun insetStr(): String {
        val d = resources.displayMetrics.density
        val b = if (imeB > 0) 0 else insB
        return "${insT / d},${b / d}"
    }
    private fun pushInsets() {
        if (!::web.isInitialized) return
        web.evaluateJavascript("window.__jcInset&&window.__jcInset(${insetStr()})", null)
    }

    private fun pushVolume() {
        if (!::web.isInitialized) return
        val c = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val m = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        web.evaluateJavascript("window.__jcVol&&window.__jcVol($c,$m)", null)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        // Edge-to-edge: status bar & navigation bar transparan, latar blur tembus sampai ke belakangnya.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) { window.isNavigationBarContrastEnforced = false; window.isStatusBarContrastEnforced = false }
        WindowInsetsControllerCompat(window, window.decorView).apply { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }

        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        bgView = BgView(this)
        root.addView(bgView, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        web = BgWebView(this)
        web.setBackgroundColor(Color.TRANSPARENT)   // latar blur tembus lewat halaman YouTube
        root.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, ins ->
            val sb = ins.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = ins.getInsets(WindowInsetsCompat.Type.ime())
            insT = sb.top; insB = sb.bottom; imeB = ime.bottom
            applyInsets()
            ins
        }

        WebView.setWebContentsDebuggingEnabled(true)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            setSupportMultipleWindows(false)
            // Buang penanda "wv" supaya login Google lebih mungkin diterima
            userAgentString = userAgentString.replace("; wv", "").replace(" Version/4.0", "")
        }
        web.addJavascriptInterface(Bridge(), "JcNative")
        CookieManager.getInstance().apply { setAcceptCookie(true); setAcceptThirdPartyCookies(web, true) }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, js, setOf("https://m.youtube.com", "https://www.youtube.com", "https://youtube.com", "https://music.youtube.com"))
            docStart = true
        }

        web.webViewClient = object : WebViewClient() {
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

            override fun onPageFinished(v: WebView, url: String?) { CookieManager.getInstance().flush(); pushInsets() }

            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { recreate(); return true }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(v: View, cb: CustomViewCallback) {
                if (cv != null) { cb.onCustomViewHidden(); return }
                cv = v; cvCb = cb
                root.addView(v, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                web.visibility = View.GONE
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                bars(false)
            }

            override fun onHideCustomView() {
                cv?.let { root.removeView(it) }
                cv = null
                cvCb?.onCustomViewHidden(); cvCb = null
                web.visibility = View.VISIBLE
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                bars(true)
            }

            override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (cv != null) { web.webChromeClient?.onHideCustomView(); return }
                // Halaman J'EQ terbuka? tutup dulu; kalau tidak, mundur seperti biasa.
                web.evaluateJavascript("(window.__jcBack&&window.__jcBack())||false") { r ->
                    if (r == "true") return@evaluateJavascript
                    if (web.canGoBack()) web.goBack() else moveTaskToBack(true)
                }
            }
        })

        ContextCompat.registerReceiver(this, closeRx, IntentFilter(PlaybackService.ACTION_CLOSE), ContextCompat.RECEIVER_NOT_EXPORTED)

        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        ContextCompat.startForegroundService(this, Intent(this, PlaybackService::class.java))

        if (b == null) web.loadUrl(urlFrom(intent))
        else web.restoreState(b)
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        if (i.data != null) web.loadUrl(urlFrom(i))
    }

    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); web.saveState(o) }

    // Sengaja TIDAK memanggil web.onPause() agar audio tetap jalan saat layar mati / app di background.
    override fun onResume() {
        super.onResume()
        web.onResume()
        runCatching { contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volObs) }
        pushVolume()
    }

    // Saat keluar dari app / layar mati, pastikan WebView (JS timer + audio) tetap hidup.
    override fun onPause() {
        super.onPause(); web.onResume(); web.resumeTimers()
        runCatching { contentResolver.unregisterContentObserver(volObs) }
    }

    override fun onStop() {
        super.onStop(); web.onResume(); web.resumeTimers()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(closeRx) }
        stopService(Intent(this, PlaybackService::class.java))
        root.removeAllViews()
        web.destroy()
        super.onDestroy()
    }

    private fun urlFrom(i: Intent?): String {
        val d: Uri? = i?.data
        return if (d != null && (d.host ?: "").let { it.endsWith("youtube.com") || it == "youtu.be" }) d.toString() else "https://m.youtube.com/"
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
    }
}
