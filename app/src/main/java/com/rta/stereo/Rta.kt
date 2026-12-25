package com.rta.stereo

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import com.jefz.tone.PaTone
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
        Store.init(c.applicationContext); PaTone.load(c.applicationContext); Engine.applyFft(); ready = true
        val rx = object : BroadcastReceiver() {          // mode DVC: batas mengikuti volume media
            override fun onReceive(x: Context, i: Intent) { if (PaTone.s.dvc) tone(x) }
        }
        val f = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        if (Build.VERSION.SDK_INT >= 33) c.applicationContext.registerReceiver(rx, f, Context.RECEIVER_EXPORTED)
        else c.applicationContext.registerReceiver(rx, f)
    }
    private fun sp(c: Context) = c.getSharedPreferences("rta_app", Context.MODE_PRIVATE)
    @JvmStatic fun on(c: Context): Boolean = sp(c).getBoolean("on", true)
    @JvmStatic fun setOn(c: Context, v: Boolean) { sp(c).edit().putBoolean("on", v).apply() }
    /** Dipanggil saat aplikasi mulai: EQ langsung terpasang tanpa membuka layar RTA. */
    @JvmStatic fun boot(c: Context) {
        init(c)
        if (on(c) && !Model.running) { Engine.uiVisible = false; Engine.start(null) }
        else if (!Model.running && PaTone.s.enabled && !Eq.alive) Eq.init()
    }
    /** Card Tone berubah. */
    @JvmStatic fun tone(c: Context) {
        init(c); PaTone.load(c.applicationContext)
        if (PaTone.s.enabled && !Eq.alive) Eq.init()
        else if (!PaTone.s.enabled && !Model.running) Eq.release()
        else Eq.request()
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
    /** 96 titik log 20 Hz..20 kHz dari Web Audio -> kurva In RTA. +13 dB = menyamakan skala analyser browser. */
    @JvmStatic fun feed(db: FloatArray) {
        val s = Engine.inAn.spec
        var top = -100f
        for (k in s.indices) {
            val f = k * 24000f / (s.size - 1)
            s[k] = if (f < 20f || f > 20000f) -120f else db[(96 * kotlin.math.ln(f / 20f) / kotlin.math.ln(1000f)).toInt().coerceIn(0, 95)] + 13f
            if (s[k] > top) top = s[k]
        }
        Engine.peak[0] = top; Engine.peak[1] = top
    }
}
