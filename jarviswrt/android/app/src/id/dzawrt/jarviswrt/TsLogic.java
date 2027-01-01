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

    /** v4.3: ambil log dari baris panic: pertama (bukan ekor
     *  600 byte yang memotong penyebabnya), maks 4000 karakter.
     *  Tanpa panic, kembalikan ekor log biasa. */
    public static String panicLog(String log) {
        if (log == null || log.trim().isEmpty()) return "";
        int i = log.indexOf("panic:");
        String s = i >= 0 ? log.substring(i)
                : log.substring(Math.max(0, log.length() - 600));
        s = s.trim();
        return s.length() > 4000 ? s.substring(0, 4000) : s;
    }

    /** v4.3: daemon mati boleh direstart otomatis maks 3x
     *  selama deadline belum lewat; identitas tersimpan jadi
     *  restart tidak login ulang. */
    public static boolean shouldRestart(int attempt, long nowMs,
                                        long deadlineMs) {
        return attempt < 3 && nowMs < deadlineMs;
    }

    /** v4.3: log khusus Tailscale kecil saja untuk layar:
     *  maks 6 baris terakhir / 700 karakter; baris panic:
     *  selalu ikut bila ada. Log utuh tetap di file daemon. */
    public static String smallLog(String log) {
        if (log == null || log.trim().isEmpty())
            return "(log Tailscale kosong)";
        String[] lines = log.trim().split("\n");
        java.util.List<String> keep = new java.util.ArrayList<>();
        for (String l : lines)
            if (l.trim().startsWith("panic:")) keep.add(l.trim());
        for (int i = Math.max(0, lines.length - 6);
                i < lines.length; i++) {
            String l = lines[i].trim();
            if (!l.isEmpty() && !keep.contains(l)) keep.add(l);
        }
        String s = String.join("\n", keep);
        return s.length() > 700 ? s.substring(s.length() - 700) : s;
    }

    /** v4.4: URL login yang sama jangan dibuka berulang —
     *  loop login sesudah node terdaftar (daemon crash lalu
     *  restart membuka URL lama lagi). URL baru tetap dibuka. */
    public static boolean shouldOpenLogin(String url, String lastOpened) {
        return url != null && !url.isEmpty() && !url.equals(lastOpened);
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
