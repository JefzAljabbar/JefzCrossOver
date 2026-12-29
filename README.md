# JefzCrossOver

Aplikasi Android **native** (UI seperti JefzYT: tema Glass Blur Water, daftar kartu, pemutar, mini player, Shorts) dengan **jalur data lewat WebView**.

## Cara kerja
- **Data (Search, Home, Channel, Subscriptions, saran pencarian, komentar, info video):** WebView tersembunyi di `youtube.com`; panggilan InnerTube di-`fetch` dari dalam halaman itu (cookie/login WebView), lalu diurai native (`Web.java`, `Auth.java`).
- **Pemutaran video:** elemen `<video>` milik YouTube di WebView (`m.youtube.com/watch`). Kontrol (play/pause, seek, kecepatan, kualitas, zoom) native lewat `WebPlayer` (media3 `SimpleBasePlayer`), jadi notifikasi/MediaSession, mini player dan PiP memakai antarmuka `Player` biasa.
- Iklan: permintaan iklan diblokir + auto-skip. NewPipeExtractor & ExoPlayer tidak dipakai lagi.
- **J'EQ** (tab di antara You dan Subscriptions): crossover L/R, gain Low/High, limiter, volume master, blokir iklan. Engine audio (`assets/eq.js`) jalan di video WebView; pengaturan native (`EqActivity`).
- Login: tab You → Sign in with Google (WebView).

## Build
GitHub Actions (`.github/workflows/build.yml`), APK di Releases. Keystore tetap `jefz.keystore.b64` (applicationId `com.jefz.crossover`, bisa menimpa CrossOver lama).

## Keterbatasan
- Download offline dihapus (tidak ada URL stream langsung). Mini player menampilkan kontrol tanpa gambar video.
- Selector/skrip halaman YouTube (`PJS` di `Web.java`) bisa perlu disesuaikan bila YouTube mengubah halaman.

## Riwayat perubahan
(Tambahkan entri baru di bagian ini setiap update; tidak ada file CHANGES terpisah.)

### v2.0.0
- Ubah total dari WebView-overlay menjadi UI native; data & video tetap lewat WebView.
- Shorts: daftar via WebView, putar di WebView, geser atas/bawah.
- Sebelumnya (v1.5.7): kaca mini player sebagai latar halaman video, swipe native, kartu feed dari struktur DOM.

### v2.1.7
- Search: saran & riwayat kini murni dari akun (buka overlay pencarian YouTube seperti v1: klik tombol cari / `#searching`); riwayat lokal & saran publik tidak lagi dicampur saat login.
- Shorts: cookie akun disinkronkan + dicoba ulang sebelum cadangan; daftar/WebView siaga lama (mis. daftar tamu) dibuang saat login/logout.
- Home: tidak diubah (sudah dari akun).

### v2.1.8
- Search: riwayat akun (kotak kosong) kini dicoba lewat jalur akun langsung (InnerTube → WebView → OkHttp), baru overlay pencarian YouTube sebagai cadangan; bila semua gagal, alasannya tampil di bawah kotak cari.
- Video player: saat mini player ditarik jadi pemutar penuh, video langsung dibangunkan & diputar ulang setelah WebView dipindah (tidak lagi menunggu ±2 detik).

### v2.1.9
- Search: hanya riwayat pencarian akun (entri bertanda riwayat dari YouTube); saran umum, riwayat lokal & jalur tak bertanda dihapus saat login. Yang diketik menyaring riwayat akun.
- Mini → pemutar: PlayerActivity dibangun SELAGI animasi berjalan tanpa WebView (video tetap diputar di layar utama), lalu WebView dipindah sekali saat halaman siap.

### v2.1.10
- Search: riwayat akun diambil dari saran server untuk kotak kosong (jalur yang terbukti muncul); mengetik hanya menyaring riwayat akun itu (tanpa saran umum).

### v2.1.11
- Search: riwayat akun langsung tampil saat halaman dibuka (disimpan di perangkat, diperbarui dari YouTube; bila server tak memberi riwayat untuk kotak kosong, dikumpulkan dari awalan a–z). Mengetik: riwayat akun dulu, lalu saran global YouTube.

### v2.1.12
- Search: jalur saran memakai 3 alamat server (termasuk yang terbukti jalan); riwayat dimuat ulang otomatis bila WebView data belum siap saat halaman dibuka; mengetik tetap memuat riwayat akun bila simpanan kosong.

