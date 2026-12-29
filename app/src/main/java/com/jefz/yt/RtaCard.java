package com.jefz.yt;

import android.content.Context;
import android.content.Intent;
import android.view.Gravity;
import android.widget.*;
import com.rta.stereo.Rta;
import com.rta.stereo.RtaActivity;

/** Kartu ringkas RTA: visual kecil, Mixer, Preset, Perbesar. */
final class RtaCard extends LinearLayout {
    private final Context cx;
    private final float d;
    private final Runnable all;
    private int seen = Presets.rev;
    RtaCard(Context c, Runnable refreshAll) {
        super(c);
        all = refreshAll;
        cx = c;
        d = c.getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
        Rta.init(c);
        reload();
    }

    private TextView text(String s, boolean accent, Runnable go) {
        TextView t = new TextView(cx);
        t.setText(s); t.setTextSize(14);
        t.setTextColor(accent ? Ambient.accent() : JTheme.text());
        t.setPadding(0, Math.round(9 * d), 0, Math.round(9 * d));
        if (go != null) { Fonts.bold(t); t.setGravity(Gravity.CENTER); t.setOnClickListener(v -> go.run()); }
        return t;
    }

    void reload() {
        removeAllViews();
        boolean mini = !Eq.hidden(cx, "mini");
        LinearLayout open = new LinearLayout(cx);
        open.addView(text(mini ? "Tutup RTA mini" : "Buka RTA mini", true, () -> { Eq.setHidden(cx, "mini", mini); reload(); }),
                new LayoutParams(0, -2, 1f));
        open.addView(text("RTA penuh", true, () -> cx.startActivity(new Intent(cx, RtaActivity.class))), new LayoutParams(0, -2, 1f));
        open.addView(text("Mixer Penuh", true, () -> cx.startActivity(new Intent(cx, MixerActivity.class))), new LayoutParams(0, -2, 1f));
        open.setTag("nav");
        addView(open);
        if (mini && cx instanceof android.app.Activity) {
            RtaFeed.theme();
            addView(Rta.miniView((android.app.Activity) cx), new LayoutParams(-1, Math.round(210 * d)));
        }
        boolean on = Rta.on(cx) && Rta.master(cx);
        addView(text(on ? "RTA ON" : "RTA OFF", on, () -> { if (!on) Rta.masterOn(cx); Rta.power(cx, !on); Eq.sync(cx); reload(); all.run(); }));
        String[] names = {"Vocal", "SubBass", "PreAmp", "Gain", "Balance"};
        int[] min = {-24, -24, -60, -60, -24}, max = {24, 24, 20, 20, 24};
        for (int i = 0; i < names.length; i++) {
            final int k = i;
            TextView label = text("", false, null);
            label.setText(names[k] + ": " + Math.round(Rta.mix(k) * 10) / 10f + " dB");
            addView(label);
            GlossBar s = new GlossBar(cx);
            s.setMax((max[k] - min[k]) * 2);
            s.reset = -min[k] * 2;
            s.setProgress(Math.round((Rta.mix(k) - min[k]) * 2));
            s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar b, int p, boolean user) {
                    if (!user) return;
                    float v = min[k] + p / 2f;
                    Rta.setMix(k, v);
                    label.setText(names[k] + ": " + v + " dB");
                }
                public void onStartTrackingTouch(SeekBar b) { }
                public void onStopTrackingTouch(SeekBar b) { Rta.save(); }
            });
            addView(s, new LayoutParams(-1, -2));
        }
        boolean hid = Eq.hidden(cx, "preset");
        addView(text(hid ? "Preset  \u25B8" : "Preset  \u25BE", true, () -> { Eq.setHidden(cx, "preset", !hid); reload(); }));
        if (hid) return;
        LinearLayout bar = new LinearLayout(cx);
        bar.addView(text("Simpan", true, () -> Ask.input(cx, "Nama preset", "Preset " + (Presets.list(cx).length() + 1),
                name -> { Presets.add(cx, name); reload(); })), new LayoutParams(0, -2, 1f));
        bar.addView(text("Import", true, () -> file("import")), new LayoutParams(0, -2, 1f));
        bar.addView(text("Export", true, () -> file("export")), new LayoutParams(0, -2, 1f));
        addView(bar);
        org.json.JSONArray full = Presets.list(cx);
        for (int i = 0; i < full.length(); i++) {
            final int n = i;
            org.json.JSONObject o = full.optJSONObject(i);
            String name = o.optString("name", "Preset");
            item(name + "  (lengkap)", false, "Muat '" + name + "'?", () -> { Presets.apply(cx, o); all.run(); },
                    "Hapus '" + name + "'?", () -> { Presets.remove(cx, n); reload(); });
        }
        String[] rta = Rta.presets();
        for (int i = 0; i < rta.length; i++) {
            final int n = i;
            item(rta[i] + "  (RTA)", rta[i].equals(Rta.active()), "Muat '" + rta[i] + "'?", () -> { Rta.apply(n); reload(); },
                    "Hapus '" + rta[i] + "'?", () -> { Rta.delete(n); reload(); });
        }
        if (full.length() + rta.length == 0) addView(text("Belum ada preset.", false, null));
    }

    private void item(String name, boolean active, String askLoad, Runnable load, String askDel, Runnable del) {
        LinearLayout r = new LinearLayout(cx);
        TextView t = text(name, active, () -> Ask.confirm(cx, askLoad, "Muat", load));
        t.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(t, new LayoutParams(0, -2, 1f));
        TextView x = text("Hapus", true, () -> Ask.confirm(cx, askDel, "Hapus", del));
        x.setPadding(Math.round(14 * d), x.getPaddingTop(), 0, x.getPaddingBottom());
        r.addView(x);
        addView(r);
    }

    private void file(String mode) { cx.startActivity(new Intent(cx, PresetFileActivity.class).putExtra("mode", mode)); }

    /** Muat ulang panel bila preset berubah lewat import file. */
    @Override public void onWindowFocusChanged(boolean f) {
        super.onWindowFocusChanged(f);
        if (f && seen != Presets.rev) { seen = Presets.rev; post(all); }
    }
}
