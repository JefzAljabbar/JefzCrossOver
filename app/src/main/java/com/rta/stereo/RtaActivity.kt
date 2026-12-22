package com.rta.stereo

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** Layar JefzRTA utuh di dalam CrossOver: selalu landscape, tombol ⟳ membalik arahnya. */
class RtaActivity : ComponentActivity() {
    private val micPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { startEngine() }
    private var pendingExport: String? = null
    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            try { contentResolver.openOutputStream(uri)?.use { it.write((pendingExport ?: "").toByteArray()) }; Store.msg = "Export berhasil" }
            catch (t: Throwable) { Store.msg = "Export gagal" }
        }
        pendingExport = null
    }
    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { val txt = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }; if (txt != null) Store.importJson(txt) }
            catch (t: Throwable) { Store.msg = "Import gagal" }
        }
    }
    fun exportPreset(fileName: String, json: String) { pendingExport = json; exportLauncher.launch("$fileName.json") }
    fun importPreset() { importLauncher.launch(arrayOf("*/*")) }

    private fun startEngine() { Rta.setOn(this, true); Engine.start(null) }
    /** Mic (bukan rekam layar) hanya untuk kurva Out & Calib; EQ tetap jalan bila ditolak. */
    fun startAll() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startEngine()
        else micPerm.launch(Manifest.permission.RECORD_AUDIO)
    }
    fun stopAll() { Rta.setOn(this, false); Engine.stop() }

    private fun prefs() = getSharedPreferences("rta_app", MODE_PRIVATE)
    private fun orient() {
        requestedOrientation = if (prefs().getBoolean("rev", false)) ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    }
    fun rotate() { prefs().edit().putBoolean("rev", !prefs().getBoolean("rev", false)).apply(); orient() }

    private fun hideBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideBars() }
    override fun onStart() { super.onStart(); Engine.uiVisible = true; com.jefz.yt.RtaFeed.need("full", true) }
    override fun onStop() { super.onStop(); Engine.uiVisible = false; com.jefz.yt.RtaFeed.need("full", false); Store.saveNow() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        orient()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Rta.init(this)
        setContent { if (Gate.unlocked) App(this) else GateScreen() }
        window.decorView.post { if (Gate.unlocked && Rta.on(this)) startAll() }
    }
}
