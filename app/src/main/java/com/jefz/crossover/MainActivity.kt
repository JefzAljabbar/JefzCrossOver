package com.jefz.crossover

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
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
    private lateinit var tvMeter: TextView
    private lateinit var tvFc: TextView
    private lateinit var cbAlarm: CheckBox

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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

        val tvHint = TextView(this)
        tvHint.text = "Pakai: aktifkan 'Nonaktifkan volume absolut' di Opsi Developer, sambung ulang Bluetooth, set volume MEDIA = 0, atur volume ALARM, lalu START."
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
        rg.check(100)
        rg.setOnCheckedChangeListener { _, id -> CaptureService.mode = id - 100 }
        root.addView(rg)

        tvFc = TextView(this)
        tvFc.text = "Crossover: 100 Hz"
        root.addView(tvFc)

        val sb = SeekBar(this)
        sb.max = 200 // 50..250 Hz
        sb.progress = 50
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                val f = 50 + p
                CaptureService.fc = f
                tvFc.text = "Crossover: $f Hz"
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        root.addView(sb)

        cbAlarm = CheckBox(this)
        cbAlarm.text = "Output hanya ke Bluetooth, bukan speaker HP (ubah sebelum START)"
        cbAlarm.isChecked = true
        root.addView(cbAlarm)

        val tvGain = TextView(this)
        tvGain.text = "Gain output: 100%"
        root.addView(tvGain)

        val sbGain = SeekBar(this)
        sbGain.max = 100
        sbGain.progress = 100
        sbGain.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                CaptureService.gain = p / 100f
                tvGain.text = "Gain output: $p%"
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        root.addView(sbGain)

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
                tvMeter.text = "Capture masuk: %.1f dB\nOutput: %.1f dB".format(
                    CaptureService.inDb, CaptureService.outDb)
                btn.text = if (CaptureService.running) "STOP" else "START"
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
            i.putExtra("btOnly", cbAlarm.isChecked)
            startForegroundService(i)
        }
    }
}
