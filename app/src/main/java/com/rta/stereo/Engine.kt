package com.rta.stereo

import android.annotation.SuppressLint
import android.media.*
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.projection.MediaProjection
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.Executors
import kotlin.math.*

object Fft {
    fun run(re: FloatArray, im: FloatArray, cosT: FloatArray, sinT: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { val a = re[i]; re[i] = re[j]; re[j] = a; val b = im[i]; im[i] = im[j]; im[j] = b }
        }
        var len = 2
        while (len <= n) {
            val half = len / 2; val step = n / len
            var i = 0
            while (i < n) {
                for (k in 0 until half) {
                    val wr = cosT[k * step]; val wi = -sinT[k * step]
                    val ur = re[i + k]; val ui = im[i + k]
                    val xr = re[i + k + half] * wr - im[i + k + half] * wi
                    val xi = re[i + k + half] * wi + im[i + k + half] * wr
                    re[i + k] = ur + xr; im[i + k] = ui + xi
                    re[i + k + half] = ur - xr; im[i + k + half] = ui - xi
                }
                i += len
            }
            len = len shl 1
        }
    }
}

/** Analyzer satu kanal: ring buffer -> window -> FFT -> dBFS (smoothed) + peak hold. Ukuran & window bisa diganti. */
class Analyzer(n0: Int = 8192) {
    var n = n0; private set
    private var buf = FloatArray(n); private var pos = 0; private var since = 0
    private var hop = 2048; private var hopRatio = 2f          // FFT dihitung tiap `hop` sampel (hemat CPU/baterai)
    private var re = FloatArray(n); private var im = FloatArray(n)
    private var win = FloatArray(n); private var cosT = FloatArray(n / 2); private var sinT = FloatArray(n / 2)
    private var norm = n / 4f
    @Volatile var spec = FloatArray(n / 2 + 1) { -120f }
    @Volatile var hold = FloatArray(n / 2 + 1) { -120f }

    init { configure(n0, 0) }

    @Synchronized fun configure(size: Int, window: Int) {
        n = size; buf = FloatArray(n); re = FloatArray(n); im = FloatArray(n)
        cosT = FloatArray(n / 2) { cos(2.0 * PI * it / n).toFloat() }
        sinT = FloatArray(n / 2) { sin(2.0 * PI * it / n).toFloat() }
        win = FloatArray(n) { i ->
            val x = 2.0 * PI * i / n
            (when (window) {
                0 -> 0.5 - 0.5 * cos(x)
                1 -> 0.54 - 0.46 * cos(x)
                2 -> 0.35875 - 0.48829 * cos(x) + 0.14128 * cos(2 * x) - 0.01168 * cos(3 * x)
                3 -> 0.21557895 - 0.41663158 * cos(x) + 0.277263158 * cos(2 * x) - 0.083578947 * cos(3 * x) + 0.006947368 * cos(4 * x)
                else -> 1.0
            }).toFloat()
        }
        norm = win.sum() / 2f
        spec = FloatArray(n / 2 + 1) { -120f }; hold = FloatArray(n / 2 + 1) { -120f }
        pos = 0; since = 0
        hop = min(2048, n / 2); hopRatio = hop / 1024f
    }

    @Synchronized fun push(src: FloatArray, off: Int, frames: Int, stride: Int) {
        for (k in 0 until frames) {
            buf[pos] = src[off + k * stride]; pos = (pos + 1) % n
            if (++since >= hop) { since = 0; compute() }
        }
    }
    private fun compute() {
        for (i in 0 until n) { re[i] = buf[(pos + i) % n] * win[i]; im[i] = 0f }
        Fft.run(re, im, cosT, sinT)
        val atk = 1f - (1f - Model.fftAtk).pow(hopRatio); val rel = 1f - (1f - Model.fftRel).pow(hopRatio)   // setara dengan hop 1024
        val hd = Model.holdDecay * hop / 48000f
        val sp = spec; val hl = hold
        for (k in 0..n / 2) {
            val m = sqrt(re[k] * re[k] + im[k] * im[k]) / norm
            val db = 20f * log10(m + 1e-9f)
            val o = sp[k]
            sp[k] = if (db > o) o + (db - o) * atk else o + (db - o) * rel
            hl[k] = if (sp[k] > hl[k]) sp[k] else hl[k] - hd
        }
    }
}

