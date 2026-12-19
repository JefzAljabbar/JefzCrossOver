package com.jefz.crossover

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import android.view.animation.LinearInterpolator

/**
 * Latar aplikasi, sama dengan JefzYT: dasar gelap + gumpalan "air" beranimasi pelan (WaterView),
 * lalu thumbnail yang di-blur di atasnya (layer A penuh, layer B setengah transparan = "ambient" beranda).
 * Tampil sampai ke belakang status bar & navigation bar.
 */
class BgView(c: Context) : View(c) {
    private class Layer { var cur: Bitmap? = null; var old: Bitmap? = null; var fade = 1f; var an: ValueAnimator? = null }

    private val la = Layer()
    private val lb = Layer()
    private val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val tint = PorterDuffColorFilter(0x880A0A0A.toInt(), PorterDuff.Mode.SRC_OVER)
    private val src = Rect()
    private val dst = Rect()

    // ---- air (WaterView JefzYT, tema Gelap) ----
    // x, y, radius(frac), fase, kecepatan(1/2), indeks warna
    private val blobs = arrayOf(
        floatArrayOf(.15f, .12f, .75f, 0f, 1f, 0f),
        floatArrayOf(.85f, .35f, .70f, .3f, 2f, 1f),
        floatArrayOf(.40f, .90f, .80f, .6f, 1f, 2f),
        floatArrayOf(.90f, .85f, .60f, .15f, 2f, 3f),
        floatArrayOf(.10f, .60f, .55f, .8f, 1f, 4f)
    )
    private val cols = intArrayOf(0x30FFFFFF, 0x55909090, 0x66303030, 0x38C8C8C8, 0x55505050)
    private val baseColor = 0xFF0F0F0F.toInt()
    private val wp = arrayOfNulls<Paint>(5)
    private var t = 0f
    private var an: ValueAnimator? = null
    private var lastDraw = 0L
    private var attached = false

    /** false = animasi air dihentikan (hemat baterai, mis. saat pemutar layar penuh menutupi latar). */
    var waterOn = true
        set(v) { field = v; syncAnim(); invalidate() }

    override fun onSizeChanged(nw: Int, nh: Int, ow: Int, oh: Int) {
        val m = Math.max(nw, nh).toFloat()
        for (i in blobs.indices) {
            val r = blobs[i][2] * m
            val col = cols[blobs[i][5].toInt()]
            wp[i] = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(0f, 0f, r, col, col and 0x00FFFFFF, Shader.TileMode.CLAMP)
            }
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); attached = true; syncAnim() }
    override fun onDetachedFromWindow() { attached = false; syncAnim(); super.onDetachedFromWindow() }

    private fun syncAnim() {
        if (attached && waterOn) {
            if (an == null) {
                an = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 60000; interpolator = LinearInterpolator(); repeatCount = ValueAnimator.INFINITE
                    addUpdateListener {
                        t = it.animatedValue as Float
                        val now = SystemClock.uptimeMillis()
                        if (now - lastDraw >= 32) { lastDraw = now; invalidate() }   // ~30 fps cukup untuk gerakan sepelan ini
                    }
                    start()
                }
            }
        } else { an?.cancel(); an = null }
    }

    private fun swap(l: Layer, b: Bitmap?) {
        l.old = l.cur; l.cur = b; l.fade = 0f
        l.an?.cancel()
        l.an = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 500
            addUpdateListener { l.fade = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    /** Layer A (penuh). null = hanya air. */
    fun set(b: Bitmap?) = swap(la, b)

    /** Layer B (setengah transparan, dipakai ambient beranda). null = kosong. */
    fun setB(b: Bitmap?) = swap(lb, b)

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

    private fun drawLayer(c: Canvas, l: Layer, k: Float) {
        l.old?.let { drawBmp(c, it, (1f - l.fade) * k) }
        l.cur?.let { drawBmp(c, it, l.fade * k) }
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(baseColor)
        val w = width.toFloat(); val h = height.toFloat(); val m = Math.max(w, h)
        for (i in blobs.indices) {
            val pt = wp[i] ?: continue
            val a = 2.0 * Math.PI * (t * blobs[i][4] + blobs[i][3])
            val x = blobs[i][0] * w + Math.sin(a).toFloat() * 0.22f * w
            val y = blobs[i][1] * h + Math.cos(a).toFloat() * 0.14f * h
            c.save(); c.translate(x, y)
            c.drawCircle(0f, 0f, blobs[i][2] * m, pt)
            c.restore()
        }
        drawLayer(c, la, 1f)
        drawLayer(c, lb, 0.5f)
    }
}
