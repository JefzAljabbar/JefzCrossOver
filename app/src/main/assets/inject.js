(function () {
  'use strict';
  if (window.__jcLoaded) return;
  window.__jcLoaded = true;

  /* ===== 1. Pengaturan (mesin crossover tetap, UI popup JC sudah diganti halaman J'EQ) ===== */
  var DEF = { enabled: true, swap: false, freq: 120, lowDb: 0, highDb: 0, limiter: true, adblock: true };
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

  /* ===== 4. Audio engine: mono sum -> crossover LR4 -> L/R (TIDAK diubah) ===== */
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

  // Pintu untuk kontrol crossover yang menyusul di halaman J'EQ (freq, swap, gain, limiter, tes L/R).
  window.__jcApi = {
    get: function () { var r = {}, x; for (x in DEF) r[x] = S[x]; return r; },
    set: function (key, val) {
      if (!(key in DEF) || typeof val !== typeof DEF[key]) return false;
      S[key] = val; save();
      if (key === 'enabled') { if (S.enabled) tryHook(); if (A.ctx) routeAll(); }
      else if (key === 'swap' || key === 'limiter') { if (A.ctx) wire(); }
      else if (key !== 'adblock') params();
      return true;
    },
    beep: beep
  };

  /* ===== 5. Tema "Glasses Blur Water" (mengikuti JefzYT) ===== */
  var THEME_CSS = [
    'html{color-scheme:dark!important;',
    '--yt-spec-base-background:transparent!important;--yt-spec-general-background-a:transparent!important;--yt-spec-general-background-b:transparent!important;--yt-spec-general-background-c:transparent!important;',
    '--yt-spec-brand-background-solid:transparent!important;--yt-spec-brand-background-primary:transparent!important;',
    '--yt-spec-raised-background:rgba(255,255,255,.18)!important;--yt-spec-additive-background:rgba(255,255,255,.12)!important;',
    '--yt-spec-menu-background:rgba(6,26,38,.9)!important;--yt-spec-10-percent-layer:rgba(207,243,255,.18)!important;--yt-spec-outline:rgba(207,243,255,.3)!important;',
    '--yt-spec-badge-chip-background:rgba(255,255,255,.16)!important;',
    '--yt-spec-text-primary:#fff!important;--yt-spec-text-secondary:#BFE3F2!important;--yt-spec-icon-active-other:#fff!important;--yt-spec-icon-inactive:#BFE3F2!important}',
    'html,body,ytm-app,#app,.page-container,ytm-browse,ytm-search,ytm-watch,ytm-section-list-renderer,ytm-item-section-renderer,ytm-rich-grid-renderer,ytm-single-column-watch-next-results-renderer,ytm-pivot-bar-renderer{background:transparent!important}',
    'ytm-pivot-bar-renderer{display:none!important}',
    'ytm-mobile-topbar-renderer,header.mobile-topbar-header{background:rgba(4,20,31,.35)!important;-webkit-backdrop-filter:blur(18px);backdrop-filter:blur(18px);border-bottom:1px solid rgba(207,243,255,.18)!important}',
    'ytm-chip-cloud-chip-renderer .chip-container,.ytChipShapeInactive,.ytChipShapeChip{background:rgba(0,0,0,.33)!important;border:1px solid rgba(255,255,255,.33)!important;border-radius:30px!important;color:#fff!important}',
    'ytm-chip-cloud-chip-renderer.selected .chip-container,.ytChipShapeActive{background:#fff!important;color:#04141F!important}',
    'ytm-media-item{background:linear-gradient(135deg,rgba(255,255,255,.17),rgba(255,255,255,.04))!important;border:1px solid rgba(207,243,255,.16)!important;border-radius:18px!important;margin:0 8px 10px!important;padding:8px!important;overflow:hidden}',
    'ytm-media-item .media-item-thumbnail-container,ytm-media-item ytm-thumbnail-cover,ytm-media-item ytm-thumbnail{border-radius:12px!important;overflow:hidden}',
    'ytm-media-item .subhead,ytm-media-item ytm-badge-and-byline-renderer{color:#BFE3F2!important}',
    'html.jc-feed body::after{content:"";display:block;height:84px}'
  ].join('');
  css(THEME_CSS, document);

  /* ===== 6. Jembatan ke aplikasi (hanya dari halaman YouTube) ===== */
  var YT = /(^|\.)youtube\.com$/.test(location.hostname);
  function nat() { try { return YT ? window.JcNative : null; } catch (e) { return null; } }

  /* ===== 7. UI: navigasi kaca + halaman J'EQ + HUD (tanpa innerHTML, aman Trusted Types) ===== */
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
  var NS = 'http://www.w3.org/2000/svg';
  function svg(d) {
    var s = document.createElementNS(NS, 'svg'), p = document.createElementNS(NS, 'path');
    s.setAttribute('viewBox', '0 0 24 24'); p.setAttribute('d', d); p.setAttribute('fill', '#fff');
    s.appendChild(p); return s;
  }
  var ICON = {
    home: 'M10,20v-6h4v6h5v-8h3L12,3 2,12h3v8z',
    shorts: 'M10,14.65v-5.3L15,12l-5,2.65zM17.77,10.32l-1.2,-0.5L18,9.06c1.84,-0.96 2.53,-3.23 1.56,-5.06s-3.24,-2.53 -5.07,-1.56L6,6.94c-1.29,0.68 -2.07,2.04 -2,3.49 0.07,1.42 0.93,2.67 2.22,3.25 0.03,0.01 1.2,0.5 1.2,0.5L6,14.93c-1.83,0.97 -2.53,3.24 -1.56,5.07 0.97,1.83 3.24,2.53 5.07,1.56l8.5,-4.5c1.29,-0.68 2.06,-2.04 1.99,-3.49 -0.07,-1.42 -0.94,-2.68 -2.23,-3.25z',
    you: 'M12,12c2.21,0 4,-1.79 4,-4s-1.79,-4 -4,-4 -4,1.79 -4,4 1.79,4 4,4zm0,2c-2.67,0 -8,1.34 -8,4v2h16v-2c0,-2.66 -5.33,-4 -8,-4z',
    jeq: 'M10,20h4V4h-4v16zM4,20h4v-8H4v8zM16,9v11h4V9h-4z',
    subs: 'M20,8H4V6h16v2zm-2.99,-4H6.99v2h10.02V4zM22,12v8c0,1.1 -0.9,2 -2,2H4c-1.1,0 -2,-0.9 -2,-2v-8c0,-1.1 0.9,-2 2,-2h16c1.1,0 2,0.9 2,2zm-6,4l-6,-3.27v6.53L16,16z'
  };
  // Urutan sama dengan JefzYT (Home, Shorts, You, Subscriptions), J'EQ disisipkan tepat di kanan You.
  var TABS = [
    { id: 'home', name: 'Home', ic: ICON.home, path: '/', sel: ['.pivot-bar-item-tab.pivot-home', 'ytm-pivot-bar-item-renderer a[href="/"]'] },
    { id: 'shorts', name: 'Shorts', ic: ICON.shorts, path: '/shorts', sel: ['.pivot-bar-item-tab.pivot-shorts', 'ytm-pivot-bar-item-renderer a[href^="/shorts"]'] },
    { id: 'you', name: 'You', ic: ICON.you, path: '/feed/you', sel: ['.pivot-bar-item-tab.pivot-library', '.pivot-bar-item-tab.pivot-you', 'ytm-pivot-bar-item-renderer a[href="/feed/you"]', 'ytm-pivot-bar-item-renderer a[href="/feed/library"]'] },
    { id: 'jeq', name: "J'EQ", ic: ICON.jeq },
    { id: 'subs', name: 'Subscriptions', ic: ICON.subs, path: '/feed/subscriptions', sel: ['.pivot-bar-item-tab.pivot-subs', '.pivot-bar-item-tab.pivot-sub', 'ytm-pivot-bar-item-renderer a[href="/feed/subscriptions"]'] }
  ];
  var JEQ = 3;

  var PANEL_CSS =
    ':host{all:initial}*{box-sizing:border-box;font-family:system-ui,-apple-system,Roboto,sans-serif;-webkit-tap-highlight-color:transparent}' +
    '.nav{position:fixed;left:8px;right:8px;bottom:6px;height:58px;display:flex;gap:6px;z-index:2147483646;transition:transform .22s ease,opacity .22s ease}' +
    '.nav.hide{transform:translateY(140%);opacity:0;pointer-events:none}' +
    '.t{flex:1;min-width:0;display:flex;flex-direction:column;align-items:center;justify-content:center;border-radius:22px;background:rgba(0,0,0,.33);border:1px solid rgba(255,255,255,.33);-webkit-backdrop-filter:blur(18px);backdrop-filter:blur(18px);color:#fff;font-size:10px;user-select:none;-webkit-user-select:none}' +
    '.t.on{background:rgba(255,255,255,.4);border-color:rgba(255,255,255,.67)}' +
    '.t svg{width:22px;height:22px}.t span{padding-top:2px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;max-width:100%}' +
    '.jeq{position:fixed;left:0;right:0;top:0;bottom:0;display:none;background:#04141F;overflow:hidden;color:#fff;z-index:2147483645}' +
    '.jeq.open{display:block}' +
    '.blob{position:absolute;border-radius:50%;will-change:transform;animation:drift 40s ease-in-out infinite alternate}' +
    '.b1{width:110vmax;height:110vmax;left:-45vmax;top:-45vmax;background:radial-gradient(circle,rgba(57,183,255,.4),rgba(57,183,255,0) 68%)}' +
    '.b2{width:100vmax;height:100vmax;right:-50vmax;top:10vmax;background:radial-gradient(circle,rgba(0,229,255,.33),rgba(0,229,255,0) 68%);animation-duration:52s;animation-direction:alternate-reverse}' +
    '.b3{width:115vmax;height:115vmax;left:-20vmax;bottom:-70vmax;background:radial-gradient(circle,rgba(61,90,254,.33),rgba(61,90,254,0) 68%);animation-duration:46s}' +
    '@keyframes drift{from{transform:translate(0,0)}to{transform:translate(14vmin,9vmin)}}' +
    '.wrap{position:relative;height:100%;overflow:auto;padding:0 14px 96px}' +
    '.hd{display:flex;align-items:center;gap:8px;height:54px;font-size:21px;font-weight:700}.hd svg{width:26px;height:26px}' +
    '.pane{background:rgba(255,255,255,.18);border:1px solid rgba(207,243,255,.4);border-radius:26px;padding:18px;margin-top:10px;-webkit-backdrop-filter:blur(18px);backdrop-filter:blur(18px)}' +
    '.lb{font-size:15px;font-weight:600}.sb{font-size:12px;color:#BFE3F2;margin-top:2px}' +
    '.big{font-size:46px;font-weight:700;text-align:center;margin:12px 0 4px}' +
    '.sl{display:flex;align-items:center;gap:10px}' +
    '.sl button{flex:none;width:44px;height:44px;border-radius:50%;border:1px solid rgba(207,243,255,.4);background:rgba(255,255,255,.18);color:#fff;font-size:24px;line-height:1}' +
    'input[type=range]{-webkit-appearance:none;appearance:none;flex:1;min-width:0;height:40px;background:transparent;margin:0}' +
    'input[type=range]::-webkit-slider-runnable-track{height:10px;border-radius:6px;background:linear-gradient(to right,#fff 0,#fff var(--p,50%),rgba(255,255,255,.25) var(--p,50%),rgba(255,255,255,.25) 100%)}' +
    'input[type=range]::-webkit-slider-thumb{-webkit-appearance:none;width:28px;height:28px;margin-top:-9px;border-radius:50%;background:#fff;box-shadow:0 2px 8px rgba(0,0,0,.4)}' +
    '.hud{position:fixed;left:50%;top:50%;transform:translate(-50%,-50%);background:rgba(0,0,0,.6);color:#fff;font:600 16px system-ui,sans-serif;padding:8px 16px;border-radius:14px;opacity:0;transition:opacity .25s;pointer-events:none;white-space:nowrap;z-index:2147483647}';

  var host = null, navEl = null, jeqEl = null, tabEls = [], jeqOpen = false, pathTab = 0, scrollHidden = false;
  var hudHost = null, hudEl = null, hudTimer = 0;
  var rng = null, big = null, volCur = 0, volMax = 15, volTimer = 0;

  function drawVol() {
    if (!rng) return;
    var pct = Math.round(volCur / volMax * 100);
    rng.max = volMax; rng.value = volCur;
    big.textContent = pct + '%';
    rng.style.setProperty('--p', pct + '%');
  }
  function readVol() {
    try {
      var n = nat(); if (!n) return;
      var a = String(n.getVolume()).split(',');
      volCur = +a[0] || 0; volMax = Math.max(1, +a[1] || 15);
      drawVol();
    } catch (e) {}
  }
  window.__jcVol = function (c, m) { volCur = +c; volMax = Math.max(1, +m); drawVol(); };
  function setVol(step) {
    step = Math.max(0, Math.min(volMax, Math.round(step)));
    volCur = step; drawVol();
    try { var n = nat(); if (n) n.setVolume(step); } catch (e) {}
  }

  function showJeq(on) {
    jeqOpen = on;
    if (jeqEl) jeqEl.classList.toggle('open', on);
    clearInterval(volTimer);
    if (on) { readVol(); volTimer = setInterval(readVol, 1000); }
    scrollHidden = false;
    sync();
  }

  function pickEl(list) {
    for (var i = 0; i < list.length; i++) { var el = document.querySelector(list[i]); if (el) return el; }
    return null;
  }

  function go(t) {
    var el = pickEl(t.sel || []);
    if (el) { try { el.click(); return; } catch (e) {} }
    location.assign(t.path);
  }

  function openTab(i) {
    if (i < 0 || i >= TABS.length) return;
    if (i === JEQ) { showJeq(true); return; }
    var wasJeq = jeqOpen;
    if (jeqOpen) showJeq(false);
    var t = TABS[i];
    if (i === 0 && location.pathname === '/' && !wasJeq) {
      try { (document.scrollingElement || document.documentElement).scrollTo({ top: 0, behavior: 'smooth' }); } catch (e) {}
      scrollHidden = false; sync(); return;
    }
    if (i === pathTab && !wasJeq && tabFromPath() === i) return;
    go(t);
  }

  function activeTab() { return jeqOpen ? JEQ : tabFromPath(); }
  function tabFromPath() {
    var p = location.pathname;
    if (p === '/' || p === '') return pathTab = 0;
    if (p.indexOf('/shorts') === 0) return pathTab = 1;
    if (p.indexOf('/feed/subscriptions') === 0 || p.indexOf('/feed/channels') === 0) return pathTab = 4;
    if (p.indexOf('/feed/you') === 0 || p.indexOf('/feed/library') === 0 || p.indexOf('/feed/history') === 0 || p.indexOf('/playlist') === 0) return pathTab = 2;
    return -1;
  }

  function kindOf() {
    var p = location.pathname;
    if (p.indexOf('/watch') === 0) return 'watch';
    if (p.indexOf('/shorts') === 0) return 'shorts';
    if (p.indexOf('/results') === 0) return 'search';
    return 'feed';
  }
  function fsEl() { return document.fullscreenElement || document.webkitFullscreenElement || null; }
  function typing() {
    var a = document.activeElement;
    return !!(a && ((a.tagName === 'INPUT' && a.type !== 'range') || a.tagName === 'TEXTAREA' || a.isContentEditable));
  }

  var lastKind = '', lastPath = '';
  function sync() {
    if (!host) return;
    var k = kindOf();
    if (k !== lastKind) { lastKind = k; try { var n = nat(); if (n) n.page(k === 'feed' || jeqOpen ? 'feed' : k); } catch (e) {} }
    if (location.pathname !== lastPath) { lastPath = location.pathname; scrollHidden = false; }
    var H = document.documentElement;
    H.classList.toggle('jc-feed', k === 'feed');
    var show = (k === 'feed' || jeqOpen) && !typing() && !fsEl() && (!scrollHidden || jeqOpen);
    navEl.classList.toggle('hide', !show);
    var at = activeTab();
    for (var i = 0; i < tabEls.length; i++) tabEls[i].classList.toggle('on', i === at);
  }

  window.__jcBack = function () { if (jeqOpen) { showJeq(false); return true; } return false; };

  // Sembunyi saat scroll ke bawah, muncul saat scroll ke atas (seperti JefzYT)
  var lastS = new WeakMap();
  document.addEventListener('scroll', function (e) {
    var t = (e.target === document || e.target === document.documentElement) ? (document.scrollingElement || document.documentElement) : e.target;
    if (!t || t.clientHeight < 200 || jeqOpen) return;
    var y = t.scrollTop, l = lastS.get(t);
    lastS.set(t, y);
    if (l == null) return;
    var d = y - l;
    if (d > 8 && !scrollHidden) { scrollHidden = true; sync(); }
    else if (d < -8 && scrollHidden) { scrollHidden = false; sync(); }
  }, { capture: true, passive: true });

  function build() {
    host = document.createElement('div');
    var sh = host.attachShadow({ mode: 'open' });
    css(PANEL_CSS, sh);

    // --- halaman J'EQ (offline, hanya Volume master dulu) ---
    big = h('div', { class: 'big', text: '0%' });
    rng = h('input', { type: 'range', min: 0, max: 15, step: 1, value: 0 });
    rng.addEventListener('input', function () { setVol(+rng.value); });
    var minus = h('button', { text: '−' }), plus = h('button', { text: '+' });
    minus.addEventListener('click', function () { setVol(volCur - 1); });
    plus.addEventListener('click', function () { setVol(volCur + 1); });
    jeqEl = h('div', { class: 'jeq' }, [
      h('div', { class: 'blob b1' }), h('div', { class: 'blob b2' }), h('div', { class: 'blob b3' }),
      h('div', { class: 'wrap' }, [
        h('div', { class: 'hd' }, [svg(ICON.jeq), h('span', { text: "J'EQ" })]),
        h('div', { class: 'pane' }, [
          h('div', { class: 'lb', text: 'Volume master' }),
          h('div', { class: 'sb', text: 'Terhubung ke volume media HP' }),
          big,
          h('div', { class: 'sl' }, [minus, rng, plus])
        ])
      ])
    ]);

    // --- navigasi kaca ---
    navEl = h('div', { class: 'nav' });
    TABS.forEach(function (t, i) {
      var el = h('div', { class: 't' }, [svg(t.ic), h('span', { text: t.name })]);
      el.addEventListener('click', function () { openTab(i); });
      tabEls.push(el); navEl.appendChild(el);
    });
    sh.appendChild(jeqEl); sh.appendChild(navEl);
    host.style.setProperty('all', 'initial');

    // --- HUD (dipasang di elemen layar penuh bila sedang fullscreen) ---
    hudHost = document.createElement('div');
    var hs = hudHost.attachShadow({ mode: 'open' });
    css(PANEL_CSS, hs);
    hudEl = h('div', { class: 'hud' });
    hs.appendChild(hudEl);
    hudHost.style.setProperty('all', 'initial');
    readVol();
  }

  function mount() {
    if (!document.documentElement) return;
    if (!host) build();
    if (!host.isConnected) document.documentElement.appendChild(host);
    sync();
  }
  document.addEventListener('fullscreenchange', function () { resetZoom(); mount(); });
  document.addEventListener('webkitfullscreenchange', function () { resetZoom(); mount(); });
  window.addEventListener('popstate', function () { setTimeout(mount, 50); });
  window.addEventListener('yt-navigate-finish', function () { setTimeout(mount, 50); });
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', mount); else mount();
  setInterval(mount, 400);

  /* ===== 8. HUD & gestur pemutar (meniru JefzYT) ===== */
  function vid() { return document.querySelector('video.html5-main-video') || document.querySelector('video'); }
  function boxRect() {
    if (fsEl()) return { l: 0, t: 0, r: innerWidth, b: innerHeight, w: innerWidth, h: innerHeight };
    var v = vid(); if (!v) return null;
    var p = v.closest('.html5-video-player') || v.parentElement || v;
    var r = p.getBoundingClientRect();
    if (r.height < 40 || r.width < 40) return null;
    return { l: r.left, t: r.top, r: r.right, b: r.bottom, w: r.width, h: r.height };
  }
  function hud(text) {
    if (!hudEl) return;
    var par = fsEl() || document.documentElement;
    if (hudHost.parentNode !== par) par.appendChild(hudHost);
    var b = boxRect();
    if (b) { hudEl.style.setProperty('left', (b.l + b.w / 2) + 'px'); hudEl.style.setProperty('top', (b.t + b.h / 2) + 'px'); }
    hudEl.textContent = text;
    hudEl.style.setProperty('opacity', '1');
    clearTimeout(hudTimer);
    hudTimer = setTimeout(function () { hudEl.style.setProperty('opacity', '0'); }, 450);
  }

  // zoom cubit: "Zoom to fill" / "Original"
  var filled = false;
  function fillF() {
    var v = vid(), b = boxRect();
    if (!v || !b || !v.offsetWidth || !v.offsetHeight) return 1;
    return Math.max(b.w / v.offsetWidth, b.h / v.offsetHeight);
  }
  function setScale(s, anim) {
    var v = vid(); if (!v) return;
    v.style.setProperty('transition', anim ? 'transform .18s' : 'none', 'important');
    v.style.setProperty('transform', 'scale(' + s + ')', 'important');
  }
  function resetZoom() {
    filled = false;
    var v = vid(); if (!v) return;
    v.style.removeProperty('transform'); v.style.removeProperty('transition');
  }
  document.addEventListener('loadedmetadata', function (e) { if (e.target && e.target.tagName === 'VIDEO') resetZoom(); }, true);

  function enterFs() {
    var btn = pickEl(['button.fullscreen-icon', '.fullscreen-icon', 'button[aria-label*="ull screen" i]', 'button[aria-label*="ayar penuh" i]', '.ytp-fullscreen-button']);
    if (btn) { try { btn.click(); return; } catch (e) {} }
    var v = vid(); if (!v) return;
    var el = v.closest('.html5-video-player') || v.parentElement;
    var f = el && (el.requestFullscreen || el.webkitRequestFullscreen);
    if (f) try { f.call(el); } catch (e) {}
  }
  function exitFs() {
    var f = document.exitFullscreen || document.webkitExitFullscreen;
    if (f) try { f.call(document); } catch (e) {}
  }
  function minimize() {
    var btn = pickEl(['button[aria-label*="inimi" i]', 'button[aria-label*="ollapse" i]', 'button.collapse-button']);
    if (btn) { try { btn.click(); hud('Mini player'); } catch (e) {} }
  }

  var G = null, lastTap = 0, lastTapX = 0;
  function dist(a, b) { var x = a.clientX - b.clientX, y = a.clientY - b.clientY; return Math.sqrt(x * x + y * y); }
  function clamp(v, a, b) { return Math.max(a, Math.min(b, v)); }

  function skipTab(path) {
    for (var i = 0; i < path.length; i++) {
      var n = path[i];
      if (!n || n.nodeType !== 1) continue;
      if (n.tagName === 'INPUT' || n.tagName === 'TEXTAREA') return true;
      if (/CHIP|SHELF|CAROUSEL|HORIZONTAL|REEL|SLIDER|SCROLLER/i.test(n.tagName)) return true;
      if (n.scrollWidth > n.clientWidth + 4) {
        var ox = ''; try { ox = getComputedStyle(n).overflowX; } catch (e) {}
        if (ox === 'auto' || ox === 'scroll') return true;
      }
    }
    return false;
  }

  function onStart(e) {
    var t = e.touches[0], now = Date.now();
    if (e.touches.length > 1) {
      if (G && G.kind === 'player' && !G.pinch) {
        clearTimeout(G.holdTimer);
        if (G.hold) endHold();
        G.pinch = { d0: dist(e.touches[0], e.touches[1]) || 1, acc: 1 }; G.moved = true;
      }
      return;
    }
    var path = e.composedPath ? e.composedPath() : [e.target];
    G = { x: t.clientX, y: t.clientY, ly: t.clientY, t: now, moved: false, axis: null, kind: null, done: false, hold: false, dt: false, totalUp: 0, vs: false };
    var k = kindOf();
    if (k === 'watch' && !jeqOpen) {
      var b = boxRect();
      var tag = path[0] && path[0].tagName;
      var inBox = b && t.clientX >= b.l && t.clientX <= b.r && t.clientY >= b.t && t.clientY <= b.b;
      var onCtl = tag === 'BUTTON' || tag === 'A' || tag === 'INPUT' || (path[0] && path[0].getAttribute && path[0].getAttribute('role') === 'slider');
      if (inBox && !onCtl && t.clientY < b.b - 64) {
        G.kind = 'player'; G.box = b; G.fs = !!fsEl();
        if (now - lastTap < 320 && Math.abs(t.clientX - lastTapX) < 80) { G.dt = true; e.stopImmediatePropagation(); }
        G.holdTimer = setTimeout(startHold, 450);
      }
    } else if ((k === 'feed' || jeqOpen) && !fsEl() && activeTab() >= 0) {
      if (!skipTab(path)) G.kind = 'tab';
    }
  }

  function startHold() {
    if (!G || G.moved || G.kind !== 'player') return;
    var v = vid(); if (!v) return;
    G.hold = true; G.rate = v.playbackRate;
    v.playbackRate = 2; hud('⏩ 2x');
  }
  function endHold() {
    var v = vid();
    if (v && G && G.rate) v.playbackRate = G.rate;
    if (G) G.hold = false;
  }

  function onMove(e) {
    if (!G || G.kind !== 'player') return;
    if (e.touches.length >= 2 && G.pinch) {
      e.preventDefault();
      var a = clamp(dist(e.touches[0], e.touches[1]) / G.pinch.d0, 0.6, 3);
      G.pinch.acc = a;
      setScale((filled ? fillF() : 1) * a, false);
      return;
    }
    if (G.pinch || G.done) { e.preventDefault(); return; }
    var t = e.touches[0], dx = t.clientX - G.x, dy = t.clientY - G.y;
    if (!G.moved && (Math.abs(dx) > 10 || Math.abs(dy) > 10)) { G.moved = true; clearTimeout(G.holdTimer); }
    if (G.hold) { e.preventDefault(); return; }
    if (!G.moved) return;
    if (!G.axis) G.axis = Math.abs(dy) > Math.abs(dx) ? 'v' : 'h';
    if (G.axis !== 'v') return;
    e.preventDefault();
    var inc = (G.ly - t.clientY) / G.box.h;   // naik = positif, seperti JefzYT
    G.ly = t.clientY;
    G.totalUp = (G.y - t.clientY);
    var rx = (G.x - G.box.l) / G.box.w;
    if (G.fs) {
      if (rx > 0.3 && rx < 0.7) {
        if (G.totalUp < -80) { G.done = true; exitFs(); }
      } else if (rx <= 0.3) {
        try { var n = nat(); if (n) hud('☀ ' + n.brightnessBy(inc) + '%'); } catch (x) {}
      } else {
        try { var m = nat(); if (m) { if (!G.vs) { m.volumeStart(); G.vs = true; } hud('🔊 ' + m.volumeBy(inc) + '%'); } } catch (x) {}
      }
    } else if (G.totalUp > 80) { G.done = true; enterFs(); }
    else if (G.totalUp < -80) { G.done = true; minimize(); }
  }

  function onEnd(e) {
    if (!G) return;
    var g = G;
    if (g.kind === 'player') {
      clearTimeout(g.holdTimer);
      if (g.pinch) {
        var a = g.pinch.acc;
        if (!filled && a > 1.1) { filled = true; hud('Zoom to fill'); }
        else if (filled && a < 0.92) { filled = false; hud('Original'); }
        setScale(filled ? fillF() : 1, true);
        g.pinch = null; g.done = true; g.moved = true;
        if (e.touches.length === 0) G = null;
        return;
      }
      if (g.hold) { endHold(); e.preventDefault(); G = null; return; }
      var now = Date.now();
      if (!g.moved && !g.done && now - g.t < 300) {
        if (g.dt || (now - lastTap < 320 && Math.abs(g.x - lastTapX) < 80)) {
          e.preventDefault(); e.stopImmediatePropagation();
          var v = vid();
          if (v) {
            var right = g.x > g.box.l + g.box.w / 2;
            var np = v.currentTime + (right ? 10 : -10);
            v.currentTime = clamp(np, 0, isFinite(v.duration) ? v.duration : np);
            hud(right ? '10 sec ⏩' : '⏪ 10 sec');
          }
          lastTap = 0;
        } else { lastTap = now; lastTapX = g.x; }
      }
      if (g.done) e.preventDefault();
    } else if (g.kind === 'tab' && e.changedTouches && e.changedTouches.length) {
      var c = e.changedTouches[0], dx = c.clientX - g.x, dy = c.clientY - g.y;
      if (Math.abs(dx) > 90 && Math.abs(dx) > Math.abs(dy) * 1.5) {
        var at = activeTab();
        if (at >= 0) openTab(at + (dx < 0 ? 1 : -1));
      }
    }
    G = null;
  }

  document.addEventListener('touchstart', onStart, { capture: true, passive: false });
  document.addEventListener('touchmove', onMove, { capture: true, passive: false });
  document.addEventListener('touchend', onEnd, { capture: true, passive: false });
  document.addEventListener('touchcancel', function () { if (G) { clearTimeout(G.holdTimer); if (G.hold) endHold(); } G = null; }, { capture: true, passive: true });
})();
