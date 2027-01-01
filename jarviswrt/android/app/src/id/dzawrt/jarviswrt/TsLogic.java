package id.dzawrt.jarviswrt;

import java.util.List;
import java.util.Map;

/** Logika murni Tailscale tertanam v4.2: parsing status CLI
 *  (tailscale status --json) dan URL login. Tanpa Android,
 *  bisa diuji sandbox. */
public final class TsLogic {
    private TsLogic() {}

    public static final int SOCKS_PORT = 11055;
    public static final String HOSTNAME = "jarviswrt-hp";

    public static final class Status {
        public String backendState = ""; // Running | NeedsLogin | Stopped | ...
        public String authUrl = "";
        public String selfIp = "";
        public boolean running() { return "Running".equals(backendState); }
        public boolean needsLogin() {
            return "NeedsLogin".equals(backendState)
                    || "NeedsMachineAuth".equals(backendState);
        }
    }

    @SuppressWarnings("unchecked")
    public static Status parseStatus(String json) {
        Status s = new Status();
        if (json == null || json.trim().isEmpty()) return s;
        try {
            Map<String, Object> root = MiniJson.parseObject(json.trim());
            Object bs = root.get("BackendState");
            if (bs != null) s.backendState = String.valueOf(bs);
            Object au = root.get("AuthURL");
            if (au != null) s.authUrl = String.valueOf(au);
            Object self = root.get("Self");
            if (self instanceof Map) {
                Object ips = ((Map<String, Object>) self).get("TailscaleIPs");
                if (ips instanceof List && !((List<?>) ips).isEmpty())
                    s.selfIp = String.valueOf(((List<?>) ips).get(0));
            }
        } catch (RuntimeException ignored) {
            // JSON belum lengkap saat daemon baru bangun: status kosong.
        }
        return s;
    }

    /** Ambil URL login https://login.tailscale.com/... dari keluaran CLI. */
    public static String extractLoginUrl(String text) {
        if (text == null) return "";
        int i = text.indexOf("https://login.tailscale.com/");
        if (i < 0) i = text.indexOf("https://login.tailscale.io/");
        if (i < 0) return "";
        int end = i;
        while (end < text.length()
                && !Character.isWhitespace(text.charAt(end))
                && text.charAt(end) != '"' && text.charAt(end) != '\'')
            end++;
        return text.substring(i, end);
    }

    /** v4.2: URL login dari satu baris keluaran streaming CLI.
     *  Baris tanpa URL menghasilkan "" agar pembaca lanjut. */
    public static String loginUrlFromLine(String line) {
        return extractLoginUrl(line == null ? "" : line.trim());
    }

    /** Pesan status jujur Bahasa Indonesia. */
    public static String friendly(Status s) {
        if (s == null) return "Tailscale tertanam belum jalan.";
        if (s.running())
            return "Tailscale tertanam terhubung"
                    + (s.selfIp.isEmpty() ? "." : " (" + s.selfIp + ").");
        if (s.needsLogin())
            return "Tailscale tertanam perlu login sekali. "
                    + "Tekan Login Tailscale, setujui di browser, "
                    + "lalu kembali ke JarvisWrt.";
        if ("Stopped".equals(s.backendState))
            return "Tailscale tertanam berhenti. Tekan Konek Tailscale.";
        return "Tailscale tertanam: "
                + (s.backendState.isEmpty() ? "menyiapkan…" : s.backendState);
    }
}