object Engine {
    const val SR = 48000
    val inAn = Analyzer()                         // In = MONO (L+R)
    val outAn = Array(2) { Analyzer() }
    val refAn = Array(2) { Analyzer() }
    val peak = FloatArray(2) { -100f }
    val outPeak = FloatArray(2) { -100f }          // peak level OUT (mic) untuk meter Master
    @Volatile var uiVisible = false  // RTA penuh ATAU mini tampil (hanya untuk gambar/umpan)
    @Volatile var fullVisible = false // RTA penuh tampil: hanya saat ini mic, meter, dan generator boleh hidup
    @Volatile private var micGen = 0
    fun setFull(on: Boolean) {
        if (fullVisible == on) return
        fullVisible = on
        if (on) { if (run) { ensureMic(); startBands(); Eq.request() } }
        else {
            micGen++; micAlive = false; bandGen++; Gen.stop(); Model.genMode = 0
            for (x in outAn) x.configure(Model.fftSize, Model.fftWin)      // kurva Out (mic) dikosongkan, tidak membeku
            outPeak.fill(-100f); outHold.fill(-100f)
        }
    }
    @Volatile var domV = -1      // channel dominan untuk Vocal (-1 = keduanya)
    @Volatile var domS = -1      // channel dominan untuk SubBass
    const val VOC_HI = 20000f        // Vocal = Mid-High (250 Hz .. 20 kHz)
    @Volatile var vocLvl = -100f
    @Volatile var subLvl = -100f
    @Volatile var vocHold = -100f                  // penanda peak-hold meter (turun pelan sebesar Model.holdDecay, sama seperti kurva)
    @Volatile var subHold = -100f
    val outHold = FloatArray(2) { -100f }
    private var meterT = 0L

    /** Haluskan level meter dengan attack/release SAMA seperti kurva (Model.fftAtk/fftRel), berbasis waktu: `dt` detik. */
    /** Kurva In tanpa rekam layar: pipeline sama dengan startIn() (FFT, jendela, attack/release, peak hold). */
    fun feedIn(mono: FloatArray, pl: Float, pr: Float) {
        if (!Model.power) { peak[0] = -100f; peak[1] = -100f; return }
        inAn.push(mono, 0, mono.size, 1)
        val dt = mono.size / SR.toFloat()
        peak[0] = follow(peak[0], 20f * log10(pl + 1e-6f), dt).coerceAtLeast(-100f)
        peak[1] = follow(peak[1], 20f * log10(pr + 1e-6f), dt).coerceAtLeast(-100f)
    }
    private fun follow(cur: Float, tgt: Float, dt: Float): Float {
        val k = dt * 48000f / 1024f                  // setara hop 1024 seperti Analyzer
        val a = 1f - (1f - Model.fftAtk).pow(k); val r = 1f - (1f - Model.fftRel).pow(k)
        return cur + (tgt - cur) * (if (tgt > cur) a else r)
    }

