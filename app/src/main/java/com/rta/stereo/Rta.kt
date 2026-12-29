package com.rta.stereo

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/** Jembatan antara CrossOver (Java) dan mesin RTA asli. */
object Rta {
    private var ready = false
    private val seeing = HashSet<String>()
    /** Proses visual (mic Out, spektrum In) hanya hidup selama ada layar RTA yang terlihat. */
    @JvmStatic fun visible(who: String, on: Boolean) {
        if (on) seeing.add(who) else seeing.remove(who)
        Engine.uiVisible = seeing.isNotEmpty()
        if (who == "full") Engine.setFull(on)
        com.jefz.yt.RtaFeed.need(who, on)
    }
    @JvmStatic fun theme(accent: Int, bg: Int) {
        ACC = Color(accent)
        val b = Color(bg); BG = if (b.luminance() > 0.2f) lerp(b, Color.Black, 0.85f) else b   // teks RTA putih: latar selalu gelap
        SURF = lerp(BG, Color.White, 0.07f)
    }
    @JvmStatic fun miniView(a: android.app.Activity): android.view.View = miniRta(a)
    @JvmStatic fun init(c: Context) {
        if (ready) return
        Store.init(c.applicationContext); Engine.applyFft(); ready = true
        val mig = c.applicationContext.getSharedPreferences("jmig", Context.MODE_PRIVATE)
        if (!mig.getBoolean("lim171", false)) {        // v2.1.71: tanpa limiter (masih bisa dinyalakan di RTA)
            Model.antiClip = false; Store.saveNow(); mig.edit().putBoolean("lim171", true).apply()
        }
        if (!mig.getBoolean("bass175", false)) {       // v2.1.75: Enhance dimatikan sekali (dulu +7 dB di 40-80 Hz -> clipping)
            Model.enhOn = false
            if (Model.enhSub == 7f) Model.enhSub = 2f
            if (Model.enhPunch == 4.5f) Model.enhPunch = 3f
            Store.saveNow(); mig.edit().putBoolean("bass175", true).apply()
        }
        if (!mig.getBoolean("full176", false)) {       // v2.1.76: tidak ada frekuensi rendah yang dipotong
            if (Model.enhSubsonic == 25f) Model.enhSubsonic = 0f
            Store.saveNow(); mig.edit().putBoolean("full176", true).apply()
        }
    }
    private fun sp(c: Context) = c.getSharedPreferences("rta_app", Context.MODE_PRIVATE)
    @JvmStatic fun on(c: Context): Boolean = sp(c).getBoolean("on", false)
    @JvmStatic fun setOn(c: Context, v: Boolean) { sp(c).edit().putBoolean("on", v).apply() }
    /** Dipanggil saat aplikasi mulai: EQ langsung terpasang tanpa membuka layar RTA. */
    @JvmStatic fun boot(c: Context) {
        init(c)
        if (on(c) && master(c) && !Model.running) { Engine.uiVisible = false; Engine.start(null) }
    }
    @JvmStatic fun master(c: Context): Boolean = c.getSharedPreferences("jeq", Context.MODE_PRIVATE).getBoolean("master", false)
    @JvmStatic fun masterOn(c: Context) { c.getSharedPreferences("jeq", Context.MODE_PRIVATE).edit().putBoolean("master", true).apply() }
    /** Samakan mesin dengan saklar; bila sudah jalan, pasang ulang efeknya (Android bisa melepasnya diam-diam). */
    @JvmStatic fun sync(c: Context) {
        if (!master(c)) { if (Model.running) Engine.stop() }
        else if (Model.running) Engine.refresh()
        else boot(c)
    }
    @JvmStatic fun power(c: Context, v: Boolean) {
        setOn(c, v)
        if (v) boot(c) else Engine.stop()
    }
    @JvmStatic fun mix(i: Int): Float = when (i) { 0 -> Model.vocalDb; 1 -> Model.subDb; 2 -> Model.pre; 3 -> Model.gain; else -> Model.balance }
    @JvmStatic fun setMix(i: Int, v: Float) {
        when (i) { 0 -> Model.vocalDb = v; 1 -> Model.subDb = v; 2 -> Model.pre = v; 3 -> Model.gain = v; else -> Model.balance = v }
        Eq.request()
    }
    @JvmStatic fun save() { Store.saveNow() }
    @JvmStatic fun presets(): Array<String> = Store.presets.map { it.name }.toTypedArray()
    @JvmStatic fun active(): String = Store.activeName ?: ""
    @JvmStatic fun apply(i: Int) { Store.presets.getOrNull(i)?.let { Store.applyPreset(it); Store.saveNow() } }
    @JvmStatic fun delete(i: Int) { Store.presets.getOrNull(i)?.let { Store.deletePreset(it) } }
    @JvmStatic fun snapshot(name: String): String = Store.snapshot(name)
    @JvmStatic fun applySnapshot(s: String) { Store.applySnapshot(s); Store.saveNow() }
    @JvmStatic fun exportAll(): String = Store.exportJson(Store.presets.toList())
    @JvmStatic fun importText(s: String): Int = Store.importJson(s)
    @JvmStatic fun curve(c: Int, f: Float): Float = curveDb(c, f)
    /** PCM 48 kHz dari sumber video -> kurva In RTA (FFT di luar thread UI). */
    private val feedPool = java.util.concurrent.Executors.newSingleThreadExecutor()
    /** Kanal slider SubBass/Vocal mengikuti crossover. */
    @JvmStatic fun routeBands(sub: Int, mid: Int) { Engine.routeBands(sub, mid) }
    @JvmStatic fun feedPcm(mono: FloatArray, pl: Float, pr: Float) {
        feedPool.execute { try { Engine.feedIn(mono, pl, pr) } catch (_: Throwable) {} }
    }
}
