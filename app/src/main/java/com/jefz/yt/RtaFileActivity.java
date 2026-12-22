package com.jefz.yt;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;
import java.io.*;

/** Pemilih file untuk import/export preset RTA. */
public class RtaFileActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (b != null) return;
        boolean imp = "import".equals(getIntent().getStringExtra("mode"));
        Intent i = new Intent(imp ? Intent.ACTION_OPEN_DOCUMENT : Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(imp ? "*/*" : "application/json");
        if (!imp) i.putExtra(Intent.EXTRA_TITLE, "rta-presets.json");
        startActivityForResult(i, imp ? 1 : 2);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (res == RESULT_OK && data != null) try {
            if (req == 1) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try (InputStream in = getContentResolver().openInputStream(data.getData())) {
                    byte[] buf = new byte[8192];
                    for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                }
                Toast.makeText(this, RtaPresets.add(this, out.toString("UTF-8")) + " preset masuk", Toast.LENGTH_LONG).show();
            } else {
                try (OutputStream out = getContentResolver().openOutputStream(data.getData(), "wt")) {
                    String s = new org.json.JSONObject().put("app", "JefzRTAStereo").put("presets", RtaPresets.list(this)).toString(2);
                    out.write(s.getBytes("UTF-8"));
                }
                Toast.makeText(this, "Preset diexport", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) { Toast.makeText(this, "Gagal: " + e.getMessage(), Toast.LENGTH_LONG).show(); }
        finish();
    }
}
