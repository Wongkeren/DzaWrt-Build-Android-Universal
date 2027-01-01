package id.dzawrt.jarviswrt;

import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.HostKey;
import com.jcraft.jsch.HostKeyRepository;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.ProxySOCKS5;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.UIKeyboardInteractive;
import com.jcraft.jsch.UserInfo;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Transport SSH exec sungguhan (JSch): satu session per perintah,
 *  channel exec /usr/bin/jarviswrt-cmd, JSON lewat stdin, stdout
 *  dibaca sampai EOF dengan batas waktu, session selalu ditutup.
 *  Host key sama seperti terminal: fingerprint tersimpan per alamat,
 *  berubah (flash ulang) diganti otomatis + catatan, pertama kali
 *  disimpan. */
public final class SshExecTransport implements AgentClient.Transport {

    @Override
    public AgentClient.Response exchange(AgentClient.Config cfg, String execCommand,
                                         byte[] stdinJson, int connectMs, int readMs)
            throws Exception {
        String host = cfg.host.trim();
        int port = cfg.port > 0 ? cfg.port : 22;
        String user = cfg.user == null || cfg.user.trim().isEmpty()
                ? "root" : cfg.user.trim();
        if (AgentClient.preConnect != null)
            AgentClient.preConnect.ensure(cfg.socksPort);
        TofuRepository tofu = new TofuRepository(cfg.hostKeys, host, port);
        Session session = null;
        ChannelExec channel = null;
        try {
            JSch jsch = new JSch();
            session = jsch.getSession(user, host, port);
            if (cfg.password != null && !cfg.password.isEmpty())
                session.setPassword(cfg.password);
            session.setConfig("StrictHostKeyChecking", "yes");
            // Urutan auth sesuai kredensial yang ada: jangan coba
            // metode yang pasti tidak punya bahan.
            session.setConfig("PreferredAuthentications",
                    "password,keyboard-interactive");
            if (cfg.socksPort > 0)
                session.setProxy(new ProxySOCKS5("127.0.0.1", cfg.socksPort));
            session.setHostKeyRepository(tofu);
            session.setUserInfo(new StoredUserInfo(cfg.password));
            session.connect(connectMs);

            channel = (ChannelExec) session.openChannel("exec");
            channel.setCommand(execCommand);
            // JSON masuk lewat stdin; EOF saat stream habis memberi tahu
            // jarviswrt-cmd bahwa request selesai.
            channel.setInputStream(new ByteArrayInputStream(stdinJson));
            ByteArrayOutputStream stderr = new ByteArrayOutputStream();
            channel.setErrStream(stderr);
            InputStream in = channel.getInputStream();
            // Session sudah tersambung: buka channel exec hanya satu
            // roundtrip, tidak perlu menunggu selama connect awal.
            channel.connect(Math.min(connectMs, 5000));

            String stdout = readUntilEof(in, channel, readMs);
            int exit = channel.getExitStatus();
            AgentClient.Response resp = new AgentClient.Response(exit, stdout,
                    new String(stderr.toByteArray(), StandardCharsets.UTF_8));
            resp.hostKeyNote = tofu.autoNote;
            return resp;
        } catch (Exception e) {
            throw mapException(e, tofu);
        } finally {
            try { if (channel != null) channel.disconnect(); }
            catch (RuntimeException ignored) {}
            try { if (session != null) session.disconnect(); }
            catch (RuntimeException ignored) {}
        }
    }