    /** puncak level pada rentang [lo,hi] hanya di frekuensi yang band Tone-nya aktif. withGain=true -> level HASIL (setelah EQ/tone/slider/pre/gain). */
    private fun tonePeak(spec: FloatArray, lo: Float, hi: Float, c: Int, withGain: Boolean): Float {
        val binHz = SR / (2f * (spec.size - 1))
        val par = if (Model.stereo) c else 0
        val i0 = (lo / binHz).toInt().coerceIn(1, spec.size - 1); val i1 = (hi / binHz).toInt().coerceIn(i0, spec.size - 1)
        val og = if (withGain) outGain(c) else 0f
        var m = -200f
        for (i in i0..i1) {
            val f = i * binHz
            if (toneAlpha(par, f) > 0.5f) {
                val v = spec[i] + (if (withGain) curveDb(c, f) + og else 0f)
                if (v > m) m = v
            }
        }
        return m
    }
    /**
     * Penentu kanal dominan yang STABIL (anti kedap-kedip): level dihaluskan (EMA ~0.4 dtk), ada zona mati (hysteresis),
     * dan perpindahan hanya terjadi bila selisih bertahan `dwellMs` serta sudah `holdMs` sejak perpindahan terakhir.
     * state: 0 = L, 1 = R, -1 = keduanya.
     */
    private class Dom(val enter: Float, val dwellMs: Long, val holdMs: Long) {
        var state = -1; private var cand = -1; private var candSince = 0L; private var lastSwitch = 0L
        private var a = Float.NaN; private var b = Float.NaN
        fun reset() { state = -1; cand = -1; candSince = 0L; lastSwitch = 0L; a = Float.NaN; b = Float.NaN }
        fun update(la: Float, lb: Float, now: Long, dtMs: Float): Int {
            if (la < -80f && lb < -80f) { cand = state; return state }          // senyap / band dilarang: pertahankan
            val x = la.coerceAtLeast(-120f); val y = lb.coerceAtLeast(-120f)
            if (a.isNaN() || b.isNaN()) { a = x; b = y }
            else { val k = 1f - exp(-dtMs / 400f); a += (x - a) * k; b += (y - b) * k }
            val d = a - b
            val want = when {
                d > enter -> 0
                d < -enter -> 1
                abs(d) < enter * 0.35f -> -1
                else -> state                                                    // zona mati: jangan berubah
            }
            if (want == state) { cand = state; return state }
            if (want != cand) { cand = want; candSince = now }
            if (now - candSince >= dwellMs && now - lastSwitch >= holdMs) { state = want; lastSwitch = now }
            return state
        }
    }
    private val domVc = Dom(5f, 800L, 2000L)      // Vocal: paling ketat (tidak mudah pindah kanal)
    private val domSc = Dom(4f, 500L, 1200L)
    private var lastBand = 0L
    @Volatile private var run = false
    @Volatile private var inGen = 0
    private var proj: MediaProjection? = null
    val hasCapture get() = proj != null
    /** gain Vocal / SubBass yang SEDANG diterapkan ke kanal c (dikeluarkan dari level Out agar tidak terjadi umpan balik) */
    private fun appliedV(c: Int) = if (!Model.stereo || domV == -1 || domV == c) Model.vocalDb else 0f
    private fun appliedS(c: Int) = if (!Model.stereo || domS == -1 || domS == c) Model.subDb else 0f

    /**
     * Vocal = band Tone Mid sampai High (250 Hz ke atas), SubBass = band Tone Sub+Bass (10-250 Hz); frekuensi yang dipakai tetap
     * (hanya band Tone yang aktif). Penentuan kanal dominan memakai sumber OUT (mic); meter memakai level hasil dari In.
     * Dipanggil ~10x/detik dari thread khusus (bukan UI), jadi tetap berjalan saat aplikasi di latar belakang.
     */
    fun updateBands() {
        val now = System.nanoTime() / 1_000_000L
        val dt = (now - lastBand).coerceIn(1L, 500L).toFloat(); lastBand = now
        val vl = tonePeak(outAn[0].spec, 250f, VOC_HI, 0, false) - appliedV(0)
        val vr = tonePeak(outAn[1].spec, 250f, VOC_HI, 1, false) - appliedV(1)
        val sl = tonePeak(outAn[0].spec, 10f, 250f, 0, false) - appliedS(0)
        val sr = tonePeak(outAn[1].spec, 10f, 250f, 1, false) - appliedS(1)
        val nv = domVc.update(vl, vr, now, dt); val ns = domSc.update(sl, sr, now, dt)
        if (nv != domV || ns != domS) { domV = nv; domS = ns; Eq.request() }
    }
    /** meter Vocal/SubBass dari OUT: spektrum sudah dihaluskan Analyzer (attack/release sama dengan kurva), jadi dipakai langsung tanpa filter tambahan. */
    private fun updateMeters() {
        val now = System.nanoTime(); val dt = if (meterT == 0L) 0.033f else ((now - meterT) / 1e9f).coerceIn(0.005f, 0.2f); meterT = now
        val v = max(tonePeak(outAn[0].spec, 250f, VOC_HI, 0, false), tonePeak(outAn[1].spec, 250f, VOC_HI, 1, false)).coerceAtLeast(-100f)
        val s = max(tonePeak(outAn[0].spec, 10f, 250f, 0, false), tonePeak(outAn[1].spec, 10f, 250f, 1, false)).coerceAtLeast(-100f)
        vocLvl = v; subLvl = s
        val hd = Model.holdDecay * dt
        vocHold = max(v, vocHold - hd).coerceAtLeast(-100f)
        subHold = max(s, subHold - hd).coerceAtLeast(-100f)
    }
    @Volatile private var bandGen = 0
    private fun startBands() {
        val g = ++bandGen
        if (!fullVisible) return
        domVc.reset(); domSc.reset(); domV = -1; domS = -1; lastBand = 0L
        Thread {
            var n = 0
            while (run && g == bandGen) {
                try { if (Model.power) { if (n++ % 3 == 0) updateBands(); updateMeters() } else { vocLvl = -100f; subLvl = -100f; vocHold = -100f; subHold = -100f } } catch (_: Throwable) {}
                try { Thread.sleep(50L) } catch (_: Throwable) {}
            }
        }.start()
    }

