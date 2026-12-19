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

  var PRS = {}, PRK = [];
  function grabPR(r) {
    try {
      if (!r || typeof r !== 'object') return;
      var a = Array.isArray(r) ? (r.length < 6 ? r : []) : [r];
      for (var i = 0; i < a.length; i++) {
        var o = a[i]; if (!o || typeof o !== 'object') continue;
        var pr = o.playerResponse || o;
        if (pr && pr.videoDetails && pr.streamingData && pr.videoDetails.videoId) {
          var id = pr.videoDetails.videoId;
          if (!PRS[id]) { PRK.push(id); if (PRK.length > 6) delete PRS[PRK.shift()]; }
          PRS[id] = pr;
        }
      }
    } catch (e) {}
  }
  JSON.parse = function () {
    var r = nativeParse.apply(this, arguments);
    grabPR(r);
    if (S.adblock) { try { if (interesting(r)) strip(r); } catch (e) {} }
    return r;
  };

  try {
    var oj = Response.prototype.json;
    Response.prototype.json = function () {
      return oj.apply(this, arguments).then(function (r) { grabPR(r); if (S.adblock) { try { if (interesting(r)) strip(r); } catch (e) {} } return r; });
    };
  } catch (e) {}

  try {
    var ipr;
    Object.defineProperty(window, 'ytInitialPlayerResponse', {
      configurable: true,
      get: function () { return ipr; },
      set: function (v) { grabPR(v); if (S.adblock) { try { strip(v); } catch (e) {} } ipr = v; }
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
    'ytm-media-item .media-item-thumbnail-container,ytm-media-item ytm-thumbnail-cover,ytm-media-item ytm-thumbnail{border-radius:12px!important;overflow:hidden}',
    'ytm-media-item .subhead,ytm-media-item ytm-badge-and-byline-renderer{color:#D6D6D6!important}',
    // menu / panel komentar / bottom sheet: kaca gelap + blur
    SHEET_SEL, '{background:rgba(8,8,8,.82)!important;-webkit-backdrop-filter:blur(22px);backdrop-filter:blur(22px)}',
    // area pemutar: sentuhan ditangani gestur sendiri (tanpa scroll bawaan), latar video tetap hitam
    'html.jc-watch #player-container-id,html.jc-watch .player-container,html.jc-watch .html5-video-player,html.jc-watch ytm-custom-control{touch-action:none!important}',
    'html.jc-feed body::after{content:"";display:block;height:calc(70px + var(--jc-bot,0px) + var(--jc-mini,0px))}',
    // halaman J\'EQ terbuka: sembunyikan halaman YouTube (audio/video tetap jalan)
    'html.jc-jeq ytm-app{visibility:hidden!important}'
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
  function clearSoon() { clearTimeout(clrT); clrT = setTimeout(clearBg, 500); }
  setTimeout(clearBg, 1200); setTimeout(clearBg, 3500);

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
  pullInset(); setInterval(pullInset, 4000);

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
    var p = location.pathname, pr, key;
    if (!jeqOpen && (p === '/' || p === '' || p.indexOf('/feed/') === 0 || p.indexOf('/results') === 0)) {
      pr = ambient(); key = pr[0] + '|' + pr[1];
      if (key === curBg) return; curBg = key;
      try { n.bg2(pr[0], pr[1]); } catch (e) {}
    } else {
      key = wantBg(); if (key === curBg) return; curBg = key;
      try { n.bg(key); } catch (e) {}
    }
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
    search: 'M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z',
    jeq: 'M10,20h4V4h-4v16zM4,20h4v-8H4v8zM16,9v11h4V9h-4z',
    gear: 'M19.14,12.94c.04,-.3.06,-.61.06,-.94 0,-.32 -.02,-.64 -.07,-.94l2.03,-1.58c.18,-.14.23,-.41.12,-.61l-1.92,-3.32c-.12,-.22 -.37,-.29 -.59,-.22l-2.39,.96c-.5,-.38 -1.03,-.7 -1.62,-.94l-.36,-2.54c-.04,-.24 -.24,-.41 -.48,-.41h-3.84c-.24,0 -.43,.17 -.47,.41l-.36,2.54c-.59,.24 -1.13,.57 -1.62,.94l-2.39,-.96c-.22,-.08 -.47,0 -.59,.22L2.74,8.87c-.12,.21 -.08,.47 .12,.61l2.03,1.58c-.05,.3 -.09,.63 -.09,.94s.02,.64 .07,.94l-2.03,1.58c-.18,.14 -.23,.41 -.12,.61l1.92,3.32c.12,.22 .37,.29 .59,.22l2.39,-.96c.5,.38 1.03,.7 1.62,.94l.36,2.54c.05,.24 .24,.41 .48,.41h3.84c.24,0 .44,-.17 .47,-.41l.36,-2.54c.59,-.24 1.13,-.56 1.62,-.94l2.39,.96c.22,.08 .47,0 .59,-.22l1.92,-3.32c.12,-.22 .07,-.47 -.12,-.61l-2.01,-1.58zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6 3.6,1.62 3.6,3.6 -1.62,3.6 -3.6,3.6z',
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
    '.mbg{position:fixed;left:8px;right:8px;bottom:calc(64px + var(--jc-bot,0px));height:66px;border-radius:16px;background:rgba(0,0,0,.33);border:1px solid rgba(255,255,255,.33);-webkit-backdrop-filter:blur(18px);backdrop-filter:blur(18px);z-index:2147483645;pointer-events:none;opacity:0;visibility:hidden;transition:left .24s,right .24s,bottom .24s,height .24s,border-radius .24s,opacity .2s,background .24s,visibility 0s .24s}.mbg.on{opacity:1;visibility:visible;transition:left .24s,right .24s,bottom .24s,height .24s,border-radius .24s,opacity .2s,background .24s}.mbg.full{left:0;right:0;bottom:0;height:100%;border-radius:0;background:rgba(0,0,0,.42);border-color:transparent}' +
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
    '.gb{display:none;margin-left:8px}.gb.on{display:block}.hr1 .sbtn+.sbtn{margin-left:8px}.hdr.nc .chips{display:none}' +
    '.popbg{position:fixed;left:0;right:0;top:0;bottom:0;z-index:2147483647;display:none}.popbg.on{display:block}' +
    '.pop{position:fixed;left:0;top:0;min-width:200px;max-width:84vw;box-sizing:border-box;padding:6px;border-radius:22px;background:rgba(0,0,0,.55);border:1px solid rgba(255,255,255,.33);-webkit-backdrop-filter:blur(22px);backdrop-filter:blur(22px);color:#fff;opacity:0;transform:scaleY(.6) translateY(-8px);transform-origin:top right;transition:opacity .14s,transform .16s cubic-bezier(0,0,.2,1)}' +
    '.pop.on{opacity:1;transform:none}.pi{display:flex;align-items:center;padding:12px 14px;border-radius:16px;font-size:15px;color:#fff}.pi:active{background:rgba(255,255,255,.18)}.pi svg{width:20px;height:20px;margin-right:12px;flex:none}' +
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
    if (i === JEQ) { showJeq(true); return; }
    var wasJeq = jeqOpen;
    if (jeqOpen) showJeq(false);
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

  var lastPath = '', lastKind = '', lastShow = null;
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
    var show = (k === 'feed' || jeqOpen) && !typing() && !fsEl();   // nav paten: tidak pernah disembunyikan oleh scroll
    navEl.classList.toggle('hide', !show);
    if (show !== lastShow) { lastShow = show; try { var nv = nat(); if (nv) nv.navVisible(show); } catch (e) {} }
    // header JefzYT (logo + nama + cari + chip) & gradasi status bar di beranda
    var srch = isSearching(), home = isHome() && !srch, lib = isLib() && !srch, hdrOn = (home || lib) && !jeqOpen;
    H.classList.toggle('jc-home', home);
    H.classList.toggle('jc-lib', lib);
    H.classList.toggle('jc-srch', srch);
    if (gearEl) gearEl.classList.toggle('on', lib && myTab() === 2);
    if (scrimEl) {
      var st = document.documentElement.style;
      scrimEl.classList.toggle('on', hdrOn || jeqOpen || kindOf() === 'watch');
      scrimEl.classList.toggle('sm', hdrOn && home && scrollHidden);
      var shv = hdrOn ? (home ? '100px' : '54px') : (kindOf() === 'watch' ? '6px' : '44px');
      st.setProperty('--jc-sh', shv);
      scrimEl.style.setProperty('--sh', shv);
      scrimEl.style.setProperty('--ssc', String((54 + insT) / (100 + insT)));
      hdrBox.classList.toggle('on', hdrOn);
      hdrBox.classList.toggle('hs', scrollHidden);
      hdrBox.classList.toggle('nc', !home);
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
    if (jeqOpen) { showJeq(false); return true; }
    if (myTab() < 0 && kindOf() === 'watch' && !fsEl()) return minimize();   // Back di halaman video = jadi mini player (seperti JefzYT)
    return false;
  };
  window.__jcCloseJeq = function () { if (jeqOpen) showJeq(false); };
  var mbgEl = null;
  var miniF = false, fullF = false;
  function mbgUp() { if (!mbgEl) return; mbgEl.classList.toggle('on', miniF || fullF); mbgEl.classList.toggle('full', fullF); }
  window.__jcBack2 = function (on) { fullF = !!on; mbgUp(); };
  window.__jcMini = function (on) { miniF = !!on; mbgUp(); document.documentElement.style.setProperty('--jc-mini', on ? '70px' : '0px'); };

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

  // Video / Short yang diketuk di halaman tab dibuka di WebView pemutar / tab Shorts (halaman tab tetap utuh di belakangnya)
  document.addEventListener('click', function (e) {
    var n = nat(); if (!n) return;
    var mt = myTab();
    if (mt < 0 || kindOf() === 'watch' || jeqOpen) return;
    var path = e.composedPath ? e.composedPath() : [e.target], a = null, i;
    for (i = 0; i < path.length; i++) { var el = path[i]; if (el && el.tagName === 'A' && el.getAttribute && el.getAttribute('href')) { a = el; break; } }
    if (!a) return;
    var u; try { u = new URL(a.getAttribute('href'), location.href); } catch (x) { return; }
    if (!/(^|\.)youtube\.com$/.test(u.hostname)) return;
    if (u.pathname === '/watch' || u.pathname.indexOf('/live/') === 0) { e.preventDefault(); e.stopImmediatePropagation(); try { n.openVideo(u.href); } catch (x) {} }
    else if (u.pathname.indexOf('/shorts/') === 0 && mt !== 1) { e.preventDefault(); e.stopImmediatePropagation(); try { n.openShort(u.href); } catch (x) {} }
  }, true);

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
  var scrimEl = null, hdrBox = null, chipEls = [], gearEl = null;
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
  function openSearch() {
    try {
      var tb = document.querySelector('ytm-mobile-topbar-renderer') || document.body;
      var el = tb.querySelector('button[aria-label*="earch" i],a[aria-label*="earch" i],button[aria-label*="ari" i]');
      if (el) el.click();
    } catch (e) {}
    setTimeout(function () {
      if (isSearching() || kindOf() === 'search') return;
      try { location.hash = '#searching'; } catch (e) {}
      setTimeout(function () { if (!isSearching()) location.assign('/results'); }, 600);
    }, 350);
  }
  function openSettings() {
    try {
      var el = document.querySelector('ytm-mobile-topbar-renderer button[aria-label*="etting" i],ytm-mobile-topbar-renderer a[aria-label*="etting" i],button[aria-label*="engaturan" i],a[href^="/select_site"],a[href^="/account"]');
      if (el) { el.click(); return; }
    } catch (e) {}
    location.assign('/account');
  }
  function buildHdr(sh) {
    scrimEl = h('div', { class: 'scrim' });
    var sb = h('div', { class: 'sbtn' }, [svg(ICON.search)]);
    sb.addEventListener('click', function (e) { e.stopPropagation(); openSearch(); });
    gearEl = h('div', { class: 'sbtn gb' }, [svg(ICON.gear)]);
    gearEl.addEventListener('click', function (e) { e.stopPropagation(); openSettings(); });
    var chips = h('div', { class: 'chips' });
    CHIPS.forEach(function (c, i) {
      var el = h('div', { class: 'chip', text: c });
      el.addEventListener('click', function () { chipGo(i); });
      chipEls.push(el); chips.appendChild(el);
    });
    hdrBox = h('div', { class: 'hdr' }, [
      h('div', { class: 'hr1' }, [svgLogo(), h('div', { class: 'nm', text: 'JefzYT' }), sb, gearEl]),
      chips
    ]);
    sh.appendChild(scrimEl); sh.appendChild(hdrBox);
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
    mbgEl = h('div', { class: 'mbg' });
    sh.appendChild(jeqEl); sh.appendChild(mbgEl); sh.appendChild(navEl);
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
    try { var nn = nat(); if (nn) nn.dragProgress(p); } catch (e) {}
  }
  function dragClear(el) {
    ['transform', 'transform-origin', 'will-change', 'transition', 'opacity'].forEach(function (k) { el.style.removeProperty(k); });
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
      if (/CHIP-CLOUD|SLIDER/i.test(n.tagName)) return true;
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
    stop(e);
    if (!G.sw) { G.sw = true; try { var n = nat(); if (n) n.swipeBegin(activeTab(), dx); } catch (x) {} }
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

  /* ===== 9. v1.5: tema bubble, halaman video ala JefzYT, popup kaca, pencarian, You/Subs, unduh ===== */
  var BUB = 'background:rgba(0,0,0,.33)!important;border:1px solid rgba(255,255,255,.33)!important;';
  var CARDS = 'ytm-compact-video-renderer,ytm-video-with-context-renderer,ytm-playlist-video-renderer,ytm-playlist-panel-video-renderer,ytm-compact-playlist-renderer,ytm-compact-radio-renderer';
  css([
    'html,body{overscroll-behavior:none!important;-webkit-tap-highlight-color:transparent}',
    'html,body,ytm-app{background:transparent!important}',
    // semua kartu = bubble kaca seperti navigasi (tanpa backdrop-filter supaya scroll tetap ringan; latar sudah hitam)
    'ytm-media-item .media-item-thumbnail-container,ytm-media-item ytm-thumbnail-cover{border-radius:16px!important;overflow:hidden}',
    // tombol titik tiga di kartu: bubble kecil (bukan kotak hitam)
    'ytm-media-item ytm-menu button,ytm-media-item .media-item-menu button,ytm-compact-video-renderer ytm-menu button,ytm-video-with-context-renderer ytm-menu button{' + BUB + 'border-radius:50%!important;color:#fff!important}',
    // You & Subscriptions: topbar YouTube disembunyikan (ruangnya tetap), diganti header JefzYT
    'html.jc-lib ytm-mobile-topbar-renderer,html.jc-lib header.mobile-topbar-header{opacity:0!important;pointer-events:none!important}',
    'html.jc-lib .jc-hdr::before{display:none!important}',
    // halaman video: tanpa logo YouTube / search / tab bawah di atas pemutar
    'html.jc-watch ytm-mobile-topbar-renderer,html.jc-watch header.mobile-topbar-header,html.jc-watch ytm-pivot-bar-renderer,html.jc-watch .pivot-bar-renderer{display:none!important}',
    'html.jc-lib body::before{content:"";display:block;height:44px}',
    '.jc-card{display:block!important;width:calc(100% - 20px)!important;background:rgba(255,255,255,.07)!important;border:1px solid rgba(255,255,255,.3)!important;border-radius:22px!important;margin:6px 10px 12px!important;padding:8px!important;overflow:hidden!important;box-sizing:border-box!important;width:auto!important;max-width:none!important}.jc-card img{border-radius:16px}',
    '.jc-grid>.jc-card{padding:0 0 8px!important}.jc-grid>.jc-card img{border-radius:0!important}.jc-grid>.jc-card>*:not(:first-child){padding:0 10px}',
    '.jc-card ytm-menu,.jc-card ytm-menu *,.jc-card .media-item-menu,.jc-card .media-item-menu *{background-color:transparent!important}.jc-card ytm-menu button,.jc-card .media-item-menu button{background:rgba(255,255,255,.12)!important;border:1px solid rgba(255,255,255,.33)!important;border-radius:50%!important}',
    '.jc-card.jc-cs{width:auto!important;margin:0 6px 0 0!important;flex:none!important}.jc-grid>.jc-card{width:auto!important;margin:0!important}',
    '.jc-mix{margin-top:18px!important;box-shadow:0 -7px 0 -2px rgba(255,255,255,.16),0 -13px 0 -4px rgba(255,255,255,.08)!important;border-color:rgba(255,255,255,.45)!important}',
    '.jc-grid>* img,.jc-grid>* ytm-thumbnail-cover,.jc-grid>* div,.jc-grid>* a{max-width:100%!important}.jc-grid>* img{width:100%!important;height:auto!important}',
    'html.jc-srch body,html.jc-srch ytm-app,html.jc-srch ytm-search,html.jc-srch ytm-search *,html.jc-srch ytm-search-box,html.jc-srch ytm-search-suggestions{background-color:transparent!important}',
    'html.jc-srch .jc-sbub,html.jc-srch .jc-sbub *{color:#fff!important}html.jc-srch .jc-sbub{background-color:rgba(255,255,255,.08)!important;border-bottom:0!important}',
    '.jc-gone{display:none!important}',
    'html.jc-watch ytm-slim-video-metadata-section-renderer ytm-menu,html.jc-watch .slim-video-metadata-header ytm-menu{display:none!important}',
    'html.jc-ghost ytm-bottom-sheet-renderer,html.jc-ghost .bottom-sheet-renderer{opacity:0!important;pointer-events:none!important}',
    'html.jc-actions ytm-slim-video-action-bar-renderer{display:none!important}',
    // area judul -> komentar: gelap, tepi atas digradasi (seperti status bar)
    'html.jc-watch .watch-below-the-player,html.jc-watch ytm-single-column-watch-next-results-renderer{background:linear-gradient(rgba(0,0,0,0),rgba(0,0,0,.4) 28px)!important}',
    'html.jc-watch ytm-slim-owner-renderer{' + BUB + 'border-radius:28px!important;margin:8px 10px!important;padding:8px 12px!important;box-sizing:border-box!important}',
    'html.jc-watch ytm-slim-owner-renderer button.yt-spec-button-shape-next,html.jc-watch ytm-slim-owner-renderer ytm-subscribe-button-renderer button{background:#fff!important;color:#000!important;border-radius:22px!important}',
    'html.jc-watch ytm-comments-entry-point-header-renderer{' + BUB + 'border-radius:22px!important;margin:8px 10px!important;padding:12px 14px!important;box-sizing:border-box!important}',
    // baris tombol aksi buatan (Like / Dislike / Share / Download / Mix / Save)
    '.jc-act{display:flex;gap:8px;overflow-x:auto;overflow-y:hidden;padding:6px 10px;scrollbar-width:none}.jc-act::-webkit-scrollbar{display:none}',
    '.jc-pill{flex:none;display:flex;align-items:center;gap:8px;height:44px;box-sizing:border-box;padding:0 16px;border-radius:24px;' + BUB + '-webkit-backdrop-filter:blur(18px);backdrop-filter:blur(18px);color:#fff;font:600 14px Roboto,system-ui,sans-serif;white-space:nowrap}',
    '.jc-pill svg{width:22px;height:22px;flex:none}.jc-pill.on{background:rgba(255,255,255,.4)!important;border-color:rgba(255,255,255,.67)!important}.jc-pill:active{opacity:.7}',
    // grid koleksi (playlist) = dua kolom
    '.jc-grid{display:grid!important;grid-template-columns:repeat(2,minmax(0,1fr))!important;gap:10px!important;overflow:visible!important;padding:0 10px!important;width:auto!important;max-width:none!important;white-space:normal!important}',
    '.jc-grid>*{width:auto!important;max-width:none!important;min-width:0!important;margin:0!important}',
    '.jc-grid>*,.jc-grid>* a,.jc-grid>* div{flex-direction:column!important}.jc-grid>* img,.jc-grid>* ytm-thumbnail-cover{width:100%!important;max-width:100%!important}',
    // halaman pencarian: kolom teks tetap di atas, riwayat/saran = bubble per baris
    'html.jc-srch .jc-sbox input{background:rgba(0,0,0,.33)!important;border:1px solid rgba(255,255,255,.33)!important;border-radius:24px!important;color:#fff!important;caret-color:#fff}',
    '.jc-sbub{' + BUB + 'border-radius:22px!important;margin:4px 10px!important;box-sizing:border-box!important;color:#fff!important}'
  ].join(''), document);

  function isLib() {
    var p = location.pathname, m = myTab();
    return (m === 2 || m === 4) && kindOf() === 'feed' && (p.indexOf('/feed/you') === 0 || p.indexOf('/feed/library') === 0 || p.indexOf('/feed/subscriptions') === 0);
  }
  function isSearching() { return /search/i.test(location.hash || ''); }
  function curVid() { try { return new URLSearchParams(location.search).get('v') || ''; } catch (e) { return ''; } }

  /* --- popup kaca (drawdown) --- */
  var popBg = null, popEl = null;
  function ensurePop() {
    if (popEl) return true;
    var sh = host && host.shadowRoot; if (!sh) return false;
    popBg = h('div', { class: 'popbg' }); popEl = h('div', { class: 'pop' });
    popBg.appendChild(popEl);
    popBg.addEventListener('click', closePop);
    sh.appendChild(popBg);
    return true;
  }
  function closePop() { if (popBg) { popBg.classList.remove('on'); popEl.classList.remove('on'); } }
  function showPop(anchor, items) {
    if (!ensurePop()) return;
    while (popEl.firstChild) popEl.removeChild(popEl.firstChild);
    items.forEach(function (it) {
      var d = h('div', { class: 'pi' }, [it.ic ? svg(it.ic) : null, h('span', { text: it.t })]);
      d.addEventListener('click', function (e) { e.stopPropagation(); closePop(); setTimeout(it.fn, 30); });
      popEl.appendChild(d);
    });
    popBg.classList.add('on');
    var r = anchor.getBoundingClientRect();
    popEl.style.left = '0px'; popEl.style.top = '0px';
    var w = popEl.offsetWidth, hh = popEl.offsetHeight;
    var x = Math.max(8, Math.min(innerWidth - w - 8, r.right - w)), y = r.bottom + 4;
    if (y + hh > innerHeight - 8) { y = Math.max(8, r.top - hh - 4); popEl.style.transformOrigin = 'bottom right'; } else popEl.style.transformOrigin = 'top right';
    popEl.style.left = x + 'px'; popEl.style.top = y + 'px';
    void popEl.offsetWidth;
    popEl.classList.add('on');
  }
  var IC = {
    like: 'M1 21h4V9H1v12zm22-11c0-1.1-.9-2-2-2h-6.31l.95-4.57.03-.32c0-.41-.17-.79-.44-1.06L14.17 1 7.59 7.59C7.22 7.95 7 8.45 7 9v10c0 1.1.9 2 2 2h9c.83 0 1.54-.5 1.84-1.22l3.02-7.05c.09-.23.14-.47.14-.73v-2z',
    dislike: 'M15 3H6c-.83 0-1.54.5-1.84 1.22l-3.02 7.05c-.09.23-.14.47-.14.73v2c0 1.1.9 2 2 2h6.31l-.95 4.57-.03.32c0 .41.17.79.44 1.06L9.83 23l6.59-6.59c.36-.36.58-.86.58-1.41V5c0-1.1-.9-2-2-2zm4 0v12h4V3h-4z',
    share: 'M18 16.08c-.76 0-1.44.3-1.96.77L8.91 12.7c.05-.23.09-.46.09-.7s-.04-.47-.09-.7l7.05-4.11c.54.5 1.25.81 2.04.81 1.66 0 3-1.34 3-3s-1.34-3-3-3-3 1.34-3 3c0 .24.04.47.09.7L8.04 9.81C7.5 9.31 6.79 9 6 9c-1.66 0-3 1.34-3 3s1.34 3 3 3c.79 0 1.5-.31 2.04-.81l7.12 4.16c-.05.21-.08.43-.08.65 0 1.61 1.31 2.92 2.92 2.92 1.61 0 2.92-1.31 2.92-2.92s-1.31-2.92-2.92-2.92z',
    dl: 'M19 9h-4V3H9v6H5l7 7 7-7zM5 18v2h14v-2H5z',
    mix: 'M3 10h11v2H3zm0-4h11v2H3zm0 8h7v2H3zm13-1v8l6-4z',
    save: 'M14 10H2v2h12v-2zm0-4H2v2h12V6zm4 8v-4h-2v4h-4v2h4v4h2v-4h4v-2h-4zM2 16h8v-2H2v2z',
    play: 'M8 5v14l11-7z',
    link: 'M3.9 12c0-1.71 1.39-3.1 3.1-3.1h4V7H7c-2.76 0-5 2.24-5 5s2.24 5 5 5h4v-1.9H7c-1.71 0-3.1-1.39-3.1-3.1zM8 13h8v-2H8v2zm9-6h-4v1.9h4c1.71 0 3.1 1.39 3.1 3.1s-1.39 3.1-3.1 3.1h-4V17h4c2.76 0 5-2.24 5-5s-2.24-5-5-5z',
    more: 'M6 10c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm12 0c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm-6 0c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z'
  };

  /* --- titik tiga di kartu -> popup kaca bertema aplikasi --- */
  var CARDRE = /^YTM-(MEDIA-ITEM|COMPACT-VIDEO-RENDERER|VIDEO-WITH-CONTEXT-RENDERER|PLAYLIST-VIDEO-RENDERER|PLAYLIST-PANEL-VIDEO-RENDERER|COMPACT-PLAYLIST-RENDERER)$/;
  window.addEventListener('click', function (e) {
    if (window.__jcNativeMenu) return;
    var path = e.composedPath ? e.composedPath() : [e.target], btn = null, card = null, i, el;
    for (i = 0; i < path.length; i++) {
      el = path[i]; if (!el || el.nodeType !== 1) continue;
      if (!btn && el.matches && el.matches('ytm-menu,ytm-menu button,.media-item-menu,.media-item-menu button,button[aria-label*="ction menu" i]')) btn = el;
      if (CARDRE.test(el.tagName)) { card = el; break; }
    }
    if (!btn || !card) return;
    e.preventDefault(); e.stopImmediatePropagation();
    var real = btn.tagName === 'BUTTON' ? btn : (btn.querySelector('button') || btn);
    var a = card.querySelector('a[href*="/watch"]'), url = '';
    try { if (a) url = new URL(a.getAttribute('href'), location.href).href; } catch (x) {}
    var tEl = card.querySelector('h3,.media-item-headline,.compact-media-item-headline'), title = tEl ? (tEl.textContent || '').trim() : '';
    var n = nat(), items = [];
    if (url) {
      items.push({ t: 'Putar', ic: IC.play, fn: function () { if (myTab() >= 0 && n) n.openVideo(url); else window.__jcGo(url); } });
      items.push({ t: 'Bagikan', ic: IC.share, fn: function () { if (n) n.share(title, url); } });
      items.push({ t: 'Salin link', ic: IC.link, fn: function () { if (n) n.copy(url); } });
    }
    items.push({ t: 'Simpan / lainnya', ic: IC.more, fn: function () { window.__jcNativeMenu = true; try { real.click(); } catch (x) {} window.__jcNativeMenu = false; } });
    showPop(real, items);
  }, true);

  /* --- video berikutnya di WebView pemutar yang sudah hangat: navigasi SPA tanpa muat ulang --- */
  var rdy = false;
  window.__jcGo = function (url) {
    rdy = false;
    try {
      var u = new URL(url, location.href);
      if (!document.querySelector('ytm-app')) return false;
      var v = u.searchParams.get('v'), rel = u.pathname + u.search;
      navTo(rel, function () { return location.pathname + location.search === rel || (v && location.search.indexOf('v=' + v) >= 0); });
      return true;
    } catch (e) { return false; }
  };
  function sendReady() { if (rdy) return; rdy = true; try { var n = nat(); if (n && myTab() < 0) n.playerReady(); } catch (e) {} }

  /* --- suara: video langsung berbunyi (tidak terbisu) --- */
  function ensureSound(v) {
    if (!v || v.__jcSnd) return;
    var pl = document.querySelector('.html5-video-player') || document.getElementById('movie_player');
    if (pl && pl.classList.contains('ad-showing')) return;
    v.__jcSnd = true;
    try { if (pl && pl.unMute) pl.unMute(); } catch (e) {}
    try { v.muted = false; if (v.volume < 0.05) v.volume = 1; } catch (e) {}
    try { if (pl && pl.getVolume && pl.setVolume && pl.getVolume() < 5) pl.setVolume(100); } catch (e) {}
  }
  document.addEventListener('loadstart', function (e) { if (e.target && e.target.tagName === 'VIDEO') e.target.__jcSnd = false; }, true);
  ['loadeddata', 'playing'].forEach(function (nm) {
    document.addEventListener(nm, function (e) {
      if (!e.target || e.target.tagName !== 'VIDEO') return;
      var k = kindOf();
      if (k === 'watch' || k === 'shorts') ensureSound(e.target);
      if (k === 'watch') setTimeout(sendReady, 120);
    }, true);
  });

  /* --- unduh: ambil URL langsung dari data pemutar yang ditangkap --- */
  function pickFormat(id, audio) {
    var pr = PRS[id]; if (!pr || !pr.streamingData) return null;
    var sd = pr.streamingData, best = null, L, i, f;
    if (!audio) { L = sd.formats || []; for (i = 0; i < L.length; i++) { f = L[i]; if (f.url && (!best || (f.height || 0) > (best.height || 0))) best = f; } }
    else { L = sd.adaptiveFormats || []; for (i = 0; i < L.length; i++) { f = L[i]; if (f.url && /^audio\//.test(f.mimeType || '') && (!best || (f.bitrate || 0) > (best.bitrate || 0))) best = f; } }
    return best ? { url: best.url, mime: (best.mimeType || '').split(';')[0], title: pr.videoDetails.title } : null;
  }
  function doDownload(audio) {
    var id = curVid(), f = pickFormat(id, audio);
    if (!f) { hud('Download tidak tersedia untuk video ini'); return; }
    var name = ((f.title || id).replace(/[\\\/:*?"<>|]+/g, ' ').trim().slice(0, 80) || id) + (audio ? '.m4a' : '.mp4');
    try { var n = nat(); if (n) { n.download(f.url, name, f.mime || (audio ? 'audio/mp4' : 'video/mp4')); hud('⬇ Mengunduh…'); } } catch (e) { hud('Gagal mengunduh'); }
  }

  /* --- baris tombol aksi (seperti JefzYT): Like, Dislike, Share, Download, Mix, Save --- */
  function nbtn(kind) {
    var bs = document.querySelectorAll('ytm-slim-video-action-bar-renderer button,ytm-like-button-renderer button,ytm-segmented-like-dislike-button-renderer button,ytm-slim-video-action-bar-renderer a');
    for (var i = 0; i < bs.length; i++) {
      var l = ((bs[i].getAttribute('aria-label') || '') + ' ' + (bs[i].textContent || '')).toLowerCase();
      if (kind === 'dislike' && /dislike|tidak suka/.test(l)) return bs[i];
      if (kind === 'like' && /like|suka/.test(l) && !/dislike|tidak suka/.test(l)) return bs[i];
      if (kind === 'save' && /save|simpan/.test(l)) return bs[i];
    }
    return null;
  }
  function viaMenu(re) {
    var mb = document.querySelector('ytm-slim-video-metadata-section-renderer ytm-menu button,.slim-video-metadata-header ytm-menu button,ytm-menu button');
    if (!mb) { hud('Tidak tersedia'); return; }
    var H = document.documentElement;
    H.classList.add('jc-ghost');
    window.__jcNativeMenu = true; try { mb.click(); } catch (e) {} window.__jcNativeMenu = false;
    var tries = 0, iv = setInterval(function () {
      var its = document.querySelectorAll('ytm-menu-service-item-renderer,ytm-menu-navigation-item-renderer,.menu-item');
      for (var i = 0; i < its.length; i++) if (re.test(its[i].textContent || '')) { clearInterval(iv); try { its[i].click(); } catch (e) {} setTimeout(function () { H.classList.remove('jc-ghost'); }, 250); return; }
      if (++tries > 14) { clearInterval(iv); H.classList.remove('jc-ghost'); }
    }, 120);
  }
  var actEl = null, likeLbl = null, likeP = null, disP = null;
  function pill(label, path, fn) {
    var sp = h('span', { text: label }), p = h('div', { class: 'jc-pill' }, [svg(path), sp]);
    p.addEventListener('click', function (e) { e.stopPropagation(); fn(p); });
    p.__lbl = sp; return p;
  }
  function buildActions() {
    likeP = pill('Like', IC.like, function () { var b = nbtn('like'); if (b) b.click(); else hud('Login dulu untuk Like'); });
    likeLbl = likeP.__lbl;
    disP = pill('Dislike', IC.dislike, function () { var b = nbtn('dislike'); if (b) b.click(); else hud('Login dulu'); });
    var shP = pill('Share', IC.share, function () {
      var n = nat(), id = curVid(), t = (document.title || '').replace(/ - YouTube$/, '');
      if (n) n.share(t, 'https://youtu.be/' + id);
    });
    var dlP = pill('Download', IC.dl, function (p) {
      showPop(p, [
        { t: 'Video (MP4)', ic: IC.dl, fn: function () { doDownload(false); } },
        { t: 'Audio saja (M4A)', ic: IC.dl, fn: function () { doDownload(true); } }
      ]);
    });
    var mxP = pill('Mix', IC.mix, function () {
      var id = curVid(); if (!id) return;
      var rel = '/watch?v=' + id + '&list=RD' + id;
      navTo(rel, function () { return location.search.indexOf('list=RD') >= 0; });
    });
    var svP = pill('Save', IC.save, function () { var b = nbtn('save'); if (b) b.click(); else viaMenu(/save|simpan/i); });
    actEl = h('div', { class: 'jc-act' }, [likeP, disP, shP, dlP, mxP, svP]);
  }
  function mountActions() {
    if (kindOf() !== 'watch' || fsEl()) return;
    var anchor = document.querySelector('ytm-comments-entry-point-header-renderer');
    if (!anchor) { var ow = document.querySelector('ytm-slim-owner-renderer'); anchor = ow && ow.nextElementSibling; }
    if (!anchor || !anchor.parentNode) return;
    if (!actEl) buildActions();
    if (actEl.nextSibling !== anchor || actEl.parentNode !== anchor.parentNode) anchor.parentNode.insertBefore(actEl, anchor);
    document.documentElement.classList.add('jc-actions');
    var lb = nbtn('like'), txt = lb ? ((lb.textContent || '').trim()) : '';
    likeLbl.textContent = txt && txt.length < 12 ? txt : 'Like';
    likeP.classList.toggle('on', !!(lb && lb.getAttribute('aria-pressed') === 'true'));
    var db = nbtn('dislike'); disP.classList.toggle('on', !!(db && db.getAttribute('aria-pressed') === 'true'));
  }

  /* --- buang tombol titik tiga di pemutar + rapatkan judul ke pemutar --- */
  var DOTRE = /more|menu|lainnya|opsi|action/i, KEEPRE = /setting|quality|caption|subtitle|fullscreen|autoplay|mute|play|pause|next|previous|cast|minimi|volume|pengaturan|kualitas|layar/i;
  function killDots() {
    var b = boxRect(); if (!b) return;
    var bs = document.querySelectorAll('#player-container-id button,.player-container button,.html5-video-player button,ytm-custom-control button');
    for (var i = 0; i < bs.length; i++) {
      var l = bs[i].getAttribute('aria-label') || '';
      if (DOTRE.test(l) && !KEEPRE.test(l)) bs[i].classList.add('jc-gone');
    }
    var ms = document.querySelectorAll('#player-container-id ytm-menu,.player-container ytm-menu');
    for (i = 0; i < ms.length; i++) ms[i].classList.add('jc-gone');
  }
  function fixGap() {
    if (kindOf() !== 'watch' || fsEl() || D) return;
    var b = boxRect(); if (!b || !scrollTop0()) return;
    var t = document.querySelector('.slim-video-metadata-header') || document.querySelector('ytm-slim-video-metadata-section-renderer');
    if (!t) return;
    var cur = parseFloat(t.getAttribute('data-jcm') || '0') || 0;
    var g = t.getBoundingClientRect().top - b.b - cur;
    var m = (g > 8 && g < 260) ? -(g - 6) : 0;
    if (Math.abs(m - cur) > 1) { t.style.setProperty('margin-top', m + 'px', 'important'); t.setAttribute('data-jcm', String(m)); }
  }

  /* --- You: buang "Dapatkan Premium", koleksi (playlist) jadi grid 2 kolom --- */
  function onLibPage() { var p = location.pathname; return p.indexOf('/feed/you') === 0 || p.indexOf('/feed/library') === 0; }
  function hidePremium() {
    var els = document.querySelectorAll('ytm-app a,ytm-app button');
    for (var i = 0; i < els.length; i++) {
      var e = els[i]; if (e.__jcP) continue;
      var t = (e.textContent || '').trim(), hr = (e.getAttribute('href') || '');
      if ((/premium/i.test(t) && t.length < 40) || hr.indexOf('/premium') >= 0) {
        e.__jcP = 1;
        (e.closest('ytm-button-renderer,ytm-compact-link-renderer,ytm-mealbar-promo-renderer') || e).classList.add('jc-gone');
      }
    }
  }
  function cardify() {
    var as = document.querySelectorAll('ytm-app a[href^="/watch"]'), n = Math.min(as.length, 160);
    for (var i = 0; i < n; i++) {
      var a = as[i]; if (a.__jcC) continue;
      if (!a.querySelector('img,ytm-thumbnail-cover')) continue;
      a.__jcC = 1;
      var mix = /[?&]list=/.test(a.getAttribute('href') || '');
      var el = a, par, d, k, sib;
      for (d = 0; d < 7 && el.parentElement; d++) {
        par = el.parentElement;
        if (par.tagName === 'YTM-APP' || par.tagName === 'BODY') break;
        sib = 0; for (k = 0; k < par.children.length; k++) if (par.children[k].tagName === el.tagName) sib++;
        if (sib >= 3) {
          if (!el.querySelector('.jc-card') && !(el.parentElement && el.parentElement.closest('.jc-card'))) {
            el.classList.add('jc-card'); if (mix) el.classList.add('jc-mix');
            var ox = ''; try { ox = getComputedStyle(par).overflowX; } catch (e) {}
            if (ox === 'auto' || ox === 'scroll') el.classList.add('jc-cs');
          }
          break;
        }
        el = par;
      }
    }
  }
  // item Koleksi: hanya thumbnail (presisi selebar card) + nama; teks lain disembunyikan
  function tidyPl(it) {
    var im = it.querySelector('img'), p, first = true, ls = it.querySelectorAll('*'), i, e, t;
    if (im) {
      im.style.setProperty('width', '100%', 'important'); im.style.setProperty('height', 'auto', 'important');
      for (p = im.parentElement; p && p !== it; p = p.parentElement) { p.style.setProperty('width', '100%', 'important'); p.style.setProperty('max-width', '100%', 'important'); p.style.setProperty('margin', '0', 'important'); }
    }
    for (i = 0; i < ls.length; i++) {
      e = ls[i]; if (e.children.length || e.closest('button')) continue;
      t = (e.textContent || '').trim(); if (!t) continue;
      if (first) { first = false; continue; }
      e.classList.add('jc-gone');
    }
  }
  function gridify2() {
    var as = document.querySelectorAll('ytm-app a[href*="list="]'), n = Math.min(as.length, 100);
    for (var i = 0; i < n; i++) {
      var a = as[i]; if (a.__jcG) continue;
      if (!a.querySelector('img,ytm-thumbnail-cover')) continue;
      a.__jcG = 1;
      var el = a, par, d, k, sib;
      for (d = 0; d < 7 && el.parentElement; d++) {
        par = el.parentElement;
        if (par.tagName === 'YTM-APP' || par.tagName === 'BODY') break;
        sib = 0; for (k = 0; k < par.children.length; k++) if (par.children[k].tagName === el.tagName) sib++;
        if (sib >= 3 && sib >= par.children.length * 0.8) { par.classList.add('jc-grid'); for (k = 0; k < par.children.length; k++) { par.children[k].classList.add('jc-card'); tidyPl(par.children[k]); } break; }
        el = par;
      }
    }
  }
  function gridify() {
    var shelves = document.querySelectorAll('ytm-shelf-renderer,ytm-item-section-renderer');
    for (var s0 = 0; s0 < shelves.length; s0++) {
      var cs = shelves[s0].querySelectorAll('div,ul,ytm-section-list-renderer'), n = Math.min(cs.length, 70);
      for (var i = 0; i < n; i++) {
        var c = cs[i]; if (c.classList.contains('jc-grid') || c.__jcNg) continue;
        if (c.children.length < 2) continue;
        var pl = 0, k;
        for (k = 0; k < c.children.length; k++) if (c.children[k].querySelector('a[href*="list="]') || /PLAYLIST/i.test(c.children[k].tagName)) pl++;
        if (c.children.length >= 3 && pl >= c.children.length * 0.8) c.classList.add('jc-grid'); else c.__jcNg = 1;
      }
    }
  }

  /* --- pencarian: kolom teks tetap di atas, saran/riwayat = bubble per baris --- */
  var sInp = null;
  function styleSearch() {
    var on = isSearching(), H = document.documentElement;
    H.classList.toggle('jc-srch', on);
    if (!on) {
      var old = document.querySelectorAll('.jc-sbox,.jc-sbub');
      for (var q = 0; q < old.length; q++) old[q].classList.remove('jc-sbox', 'jc-sbub');
      sInp = null; return;
    }
    var inp = document.querySelector('ytm-app input[type="search"],ytm-app input[name="search_query"],ytm-app input[type="text"],ytm-app input:not([type])');
    if (!inp) return;
    var box = inp, r, d;
    var okBox = false;
    for (d = 0; d < 6 && box.parentElement; d++) { box = box.parentElement; r = box.getBoundingClientRect(); if (r.width >= innerWidth * 0.95 && r.height >= 40 && r.height <= 130) { okBox = true; break; } }
    if (okBox) box.classList.add('jc-sbox'); else box = inp;
    if (inp !== sInp) { sInp = inp; try { inp.focus(); } catch (e) {} }
    var rb = inp.getBoundingClientRect(), W = innerWidth;
    for (var yy = Math.max(rb.bottom + 8, 60); yy < innerHeight - 4; yy += 22) {
      var e0 = document.elementFromPoint(W / 2, yy), dd = 0;
      while (e0 && dd < 6 && e0 !== document.body) {
        var r0 = e0.getBoundingClientRect(), pc = e0.parentElement ? e0.parentElement.children.length : 0;
        if (r0.width >= W * 0.9 && r0.height >= 36 && r0.height <= 90 && pc >= 4 && !e0.contains(inp)) { e0.classList.add('jc-sbub'); break; }
        e0 = e0.parentElement; dd++;
      }
    }
    var cand = [], m = 0;
    for (var i = 0; i < m; i++) {
      var el = cand[i]; if (el.classList.contains('jc-sbub') || box.contains(el) || el.contains(inp) || el.querySelector('li,[role="option"]')) continue;
      var rr = el.getBoundingClientRect();
      if (rr.top < rb.bottom - 2 || rr.height < 30 || rr.height > 96 || rr.width < W * 0.7) continue;
      if (!(el.textContent || '').trim()) continue;
      if (el.parentElement && el.parentElement.closest('.jc-sbub')) continue;
      el.classList.add('jc-sbub');
    }
  }
  window.addEventListener('hashchange', function () { setTimeout(styleSearch, 60); setTimeout(sync, 80); });

  var lastAmb = 0;
  window.addEventListener('scroll', function () { var t = Date.now(); if (t - lastAmb > 400) { lastAmb = t; try { pushBg(); } catch (e) {} } }, { passive: true, capture: true });
  setInterval(function () {
    var k = kindOf();
    if (k === 'feed' || k === 'search' || k === 'watch') { try { cardify(); } catch (e) {} }
    if (isSearching() || document.documentElement.classList.contains('jc-srch')) styleSearch();
    if (k === 'watch') { killDots(); mountActions(); fixGap(); }
    else if (k === 'feed' && onLibPage()) { hidePremium(); gridify(); gridify2(); }
  }, 600);
  window.addEventListener('yt-navigate-finish', function () { rdy = false; setTimeout(sendReady, 1800); });

})();
