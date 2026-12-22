package id.dzawrt.jarviswrt;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Layanan OpenWrt yang bisa dikontrol dari tab Remote (agen 2.1).
 *  Status JSON: "services":{openclash|tomato|nikki|adguard|firewall|
 *  rpcd|uhttpd:{installed,running,enabled}} dan
 *  "tinyfm":{installed,port,path}. Perintah: svc_<layanan>_restart/
 *  enable/disable untuk 4 aplikasi, restart_firewall/rpcd/uhttpd
 *  untuk layanan sistem. Murni Java, tanpa Android, teruji sandbox. */
public final class Services {
    /** 4 aplikasi dengan kartu Restart/Enable/Disable. */
    public static final String[] APPS = {"openclash", "tomato", "nikki", "adguard"};
    /** Layanan sistem: hanya tombol Restart. */
    public static final String[] SYSTEM = {"firewall", "rpcd", "uhttpd"};
    public static final String[] ALL = {
            "openclash", "tomato", "nikki", "adguard", "firewall", "rpcd", "uhttpd"};

    private Services() {}

    public static String displayName(String key) {
        if ("openclash".equals(key)) return "OpenClash";
        if ("tomato".equals(key)) return "Tomato Tunnel";
        if ("nikki".equals(key)) return "Nikki";
        if ("adguard".equals(key)) return "AdGuard Home";
        if ("firewall".equals(key)) return "Firewall";
        if ("rpcd".equals(key)) return "rpcd";
        if ("uhttpd".equals(key)) return "uhttpd";
        return key == null ? "" : key;
    }

    public static boolean isApp(String key) {
        for (String a : APPS) if (a.equals(key)) return true;
        return false;
    }

    /** Nama perintah agen untuk satu aksi layanan. */
    public static String cmdFor(String key, String action) {
        if (key == null || action == null) return "";
        if (isApp(key)) return "svc_" + key + "_" + action;
        return "restart_" + key; // layanan sistem hanya restart
    }

    public static boolean isServiceCmd(String cmd) {
        if (cmd == null) return false;
        if (cmd.startsWith("svc_")) {
            for (String a : APPS)
                if (cmd.equals(cmdFor(a, "restart")) || cmd.equals(cmdFor(a, "enable"))
                        || cmd.equals(cmdFor(a, "disable"))) return true;
            return false;
        }
        for (String s : SYSTEM) if (cmd.equals("restart_" + s)) return true;
        return false;
    }

    /** Label Indonesia per perintah layanan; null bila bukan perintah layanan. */
    public static String labelFor(String cmd) {
        if (!isServiceCmd(cmd)) return null;
        for (String a : APPS) {
            if (cmd.equals(cmdFor(a, "restart"))) return "Restart " + displayName(a);
            if (cmd.equals(cmdFor(a, "enable"))) return "Enable " + displayName(a);
            if (cmd.equals(cmdFor(a, "disable"))) return "Disable " + displayName(a);
        }
        for (String s : SYSTEM)
            if (cmd.equals("restart_" + s)) return "Restart " + displayName(s);
        return cmd;
    }

    /** Perintah layanan yang wajib dialog "Yakin?" dulu: semua disable
     *  dan restart layanan sistem. Restart/enable aplikasi langsung jalan. */
    public static boolean needsConfirm(String cmd) {
        if (!isServiceCmd(cmd)) return false;
        if (cmd.endsWith("_disable")) return true;
        for (String s : SYSTEM) if (cmd.equals("restart_" + s)) return true;
        return false;
    }

    /** Isi dialog konfirmasi; null bila tidak perlu konfirmasi. */
    public static String confirmMessage(String cmd) {
        if (!needsConfirm(cmd)) return null;
        if ("svc_nikki_disable".equals(cmd))
            return "Internet bisa putus total (tunnel Nikki).";
        if (cmd.endsWith("_disable")) {
            String key = cmd.substring(4, cmd.length() - "_disable".length());
            return displayName(key) + " dimatikan.";
        }
        if ("restart_firewall".equals(cmd))
            return "Firewall restart. Koneksi bisa putus sebentar.";
        if ("restart_rpcd".equals(cmd))
            return "rpcd restart. LuCI bisa logout sebentar.";
        if ("restart_uhttpd".equals(cmd))
            return "uhttpd restart. LuCI putus sebentar.";
        return "Lanjutkan?";
    }

