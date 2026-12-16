package com.jefz.crossover

import kotlin.math.*

/** Crossover + EQ jadi SATU filter FIR linear-phase per channel (0 = Mid+High, 1 = Sub+Bass).
 *  Frekuensi di luar jatah channel dibuat nol SEBELUM filter dibentuk, jadi EQ tidak bisa membukanya lagi (~-90 dB atau lebih). */
object Fir {
    private const val N = 16384
    private const val HALF = 4095                  // 8191 tap, delay ~85 ms, transisi ~+-20 Hz
    const val B = 1024
    private const val M = 2 * B
    private const val P = 8
    class Filt(val re: Array<FloatArray>, val im: Array<FloatArray>)
    private val cosN = FloatArray(N / 2) { cos(2.0 * PI * it / N).toFloat() }
    private val sinN = FloatArray(N / 2) { sin(2.0 * PI * it / N).toFloat() }
    private val cosM = FloatArray(M / 2) { cos(2.0 * PI * it / M).toFloat() }
    private val sinM = FloatArray(M / 2) { sin(2.0 * PI * it / M).toFloat() }
    private fun i0(x: Double): Double { var s = 1.0; var t = 1.0; for (k in 1..30) { t *= (x / (2 * k)) * (x / (2 * k)); s += t }; return s }
    private val win = FloatArray(HALF + 1) { (i0(10.0 * sqrt(1.0 - (it.toDouble() / (HALF + 1)).pow(2))) / i0(10.0)).toFloat() }
    @Volatile var filt: Array<Filt>? = null

    private fun gain(c: Int, f: Float): Float {
        if (!xoPass(c, f)) return 0f
        if (!Model.power) return 1f
        val a = toneAlpha(c, f)
        if (a <= 0f) return 0f
        return a * 10f.pow((curveDb(c, f) + enhDb(c, f)).coerceIn(-80f, 40f) / 20f)
    }

    private fun make(c: Int): Filt {
        val re = FloatArray(N); val im = FloatArray(N)
        for (k in 0..N / 2) { val g = gain(c, k * 48000f / N); re[k] = g; if (k in 1 until N / 2) re[N - k] = g }
        Fft.run(re, im, cosN, sinN)
        val h = FloatArray(P * B)
        for (n in -HALF..HALF) h[n + HALF] = re[(n + N) % N] / N * win[abs(n)]
        val hr = Array(P) { FloatArray(M) }; val hi = Array(P) { FloatArray(M) }
        for (p in 0 until P) { h.copyInto(hr[p], 0, p * B, (p + 1) * B); Fft.run(hr[p], hi[p], cosM, sinM) }
        return Filt(hr, hi)
    }

    @Synchronized fun design() { filt = arrayOf(make(0), make(1)) }

    // --- jalur realtime ---
    private val xr = Array(P) { FloatArray(M) }; private val xi = Array(P) { FloatArray(M) }
    private val last = FloatArray(B)
    private var head = 0
    private var cur: Array<Filt>? = null
    private val yr = FloatArray(M); private val yi = FloatArray(M)
    private val tmp = FloatArray(B)

    fun reset() { for (p in 0 until P) { xr[p].fill(0f); xi[p].fill(0f) }; last.fill(0f); head = 0; cur = null }

    private fun conv(f: Filt, out: FloatArray) {
        yr.fill(0f); yi.fill(0f)
        for (p in 0 until P) {
            val s = (head - p + P) % P
            val ar = xr[s]; val ai = xi[s]; val br = f.re[p]; val bi = f.im[p]
            for (k in 0 until M) { yr[k] += ar[k] * br[k] - ai[k] * bi[k]; yi[k] += ar[k] * bi[k] + ai[k] * br[k] }
        }
        for (k in 0 until M) yi[k] = -yi[k]
        Fft.run(yr, yi, cosM, sinM)
        for (k in 0 until B) out[k] = yr[B + k] / M
    }

    /** input B sampel mono -> out0 (Mid+High), out1 (Sub+Bass) */
    fun block(input: FloatArray, out0: FloatArray, out1: FloatArray) {
        head = (head + 1) % P
        last.copyInto(xr[head], 0); input.copyInto(xr[head], B); input.copyInto(last); xi[head].fill(0f)
        Fft.run(xr[head], xi[head], cosM, sinM)
        val f = filt ?: run { out0.fill(0f); out1.fill(0f); return }
        val old = cur ?: f
        val outs = arrayOf(out0, out1)
        for (c in 0..1) {
            conv(f[c], outs[c])
            if (old !== f) {                       // pergantian setelan: crossfade supaya tidak klik
                conv(old[c], tmp)
                for (k in 0 until B) { val w = k.toFloat() / B; outs[c][k] = outs[c][k] * w + tmp[k] * (1f - w) }
            }
        }
        cur = f
    }
}
