package id.dzawrt.jarviswrt;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** URL Web UI LuCI/DzaWrt lewat alamat aktif (Lokal/Jauh). Murni, teruji. */
public final class WebUiUrls {
    /** Web UI = LuCI utama (agen 2.1), bukan instance khusus lagi. */
    public static final int DEFAULT_PORT = 80;
    public static final int LEGACY_SPECIAL_PORT = 18080;

    private WebUiUrls() {}

    /** Migrasi sekali v2.0: port khusus lama 18080 -> LuCI utama 80.
     *  Pilihan eksplisit sesudah migrasi (flag true) dihormati,
     *  termasuk bila pengguna sengaja kembali ke 18080. */
    public static int migratePort(int stored, boolean v20Done) {
        if (!v20Done && stored == LEGACY_SPECIAL_PORT) return DEFAULT_PORT;
        return stored;
    }

    public static String base(String host, boolean https, int port) {
        String scheme = https ? "https" : "http";
        boolean defaultPort = https ? port == 443 : port == 80;
        return scheme + "://" + host + (defaultPort ? "" : ":" + port);
    }

    public static String home(String host, boolean https, int port) {
        return base(host, https, port) + "/";
    }

    // --- jalan pintas menu LuCI (v2.2) ---
    /** Kunci jalan pintas yang dikenal aplikasi. */
    public static final String[] SHORTCUT_KEYS = {
            "luci", "dzaparental", "nikki", "openclash", "tomato",
            "adguard", "jarviswrt", "tinyfm"};

    /** Path menu LuCI standar (relatif sesudah /cgi-bin/luci/).
     *  Jalan pintas memakai path menu ini di LuCI utama, BUKAN port
     *  di belakang alamat. tinyfm terbukti admin/system/tinyfm di
     *  router pengguna; jarviswrt terbukti dari menu.d paketnya sendiri.
     *  Bila agen status menyediakan luci_paths, path agen yang
     *  dipakai (lihat luciUrl); ini hanya cadangan standar. */
    public static String defaultLuciPath(String key) {
        if (key == null) return null;
        switch (key) {
            case "luci": return "";
            case "dzaparental": return "admin/services/dzaparental";
            case "nikki": return "admin/services/nikki";
            case "openclash": return "admin/services/openclash";
            case "tomato": return "admin/services/tomato";
            case "adguard": return "admin/services/adguardhome";
            case "jarviswrt": return "admin/services/jarviswrt";
            case "tinyfm": return "admin/system/tinyfm";
            default: return null;
        }
    }

    /** Normalkan satu path dari agen menjadi relatif sesudah
     *  /cgi-bin/luci/: menerima "admin/system/tinyfm",
     *  "/cgi-bin/luci/admin/system/tinyfm", "cgi-bin/luci/admin/...".
     *  null bila kosong / URL penuh / ada spasi / ".." / skema. */
    public static String normalizeLuciPath(String raw) {
        if (raw == null) return null;
        String p = raw.trim();
        if (p.isEmpty() || p.contains(" ") || p.contains("\t")
                || p.contains("://") || p.contains("..")) return null;
        while (p.startsWith("/")) p = p.substring(1);
        if (p.startsWith("cgi-bin/luci/")) p = p.substring("cgi-bin/luci/".length());
        else if (p.equals("cgi-bin/luci")) p = "";
        while (p.startsWith("/")) p = p.substring(1);
        while (p.endsWith("/") && p.length() > 0) p = p.substring(0, p.length() - 1);
        if (p.isEmpty()) return "";
        // Hanya huruf/angka/-/_/./ dan pemisah path + query sederhana.
        if (!p.matches("[A-Za-z0-9._~%/-]+(\\?[A-Za-z0-9._~%&=/-]+)?")) return null;
        return p;
    }

    /** Kunci alias agen -> kunci jalan pintas aplikasi. */
    private static String shortcutKeyOf(String agentKey) {
        if (agentKey == null) return null;
        String k = agentKey.trim().toLowerCase(Locale.ROOT);
        switch (k) {
            case "adguardhome": case "adguard_home": return "adguard";
            case "tiny_file_manager": case "tinyfilemanager":
            case "filemanager": case "file_manager": return "tinyfm";
            case "dza_parental": case "parental": return "dzaparental";
            default:
                for (String known : SHORTCUT_KEYS)
                    if (known.equals(k)) return k;
                return null;
        }
    }

