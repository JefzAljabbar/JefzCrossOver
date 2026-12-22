(function(){if(window.jzEq)return;
var S={enabled:true,chMode:0,freq:120,lowDb:0,highDb:0,limiter:false,leak:15,
  rvOn:true,rvRoom:0,rvHf:0,rvDecay:1651,rvRatio:0.97,rvLevel:13,rvDiff:0,rvDens:100,sharp:true,
  tnOn:true,tnBass:0,tnTreble:0,tnBassF:90,tnTrebleF:10000,rtaOn:true,rta:{}};
// Setelan terakhir disimpan di halaman, supaya WebView/halaman baru langsung memakai nilai yang benar.
function load(o){for(var k in S)if(typeof o[k]===typeof S[k])S[k]=o[k];}
try{load(JSON.parse(localStorage.getItem('jzEq'))||{})}catch(e){}
var A = { ctx: null, mono: null, lp: [], hp: [], lpOut: [], hpOut: [], lowG: null, highG: null, lowC: null, highC: null, lowT: null, highT: null, lowX: null, highX: null, wired: '', dry: null, wet: null, rv: null, irKey: '', irTimer: 0, split: null, tLo: null, tHi: null, anIn: null, anCv: null, rvBad: 0, rvAt: 0, wasRun: false, mode: null, fir: null, firT: 0, merger: null, n: 0 };

  // Crossover FIR "tajam" (brickwall, fase linear): redaman stopband FIR_ATT dB, zona transisi firWidth(fc) Hz.
  // Low + High = sinyal asli tertunda (jumlah rata), tetapi tiap band hampir tidak membawa isi band lawannya.
  var FIR_ATT = 96;            // dB (setara lantai 16-bit)
  var FIR_MAXTAPS = 16385;     // batas panjang kernel
  function firWidth(fc) { return Math.min(60, Math.max(20, fc * 0.25)); }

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

  // ---- RTA: EQ per jalur (L = bass, H = mid/high), sesudah gain, sebelum limiter ----
  var TY=['peaking','lowshelf','highshelf','highpass','lowpass'];
  function eqChain(ctx,from){var n=[],p=from,i;for(i=0;i<13;i++){var f=ctx.createBiquadFilter();f.type='peaking';f.gain.value=0;p.connect(f);p=f;n.push(f);}var o=ctx.createGain();p.connect(o);return{n:n,o:o,in:from,tail:p,pts:[],key:''};}
  // Q relatif dan koefisien RBJ persis seperti JefzRTA.
  function stdQ(l,i){var lo=i>0?l[i-1][0]:10,hi=i<l.length-1?l[i+1][0]:25000,span=Math.max(0.2,Math.log2(hi/lo)),
    bw=Math.min(10,Math.max(0.05,span*0.5*Math.pow(1.2,-l[i][2])));return Math.min(60,Math.max(0.05,1/(2*Math.sinh(Math.LN2*bw/2))));}
  function coef(t,f0,g,q,fs){var w=2*Math.PI*f0/fs,c=Math.cos(w),al=Math.sin(w)/(2*q),a=Math.pow(10,g/40),s=2*Math.sqrt(a)*al,p=a+1,m=a-1;
    if(t===1)return[a*(p-m*c+s),2*a*(m-p*c),a*(p-m*c-s),p+m*c+s,-2*(m+p*c),p+m*c-s];
    if(t===2)return[a*(p+m*c+s),-2*a*(m+p*c),a*(p+m*c-s),p-m*c+s,2*(m-p*c),p-m*c-s];
    if(t===3)return[(1+c)/2,-(1+c),(1+c)/2,1+al,-2*c,1-al];
    if(t===4)return[(1-c)/2,1-c,(1-c)/2,1+al,-2*c,1-al];
    if(t===5)return[al,0,-al,1+al,-2*c,1-al];
    return[1+al*a,-2*c,1-al*a,1+al/a,-2*c,1-al/a];}
  function setPts(ch,l){
    var key=JSON.stringify(l);if(key===ch.key)return;ch.key=key;
    var ctx=A.ctx,fs=ctx.sampleRate,made=[],p=ch.tail;
    try{l.forEach(function(q,i){if(q[0]>=fs/2)return;var k=coef(q[3],q[0],q[1],stdQ(l,i),fs),f=ctx.createIIRFilter(k.slice(0,3),k.slice(3));p.connect(f);p=f;made.push(f);});}catch(e){ch.key='';return;}
    try{ch.tail.disconnect();}catch(e){}
    if(made.length)ch.tail.connect(made[0]);p.connect(ch.o);ch.pts=made;
  }
  // Multiband 5 band (LR4 + allpass supaya jumlahnya rata), sebelum crossover.
  var XF=[70,220,900,4500],MR=[2.2,2.0,0.6,1.2,0],MT=[-16,-16,-20,-22,-30],MA=[25,20,15,8,4],ML=[120,100,90,70,60],MP=[3,2.5,0,2,0];
  function bq(ctx,type,hz,from){var f=ctx.createBiquadFilter();f.type=type;f.frequency.value=hz;f.Q.value=type==='allpass'?0.7071:-3.0103;from.connect(f);return f;}
  function mbBuild(ctx){var inp=ctx.createGain(),out=ctx.createGain(),rest=inp,c=[],g=[];
    for(var i=0;i<5;i++){var b=rest;if(i<4){b=bq(ctx,'lowpass',XF[i],bq(ctx,'lowpass',XF[i],rest));rest=bq(ctx,'highpass',XF[i],bq(ctx,'highpass',XF[i],rest));
        for(var j=i+1;j<4;j++)b=bq(ctx,'allpass',XF[j],b);}
      var k=ctx.createDynamicsCompressor(),m=ctx.createGain();b.connect(k);k.connect(m);m.connect(out);c.push(k);g.push(m);}
    return{in:inp,out:out,c:c,g:g};}
  function mbParams(on,dyn){
    on=on&&dyn>0;
    if(on&&!A.mb)A.mb=mbBuild(A.ctx);
    if(on!==!!A.mbOn){A.mbOn=on;A.tHi.disconnect();if(A.mb)A.mb.out.disconnect();
      if(on){A.tHi.connect(A.mb.in);A.mb.out.connect(A.split);}else A.tHi.connect(A.split);}
    if(on)A.mb.c.forEach(function(k,i){var r=1+MR[i]*dyn;k.threshold.value=MT[i];k.ratio.value=r;k.knee.value=i?6:8;k.attack.value=MA[i]/1000;k.release.value=ML[i]/1000;
      // buang makeup otomatis Chrome, lalu pakai makeup RTA
      A.mb.g[i].gain.value=dbToG(MP[i]*dyn+0.6*MT[i]*(1-1/r));});
  }
  function setF(f,type,hz,db,q){var t=A.ctx.currentTime;if(f.type!==type)f.type=type;f.frequency.setTargetAtTime(hz,t,0.02);f.gain.setTargetAtTime(db,t,0.02);
    f.Q.setTargetAtTime(type==='highpass'||type==='lowpass'?20*Math.log10(q):q,t,0.02);}
  function rtaParams(){
    var r=S.rtaOn?S.rta:{},e=r.e||[7,4.5,-3.5,4,2.5,2,25],on=!!r.enh;
    [['L',A.eqL],['H',A.eqH]].forEach(function(x){
      var d=r[x[0]]||{},b=d.b||[],p=d.p||[],n=x[1].n,i,low=x[0]==='L';
      [['lowshelf',60],['peaking',120],['peaking',700],['peaking',3500],['highshelf',6000]].forEach(function(z,i){var v=b[i]||0;setF(n[i],z[0],z[1],v<=-99.5?-60:v*0.12,0.8);});
      setPts(x[1],S.rtaOn?p:[]);
      setF(n[10],low?'lowshelf':'highshelf',250,(low?r.sub:r.voc)||0,0.7);
      [[42,0.9],[85,1.3],[280,1.1],[1000,1.5],[3200,1]].forEach(function(z,i){setF(n[5+i],'peaking',z[0],on?e[i]:0,z[1]);});
      setF(n[11],'highshelf',9000,on?e[5]:0,0.7);
      if(on&&e[6]>=8)setF(n[12],'highpass',e[6],0,0.707);else setF(n[12],'peaking',25,0,1);
      // balance: + meredam High, - meredam Low
      var bal=r.bal||0,cut=low?Math.max(0,-bal):Math.max(0,bal);
      x[1].o.gain.setTargetAtTime(dbToG((r.pre||0)-cut*0.6),A.ctx.currentTime,0.02);
    });
    mbParams(on,r.dyn===undefined?0.7:r.dyn);
  }
  function an(ctx,src){var a=ctx.createAnalyser();a.fftSize=8192;a.smoothingTimeConstant=0.6;src.connect(a);return a;}
  window.jzRta=function(){
    if(!A.ctx||A.ctx.state!=='running')return null;
    var vs=document.getElementsByTagName('video'),i,play=false;
    for(i=0;i<vs.length;i++)if(vs[i].__jcSrc&&!vs[i].paused)play=true;
    if(!play)return null;
    return A.rta.map(function(a){var b=new Float32Array(a.frequencyBinCount),o=[],hz=A.ctx.sampleRate/a.fftSize,k,j;a.getFloatFrequencyData(b);
      for(k=0;k<96;k++){var lo=Math.floor(20*Math.pow(1000,k/96)/hz),hi=Math.max(lo+1,Math.ceil(20*Math.pow(1000,(k+1)/96)/hz)),m=-120;
        for(j=lo;j<hi&&j<b.length;j++)if(b[j]>m)m=b[j];o.push(Math.round(m));}return o;});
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
    // Dua tahap Butterworth 8 (sebelum & sesudah limiter) = Linkwitz-Riley 96 dB/oktaf.
    A.lp = bw8(ctx, 'lowpass'); A.hp = bw8(ctx, 'highpass');
    A.lpOut = bw8(ctx, 'lowpass'); A.hpOut = bw8(ctx, 'highpass');
    // Reverb dipasang SEBELUM crossover: ekor gema ikut dipisah, jadi tidak bocor antar kanal.
    A.dry = ctx.createGain(); A.wet = ctx.createGain(); A.wet.gain.value = 0;
    var bus = ctx.createGain();
    A.bus = bus; mono.connect(A.dry); A.dry.connect(bus);
    // Tone (Bass/Treble): rak shelf SESUDAH reverb, SEBELUM crossover. Crossover mengambil sinyal dari A.split.
    A.tLo = ctx.createBiquadFilter(); A.tLo.type = 'lowshelf';
    A.tHi = ctx.createBiquadFilter(); A.tHi.type = 'highshelf';
    A.tLo.frequency.value = S.tnBassF; A.tHi.frequency.value = S.tnTrebleF;
    A.tLo.gain.value = S.tnOn ? S.tnBass : 0; A.tHi.gain.value = S.tnOn ? S.tnTreble : 0;
    A.split = ctx.createGain();
    bus.connect(A.tLo); A.tLo.connect(A.tHi); A.tHi.connect(A.split);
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
    A.lp[3].connect(A.lowG); A.hp[3].connect(A.highG);
    A.eqL = eqChain(ctx, A.lowG); A.eqH = eqChain(ctx, A.highG);
    A.lowC = limiter(ctx); A.highC = limiter(ctx);
    A.lowT = ctx.createGain(); A.highT = ctx.createGain();
    A.lpOut[3].connect(A.lowT); A.hpOut[3].connect(A.highT);
    A.lowX = ctx.createGain(); A.highX = ctx.createGain(); // kebocoran ke kanal seberang
    A.lowX.gain.value = A.highX.gain.value = S.leak / 100;
    A.rta = [an(ctx, mono), an(ctx, A.lowT), an(ctx, A.highT)];
    A.merger = ctx.createChannelMerger(2);
    A.merger.connect(ctx.destination);
    wire(); params(); reverbOut(); buildReverb();
    return ctx;
  }

  function wireBand(G, C, out, last, idxs, X) {
    G.disconnect(); C.disconnect(); last.disconnect(); X.disconnect();
    // Mode tajam: FIR sudah memisahkan, filter tambahan tidak dipakai (dulu membuat lubang di titik crossover saat L+R dijumlah).
    var to = S.sharp ? last : out[0];
    if (S.limiter) { G.connect(C); C.connect(to); }
    else G.connect(to);
    for (var i = 0; i < idxs.length; i++) last.connect(A.merger, 0, idxs[i]);
    if (idxs.length < 2) { last.connect(X); X.connect(A.merger, 0, 1 - idxs[0]); } // Mono sudah ke dua kanal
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
    var key = S.chMode + '|' + S.limiter + '|' + S.sharp;
    if (A.wired === key) return; // jangan bongkar sambungan saat slider digeser (bunyi klik)
    A.wired = key;
    var lo = S.chMode === 2 ? [0, 1] : [S.chMode === 1 ? 0 : 1];
    var hi = S.chMode === 2 ? [0, 1] : [S.chMode === 1 ? 1 : 0];
    wireBand(A.eqL.o, A.lowC, A.lpOut, A.lowT, lo, A.lowX);
    wireBand(A.eqH.o, A.highC, A.hpOut, A.highT, hi, A.highX);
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
    rtaParams();
    A.tLo.frequency.setTargetAtTime(S.tnBassF, t, 0.02); A.tHi.frequency.setTargetAtTime(S.tnTrebleF, t, 0.02);
    A.tLo.gain.setTargetAtTime(S.tnOn ? S.tnBass : 0, t, 0.02); A.tHi.gain.setTargetAtTime(S.tnOn ? S.tnTreble : 0, t, 0.02);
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
    try { rvWatch(); } catch (e) {}
    if (A.ctx && (S.enabled || S.rvOn) && A.ctx.state !== 'running') A.ctx.resume().catch(function () {});
  }, 1000);

  
window.jzEq=function(str){try{var was=S.enabled+'|'+S.rvOn,wasRv=S.rvOn;load(JSON.parse(str));
try{localStorage.setItem('jzEq',JSON.stringify(S))}catch(e){}
if(A.ctx){wire();params();if(was!==S.enabled+'|'+S.rvOn){reverbOut();routeAll()}
clearTimeout(A.irTimer);A.irTimer=setTimeout(function(){buildReverb(!wasRv&&S.rvOn)},150)}tryHook()}catch(e){}};
})();
