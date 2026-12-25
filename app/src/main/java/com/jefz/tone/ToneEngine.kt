package com.jefz.tone

import kotlin.math.*

data class ToneSettings(
    var enabled: Boolean = true,
    var bass: Float = 0f,          // knob 0..1 (hanya boost)
    var treble: Float = 0f,        // knob 0..1 (hanya boost)
    var bassHz: Int = 90,          // 20..250
    var bassQ: Float = 0.8f,       // 0.1..2.0
    var trebleHz: Int = 10000,     // 5000..15000
    var trebleQ: Float = 0.6f,     // 0.1..2.0
    var preampDb: Float = 0f,      // -12..12
    var dvc: Boolean = false,      // samakan dengan DVC di Poweramp
    var volumeDb: Float = 0f,      // <=0, hanya dipakai saat dvc=true
    var smoothGain: Boolean = true, // "Smooth Equalizer/Tone Gains"
    var headroom: Boolean = true    // gain -6 dB saat tanpa DVC
)

object ToneEngine {
    const val BANDS = 300
    const val BASS_MAX_DB = 22.5f
    const val TREBLE_MAX_DB = 15f
    const val NO_DVC_GAIN_DB = -6f

    /** 300 frekuensi cutoff DynamicsProcessing. */
    fun bandFreqs(): FloatArray {
        val out = FloatArray(BANDS)
        var f = 10f
        var i = 0
        while (i < 100) { out[i++] = f; f += 10f }      // 10..1000, lalu f = 1010
        val div = 200f / ((1f - 12000f / 16000f) + 4f)
        var lo = 1000
        var hi = 2000
        var last = false
        var step: Float
        while (true) {
            step = (hi - lo) / div
            while (f < hi && i < BANDS) { f += step; out[i++] = f }
            if (last || i >= BANDS) break
            if (hi * 2 >= 20000) last = true
            lo = hi
            hi *= 2
        }
        if (20000f - out[BANDS - 1] > step / 2f) out[BANDS - 1] = 20000f - step / 2f
        return out
    }

    /** Biquad b0,b1,b2,a1,a2 (a0 = 1). Low-pass untuk bass, high-pass untuk treble. */
    fun coefs(highPass: Boolean, hz: Int, q: Float, sr: Int): DoubleArray {
        val fc = if (hz < sr / 2) max(hz, 0) else sr / 2 - 1
        val w = fc * (2.0 * PI) / sr
        val c = cos(w)
        val alpha = sin(w) / (2.0 * q.toDouble())
        val inv = 1.0 / (alpha + 1.0)
        val b0 = if (highPass) (c + 1.0) * 0.5 else (1.0 - c) * 0.5
        val b1 = if (highPass) -(c + 1.0) else 1.0 - c
        return doubleArrayOf(b0 * inv, b1 * inv, b0 * inv, c * -2.0 * inv, (1.0 - alpha) * inv)
    }

    fun magnitude(freq: Double, sr: Int, k: DoubleArray): Double {
        val s = sin(freq * (2.0 * PI) / (2.0 * sr))
        val p = s * s
        val (b0, b1, b2, a1, a2) = k
        val n = b0 + b1 + b2
        val d = a1 + 1.0 + a2
        val num = b0 * 16.0 * b2 * p * p + (n * n - (b1 * b2 + b0 * 4.0 * b2 + b0 * b1) * 4.0 * p)
        val den = a2 * 16.0 * p * p + (d * d - (a1 * a2 + (a2 * 4.0 + a1)) * 4.0 * p)
        return sqrt(max(num / den, 0.0))
    }

    private fun band(knob: Float, maxDb: Float, mag: Double): Double {
        val gain = knob.coerceIn(0f, 1f) * maxDb
        val gate = max(abs(gain) / 20f, 0.2f)
        val v = gain * mag                      // dB diskalakan respons filter
        return if (v < -gate || v > gate) v else 0.0
    }

    /** dB tone saja di satu titik frekuensi. */
    fun toneDb(s: ToneSettings, sr: Int, freq: Float, lp: DoubleArray, hp: DoubleArray): Double {
        if (!s.enabled) return 0.0
        val f = min(sr / 2f, freq).toDouble()
        return band(s.treble, TREBLE_MAX_DB, magnitude(f, sr, hp)) +
            band(s.bass, BASS_MAX_DB, magnitude(f, sr, lp))
    }

    /** Batas boost saat smoothGain aktif. */
    fun boostCapDb(s: ToneSettings): Float =
        if (s.dvc) -min(s.preampDb + s.volumeDb, 0f) + 3f
        else max(-(s.preampDb + NO_DVC_GAIN_DB), 0f) + 6f

    fun inputGainDb(s: ToneSettings): Float =
        s.preampDb + headroomDb(s)

    fun headroomDb(s: ToneSettings): Float = if (s.dvc || !s.headroom) 0f else NO_DVC_GAIN_DB

    /** Kurva akhir per band. eqDb = kurva EQ lain (dijumlah dengan tone). */
    fun curve(
        s: ToneSettings, sr: Int, freqs: FloatArray, ceilingDb: Float = 32f,
        eqDb: ((Float) -> Double)? = null
    ): FloatArray {
        val lp = coefs(false, s.bassHz, s.bassQ, sr)
        val hp = coefs(true, s.trebleHz, s.trebleQ, sr)
        val cap = boostCapDb(s)
        return FloatArray(freqs.size) { i ->
            val total = (eqDb?.invoke(freqs[i]) ?: 0.0) + toneDb(s, sr, freqs[i], lp, hp)
            val v = total.toFloat().coerceIn(-24f, ceilingDb)
            if (s.smoothGain && v > 0f) min(v, cap) else v
        }
    }
}
