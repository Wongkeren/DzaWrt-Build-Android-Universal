package id.dzawrt.jarviswrt;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Format tampilan + kalimat yang dibacakan TTS. Murni Java, teruji. */
public final class Format {
    private Format() {}

    public static String uptime(long seconds) {
        if (seconds < 0) return "-";
        long d = seconds / 86400, h = (seconds % 86400) / 3600;
        long m = (seconds % 3600) / 60, s = seconds % 60;
        if (d > 0) return d + " hari " + h + " jam " + m + " menit";
        if (h > 0) return h + " jam " + m + " menit";
        if (m > 0) return m + " menit " + s + " detik";
        return s + " detik";
    }

    public static String mb(long kb) {
        if (kb < 0) return "-";
        if (kb >= 1024 * 1024) return String.format(Locale.ROOT, "%.1f GB", kb / 1048576.0);
        return (kb / 1024) + " MB";
    }

    /** WAN ini aktif? (v2.2: hanya WAN aktif yang tampil, yang mati
     *  disembunyikan). Bukti terkuat: field active/up dari agen.
     *  up=false tegas berarti mati, walau masih ada IP/default basi.
     *  Bila agen tidak melaporkan up/active, IP/jalur utama/default
     *  dipakai sebagai bukti aktif (cadangan yang benar-benar jalan
     *  ber-IP dan jadi default). */
    public static boolean wanActive(Map<String, Object> w) {
        if (w == null) return false;
        Boolean active = Protocol.bool(w, "active");
        if (active != null) return active;
        Boolean up = Protocol.bool(w, "up");
        if (up != null) return up;
        String state = Protocol.str(w, "state");
        if (state != null) {
            String s = state.trim().toLowerCase(Locale.ROOT);
            if (s.equals("up") || s.equals("active") || s.equals("online")
                    || s.equals("connected")) return true;
            if (s.equals("down") || s.equals("inactive") || s.equals("offline")
                    || s.equals("disconnected")) return false;
        }
        String ip = Protocol.str(w, "ipv4");
        if (ip == null) ip = Protocol.str(w, "ipv6");
        if (ip != null && !ip.trim().isEmpty()) return true;
        return Boolean.TRUE.equals(Protocol.bool(w, "is_primary"))
                || Boolean.TRUE.equals(Protocol.bool(w, "is_default"));
    }

    /** Baris-baris kartu status (label: nilai), hanya field yang ada. */
    public static String statusCard(Map<String, Object> d) {
        StringBuilder b = new StringBuilder();
        String host = Protocol.str(d, "hostname");
        b.append("Hostname: ").append(host == null ? "-" : host).append('\n');
        long up = Protocol.lng(d, "uptime_s", -1);
        b.append("Uptime: ").append(uptime(up)).append('\n');
        long total = Protocol.lng(d, "mem_total_kb", -1);
        long avail = Protocol.lng(d, "mem_avail_kb", -1);
        if (total > 0 && avail >= 0) {
            long used = Math.max(0, total - avail);
            int pct = (int) Math.round(used * 100.0 / total);
            b.append("RAM terpakai: ").append(mb(used)).append(" dari ")
             .append(mb(total)).append(" (").append(pct).append("%)\n");
        }
        long dev = Protocol.lng(d, "devices_count", -1);
        if (dev >= 0) b.append("Perangkat online: ").append(dev).append('\n');
        Boolean nikki = Protocol.bool(d, "nikki");
        b.append("Nikki: ").append(nikki == null ? "tidak diketahui" : nikki ? "aktif" : "mati").append('\n');
        String parental = Protocol.str(d, "parental");
        b.append("dzaparental: ").append(parental == null || parental.isEmpty()
                ? "tidak terdeteksi" : parental).append('\n');
        Object wansObj = d.get("wans");
        boolean wanShown = false;
        boolean wansReported = wansObj instanceof List && !((List<?>) wansObj).isEmpty();
        if (wansObj instanceof List) {
            for (Object o : (List<?>) wansObj) {
                if (!(o instanceof Map)) continue;
                @SuppressWarnings("unchecked") Map<String, Object> w = (Map<String, Object>) o;
                if (!wanActive(w)) continue; // WAN mati tidak tampil
                String name = Protocol.str(w, "name");
                String ip = Protocol.str(w, "ipv4");
                if (ip == null) ip = Protocol.str(w, "ipv6");
                Boolean def = Protocol.bool(w, "is_default");
                Boolean prim = Protocol.bool(w, "is_primary");
                b.append("WAN ").append(name == null ? "-" : name).append(": ")
                 .append(ip == null ? "tidak ada IP" : ip)
                 .append(" AKTIF")
                 .append(Boolean.TRUE.equals(prim) ? " (jalur utama)"
                         : Boolean.TRUE.equals(def) ? " (cadangan default)" : "")
                 .append('\n');
                wanShown = true;
            }
        }
        if (wansReported && !wanShown)
            b.append("WAN: tidak ada jalur aktif\n");
        if (!wanShown && !wansReported) {
            String wanIf = Protocol.str(d, "wan_iface");
            String wanIp = Protocol.str(d, "wan_ip");
            if (wanIf != null || wanIp != null)
                b.append("WAN: ").append(wanIf == null ? "-" : wanIf)
                 .append(wanIp == null ? "" : " (" + wanIp + ")").append('\n');
        }
        double temp = Protocol.dbl(d, "temp_c", -1);
        if (temp > 0) b.append(String.format(Locale.ROOT, "Suhu: %.0f°C\n", temp));
        double load = Protocol.dbl(d, "load1", -1);
        if (load >= 0) b.append(String.format(Locale.ROOT, "Load: %.2f\n", load));
        String ts = Protocol.str(d, "tailscale_ip");
        if (ts != null) b.append("IP Tailscale: ").append(ts).append('\n');
        // Mode akses v2.4; agen lama tanpa access_mode = webui.
        b.append("Mode akses: ").append(AccessMode.label(AccessMode.fromData(d)))
         .append(AccessMode.reported(d) ? "" : " (agen lama)").append('\n');
        return b.toString().trim();
    }