    fun start(p: MediaProjection?) {
        stop(); run = true; proj = p
        Model.running = true
        Eq.init(); Fx.apply()
        restartIn(); startOut(); startBands()
    }

    fun stop() {
        run = false; inGen++; bandGen++
        Gen.stop()
        try { proj?.stop() } catch (_: Throwable) {}
        proj = null
        Eq.release(); Fx.release()
        Model.running = false
    }

    fun applyFft() { inAn.configure(Model.fftSize, Model.fftWin); for (a in outAn) a.configure(Model.fftSize, Model.fftWin); for (a in refAn) a.configure(Model.fftSize, Model.fftWin) }

    @Volatile private var micAlive = false
    fun ensureMic() { if (run && fullVisible && !micAlive) startOut() }

    fun restartIn() { inGen++; if (run) startIn() }

    @SuppressLint("MissingPermission")
    private fun startIn() {
        val p = proj ?: return
        val gen = inGen
        Thread {
            var rec: AudioRecord? = null
            try {
                val b = AudioPlaybackCaptureConfiguration.Builder(p)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                if (Model.selUid >= 0) b.addMatchingUid(Model.selUid) else b.excludeUid(android.os.Process.myUid())   // jangan tangkap suara efek sendiri
                val fmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(SR).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()
                val bs = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_FLOAT) * 4
                rec = AudioRecord.Builder().setAudioFormat(fmt).setBufferSizeInBytes(bs)
                    .setAudioPlaybackCaptureConfig(b.build()).build()
                rec.startRecording()
                val buf = FloatArray(2048); val mono = FloatArray(1024)
                while (run && gen == inGen) {
                    val n = rec.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
                    if (n <= 0) continue
                    val fr = n / 2
                    if (!Model.power) { FxDsp.process(buf, fr); peak[0] = -100f; peak[1] = -100f; continue }      // Power OFF: tidak ada pemrosesan sama sekali
                    for (k in 0 until fr) mono[k] = (buf[2 * k] + buf[2 * k + 1]) * 0.5f     // kurva In = mono
                    inAn.push(mono, 0, fr, 1)
                    FxDsp.process(buf, fr)
                    for (c in 0..1) {
                        var m = 0f
                        for (k in 0 until fr) m = max(m, abs(buf[k * 2 + c]))
                        peak[c] = follow(peak[c], 20f * log10(m + 1e-6f), fr / 48000f).coerceAtLeast(-100f)
                    }
                }
            } catch (_: Throwable) {
            } finally { try { rec?.stop(); rec?.release() } catch (_: Throwable) {} }
        }.start()
    }

    @SuppressLint("MissingPermission")
    private fun startOut() {
        if (!fullVisible) return
        micAlive = true
        val gen = ++micGen
        Thread {
            var rec: AudioRecord? = null
            var ch = 2
            loop@ for (src in intArrayOf(MediaRecorder.AudioSource.UNPROCESSED, MediaRecorder.AudioSource.MIC)) {
                for (mask in intArrayOf(AudioFormat.CHANNEL_IN_STEREO, AudioFormat.CHANNEL_IN_MONO)) {
                    try {
                        val bs = AudioRecord.getMinBufferSize(SR, mask, AudioFormat.ENCODING_PCM_FLOAT)
                        if (bs <= 0) continue
                        val r = AudioRecord.Builder().setAudioSource(src)
                            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                                .setSampleRate(SR).setChannelMask(mask).build())
                            .setBufferSizeInBytes(bs * 4).build()
                        if (r.state == AudioRecord.STATE_INITIALIZED) {
                            rec = r; ch = if (mask == AudioFormat.CHANNEL_IN_STEREO) 2 else 1; break@loop
                        } else r.release()
                    } catch (_: Throwable) {}
                }
            }
            val r = rec
            if (r == null) { if (gen == micGen) micAlive = false; return@Thread }
            try {
                val buf = FloatArray(2048)
                r.startRecording()
                while (run && gen == micGen) {          // keluar dari RTA penuh: thread selesai, mic dilepas
                    val n = r.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
                    if (n <= 0) continue
                    val fr = n / ch
                    if (!Model.power) { for (c in 0..1) { outPeak[c] = -100f; outHold[c] = -100f }; continue }
                    outAn[0].push(buf, 0, fr, ch)
                    outAn[1].push(buf, if (ch == 2) 1 else 0, fr, ch)
                    for (c in 0..1) {
                        val cc = if (ch == 2) c else 0
                        var m = 0f
                        for (k in 0 until fr) m = max(m, abs(buf[k * ch + cc]))
                        val dt = fr / 48000f
                        outPeak[c] = follow(outPeak[c], 20f * log10(m + 1e-6f), dt).coerceAtLeast(-100f)
                        outHold[c] = max(outPeak[c], outHold[c] - Model.holdDecay * dt).coerceAtLeast(-100f)
                    }
                }
            } catch (_: Throwable) {
            } finally { if (gen == micGen) micAlive = false; try { r.stop(); r.release() } catch (_: Throwable) {} }
        }.start()
    }
}

