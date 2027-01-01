package id.dzawrt.jarviswrt;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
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

/** Tailscale tertanam v4.1: daemon tailscaled resmi (userspace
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
    private static Context appContext;
    private static Prefs appPrefs;

    /** Daftarkan konteks aplikasi (Main/Settings onCreate) agar
     *  transport SSH bisa menyalakan daemon otomatis. */
    public static void init(Context ctx, Prefs prefs) {
        appContext = ctx.getApplicationContext();
        appPrefs = prefs;
        AgentClient.preConnect = TsEmbedded::ensureIfNeeded;
    }

    /** Dipanggil transport SSH sebelum konek mode Jauh tertanam. */
    public static void ensureIfNeeded(int socksPort) throws Exception {
        if (socksPort <= 0 || appContext == null || appPrefs == null) return;
        Result r = ensure(appContext, appPrefs, 45000);
        if (!r.ok) throw new java.net.ConnectException(r.message);
    }
    private static final Object LOCK = new Object();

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
        synchronized (LOCK) {
            Result r = new Result();
            if (!bundled(ctx)) {
                r.message = "Binary Tailscale tertanam tidak ada di "
                        + "APK ini (arsitektur HP belum didukung). "
                        + "Pakai aplikasi Tailscale seperti biasa.";
                return r;
            }
            long deadline = System.currentTimeMillis() + timeoutMs;
            try {
                startDaemon(ctx);
                // Tunggu socket CLI menjawab.
                TsLogic.Status st = null;
                while (System.currentTimeMillis() < deadline) {
                    st = status(ctx);
                    if (st != null && !st.backendState.isEmpty()) break;
                    Thread.sleep(400);
                }
                if (st == null) st = new TsLogic.Status();
                if (!st.running()) {
                    String upOut = runUp(ctx, prefs);
                    r.loginUrl = TsLogic.extractLoginUrl(upOut);
                    while (System.currentTimeMillis() < deadline) {
                        st = status(ctx);
                        if (st != null && st.running()) break;
                        if (r.loginUrl.isEmpty() && st != null
                                && !st.authUrl.isEmpty())
                            r.loginUrl = st.authUrl;
                        Thread.sleep(600);
                    }
                }
                r.status = st == null ? new TsLogic.Status() : st;
                r.ok = r.status.running();
                if (r.loginUrl.isEmpty()) r.loginUrl = r.status.authUrl;
                r.message = TsLogic.friendly(r.status);
                return r;
            } catch (Exception e) {
                r.message = "Tailscale tertanam gagal: "
                        + (e.getMessage() == null
                                ? e.getClass().getSimpleName()
                                : e.getMessage());
                return r;
            }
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
        cmd.add("--outbound-http-proxy-listen=127.0.0.1:"
                + TsLogic.SOCKS_PORT);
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
            String json = cli(ctx, 8000, "status", "--json");
            int i = json.indexOf('{');
            if (i > 0) json = json.substring(i);
            return TsLogic.parseStatus(json);
        } catch (Exception e) {
            return new TsLogic.Status();
        }
    }

    private static String runUp(Context ctx, Prefs prefs) {
        try {
            List<String> args = new ArrayList<>();
            args.add("up");
            args.add("--hostname=" + TsLogic.HOSTNAME);
            args.add("--accept-dns=false");
            args.add("--accept-routes=false");
            args.add("--shields-up=false");
            String authKey = prefs.tsAuthKey();
            if (authKey != null && !authKey.trim().isEmpty())
                args.add("--auth-key=" + authKey.trim());
            // up tanpa auth key menunggu login browser; jangan
            // blokir lama — URL login diambil dari keluaran/status.
            return cli(ctx, authKey != null && !authKey.trim().isEmpty()
                    ? 60000 : 12000,
                    args.toArray(new String[0]));
        } catch (Exception e) {
            return "";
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
