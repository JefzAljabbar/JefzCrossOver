package com.jefz.locker

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Titik masuk utama. Panggil dari Activity pertama aplikasi:
 *
 *   override fun onCreate(savedInstanceState: Bundle?) {
 *       super.onCreate(savedInstanceState)
 *       LockerManager.guard(this) {
 *           setContentView(R.layout.activity_main)   // lanjut normal setelah terbuka
 *       }
 *   }
 *
 *   override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
 *       super.onActivityResult(requestCode, resultCode, data)
 *       if (LockerManager.isUnlockResult(requestCode, resultCode)) {
 *           setContentView(R.layout.activity_main)
 *       }
 *   }
 *
 * Kode (password) dari web Admin cuma bisa dipakai SEKALI: begitu
 * berhasil dipakai, app langsung lapor ke GitHub Issues, lalu sebuah
 * GitHub Actions workflow (otomatis, tanpa perlu Anda klik apa pun)
 * menandai kode itu "used" di licenses.json. Kode yang sama tidak
 * akan pernah bisa dipakai lagi di HP manapun setelah itu.
 */
object LockerManager {

    const val RESULT_UNLOCKED = Activity.RESULT_OK
    private const val REQ_CODE = 9231

    /** onUnlocked pakai Runnable (bukan lambda Kotlin) supaya gampang dipanggil dari Java juga. */
    @JvmStatic
    fun guard(activity: Activity, onUnlocked: Runnable) {
        if (LockerPrefs.isUnlocked(activity)) {
            onUnlocked.run()
            Thread { flushPendingEvents(activity) }.start()
        } else {
            val intent = Intent(activity, LockerLockActivity::class.java)
            activity.startActivityForResult(intent, REQ_CODE)
        }
    }

    @JvmStatic
    fun isUnlockResult(requestCode: Int, resultCode: Int): Boolean =
        requestCode == REQ_CODE && resultCode == RESULT_UNLOCKED

    // ===================== Verifikasi kode sekali-pakai ======================

    data class Entry(
        val id: String, val name: String, val hash: String,
        val salt: String, val used: Boolean
    )

    private fun fetchEntries(): List<Entry>? {
        val url = "https://raw.githubusercontent.com/${LockerConfig.REPO}/main/${LockerConfig.LICENSES_PATH}"
        // API GitHub lebih cepat ter-update daripada raw (cache +-5 menit).
        // Kalau API gagal (mis. kena limit), pakai raw sebagai cadangan.
        val api = "https://api.github.com/repos/${LockerConfig.REPO}/contents/${LockerConfig.LICENSES_PATH}?ref=main"
        val accept = "application/vnd.github.raw+json"
        val token = LockerCrypto.reconstructIssuesToken()
        // Pakai token dulu (limit 5000/jam), lalu tanpa token (60/jam per IP), terakhir raw.
        val text = (if (token != null) httpGet(api, accept, token) else null)
            ?: httpGet(api, accept) ?: httpGet(url) ?: return null
        val arr = JSONArray(text)
        val out = ArrayList<Entry>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                Entry(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    hash = o.optString("hash"),
                    salt = o.optString("salt"),
                    used = o.optBoolean("used", false)
                )
            )
        }
        return out
    }

    sealed class VerifyResult {
        data class Ok(val entry: Entry) : VerifyResult()
        object Wrong : VerifyResult()
        object NoNetwork : VerifyResult()
    }

    /** Cek password terhadap semua kode yang BELUM dipakai. Butuh internet (sekali-pakai = perlu cek pusat). */
    fun verifyCode(input: String): VerifyResult {
        val entries = try { fetchEntries() } catch (e: Exception) { null } ?: return VerifyResult.NoNetwork
        for (e in entries) {
            if (e.used) continue
            val hash = LockerCrypto.sha256Hex(input + e.salt)
            if (hash == e.hash) return VerifyResult.Ok(e)
        }
        return VerifyResult.Wrong
    }

    fun verifyMasterPassword(input: String): Boolean =
        input == LockerCrypto.reconstructMasterPassword()

    // ===================== Bakar kode setelah dipakai (+ pindah identitas) ======================

    /**
     * Dipanggil setelah kode berhasil diverifikasi. Rantai kepemilikan otomatis
     * maju: identitas lokal sebelumnya ("from") dicatat sebagai siapa yang
     * meneruskan, identitas baru jadi nama yang ditanam saat generate kode
     * ("to" = entry.name) — tanpa perlu edit apa pun di kode.
     */
    fun burnCode(ctx: Context, entry: Entry) {
        val fromOwner = LockerPrefs.currentOwner(ctx)
        val title = "[CODE-USED] id=${entry.id} from=${enc(fromOwner)} to=${enc(entry.name)} ts=${isoNow()}"
        val body = "Kode untuk \"${entry.name}\" dipakai; diteruskan dari: $fromOwner."
        sendOrQueue(ctx, title, body, "jefzlocker-code-used")
        LockerPrefs.setCurrentOwner(ctx, entry.name)
    }

    /**
     * Password Master dipakai: nama yang diketik cuma tercatat sebagai LOG
     * (siapa yang memakai), bukan jadi identitas baru — identitas lokal
     * selalu di-reset ke DEFAULT_OWNER_NAME (titik "akar"/developer).
     */
    fun recordMasterUsage(ctx: Context, nameTyped: String) {
        val currentBefore = LockerPrefs.currentOwner(ctx)
        val title = "[MASTER-SYNC] name=${enc(nameTyped)} current=${enc(currentBefore)} ts=${isoNow()}"
        val body = "Password Master dipakai, diisi nama: $nameTyped. Identitas app sebelum ini: $currentBefore."
        sendOrQueue(ctx, title, body, "jefzlocker-master-sync")
        LockerPrefs.setCurrentOwner(ctx, LockerConfig.DEFAULT_OWNER_NAME)
    }

    private fun sendOrQueue(ctx: Context, title: String, body: String, label: String) {
        val sent = tryCreateIssue(title, body, label)
        if (!sent) LockerPrefs.queuePendingEvent(ctx, title, body, label)
    }

    fun flushPendingEvents(ctx: Context) {
        val pending = LockerPrefs.pendingEvents(ctx)
        if (pending.length() == 0) return
        val stillPending = JSONArray()
        for (i in 0 until pending.length()) {
            val o = pending.getJSONObject(i)
            val ok = tryCreateIssue(o.optString("title"), o.optString("body"), o.optString("label"))
            if (!ok) stillPending.put(o)
        }
        LockerPrefs.savePendingEvents(ctx, stillPending)
    }

    private fun tryCreateIssue(title: String, body: String, label: String): Boolean {
        val token = LockerCrypto.reconstructIssuesToken() ?: return false
        return try {
            val url = URL("https://api.github.com/repos/${LockerConfig.REPO}/issues")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.doOutput = true
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            val payload = JSONObject()
                .put("title", title)
                .put("body", body)
                .put("labels", JSONArray().put(label))
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            conn.disconnect()
            code in 200..299
        } catch (e: Exception) { false }
    }

    private fun enc(s: String): String = Uri.encode(s)

    private fun isoNow(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date())
    }

    private fun httpGet(urlStr: String, accept: String? = null, token: String? = null): String? {
        return try {
            val conn = URL(urlStr).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.useCaches = false
            conn.setRequestProperty("Cache-Control", "no-cache")
            if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
            if (accept != null) conn.setRequestProperty("Accept", accept)
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            if (conn.responseCode !in 200..299) { conn.disconnect(); return null }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            text
        } catch (e: Exception) { null }
    }
}
