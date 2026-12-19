package com.jefz.crossover

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View

/** Latar aplikasi: HITAM pekat, statis (tanpa animasi / gambar) supaya tidak berkedip dan scroll tetap ringan. */
class BgView(c: Context) : View(c) {
    var waterOn = false
    fun set(b: Bitmap?) {}
    fun setB(b: Bitmap?) {}
    override fun onDraw(c: Canvas) { c.drawColor(Color.BLACK) }
}
