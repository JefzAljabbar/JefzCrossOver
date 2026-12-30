import io, json, os, struct, pathlib, re, subprocess, sys, tarfile, tempfile

# "com.jefz.win" sama panjang dengan "com.winlator", jadi aman untuk file biner
OLD, NEW = b"/com.winlator/", b"/com.jefz.win/"
main = pathlib.Path("app/src/main")
# Isi arsip sistem yang tidak dipakai MT4/MT5
TRIM = True
DROP = re.compile(
    r"(^|/)(share/(doc|man|info|gtk-doc|locale|i18n|wine/(mono|gecko))|include|gstreamer-1\.0)(/|$)"
    r"|\.(a|la)$"
    # konversi karakter yang tidak dipakai
    r"|lib/gconv/(?!(UTF-|UNICODE|ISO8859-1\.|ISO8859-15\.|CP1252\.|CP437\.|CP850\.))[^/]*\.so$"
    # pustaka media (video/AAC)
    r"|usr/lib/lib(gst|fdk)[^/]*\.so[^/]*$"
    # DLL Wine khusus game dan video
    r"|opt/wine/lib/wine/[^/]+/(d3dx(9|10|11)_\d+|d3dcompiler_[34][0-6]|d3d12(core)?|xaudio2_\d+"
    r"|x3daudio1_\d+|xactengine\d_\d+|xapofx1_\d+|dm(band|compos|ime|loader|script|style|synth|usic)"
    r"|qasf|qcap|qdvd|qedit|wmvcore)\.(dll|dll\.so|so)$"
    # debugger Wine dan tema terang
    r"|opt/wine/lib/wine/[^/]+/(winedbg\.exe(\.so)?|light\.msstyles)$"
    # OpenGL virgl: tidak pernah dimuat menurut log
    r"|usr/lib/locale/(ru_RU|pt_BR)\.utf8/"
    r"|usr/lib/libGL\.so\.1\.7\.0$")
# Aset khusus game / GPU Adreno (HP ini Mali): diganti arsip kosong
STUB = re.compile(r"(^|/)(dxwrapper|ddrawrapper|soundfonts?)/|turnip|zink|adrenotools|wincomponents/(direct|ddraw|xaudio|wmdecoder)")
TOOLS = {".tzst": "zstd", ".zst": "zstd", ".txz": "xz", ".xz": "xz"}
dropped = 0
folders = {}
before_mb = sum(f.stat().st_size for f in main.rglob("*") if f.is_file()) / 1048576
hits = 0

def swap(data):
    global hits
    hits += data.count(OLD)
    return data.replace(OLD, NEW)

# Hanya DLL Wine yang tercatat dipakai MT4/MT5 (+ dependensi dan cadangan) yang disimpan
PE_DIR = re.compile(r"opt/wine/lib/wine/(?:i386|x86_64)-windows/([^/]+)$")
SEED = {n + ".dll" for n in """actxprxy advapi32 apisetschema bcrypt combase comctl32 comdlg32 coml2 compstui
crypt32 cryptbase dbghelp dnsapi dwmapi gdi32 gdiplus imagehlp imm32 iphlpapi jsproxy kerberos kernel32
kernelbase mmdevapi mpr msacm32 msv1_0 msvcrt netapi32 netutils nsi ntdll ole32 oleaut32 oledlg propsys
rpcrt4 rsaenh schannel sechost secur32 setupapi shcore shell32 shlwapi ucrtbase urlmon user32 userenv
uxtheme version win32u windowscodecs winhttp wininet winmm wintrust wow64 wow64cpu wow64win ws2_32
wsock32""".split()} | set("""explorer.exe services.exe start.exe wineboot.exe winedevice.exe
winemenubuilder.exe ntoskrnl.exe hidclass.sys hidparse.sys mountmgr.sys nsiproxy.sys winebus.sys
winehid.sys winealsa.drv winex11.drv winspool.drv""".split())
# cadangan: installer, runtime C++ untuk DLL EA, dialog, jaringan, suara
KEEP = re.compile(r"(api-ms-|ext-ms-|msvc|vcruntime|vcomp|concrt|atl|stdole|(msi|msiexec|cabinet|cmd|conhost|"
    r"reg|regedit|regsvr32|rundll32|rpcss|svchost|plugplay|winecfg|taskmgr|taskkill|wineconsole|psapi|msimg32|"
    r"oleacc|olepro32|riched20|riched32|msftedit|usp10|msctf|cryptnet|cryptui|cryptsp|cryptdlg|bcryptprimitives|"
    r"ncrypt|webio|wldap32|websocket|dhcpcsvc|cfgmgr32|devobj|hid|powrprof|wtsapi32|uiautomationcore|dwrite|"
    r"shdocvw|shfolder|hhctrl|apphelp|lz32|normaliz|profapi|sspicli|mlang|mswsock|dinput|dinput8|xinput1_3|"
    r"xinput9_1_0|mshtml|ieframe|jscript|vbscript|msxml3|msxml6|msimtf|ieproxy|wavemap|midimap|msadp32|imaadp32|msg711|msgsm32|sxs)(\.|$))", re.I)
removed = []

def imports(d):
    try:
        pe = struct.unpack_from("<I", d, 0x3c)[0]
        nsec = struct.unpack_from("<H", d, pe + 6)[0]
        optsz = struct.unpack_from("<H", d, pe + 20)[0]
        opt = pe + 24
        dd = opt + (112 if struct.unpack_from("<H", d, opt)[0] == 0x20b else 96)
        secs = [struct.unpack_from("<IIII", d, opt + optsz + 40 * i + 8) for i in range(nsec)]
        def off(rva):
            for vs, va, rs, rp in secs:
                if va <= rva < va + max(vs, rs):
                    return rva - va + rp
        out = []
        for index, size, field in ((1, 20, 12), (13, 32, 4)):  # import & delay import
            rva = struct.unpack_from("<I", d, dd + 8 * index)[0]
            o = off(rva) if rva else None
            while o is not None:
                name = struct.unpack_from("<I", d, o + field)[0]
                if not name:
                    break
                n = off(name)
                out.append(d[n:d.index(b"\0", n)].decode().lower())
                o += size
        return out
    except Exception:
        return []

def wine_keep(tar):
    files = {}
    with tarfile.open(tar) as t:
        for m in t:
            x = PE_DIR.search(m.name)
            if x and m.isreg():
                files.setdefault(x.group(1).lower(), []).append(t.extractfile(m).read())
    todo = [n for n in files if n in SEED or KEEP.match(n)]
    keep = set()
    while todo:
        n = todo.pop()
        if n not in keep:
            keep.add(n)
            for d in files.get(n, []):
                todo += imports(d)
    if files:
        print("DLL Wine disimpan:", len(keep & set(files)), "dari", len(files))
    return keep

def unused(name, keep):
    x = PE_DIR.search(name)
    return bool(x) and x.group(1).lower() not in keep

def fix_tar(path, tool):
    global dropped
    before = (hits, dropped)
    with tempfile.TemporaryDirectory() as tmp:
        src, dst = f"{tmp}/in.tar", f"{tmp}/out.tar"
        if TRIM and STUB.search(path.relative_to(main).as_posix()):
            tarfile.open(dst, "w").close()
        else:
            with open(src, "wb") as f:
                subprocess.run([tool, "-dc", str(path)], stdout=f, check=True)
            keep = wine_keep(src) if TRIM else set()
            with tarfile.open(src) as i, tarfile.open(dst, "w", format=tarfile.GNU_FORMAT) as o:
                for m in i:
                    if TRIM and (DROP.search(m.name) or (m.islnk() and DROP.search(m.linkname)) or unused(m.name, keep)):
                        dropped += 1
                        removed.append(m.name.removeprefix("./"))
                        continue
                    parts = m.name.removeprefix("./").split("/")
                    if parts[:3] == ["opt", "wine", "lib"]:  # rinci sampai per file
                        keys = ["wine: " + "/".join(parts[4:n]) for n in (5, 6) if len(parts) >= n]
                    else:
                        keys = [path.name + ": " + "/".join(parts[:3])]
                    for key in keys:
                        folders[key] = folders.get(key, 0) + m.size
                    m.linkname = swap(m.linkname.encode()).decode()
                    m.pax_headers = {}
                    if m.isreg():
                        o.addfile(m, io.BytesIO(swap(i.extractfile(m).read())))
                    else:
                        o.addfile(m)
            if before == (hits, dropped):
                return  # tidak ada perubahan: biarkan arsip asli
        level = "-19" if tool == "zstd" else "-9"  # kompresi kuat agar APK kecil
        with open(path, "wb") as f:
            subprocess.run([tool, "-c", "-T0", level, dst], stdout=f, check=True)

for p in list(main.rglob("*")):
    if not p.is_file() or p.is_symlink():
        continue
    if TRIM and p.suffix in (".sf2", ".sf3"):
        p.write_bytes(b"")  # soundfont MIDI tidak dipakai
    elif p.suffix in TOOLS:
        print("arsip:", p)
        fix_tar(p, TOOLS[p.suffix])
    else:
        data = p.read_bytes()
        if OLD in data:
            p.write_bytes(swap(data))

if not hits:
    sys.exit("Path com.winlator tidak ditemukan, build dihentikan")
print("path diganti:", hits)

for p in main.rglob("*.java"):
    t = p.read_text()
    n = re.sub(r'"com\.winlator((?:\.\w+)*Provider)"', r'"com.jefz.win\1"', t)
    if n != t:
        p.write_text(n)

man = main / "AndroidManifest.xml"
t = man.read_text()
t = t.replace('android:authorities="com.winlator', 'android:authorities="com.jefz.win')
t = re.sub(r'android:(icon|roundIcon)="[^"]*"', r'android:\1="@drawable/jefzwin_icon"', t)
t = re.sub(r'(<application[^>]*?android:label=)"[^"]*"', r'\1"JefzWindows"', t)
man.write_text(t)

for p in main.glob("res/values*/strings.xml"):
    t = p.read_text()
    p.write_text(re.sub(r'(<string name="app_name"[^>]*>)[^<]*', r'\1JefzWindows', t))

icon = main / "res/drawable/jefzwin_icon.xml"
icon.parent.mkdir(parents=True, exist_ok=True)
icon.write_text('''<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="#000000" android:pathData="M0,0h108v108H0z"/>
    <path android:fillColor="#00000000" android:strokeColor="#D9C7F5" android:strokeWidth="4"
        android:strokeLineCap="round" android:strokeLineJoin="round"
        android:pathData="M32,24h44a3,3 0,0 1,3 3v22a3,3 0,0 1,-3 3H32a3,3 0,0 1,-3 -3V27a3,3 0,0 1,3 -3z M47,57h14 M39.5,70a20,20 0,0 1,29 0 M44,75a14,14 0,0 1,20 0 M48,79.5a8,8 0,0 1,12 0"/>
    <path android:fillColor="#D9C7F5" android:pathData="M51.5,84a2.5,2.5 0,1 0,5 0a2.5,2.5 0,1 0,-5 0z"/>
</vector>
''')

with open("app/build.gradle", "a") as f:
    f.write('''
android {
    defaultConfig {
        applicationId "com.jefz.win"
        versionCode Integer.parseInt(System.getenv("VER") ?: "1")
        versionName "0.1." + (System.getenv("VER") ?: "1")
        ndk {
            abiFilters.clear()
            abiFilters "arm64-v8a"
        }
        externalNativeBuild {
            cmake {
                abiFilters.clear()
                abiFilters "arm64-v8a"
            }
        }
    }
    signingConfigs {
        jefz {
            storeFile file("jefz.keystore")
            storePassword System.getenv("KS_PASS")
            keyAlias "jefz"
            keyPassword System.getenv("KS_PASS")
        }
    }
    buildTypes {
        release {
            signingConfig signingConfigs.jefz
            minifyEnabled false
            shrinkResources false
        }
    }
    lint { checkReleaseBuilds false }
    androidResources { noCompress "tzst", "txz" }
}
''')

# Tambah memori Gradle agar pengemasan aset tidak "Java heap space"
with open("gradle.properties", "a") as f:
    f.write("\norg.gradle.jvmargs=-Xmx4g\n")

# Android 8-11 crash (Check failed: m->IsNative) pada @CriticalNative:
# hapus anotasinya dan tambahkan JNIEnv/jclass di fungsi C yang sesuai
def mangle(s):
    return s.replace("_", "_1").replace(".", "_")

ANN = r"@(?:dalvik\.annotation\.optimization\.)?"
funcs = []
for j in main.rglob("*.java"):
    t = j.read_text()
    names = re.findall(ANN + r"CriticalNative\b[^;(]*?\b(\w+)\s*\(", t)
    if names:
        pkg = re.search(r"package\s+([\w.]+);", t).group(1)
        funcs += ["Java_%s_%s" % (mangle(pkg + "." + j.stem), mangle(x)) for x in names]
    new = re.sub(ANN + r"(?:CriticalNative|FastNative)\b[ \t]*", "", t)
    if new != t:
        j.write_text(new)
if not funcs:
    sys.exit("@CriticalNative tidak ditemukan")

sources = {c: c.read_text(errors="surrogateescape") for c in main.rglob("*")
           if c.suffix in (".c", ".cpp", ".cc", ".h")}
original = dict(sources)
for fn in funcs:
    total = 0
    for c, t in sources.items():
        t, k = re.subn(r"\b%s\s*\(\s*(?:void\s*)?\)" % fn, fn + "(JNIEnv *jenv_, jclass jcls_)", t)
        if not k:
            t, k = re.subn(r"\b%s\s*\(" % fn, fn + "(JNIEnv *jenv_, jclass jcls_, ", t)
        sources[c] = t
        total += k
    if not total:
        sys.exit("Fungsi C tidak ditemukan: " + fn)
for c, t in sources.items():
    if t != original[c]:
        c.write_text(t, errors="surrogateescape")
print("CriticalNative diperbaiki:", len(funcs))

