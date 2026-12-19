# JefzYT CrossOver v1.5.0

Performa / kehalusan
- Latar: hitam pekat statis (animasi air + ambient thumbnail yang bikin kedap-kedip dihapus).
- Hapus MutationObserver + interval berat (clearBg, pushBg, inset); overscroll WebView dimatikan (tidak "memanjang").
- Sentinel "loading lagi" saat scroll digeser 1800px ke atas -> konten berikutnya sudah dimuat sebelum sampai bawah; spinner disembunyikan.
- Video dibuka: kerangka (skeleton + thumbnail) muncul seketika; WebView pemutar dipakai ulang (video berikutnya = navigasi SPA, tanpa muat ulang).

Tema
- Kartu, chip, channel, komentar, tombol aksi, saran pencarian = bubble kaca seperti navigasi. Mini player transparan seperti bubble nav.
- Halaman video: latar = snapshot halaman di belakang yang di-blur; blur tetap ada & memudar halus saat ditarik jadi mini player.
- You & Subscriptions: header JefzYT (logo, nama, search, setting di You); konten mulai di bawah header. "Dapatkan Premium" dibuang. Koleksi playlist = grid 2 kolom.
- Splash: logo ikon + outline persegi bersudut (windowBackground, Android 12 splash, dan overlay di app).

Pemutar
- Video langsung berbunyi (unmute otomatis). Logo/search/tab YouTube di halaman video disembunyikan. Titik tiga di pemutar dibuang.
- Baris tombol: Like, Dislike, Share, Download, Mix, Save (titik tiga judul dibuang). Download = MP4/M4A langsung (best effort).
- Titik tiga di thumbnail -> popup kaca (Putar, Bagikan, Salin link, Simpan/lainnya).
- Judul dirapatkan ke pemutar.

Navigasi / gestur
- Nav bubble tidak lagi auto-hide. Swipe antar halaman mengikuti jari juga dari Shorts.
- Search di Beranda: tombol diperbaiki (fallback #searching), kolom teks fixed di atas, saran/riwayat = bubble per baris (isi tetap dari YouTube).