### v2.1.13
- Search: sumber utama = tampilan pencarian YouTube sendiri (dibuka dari beranda seperti v1): kotak kosong = riwayat akun, mengetik = riwayat akun + saran global persis urutan YouTube. Jalur server hanya cadangan. Riwayat disimpan untuk tampil instan.

### v2.1.14
- Search: dikembalikan ke cara v2.1.10 (riwayat akun muncul saat mengetik, tetap ada setelah dikosongkan) + coba ulang otomatis saat halaman dibuka.

### v2.1.39
- Font: SF Pro kini pasti terpakai. Penyebabnya `setTypeface(null, BOLD)` yang diam-diam jatuh ke Roboto Bold; diganti `Fonts.bold()` (file baru `Fonts.java`), ditambah penyapu `Fonts.watch()` di semua halaman + menu dropdown, di atas font tema.
- Warna: kartu komentar, channel, pill aksi, kartu feed, bubble kaca & menu dibuat lebih gelap (aksen hanya semburat tipis di tepi/isi), tidak lagi mencolok.
- Shorts: tampilan tembus ke status bar (termasuk poni) + blur live ikut sampai atas; tombol Quality tepat di bawah status bar, tombol Fullscreen di kanan Quality dengan tinggi sama. Fullscreen kini benar-benar bekerja (utuh dengan latar blur live ⇄ isi layar penuh), pilihan diingat.
- Shorts: ikon channel (avatar) + nama di bubble (ketuk = buka channel); tata letak caption/bubble/tombol dirapikan mengikuti tinggi status bar & bilah navigasi.
- Like: status suka & berlangganan diambil dari akun (bukan selalu "belum"), jumlah suka ikut berubah, gagal = dikembalikan; antrean tunggal supaya ketukan cepat tidak saling menimpa; Shorts kini benar-benar mengirim like ke akun (sebelumnya hanya lokal) dan sinkron dengan halaman video.
- Komentar Shorts: dropdown dari bawah ke atas (`CommentSheet.java`); tutup dengan geser ke bawah, ketuk area kosong, tombol X, atau Back.

### v2.1.40
- Shorts: semua elemen kini milik halamannya sendiri dan ikut ter-slide bersama videonya — tombol suka/komentar/bagikan, bubble channel, caption, dan slider durasi. Yang diam hanya baris atas (Back, kualitas, fullscreen).
- Shorts: tata letak mengikuti contoh — Back di kiri atas; Quality + Fullscreen di kanan atas; bubble channel di atas caption (kiri bawah); suka/komentar/bagikan di kanan bawah; slider durasi tipis di dasar (ketuk/seret untuk loncat posisi).
- Shorts: blur live kini terlihat juga di mode utuh (WebView & halaman video dibuat transparan; latar = thumbnail kabur → blur live per halaman).
- Shorts: ikon/bubble hanya diblur (tidak digelapkan, tidak ikut warna aksen); tombol suka aktif = bulat putih berikon gelap. Blur dihitung per halaman, tetap pas saat halaman bergeser.
- Shorts: thumbnail horizontal di depan video dihapus; saat buka/pindah video yang terlihat hanya latar kabur lalu video langsung main.

### v2.1.41
- Shorts: warna blur live asli (peredam gelap latar & gradasi bawah dibuang; gradasi atas dibuat tipis). Shorts tidak lagi mengubah aksen/latar global.
- Saat ada video biasa yang diputar: aksen dan latar seluruh app mengikuti halaman pemutar, termasuk Home (thumbnail video lalu blur live dari frame video, juga saat jadi mini player) dan halaman lain (Search, Channel, dll). Video berhenti = Home kembali ke latar thumbnail Home. Shorts dikecualikan.

### v2.1.42
- Shorts: blur live tidak lagi berkedip — frame hitam pekat (video belum/sedang memuat) diabaikan, frame dirata-ratakan dengan sebelumnya, peralihan warna 800 ms dan blur lebih halus (mode "calm" khusus Shorts; pemutar biasa tidak berubah selain mengabaikan frame hitam pekat).

### v2.1.49
- Search: hasil tidak lagi tertimpa saran; tombol cari + Enter; X membersihkan & fokus kembali; Back dari hasil kembali ke saran.

