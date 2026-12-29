package com.rta.stereo

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** Layar JefzRTA utuh di dalam CrossOver: layar tetap potrait, isinya landscape, tombol ⟳ membalik arahnya. */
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

    private fun startEngine() { Rta.setOn(this, true); Rta.masterOn(this); if (Model.running) Engine.ensureMic() else Engine.start(null) }
    /** Mic (bukan rekam layar) hanya untuk kurva Out & Calib; EQ tetap jalan bila ditolak. */
    fun startAll() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startEngine()
        else micPerm.launch(Manifest.permission.RECORD_AUDIO)
    }
    fun stopAll() { Rta.setOn(this, false); Engine.stop() }

    private fun prefs() = getSharedPreferences("rta_app", MODE_PRIVATE)
    fun rotate() { Rot.rev = !Rot.rev; prefs().edit().putBoolean("rev", Rot.rev).apply() }

    private fun hideBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideBars() }
    override fun onStart() { super.onStart(); com.jefz.yt.RtaFeed.theme(); Rta.visible("full", true) }
    override fun onStop() { super.onStop(); Rta.visible("full", false); Store.saveNow() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Rot.rev = prefs().getBoolean("rev", false)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Rta.init(this)
        setContent { Rotated { App(this) } }
        window.decorView.post { if (Rta.on(this)) startAll() }
    }
}