    /** Parse "luci_paths" dari data status agen (bila agen
     *  menyediakannya): {kunci: path menu}. Kunci tak dikenal dan
     *  path tidak masuk akal dibuang jujur, tidak ditebak. */
    @SuppressWarnings("unchecked")
    public static Map<String, String> parseLuciPaths(Map<String, Object> data) {
        Map<String, String> out = new HashMap<>();
        if (data == null) return out;
        Object o = data.get("luci_paths");
        if (!(o instanceof Map)) return out;
        for (Map.Entry<String, Object> e : ((Map<String, Object>) o).entrySet()) {
            String key = shortcutKeyOf(e.getKey());
            if (key == null) continue;
            // Agen 2.2 mengirim objek {"path":..,"detected":bool};
            // bentuk string polos tetap diterima.
            Object v = e.getValue();
            if (v instanceof Map) v = ((Map<String, Object>) v).get("path");
            if (!(v instanceof String)) continue;
            String path = normalizeLuciPath((String) v);
            if (path != null) out.put(key, path);
        }
        return out;
    }

    /** URL jalan pintas menu LuCI: path agen bila ada, selain itu
     *  path standar. Selalu di LuCI utama (port bawaan 80 tidak
     *  ditulis di URL), tidak pernah port aplikasi di belakang. */
    public static String luciUrl(String host, boolean https, int port,
                                 String key, Map<String, String> agentPaths) {
        String path = agentPaths == null ? null : agentPaths.get(key);
        if (path == null) path = defaultLuciPath(key);
        if (path == null) path = "";
        return base(host, https, port) + "/cgi-bin/luci/"
                + (path.isEmpty() ? "" : path);
    }

    public static String luci(String host, boolean https, int port) {
        return luciUrl(host, https, port, "luci", null);
    }

    public static String dzaparental(String host, boolean https, int port) {
        return luciUrl(host, https, port, "dzaparental", null);
    }

    public static String nikki(String host, boolean https, int port) {
        return luciUrl(host, https, port, "nikki", null);
    }

    public static String openclash(String host, boolean https, int port) {
        return luciUrl(host, https, port, "openclash", null);
    }

    public static String tomato(String host, boolean https, int port) {
        return luciUrl(host, https, port, "tomato", null);
    }

    public static String adguard(String host, boolean https, int port) {
        return luciUrl(host, https, port, "adguard", null);
    }

    public static String jarviswrt(String host, boolean https, int port) {
        return luciUrl(host, https, port, "jarviswrt", null);
    }

    /** Jalur menu LuCI Tiny File Manager yang dikenal, urutan coba.
     *  Beda firmware/paket beda menu: reyrey-wrt admin/system/tinyfm,
     *  firmware lain (mis. menu NAS) admin/Nas/tinyfm. Deteksi WAJIB
     *  mencoba berurutan, bukan menganggap tidak terpasang hanya
     *  karena jalur standar tidak ada. */
    public static final String[] TINYFM_CANDIDATE_PATHS = {
            "admin/system/tinyfm",
            "admin/Nas/tinyfm",
            "admin/nas/tinyfm",
            "admin/services/tinyfm",
            "admin/system/tinyfilemanager",
            "admin/Nas/tinyfilemanager",
            "admin/nas/tinyfilemanager",
            "admin/services/tinyfilemanager"};

    /** Daftar jalur yang dicoba berurutan: path terdeteksi agen
     *  (bila ada) paling dulu, lalu kandidat dikenal tanpa duplikat. */
    public static java.util.List<String> tinyFmCandidatePaths(
            String agentDetectedPath) {
        java.util.List<String> out = new java.util.ArrayList<>();
        String agent = normalizeLuciPath(agentDetectedPath);
        if (agent != null && !agent.isEmpty()) out.add(agent);
        for (String c : TINYFM_CANDIDATE_PATHS)
            if (!out.contains(c)) out.add(c);
        return out;
    }

    /** Status HTTP probe jalur TinyFM: ada bila halaman/redirect
     *  login/auth challenge; 404 = jalur itu tidak ada, coba
     *  berikutnya. Error server tidak dianggap ketemu. */
    public static boolean tinyFmPathExistsStatus(int status) {
        return status == 200 || status == 301 || status == 302
                || status == 303 || status == 307 || status == 308
                || status == 401 || status == 403;
    }

