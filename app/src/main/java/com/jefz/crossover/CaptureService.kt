package com.jefz.crossover

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioRouting
import android.media.AudioTrack
import android.media.VolumeProvider
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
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
        @Volatile var step = 35
        @Volatile var maxStep = 50
        @Volatile var plafon = 0 // 0 = ikut pengaturan HP, >0 = indeks volume alarm saat app aktif
        @Volatile var inDb = -120f
        @Volatile var outDb = -120f
        @Volatile var running = false
        @Volatile var status = "Berhenti"
        @Volatile var route = "-"
        @Volatile var alarmDiag = "-"
        @Volatile var instance: CaptureService? = null
        const val FS = 48000
        const val STEPS = 50

        // step 1 = -40 dB, step 50 = 0 dB, step 0 = mute
        fun dbFor(s: Int): Double =
            if (s <= 0) -99.0 else -40.0 * (STEPS - s) / (STEPS - 1.0)

        fun gainFor(s: Int): Double =
            if (s <= 0) 0.0 else 10.0.pow(dbFor(s) / 20.0)

        fun load(ctx: Context) {
            val p = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
            maxStep = p.getInt("maxStep", STEPS).coerceIn(1, STEPS)
            step = p.getInt("step", 35).coerceIn(0, maxStep)
            fc = p.getInt("fc", 100).coerceIn(50, 250)
            mode = p.getInt("mode", 0).coerceIn(0, 3)
            plafon = p.getInt("plafon", 0).coerceAtLeast(0)
        }

        fun save(ctx: Context) {
            ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE).edit()
                .putInt("maxStep", maxStep)
                .putInt("step", step)
                .putInt("fc", fc)
                .putInt("mode", mode)
                .putInt("plafon", plafon)
                .apply()
        }

        fun setStep(ctx: Context, v: Int) {
            step = v.coerceIn(0, maxStep)
            save(ctx)
            instance?.syncUi()
        }

        fun setMax(ctx: Context, v: Int) {
            maxStep = v.coerceIn(1, STEPS)
            if (step > maxStep) step = maxStep
            save(ctx)
            instance?.syncUi()
        }

        fun setPlafon(ctx: Context, v: Int) {
            plafon = v.coerceAtLeast(0)
            save(ctx)
            instance?.syncPlafon()
        }
    }

    private val ui = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var record: AudioRecord? = null
    private var track: AudioTrack? = null
    private var worker: Thread? = null
    private var session: MediaSession? = null
    private var provider: VolumeProvider? = null
    private var routeListener: AudioRouting.OnRoutingChangedListener? = null
    private var devCb: AudioDeviceCallback? = null

    @Volatile private var muteOut = true
    private var btOnlyFlag = true
    private var plafonApplied = false
    private var routeReady = false
    private var startedAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val a = intent?.action
        if (a != null) {
            if (!running) {
                stopSelf()
                return START_NOT_STICKY
            }
            when (a) {
                "VOL_UP" -> setStep(this, step + 1)
                "VOL_DOWN" -> setStep(this, step - 1)
                "STOP" -> stopSelf()
            }
            return START_NOT_STICKY
        }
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

            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            btOnlyFlag = btOnly
            muteOut = btOnly
            routeReady = false
            plafonApplied = false
            startedAt = SystemClock.elapsedRealtime()

            var btInfo = "output default"
            if (btOnly) {
                val bt = findA2dp(am)
                btInfo = if (bt == null) {
                    "menunggu BT A2DP (output dibisukan)"
                } else if (track!!.setPreferredDevice(bt)) {
                    "hanya BT: " + btName(bt)
                } else {
                    "gagal set BT (output dibisukan)"
                }
                registerDeviceCallback(am)
            }
            val rl = AudioRouting.OnRoutingChangedListener { ui.post { onRoute() } }
            routeListener = rl
            track!!.addOnRoutingChangedListener(rl, ui)

            startSession()
            instance = this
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

    private fun findA2dp(am: AudioManager): AudioDeviceInfo? {
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
    }

    private fun registerDeviceCallback(am: AudioManager) {
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                ui.post { onRoute() }
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                ui.post { onRoute() }
            }
        }
        am.registerAudioDeviceCallback(cb, ui)
        devCb = cb
    }

    private fun refreshPreferred(am: AudioManager) {
        val bt = findA2dp(am)
        if (bt != null) {
            track?.setPreferredDevice(bt)
        } else {
            muteOut = true
            route = "menunggu Bluetooth"
        }
    }

    private fun onRoute() {
        val t = track ?: return
        if (!running) return
        try {
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            val d = t.routedDevice
            val known = d != null
            val isBt = d != null && d.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
            val young = SystemClock.elapsedRealtime() - startedAt < 1500

            route = when {
                d == null -> "belum ada rute"
                isBt -> "Bluetooth A2DP"
                d.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "SPEAKER HP"
                else -> "tipe " + d.type
            }

            if (btOnlyFlag) {
                muteOut = if (known) !isBt else young
                if (known && !isBt) refreshPreferred(am)
                routeReady = isBt || (!known && !young)
            } else {
                muteOut = false
                routeReady = true
            }
            if (routeReady) syncPlafon()

            alarmDiag = "Indeks alarm saat ini: " +
                am.getStreamVolume(AudioManager.STREAM_ALARM) + " / " +
                am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        } catch (_: Exception) {}
    }

    fun syncPlafon() {
        if (!routeReady) return
        try {
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            val p = getSharedPreferences("cfg", Context.MODE_PRIVATE)
            if (plafon > 0) {
                if (!plafonApplied) {
                    p.edit().putInt("alarmBackup", am.getStreamVolume(AudioManager.STREAM_ALARM)).apply()
                    plafonApplied = true
                }
                val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                am.setStreamVolume(AudioManager.STREAM_ALARM, plafon.coerceIn(1, max), 0)
            } else if (plafonApplied) {
                restoreAlarm(am)
            }
        } catch (_: Exception) {}
    }

    private fun restoreAlarm(am: AudioManager) {
        val p = getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val b = p.getInt("alarmBackup", -1)
        if (b >= 0) am.setStreamVolume(AudioManager.STREAM_ALARM, b, 0)
        p.edit().remove("alarmBackup").apply()
        plafonApplied = false
    }

    private fun startSession() {
        val s = MediaSession(this, "JefzCrossover")
        val vp = object : VolumeProvider(VOLUME_CONTROL_ABSOLUTE, STEPS, step) {
            override fun onSetVolumeTo(volume: Int) {
                CaptureService.setStep(this@CaptureService, volume)
            }

            override fun onAdjustVolume(direction: Int) {
                CaptureService.setStep(this@CaptureService, CaptureService.step + direction)
            }
        }
        s.setPlaybackToRemote(vp)
        s.setPlaybackState(
            PlaybackState.Builder()
                .setState(PlaybackState.STATE_PLAYING, 0L, 1f)
                .setActions(0L)
                .build()
        )
        s.isActive = true
        session = s
        provider = vp
    }

    fun syncUi() {
        try {
            provider?.currentVolume = step
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(1, buildNotification())
        } catch (_: Exception) {}
    }

    private fun loop() {
        val rec = record ?: return
        val trk = track ?: return
        val lp1 = Biquad(); val lp2 = Biquad()
        val hp1 = Biquad(); val hp2 = Biquad()
        var curFc = -1
        var curG = 0.0
        var ramp = 0.0
        var tick = 0
        val rampInc = 1.0 / (FS * 2.0) // soft start 2 detik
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
            val tg = gainFor(step)
            var pin = 0
            var pout = 0
            var i = 0
            while (i + 1 < n) {
                val l = buf[i].toInt()
                val r = buf[i + 1].toInt()
                pin = maxOf(pin, abs(l), abs(r))

                curG += (tg - curG) * 0.0007
                if (ramp < 1.0) ramp = minOf(1.0, ramp + rampInc)
                val g = curG * ramp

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
            if (muteOut) {
                java.util.Arrays.fill(out, 0, n, 0.toShort())
                pout = 0
            }
            trk.write(out, 0, n)

            inDb = if (pin > 0) 20f * log10(pin / 32768f) else -120f
            outDb = if (pout > 0) 20f * log10(pout / 32768f) else -120f

            tick++
            if (tick % 25 == 0) ui.post { onRoute() }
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
        try {
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            if (plafonApplied) restoreAlarm(am)
            devCb?.let { am.unregisterAudioDeviceCallback(it) }
        } catch (_: Exception) {}
        try { routeListener?.let { track?.removeOnRoutingChangedListener(it) } } catch (_: Exception) {}
        try { record?.stop() } catch (_: Exception) {}
        try { record?.release() } catch (_: Exception) {}
        try { track?.stop() } catch (_: Exception) {}
        try { track?.release() } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        try { session?.isActive = false } catch (_: Exception) {}
        try { session?.release() } catch (_: Exception) {}
        record = null; track = null; projection = null; worker = null
        session = null; provider = null; devCb = null; routeListener = null
        routeReady = false
    }

    override fun onDestroy() {
        instance = null
        ui.removeCallbacksAndMessages(null)
        cleanup()
        if (!status.startsWith("Gagal")) status = "Berhenti"
        inDb = -120f
        outDb = -120f
        route = "-"
        alarmDiag = "-"
        super.onDestroy()
    }

    private fun pi(action: String, code: Int): PendingIntent {
        val i = Intent(this, CaptureService::class.java).setAction(action)
        return PendingIntent.getService(
            this, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun act(title: String, action: String, code: Int): Notification.Action {
        return Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_media_play),
            title, pi(action, code)
        ).build()
    }

    private fun buildNotification(): Notification {
        return Notification.Builder(this, "xo")
            .setContentTitle("Jefz Crossover jalan")
            .setContentText("Volume: $step / $STEPS (batas $maxStep)")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(act("Vol -", "VOL_DOWN", 1))
            .addAction(act("Vol +", "VOL_UP", 2))
            .addAction(act("Stop", "STOP", 3))
            .build()
    }

    private fun startAsForeground() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel("xo", "Crossover", NotificationManager.IMPORTANCE_LOW)
        nm.createNotificationChannel(ch)
        startForeground(1, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
    }
}