/** Generator sine / pink noise lewat AudioTrack. mask: bit0=L, bit1=R */
object Gen {
    @Volatile var mode = 0
    @Volatile var mask = 3
    @Volatile var freq = 1000f
    @Volatile var levelDb = -20f
    private var thr: Thread? = null

    fun start(m: Int) {
        mode = m
        if (thr != null) return
        thr = Thread {
            val sr = Engine.SR
            val bs = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT) * 2
            val tr = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sr).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(bs).setTransferMode(AudioTrack.MODE_STREAM).build()
            tr.play()
            val buf = FloatArray(2048)
            var ph = 0.0
            var b0 = 0f; var b1 = 0f; var b2 = 0f; var b3 = 0f; var b4 = 0f; var b5 = 0f; var b6 = 0f
            val rnd = java.util.Random()
            while (mode != 0) {
                val amp = 10f.pow(levelDb / 20f)
                for (i in 0 until 1024) {
                    val s: Float
                    if (mode == 1) {
                        ph += 2.0 * PI * freq / sr; if (ph > 2 * PI) ph -= 2 * PI
                        s = sin(ph).toFloat()
                    } else {
                        val w = rnd.nextFloat() * 2f - 1f
                        b0 = 0.99886f * b0 + w * 0.0555179f; b1 = 0.99332f * b1 + w * 0.0750759f
                        b2 = 0.96900f * b2 + w * 0.1538520f; b3 = 0.86650f * b3 + w * 0.3104856f
                        b4 = 0.55000f * b4 + w * 0.5329522f; b5 = -0.7616f * b5 - w * 0.0168980f
                        s = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362f) * 0.11f
                        b6 = w * 0.115926f
                    }
                    val v = s * amp
                    buf[i * 2] = if ((mask and 1) != 0) v else 0f
                    buf[i * 2 + 1] = if ((mask and 2) != 0) v else 0f
                }
                Engine.refAn[0].push(buf, 0, 1024, 2); Engine.refAn[1].push(buf, 1, 1024, 2)
                tr.write(buf, 0, buf.size, AudioTrack.WRITE_BLOCKING)
            }
            try { tr.stop(); tr.release() } catch (_: Throwable) {}
            thr = null
        }.also { it.start() }
    }
    fun stop() { mode = 0 }
}

