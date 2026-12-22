package id.dzawrt.jarviswrt;

import java.util.Locale;

/** Pilihan koneksi HP ke STB (v2.5): Lokal (LAN rumah, tanpa
 *  Tailscale) vs Jauh (Tailscale). Dua alamat tersimpan terpisah;
 *  SEMUA fitur (status, layanan, terminal, file, Web UI LuCI,
 *  reboot/poweroff) memakai alamat aktif dari mode terpilih.
 *  Murni, teruji sandbox: migrasi alamat lama, pilihan alamat
 *  aktif, dan keputusan deteksi otomatis. */
public final class ConnectionMode {
    public static final String LOCAL = "local";
    public static final String REMOTE = "remote";
    /** Alamat LAN bawaan OpenWrt pengguna. */
    public static final String DEFAULT_LOCAL = "192.168.1.1";

    private ConnectionMode() {}

    public static boolean isLocal(String mode) {
        return LOCAL.equals(mode);
    }

    /** Mode tidak dikenal/kosong -> Jauh (perilaku lama v2.4). */
    public static String normalize(String mode) {
        return LOCAL.equals(mode) ? LOCAL : REMOTE;
    }

    public static String other(String mode) {
        return isLocal(mode) ? REMOTE : LOCAL;
    }

    public static String label(String mode) {
        return isLocal(mode) ? "🏠 Lokal" : "🌍 Jauh";
    }

    public static String description(String mode) {
        return isLocal(mode) ? "LAN rumah" : "Tailscale";
    }

    /** Badge jujur: mode + alamat aktif yang benar-benar dipakai. */
    public static String badge(String mode, String activeAddress) {
        String addr = activeAddress == null || activeAddress.trim().isEmpty()
                ? "alamat belum diisi" : activeAddress.trim();
        return label(mode) + " • " + addr;
    }

    public static String addressFor(String mode, String local, String remote) {
        String a = isLocal(mode) ? local : remote;
        return a == null ? "" : a.trim();
    }

    /** Kelas alamat: LOCAL untuk IP LAN privat, REMOTE untuk IP
     *  Tailscale 100.64.0.0/10 / MagicDNS *.ts.net / nama pendek,
     *  null bila tidak jelas (IP publik, domain internet, kosong). */
    public static String classify(String address) {
        if (address == null) return null;
        String s = address.trim().toLowerCase(Locale.ROOT);
        if (s.startsWith("http://")) s = s.substring(7);
        else if (s.startsWith("https://")) s = s.substring(8);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        int colon = s.lastIndexOf(':');
        if (colon > 0) s = s.substring(0, colon);
        if (s.isEmpty()) return null;
        int[] o = parseIpv4(s);
        if (o != null) {
            if (isPrivateLan(o)) return LOCAL;
            if (o[0] == 100 && o[1] >= 64 && o[1] <= 127) return REMOTE;
            return null;
        }
        if (s.endsWith(".ts.net")) return REMOTE;
        if (s.endsWith(".lan") || s.endsWith(".local")
                || s.endsWith(".home")) return LOCAL;
        // Nama pendek tanpa titik: dulu hanya diterima sebagai
        // MagicDNS, jadi perlakukan sebagai Jauh (perilaku lama).
        if (!s.contains(".")
                && s.matches("[a-z0-9]([a-z0-9-]*[a-z0-9])?")) return REMOTE;
        return null;
    }

    public static boolean isPrivateLan(int[] o) {
        return o[0] == 10
                || (o[0] == 172 && o[1] >= 16 && o[1] <= 31)
                || (o[0] == 192 && o[1] == 168);
    }

    /** Parse IPv4 ketat; null bila bukan IPv4 valid. */
    public static int[] parseIpv4(String s) {
        if (s == null || !s.matches("[0-9]+\\.[0-9]+\\.[0-9]+\\.[0-9]+"))
            return null;
        String[] p = s.split("\\.");
        int[] o = new int[4];
        for (int i = 0; i < 4; i++) {
            try { o[i] = Integer.parseInt(p[i]); }
            catch (NumberFormatException e) { return null; }
            if (o[i] < 0 || o[i] > 255) return null;
        }
        return o;
    }