# Simpan log crash ke Download/JefzWindows-log.txt setiap aplikasi dibuka
# === Program penjaga sesi tanpa jendela: Windows tetap hidup walau File Manager ditutup
pathlib.Path("jefzdesk.c").write_text(r"""#include <windows.h>
#include <stdio.h>
#include <stdlib.h>
#define CLIP "C:\\windows\\temp\\jefz_clip"
#define PASTE "C:\\windows\\temp\\jefz_paste.txt"

static void paste_in(HWND win) {
    FILE *f = fopen(PASTE, "rb");
    if (!f) return;
    fseek(f, 0, SEEK_END);
    long size = ftell(f);
    rewind(f);
    char *s = malloc(size + 1);
    s[fread(s, 1, size, f)] = 0;
    fclose(f);
    if (OpenClipboard(win)) {
        int n = MultiByteToWideChar(CP_UTF8, 0, s, -1, NULL, 0);
        HGLOBAL h = GlobalAlloc(GMEM_MOVEABLE, n * sizeof(WCHAR));
        MultiByteToWideChar(CP_UTF8, 0, s, -1, GlobalLock(h), n);
        GlobalUnlock(h);
        EmptyClipboard();
        SetClipboardData(CF_UNICODETEXT, h);
        CloseClipboard();
        DeleteFileA(PASTE);
    }
    free(s);
}

static void copy_out(void) {
    HANDLE h = GetClipboardData(CF_UNICODETEXT);
    WCHAR *w = h ? GlobalLock(h) : NULL;
    if (!w) return;
    int n = WideCharToMultiByte(CP_UTF8, 0, w, -1, NULL, 0, NULL, NULL);
    char *s = malloc(n);
    WideCharToMultiByte(CP_UTF8, 0, w, -1, s, n, NULL, NULL);
    FILE *f = fopen(CLIP ".tmp", "wb");
    if (f) {
        fwrite(s, 1, n - 1, f);
        fclose(f);
        MoveFileExA(CLIP ".tmp", CLIP ".txt", MOVEFILE_REPLACE_EXISTING);
    }
    free(s);
    GlobalUnlock(h);
}

int WINAPI WinMain(HINSTANCE a, HINSTANCE b, LPSTR c, int d) {
    HWND win = CreateWindowA("STATIC", "", 0, 0, 0, 0, 0, HWND_MESSAGE, 0, a, 0);
    DWORD seen = GetClipboardSequenceNumber();
    for (;;) {
        MSG msg;
        Sleep(250);
        while (PeekMessageA(&msg, NULL, 0, 0, PM_REMOVE)) DispatchMessageA(&msg);
        if (GetFileAttributesA(PASTE) != INVALID_FILE_ATTRIBUTES) {
            paste_in(win);
            seen = GetClipboardSequenceNumber();
        }
        else if (GetClipboardSequenceNumber() != seen && OpenClipboard(win)) {
            seen = GetClipboardSequenceNumber();
            copy_out();
            CloseClipboard();
        }
    }
}
""")
subprocess.run(["sudo", "apt-get", "update", "-qq"], check=True)
subprocess.run(["sudo", "apt-get", "install", "-y", "-qq", "gcc-mingw-w64-x86-64"], check=True)
subprocess.run(["x86_64-w64-mingw32-gcc", "-Os", "-s", "-mwindows", "jefzdesk.c",
                "-o", str(main / "assets/jefzdesk.exe")], check=True)
for p in main.glob("res/values*/strings.xml"):
    p.write_text(re.sub(r'(<string name="starting_up">)[^<]*', r"\1Welcome", p.read_text()))

# === Layar boot seperti laptop: wallpaper, Welcome, PIN, Opsi
boot = main / "java/com/winlator/BootActivity.java"
boot.write_text(r"""package com.winlator;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.view.Gravity;
import android.widget.*;
import com.winlator.container.Container;
import com.winlator.container.ContainerManager;
import com.winlator.core.WineThemeManager;
import com.winlator.xenvironment.RootFS;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;

public class BootActivity extends Activity {
    private final Handler handler = new Handler();
    private SharedPreferences prefs;
    private LinearLayout box;
    private boolean openOptions;
    private boolean inSession;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        inSession = !isTaskRoot();
        boolean wallpaper = inSession && getIntent().getBooleanExtra("wallpaper", false);
        if (inSession && !wallpaper && !getIntent().getBooleanExtra("options", false)) { finish(); return; }
        prefs = getSharedPreferences("jefz", MODE_PRIVATE);
        openOptions = getIntent().getBooleanExtra("options", false);
        if (wallpaper) startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 1);
        else showBoot();
    }

    private void showBoot() {
        handler.removeCallbacksAndMessages(null);
        if (inSession && !openOptions) { finish(); return; }  // kembali ke Windows
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(10, 40, 80));
        File wallpaper = WineThemeManager.getUserWallpaperFile(this);
        if (wallpaper.isFile()) {
            ImageView image = new ImageView(this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setImageBitmap(BitmapFactory.decodeFile(wallpaper.getPath()));
            root.addView(image);
        }
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        root.addView(box);
        Button options = new Button(this);
        options.setText("Settings");
        if (prefs.getString("pin", "").isEmpty()) options.setVisibility(android.view.View.GONE);
        root.addView(options, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END));
        setContentView(root);
        options.setOnClickListener(v -> {
            handler.removeCallbacksAndMessages(null);
            askPin(this::showOptions);
        });
        Runnable next = openOptions ? this::showOptions : this::welcome;
        openOptions = false;
        askPin(next);
    }

    private void askPin(Runnable next) {
        box.removeAllViews();
        String pin = prefs.getString("pin", "");
        if (pin.isEmpty()) { next.run(); return; }
        EditText input = passwordField();
        box.addView(input, new LinearLayout.LayoutParams(600, -2));
        Button ok = new Button(this);
        ok.setText("Masuk");
        box.addView(ok, new LinearLayout.LayoutParams(-2, -2));
        ok.setOnClickListener(v -> {
            if (hash(input.getText().toString()).equals(pin)) next.run();
            else input.setError("PIN salah");
        });
    }

    private void welcome() {
        box.removeAllViews();
        handler.post(this::boot);
    }

    private void boot() {
        ArrayList<Container> containers = RootFS.find(this).isValid()
                ? new ContainerManager(this).getContainers() : null;
        if (containers == null || containers.isEmpty()) {
            startActivity(new Intent(this, MainActivity.class));  // pemasangan pertama
        }
        else {
            Intent intent = new Intent(this, XServerDisplayActivity.class);
            intent.putExtra("container_id", containers.get(0).id);
            intent.putExtra("jefz_boot", true);
            intent.putExtra("jefz_desktop", true);
            startActivity(intent);
        }
        finish();
    }

    private void showOptions() {
        String[] autos = {"Tidak ada", "MT4", "MT5", "MT4 dan MT5"};
        String[] items = {
            "Auto-buka: " + autos[prefs.getInt("auto", 0)],
            "Restart otomatis MT: " + onOff("restart", false),
            "File Manager saat boot: " + onOff("filemanager", false),
            "Ganti wallpaper",
            "PIN/Password: " + (prefs.getString("pin", "").isEmpty() ? "tidak ada" : "aktif"),
            "Buka otomatis jika tertutup: " + onOff("revive", false),
            "Warna tabel: " + new String[]{"Abu", "Biru", "Hijau", "Merah", "Ungu", "Emas", "Gradasi otomatis"}[prefs.getInt("tableColor", 0)],
            "Lanjutan (log, Box64, pasang aplikasi)"
        };
        new AlertDialog.Builder(this).setTitle("Settings").setItems(items, (d, which) -> {
            if (which == 0) {
                prefs.edit().putInt("auto", (prefs.getInt("auto", 0) + 1) % 4).apply();
                showOptions();
            }
            else if (which == 1) { toggle("restart"); showOptions(); }
            else if (which == 2) { toggle("filemanager"); showOptions(); }
            else if (which == 3) startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 1);
            else if (which == 4) setPin();
            else if (which == 5) {
                toggle("revive");
                if (prefs.getBoolean("revive", false) && !android.provider.Settings.canDrawOverlays(this))
                    startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            android.net.Uri.parse("package:" + getPackageName())));
                else showOptions();
            }
            else if (which == 6) {
                prefs.edit().putInt("tableColor", (prefs.getInt("tableColor", 0) + 1) % 7).apply();
                showOptions();
            }
            else { startActivity(new Intent(this, MainActivity.class)); finish(); }
        }).setPositiveButton("Selesai", (d, w) -> showBoot()).setOnCancelListener(d -> showBoot()).show();
    }

    private void setPin() {
        EditText input = passwordField();
        new AlertDialog.Builder(this).setTitle("PIN baru (kosongkan untuk menghapus)").setView(input)
            .setPositiveButton("Simpan", (d, w) -> {
                String value = input.getText().toString();
                prefs.edit().putString("pin", value.isEmpty() ? "" : hash(value)).apply();
                showOptions();
            }).setOnCancelListener(d -> showOptions()).show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (resultCode == RESULT_OK && data != null && data.getData() != null) saveWallpaper(data);
        showBoot();
    }

    private void saveWallpaper(Intent data) {
        try (InputStream in = getContentResolver().openInputStream(data.getData())) {
            Bitmap bitmap = BitmapFactory.decodeStream(in);
            if (bitmap.getWidth() > 1920) bitmap = Bitmap.createScaledBitmap(bitmap, 1920,
                    bitmap.getHeight() * 1920 / bitmap.getWidth(), true);
            File file = WineThemeManager.getUserWallpaperFile(this);
            file.getParentFile().mkdirs();
            try (FileOutputStream out = new FileOutputStream(file)) {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            for (Container container : new ContainerManager(this).getContainers()) {
                String theme = container.getDesktopTheme().split(",")[0];
                container.setDesktopTheme(theme + ",IMAGE,#0a2850," + file.lastModified());
                container.saveData();
            }
        }
        catch (Exception e) {
            Toast.makeText(this, "Gambar gagal dibaca", Toast.LENGTH_LONG).show();
        }
    }

    private EditText passwordField() {
        EditText input = new EditText(this);
        input.setHint("PIN / Password");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return input;
    }

    private String onOff(String key, boolean def) {
        return prefs.getBoolean(key, def) ? "aktif" : "mati";
    }

    private void toggle(String key) {
        prefs.edit().putBoolean(key, !prefs.getBoolean(key, false)).apply();
    }

    static String hash(String value) {
        try {
            return java.util.Arrays.toString(MessageDigest.getInstance("SHA-256").digest(value.getBytes("UTF-8")));
        }
        catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
""")
man = main / "AndroidManifest.xml"
t = man.read_text()
filt = re.search(r"\s*<intent-filter>(?:(?!</intent-filter>).)*?android\.intent\.category\.LAUNCHER.*?</intent-filter>", t, re.S).group(0)
t = t.replace(filt, "", 1)
entry = ('<activity android:name="com.winlator.BootActivity" android:exported="true" '
    'android:theme="@android:style/Theme.DeviceDefault.NoActionBar.Fullscreen" android:screenOrientation="sensorLandscape" '
    'android:configChanges="keyboard|keyboardHidden|orientation|screenSize|screenLayout|smallestScreenSize|density|navigation">'
    + filt + '\n            <meta-data android:name="android.app.shortcuts" android:resource="@xml/jefz_shortcuts"/>' + "\n        </activity>\n\n        ")
man.write_text(t.replace("<activity", entry + "<activity", 1))
act = boot
(main / "res/xml").mkdir(parents=True, exist_ok=True)
(main / "res/xml/jefz_shortcuts.xml").write_text(
    '<shortcuts xmlns:android="http://schemas.android.com/apk/res/android">\n'
    '  <shortcut android:shortcutId="opsi" android:enabled="true" android:shortcutShortLabel="@string/jefz_options">\n'
    '    <intent android:action="android.intent.action.VIEW" android:targetPackage="com.jefz.win" android:targetClass="com.winlator.BootActivity">\n'
    '      <extra android:name="options" android:value="true"/>\n'
    '    </intent>\n  </shortcut>\n</shortcuts>\n')
strings = main / "res/values/strings.xml"
strings.write_text(strings.read_text().replace("</resources>", '    <string name="jefz_options">Settings</string>\n</resources>'))
t, n = re.subn(r"super\.onCreate\(\w+\);", lambda m: m.group(0) + """
        try {
            new ProcessBuilder("logcat", "-d", "-b", "main", "-b", "crash", "-t", "4000", "-f",
                new java.io.File(android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS), "JefzWindows-log.txt").getPath()).start();
        } catch (Exception e) {}""", act.read_text(), count=1)
if n != 1:
    sys.exit("MainActivity.onCreate tidak ditemukan")

# Pangkas juga sistem yang SUDAH terpasang (hanya usr & opt/wine, container tidak disentuh)
# Container baru tidak boleh meminta DLL yang sudah dibuang
common = main / "assets/common_dlls.json"
if common.is_file() and removed:
    gone = {n.split("/")[-1].lower() for n in removed if "-windows/" in n}
    def clean(v):
        if isinstance(v, list):
            return [clean(x) for x in v if not (isinstance(x, str) and x.lower() in gone)]
        if isinstance(v, dict):
            return {k: clean(x) for k, x in v.items()}
        return v
    common.write_text(json.dumps(clean(json.loads(common.read_text()))))

(main / "assets/jefz_drop.txt").write_text("\n".join(removed))
trim_java = """
        new Thread(() -> {
            java.io.File root = new java.io.File(getFilesDir(), "rootfs");
            try (java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(getAssets().open("jefz_drop.txt")))) {
                String line;
                while ((line = r.readLine()) != null)
                    if (!line.isEmpty()) new java.io.File(root, line).delete();
            } catch (Exception ex) {}
        }).start();"""
if TRIM:
    t = re.sub(r"super\.onCreate\(\w+\);", lambda m: m.group(0) + trim_java, t, count=1)
act.write_text(t)



# Ganti salinan DLL di container dengan symlink ke DLL Wine yang isinya sama
guarded = 0
for j in main.rglob("FileUtils.java"):
    # copy() tidak boleh menulis menembus symlink (bisa mengosongkan DLL sumber)
    new, k = re.subn(r"boolean\s+copy\s*\(\s*File\s+\w+\s*,\s*File\s+(\w+)[^{;]*\{",
        lambda m: m.group(0) + "\n        if (java.nio.file.Files.isSymbolicLink(%s.toPath())) %s.delete();"
        % (m.group(1), m.group(1)), j.read_text())
    j.write_text(new)
    guarded += k
dedup_java = """
        new Thread(() -> {
            java.io.File root = new java.io.File(getFilesDir(), "rootfs");
            java.io.File[] homes = new java.io.File(root, "home").listFiles();
            if (homes == null) return;
            String[][] pairs = {{"system32", "x86_64-windows"}, {"syswow64", "i386-windows"}};
            for (java.io.File home : homes) {
                if (java.nio.file.Files.isSymbolicLink(home.toPath())) continue;
                for (String[] pair : pairs) {
                    java.io.File[] dlls = new java.io.File(home, ".wine/drive_c/windows/" + pair[0]).listFiles();
                    if (dlls == null) continue;
                    for (java.io.File dll : dlls) {
                        java.io.File src = new java.io.File(root, "opt/wine/lib/wine/" + pair[1] + "/" + dll.getName());
                        // lewati DLL yang bisa ditimpa Winlator atau installer
                        if (dll.getName().toLowerCase().matches(
                                "(d3d|dxgi|wined3d|ddraw|dinput|dsound|dmusic|dplay|xaudio|msvc|vcruntime|ucrtbase|atl|mfc|quartz|winmm).*")
                                || java.nio.file.Files.isSymbolicLink(dll.toPath())
                                || !src.isFile() || !dll.isFile() || dll.length() != src.length()) continue;
                        try {
                            if (!java.util.Arrays.equals(java.nio.file.Files.readAllBytes(dll.toPath()),
                                    java.nio.file.Files.readAllBytes(src.toPath()))) continue;
                            java.nio.file.Path tmp = new java.io.File(dll.getPath() + ".jefz").toPath();
                            java.nio.file.Files.createSymbolicLink(tmp, src.toPath());
                            java.nio.file.Files.move(tmp, dll.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        } catch (Exception ex) {}
                    }
                }
            }
        }).start();"""
if guarded:
    act.write_text(re.sub(r"super\.onCreate\(\w+\);", lambda m: m.group(0) + dedup_java, act.read_text(), count=1))
print("Pengaman copy():", guarded, "- dedup DLL", "aktif" if guarded else "DILEWATI")