/** EQ global (session 0): DynamicsProcessing per-channel (40 band), fallback Equalizer. */
object Eq {
    const val NB = 40
    val edges = FloatArray(NB) { (20.0 * 1000.0.pow((it + 1.0) / NB)).toFloat() }
    val centers = FloatArray(NB) { sqrt((if (it == 0) 10f else edges[it - 1]) * edges[it]) }
    private var dp: DynamicsProcessing? = null
    private var eq: Equalizer? = null
    var status by mutableStateOf("EQ: off")
    private val ex = Executors.newSingleThreadExecutor()
    @Volatile private var dirty = false
    @Volatile private var busy = false

    // ---- Enhance: Pre-EQ (kurva user) -> MBC (punch) -> Post-EQ (kontur) -> Limiter (anti-clip)
    private const val MB = 5
    // Bawaan Android 10 ms = FFT 512 (1 bin = 94 Hz): EQ tidak bisa membedakan frekuensi bass. 40 ms = FFT 2048 (23 Hz).
    private const val FRAME_MS = 40f
    private val mbcCut = floatArrayOf(70f, 220f, 900f, 4500f, 20000f)
    private val mbcMid = floatArrayOf(35f, 120f, 450f, 2000f, 9000f)
    private val mbAtk = floatArrayOf(60f, 20f, 15f, 8f, 4f)             // ms: attack lambat -> awal pukulan lolos (punch)
    private val mbRel = floatArrayOf(300f, 100f, 90f, 70f, 60f)
    private val mbRat = floatArrayOf(0f, 2.0f, 0.6f, 1.2f, 0f)         // ratio = 1 + nilai * enhDyn
    private val mbThr = floatArrayOf(-16f, -16f, -20f, -22f, -30f)
    private val mbKnee = floatArrayOf(8f, 6f, 6f, 6f, 6f)
    private val mbPost = floatArrayOf(0f, 2.5f, 0f, 2.0f, 0f)          // makeup dB * enhDyn
    private var full = false
    private val lastPre = Array(2) { FloatArray(NB) { Float.NaN } }
    private val lastPost = Array(2) { FloatArray(NB) { Float.NaN } }
    private val lastMbc = Array(2) { FloatArray(MB) { Float.NaN } }
    private val lastLim = Array(2) { FloatArray(2) { Float.NaN } }
    private val lastIn = FloatArray(2) { Float.NaN }
    private fun chg(old: Float, v: Float) = old.isNaN() || abs(old - v) > 0.005f
    private fun resetCache() { for (c in 0..1) { lastPre[c].fill(Float.NaN); lastPost[c].fill(Float.NaN); lastMbc[c].fill(Float.NaN); lastLim[c].fill(Float.NaN); lastIn[c] = Float.NaN } }
    var enhStatus by mutableStateOf("")

    private fun mbcBand(b: Int, a: Float) = DynamicsProcessing.MbcBand(true, mbcCut[b], mbAtk[b], mbRel[b], 1f + mbRat[b] * a, mbThr[b], mbKnee[b], -90f, 1f, 0f, mbPost[b] * a)