    /** Hasil migrasi v2.5. */
    public static final class Migrated {
        public final String local;
        public final String remote;
        public final String mode;
        Migrated(String local, String remote, String mode) {
            this.local = local; this.remote = remote; this.mode = mode;
        }
        public String active() { return addressFor(mode, local, remote); }
    }

    /** Migrasi alamat tunggal lama ("address") ke dua alamat.
     *  - Alamat lama 100.x/MagicDNS -> alamat Jauh, Lokal bawaan
     *    192.168.1.1, mode tetap Jauh (perilaku lama utuh sampai
     *    deteksi otomatis/manuel memilih Lokal).
     *  - Alamat lama 192.168.x (LAN privat lain) -> alamat Lokal,
     *    mode Lokal, Jauh kosong sampai diisi.
     *  - Alamat SSH khusus lama (ssh_host) yang berbeda kelas
     *    mengisi slot kelasnya bila slot itu masih bawaan/kosong,
     *    supaya tidak ada alamat pengguna yang hilang.
     *  - Sudah migrasi (flag) / dua alamat sudah ada: nilai
     *    tersimpan dihormati, hanya Lokal kosong diisi bawaan.
     *  - Instal baru tanpa alamat: Lokal bawaan, mode Lokal. */
    public static Migrated migrate(String legacyAddress, String legacySshHost,
                                   String storedLocal, String storedRemote,
                                   String storedMode, boolean alreadyMigrated) {
        String local = trim(storedLocal);
        String remote = trim(storedRemote);
        String mode = storedMode == null || storedMode.trim().isEmpty()
                ? null : normalize(storedMode.trim());
        if (alreadyMigrated) {
            if (local.isEmpty()) local = DEFAULT_LOCAL;
            if (mode == null) mode = remote.isEmpty() ? LOCAL : REMOTE;
            return new Migrated(local, remote, mode);
        }
        String legacy = trim(legacyAddress);
        String legacyClass = classify(legacy);
        if (LOCAL.equals(legacyClass) && local.isEmpty()) local = legacy;
        if (REMOTE.equals(legacyClass) && remote.isEmpty()) remote = legacy;
        // Alamat SSH khusus lama: jangan hilang.
        String ssh = trim(legacySshHost);
        String sshClass = classify(ssh);
        if (LOCAL.equals(sshClass) && (local.isEmpty()
                || DEFAULT_LOCAL.equals(local)) && !ssh.equals(local))
            local = ssh;
        if (REMOTE.equals(sshClass) && remote.isEmpty()) remote = ssh;
        if (local.isEmpty()) local = DEFAULT_LOCAL;
        if (mode == null) {
            if (legacyClass != null) mode = legacyClass;
            else if (!remote.isEmpty()) mode = REMOTE;
            else mode = LOCAL;
        }
        return new Migrated(local, remote, mode);
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    /** Keputusan deteksi otomatis: utamakan Lokal bila terjangkau,
     *  selain itu Jauh bila terjangkau, selain itu null (mode
     *  sekarang dipertahankan, dilaporkan jujur). Alamat kosong
     *  tidak pernah dipilih walau "terjangkau". */
    public static String chooseDetected(boolean localReachable,
                                        boolean remoteReachable,
                                        String localAddress,
                                        String remoteAddress) {
        if (localReachable && localAddress != null
                && !localAddress.trim().isEmpty()) return LOCAL;
        if (remoteReachable && remoteAddress != null
                && !remoteAddress.trim().isEmpty()) return REMOTE;
        return null;
    }

    /** Pesan hasil deteksi singkat. */
    public static String detectMessage(boolean localReachable,
                                       boolean remoteReachable,
                                       String localAddress,
                                       String remoteAddress,
                                       String chosenMode) {
        if (chosenMode == null)
            return "Lokal + Jauh tidak terjangkau.";
        return "Terpilih " + label(chosenMode) + " • "
                + orDash(addressFor(chosenMode, localAddress, remoteAddress));
    }

    private static String orDash(String s) {
        return s == null || s.trim().isEmpty() ? "belum diisi" : s.trim();
    }
}
