package com.jefz.locker

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Penyimpanan lokal. Nama file & key sengaja dibuat tidak mencolok
 * (bukan "jefzlocker_prefs" polos) supaya tidak langsung kelihatan
 * saat orang mengintip folder shared_prefs lewat file manager biasa.
 */
internal object LockerPrefs {
    private const val FILE = ".sysconf_cache_v2"
    private const val KEY_UNLOCKED = "flag_a1"
    private const val KEY_PENDING_EVENTS = "flag_a3"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun isUnlocked(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_UNLOCKED, false)

    fun setUnlocked(ctx: Context) {
        prefs(ctx).edit().putBoolean(KEY_UNLOCKED, true).apply()
    }

    fun lock(ctx: Context) {
        prefs(ctx).edit().putBoolean(KEY_UNLOCKED, false).apply()
    }

    /** Antrian event (pemakaian Master / kode terpakai) yang belum berhasil dikirim ke GitHub Issues. */
    fun queuePendingEvent(ctx: Context, title: String, body: String, label: String) {
        val arr = pendingEvents(ctx)
        val obj = JSONObject().put("title", title).put("body", body).put("label", label)
        arr.put(obj)
        prefs(ctx).edit().putString(KEY_PENDING_EVENTS, arr.toString()).apply()
    }

    fun pendingEvents(ctx: Context): JSONArray {
        val raw = prefs(ctx).getString(KEY_PENDING_EVENTS, null) ?: return JSONArray()
        return try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
    }

    fun savePendingEvents(ctx: Context, arr: JSONArray) {
        prefs(ctx).edit().putString(KEY_PENDING_EVENTS, arr.toString()).apply()
    }

    fun clearPendingEvents(ctx: Context) {
        prefs(ctx).edit().putString(KEY_PENDING_EVENTS, "[]").apply()
    }

    /** Identitas "siapa pemegang app ini sekarang". Default = LockerConfig.DEFAULT_OWNER_NAME. */
    fun currentOwner(ctx: Context): String =
        prefs(ctx).getString("flag_a4", null) ?: LockerConfig.DEFAULT_OWNER_NAME

    fun setCurrentOwner(ctx: Context, name: String) {
        prefs(ctx).edit().putString("flag_a4", name).apply()
    }
}
