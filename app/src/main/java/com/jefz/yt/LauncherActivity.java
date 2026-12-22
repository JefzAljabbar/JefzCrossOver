package com.jefz.yt;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.*;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;

import com.jefz.locker.LockerManager;

/** Pintu masuk: kalau crash terakhir tersimpan, tampilkan log-nya (bisa disalin). */
public class LauncherActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        final File f = new File(getFilesDir(), "crash.txt");
        if (!f.exists()) {
            LockerManager.guard(this, () -> { startActivity(new Intent(this, MainActivity.class)); finish(); });
            return;
        }
        String txt;
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[4096]; int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            txt = o.toString("UTF-8");
        } catch (Exception e) { txt = String.valueOf(e); }
        final String log = txt;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setPadding(24, 24, 24, 24);
        TextView h = new TextView(this);
        h.setText("JefzYT stopped because of an error. Copy this log and send it to the developer:");
        h.setTextSize(16);
        root.addView(h);
        ScrollView sv = new ScrollView(this);
        TextView t = new TextView(this);
        t.setText(log); t.setTextSize(10); t.setTextIsSelectable(true);
        sv.addView(t);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout row = new LinearLayout(this);
        Button copy = new Button(this); copy.setText("Copy");
        Button go = new Button(this); go.setText("Try again");
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(go, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(row);
        copy.setOnClickListener(v -> {
            ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("log", log));
            Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
        });
        go.setOnClickListener(v -> {
            f.delete();
            LockerManager.guard(this, () -> { startActivity(new Intent(this, MainActivity.class)); finish(); });
        });
        setContentView(root);
        Fonts.watch(root);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (LockerManager.isUnlockResult(requestCode, resultCode)) {
            startActivity(new Intent(this, MainActivity.class));
            finish();
        }
    }
}