    private fun build(withEnh: Boolean): DynamicsProcessing {
        val cfg = if (withEnh) DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, true, NB, true, MB, true, NB, true).setPreferredFrameDuration(FRAME_MS).build()
        else DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, true, NB, false, 0, false, 0, false).setPreferredFrameDuration(FRAME_MS).build()
        val d = DynamicsProcessing(0, 0, cfg)
        for (c in 0..1) {
            val e = DynamicsProcessing.Eq(true, true, NB)
            for (b in 0 until NB) e.setBand(b, DynamicsProcessing.EqBand(true, edges[b], 0f))
            d.setPreEqByChannelIndex(c, e)
            if (withEnh) {
                val m = DynamicsProcessing.Mbc(true, true, MB)
                for (b in 0 until MB) m.setBand(b, mbcBand(b, 0f))
                d.setMbcByChannelIndex(c, m)
                val pe = DynamicsProcessing.Eq(true, true, NB)
                for (b in 0 until NB) pe.setBand(b, DynamicsProcessing.EqBand(true, edges[b], 0f))
                d.setPostEqByChannelIndex(c, pe)
                d.setLimiterByChannelIndex(c, DynamicsProcessing.Limiter(true, Model.antiClip, c, 1f, 90f, 20f, Model.limCeil, 0f))
            }
        }
        return d
    }

    fun init() {
        release()
        try {
            val d = try { full = true; build(true) } catch (t: Throwable) { full = false; build(false) }
            dp = d; resetCache()
            status = "EQ: DynamicsProcessing (session 0)"
            enhStatus = if (full) "Enhance aktif: Post-EQ + Multiband + Limiter" else "Perangkat tidak mendukung MBC/Limiter: hanya EQ"
        } catch (t: Throwable) {
            full = false; enhStatus = "Enhance tidak tersedia (EQ bawaan saja)"
            try {
                val e = Equalizer(0, 0); eq = e
                status = "EQ: Equalizer fallback (session 0)"
            } catch (t2: Throwable) { status = "EQ gagal: ${t2.message}" }
        }
        push()
        applyPower()
    }

    fun applyPower() { try { dp?.setEnabled(Model.power) } catch (_: Throwable) {}; try { eq?.setEnabled(Model.power) } catch (_: Throwable) {} }

    fun release() {
        try { dp?.release() } catch (_: Throwable) {}
        try { eq?.release() } catch (_: Throwable) {}
        dp = null; eq = null; resetCache()
    }

    fun request() {
        dirty = true
        if (busy) return
        busy = true
        ex.execute { while (dirty) { dirty = false; push() }; busy = false }
    }

    private fun pushEnh(d: DynamicsProcessing, c: Int) {
        val par = if (Model.stereo) c else 0
        val on = Model.enhOn
        for (b in 0 until MB) {                                   // band yang dimatikan di Tone kanal ini: kompresor netral
            val act = on && toneAlpha(par, mbcMid[b]) > 0.5f
            val dv = if (act) Model.enhDyn else 0f
            if (chg(lastMbc[c][b], dv)) { d.setMbcBandByChannelIndex(c, b, mbcBand(b, dv)); lastMbc[c][b] = dv }
        }
        for (b in 0 until NB) {
            val g = enhDb(c, centers[b]).coerceIn(-80f, 60f)
            if (chg(lastPost[c][b], g)) { d.setPostEqBandByChannelIndex(c, b, DynamicsProcessing.EqBand(true, edges[b], g)); lastPost[c][b] = g }
        }
        val l0 = if (Model.antiClip) 1f else 0f; val l1 = Model.limCeil
        if (chg(lastLim[c][0], l0) || chg(lastLim[c][1], l1)) {
            d.setLimiterByChannelIndex(c, DynamicsProcessing.Limiter(true, Model.antiClip, c, 1f, 90f, 20f, l1, 0f))   // tiap kanal terpisah (grup c)
            lastLim[c][0] = l0; lastLim[c][1] = l1
        }
    }

    fun push() {
        try {
            dp?.let { d ->
                for (c in 0..1) {
                    for (b in 0 until NB) {
                        val g = curveDb(c, centers[b]).coerceIn(-80f, 60f)
                        if (chg(lastPre[c][b], g)) { d.setPreEqBandByChannelIndex(c, b, DynamicsProcessing.EqBand(true, edges[b], g)); lastPre[c][b] = g }
                    }
                    val gi = outGain(c)
                    if (chg(lastIn[c], gi)) { d.setInputGainbyChannel(c, gi); lastIn[c] = gi }
                    if (full) pushEnh(d, c)
                }
            }
            eq?.let { e ->
                val r = e.bandLevelRange
                for (b in 0 until e.numberOfBands.toInt()) {
                    val f = e.getCenterFreq(b.toShort()) / 1000f
                    val g = (curveDb(0, f) + curveDb(1, f)) / 2f + (outGain(0) + outGain(1)) / 2f
                    e.setBandLevel(b.toShort(), (g * 100).toInt().coerceIn(r[0].toInt(), r[1].toInt()).toShort())
                }
            }
        } catch (_: Throwable) {}
    }
}