    /** Keadaan satu layanan dari status agen. known=false berarti agen
     *  belum melaporkan (agen lama / status belum diambil): tombol
     *  harus mati, jangan menebak terpasang atau tidak. */
    public static final class Info {
        public boolean known;
        public boolean installed;
        public boolean running;
        public boolean enabled;

        public String badgeRunning() {
            if (!known) return "BELUM DIKETAHUI";
            if (!installed) return "TIDAK TERPASANG";
            return running ? "JALAN" : "MATI";
        }

        public String badgeEnabled() {
            if (!known || !installed) return "";
            return enabled ? "Boot ON" : "Boot OFF";
        }

        public String subText() {
            if (!known) return "Belum diketahui";
            if (!installed) return "Tidak terpasang";
            return running ? "Jalan" : "Mati";
        }
    }

    /** Parse "services" dari data status. Kunci yang tidak dilaporkan
     *  agen tetap known=false (jujur, bukan dianggap tidak terpasang). */
    @SuppressWarnings("unchecked")
    public static Map<String, Info> parse(Map<String, Object> data) {
        Map<String, Info> out = new HashMap<>();
        for (String k : ALL) out.put(k, new Info());
        if (data == null) return out;
        Object svc = data.get("services");
        if (!(svc instanceof Map)) return out;
        Map<String, Object> map = (Map<String, Object>) svc;
        for (String k : ALL) {
            Object e = map.get(k);
            if (!(e instanceof Map)) continue;
            Map<String, Object> m = (Map<String, Object>) e;
            Info info = out.get(k);
            info.known = true;
            info.installed = boolFlex(m.get("installed"));
            info.running = boolFlex(m.get("running"));
            info.enabled = boolFlex(m.get("enabled"));
        }
        return out;
    }

