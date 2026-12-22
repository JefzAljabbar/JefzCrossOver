package com.jefz.yt;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.InputType;
import android.view.GestureDetector;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;

import java.util.Locale;

/**
 * Knob putar (gaya RoundKnob Poweramp): sapuan 300° dengan celah di bawah.
 * Putar dengan jari · ketuk 2x = reset ke bawaan · tekan lama = ketik nilai · D-pad = geser per step.
 * Mode bipolar (gain): busur aktif mulai dari tengah (0). Unipolar (frekuensi): dari kiri.
 */
final class ToneKnob extends View {
    interface L { void on(float v, boolean user); }

    private float min = -15, max = 15, def = 0, step = 0.5f, value = 0;
    private boolean bipolar = true;
    private L l;
    private String title = "";

    private static final float START = 120f, SWEEP = 300f;   // canvas: 0° = jam 3, searah jarum jam
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), active = new Paint(Paint.ANTI_ALIAS_FLAG),
            body = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG), ind = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();
    private float cx, cy, r, lastRel, acc;
    private boolean drag;
    private final GestureDetector gd;

    ToneKnob(Context c) {
        super(c);
        track.setStyle(Paint.Style.STROKE); track.setStrokeCap(Paint.Cap.ROUND); track.setColor(0x33FFFFFF);
        active.setStyle(Paint.Style.STROKE); active.setStrokeCap(Paint.Cap.ROUND);
        rim.setStyle(Paint.Style.STROKE); rim.setColor(0x66000000);
        ind.setStyle(Paint.Style.STROKE); ind.setStrokeCap(Paint.Cap.ROUND); ind.setColor(0xFFFFFFFF);
        setFocusable(true);
        gd = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onDoubleTap(MotionEvent e) { drag = false; askReset(); return true; }
            @Override public void onLongPress(MotionEvent e) { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); dialog(); }
        });
    }

    void configure(float min, float max, float def, float step, boolean bipolar, String title) {
        this.min = min; this.max = max; this.def = def; this.step = step; this.bipolar = bipolar; this.title = title;
        value = snap(value);
        setContentDescription(title);
        invalidate();
    }
    void listen(L x) { l = x; }
    float get() { return value; }
    /** Dari kode (tanpa callback). */
    void set(float v) { value = snap(v); invalidate(); }

    private float snap(float v) {
        float s = step > 0 ? Math.round((v - min) / step) * step + min : v;
        return Math.max(min, Math.min(max, s));
    }
    private float frac(float v) { return max > min ? Math.max(0f, Math.min(1f, (v - min) / (max - min))) : 0f; }
    private void fromUser(float v) {
        float s = snap(v);
        if (s != value) { value = s; invalidate(); if (l != null) l.on(s, true); }
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        cx = w / 2f; cy = h / 2f; r = Math.min(w, h) / 2f - 2 * getResources().getDisplayMetrics().density;
        float aw = r * 0.11f;
        track.setStrokeWidth(aw); active.setStrokeWidth(aw); ind.setStrokeWidth(r * 0.07f); rim.setStrokeWidth(Math.max(1f, r * 0.02f));
        float ra = r - aw / 2f;
        arc.set(cx - ra, cy - ra, cx + ra, cy + ra);
        body.setShader(new RadialGradient(cx - r * 0.2f, cy - r * 0.25f, r, new int[]{0xFF4F4F4F, 0xFF1C1C1C}, null, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas c) {
        c.drawArc(arc, START, SWEEP, false, track);
        active.setColor(isEnabled() ? Ambient.accent() : 0xFF666666);
        float f = frac(value);
        if (bipolar) {
            float z = frac(Math.max(min, Math.min(max, 0f)));
            float sw = SWEEP * Math.abs(f - z);
            if (sw > 0.5f) c.drawArc(arc, START + SWEEP * Math.min(z, f), sw, false, active);
        } else if (f > 0f) c.drawArc(arc, START, SWEEP * f, false, active);
        float br = r * 0.72f;
        c.drawCircle(cx, cy, br, body);
        c.drawCircle(cx, cy, br, rim);
        double a = Math.toRadians(START + SWEEP * f);
        c.drawLine(cx + (float) (br * 0.45f * Math.cos(a)), cy + (float) (br * 0.45f * Math.sin(a)),
                cx + (float) (br * 0.88f * Math.cos(a)), cy + (float) (br * 0.88f * Math.sin(a)), ind);
    }

    /** Sudut sentuhan terhadap awal sapuan, 0..360. */
    private float rel(float x, float y) {
        float deg = (float) Math.toDegrees(Math.atan2(y - cy, x - cx));
        return ((deg - START) % 360f + 360f) % 360f;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        gd.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                lastRel = rel(e.getX(), e.getY()); acc = frac(value); drag = true;
                break;
            case MotionEvent.ACTION_MOVE:
                if (drag) {
                    float rr = rel(e.getX(), e.getY()), dd = rr - lastRel;
                    if (dd > 180f) dd -= 360f;
                    if (dd < -180f) dd += 360f;
                    lastRel = rr;
                    acc = Math.max(0f, Math.min(1f, acc + dd / SWEEP));
                    fromUser(min + acc * (max - min));
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                drag = false;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                break;
        }
        return true;
    }

    @Override public boolean onKeyDown(int k, KeyEvent ev) {
        float s = step > 0 ? step : (max - min) / 100f;
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT || k == KeyEvent.KEYCODE_DPAD_UP) { fromUser(value + s); return true; }
        if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_DOWN) { fromUser(value - s); return true; }
        return super.onKeyDown(k, ev);
    }

    private void askReset() {
        Motion.from(new AlertDialog.Builder(getContext()).setMessage("Reset " + title + " ke bawaan?")
                .setPositiveButton("Reset", (d, w) -> fromUser(def))
                .setNegativeButton("Batal", null).show().getWindow().getDecorView(), this);
    }

    private void dialog() {
        final EditText et = new EditText(getContext());
        int t = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL;
        if (min < 0) t |= InputType.TYPE_NUMBER_FLAG_SIGNED;
        et.setInputType(t);
        et.setText(String.format(Locale.US, step < 1 ? "%.1f" : "%.0f", value));
        et.setSelection(et.getText().length());
        new AlertDialog.Builder(getContext()).setTitle(title).setView(et)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    try { fromUser(Float.parseFloat(et.getText().toString().trim().replace(',', '.'))); } catch (Exception ignored) { }
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    @Override protected void onMeasure(int w, int h) {
        int d = Math.round(96 * getResources().getDisplayMetrics().density);
        int sw = resolveSize(d, w), sh = resolveSize(d, h), s = Math.min(sw, sh);
        setMeasuredDimension(s, s);
    }
}
