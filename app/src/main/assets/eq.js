(function(){if(window.jzEq)return;
var S={enabled:false,chMode:0,freq:120,lowDb:0,highDb:0,headDb:6,leak:0,
  rvOn:false,rvRoom:0,rvHf:0,rvDecay:1651,rvRatio:0.97,rvLevel:13,rvDiff:0,rvDens:100,sharp:false,
  tnOn:false,paBass:0,paTreble:0,tnBassF:90,tnTrebleF:10000,paBassQ:0.8,paTrebleQ:0.6};
// Setelan terakhir disimpan di halaman, supaya WebView/halaman baru langsung memakai nilai yang benar.
function load(o){for(var k in S)if(typeof o[k]===typeof S[k])S[k]=o[k];}
try{load(JSON.parse(localStorage.getItem('jzEq'))||{})}catch(e){}
var A = { ctx: null, mono: null, lp: [], hp: [], lpOut: [], hpOut: [], lowG: null, highG: null, tone: null, out: null, lowT: null, highT: null, lowX: null, highX: null, wired: '', dry: null, wet: null, rv: null, irKey: '', irTimer: 0, split: null, anIn: null, anCv: null, rvBad: 0, rvAt: 0, wasRun: false, mode: null, fir: null, firT: 0, merger: null, n: 0 };

  // Crossover FIR "tajam" (brickwall, fase linear): redaman stopband FIR_ATT dB, zona transisi firWidth(fc) Hz.
  // Low + High = sinyal asli tertunda (jumlah rata), tetapi tiap band hampir tidak membawa isi band lawannya.
  var FIR_ATT = 96;            // dB (setara lantai 16-bit)
  var FIR_MAXTAPS = 16385;     // batas panjang kernel
  function firWidth(fc) { return Math.min(60, Math.max(20, fc * 0.25)); }

  function dbToG(db) { return Math.pow(10, db / 20); }

  // Crossover alami: Linkwitz-Riley 24 dB/oktaf (dua tahap Butterworth orde 2). Low + High rata, dengung sangat pendek.
  // Q biquad lowpass/highpass di Web Audio satuannya dB.
  function butter2(ctx, type) {
    var f = ctx.createBiquadFilter();
    f.type = type; f.Q.value = 20 * Math.log10(Math.SQRT1_2); f.frequency.value = S.freq;
    return [f];
  }

	
  // ---- Tone ala Poweramp Equalizer: dB = knob x dBmaks x |H(f)|. Bass (low-pass) di jalur SubBass, Treble (high-pass) di jalur MidHigh. ----
  var TONE_N = 8192;                 // FIR fase linear, tunda TONE_N/2, sama di kedua jalur
  function bq(hp, hz, q, fs) {
    var fc = hz < Math.floor(fs / 2) ? Math.max(hz, 0) : Math.floor(fs / 2) - 1, w = fc * 2 * Math.PI / fs, c = Math.cos(w),
      al = Math.sin(w) / (2 * Math.fround(q)), i = 1 / (al + 1), b0 = hp ? (c + 1) * 0.5 : (1 - c) * 0.5, b1 = hp ? -(c + 1) : 1 - c;
    return [b0 * i, b1 * i, b0 * i, c * -2 * i, (1 - al) * i];
  }
  function bqMag(f, fs, k) {
    var s = Math.sin(f * 2 * Math.PI / (2 * fs)), p = s * s, n = k[0] + k[1] + k[2], d = k[3] + 1 + k[4];
    var num = k[0] * 16 * k[2] * p * p + (n * n - (k[1] * k[2] + k[0] * 4 * k[2] + k[0] * k[1]) * 4 * p);
    var den = k[4] * 16 * p * p + (d * d - (k[3] * k[4] + (k[4] * 4 + k[3])) * 4 * p);
    return Math.sqrt(Math.max(num / den, 0));
  }
  function fft(re, im) {
    var n = re.length, i, j, t, len, p, m;
    for (i = 1, j = 0; i < n; i++) {
      for (m = n >> 1; j & m; m >>= 1) j ^= m;
      j ^= m;
      if (i < j) { t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
    }
    for (len = 2; len <= n; len <<= 1) for (p = 0; p < len / 2; p++) {
      var wr = Math.cos(-2 * Math.PI * p / len), wi = Math.sin(-2 * Math.PI * p / len);
      for (i = p; i < n; i += len) {
        j = i + len / 2;
        var vr = re[j] * wr - im[j] * wi, vi = re[j] * wi + im[j] * wr;
        re[j] = re[i] - vr; im[j] = im[i] - vi; re[i] += vr; im[i] += vi;
      }
    }
  }
  function toneKernel(knob, maxDb, hp, hz, q, fs) {
    var N = TONE_N, re = new Float64Array(N), im = new Float64Array(N), out = new Float32Array(N), k = bq(hp, hz, q, fs);
    var g = Math.max(0, Math.min(100, knob)) / 100 * maxDb, gate = Math.max(g / 20, 0.2);
    for (var i = 0; i <= N / 2; i++) {
      var v = g * bqMag(i * fs / N, fs, k);
      re[i] = re[(N - i) % N] = dbToG(v > gate ? v : 0);
    }
    fft(re, im);
    for (var n = 0; n < N; n++) out[n] = re[(n + N / 2) % N] / N * (0.5 - 0.5 * Math.cos(2 * Math.PI * n / N));
    return out;
  }
  function tonePath(ctx) {
    var t = { inp: ctx.createGain(), out: ctx.createGain(), dly: ctx.createDelay(1), cur: null, key: '' };
    t.dly.delayTime.value = TONE_N / 2 / ctx.sampleRate;   // jalur kebocoran tetap sejajar waktu
    return t;
  }
  function toneUpdate() {
    if (!A.ctx) return;
    var fs = A.ctx.sampleRate;
    for (var i = 0; i < 2; i++) (function (hp) {
      var t = A.tone[hp], knob = S.tnOn ? (hp ? S.paTreble : S.paBass) : 0,
        hz = hp ? S.tnTrebleF : S.tnBassF, q = hp ? S.paTrebleQ : S.paBassQ, key = [knob, hz, q].join();
      if (t.key === key) return;
      t.key = key;
      var c = A.ctx.createConvolver(), g = A.ctx.createGain(), old = t.cur, now = A.ctx.currentTime;
      c.normalize = false; c.channelCount = 1; c.channelCountMode = 'explicit';
      var buf = A.ctx.createBuffer(1, TONE_N, fs);
      buf.getChannelData(0).set(toneKernel(knob, hp ? 15 : 22.5, !!hp, Math.round(hz), q, fs));
      c.buffer = buf;
      t.inp.connect(c); c.connect(g); g.connect(t.out);
      t.cur = { c: c, g: g };
      if (!old) return;
      // konvolver baru butuh TONE_N sampel untuk terisi, baru dipindah (tanpa celah suara)
      var at = now + TONE_N / fs;
      g.gain.setValueAtTime(0, now); g.gain.setValueAtTime(0, at); g.gain.linearRampToValueAtTime(1, at + 0.05);
      old.g.gain.setValueAtTime(1, at); old.g.gain.linearRampToValueAtTime(0, at + 0.05);
      setTimeout(function () { try { t.inp.disconnect(old.c); old.c.disconnect(); old.g.disconnect(); } catch (e) {} }, 600);
    })(i);
  }

  // Soft clip per channel (pengganti limiter): tanpa attack/release. Headroom = mulai dibulatkan sekian dB di bawah 0 dBFS;
  // level tidak diturunkan (gain otomatis mengikuti), di bawah titik itu suara tidak diubah.
  function softClip(ctx) {
    var pre = ctx.createGain(); pre.gain.value = 1 / 8;
    return { inp: pre, out: ctx.createGain(), ws: null };
  }
  function setClip() {
    var head = Math.max(0, Math.min(12, S.headDb));
    if (!A.clip || A.clipHead === head) return;
    A.clipHead = head;
    var K = Math.min(0.97, dbToG(-head)), C = 0.985, n = 65536, c = new Float32Array(n + 1);
    for (var i = 0; i <= n; i++) {
      var x = (i / n * 2 - 1) * 8, a = Math.abs(x);
      c[i] = a <= K ? x : (x < 0 ? -1 : 1) * (K + (C - K) * Math.tanh((a - K) / (C - K)));
    }
    A.clip.forEach(function (sc) {
      var ws = A.ctx.createWaveShaper(); ws.curve = c;       // tanpa oversample: tidak ada overshoot di atas 0 dBFS
      sc.inp.disconnect(); if (sc.ws) sc.ws.disconnect();
      sc.inp.connect(ws); ws.connect(sc.out); sc.ws = ws;
    });
  }

  function ensureGraph() {
    if (A.ctx) return A.ctx;
    var AC = window.AudioContext || window.webkitAudioContext;
    if (!AC) return null;
    var ctx = new AC({ latencyHint: 'playback' });
    A.ctx = ctx;
    var mono = ctx.createGain();
    mono.channelCount = 1; mono.channelCountMode = 'explicit'; mono.channelInterpretation = 'speakers';
    A.mono = mono;
    A.lp = butter2(ctx, 'lowpass'); A.hp = butter2(ctx, 'highpass');
    A.lpOut = butter2(ctx, 'lowpass'); A.hpOut = butter2(ctx, 'highpass');
    // Reverb dipasang SEBELUM crossover: ekor gema ikut dipisah, jadi tidak bocor antar kanal.
    A.dry = ctx.createGain(); A.wet = ctx.createGain(); A.wet.gain.value = 0;
    var bus = ctx.createGain();
    A.bus = bus; mono.connect(A.dry); A.dry.connect(bus);
    A.split = ctx.createGain();
    bus.connect(A.split);
    // Pengawas reverb: bandingkan sinyal masuk (mono) dengan keluaran konvolver.
    A.anIn = ctx.createAnalyser(); A.anIn.fftSize = 2048; mono.connect(A.anIn);
    A.anCv = ctx.createAnalyser(); A.anCv.fftSize = 2048;
    // Konteks kembali 'running' (mis. setelah app di latar / fokus audio hilang): bangun ulang reverb dari nol.
    ctx.onstatechange = function () {
      if (ctx.state !== 'running') return;
      if (A.wasRun) buildReverb(true);
      A.wasRun = true;
    };
    A.wasRun = ctx.state === 'running';
    A.lowG = ctx.createGain(); A.highG = ctx.createGain();
    A.lp[0].connect(A.lowG); A.hp[0].connect(A.highG);
    A.tone = [tonePath(ctx), tonePath(ctx)];
    A.lowT = ctx.createGain(); A.highT = ctx.createGain();
    A.lpOut[0].connect(A.lowT); A.hpOut[0].connect(A.highT);
    A.lowX = ctx.createGain(); A.highX = ctx.createGain(); // kebocoran ke kanal seberang
    A.lowX.gain.value = A.highX.gain.value = S.leak / 100;
    // Sadapan kurva In RTA: sumber mentah (sebelum crossover/Tone), kiri dan kanan.
    A.tapIn = ctx.createGain(); A.tapIn.channelCount = 2; A.tapIn.channelCountMode = 'explicit';
    var tsp = ctx.createChannelSplitter(2); A.tapIn.connect(tsp);
    A.tapL = ctx.createAnalyser(); A.tapR = ctx.createAnalyser(); A.tapL.fftSize = A.tapR.fftSize = 32768;
    tsp.connect(A.tapL, 0); tsp.connect(A.tapR, 1);
    A.bufL = new Float32Array(32768); A.bufR = new Float32Array(32768);
    A.merger = ctx.createChannelMerger(2);
    var sp = ctx.createChannelSplitter(2);
    A.out = ctx.createChannelMerger(2);
    A.merger.connect(sp);
    A.clip = []; A.clipHead = null;
    for (var ch = 0; ch < 2; ch++) { var sc = softClip(ctx); A.clip.push(sc); sp.connect(sc.inp, ch); sc.out.connect(A.out, 0, ch); }
    A.out.connect(ctx.destination);
    wire(); params(); reverbOut(); buildReverb();
    return ctx;
  }

  function wireBand(G, out, last, idxs, X, T) {
    G.disconnect(); last.disconnect(); X.disconnect(); T.out.disconnect(); T.dly.disconnect();
    // Mode tajam: FIR sudah memisahkan, filter tambahan tidak dipakai (dulu membuat lubang di titik crossover saat L+R dijumlah).
    G.connect(S.sharp ? last : out[0]);
    last.connect(T.inp);
    for (var i = 0; i < idxs.length; i++) T.out.connect(A.merger, 0, idxs[i]);
    // Kebocoran diambil SEBELUM tone: boost Bass/Treble tidak ikut bocor ke kanal seberang.
    if (idxs.length < 2) { last.connect(T.dly); T.dly.connect(X); X.connect(A.merger, 0, 1 - idxs[0]); } // Mono sudah ke dua kanal
  }
  // Bessel I0 untuk jendela Kaiser
  function i0(x) { var q = x * x / 4, s = 1, t = 1, k = 1; while (k < 300) { t *= q / (k * k); s += t; if (t < 1e-14 * s) break; k++; } return s; }

  // Kernel FIR komplementer: low = windowed-sinc (Kaiser), high = delta - low. DC low = 1 tepat, DC high = 0 tepat.
  function firKernels(fc, fs, dfHz, attDb, maxTaps) {
    var beta = 0.1102 * (attDb - 8.7);
    var dw = 2 * Math.PI * dfHz / fs;
    var n = Math.ceil((attDb - 8) / (2.285 * dw));
    if (n % 2) n++;
    if (n > maxTaps - 1) n = (maxTaps - 1) - ((maxTaps - 1) % 2);
    var M = n / 2, N = n + 1, wc = 2 * Math.PI * fc / fs, lp = new Float64Array(N), sum = 0, m, x, w, i;
    var i0b = i0(beta);
    for (i = 0; i < N; i++) {
      m = i - M; x = m / M;
      w = i0(beta * Math.sqrt(Math.max(0, 1 - x * x))) / i0b;
      lp[i] = (m === 0 ? wc / Math.PI : Math.sin(wc * m) / (Math.PI * m)) * w;
      sum += lp[i];
    }
    var L = new Float32Array(N), H = new Float32Array(N);
    for (i = 0; i < N; i++) { lp[i] /= sum; L[i] = lp[i]; H[i] = -lp[i]; }
    H[M] += 1;
    return { low: L, high: H };
  }

  // Impulse response buatan: noise meluruh; HF punya waktu luruh sendiri (HF Damping).
  function makeIR(ctx) {
    var fs = ctx.sampleRate, t60 = S.rvDecay / 1000, t60h = t60 * S.rvRatio;
    var n = Math.floor(fs * Math.min(10, Math.max(t60, t60h)));
    var buf = ctx.createBuffer(1, n, fs), d = buf.getChannelData(0);
    var seed = 12345, lp = 0, e = 0, a = 1 - Math.exp(-2 * Math.PI * 5000 / fs);
    function rnd() { seed = (seed * 16807) % 2147483647; return seed / 2147483647; }
    // Diffusion rendah = pantulan renggang (terasa butiran), 100 = rata. Density mengatur kerapatan dasarnya.
    var base = (600 + 40 * S.rvDens) / fs, df = S.rvDiff / 100, p = base + (1 - base) * df * df;
    var amp = 1 / Math.sqrt(p), hf = dbToG(S.rvHf), fade = fs * 0.005;
    for (var i = 0; i < n; i++) {
      var x = rnd() < p ? (rnd() * 2 - 1) * amp : 0;
      lp += a * (x - lp);
      var t = i / fs;
      var v = lp * Math.exp(-6.9078 * t / t60) + (x - lp) * hf * Math.exp(-6.9078 * t / t60h);
      if (i < fade) v *= i / fade;
      d[i] = v; e += v * v;
    }
    var k = 1 / Math.sqrt(e || 1); // energi dinormalkan, level diatur A.wet
    for (var j = 0; j < n; j++) d[j] *= k;
    return buf;
  }
  // Sambungan rantai reverb (connect pada pasangan yang sama berulang itu aman: diabaikan).
  function rvLink() {
    if (!A.ctx || !A.rv) return;
    try { A.mono.connect(A.rv.cv); A.rv.cv.connect(A.rv.g); A.rv.g.connect(A.wet); A.rv.cv.connect(A.anCv); } catch (e) {}
  }
  function rvRetire() {
    var old = A.rv; A.rv = null; A.irKey = '';
    if (!old) return;
    try { var t = A.ctx.currentTime; old.g.gain.cancelScheduledValues(t); old.g.gain.setValueAtTime(old.g.gain.value, t); old.g.gain.linearRampToValueAtTime(0, t + 0.05); } catch (e) {}
    setTimeout(function () {
      try { A.mono.disconnect(old.cv); } catch (e) {} try { old.cv.disconnect(); } catch (e) {} try { old.g.disconnect(); } catch (e) {}
    }, 300);
  }
  // force=true: selalu bangun konvolver BARU. Reverb mati = rantai dibongkar; menyala lagi = rantai segar.
  function buildReverb(force) {
    if (!A.ctx) return;
    if (!S.rvOn) { rvRetire(); return; }
    var key = [S.rvDecay, S.rvRatio, S.rvHf, S.rvDiff, S.rvDens].join();
    if (A.rv && !force && A.irKey === key) { rvLink(); return; }   // sama: cukup pastikan sambungan utuh
    var ctx = A.ctx, t = ctx.currentTime, cv = null, g = null;
    try {
      cv = ctx.createConvolver(); cv.normalize = false; cv.buffer = makeIR(ctx);
      g = ctx.createGain();
      A.mono.connect(cv); cv.connect(g); g.connect(A.wet); cv.connect(A.anCv);
    } catch (e) {   // gagal: jangan dianggap berhasil, dicoba lagi pada putaran pengawas berikutnya
      try { if (cv) { A.mono.disconnect(cv); cv.disconnect(); } } catch (e2) {}
      A.irKey = ''; return;
    }
    var old = A.rv;
    A.irKey = key; A.rv = { cv: cv, g: g }; A.rvBad = 0;
    g.gain.setValueAtTime(0, t); g.gain.linearRampToValueAtTime(1, t + (old ? 0.15 : 0.05));
    if (old) { // silang halus supaya tidak klik
      old.g.gain.cancelScheduledValues(t); old.g.gain.setValueAtTime(old.g.gain.value, t); old.g.gain.linearRampToValueAtTime(0, t + 0.15);
      setTimeout(function () { try { A.mono.disconnect(old.cv); } catch (e) {} try { old.cv.disconnect(); } catch (e) {} try { old.g.disconnect(); } catch (e) {} }, 400);
    }
  }
  // Pengawas (tiap 1 dtk): ada sinyal masuk tetapi konvolver diam terus beberapa detik = macet -> bangun ulang.
  function rvWatch() {
    if (!A.ctx || A.ctx.state !== 'running' || !S.rvOn) { A.rvBad = 0; return; }
    if (!A.rv) { buildReverb(true); return; }
    rvLink();
    var vs = document.getElementsByTagName('video'), play = false, i;
    for (i = 0; i < vs.length; i++) if (vs[i].__jcSrc && !vs[i].paused && !vs[i].ended) play = true;
    if (!play) { A.rvBad = 0; return; }
    function peak(an) { var b = new Float32Array(an.fftSize), m = 0, k; an.getFloatTimeDomainData(b); for (k = 0; k < b.length; k++) { var a = Math.abs(b[k]); if (a > m) m = a; } return m; }
    var pin = peak(A.anIn), pcv = peak(A.anCv);
    if (pin > 0.002 && pcv < 1e-8) A.rvBad++; else A.rvBad = 0;
    if (A.rvBad >= 4 && Date.now() - A.rvAt > 5000) { A.rvAt = Date.now(); buildReverb(true); }
  }
  function reverbOut() {
    A.wet.disconnect();
    A.wet.connect(S.enabled ? A.bus : A.ctx.destination);
  }

  // Channel Mode. 0 Normal: low (sub+bass) -> R (index 1), mid/high -> L (index 0).
  // 1 Swap: kebalikannya. 2 Mono: crossover tetap bekerja, lalu low+high dijumlah ke KEDUA kanal (L = R).
  function wire() {
    var key = S.chMode + '|' + S.sharp;
    if (A.wired === key) return; // jangan bongkar sambungan saat slider digeser (bunyi klik)
    A.wired = key;
    var lo = S.chMode === 2 ? [0, 1] : [S.chMode === 1 ? 0 : 1];
    var hi = S.chMode === 2 ? [0, 1] : [S.chMode === 1 ? 1 : 0];
    wireBand(A.lowG, A.lpOut, A.lowT, lo, A.lowX, A.tone[0]);
    wireBand(A.highG, A.hpOut, A.highT, hi, A.highX, A.tone[1]);
  }
  // ---- FIR tajam: dibangun ulang (dengan crossfade) saat frekuensi berubah ----
  function firBuild() {
    var ctx = A.ctx, fs = ctx.sampleRate, fc = S.freq;
    var k = firKernels(fc, fs, firWidth(fc), FIR_ATT, FIR_MAXTAPS);
    function conv(kern) {
      var c = ctx.createConvolver();
      c.normalize = false;                         // harus sebelum buffer: tanpa normalisasi gain
      c.channelCount = 1; c.channelCountMode = 'explicit';
      var b = ctx.createBuffer(1, kern.length, fs);
      b.getChannelData(0).set(kern);
      c.buffer = b;
      return c;
    }
    var lc = conv(k.low), hc = conv(k.high), lg = ctx.createGain(), hg = ctx.createGain();
    A.split.connect(lc); A.split.connect(hc);
    lc.connect(lg); hc.connect(hg);
    lg.connect(A.lowG); hg.connect(A.highG);
    var t = ctx.currentTime;
    lg.gain.setValueAtTime(0, t); hg.gain.setValueAtTime(0, t);
    lg.gain.linearRampToValueAtTime(1, t + 0.06); hg.gain.linearRampToValueAtTime(1, t + 0.06);
    return { key: fc + '@' + fs, lc: lc, hc: hc, lg: lg, hg: hg };
  }
  function firRetire(s) {
    if (!s) return;
    var t = A.ctx.currentTime;
    try { s.lg.gain.cancelScheduledValues(t); s.hg.gain.cancelScheduledValues(t);
      s.lg.gain.setValueAtTime(s.lg.gain.value, t); s.hg.gain.setValueAtTime(s.hg.gain.value, t);
      s.lg.gain.linearRampToValueAtTime(0, t + 0.06); s.hg.gain.linearRampToValueAtTime(0, t + 0.06); } catch (e) {}
    setTimeout(function () {
      try { A.split.disconnect(s.lc); } catch (e) {} try { A.split.disconnect(s.hc); } catch (e) {}
      try { s.lc.disconnect(); s.hc.disconnect(); s.lg.disconnect(); s.hg.disconnect(); } catch (e) {}
    }, 200);
  }
  function firUpdate() {
    if (!A.ctx || !S.sharp) return;
    var key = S.freq + '@' + A.ctx.sampleRate;
    if (A.fir && A.fir.key === key) return;
    clearTimeout(A.firT);
    function go() {
      A.firT = 0;
      if (!A.ctx || !S.sharp) return;
      try { var n = firBuild(), o = A.fir; A.fir = n; firRetire(o); }
      catch (e) { S.sharp = false; wire(); params(); }   // gagal membangun FIR -> otomatis ke IIR LR4
    }
    if (A.fir) A.firT = setTimeout(go, 150); else go();   // geser slider: tunggu sampai berhenti
  }
  function applyMode() {
    if (!A.ctx) return;
    if (A.mode !== S.sharp) {
      A.mode = S.sharp;
      try { A.split.disconnect(A.lp[0]); } catch (e) {} try { A.split.disconnect(A.hp[0]); } catch (e) {}
      if (!S.sharp) {
        clearTimeout(A.firT); A.firT = 0;
        A.split.connect(A.lp[0]); A.split.connect(A.hp[0]);
        firRetire(A.fir); A.fir = null;
      }
    }
    if (S.sharp) firUpdate();
  }

  function params() {
    if (!A.ctx) return;
    var t = A.ctx.currentTime;
    A.lp.concat(A.hp, A.lpOut, A.hpOut).forEach(function (n) { n.frequency.setTargetAtTime(S.freq, t, 0.02); });
    var k = Math.max(0, Math.min(1, S.leak / 100)); // 0 = anti bocor, 1 = mono (L = R)
    A.lowX.gain.setTargetAtTime(k, t, 0.02); A.highX.gain.setTargetAtTime(k, t, 0.02);
    applyMode();
    A.lowG.gain.setTargetAtTime(dbToG(S.lowDb), t, 0.02);
    A.highG.gain.setTargetAtTime(dbToG(S.highDb), t, 0.02);
    // Room + Reverb Level; -19 dB = kalibrasi supaya 0/+13 menghasilkan wet sekitar -6 dB.
    A.wet.gain.setTargetAtTime(S.rvOn && S.rvRoom > -90 ? dbToG(S.rvRoom + S.rvLevel - 19) : 0, t, 0.02);
    A.dry.gain.value = S.enabled ? 1 : 0;
    setClip();
    clearTimeout(A.tnTimer); if (!A.tone[0].cur) toneUpdate(); else A.tnTimer = setTimeout(toneUpdate, 90);
  }

  function route(src) {
    try { src.disconnect(); } catch (e) {}
    src.connect(A.tapIn);
    if (S.enabled) { src.connect(A.mono); return; }
    src.connect(A.ctx.destination);
    if (S.rvOn) src.connect(A.mono); // crossover mati: suara asli tetap stereo, reverb ditambahkan
  }
  function routeAll() {
    var vs = document.getElementsByTagName('video');
    for (var i = 0; i < vs.length; i++) if (vs[i].__jcSrc) route(vs[i].__jcSrc);
  }

  function hook(v) {
    if (v.__jcSrc || v.__jcFail) return;
    var cs = v.currentSrc || v.src || '';
    if (cs && cs.indexOf('blob:') !== 0) return; // non-MSE lintas-origin akan jadi bisu bila di-hook
    try { v.__jcSrc = A.ctx.createMediaElementSource(v); A.n++; route(v.__jcSrc); } catch (e) { v.__jcFail = true; }
  }

  function playing() { var vs = document.getElementsByTagName('video'), i; for (i = 0; i < vs.length; i++) if (!vs[i].paused && !vs[i].ended) return true; return false; }
  // Kurva In RTA seperti JefzRTA asli: PCM mentah dari sumber (hanya sampel baru), FFT-nya dihitung di native.
  // Hasil: "base64(int16 mono 48 kHz)|puncakKiri|puncakKanan".
  window.jzRta = function () {
    A.needT = Date.now();
    if (!A.tapL) { tryHook(); return null; }
    if (A.ctx.state !== 'running' || !playing()) { A.rtaT = 0; return null; }
    var now = A.ctx.currentTime, sr = A.ctx.sampleRate, L = A.bufL, R = A.bufR, i;
    if (!A.rtaT || now - A.rtaT > 0.6) A.rtaT = now - 0.05;
    var n = Math.min(L.length, Math.round((now - A.rtaT) * sr));
    if (n < 128) return null;
    A.rtaT += n / sr;
    A.tapL.getFloatTimeDomainData(L); A.tapR.getFloatTimeDomainData(R);
    var st = L.length - n, m = Math.round(n * 48000 / sr), out = new Int16Array(m), pl = 0, pr = 0;
    for (i = st; i < L.length; i++) { pl = Math.max(pl, Math.abs(L[i])); pr = Math.max(pr, Math.abs(R[i])); }
    for (i = 0; i < m; i++) {
      var x = st + i * sr / 48000, k = Math.floor(x), f = x - k, k2 = Math.min(k + 1, L.length - 1);
      var v = ((L[k] + R[k]) * (1 - f) + (L[k2] + R[k2]) * f) * 0.5;
      out[i] = Math.max(-32767, Math.min(32767, Math.round(v * 32767)));
    }
    var u = new Uint8Array(out.buffer), t = '';
    for (i = 0; i < u.length; i += 8192) t += String.fromCharCode.apply(null, u.subarray(i, i + 8192));
    return btoa(t) + '|' + pl.toFixed(5) + '|' + pr.toFixed(5);
  };
  function tryHook() {
    if (!S.enabled && !S.rvOn && !(Date.now() - (A.needT || 0) < 2000)) return;   // RTA tampil: tetap disadap walau Crossover Off
    if (window.jz && window.jz.hold) return;   // halaman siaga: tidak membuat mesin audio (hemat CPU)
    var vs = document.getElementsByTagName('video');
    if (!vs.length) return;
    if (!A.ctx && !playing()) return;
    if (!ensureGraph()) return;
    if (A.ctx.state !== 'running' && playing()) { A.ctx.resume().then(tryHook, function () {}); return; }
    for (var i = 0; i < vs.length; i++) hook(vs[i]);
  }

  ['touchstart', 'click', 'keydown'].forEach(function (n) { document.addEventListener(n, tryHook, { capture: true, passive: true }); });
  ['play', 'playing', 'loadedmetadata'].forEach(function (n) { document.addEventListener(n, tryHook, true); });
  setInterval(function () {
    tryHook();
    try { rvWatch(); } catch (e) {}
    if (!A.ctx) return;
    A.still = playing() ? 0 : (A.still || 0) + 1;
    if (A.still >= 5 && A.ctx.state === 'running') { A.wasRun = false; A.ctx.suspend(); }
    else if (!A.still && A.ctx.state !== 'running') A.ctx.resume().catch(function () {});
  }, 1000);

  
window.jzEq=function(str){try{var was=S.enabled+'|'+S.rvOn,wasRv=S.rvOn;load(JSON.parse(str));
try{localStorage.setItem('jzEq',JSON.stringify(S))}catch(e){}
if(A.ctx){wire();params();if(was!==S.enabled+'|'+S.rvOn){reverbOut();routeAll()}
clearTimeout(A.irTimer);A.irTimer=setTimeout(function(){buildReverb(!wasRv&&S.rvOn)},150)}tryHook()}catch(e){}};
})();