    /** Baca stdout sampai EOF/channel tertutup, dibatasi readMs total. */
    private static String readUntilEof(InputStream in, ChannelExec channel, int readMs)
            throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        long deadline = System.currentTimeMillis() + Math.max(1, readMs);
        while (true) {
            int avail = in.available();
            if (avail > 0) {
                int n = in.read(buf, 0, Math.min(buf.length, avail));
                if (n < 0) break;
                out.write(buf, 0, n);
                if (out.size() > 262144) break; // respons wajar jauh di bawah ini
                continue;
            }
            if (channel.isClosed() || channel.isEOF()) {
                // Sisa data terakhir mungkin baru tiba; ambil sekali lagi.
                int n = in.available() > 0 ? in.read(buf) : -1;
                if (n > 0) { out.write(buf, 0, n); continue; }
                break;
            }
            if (System.currentTimeMillis() >= deadline)
                throw new SocketTimeoutException("read timed out");
            Thread.sleep(5); // poll rapat: EOF terasa seketika, CPU sepele
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    /** Petakan kegagalan JSch ke jenis yang dipahami AgentClient. */
    private static Exception mapException(Exception e, TofuRepository tofu) {
        if (tofu.changedStored != null)
            return new AgentClient.HostKeyChangedException(
                    tofu.changedStored, tofu.changedPresented);
        if (e instanceof SocketTimeoutException
                || e instanceof ConnectException
                || e instanceof UnknownHostException)
            return e;
        for (Throwable c = e.getCause(); c != null; c = c.getCause()) {
            if (c instanceof SocketTimeoutException
                    || c instanceof ConnectException
                    || c instanceof UnknownHostException)
                return (Exception) c;
        }
        String m = e.getMessage() == null ? "" : e.getMessage();
        String low = m.toLowerCase(Locale.ROOT);
        if (low.contains("auth fail") || low.contains("authentication"))
            return new AgentClient.SshAuthException(m);
        if (low.contains("timeout") || low.contains("timed out"))
            return new SocketTimeoutException(m);
        if (low.contains("unknownhost") || low.contains("unknown host"))
            return new UnknownHostException(m);
        if (low.contains("connection refused") || low.contains("refused")
                || low.contains("connectexception"))
            return new ConnectException(m);
        if (e instanceof JSchException && low.contains("hostkey"))
            return new AgentClient.HostKeyChangedException(
                    tofu.changedStored, tofu.changedPresented);
        return e;
    }

    /** Kunci host per alamat (host+port, Lokal/Jauh terpisah):
     *  cocok = lanjut, pertama kali = simpan lalu lanjut, BERUBAH
     *  (STB flash ulang, kunci acak baru) = diganti OTOMATIS atas
     *  permintaan pengguna, kunci baru tersimpan untuk alamat ini saja,
     *  catatan jujur dibawa ke UI. Tanpa dialog, tanpa error. */
    private static final class TofuRepository implements HostKeyRepository {
        private final AgentClient.HostKeyStore store;
        private final String host;
        private final int port;
        String changedStored;
        String changedPresented;
        String autoNote;

        TofuRepository(AgentClient.HostKeyStore store, String host, int port) {
            this.store = store;
            this.host = host;
            this.port = port;
        }

        @Override
        public int check(String h, byte[] key) {
            String presented = HostKeyCheck.fingerprintSha256(key);
            String stored = store == null ? null : store.stored(host, port);
            HostKeyCheck.Decision decision = HostKeyCheck.decide(stored, presented);
            if (decision == HostKeyCheck.Decision.MATCH) return OK;
            if (decision == HostKeyCheck.Decision.CHANGED) {
                if (store != null) store.save(host, port, presented);
                autoNote = "Kunci STB diganti otomatis.";
                return OK;
            }
            if (store != null) store.save(host, port, presented);
            return OK;
        }

        @Override public void add(HostKey hostkey, UserInfo ui) {}
        @Override public void remove(String host, String type) {}
        @Override public void remove(String host, String type, byte[] key) {}
        @Override public HostKey[] getHostKey() { return new HostKey[0]; }
        @Override public HostKey[] getHostKey(String host, String type) {
            return new HostKey[0];
        }
        @Override public String getKnownHostsRepositoryID() { return "jarviswrt-tofu"; }
    }

    private static final class StoredUserInfo implements UserInfo, UIKeyboardInteractive {
        private final String password;

        StoredUserInfo(String password) { this.password = password; }

        @Override public String getPassphrase() { return null; }
        @Override public String getPassword() { return password; }
        @Override public boolean promptPassword(String message) {
            return password != null && !password.isEmpty();
        }
        @Override public boolean promptPassphrase(String message) {
            return false;
        }
        @Override public boolean promptYesNo(String message) { return false; }
        @Override public void showMessage(String message) {}
        @Override
        public String[] promptKeyboardInteractive(String destination, String name,
                                                  String instruction, String[] prompt,
                                                  boolean[] echo) {
            String[] answers = new String[prompt.length];
            for (int i = 0; i < prompt.length; i++)
                answers[i] = password == null ? "" : password;
            return answers;
        }
    }
}
