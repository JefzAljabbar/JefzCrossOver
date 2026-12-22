package com.jefz.locker

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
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

    private val handler = Handler(Looper.getMainLooper())
    private val autoSubmit = Runnable { onSubmit(auto = true) }
    private var checking = false
    private var unlocked = false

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

        val pasteBtn = Button(this).apply {
            text = "Tempel"
            setOnClickListener { onPaste() }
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
        root.addView(pasteBtn, lp)
        root.addView(nameField, lp)
        root.addView(submitBtn, lp)
        root.addView(progress, lp)
        root.addView(statusText, lp)

        setContentView(root)

        passwordField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { scheduleAutoSubmit() }
        })
    }

    private fun onPaste() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val raw = clipboard.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        val code = cleanCode(raw)
        if (code.isEmpty()) { showStatus("Clipboard kosong, salin kodenya dulu"); return }
        passwordField.setText(code)
        passwordField.setSelection(passwordField.text.length)
        showStatus("")
    }

    /** Koreksi otomatis: buang spasi, enter, dan karakter tak terlihat. */
    private fun cleanCode(s: String): String =
        s.filterNot { it.isWhitespace() || it in "\u200B\u200C\u200D\u2060\uFEFF" }

    /** Cek otomatis setelah berhenti mengetik/menempel sebentar. */
    private fun scheduleAutoSubmit() {
        handler.removeCallbacks(autoSubmit)
        handler.postDelayed(autoSubmit, 600)
    }

    private fun onSubmit(auto: Boolean = false) {
        handler.removeCallbacks(autoSubmit)
        if (checking || unlocked) return
        val input = cleanCode(passwordField.text.toString())
        if (input.isEmpty()) { if (!auto) showStatus("Isi password dulu"); return }
        // Otomatis hanya untuk Master Password atau kode sepanjang hasil generator web.
        if (auto && input.length != CODE_LENGTH && !LockerManager.verifyMasterPassword(input)) return

        setLoading(true)
        Thread {
            val isMaster = LockerManager.verifyMasterPassword(input)
            if (isMaster) {
                runOnUiThread {
                    setLoading(false)
                    if (nameField.visibility != View.VISIBLE) {
                        nameField.visibility = View.VISIBLE
                        showStatus("Password Master dikenali — isi nama Anda, lalu tekan Buka lagi")
                    } else if (!auto) {
                        val name = nameField.text.toString().trim()
                        if (name.isEmpty()) { showStatus("Nama wajib diisi untuk Password Master"); return@runOnUiThread }
                        LockerPrefs.setSession(this, "master")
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
                // Kalau isi kolom berubah selama dicek, cek ulang isi yang baru.
                if (result !is LockerManager.VerifyResult.Ok &&
                    cleanCode(passwordField.text.toString()) != input) scheduleAutoSubmit()
                when (result) {
                    is LockerManager.VerifyResult.Ok -> {
                        LockerPrefs.setSession(this, "${result.entry.id}|${result.entry.hash}")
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
        unlocked = true
        Toast.makeText(this, "Terbuka", Toast.LENGTH_SHORT).show()
        setResult(LockerManager.RESULT_UNLOCKED)
        if (intent.getBooleanExtra(EXTRA_RELAUNCH, false)) {
            packageManager.getLaunchIntentForPackage(packageName)?.let { startActivity(it) }
        }
        finish()
    }

    private fun setLoading(loading: Boolean) {
        checking = loading
        progress.visibility = if (loading) View.VISIBLE else View.GONE
        submitBtn.isEnabled = !loading
    }

    private fun showStatus(msg: String) { statusText.text = msg }

    override fun onDestroy() {
        handler.removeCallbacks(autoSubmit)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RELAUNCH = "relaunch"
        private const val CODE_LENGTH = 10
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onBackPressed() {
        // sengaja diabaikan: tidak boleh keluar dari lock screen tanpa password benar
    }
}
