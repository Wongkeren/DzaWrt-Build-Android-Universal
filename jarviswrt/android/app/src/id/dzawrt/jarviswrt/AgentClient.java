package id.dzawrt.jarviswrt;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;

/** Klien perintah JarvisWrt 2.5: TANPA daemon. Satu perintah = satu
 *  koneksi SSH exec ke /usr/bin/jarviswrt-cmd di STB, JSON
 *  {key,cmd[,confirm]} dikirim lewat stdin, JSON balasan dibaca dari
 *  stdout sampai EOF, lalu session ditutup. Tanpa polling.
 *  Kredensial SSH memakai yang sudah tersimpan untuk terminal.
 *  Kunci rahasia/password tidak pernah dicatat ke log. */
public final class AgentClient {
    private AgentClient() {}

    /** Pengaturan SSH efektif untuk satu perintah (dari Prefs / isian form). */
    public static final class Config {
        public String host;          // alamat aktif mode koneksi (Lokal/Jauh)
        public int port = 22;
        public String user = "root";
        public String password;
        public HostKeyStore hostKeys; // TOFU, sama simpanan dengan terminal
        public KeySaver keySaver;     // simpan kunci hasil sinkron otomatis
        public int socksPort;          // >0 = lewat SOCKS5 Tailscale tertanam

        public boolean hasSshCredentials() {
            return password != null && !password.isEmpty();
        }
    }

    /** Penyimpan kunci agen hasil sinkron otomatis (Prefs terenkripsi). */
    public interface KeySaver { void save(String key); }

    /** Simpanan fingerprint host key (TOFU) bersama terminal. */
    public interface HostKeyStore {
        String stored(String host, int port);
        void save(String host, int port, String fingerprint);
    }

    public static final class Outcome {
        public Protocol.Result resp;   // non-null bila respons protokol terbaca
        public String errorKind;       // null | auth | remote_off | unknown_cmd |
                                       // need_confirm | server | timeout |
                                       // unreachable | bad_response |
                                       // no_ssh_credentials | ssh_auth |
                                       // hostkey_changed
        public String friendly;        // pesan jujur Bahasa Indonesia
        public boolean keySynced;      // kunci baru diambil otomatis dari STB
        public boolean ok() { return resp != null && resp.ok; }
    }

    /** Login SSH ditolak STB (password salah). */
    public static final class SshAuthException extends Exception {
        public SshAuthException(String msg) { super(msg); }
    }

    /** Fingerprint host key berubah dari yang tersimpan: tolak jujur. */
    public static final class HostKeyChangedException extends Exception {
        public final String stored;
        public final String presented;
        public HostKeyChangedException(String stored, String presented) {
            super("host key berubah");
            this.stored = stored;
            this.presented = presented;
        }
    }

    // Fast respon: lewat Tailscale koneksi sehat jauh di bawah ini;
    // batas hanya menentukan berapa lama spinner jujur menunggu STB
    // yang benar-benar tidak menjawab sebelum gagal dengan pesan.
    public static int connectTimeoutMs() { return 15000; }

    public static int readTimeoutMs(String cmd) {
        // Restart Nikki / menyalakan Web UI / ganti mode bisa agak
        // lama di sisi STB (layanan direstart + dicek mendengarkan).
        // Chunk file native 48KB lewat Tailscale juga diberi waktu
        // wajar per chunk; daftar/hapus/folder lebih ringan.
        // Perintah lain dijawab agen lokal seketika.
        if (Protocol.CMD_RESTART_NIKKI.equals(cmd)
                || Protocol.CMD_WEBUI_ON.equals(cmd)
                || Protocol.CMD_MODE_WEBUI.equals(cmd)
                || Protocol.CMD_MODE_TERMFILE.equals(cmd)
                || Protocol.CMD_FILE_DOWNLOAD.equals(cmd)
                || Protocol.CMD_FILE_UPLOAD.equals(cmd)
                || Services.isServiceCmd(cmd)) return 30000;
        if (Protocol.CMD_FILE_LIST.equals(cmd)
                || Protocol.CMD_FILE_MKDIR.equals(cmd)
                || Protocol.CMD_FILE_DELETE.equals(cmd)) return 15000;
        return 20000;
    }