# Bersihkan unduhan update MT (WebInstall) yang umurnya lebih dari 3 hari.
# Yang baru dibiarkan agar update yang belum terpasang tidak diunduh berulang.
clean_java = """
        new Thread(() -> {
            java.io.File[] homes = new java.io.File(getFilesDir(), "rootfs/home").listFiles();
            if (homes == null) return;
            long limit = System.currentTimeMillis() / 1000 - 3 * 86400;
            java.util.ArrayDeque<java.io.File> queue = new java.util.ArrayDeque<>();
            for (java.io.File home : homes) {
                if (java.nio.file.Files.isSymbolicLink(home.toPath())) continue;
                queue.add(new java.io.File(home, ".wine/drive_c/ProgramData/MetaQuotes/WebInstall"));
                java.io.File[] users = new java.io.File(home, ".wine/drive_c/users").listFiles();
                if (users != null)
                    for (java.io.File u : users)
                        queue.add(new java.io.File(u, "AppData/Roaming/MetaQuotes/WebInstall"));
            }
            while (!queue.isEmpty()) {
                java.io.File[] files = queue.poll().listFiles();
                if (files == null) continue;
                for (java.io.File f : files) {
                    if (java.nio.file.Files.isSymbolicLink(f.toPath())) continue;
                    if (f.isDirectory()) queue.add(f);
                    else try {
                        if (android.system.Os.stat(f.getPath()).st_ctime < limit) f.delete();
                    } catch (Exception ex) {}
                }
            }
        }).start();"""
act.write_text(re.sub(r"super\.onCreate\(\w+\);", lambda m: m.group(0) + clean_java, act.read_text(), count=1))

# EA tetap jalan di background saat "Enable Background Protection" aktif:
# proses Windows tidak dibekukan (SIGSTOP) ketika aplikasi tidak tampil
javas = list(main.rglob("*.java"))
found = []
for j in javas:
    found += re.findall(r'"(\w*(?i:background\w*protection|protection\w*background)\w*)"', j.read_text())
    found += re.findall(r'(?:get|put)Boolean\(\s*"(\w*(?i:background)\w*)"', j.read_text())
found.sort(key=lambda k: ("protection" not in k.lower(), "enable" not in k.lower()))
flag = "com.winlator.core.ProcessHelper.jefzKeepRunning"
stops = 0
for j in javas:
    t, k = re.subn(r"((?:sendSignal|kill)\([^,()]+,\s*)((?:\w+\.)*SIGSTOP|19)(\s*\))",
                   lambda m: "%s(%s ? 0 : %s)%s" % (m[1], flag, m[2], m[3]), j.read_text())
    if k:
        j.write_text(t)
        stops += k

def inject(filename, pattern, code):
    j = next(main.rglob(filename))
    t, k = re.subn(pattern, lambda m: m.group(0) + code, j.read_text(), count=1)
    j.write_text(t)
    return k

ok = 0
if found and stops:
    pref = 'android.preference.PreferenceManager.getDefaultSharedPreferences(this).getBoolean("%s", false)' % found[0]
    ok += inject("ProcessHelper.java", r"class\s+ProcessHelper\b[^{]*\{",
                 "\n    public static volatile boolean jefzKeepRunning;")
    ok += inject("XServerDisplayActivity.java", r"super\.onPause\(\);",
                 "\n        %s = %s;" % (flag, pref))
    ok += inject("XServerDisplayActivity.java", r"super\.onResume\(\);", "\n        %s = false;" % flag)
if ok != 3:
    for j in javas + list(main.rglob("*.c")):
        for line in j.read_text(errors="replace").splitlines():
            if "SIGSTOP" in line or re.search(r"(?i)background.*(Boolean|protection)", line):
                print(j.name, ":", line.strip()[:120])
    sys.exit("Mode background gagal dipasang: kunci=%s, SIGSTOP=%d, sisipan=%d" % (found[:3], stops, ok))
print("Mode background: kunci", found[0], "- SIGSTOP diubah:", stops)

# Aplikasi Windows menyimpan setting saat ditutup normal: tutup dulu sebelum proses dimatikan,
# baik lewat menu Exit maupun lewat swipe di recent apps (onDestroy)
members = """
    private volatile int jefzState;

    private void jefzCloseApps() {
        try {
            winHandler.exec("taskkill /IM terminal64.exe");
            winHandler.exec("taskkill /IM terminal.exe");
            winHandler.exec("taskkill /IM metaeditor64.exe");
            Thread.sleep(4000);
            winHandler.exec("wineboot --end-session --shutdown");  // aplikasi lain
            Thread.sleep(3000);
            java.io.File[] procs = new java.io.File("/proc").listFiles();
            if (procs != null) for (java.io.File proc : procs) {
                try {  // wineserver menyimpan registry saat menerima SIGTERM
                    String cmd = new String(java.nio.file.Files.readAllBytes(new java.io.File(proc, "cmdline").toPath()));
                    if (cmd.contains("wineserver"))
                        android.os.Process.sendSignal(Integer.parseInt(proc.getName()), 15);
                } catch (Exception ignored) {}
            }
            Thread.sleep(1000);
        } catch (Exception ignored) {}
    }
"""
exit_java = """
        if (jefzState == 2) return;
        if (jefzState == 0) {
            jefzState = 1;
            runOnUiThread(() -> android.widget.Toast.makeText(this, "Menyimpan pengaturan...",
                    android.widget.Toast.LENGTH_LONG).show());
            new Thread(() -> {
                jefzCloseApps();
                runOnUiThread(this::exit);
            }).start();
            return;
        }
        jefzState = 2;"""
destroy_java = """
        if (jefzState < 2 && isFinishing()) {
            jefzState = 2;
            jefzCloseApps();
        }"""
done = inject("XServerDisplayActivity.java", r"void\s+exit\s*\(\s*\)\s*\{", exit_java)
done += inject("XServerDisplayActivity.java", r"void\s+onDestroy\s*\(\s*\)\s*\{", destroy_java)
done += inject("XServerDisplayActivity.java", r"class\s+XServerDisplayActivity\b[^{]*\{", members)
if done != 3:
    for line in next(main.rglob("XServerDisplayActivity.java")).read_text().splitlines():
        if re.search(r"(?i)exit|onDestroy|winHandler", line):
            print(line.strip()[:120])
    sys.exit("Simpan-saat-keluar gagal dipasang: exit()/onDestroy() tidak ditemukan")
print("Simpan-saat-keluar terpasang")

# esync membuat MT4 (32-bit) tidak menerima hasil sambungan: matikan sebagai bawaan
esync = 0
for j in main.rglob("*.java"):
    t, k = re.subn(r"WINEESYNC=1\b", "WINEESYNC=0", j.read_text())
    t, k2 = re.subn(r'("WINEESYNC"\s*,\s*)"1"', r'\1"0"', t)
    if k + k2:
        j.write_text(t)
        esync += k + k2
if not esync:
    sys.exit("Setelan WINEESYNC tidak ditemukan")
print("WINEESYNC bawaan dimatikan:", esync)

# === Sesi desktop: auto-buka/restart MT, desktop tanpa File Manager, Shut down
watch = r"""
    private void jefzWatch() {
        if (!getIntent().getBooleanExtra("jefz_boot", false)) return;
        final android.content.SharedPreferences jefz = getSharedPreferences("jefz", MODE_PRIVATE);
        final int auto = jefz.getInt("auto", 0);
        if (auto == 0 && !jefz.getBoolean("filemanager", false)) return;
        new Thread(() -> {
            boolean first = true;
            while (!isFinishing() && !isDestroyed()) {
                try { Thread.sleep(first ? 20000 : 30000); } catch (InterruptedException e) { return; }
                if (jefzState != 0 || container == null) continue;
                boolean allowed = first || jefz.getBoolean("restart", false);
                if (allowed && (auto & 1) != 0) jefzStart("terminal.exe");
                if (allowed && (auto & 2) != 0) jefzStart("terminal64.exe");
                if (first && jefz.getBoolean("filemanager", false)) winHandler.exec("C:\\windows\\wfm.exe", "");
                first = false;
            }
        }).start();
    }

    private void jefzStart(String exe) {
        java.io.File[] procs = new java.io.File("/proc").listFiles();
        if (procs != null) for (java.io.File proc : procs) {
            try {
                String cmd = new String(java.nio.file.Files.readAllBytes(new java.io.File(proc, "cmdline").toPath())).toLowerCase();
                if (cmd.contains("\\" + exe) || cmd.contains("/" + exe)) return;  // sudah berjalan
            } catch (Exception ignored) {}
        }
        for (String dir : new String[]{"Program Files", "Program Files (x86)"}) {
            java.io.File[] apps = new java.io.File(container.getRootDir(), ".wine/drive_c/" + dir).listFiles();
            if (apps != null) for (java.io.File app : apps) {
                if (new java.io.File(app, exe).isFile()) {
                    winHandler.exec("C:\\" + dir + "\\" + app.getName() + "\\" + exe, "");
                    return;
                }
            }
        }
    }
"""
k = inject("XServerDisplayActivity.java", r"class\s+XServerDisplayActivity\b[^{]*\{", watch)
k += inject("XServerDisplayActivity.java", r"setContentView\(R\.layout\.xserver_display_activity\);", "\n        jefzWatch();")
x = next(main.rglob("XServerDisplayActivity.java"))
t = x.read_text()
for old, new in (
    ("if (cmdArgs.isEmpty()) cmdArgs = ",
     'if (cmdArgs.isEmpty() && getIntent().getBooleanExtra("jefz_desktop", false)) {\n'
     '            jefzFont();\n'
     '            try (java.io.InputStream in = getAssets().open("jefzdesk.exe")) {\n'
     '                java.nio.file.Files.copy(in, new java.io.File(container.getRootDir(), ".wine/drive_c/windows/jefzdesk.exe").toPath(),\n'
     '                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);\n'
     '            } catch (java.io.IOException e) {}\n'
     r'            cmdArgs = "/dir C:\\windows \"jefzdesk.exe\"";' '\n'
     '        }\n'
     "        if (cmdArgs.isEmpty()) cmdArgs = "),
    ("else AppUtils.restartApplication(this);",
     "else {\n            finishAffinity();\n            new android.os.Handler(android.os.Looper.getMainLooper())"
     ".postDelayed(() -> System.exit(0), 800);\n        }")):
    if old in t:
        t = t.replace(old, new, 1)
        k += 1
x.write_text(t)
welcome = r"""
    private android.view.View jefzWelcome;

    private void jefzShowWelcome() {
        try (com.winlator.core.WineRegistryEditor registry = new com.winlator.core.WineRegistryEditor(
                new java.io.File(container.getRootDir(), ".wine/user.reg"))) {
            registry.setDwordValue("Software\\Wine\\Explorer\\Desktops\\shell", "EnableShell", 0);
            registry.setDwordValue("Software\\Wine\\Explorer\\Desktops\\shell", "ShowSystray", 0);
        }
        catch (Exception ignored) {}
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(android.graphics.Color.rgb(10, 40, 80));
        root.setClickable(true);
        java.io.File wallpaper = com.winlator.core.WineThemeManager.getUserWallpaperFile(this);
        if (wallpaper.isFile()) {
            android.widget.ImageView image = new android.widget.ImageView(this);
            image.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            image.setImageBitmap(android.graphics.BitmapFactory.decodeFile(wallpaper.getPath()));
            root.addView(image);
        }
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setGravity(android.view.Gravity.CENTER);
        android.widget.TextView text = new android.widget.TextView(this);
        text.setTypeface(jefzFace(false));
        text.setText("Welcome");
        text.setTextSize(34);
        text.setTextColor(android.graphics.Color.WHITE);
        text.setGravity(android.view.Gravity.CENTER);
        box.addView(text);
        box.addView(new android.widget.ProgressBar(this));
        root.addView(box);
        addContentView(root, new android.view.ViewGroup.LayoutParams(-1, -1));
        jefzWelcome = root;
        root.postDelayed(this::jefzHideWelcome, 15000);

        for (java.io.File dir : new java.io.File[]{
                new java.io.File(container.getUserDir(), "Desktop"), container.getStartMenuDir()}) {
            dir.mkdirs();
            com.winlator.win32.MSLink.createFile("C:\\windows\\wfm.exe", new java.io.File(dir, "File Manager.lnk"));
        }
    }

    private void jefzHideWelcome() {
        runOnUiThread(() -> {
            if (jefzWelcome != null) jefzWelcome.setVisibility(android.view.View.GONE);
            jefzWelcome = null;
            if (jefzTaskbar == null) jefzBuildTaskbar();
        });
    }
"""
k += inject("XServerDisplayActivity.java", r"class\s+XServerDisplayActivity\b[^{]*\{", welcome)
t = x.read_text() if (x := next(main.rglob("XServerDisplayActivity.java"))) else ""
for old, new in (
    ("preloaderDialog.show(R.string.starting_up);",
     'if (getIntent().getBooleanExtra("jefz_boot", false)) jefzShowWelcome();\n'
     "        else preloaderDialog.show(R.string.starting_up);"),
    ("preloaderDialog.closeOnUiThread();", "preloaderDialog.closeOnUiThread();\n                    jefzHideWelcome();")):
    if old in t:
        t = t.replace(old, new, 1)
        k += 1
x.write_text(t)
if k != 7:
    sys.exit("Sesi desktop gagal dipasang: %d/7" % k)
print("Layar boot dan sesi desktop terpasang")
# === akhir sesi

# === Menu Settings di navigasi Windows
menu = main / "res/menu/xserver_menu.xml"
text, k = re.subn(r"(<item[^>]*@\+id/menu_item_exit)",
    '<item android:icon="@drawable/icon_settings" android:id="@+id/menu_item_settings" android:title="Settings" />\n        '
    r"\1", menu.read_text(), count=1)
menu.write_text(text)
k += inject("XServerDisplayActivity.java", r"boolean\s+onNavigationItemSelected\s*\([^)]*\)\s*\{", """
        if (item.getItemId() == R.id.menu_item_settings) {
            drawerLayout.closeDrawers();
            startActivity(new android.content.Intent(this, BootActivity.class).putExtra("options", true));
            return true;
        }""")
if k != 2:
    sys.exit("Menu Settings gagal dipasang: %d/2" % k)
# === akhir menu

# === Toolbar, clipboard, floating akun
# Font SF Pro untuk Windows, TaskBar, dan tabel notifikasi (file .ttf ditaruh di samping jefzwin.py)
(main / "assets/fonts").mkdir(parents=True, exist_ok=True)
for style in ("Regular", "Bold"):
    name = "SF-Pro-Display-%s.ttf" % style
    font = pathlib.Path(globals().get("__file__", "x")).resolve().parent / name
    if not font.is_file():
        font = next(pathlib.Path(".").rglob(name), None)
    if font is None:
        sys.exit("Font %s tidak ditemukan: upload di folder yang sama dengan jefzwin.py" % name)
    (main / "assets/fonts" / name).write_bytes(font.read_bytes())
