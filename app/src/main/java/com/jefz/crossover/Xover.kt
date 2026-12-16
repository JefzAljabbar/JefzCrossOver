package com.jefz.crossover

import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRouting
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class Biquad {
    private var b0 = 1.0; private var b1 = 0.0; private var b2 = 0.0
    private var a1 = 0.0; private var a2 = 0.0
    private var z1 = 0.0; private var z2 = 0.0

    fun lowpass(fc: Double, fs: Double) {
        val w = 2.0 * PI * fc / fs
        val c = cos(w)
        val alpha = sin(w) / (2.0 * 0.70710678)
        val a0 = 1.0 + alpha
        b0 = (1.0 - c) / 2.0 / a0
        b1 = (1.0 - c) / a0
        b2 = b0
        a1 = -2.0 * c / a0
        a2 = (1.0 - alpha) / a0
    }

    fun highpass(fc: Double, fs: Double) {
        val w = 2.0 * PI * fc / fs
        val c = cos(w)
        val alpha = sin(w) / (2.0 * 0.70710678)
        val a0 = 1.0 + alpha
        b0 = (1.0 + c) / 2.0 / a0
        b1 = -(1.0 + c) / a0
        b2 = b0
        a1 = -2.0 * c / a0
        a2 = (1.0 - alpha) / a0
    }

    fun process(x: Double): Double {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y
    }

    fun reset() { z1 = 0.0; z2 = 0.0 }
}

/**
 * Jalur audio utama: capture (mono) -> crossover Linkwitz-Riley 4th order -> routing L/R -> volume app (relatif volume alarm HP, + limiter)
 * -> AudioTrack stream ALARM yang dikunci ke Bluetooth A2DP. EQ/Enhance (DynamicsProcessing) dipasang pada sesi AudioTrack ini.
 * Penjaga rute: output dibisukan selama rute BUKAN Bluetooth (supaya speaker HP tidak pernah bunyi), dengan perbaikan otomatis.
 */
object Xover {
    const val FS = 48000
    @Volatile var ctx: Context? = null
    var route by mutableStateOf("-")
    var repairInfo by mutableStateOf("-")
    var alarmDiag by mutableStateOf("-")
    var btInfo by mutableStateOf("-")

    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var track: AudioTrack? = null
    private var routeListener: AudioRouting.OnRoutingChangedListener? = null
    private var devCb: AudioDeviceCallback? = null
    @Volatile private var muteOut = true
    @Volatile private var needRebuild = false
    @Volatile private var active = false
    private var startedAt = 0L
    private var badSince = 0L
    private var lastAttemptAt = 0L
    private var repairAttempt = 0

    // keadaan DSP
    private val lp1 = Biquad(); private val lp2 = Biquad()
    private val hp1 = Biquad(); private val hp2 = Biquad()
    private var curFc = -1f
    private var curG = 0.0
    private var ramp = 0.0
    private var lim = 1.0
    private val out = FloatArray(8192)

    fun sessionId(): Int = track?.audioSessionId ?: 0

    private fun am(): AudioManager? = ctx?.getSystemService(AudioManager::class.java)

    fun a2dpDevice(): AudioDeviceInfo? = try {
        am()?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
    } catch (_: Throwable) { null }

    private fun btName(d: AudioDeviceInfo): String = try {
        val addr = d.address
        val n = BluetoothAdapter.getDefaultAdapter()?.bondedDevices?.firstOrNull { it.address == addr }?.name
        (n ?: d.productName.toString()) + " (" + addr + ")"
    } catch (_: Throwable) { d.productName.toString() }