    /** Transport SSH exec; bawaan JSch sungguhan (SshExecTransport).
     *  Bisa diganti hanya untuk uji sandbox (Java TCP diblokir guard),
     *  aplikasi selalu memakai transport bawaan. */
    public interface Transport {
        Response exchange(Config cfg, String execCommand, byte[] stdinJson,
                          int connectMs, int readMs) throws Exception;
    }
    public static final class Response {
        public final int exitStatus;
        public final String stdout;
        public final String stderr;
        public String hostKeyNote; // kunci diganti otomatis (flash ulang)
        public Response(int exitStatus, String stdout, String stderr) {
            this.exitStatus = exitStatus;
            this.stdout = stdout == null ? "" : stdout;
            this.stderr = stderr == null ? "" : stderr;
        }
    }
    public static volatile Transport transport = new SshExecTransport();

    /** Hook pra-koneksi (Tailscale tertanam): dipasang TsEmbedded
     *  saat aplikasi mulai; sandbox tanpa Android membiarkannya null. */
    public interface PreConnect { void ensure(int socksPort) throws Exception; }
    public static volatile PreConnect preConnect;

    public static Outcome send(Config cfg, String key, String cmd, String confirmToken) {
        return send(cfg, key, cmd, confirmToken, null, null, null);
    }

    /** Perintah file native v2.4 (path/offset/data). Satu chunk =
     *  satu koneksi SSH exec, sama seperti perintah lain. */
    public static Outcome send(Config cfg, String key, String cmd, String confirmToken,
                               String path, Long offset, String data) {
        return send(cfg, key, cmd, confirmToken, path, offset, data,
                connectTimeoutMs(), readTimeoutMs(cmd));
    }

    /** Timeout bisa diatur hanya untuk uji sandbox; aplikasi memakai send() di atas. */
    public static Outcome send(Config cfg, String key, String cmd, String confirmToken,
                               int connectMs, int readMs) {
        return send(cfg, key, cmd, confirmToken, null, null, null,
                connectMs, readMs);
    }

    public static Outcome send(Config cfg, String key, String cmd, String confirmToken,
                               String path, Long offset, String data,
                               int connectMs, int readMs) {
        Outcome o = sendOnce(cfg, key, cmd, confirmToken, path, offset, data,
                connectMs, readMs);
        // Jalur Tailscale relay (DERP) dari luar kota: koneksi
        // pertama bisa timeout saat jalur dibangun, padahal LuCI
        // di browser bisa. Coba sekali lagi sebelum menyerah.
        if ("timeout".equals(o.errorKind))
            o = sendOnce(cfg, key, cmd, confirmToken, path, offset, data,
                    connectMs, readMs);
        if (!"auth".equals(o.errorKind)) return o;
        // Kunci salah hampir selalu berarti STB habis flash ulang dan
        // membuat kunci acak baru. Password SSH root yang benar sudah
        // membuktikan pemilik, jadi ambil kunci baru otomatis, simpan,
        // lalu ulangi perintah yang sama sekali. Tanpa salin manual.
        String fetched = fetchAgentKey(cfg, connectMs);
        if (fetched == null || fetched.equals(key)) {
            o.friendly = ConnectionMode.LOCAL.equals(
                    ConnectionMode.classify(cfg.host))
                    ? "Lokal terdeteksi. Login agen Lokal belum beres; "
                            + "cek password SSH root lalu Refresh."
                    : "Jauh/Tailscale: kunci agen berubah. Sinkron otomatis "
                            + "gagal; cek password SSH root lalu Refresh.";
            return o;
        }
        if (cfg.keySaver != null) {
            try { cfg.keySaver.save(fetched); } catch (RuntimeException ignored) {}
        }
        Outcome retry = sendOnce(cfg, fetched, cmd, confirmToken, path, offset,
                data, connectMs, readMs);
        retry.keySynced = true;
        if (retry.ok()) {
            String msg = retry.resp.message;
            retry.resp.message = KeySyncLogic.SYNCED_NOTE
                    + (msg == null || msg.isEmpty() ? "" : " " + msg);
        } else if (retry.friendly != null) {
            retry.friendly = KeySyncLogic.SYNCED_NOTE + " " + retry.friendly;
        }
        return retry;
    }