(main / "assets/JefzFloating.mq").write_text(r"""#property indicator_chart_window
#property indicator_plots 0

int OnInit() { EventSetTimer(1); OnTimer(); return(INIT_SUCCEEDED); }
void OnDeinit(const int reason) { EventKillTimer(); }

datetime DayStart() { datetime now = TimeCurrent(); return now - now % 86400; }

datetime WeekStart()
{
   MqlDateTime t;
   TimeToStruct(DayStart(), t);
   return DayStart() - (t.day_of_week == 0 ? 6 : t.day_of_week - 1) * 86400;
}

datetime MonthStart()
{
   MqlDateTime t;
   TimeToStruct(TimeCurrent(), t);
   t.day = 1; t.hour = 0; t.min = 0; t.sec = 0;
   return StructToTime(t);
}

void Add(datetime when, double value, double &day, double &week, double &month)
{
   if(when >= DayStart()) day += value;
   if(when >= WeekStart()) week += value;
   if(when >= MonthStart()) month += value;
}

void Closed(double &day, double &week, double &month)
{
   day = 0; week = 0; month = 0;
#ifdef __MQL5__
   datetime from = WeekStart() < MonthStart() ? WeekStart() : MonthStart();
   HistorySelect(from, TimeCurrent() + 86400);
   for(int i = HistoryDealsTotal() - 1; i >= 0; i--)
   {
      ulong ticket = HistoryDealGetTicket(i);
      long type = HistoryDealGetInteger(ticket, DEAL_TYPE);
      if(type != DEAL_TYPE_BUY && type != DEAL_TYPE_SELL) continue;
      Add((datetime)HistoryDealGetInteger(ticket, DEAL_TIME),
          HistoryDealGetDouble(ticket, DEAL_PROFIT) + HistoryDealGetDouble(ticket, DEAL_SWAP)
          + HistoryDealGetDouble(ticket, DEAL_COMMISSION), day, week, month);
   }
#else
   for(int i = OrdersHistoryTotal() - 1; i >= 0; i--)
   {
      if(!OrderSelect(i, SELECT_BY_POS, MODE_HISTORY) || OrderType() > OP_SELL) continue;
      Add(OrderCloseTime(), OrderProfit() + OrderSwap() + OrderCommission(), day, week, month);
   }
#endif
}

void Count(int &buy, int &sell, int &pending)
{
   buy = 0; sell = 0; pending = 0;
#ifdef __MQL5__
   for(int i = PositionsTotal() - 1; i >= 0; i--)
      if(PositionGetTicket(i) > 0)
      {
         if(PositionGetInteger(POSITION_TYPE) == POSITION_TYPE_BUY) buy++; else sell++;
      }
   pending = OrdersTotal();
#else
   for(int i = OrdersTotal() - 1; i >= 0; i--)
      if(OrderSelect(i, SELECT_BY_POS, MODE_TRADES))
      {
         if(OrderType() == OP_BUY) buy++; else if(OrderType() == OP_SELL) sell++; else pending++;
      }
#endif
}

double Lowest(string key, double value)
{
   if(!GlobalVariableCheck(key) || value < GlobalVariableGet(key)) GlobalVariableSet(key, value);
   return GlobalVariableGet(key);
}

string Money(double value) { return DoubleToString(value, 2); }

// floating minus terdalam hari ini (hari server)
double LargestLossToday()
{
   string key = "jefz_day_" + IntegerToString(AccountInfoInteger(ACCOUNT_LOGIN)) + "_" + IntegerToString((long)DayStart());
   return Lowest(key, MathMin(AccountInfoDouble(ACCOUNT_PROFIT), 0));
}

void Flow(double &deposit, double &withdraw)
{
   static datetime last = 0;
   static long account = 0;
   static double in_ = 0, out_ = 0;
   if(TimeLocal() - last >= 60 || account != AccountInfoInteger(ACCOUNT_LOGIN))
   {
      last = TimeLocal();
      account = AccountInfoInteger(ACCOUNT_LOGIN);
      in_ = 0; out_ = 0;
#ifdef __MQL5__
      HistorySelect(0, TimeCurrent() + 86400);
      for(int i = HistoryDealsTotal() - 1; i >= 0; i--)
      {
         ulong ticket = HistoryDealGetTicket(i);
         if(HistoryDealGetInteger(ticket, DEAL_TYPE) != DEAL_TYPE_BALANCE) continue;
         double value = HistoryDealGetDouble(ticket, DEAL_PROFIT);
         if(value > 0) in_ += value; else out_ -= value;
      }
#else
      for(int i = OrdersHistoryTotal() - 1; i >= 0; i--)
      {
         if(!OrderSelect(i, SELECT_BY_POS, MODE_HISTORY) || OrderType() != 6) continue;
         if(OrderProfit() > 0) in_ += OrderProfit(); else out_ -= OrderProfit();
      }
#endif
   }
   deposit = in_; withdraw = out_;
}

void OnTimer()
{
   if(AccountInfoInteger(ACCOUNT_LOGIN) == 0) return;
   string login = IntegerToString(AccountInfoInteger(ACCOUNT_LOGIN));
   string platform = "MT4";
#ifdef __MQL5__
   platform = "MT5";
#endif
   double floating = AccountInfoDouble(ACCOUNT_PROFIT);
   double day, week, month;
   int buy, sell, pending;
   Closed(day, week, month);
   Count(buy, sell, pending);
   double deposit, withdraw;
   Flow(deposit, withdraw);
   double minDay = LargestLossToday();
   double minAll = Lowest("jefz_min_" + login, MathMin(floating, 0));
   int f = FileOpen("jefz_float_" + login + ".txt", FILE_WRITE|FILE_TXT|FILE_ANSI|FILE_COMMON);
   if(f == INVALID_HANDLE) return;
   FileWriteString(f, platform + ";" + AccountInfoString(ACCOUNT_CURRENCY) + ";" + Money(AccountInfoDouble(ACCOUNT_BALANCE))
      + ";" + Money(AccountInfoDouble(ACCOUNT_EQUITY)) + ";" + Money(floating) + ";" + Money(minDay) + ";" + Money(minAll)
      + ";" + Money(day) + ";" + Money(week) + ";" + Money(month) + ";" + IntegerToString(buy)
      + ";" + IntegerToString(sell) + ";" + IntegerToString(pending) + ";" + Money(deposit) + ";" + Money(withdraw));
   FileClose(f);
}

int OnCalculate(const int rates_total, const int prev_calculated, const datetime &time[],
                const double &open[], const double &high[], const double &low[], const double &close[],
                const long &tick_volume[], const long &volume[], const int &spread[])
{
   if(AccountInfoInteger(ACCOUNT_LOGIN) != 0) LargestLossToday();
   return(rates_total);
}
""")

(main / "java/com/winlator/JefzRestart.java").write_text("""package com.winlator;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.*;

public class JefzRestart extends BroadcastReceiver {
    public static volatile boolean running;

    @Override
    public void onReceive(Context context, Intent intent) {
        SharedPreferences prefs = context.getSharedPreferences("jefz", 0);
        if (running || !prefs.getBoolean("revive", false)) return;
        long now = System.currentTimeMillis();
        if (now - prefs.getLong("revivedAt", 0) < 600000) return;  // ditutup 2x dalam 10 menit: biarkan
        prefs.edit().putLong("revivedAt", now).commit();
        context.startActivity(new Intent(context, BootActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    static void arm(Context context, boolean on) {
        PendingIntent pending = PendingIntent.getBroadcast(context, 5, new Intent(context, JefzRestart.class),
                PendingIntent.FLAG_UPDATE_CURRENT);
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (on) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 45000, pending);
        else alarms.cancel(pending);
    }
}
""")
man = main / "AndroidManifest.xml"
text = man.read_text().replace("<application", '<uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW"/>\n    <application', 1)
man.write_text(text.replace("</application>", '    <receiver android:name="com.winlator.JefzRestart" android:exported="false"/>\n    </application>'))

def cell(name, weight=None):
    width = '"0dp" android:layout_weight="1"' if weight else '"match_parent"'
    value = ('' if name == "a" else
             '<ImageView android:id="@+id/jefz_%s" android:layout_width="match_parent" android:layout_height="19dp" '
             'android:paddingLeft="3dp" android:paddingRight="3dp" android:scaleType="centerInside"/>\n' % name)
    return ('<FrameLayout android:layout_width=%s android:layout_height="match_parent">\n'
            '<LinearLayout android:layout_width="match_parent" android:layout_height="wrap_content" android:orientation="vertical">\n'
            '<FrameLayout android:layout_width="match_parent" android:layout_height="17dp">\n'
            '<ImageView android:id="@+id/jefz_%s_head" android:layout_width="match_parent" android:layout_height="match_parent" '
            'android:scaleType="fitXY" android:src="@drawable/jefz_head"/>\n'
            '<ImageView android:id="@+id/jefz_%s_title" android:layout_width="match_parent" android:layout_height="match_parent" '
            'android:paddingLeft="3dp" android:paddingRight="3dp" android:scaleType="centerInside"/>\n'
            '</FrameLayout>\n%s</LinearLayout>\n'
            '<ImageView android:id="@+id/jefz_%s_bg" android:layout_width="match_parent" android:layout_height="match_parent" '
            'android:scaleType="fitXY" android:src="@drawable/jefz_cell"/>\n'
            '</FrameLayout>\n') % (width, name, name, value, name)
def row(names):
    return ('<LinearLayout android:layout_width="match_parent" android:layout_height="wrap_content">\n'
            + "".join(cell(n, True) for n in names) + "</LinearLayout>\n")
(main / "res/layout/jefz_notif.xml").write_text(
    '<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android" android:layout_width="match_parent" '
    'android:layout_height="wrap_content" android:orientation="vertical">\n'
    + row("a") + row("bcd") + row("efg") + row("hi") + row("jk") + "</LinearLayout>\n")
(main / "res/drawable").mkdir(parents=True, exist_ok=True)
(main / "res/drawable/jefz_cell.xml").write_text(
    '<shape xmlns:android="http://schemas.android.com/apk/res/android">'
    '<solid android:color="#00000000"/><stroke android:width="0.8dp" android:color="#FFFFFFFF"/></shape>\n')

(main / "res/drawable/jefz_head.xml").write_text(
    '<shape xmlns:android="http://schemas.android.com/apk/res/android"><solid android:color="#40FFFFFF"/></shape>\n')
(main / "res/layout/jefz_small.xml").write_text(
    '<ImageView xmlns:android="http://schemas.android.com/apk/res/android" android:id="@+id/jefz_small" '
    'android:layout_width="match_parent" android:layout_height="24dp" android:scaleType="centerInside"/>\n')

