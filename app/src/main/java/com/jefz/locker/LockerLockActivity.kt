package com.jefz.locker

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast

/**
 * Layar kunci sederhana, UI dibuat lewat kode (tanpa file XML) supaya
 * tidak perlu mengutak-atik res/layout & res/values project tujuan.
 * Tempel file ini apa adanya, cukup daftarkan di AndroidManifest.xml
 * (lihat README_PASANG.md).
 */
class LockerLockActivity : Activity() {

    private lateinit var passwordField: EditText
    private lateinit var nameField: EditText
    private lateinit var statusText: TextView
    private lateinit var submitBtn: Button
    private lateinit var progress: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFinishOnTouchOutside(false)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0f1115"))
            setPadding(dp(28), dp(48), dp(28), dp(28))
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val title = TextView(this).apply {
            text = "🔒 Aplikasi Terkunci"
            textSize = 20f
            setTextColor(Color.parseColor("#e8eaef"))
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "Masukkan kode untuk membuka aplikasi ini"
            textSize = 13f
            setTextColor(Color.parseColor("#8b93a3"))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(24))
        }

        passwordField = EditText(this).apply {
            hint = "Kode / Password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(Color.parseColor("#e8eaef"))
            setHintTextColor(Color.parseColor("#5b6274"))
        }

        nameField = EditText(this).apply {
            hint = "Nama Anda (wajib diisi khusus Password Master)"
            setTextColor(Color.parseColor("#e8eaef"))
            setHintTextColor(Color.parseColor("#5b6274"))
            visibility = View.GONE
        }

        submitBtn = Button(this).apply {
            text = "Buka"
            setOnClickListener { onSubmit() }
        }

        progress = ProgressBar(this).apply {
            visibility = View.GONE
        }

        statusText = TextView(this).apply {
            setTextColor(Color.parseColor("#ff5c6c"))
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        }

        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) }

        root.addView(title)
        root.addView(subtitle)
        root.addView(passwordField, lp)
        root.addView(nameField, lp)
        root.addView(submitBtn, lp)
        root.addView(progress, lp)
        root.addView(statusText, lp)

        setContentView(root)
    }

    private fun onSubmit() {
        val input = passwordField.text.toString()
        if (input.isEmpty()) { showStatus("Isi password dulu"); return }

        setLoading(true)
        Thread {
            val isMaster = LockerManager.verifyMasterPassword(input)
            if (isMaster) {
                runOnUiThread {
                    setLoading(false)
                    if (nameField.visibility != View.VISIBLE) {
                        nameField.visibility = View.VISIBLE
                        showStatus("Password Master dikenali — isi nama Anda, lalu tekan Buka lagi")
                    } else {
                        val name = nameField.text.toString().trim()
                        if (name.isEmpty()) { showStatus("Nama wajib diisi untuk Password Master"); return@runOnUiThread }
                        LockerPrefs.setUnlocked(this)
                        LockerManager.recordMasterUsage(this, name)
                        finishUnlocked()
                    }
                }
                return@Thread
            }

            val result = LockerManager.verifyCode(input)
            runOnUiThread {
                setLoading(false)
                when (result) {
                    is LockerManager.VerifyResult.Ok -> {
                        LockerPrefs.setUnlocked(this)
                        LockerManager.burnCode(this, result.entry)
                        finishUnlocked()
                    }
                    is LockerManager.VerifyResult.Wrong -> showStatus("Kode salah atau sudah pernah dipakai")
                    is LockerManager.VerifyResult.NoNetwork -> showStatus("Butuh internet untuk cek kode (sekali-pakai). Kalau offline, pakai Password Master")
                }
            }
        }.start()
    }

    private fun finishUnlocked() {
        Toast.makeText(this, "Terbuka", Toast.LENGTH_SHORT).show()
        setResult(LockerManager.RESULT_UNLOCKED)
        finish()
    }

    private fun setLoading(loading: Boolean) {
        progress.visibility = if (loading) View.VISIBLE else View.GONE
        submitBtn.isEnabled = !loading
    }

    private fun showStatus(msg: String) { statusText.text = msg }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onBackPressed() {
        // sengaja diabaikan: tidak boleh keluar dari lock screen tanpa password benar
    }
}
