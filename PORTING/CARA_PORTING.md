# Porting Tone Bass/Treble (Poweramp Equalizer build-1028)

Angka di bawah dibaca dari kode APK. Implementasinya ditulis sendiri; tidak ada kode/binary Poweramp yang disalin.

## Angka
| | Bass | Treble |
|---|---|---|
| Filter (RBJ orde 2) | Low-pass | High-pass |
| Frekuensi bawaan | 90 Hz | 10000 Hz |
| Q bawaan | 0.8 | 0.6 |
| Gain knob +100% | +22.5 dB | +15 dB |
| Gain knob -100% | -22.5 dB | -9.75 dB |

Rumus: `dB(f) = gainBass * |LP(f)| + gainTreble * |HP(f)|` (magnitudo linear filter, bukan dalam dB).

## RBJ
    w0 = 2*pi*f0/fs ; alpha = sin(w0)/(2*Q)
    LP: b = (1-cos)/2, 1-cos, (1-cos)/2
    HP: b = (1+cos)/2, -(1+cos), (1+cos)/2
    a = 1+alpha, -2cos, 1-alpha

## Limiter Poweramp
attack 0.000001 ms, release 75 ms (instance kedua 175 ms), ratio 50, threshold 0 dB, post gain 0.
Web Audio maksimal ratio 20, jadi di sini dipakai 20, release 75 ms, ditambah trim -1 dB.

## Cara pasang di aplikasi lain
1. Web Audio: muat `poweramp_tone.js`, lalu:

        var h = paToneIR({b:0.5, t:0.3, bf:90, bq:0.8, tf:10000, tq:0.6}, ctx.sampleRate);
        var buf = ctx.createBuffer(1, h.length, ctx.sampleRate); buf.getChannelData(0).set(h);
        var cv = ctx.createConvolver(); cv.normalize = false; cv.buffer = buf;
        source.connect(cv); cv.connect(next);

2. Android native: pakai hasil `paToneIR` sebagai koefisien FIR (port fungsinya ke Kotlin), atau isi gain tiap band
   DynamicsProcessing dengan `paToneDb(frekuensiBand)` seperti cara Poweramp Equalizer.
3. Urutan: mono -> reverb -> TONE -> crossover SubBass/MidHigh -> gain band -> limiter -> L/R.

## Beda dari aslinya
- Poweramp Equalizer menerapkan kurva lewat band DynamicsProcessing (bertangga). Di sini kurvanya kontinu (FIR fase minimum).
- Poweramp menol-kan sisa gain kecil (di bawah 5% gain atau 0.2 dB), yang membuat loncatan di kurva. Tidak ditiru.
- Rentang knob dianggap -100%..+100%.
- Belum diukur terhadap aplikasi asli di HP.