### v2.1.50
- Search: riwayat akun dipisah dari riwayat lokal (kunci simpanan baru) dan diambil dari 2 sumber paralel (saran server kotak kosong + Aktivitas Google), digabung tanpa menimpa. Lokal tidak lagi menghalangi pengambilan riwayat akun. Saat mengetik, entri bertanda riwayat dari server ikut tampil sebagai riwayat. Alasan kegagalan tampil di bawah kotak cari.
- Kartu koleksi: Mix, Album, dan playlist satu channel kini SATU gaya (kartu bertumpuk). Koleksi yang datang sebagai kartu video (gambar bertumpuk / playlistId di endpoint) dikenali sebagai koleksi; renderer gridPlaylist/compactPlaylist dibaca; thumbnail kosong diganti gambar video pembuka; lencana "Mix"/"Album"/"Playlist" mengikuti jenisnya (juga di baris horizontal).

### v2.1.51
- Autoplay: kini pendengar GLOBAL (`PlayerHolder`), bukan lagi milik PlayerActivity. Video selesai → langsung lanjut & putar walau app di latar / mini player / layar mati (butuh "Playing in background" aktif). Video berikutnya diambil tanpa layar (antrean/loop dihormati, daftar terkait ikut diperbarui, tidak memutar ulang video yang baru saja diputar, coba ulang bila jaringan putus sesaat, CPU dijaga bangun selama peralihan).
- Koleksi: hanya yang berjudul "Mix -" ("Album Mix -") yang tampil; album/single/EP/playlist lain disembunyikan di semua tempat (Beranda, Search, Channel, Subscriptions, video terkait, cache lama). Daftar playlist milik akun di tab You tetap utuh.
- Tarik ke mini player: hanya dari area video (tidak lagi dari seluruh halaman/daftar/komentar).
- Mini player/notifikasi → pemutar: ketuk mini kini memakai animasi yang sama dengan menarik (halus); dari notifikasi, WebView dipasang setelah animasi selesai dengan thumbnail sebagai penutup (tidak tersendat).
- Search: daftar rekomendasi dihapus. Kotak kosong = hanya riwayat akun (Aktivitas Google / WebView), tanpa riwayat lokal & saran umum. Mengetik: riwayat akun yang cocok di atas (awalan dulu), lalu riwayat dari server, lalu seluruh saran YouTube.

### v2.1.54
- Environmental Reverb (sebelum crossover) di J'EQ.
- Crossover tajam FIR (bisa dimatikan; IIR 96 dB/oktaf sebagai pilihan).
- Setelan J'EQ dikirim ke semua WebView; headroom limiter.

### v2.1.55
- **Tone** (kartu baru di bawah Volume): knob putar Bass & Treble (±15 dB) + Bass Freq (20–250 Hz) & Treble Freq (5–15 kHz), saklar "Tone aktif". Rak shelf Web Audio dipasang SESUDAH reverb dan SEBELUM crossover. Knob: putar, ketuk 2x = bawaan, tekan lama = ketik nilai. (Q tidak ada: shelf Web Audio tidak punya parameter Q.)
- **Kartu J'EQ**: tiap kartu punya ikon Reset (pojok kanan atas); Tone, Crossover, Reverb punya ikon tampil/sembunyi (bawaan: tersembunyi, hanya saklar utama yang tampil). Volume & Gain tanpa tampil/sembunyi. "Reset J'EQ" pindah ke kartu Volume sebagai **Reset Master** (dengan konfirmasi; tidak menyentuh blokir iklan & status tampil/sembunyi kartu).
- **Blokir iklan** pindah ke Settings (Block ads).
- **Channel Mode** (dropdown) menggantikan "Tukar kanal L/R": Normal, Swap, Mono. Mono = crossover tetap bekerja, lalu Low+High dijumlah ke kedua kanal (L = R). Setelan "tukar" lama otomatis terbaca sebagai Swap.
- **Reverb mati sendiri**: penyebab di kode — `buildReverb` berhenti lebih awal bila kunci IR sama, sehingga konvolver yang macet tidak pernah dibangun ulang walau saklar On/Off diputar (hanya berubah bila parameter diganti, mis. lewat Reset). Kini: Off = rantai dibongkar, On = konvolver baru; pengawas tiap 1 dtk (sinyal masuk ada tetapi konvolver diam 4 dtk → bangun ulang) + sambungan dipulihkan otomatis; konteks audio kembali "running" (mis. setelah app di latar) → reverb dibangun ulang; kegagalan membangun tidak lagi ditandai berhasil.