    /** Boolean agen yang tahan variasi: true / 1 / "true" / "1". */
    static boolean boolFlex(Object v) {
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) return ((Number) v).longValue() != 0;
        if (v instanceof String) {
            String t = ((String) v).trim().toLowerCase(java.util.Locale.ROOT);
            return t.equals("true") || t.equals("1") || t.equals("yes");
        }
        return false;
    }

    // --- auto-deteksi tampilan (v2.2, permintaan pengguna) ---
    /** HANYA layanan yang diketahui terpasang yang boleh tampil.
     *  Belum diketahui (status pertama belum datang / agen lama)
     *  dan tidak terpasang sama-sama disembunyikan: tidak ada kartu
     *  tebakan, tidak ada kartu besar "TIDAK TERPASANG". */
    public static boolean visible(Info info) {
        return info != null && info.known && info.installed;
    }

    /** Kunci aplikasi (kartu Restart/Enable/Disable) yang tampil,
     *  urutan tetap APPS. */
    public static List<String> visibleApps(Map<String, Info> infos) {
        List<String> out = new ArrayList<>();
        if (infos == null) return out;
        for (String k : APPS) if (visible(infos.get(k))) out.add(k);
        return out;
    }

    /** Kunci layanan sistem (restart saja) yang tampil. */
    public static List<String> visibleSystem(Map<String, Info> infos) {
        List<String> out = new ArrayList<>();
        if (infos == null) return out;
        for (String k : SYSTEM) if (visible(infos.get(k))) out.add(k);
        return out;
    }

    /** Agen melaporkan "services" sama sekali? (beda dari belum
     *  ditanya: untuk keterangan jujur di bawah judul kartu). */
    public static boolean reported(Map<String, Object> data) {
        return data != null && data.get("services") instanceof Map;
    }

    /** Label tombol aksi kartu layanan: satu kata, satu baris,
     *  tidak pernah patah per huruf ("Restar t" di 2.1). */
    public static String actionLabel(String action) {
        if ("restart".equals(action)) return "Restart";
        if ("enable".equals(action)) return "Enable";
        if ("disable".equals(action)) return "Disable";
        return action == null ? "" : action;
    }

    /** Label sibuk PENDEK untuk di dalam tombol kartu yang sempit;
     *  kalimat panjangnya tetap tampil di kartu Hasil. */
    public static String busyShortLabel(String cmd) {
        if (cmd == null) return "Sedang…";
        if (cmd.endsWith("_restart") || cmd.startsWith("restart_"))
            return "Restart…";
        if (cmd.endsWith("_enable")) return "Enable…";
        if (cmd.endsWith("_disable")) return "Disable…";
        return "Sedang…";
    }

    /** Chip jalan pintas Web UI boleh tampil? Aturan sama dengan
     *  kartu Remote: hanya yang terdeteksi terpasang. LuCI selalu
     *  tampil (menu utama). Sebelum status pertama diketahui
     *  (data null) chip layanan disembunyikan, bukan ditebak.
     *  Bukti terpasang, urutan kuat ke lemah: services.<kunci>
     *  installed, lalu luci_paths dari agen (menu terdeteksi di
     *  STB), lalu field khusus (parental / tinyfm). Bila services
     *  tegas bilang tidak terpasang, chip tetap sembunyi walau
     *  ada luci_paths basi. */
    public static boolean chipVisible(String key, Map<String, Object> data) {
        if (key == null) return false;
        if ("luci".equals(key)) return true;
        if (data == null) return false;
        Map<String, Info> infos = parse(data);
        Info info = infos.get(key);
        if ("tinyfm".equals(key) && parseTinyFm(data).luciDetected)
            return true;
        if (info != null && info.known) return info.installed;
        if (WebUiUrls.parseLuciPaths(data).containsKey(key)) return true;
        if ("dzaparental".equals(key)) {
            String p = Protocol.str(data, "parental");
            return p != null && !p.trim().isEmpty()
                    && !p.toLowerCase(java.util.Locale.ROOT).contains("tidak");
        }
        if ("tinyfm".equals(key)) {
            TinyFm t = parseTinyFm(data);
            // Jalur menu terdeteksi agen (mis. admin/Nas/tinyfm)
            // adalah bukti terpasang, walau field installed lama
            // bilang tidak.
            return t.luciDetected || (t.known && t.installed);
        }
        return false;
    }

    /** Tiny File Manager dari status agen:
     *  {installed,port,path,luci_path,luci_detected}. luci_path
     *  adalah jalur menu ASLI di router itu (admin/system/tinyfm,
     *  admin/Nas/tinyfm, dst); luci_detected=false berarti itu
     *  baru standar tebakan agen, belum terbukti. */
    public static final class TinyFm {
        public boolean known;
        public boolean installed;
        public long port = -1;
        public String path;
        public String luciPath;
        public boolean luciDetected;
    }

    @SuppressWarnings("unchecked")
    public static TinyFm parseTinyFm(Map<String, Object> data) {
        TinyFm t = new TinyFm();
        if (data == null) return t;
        Object o = data.get("tinyfm");
        if (!(o instanceof Map)) return t;
        Map<String, Object> m = (Map<String, Object>) o;
        t.known = true;
        t.installed = boolFlex(m.get("installed"));
        t.port = Protocol.lng(m, "port", -1);
        if (t.port < 0 && m.get("port") instanceof String) {
            try { t.port = Long.parseLong(((String) m.get("port")).trim()); }
            catch (NumberFormatException ignored) { t.port = -1; }
        }
        t.path = Protocol.str(m, "path");
        t.luciPath = WebUiUrls.normalizeLuciPath(
                Protocol.str(m, "luci_path"));
        Boolean det = Protocol.bool(m, "luci_detected");
        t.luciDetected = det != null && det
                && t.luciPath != null && !t.luciPath.isEmpty();
        if (t.luciDetected) t.installed = true;
        return t;
    }
}