tools = r"""
    private android.view.View jefzBar;

    private void jefzMonitor() {
        if (!getIntent().getBooleanExtra("jefz_boot", false)) return;
        new Thread(() -> {
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            android.app.NotificationChannel channel = new android.app.NotificationChannel("jefz_float3", "Floating akun",
                    android.app.NotificationManager.IMPORTANCE_HIGH);
            channel.setSound(null, null);
            channel.enableVibration(false);
            nm.createNotificationChannel(channel);
            nm.deleteNotificationChannel("jefz_float2");
            java.io.File clip = null;
            long clipSeen = 0;
            int tick = 0;
            while (!isFinishing() && !isDestroyed() && jefzState == 0) {
                try { Thread.sleep(700); } catch (InterruptedException e) { break; }
                if (container == null) continue;
                if (clip == null) {
                    clip = new java.io.File(container.getRootDir(), ".wine/drive_c/windows/temp/jefz_clip.txt");
                    clipSeen = clip.lastModified();
                    jefzCopyIndicator();
                }
                if (clip.lastModified() != clipSeen) {
                    clipSeen = clip.lastModified();
                    try {
                        final String text = new String(java.nio.file.Files.readAllBytes(clip.toPath()), "UTF-8").replace("\r\n", "\n");
                        runOnUiThread(() -> ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                                .setPrimaryClip(android.content.ClipData.newPlainText("JefzWindows", text)));
                    } catch (Exception ignored) {}
                }
                boolean fading = getSharedPreferences("jefz", MODE_PRIVATE).getInt("tableColor", 0) == 6;
                if (++tick % (fading ? 1 : 4) == 0) jefzFloating(nm);
                JefzRestart.running = true;
                if (tick % 28 == 1 && !jefzNoRevive)
                    JefzRestart.arm(this, getSharedPreferences("jefz", MODE_PRIVATE).getBoolean("revive", false));
            }
            JefzRestart.running = false;
            nm.cancel(77);
        }).start();
    }

    private int jefzIndicators;

    private boolean jefzNoRevive;

    private void jefzFont() {  // SF Pro sebagai font Windows
        try {
            java.io.File fonts = new java.io.File(container.getRootDir(), ".wine/drive_c/windows/Fonts");
            fonts.mkdirs();
            for (String style : new String[]{"Regular", "Bold"}) {
                String name = "SF-Pro-Display-" + style + ".ttf";
                try (java.io.InputStream in = getAssets().open("fonts/" + name)) {
                    java.nio.file.Files.copy(in, new java.io.File(fonts, name).toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
            try (com.winlator.core.WineRegistryEditor registry = new com.winlator.core.WineRegistryEditor(
                    new java.io.File(container.getRootDir(), ".wine/system.reg"))) {
                for (String font : new String[]{"MS Shell Dlg", "MS Shell Dlg 2", "Tahoma", "Microsoft Sans Serif",
                        "MS Sans Serif", "Segoe UI", "Arial", "Verdana", "Trebuchet MS"})
                    registry.setStringValue("Software\\Microsoft\\Windows NT\\CurrentVersion\\FontSubstitutes",
                            font, "SF Pro Display");
            }
        }
        catch (Exception ignored) {}
    }

    private android.graphics.Typeface jefzRegular, jefzBold;

    private android.graphics.Typeface jefzFace(boolean bold) {
        if (jefzRegular == null) {
            try {
                jefzBold = android.graphics.Typeface.createFromAsset(getAssets(), "fonts/SF-Pro-Display-Bold.ttf");
                jefzRegular = android.graphics.Typeface.createFromAsset(getAssets(), "fonts/SF-Pro-Display-Regular.ttf");
            }
            catch (Exception e) {
                return bold ? android.graphics.Typeface.DEFAULT_BOLD : android.graphics.Typeface.DEFAULT;
            }
        }
        return bold ? jefzBold : jefzRegular;
    }

    // notifikasi Android tidak bisa memakai font sendiri, jadi teksnya digambar menjadi bitmap
    private android.graphics.Bitmap jefzText(CharSequence text, float sp, boolean bold, int color) {
        android.text.TextPaint paint = new android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(jefzFace(bold));
        paint.setTextSize(sp * getResources().getDisplayMetrics().scaledDensity);
        paint.setColor(color);
        int width = Math.max(1, (int) Math.ceil(android.text.Layout.getDesiredWidth(text, paint)));
        android.text.StaticLayout layout = android.text.StaticLayout.Builder.obtain(text, 0, text.length(), paint, width)
                .setIncludePad(false).build();
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(width, layout.getHeight(),
                android.graphics.Bitmap.Config.ARGB_8888);
        layout.draw(new android.graphics.Canvas(bitmap));
        return bitmap;
    }

    private void jefzCell(android.widget.RemoteViews view, int titleId, int valueId, String title, CharSequence value, int ink) {
        view.setImageViewBitmap(titleId, jefzText(title, 11.5f, true, ink));
        view.setImageViewBitmap(valueId, jefzText(value, 13, false, ink));
    }

    private CharSequence jefzMoney(String label, double value, String currency, boolean colored) {
        android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(label);
        int start = text.length();
        text.append(String.format("%,.2f ", value)).append(currency);
        if (colored && value != 0) text.setSpan(new android.text.style.ForegroundColorSpan(value > 0 ? 0xFF2E86FF : 0xFFFF4D4F),
                start, text.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    private void jefzFloating(android.app.NotificationManager nm) {
        double[] sum = new double[15];
        String currency = "";
        int accounts = 0;
        java.io.File[] users = new java.io.File(container.getRootDir(), ".wine/drive_c/users").listFiles();
        if (users != null) for (java.io.File user : users) {
            java.io.File[] files = new java.io.File(user, "AppData/Roaming/MetaQuotes/Terminal/Common/Files").listFiles();
            if (files != null) for (java.io.File file : files) {
                if (!file.getName().startsWith("jefz_float_") || System.currentTimeMillis() - file.lastModified() > 20000) continue;
                try {
                    String[] v = new String(java.nio.file.Files.readAllBytes(file.toPath())).trim().split(";");
                    if (v.length < 15) continue;
                    double[] values = new double[15];
                    for (int i = 2; i < 15; i++) values[i] = Double.parseDouble(v[i]);
                    for (int i = 2; i < 15; i++) sum[i] += values[i];
                    currency = v[1];
                    accounts++;
                } catch (Exception ignored) {}
            }
        }
        double total = sum[4];
        String label = accounts == 0 ? "?" : (total > 0 ? "+" : "")
                + (Math.abs(total) >= 10000 ? Math.round(total / 1000) + "k" : "" + Math.round(total));
        android.graphics.Bitmap icon = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setColor(-1);
        paint.setTypeface(jefzFace(true));
        paint.setTextSize(64);
        paint.setTextAlign(android.graphics.Paint.Align.CENTER);
        float width = paint.measureText(label);
        if (width > 94) paint.setTextScaleX(94 / width);
        new android.graphics.Canvas(icon).drawText(label, 48, 70, paint);
        android.app.Notification.Builder builder = new android.app.Notification.Builder(this, "jefz_float3")
                .setSmallIcon(android.graphics.drawable.Icon.createWithBitmap(icon))
                .setOnlyAlertOnce(true).setOngoing(true).setShowWhen(false)
                .setWhen(System.currentTimeMillis())
                .setGroup("jefz_float").setGroupAlertBehavior(android.app.Notification.GROUP_ALERT_SUMMARY);
        if (accounts == 0) builder.setContentTitle("Floating: belum ada data")
                .setContentText("Pasang dan compile JefzFloating (tersalin: " + jefzIndicators + ")");
        else {
            android.widget.RemoteViews view = new android.widget.RemoteViews(getPackageName(), R.layout.jefz_notif);
            boolean night = (getApplicationContext().getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            int ink = night ? 0xFFFFFFFF : 0xFF111827;
            view.setImageViewBitmap(R.id.jefz_a_title, jefzText(jefzMoney("Floating Loss/Profit: ", total, currency, true), 13, true, ink));
            jefzCell(view, R.id.jefz_b_title, R.id.jefz_b, "Balance", jefzMoney("", sum[2], currency, false), ink);
            jefzCell(view, R.id.jefz_c_title, R.id.jefz_c, "Equity", jefzMoney("", sum[3], currency, false), ink);
            jefzCell(view, R.id.jefz_d_title, R.id.jefz_d, "LargestLoss(today)", jefzMoney("", sum[5], currency, true), ink);
            jefzCell(view, R.id.jefz_e_title, R.id.jefz_e, "Today", jefzMoney("", sum[7], currency, true), ink);
            jefzCell(view, R.id.jefz_f_title, R.id.jefz_f, "Weekly", jefzMoney("", sum[8], currency, true), ink);
            jefzCell(view, R.id.jefz_g_title, R.id.jefz_g, "Monthly", jefzMoney("", sum[9], currency, true), ink);
            jefzCell(view, R.id.jefz_h_title, R.id.jefz_h, "TotalOrders: " + (int) (sum[10] + sum[11]),
                    "BUY " + (int) sum[10] + ", SELL " + (int) sum[11], ink);
            jefzCell(view, R.id.jefz_i_title, R.id.jefz_i, "PendingOrders", "" + (int) sum[12], ink);
            jefzCell(view, R.id.jefz_j_title, R.id.jefz_j, "Deposit", jefzMoney("", sum[13], currency, false), ink);
            jefzCell(view, R.id.jefz_k_title, R.id.jefz_k, "Withdraw", jefzMoney("", sum[14], currency, false), ink);
            int style = getSharedPreferences("jefz", MODE_PRIVATE).getInt("tableColor", 0);
            int[] palette = {0xFF9CA3AF, 0xFF2E86FF, 0xFF22C55E, 0xFFEF4444, 0xFFA855F7, 0xFFF5B301};
            int[] cells = {R.id.jefz_a_bg, R.id.jefz_b_bg, R.id.jefz_c_bg, R.id.jefz_d_bg, R.id.jefz_e_bg, R.id.jefz_f_bg,
                    R.id.jefz_g_bg, R.id.jefz_h_bg, R.id.jefz_i_bg, R.id.jefz_j_bg, R.id.jefz_k_bg};
            float hue = (android.os.SystemClock.elapsedRealtime() % 90000) / 250f;  // satu putaran warna 90 detik
            int color = style < palette.length ? palette[style]
                    : android.graphics.Color.HSVToColor(new float[]{hue, 0.75f, 1f});
            for (int cell : cells) view.setInt(cell, "setColorFilter", color);
            int[] heads = {R.id.jefz_a_head, R.id.jefz_b_head, R.id.jefz_c_head, R.id.jefz_d_head, R.id.jefz_e_head,
                    R.id.jefz_f_head, R.id.jefz_g_head, R.id.jefz_h_head, R.id.jefz_i_head, R.id.jefz_j_head, R.id.jefz_k_head};
            for (int head : heads) view.setInt(head, "setColorFilter", color);
            android.widget.RemoteViews small = new android.widget.RemoteViews(getPackageName(), R.layout.jefz_small);
            small.setImageViewBitmap(R.id.jefz_small, jefzText(jefzMoney("Floating ", total, currency, true), 15, true, ink));
            builder.setContentTitle(jefzMoney("Floating ", total, currency, true))
                    .setStyle(new android.app.Notification.DecoratedCustomViewStyle())
                    .setCustomContentView(small).setCustomBigContentView(view);
        }
        nm.notify(77, builder.build());
    }

    private void jefzCopyIndicator() {
        java.io.File drive = new java.io.File(container.getRootDir(), ".wine/drive_c");
        java.util.ArrayDeque<java.io.File> queue = new java.util.ArrayDeque<>();
        for (String name : new String[]{"Program Files", "Program Files (x86)", "users"}) queue.add(new java.io.File(drive, name));
        while (!queue.isEmpty()) {
            java.io.File[] list = queue.poll().listFiles();
            if (list == null) continue;
            for (java.io.File dir : list) {
                if (!dir.isDirectory() || java.nio.file.Files.isSymbolicLink(dir.toPath())) continue;
                if (!dir.getName().equals("MQL4") && !dir.getName().equals("MQL5")) { queue.add(dir); continue; }
                java.io.File target = new java.io.File(dir, "Indicators/JefzFloating." + (dir.getName().equals("MQL4") ? "mq4" : "mq5"));
                if (!target.getParentFile().isDirectory()) continue;
                jefzIndicators++;
                try (java.io.InputStream in = getAssets().open("JefzFloating.mq")) {
                    java.nio.file.Files.copy(in, target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (java.io.IOException ignored) {}
            }
        }
    }

    private android.graphics.drawable.GradientDrawable jefzShape(int fill, float dp) {
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setColor(fill);
        shape.setStroke(Math.max(1, (int) (1.5f * dp)), 0x80FFFFFF);
        shape.setCornerRadius(12 * dp);
        return shape;
    }

    private android.widget.TextView jefzChip(String label, float dp) {
        android.widget.TextView chip = new android.widget.TextView(this);
        chip.setTypeface(jefzFace(false));
        chip.setText(label);
        chip.setTextColor(-1);
        chip.setTextSize(label.length() > 2 ? 12 : 18);
        chip.setGravity(android.view.Gravity.CENTER);
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, jefzShape(0x66FFFFFF, dp));
        states.addState(new int[]{}, jefzShape(0x1AFFFFFF, dp));
        chip.setBackground(states);
        chip.setClickable(true);
        return chip;
    }

    private android.view.View jefzSlider(final boolean vertical, final float dp) {
        final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final float[] last = {0}, offset = {0};
        android.view.View slider = new android.view.View(this) {
            @Override
            protected void onDraw(android.graphics.Canvas canvas) {
                float w = getWidth(), h = getHeight(), r = Math.min(w, h) / 2, s = 6 * dp;
                float cx = w / 2, cy = h / 2;
                paint.setStyle(android.graphics.Paint.Style.FILL);
                paint.setColor(0x1AFFFFFF);
                canvas.drawRoundRect(0, 0, w, h, r, r, paint);
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(1.5f * dp);
                paint.setColor(0x80FFFFFF);
                canvas.drawRoundRect(dp, dp, w - dp, h - dp, r, r, paint);
                paint.setStrokeWidth(2 * dp);
                canvas.drawLines(vertical
                        ? new float[]{cx - s, r, cx, r - s, cx, r - s, cx + s, r,
                                      cx - s, h - r, cx, h - r + s, cx, h - r + s, cx + s, h - r}
                        : new float[]{r, cy - s, r - s, cy, r - s, cy, r, cy + s,
                                      w - r, cy - s, w - r + s, cy, w - r + s, cy, w - r, cy + s}, paint);
                paint.setStyle(android.graphics.Paint.Style.FILL);
                paint.setColor(0xB3FFFFFF);
                canvas.drawCircle(vertical ? cx : cx + offset[0], vertical ? cy + offset[0] : cy, r * 0.6f, paint);
            }
        };
        slider.setOnTouchListener((v, event) -> {
            float pos = vertical ? event.getY() : event.getX();
            float length = vertical ? v.getHeight() : v.getWidth();
            float range = Math.max(0, length / 2 - Math.min(v.getWidth(), v.getHeight()) / 2f);
            int action = event.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) last[0] = pos;
            else if (action == android.view.MotionEvent.ACTION_MOVE) {
                while (Math.abs(pos - last[0]) >= 16 * dp) {
                    boolean forward = pos > last[0];
                    last[0] += forward ? 16 * dp : -16 * dp;
                    com.winlator.xserver.Pointer.Button wheel = vertical
                            ? (forward ? com.winlator.xserver.Pointer.Button.BUTTON_SCROLL_DOWN
                                       : com.winlator.xserver.Pointer.Button.BUTTON_SCROLL_UP)
                            : (forward ? com.winlator.xserver.Pointer.Button.BUTTON_SCROLL_CLICK_RIGHT
                                       : com.winlator.xserver.Pointer.Button.BUTTON_SCROLL_CLICK_LEFT);
                    xServer.injectPointerButtonPress(wheel);
                    xServer.injectPointerButtonRelease(wheel);
                }
            }
            boolean active = action == android.view.MotionEvent.ACTION_DOWN || action == android.view.MotionEvent.ACTION_MOVE;
            offset[0] = active ? Math.max(-range, Math.min(range, pos - length / 2)) : 0;
            v.invalidate();
            return true;
        });
        return slider;
    }

    private android.view.View jefzJoystick(final float dp) {
        final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final float[] knob = {0, 0}, start = {0, 0}, range = {1};
        final boolean[] moved = {false};
        final long[] lastTap = {0};
        final android.os.Handler handler = new android.os.Handler();
        final Runnable click = () -> {
            xServer.injectPointerButtonPress(com.winlator.xserver.Pointer.Button.BUTTON_LEFT);
            xServerView.postDelayed(() -> xServer.injectPointerButtonRelease(com.winlator.xserver.Pointer.Button.BUTTON_LEFT), 60);
        };
        final Runnable[] move = new Runnable[1];
        move[0] = () -> {
            float x = knob[0] / range[0], y = knob[1] / range[0];
            if (moved[0]) xServer.injectPointerMoveDelta(Math.round(x * Math.abs(x) * 16), Math.round(y * Math.abs(y) * 16));
            handler.postDelayed(move[0], 16);
        };
        android.view.View stick = new android.view.View(this) {
            @Override
            protected void onDraw(android.graphics.Canvas canvas) {
                float r = Math.min(getWidth(), getHeight()) / 2f;
                paint.setStyle(android.graphics.Paint.Style.FILL);
                paint.setColor(0x1AFFFFFF);
                canvas.drawCircle(r, r, r - dp, paint);
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(1.5f * dp);
                paint.setColor(0x80FFFFFF);
                canvas.drawCircle(r, r, r - dp, paint);
                paint.setStyle(android.graphics.Paint.Style.FILL);
                paint.setColor(0xB3FFFFFF);
                canvas.drawCircle(r + knob[0], r + knob[1], r * 0.4f, paint);
            }
        };
        stick.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            float r = v.getWidth() / 2f;
            range[0] = r * 0.6f;
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                start[0] = event.getX();
                start[1] = event.getY();
                moved[0] = false;
                handler.post(move[0]);
            }
            else if (action == android.view.MotionEvent.ACTION_MOVE) {
                if (Math.hypot(event.getX() - start[0], event.getY() - start[1]) > 8 * dp) moved[0] = true;
                if (moved[0]) {
                    float x = event.getX() - r, y = event.getY() - r;
                    float scale = Math.min(1, range[0] / Math.max(1, (float) Math.hypot(x, y)));
                    knob[0] = x * scale;
                    knob[1] = y * scale;
                }
            }
            else {
                handler.removeCallbacks(move[0]);
                knob[0] = knob[1] = 0;
                if (!moved[0] && action == android.view.MotionEvent.ACTION_UP) {
                    if (event.getEventTime() - lastTap[0] < 300) {  // ketuk 2x: klik kanan
                        handler.removeCallbacks(click);
                        lastTap[0] = 0;
                        jefzAction("Kanan");
                    }
                    else {  // ketuk 1x: klik kiri (OK/Enter)
                        lastTap[0] = event.getEventTime();
                        handler.postDelayed(click, 300);
                    }
                }
            }
            v.invalidate();
            return true;
        });
        return stick;
    }

    private void jefzToggleToolbar() {
        if (jefzBar != null) {
            jefzBar.setVisibility(jefzBar.getVisibility() == android.view.View.VISIBLE
                    ? android.view.View.GONE : android.view.View.VISIBLE);
            return;
        }
        final float dp = getResources().getDisplayMetrics().density;
        android.view.View decor = findViewById(android.R.id.content);
        int width = decor.getWidth(), height = decor.getHeight();
        int side = Math.max((int) (96 * dp), (width - height * xServer.screenInfo.width / xServer.screenInfo.height) / 2);
        int gap = (int) (3 * dp);
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);

        android.widget.GridLayout grid = new android.widget.GridLayout(this);
        grid.setColumnCount(2);
        String[] names = {"Kanan", "Tab", "Salin", "Tempel", "Potong", "Semua", "\u21b6", "\u21b7", "\u232b", "Del",
                "Aplikasi", "\u2328", "\u2715"};
        for (String name : names) {
            android.widget.TextView chip = jefzChip(name, dp);
            chip.setOnClickListener(v -> jefzAction(name));
            android.widget.GridLayout.LayoutParams params = new android.widget.GridLayout.LayoutParams();
            params.width = Math.min((int) (60 * dp), side / 2 - 2 * gap);
            params.height = Math.min((int) (46 * dp), height / 7 - 2 * gap);
            params.setMargins(gap, gap, gap, gap);
            grid.addView(chip, params);
        }
        android.widget.FrameLayout left = new android.widget.FrameLayout(this);
        left.addView(grid, new android.widget.FrameLayout.LayoutParams(-2, -2, android.view.Gravity.CENTER));
        root.addView(left, new android.widget.FrameLayout.LayoutParams(side, -1, android.view.Gravity.START));

        android.widget.LinearLayout right = new android.widget.LinearLayout(this);
        right.setOrientation(android.widget.LinearLayout.VERTICAL);
        right.setGravity(android.view.Gravity.CENTER);
        right.addView(jefzSlider(true, dp), new android.widget.LinearLayout.LayoutParams(
                (int) (44 * dp), Math.min((int) (210 * dp), height * 3 / 5)));
        android.widget.LinearLayout.LayoutParams across = new android.widget.LinearLayout.LayoutParams(
                Math.min((int) (92 * dp), side - 2 * gap), Math.min((int) (92 * dp), side - 2 * gap));
        across.topMargin = (int) (18 * dp);
        right.addView(jefzJoystick(dp), across);
        root.addView(right, new android.widget.FrameLayout.LayoutParams(side, -1, android.view.Gravity.END));
        addContentView(root, new android.view.ViewGroup.LayoutParams(-1, -1));
        jefzBar = root;
    }

    private void jefzStatusBar() {
        android.view.View decor = getWindow().getDecorView();
        decor.setOnSystemUiVisibilityChangeListener(null);
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().setStatusBarColor(android.graphics.Color.BLACK);
        decor.setSystemUiVisibility(android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    private void jefzPushClipboard(String text) {
        try {
            java.io.File dir = new java.io.File(container.getRootDir(), ".wine/drive_c/windows/temp");
            java.io.File temp = new java.io.File(dir, "jefz_paste.tmp");
            java.nio.file.Files.write(temp.toPath(), text.replace("\r\n", "\n").replace("\n", "\r\n").getBytes("UTF-8"));
            temp.renameTo(new java.io.File(dir, "jefz_paste.txt"));
        } catch (Exception ignored) {}
    }

    private android.widget.LinearLayout jefzTaskbar, jefzStart;
    private android.view.View jefzCursor;
    private long jefzTaskShown;
    private android.renderscript.RenderScript jefzRs;
    private android.widget.TextView jefzTip;
    private android.view.View jefzHovered;
    private boolean jefzHiding;

    private android.widget.LinearLayout jefzGlass(int orientation, final float radius) {
        android.widget.LinearLayout panel = new android.widget.LinearLayout(this);
        panel.setOrientation(orientation);
        panel.setBackgroundColor(0xF00A0D14);
        panel.setClickable(true);
        panel.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(android.view.View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        panel.setClipToOutline(true);
        return panel;
    }

    private android.graphics.Bitmap jefzGlyph(int kind) {  // ikon buatan sendiri
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(bitmap);
        android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        if (kind == 0) {
            paint.setShader(new android.graphics.LinearGradient(0, 0, 96, 96, 0xFF22D3EE, 0xFF6366F1,
                    android.graphics.Shader.TileMode.CLAMP));
            canvas.drawCircle(48, 48, 42, paint);
            paint.setShader(null);
            paint.setColor(-1);
            paint.setTextSize(54);
            paint.setTypeface(jefzFace(true));
            paint.setTextAlign(android.graphics.Paint.Align.CENTER);
            canvas.drawText("J", 48, 67, paint);
        }
        else if (kind == 1) {
            paint.setColor(0xFFD99A1E);
            canvas.drawRoundRect(8, 16, 48, 44, 8, 8, paint);
            canvas.drawRoundRect(8, 26, 88, 80, 8, 8, paint);
            paint.setColor(0xFFFFC94D);
            canvas.drawRoundRect(8, 38, 88, 80, 8, 8, paint);
        }
        else if (kind == 2) {
            paint.setColor(0xFFCBD5E1);
            for (int i = 0; i < 8; i++) {
                canvas.save();
                canvas.rotate(i * 45, 48, 48);
                canvas.drawRoundRect(41, 8, 55, 30, 5, 5, paint);
                canvas.restore();
            }
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(16);
            canvas.drawCircle(48, 48, 23, paint);
        }
        else {
            paint.setColor(-1);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(8);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            canvas.drawArc(20, 22, 76, 78, -55, 290, false, paint);
            canvas.drawLine(48, 14, 48, 44, paint);
        }
        return bitmap;
    }

    private java.util.LinkedHashMap<String, String> jefzApps() {
        java.util.LinkedHashMap<String, String> apps = new java.util.LinkedHashMap<>();
        apps.put("File Manager", "C:\\windows\\wfm.exe");
        for (String dir : new String[]{"Program Files", "Program Files (x86)"}) {
            java.io.File[] folders = new java.io.File(container.getRootDir(), ".wine/drive_c/" + dir).listFiles();
            if (folders != null) for (java.io.File folder : folders)
                for (String exe : new String[]{"terminal64.exe", "terminal.exe", "metaeditor64.exe", "metaeditor.exe"})
                    if (new java.io.File(folder, exe).isFile())
                        apps.put((exe.startsWith("meta") ? "Editor " : "") + folder.getName(),
                                "C:\\" + dir + "\\" + folder.getName() + "\\" + exe);
        }
        return apps;
    }

    private android.graphics.Bitmap jefzIcon(String path) {
        if (path.endsWith("wfm.exe")) return jefzGlyph(1);
        android.graphics.Bitmap icon = null;
        try {
            icon = com.winlator.win32.PEParser.extractIcon(new java.io.File(container.getRootDir(),
                    ".wine/drive_c/" + path.substring(3).replace('\\', '/')));
        } catch (Exception ignored) {}
        return icon != null ? icon : jefzGlyph(0);
    }

    private android.view.View jefzTile(android.graphics.Bitmap icon, String label, int mark, Runnable action) {
        float dp = getResources().getDisplayMetrics().density;
        android.widget.LinearLayout tile = new android.widget.LinearLayout(this);
        tile.setOrientation(android.widget.LinearLayout.VERTICAL);
        tile.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        if (label == null) tile.setPadding((int) (5 * dp), (int) (2 * dp), (int) (5 * dp), (int) (2 * dp));
        else tile.setPadding((int) (6 * dp), (int) (6 * dp), (int) (6 * dp), (int) (3 * dp));
        tile.setClipToPadding(false);  // ikon boleh membesar saat disorot
        final android.widget.ImageView image = new android.widget.ImageView(this);
        image.setImageBitmap(icon);
        int size = (int) ((label == null ? 16 : 32) * dp);
        tile.addView(image, new android.widget.LinearLayout.LayoutParams(size, size));
        if (label == null) {
            android.view.View line = new android.view.View(this);
            line.setBackgroundColor(mark);
            android.widget.LinearLayout.LayoutParams params = new android.widget.LinearLayout.LayoutParams((int) (10 * dp), (int) (2 * dp));
            params.topMargin = (int) (1 * dp);
            tile.addView(line, params);
        }
        else {
            android.widget.TextView text = new android.widget.TextView(this);
            text.setTypeface(jefzFace(false));
            text.setText(label);
            text.setTextColor(-1);
            text.setTextSize(11);
            text.setSingleLine(true);
            text.setEllipsize(android.text.TextUtils.TruncateAt.END);
            text.setGravity(android.view.Gravity.CENTER);
            tile.addView(text, new android.widget.LinearLayout.LayoutParams((int) (74 * dp), -2));
        }
        tile.setTag(label);
        tile.setBackground(jefzStates(dp));
        tile.setOnClickListener(v -> {
            float scale = v.isHovered() ? 1.25f : 1f;
            image.setScaleX(0.7f);
            image.setScaleY(0.7f);
            image.animate().scaleX(scale).scaleY(scale).setDuration(180).start();
            action.run();
        });
        return tile;
    }

    private android.view.View jefzNamed(android.view.View tile, String name) {  // nama yang muncul saat disorot
        tile.setTag(name);
        return tile;
    }

    private android.graphics.drawable.Drawable jefzStates(float dp) {
        android.graphics.drawable.GradientDrawable pressed = new android.graphics.drawable.GradientDrawable();
        pressed.setColor(0x4DFFFFFF);
        pressed.setCornerRadius(5 * dp);
        android.graphics.drawable.GradientDrawable hovered = new android.graphics.drawable.GradientDrawable();
        hovered.setColor(0x2EFFFFFF);
        hovered.setCornerRadius(5 * dp);
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        states.addState(new int[]{android.R.attr.state_hovered}, hovered);
        states.addState(new int[]{}, new android.graphics.drawable.ColorDrawable(0));
        states.setEnterFadeDuration(100);
        states.setExitFadeDuration(160);
        return states;
    }

    private void jefzBuildTaskbar() {
        final float dp = getResources().getDisplayMetrics().density;
        jefzTaskbar = jefzGlass(android.widget.LinearLayout.HORIZONTAL, 0);
        jefzStart = jefzGlass(android.widget.LinearLayout.VERTICAL, 12 * dp);
        int bottom = android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL;
        addContentView(jefzTaskbar, new android.widget.FrameLayout.LayoutParams(-1, (int) (23 * dp), bottom));
        android.widget.FrameLayout.LayoutParams menu = new android.widget.FrameLayout.LayoutParams((int) (440 * dp), -2, bottom);
        menu.bottomMargin = (int) (29 * dp);
        addContentView(jefzStart, menu);
        jefzTaskbar.setVisibility(android.view.View.GONE);
        jefzStart.setVisibility(android.view.View.GONE);

        android.view.View handle = new android.view.View(this);
        handle.setBackground(new android.graphics.drawable.InsetDrawable(jefzShape(0x66FFFFFF, dp), 0, (int) (11 * dp), 0, 0));
        handle.setOnClickListener(v -> {
            jefzShowTaskbar();
            jefzTaskShown += 2000;  // dibuka pakai jari: beri waktu memilih ikon
        });
        addContentView(handle, new android.widget.FrameLayout.LayoutParams((int) (110 * dp), (int) (16 * dp), bottom));
        jefzTaskbar.bringToFront();

        jefzTip = new android.widget.TextView(this);
        jefzTip.setTypeface(jefzFace(false));
        jefzTip.setTextColor(-1);
        jefzTip.setTextSize(11);
        jefzTip.setSingleLine(true);
        jefzTip.setPadding((int) (8 * dp), (int) (3 * dp), (int) (8 * dp), (int) (3 * dp));
        jefzTip.setBackground(jefzShape(0xF2101522, dp));
        addContentView(jefzTip, new android.widget.FrameLayout.LayoutParams(-2, -2));
        jefzTip.setVisibility(android.view.View.GONE);

        // panah kursor di atas taskbar (kursor Windows tertutup oleh tampilan Android)
        final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final android.graphics.Path arrow = new android.graphics.Path();
        float u = dp;
        arrow.lineTo(0, 17 * u); arrow.lineTo(4 * u, 13 * u); arrow.lineTo(7 * u, 19 * u);
        arrow.lineTo(10 * u, 18 * u); arrow.lineTo(7 * u, 12 * u); arrow.lineTo(12 * u, 12 * u); arrow.close();
        jefzCursor = new android.view.View(this) {
            @Override
            protected void onDraw(android.graphics.Canvas canvas) {
                paint.setStyle(android.graphics.Paint.Style.FILL);
                paint.setColor(-1);
                canvas.drawPath(arrow, paint);
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setColor(0xFF000000);
                canvas.drawPath(arrow, paint);
            }
        };
        addContentView(jefzCursor, new android.widget.FrameLayout.LayoutParams((int) (16 * dp), (int) (22 * dp)));

        com.winlator.xserver.XServer.jefzClickHook = (x, y) -> {
            float[] at = jefzMap(x, y);
            android.view.View hit = jefzHit(jefzStart, at[0], at[1]);
            if (hit == null) hit = jefzHit(jefzTaskbar, at[0], at[1]);
            if (hit == null) {  // klik di luar: tutup TaskBar, klik tetap diteruskan ke Windows
                if (jefzTaskbar.getVisibility() == android.view.View.VISIBLE) runOnUiThread(this::jefzHideTaskbar);
                return false;
            }
            final android.view.View target = hit;
            runOnUiThread(() -> target.performClick());
            return true;
        };

        final android.os.Handler handler = new android.os.Handler();
        final int[] ticks = {0};
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) return;
                int x = xServer.pointer.getX(), y = xServer.pointer.getY(), height = xServer.screenInfo.height;
                if (y >= height - 3) jefzShowTaskbar();
                android.view.View hit = null;
                if (jefzTaskbar.getVisibility() == android.view.View.VISIBLE && !jefzHiding) {
                    long now = android.os.SystemClock.uptimeMillis();
                    boolean open = jefzStart.getVisibility() == android.view.View.VISIBLE;
                    float[] at = jefzMap(x, y);
                    hit = jefzHit(jefzStart, at[0], at[1]);
                    if (hit == null) hit = jefzHit(jefzTaskbar, at[0], at[1]);
                    if (open || hit != null) jefzTaskShown = Math.max(jefzTaskShown, now);
                    if (now - jefzTaskShown > 600) {
                        jefzHideTaskbar();
                        hit = null;
                    }
                    else if (ticks[0]++ % 4 == 0) {
                        jefzBlur(jefzTaskbar);
                        if (open) jefzBlur(jefzStart);
                    }
                    int[] origin = new int[2];
                    ((android.view.View) jefzCursor.getParent()).getLocationInWindow(origin);
                    jefzCursor.setTranslationX(at[0] - origin[0]);
                    jefzCursor.setTranslationY(at[1] - origin[1]);
                }
                jefzHover(hit);
                jefzCursor.setVisibility(hit != null ? android.view.View.VISIBLE : android.view.View.GONE);
                if (hit != null) jefzCursor.bringToFront();
                handler.postDelayed(this, 30);
            }
        });
    }

    private float[] jefzMap(int x, int y) {
        float sw = xServer.screenInfo.width, sh = xServer.screenInfo.height;
        float scale = Math.min(xServerView.getWidth() / sw, xServerView.getHeight() / sh);
        int[] at = new int[2];
        xServerView.getLocationInWindow(at);
        return new float[]{at[0] + (xServerView.getWidth() - sw * scale) / 2 + x * scale,
                at[1] + (xServerView.getHeight() - sh * scale) / 2 + y * scale};
    }

    private android.view.View jefzHit(android.view.View view, float x, float y) {
        if (view.getVisibility() != android.view.View.VISIBLE) return null;
        int[] at = new int[2];
        view.getLocationInWindow(at);
        if (x < at[0] || y < at[1] || x >= at[0] + view.getWidth() || y >= at[1] + view.getHeight()) return null;
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                android.view.View hit = jefzHit(group.getChildAt(i), x, y);
                if (hit != null) return hit;
            }
        }
        return view.isClickable() ? view : null;
    }

    // lebar dan posisi mengikuti layar Windows, bukan layar HP (width 0 = selebar layar Windows)
    private void jefzPlace(android.view.View view, int width, int gap) {
        float[] a = jefzMap(0, 0), b = jefzMap(xServer.screenInfo.width, xServer.screenInfo.height);
        android.view.View parent = (android.view.View) view.getParent();
        int[] origin = new int[2];
        parent.getLocationInWindow(origin);
        android.widget.FrameLayout.LayoutParams params = (android.widget.FrameLayout.LayoutParams) view.getLayoutParams();
        int screen = Math.round(b[0] - a[0]);
        if (screen <= 0) return;  // layar Windows belum siap
        params.width = width <= 0 ? screen : Math.min(width, screen);
        params.gravity = android.view.Gravity.BOTTOM | android.view.Gravity.LEFT;
        params.leftMargin = Math.round(a[0] - origin[0]) + (screen - params.width) / 2;
        params.bottomMargin = Math.max(0, Math.round(origin[1] + parent.getHeight() - b[1])) + gap;
        view.setLayoutParams(params);
    }

    private void jefzSlideIn(android.view.View view) {
        view.animate().cancel();
        view.setAlpha(0);
        view.setTranslationY(14 * getResources().getDisplayMetrics().density);
        view.setVisibility(android.view.View.VISIBLE);
        view.animate().alpha(1).translationY(0).setDuration(180)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }

    private void jefzHideTaskbar() {
        if (jefzTaskbar.getVisibility() != android.view.View.VISIBLE || jefzHiding) return;
        jefzHiding = true;
        jefzHover(null);
        jefzCloseMenu();
        jefzTaskbar.animate().cancel();
        jefzTaskbar.animate().alpha(0).translationY(jefzTaskbar.getHeight()).setDuration(140).withEndAction(() -> {
            jefzTaskbar.setVisibility(android.view.View.GONE);
            jefzHiding = false;
        }).start();
    }

    private void jefzZoom(android.view.View tile, float scale) {
        if (tile.getTag() == null) return;  // hanya ikon yang membesar
        ((android.view.ViewGroup) tile).getChildAt(0).animate().scaleX(scale).scaleY(scale).setDuration(150)
                .setInterpolator(new android.view.animation.OvershootInterpolator()).start();
    }

    private void jefzHover(android.view.View view) {
        if (view == jefzHovered) return;
        if (jefzHovered != null) {
            jefzHovered.setHovered(false);
            jefzZoom(jefzHovered, 1f);
        }
        jefzHovered = view;
        if (view != null) {
            view.setHovered(true);
            jefzZoom(view, 1.25f);
        }
        boolean shown = jefzTip.getVisibility() == android.view.View.VISIBLE;
        jefzTip.animate().cancel();
        if (view == null || view.getTag() == null) {
            if (shown) jefzTip.animate().alpha(0).setDuration(100)
                    .withEndAction(() -> jefzTip.setVisibility(android.view.View.GONE)).start();
            return;
        }
        float dp = getResources().getDisplayMetrics().density;
        jefzTip.setText((String) view.getTag());
        jefzTip.measure(0, 0);
        int[] at = new int[2], origin = new int[2];
        view.getLocationInWindow(at);
        ((android.view.View) jefzTip.getParent()).getLocationInWindow(origin);
        float[] a = jefzMap(0, 0), b = jefzMap(xServer.screenInfo.width, xServer.screenInfo.height);
        float x = at[0] + view.getWidth() / 2f - jefzTip.getMeasuredWidth() / 2f;
        x = Math.max(a[0], Math.min(x, b[0] - jefzTip.getMeasuredWidth())) - origin[0];
        float y = at[1] - jefzTip.getMeasuredHeight() - 4 * dp - origin[1];
        if (!shown) {
            jefzTip.setAlpha(0);
            jefzTip.setTranslationX(x);
            jefzTip.setTranslationY(y + 6 * dp);
            jefzTip.setVisibility(android.view.View.VISIBLE);
        }
        jefzTip.bringToFront();
        jefzTip.animate().alpha(1).translationX(x).translationY(y).setDuration(150)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }

    private void jefzShowTaskbar() {
        jefzTaskShown = android.os.SystemClock.uptimeMillis();
        if (jefzTaskbar.getVisibility() == android.view.View.VISIBLE && !jefzHiding) return;
        jefzHiding = false;
        jefzTaskbar.animate().cancel();
        float dp = getResources().getDisplayMetrics().density;
        jefzTaskbar.removeAllViews();
        android.widget.LinearLayout center = new android.widget.LinearLayout(this);
        center.addView(jefzNamed(jefzTile(jefzGlyph(0), null, 0, this::jefzToggleStart), "Start"));
        java.util.ArrayList<com.winlator.xserver.Window> windows = new java.util.ArrayList<>();
        try { jefzCollect(xServer.windowManager.rootWindow, windows); } catch (Exception ignored) {}
        for (java.util.Map.Entry<String, String> app : jefzApps().entrySet()) {
            final String path = app.getValue();
            String exe = path.substring(path.lastIndexOf('\\') + 1);
            com.winlator.xserver.Window running = null;
            for (com.winlator.xserver.Window window : windows)
                if (window.getClassName().equalsIgnoreCase(exe)) running = window;
            final com.winlator.xserver.Window open = running;
            if (open != null) windows.remove(open);
            center.addView(jefzNamed(jefzTile(jefzIcon(path), null, open != null ? 0xFF60A5FA : 0, () -> {
                if (open != null) winHandler.bringToFront(open.getClassName(), open.getHandle());
                else winHandler.exec(path, "");
            }), app.getKey()));
        }
        for (com.winlator.xserver.Window window : windows) {
            android.graphics.Bitmap icon = xServer.pixmapManager.getWindowIcon(window);
            center.addView(jefzNamed(jefzTile(icon != null ? icon : jefzGlyph(0), null, 0xFF94A3B8,
                    () -> winHandler.bringToFront(window.getClassName(), window.getHandle())),
                    window.getName().isEmpty() ? window.getClassName() : window.getName()));
        }
        jefzTaskbar.addView(new android.view.View(this), new android.widget.LinearLayout.LayoutParams(0, 1, 1));
        jefzTaskbar.addView(center);
        android.widget.TextClock clock = new android.widget.TextClock(this);
        clock.setTypeface(jefzFace(false));
        clock.setFormat24Hour("HH:mm\ndd/MM/yyyy");
        clock.setFormat12Hour("HH:mm\ndd/MM/yyyy");
        clock.setTextColor(-1);
        clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 8);
        clock.setIncludeFontPadding(false);
        clock.setGravity(android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL);
        clock.setPadding(0, 0, (int) (8 * dp), 0);
        jefzTaskbar.addView(clock, new android.widget.LinearLayout.LayoutParams(0, -1, 1));
        jefzPlace(jefzTaskbar, 0, 0);
        jefzSlideIn(jefzTaskbar);
    }

    private void jefzCollect(com.winlator.xserver.Window window, java.util.ArrayList<com.winlator.xserver.Window> result) {
        if (!window.isRenderable()) return;
        if ((window != xServer.windowManager.rootWindow && !window.isDesktopWindow() && !window.getName().isEmpty())
                || window.isSurface()) result.add(window);
        for (com.winlator.xserver.Window child : window.getChildren()) jefzCollect(child, result);
    }

    private boolean jefzAllApps;

    private int jefzAccent() {
        int[] colors = {0xFF0078D7, 0xFF00897B, 0xFF2E7D32, 0xFFD13438, 0xFF7E57C2, 0xFFE67E22};
        return colors[getSharedPreferences("jefz", MODE_PRIVATE).getInt("accent", 0)];
    }

    private android.widget.TextView jefzTitle(String value, float sp, int color) {
        android.widget.TextView text = new android.widget.TextView(this);
        text.setText(value);
        text.setTextSize(sp);
        text.setTextColor(color);
        text.setTypeface(jefzFace(false));
        return text;
    }

    private void jefzFull() {  // Start memenuhi layar Windows di atas TaskBar
        float dp = getResources().getDisplayMetrics().density;
        jefzPlace(jefzStart, 0, (int) (23 * dp));
        float[] a = jefzMap(0, 0), b = jefzMap(xServer.screenInfo.width, xServer.screenInfo.height);
        jefzStart.getLayoutParams().height = Math.round(b[1] - a[1]) - (int) (23 * dp);
        jefzStart.requestLayout();
    }

    private android.view.View jefzBox(android.graphics.Bitmap icon, String name, boolean row, int width, int order, final Runnable action) {
        float dp = getResources().getDisplayMetrics().density;
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        android.widget.ImageView image = new android.widget.ImageView(this);
        image.setImageBitmap(icon);
        android.widget.TextView text = jefzTitle(name, row ? 13 : 10, -1);
        text.setSingleLine(true);
        text.setEllipsize(android.text.TextUtils.TruncateAt.END);
        int size = (int) (28 * dp);
        android.widget.FrameLayout.LayoutParams label = new android.widget.FrameLayout.LayoutParams(-2, -2,
                android.view.Gravity.LEFT | (row ? android.view.Gravity.CENTER_VERTICAL : android.view.Gravity.BOTTOM));
        if (row) {
            image.setBackgroundColor(jefzAccent());
            image.setPadding((int) (4 * dp), (int) (4 * dp), (int) (4 * dp), (int) (4 * dp));
            label.leftMargin = (int) (38 * dp);
        }
        else {
            box.setBackgroundColor(jefzAccent());
            label.setMargins((int) (6 * dp), 0, (int) (6 * dp), (int) (4 * dp));
        }
        box.addView(image, new android.widget.FrameLayout.LayoutParams(size, size,
                row ? android.view.Gravity.LEFT | android.view.Gravity.CENTER_VERTICAL : android.view.Gravity.CENTER));
        box.addView(text, label);
        android.widget.GridLayout.LayoutParams params = new android.widget.GridLayout.LayoutParams();
        params.width = width - (int) (4 * dp);
        params.height = (int) ((row ? 32 : 70) * dp);
        params.setMargins((int) (2 * dp), (int) (2 * dp), (int) (2 * dp), (int) (2 * dp));
        box.setLayoutParams(params);
        box.setForeground(jefzStates(dp));
        box.setTag(name);
        box.setOnClickListener(v -> action.run());
        box.setAlpha(0);
        box.setTranslationX(24 * dp);
        box.animate().alpha(1).translationX(0).setStartDelay(order * 18L).setDuration(180).start();
        return box;
    }

    private void jefzFill(android.widget.GridLayout grid, String query) {
        grid.removeAllViews();
        float dp = getResources().getDisplayMetrics().density;
        boolean list = jefzAllApps || !query.isEmpty();
        int columns = list ? 1 : 6;
        grid.setColumnCount(columns);
        float[] a = jefzMap(0, 0), b = jefzMap(xServer.screenInfo.width, xServer.screenInfo.height);
        int width = (int) ((b[0] - a[0] - 20 * dp) / columns);
        java.util.Map<String, String> apps = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        apps.putAll(jefzApps());
        String letter = "";
        int n = 0;
        for (java.util.Map.Entry<String, String> app : apps.entrySet()) {
            if (!app.getKey().toLowerCase().contains(query.toLowerCase())) continue;
            final String path = app.getValue();
            String first = app.getKey().substring(0, 1).toUpperCase();
            if (list && !first.equals(letter)) {
                letter = first;
                grid.addView(jefzTitle(first, 16, jefzAccent()));
            }
            grid.addView(jefzBox(jefzIcon(path), app.getKey(), list, width, n++, () -> {
                winHandler.exec(path, "");
                jefzCloseMenu();
            }));
        }
        if (!list) {
            grid.addView(jefzBox(jefzGlyph(2), "Settings", false, width, n++, () -> jefzSettings(false)));
            grid.addView(jefzBox(jefzGlyph(3), "Shut down", false, width, n, () -> {
                jefzNoRevive = true;
                JefzRestart.arm(this, false);
                exit();
            }));
        }
    }

    private void jefzToggleStart() {
        if (jefzStart.getVisibility() == android.view.View.VISIBLE) {
            jefzCloseMenu();
            return;
        }
        jefzAllApps = false;
        jefzFillStart();
        jefzFull();
        jefzSlideIn(jefzStart);
    }

    private void jefzCloseMenu() {
        jefzHideKeyboard();
        jefzStart.setVisibility(android.view.View.GONE);
    }

    private void jefzHideKeyboard() {
        android.view.View focus = jefzStart.findFocus();
        if (focus != null) ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(focus.getWindowToken(), 0);
    }

    private void jefzFillStart() {
        jefzHideKeyboard();
        float dp = getResources().getDisplayMetrics().density;
        int pad = (int) (10 * dp);
        jefzStart.removeAllViews();
        jefzStart.setPadding(pad, pad / 2, pad, pad / 2);
        android.widget.LinearLayout head = new android.widget.LinearLayout(this);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        head.addView(jefzTitle(jefzAllApps ? "Semua aplikasi" : "Start", 20, -1),
                new android.widget.LinearLayout.LayoutParams(0, -2, 1));
        final android.widget.EditText search = new android.widget.EditText(this);
        search.setTypeface(jefzFace(false));
        search.setHint("Cari aplikasi");
        search.setSingleLine(true);
        search.setTextSize(12);
        search.setTextColor(-1);
        search.setHintTextColor(0x99FFFFFF);
        search.setBackground(jefzShape(0x33000000, dp));
        search.setPadding(pad, pad / 3, pad, pad / 3);
        search.setOnClickListener(v -> {
            search.requestFocus();
            ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(search, 0);
        });
        head.addView(search, new android.widget.LinearLayout.LayoutParams((int) (180 * dp), -2));
        android.widget.TextView other = jefzTitle(jefzAllApps ? "\u2039 Start" : "Semua app \u203a", 13, -1);
        other.setPadding(pad, pad / 2, pad, pad / 2);
        other.setBackground(jefzStates(dp));
        other.setOnClickListener(v -> {
            jefzAllApps = !jefzAllApps;
            jefzFillStart();
        });
        head.addView(other);
        jefzStart.addView(head);
        final android.widget.GridLayout grid = new android.widget.GridLayout(this);
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(grid);
        jefzStart.addView(scroll, new android.widget.LinearLayout.LayoutParams(-1, 0, 1));
        jefzFill(grid, "");
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { jefzFill(grid, s.toString()); }
            @Override public void afterTextChanged(android.text.Editable s) {}
        });
    }

    // ---------- Settings satu halaman, gaya sama dengan Start ----------
    private android.widget.LinearLayout jefzPage(float dp) {
        jefzHideKeyboard();
        jefzStart.removeAllViews();
        int pad = (int) (8 * dp);
        jefzStart.setPadding(pad, pad, pad, pad);
        jefzStart.addView(jefzRow("\u2039  SETTINGS", () -> "", this::jefzFillStart));
        android.widget.LinearLayout list = new android.widget.LinearLayout(this);
        list.setOrientation(android.widget.LinearLayout.VERTICAL);
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(list);
        jefzStart.addView(scroll, new android.widget.LinearLayout.LayoutParams(-1, 0, 1));
        return list;
    }

    private android.view.View jefzRow(String label, final java.util.function.Supplier<String> value, final Runnable action) {
        final float dp = getResources().getDisplayMetrics().density;
        final android.widget.LinearLayout row = new android.widget.LinearLayout(this);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding((int) (10 * dp), (int) (6 * dp), (int) (10 * dp), (int) (6 * dp));
        row.addView(jefzTitle(label, 13, -1), new android.widget.LinearLayout.LayoutParams(0, -2, 1));
        final android.widget.TextView state = jefzTitle("", 12, 0xFFBBBBBB);
        row.addView(state);
        final android.widget.FrameLayout track = new android.widget.FrameLayout(this);
        final android.view.View knob = new android.view.View(this);
        android.graphics.drawable.GradientDrawable dot = new android.graphics.drawable.GradientDrawable();
        dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        dot.setColor(-1);
        knob.setBackground(dot);
        android.widget.FrameLayout.LayoutParams at = new android.widget.FrameLayout.LayoutParams(
                (int) (10 * dp), (int) (10 * dp), android.view.Gravity.LEFT | android.view.Gravity.CENTER_VERTICAL);
        at.leftMargin = (int) (4 * dp);
        track.addView(knob, at);
        row.addView(track, new android.widget.LinearLayout.LayoutParams((int) (36 * dp), (int) (18 * dp)));
        final Runnable draw = () -> {
            String now = value.get();
            boolean toggle = now.equals("aktif") || now.equals("mati"), on = now.equals("aktif");
            track.setVisibility(toggle ? android.view.View.VISIBLE : android.view.View.GONE);
            state.setText(toggle ? (on ? "Aktif   " : "Mati   ") : now);
            android.graphics.drawable.GradientDrawable back = new android.graphics.drawable.GradientDrawable();
            back.setCornerRadius(9 * dp);
            back.setColor(on ? jefzAccent() : 0);
            back.setStroke((int) (2 * dp), on ? jefzAccent() : 0xFFBBBBBB);
            track.setBackground(back);
            knob.animate().translationX(on ? 18 * dp : 0).setDuration(150).start();
        };
        draw.run();
        row.setBackground(jefzStates(dp));
        row.setOnClickListener(v -> {
            action.run();
            draw.run();
        });
        return row;
    }

    private android.widget.EditText jefzPinField(String hint, float dp) {
        final android.widget.EditText input = new android.widget.EditText(this);
        input.setTypeface(jefzFace(false));
        input.setHint(hint);
        input.setSingleLine(true);
        input.setTextSize(13);
        input.setTextColor(-1);
        input.setHintTextColor(0x99FFFFFF);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setTypeface(jefzFace(false));  // kolom password kembali ke monospace tanpa ini
        input.setBackground(jefzShape(0x33000000, dp));
        input.setPadding((int) (12 * dp), (int) (6 * dp), (int) (12 * dp), (int) (6 * dp));
        input.setOnClickListener(v -> {  // klik kursor juga memunculkan keyboard
            input.requestFocus();
            ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(input, 0);
        });
        return input;
    }

    private String jefzOnOff(String key) {
        return getSharedPreferences("jefz", MODE_PRIVATE).getBoolean(key, false) ? "aktif" : "mati";
    }

    private void jefzFlip(String key) {
        android.content.SharedPreferences prefs = getSharedPreferences("jefz", MODE_PRIVATE);
        prefs.edit().putBoolean(key, !prefs.getBoolean(key, false)).apply();
    }

    private void jefzSettings(boolean unlocked) {
        final float dp = getResources().getDisplayMetrics().density;
        final android.content.SharedPreferences prefs = getSharedPreferences("jefz", MODE_PRIVATE);
        final String pin = prefs.getString("pin", "");
        android.widget.LinearLayout list = jefzPage(dp);
        if (!unlocked && !pin.isEmpty()) {  // PIN tetap diminta seperti layar Settings lama
            final android.widget.EditText input = jefzPinField("PIN / Password", dp);
            list.addView(input, new android.widget.LinearLayout.LayoutParams(-1, -2));
            list.addView(jefzRow("Masuk", () -> "\u203a", () -> {
                if (BootActivity.hash(input.getText().toString()).equals(pin)) jefzSettings(true);
                else input.setError("PIN salah");
            }));
            return;
        }
        final String[] autos = {"Tidak ada", "MT4", "MT5", "MT4 dan MT5"};
        final String[] colors = {"Abu", "Biru", "Hijau", "Merah", "Ungu", "Emas", "Gradasi otomatis"};
        list.addView(jefzRow("Auto-buka", () -> autos[prefs.getInt("auto", 0)],
                () -> prefs.edit().putInt("auto", (prefs.getInt("auto", 0) + 1) % 4).apply()));
        list.addView(jefzRow("Restart otomatis MT", () -> jefzOnOff("restart"), () -> jefzFlip("restart")));
        list.addView(jefzRow("File Manager saat boot", () -> jefzOnOff("filemanager"), () -> jefzFlip("filemanager")));
        list.addView(jefzRow("Ganti wallpaper", () -> "\u203a", () -> {
            jefzHideTaskbar();
            startActivity(new android.content.Intent(this, BootActivity.class).putExtra("wallpaper", true));
        }));
        list.addView(jefzRow("PIN/Password", () -> prefs.getString("pin", "").isEmpty() ? "tidak ada" : "diatur",
                this::jefzPinForm));
        list.addView(jefzRow("Buka otomatis jika tertutup", () -> jefzOnOff("revive"), () -> {
            jefzFlip("revive");
            if (prefs.getBoolean("revive", false) && !android.provider.Settings.canDrawOverlays(this))
                startActivity(new android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        android.net.Uri.parse("package:" + getPackageName())));
        }));
        final String[] accents = {"Biru", "Toska", "Hijau", "Merah", "Ungu", "Oranye"};
        list.addView(jefzRow("Warna aksen", () -> accents[prefs.getInt("accent", 0)], () -> {
            prefs.edit().putInt("accent", (prefs.getInt("accent", 0) + 1) % 6).apply();
            jefzSettings(true);
        }));
        list.addView(jefzRow("Warna tabel", () -> colors[prefs.getInt("tableColor", 0)],
                () -> prefs.edit().putInt("tableColor", (prefs.getInt("tableColor", 0) + 1) % 7).apply()));
        list.addView(jefzRow("Lanjutan (log, Box64, pasang aplikasi)", () -> "\u203a", () -> {
            jefzHideTaskbar();
            startActivity(new android.content.Intent(this, MainActivity.class));
        }));
    }

    private void jefzPinForm() {
        float dp = getResources().getDisplayMetrics().density;
        android.widget.LinearLayout list = jefzPage(dp);
        final android.widget.EditText input = jefzPinField("PIN baru (kosongkan untuk menghapus)", dp);
        list.addView(input, new android.widget.LinearLayout.LayoutParams(-1, -2));
        list.addView(jefzRow("Simpan", () -> "\u203a", () -> {
            String value = input.getText().toString();
            getSharedPreferences("jefz", MODE_PRIVATE).edit()
                    .putString("pin", value.isEmpty() ? "" : BootActivity.hash(value)).apply();
            jefzSettings(true);
        }));
    }

    private void jefzBlur(final android.view.View panel) {
        if (panel.getWidth() == 0 || panel.getHeight() == 0) return;
        int[] at = new int[2], base = new int[2];
        panel.getLocationInWindow(at);
        xServerView.getLocationInWindow(base);
        int left = at[0] - base[0], top = at[1] - base[1];
        final android.graphics.Bitmap small = android.graphics.Bitmap.createBitmap(Math.max(1, panel.getWidth() / 4),
                Math.max(1, panel.getHeight() / 4), android.graphics.Bitmap.Config.ARGB_8888);
        try {
            android.view.PixelCopy.request(xServerView,
                    new android.graphics.Rect(left, top, left + panel.getWidth(), top + panel.getHeight()), small, result -> {
                if (result != android.view.PixelCopy.SUCCESS) return;
                if (jefzRs == null) jefzRs = android.renderscript.RenderScript.create(this);
                android.renderscript.Allocation in = android.renderscript.Allocation.createFromBitmap(jefzRs, small);
                android.renderscript.Allocation out = android.renderscript.Allocation.createTyped(jefzRs, in.getType());
                android.renderscript.ScriptIntrinsicBlur blur = android.renderscript.ScriptIntrinsicBlur.create(
                        jefzRs, android.renderscript.Element.U8_4(jefzRs));
                blur.setRadius(6);
                blur.setInput(in);
                blur.forEach(out);
                out.copyTo(small);
                in.destroy();
                out.destroy();
                blur.destroy();
                new android.graphics.Canvas(small).drawColor(0xB80A0D14);
                panel.setBackground(new android.graphics.drawable.BitmapDrawable(getResources(), small));
            }, new android.os.Handler());
        }
        catch (Exception ignored) {}
    }

    private void jefzKey(com.winlator.xserver.XKeycode key, boolean ctrl) {
        if (ctrl) xServer.injectKeyPress(com.winlator.xserver.XKeycode.KEY_CTRL_L);
        xServer.injectKeyPress(key);
        xServerView.postDelayed(() -> {
            xServer.injectKeyRelease(key);
            if (ctrl) xServer.injectKeyRelease(com.winlator.xserver.XKeycode.KEY_CTRL_L);
        }, 80);
    }

    private void jefzAction(String name) {
        switch (name) {
            case "Aplikasi": (new ActiveWindowsDialog(this)).show(); break;
            case "Kanan":
                xServer.injectPointerButtonPress(com.winlator.xserver.Pointer.Button.BUTTON_RIGHT);
                xServerView.postDelayed(() -> xServer.injectPointerButtonRelease(com.winlator.xserver.Pointer.Button.BUTTON_RIGHT), 60);
                break;
            case "Salin": jefzKey(com.winlator.xserver.XKeycode.KEY_C, true); break;
            case "Potong": jefzKey(com.winlator.xserver.XKeycode.KEY_X, true); break;
            case "Semua": jefzKey(com.winlator.xserver.XKeycode.KEY_A, true); break;
            case "\u21b6": jefzKey(com.winlator.xserver.XKeycode.KEY_Z, true); break;
            case "\u21b7": jefzKey(com.winlator.xserver.XKeycode.KEY_Y, true); break;
            case "Tempel":
                android.content.ClipData data = ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).getPrimaryClip();
                if (data != null && data.getItemCount() > 0) jefzPushClipboard(data.getItemAt(0).coerceToText(this).toString());
                xServerView.postDelayed(() -> jefzKey(com.winlator.xserver.XKeycode.KEY_V, true), 900);
                break;
            case "Tab": jefzKey(com.winlator.xserver.XKeycode.KEY_TAB, false); break;
            case "\u232b": jefzKey(com.winlator.xserver.XKeycode.KEY_BKSP, false); break;
            case "Del": jefzKey(com.winlator.xserver.XKeycode.KEY_DEL, false); break;
            case "\u2328": AppUtils.showKeyboard(this); break;
            default: jefzToggleToolbar();
        }
    }
"""
x = next(main.rglob("XServerDisplayActivity.java"))
t = x.read_text()
k = 0
for old, new in (
    ("jefzWatch();\n", "jefzWatch();\n        jefzMonitor();\n"),
    ("if (item.getItemId() == R.id.menu_item_settings) {",
     "if (item.getItemId() == R.id.menu_item_exit) { jefzNoRevive = true; JefzRestart.arm(this, false); }\n        "
     "if (item.getItemId() == R.id.menu_item_input_controls) {\n            jefzToggleToolbar();\n"
     "            drawerLayout.closeDrawers();\n            return true;\n        }\n        "
     "if (item.getItemId() == R.id.menu_item_settings) {"),
    ("menu.findItem(R.id.menu_item_logs).setVisible(enableLogs);",
     "menu.findItem(R.id.menu_item_logs).setVisible(false);"),
    ('"nogui" : "shell";', '"nogui" : getIntent().getBooleanExtra("jefz_boot", false) ? "jefz" : "shell";'),
    ("winHandler.setClipboardData(primaryClip.getItemAt(0).getText().toString());",
     'if (getIntent().getBooleanExtra("jefz_boot", false))\n'
     "                        jefzPushClipboard(primaryClip.getItemAt(0).coerceToText(this).toString());\n"
     "                    else winHandler.setClipboardData(primaryClip.getItemAt(0).coerceToText(this).toString());")):
    if old in t:
        t = t.replace(old, new, 1)
        k += 1