    /** Tiny File Manager lewat menu LuCI (jalur terdeteksi agen,
     *  mis. admin/system/tinyfm atau admin/Nas/tinyfm), satu sesi
     *  login dengan LuCI — bukan port terpisah. */
    public static String tinyFmLuciUrl(String host, boolean https, int port,
                                       Map<String, String> agentPaths) {
        return luciUrl(host, https, port, "tinyfm", agentPaths);
    }

    /** Migrasi alamat File Manager tersimpan dari 2.1: URL hasil
     *  deteksi lama berbentuk http://<STB>:<port>/tinyfm/ (port
     *  terpisah, sesi login terpisah — keluhan pengguna). Bentuk itu
     *  dipindah ke path menu LuCI. URL manual lain (host lain,
     *  path bukan tinyfm, sudah path LuCI) tidak disentuh.
     *  Mengembalikan URL baru, atau null bila tidak perlu migrasi. */
    public static String migrateFileManagerUrl(String saved, String host,
                                               boolean https, int webPort,
                                               Map<String, String> agentPaths) {
        if (saved == null || host == null || host.trim().isEmpty()) return null;
        String s = saved.trim();
        if (!isHttp(s) || !sameHost(s, host)) return null;
        String afterScheme = s.substring(s.indexOf("://") + 3);
        int slash = afterScheme.indexOf('/');
        String authority = slash >= 0 ? afterScheme.substring(0, slash) : afterScheme;
        String path = slash >= 0 ? afterScheme.substring(slash) : "/";
        int colon = authority.lastIndexOf(':');
        if (colon < 0) return null; // tanpa port eksplisit: bukan bentuk lama
        String portText = authority.substring(colon + 1);
        if (!portText.matches("[0-9]{1,5}")) return null;
        long port = Long.parseLong(portText);
        if (port == 80 || port == 443 || port == webPort) return null;
        if (!path.toLowerCase(Locale.ROOT).contains("tinyfm")) return null;
        return tinyFmLuciUrl(host.trim(), https, webPort, agentPaths);
    }

    /** URL File Manager tersimpan mengikuti alamat aktif v2.5:
     *  bila host-nya alamat mode lain (Lokal/Jauh tersimpan),
     *  ganti host ke alamat aktif, skema/port/path dipertahankan.
     *  URL manual host lain tidak disentuh. null = tidak berubah. */
    public static String rewriteHostToActive(String saved, String local,
                                             String remote, String active) {
        if (saved == null || active == null || active.trim().isEmpty())
            return null;
        String host = hostOf(saved);
        if (host == null) return null;
        String act = active.trim().toLowerCase(Locale.ROOT);
        if (host.equals(act)) return null;
        boolean known = host.equals(trimLower(local))
                || host.equals(trimLower(remote));
        if (!known) return null;
        String s = saved.trim();
        int schemeEnd = s.indexOf("://") + 3;
        String rest = s.substring(schemeEnd);
        int slash = rest.indexOf('/');
        String authority = slash >= 0 ? rest.substring(0, slash) : rest;
        String tail = slash >= 0 ? rest.substring(slash) : "/";
        int at = authority.lastIndexOf('@');
        String userInfo = at >= 0 ? authority.substring(0, at + 1) : "";
        String hostPort = at >= 0 ? authority.substring(at + 1) : authority;
        int colon = hostPort.lastIndexOf(':');
        String port = colon > 0 ? hostPort.substring(colon) : "";
        return s.substring(0, schemeEnd) + userInfo + act + port + tail;
    }

