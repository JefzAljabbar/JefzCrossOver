package com.jefz.locker

/**
 * Potongan-potongan ter-XOR dari rahasia (Master Password & token Issues).
 * Tidak ada string rahasia utuh di file ini — semua dalam bentuk angka
 * yang baru berarti setelah digabung ulang (lihat LockerCrypto.unscatter).
 *
 * Kalau mau GANTI Master Password atau token Issues:
 * buka admin-web/generate-secrets.html, isi teksnya, copy hasil Kotlin-nya,
 * tempel menggantikan blok terkait di bawah ini.
 */
internal object LockerSecretsA {
    // bagian ke-1 dari Master Password (index % 3 == 0), ter-XOR
    val part = intArrayOf(9, 84, 240, 31, 33)
}
internal object LockerSecretsB {
    // bagian ke-2 dari Master Password (index % 3 == 1), ter-XOR
    val part = intArrayOf(210, 5, 100, 153, 141)
}
internal object LockerSecretsC {
    // bagian ke-3 dari Master Password (index % 3 == 2), ter-XOR
    val part = intArrayOf(79, 173, 57, 163)
}
internal object LockerKeys {
    // kunci XOR per-bagian, disamarkan sebagai "kode versi/build"
    val buildCodeA = intArrayOf(90, 60, 145, 126, 18)
    val buildCodeB = intArrayOf(167, 100, 8, 241)
    val buildCodeC = intArrayOf(45, 195, 85, 144, 26)
}

/**
 * Token GitHub Issues (Issues:write ONLY). KOSONGKAN array di bawah
 * sampai Anda isi dengan hasil split token asli Anda lewat
 * generate-secrets.html. Selama masih kosong, fitur sinkron-ke-Issues
 * otomatis nonaktif (LockerManager akan skip tanpa error).
 */
internal object LockerSecretsTokenA {
    val part = intArrayOf(122, 143, 23, 122, 7, 196, 0, 241, 105, 162, 71, 243, 239, 236, 163, 123, 51, 189, 244, 114, 47, 205, 68, 205, 134, 144, 190, 186, 61, 175, 76)
}
internal object LockerSecretsTokenB {
    val part = intArrayOf(69, 249, 205, 120, 252, 199, 185, 175, 86, 48, 211, 150, 81, 20, 145, 110, 89, 152, 134, 230, 65, 55, 76, 148, 81, 29, 51, 51, 131, 177, 32)
}
internal object LockerSecretsTokenC {
    val part = intArrayOf(114, 4, 223, 188, 89, 224, 181, 188, 112, 26, 73, 44, 253, 60, 171, 211, 216, 206, 192, 79, 239, 250, 7, 141, 194, 56, 175, 220, 177, 139, 149)
}
internal object LockerKeysToken {
    val buildCodeA = intArrayOf(29, 231, 72, 14, 54, 138, 86, 197, 57, 209, 48, 172, 150, 216, 215, 56, 11, 252, 160, 24, 22, 155, 116, 139, 227, 255, 250, 141, 108, 154, 53)
    val buildCodeB = intArrayOf(44, 140, 189, 39, 189, 134, 248, 246, 53, 64, 176, 222, 26, 45, 166, 2, 59, 220, 214, 142, 0, 127, 117, 241, 96, 72, 102, 101, 215, 137, 20)
    val buildCodeC = intArrayOf(6, 102, 190, 141, 109, 171, 133, 240, 23, 124, 5, 95, 158, 127, 222, 186, 172, 155, 139, 36, 140, 205, 101, 181, 167, 111, 231, 234, 254, 248, 197)
}
