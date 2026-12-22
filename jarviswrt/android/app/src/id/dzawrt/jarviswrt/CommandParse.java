package id.dzawrt.jarviswrt;

import java.util.Locale;

/** Kenali perintah suara Bahasa Indonesia -> cmd protokol / suara.
 *  Murni Java supaya teruji. null = tidak dikenali (jangan menebak
 *  perintah berbahaya dari kata yang ambigu seperti "restart" saja).
 *  Semua hasil parse wajib konfirmasi dulu di MainActivity. */
public final class CommandParse {
    private CommandParse() {}

    /** Coba semua alternatif recognizer; hasil pertama yang jelas
     *  perintahnya dipakai. Alternatif ngawur tidak menebak aksi. */
    public static String parseAny(Iterable<String> alternatives) {
        if (alternatives == null) return null;
        for (String spoken : alternatives) {
            String cmd = parse(spoken);
            if (cmd != null) return cmd;
        }
        return null;
    }

    public static String parse(String spoken) {
        if (spoken == null) return null;
        String s = canonicalize(spoken);
        if (s.trim().isEmpty()) return null;

        // Pertanyaan alami panjang/pendek: "gimana internet saya",
        // "internet lancar tidak", "STB panas tidak", "lemot kenapa".
        boolean ask = has(s, "bagaimana", "gimana", "kenapa", "kok",
                "apakah", "apa", "berapa", "siapa", "mana", "tidak", "nggak",
                "gak", "ndak", "belum", "sudah");
        boolean predicate = has(s, "lancar", "sehat", "normal", "aman",
                "panas", "lemot", "lambat", "penuh", "putus", "jalan",
                "hidup", "nyala", "aktif", "nyambung", "terhubung",
                "konek", "online", "baik", "mati", "down",
                "error", "bermasalah", "gangguan");
        boolean question = ask || predicate;
        boolean check = has(s, "cek", "check", "lihat", "tampilkan",
                "berapa", "status", "kondisi") || question;
        boolean restart = has(s, "restart", "reboot", "mulai ulang",
                "nyalakan ulang", "hidupkan ulang", "restartkan");
        boolean enable = has(s, "enable", "aktifkan", "nyalakan",
                "hidupkan", "on");
        boolean disable = has(s, "disable", "nonaktifkan", "matikan",
                "off");
        boolean open = has(s, "buka", "open", "masuk");
        boolean explicitAction = restart || enable || disable || open;
        // Aksi eksplisit ("restart Nikki biar internet lancar")
        // tidak ditelan pertanyaan; pertanyaan kuat ("kenapa Nikki
        // mati?") tetap jadi cek baca-saja yang aman.
        boolean natural = ask || !explicitAction;
        String trimmed = s.trim();

        // IP dulu: frasa paling spesifik tidak boleh tertelan cek lain.
        if (s.contains(" ip lokal") || s.contains(" ip lan")
                || s.contains(" lan ip") || s.contains(" ip stb")
                || s.contains(" ip router") || s.contains(" ip openwrt")
                || s.contains(" alamat lokal"))
            return VoiceCommands.CHECK_LAN_IP;
        if (s.contains(" ip saya") || s.contains(" ipku")
                || s.contains(" alamat ip saya") || trimmed.equals("ip"))
            return VoiceCommands.CHECK_PUBLIC_IP;
        if (s.contains(" ip publik") || s.contains(" ip public")
                || s.contains(" publik tunnel") || s.contains(" public tunnel")
                || s.contains(" ip tunnel") || s.contains(" tunnel ip")
                || (check && s.contains(" tunnel")))
            return VoiceCommands.CHECK_PUBLIC_IP;
        if (s.contains(" ip tailscale") || s.contains(" tailscale ip")
                || (check && s.contains(" tailscale")))
            return VoiceCommands.CHECK_TAILSCALE_IP;
        if (s.contains(" ip wan") || s.contains(" wan ip")
                || (check && s.contains(" wan")))
            return VoiceCommands.CHECK_WAN_IP;

        // Lemot + internet: pertanyaan kondisi, bukan aksi layanan.
        if (natural && (has(s, "lemot", "lambat", "lelet")
                || s.contains(" kok lambat") || s.contains(" internet berat")))
            return VoiceCommands.CHECK_SLOW;
        if (natural && s.contains(" internet") && question
                && !s.contains(" modem") && !s.contains(" sinyal")
                && !s.contains(" nikki") && !s.contains(" openclash")
                && !s.contains(" tomato") && !s.contains(" adguard")
                && !s.contains(" parental") && !s.contains(" dzaparental"))
            return VoiceCommands.CHECK_INTERNET;
        if (trimmed.equals("internet"))
            return VoiceCommands.CHECK_INTERNET;

        // Uptime + mode akses ditanya, bukan diganti.
        if (s.contains(" uptime") || s.contains(" berapa lama")
                || s.contains(" nyala berapa") || s.contains(" hidup berapa"))
            return VoiceCommands.CHECK_UPTIME;
        if (s.contains(" mode ") && ask
                && !s.contains(" web ui") && !s.contains(" webui")
                && !s.contains(" terminal") && !s.contains(" luci"))
            return VoiceCommands.CHECK_MODE;

        // Mode sebelum buka Web UI: "mode web ui" bukan membuka halaman.
        if (s.contains(" mode ") && (s.contains(" terminal")
                || s.contains(" termfile")))
            return Protocol.CMD_MODE_TERMFILE;
        if (s.contains(" mode ") && (s.contains(" web ui")
                || s.contains(" webui") || s.contains(" luci")))
            return Protocol.CMD_MODE_WEBUI;

        // Buka halaman HP.
        if (open && (s.contains(" file manager") || s.contains(" filemanager")
                || s.contains(" tinyfm") || s.contains(" berkas")))
            return VoiceCommands.OPEN_FILE_MANAGER;
        if (open && (s.contains(" terminal") || s.contains(" ssh")))
            return VoiceCommands.OPEN_TERMINAL;
        if (open && (s.contains(" web ui") || s.contains(" webui")
                || s.contains(" luci")))
            return VoiceCommands.OPEN_WEBUI;

        // Remote ditanya ("remote aktif tidak") bukan dinyalakan.
        if (s.contains(" remote") && (ask || check)
                && !has(s, "nyalakan", "matikan", "aktifkan",
                        "nonaktifkan", "enable", "disable"))
            return VoiceCommands.CHECK_REMOTE;
        // Saklar Remote sebelum layanan: "matikan remote" bukan STB.
        if (s.contains(" remote")) {
            if (disable) return VoiceCommands.REMOTE_OFF;
            if (enable) return VoiceCommands.REMOTE_ON;
        }

        // Layanan aplikasi + sistem. Alias OC/Tomato/AdGuard termasuk.
        String service = serviceKey(s);
        if (service != null && natural && question
                && !restart && !has(s, "nyalakan", "matikan",
                        "aktifkan", "nonaktifkan", "enable", "disable"))
            return VoiceCommands.checkServiceCmd(service);
        if (service != null && trimmed.length() <= 12
                && (trimmed.equals("nikki") || trimmed.equals("oc")
                        || trimmed.equals("openclash")
                        || trimmed.equals("tomato")
                        || trimmed.equals("adguard")))
            return VoiceCommands.checkServiceCmd(service);
        if (service != null) {
            if (restart) {
                if ("nikki".equals(service)) return Protocol.CMD_RESTART_NIKKI;
                return Services.cmdFor(service, "restart");
            }
            if (disable) return Services.cmdFor(service, "disable");
            if (enable) return Services.cmdFor(service, "enable");
        }
        String system = systemKey(s);
        if (system != null && natural && question && !restart)
            return VoiceCommands.checkServiceCmd(system);
        if (system != null && restart)
            return Services.cmdFor(system, "restart");

        boolean wifi = s.contains(" wifi ") || s.contains(" wi fi ");
        boolean stb = s.contains(" stb ") || s.contains(" openwrt ")
                || s.contains(" router ") || s.contains(" dzawrt ");
        boolean mati = disable || s.contains(" mati")
                || s.contains(" shutdown") || s.contains(" power off")
                || s.contains(" poweroff");
        boolean nyala = enable || s.contains(" nyala")
                || s.contains(" hidup");

        // Cek spesifik sebelum aksi WiFi/status umum.
        if (check && (s.contains(" suhu") || s.contains(" panas")
                || s.contains(" temperatur")
                || s.contains(" temperature")))
            return VoiceCommands.CHECK_TEMP;
        if (check && (s.contains(" ram") || s.contains(" memori")
                || s.contains(" memory")))
            return VoiceCommands.CHECK_RAM;
        if (check && (s.contains(" storage") || s.contains(" penyimpanan")
                || s.contains(" disk") || s.contains(" rootfs")
                || s.contains(" overlay")))
            return VoiceCommands.CHECK_STORAGE;
        if (check && wifi && !s.contains(" siapa")
                && !s.contains(" perangkat") && !s.contains(" online"))
            return VoiceCommands.CHECK_WIFI;
        if (check && (s.contains(" dzaparental") || s.contains(" parental")))
            return VoiceCommands.CHECK_PARENTAL;
        if (check && s.contains(" modem"))
            return VoiceCommands.CHECK_MODEM;
        if (check && s.contains(" internet"))
            return VoiceCommands.CHECK_INTERNET;
        if (s.contains(" perangkat") || s.contains(" device")
                || s.contains(" siapa online") || s.contains(" siapa saja")
                || s.contains(" yang online") || s.contains(" siapa yang")
                || s.contains(" berapa online") || s.contains(" klien")
                || (s.contains(" online") && (ask || s.contains(" siapa"))))
            return Protocol.CMD_DEVICES;

        // Kondisi OpenWrt/STB/router secara umum.
        if (natural && (s.contains(" kondisi")
                || ((s.contains(" sehat") || s.contains(" normal")
                        || s.contains(" aman") || s.contains(" baik baik"))
                        && (stb || question))
                || ((s.contains(" gimana") || s.contains(" bagaimana")
                        || s.contains(" kabar")) && stb)
                || trimmed.equals("kondisi") || trimmed.equals("sehat")
                || trimmed.equals("gimana")))
            return VoiceCommands.CHECK_CONDITION;
        if (trimmed.equals("panas")) return VoiceCommands.CHECK_TEMP;
        if (trimmed.equals("wifi")) return VoiceCommands.CHECK_WIFI;
        if (trimmed.equals("modem")) return VoiceCommands.CHECK_MODEM;
        if (wifi && mati) return Protocol.CMD_WIFI_OFF;
        if (wifi && nyala) return Protocol.CMD_WIFI_ON;
        if (mati && stb) return Protocol.CMD_POWEROFF;
        if (restart && stb) return Protocol.CMD_REBOOT;
        if (s.contains(" status") || s.contains(" kondisi")
                || s.contains(" cek stb") || s.contains(" cek openwrt")
                || s.trim().equals("cek"))
            return Protocol.CMD_STATUS;
        return null;
    }