    /** Baca kunci agen langsung dari STB lewat SSH root tersimpan. */
    static String fetchAgentKey(Config cfg, int connectMs) {
        try {
            Response r = transport.exchange(cfg, KeySyncLogic.FETCH_COMMAND,
                    new byte[0], connectMs, 10000);
            if (r.exitStatus != 0) return null;
            return KeySyncLogic.parseFetchedKey(r.stdout);
        } catch (Exception e) {
            return null;
        }
    }

    private static Outcome sendOnce(Config cfg, String key, String cmd,
                               String confirmToken,
                               String path, Long offset, String data,
                               int connectMs, int readMs) {
        Outcome o = new Outcome();
        if (cfg == null || cfg.host == null || cfg.host.trim().isEmpty()) {
            o.errorKind = "unreachable";
            o.friendly = "Alamat STB kosong. Isi di Pengaturan.";
            return o;
        }
        if (!cfg.hasSshCredentials()) {
            o.errorKind = "no_ssh_credentials";
            o.friendly = "Password SSH kosong. Isi di Pengaturan.";
            return o;
        }
        try {
            byte[] body = Protocol.buildRequestJson(key, cmd, confirmToken,
                    path, offset, data).getBytes(StandardCharsets.UTF_8);
            Response r = transport.exchange(cfg, Protocol.EXEC_COMMAND, body,
                    connectMs, readMs);
            try {
                o.resp = Protocol.parseResponse(extractJson(r.stdout));
            } catch (RuntimeException parseFail) {
                o.errorKind = "bad_response";
                o.friendly = badResponseMessage(r);
                return o;
            }
            if (r.hostKeyNote != null && o.resp.message != null)
                o.resp.message = r.hostKeyNote + " " + o.resp.message;
            else if (r.hostKeyNote != null)
                o.resp.message = r.hostKeyNote;
            if (o.resp.ok) return o;
            o.errorKind = o.resp.error == null ? "server" : o.resp.error;
            o.friendly = friendlyFor(o.errorKind, o.resp.message);
            return o;
        } catch (HostKeyChangedException e) {
            o.errorKind = "hostkey_changed";
            o.friendly = "Kunci STB berubah. Coba lagi.";
            return o;
        } catch (SshAuthException e) {
            o.errorKind = "ssh_auth";
            o.friendly = "Login SSH ditolak. Cek password root.";
            return o;
        } catch (SocketTimeoutException e) {
            o.errorKind = "timeout";
            o.friendly = "STB timeout lewat " + routeName(cfg.host)
                    + ". " + routeHint(cfg.host);
            return o;
        } catch (UnknownHostException e) {
            o.errorKind = "unreachable";
            o.friendly = "Alamat STB tidak ditemukan. " + routeHint(cfg.host);
            return o;
        } catch (ConnectException e) {
            o.errorKind = "unreachable";
            o.friendly = "STB tidak terjangkau lewat " + routeName(cfg.host)
                    + ". " + routeHint(cfg.host);
            return o;
        } catch (Exception e) {
            o.errorKind = "unreachable";
            o.friendly = "Gagal hubungi STB lewat " + routeName(cfg.host)
                    + ". " + routeHint(cfg.host);
            return o;
        }
    }