object Fx {
    fun apply() {}                       // parameter dibaca langsung oleh FxDsp setiap blok audio
    fun release() { FxDsp.release() }
}

object Cal {
    var status by mutableStateOf("Idle")
    @Volatile private var busy = false

    private fun bandDb(spec: FloatArray, b: Int): Double {
        val binHz = Engine.SR / (2.0 * (spec.size - 1))
        val f = calFreqs[b]; val k = 2f.pow(1f / 6f)
        val i0 = ((f / k) / binHz).roundToInt().coerceIn(0, spec.size - 1)
        val i1 = max(i0, ((f * k) / binHz).roundToInt()).coerceAtMost(spec.size - 1)
        var p = 0.0
        for (i in i0..i1) p += 10.0.pow(spec[i] / 10.0)
        return 10 * log10(p / (i1 - i0 + 1) + 1e-12)
    }

    fun reset() { for (c in 0..1) Model.cal[c].fill(0f); Model.rev++; Eq.request(); status = "Kalibrasi direset" }

    fun run() {
        if (busy) return
        if (!Model.running) { status = "Tekan Start dulu (mic harus aktif)"; return }
        busy = true
        Thread {
            try {
                for (c in 0..1) Model.cal[c].fill(0f)
                Eq.push(); Thread.sleep(300)
                val chs = if (Model.stereo) listOf(0, 1) else listOf(0)
                for (c in chs) {
                    status = "Mengukur ${if (Model.stereo) (if (c == 0) "L" else "R") else "L+R"} ..."
                    Gen.mask = if (Model.stereo) (1 shl c) else 3
                    Gen.levelDb = -20f; Gen.start(2)
                    Thread.sleep(2000)
                    val sum = DoubleArray(CAL_N); val n = 30
                    for (k in 0 until n) {
                        Thread.sleep(100)
                        for (b in 0 until CAL_N) {
                            val ref = bandDb(Engine.refAn[c].spec, b) + curveDb(c, calFreqs[b], false)
                            sum[b] += ref - bandDb(Engine.outAn[0].spec, b)
                        }
                    }
                    Gen.stop(); Thread.sleep(300)
                    val par = if (Model.stereo) c else 0
                    val allowed = BooleanArray(CAL_N) { b ->
                        val ti = when { calFreqs[b] < 60 -> 0; calFreqs[b] < 250 -> 1; calFreqs[b] < 2000 -> 2; calFreqs[b] < 6000 -> 3; else -> 4 }
                        Model.ch[par].tone[ti] > -99.5f
                    }
                    var mean = 0.0; var cnt = 0
                    for (b in 0 until CAL_N) if (allowed[b]) { mean += sum[b] / n; cnt++ }
                    if (cnt > 0) mean /= cnt
                    for (b in 0 until CAL_N)
                        Model.cal[par][b] = if (allowed[b]) (((sum[b] / n - mean) * 0.8).toFloat()).coerceIn(-12f, 12f) else 0f
                }
                Model.rev++; Eq.push()
                status = "Selesai: koreksi diterapkan"
            } catch (t: Throwable) { status = "Gagal: ${t.message}"; Gen.stop() }
            busy = false
        }.start()
    }
}
