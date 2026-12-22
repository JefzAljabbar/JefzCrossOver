package com.jefz.locker

/**
 * ============================================================
 *  TIDAK ADA YANG PERLU DIEDIT LAGI TIAP PASANG MODUL INI
 * ============================================================
 *
 * Identitas "siapa pemegang app ini sekarang" TIDAK ditanam manual —
 * otomatis ikut Nama yang Anda masukkan saat Generate kode di web,
 * dan berubah sendiri tiap kali app ini dibuka pertama kali pakai
 * kode baru (lihat LockerPrefs.currentOwner / LockerManager.burnCode).
 *
 * DEFAULT_OWNER_NAME : identitas awal/"akar" (Anda sendiri sebagai
 *              developer) — dipakai sebelum ada kode yang pernah
 *              dipakai, DAN dipakai lagi sebagai titik reset setiap
 *              kali Password Master digunakan (apa pun nama yang
 *              diketik saat itu, itu cuma tercatat sebagai log,
 *              bukan jadi identitas baru).
 *              Contoh rantai: Jefz(Dev) > Teman A > Teman B > (pakai Master) > Jefz(Dev)
 *
 * REPO & Token Issues sudah ditanam permanen (JefzAljabbar/JefzLocker).
 */
object LockerConfig {
    const val DEFAULT_OWNER_NAME: String = "Jefz(Dev)"

    const val REPO: String = "JefzAljabbar/JefzLocker"
    const val LICENSES_PATH: String = "licenses.json"

    // Token Issues-only ada di LockerSecrets.kt (ter-split, bukan teks utuh, sudah terisi).
}
