package id.dzawrt.jarviswrt;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Perintah suara tambahan JarvisWrt: label, konfirmasi, jawaban
 *  cek dari data status agen, dan perintah SSH tetap yang aman
 *  untuk storage/IP publik/internet/layanan. Murni Java, teruji.
 *  Semua perintah suara wajib konfirmasi di MainActivity sebelum
 *  salah satu fungsi eksekusi di sini dipakai. */
public final class VoiceCommands {
    public static final String CHECK_TEMP = "voice_check_temp";
    public static final String CHECK_RAM = "voice_check_ram";
    public static final String CHECK_STORAGE = "voice_check_storage";
    public static final String CHECK_WIFI = "voice_check_wifi";
    public static final String CHECK_PARENTAL = "voice_check_parental";
    public static final String CHECK_MODEM = "voice_check_modem";
    public static final String CHECK_INTERNET = "voice_check_internet";
    public static final String CHECK_WAN_IP = "voice_check_wan_ip";
    public static final String CHECK_TAILSCALE_IP = "voice_check_tailscale_ip";
    public static final String CHECK_PUBLIC_IP = "voice_check_public_ip";
    public static final String OPEN_WEBUI = "voice_open_webui";
    public static final String OPEN_TERMINAL = "voice_open_terminal";
    public static final String OPEN_FILE_MANAGER = "voice_open_file_manager";
    public static final String REMOTE_ON = "voice_remote_on";
    public static final String REMOTE_OFF = "voice_remote_off";
    // Pertanyaan bahasa alami v3.7: ringkasan kondisi + diagnosis.
    public static final String CHECK_CONDITION = "voice_check_condition";
    public static final String CHECK_SLOW = "voice_check_slow";
    public static final String CHECK_UPTIME = "voice_check_uptime";
    public static final String CHECK_LAN_IP = "voice_check_lan_ip";
    public static final String CHECK_REMOTE = "voice_check_remote";
    public static final String CHECK_MODE = "voice_check_mode";
    public static final String CHECK_SERVICE_PREFIX = "voice_check_service_";

    /** Perintah cek satu layanan, misalnya "Nikki jalan tidak?". */
    public static String checkServiceCmd(String key) {
        return CHECK_SERVICE_PREFIX + key;
    }

    public static boolean isServiceCheck(String cmd) {
        if (cmd == null || !cmd.startsWith(CHECK_SERVICE_PREFIX))
            return false;
        String key = cmd.substring(CHECK_SERVICE_PREFIX.length());
        for (String k : Services.ALL) if (k.equals(key)) return true;
        return false;
    }

    public static String serviceCheckKey(String cmd) {
        return isServiceCheck(cmd)
                ? cmd.substring(CHECK_SERVICE_PREFIX.length()) : null;
    }

    private VoiceCommands() {}

    public static boolean isVoiceOnly(String cmd) {
        return cmd != null && cmd.startsWith("voice_");
    }

    /** Cek yang jawabannya cukup dari satu respons status agen. */
    public static boolean isStatusCheck(String cmd) {
        return CHECK_TEMP.equals(cmd) || CHECK_RAM.equals(cmd)
                || CHECK_WIFI.equals(cmd) || CHECK_PARENTAL.equals(cmd)
                || CHECK_MODEM.equals(cmd) || CHECK_WAN_IP.equals(cmd)
                || CHECK_TAILSCALE_IP.equals(cmd)
                || CHECK_CONDITION.equals(cmd) || CHECK_SLOW.equals(cmd)
                || CHECK_UPTIME.equals(cmd) || CHECK_LAN_IP.equals(cmd)
                || CHECK_REMOTE.equals(cmd) || CHECK_MODE.equals(cmd)
                || isServiceCheck(cmd);
    }

    /** Cek baca-saja lewat perintah SSH tetap (bukan shell bebas). */
    public static boolean isDirectInfoCheck(String cmd) {
        return CHECK_STORAGE.equals(cmd) || CHECK_INTERNET.equals(cmd)
                || CHECK_PUBLIC_IP.equals(cmd);
    }

