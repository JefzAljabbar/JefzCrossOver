package com.jefz.tone

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager

/** Setelan Card Tone (prefs "jeq") untuk mesin Tone ala Poweramp. */
object PaTone {
    @Volatile var s = ToneSettings(enabled = false)
    @Volatile var sampleRate = 48000
    val freqs = ToneEngine.bandFreqs()

    fun load(c: Context) {
        val p = c.getSharedPreferences("jeq", Context.MODE_PRIVATE)
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        sampleRate = am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
        val dvc = p.getBoolean("paDvc", false)
        var vol = 0f
        if (dvc) {
            val bt = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
            val dev = if (bt) AudioDeviceInfo.TYPE_BLUETOOTH_A2DP else AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            vol = try {
                am.getStreamVolumeDb(AudioManager.STREAM_MUSIC, am.getStreamVolume(AudioManager.STREAM_MUSIC), dev).coerceIn(-96f, 0f)
            } catch (_: Throwable) { 0f }
        }
        s = ToneSettings(
            enabled = p.getBoolean("tnOn", true),
            bass = p.getFloat("paBass", 0f) / 100f,
            treble = p.getFloat("paTreble", 0f) / 100f,
            bassHz = Math.round(p.getFloat("tnBassF", 90f)),
            bassQ = p.getFloat("paBassQ", 0.8f),
            trebleHz = Math.round(p.getFloat("tnTrebleF", 10000f)),
            trebleQ = p.getFloat("paTrebleQ", 0.6f),
            dvc = dvc, volumeDb = vol,
            smoothGain = p.getBoolean("paSmooth", true),
            headroom = p.getBoolean("paHead", true))
    }
}
