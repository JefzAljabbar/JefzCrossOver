package com.rta.stereo

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.*

/**
 * Reverb (Freeverb: 8 comb + 4 allpass + early reflections) dan Echo (stereo delay + feedback).
 * Input = audio yang ditangkap (AudioPlaybackCapture). Yang diputar hanya sinyal WET (efeknya saja) lewat AudioTrack,
 * sehingga ia dijumlahkan dengan suara asli (dry) yang tetap diputar aplikasi sumber.
 */
object FxDsp {
    private const val SR = 48000
    private const val MASK = 65535
    private const val EC_N = 49152
    var status by mutableStateOf("")
    @Volatile var wetDb = -100f                       // level sinyal efek (wet) yang benar-benar dikirim ke speaker, untuk diagnosa di tab FX

    private class Comb(val n: Int) {
        val buf = FloatArray(n); var i = 0; var st = 0f
        fun run(x: Float, g: Float, d: Float): Float {
            val o = buf[i]; st = o * (1f - d) + st * d; buf[i] = x + st * g
            i++; if (i >= n) i = 0; return o
        }
        fun clear() { java.util.Arrays.fill(buf, 0f); st = 0f; i = 0 }
    }
    private class Allpass(val n: Int) {
        val buf = FloatArray(n); var i = 0
        fun run(x: Float, g: Float): Float { val b = buf[i]; val o = b - x; buf[i] = x + b * g; i++; if (i >= n) i = 0; return o }
        fun clear() { java.util.Arrays.fill(buf, 0f); i = 0 }
    }