    public static String label(String cmd) {
        if (cmd == null) return "";
        switch (cmd) {
            case CHECK_TEMP: return "Cek suhu STB";
            case CHECK_RAM: return "Cek RAM STB";
            case CHECK_STORAGE: return "Cek storage STB";
            case CHECK_WIFI: return "Cek WiFi STB";
            case CHECK_PARENTAL: return "Cek dzaparental";
            case CHECK_MODEM: return "Cek modem STB";
            case CHECK_INTERNET: return "Cek internet STB";
            case CHECK_WAN_IP: return "Cek IP WAN";
            case CHECK_TAILSCALE_IP: return "Cek IP Tailscale";
            case CHECK_PUBLIC_IP: return "Cek IP publik tunnel";
            case OPEN_WEBUI: return "Buka Web UI LuCI";
            case OPEN_TERMINAL: return "Buka Terminal SSH";
            case OPEN_FILE_MANAGER: return "Buka File Manager";
            case REMOTE_ON: return "Nyalakan Remote";
            case REMOTE_OFF: return "Matikan Remote";
            case CHECK_CONDITION: return "Cek kondisi OpenWrt";
            case CHECK_SLOW: return "Cek penyebab lemot";
            case CHECK_UPTIME: return "Cek uptime STB";
            case CHECK_LAN_IP: return "Cek IP lokal STB";
            case CHECK_REMOTE: return "Cek saklar Remote";
            case CHECK_MODE: return "Cek mode akses";
            default:
                if (isServiceCheck(cmd))
                    return "Cek " + Services.displayName(serviceCheckKey(cmd));
                return null;
        }
    }

    /** Semua perintah dari suara wajib konfirmasi; tombol manual
     *  hanya perintah berbahaya. */
    public static boolean requiresConfirmation(String cmd, boolean fromVoice) {
        return fromVoice || Protocol.isDangerous(cmd);
    }

    /** Isi dialog konfirmasi suara. Semua perintah suara masuk
     *  dialog ini, termasuk cek baca-saja dan membuka halaman. */
    public static String confirmMessage(String cmd) {
        if (Protocol.CMD_REBOOT.equals(cmd))
            return "Internet putus 1–2 menit.";
        if (Protocol.CMD_POWEROFF.equals(cmd))
            return "Nyalakan lagi manual dari adaptor.";
        if (Protocol.CMD_WIFI_OFF.equals(cmd))
            return "Perangkat WiFi akan terputus.";
        if (Protocol.CMD_WIFI_ON.equals(cmd))
            return "WiFi STB dinyalakan.";
        if (REMOTE_OFF.equals(cmd))
            return "Perintah remote dari HP/PC berhenti sampai dinyalakan lagi.";
        if (REMOTE_ON.equals(cmd))
            return "HP/PC boleh mengirim perintah whitelist ke STB.";
        if (Protocol.CMD_MODE_TERMFILE.equals(cmd))
            return "LuCI mati dari HP/Tailscale. Terminal + File tetap jalan.";
        if (Protocol.CMD_MODE_WEBUI.equals(cmd))
            return "LuCI + TinyFM jalan lagi dari HP.";
        String svc = Services.confirmMessage(cmd);
        if (svc != null) return svc;
        if (Services.isServiceCmd(cmd) || Protocol.CMD_RESTART_NIKKI.equals(cmd)) {
            String label = Protocol.label(cmd);
            if (label.startsWith("Disable "))
                return label.substring(8) + " dimatikan dan dinonaktifkan.";
            if (label.startsWith("Enable "))
                return label.substring(7) + " diaktifkan, dinyalakan, lalu prosesnya diverifikasi.";
            return label + " sekarang. Koneksi bisa putus sebentar.";
        }
        if (isStatusCheck(cmd) || isDirectInfoCheck(cmd)
                || Protocol.CMD_STATUS.equals(cmd)
                || Protocol.CMD_DEVICES.equals(cmd))
            return "Perintah baca-saja, tidak mengubah STB.";
        if (OPEN_WEBUI.equals(cmd) || OPEN_TERMINAL.equals(cmd)
                || OPEN_FILE_MANAGER.equals(cmd))
            return "Halaman dibuka di HP.";
        return "Lanjutkan?";
    }

    public static String busyLabel(String cmd) {
        String label = label(cmd);
        if (label != null) return "Sedang " + lowerFirst(label) + "…";
        return "Sedang bekerja…";
    }

