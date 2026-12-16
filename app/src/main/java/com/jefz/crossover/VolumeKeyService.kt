package com.jefz.crossover

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

class VolumeKeyService : AccessibilityService() {

    companion object {
        @Volatile var connected = false
    }

    private val h = Handler(Looper.getMainLooper())
    private var box: LinearLayout? = null
    private var tv: TextView? = null
    private var pb: ProgressBar? = null
    private val hide = Runnable { removeBox() }

    override fun onServiceConnected() {
        connected = true
        super.onServiceConnected()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        connected = false
        removeBox()
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!CaptureService.running) return false
        val code = event.keyCode
        if (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN) return false

        // saat telepon/panggilan, biarkan sistem yang menangani
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        if (am.mode != AudioManager.MODE_NORMAL) return false

        if (event.action == KeyEvent.ACTION_DOWN) {
            val up = code == KeyEvent.KEYCODE_VOLUME_UP
            CaptureService.cbAdjust++
            CaptureService.cbLast = if (up) "naik" else "turun"
            CaptureService.setStep(this, CaptureService.step + (if (up) 1 else -1))
            showBox()
        }
        return true
    }

    private fun showBox() {
        try {
            val wm = getSystemService(WINDOW_SERVICE) as WindowManager
            if (box == null) {
                val ll = LinearLayout(this)
                ll.orientation = LinearLayout.VERTICAL
                ll.setPadding(48, 32, 48, 32)
                val bg = GradientDrawable()
                bg.setColor(Color.argb(225, 20, 20, 20))
                bg.cornerRadius = 40f
                ll.background = bg

                val t = TextView(this)
                t.setTextColor(Color.WHITE)
                t.textSize = 16f
                val p = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
                p.max = CaptureService.STEPS
                ll.addView(t)
                ll.addView(p, LinearLayout.LayoutParams(600, ViewGroup.LayoutParams.WRAP_CONTENT))

                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT
                )
                lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                lp.y = 160
                wm.addView(ll, lp)
                box = ll; tv = t; pb = p
            }
            tv?.text = "Volume app: " + CaptureService.label(CaptureService.step)
            pb?.progress = CaptureService.step
            h.removeCallbacks(hide)
            h.postDelayed(hide, 1500)
        } catch (_: Exception) {}
    }

    private fun removeBox() {
        try {
            box?.let { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) }
        } catch (_: Exception) {}
        box = null; tv = null; pb = null
    }
}
