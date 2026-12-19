package com.jefz.crossover

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.view.View

/**
 * Latar aplikasi v1.5: HITAM PEKAT & statis (tanpa animasi air / tanpa ambient yang berganti-ganti,
 * jadi tidak lagi berkedip dan tidak membebani scroll).
 * Satu-satunya gambar: snapshot halaman di belakang pemutar yang di-blur (set/aA), dipakai di halaman video.
 */
class BgView(c: Context) : View(c) {
    private var cur: Bitmap? = null
    private var old: Bitmap? = null
    private var fade = 1f
    private var an: ValueAnimator? = null
    private val p = Paint(Paint.FILTER_BITMAP_FLAG)
    private val tint = PorterDuffColorFilter(0x99000000.toInt(), PorterDuff.Mode.SRC_OVER)
    private val src = Rect()
    private val dst = Rect()

    /** Pengali opasitas gambar blur (dipakai saat halaman video ditarik: blur memudar halus, tidak hancur). */
    var aA = 1f
        set(v) { if (field != v) { field = v; invalidate() } }

    /** Dipertahankan agar kode lama tetap kompatibel (animasi air sudah dihapus). */
    var waterOn = true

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

    fun setB(b: Bitmap?) { /* ambient dihapus */ }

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
        c.drawColor(0xFF000000.toInt())
        old?.let { drawBmp(c, it, (1f - fade) * aA) }
        cur?.let { drawBmp(c, it, fade * aA) }
    }
}
