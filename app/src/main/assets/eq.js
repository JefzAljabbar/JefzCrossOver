(function(){if(window.jzEq)return;
var S={enabled:true,swap:false,freq:120,lowDb:0,highDb:0,limiter:true};
var A = { ctx: null, mono: null, lp: [], hp: [], lowG: null, highG: null, lowC: null, highC: null, lowW: null, highW: null, merger: null, n: 0 };

  function dbToG(db) { return Math.pow(10, db / 20); }

  function softCurve() {
    var N = 4096, c = new Float32Array(N), i, x, a;
    for (i = 0; i < N; i++) {
      x = (i / (N - 1)) * 2 - 1; a = Math.abs(x);
      c[i] = (a <= 0.8 ? x : (x < 0 ? -1 : 1) * (0.8 + 0.15 * Math.tanh((a - 0.8) / 0.15)));
    }
    return c;
  }

  function lr4(ctx, type) {
    var a = ctx.createBiquadFilter(), b = ctx.createBiquadFilter();
    a.type = b.type = type;
    a.Q.value = b.Q.value = 0.70710678;
    a.frequency.value = b.frequency.value = S.freq;
    a.connect(b);
    return [a, b];
  }

  function limiter(ctx) {
    var c = ctx.createDynamicsCompressor();
    c.threshold.value = -3; c.knee.value = 0; c.ratio.value = 20; c.attack.value = 0.002; c.release.value = 0.12;
    var w = ctx.createWaveShaper(); w.curve = softCurve(); w.oversample = '2x';
    return [c, w];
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
    A.lp = lr4(ctx, 'lowpass'); A.hp = lr4(ctx, 'highpass');
    mono.connect(A.lp[0]); mono.connect(A.hp[0]);
    A.lowG = ctx.createGain(); A.highG = ctx.createGain();
    A.lp[1].connect(A.lowG); A.hp[1].connect(A.highG);
    var l = limiter(ctx), h = limiter(ctx);
    A.lowC = l[0]; A.lowW = l[1]; A.highC = h[0]; A.highW = h[1];
    A.merger = ctx.createChannelMerger(2);
    A.merger.connect(ctx.destination);
    wire(); params();
    return ctx;
  }

  function wireBand(G, C, W, idx) {
    G.disconnect(); C.disconnect(); W.disconnect();
    if (S.limiter) { G.connect(C); C.connect(W); W.connect(A.merger, 0, idx); } else G.connect(A.merger, 0, idx);
  }
  // Default: low (sub+bass) -> R (index 1), mid/high -> L (index 0). Swap menukar keduanya.
  function wire() {
    wireBand(A.lowG, A.lowC, A.lowW, S.swap ? 0 : 1);
    wireBand(A.highG, A.highC, A.highW, S.swap ? 1 : 0);
  }
  function params() {
    if (!A.ctx) return;
    var t = A.ctx.currentTime;
    A.lp.concat(A.hp).forEach(function (n) { n.frequency.setTargetAtTime(S.freq, t, 0.02); });
    A.lowG.gain.setTargetAtTime(dbToG(S.lowDb), t, 0.02);
    A.highG.gain.setTargetAtTime(dbToG(S.highDb), t, 0.02);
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

  
window.jzEq=function(str){try{var o=JSON.parse(str);for(var k in S)if(typeof o[k]===typeof S[k])S[k]=o[k];
if(A.ctx){wire();params();routeAll()}if(S.enabled)tryHook()}catch(e){}};
})();