### v2.1.56
- Crossover tajam + limiter: filter tambahan sesudah limiter dibuang (membuat lubang ±16 dB di titik crossover saat L+R dijumlah / Mono).
- Slider **Kebocoran CrossOver** (0% = anti bocor, 100% = mono; bawaan 15%) di kartu Crossover.
- Limiter bawaan **Off**.
- Kartu Volume: ikon reset dihapus (Reset Master tetap). Semua reset kartu dan ketuk 2x knob kini minta konfirmasi.
- Memutar knob tidak lagi menggeser tab.
- Warna aksen berganti bertahap (900 ms) di semua halaman.

### v2.1.69
- Buka RTA penuh tidak lagi menghentikan video sejenak.

### v2.1.68
- Back / geser ke bawah dari pemutar di atas RTA: video tetap jalan, keluar RTA tampil miniPlayer.

### v2.1.67
- Perbaikan letupan saat masuk RTA penuh, dan video berhenti saat Back dari pemutar ke RTA.

### v2.1.66
- Perbaikan build ToneKnob. RTA mini asli (buka/tutup), layar tetap potrait dengan tampilan landscape, tab Calib dihapus, tema mengikuti aplikasi, tanpa miniPlayer di RTA.

### v2.1.65
- Ukuran APK dipangkas (R8), password RTA dihapus, ketuk 2x reset slider, popup bertema, preset lengkap (simpan/muat/hapus/import/export), volume tersinkron.

### v2.1.64
- JefzRTA asli ditanam utuh (tanpa izin rekam layar, tanpa FX). Tiruan RTA di Web Audio dibuang. Perbesar = layar RTA landscape.

### v2.1.63
- Hemat daya: latar air ~20 fps, WebView siaga tanpa mesin audio, blur/slider berhenti saat halaman tidak terlihat.

### v2.1.62
- Hemat daya: mesin audio tidur saat video diam; grafik RTA lebih ringan. Perbaikan: suara mentah sesaat di awal, PreAmp tanpa titik.

### v2.1.61
- RTA: meniru DynamicsProcessing JefzRTA (EQ 40 band per kanal sesudah CrossOver, lalu multiband, Enhance, limiter).

### v2.1.60
- RTA: kurva Low/High tampil; headroom otomatis anti-clipping; garis EQ dan angka dB.

### v2.1.59
- RTA: titik EQ tanpa batas (rumus Q sama dengan JefzRTA), import/export preset JefzRTA, multiband, peak hold, gaya & warna grafik.

### v2.1.58
- Kartu **RTA** di bawah Reverb: grafik In/Low/High tanpa izin rekam layar, EQ titik per jalur, Mixer, Band, Enhance, Preset. Layar penuh tetap potrait.

### v2.1.57
- Mini player tampil di semua halaman (Search, Channel, daftar, Settings) lewat `MiniBar.java`. Ini juga memperbaiki video terhenti saat Back dari pemutar ke halaman selain Home.
- Shorts di hasil pencarian jadi satu baris geser ke samping.
- Back di tampilan Queue menutup Queue dulu, baru Back berikutnya jadi mini player.
- Motion (`Motion.java`): ease-out, stagger 50 ms, tekan 0.96 + pegas, 200–300 ms, menu/panel/dialog muncul dari tombolnya.

### v2.1.70
- **Card Tone memakai mesin Tone ala Poweramp Equalizer build-1028** (`com/jefz/tone/`): bass = low-pass, treble = high-pass, `dB = knob × dB_maks × |H(f)|` (bass 22.5, treble 15), 300 band `DynamicsProcessing`, frame 4096, knob 0–100% (hanya boost).
- Bawaan: Bass 90 Hz Q 0.8, Treble 10 kHz Q 0.6, Smooth Gain On, Headroom −6 dB On, DVC Off. Limiter tanpa DVC: −3.5 dB, release 175 ms, rasio 768, stereo terhubung.
- **Routing Mono → CrossOver → R/L di `eq.js` tidak diubah.** Rak shelf lama dicabut. Tone kini diproses di DP global, sama rata untuk L dan R (linear, hasil kurvanya sama dengan sebelum crossover).
- DP global digabung dengan RTA: PreEQ 40 = kurva RTA, MBC = Enhance (mati bila Enhance Off), PostEQ 300 = Enhance + Tone. Tone tetap jalan walau RTA OFF.
- Mode DVC hanya meniru hitungan batas boost/limiter; pengatur volume DVC asli Poweramp tidak diporting.
- Selama Tone aktif, efeknya global (app lain ikut kena) dan limiter Tone menggantikan limiter RTA.