    /** Saklar Remote ON/OFF dari HP (v2.6): perintah CLI lokal
     *  "jarviswrt on|off" lewat SSH exec langsung, TANPA melewati
     *  jarviswrt-cmd. Jadi Remote bisa dinyalakan dari keadaan
     *  OFF (full control dari HP, sama seperti PC), selama login
     *  SSH root benar. Saklar tetap manual + bawaan OFF di STB;
     *  ini hanya menekan saklarnya dari jauh atas perintah pengguna. */
    public static Outcome sendSwitch(Config cfg, boolean on) {
        Outcome o = new Outcome();
        if (cfg == null || cfg.host == null || cfg.host.trim().isEmpty()) {
            o.errorKind = "unreachable";
            o.friendly = "Alamat STB kosong. Isi di Pengaturan.";
            return o;
        }
        if (!cfg.hasSshCredentials()) {
            o.errorKind = "no_ssh_credentials";
            o.friendly = "Password SSH kosong. Isi di Pengaturan.";
            return o;
        }
        try {
            Response r = transport.exchange(cfg,
                    on ? "jarviswrt on" : "jarviswrt off",
                    new byte[0], connectTimeoutMs(), 15000);
            String out = (r.stdout + " " + r.stderr).trim();
            boolean okState = on
                    ? out.contains("ON") : out.contains("OFF");
            if (r.exitStatus == 0 && okState) {
                o.resp = new Protocol.Result();
                o.resp.ok = true;
                o.resp.message = (r.hostKeyNote == null ? ""
                        : r.hostKeyNote + " ") + (on
                        ? "Remote ON."
                        : "Remote OFF.");
                return o;
            }
            o.errorKind = "server";
            o.friendly = "STB menjawab tapi saklar belum berubah: "
                    + (out.isEmpty() ? "tidak ada balasan" : out);
            return o;
        } catch (HostKeyChangedException e) {
            o.errorKind = "hostkey_changed";
            o.friendly = "Kunci STB berubah. Coba lagi.";
            return o;
        } catch (SshAuthException e) {
            o.errorKind = "ssh_auth";
            o.friendly = "Login SSH ditolak. Cek password root.";
            return o;
        } catch (Exception e) {
            o.errorKind = "unreachable";
            o.friendly = "Gagal hubungi STB lewat " + routeName(cfg.host)
                    + ". " + routeHint(cfg.host);
            return o;
        }
    }

    /** Cek baca-saja suara lewat perintah SSH tetap whitelist:
     *  storage, tes internet, IP publik tunnel. Tidak ada shell
     *  bebas/masukan pengguna; jawaban diformat VoiceCommands. */
    public static Outcome sendVoiceInfo(Config cfg, String cmd) {
        Outcome o = new Outcome();
        String shell = VoiceCommands.directInfoCommand(cmd);
        if (shell == null) {
            o.errorKind = "unknown_cmd";
            o.friendly = "Perintah cek tidak dikenal.";
            return o;
        }
        if (cfg == null || cfg.host == null || cfg.host.trim().isEmpty()) {
            o.errorKind = "unreachable";
            o.friendly = "Alamat STB kosong. Isi di Pengaturan.";
            return o;
        }
        if (!cfg.hasSshCredentials()) {
            o.errorKind = "no_ssh_credentials";
            o.friendly = "Password SSH kosong. Isi di Pengaturan.";
            return o;
        }
        try {
            Response r = transport.exchange(cfg, shell, new byte[0],
                    connectTimeoutMs(), 25000);
            String answer = VoiceCommands.directInfoAnswer(cmd, r.stdout);
            boolean failed = answer.startsWith("Storage STB belum")
                    || answer.startsWith("IP publik tunnel belum")
                    || answer.startsWith("Tes internet dari STB gagal");
            if (failed) {
                o.errorKind = "server";
                o.friendly = answer;
                return o;
            }
            o.resp = new Protocol.Result();
            o.resp.ok = true;
            o.resp.cmd = cmd;
            o.resp.message = (r.hostKeyNote == null ? ""
                    : r.hostKeyNote + " ") + answer;
            return o;
        } catch (HostKeyChangedException e) {
            o.errorKind = "hostkey_changed";
            o.friendly = "Kunci STB berubah. Coba lagi.";
            return o;
        } catch (SshAuthException e) {
            o.errorKind = "ssh_auth";
            o.friendly = "Login SSH ditolak. Cek password root.";
            return o;
        } catch (Exception e) {
            o.errorKind = "unreachable";
            o.friendly = "Gagal hubungi STB lewat " + routeName(cfg.host)
                    + ". " + routeHint(cfg.host);
            return o;
        }
    }

