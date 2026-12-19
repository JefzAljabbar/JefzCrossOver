package com.jefz.yt;

import java.lang.reflect.InvocationTargetException;

/** Helper refleksi: dipakai untuk API library yang bentuknya sering berubah antar versi. */
final class Rf {
    private Rf() { }

    static Object call(Object o, String m) throws Exception {
        try { return o.getClass().getMethod(m).invoke(o); }
        catch (InvocationTargetException e) { throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e; }
    }

    static String str(Object o) { return o == null ? "" : o.toString(); }

    /** Ambil teks dari objek mirip "Description": coba getContent/getText, lalu toString. */
    static String text(Object o) {
        if (o == null) return "";
        if (o instanceof CharSequence) return o.toString();
        for (String m : new String[]{"getContent", "content", "getText", "text"}) {
            try { Object r = o.getClass().getMethod(m).invoke(o); if (r instanceof CharSequence) return r.toString(); }
            catch (Exception ignored) { }
        }
        return o.toString();
    }
}