### v2.1.71 (menggantikan cara kerja Tone di v2.1.70)
- **Tone dipindah dari `DynamicsProcessing` ke jalur crossover (`eq.js`)**: Bass hanya SubBass, Treble hanya MidHigh, ikut Normal/Swap/Mono. Rumus dan angka kurva Poweramp tetap (FIR fase linear 8192 tap, tunda tambahan ±85 ms). Saat Crossover dimatikan, Tone ikut mati.
- **Limiter Web Audio dihapus**, diganti soft clip per channel (tanpa attack/release, transparan di bawah −3 dBFS, plafon −0,13 dBFS).
- **Headroom (0–18 dB, bawaan 6)** di kartu "Gain & headroom" menggantikan Smooth Gain, Headroom −6 dB, dan Mode DVC. Berlaku sama untuk kedua jalur.
- Kebocoran crossover diambil sebelum Tone, jadi boost tidak ikut bocor.
- `Engine.kt` RTA kembali seperti v2.1.69. Limiter RTA bawaan OFF (dimatikan sekali saat update, bisa dinyalakan lagi).
- EQ/Enhance RTA diproses **setelah** soft clip: kurva RTA yang dinaikkan masih bisa clipping.

### v2.1.72
- **Headroom tidak lagi memelankan suara** (0–12 dB, bawaan 6): gain mengikuti otomatis, yang diatur adalah seberapa awal puncak dibulatkan soft clip. Ukuran pada sinus 0 dBFS: THD ±3% (3 dB), ±5% (6 dB), ±6% (12 dB). Di bawah titik bulat suara tidak diubah. Bass/Treble tinggi pada lagu yang sudah keras tetap terdengar pecah.
- **Settings → Manual accent color**: aksen tidak dihitung dari video/thumbnail.
- **Settings → Background: animation & live update**: Off = animasi latar berhenti dan frame video tidak diambil.
- **Bawaan baru** (diterapkan sekali saat update): PiP Off, preload video Off, preload Shorts On; J'EQ Tone, Crossover, Reverb, RTA Off.
- **Tombol kunci** di tiap kartu J'EQ kecuali Volume master. Bawaan terkunci, terkunci lagi 30 detik setelah sentuhan terakhir di kartu itu.

### v2.1.73 — suara SubBass "di dalam pipa"
- Terukur di bawaan lama: **kebocoran 15% memasukkan mid/vokal ke SubBass pada −16 dB**, dan crossover tajam di 120 Hz berdengung ±89 ms.
- Bawaan baru (diterapkan sekali saat update): kebocoran 0%, Crossover tajam Off = Linkwitz-Riley 24 dB/oktaf (dengung ±13 ms, 500 Hz di SubBass −50 dB, jumlah L+R rata, tunda ±90 ms).
- "Crossover tajam" On tetap ada (brickwall) untuk dibandingkan.

### v2.1.74 — rapikan pemutaran dan RTA
- **Tidak berebut audio lagi:** video yang dijeda sistem (app lain, telepon, headset/Bluetooth lepas) tetap terjeda, tidak dipaksa play setelah 2 detik. Jeda sementara dilanjutkan sendiri bila sistem melanjutkannya.
- Halaman siaga (preload) dibisukan sejak awal dan tidak membuat mesin audio. Shorts yang dijeda app lain lanjut dengan satu ketukan.
- **RTA hanya bekerja di RTA Penuh:** mikrofon, meter/dominasi kanal, generator, autosave, dan loop gambar berhenti saat keluar (juga lewat tombol Home). Efek audio RTA tetap jalan.
- Lebih ringan: RTA penuh ±18 gbr/dtk (senyap 5), RTA mini ±12 gbr/dtk dan tanpa mikrofon (kurva Out hanya di RTA Penuh).
- Notifikasi media hanya diperbarui bila perlu.

### v2.1.75 — bass di bawah ±40 Hz tidak natural
- Terukur di v2.1.74 (eq.js di Chromium, sinus 40 Hz): soft clip bawaan memberi THD 3,6% pada sinyal keras, 20% pada Tone Bass 50%, 40% pada 100%. Nada 15–30 Hz lolos penuh ke speaker sub.
- **Subsonic filter** 24 dB/oktaf di jalur SubBass (bawaan 35 Hz, 0 = mati), di kartu Crossover.
- Soft clip diganti **limiter per kanal** (THD 40 Hz di bawah 0,7% pada uji yang sama). Slider Headroom dihapus.
- Reverb: masukan di-high-pass 150 Hz, bass tidak ikut bergema.
- RTA: frame DynamicsProcessing 10 ms → 40 ms; band sub multiband netral; Enhance (+7 dB di 40–80 Hz) dimatikan sekali saat update, bawaan baru Sub 2 dB / Punch 3 dB.

