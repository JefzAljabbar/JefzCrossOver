(function () {
  'use strict';
  if (window.__jcLoaded) return;
  window.__jcLoaded = true;

  /* ===== 1. Pengaturan ===== */
  var DEF = { enabled: true, swap: false, freq: 120, lowDb: 0, highDb: 0, limiter: true, adblock: true, px: 1, py: 0.34 };
  var S = {}, k;
  for (k in DEF) S[k] = DEF[k];
  var nativeParse = JSON.parse;
  try {
    var raw = localStorage.getItem('jc_settings');
    if (raw) { var o = nativeParse(raw); for (k in DEF) if (o && typeof o[k] === typeof DEF[k]) S[k] = o[k]; }
  } catch (e) {}
  function save() { try { localStorage.setItem('jc_settings', JSON.stringify(S)); } catch (e) {} }

  /* ===== 2. Background play: halaman dianggap selalu terlihat ===== */
  try {
    Object.defineProperty(document, 'hidden', { configurable: true, get: function () { return false; } });
    Object.defineProperty(document, 'webkitHidden', { configurable: true, get: function () { return false; } });
    Object.defineProperty(document, 'visibilityState', { configurable: true, get: function () { return 'visible'; } });
    Object.defineProperty(document, 'webkitVisibilityState', { configurable: true, get: function () { return 'visible'; } });
  } catch (e) {}
  ['visibilitychange', 'webkitvisibilitychange'].forEach(function (n) {
    var stop = function (e) { e.stopImmediatePropagation(); };
    window.addEventListener(n, stop, true);
    document.addEventListener(n, stop, true);
  });

  /* ===== 3. Blokir iklan: buang data iklan dari respons YouTube ===== */
  var AD_KEYS = { adPlacements: 1, playerAds: 1, adSlots: 1 };
  var AD_ITEMS = { adSlotRenderer: 1, promotedVideoRenderer: 1, promotedSparklesWebRenderer: 1, compactPromotedVideoRenderer: 1, promotedSparklesTextSearchRenderer: 1, inFeedAdLayoutRenderer: 1, bannerPromoRenderer: 1 };

  function isAdItem(x) {
    if (!x || typeof x !== 'object' || Array.isArray(x)) return false;
    for (var key in x) {
      if (AD_ITEMS[key]) return true;
      var c = x[key];
      if (c && typeof c === 'object' && c.content && typeof c.content === 'object')
        for (var kk in c.content) if (AD_ITEMS[kk]) return true;
    }
    return false;
  }

  function strip(o) {
    var budget = 30000;
    (function walk(n, d) {
      if (!n || typeof n !== 'object' || d > 14 || budget-- <= 0) return;
      if (Array.isArray(n)) {
        for (var i = n.length - 1; i >= 0; i--) { if (isAdItem(n[i])) n.splice(i, 1); else walk(n[i], d + 1); }
        return;
      }
      for (var key in n) {
        if (AD_KEYS[key]) { try { delete n[key]; } catch (e) {} } else walk(n[key], d + 1);
      }
    })(o, 0);
  }

  function interesting(o) {
    if (!o || typeof o !== 'object') return false;
    if (Array.isArray(o)) return !!(o[0] && typeof o[0] === 'object' && (o[0].playerResponse || o[0].response));
    return !!(o.responseContext || o.playerResponse || o.adPlacements || o.playerAds || o.contents || o.onResponseReceivedActions || o.response);
  }

  JSON.parse = function () {
    var r = nativeParse.apply(this, arguments);
    if (S.adblock) { try { if (interesting(r)) strip(r); } catch (e) {} }
    return r;
  };

  try {
    var oj = Response.prototype.json;
    Response.prototype.json = function () {
      return oj.apply(this, arguments).then(function (r) { if (S.adblock) { try { if (interesting(r)) strip(r); } catch (e) {} } return r; });
    };
  } catch (e) {}

  try {
    var ipr;
    Object.defineProperty(window, 'ytInitialPlayerResponse', {
      configurable: true,
      get: function () { return ipr; },
      set: function (v) { if (S.adblock) { try { strip(v); } catch (e) {} } ipr = v; }
    });
  } catch (e) {}

  function css(text, root) {
    try { var sh = new CSSStyleSheet(); sh.replaceSync(text); root.adoptedStyleSheets = (root.adoptedStyleSheets || []).concat([sh]); return; } catch (e) {}
    try { var st = document.createElement('style'); st.textContent = text; (root === document ? (document.head || document.documentElement) : root).appendChild(st); } catch (e) {}
  }
  css('ytm-promoted-sparkles-web-renderer,ytm-promoted-video-renderer,ytm-companion-ad-renderer,ytm-ad-slot-renderer,ad-slot-renderer,ytm-statement-banner-renderer,ytm-mealbar-promo-renderer,ytm-in-feed-ad-layout-renderer,ytm-brand-video-singleton-renderer,ytm-brand-video-shelf-renderer,ytd-ad-slot-renderer,#player-ads,.video-ads,.ytp-ad-overlay-container{display:none!important}', document);

  /* Cadangan: kalau iklan video tetap lolos, lompati sampai habis */
  var adState = null;
  setInterval(function () {
    if (!S.adblock) return;
    var pl = document.querySelector('.html5-video-player') || document.getElementById('movie_player');
    var v = document.querySelector('video.html5-main-video') || document.querySelector('video');
    if (pl && pl.classList.contains('ad-showing')) {
      var btn = document.querySelector('.ytp-ad-skip-button,.ytp-skip-ad-button,.ytp-ad-skip-button-modern,.ytp-ad-skip-button-container button');
      if (btn) try { btn.click(); } catch (e) {}
      if (v && isFinite(v.duration) && v.duration > 0) {
        if (!adState) adState = { m: v.muted, r: v.playbackRate };
        v.muted = true;
        try { v.playbackRate = 16; } catch (e) {}
        try { v.currentTime = Math.max(0, v.duration - 0.1); } catch (e) {}
      }
    } else if (adState && v) {
      v.muted = adState.m;
      try { v.playbackRate = adState.r; } catch (e) {}
      adState = null;
    }
  }, 400);

  /* ===== 4. Audio engine: mono sum -> crossover LR4 -> L/R ===== */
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

  function beep(idx) {
    var ctx = ensureGraph(); if (!ctx) return;
    ctx.resume().catch(function () {});
    var o = ctx.createOscillator(), g = ctx.createGain(), t = ctx.currentTime;
    o.frequency.value = idx === 1 ? 80 : 1000; // R = bass tone, L = tone tinggi
    g.gain.setValueAtTime(0, t); g.gain.linearRampToValueAtTime(0.3, t + 0.05); g.gain.setValueAtTime(0.3, t + 0.7); g.gain.linearRampToValueAtTime(0, t + 0.8);
    o.connect(g); g.connect(A.merger, 0, idx);
    o.start(t); o.stop(t + 0.85);
  }

  /* ===== 5. Panel pengaturan (tanpa innerHTML, aman dari Trusted Types) ===== */
  function h(tag, p, kids) {
    var e = document.createElement(tag), x;
    if (p) for (x in p) {
      if (x === 'text') e.textContent = p[x];
      else if (x === 'on') { for (var ev in p.on) e.addEventListener(ev, p.on[ev]); }
      else e.setAttribute(x, p[x]);
    }
    (kids || []).forEach(function (c) { if (c) e.appendChild(c); });
    return e;
  }

  var host = null, stat = null, route_ = null, tabEl = null, dragging = false, TAB = 40;

  function place() {
    if (!tabEl) return;
    var mx = Math.max(0, window.innerWidth - TAB), my = Math.max(0, window.innerHeight - TAB);
    tabEl.style.setProperty('left', Math.min(Math.max(S.px, 0), 1) * mx + 'px');
    tabEl.style.setProperty('top', Math.min(Math.max(S.py, 0), 1) * my + 'px');
  }

  // Tap = buka/tutup panel. Tahan lama (~0,5 dtk) lalu geser = pindahkan tombol (posisi disimpan).
  function dragify(tab, onTap) {
    var timer = null, sx = 0, sy = 0, moved = false;
    tab.addEventListener('contextmenu', function (e) { e.preventDefault(); });
    tab.addEventListener('touchstart', function (e) {
      var t = e.touches[0]; sx = t.clientX; sy = t.clientY; moved = false; dragging = false;
      clearTimeout(timer);
      timer = setTimeout(function () {
        dragging = true; tab.classList.add('drag');
        try { if (navigator.vibrate) navigator.vibrate(30); } catch (x) {}
      }, 450);
    }, { passive: true });
    tab.addEventListener('touchmove', function (e) {
      var t = e.touches[0];
      if (!dragging) {
        if (Math.abs(t.clientX - sx) > 12 || Math.abs(t.clientY - sy) > 12) { moved = true; clearTimeout(timer); }
        return;
      }
      e.preventDefault();
      var mx = window.innerWidth - TAB, my = window.innerHeight - TAB;
      S.px = mx > 0 ? Math.min(Math.max((t.clientX - TAB / 2) / mx, 0), 1) : 1;
      S.py = my > 0 ? Math.min(Math.max((t.clientY - TAB / 2) / my, 0), 1) : 0;
      place();
    }, { passive: false });
    function end(e) {
      clearTimeout(timer);
      if (dragging) { dragging = false; tab.classList.remove('drag'); save(); }
      else if (!moved && e.type === 'touchend') onTap();
    }
    tab.addEventListener('touchend', end);
    tab.addEventListener('touchcancel', end);
  }
  var PANEL_CSS =
    ':host{all:initial}*{box-sizing:border-box;font-family:system-ui,sans-serif}' +
    '.tab{position:fixed;left:0;top:0;width:40px;height:40px;border-radius:50%;background:rgba(0,200,255,.6);color:#000;font:700 13px/40px system-ui;text-align:center;z-index:2147483647;touch-action:none;user-select:none;-webkit-user-select:none;opacity:.75;transition:transform .12s,opacity .12s}' +
    '.tab.drag{transform:scale(1.25);opacity:1;box-shadow:0 0 0 3px rgba(255,255,255,.75)}' +
    '.panel{position:fixed;left:auto;right:8px;width:calc(100vw - 16px);top:56px;max-width:420px;max-height:80vh;overflow:auto;background:rgba(18,18,18,.96);color:#fff;border-radius:14px;padding:12px 14px;z-index:2147483647;display:none;box-shadow:0 6px 30px #000}' +
    '.panel.open{display:block}' +
    '.hd{display:flex;justify-content:space-between;align-items:center;font-weight:700;font-size:15px;margin-bottom:6px}' +
    '.x{padding:4px 10px;font-size:18px}' +
    '.row{display:flex;align-items:center;justify-content:space-between;padding:8px 0;font-size:14px;border-top:1px solid #333}' +
    '.row input[type=checkbox]{width:22px;height:22px}' +
    '.sl{padding:8px 0;font-size:14px;border-top:1px solid #333}.sl input{width:100%;margin-top:6px}' +
    '.map{font-size:13px;color:#7df9ff;padding:6px 0}' +
    '.btns{display:flex;gap:8px;padding-top:8px;border-top:1px solid #333}' +
    '.btns button{flex:1;padding:10px;border:0;border-radius:8px;background:#2979ff;color:#fff;font-size:14px}' +
    '.st{font-size:11px;color:#999;padding-top:8px}';

  function toggle(label, key, after) {
    var cb = h('input', { type: 'checkbox' });
    cb.checked = !!S[key];
    cb.addEventListener('change', function () { S[key] = cb.checked; save(); after && after(); refresh(); });
    return h('div', { class: 'row' }, [h('span', { text: label }), cb]);
  }
  function slider(label, key, min, max, step, fmt, after) {
    var t = h('span'), r = h('input', { type: 'range', min: min, max: max, step: step });
    r.value = S[key];
    function upd() { t.textContent = label + ': ' + fmt(S[key]); }
    r.addEventListener('input', function () { S[key] = parseFloat(r.value); upd(); save(); after && after(); });
    upd();
    return h('div', { class: 'sl' }, [t, r]);
  }
  function refresh() {
    if (route_) route_.textContent = S.enabled ? (S.swap ? 'Sub+Bass → L   |   MidHigh → R' : 'Sub+Bass → R   |   MidHigh → L') : 'Crossover mati (stereo asli)';
    if (stat) stat.textContent = 'Audio: ' + (A.ctx ? A.ctx.state : 'belum dibuat') + ' • video terhubung: ' + A.n + ' • crossover ' + S.freq + ' Hz (LR4)';
  }

  function build() {
    host = document.createElement('div');
    var sh = host.attachShadow({ mode: 'open' });
    css(PANEL_CSS, sh);
    var panel = h('div', { class: 'panel' });
    var tab = h('div', { class: 'tab', text: 'JC' });
    tabEl = tab;
    dragify(tab, function () { panel.classList.toggle('open'); refresh(); });
    var x = h('button', { class: 'x', text: '✕' });
    x.addEventListener('click', function () { panel.classList.remove('open'); });
    route_ = h('div', { class: 'map' });
    stat = h('div', { class: 'st' });
    var tl = h('button', { text: 'Tes L' }), tr = h('button', { text: 'Tes R' });
    tl.addEventListener('click', function () { beep(0); });
    tr.addEventListener('click', function () { beep(1); });
    [
      h('div', { class: 'hd' }, [h('span', { text: 'JefzCrossOver' }), x]),
      toggle('Crossover aktif', 'enabled', function () { if (S.enabled) tryHook(); if (A.ctx) routeAll(); }),
      toggle('Swap kanal (tukar L/R)', 'swap', function () { if (A.ctx) wire(); }),
      route_,
      slider('Titik crossover', 'freq', 40, 500, 5, function (v) { return v + ' Hz'; }, function () { params(); refresh(); }),
      slider('Gain Sub+Bass', 'lowDb', -12, 12, 0.5, function (v) { return (v > 0 ? '+' : '') + v + ' dB'; }, params),
      slider('Gain MidHigh', 'highDb', -12, 12, 0.5, function (v) { return (v > 0 ? '+' : '') + v + ' dB'; }, params),
      toggle('Limiter (anti clipping)', 'limiter', function () { if (A.ctx) wire(); }),
      toggle('Blokir iklan', 'adblock'),
      h('div', { class: 'btns' }, [tl, tr]),
      stat
    ].forEach(function (n) { panel.appendChild(n); });
    sh.appendChild(tab); sh.appendChild(panel);
    host.style.setProperty('all', 'initial');
    refresh();
  }

  function mount() {
    if (!document.documentElement) return;
    if (!host) build();
    if (!host.isConnected) document.documentElement.appendChild(host);
    if (!dragging) place();
  }
  window.addEventListener('resize', function () { if (!dragging) place(); });
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', mount); else mount();
  setInterval(function () { mount(); refresh(); }, 1500);
})();
