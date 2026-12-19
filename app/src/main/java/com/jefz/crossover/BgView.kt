package com.jefz.crossover

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.view.View

/**
 * Latar aplikasi: HITAM kalau tidak ada gambar. Kalau halaman punya gambar/thumbnail,
 * gambar itu dipakai sebagai latar yang di-blur (tampil sampai ke bawah status bar & navigation bar).
 * Menggantikan WaterView (gumpalan biru) yang lama.
 */
class BgView(c: Context) : View(c) {
    private var cur: Bitmap? = null
    private var old: Bitmap? = null
    private var fade = 1f
    private var an: ValueAnimator? = null
    private val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dim = Paint().apply { color = 0x73000000 }
    private val top = Paint()
    private val bot = Paint()
    private val src = Rect()
    private val dst = Rect()
    private val d = c.resources.displayMetrics.density

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val th = 120f * d
        top.shader = LinearGradient(0f, 0f, 0f, th, 0xB3000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
        bot.shader = LinearGradient(0f, h - th, 0f, h.toFloat(), 0x00000000, 0xB3000000.toInt(), Shader.TileMode.CLAMP)
    }

    /** Ganti gambar latar (null = kembali hitam) dengan transisi halus. */
    fun set(b: Bitmap?) {
        old = cur; cur = b; fade = 0f
        an?.cancel()
        an = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 450
            addUpdateListener { fade = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun draw(c: Canvas, b: Bitmap, alpha: Float) {
        if (width == 0 || height == 0) return
        // center-crop
        val vr = width / height.toFloat(); val br = b.width / b.height.toFloat()
        if (br > vr) { val w = (b.height * vr).toInt(); val l = (b.width - w) / 2; src.set(l, 0, l + w, b.height) }
        else { val h = (b.width / vr).toInt(); val t = (b.height - h) / 2; src.set(0, t, b.width, t + h) }
        dst.set(0, 0, width, height)
        p.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        c.drawBitmap(b, src, dst, p)
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.BLACK)
        old?.let { draw(c, it, 1f - fade) }
        cur?.let { draw(c, it, fade) }
        if (cur != null || old != null) c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dim)
        c.drawRect(0f, 0f, width.toFloat(), 120f * d, top)
        c.drawRect(0f, height - 120f * d, width.toFloat(), height.toFloat(), bot)
    }
}