    /** Samakan bunyi mirip Indonesia/Inggris dari recognizer ke
     *  kata perintah baku, misalnya "IP One" -> "ip wan",
     *  "tel skal" -> "tailscale", "rista niki" -> "restart nikki".
     *  Alias konteks dijaga: "one" sendirian tidak jadi WAN. */
    private static String canonicalize(String spoken) {
        String s = " " + spoken.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\s+", " ").trim() + " ";

        // Frasa yang sering salah dengar.
        s = s.replaceAll(" apa kah ", " apakah ");
        s = s.replaceAll(" baik baik saja ", " baik baik ");
        s = s.replaceAll(" (ai pi|i pi) ", " ip ");
        s = s.replaceAll(" ip (one|wan|wen|when|won|wun) ", " ip wan ");
        s = s.replaceAll(" (one|wen|when|won|wun) ip ", " wan ip ");
        s = s.replaceAll(" (tell|tel|tail|teil|telis) "
                + "(skill|skil|skal|scale|skel|skale|sekal) ",
                " tailscale ");
        s = s.replaceAll(" open (clash|klas|class|kles) ", " openclash ");
        s = s.replaceAll(" o c ", " oc ");
        s = s.replaceAll(" (tomato|tomat|tomatto) (tunnel|tunel|tanel) ",
                " tomato ");
        s = s.replaceAll(" (ad|et|at) guard ", " adguard ");
        s = s.replaceAll(" (dza|za|jasa|desa) parental ", " dzaparental ");
        s = s.replaceAll(" wi fi ", " wifi ");
        s = s.replaceAll(" web (ui|yui) ", " web ui ");
        s = s.replaceAll(" file (manager|menejer|manajer) ", " file manager ");

        // Alias satu kata.
        s = replaceWords(s, "restart",
                "rista", "ristar", "restar", "restat", "restartkan");
        s = replaceWords(s, "enable",
                "enebel", "enabel", "enebal", "anable", "enablekan");
        s = replaceWords(s, "disable",
                "disebel", "disabel", "disebal", "disablekan");
        s = replaceWords(s, "nikki", "niki", "niky", "nicky", "nikie");
        s = replaceWords(s, "openclash",
                "openklas", "openclass", "openkles");
        s = replaceWords(s, "tomato", "tomatto");
        s = replaceWords(s, "adguard",
                "adgat", "adgard", "etguard", "atguard", "adguardhome");
        s = replaceWords(s, "tailscale",
                "telscale", "tellscale", "telskill", "tellskill",
                "tailskill", "telskel", "tailscal", "teliskal");
        s = replaceWords(s, "dzaparental",
                "jasaparental", "zaparental", "dzaparentel");
        s = replaceWords(s, "status", "setatus", "statu", "statusnya");
        s = replaceWords(s, "suhu", "suhuu", "suhunya");
        s = replaceWords(s, "modem", "moden", "modemm");
        s = replaceWords(s, "internet", "interner", "internett", "intenet");
        s = replaceWords(s, "wifi", "waifai", "wifai", "waifi");
        s = replaceWords(s, "cek", "cekkan", "chek", "checkkan");
        s = replaceWords(s, "publik", "pablik");
        s = replaceWords(s, "tunnel",
                "tunel", "tanel", "tanol", "tunol", "toonel", "tunnelnya");
        s = replaceWords(s, "gimana",
                "gmn", "gmna", "gimna", "gimanaa", "bagaimna");
        s = replaceWords(s, "kenapa", "knp", "kenapaa", "kenapaah");
        s = replaceWords(s, "internet",
                "internetku", "internetnya", "internetmu");
        s = replaceWords(s, "stb", "stbku", "stbnya");
        s = replaceWords(s, "router", "routerku", "routernya");
        s = replaceWords(s, "openwrt", "openwrtku", "openwrtnya");
        s = replaceWords(s, "wifi", "wifinya", "wifiku");
        s = replaceWords(s, "modem", "modemnya", "modemku");
        s = replaceWords(s, "nikki", "nikkinya", "nikkiku");
        s = replaceWords(s, "kondisi", "kondisinya", "kondisiku");
        s = replaceWords(s, "lemot", "lemott", "lemotnya");
        s = replaceWords(s, "lambat", "lambatnya", "melambat");
        s = replaceWords(s, "nyambung",
                "nyambungnya", "tersambung", "sambung");
        s = replaceWords(s, "online", "onlen", "onlinenya");
        s = replaceWords(s, "perangkat", "perangkatnya", "perangkatku");
        s = replaceWords(s, "remote", "remot", "remotenya");
        s = replaceWords(s, "terminal", "terminel");
        s = replaceWords(s, "firewall", "fairwal", "firewol");

        // Fuzzy ringan untuk sisa salah dengar satu-dua huruf pada
        // kata perintah panjang. Kata pendek/ambigu tidak ditebak.
        String[] vocab = {"restart", "enable", "disable", "nikki",
                "openclash", "tomato", "adguard", "tailscale", "status",
                "modem", "internet", "dzaparental", "firewall",
                "terminal", "remote", "publik", "tunnel", "parental",
                "perangkat", "storage", "penyimpanan", "temperatur",
                "memori", "bagaimana", "gimana", "kondisi", "sehat",
                "lancar", "lemot", "lambat", "nyambung", "terhubung",
                "online", "uptime", "parental"};
        String[] tokens = s.trim().split(" ");
        StringBuilder out = new StringBuilder(" ");
        for (String token : tokens) {
            out.append(fuzzyToken(token, vocab)).append(' ');
        }
        return out.toString();
    }