### v2.1.76 — semua frekuensi rendah dipertahankan
- Subsonic bawaan 35 Hz dari v2.1.75 dibatalkan. Kini **Potong bawah** (opsional, bawaan Mati); subsonic Enhance RTA juga bawaan 0.
- **Penjaga sub** (kartu Crossover, bawaan -8 dB): hanya bagian di bawah 45 Hz yang ditahan halus saat lebih keras dari batas. 0 = mati.
- Diukur di Chromium: pada level -18 dBFS selisih 10–200 Hz terhadap v2.1.74 = 0,00 dB; sinyal sangat keras: 30 Hz -2,3 dB, 40 Hz -0,6 dB, THD 30 Hz 3,7% → 0,3%.

### v2.1.77 — Hentakan Bass
- Slider **Hentakan Bass** (kartu Crossover, bawaan 60): hanya awal pukulan 45–160 Hz di jalur SubBass yang diangkat. Nada bertahan dan sub dalam tidak diubah.
- Level kedua kanal diturunkan sebagai ruang pukulan (3 dB di 60, 5 dB di 100).
- Diukur di Chromium: kick terhadap sisa nada +2,6 s/d +5,9 dB (60), +4,3 s/d +10 dB (100); dua nada berdenyut tetap bersih (di bawah -85 dB); nada tunggal 45/60/100 Hz tidak berubah.
- Jalur MidHigh ditunda 8 ms agar tetap sejajar.

### v2.1.78 — kurva In asli + Mixer Penuh (di atas v2.1.77)
- **Kurva In RTA** seperti JefzRTA asli: PCM penuh dari sumber video sebelum crossover/Tone/EQ, lewat FFT, attack/release dan peak hold asli (tanpa izin rekam layar, jadi hanya video di aplikasi ini).
- Tombol **Mixer Penuh** di sebelah RTA penuh. Strip SubBass dan MidHigh: meter, mute, solo, balik fase, gain, delay 0–20 ms, Bass/Treble, makeup, kompresor; de-esser di MidHigh. Hentakan Bass, Penjaga sub, Potong bawah juga ada di strip SubBass (satu nilai dengan kartu Crossover).
- Limiter, penjaga sub dan Hentakan Bass v2.1.77 tidak diubah. Saat semua fitur mixer mati, keluaran identik dengan v2.1.77.

### v2.1.79 — audit routing: jalur bersih
Diukur di Chromium (eq.js). Antar-kanal tidak saling memengaruhi; dua sumber "tertutup" ditemukan dan diperbaiki:
- **Hentakan Bass** menurunkan kedua kanal (MidHigh −3 dB di 60). Kini hanya jalur SubBass, bawaan 0.
- **Limiter** (release 400 ms) menekan bass 80–100 Hz sampai 2,5 dB saat sub keras. Kini opsional (**Limiter pengaman**, bawaan Mati).
- **Penjaga sub** bawaan Mati. Penjaga dan limiter tidak disambung sama sekali bila mati; tersisa pembulat puncak di atas −1 dBFS.
- Sekali saat update: Hentakan, penjaga, kebocoran dan nilai Mixer Penuh dikembalikan ke netral.
- Hasil bawaan: MidHigh 0,0 dB mulai 500 Hz; SubBass 30–60 Hz −0,5 dB ke atas; −6 dB per jalur di 120 Hz; jumlah L+R rata.

### v2.1.80
- **SubBass kembali seperti 2.1.78** (Hentakan 60, Penjaga sub −8, limiter): gelombang SubBass identik (selisih −91 dBFS). Ruang Hentakan hanya di SubBass; MidHigh tidak dilimit dan tidak diturunkan.
- **Slider SubBass/Vocal RTA tidak lagi menebak kanal dari mikrofon.** SubBass selalu ke jalur SubBass, Vocal ke jalur MidHigh (mengikuti Normal/Swap); Mono atau Crossover Off = kedua kanal.
- Sekali saat update: Hentakan, Penjaga sub dan saklar limiter kembali ke bawaan.
- Catatan: boost slider RTA diterapkan sesudah limiter; dinaikkan banyak bisa pecah.
