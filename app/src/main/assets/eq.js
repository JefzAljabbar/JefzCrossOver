(function(){if(window.jzEq)return;
var S={enabled:true,swap:false,freq:120,lowDb:0,highDb:0,limiter:true,
  rvOn:true,rvRoom:0,rvHf:0,rvDecay:1651,rvRatio:0.97,rvLevel:13,rvDiff:0,rvDens:100};
// Setelan terakhir disimpan di halaman, supaya WebView/halaman baru langsung memakai nilai yang benar.
function load(o){for(var k in S)if(typeof o[k]===typeof S[k])S[k]=o[k];}
try{load(JSON.parse(localStorage.getItem('jzEq'))||{})}catch(e){}
var A = { ctx: null, mono: null, lp: [], hp: [], lpOut: [], hpOut: [], lowG: null, highG: null, lowC: null, highC: null, lowT: null, highT: null, wired: '', dry: null, wet: null, rv: null, irKey: '', irTimer: 0, merger: null, n: 0 };

  function dbToG(db) { return Math.pow(10, db / 20); }

  // Q lowpass/highpass di Web Audio satuannya dB. Butterworth orde 8 (4 biquad).
  var BW8 = [0.50979558, 0.60134489, 0.89997622, 2.56291545];
  function bw8(ctx, type) {
    var list = BW8.map(function (q) {
      var f = ctx.createBiquadFilter();
      f.type = type; f.Q.value = 20 * Math.log10(q); f.frequency.value = S.freq;
      return f;
    });
    for (var i = 1; i < list.length; i++) list[i - 1].connect(list[i]);
    return list;
  }
	
  function limiter(ctx) {
    var c = ctx.createDynamicsCompressor();
    c.threshold.value = -3; c.knee.value = 0; c.ratio.value = 20; c.attack.value = 0.002; c.release.value = 0.12;
    return c;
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
    // Dua tahap Butterworth 8 (sebelum & sesudah limiter) = Linkwitz-Riley 96 dB/oktaf.
    A.lp = bw8(ctx, 'lowpass'); A.hp = bw8(ctx, 'highpass');
    A.lpOut = bw8(ctx, 'lowpass'); A.hpOut = bw8(ctx, 'highpass');
    // Reverb dipasang SEBELUM crossover: ekor gema ikut dipisah, jadi tidak bocor antar kanal.
    A.dry = ctx.createGain(); A.wet = ctx.createGain(); A.wet.gain.value = 0;
    var bus = ctx.createGain();
    A.bus = bus; mono.connect(A.dry); A.dry.connect(bus);
    bus.connect(A.lp[0]); bus.connect(A.hp[0]);
    A.lowG = ctx.createGain(); A.highG = ctx.createGain();
    A.lp[3].connect(A.lowG); A.hp[3].connect(A.highG);
    A.lowC = limiter(ctx); A.highC = limiter(ctx);
    A.lowT = ctx.createGain(); A.highT = ctx.createGain();
    A.lpOut[3].connect(A.lowT); A.hpOut[3].connect(A.highT);
    A.merger = ctx.createChannelMerger(2);
    A.merger.connect(ctx.destination);
    wire(); params(); reverbOut(); buildReverb();
    return ctx;
  }

  function wireBand(G, C, out, last, idx) {
    G.disconnect(); C.disconnect(); last.disconnect();
    if (S.limiter) { G.connect(C); C.connect(out[0]); } else G.connect(out[0]);
    last.connect(A.merger, 0, idx);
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
  function buildReverb() {
    if (!A.ctx || !S.rvOn) return;
    var key = [S.rvDecay, S.rvRatio, S.rvHf, S.rvDiff, S.rvDens].join();
    if (A.irKey === key) return;
    A.irKey = key;
    var ctx = A.ctx, t = ctx.currentTime;
    var cv = ctx.createConvolver(); cv.normalize = false; cv.buffer = makeIR(ctx);
    var g = ctx.createGain(); A.mono.connect(cv); cv.connect(g); g.connect(A.wet);
    var old = A.rv;
    A.rv = { cv: cv, g: g };
    if (old) { // silang halus supaya tidak klik
      g.gain.setValueAtTime(0, t); g.gain.linearRampToValueAtTime(1, t + 0.15);
      old.g.gain.setValueAtTime(1, t); old.g.gain.linearRampToValueAtTime(0, t + 0.15);
      setTimeout(function () { try { A.mono.disconnect(old.cv); } catch (e) {} old.g.disconnect(); }, 400);
    }
  }
  function reverbOut() {
    A.wet.disconnect();
    A.wet.connect(S.enabled ? A.bus : A.ctx.destination);
  }

  // Default: low (sub+bass) -> R (index 1), mid/high -> L (index 0). Swap menukar keduanya.
  function wire() {
    var key = S.swap + '|' + S.limiter;
    if (A.wired === key) return; // jangan bongkar sambungan saat slider digeser (bunyi klik)
    A.wired = key;
    wireBand(A.lowG, A.lowC, A.lpOut, A.lowT, S.swap ? 0 : 1);
    wireBand(A.highG, A.highC, A.hpOut, A.highT, S.swap ? 1 : 0);
  }
  function params() {
    if (!A.ctx) return;
    var t = A.ctx.currentTime;
    A.lp.concat(A.hp, A.lpOut, A.hpOut).forEach(function (n) { n.frequency.setTargetAtTime(S.freq, t, 0.02); });
    A.lowG.gain.setTargetAtTime(dbToG(S.lowDb), t, 0.02);
    A.highG.gain.setTargetAtTime(dbToG(S.highDb), t, 0.02);
    // Room + Reverb Level; -19 dB = kalibrasi supaya 0/+13 menghasilkan wet sekitar -6 dB.
    A.wet.gain.setTargetAtTime(S.rvOn && S.rvRoom > -90 ? dbToG(S.rvRoom + S.rvLevel - 19) : 0, t, 0.02);
    A.dry.gain.value = S.enabled ? 1 : 0;
    // Ruang aman setelah filter: overshoot filter curam tidak boleh sampai clipping.
    var trim = dbToG(S.limiter ? -5 : 0);
    A.lowT.gain.setTargetAtTime(trim, t, 0.02);
    A.highT.gain.setTargetAtTime(trim, t, 0.02);
  }

  function route(src) {
    try { src.disconnect(); } catch (e) {}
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

  function tryHook() {
    if (!S.enabled && !S.rvOn) return;
    var vs = document.getElementsByTagName('video');
    if (!vs.length) return;
    if (!ensureGraph()) return;
    if (A.ctx.state !== 'running') { A.ctx.resume().then(tryHook, function () {}); return; }
    for (var i = 0; i < vs.length; i++) hook(vs[i]);
  }

  ['touchstart', 'click', 'keydown'].forEach(function (n) { document.addEventListener(n, tryHook, { capture: true, passive: true }); });
  ['play', 'playing', 'loadedmetadata'].forEach(function (n) { document.addEventListener(n, tryHook, true); });
  setInterval(function () {
    tryHook();
    if (A.ctx && (S.enabled || S.rvOn) && A.ctx.state !== 'running') A.ctx.resume().catch(function () {});
  }, 1000);

  
window.jzEq=function(str){try{var was=S.enabled+'|'+S.rvOn;load(JSON.parse(str));
try{localStorage.setItem('jzEq',JSON.stringify(S))}catch(e){}
if(A.ctx){wire();params();if(was!==S.enabled+'|'+S.rvOn){reverbOut();routeAll()}
clearTimeout(A.irTimer);A.irTimer=setTimeout(buildReverb,150)}tryHook()}catch(e){}};
})();
