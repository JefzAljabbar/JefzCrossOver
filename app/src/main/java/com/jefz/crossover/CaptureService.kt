package com.jefz.crossover

import android.app.Notification
import android.bluetooth.BluetoothAdapter
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.IBinder
import android.os.Process
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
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
}

class CaptureService : Service() {

    companion object {
        // mode: 0 Normal (L=MidHigh, R=Sub), 1 Swap (L=Sub, R=MidHigh), 2 Mono full, 3 Senyap
        @Volatile var mode = 0
        @Volatile var fc = 100
        @Volatile var gain = 1.0f
        @Volatile var inDb = -120f
        @Volatile var outDb = -120f
        @Volatile var running = false
        @Volatile var status = "Berhenti"
        const val FS = 48000
    }

    private var projection: MediaProjection? = null
    private var record: AudioRecord? = null
    private var track: AudioTrack? = null
    private var worker: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        startAsForeground()

        val resultCode = intent.getIntExtra("resultCode", 0)
        val data = intent.getParcelableExtra<Intent>("data")
        val btOnly = intent.getBooleanExtra("btOnly", true)
        if (data == null) {
            status = "Gagal: data izin kosong"
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = mpm.getMediaProjection(resultCode, data)

            val cfg = AudioPlaybackCaptureConfiguration.Builder(projection!!)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .excludeUid(Process.myUid())
                .build()

            val inFmt = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(FS)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build()
            val minIn = AudioRecord.getMinBufferSize(
                FS, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT
            )
            record = AudioRecord.Builder()
                .setAudioPlaybackCaptureConfig(cfg)
                .setAudioFormat(inFmt)
                .setBufferSizeInBytes(minIn * 4)
                .build()

            val outFmt = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(FS)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val minOut = AudioTrack.getMinBufferSize(
                FS, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT
            )
            track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(outFmt)
                .setBufferSizeInBytes(minOut * 4)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            var btInfo = "output default"
            if (btOnly) {
                val am = getSystemService(AUDIO_SERVICE) as AudioManager
                val bt = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                    .firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
                btInfo = if (bt == null) {
                    "BT A2DP tidak ditemukan, pakai default"
                } else if (track!!.setPreferredDevice(bt)) {
                    "hanya BT: " + btName(bt)
                } else {
                    "gagal set BT, pakai default"
                }
            }

            running = true
            status = "Jalan (ALARM, " + btInfo + ")"
            worker = Thread { loop() }.also { it.start() }
        } catch (e: Exception) {
            status = "Gagal: " + e.message
            cleanup()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun loop() {
        val rec = record ?: return
        val trk = track ?: return
        val lp1 = Biquad(); val lp2 = Biquad()
        val hp1 = Biquad(); val hp2 = Biquad()
        var curFc = -1
        val buf = ShortArray(1920) // 960 frame stereo = 20 ms
        val out = ShortArray(1920)

        rec.startRecording()
        trk.play()

        while (running) {
            val f = fc
            if (f != curFc) {
                curFc = f
                lp1.lowpass(f.toDouble(), FS.toDouble()); lp2.lowpass(f.toDouble(), FS.toDouble())
                hp1.highpass(f.toDouble(), FS.toDouble()); hp2.highpass(f.toDouble(), FS.toDouble())
            }
            val n = rec.read(buf, 0, buf.size)
            if (n <= 0) continue

            val m = mode
            val g = gain.toDouble()
            var pin = 0
            var pout = 0
            var i = 0
            while (i + 1 < n) {
                val l = buf[i].toInt()
                val r = buf[i + 1].toInt()
                pin = maxOf(pin, abs(l), abs(r))

                val mono = (l + r) / 2.0 / 32768.0
                val low = lp2.process(lp1.process(mono))
                val high = hp2.process(hp1.process(mono))

                val outL: Double
                val outR: Double
                when (m) {
                    0 -> { outL = high; outR = low }
                    1 -> { outL = low; outR = high }
                    2 -> { outL = mono; outR = mono }
                    else -> { outL = 0.0; outR = 0.0 }
                }
                val sl = (outL * g * 32767.0).coerceIn(-32768.0, 32767.0).toInt()
                val sr = (outR * g * 32767.0).coerceIn(-32768.0, 32767.0).toInt()
                out[i] = sl.toShort()
                out[i + 1] = sr.toShort()
                pout = maxOf(pout, abs(sl), abs(sr))
                i += 2
            }
            trk.write(out, 0, n)

            inDb = if (pin > 0) 20f * log10(pin / 32768f) else -120f
            outDb = if (pout > 0) 20f * log10(pout / 32768f) else -120f
        }
    }

    private fun btName(d: AudioDeviceInfo): String {
        return try {
            val addr = d.address
            val n = BluetoothAdapter.getDefaultAdapter()?.bondedDevices
                ?.firstOrNull { it.address == addr }?.name
            (n ?: d.productName.toString()) + " (" + addr + ")"
        } catch (e: Exception) {
            d.productName.toString()
        }
    }

    private fun cleanup() {
        running = false
        try { worker?.join(500) } catch (_: Exception) {}
        try { record?.stop() } catch (_: Exception) {}
        try { record?.release() } catch (_: Exception) {}
        try { track?.stop() } catch (_: Exception) {}
        try { track?.release() } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        record = null; track = null; projection = null; worker = null
    }

    override fun onDestroy() {
        cleanup()
        if (!status.startsWith("Gagal")) status = "Berhenti"
        inDb = -120f
        outDb = -120f
        super.onDestroy()
    }

    private fun startAsForeground() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel("xo", "Crossover", NotificationManager.IMPORTANCE_LOW)
        nm.createNotificationChannel(ch)
        val n = Notification.Builder(this, "xo")
            .setContentTitle("Jefz Crossover jalan")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
    }
}
