(function(){if(window.jzEq)return;
var S={enabled:true,swap:false,freq:120,lowDb:0,highDb:0,limiter:true};
// Setelan terakhir disimpan di halaman, supaya WebView/halaman baru langsung memakai nilai yang benar.
function load(o){for(var k in S)if(typeof o[k]===typeof S[k])S[k]=o[k];}
try{load(JSON.parse(localStorage.getItem('jzEq'))||{})}catch(e){}
var A = { ctx: null, mono: null, lp: [], hp: [], lpOut: [], hpOut: [], lowG: null, highG: null, lowC: null, highC: null, lowT: null, highT: null, wired: '', merger: null, n: 0 };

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
    mono.connect(A.lp[0]); mono.connect(A.hp[0]);
    A.lowG = ctx.createGain(); A.highG = ctx.createGain();
    A.lp[3].connect(A.lowG); A.hp[3].connect(A.highG);
    A.lowC = limiter(ctx); A.highC = limiter(ctx);
    A.lowT = ctx.createGain(); A.highT = ctx.createGain();
    A.lpOut[3].connect(A.lowT); A.hpOut[3].connect(A.highT);
    A.merger = ctx.createChannelMerger(2);
    A.merger.connect(ctx.destination);
    wire(); params();
    return ctx;
  }

  function wireBand(G, C, out, last, idx) {
    G.disconnect(); C.disconnect(); last.disconnect();
    if (S.limiter) { G.connect(C); C.connect(out[0]); } else G.connect(out[0]);
    last.connect(A.merger, 0, idx);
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
    // Ruang aman setelah filter: overshoot filter curam tidak boleh sampai clipping.
    var trim = dbToG(S.limiter ? -5 : 0);
    A.lowT.gain.setTargetAtTime(trim, t, 0.02);
    A.highT.gain.setTargetAtTime(trim, t, 0.02);
  }

  function route(src) {
    try { src.disconnect(); } catch (e) {}
    src.connect(S.enabled ? A.mono : A.ctx.destination);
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
    if (!S.enabled) return;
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
    if (A.ctx && S.enabled && A.ctx.state !== 'running') A.ctx.resume().catch(function () {});
  }, 1000);

  
window.jzEq=function(str){try{var was=S.enabled;load(JSON.parse(str));
try{localStorage.setItem('jzEq',JSON.stringify(S))}catch(e){}
if(A.ctx){wire();params();if(was!==S.enabled)routeAll()}if(S.enabled)tryHook()}catch(e){}};
})();