    /** Kalimat ringkas untuk dibacakan. */
    public static String statusSpoken(Map<String, Object> d) {
        StringBuilder b = new StringBuilder();
        String host = Protocol.str(d, "hostname");
        b.append("STB ").append(host == null ? "" : host + " ").append("online. ");
        long up = Protocol.lng(d, "uptime_s", -1);
        if (up >= 0) b.append("Uptime ").append(uptime(up)).append(". ");
        long total = Protocol.lng(d, "mem_total_kb", -1);
        long avail = Protocol.lng(d, "mem_avail_kb", -1);
        if (total > 0 && avail >= 0)
            b.append("RAM terpakai ").append(mb(Math.max(0, total - avail)))
             .append(" dari ").append(mb(total)).append(". ");
        long dev = Protocol.lng(d, "devices_count", -1);
        if (dev >= 0) b.append(dev).append(" perangkat online. ");
        Boolean nikki = Protocol.bool(d, "nikki");
        if (nikki != null) b.append("Nikki ").append(nikki ? "aktif. " : "mati. ");
        String parental = Protocol.str(d, "parental");
        b.append(parental == null || parental.isEmpty()
                ? "dzaparental tidak terdeteksi." : "dzaparental " + parental + ".");
        return b.toString().trim();
    }

    @SuppressWarnings("unchecked")
    public static String devicesText(List<Object> devices) {
        if (devices == null || devices.isEmpty()) return "Tidak ada perangkat online.";
        StringBuilder b = new StringBuilder(devices.size() + " perangkat online:\n");
        for (Object o : devices) {
            if (!(o instanceof Map)) continue;
            Map<String, Object> m = (Map<String, Object>) o;
            String name = Protocol.str(m, "name");
            String ip = Protocol.str(m, "ip");
            String mac = Protocol.str(m, "mac");
            b.append("• ").append(name == null || name.isEmpty() ? "(tanpa nama)" : name);
            if (ip != null) b.append(" — ").append(ip);
            if (mac != null) b.append("  [").append(mac).append(']');
            b.append('\n');
        }
        return b.toString().trim();
    }

    @SuppressWarnings("unchecked")
    public static String devicesSpoken(List<Object> devices) {
        if (devices == null || devices.isEmpty()) return "Tidak ada perangkat online.";
        StringBuilder names = new StringBuilder();
        int named = 0;
        for (Object o : devices) {
            if (!(o instanceof Map)) continue;
            String name = Protocol.str((Map<String, Object>) o, "name");
            if (name != null && !name.isEmpty() && named < 8) {
                if (named > 0) names.append(", ");
                names.append(name);
                named++;
            }
        }
        return devices.size() + " perangkat online"
                + (named > 0 ? ": " + names + "." : ".");
    }

    /** Pesan sukses per perintah (dipakai bila agen tidak memberi message). */
    public static String successText(String cmd, Protocol.Result r) {
        if (r != null && r.message != null && !r.message.trim().isEmpty()) return r.message.trim();
        if (Protocol.CMD_RESTART_NIKKI.equals(cmd)) return "Nikki sedang direstart.";
        if (Protocol.CMD_WIFI_ON.equals(cmd)) return "WiFi dinyalakan.";
        if (Protocol.CMD_WIFI_OFF.equals(cmd)) return "WiFi dimatikan.";
        if (Protocol.CMD_REBOOT.equals(cmd)) return "STB restart. Tunggu 1–2 menit.";
        if (Protocol.CMD_POWEROFF.equals(cmd)) return "STB dimatikan.";
        if (Protocol.CMD_MODE_TERMFILE.equals(cmd))
            return "Mode Terminal + File aktif.";
        if (Protocol.CMD_MODE_WEBUI.equals(cmd))
            return "Mode Web UI LuCI aktif.";
        String svc = Services.labelFor(cmd);
        if (svc != null) return svc + " selesai.";
        return "Berhasil.";
    }
}
