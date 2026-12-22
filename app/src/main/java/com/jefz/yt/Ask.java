package com.jefz.yt;

import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.Window;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Popup konfirmasi/isian bergaya tema aplikasi. */
final class Ask {
    private Ask() { }
    interface Text { void got(String s); }

    static void confirm(Context c, String msg, String ok, Runnable run) { show(c, msg, null, ok, s -> run.run()); }
    static void input(Context c, String msg, String def, Text got) { show(c, msg, def, "Simpan", got); }

    private static void show(Context c, String msg, String def, String ok, Text got) {
        float d = c.getResources().getDisplayMetrics().density;
        int p = Math.round(20 * d);
        Dialog dg = new Dialog(c);
        dg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(p, p, p, p / 2);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(JTheme.bg() | 0xFF000000);
        bg.setCornerRadius(22 * d);
        bg.setStroke(Math.round(d), (Ambient.accent() & 0x00FFFFFF) | 0x80000000);
        box.setBackground(bg);
        TextView t = new TextView(c);
        t.setText(msg); t.setTextSize(16); t.setTextColor(JTheme.text());
        Fonts.bold(t);
        box.addView(t);
        final EditText in = def == null ? null : new EditText(c);
        if (in != null) {
            in.setText(def); in.setSingleLine(true); in.setTextColor(JTheme.text()); in.setSelectAllOnFocus(true);
            box.addView(in);
        }
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.END);
        for (String label : new String[]{"Batal", ok}) {
            TextView b = new TextView(c);
            b.setText(label); b.setTextSize(15);
            b.setTextColor(label.equals("Batal") ? JTheme.sub() : Ambient.accent());
            Fonts.bold(b);
            b.setPadding(p, p / 2 + p / 4, p / 2, p / 2);
            b.setOnClickListener(v -> {
                dg.dismiss();
                if (!label.equals("Batal")) got.got(in == null ? "" : in.getText().toString().trim());
            });
            row.addView(b);
        }
        box.addView(row);
        dg.setContentView(box);
        Window w = dg.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0));
        dg.show();
        w.setLayout(Math.round(c.getResources().getDisplayMetrics().widthPixels * 0.86f), -2);
    }
}
