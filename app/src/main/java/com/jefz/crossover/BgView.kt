package com.jefz.crossover

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.animation.LinearInterpolator
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.view.View

/** Latar aplikasi: air kaca beranimasi pelan (tema Glasses Blur Water seperti JefzYT). Snapshot blur dipakai di halaman video. */
class BgView(c: Context) : View(c) {
    private var cur: Bitmap? = null
    private var old: Bitmap? = null
    private var fade = 1f
    private var an: ValueAnimator? = null
    private val p = Paint(Paint.FILTER_BITMAP_FLAG)
    private val tint = PorterDuffColorFilter(0x88000000.toInt(), PorterDuff.Mode.SRC_OVER)
    private val src = Rect()
    private val dst = Rect()

    /** Pengali opasitas gambar blur (dipakai saat halaman video ditarik: blur memudar halus, tidak hancur). */
    var aA = 1f
        set(v) { if (field != v) { field = v; invalidate() } }

    /** true = air beranimasi (halaman biasa). false = diam (halaman video, hemat daya). */
    var waterOn = true
        set(v) { field = v; syncAnim() }

    // x, y, radius, fase, kecepatan, warna (tema Glasses Blur Water JefzYT)
    private val bl = arrayOf(
        floatArrayOf(.15f, .12f, .75f, 0f, 1f), floatArrayOf(.85f, .35f, .70f, .3f, 2f),
        floatArrayOf(.40f, .90f, .80f, .6f, 1f), floatArrayOf(.90f, .85f, .60f, .15f, 2f),
        floatArrayOf(.10f, .60f, .55f, .8f, 1f))
    private val cols = intArrayOf(0x20FFFFFF, 0x30909090, 0x40303030, 0x20C8C8C8, 0x30505050)
    private val wp = Array(5) { Paint(Paint.ANTI_ALIAS_FLAG) }
    private var wt = 0f
    private var wan: ValueAnimator? = null

    private fun syncAnim() {
        if (false) {  // animasi dimatikan: membuat scroll WebView patah di HP lemah
            if (wan == null) wan = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 60000; interpolator = LinearInterpolator(); repeatCount = ValueAnimator.INFINITE
                addUpdateListener { wt = it.animatedValue as Float; invalidate() }
            }
            if (wan?.isStarted != true) wan?.start()
        } else { wan?.cancel(); wan = null }
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); syncAnim() }
    override fun onDetachedFromWindow() { wan?.cancel(); wan = null; super.onDetachedFromWindow() }
    override fun onSizeChanged(nw: Int, nh: Int, ow: Int, oh: Int) {
        val m = Math.max(nw, nh).toFloat()
        gp.shader = android.graphics.LinearGradient(0f, 0f, 0f, nh.toFloat(), intArrayOf(0, 0, 0xFF000000.toInt()), floatArrayOf(0f, .3f, .75f), Shader.TileMode.CLAMP)
        for (i in 0 until 5) wp[i].shader = RadialGradient(0f, 0f, bl[i][2] * m, cols[i], cols[i] and 0x00FFFFFF, Shader.TileMode.CLAMP)
    }

    /** Gambar blur untuk halaman video. null = hitam. */
    fun set(b: Bitmap?) {
        old = cur; cur = b; fade = 0f
        an?.cancel()
        an = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 180
            addUpdateListener { fade = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private var bmpB: Bitmap? = null
    private val gp = Paint().apply { xfermode = android.graphics.PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    fun setB(b: Bitmap?) { bmpB = b; invalidate() }

    private fun drawBmp(c: Canvas, b: Bitmap, alpha: Float) {
        if (width == 0 || height == 0 || alpha <= 0f) return
        val vr = width / height.toFloat(); val br = b.width / b.height.toFloat()
        if (br > vr) { val w = (b.height * vr).toInt(); val l = (b.width - w) / 2; src.set(l, 0, l + w, b.height) }
        else { val h = (b.width / vr).toInt(); val tp = (b.height - h) / 2; src.set(0, tp, b.width, tp + h) }
        dst.set(0, 0, width, height)
        p.colorFilter = tint
        p.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        c.drawBitmap(b, src, dst, p)
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF050507.toInt())
        val w = width.toFloat(); val h = height.toFloat()
        for (i in 0 until 5) {
            val a = 2 * Math.PI * (wt * bl[i][4] + bl[i][3])
            c.save(); c.translate(bl[i][0] * w + (Math.sin(a) * 0.22 * w).toFloat(), bl[i][1] * h + (Math.cos(a) * 0.14 * h).toFloat())
            c.drawCircle(0f, 0f, bl[i][2] * Math.max(w, h), wp[i]); c.restore()
        }
        old?.let { drawBmp(c, it, (1f - fade) * aA) }
        cur?.let { drawBmp(c, it, fade * aA) }
        bmpB?.let { b ->
            val sc = c.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
            drawBmp(c, b, aA)
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), gp)
            c.restoreToCount(sc)
        }
    }
}