    private static String trimLower(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    // --- viewport Web UI (mode desktop/mobile) ---
    /** Lebar layout mode desktop (CSS px): halaman lebar LuCI tampil
     *  utuh, overview WebView mengecilkan agar pas layar HP, teks
     *  diperbesar sedikit (textZoom) supaya tetap terbaca, dan
     *  zoom cubit tetap bisa untuk memperbesar bagian tertentu. */
    public static final int DESKTOP_VIEWPORT_WIDTH = 1280;
    public static final int DESKTOP_TEXT_ZOOM = 115;
    public static final int MOBILE_TEXT_ZOOM = 100;

    public static int textZoom(boolean desktop) {
        return desktop ? DESKTOP_TEXT_ZOOM : MOBILE_TEXT_ZOOM;
    }

    /** Isi meta viewport yang dipasang sesudah halaman termuat. */
    public static String viewportMeta(boolean desktop) {
        return desktop ? "width=" + DESKTOP_VIEWPORT_WIDTH
                : "width=device-width, initial-scale=1";
    }

    // --- Tiny File Manager ---
    /** URL dari laporan agen tinyfm {installed,port,path} + alamat
     *  aktif STB. Skema http (Tiny File Manager di OpenWrt bicara
     *  HTTP polos lewat LAN rumah / jalur Tailscale terenkripsi),
     *  kecuali port
     *  443 yang dianggap https. null bila port tidak masuk akal. */
    public static String tinyFmUrl(String host, long port, String path) {
        if (host == null || host.trim().isEmpty() || port < 1 || port > 65535)
            return null;
        String p = path == null ? "" : path.trim();
        if (p.isEmpty()) p = "/";
        if (!p.startsWith("/")) p = "/" + p;
        boolean https = port == 443;
        return base(host.trim(), https, (int) port) + p;
    }

    /** Normalkan URL File Manager isian manual pengguna.
     *  Diterima: URL penuh http/https, "host:port/path" tanpa skema,
     *  "/path" (memakai alamat STB), atau angka port saja ("8080"
     *  memakai alamat STB). null bila tidak terbaca / skema bukan
     *  http/https / port di luar 1-65535. */
    public static String normalizeManualUrl(String input, String fallbackHost) {
        if (input == null) return null;
        String s = input.trim();
        if (s.isEmpty() || s.contains(" ") || s.contains("\t")) return null;
        String lower = s.toLowerCase(Locale.ROOT);
        if (s.matches("[0-9]{1,5}")) {
            long port = Long.parseLong(s);
            return tinyFmUrl(fallbackHost, port, "/");
        }
        if (s.startsWith("/")) {
            if (fallbackHost == null || fallbackHost.trim().isEmpty()) return null;
            return "http://" + fallbackHost.trim() + s;
        }
        if (lower.contains("://") && !isHttp(s)) return null;
        if (!isHttp(s)) s = "http://" + s;
        String host = hostOf(s);
        if (host == null) return null;
        // Port eksplisit harus masuk akal.
        String afterScheme = s.substring(s.indexOf("://") + 3);
        int slash = afterScheme.indexOf('/');
        String authority = slash >= 0 ? afterScheme.substring(0, slash) : afterScheme;
        int at = authority.lastIndexOf('@');
        if (at >= 0) authority = authority.substring(at + 1);
        int colon = authority.lastIndexOf(':');
        if (colon >= 0) {
            String portText = authority.substring(colon + 1);
            if (!portText.matches("[0-9]{1,5}")) return null;
            long port = Long.parseLong(portText);
            if (port < 1 || port > 65535) return null;
        }
        if (slash < 0) s = s + "/";
        return s;
    }

    /** Host dari URL (tanpa port), huruf kecil; null bila tidak terbaca. */
    public static String hostOf(String url) {
        if (url == null) return null;
        String s = url.trim().toLowerCase(Locale.ROOT);
        int scheme = s.indexOf("://");
        if (scheme < 0) return null;
        s = s.substring(scheme + 3);
        int end = s.length();
        for (char c : new char[]{'/', '?', '#'}) {
            int i = s.indexOf(c);
            if (i >= 0 && i < end) end = i;
        }
        s = s.substring(0, end);
        int at = s.lastIndexOf('@');
        if (at >= 0) s = s.substring(at + 1);
        int colon = s.lastIndexOf(':');
        if (colon > 0) s = s.substring(0, colon);
        return s.isEmpty() ? null : s;
    }

    public static boolean isHttp(String url) {
        if (url == null) return false;
        String s = url.trim().toLowerCase(Locale.ROOT);
        return s.startsWith("http://") || s.startsWith("https://");
    }

    public static boolean sameHost(String url, String configuredHost) {
        String h = hostOf(url);
        return h != null && configuredHost != null
                && h.equals(configuredHost.trim().toLowerCase(Locale.ROOT));
    }
}
