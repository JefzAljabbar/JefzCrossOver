package com.jefz.crossover

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Latar "Glasses Blur Water" (sama dengan JefzYT): gumpalan warna air bergerak pelan, loop 60 detik. */
class WaterView(c: Context) : View(c) {
    // x, y, radius(frac), fase, kecepatan(1/2), indeks warna
    private val b = arrayOf(
        floatArrayOf(.15f, .12f, .75f, 0f, 1f, 0f),
        floatArrayOf(.85f, .35f, .70f, .3f, 2f, 1f),
        floatArrayOf(.40f, .90f, .80f, .6f, 1f, 2f),
        floatArrayOf(.90f, .85f, .60f, .15f, 2f, 3f),
        floatArrayOf(.10f, .60f, .55f, .8f, 1f, 4f)
    )
    private val bg = 0xFF04141F.toInt()
    private val blobs = intArrayOf(
        0x6639B7FF.toInt(), 0x5500E5FF.toInt(), 0x553D5AFE.toInt(), 0x4480DEEA.toInt(), 0x5526C6DA.toInt()
    )
    private val ps = arrayOfNulls<Paint>(b.size)
    private var t = 0f
    private var w = 0f
    private var h = 0f
    private var an: ValueAnimator? = null

    override fun onSizeChanged(nw: Int, nh: Int, ow: Int, oh: Int) {
        w = nw.toFloat(); h = nh.toFloat()
        val m = max(w, h)
        for (i in b.indices) {
            val r = b[i][2] * m
            val col = blobs[b[i][5].toInt()]
            ps[i] = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(0f, 0f, r, col, col and 0x00FFFFFF, Shader.TileMode.CLAMP)
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        an = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 60000
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        an?.cancel(); an = null
        super.onDetachedFromWindow()
    }

    /** Hentikan gerak saat tidak terlihat (layar mati / halaman video) supaya hemat baterai. */
    fun pauseAnim() { an?.pause() }
    fun resumeAnim() { an?.let { if (it.isPaused) it.resume() } }

    override fun onDraw(c: Canvas) {
        c.drawColor(bg)
        val m = max(w, h)
        for (i in b.indices) {
            val p = ps[i] ?: return
            val a = 2.0 * Math.PI * (t * b[i][4] + b[i][3])
            val x = b[i][0] * w + sin(a).toFloat() * 0.22f * w
            val y = b[i][1] * h + cos(a).toFloat() * 0.14f * h
            c.save(); c.translate(x, y)
            c.drawCircle(0f, 0f, b[i][2] * m, p)
            c.restore()
        }
    }
}
