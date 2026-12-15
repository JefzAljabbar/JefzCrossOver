package com.jefz.crossover

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

class MainActivity : Activity() {

    private val REQ_AUDIO = 1
    private val REQ_PROJ = 2
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var btn: Button
    private lateinit var tvStatus: TextView
    private lateinit var tvRoute: TextView
    private lateinit var tvMeter: TextView
    private lateinit var tvFc: TextView
    private lateinit var tvVol: TextView
    private lateinit var tvMax: TextView
    private lateinit var tvPlafon: TextView
    private lateinit var sbVol: SeekBar
    private lateinit var sbMax: SeekBar
    private lateinit var cbBt: CheckBox
    private var touchingVol = false
    private var alarmMax = 7

    private fun volLabel(): String {
        val s = CaptureService.step
        val db = if (s <= 0) "mute" else "%.1f dB".format(CaptureService.dbFor(s))
        return "Volume: $s / ${CaptureService.STEPS} ($db)"
    }

    private fun plafonLabel(): String {
        val p = CaptureService.plafon
        return if (p <= 0) "Plafon musik: ikut pengaturan HP (tidak diubah)"
        else "Plafon musik (volume alarm saat app aktif): $p / $alarmMax"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CaptureService.load(this)

        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        alarmMax = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)

        // pulihkan volume alarm jika sesi sebelumnya berhenti tak wajar
        val pr = getSharedPreferences("cfg", MODE_PRIVATE)
        val backup = pr.getInt("alarmBackup", -1)
        if (backup >= 0 && !CaptureService.running) {
            try { am.setStreamVolume(AudioManager.STREAM_ALARM, backup, 0) } catch (_: Exception) {}
            pr.edit().remove("alarmBackup").apply()
        }

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(32, 32, 32, 32)

        btn = Button(this)
        btn.text = "START"
        btn.setOnClickListener { onToggle() }
        root.addView(btn)

        tvStatus = TextView(this)
        tvStatus.textSize = 16f
        root.addView(tvStatus)

        tvRoute = TextView(this)
        tvRoute.textSize = 14f
        root.addView(tvRoute)

        val tvHint = TextView(this)
        tvHint.text = "Pakai: Opsi Developer > matikan volume absolut, sambung ulang BT, " +
            "volume MEDIA = 0, lalu START. " +
            "Atur volume dengan tombol fisik atau tombol Vol di notifikasi."
        tvHint.textSize = 13f
        root.addView(tvHint)

        val btnDev = Button(this)
        btnDev.text = "Buka Opsi Developer"
        btnDev.setOnClickListener {
            try {
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
            } catch (e: Exception) {}
        }
        root.addView(btnDev)

        // Volume
        tvVol = TextView(this)
        tvVol.textSize = 18f
        tvVol.text = volLabel()
        root.addView(tvVol)

        sbVol = SeekBar(this)
        sbVol.max = CaptureService.STEPS
        sbVol.progress = CaptureService.step
        sbVol.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) {
                    CaptureService.setStep(this@MainActivity, p)
                    tvVol.text = volLabel()
                }
            }
            override fun onStartTrackingTouch(s: SeekBar?) { touchingVol = true }
            override fun onStopTrackingTouch(s: SeekBar?) {
                touchingVol = false
                sbVol.progress = CaptureService.step
            }
        })
        root.addView(sbVol)

        tvMax = TextView(this)
        tvMax.text = "Batas maksimum volume: ${CaptureService.maxStep}"
        root.addView(tvMax)

        sbMax = SeekBar(this)
        sbMax.max = CaptureService.STEPS - 1 // progress 0..49 = batas 1..50
        sbMax.progress = CaptureService.maxStep - 1
        sbMax.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) {
                    CaptureService.setMax(this@MainActivity, p + 1)
                    tvMax.text = "Batas maksimum volume: ${CaptureService.maxStep}"
                    tvVol.text = volLabel()
                    sbVol.progress = CaptureService.step
                }
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        root.addView(sbMax)

        // Plafon musik
        tvPlafon = TextView(this)
        tvPlafon.text = plafonLabel()
        root.addView(tvPlafon)

        val sbPlafon = SeekBar(this)
        sbPlafon.max = alarmMax
        sbPlafon.progress = CaptureService.plafon.coerceAtMost(alarmMax)
        sbPlafon.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) {
                    CaptureService.setPlafon(this@MainActivity, p)
                    tvPlafon.text = plafonLabel()
                }
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        root.addView(sbPlafon)

        val tvPlafonNote = TextView(this)
        tvPlafonNote.text = "Saat app aktif, volume alarm HP diatur ke plafon ini dan " +
            "dikembalikan saat STOP. Alarm asli yang berbunyi saat app aktif ikut sekeras plafon."
        tvPlafonNote.textSize = 12f
        root.addView(tvPlafonNote)

        // Mode
        val rg = RadioGroup(this)
        val names = arrayOf(
            "Normal (L=MidHigh, R=Sub)",
            "Swap (L=Sub, R=MidHigh)",
            "Mono (L=R=Full)",
            "Senyap (tes bocor)"
        )
        for (i in names.indices) {
            val rb = RadioButton(this)
            rb.id = 100 + i
            rb.text = names[i]
            rg.addView(rb)
        }
        rg.check(100 + CaptureService.mode)
        rg.setOnCheckedChangeListener { _, id ->
            CaptureService.mode = id - 100
            CaptureService.save(this)
        }
        root.addView(rg)

        // Crossover
        tvFc = TextView(this)
        tvFc.text = "Crossover: ${CaptureService.fc} Hz"
        root.addView(tvFc)

        val sbFc = SeekBar(this)
        sbFc.max = 200 // 50..250 Hz
        sbFc.progress = CaptureService.fc - 50
        sbFc.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                val f = 50 + p
                CaptureService.fc = f
                tvFc.text = "Crossover: $f Hz"
                if (fromUser) CaptureService.save(this@MainActivity)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        root.addView(sbFc)

        cbBt = CheckBox(this)
        cbBt.text = "Output hanya ke Bluetooth, bukan speaker HP (ubah sebelum START)"
        cbBt.isChecked = true
        root.addView(cbBt)

        tvMeter = TextView(this)
        tvMeter.textSize = 18f
        root.addView(tvMeter)

        val sv = ScrollView(this)
        sv.addView(root, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(sv)

        handler.post(object : Runnable {
            override fun run() {
                tvStatus.text = "Status: " + CaptureService.status
                tvRoute.text = "Rute output: " + CaptureService.route + "\n" + CaptureService.alarmDiag
                tvMeter.text = "Capture masuk: %.1f dB\nOutput: %.1f dB".format(
                    CaptureService.inDb, CaptureService.outDb)
                btn.text = if (CaptureService.running) "STOP" else "START"
                if (!touchingVol) {
                    sbVol.progress = CaptureService.step
                    tvVol.text = volLabel()
                }
                handler.postDelayed(this, 200)
            }
        })
    }

    private fun onToggle() {
        if (CaptureService.running) {
            stopService(Intent(this, CaptureService::class.java))
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO)
            return
        }
        askProjection()
    }

    private fun askProjection() {
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_PROJ)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (code == REQ_AUDIO && res.isNotEmpty() && res[0] == PackageManager.PERMISSION_GRANTED) {
            askProjection()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PROJ && resultCode == RESULT_OK && data != null) {
            val i = Intent(this, CaptureService::class.java)
            i.putExtra("resultCode", resultCode)
            i.putExtra("data", data)
            i.putExtra("btOnly", cbBt.isChecked)
            startForegroundService(i)
        }
    }
}
