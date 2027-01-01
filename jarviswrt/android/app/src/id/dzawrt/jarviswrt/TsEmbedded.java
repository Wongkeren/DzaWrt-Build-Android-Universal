package id.dzawrt.jarviswrt;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Tailscale tertanam v4.3: daemon tailscaled resmi (userspace
 *  networking, setara tsnet) dibundel sebagai libtailscale.so
 *  (PIE arm64, daemon+CLI satu binary) dan dijalankan sebagai
 *  proses anak aplikasi. Tunnel HANYA untuk JarvisWrt lewat
 *  proxy SOCKS5 lokal 127.0.0.1:11055 — tanpa izin VPN Android,
 *  tanpa aplikasi Tailscale, dan tidak mengambil slot VPN
 *  (aplikasi Tailscale asli tetap bisa jalan bersamaan).
 *  Login: auth key tersimpan bila ada, selain itu URL login
 *  dibuka di browser sekali; identitas node tersimpan di
 *  files/tsnet sehingga berikutnya konek otomatis. */
public final class TsEmbedded {
    private TsEmbedded() {}

    private static Process daemon;
    private static Process upProcess;
    private static volatile String streamedLoginUrl = "";
    private static Context appContext;
    private static Prefs appPrefs;

    /** Callback login streaming v4.2: dipanggil begitu URL login
     *  muncul dari keluaran CLI/status, TANPA menunggu proses
     *  konek selesai — browser langsung terbuka seperti login
     *  OpenWrt. Dipanggil dari thread latar. */
    public interface LoginListener {
        void onLoginUrl(String url);
        void onProgress(String message);
    }

    private static void progress(LoginListener l, String msg) {
        if (l != null) try { l.onProgress(msg); } catch (RuntimeException ignored) {}
    }

    private static final java.util.concurrent.atomic.AtomicBoolean
            loginFired = new java.util.concurrent.atomic.AtomicBoolean();
    /** v4.4: URL login terakhir yang dibuka; URL sama tidak
     *  dibuka lagi antar-ensure/restart (loop login). */
    private static volatile String lastOpenedLoginUrl = "";
    private static void fireLogin(LoginListener l, String url) {
        if (l == null || !TsLogic.shouldOpenLogin(url, lastOpenedLoginUrl))
            return;
        if (loginFired.compareAndSet(false, true)) {
            lastOpenedLoginUrl = url;
            try { l.onLoginUrl(url); } catch (RuntimeException ignored) {}
        }
    }

    /** Daftarkan konteks aplikasi (Main/Settings onCreate) agar
     *  transport SSH bisa menyalakan daemon otomatis. */
    public static void init(Context ctx, Prefs prefs) {
        appContext = ctx.getApplicationContext();
        appPrefs = prefs;
        AgentClient.preConnect = TsEmbedded::ensureIfNeeded;
        // v4.2: daemon langsung aktif saat aplikasi dibuka bila
        // Tailscale tertanam dipilih — tidak menunggu tombol.
        if (prefs.tsEmbedded()) autoStart();
    }

    private static volatile boolean warming;
    /** Panaskan daemon di latar: nyalakan sekarang, dan bila
     *  identitas sudah tersimpan (Stopped) langsung up agar
     *  Running sebelum user menekan apa pun. Bila NeedsLogin,
     *  berhenti di situ — URL login dibuka saat tombol ditekan. */
    public static void autoStart() {
        if (appContext == null || appPrefs == null || warming) return;
        if (!bundled(appContext)) return;
        warming = true;
        Thread t = new Thread(() -> {
            try {
                synchronized (LOCK) { startDaemon(appContext); }
                long until = System.currentTimeMillis() + 15000;
                TsLogic.Status st = null;
                int restarts = 0;
                while (System.currentTimeMillis() < until) {
                    if (daemon != null && !daemon.isAlive()) {
                        if (!TsLogic.shouldRestart(++restarts,
                                System.currentTimeMillis(), until))
                            return;
                        daemon = null;
                        synchronized (LOCK) { startDaemon(appContext); }
                        continue;
                    }
                    st = status(appContext);
                    if (st != null && !st.backendState.isEmpty()) break;
                    Thread.sleep(300);
                }
                if (st != null && !st.running() && !st.needsLogin())
                    synchronized (LOCK) {
                        runUpStreaming(appContext, appPrefs, null);
                    }
            } catch (Exception ignored) {
            } finally { warming = false; }
        });
        t.setDaemon(true);
        t.start();
    }