    private static String lowerFirst(String s) {
        if (s == null || s.isEmpty()) return "";
        return Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    public static String examples() {
        return "gimana internet saya • kondisi OpenWrt • lemot kenapa • restart Nikki";
    }

    /** Panduan kecil dekat mic; lengkapnya tetap ringkas per kelompok. */
    public static String readmeText() {
        return "Semua perintah suara minta konfirmasi dulu. Tekan Ya baru jalan.\n\n"
                + "LAYANAN\n"
                + "• restart / enable / disable Nikki\n"
                + "• restart / enable / disable OpenClash (atau OC)\n"
                + "• restart / enable / disable Tomato Tunnel (atau Tomato)\n"
                + "• restart / enable / disable AdGuard Home\n"
                + "• restart firewall / rpcd / uhttpd\n\n"
                + "PERTANYAAN ALAMI\n"
                + "• gimana internet saya / internet lancar tidak\n"
                + "• gimana kondisi OpenWrt saya / STB sehat tidak\n"
                + "• kenapa lemot / kok internet lambat\n"
                + "• STB panas tidak • RAM penuh tidak\n"
                + "• siapa saja online • WiFi hidup tidak\n"
                + "• modem nyambung tidak • Nikki jalan tidak\n"
                + "• parental aktif tidak • IP saya berapa\n"
                + "• STB sudah nyala berapa lama • mode akses apa\n\n"
                + "CEK STB\n"
                + "• cek status • cek suhu • cek RAM • cek storage\n"
                + "• cek perangkat online • cek WiFi • cek dzaparental\n"
                + "• cek modem • cek internet\n"
                + "• cek IP WAN • cek IP Tailscale • cek IP publik tunnel\n"
                + "• cek IP tunnel = cek IP publik tunnel\n\n"
                + "BUKA + MODE\n"
                + "• buka Web UI • buka terminal • buka file manager\n"
                + "• mode Web UI • mode Terminal+File\n"
                + "• nyalakan Remote • matikan Remote\n"
                + "• nyalakan WiFi • matikan WiFi\n\n"
                + "DAYA STB\n"
                + "• restart STB • matikan STB\n\n"
                + "Contoh lain: \"enable OC\", \"disable Tomato\", "
                + "\"cek IP publik\", \"cek perangkat online\".\n\n"
                + "Bunyi mirip tetap dikenali, misalnya IP one = IP WAN, "
                + "tel skal / tell skill = Tailscale, rista niki = restart Nikki, "
                + "enebel/disebel = enable/disable. Dialog konfirmasi "
                + "menampilkan perintah yang dipahami.";
    }

    /** Jawaban cek dari data status agen. Jujur bila field tidak ada. */
    @SuppressWarnings("unchecked")
    public static String statusAnswer(String cmd, Map<String, Object> d) {
        if (d == null) return "Status STB belum terbaca.";
        if (CHECK_TEMP.equals(cmd)) {
            double temp = Protocol.dbl(d, "temp_c", -1);
            if (temp <= 0) return "Suhu STB tidak terdeteksi agen.";
            String note = temp >= 75 ? " Panas, cek ventilasi STB."
                    : temp >= 65 ? " Agak panas." : " Normal.";
            return String.format(Locale.ROOT, "Suhu STB %.0f°C.%s", temp, note);
        }
        if (CHECK_RAM.equals(cmd)) {
            long total = Protocol.lng(d, "mem_total_kb", -1);
            long avail = Protocol.lng(d, "mem_avail_kb", -1);
            if (total <= 0 || avail < 0) return "RAM STB tidak terdeteksi agen.";
            long used = Math.max(0, total - avail);
            int pct = (int) Math.round(used * 100.0 / total);
            return "RAM terpakai " + Format.mb(used) + " dari "
                    + Format.mb(total) + " (" + pct + "%). Bebas "
                    + Format.mb(avail) + ".";
        }
        if (CHECK_WIFI.equals(cmd)) {
            Object o = d.get("wifi");
            if (!(o instanceof Map))
                return "Status WiFi belum dilaporkan agen. Perbarui agen bila perlu.";
            Map<String, Object> w = (Map<String, Object>) o;
            Boolean present = Protocol.bool(w, "present");
            Boolean enabled = Protocol.bool(w, "enabled");
            Boolean running = Protocol.bool(w, "running");
            if (!Boolean.TRUE.equals(present))
                return "WiFi tidak terdeteksi di STB.";
            if (Boolean.TRUE.equals(running))
                return "WiFi STB HIDUP dan interface-nya jalan.";
            if (Boolean.TRUE.equals(enabled))
                return "WiFi STB aktif di pengaturan, tetapi interface belum jalan.";
            return "WiFi STB MATI.";
        }
        if (CHECK_PARENTAL.equals(cmd)) {
            String parental = Protocol.str(d, "parental");
            if (parental == null || parental.trim().isEmpty())
                return "dzaparental tidak terdeteksi di STB.";
            return "dzaparental: " + parental.trim() + ".";
        }
        if (CHECK_TAILSCALE_IP.equals(cmd)) {
            String ts = Protocol.str(d, "tailscale_ip");
            if (ts == null || ts.trim().isEmpty())
                return "IP Tailscale STB belum ada. Cek Tailscale di STB.";
            return "IP Tailscale STB: " + ts.trim();
        }
        if (CHECK_WAN_IP.equals(cmd)) return wanIpAnswer(d);
        if (CHECK_MODEM.equals(cmd)) return modemAnswer(d);
        if (CHECK_CONDITION.equals(cmd)) return conditionAnswer(d);
        if (CHECK_SLOW.equals(cmd)) return slowAnswer(d);
        if (CHECK_UPTIME.equals(cmd)) {
            long up = Protocol.lng(d, "uptime_s", -1);
            return up < 0 ? "Uptime STB belum terbaca."
                    : "STB sudah nyala " + Format.uptime(up) + ".";
        }
        if (CHECK_LAN_IP.equals(cmd)) {
            String lan = Protocol.str(d, "lan_ip");
            return lan == null || lan.trim().isEmpty()
                    ? "IP lokal STB belum dilaporkan agen."
                    : "IP lokal STB: " + lan.trim();
        }
        if (CHECK_REMOTE.equals(cmd)) {
            Boolean on = Protocol.bool(d, "remote_enabled");
            if (on == null)
                return "Saklar Remote belum dilaporkan agen.";
            return on ? "Remote ON, HP/PC boleh mengirim perintah."
                    : "Remote OFF, perintah remote berhenti.";
        }
        if (CHECK_MODE.equals(cmd))
            return "Mode akses sekarang: "
                    + AccessMode.label(AccessMode.fromData(d)) + ".";
        if (isServiceCheck(cmd)) return serviceAnswer(serviceCheckKey(cmd), d);
        return "Perintah cek tidak dikenal.";
    }


    private static String serviceAnswer(String key, Map<String, Object> d) {
        String name = Services.displayName(key);
        Services.Info info = Services.parse(d).get(key);
        if (info != null && info.known) {
            if (!info.installed) return name + " tidak terpasang di STB.";
            return name + (info.running ? " jalan" : " MATI")
                    + (info.enabled ? ", boot ON." : ", boot OFF.");
        }
        if ("nikki".equals(key)) {
            Boolean nikki = Protocol.bool(d, "nikki");
            if (nikki != null)
                return "Nikki " + (nikki ? "jalan." : "MATI.");
        }
        return "Status " + name + " belum dilaporkan agen.";
    }

    private static int ramPct(Map<String, Object> d) {
        long total = Protocol.lng(d, "mem_total_kb", -1);
        long avail = Protocol.lng(d, "mem_avail_kb", -1);
        if (total <= 0 || avail < 0) return -1;
        return (int) Math.round(Math.max(0, total - avail) * 100.0 / total);
    }

    private static boolean anyWanActive(Map<String, Object> d) {
        for (Map<String, Object> w : wanMaps(d))
            if (Format.wanActive(w)) return true;
        String ip = Protocol.str(d, "wan_ip");
        return ip != null && !ip.trim().isEmpty();
    }

    private static String activeWanName(Map<String, Object> d) {
        for (Map<String, Object> w : wanMaps(d)) {
            if (!Format.wanActive(w)) continue;
            String name = Protocol.str(w, "name");
            String device = Protocol.str(w, "device");
            String ip = Protocol.str(w, "ipv4");
            if (ip == null) ip = Protocol.str(w, "ipv6");
            return (name == null ? "WAN" : name)
                    + (device != null && !device.equals(name)
                            ? " (" + device + ")" : "")
                    + (ip == null ? "" : " " + ip);
        }
        String iface = Protocol.str(d, "wan_iface");
        String ip = Protocol.str(d, "wan_ip");
        if (ip != null && !ip.trim().isEmpty())
            return (iface == null ? "WAN" : iface) + " " + ip.trim();
        return null;
    }

    /** Ringkasan "gimana kondisi OpenWrt saya" dari status asli. */
    @SuppressWarnings("unchecked")
    private static String conditionAnswer(Map<String, Object> d) {
        List<String> issues = new ArrayList<>();
        double temp = Protocol.dbl(d, "temp_c", -1);
        if (temp >= 75) issues.add(String.format(Locale.ROOT,
                "suhu panas %.0f°C", temp));
        int ram = ramPct(d);
        if (ram >= 90) issues.add("RAM hampir penuh " + ram + "%");
        double load = Protocol.dbl(d, "load1", -1);
        if (load >= 4) issues.add(String.format(Locale.ROOT,
                "load tinggi %.2f", load));
        boolean wan = anyWanActive(d);
        if (!wan) issues.add("tidak ada WAN aktif");
        Object wifiObj = d.get("wifi");
        Boolean wifiRunning = null;
        if (wifiObj instanceof Map) {
            Map<String, Object> w = (Map<String, Object>) wifiObj;
            if (Boolean.TRUE.equals(Protocol.bool(w, "present")))
                wifiRunning = Protocol.bool(w, "running");
        }
        if (Boolean.FALSE.equals(wifiRunning)) issues.add("WiFi tidak jalan");
        Boolean nikki = Protocol.bool(d, "nikki");
        Services.Info nikkiInfo = Services.parse(d).get("nikki");
        if (nikkiInfo != null && nikkiInfo.known && nikkiInfo.installed
                && !nikkiInfo.running)
            issues.add("Nikki mati");
        else if (Boolean.FALSE.equals(nikki))
            issues.add("Nikki mati");

        String host = Protocol.str(d, "hostname");
        StringBuilder b = new StringBuilder();
        b.append("OpenWrt").append(host == null ? "" : " " + host);
        if (issues.isEmpty()) b.append(" sehat. ");
        else {
            b.append(" perlu perhatian: ");
            for (int i = 0; i < issues.size(); i++) {
                if (i > 0) b.append(", ");
                b.append(issues.get(i));
            }
            b.append(". ");
        }
        long up = Protocol.lng(d, "uptime_s", -1);
        if (up >= 0) b.append("Nyala ").append(Format.uptime(up)).append(". ");
        if (temp > 0) b.append(String.format(Locale.ROOT,
                "Suhu %.0f°C. ", temp));
        if (ram >= 0) b.append("RAM ").append(ram).append("%. ");
        String wanName = activeWanName(d);
        b.append(wanName == null ? "WAN tidak aktif. "
                : "WAN " + wanName + " aktif. ");
        if (wifiRunning != null)
            b.append(wifiRunning ? "WiFi hidup. " : "WiFi mati. ");
        if (nikki != null)
            b.append(nikki ? "Nikki jalan. " : "Nikki mati. ");
        String parental = Protocol.str(d, "parental");
        if (parental != null && !parental.trim().isEmpty())
            b.append("dzaparental ").append(parental.trim()).append(". ");
        long dev = Protocol.lng(d, "devices_count", -1);
        if (dev >= 0) b.append(dev).append(" perangkat online.");
        return b.toString().trim();
    }

    /** Diagnosis "lemot kenapa" jujur dari indikator status STB. */
    private static String slowAnswer(Map<String, Object> d) {
        List<String> causes = new ArrayList<>();
        double temp = Protocol.dbl(d, "temp_c", -1);
        if (temp >= 75) causes.add(String.format(Locale.ROOT,
                "STB panas %.0f°C, bisa throttling", temp));
        int ram = ramPct(d);
        if (ram >= 90) causes.add("RAM hampir penuh " + ram + "%");
        else if (ram >= 80) causes.add("RAM cukup penuh " + ram + "%");
        double load = Protocol.dbl(d, "load1", -1);
        if (load >= 4) causes.add(String.format(Locale.ROOT,
                "load CPU tinggi %.2f", load));
        else if (load >= 2.5) causes.add(String.format(Locale.ROOT,
                "load CPU agak tinggi %.2f", load));
        if (!anyWanActive(d)) causes.add("tidak ada WAN aktif");
        Boolean nikki = Protocol.bool(d, "nikki");
        Services.Info nikkiInfo = Services.parse(d).get("nikki");
        boolean nikkiDown = (nikkiInfo != null && nikkiInfo.known
                && nikkiInfo.installed && !nikkiInfo.running)
                || Boolean.FALSE.equals(nikki);
        if (nikkiDown)
            causes.add("Nikki mati, tunnel internet bisa putus/lemot");
        long dev = Protocol.lng(d, "devices_count", -1);
        if (dev >= 20) causes.add(dev + " perangkat online, bandwidth terbagi");
        if (!causes.isEmpty()) {
            StringBuilder b = new StringBuilder("Kemungkinan penyebab lemot: ");
            for (int i = 0; i < causes.size(); i++) {
                if (i > 0) b.append("; ");
                b.append(causes.get(i));
            }
            return b.append('.').toString();
        }
        StringBuilder b = new StringBuilder(
                "Dari STB tidak kelihatan penyebabnya");
        List<String> ok = new ArrayList<>();
        if (temp > 0) ok.add(String.format(Locale.ROOT, "suhu %.0f°C", temp));
        if (ram >= 0) ok.add("RAM " + ram + "%");
        if (load >= 0) ok.add(String.format(Locale.ROOT, "load %.2f", load));
        if (anyWanActive(d)) ok.add("WAN aktif");
        if (!ok.isEmpty()) {
            b.append(" (");
            for (int i = 0; i < ok.size(); i++) {
                if (i > 0) b.append(", ");
                b.append(ok.get(i));
            }
            b.append(')');
        }
        return b.append(". Kemungkinan ISP atau tunnel; ucapkan "
                + "\"cek internet\" untuk tes ping, DNS, dan IP publik.")
                .toString();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> wanMaps(Map<String, Object> d) {
        List<Map<String, Object>> out = new ArrayList<>();
        Object o = d == null ? null : d.get("wans");
        if (o instanceof List) {
            for (Object e : (List<Object>) o)
                if (e instanceof Map) out.add((Map<String, Object>) e);
        }
        return out;
    }

    private static String wanIpAnswer(Map<String, Object> d) {
        StringBuilder b = new StringBuilder();
        for (Map<String, Object> w : wanMaps(d)) {
            if (!Format.wanActive(w)) continue;
            String name = Protocol.str(w, "name");
            String device = Protocol.str(w, "device");
            String ip = Protocol.str(w, "ipv4");
            if (ip == null) ip = Protocol.str(w, "ipv6");
            if (b.length() > 0) b.append('\n');
            b.append("IP WAN ").append(name == null ? "-" : name);
            if (device != null && !device.equals(name))
                b.append(" (").append(device).append(')');
            b.append(": ").append(ip == null ? "tidak ada IP" : ip);
            if (Boolean.TRUE.equals(Protocol.bool(w, "is_primary")))
                b.append(" — jalur utama");
            else if (Boolean.TRUE.equals(Protocol.bool(w, "is_default")))
                b.append(" — cadangan/default");
        }
        if (b.length() > 0) return b.toString();
        String iface = Protocol.str(d, "wan_iface");
        String ip = Protocol.str(d, "wan_ip");
        if (ip != null && !ip.trim().isEmpty())
            return "IP WAN" + (iface == null ? "" : " " + iface) + ": " + ip.trim();
        return "Tidak ada IP WAN aktif terdeteksi.";
    }

    private static boolean modemLike(Map<String, Object> w) {
        String all = (str(w, "name") + " " + str(w, "device") + " "
                + str(w, "proto")).toLowerCase(Locale.ROOT);
        return all.contains("wwan") || all.contains("wwand")
                || all.contains("modem") || all.contains("usb")
                || all.contains("tether") || all.contains("qmi")
                || all.contains("mbim") || all.contains("ncm")
                || all.contains("cdc") || all.contains("rndis");
    }

    private static String str(Map<String, Object> m, String k) {
        String v = Protocol.str(m, k);
        return v == null ? "" : v;
    }

    private static String modemAnswer(Map<String, Object> d) {
        StringBuilder b = new StringBuilder();
        for (Map<String, Object> w : wanMaps(d)) {
            if (!modemLike(w)) continue;
            String name = Protocol.str(w, "name");
            String device = Protocol.str(w, "device");
            String ip = Protocol.str(w, "ipv4");
            if (ip == null) ip = Protocol.str(w, "ipv6");
            boolean active = Format.wanActive(w);
            if (b.length() > 0) b.append('\n');
            b.append("Modem ").append(name == null ? "-" : name);
            if (device != null && !device.equals(name))
                b.append(" (").append(device).append(')');
            b.append(active ? " AKTIF" : " tidak aktif");
            if (ip != null) b.append(", IP ").append(ip);
            if (Boolean.TRUE.equals(Protocol.bool(w, "is_primary")))
                b.append(", jalur utama");
            else if (Boolean.TRUE.equals(Protocol.bool(w, "is_default")))
                b.append(", cadangan/default");
            b.append('.');
        }
        if (b.length() > 0) return b.toString();
        return "Modem tidak terdeteksi sebagai jalur WAN aktif/nonaktif di status agen.";
    }

    /** Perintah SSH tetap baca-saja. Tidak ada masukan pengguna. */
    public static String directInfoCommand(String cmd) {
        if (CHECK_STORAGE.equals(cmd))
            return "df -kP / /overlay 2>/dev/null | tail -n +2";
        if (CHECK_PUBLIC_IP.equals(cmd))
            return publicIpShell() + "; printf '%s\\n' \"$ip\"; "
                    + "[ -n \"$ip\" ]";
        if (CHECK_INTERNET.equals(cmd))
            return "ping -c 1 -W 2 1.1.1.1 >/dev/null 2>&1 && echo PING_OK; "
                    + "nslookup openwrt.org 1.1.1.1 >/dev/null 2>&1 && echo DNS_OK; "
                    + publicIpShell() + "; [ -n \"$ip\" ] && echo \"HTTPS_OK $ip\"; true";
        return null;
    }

    private static String publicIpShell() {
        return "ip=''; for u in https://api.ipify.org https://icanhazip.com "
                + "https://ifconfig.me/ip; do "
                + "if command -v curl >/dev/null 2>&1; then "
                + "ip=$(curl -4fsS --connect-timeout 3 --max-time 6 \"$u\" 2>/dev/null); "
                + "elif command -v wget >/dev/null 2>&1; then "
                + "ip=$(wget -qO- -T 6 \"$u\" 2>/dev/null); "
                + "elif command -v uclient-fetch >/dev/null 2>&1; then "
                + "ip=$(uclient-fetch -qO- -T 6 \"$u\" 2>/dev/null); fi; "
                + "ip=$(printf '%s' \"$ip\" | tr -d ' \\t\\r\\n'); "
                + "case \"$ip\" in *[!0-9.]*) ip='';; *.*.*.*) break;; *) ip='';; esac; "
                + "done";
    }

    public static String directInfoAnswer(String cmd, String stdout) {
        if (CHECK_STORAGE.equals(cmd)) return storageAnswer(stdout);
        if (CHECK_PUBLIC_IP.equals(cmd)) {
            String ip = parsePublicIp(stdout);
            return ip == null
                    ? "IP publik tunnel belum terbaca dari STB. Cek internet/tunnel Nikki/OpenClash."
                    : "IP publik tunnel STB: " + ip;
        }
        if (CHECK_INTERNET.equals(cmd)) return internetAnswer(stdout);
        return "Perintah cek tidak dikenal.";
    }

    static String parsePublicIp(String stdout) {
        if (stdout == null) return null;
        for (String raw : stdout.split("\\s+")) {
            String ip = raw.trim();
            if (!ip.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) continue;
            boolean ok = true;
            for (String part : ip.split("\\.")) {
                try {
                    int n = Integer.parseInt(part);
                    if (n < 0 || n > 255) ok = false;
                } catch (NumberFormatException e) {
                    ok = false;
                }
            }
            if (ok) return ip;
        }
        return null;
    }

    static String storageAnswer(String stdout) {
        if (stdout == null || stdout.trim().isEmpty())
            return "Storage STB belum terbaca.";
        String best = null;
        long bestTotal = -1;
        for (String line : stdout.split("\\n")) {
            String[] p = line.trim().split("\\s+");
            if (p.length < 6) continue;
            try {
                long totalKb = Long.parseLong(p[1]);
                long usedKb = Long.parseLong(p[2]);
                long availKb = Long.parseLong(p[3]);
                String mount = p[p.length - 1];
                int pct = totalKb > 0
                        ? (int) Math.round(usedKb * 100.0 / totalKb) : 0;
                String text = "Storage " + mount + ": terpakai "
                        + Format.mb(usedKb) + " dari " + Format.mb(totalKb)
                        + " (" + pct + "%), bebas " + Format.mb(availKb) + ".";
                // /overlay adalah storage tulis OpenWrt; utamakan itu.
                if ("/overlay".equals(mount)) return text;
                if (totalKb > bestTotal) {
                    bestTotal = totalKb;
                    best = text;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return best == null ? "Storage STB belum terbaca." : best;
    }

    static String internetAnswer(String stdout) {
        String s = stdout == null ? "" : stdout;
        boolean ping = s.contains("PING_OK");
        boolean dns = s.contains("DNS_OK");
        String ip = null;
        for (String line : s.split("\\n")) {
            String t = line.trim();
            if (t.startsWith("HTTPS_OK "))
                ip = parsePublicIp(t.substring("HTTPS_OK ".length()));
        }
        if (ip != null)
            return "Internet STB jalan lewat jalur/tunnel aktif. IP publik: " + ip
                    + (dns ? ". DNS jalan." : ". DNS belum terbukti.");
        if (ping || dns)
            return "Internet STB sebagian jalan: "
                    + (ping ? "ping jalan" : "ping gagal") + ", "
                    + (dns ? "DNS jalan" : "DNS gagal")
                    + ", tetapi HTTPS/IP publik belum terbaca.";
        return "Tes internet dari STB gagal. Cek WAN/modem dan tunnel Nikki/OpenClash.";
    }

    /** Perintah SSH tetap layanan, sama pola PC v4.0: flag UCI
     *  diset dulu, init dijalankan, proses diverifikasi. Semua
     *  nilai dari daftar tetap Services; tidak ada masukan bebas. */
    public static String serviceShellCommand(String cmd) {
        String key = null;
        String action = null;
        if (Protocol.CMD_RESTART_NIKKI.equals(cmd)) {
            key = "nikki";
            action = "restart";
        } else if (cmd != null && cmd.startsWith("svc_")) {
            for (String app : Services.APPS) {
                for (String a : new String[]{"restart", "enable", "disable"}) {
                    if (cmd.equals(Services.cmdFor(app, a))) {
                        key = app;
                        action = a;
                    }
                }
            }
        } else if (cmd != null && cmd.startsWith("restart_")) {
            String k = cmd.substring("restart_".length());
            for (String sys : Services.SYSTEM)
                if (sys.equals(k)) {
                    key = sys;
                    action = "restart";
                }
        }
        if (key == null) return null;

        String inits, procs, cfgs;
        switch (key) {
            case "openclash":
                inits = "openclash"; procs = "clash clash_meta openclash";
                cfgs = "openclash"; break;
            case "tomato":
                inits = "tomato tomato-tunnel tomatotunnel";
                procs = "tomato tomato-tunnel tomatotunnel xray";
                cfgs = "tomato tomato-tunnel tomatotunnel"; break;
            case "nikki":
                inits = "nikki"; procs = "mihomo clash nikki";
                cfgs = "nikki"; break;
            case "adguard":
                inits = "adguardhome adguard-home";
                procs = "AdGuardHome adguardhome adguard-home";
                cfgs = "adguardhome adguard-home"; break;
            case "firewall":
                inits = "firewall"; procs = "fw4"; cfgs = ""; break;
            case "rpcd":
                inits = "rpcd"; procs = "rpcd"; cfgs = ""; break;
            default:
                inits = "uhttpd"; procs = "uhttpd"; cfgs = ""; break;
        }
        String label = Services.displayName(key);
        return "label='" + label + "'; action=" + action + "; "
                + "init=''; for n in " + inits + "; do [ -x /etc/init.d/$n ] && { init=$n; break; }; done; "
                + "esc(){ printf '%s' \"$1\" | tr '\\n\\r\\t\"\\\\' '     ' | cut -c1-300; }; "
                + "if [ -z \"$init\" ]; then printf '{\"ok\":false,\"installed\":false,\"running\":false,\"enabled\":false,\"init\":\"\",\"message\":\"%s tidak terpasang di STB (init script tidak ditemukan).\"}\\n' \"$label\"; exit 0; fi; "
                + "running(){ [ $init = firewall ] && { nft list table inet fw4 >/dev/null 2>&1; return; }; "
                + "ubus call service list \"{\\\"name\\\":\\\"$init\\\"}\" 2>/dev/null | grep -Eq '\"instances\":\\{[^}]' && return 0; "
                + "for p in " + procs + "; do pidof \"$p\" >/dev/null 2>&1 && return 0; done; return 1; }; "
                + "setuci(){ v=$1; for cfg in " + cfgs + "; do [ -f /etc/config/$cfg ] || continue; "
                + "for sec in $(uci -q show $cfg 2>/dev/null | sed -n \"s/^$cfg\\.\\([^.=]*\\)=.*/\\1/p\" | sort -u); do "
                + "for opt in enabled enable; do uci -q get $cfg.$sec.$opt >/dev/null 2>&1 && uci set $cfg.$sec.$opt=$v; done; done; "
                + "uci commit $cfg >/dev/null 2>&1; done; }; "
                + "out=''; case $action in "
                + "enable) setuci 1; out=$(/etc/init.d/$init enable 2>&1); out=\"$out $(/etc/init.d/$init start 2>&1)\";; "
                + "restart) setuci 1; out=$(/etc/init.d/$init restart 2>&1); running || out=\"$out $(/etc/init.d/$init start 2>&1)\";; "
                + "disable) setuci 0; out=$(/etc/init.d/$init stop 2>&1); out=\"$out $(/etc/init.d/$init disable 2>&1)\";; "
                + "esac; i=0; if [ $action = disable ]; then while running && [ $i -lt 5 ]; do sleep 1; i=$((i+1)); done; "
                + "else while ! running && [ $i -lt 10 ]; do sleep 1; i=$((i+1)); done; fi; "
                + "run=false; running && run=true; en=false; ls /etc/rc.d/S[0-9][0-9]$init >/dev/null 2>&1 && en=true; "
                + "ok=false; msg=''; "
                + "if [ $action = disable ]; then if [ $run = false ]; then ok=true; msg=\"$label dimatikan dan dinonaktifkan, proses sudah berhenti.\"; "
                + "else msg=\"$label masih berjalan sesudah stop. Keluaran init: $(esc \"$out\")\"; fi; "
                + "else if [ $run = true ]; then ok=true; msg=\"$label berjalan (proses terverifikasi di STB).\"; "
                + "else msg=\"$label belum berjalan sesudah $action. Periksa konfigurasi $label di LuCI (profil/subscription bisa kosong atau salah). Keluaran init: $(esc \"$out\")\"; fi; fi; "
                + "printf '{\"ok\":%s,\"installed\":true,\"running\":%s,\"enabled\":%s,\"init\":\"%s\",\"message\":\"%s\"}\\n' \"$ok\" \"$run\" \"$en\" \"$init\" \"$(esc \"$msg\")\"";
    }
}