    private fun buildTrack(): AudioTrack {
        val fmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .setSampleRate(FS).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        val min = AudioTrack.getMinBufferSize(FS, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        return AudioTrack.Builder().setAudioAttributes(attrs).setAudioFormat(fmt)
            .setBufferSizeInBytes(maxOf(min * 4, 16384)).setTransferMode(AudioTrack.MODE_STREAM).build()
    }

    private fun attach(t: AudioTrack) {
        if (Model.btOnly) a2dpDevice()?.let { t.setPreferredDevice(it) }
        val rl = routeListener ?: AudioRouting.OnRoutingChangedListener { ui.post { onRoute() } }
        routeListener = rl
        t.addOnRoutingChangedListener(rl, ui)
    }

    fun start() {
        val a = am() ?: return
        active = true
        muteOut = Model.btOnly && !Model.forceUnmute
        needRebuild = false; badSince = 0L; lastAttemptAt = 0L; repairAttempt = 0
        repairInfo = "-"; route = "-"
        startedAt = SystemClock.elapsedRealtime()
        val t = buildTrack(); track = t
        attach(t)
        val bt = if (Model.btOnly) a2dpDevice() else null
        btInfo = if (!Model.btOnly) "output default (tanpa kunci BT)" else if (bt == null) "menunggu Bluetooth A2DP" else "BT: " + btName(bt)
        if (Model.btOnly) registerDeviceCallback(a)
        resetDsp()
        try { t.play() } catch (_: Throwable) {}
        ui.post { onRoute() }
    }

    fun stop() {
        active = false
        ui.removeCallbacksAndMessages(null)
        try { devCb?.let { am()?.unregisterAudioDeviceCallback(it) } } catch (_: Throwable) {}
        val t = track; track = null
        try { routeListener?.let { t?.removeOnRoutingChangedListener(it) } } catch (_: Throwable) {}
        try { t?.stop() } catch (_: Throwable) {}
        try { t?.release() } catch (_: Throwable) {}
        devCb = null; routeListener = null
        route = "-"; alarmDiag = "-"; repairInfo = "-"; btInfo = "-"
    }

    private fun registerDeviceCallback(a: AudioManager) {
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) { ui.post { deviceChanged() } }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) { ui.post { deviceChanged() } }
        }
        a.registerAudioDeviceCallback(cb, ui)
        devCb = cb
    }

    private fun deviceChanged() {
        if (!active) return
        repairAttempt = 0; badSince = 0L; lastAttemptAt = 0L
        try { a2dpDevice()?.let { track?.setPreferredDevice(it) } } catch (_: Throwable) {}
        onRoute()
    }

    /** tombol "Perbaiki rute" */
    fun repair() {
        ui.post { repairAttempt = 0; badSince = 0L; lastAttemptAt = 0L; repairInfo = "perbaikan manual dimulai"; onRoute() }
    }

    private fun doRepair() {
        repairAttempt++
        lastAttemptAt = SystemClock.elapsedRealtime()
        when (repairAttempt) {
            1 -> {
                repairInfo = "percobaan 1: set ulang perangkat BT"
                track?.setPreferredDevice(null)
                a2dpDevice()?.let { track?.setPreferredDevice(it) }
            }
            2 -> { repairInfo = "percobaan 2: bangun ulang output"; needRebuild = true }
            3 -> {
                repairInfo = "percobaan 3: segarkan rute sistem + bangun ulang"
                try { val a = am(); a?.isSpeakerphoneOn = true; a?.isSpeakerphoneOn = false } catch (_: Throwable) {}
                needRebuild = true
            }
            else -> repairInfo = "gagal setelah 3 percobaan: putus-sambung Bluetooth diperlukan"
        }
    }

    private fun onRoute() {
        val t = track ?: return
        if (!active) return
        try {
            val a = am() ?: return
            val d = t.routedDevice
            val isBt = d != null && d.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
            route = when {
                d == null -> "belum ada rute (kemungkinan ganda: speaker + BT)"
                isBt -> "Bluetooth A2DP"
                d.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "SPEAKER HP"
                else -> "tipe " + d.type
            }
            if (Model.btOnly) {
                if (isBt) {
                    muteOut = false; badSince = 0L
                    if (repairAttempt > 0) repairInfo = "rute BT OK setelah $repairAttempt percobaan"
                } else {
                    muteOut = !Model.forceUnmute
                    val now = SystemClock.elapsedRealtime()
                    if (badSince == 0L) badSince = now
                    if (now - badSince > 1500 && now - lastAttemptAt > 2500 && repairAttempt < 4) doRepair()
                }
            } else muteOut = false
            alarmDiag = "Volume alarm HP saat ini: " + a.getStreamVolume(AudioManager.STREAM_ALARM) + " / " + a.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        } catch (_: Throwable) {}
    }

    private fun resetDsp() {
        lp1.reset(); lp2.reset(); hp1.reset(); hp2.reset()
        curFc = -1f; curG = 0.0; ramp = 0.0; lim = 1.0
    }

    @Synchronized fun beginStream() { resetDsp(); try { track?.play() } catch (_: Throwable) {} }

    private fun rebuild() {
        try {
            val old = track; track = null
            try { routeListener?.let { old?.removeOnRoutingChangedListener(it) } } catch (_: Throwable) {}
            try { old?.stop() } catch (_: Throwable) {}
            try { old?.release() } catch (_: Throwable) {}
            Eq.release()
            val t = buildTrack()
            attach(t)
            t.play()
            track = t
            Eq.init(t.audioSessionId); Eq.request()
        } catch (e: Throwable) { repairInfo = "bangun ulang gagal: " + e.message }
    }

    /** buf = stereo float interleaved hasil capture (tidak diubah). Hasil olahan ditulis ke AudioTrack. */
    @Synchronized fun process(buf: FloatArray, fr: Int) {
        if (!active) return
        if (needRebuild) { needRebuild = false; rebuild() }
        val t = track ?: return
        val n = minOf(fr, out.size / 2)
        val f = Model.xFc
        if (f != curFc) {
            curFc = f
            lp1.lowpass(f.toDouble(), FS.toDouble()); lp2.lowpass(f.toDouble(), FS.toDouble())
            hp1.highpass(f.toDouble(), FS.toDouble()); hp2.highpass(f.toDouble(), FS.toDouble())
        }
        val m = Model.xMode
        val tg = volGain(Model.vol)
        val rampInc = 1.0 / (FS * 2.0)       // soft start 2 detik
        val relCoef = 1.0 / (FS * 0.15)      // release limiter 150 ms
        for (k in 0 until n) {
            val l = buf[2 * k]; val r = buf[2 * k + 1]
            curG += (tg - curG) * 0.0007
            if (ramp < 1.0) ramp = minOf(1.0, ramp + rampInc)
            val g = curG * ramp
            val mono = ((l + r) * 0.5f).toDouble()              // mono dulu: tidak ada suara yang hilang
            val low = lp2.process(lp1.process(mono))
            val high = hp2.process(hp1.process(mono))
            val outL: Double; val outR: Double
            when (m) {
                0 -> { outL = high; outR = low }
                1 -> { outL = low; outR = high }
                2 -> { outL = mono; outR = mono }
                else -> { outL = 0.0; outR = 0.0 }
            }
            val peak = maxOf(abs(outL), abs(outR)) * g            // limiter terhubung L/R: tidak pecah saat gain > 0 dB
            val need = if (peak > 0.98) 0.98 / peak else 1.0
            if (need < lim) lim = need else lim += (1.0 - lim) * relCoef
            val fg = g * lim
            out[2 * k] = (outL * fg).toFloat(); out[2 * k + 1] = (outR * fg).toFloat()
        }
        if (muteOut) java.util.Arrays.fill(out, 0, n * 2, 0f)
        try { t.write(out, 0, n * 2, AudioTrack.WRITE_BLOCKING) } catch (_: Throwable) {}
    }
}

/** Kontrol volume app (dari slider, tombol fisik, notifikasi, panel kaca). */
object VolCtl {
    @Volatile var keys = 0
    @Volatile var last = "-"
    private val ui = Handler(Looper.getMainLooper())
    private val saveRun = Runnable { try { Store.saveStyle(Store.styleJson()) } catch (_: Throwable) {} }

    fun set(v: Int) {
        Model.vol = v.coerceIn(0, VOL_STEPS)
        ui.removeCallbacks(saveRun); ui.postDelayed(saveRun, 800)
        CaptureService.instance?.refreshNow()
        VolumeKeyService.onVolChanged()
    }
    fun step(d: Int) = set(Model.vol + d)
}
