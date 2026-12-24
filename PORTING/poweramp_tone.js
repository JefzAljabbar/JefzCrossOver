// Tone Bass/Treble gaya Poweramp Equalizer build-1028 (implementasi sendiri, Web Audio).
// dB(f) = gainBass * |LP(f)| + gainTreble * |HP(f)|, LP/HP = biquad RBJ orde 2.
var PA_TONE = { bassF: 90, bassQ: 0.8, trebF: 10000, trebQ: 0.6, bassDb: 22.5, trebBoostDb: 15, trebCutDb: 9.75 };
// p = {b:-1..1, t:-1..1, bf, bq, tf, tq}
function paGains(p) { return { b: p.b * PA_TONE.bassDb, t: p.t * (p.t < 0 ? PA_TONE.trebCutDb : PA_TONE.trebBoostDb) }; }
function paMag(hp, f0, q, f, fs) {
  var w0 = 2 * Math.PI * Math.min(f0, fs * 0.49) / fs, c = Math.cos(w0), al = Math.sin(w0) / (2 * q);
  var b1 = hp ? -(1 + c) : 1 - c, b0 = Math.abs(b1) / 2, a0 = 1 + al, a1 = -2 * c, a2 = 1 - al;
  var w = 2 * Math.PI * f / fs, c1 = Math.cos(w), s1 = Math.sin(w), c2 = Math.cos(2 * w), s2 = Math.sin(2 * w);
  var nr = b0 + b1 * c1 + b0 * c2, ni = b1 * s1 + b0 * s2, dr = a0 + a1 * c1 + a2 * c2, di = a1 * s1 + a2 * s2;
  return Math.sqrt((nr * nr + ni * ni) / (dr * dr + di * di));
}
function paToneDb(p, f, fs) { var g = paGains(p); return g.b * paMag(false, p.bf, p.bq, f, fs) + g.t * paMag(true, p.tf, p.tq, f, fs); }
function paFft(re, im, inv) {
  var n = re.length, i, j = 0, k, m, t;
  for (i = 1; i < n; i++) {
    for (m = n >> 1; j & m; m >>= 1) j ^= m; j |= m;
    if (i < j) { t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
  }
  for (m = 2; m <= n; m <<= 1) {
    var a = (inv ? 2 : -2) * Math.PI / m;
    for (k = 0; k < m / 2; k++) {
      var wr = Math.cos(a * k), wi = Math.sin(a * k);
      for (i = k; i < n; i += m) {
        j = i + m / 2;
        var xr = re[j] * wr - im[j] * wi, xi = re[j] * wi + im[j] * wr;
        re[j] = re[i] - xr; im[j] = im[i] - xi; re[i] += xr; im[i] += xi;
      }
    }
  }
  if (inv) for (i = 0; i < n; i++) { re[i] /= n; im[i] /= n; }
}
// Impulse response fase-minimum (tanpa tunda tambahan) yang magnitudonya = kurva di atas.
function paToneIR(p, fs) {
  var N = 32768, L = 8192, re = new Float64Array(N), im = new Float64Array(N), k;
  for (k = 0; k <= N / 2; k++) { re[k] = paToneDb(p, k * fs / N, fs) * Math.LN10 / 20; if (k && k < N / 2) re[N - k] = re[k]; }
  paFft(re, im, true);
  for (k = 1; k < N; k++) { if (k < N / 2) re[k] *= 2; else if (k > N / 2) re[k] = 0; im[k] = 0; }
  im[0] = 0; paFft(re, im, false);
  for (k = 0; k < N; k++) { var e = Math.exp(re[k]), ph = im[k]; re[k] = e * Math.cos(ph); im[k] = e * Math.sin(ph); }
  paFft(re, im, true);
  var h = new Float32Array(L), F = L / 4;
  for (k = 0; k < L; k++) h[k] = re[k] * (k < L - F ? 1 : 0.5 + 0.5 * Math.cos(Math.PI * (k - (L - F)) / F));
  return h;
}
