package id.dzawrt.jarviswrt;

import java.util.Locale;

/** Validasi alamat STB yang diisi pengguna (v2.5 dua pilihan).
 *  - Lokal: IP LAN privat (192.168.x.x / 10.x.x.x / 172.16–31.x.x)
 *    atau nama LAN pendek/*.lan/*.local. Tanpa Tailscale.
 *  - Jauh: IP Tailscale 100.64.0.0/10 atau nama MagicDNS
 *    (*.ts.net / nama pendek).
 *  IP publik / domain internet ditolak di dua-duanya: aplikasi ini
 *  hanya bicara ke STB lewat LAN rumah atau terowongan Tailscale. */
public final class AddressCheck {
    private AddressCheck() {}

    public static final class Checked {
        public final String host;   // null bila tidak valid
        public final String error;  // null bila valid
        Checked(String host, String error) { this.host = host; this.error = error; }
        public boolean valid() { return host != null; }
    }

    /** Jauh (Tailscale). Nama lama check() dipertahankan. */
    public static Checked check(String input) { return checkRemote(input); }

    public static Checked checkForMode(String mode, String input) {
        return ConnectionMode.isLocal(mode)
                ? checkLocal(input) : checkRemote(input);
    }

    /** Alamat aktif boleh Lokal atau Jauh (validasi host terpilih). */
    public static Checked checkAny(String input) {
        Checked local = checkLocal(input);
        if (local.valid()) return local;
        Checked remote = checkRemote(input);
        if (remote.valid()) return remote;
        return new Checked(null, "Alamat tidak valid.");
    }

    public static Checked checkLocal(String input) {
        String s = normalize(input);
        if (s == null) return new Checked(null, emptyOrShape(input,
                "contoh 192.168.1.1"));
        int[] o = ConnectionMode.parseIpv4(s);
        if (o != null) {
            if (ConnectionMode.isPrivateLan(o)) return new Checked(s, null);
            if (o[0] == 100 && o[1] >= 64 && o[1] <= 127)
                return new Checked(null, "Itu alamat Jauh.");
            return new Checked(null, "Bukan IP LAN.");
        }
        if (s.matches("[0-9.]+"))
            return new Checked(null, "IP Lokal tidak valid.");
        if (!isHostname(s))
            return new Checked(null, "Nama Lokal tidak valid.");
        if (s.endsWith(".ts.net"))
            return new Checked(null, "Itu alamat Jauh.");
        if (s.contains(".") && !s.endsWith(".lan") && !s.endsWith(".local")
                && !s.endsWith(".home"))
            return new Checked(null, "Pakai IP LAN / *.lan.");
        return new Checked(s, null);
    }

    public static Checked checkRemote(String input) {
        String s = normalize(input);
        if (s == null) return new Checked(null, emptyOrShape(input,
                "contoh 100.101.102.103 atau nama-stb.tailnet.ts.net"));
        int[] o = ConnectionMode.parseIpv4(s);
        if (o != null) {
            if (o[0] == 100 && o[1] >= 64 && o[1] <= 127)
                return new Checked(s, null);
            if (ConnectionMode.isPrivateLan(o))
                return new Checked(null, "Itu alamat Lokal.");
            return new Checked(null, "Bukan IP Tailscale.");
        }
        if (s.matches("[0-9.]+"))
            return new Checked(null, "IP Jauh tidak valid.");
        if (!isHostname(s))
            return new Checked(null, "Nama Jauh tidak valid.");
        if (s.contains(".") && !s.endsWith(".ts.net"))
            return new Checked(null, "Pakai MagicDNS *.ts.net.");
        return new Checked(s, null);
    }

    private static boolean isHostname(String s) {
        return s.matches("[a-z0-9]([a-z0-9-]*[a-z0-9])?"
                + "(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*");
    }

    /** Bersihkan skema/port/path; null bila kosong/bentuk salah. */
    private static String normalize(String input) {
        if (input == null) return null;
        String s = input.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) return null;
        if (s.startsWith("http://")) s = s.substring(7);
        else if (s.startsWith("https://")) s = s.substring(8);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (s.contains("/") || s.contains(" ") || s.contains("@")
                || s.contains("?")) return null;
        // Port boleh ikut tertulis; diabaikan (SSH/Web UI port diatur sendiri).
        int colon = s.lastIndexOf(':');
        if (colon > 0) s = s.substring(0, colon);
        return s.isEmpty() ? null : s;
    }

    private static String emptyOrShape(String input, String example) {
        if (input == null || input.trim().isEmpty())
            return "Alamat kosong.";
        return "Alamat tidak valid.";
    }
}
