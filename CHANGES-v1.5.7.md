# v1.5.7 (kaca mini player tumbuh jadi latar halaman video: satu elemen backdrop-filter live)
- Latar: ambient blur thumbnail (atas/bawah feed) seperti JefzYT; air biru terang dihapus; animasi air dimatikan (penyebab scroll patah).
- Mini player: kaca live di dalam halaman (backdrop-filter, sama dengan bubble nav); render bitmap 8x/detik dihapus (penyebab patah).
- Swipe: gerak jari dibaca native (dispatchTouchEvent) -> halus; panel peek untuk semua tab; JS hanya memulai.
- Kartu feed/watch: dideteksi dari struktur (a[href^=/watch] + gambar), tidak bergantung nama tag.
- You: spacer atas 44px; Koleksi: grid 2 kolom dari link playlist.