x.write_text(t)
k += inject("XServerDisplayActivity.java", r"class\s+XServerDisplayActivity\b[^{]*\{", tools)

menu = main / "res/menu/xserver_menu.xml"
text, n = re.subn(r"(@\+id/menu_item_(?:magnifier|screen_effect|logs|touchpad_help)\")",
                  r'\1 android:visible="false"', menu.read_text())
menu.write_text(text)
if k != 6 or n != 4:
    sys.exit("Toolbar gagal dipasang: %d/6, menu %d/4" % (k, n))

# teks "Winlator" di tampilan menjadi "JefzWindows"
for f in list(main.glob("res/values*/strings.xml")) + list(main.glob("res/layout*/*.xml")):
    text = f.read_text()
    new = re.sub(r"(<string[^>]*>)([^<]*)", lambda m: m[1] + m[2].replace("Winlator", "JefzWindows"), text)
    new = re.sub(r'(android:text="[^"]*)Winlator', r"\1JefzWindows", new)
    if new != text:
        f.write_text(new)
# teks notifikasi di kode Java (nama folder seperti "Winlator" tidak disentuh)
for f in main.rglob("*.java"):
    text = f.read_text()
    new = re.sub(r'"[^"\n]*Winlator [^"\n]*"', lambda m: m.group(0).replace("Winlator ", "JefzWindows "), text)
    if new != text:
        f.write_text(new)
