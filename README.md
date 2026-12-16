# Jefz Crossover
Crossover Mid+High / Sub lewat satu HP -> Bluetooth ke soundsystem tanpa crossover hardware, dengan EQ/RTA/Tone/Enhance seperti JefzRTA (tanpa FX).

Alur: audio global (capture) -> mono -> crossover Linkwitz-Riley 24 dB/oct -> routing L/R (Normal / Swap / Mono / Senyap) -> volume app -> EQ per kanal (DynamicsProcessing) -> Bluetooth.

Persiapan sekali:
1. Opsi Developer -> aktifkan "Nonaktifkan volume absolut", sambung ulang Bluetooth.
2. Volume MEDIA = 0 (suara asli senyap). Volume ALARM HP = level acuan (0 dB volume app).
3. Pengaturan -> Aksesibilitas -> "Jefz Crossover - Tombol Volume" -> aktifkan (tombol volume fisik + panel kaca).
4. Tekan Start, izinkan rekam layar. Kalau In senyap: pause lalu play ulang YouTube.

Update tanpa uninstall: ditandatangani keystore tetap app/release.keystore (jangan dihapus dari repo).
Enhance bawaan OFF. Password awal sama seperti JefzRTA.

## Riwayat versi (1.0.<nomor build>)
- Terbaru: L/R diganti jalur Mid+High dan Sub+Bass; crossover FIR 50-1000 Hz, menyatu dengan EQ (luar jalur mati total); satu limiter yang bisa diatur; PreAmp/Gain diperbaiki; delay +-0,1 dtk; kompresor multiband Enhance belum tersedia.
