(function () {
  'use strict';
  if (window.__jcLoaded) return;
  window.__jcLoaded = true;
  var VIS = true;   // false = halaman tab ini sedang tersembunyi: timer dihentikan supaya tab aktif tetap mulus
  window.__jcVis = function (v) { VIS = !!v; };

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
    if (!S.adblock || !VIS) return;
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
    if (!VIS) return;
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
      try { var nn = nat(); if (nn) nn.sync(JSON.stringify(S)); } catch (e) {}
      if (key === 'enabled') { if (S.enabled) tryHook(); if (A.ctx) routeAll(); }
      else if (key === 'swap' || key === 'limiter') { if (A.ctx) wire(); }
      else if (key !== 'adblock') params();
      return true;
    },
    beep: beep
  };
  window.__jcApply = function (str) {
    try {
      var o = nativeParse(str);
      for (k in DEF) if (o && typeof o[k] === typeof DEF[k]) S[k] = o[k];
      if (A.ctx) { wire(); params(); routeAll(); }
      if (S.enabled) tryHook();
      try { if (window.__jcRedraw) window.__jcRedraw(); } catch (e) {}
    } catch (e) {}
  };

  /* ===== 5. Tema "Glasses Blur Water": tembus total, latar HITAM / gambar halaman yang di-blur ===== */
  // Daftar elemen halaman (feed, watch, playlist/Mix, channel, search, komentar...) yang latarnya dibuat tembus.
  var PAGE_SEL = [
    'html', 'body', 'ytm-app', '#app', '.page-container', '.mobile-topbar-header-content',
    'ytm-browse', 'ytm-search', 'ytm-watch', 'ytm-playlist', 'ytm-channel', 'ytm-feed', 'ytm-shorts', 'ytm-reel-player-overlay-renderer',
    'ytm-section-list-renderer', 'ytm-item-section-renderer', 'ytm-rich-grid-renderer', 'ytm-rich-section-renderer', 'ytm-shelf-renderer',
    'ytm-single-column-browse-results-renderer', 'ytm-single-column-watch-next-results-renderer', 'ytm-tabbed-search-results-renderer',
    'ytm-slim-video-metadata-section-renderer', 'ytm-slim-video-information-renderer', 'ytm-slim-video-action-bar-renderer', 'ytm-slim-owner-renderer',
    'ytm-comments-entry-point-header-renderer', 'ytm-structured-description-content-renderer',
    'ytm-playlist-panel-renderer', 'ytm-playlist-header-renderer', 'ytm-playlist-video-list-renderer', 'ytm-playlist-sidebar-renderer',
    'ytm-c4-tabbed-header-renderer', 'ytm-channel-tab-renderer', 'ytm-feed-filter-chip-bar-renderer', 'ytm-chip-cloud-renderer',
    'ytm-compact-autoplay-renderer', 'ytm-related-chip-cloud-renderer', 'ytm-engagement-panel-title-header-renderer',
    '.watch-page-content', '.watch-below-the-player', '.slim-video-metadata-header', '.single-column-watch-next-modern-panels',
    '.page-container > *', 'ytm-browse > *', 'ytm-watch > *'
  ].join(',');
  var CARD_SEL = 'ytm-media-item,ytm-compact-video-renderer,ytm-video-with-context-renderer,ytm-playlist-video-renderer,ytm-playlist-panel-video-renderer,ytm-compact-playlist-renderer,ytm-compact-radio-renderer';
  var SHEET_SEL = 'ytm-bottom-sheet-renderer,.bottom-sheet-renderer,ytm-menu,ytm-engagement-panel,ytm-engagement-panel-section-list-renderer,ytm-comments-sheet,.engagement-panel,ytm-dialog,.dialog-container';

  // Gradasi tepi bawah bar atas: penuh sampai 45% tinggi, lalu memudar halus (smoothstep) ke transparan - sama dengan Blur.bitmap(fade=true) JefzYT.
  var FADE = (function () {
    var st = [], i, t, u, f;
    for (i = 0; i <= 8; i++) { t = 0.45 + 0.55 * i / 8; u = 1 - (t - 0.45) / 0.55; f = u * u * (3 - 2 * u); st.push('rgba(0,0,0,' + f.toFixed(3) + ') ' + (t * 100).toFixed(1) + '%'); }
    return 'linear-gradient(#000 0,#000 45%,' + st.join(',') + ')';
  })();

  var THEME_CSS = [
    'html,html[dark],html:not([dark]),:root,body,ytm-app{color-scheme:dark!important;',
    '--yt-spec-base-background:transparent!important;--yt-spec-general-background-a:transparent!important;--yt-spec-general-background-b:transparent!important;--yt-spec-general-background-c:transparent!important;',
    '--yt-spec-brand-background-solid:transparent!important;--yt-spec-brand-background-primary:transparent!important;--yt-spec-static-brand-black:transparent!important;',
    '--yt-spec-raised-background:rgba(255,255,255,.18)!important;--yt-spec-additive-background:rgba(255,255,255,.12)!important;',
    '--yt-spec-menu-background:rgba(8,8,8,.9)!important;--yt-spec-10-percent-layer:rgba(255,255,255,.18)!important;--yt-spec-outline:rgba(255,255,255,.3)!important;',
    '--yt-spec-badge-chip-background:rgba(255,255,255,.16)!important;--yt-spec-touch-response:rgba(255,255,255,.2)!important;',
    '--yt-spec-text-primary:#fff!important;--yt-spec-text-secondary:#D6D6D6!important;--yt-spec-icon-active-other:#fff!important;--yt-spec-icon-inactive:#D6D6D6!important}',
    PAGE_SEL, '{background:transparent!important;background-color:transparent!important}',
    // tab bawah bawaan YouTube disembunyikan (diganti navigasi kaca)
    'ytm-pivot-bar-renderer,.pivot-bar-renderer{display:none!important;background:transparent!important;border:0!important;box-shadow:none!important;-webkit-backdrop-filter:none!important;backdrop-filter:none!important}',
    // bilah atas: satu pita kaca blur yang ikut menutupi status bar, tepi bawah digradasi (tanpa garis/tepi solid, seperti JefzYT)
    'ytm-mobile-topbar-renderer,header.mobile-topbar-header{background:transparent!important;border:0!important;box-shadow:none!important}',
    '.jc-hdr{box-sizing:border-box!important;padding-top:var(--jc-top,0px)!important;height:calc(var(--jc-h0,48px) + var(--jc-top,0px))!important;isolation:isolate}',
    '.jc-hdr::before{content:"";position:absolute;left:0;right:0;top:0;bottom:0;z-index:-1;pointer-events:none;background:rgba(0,0,0,.55);-webkit-backdrop-filter:blur(14px);backdrop-filter:blur(14px);-webkit-mask-image:' + FADE + ';mask-image:' + FADE + '}',
    // beranda: bar atas YouTube disembunyikan (diganti header JefzYT di lapisan sendiri); ruangnya tetap ada supaya isi tidak bergeser
    'html.jc-home ytm-mobile-topbar-renderer,html.jc-home header.mobile-topbar-header,html.jc-home ytm-feed-filter-chip-bar-renderer,html.jc-home ytm-chip-cloud-renderer{opacity:0!important;pointer-events:none!important}',
    'html.jc-home .jc-hdr::before{display:none!important}',
    // tarik ke bawah (mini player): isi di bawah video memudar, video tetap jelas
    'html.jc-drag .watch-below-the-player,html.jc-drag .single-column-watch-next-modern-panels,html.jc-drag ytm-single-column-watch-next-results-renderer,html.jc-drag .slim-video-metadata-header{opacity:var(--jc-fade,1)!important}',
    'html.jc-hfix{padding-top:var(--jc-top,0px)!important}',
    'html.jc-hfix ytm-feed-filter-chip-bar-renderer,html.jc-hfix ytm-chip-cloud-renderer{top:calc(var(--jc-h0,48px) + var(--jc-top,0px))!important}',
    // halaman video: pemutar turun sebesar status bar (area di belakang status bar = latar blur)
    'html.jc-watch{padding-top:var(--jc-top,0px)!important}',
    'html.jc-watch #player-container-id,html.jc-watch .player-container{top:var(--jc-top,0px)!important}',
    'ytm-chip-cloud-chip-renderer .chip-container,.ytChipShapeInactive,.ytChipShapeChip{background:rgba(0,0,0,.33)!important;border:1px solid rgba(255,255,255,.33)!important;border-radius:30px!important;color:#fff!important}',
    'ytm-chip-cloud-chip-renderer.selected .chip-container,.ytChipShapeActive{background:#fff!important;color:#000!important}',
    // kartu video: kaca
    'ytm-media-item{background:linear-gradient(135deg,rgba(255,255,255,.17),rgba(255,255,255,.04))!important;border:1px solid rgba(255,255,255,.16)!important;border-radius:18px!important;margin:0 8px 10px!important;padding:8px!important;overflow:hidden}',
    'ytm-compact-video-renderer,ytm-video-with-context-renderer,ytm-playlist-video-renderer,ytm-playlist-panel-video-renderer,ytm-compact-playlist-renderer,ytm-compact-radio-renderer{background:rgba(255,255,255,.08)!important;border-radius:14px!important}',
    'ytm-media-item .media-item-thumbnail-container,ytm-media-item ytm-thumbnail-cover,ytm-media-item ytm-thumbnail{border-radius:12px!important;overflow:hidden}',
    'ytm-media-item .subhead,ytm-media-item ytm-badge-and-byline-renderer{color:#D6D6D6!important}',
    // menu / panel komentar / bottom sheet: kaca gelap + blur
    SHEET_SEL, '{background:rgba(8,8,8,.82)!important;-webkit-backdrop-filter:blur(22px);backdrop-filter:blur(22px)}',
    // area pemutar: sentuhan ditangani gestur sendiri (tanpa scroll bawaan), latar video tetap hitam
    'html.jc-watch #player-container-id,html.jc-watch .player-container,html.jc-watch .html5-video-player,html.jc-watch ytm-custom-control{touch-action:none!important}',
    'html.jc-feed body::after{content:"";display:block;height:calc(70px + var(--jc-bot,0px) + var(--jc-mini,0px))}',
    // halaman J\'EQ terbuka: sembunyikan halaman YouTube (audio/video tetap jalan)
    'html.jc-jeq ytm-app{visibility:hidden!important}',
    // header JefzYT menggantikan bar atas YouTube (logo/cari/akun): bar asli dibuang, isi mulai tepat di bawah header kita
    'html.jc-home ytm-mobile-topbar-renderer,html.jc-home header.mobile-topbar-header,html.jc-home ytm-feed-filter-chip-bar-renderer,html.jc-home ytm-chip-cloud-renderer{display:none!important}',
    'html.jc-home,html.jc-home.jc-hfix{padding-top:var(--jc-pad,0px)!important}',
    'html.jc-search ytm-mobile-topbar-renderer,html.jc-search header.mobile-topbar-header{display:none!important}',
    'html.jc-search,html.jc-search.jc-hfix{padding-top:calc(var(--jc-top,0px) + 62px)!important}',
    // halaman video: tanpa logo/cari YouTube, judul rapat ke video, latar di bawah video = halaman sebelumnya (dikaburkan aplikasi) + gradasi
    'html.jc-watch ytm-mobile-topbar-renderer,html.jc-watch header.mobile-topbar-header,html.jc-watch ytm-slim-video-action-bar-renderer{display:none!important}',
    'html.jc-watch body::before{content:"";position:fixed;left:0;right:0;bottom:0;top:calc(var(--jc-vb,56vw) - 26px);background:rgba(0,0,0,.55);-webkit-mask-image:linear-gradient(transparent,#000 26px);mask-image:linear-gradient(transparent,#000 26px);pointer-events:none;z-index:-1}',
    'html.jc-watch body::after{content:"";position:fixed;left:0;right:0;top:0;height:var(--jc-top,0px);background:#000;z-index:3;pointer-events:none}',
    'html.jc-watch ytm-slim-video-metadata-section-renderer,html.jc-watch .slim-video-metadata-header,html.jc-watch ytm-slim-video-information-renderer{padding-top:2px!important;margin-top:0!important}',
    // titik tiga di kartu: bubble kaca (menunya diganti dropdown aplikasi)
    'ytm-media-item .media-item-menu button,ytm-media-item ytm-menu-renderer button,ytm-compact-video-renderer ytm-menu-renderer button,ytm-playlist-video-renderer ytm-menu-renderer button{background:rgba(0,0,0,.33)!important;border:1px solid rgba(255,255,255,.33)!important;border-radius:50%!important}',
    'html.jc-auto ytm-bottom-sheet-renderer,html.jc-auto .bottom-sheet-renderer,html.jc-auto ytm-menu,html.jc-auto ytm-dialog,html.jc-auto .dialog-container,html.jc-auto ytm-engagement-panel{opacity:0!important;pointer-events:none!important}',
    // halaman You: koleksi dua kolom
    'html.jc-you ytm-horizontal-list-renderer .horizontal-list-items{display:grid!important;grid-template-columns:1fr 1fr!important;gap:8px!important;overflow:visible!important;white-space:normal!important;width:auto!important}',
    'html.jc-you ytm-horizontal-list-renderer .horizontal-list-items>*{width:auto!important;min-width:0!important;max-width:none!important}'
  ].join('');
  css(THEME_CSS, document);

  // Cadangan: elemen besar yang tetap punya warna solid (tergantung versi YouTube) dibuat tembus lewat JS.
  var CLR_SKIP = /^(VIDEO|IMG|CANVAS|SVG|BUTTON|INPUT|DIALOG|YTM-MEDIA-ITEM|YTM-COMPACT-VIDEO-RENDERER|YTM-VIDEO-WITH-CONTEXT-RENDERER|YTM-PLAYLIST-VIDEO-RENDERER|YTM-PLAYLIST-PANEL-VIDEO-RENDERER|YTM-BOTTOM-SHEET-RENDERER|YTM-MENU|YTM-ENGAGEMENT-PANEL.*|YTM-COMMENT.*|YTM-MOBILE-TOPBAR-RENDERER|YTM-CHIP-CLOUD.*|YTM-PIVOT.*)$/;
  function isOpaque(el) {
    var c = ''; try { c = getComputedStyle(el).backgroundColor; } catch (e) { return false; }
    if (!c || c === 'transparent') return false;
    var m = c.match(/rgba?\(([^)]+)\)/); if (!m) return false;
    var p = m[1].split(','); return p.length < 4 || parseFloat(p[3]) > 0.5;
  }
  function clearBg() {
    var root = document.querySelector('ytm-app') || document.body; if (!root) return;
    var q = [root], d = [0], n = 0, W = window.innerWidth, i = 0;
    while (i < q.length && n < 1200) {
      var el = q[i], dep = d[i]; i++; n++;
      if (!el || el.nodeType !== 1) continue;
      var tg = el.tagName, cn = typeof el.className === 'string' ? el.className : '';
      if (CLR_SKIP.test(tg) || /html5-video-player|mini|bottom-sheet|dialog|toast|snackbar/i.test(cn) || el.id === 'player' || (el.getAttribute && el.getAttribute('role') === 'dialog')) continue;
      if (el.offsetWidth >= W * 0.9 && el.offsetHeight > 24 && isOpaque(el)) el.style.setProperty('background-color', 'transparent', 'important');
      if (dep < 9) for (var c = el.firstElementChild; c; c = c.nextElementSibling) { q.push(c); d.push(dep + 1); }
    }
  }
  var clrT = 0;
  function clearSoon() { clearTimeout(clrT); clrT = setTimeout(clearBg, 250); }
  setTimeout(clearBg, 1200); setTimeout(clearBg, 3500);   // tanpa MutationObserver / interval berat

  /* ===== 6. Jembatan ke aplikasi (hanya dari halaman YouTube) ===== */
  var YT = /(^|\.)youtube\.com$/.test(location.hostname);
  function nat() { try { return YT ? window.JcNative : null; } catch (e) { return null; } }

  var insT = 0, insB = 0;
  window.__jcInset = function (t, b) {
    insT = +t || 0; insB = +b || 0;
    var st = document.documentElement.style;
    st.setProperty('--jc-top', insT + 'px'); st.setProperty('--jc-bot', insB + 'px');
  };
  function pullInset() { try { var n = nat(); if (n) { var a = String(n.getInsets()).split(','); window.__jcInset(a[0], a[1]); } } catch (e) {} }
  pullInset(); setInterval(function () { if (VIS) pullInset(); }, 1500);

  /* ===== 6b. Latar: HITAM kalau kosong; kalau halaman punya gambar/thumbnail -> dipakai sebagai latar blur ===== */
  var curBg = null, lastWatchBg = '';
  function imgUrlFor() {
    var p = location.pathname, qs;
    try { qs = new URLSearchParams(location.search); } catch (e) { qs = { get: function () { return null; } }; }
    if (p.indexOf('/watch') === 0) { var v = qs.get('v'); return v ? 'https://i.ytimg.com/vi/' + v + '/mqdefault.jpg' : ''; }
    if (p.indexOf('/shorts/') === 0) { var id = p.split('/')[2]; return id ? 'https://i.ytimg.com/vi/' + id + '/mqdefault.jpg' : ''; }
    if (p === '/' || p === '' || p.indexOf('/feed/subscriptions') === 0 || p.indexOf('/results') === 0 || p.indexOf('/feed/trending') === 0) return '';
    // Playlist / Mix / channel / You / dll: pakai gambar terbesar yang tampak di bagian atas halaman
    var best = '', bs = 0, imgs = document.querySelectorAll('ytm-app img'), H = window.innerHeight;
    for (var i = 0; i < imgs.length; i++) {
      var im = imgs[i], src = im.currentSrc || im.src || '';
      if (!/ytimg\.com|ggpht\.com|googleusercontent\.com/.test(src)) continue;
      var r = im.getBoundingClientRect();
      if (r.width < 100 || r.bottom < 0 || r.top > H * 0.7) continue;
      var a = r.width * r.height;
      if (a > bs) { bs = a; best = src; }
    }
    return best;
  }
  function wantBg() {
    var u = imgUrlFor(), p = location.pathname;
    if (p.indexOf('/watch') === 0 || p.indexOf('/shorts/') === 0) lastWatchBg = u;
    if (jeqOpen) { var v = vid(); return (v && !v.paused && lastWatchBg) ? lastWatchBg : ''; }
    return u;
  }
  // Ambient beranda (seperti JefzYT): thumbnail video teratas & terbawah yang tampak, di-blur sebagai latar
  function ambient() {
    var imgs = document.querySelectorAll('ytm-app img'), H = window.innerHeight, a = '', b = '', ty = 1e9, by = -1e9;
    for (var i = 0; i < imgs.length; i++) {
      var im = imgs[i], src = im.currentSrc || im.src || '';
      if (!/ytimg\.com\/vi/.test(src)) continue;
      var r = im.getBoundingClientRect();
      if (r.width < 100 || r.bottom <= 0 || r.top >= H) continue;
      if (r.top < ty) { ty = r.top; a = src; }
      if (r.top > by) { by = r.top; b = src; }
    }
    return [a, b];
  }
  function pushBg() {
    var n = nat(); if (!n) return;
    if (!jeqOpen && isHome()) {
      var am = ambient(), key = 'A|' + am[0] + '|' + am[1];
      if (key === curBg) return;
      curBg = key;
      try { n.bg2(am[0], am[1]); } catch (e) {}
      return;
    }
    var u = wantBg();
    if (u === curBg) return;
    curBg = u;
    try { n.bg(u); } catch (e) {}
  }
  window.__jcShow = function () { curBg = null; lastShow = null; pushBg(); pullInset(); try { sync(); } catch (e) {} };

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
    like: 'M1,21h4L5,9L1,9v12zM23,10c0,-1.1 -0.9,-2 -2,-2h-6.31l0.95,-4.57 0.03,-0.32c0,-0.41 -0.17,-0.79 -0.44,-1.06L14.17,1 7.59,7.59C7.22,7.95 7,8.45 7,9v10c0,1.1 0.9,2 2,2h9c0.83,0 1.54,-0.5 1.84,-1.22l3.02,-7.05c0.09,-0.23 0.14,-0.47 0.14,-0.73v-2z',
    dislike: 'M15,3H6c-0.83,0 -1.54,0.5 -1.84,1.22l-3.02,7.05c-0.09,0.23 -0.14,0.47 -0.14,0.73v2c0,1.1 0.9,2 2,2h6.31l-0.95,4.57 -0.03,0.32c0,0.41 0.17,0.79 0.44,1.06L9.83,23l6.59,-6.59c0.36,-0.36 0.58,-0.86 0.58,-1.41V5c0,-1.1 -0.9,-2 -2,-2zM19,3v12h4V3h-4z',
    share: 'M18,16.08c-0.76,0 -1.44,0.3 -1.96,0.77L8.91,12.7c0.05,-0.23 0.09,-0.46 0.09,-0.7s-0.04,-0.47 -0.09,-0.7l7.05,-4.11c0.54,0.5 1.25,0.81 2.04,0.81 1.66,0 3,-1.34 3,-3s-1.34,-3 -3,-3 -3,1.34 -3,3c0,0.24 0.04,0.47 0.09,0.7L8.04,9.81C7.5,9.31 6.79,9 6,9c-1.66,0 -3,1.34 -3,3s1.34,3 3,3c0.79,0 1.5,-0.31 2.04,-0.81l7.12,4.16c-0.05,0.21 -0.08,0.43 -0.08,0.65 0,1.61 1.31,2.92 2.92,2.92 1.61,0 2.92,-1.31 2.92,-2.92s-1.31,-2.92 -2.92,-2.92z',
    download: 'M19,9h-4V3H9v6H5l7,7 7,-7zM5,18v2h14v-2H5z',
    mix: 'M10,16.5l6,-4.5 -6,-4.5v9zM12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2z',
    repeat: 'M7,7h10v3l4,-4 -4,-4v3H5v6h2V7zm10,10H7v-3l-4,4 4,4v-3h12v-6h-2v4z',
    speed: 'M20.38,8.57l-1.23,1.85a8,8 0,0 1,-0.22 7.58H5.07A8,8 0,0 1,15.58 6.85l1.85,-1.23A10,10 0,0 0,3.35 19a2,2 0,0 0,1.72 1h13.85a2,2 0,0 0,1.74 -1,10 10,0 0,0 -0.27,-10.44zM10.59,15.41a2,2 0,0 0,2.83 0l5.66,-8.49 -8.49,5.66a2,2 0,0 0,0 2.83z',
    back: 'M20,11H7.83l5.59,-5.59L12,4l-8,8 8,8 1.41,-1.41L7.83,13H20v-2z',
    history: 'M13,3c-4.97,0 -9,4.03 -9,9L1,12l3.89,3.89 0.07,0.14L9,12L6,12c0,-3.87 3.13,-7 7,-7s7,3.13 7,7 -3.13,7 -7,7c-1.93,0 -3.68,-0.79 -4.94,-2.06l-1.42,1.42C8.27,19.99 10.51,21 13,21c4.97,0 9,-4.03 9,-9s-4.03,-9 -9,-9zM12,8v5l4.28,2.54 0.72,-1.21 -3.5,-2.08L13.5,8L12,8z',
    close: 'M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59 13.41,12z',
    save: 'M17,3H7c-1.1,0 -1.99,0.9 -1.99,2L5,21l7,-3 7,3V5c0,-1.1 -0.9,-2 -2,-2z',
    search: 'M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z',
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
    '.nav{position:fixed;left:0;right:0;bottom:0;box-sizing:border-box;height:calc(58px + var(--jc-bot,0px));padding:4px 8px calc(4px + var(--jc-bot,0px));display:flex;z-index:2147483646;pointer-events:none;transition:transform .14s cubic-bezier(0,0,.2,1)}' +
    '.nav.hide{transform:translateY(calc(66px + var(--jc-bot,0px)))}' +
    '.t{flex:1;min-width:0;margin:0 3px;pointer-events:auto;display:flex;flex-direction:column;align-items:center;justify-content:center;border-radius:22px;background:rgba(0,0,0,.33);border:1px solid rgba(255,255,255,.33);-webkit-backdrop-filter:blur(18px);backdrop-filter:blur(18px);color:#fff;font-size:10px;user-select:none;-webkit-user-select:none}' +
    '.nav.hide .t{pointer-events:none}' +
    '.t.on{background:rgba(255,255,255,.4);border-color:rgba(255,255,255,.67)}' +
    '.t svg{width:22px;height:22px}.t span{padding-top:2px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;max-width:100%}' +
    // halaman J'EQ: TRANSPARAN (latar hitam / blur thumbnail dari aplikasi tembus), tanpa warna biru
    '.jeq{position:fixed;left:0;right:0;top:0;bottom:0;display:none;background:transparent;overflow:hidden;color:#fff;z-index:2147483645}' +
    '.jeq.open{display:block}' +
    '.wrap{position:relative;height:100%;box-sizing:border-box;overflow:auto;padding:var(--jc-top,0px) 14px 96px;-webkit-overflow-scrolling:touch}' +
    '.hd{display:flex;align-items:center;gap:8px;height:54px;font-size:21px;font-weight:700}.hd svg{width:26px;height:26px}' +
    '.pane{background:rgba(255,255,255,.14);border:1px solid rgba(255,255,255,.3);border-radius:26px;padding:18px;margin-top:12px;-webkit-backdrop-filter:blur(18px);backdrop-filter:blur(18px)}' +
    '.ptl{font-size:12px;font-weight:700;letter-spacing:.08em;text-transform:uppercase;color:#D6D6D6;margin-bottom:10px}' +
    '.lb{font-size:15px;font-weight:600}.sb{font-size:12px;color:#D6D6D6;margin-top:2px}' +
    '.row{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:6px 0}.row>div:first-child{min-width:0}' +
    '.val{flex:none;font-size:14px;font-weight:700;color:#fff;font-variant-numeric:tabular-nums}' +
    '.hr{height:1px;background:rgba(255,255,255,.16);margin:10px 0}' +
    '.big{font-size:46px;font-weight:700;text-align:center;margin:12px 0 4px}' +
    '.sl{display:flex;align-items:center;gap:10px}' +
    '.sl button{flex:none;width:44px;height:44px;border-radius:50%;border:1px solid rgba(255,255,255,.35);background:rgba(255,255,255,.16);color:#fff;font-size:24px;line-height:1}' +
    '.sw{flex:none;width:52px;height:30px;border-radius:15px;background:rgba(255,255,255,.25);position:relative;transition:background .2s}' +
    '.sw::after{content:"";position:absolute;top:3px;left:3px;width:24px;height:24px;border-radius:50%;background:#fff;transition:transform .2s;box-shadow:0 1px 4px rgba(0,0,0,.4)}' +
    '.sw.on{background:rgba(255,255,255,.7)}.sw.on::after{transform:translateX(22px)}' +
    '.btn{display:block;width:100%;height:46px;margin-top:6px;border-radius:23px;border:1px solid rgba(255,255,255,.35);background:rgba(255,255,255,.16);color:#fff;font-size:15px;font-weight:600}' +
    'input[type=range]{-webkit-appearance:none;appearance:none;display:block;width:100%;min-width:0;height:40px;background:transparent;margin:0}' +
    '.sl input[type=range]{flex:1;width:auto}' +
    'input[type=range]::-webkit-slider-runnable-track{height:10px;border-radius:6px;background:linear-gradient(to right,#fff 0,#fff var(--p,50%),rgba(255,255,255,.25) var(--p,50%),rgba(255,255,255,.25) 100%)}' +
    'input[type=range]::-webkit-slider-thumb{-webkit-appearance:none;width:28px;height:28px;margin-top:-9px;border-radius:50%;background:#fff;box-shadow:0 2px 8px rgba(0,0,0,.4)}' +
    '.scrim{position:fixed;left:0;right:0;top:0;height:calc(var(--jc-top,0px) + var(--sh,44px));z-index:2147483644;pointer-events:none;display:none;background:rgba(0,0,0,.55);-webkit-backdrop-filter:blur(14px);backdrop-filter:blur(14px);-webkit-mask-image:' + FADE + ';mask-image:' + FADE + ';transform-origin:0 0;transition:transform .14s cubic-bezier(0,0,.2,1)}' +
    '.scrim.on{display:block}.scrim.sm{transform:scaleY(var(--ssc,.7))}' +
    '.hdr{position:fixed;left:0;right:0;top:0;box-sizing:border-box;padding-top:var(--jc-top,0px);z-index:2147483644;display:none}.hdr.on{display:block}' +
    '.hr1{display:flex;align-items:center;height:54px;padding:0 12px 0 14px}.hr1 .lg{width:34px;height:34px;flex:none}' +
    '.hr1 .nm{flex:1;min-width:0;font-size:21px;font-weight:700;color:#fff;padding-left:6px}' +
    '.sbtn{flex:none;width:46px;height:46px;box-sizing:border-box;padding:10px;border-radius:26px;background:rgba(255,255,255,.15);border:1px solid rgba(255,255,255,.33)}.sbtn svg{width:100%;height:100%;display:block}' +
    '.chips{display:flex;align-items:flex-start;overflow-x:auto;overflow-y:hidden;height:46px;box-sizing:border-box;padding:2px 10px 8px;scrollbar-width:none;transition:opacity .14s,transform .14s}.chips::-webkit-scrollbar{display:none}' +
    '.chip{flex:none;margin-right:8px;font-size:13px;line-height:18px;padding:7px 14px;border-radius:30px;box-sizing:border-box;background:rgba(0,0,0,.33);border:1px solid rgba(255,255,255,.4);-webkit-backdrop-filter:blur(18px);backdrop-filter:blur(18px);color:#fff;white-space:nowrap}' +
    '.chip.on{background:#fff;border-color:#fff;color:#0f0f0f}' +
    '.hdr.hs .chips{opacity:0;transform:translateY(-14px);pointer-events:none}' +
    '.menu{position:fixed;z-index:2147483647;min-width:200px;padding:6px;border-radius:18px;background:rgba(0,0,0,.6);border:1px solid rgba(255,255,255,.4);-webkit-backdrop-filter:blur(18px);backdrop-filter:blur(18px);display:none}.menu.on{display:block}' +
    '.mback{position:fixed;left:0;right:0;top:0;bottom:0;z-index:2147483646;display:none}.mback.on{display:block}' +
    '.mi{display:flex;align-items:center;gap:12px;padding:11px 14px;color:#fff;font-size:15px;border-radius:12px}.mi svg{width:20px;height:20px;flex:none}.mi:active{background:rgba(255,255,255,.18)}' +
    '.acts{display:flex;gap:8px;overflow-x:auto;padding:10px 4px;scrollbar-width:none}.acts::-webkit-scrollbar{display:none}' +
    '.pill{flex:none;display:flex;align-items:center;gap:6px;padding:9px 14px;border-radius:22px;background:rgba(0,0,0,.33);border:1px solid rgba(255,255,255,.33);color:#fff;font-size:13px;user-select:none;-webkit-user-select:none}.pill svg{width:18px;height:18px}.pill.on{background:rgba(255,255,255,.4);border-color:rgba(255,255,255,.67)}' +
    '.srch{position:fixed;left:0;right:0;top:0;bottom:0;box-sizing:border-box;padding-top:var(--jc-top,0px);z-index:2147483647;background:#000;display:none;flex-direction:column}.srch.on{display:flex}' +
    '.sb1{display:flex;align-items:center;gap:8px;padding:8px 10px;flex:none}' +
    '.ib{flex:none;width:46px;height:46px;box-sizing:border-box;padding:11px;border-radius:26px;background:rgba(255,255,255,.15);border:1px solid rgba(255,255,255,.33)}.ib svg{width:100%;height:100%;display:block}' +
    '.inp{flex:1;min-width:0;height:46px;box-sizing:border-box;padding:0 16px;border-radius:26px;background:rgba(255,255,255,.15);border:1px solid rgba(255,255,255,.33);color:#fff;font-size:16px;outline:none}' +
    '.sl2{flex:1;overflow-y:auto;padding:4px 10px 20px}' +
    '.sr{display:flex;align-items:center;gap:12px;padding:12px 14px;margin:6px 0;border-radius:18px;background:rgba(255,255,255,.1);border:1px solid rgba(255,255,255,.2);color:#fff;font-size:15px}.sr svg{width:20px;height:20px;flex:none}.sr span{flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}' +
    '.sbar{position:fixed;left:0;right:0;top:0;box-sizing:border-box;padding-top:var(--jc-top,0px);z-index:2147483644;display:none}.sbar.on{display:block}' +
    '.hdr.nochips .chips{display:none}' +
    '.hud{position:fixed;left:50%;top:50%;transform:translate(-50%,-50%);background:rgba(0,0,0,.6);color:#fff;font:600 16px system-ui,sans-serif;padding:8px 16px;border-radius:14px;opacity:0;transition:opacity .25s;pointer-events:none;white-space:nowrap;z-index:2147483647}';

  var host = null, navEl = null, jeqEl = null, tabEls = [], jeqOpen = false, pathTab = 0, scrollHidden = false;
  var hudHost = null, hudEl = null, hudTimer = 0;
  var rng = null, big = null, volCur = 0, volMax = 15, volTimer = 0, jeqCtl = [];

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
    document.documentElement.classList.toggle('jc-jeq', on);
    clearInterval(volTimer);
    if (on) { readVol(); jeqCtl.forEach(function (c) { c.draw(); }); volTimer = setInterval(readVol, 1000); }
    scrollHidden = false;
    pushBg();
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

  // Id tab milik WebView ini (0 Beranda, 1 Shorts, 2 You, 4 Subscriptions; -1 = pemutar video). Sama dengan indeks TABS.
  function myTab() { try { var n = nat(); return n ? n.tabId() : 0; } catch (e) { return 0; } }

  function openTab(i) {
    if (i < 0 || i >= TABS.length) return;
    if (i === JEQ) { if (myTab() !== 3) { try { var nj = nat(); if (nj) { nj.tab(3); return; } } catch (e) {} } showJeq(true); return; }
    var wasJeq = jeqOpen;
    if (jeqOpen && myTab() !== 3) showJeq(false);
    var t = TABS[i], mt = myTab();
    // tab lain = WebView lain yang sudah dimuat: aplikasi tinggal menampilkannya (tanpa loading ulang)
    if (mt !== i) { try { var n = nat(); if (n) { n.tab(i); return; } } catch (e) {} go(t); return; }
    if (tabFromPath() === i) {
      if (!wasJeq) {
        try { (document.scrollingElement || document.documentElement).scrollTo({ top: 0, behavior: 'smooth' }); } catch (e) {}
        scrollHidden = false; sync();
      }
      return;
    }
    go(t);   // sudah masuk halaman dalam di tab ini: kembali ke halaman utamanya
  }

  function activeTab() { if (jeqOpen) return JEQ; var m = myTab(); return m >= 0 ? m : tabFromPath(); }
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
    if (p.indexOf('/results') === 0) return /[?&]jc=1/.test(location.search) ? 'feed' : 'search';
    return 'feed';
  }
  function fsEl() { return document.fullscreenElement || document.webkitFullscreenElement || null; }
  function typing() {
    var a = document.activeElement;
    return !!(a && ((a.tagName === 'INPUT' && a.type !== 'range') || a.tagName === 'TEXTAREA' || a.isContentEditable));
  }

  var lastPath = '', lastKind = '', lastShow = null, chipsNow = false;
  function isHome() {
    var p = location.pathname;
    return myTab() === 0 && kindOf() === 'feed' && (p === '/' || p === '' || p.indexOf('/results') === 0);
  }
  function selChip() {
    var p = location.pathname;
    if (p === '/' || p === '') return 0;
    var q = ''; try { q = (new URLSearchParams(location.search).get('search_query') || '').toLowerCase(); } catch (e) {}
    for (var i = 1; i < CHIPS.length; i++) if (CHIPS[i].toLowerCase() === q) return i;
    return -1;
  }
  function sync() {
    if (!host) return;
    var k = kindOf();
    if (location.pathname !== lastPath) { lastPath = location.pathname; scrollHidden = false; }
    var H = document.documentElement;
    H.classList.toggle('jc-feed', k === 'feed');
    H.classList.toggle('jc-watch', k === 'watch');
    if (k === 'watch' && lastKind !== 'watch') { try { var nn = nat(); if (nn) nn.onWatch(); } catch (e) {} }
    lastKind = k;
    var show = (k === 'feed' || jeqOpen) && !typing() && !fsEl();
    navEl.classList.toggle('hide', !show);
    if (show !== lastShow) { lastShow = show; try { var nv = nat(); if (nv) nv.navVisible(show); } catch (e) {} }
    // header JefzYT (logo + nama + cari + chip) & gradasi status bar di beranda
    var mt = myTab(), pth = location.pathname;
    var rootPg = k === 'feed' && ((mt === 2 && /^\/feed\/(you|library)/.test(pth)) || (mt === 4 && pth.indexOf('/feed/subscriptions') === 0));
    var home = isHome(), ours = (home || rootPg) && !jeqOpen, srch = k === 'search' && !jeqOpen, chipsOn = home && !jeqOpen;
    chipsNow = chipsOn;
    H.classList.toggle('jc-home', ours);
    H.classList.toggle('jc-search', srch);
    if (scrimEl) {
      scrimEl.classList.toggle('on', ours || jeqOpen || srch);
      scrimEl.classList.toggle('sm', chipsOn && scrollHidden);
      scrimEl.style.setProperty('--sh', ours ? (chipsOn ? '100px' : '58px') : (srch ? '62px' : '44px'));
      scrimEl.style.setProperty('--ssc', String((54 + insT) / (100 + insT)));
      hdrBox.classList.toggle('on', ours);
      hdrBox.classList.toggle('nochips', !chipsOn);
      hdrBox.classList.toggle('hs', scrollHidden && chipsOn);
      sbarEl.classList.toggle('on', srch);
      if (srch) { var qq = ''; try { qq = new URLSearchParams(location.search).get('search_query') || ''; } catch (e) {} sbarQ.textContent = qq; }
      var sc = selChip();
      for (var c = 0; c < chipEls.length; c++) chipEls[c].classList.toggle('on', c === sc);
    }
    fitHdr();
    var at = activeTab();
    for (var i = 0; i < tabEls.length; i++) tabEls[i].classList.toggle('on', i === at);
  }

  // Bilah atas YouTube diperpanjang ke belakang status bar (padding-top = tinggi status bar) -> satu pita kaca.
  var hdrEl = null;
  function fitHdr() {
    var el = document.querySelector('header.mobile-topbar-header') || document.querySelector('ytm-mobile-topbar-renderer');
    if (el !== hdrEl) {
      if (hdrEl) hdrEl.classList.remove('jc-hdr');
      hdrEl = el;
      if (el && !el.classList.contains('jc-hdr')) {
        var h0 = Math.round(el.getBoundingClientRect().height);
        if (h0 >= 30 && h0 <= 120) document.documentElement.style.setProperty('--jc-h0', h0 + 'px');
        var ps = ''; try { ps = getComputedStyle(el).position; } catch (e) {}
        if (ps === 'static') el.style.setProperty('position', 'relative', 'important');
        el.classList.add('jc-hdr');
        document.documentElement.classList.toggle('jc-hfix', ps === 'fixed');
      }
    }
  }

  window.__jcBack = function () {
    if (srchEl && srchEl.classList.contains('on')) { closeSearch(); return true; }
    if (menuEl && menuEl.classList.contains('on')) { hideMenu(); return true; }
    if (jeqOpen) { if (myTab() !== 3) { showJeq(false); return true; } return false; }
    if (myTab() < 0 && kindOf() === 'watch' && !fsEl()) return minimize();   // Back di halaman video = jadi mini player (seperti JefzYT)
    return false;
  };
  window.__jcCloseJeq = function () { if (jeqOpen && myTab() !== 3) showJeq(false); };
  window.__jcOpenJeq = function () { (function t() { if (host) showJeq(true); else setTimeout(t, 150); })(); };
  window.__jcGo = function (u) { navTo(u, function () { return location.pathname === '/watch'; }); };
  window.__jcMini = function (on) { document.documentElement.style.setProperty('--jc-mini', on ? '70px' : '0px'); };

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

  // Klik dicegat: tombol cari YouTube -> pencarian kita; titik tiga kartu -> dropdown kita; video/Short di halaman tab -> pemutar / tab Shorts
  document.addEventListener('click', function (e) {
    if (bypass) return;
    var n = nat(); if (!n) return;
    var mt = myTab(), path = e.composedPath ? e.composedPath() : [e.target], i, el, a = null, menu = null, sbtn = null;
    for (i = 0; i < path.length; i++) {
      el = path[i]; if (!el || el.nodeType !== 1) continue;
      if (el === host || el === hudHost || el === actHost) return;
      if (!a && el.tagName === 'A' && el.getAttribute('href')) a = el;
      if (!menu && el.tagName === 'YTM-MENU-RENDERER') menu = el;
      if (!sbtn && el.tagName === 'BUTTON' && /search|cari/i.test(el.getAttribute('aria-label') || '') && el.closest('ytm-mobile-topbar-renderer,header')) sbtn = el;
    }
    if (sbtn) { e.preventDefault(); e.stopImmediatePropagation(); openSearch(''); return; }
    if (menu) {
      var card = menu.closest(CARD_SEL), la = card && card.querySelector('a[href*="/watch"]');
      if (card && la) { e.preventDefault(); e.stopImmediatePropagation(); cardMenu(card, menu, la, menu.getBoundingClientRect()); return; }
    }
    if (mt < 0 || kindOf() === 'watch' || jeqOpen) return;
    if (!a) return;
    var u; try { u = new URL(a.getAttribute('href'), location.href); } catch (x) { return; }
    if (!/(^|\.)youtube\.com$/.test(u.hostname)) return;
    if (u.pathname === '/watch' || u.pathname.indexOf('/live/') === 0) { e.preventDefault(); e.stopImmediatePropagation(); try { n.openVideo(u.href); } catch (x) {} }
    else if (u.pathname.indexOf('/shorts/') === 0 && mt !== 1) { e.preventDefault(); e.stopImmediatePropagation(); try { n.openShort(u.href); } catch (x) {} }
  }, true);

  function openMix(id) {
    if (!id) return;
    var u = location.origin + '/watch?v=' + id + '&list=RD' + id;
    if (myTab() >= 0) { try { nat().openVideo(u); } catch (e) {} }   // dari halaman tab: dibuka di pemutar
    else navTo(u, function () { return location.pathname === '/watch' && location.search.indexOf('list=RD') >= 0; });
  }
  function vidOf(href) { var m = /[?&]v=([\w-]{11})/.exec(href); return m ? m[1] : ''; }
  function cardMenu(card, menu, la, r) {
    var id = vidOf(la.getAttribute('href') || ''), n = nat(), url = 'https://youtu.be/' + id;
    showMenu([
      { ic: ICON.share, t: 'Share', fn: function () { try { n.share(url); } catch (e) {} } },
      { ic: ICON.save, t: 'Save to Watch later', fn: function () { saveLater(menu, n); } },
      { ic: ICON.mix, t: 'Start Mix', fn: function () { openMix(id); } },
      { ic: ICON.playlist, t: 'Copy link', fn: function () { try { n.copy(url); } catch (e) {} } }
    ], r);
  }
  // "Simpan ke Tonton nanti" dengan menjalankan menu YouTube di latar (disembunyikan), lalu menutupnya.
  function saveLater(menu, n) {
    var H = document.documentElement, t0 = Date.now(), iv;
    H.classList.add('jc-auto');
    bypass = true; try { (menu.querySelector('button') || menu).click(); } catch (e) {} bypass = false;
    function finish(ok) {
      clearInterval(iv);
      setTimeout(function () {
        var cl = document.querySelector('ytm-bottom-sheet-renderer .bottom-sheet-overlay,.dialog-overlay,ytm-dialog button[aria-label*="lose" i]');
        if (cl) { try { cl.click(); } catch (e) {} }
        try { document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); } catch (e) {}
        H.classList.remove('jc-auto');
      }, 450);
      try { if (n) n.toast(ok ? 'Saved to Watch later' : 'Could not save'); } catch (e) {}
    }
    iv = setInterval(function () {
      var items = document.querySelectorAll('ytm-menu-service-item-renderer,ytm-menu-navigation-item-renderer,.menu-item-button,ytm-bottom-sheet-renderer button,ytm-playlist-add-to-option-renderer,[role="menuitem"],[role="option"]');
      var tgt = null, sv = null, i, tx;
      for (i = 0; i < items.length; i++) {
        tx = (items[i].textContent || '').trim();
        if (tx.length > 60) continue;
        if (/watch later|tonton nanti/i.test(tx)) tgt = items[i]; else if (/^(save|simpan)/i.test(tx)) sv = items[i];
      }
      if (tgt) { try { tgt.click(); } catch (e) {} finish(true); }
      else if (sv && !sv.__jcc) { sv.__jcc = 1; try { sv.click(); } catch (e) {} }
      else if (Date.now() - t0 > 3000) finish(false);
    }, 150);
  }

  // ---- tombol aksi di bawah judul (seperti JefzYT: Like, Dislike, Share, Download, Save, Mix, Speed, Repeat) ----
  var actsEl = null, pillEls = {}, speeds = [1, 1.25, 1.5, 2, 0.5], spIdx = 0;
  function ytBar() { return document.querySelector('ytm-slim-video-action-bar-renderer'); }
  function findBtn(re, not) {
    var bar = ytBar(); if (!bar) return null;
    var bs = bar.querySelectorAll('button,[role="button"]'), i, l;
    for (i = 0; i < bs.length; i++) { l = (bs[i].getAttribute('aria-label') || '') + ' ' + (bs[i].textContent || ''); if (re.test(l) && !(not && not.test(l))) return bs[i]; }
    return null;
  }
  function curId() { try { return new URLSearchParams(location.search).get('v') || ''; } catch (e) { return ''; } }
  function pillClick(re, not, msg) { var b = findBtn(re, not); if (b) { bypass = true; try { b.click(); } catch (e) {} bypass = false; } else { try { nat().toast(msg); } catch (e) {} } }
  function playerResp() { try { var pl = document.getElementById('movie_player'); var r = pl && pl.getPlayerResponse && pl.getPlayerResponse(); return r || window.ytInitialPlayerResponse || null; } catch (e) { return null; } }
  function startDl(kind) {
    var r = playerResp(), n = nat(), sd = r && r.streamingData, url = '', ext = '.mp4', best = null, i, f;
    if (sd) {
      if (kind === 'a') {
        ext = '.m4a';
        for (i = 0; i < (sd.adaptiveFormats || []).length; i++) { f = sd.adaptiveFormats[i]; if (f.url && /^audio\/mp4/.test(f.mimeType || '') && (!best || f.bitrate > best.bitrate)) best = f; }
      } else {
        for (i = 0; i < (sd.formats || []).length; i++) { f = sd.formats[i]; if (f.url && /^video\/mp4/.test(f.mimeType || '') && (!best || (f.height || 0) > (best.height || 0))) best = f; }
      }
    }
    if (best) url = best.url;
    if (!url || !n) { try { n.toast('Download not available for this video'); } catch (e) {} return; }
    var name = ((r.videoDetails && r.videoDetails.title) || curId() || 'video').replace(/[^\w\u00C0-\uFFFF _-]/g, '').trim() || 'video';
    try { n.download(url, name + ext); } catch (e) {}
  }
  function mkPill(key, ic, label, fn) {
    var el = h('div', { class: 'pill' }, [svg(ic), h('span', { text: label })]);
    el.addEventListener('click', function () { fn(el); });
    pillEls[key] = el; return el;
  }
  function buildActs() {
    actHost = document.createElement('div');
    actHost.style.setProperty('display', 'block'); actHost.style.setProperty('padding', '0 8px');
    var sh = actHost.attachShadow({ mode: 'open' }); css(PANEL_CSS, sh);
    actsEl = h('div', { class: 'acts' }, [
      mkPill('like', ICON.like, 'Like', function () { pillClick(/like|suka/i, /dislike|tidak suka/i, 'Like not available'); }),
      mkPill('dis', ICON.dislike, 'Dislike', function () { pillClick(/dislike|tidak suka/i, null, 'Dislike not available'); }),
      mkPill('share', ICON.share, 'Share', function () { try { nat().share('https://youtu.be/' + curId()); } catch (e) {} }),
      mkPill('dl', ICON.download, 'Download', function (el) {
        showMenu([{ ic: ICON.download, t: 'Video (MP4)', fn: function () { startDl('v'); } }, { ic: ICON.download, t: 'Audio only (M4A)', fn: function () { startDl('a'); } }], el.getBoundingClientRect());
      }),
      mkPill('save', ICON.save, 'Save', function () { pillClick(/save|simpan/i, null, 'Save not available'); }),
      mkPill('mix', ICON.mix, 'Mix', function () { openMix(curId()); }),
      mkPill('speed', ICON.speed, '1x', function (el) {
        var v = vid(); if (!v) return; spIdx = (spIdx + 1) % speeds.length; v.playbackRate = speeds[spIdx];
        el.lastChild.textContent = speeds[spIdx] + 'x'; hud(speeds[spIdx] + 'x');
      }),
      mkPill('rep', ICON.repeat, 'Repeat', function (el) { var v = vid(); if (!v) return; v.loop = !v.loop; el.classList.toggle('on', v.loop); hud(v.loop ? 'Repeat on' : 'Repeat off'); })
    ]);
    sh.appendChild(actsEl);
  }
  function placeActs() {
    var bar = ytBar(); if (!bar || !bar.parentNode) return;
    if (!actHost) buildActs();
    if (actHost.previousSibling !== bar || !actHost.isConnected) bar.parentNode.insertBefore(actHost, bar.nextSibling);
    var lk = findBtn(/like|suka/i, /dislike|tidak suka/i), dk = findBtn(/dislike|tidak suka/i);
    pillEls.like.classList.toggle('on', !!lk && lk.getAttribute('aria-pressed') === 'true');
    pillEls.dis.classList.toggle('on', !!dk && dk.getAttribute('aria-pressed') === 'true');
  }
  var umKey = '', umTries = 0, rdKey = '', padKey = '', padTries = 0, padVal = 0;
  function aux() {
    var k = kindOf(), mt = myTab(), H = document.documentElement, p = location.pathname;
    H.classList.toggle('jc-you', /^\/feed\/(you|library)/.test(p));
    fixPad();
    if (/^\/feed\/you/.test(p)) hidePremium();
    if (k !== 'watch') return;
    var bs = document.querySelectorAll('.html5-video-player button,ytm-custom-control button,#player-container-id button'), i, l;
    for (i = 0; i < bs.length; i++) {   // titik tiga di dalam pemutar dibuang (menutupi ikon setelan video)
      l = bs[i].getAttribute('aria-label') || '';
      if (!bs[i].__jch && /^(more|lainnya|action menu|menu tindakan|opsi lainnya|more options)/i.test(l)) { bs[i].__jch = 1; bs[i].style.setProperty('display', 'none', 'important'); }
    }
    var bx = boxRect(); if (bx) H.style.setProperty('--jc-vb', bx.b + 'px');
    var v = vid(), id = curId();
    if (v) {
      if (id !== umKey) { umKey = id; umTries = 0; }
      if (umTries < 20) {   // video langsung bunyi (YouTube mobile sering memulai dalam keadaan muted)
        umTries++;
        if (v.muted || v.volume === 0) {
          try { var pl = document.getElementById('movie_player'); if (pl && pl.unMute) { pl.unMute(); if (pl.setVolume) pl.setVolume(100); } } catch (e) {}
          v.muted = false; if (v.volume === 0) v.volume = 1;
        }
      }
      if (mt < 0 && v.readyState >= 2 && rdKey !== id) { rdKey = id; try { nat().playerReady(); } catch (e) {} }
    }
    placeActs();
  }
  function hidePremium() {
    var els = document.querySelectorAll('ytm-app a,ytm-app button'), i, t, c;
    for (i = 0; i < els.length; i++) {
      if (els[i].__jcp) continue;
      t = (els[i].textContent || '').trim();
      if (t.length < 40 && /premium/i.test(t)) { els[i].__jcp = 1; c = els[i].closest('ytm-compact-link-renderer,ytm-button-renderer,ytm-promo-renderer,ytm-mealbar-promo-renderer') || els[i]; c.style.setProperty('display', 'none', 'important'); }
    }
  }
  // Isi halaman mulai tepat di bawah header kita (tidak tertutup, juga tidak ada celah berlebih): ukur lalu koreksi.
  function fixPad() {
    var H = document.documentElement;
    if (!H.classList.contains('jc-home')) { padKey = ''; return; }
    var want = insT + (chipsNow ? 100 : 54) + 6, key = location.pathname + location.search + '|' + want;
    if (key !== padKey) { padKey = key; padTries = 0; padVal = want; H.style.setProperty('--jc-pad', want + 'px'); return; }
    if (padTries > 6) return;
    var sc = document.scrollingElement || H; if (sc.scrollTop > 2) return;
    var c = document.querySelector('ytm-browse ytm-item-section-renderer,ytm-browse ytm-rich-item-renderer,ytm-browse ytm-media-item,ytm-browse ytm-shelf-renderer,ytm-search ytm-media-item,ytm-search ytm-item-section-renderer');
    if (!c) return;
    padTries++;
    var diff = want - c.getBoundingClientRect().top;
    if (Math.abs(diff) > 8) { padVal = Math.max(0, padVal + diff); H.style.setProperty('--jc-pad', padVal + 'px'); }
  }

  // ---- komponen halaman J'EQ ----
  function api() { return window.__jcApi; }
  function fmtDb(v) { return (v > 0 ? '+' : '') + (Math.round(v * 10) / 10) + ' dB'; }
  function toggleRow(label, sub, key) {
    var sw = h('div', { class: 'sw' });
    var el = h('div', { class: 'row' }, [h('div', null, [h('div', { class: 'lb', text: label }), h('div', { class: 'sb', text: sub })]), sw]);
    function draw() { sw.classList.toggle('on', !!api().get()[key]); }
    el.addEventListener('click', function () { api().set(key, !api().get()[key]); draw(); });
    var c = { el: el, draw: draw }; jeqCtl.push(c); return c;
  }
  function sliderRow(label, sub, key, min, max, step, fmt) {
    var val = h('span', { class: 'val' }), r = h('input', { type: 'range', min: min, max: max, step: step });
    var el = h('div', null, [h('div', { class: 'row' }, [h('div', null, [h('div', { class: 'lb', text: label }), h('div', { class: 'sb', text: sub })]), val]), r]);
    function draw() {
      var v = api().get()[key];
      r.value = v; val.textContent = fmt(v);
      r.style.setProperty('--p', ((v - min) / (max - min) * 100) + '%');
    }
    r.addEventListener('input', function () { api().set(key, +r.value); draw(); });
    var c = { el: el, draw: draw }; jeqCtl.push(c); return c;
  }
  function pane(title, kids) { return h('div', { class: 'pane' }, [h('div', { class: 'ptl', text: title })].concat(kids)); }

  // ---- header beranda ala JefzYT: logo + nama + tombol cari + chip kategori ----
  var CHIPS = ['All', 'Music', 'Mix', 'Gaming', 'News', 'Live', 'Podcasts', 'Comedy', 'Sports', 'Learning'];
  var SPS = { Mix: 'EgIQAw==', Live: 'EgJAAQ==' };
  var scrimEl = null, hdrBox = null, chipEls = [];
  function svgLogo() {
    var s = document.createElementNS(NS, 'svg');
    s.setAttribute('viewBox', '12 12 84 84'); s.setAttribute('class', 'lg');
    function path(par, d, stroke) {
      var e = document.createElementNS(NS, 'path'); e.setAttribute('d', d); e.setAttribute('fill', '#000');
      if (stroke) { e.setAttribute('stroke', stroke); e.setAttribute('stroke-width', '2.3'); e.setAttribute('stroke-linejoin', 'round'); }
      par.appendChild(e);
    }
    path(s, 'M32,12 h44 a20,20 0 0 1 20,20 v44 a20,20 0 0 1 -20,20 h-44 a20,20 0 0 1 -20,-20 v-44 a20,20 0 0 1 20,-20 z');
    var g = document.createElementNS(NS, 'g'); g.setAttribute('transform', 'translate(54 54) scale(1.25) translate(-54 -54)');
    path(g, 'M58.53,38.77 Q55.85,36.69 55.85,40.09 L55.85,68.01 Q55.85,71.41 58.53,69.31 L75.40,56.10 Q78.07,54.00 75.39,51.91 Z', '#3B82F6');
    path(g, 'M45.57,40.62 Q42.89,38.54 42.89,41.94 L42.89,65.69 Q42.89,69.09 45.60,67.04 L60.09,56.05 Q62.80,54.00 60.11,51.91 Z', '#00C8FF');
    path(g, 'M32.67,43.79 Q29.93,41.78 29.93,45.18 L29.93,62.91 Q29.93,66.31 32.66,64.29 L43.86,56.02 Q46.59,54.00 43.85,51.99 Z', '#E6FFFF');
    s.appendChild(g);
    return s;
  }
  // Pindah halaman lewat router YouTube (tanpa muat ulang); kalau tidak berhasil, muat biasa.
  function navTo(url, ok) {
    try {
      var a = document.createElement('a'); a.href = url;
      (document.querySelector('ytm-app') || document.body).appendChild(a); a.click(); a.remove();
    } catch (e) { location.assign(url); return; }
    setTimeout(function () { if (!ok()) location.assign(url); }, 900);
  }
  function chipGo(i) {
    var home = location.pathname === '/';
    if (i === 0) {
      if (home) { try { (document.scrollingElement || document.documentElement).scrollTo({ top: 0, behavior: 'smooth' }); } catch (e) {} return; }
      navTo('/', function () { return location.pathname === '/'; }); return;
    }
    var c = CHIPS[i], q = c.toLowerCase();
    var url = '/results?search_query=' + encodeURIComponent(q) + (SPS[c] ? '&sp=' + encodeURIComponent(SPS[c]) : '') + '&jc=1';
    navTo(url, function () { return location.pathname === '/results' && selChip() === i; });
  }
  function buildHdr(sh) {
    scrimEl = h('div', { class: 'scrim' });
    var sb = h('div', { class: 'sbtn' }, [svg(ICON.search)]);
    sb.addEventListener('click', function () { openSearch(''); });
    var chips = h('div', { class: 'chips' });
    CHIPS.forEach(function (c, i) {
      var el = h('div', { class: 'chip', text: c });
      el.addEventListener('click', function () { chipGo(i); });
      chipEls.push(el); chips.appendChild(el);
    });
    hdrBox = h('div', { class: 'hdr' }, [
      h('div', { class: 'hr1' }, [svgLogo(), h('div', { class: 'nm', text: 'JefzYT' }), sb]),
      chips
    ]);
    sh.appendChild(scrimEl); sh.appendChild(hdrBox);
    buildOverlays(sh);
  }

  // ---- pencarian (kolom tetap di atas, riwayat & saran = bubble per baris), dropdown menu, bar hasil pencarian ----
  var menuEl = null, menuBack = null, srchEl = null, srchInp = null, srchList = null, sbarEl = null, sbarQ = null, sugCache = [], actHost = null, bypass = false;
  var HK = 'jc_hist';
  function getHist() { try { var a = JSON.parse(localStorage.getItem(HK) || '[]'); return Array.isArray(a) ? a : []; } catch (e) { return []; } }
  function setHist(a) { try { localStorage.setItem(HK, JSON.stringify(a.slice(0, 30))); } catch (e) {} }
  function drawSug(list, q) {
    srchList.textContent = '';
    var hist = getHist(), items = [], ql = q.toLowerCase();
    if (!q) hist.forEach(function (x) { items.push({ t: x, h: 1 }); });
    else {
      hist.filter(function (x) { return x.toLowerCase().indexOf(ql) === 0; }).slice(0, 3).forEach(function (x) { items.push({ t: x, h: 1 }); });
      (list || []).forEach(function (x) { if (!items.some(function (i) { return i.t === x; })) items.push({ t: x, h: 0 }); });
    }
    items.forEach(function (it) {
      var r = h('div', { class: 'sr' }, [svg(it.h ? ICON.history : ICON.search), h('span', { text: it.t })]);
      r.addEventListener('click', function () { doSearch(it.t); });
      if (it.h) {
        var x = svg(ICON.close);
        x.addEventListener('click', function (e) { e.stopPropagation(); setHist(getHist().filter(function (y) { return y !== it.t; })); drawSug(sugCache, srchInp.value.trim()); });
        r.appendChild(x);
      }
      srchList.appendChild(r);
    });
  }
  window.__jcSug = function (q, arr) { sugCache = arr || []; if (srchInp && srchInp.value.trim() === q) drawSug(sugCache, q); };
  function openSearch(q) {
    if (!srchEl) return;
    srchEl.classList.add('on'); srchInp.value = q || ''; sugCache = []; drawSug([], q || '');
    setTimeout(function () { try { srchInp.focus(); } catch (e) {} }, 60);
  }
  function closeSearch() { if (srchEl) { srchEl.classList.remove('on'); try { srchInp.blur(); } catch (e) {} } }
  function doSearch(q) {
    q = (q || '').trim(); if (!q) return;
    setHist([q].concat(getHist().filter(function (y) { return y !== q; })));
    closeSearch();
    navTo('/results?search_query=' + encodeURIComponent(q), function () { return location.pathname === '/results' && location.search.indexOf('search_query=') >= 0; });
  }
  function hideMenu() { if (menuEl) { menuEl.classList.remove('on'); menuBack.classList.remove('on'); } }
  function showMenu(items, r) {
    menuEl.textContent = '';
    items.forEach(function (it) {
      var el = h('div', { class: 'mi' }, [svg(it.ic), h('span', { text: it.t })]);
      el.addEventListener('click', function () { hideMenu(); it.fn(); });
      menuEl.appendChild(el);
    });
    menuEl.classList.add('on'); menuBack.classList.add('on');
    var w = menuEl.offsetWidth, hh = menuEl.offsetHeight;
    var x = Math.max(8, Math.min(r.right - w, innerWidth - w - 8)), y = r.bottom + 4;
    if (y + hh > innerHeight - 8) y = Math.max(8, r.top - hh - 4);
    menuEl.style.setProperty('left', x + 'px'); menuEl.style.setProperty('top', y + 'px');
  }
  function buildOverlays(sh) {
    menuBack = h('div', { class: 'mback' }); menuBack.addEventListener('click', hideMenu);
    menuEl = h('div', { class: 'menu' });
    srchInp = h('input', { class: 'inp', type: 'text', placeholder: 'Search', enterkeyhint: 'search', autocomplete: 'off', autocapitalize: 'none', spellcheck: 'false' });
    var back = h('div', { class: 'ib' }, [svg(ICON.back)]); back.addEventListener('click', closeSearch);
    var go = h('div', { class: 'ib' }, [svg(ICON.search)]); go.addEventListener('click', function () { doSearch(srchInp.value); });
    srchList = h('div', { class: 'sl2' });
    srchEl = h('div', { class: 'srch' }, [h('div', { class: 'sb1' }, [back, srchInp, go]), srchList]);
    srchInp.addEventListener('input', function () {
      var v = srchInp.value.trim(); drawSug(sugCache, v);
      if (v) { try { var n = nat(); if (n) n.suggest(v); } catch (e) {} }
    });
    srchInp.addEventListener('keydown', function (e) { if (e.key === 'Enter') doSearch(srchInp.value); });
    var sback = h('div', { class: 'ib' }, [svg(ICON.back)]); sback.addEventListener('click', function () { history.back(); });
    sbarQ = h('div', { class: 'inp', style: 'line-height:44px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis' });
    sbarQ.addEventListener('click', function () { openSearch(sbarQ.textContent); });
    sbarEl = h('div', { class: 'sbar' }, [h('div', { class: 'sb1' }, [sback, sbarQ])]);
    sh.appendChild(sbarEl); sh.appendChild(menuBack); sh.appendChild(menuEl); sh.appendChild(srchEl);
  }

  function build() {
    host = document.createElement('div');
    var sh = host.attachShadow({ mode: 'open' });
    css(PANEL_CSS, sh);

    // --- halaman J'EQ: semua pengaturan crossover (dulu di popup JC) + volume + iklan; tanpa Test L/R ---
    big = h('div', { class: 'big', text: '0%' });
    rng = h('input', { type: 'range', min: 0, max: 15, step: 1, value: 0 });
    rng.addEventListener('input', function () { setVol(+rng.value); });
    var minus = h('button', { text: '−' }), plus = h('button', { text: '+' });
    minus.addEventListener('click', function () { setVol(volCur - 1); });
    plus.addEventListener('click', function () { setVol(volCur + 1); });

    var cEn = toggleRow('Crossover aktif', 'Pisahkan bass dan mid/high ke kanal berbeda', 'enabled');
    var cFq = sliderRow('Frekuensi crossover', 'Di bawah titik ini = Low (bass)', 'freq', 40, 500, 5, function (v) { return Math.round(v) + ' Hz'; });
    var cSw = toggleRow('Tukar kanal L / R', 'Normal: Low → R, Mid/High → L', 'swap');
    var cLo = sliderRow('Gain Low', 'Sub + bass', 'lowDb', -12, 12, 0.5, fmtDb);
    var cHi = sliderRow('Gain High', 'Mid + high', 'highDb', -12, 12, 0.5, fmtDb);
    var cLm = toggleRow('Limiter', 'Cegah suara pecah saat gain dinaikkan', 'limiter');
    var cAd = toggleRow('Blokir iklan', 'Buang data iklan & lompati iklan video', 'adblock');
    var reset = h('button', { class: 'btn', text: 'Reset crossover' });
    reset.addEventListener('click', function () {
      ['enabled', 'swap', 'freq', 'lowDb', 'highDb', 'limiter'].forEach(function (k) { api().set(k, DEF[k]); });
      jeqCtl.forEach(function (c) { c.draw(); });
    });

    jeqEl = h('div', { class: 'jeq' }, [
      h('div', { class: 'wrap' }, [
        h('div', { class: 'hd' }, [svg(ICON.jeq), h('span', { text: "J'EQ" })]),
        pane('Volume master', [
          h('div', { class: 'sb', text: 'Terhubung ke volume media HP' }),
          big,
          h('div', { class: 'sl' }, [minus, rng, plus])
        ]),
        pane('Crossover', [cEn.el, h('div', { class: 'hr' }), cFq.el, h('div', { class: 'hr' }), cSw.el]),
        pane('Gain & proteksi', [cLo.el, cHi.el, h('div', { class: 'hr' }), cLm.el]),
        pane('Lainnya', [cAd.el, h('div', { class: 'hr' }), reset])
      ])
    ]);

    // --- navigasi kaca ---
    navEl = h('div', { class: 'nav' });
    TABS.forEach(function (t, i) {
      var el = h('div', { class: 't' }, [svg(t.ic), h('span', { text: t.name })]);
      el.addEventListener('click', function () { openTab(i); });
      tabEls.push(el); navEl.appendChild(el);
    });
    buildHdr(sh);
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
    jeqCtl.forEach(function (c) { c.draw(); });
    window.__jcRedraw = function () { jeqCtl.forEach(function (c) { c.draw(); }); };
  }

  function mount() {
    if (!document.documentElement) return;
    if (!host) build();
    if (!host.isConnected) document.documentElement.appendChild(host);
    sync();
  }
  document.addEventListener('fullscreenchange', function () { resetZoom(); mount(); });
  document.addEventListener('webkitfullscreenchange', function () { resetZoom(); mount(); });
  window.addEventListener('popstate', function () { setTimeout(mount, 50); setTimeout(pushBg, 300); });
  window.addEventListener('yt-navigate-finish', function () { setTimeout(mount, 50); setTimeout(pushBg, 300); clearSoon(); });
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', mount); else mount();
  setInterval(function () { if (VIS) { mount(); try { aux(); } catch (e) {} } }, 500);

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

  // Kecilkan ke mini player = tombol "Minimize" milik YouTube (dicari lewat label, lalu lewat posisi di pojok kiri-atas video).
  // Tidak ada fallback ke "kembali" supaya tidak pindah halaman tanpa mini player.
  function minimize(b0) {
    var b = b0 || boxRect(), n = nat();
    if (!n || !b || fsEl()) { hud('Mini player tidak tersedia'); return false; }
    try { n.minimize(b.l, b.t, b.r, b.b); return true; } catch (e) { hud('Mini player tidak tersedia'); return false; }
  }

  // ---- tarik halaman ke bawah = seluruh halaman mengecil ke mini player, mengikuti jari (seperti JefzYT) ----
  var D = null;
  function appRoot() { return document.body || document.documentElement; }   // body = semua (video bisa di luar ytm-app)
  function dragBegin() {
    var el = appRoot(), b = boxRect(), n = nat(); if (!el || !b) return false;
    var g = null; try { if (n) g = String(n.miniGeo()).split(',').map(Number); } catch (e) {}
    if (!g || g.length < 3 || !isFinite(g[0] + g[1] + g[2])) g = [14, innerHeight - 130, 96];
    var sm = g[2] / b.w;   // seluruh halaman mengecil tepat ke kotak video di mini player (seperti JefzYT)
    D = { el: el, p: 0, b: b, sm: sm, tx: g[0] - sm * b.l, ty: g[1] - sm * b.t, den: Math.max(60, g[1] - b.t) };
    el.style.setProperty('transform-origin', '0 0', 'important');
    el.style.setProperty('will-change', 'transform');
    el.style.setProperty('transition', 'none', 'important');
    el.style.setProperty('clip-path', 'inset(0 0 calc(100% - ' + Math.round(b.b) + 'px) 0)', 'important');   // hanya area video yang ikut mengecil (bukan halaman panjang)
    document.documentElement.classList.add('jc-drag');
    try { if (n) n.dragStart(); } catch (e) {}
    return true;
  }
  function dragApply(p) {
    if (!D) return;
    D.p = p;
    var s = 1 - p * (1 - D.sm);
    D.el.style.setProperty('transform', 'translate(' + (p * D.tx) + 'px,' + (p * D.ty) + 'px) scale(' + s + ')', 'important');
    document.documentElement.style.setProperty('--jc-fade', String(Math.max(0, 1 - p * 1.6)));
  }
  function dragClear(el) {
    ['transform', 'transform-origin', 'will-change', 'transition', 'opacity', 'clip-path'].forEach(function (k) { el.style.removeProperty(k); });
    document.documentElement.classList.remove('jc-drag');
    document.documentElement.style.removeProperty('--jc-fade');
  }
  function dragEnd(vy) {
    if (!D) return;
    var d = D; D = null;
    d.el.style.setProperty('transition', 'transform .18s ease-out', 'important');
    if (d.p > 0.35 || vy > 1500) {
      D = d; dragApply(1); D = null;
      setTimeout(function () {
        dragClear(d.el);
        if (!minimize(d.b)) { try { var n = nat(); if (n) n.dragCancel(); } catch (e) {} }
      }, 200);
    } else {
      D = d; dragApply(0); D = null;
      setTimeout(function () { dragClear(d.el); try { var n = nat(); if (n) n.dragCancel(); } catch (e) {} }, 200);
    }
  }

  var G = null, lastTap = 0, lastTapX = 0;
  function dist(a, b) { var x = a.clientX - b.clientX, y = a.clientY - b.clientY; return Math.sqrt(x * x + y * y); }
  function clamp(v, a, b) { return Math.max(a, Math.min(b, v)); }
  function stop(e) { if (e.cancelable) e.preventDefault(); }
  function scrollTop0() { var s = document.scrollingElement || document.documentElement; return s.scrollTop <= 1; }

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
      if (G && G.kind === 'player' && !G.pinch && !D) {
        clearTimeout(G.holdTimer);
        if (G.hold) endHold();
        G.pinch = { d0: dist(e.touches[0], e.touches[1]) || 1, acc: 1 }; G.moved = true;
      }
      return;
    }
    var path = e.composedPath ? e.composedPath() : [e.target];
    G = { x: t.clientX, y: t.clientY, ly: t.clientY, lt: now, vy: 0, t: now, moved: false, axis: null, kind: null, done: false, hold: false, dt: false, totalUp: 0, vs: false, drag: false };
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
      } else if (!inBox && !fsEl() && b && scrollTop0() && !skipTab(path)) {
        // di luar video: kalau halaman sudah di paling atas, tarik ke bawah tetap mengecilkan ke mini player
        G.kind = 'page'; G.box = b;
      }
    } else if ((k === 'feed' || k === 'shorts' || jeqOpen) && !fsEl() && activeTab() >= 0) {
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

  function tabMove(e) {
    if (e.touches.length > 1) return;
    var t = e.touches[0], dx = t.clientX - G.x, dy = t.clientY - G.y;
    if (!G.axis && (Math.abs(dx) > 14 || Math.abs(dy) > 14)) G.axis = Math.abs(dx) > Math.abs(dy) * 1.5 ? 'h' : 'v';
    if (G.axis !== 'h' || Math.abs(dx) < 24) return;
    stop(e); G.sw = true;
    try { var n = nat(); if (n) n.swipeMove(activeTab(), dx); } catch (x) {}
  }

  function onMove(e) {
    if (G && G.kind === 'tab') { tabMove(e); return; }
    if (!G || (G.kind !== 'player' && G.kind !== 'page')) return;
    if (e.touches.length >= 2 && G.pinch) {
      stop(e);
      var a = clamp(dist(e.touches[0], e.touches[1]) / G.pinch.d0, 0.6, 3);
      G.pinch.acc = a;
      setScale((filled ? fillF() : 1) * a, false);
      return;
    }
    if (G.pinch || G.done) { stop(e); return; }
    var t = e.touches[0], dx = t.clientX - G.x, dy = t.clientY - G.y, now = Date.now();
    if (now > G.lt) G.vy = 0.7 * G.vy + 0.3 * ((t.clientY - G.ly) / (now - G.lt) * 1000);
    var inc = (G.ly - t.clientY) / G.box.h;   // naik = positif, seperti JefzYT
    G.ly = t.clientY; G.lt = now;
    if (!G.moved && (Math.abs(dx) > 10 || Math.abs(dy) > 10)) { G.moved = true; clearTimeout(G.holdTimer); }
    if (G.drag) { stop(e); dragApply(clamp(Math.max(0, t.clientY - G.dy0) / D.den, 0, 1)); return; }
    if (G.hold) { stop(e); return; }
    if (!G.moved) return;
    if (!G.axis) G.axis = Math.abs(dy) > Math.abs(dx) * 1.2 ? 'v' : 'h';
    if (G.axis !== 'v') return;
    G.totalUp = G.y - t.clientY;
    var rx = (G.x - G.box.l) / G.box.w;
    if (G.kind === 'page') {
      if (dy > 14 && dragBegin()) { G.drag = true; G.dy0 = G.y; stop(e); }
      return;
    }
    stop(e);
    if (G.fs) {
      if (rx > 0.3 && rx < 0.7) {
        if (G.totalUp < -80) { G.done = true; exitFs(); }
      } else if (rx <= 0.3) {
        try { var n = nat(); if (n) hud('☀ ' + n.brightnessBy(inc) + '%'); } catch (x) {}
      } else {
        try { var m = nat(); if (m) { if (!G.vs) { m.volumeStart(); G.vs = true; } hud('🔊 ' + m.volumeBy(inc) + '%'); } } catch (x) {}
      }
    } else if (G.totalUp > 80) { G.done = true; enterFs(); }          // geser naik = layar penuh
    else if (G.totalUp < -14 && dragBegin()) { G.drag = true; G.dy0 = G.y; }   // geser turun = halaman mengecil ke mini player
  }

  function onEnd(e) {
    if (!G) return;
    var g = G;
    if (g.drag) { dragEnd(g.vy); stop(e); G = null; return; }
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
      if (g.hold) { endHold(); stop(e); G = null; return; }
      var now = Date.now();
      if (!g.moved && !g.done && now - g.t < 300) {
        if (g.dt || (now - lastTap < 320 && Math.abs(g.x - lastTapX) < 80)) {
          stop(e); e.stopImmediatePropagation();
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
      if (g.done) stop(e);
    } else if (g.kind === 'tab' && e.changedTouches && e.changedTouches.length) {
      var c = e.changedTouches[0], dx = c.clientX - g.x, dy = c.clientY - g.y, at = activeTab(), handled = false;
      if (g.sw) { try { var n2 = nat(); if (n2) handled = n2.swipeEnd(at, dx); } catch (x) {} stop(e); }
      if (!handled && Math.abs(dx) > 90 && Math.abs(dx) > Math.abs(dy) * 1.5 && at >= 0) openTab(at + (dx < 0 ? 1 : -1));
    }
    G = null;
  }

  document.addEventListener('touchstart', onStart, { capture: true, passive: false });
  document.addEventListener('touchmove', onMove, { capture: true, passive: false });
  document.addEventListener('touchend', onEnd, { capture: true, passive: false });
  document.addEventListener('touchcancel', function () {
    if (G) {
      clearTimeout(G.holdTimer); if (G.hold) endHold(); if (G.drag) dragEnd(0);
      if (G.sw) { try { var n = nat(); if (n) n.swipeEnd(activeTab(), 0); } catch (x) {} }
    }
    G = null;
  }, { capture: true, passive: true });
})();
