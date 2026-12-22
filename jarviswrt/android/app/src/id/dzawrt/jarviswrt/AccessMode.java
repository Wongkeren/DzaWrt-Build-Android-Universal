package id.dzawrt.jarviswrt;

import java.util.Map;

/** Mode akses dari HP (v2.4, permintaan pengguna):
 *  - "webui": perilaku lama. Web UI LuCI lewat Tailscale aktif,
 *    tab File memakai Tiny File Manager yang menempel di LuCI,
 *    login otomatis semua halaman jalan.
 *  - "termfile" (Hanya Terminal + File): Web UI LuCI lewat
 *    Tailscale dimatikan agen, dari HP hanya Terminal SSH dan
 *    File Manager NATIVE (perintah file_* whitelist agen lewat
 *    SSH) yang aktif. Tidak ada halaman web, jadi login otomatis
 *    tidak relevan di mode ini.
 *  Agen adalah sumber kebenaran: status agen 2.4 melaporkan
 *  access_mode; agen lama tanpa field itu = mode webui (perilaku
 *  lama). Pilihan tersimpan lokal hanya cache tampilan awal
 *  sebelum status pertama terbaca. Murni Java, teruji sandbox. */
public final class AccessMode {
    public static final String WEBUI = "webui";
    public static final String TERMFILE = "termfile";

    private AccessMode() {}

    /** Hanya "termfile" persis yang berarti termfile; nilai lain
     *  (termasuk null/kosong/asing) jatuh ke webui yang aman-lama. */
    public static String normalize(String mode) {
        return TERMFILE.equals(mode == null ? null : mode.trim())
                ? TERMFILE : WEBUI;
    }

    public static boolean isTermfile(String mode) {
        return TERMFILE.equals(normalize(mode));
    }

    /** Agen melaporkan access_mode yang dikenal? */
    public static boolean reported(Map<String, Object> data) {
        String v = Protocol.str(data, "access_mode");
        return WEBUI.equals(v) || TERMFILE.equals(v);
    }

    /** Mode menurut data status/respons agen. Field tidak ada
     *  (agen lama) = webui, persis kontrak agen. */
    public static String fromData(Map<String, Object> data) {
        return normalize(Protocol.str(data, "access_mode"));
    }

    /** Sinkronisasi: status agen yang berhasil terbaca menang atas
     *  cache lokal (agen sumber kebenaran), termasuk agen lama
     *  tanpa field yang berarti webui. */
    public static String syncFromStatus(String localMode,
                                        Map<String, Object> statusData) {
        if (statusData == null) return normalize(localMode);
        return fromData(statusData);
    }

    /** Perintah agen untuk pindah ke mode tujuan. */
    public static String cmdFor(String mode) {
        return isTermfile(mode) ? Protocol.CMD_MODE_TERMFILE
                : Protocol.CMD_MODE_WEBUI;
    }

    public static String label(String mode) {
        return isTermfile(mode) ? "Hanya Terminal + File" : "Web UI LuCI";
    }

    public static String description(String mode) {
        return isTermfile(mode) ? "Terminal + File native" : "LuCI + TinyFM";
    }

    /** File Manager native hanya boleh jalan di mode termfile;
     *  di mode webui tab File memakai TinyFM lewat LuCI. */
    public static boolean nativeFilesAllowed(String mode) {
        return isTermfile(mode);
    }

    /** Tab Web UI / chip LuCI hanya boleh membuka halaman di
     *  mode webui; di termfile tampil halaman penjelasan nonaktif. */
    public static boolean webUiAllowed(String mode) {
        return !isTermfile(mode);
    }
}