    /** Aksi layanan suara terverifikasi lewat SSH tetap whitelist,
     *  sama pola PC v4.0 agar agen lama tidak memberi Berhasil
     *  palsu saat flag UCI layanan masih 0. Hanya dipanggil
     *  sesudah dialog konfirmasi suara. */
    public static Outcome sendVoiceService(Config cfg, String cmd) {
        Outcome o = new Outcome();
        String shell = VoiceCommands.serviceShellCommand(cmd);
        if (shell == null) {
            o.errorKind = "unknown_cmd";
            o.friendly = "Perintah layanan tidak dikenal.";
            return o;
        }
        if (cfg == null || cfg.host == null || cfg.host.trim().isEmpty()) {
            o.errorKind = "unreachable";
            o.friendly = "Alamat STB kosong. Isi di Pengaturan.";
            return o;
        }
        if (!cfg.hasSshCredentials()) {
            o.errorKind = "no_ssh_credentials";
            o.friendly = "Password SSH kosong. Isi di Pengaturan.";
            return o;
        }
        try {
            Response r = transport.exchange(cfg, shell, new byte[0],
                    connectTimeoutMs(), 30000);
            try {
                o.resp = Protocol.parseResponse(extractJson(r.stdout));
            } catch (RuntimeException parseFail) {
                o.errorKind = "bad_response";
                o.friendly = "Respons layanan STB tidak dikenal.";
                return o;
            }
            if (r.hostKeyNote != null)
                o.resp.message = r.hostKeyNote + " "
                        + (o.resp.message == null ? "" : o.resp.message);
            if (o.resp.ok) return o;
            java.util.Map<String, Object> root =
                    MiniJson.parseObject(extractJson(r.stdout));
            o.errorKind = Boolean.FALSE.equals(
                    Protocol.bool(root, "installed"))
                    ? "not_installed" : "server";
            o.friendly = o.resp.message == null || o.resp.message.trim().isEmpty()
                    ? "Layanan belum berubah di STB."
                    : o.resp.message.trim();
            return o;
        } catch (HostKeyChangedException e) {
            o.errorKind = "hostkey_changed";
            o.friendly = "Kunci STB berubah. Coba lagi.";
            return o;
        } catch (SshAuthException e) {
            o.errorKind = "ssh_auth";
            o.friendly = "Login SSH ditolak. Cek password root.";
            return o;
        } catch (Exception e) {
            o.errorKind = "unreachable";
            o.friendly = "Gagal hubungi STB lewat " + routeName(cfg.host)
                    + ". " + routeHint(cfg.host);
            return o;
        }
    }

    /** Nama jalur dari alamat host (murni, untuk pesan jujur). */
    public static String routeName(String host) {
        String cls = ConnectionMode.classify(host);
        if (ConnectionMode.LOCAL.equals(cls))
            return "🏠 Lokal (" + host + ")";
        if (ConnectionMode.REMOTE.equals(cls))
            return "🌍 Jauh/Tailscale (" + host + ")";
        return "(" + host + ")";
    }

    public static String routeHint(String host) {
        return ConnectionMode.LOCAL.equals(ConnectionMode.classify(host))
                ? "Cek WiFi/LAN + alamat Lokal."
                : "Cek Tailscale tertanam/STB di Pengaturan.";
    }

    private static String badResponseMessage(Response r) {
        String err = r.stderr == null ? "" : r.stderr;
        if (r.exitStatus == 127 || err.contains("not found")
                || err.contains("No such file"))
            return "Agen JarvisWrt belum terpasang di STB.";
        return "Respons STB tidak dikenal. Cek agen JarvisWrt.";
    }

    /** stdout seharusnya satu JSON; tahan bila ada baris lain di sekitarnya. */
    static String extractJson(String stdout) {
        if (stdout == null) return "";
        String s = stdout.trim();
        int first = s.indexOf('{');
        int last = s.lastIndexOf('}');
        if (first >= 0 && last > first) return s.substring(first, last + 1);
        return s;
    }

    public static String friendlyFor(String errorKind, String serverMessage) {
        if ("remote_off".equals(errorKind))
            return "Remote OFF. Nyalakan dari kartu Saklar Remote.";
        if ("auth".equals(errorKind))
            return "Kunci agen berubah. Menyinkron otomatis dari STB...";
        if ("unknown_cmd".equals(errorKind))
            return "Perintah tidak dikenal agen. Perbarui agen.";
        if ("not_installed".equals(errorKind))
            return "Layanan tidak terpasang.";
        if ("need_confirm".equals(errorKind))
            return "Perintah ini butuh konfirmasi.";
        if ("mode_termfile".equals(errorKind))
            return "Mode Terminal + File aktif. LuCI mati dari HP.";
        if ("mode_webui".equals(errorKind))
            return "Mode Web UI aktif. File memakai TinyFM.";
        if (serverMessage != null && !serverMessage.trim().isEmpty())
            return serverMessage.trim();
        return "Perintah ditolak agen (" + errorKind + ").";
    }
}