    /** Dipanggil transport SSH sebelum konek mode Jauh tertanam. */
    public static void ensureIfNeeded(int socksPort) throws Exception {
        if (socksPort <= 0 || appContext == null || appPrefs == null) return;
        Result r = ensure(appContext, appPrefs, 45000);
        if (!r.ok) throw new java.net.ConnectException(r.message);
    }
    private static final Object LOCK = new Object();

    private static final class DaemonDied extends IOException {
        DaemonDied(String log) { super(log); }
    }

    public static final class Result {
        public boolean ok;
        public TsLogic.Status status = new TsLogic.Status();
        public String message = "";
        public String loginUrl = "";
    }

    private static File binary(Context ctx) {
        return new File(ctx.getApplicationInfo().nativeLibraryDir,
                "libtailscale.so");
    }

    public static boolean bundled(Context ctx) {
        File b = binary(ctx);
        return b.isFile() && b.length() > 1_000_000;
    }

    private static File stateDir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "tsnet");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static File socketFile(Context ctx) {
        return new File(stateDir(ctx), "tailscaled.sock");
    }

    /** Pastikan daemon jalan + login + status Running.
     *  Panggil dari thread latar. timeoutMs batas total. */
    public static Result ensure(Context ctx, Prefs prefs, long timeoutMs) {
        return ensure(ctx, prefs, timeoutMs, null);
    }

    /** v4.2: login streaming — URL login diteruskan ke listener
     *  begitu muncul; gagal-cepat bila daemon mati (pesan +
     *  ekor log), tidak macet di "Menyalakan…". */
    public static Result ensure(Context ctx, Prefs prefs, long timeoutMs,
                                LoginListener listener) {
        synchronized (LOCK) {
            Result r = new Result();
            loginFired.set(false);
            streamedLoginUrl = "";
            if (!bundled(ctx)) {
                r.message = "Binary Tailscale tertanam tidak ada di "
                        + "APK ini (arsitektur HP belum didukung). "
                        + "Pakai aplikasi Tailscale seperti biasa.";
                return r;
            }
            long deadline = System.currentTimeMillis() + timeoutMs;
            int attempt = 0;
            while (true) try {
                progress(listener, "Menyalakan Tailscale tertanam…");
                startDaemon(ctx);
                // Tunggu socket CLI menjawab, gagal-cepat bila
                // daemon mati atau 15 detik tidak menjawab.
                TsLogic.Status st = null;
                long socketUntil = Math.min(deadline,
                        System.currentTimeMillis() + 15000);
                while (System.currentTimeMillis() < socketUntil) {
                    if (daemon != null && !daemon.isAlive())
                        throw new DaemonDied(logTail(ctx));
                    st = status(ctx);
                    if (st != null && !st.backendState.isEmpty()) break;
                    Thread.sleep(300);
                }
                if (st == null || st.backendState.isEmpty())
                    throw new IOException("daemon tidak menjawab "
                            + "dalam 15 detik. " + logTail(ctx));
                if (!st.running()) {
                    progress(listener, st.needsLogin()
                            ? "Membuka halaman login Tailscale…"
                            : "Menghubungkan Tailscale tertanam…");
                    runUpStreaming(ctx, prefs, listener);
                    while (System.currentTimeMillis() < deadline) {
                        if (daemon != null && !daemon.isAlive())
                            throw new DaemonDied(logTail(ctx));
                        st = status(ctx);
                        if (st != null && st.running()) break;
                        String url = !streamedLoginUrl.isEmpty()
                                ? streamedLoginUrl
                                : (st == null ? "" : st.authUrl);
                        if (!url.isEmpty()) {
                            r.loginUrl = url;
                            fireLogin(listener, url);
                        }
                        Thread.sleep(500);
                    }
                }
                r.status = st == null ? new TsLogic.Status() : st;
                r.ok = r.status.running();
                if (r.ok) { // login selesai: URL lama tidak dibuka lagi
                    streamedLoginUrl = "";
                    lastOpenedLoginUrl = "";
                }
                if (r.loginUrl.isEmpty())
                    r.loginUrl = !streamedLoginUrl.isEmpty()
                            ? streamedLoginUrl : r.status.authUrl;
                r.message = TsLogic.friendly(r.status);
                return r;
            } catch (DaemonDied e) {
                // v4.3: crash sesudah login tidak mematikan
                // koneksi; restart maks 3x, identitas tersimpan.
                attempt++;
                daemon = null;
                upProcess = null;
                if (!TsLogic.shouldRestart(attempt,
                        System.currentTimeMillis(), deadline)) {
                    r.message = "Tailscale tertanam gagal: daemon "
                            + "berhenti " + attempt
                            + "x. " + e.getMessage();
                    return r;
                }
                progress(listener, "Daemon berhenti, restart "
                        + "otomatis ke-" + attempt + "…");
                try { Thread.sleep(1000L * attempt); }
                catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
            } catch (Exception e) {
                r.message = "Tailscale tertanam gagal: "
                        + (e.getMessage() == null
                                ? e.getClass().getSimpleName()
                                : e.getMessage());
                return r;
            }
        }
    }

    /** Log daemon dari baris panic: utuh (tanpa rahasia:
     *  log daemon tidak memuat auth key/kunci agen). */
    private static String logTail(Context ctx) {
        try {
            File log = new File(stateDir(ctx), "tailscaled.log");
            if (!log.isFile() || log.length() == 0) return "";
            long skip = Math.max(0, log.length() - 65536);
            byte[] buf = new byte[(int) (log.length() - skip)];
            try (FileInputStream in = new FileInputStream(log)) {
                long skipped = in.skip(skip);
                int n = in.read(buf);
                if (n <= 0) return "";
                String tail = TsLogic.panicLog(new String(buf, 0, n,
                        StandardCharsets.UTF_8));
                return tail.isEmpty() ? "" : "Log: " + tail;
            }
        } catch (IOException e) {
            return "";
        }
    }

    /** v4.3: log khusus Tailscale kecil untuk kartu Pengaturan. */
    public static String smallLog(Context ctx) {
        try {
            File log = new File(stateDir(ctx), "tailscaled.log");
            if (!log.isFile() || log.length() == 0)
                return TsLogic.smallLog("");
            long skip = Math.max(0, log.length() - 65536);
            byte[] buf = new byte[(int) (log.length() - skip)];
            try (FileInputStream in = new FileInputStream(log)) {
                in.skip(skip);
                int n = in.read(buf);
                return TsLogic.smallLog(n <= 0 ? ""
                        : new String(buf, 0, n, StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            return TsLogic.smallLog("");
        }
    }

    private static void startDaemon(Context ctx) throws IOException {
        if (daemon != null && daemon.isAlive()) return;
        File dir = stateDir(ctx);
        List<String> cmd = new ArrayList<>();
        cmd.add(binary(ctx).getAbsolutePath());
        cmd.add("--tun=userspace-networking");
        cmd.add("--statedir=" + dir.getAbsolutePath());
        cmd.add("--socket=" + socketFile(ctx).getAbsolutePath());
        cmd.add("--socks5-server=127.0.0.1:" + TsLogic.SOCKS_PORT);
        // v4.3: outbound HTTP proxy duplikat di port sama
        // dihapus; aplikasi hanya memakai SOCKS5.
        cmd.add("--port=0");
        cmd.add("--no-logs-no-support");
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.environment().put("HOME", dir.getAbsolutePath());
        pb.environment().put("TMPDIR", ctx.getCacheDir().getAbsolutePath());
        pb.redirectErrorStream(true);
        File log = new File(dir, "tailscaled.log");
        pb.redirectOutput(ProcessBuilder.Redirect.appendTo(log));
        daemon = pb.start();
    }

    /** Jalankan CLI (binary sama, TS_BE_CLI=1). Kembalikan stdout+stderr. */
    private static String cli(Context ctx, long timeoutMs, String... args)
            throws Exception {
        List<String> cmd = new ArrayList<>();
        cmd.add(binary(ctx).getAbsolutePath());
        cmd.add("--socket=" + socketFile(ctx).getAbsolutePath());
        for (String a : args) cmd.add(a);
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.environment().put("TS_BE_CLI", "1");
        pb.environment().put("HOME", stateDir(ctx).getAbsolutePath());
        pb.redirectErrorStream(true);
        Process p = pb.start();
        StringBuilder out = new StringBuilder();
        Thread reader = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(p.getInputStream(),
                            StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null)
                    synchronized (out) { out.append(line).append('\n'); }
            } catch (IOException ignored) {}
        });
        reader.setDaemon(true);
        reader.start();
        if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS))
            p.destroyForcibly();
        reader.join(1000);
        synchronized (out) { return out.toString(); }
    }

    public static TsLogic.Status status(Context ctx) {
        try {
            String json = cli(ctx, 1500, "status", "--json");
            int i = json.indexOf('{');
            if (i > 0) json = json.substring(i);
            return TsLogic.parseStatus(json);
        } catch (Exception e) {
            return new TsLogic.Status();
        }
    }

    /** v4.2: jalankan `tailscale up` streaming baris demi baris
     *  di latar. Begitu URL login tercetak, listener langsung
     *  dipanggil (browser terbuka detik itu juga); proses up
     *  TIDAK dibunuh — ia menyelesaikan login sesudah user
     *  menyetujui di browser. Satu proses up saja. */
    private static void runUpStreaming(Context ctx, Prefs prefs,
                                       LoginListener listener) {
        if (upProcess != null && upProcess.isAlive()) {
            if (!streamedLoginUrl.isEmpty())
                fireLogin(listener, streamedLoginUrl);
            return;
        }
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add(binary(ctx).getAbsolutePath());
            cmd.add("--socket=" + socketFile(ctx).getAbsolutePath());
            cmd.add("up");
            cmd.add("--hostname=" + TsLogic.HOSTNAME);
            cmd.add("--accept-dns=false");
            cmd.add("--accept-routes=false");
            cmd.add("--shields-up=false");
            String authKey = prefs.tsAuthKey();
            if (authKey != null && !authKey.trim().isEmpty())
                cmd.add("--auth-key=" + authKey.trim());
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.environment().put("TS_BE_CLI", "1");
            pb.environment().put("HOME", stateDir(ctx).getAbsolutePath());
            pb.redirectErrorStream(true);
            upProcess = pb.start();
            final Process p = upProcess;
            Thread reader = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(p.getInputStream(),
                                StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        String url = TsLogic.loginUrlFromLine(line);
                        if (!url.isEmpty()) {
                            streamedLoginUrl = url;
                            fireLogin(listener, url);
                        }
                    }
                } catch (IOException ignored) {}
            });
            reader.setDaemon(true);
            reader.start();
        } catch (IOException ignored) {
            // Status polling di ensure() tetap jalan; gagal-cepat
            // lewat cek daemon + logTail.
        }
    }

    /** Forwarder TCP lokal -> SOCKS5 tertanam -> target tailnet.
     *  Untuk WebView LuCI yang tidak bisa diatur proxynya:
     *  URL jadi http://127.0.0.1:<port>/... */
    private static ServerSocket forwardServer;
    private static String forwardTarget = "";
    private static int forwardPort = -1;

    public static synchronized int forward(Context ctx, Prefs prefs,
                                           String targetHost,
                                           int targetPort) {
        String key = targetHost + ":" + targetPort;
        if (forwardServer != null && !forwardServer.isClosed()
                && key.equals(forwardTarget))
            return forwardPort;
        try {
            if (forwardServer != null) forwardServer.close();
        } catch (IOException ignored) {}
        try {
            forwardServer = new ServerSocket(0, 16,
                    InetAddress.getByName("127.0.0.1"));
            forwardPort = forwardServer.getLocalPort();
            forwardTarget = key;
            final ServerSocket server = forwardServer;
            Thread t = new Thread(() -> {
                while (!server.isClosed()) {
                    try {
                        Socket client = server.accept();
                        Thread c = new Thread(() ->
                                relay(client, targetHost, targetPort));
                        c.setDaemon(true);
                        c.start();
                    } catch (IOException e) {
                        return;
                    }
                }
            });
            t.setDaemon(true);
            t.start();
            return forwardPort;
        } catch (IOException e) {
            return -1;
        }
    }

    private static void relay(Socket client, String host, int port) {
        Socket upstream = null;
        try {
            upstream = socksConnect(host, port, 20000);
            final Socket up = upstream;
            Thread a = new Thread(() -> pump(client, up));
            a.setDaemon(true);
            a.start();
            pump(up, client);
        } catch (IOException ignored) {
        } finally {
            try { client.close(); } catch (IOException ignored) {}
            if (upstream != null)
                try { upstream.close(); } catch (IOException ignored) {}
        }
    }

    private static void pump(Socket from, Socket to) {
        try {
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (IOException ignored) {
        } finally {
            try { to.shutdownOutput(); } catch (IOException ignored) {}
        }
    }

    /** Koneksi TCP lewat SOCKS5 lokal daemon tertanam. */
    public static Socket socksConnect(String host, int port, int timeoutMs)
            throws IOException {
        Socket s = new Socket();
        s.connect(new java.net.InetSocketAddress(
                "127.0.0.1", TsLogic.SOCKS_PORT), timeoutMs);
        s.setSoTimeout(timeoutMs);
        OutputStream out = s.getOutputStream();
        InputStream in = s.getInputStream();
        out.write(new byte[]{5, 1, 0});
        out.flush();
        byte[] hello = readN(in, 2);
        if (hello[0] != 5 || hello[1] != 0)
            throw new IOException("SOCKS5 tertanam menolak");
        byte[] hostBytes = host.getBytes(StandardCharsets.UTF_8);
        // ATYP domain (3) agar MagicDNS ikut ter-resolve daemon;
        // IP literal juga diterima daemon sebagai domain.
        out.write(5); out.write(1); out.write(0); out.write(3);
        out.write(hostBytes.length);
        out.write(hostBytes);
        out.write((port >> 8) & 0xff); out.write(port & 0xff);
        out.flush();
        byte[] head = readN(in, 4);
        if (head[1] != 0)
            throw new IOException("SOCKS5 tertanam gagal kode " + head[1]);
        int atyp = head[3] & 0xff;
        if (atyp == 1) readN(in, 4);
        else if (atyp == 3) readN(in, in.read());
        else if (atyp == 4) readN(in, 16);
        readN(in, 2);
        s.setSoTimeout(0);
        return s;
    }

    private static byte[] readN(InputStream in, int n) throws IOException {
        byte[] b = new byte[n];
        int got = 0;
        while (got < n) {
            int r = in.read(b, got, n - got);
            if (r < 0) throw new IOException("SOCKS5 tertanam putus");
            got += r;
        }
        return b;
    }
}