fs = next(main.rglob("ForegroundService.java"))  # judul notifikasi
fs.write_text(fs.read_text().replace('"Winlator",', '"JefzWindows",'))
print("Toolbar, clipboard, dan floating terpasang")
# klik kursor/joystick juga bisa menekan taskbar
hooked = inject("XServer.java", r"class\s+XServer\b[^{]*\{",
                "\n    public static java.util.function.BiPredicate<Short, Short> jefzClickHook;")
hooked += inject("XServer.java", r"void\s+injectPointerButtonPress\s*\(\s*Pointer\.Button\s+buttonCode\s*\)\s*\{",
    "\n        if (jefzClickHook != null && buttonCode == Pointer.Button.BUTTON_LEFT\n"
    "                && jefzClickHook.test(pointer.getX(), pointer.getY())) return;")
if hooked != 2:
    sys.exit("Klik taskbar gagal dipasang: %d/2" % hooked)
# === akhir toolbar

# Laporan ukuran komponen (tampil di halaman Summary GitHub Actions)
files = sorted(((p.stat().st_size, p.relative_to(main).as_posix())
                for d in ("assets", "jniLibs")
                for p in (main / d).rglob("*") if p.is_file()), reverse=True)
report = "SEBELUM %.1f MB, SESUDAH %.1f MB, file dibuang %d\n" % (
    before_mb, sum(s for s, _ in files) / 1048576, dropped)
report += "\n".join("%7.1f MB  %s" % (s / 1048576, n) for s, n in files[:40])
report += "\n\nTerbesar di dalam arsip (belum dikompres):\n" + "\n".join(
    "%7.1f MB  %s" % (s / 1048576, k) for k, s in sorted(folders.items(), key=lambda x: -x[1])[:45])
print(report)
if os.environ.get("GITHUB_STEP_SUMMARY"):
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as f:
        f.write("### Ukuran komponen\n```\n" + report + "\n```\n")
