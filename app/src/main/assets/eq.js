(function(){if(window.jzEq)return;
var S={freqH:120,satOn:false,drive:3,enabled:false,chMode:0,freq:120,lowDb:0,highDb:0,lowCut:0,guardDb:-8,punch:60,safeLim:true,leak:0,
  rvOn:false,rvRoom:0,rvHf:0,rvDecay:1651,rvRatio:0.97,rvLevel:13,rvDiff:0,rvDens:100,sharp:false,
  tnOn:false,mxMuteL:false,mxMuteH:false,mxSoloL:false,mxSoloH:false,mxInvL:false,mxInvH:false,mxDlyL:0,mxDlyH:0,mxCmpL:false,mxCmpH:false,mxThrL:-12,mxThrH:-12,mxRatL:3,mxRatH:3,mxMkL:0,mxMkH:0,mxDs:false,mxDsF:6500,mxDsT:-30,mxDsR:6,paBass:0,paTreble:0,tnBassF:90,tnTrebleF:10000,paBassQ:0.8,paTrebleQ:0.6};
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

  // Tahap akhir per channel: limiter bersih + pengaman plafon.
  // Limiter menurunkan gain secara halus HANYA bila puncak melewati LIM_T dBFS (bukan memotong gelombang seperti soft clip lama,
  // yang membuat bass pecah). Tiap kanal sendiri, jadi SubBass tidak ikut menekan MidHigh.
  var LIM_T = -1.5, LIM_R = 20;
  function safetyCurve() {
    var K = 0.97, C = 0.985, n = 65536, c = new Float32Array(n + 1);
    for (var i = 0; i <= n; i++) {
      var x = (i / n * 2 - 1) * 8, a = Math.abs(x);
      c[i] = a <= K ? x : (x < 0 ? -1 : 1) * (K + (C - K) * Math.tanh((a - K) / (C - K)));
    }
    return c;
  }
  // Penjaga sub: sinyal dipecah Linkwitz-Riley di GUARD_F lalu dijumlah lagi (rata, tidak ada nada dibuang).
  // Hanya bagian di bawah GUARD_F yang ditahan halus, dan hanya saat lebih keras dari S.guardDb.
  var GUARD_F = 45, GUARD_R = 3, LOOKAHEAD = 0.006;   // LOOKAHEAD = tunda bawaan DynamicsCompressor, disamakan di jalur atas
  function subGuard(ctx) {
    function half(type) {
      var f = ctx.createBiquadFilter(); f.type = type; f.Q.value = 20 * Math.log10(Math.SQRT1_2); f.frequency.value = GUARD_F; return f;
    }
    var inp = ctx.createGain(), out = ctx.createGain(), l1 = half('lowpass'), l2 = half('lowpass'), h1 = half('highpass'), h2 = half('highpass');
    var cp = ctx.createDynamicsCompressor();
    cp.channelCount = 1; cp.channelCountMode = 'explicit';
    cp.knee.value = 0; cp.attack.value = 0.02; cp.release.value = 0.35;
    var trim = ctx.createGain(), dly = ctx.createDelay(0.05); dly.delayTime.value = LOOKAHEAD;
    inp.connect(l1); l1.connect(l2); l2.connect(cp); cp.connect(trim); trim.connect(out);
    inp.connect(h1); h1.connect(h2); h2.connect(dly); dly.connect(out);
    return { inp: inp, out: out, cp: cp, trim: trim };
  }
  function setGuard() {
    var T = Math.max(-24, Math.min(0, S.guardDb)), R = T < 0 ? GUARD_R : 1;   // 0 = tanpa batas
    (A.guard || []).forEach(function (o) {
      var g = o.guard;
      g.cp.threshold.value = T; g.cp.ratio.value = R;
      g.trim.gain.value = dbToG(0.6 * T * (1 - 1 / R));                       // batalkan makeup gain otomatis
    });
  }

  // Hentakan bass (transient shaper): HANYA awal pukulan di 45-160 Hz yang diangkat. Nada yang bertahan dan sub dalam
  // tidak diubah, jadi bukan sekadar dikeraskan. Cara kerja: envelope sekarang dibandingkan dengan yang TERTINGGI pada
  // 40-215 ms sebelumnya. Hanya pukulan baru yang melampauinya; denyut dua nada berdekatan tidak ikut memicu (tidak bergetar aneh).
  var PUNCH_DELAY = 0.008;    // audio ditunda supaya gain sampai tepat saat pukulan; jalur MidHigh ditunda sama
  var PUNCH_HEAD = 5;         // dB ruang di atas (kedua kanal) pada 100%, agar pukulan tidak tertahan limiter
  function curveOf(fn) {
    var n = 65536, c = new Float32Array(n + 1);
    for (var i = 0; i <= n; i++) c[i] = fn(i / n * 2 - 1);
    return c;
  }
  var PUNCH_TAPS = [0.04, 0.065, 0.095, 0.13, 0.17, 0.215];
  function punchCurve(pct) {   // masukan: (sekarang - tertinggi sebelumnya) / 60 dB; keluaran: tambahan gain linear
    return curveOf(function (d) { return dbToG(Math.min(12, Math.max(0, d * 60 - 1.5) * 1.5) * pct) - 1; });
  }
  function punchStage(ctx) {
    function bq(type, hz) {
      var f = ctx.createBiquadFilter(); f.type = type; f.Q.value = 20 * Math.log10(Math.SQRT1_2); f.frequency.value = hz; return f;
    }
    function ws(curve) { var w = ctx.createWaveShaper(); w.curve = curve; return w; }
    var inp = ctx.createGain(), out = ctx.createGain(), dry = ctx.createDelay(0.05), bdly = ctx.createDelay(0.05);
    dry.delayTime.value = bdly.delayTime.value = PUNCH_DELAY;
    var hp = bq('highpass', 45), lp = bq('lowpass', 160), amp = ctx.createGain(); amp.gain.value = 0;
    var absC = new Float32Array([1, 0, 1]), rect = ws(absC), fast = bq('lowpass', 25);
    function gn(v) { var g = ctx.createGain(); g.gain.value = v; return g; }
    function max2(a, b) {   // max(a,b) = (a + b + |a - b|) / 2
      var m = gn(0.5), df = gn(1), neg2 = gn(-1), ab = ws(absC);
      a.connect(m); b.connect(m); a.connect(df); b.connect(neg2); neg2.connect(df); df.connect(ab); ab.connect(m);
      return m;
    }
    var toDb = curveOf(function (x) { return x > 0.001 ? (20 * Math.log10(x) + 60) / 60 : 0; });
    var dbF = ws(toDb), dbS = ws(toDb), neg = ctx.createGain(), diff = ctx.createGain(), shape = ws(punchCurve(0));
    neg.gain.value = -1;
    inp.connect(dry); dry.connect(out);
    inp.connect(hp); hp.connect(lp); lp.connect(bdly); bdly.connect(amp); amp.connect(out);
    lp.connect(rect); rect.connect(fast);
    var ref = null;
    PUNCH_TAPS.forEach(function (sec) {
      var d = ctx.createDelay(0.3); d.delayTime.value = sec; fast.connect(d);
      ref = ref ? max2(ref, d) : d;
    });
    fast.connect(dbF); dbF.connect(diff); ref.connect(dbS); dbS.connect(neg); neg.connect(diff);
    diff.connect(shape); shape.connect(amp.gain);
    return { inp: inp, out: out, shape: shape, diff: diff, ampGain: amp.gain, pct: -1 };
  }
  function setPunch() {
    var p = Math.max(0, Math.min(100, S.punch)) / 100;
    if (!A.punch || A.punch.pct === p) return;
    A.punch.pct = p;
    var w = A.ctx.createWaveShaper(); w.curve = punchCurve(p);
    A.punch.diff.disconnect(); A.punch.shape.disconnect();
    A.punch.diff.connect(w); w.connect(A.punch.ampGain); A.punch.shape = w;
  }

  // Tahap akhir per kanal. Penjaga sub dan limiter hanya disambung bila dinyalakan; bila mati sinyal lewat langsung.
  function outStage(ctx) {
    var lim = ctx.createDynamicsCompressor();
    lim.channelCount = 1; lim.channelCountMode = 'explicit';
    lim.threshold.value = LIM_T; lim.knee.value = 0; lim.ratio.value = LIM_R;
    lim.attack.value = 0.003; lim.release.value = 0.4;
    // Kompresor Web Audio menambah makeup gain otomatis: dibatalkan di sini.
    var trim = ctx.createGain(); trim.gain.value = dbToG(0.6 * LIM_T * (1 - 1 / LIM_R));
    var pre = ctx.createGain(); pre.gain.value = 1 / 8;          // skala masukan WaveShaper
    var ws = ctx.createWaveShaper(); ws.curve = safetyCurve();   // tanpa oversample: tidak ada overshoot di atas 0 dBFS
    var guard = subGuard(ctx);
    lim.connect(trim); pre.connect(ws);
    return { inp: ctx.createGain(), out: ws, guard: guard, lim: lim, trim: trim, pre: pre, mode: null };
  }
  function setOut() {
    var g = S.guardDb < 0, l = !!S.safeLim;
    (A.guard || []).forEach(function (o, ch) {
      // Limiter hanya bekerja di kanal SubBass. Kanal MidHigh memakai tahap yang sama dengan rasio 1 (tidak menahan, waktu tetap sejajar).
      var bass = S.chMode === 2 || ch === (S.chMode === 1 ? 0 : 1), mode = g + '|' + l + '|' + bass;
      o.lim.threshold.value = bass ? LIM_T : 0; o.lim.ratio.value = bass ? LIM_R : 1;
      o.trim.gain.value = bass ? dbToG(0.6 * LIM_T * (1 - 1 / LIM_R)) : 1;
      if (o.mode === mode) return;
      o.mode = mode;
      try { o.inp.disconnect(); o.guard.out.disconnect(); o.trim.disconnect(); } catch (e) {}
      var next = l ? o.lim : o.pre;
      if (l) o.trim.connect(o.pre);
      if (g) { o.inp.connect(o.guard.inp); o.guard.out.connect(next); } else o.inp.connect(next);
    });
  }

  // ---- Strip Mixer Penuh per jalur: (de-esser, khusus MidHigh) -> delay -> kompresor. Netral (tanpa tunda) bila semua mati.
  // Kompresor & de-esser memakai side-chain sendiri: tanpa lookahead dan tanpa makeup otomatis, jadi kedua jalur tetap sejajar.
  function envFollow(ctx, hz) {
    var sh = ctx.createWaveShaper(), lp = ctx.createBiquadFilter();
    sh.curve = new Float32Array([1, 0, 1]); lp.type = 'lowpass'; lp.Q.value = -3; lp.frequency.value = hz; sh.connect(lp);
    return { inp: sh, out: lp };
  }
  function gainCurve(fn) {   // selubung (rata-rata |x|) -> nilai pengatur
    var n = 4096, c = new Float32Array(n + 1);
    for (var i = 0; i <= n; i++) c[i] = fn(20 * Math.log10(Math.max(0, i / n * 2 - 1) * Math.PI / 2 + 1e-6));
    return c;
  }
  function makeStrip(ctx, inNode, high) {
    var s = { high: high, ds: null, dly: ctx.createDelay(0.05), cmp: ctx.createGain(), out: ctx.createGain(),
      meter: ctx.createAnalyser(), env: envFollow(ctx, high ? 60 : 12), envAn: ctx.createAnalyser(), ws: null, key: '',
      buf: new Float32Array(2048), eb: new Float32Array(32) };
    s.meter.fftSize = 2048; s.envAn.fftSize = 32;
    var head = inNode;
    if (high) {
      s.ds = ctx.createBiquadFilter(); s.ds.type = 'highshelf'; s.ds.frequency.value = S.mxDsF;
      s.hp = ctx.createBiquadFilter(); s.hp.type = 'highpass'; s.hp.frequency.value = S.mxDsF;
      s.dsEnv = envFollow(ctx, 80); s.dsAn = ctx.createAnalyser(); s.dsAn.fftSize = 32; s.dsWs = null; s.dsKey = '';
      inNode.connect(s.ds); inNode.connect(s.hp); s.hp.connect(s.dsEnv.inp); s.dsEnv.out.connect(s.dsAn); head = s.ds;
    }
    head.connect(s.dly); s.dly.connect(s.cmp); s.dly.connect(s.env.inp); s.env.out.connect(s.envAn);
    s.cmp.connect(s.out); s.cmp.connect(s.meter);
    return s;
  }
  function setStrip(s, k) {
    var on = !!S['mxCmp' + k], thr = S['mxThr' + k], rat = Math.max(1, S['mxRat' + k]), mk = S['mxMk' + k];
    var key = on ? [thr, rat, mk].join() : 'off';
    if (s.key !== key) {
      s.key = key;
      if (s.ws) { s.env.out.disconnect(s.ws); s.ws.disconnect(); s.ws = null; }
      if (on) {
        s.ws = A.ctx.createWaveShaper();
        s.ws.curve = gainCurve(function (db) { return dbToG(mk - Math.max(0, db - thr) * (1 - 1 / rat)); });
        s.env.out.connect(s.ws); s.cmp.gain.value = 0; s.ws.connect(s.cmp.gain);
      } else s.cmp.gain.value = 1;
    }
    if (!s.high) return;
    s.ds.frequency.value = S.mxDsF; s.hp.frequency.value = S.mxDsF;
    var dk = S.mxDs ? [S.mxDsT, S.mxDsR].join() : 'off';
    if (s.dsKey !== dk) {
      s.dsKey = dk;
      if (s.dsWs) { s.dsEnv.out.disconnect(s.dsWs); s.dsWs.disconnect(); s.dsWs = null; }
      if (S.mxDs) {
        var t = S.mxDsT, max = S.mxDsR;
        s.dsWs = A.ctx.createWaveShaper();
        s.dsWs.curve = gainCurve(function (db) { return -Math.min(max, Math.max(0, db - t)); });
        s.dsEnv.out.connect(s.dsWs); s.dsWs.connect(s.ds.gain);
      }
    }
  }
  function mixParams() {
    if (!A.strip) return;
    var solo = S.mxSoloL || S.mxSoloH;
    ['L', 'H'].forEach(function (k, i) {
      var live = !S['mxMute' + k] && (!solo || S['mxSolo' + k]);
      (i ? A.highT : A.lowT).gain.setTargetAtTime(live ? (S['mxInv' + k] ? -1 : 1) : 0, A.ctx.currentTime, 0.02);
      A.strip[i].dly.delayTime.setTargetAtTime(Math.max(0, Math.min(20, S['mxDly' + k])) / 1000, A.ctx.currentTime, 0.02);
      setStrip(A.strip[i], k);
    });
  }
  // Meter Mixer Penuh: [puncakSub, reduksiSub, puncakMid, reduksiMid, potonganDeEsser] dalam dB.
  window.jzMix = function () {
    if (!A.strip || A.ctx.state !== 'running') return null;
    var o = [];
    A.strip.forEach(function (s, i) {
      var k = i ? 'H' : 'L', p = 0, j, gr = 0;
      s.meter.getFloatTimeDomainData(s.buf);
      for (j = 0; j < s.buf.length; j++) p = Math.max(p, Math.abs(s.buf[j]));
      if (s.ws) {
        s.envAn.getFloatTimeDomainData(s.eb);
        var db = 20 * Math.log10(Math.max(0, s.eb[31]) * Math.PI / 2 + 1e-6);
        gr = -Math.max(0, db - S['mxThr' + k]) * (1 - 1 / Math.max(1, S['mxRat' + k]));
      }
      o.push(Math.max(-90, Math.round(20 * Math.log10(p + 1e-6) * 10) / 10), Math.round(gr * 10) / 10);
    });
    var d = A.strip[1], cut = 0;
    if (d.dsWs) { d.dsAn.getFloatTimeDomainData(d.eb); cut = -Math.min(S.mxDsR, Math.max(0, 20 * Math.log10(Math.max(0, d.eb[31]) * Math.PI / 2 + 1e-6) - S.mxDsT)); }
    o.push(Math.round(cut * 10) / 10);
    return o;
  };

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
    // Bass tidak ikut digemakan (ekor gema di bawah 150 Hz membuat sub terdengar bergemuruh).
    A.rvSend = ctx.createBiquadFilter(); A.rvSend.type = 'highpass'; A.rvSend.Q.value = 20 * Math.log10(Math.SQRT1_2); A.rvSend.frequency.value = 150;
    mono.connect(A.rvSend);
    A.anIn = ctx.createAnalyser(); A.anIn.fftSize = 2048; A.rvSend.connect(A.anIn);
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
    // Potong bawah (opsional, bawaan 0 = mati): high-pass 24 dB/oktaf khusus jalur SubBass.
    A.sub = [0.5412, 1.3066].map(function (q) {
      var f = ctx.createBiquadFilter(); f.type = 'highpass'; f.Q.value = 20 * Math.log10(q); f.frequency.value = S.lowCut; return f;
    });
    A.lowS = ctx.createGain();
    A.punch = punchStage(ctx);
    A.lowG.connect(A.punch.inp); A.punch.out.connect(A.sub[0]); A.sub[0].connect(A.sub[1]); A.sub[1].connect(A.lowS);
    A.highD = ctx.createDelay(0.05); A.highD.delayTime.value = PUNCH_DELAY; A.highS = ctx.createGain();
    A.highG.connect(A.highD); A.highD.connect(A.highS);
    A.tone = [tonePath(ctx), tonePath(ctx)];
    A.lowT = ctx.createGain(); A.highT = ctx.createGain();
    A.lpOut[0].connect(A.lowT); A.hpOut[0].connect(A.highT);
    A.strip = [makeStrip(ctx, A.lowT, false), makeStrip(ctx, A.highT, true)];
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
    A.guard = [];
    for (var ch = 0; ch < 2; ch++) { var os = outStage(ctx); A.guard.push(os); sp.connect(os.inp, ch); os.out.connect(A.out, 0, ch); }
    A.out.connect(ctx.destination);
    wire(); params(); reverbOut(); buildReverb();
    return ctx;
  }

  function wireBand(G, out, inp, last, idxs, X, T) {
    G.disconnect(); last.disconnect(); X.disconnect(); T.out.disconnect(); T.dly.disconnect();
    // Mode tajam: FIR sudah memisahkan, filter tambahan tidak dipakai (dulu membuat lubang di titik crossover saat L+R dijumlah).
    G.connect(S.sharp ? inp : out[0]);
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
    try { A.rvSend.connect(A.rv.cv); A.rv.cv.connect(A.rv.g); A.rv.g.connect(A.wet); A.rv.cv.connect(A.anCv); } catch (e) {}
  }
  function rvRetire() {
    var old = A.rv; A.rv = null; A.irKey = '';
    if (!old) return;
    try { var t = A.ctx.currentTime; old.g.gain.cancelScheduledValues(t); old.g.gain.setValueAtTime(old.g.gain.value, t); old.g.gain.linearRampToValueAtTime(0, t + 0.05); } catch (e) {}
    setTimeout(function () {
      try { A.rvSend.disconnect(old.cv); } catch (e) {} try { old.cv.disconnect(); } catch (e) {} try { old.g.disconnect(); } catch (e) {}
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
      A.rvSend.connect(cv); cv.connect(g); g.connect(A.wet); cv.connect(A.anCv);
    } catch (e) {   // gagal: jangan dianggap berhasil, dicoba lagi pada putaran pengawas berikutnya
      try { if (cv) { A.rvSend.disconnect(cv); cv.disconnect(); } } catch (e2) {}
      A.irKey = ''; return;
    }
    var old = A.rv;
    A.irKey = key; A.rv = { cv: cv, g: g }; A.rvBad = 0;
    g.gain.setValueAtTime(0, t); g.gain.linearRampToValueAtTime(1, t + (old ? 0.15 : 0.05));
    if (old) { // silang halus supaya tidak klik
      old.g.gain.cancelScheduledValues(t); old.g.gain.setValueAtTime(old.g.gain.value, t); old.g.gain.linearRampToValueAtTime(0, t + 0.15);
      setTimeout(function () { try { A.rvSend.disconnect(old.cv); } catch (e) {} try { old.cv.disconnect(); } catch (e) {} try { old.g.disconnect(); } catch (e) {} }, 400);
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
    wireBand(A.lowS, A.lpOut, A.lowT, A.strip[0].out, lo, A.lowX, A.tone[0]);
    wireBand(A.highS, A.hpOut, A.highT, A.strip[1].out, hi, A.highX, A.tone[1]);
  }
  // ---- FIR tajam: dibangun ulang (dengan crossfade) saat frekuensi berubah ----
  function firBuild() {
    var ctx = A.ctx, fs = ctx.sampleRate, fc = Math.max(10, S.freq), fh = Math.max(10, S.freqH), w = firWidth(Math.min(fc, fh));
    var k = firKernels(fc, fs, w, FIR_ATT, FIR_MAXTAPS), kh = firKernels(fh, fs, w, FIR_ATT, FIR_MAXTAPS);
    function conv(kern) {
      var c = ctx.createConvolver();
      c.normalize = false;                         // harus sebelum buffer: tanpa normalisasi gain
      c.channelCount = 1; c.channelCountMode = 'explicit';
      var b = ctx.createBuffer(1, kern.length, fs);
      b.getChannelData(0).set(kern);
      c.buffer = b;
      return c;
    }
    var lc = conv(k.low), hc = conv(kh.high), lg = ctx.createGain(), hg = ctx.createGain();
    A.split.connect(lc); A.split.connect(hc);
    lc.connect(lg); hc.connect(hg);
    lg.connect(A.lowG); hg.connect(A.highG);
    var t = ctx.currentTime;
    lg.gain.setValueAtTime(0, t); hg.gain.setValueAtTime(0, t);
    lg.gain.linearRampToValueAtTime(1, t + 0.06); hg.gain.linearRampToValueAtTime(1, t + 0.06);
    return { key: S.freq + '/' + S.freqH + '@' + fs, lc: lc, hc: hc, lg: lg, hg: hg };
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
    var key = S.freq + '/' + S.freqH + '@' + A.ctx.sampleRate;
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
    A.lp.concat(A.lpOut).forEach(function (n) { n.frequency.setTargetAtTime(S.freq, t, 0.02); });
    A.hp.concat(A.hpOut).forEach(function (n) { n.frequency.setTargetAtTime(S.freqH, t, 0.02); });
    var k = Math.max(0, Math.min(1, S.leak / 100)); // 0 = anti bocor, 1 = mono (L = R)
    A.lowX.gain.setTargetAtTime(k, t, 0.02); A.highX.gain.setTargetAtTime(k, t, 0.02);
    applyMode();
    A.lowG.gain.setTargetAtTime(dbToG(S.lowDb), t, 0.02);
    A.highG.gain.setTargetAtTime(dbToG(S.highDb), t, 0.02);
    // Room + Reverb Level; -19 dB = kalibrasi supaya 0/+13 menghasilkan wet sekitar -6 dB.
    A.wet.gain.setTargetAtTime(S.rvOn && S.rvRoom > -90 ? dbToG(S.rvRoom + S.rvLevel - 19) : 0, t, 0.02);
    A.dry.gain.value = S.enabled ? 1 : 0;
    A.sub.forEach(function (n) { n.frequency.setTargetAtTime(S.lowCut, t, 0.02); });
    setGuard(); setOut(); setPunch();
    var room = dbToG(-PUNCH_HEAD * Math.max(0, Math.min(100, S.punch)) / 100);
    A.lowS.gain.setTargetAtTime(room, t, 0.02);   // ruang Hentakan hanya di jalur SubBass: MidHigh tidak ikut turun
    mixParams();
    clearTimeout(A.tnTimer); if (!A.tone[0].cur) toneUpdate(); else A.tnTimer = setTimeout(toneUpdate, 90);
  }

  function satSet(src){var c=null;if(S.satOn){var k=S.drive/3;c=new Float32Array(1025);for(var i=0;i<1025;i++)c[i]=Math.tanh(k*(i/512-1))/Math.tanh(k)}src.__s.curve=c}
  function route(src) {
    if (!src.__s) { src.__s = A.ctx.createWaveShaper(); src.__s.oversample = '4x'; satSet(src); }
    var out = src.__s;
    try { src.disconnect(); out.disconnect(); } catch (e) {}
    src.connect(out);
    out.connect(A.tapIn);
    if (S.enabled) { out.connect(A.mono); return; }
    out.connect(A.ctx.destination);
    if (S.rvOn) out.connect(A.mono); // crossover mati: suara asli tetap stereo, reverb ditambahkan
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
    if (!S.enabled && !S.rvOn && !S.satOn && !(Date.now() - (A.needT || 0) < 2000)) return;   // RTA tampil: tetap disadap walau Crossover Off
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
if(A.ctx){wire();params();[].forEach.call(document.getElementsByTagName('video'),function(v){if(v.__jcSrc&&v.__jcSrc.__s)satSet(v.__jcSrc)});if(was!==S.enabled+'|'+S.rvOn){reverbOut();routeAll()}
clearTimeout(A.irTimer);A.irTimer=setTimeout(function(){buildReverb(!wasRv&&S.rvOn)},150)}tryHook()}catch(e){}};
})();