    private static String replaceWords(String s, String canonical,
                                       String... aliases) {
        for (String alias : aliases)
            s = s.replace(" " + alias + " ", " " + canonical + " ");
        return s;
    }

    private static String fuzzyToken(String token, String[] vocab) {
        if (token.length() < 5) return token;
        String best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (String word : vocab) {
            if (word.equals(token)) return token;
            int allowed = word.length() >= 8 ? 2 : 1;
            if (Math.abs(word.length() - token.length()) > allowed)
                continue;
            int distance = editDistance(token, word, allowed);
            if (distance <= allowed && distance < bestDistance) {
                best = word;
                bestDistance = distance;
            }
        }
        return best == null ? token : best;
    }

    private static int editDistance(String a, String b, int limit) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            int rowMin = cur[0];
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1),
                        prev[j - 1] + cost);
                rowMin = Math.min(rowMin, cur[j]);
            }
            if (rowMin > limit) return limit + 1;
            int[] swap = prev;
            prev = cur;
            cur = swap;
        }
        return prev[b.length()];
    }

    private static boolean has(String s, String... words) {
        for (String w : words)
            if (s.contains(" " + w + " "))
                return true;
        return false;
    }

    private static String serviceKey(String s) {
        if (s.contains(" nikki ") || s.contains(" niki ")) return "nikki";
        if (s.contains(" openclash ") || s.contains(" open clash ")
                || s.contains(" oc ") || s.contains(" o c "))
            return "openclash";
        if (s.contains(" tomato ") || s.contains(" tomat "))
            return "tomato";
        if (s.contains(" adguard ") || s.contains(" ad guard ")
                || s.contains(" adguardhome "))
            return "adguard";
        return null;
    }

    private static String systemKey(String s) {
        if (s.contains(" firewall ")) return "firewall";
        if (s.contains(" rpcd ") || s.contains(" r p c d ")) return "rpcd";
        if (s.contains(" uhttpd ") || s.contains(" u httpd ")) return "uhttpd";
        return null;
    }

    public static String examples() {
        return VoiceCommands.examples();
    }
}
