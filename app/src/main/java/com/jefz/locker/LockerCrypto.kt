package com.jefz.locker

import java.security.MessageDigest

internal object LockerCrypto {

    /** Gabungkan 3 bagian ter-XOR jadi teks asli (interleave index%3). */
    private fun unxor(data: IntArray, key: IntArray): IntArray =
        IntArray(data.size) { i -> data[i] xor key[i % key.size] }

    private fun reinterleave(a: IntArray, b: IntArray, c: IntArray): String {
        val total = a.size + b.size + c.size
        val out = ByteArray(total)
        var ia = 0; var ib = 0; var ic = 0
        for (i in 0 until total) {
            out[i] = when (i % 3) {
                0 -> a[ia++].toByte()
                1 -> b[ib++].toByte()
                else -> c[ic++].toByte()
            }
        }
        return String(out, Charsets.UTF_8)
    }

    /** Rekonstruksi Master Password dari LockerSecrets*. Kosong jika belum ada bagian. */
    fun reconstructMasterPassword(): String {
        val a = unxor(LockerSecretsA.part, LockerKeys.buildCodeA)
        val b = unxor(LockerSecretsB.part, LockerKeys.buildCodeB)
        val c = unxor(LockerSecretsC.part, LockerKeys.buildCodeC)
        return reinterleave(a, b, c)
    }

    /** Rekonstruksi token Issues. Null kalau memang belum diisi (semua bagian kosong). */
    fun reconstructIssuesToken(): String? {
        if (LockerSecretsTokenA.part.isEmpty() &&
            LockerSecretsTokenB.part.isEmpty() &&
            LockerSecretsTokenC.part.isEmpty()
        ) return null
        val a = unxor(LockerSecretsTokenA.part, LockerKeysToken.buildCodeA)
        val b = unxor(LockerSecretsTokenB.part, LockerKeysToken.buildCodeB)
        val c = unxor(LockerSecretsTokenC.part, LockerKeysToken.buildCodeC)
        return reinterleave(a, b, c)
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