    private val sc = SR / 44100f
    private val combL = Array(8) { Comb((intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)[it] * sc).toInt()) }
    private val combR = Array(8) { Comb(((intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)[it] + 23) * sc).toInt()) }
    private val apL = Array(4) { Allpass((intArrayOf(556, 441, 341, 225)[it] * sc).toInt()) }
    private val apR = Array(4) { Allpass(((intArrayOf(556, 441, 341, 225)[it] + 23) * sc).toInt()) }
    private val hist = FloatArray(MASK + 1); private var h = 0
    private val ecL = FloatArray(EC_N); private val ecR = FloatArray(EC_N); private var ecW = 0
    private var rvG = 0f; private var ecG = 0f
    private val chG = FloatArray(2)
    private var hfL = 0f; private var hfR = 0f
    private fun sc(x: Float): Float { val a = abs(x); return if (a < 0.8f) x else sign(x) * (0.8f + 0.2f * tanh((a - 0.8f) / 0.2f)) }   // soft clip: tidak patah saat level reverb tinggi
    private var active = false
    private var track: AudioTrack? = null
    private var out = FloatArray(4096)
    private val gL = FloatArray(8); private val gR = FloatArray(8)
    private val ed = IntArray(6); private val ea = FloatArray(6)

    private fun amp(db: Float) = 10f.pow(db / 20f)

    private fun clearAll() {
        combL.forEach { it.clear() }; combR.forEach { it.clear() }; apL.forEach { it.clear() }; apR.forEach { it.clear() }
        java.util.Arrays.fill(hist, 0f); java.util.Arrays.fill(ecL, 0f); java.util.Arrays.fill(ecR, 0f)
        rvG = 0f; ecG = 0f; chG[0] = 0f; chG[1] = 0f; hfL = 0f; hfR = 0f
    }

    private fun ensureTrack() {
        try {
            if (track == null) {
                val bs = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
                track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(SR).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                    .setBufferSizeInBytes(bs * 4).setTransferMode(AudioTrack.MODE_STREAM)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY).build()
            }
            track?.play()
        } catch (t: Throwable) { status = "Output FX gagal: ${t.message}" }
    }

    fun release() {
        try { track?.stop(); track?.release() } catch (_: Throwable) {}
        track = null; active = false; clearAll(); status = ""
    }

    /** src: stereo interleaved float hasil capture. Dipanggil dari thread capture. */
    fun process(src: FloatArray, frames: Int) {
        val fx0 = Model.toneFx[0]; val fx1 = if (Model.stereo) Model.toneFx[1] else fx0
        val anyCh = fx0 || fx1
        val fxm = Model.power && Model.fxOn          // tombol FX di RTA = master Reverb + Echo saja
        val rvOn = fxm && Model.rvOn && anyCh; val ecOn = fxm && Model.ecOn && anyCh
        val t0 = if (fx0) 1f else 0f; val t1 = if (fx1) 1f else 0f
        if (!rvOn && !ecOn && rvG < 1e-4f && ecG < 1e-4f) {
            wetDb = -100f
            if (active) { active = false; try { track?.pause() } catch (_: Throwable) {}; clearAll(); status = "" }
            return
        }
        if (!active) { active = true; ensureTrack() }
        if (out.size < frames * 2) out = FloatArray(frames * 2)
        // --- parameter reverb
        val decay = (Model.rvDecay / 1000f).coerceAtLeast(0.1f)
        val nC = (2f + 6f * Model.rvDens / 100f).roundToInt().coerceIn(2, 8)          // Density: jumlah comb aktif
        var gSum = 0f
        for (k in 0 until 8) {
            gL[k] = 10f.pow(-3f * combL[k].n / (SR * decay)).coerceAtMost(0.995f)
            gR[k] = 10f.pow(-3f * combR[k].n / (SR * decay)).coerceAtMost(0.995f)
            if (k < nC) gSum += gL[k]
        }
        val gm = gSum / nC
        val lateScale = sqrt((1f - gm * gm) / nC)
        val apG = 0.1f + 0.55f * Model.rvDiff / 100f                                  // Diffusion: umpan balik all-pass
        val master = amp(Model.rvMaster); val hfG = amp(Model.rvHF.coerceAtMost(0f)); val hfA = 0.48f
        val lvl = amp(Model.rvLevel); val earlyBase = amp(Model.rvRoom)
        val preMs = Model.rvRef
        for (k in 0 until 6) { ed[k] = ((preMs + 7f * k) * SR / 1000f).toInt().coerceIn(1, MASK); ea[k] = earlyBase * 0.7f.pow(k) }
        val lateD = ((preMs + 15f + Model.rvRevDelay) * SR / 1000f).toInt().coerceIn(1, MASK)
        val damp = ((1.1f - Model.rvHFDamp) * 0.85f).coerceIn(0f, 0.85f)          // HF damping: <1 = frekuensi tinggi cepat habis
        // --- parameter echo
        val ecD = (Model.ecDelay * SR / 1000f).toInt().coerceIn(1, EC_N - 1)
        val fb = Model.ecFb; val mix = Model.ecMix
        val rvT = if (rvOn) 1f else 0f; val ecT = if (ecOn) 1f else 0f
        var pk = 0f
        for (i in 0 until frames) {
            val l = src[2 * i]; val r = src[2 * i + 1]; val m = (l + r) * 0.5f
            hist[h] = m
            var wl = 0f; var wr = 0f
            if (rvG > 1e-4f || rvOn) {
                rvG += (rvT - rvG) * 0.002f
                var el = 0f; var er = 0f
                for (k in 0 until 6) { val v = hist[(h - ed[k]) and MASK] * ea[k]; if ((k and 1) == 0) el += v else er += v }
                val li = hist[(h - lateD) and MASK] * lateScale
                var sl = 0f; var sr = 0f
                for (k in 0 until nC) { sl += combL[k].run(li, gL[k], damp); sr += combR[k].run(li, gR[k], damp) }
                for (k in 0 until 4) { sl = apL[k].run(sl, apG); sr = apR[k].run(sr, apG) }
                val rl = (el + sl * lvl) * master * rvG; val rr = (er + sr * lvl) * master * rvG
                hfL += (rl - hfL) * hfA; hfR += (rr - hfR) * hfA                       // HF level: shelf peredam frekuensi tinggi pada wet
                wl = hfL + hfG * (rl - hfL); wr = hfR + hfG * (rr - hfR)
            }
            if (ecG > 1e-4f || ecOn) {
                ecG += (ecT - ecG) * 0.002f
                var rp = ecW - ecD; if (rp < 0) rp += EC_N
                val dl = ecL[rp]; val dr = ecR[rp]
                ecL[ecW] = l + fb * dl; ecR[ecW] = r + fb * dr
                wl += dl * mix * ecG; wr += dr * mix * ecG
            }
            chG[0] += (t0 - chG[0]) * 0.002f; chG[1] += (t1 - chG[1]) * 0.002f
            wl *= chG[0]; wr *= chG[1]
            ecW++; if (ecW >= EC_N) ecW = 0
            h = (h + 1) and MASK
            out[2 * i] = sc(wl); out[2 * i + 1] = sc(wr)
            pk = max(pk, max(abs(wl), abs(wr)))
        }
        wetDb = max(20f * log10(pk + 1e-6f), wetDb - 3f).coerceAtLeast(-100f)
        try { track?.write(out, 0, frames * 2, AudioTrack.WRITE_BLOCKING) } catch (_: Throwable) {}
        status = "FX aktif"
    }
}
