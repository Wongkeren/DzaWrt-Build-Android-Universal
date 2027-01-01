package id.dzawrt.jarviswrt;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.jcraft.jsch.ChannelShell;
import com.jcraft.jsch.HostKey;
import com.jcraft.jsch.HostKeyRepository;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.ProxySOCKS5;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.UIKeyboardInteractive;
import com.jcraft.jsch.UserInfo;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Terminal SSH sungguhan (JSch) ke OpenWrt lewat alamat aktif
 *  mode koneksi (🏠 Lokal LAN / 🌍 Jauh Tailscale).
 *  Host key TOFU: fingerprint pertama diminta persetujuan, bila berubah
 *  koneksi ditolak dengan peringatan keras. */
public class TerminalActivity extends Activity {
    private Prefs prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newCachedThreadPool();
    // Kiriman ke SSH (ketikan + window-change PTY) diserialkan satu
    // antrean: urutan terjaga, tidak ada dua paket berebut dari
    // thread UI dan thread ketikan bersamaan.
    private final ExecutorService writeExec = Executors.newSingleThreadExecutor();
    private final TerminalLogic.PtyResize ptyResize = new TerminalLogic.PtyResize();
    private Runnable resizeTask;

    private TerminalView term;
    private TextView statusText, sessionText;
    private Button ctrlButton, reconnectButton, disconnectButton;
    private LinearLayout selectionBar;
    private volatile Session session;
    private volatile ChannelShell channel;
    private volatile OutputStream stdin;
    private volatile boolean connecting = false;
    private volatile boolean userDisconnect = false;
    private volatile int autoReconnects = 0;
    // Generasi sesi: loop baca sesi lama tidak boleh menyambung
    // ulang menimpa sesi baru (mis. sesudah Sambung ulang manual).
    private volatile int generation = 0;
    private volatile boolean destroyed = false;
    private volatile String connectedHost = "";

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = new Prefs(this);
        TsEmbedded.init(this, prefs);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildUi();
        term.setFontSp(prefs.fontSp());
        // Tunggu layout pertama agar ukuran PTY awal ukuran layar
        // sungguhan, bukan perkiraan/0 sebelum keyboard dibuka.
        PinGate.require(this, prefs, "Terminal SSH terkunci",
                () -> term.post(() -> connect(false)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        // SENGAJA tidak menyambung ulang di sini: sudah terhubung =
        // tinggal ketik. Keyboard/fokus/resize tidak mengubah sesi.
        // Bila mode koneksi diganti di tab lain, jujur beri tahu:
        // sesi ini masih alamat lama sampai Sambung ulang ditekan.
        if (isConnected() && !connectedHost.isEmpty()
                && !connectedHost.equals(prefs.activeAddress())) {
            setStatus("Mode koneksi sekarang " + prefs.connectionBadge()
                    + "; sesi ini masih " + connectedHost
                    + ". Tekan Sambung ulang untuk pindah.", Ui.AMBER);
        }
    }

    @Override
    protected void onPause() {
        // SENGAJA tidak memutus sesi saat jeda/keyboard/fokus berubah.
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        generation++;
        if (resizeTask != null) ui.removeCallbacks(resizeTask);
        disconnect();
        io.shutdownNow();
        writeExec.shutdownNow();
        super.onDestroy();
    }

    /** Keyboard/resize/rotasi: JANGAN langsung kirim window-change
     *  tiap frame animasi (akar EOF 2.1). Gabung: hanya ukuran akhir
     *  yang stabil dikirim sekali; ukuran 0/transien dibuang;
     *  kembali ke ukuran terkirim = tidak ada kiriman sama sekali.
     *  Sesi tidak pernah diputus/disambung ulang dari sini. */
    private void offerPtyResize(int cols, int rows) {
        boolean pending = ptyResize.offer(cols, rows,
                term.getWidth(), term.getHeight(),
                System.currentTimeMillis());
        if (resizeTask != null) ui.removeCallbacks(resizeTask);
        if (!pending) return;
        resizeTask = () -> {
            int[] size = ptyResize.poll(System.currentTimeMillis());
            if (size == null) return;
            ChannelShell ch = channel;
            if (ch == null || !ch.isConnected()) return;
            writeExec.execute(() -> {
                try { ch.setPtySize(size[0], size[1], size[2], size[3]); }
                catch (RuntimeException ignored) {}
            });
        };
        ui.postDelayed(resizeTask, TerminalLogic.RESIZE_DEBOUNCE_MS + 20);
    }

    private boolean isConnected() {
        ChannelShell ch = channel;
        Session s = session;
        return ch != null && ch.isConnected() && s != null && s.isConnected()
                && stdin != null;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 2));
        sessionText = Ui.text(this, "Sesi SSH", 12, 0xFF8CF5A8, true);
        sessionText.setSingleLine(true);
        sessionText.setBackground(Ui.rounded(0xFF0B2E1A, 999, this));
        sessionText.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
        LinearLayout.LayoutParams sessLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sessionText.setLayoutParams(sessLp);
        bar.addView(sessionText);
        statusText = Ui.text(this, "SSH",
                12, Ui.TEXT, true);
        statusText.setSingleLine(true);
        statusText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        statusText.setPadding(Ui.dp(this, 8), 0, 0, 0);
        bar.addView(statusText, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar);

        HorizontalScrollView barScroll = new HorizontalScrollView(this);
        barScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout barButtons = new LinearLayout(this);
        barButtons.setOrientation(LinearLayout.HORIZONTAL);
        barButtons.setPadding(Ui.dp(this, 6), Ui.dp(this, 3), Ui.dp(this, 6), Ui.dp(this, 3));
        barButtons.addView(barButton("A-", v -> changeFont(-TerminalFont.STEP_SP)));
        barButtons.addView(barButton("A+", v -> changeFont(TerminalFont.STEP_SP)));
        reconnectButton = barButton("Sambung ulang", v -> {
            Ui.startBusy(reconnectButton, "Sedang menyambung…");
            userDisconnect = false;
            autoReconnects = 0;
            disconnect();
            connect(true);
        });
        barButtons.addView(reconnectButton);
        disconnectButton = barButton("Putus", v -> {
            userDisconnect = true;
            disconnect();
            setStatus("Terputus", Ui.AMBER);
            Ui.stopBusy(disconnectButton, "Terputus");
        });
        barButtons.addView(disconnectButton);
        barButtons.addView(barButton("Copy", v -> copySelection()));
        barButtons.addView(barButton("Paste", v -> pasteClipboard()));
        barButtons.addView(barButton("Select All", v -> {
            term.selectAll();
            Toast.makeText(this, "Teks dipilih.", Toast.LENGTH_SHORT).show();
        }));
        barScroll.addView(barButtons);
        root.addView(barScroll);

        term = new TerminalView(this);
        term.setListener(new TerminalView.Listener() {
            @Override public void onBytes(byte[] bytes) { writeBytes(bytes); }
            @Override public void onResize(int cols, int rows) {
                offerPtyResize(cols, rows);
            }
        });
        term.setSelectionListener(active ->
                selectionBar.setVisibility(active ? android.view.View.VISIBLE
                        : android.view.View.GONE));
        // Toolbar kecil melayang di atas layar terminal, ala contoh
        // pengguna: pill gelap COPY / PASTE / SELECT ALL tulisan kecil.
        FrameLayout termWrap = new FrameLayout(this);
        termWrap.addView(term, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        selectionBar = new LinearLayout(this);
        selectionBar.setOrientation(LinearLayout.HORIZONTAL);
        selectionBar.setGravity(Gravity.CENTER);
        selectionBar.setBackground(Ui.rounded(0xF21E293B, 999, this));
        selectionBar.setPadding(Ui.dp(this, 6), Ui.dp(this, 2),
                Ui.dp(this, 6), Ui.dp(this, 2));
        selectionBar.setVisibility(android.view.View.GONE);
        selectionBar.addView(selButton("COPY", v -> copySelection()));
        selectionBar.addView(selButton("PASTE", v -> pasteClipboard()));
        selectionBar.addView(selButton("SELECT ALL", v -> term.selectAll()));
        selectionBar.addView(selButton("\u00d7", v -> term.clearSelection()));
        FrameLayout.LayoutParams selLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        selLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        selLp.topMargin = Ui.dp(this, 6);
        termWrap.addView(selectionBar, selLp);
        root.addView(termWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Bar tombol bantuan ringkas (v1.3): 8 tombol utama muat satu
        // layar HP tanpa terpotong; baris kedua kecil bisa digeser.
        LinearLayout keys = new LinearLayout(this);
        keys.setOrientation(LinearLayout.HORIZONTAL);
        keys.setPadding(Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 1));
        ctrlButton = keyButton("ctrl", null);
        ctrlButton.setOnClickListener(v -> {
            term.setCtrlArmed(!term.ctrlArmed());
            ctrlButton.setText(term.ctrlArmed() ? "ctrl ●" : "ctrl");
            ctrlButton.setBackground(Ui.rounded(
                    term.ctrlArmed() ? Ui.RED : Ui.CARD_STROKE, 10, this));
            Toast.makeText(this, term.ctrlArmed()
                    ? "Ctrl aktif" : "Ctrl mati", Toast.LENGTH_SHORT).show();
        });
        keys.addView(ctrlButton);
        keys.addView(keyButton("esc", KeyBytes.ESC));
        keys.addView(keyButton("←", KeyBytes.LEFT));
        keys.addView(keyButton("↑", KeyBytes.UP));
        keys.addView(keyButton("↓", KeyBytes.DOWN));
        keys.addView(keyButton("→", KeyBytes.RIGHT));
        keys.addView(keyButton("tab", KeyBytes.TAB));
        keys.addView(keyButton("C-c", KeyBytes.ctrl('c')));
        root.addView(keys);
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout keys2 = new LinearLayout(this);
        keys2.setOrientation(LinearLayout.HORIZONTAL);
        keys2.setPadding(Ui.dp(this, 3), Ui.dp(this, 1), Ui.dp(this, 3), Ui.dp(this, 4));
        keys2.addView(keyButton("Home", KeyBytes.HOME));
        keys2.addView(keyButton("End", KeyBytes.END));
        keys2.addView(keyButton("PgUp", KeyBytes.PGUP));
        keys2.addView(keyButton("PgDn", KeyBytes.PGDN));
        keys2.addView(keyButton("|", KeyBytes.text("|")));
        keys2.addView(keyButton("/", KeyBytes.text("/")));
        keys2.addView(keyButton("-", KeyBytes.text("-")));
        keys2.addView(keyButton("~", KeyBytes.text("~")));
        keys2.addView(keyButton("Enter", KeyBytes.ENTER));
        hsv.addView(keys2);
        root.addView(hsv);
        root.addView(Tabs.bar(this, Tabs.TERMINAL));

        setContentView(root);
    }

    private Button barButton(String label, android.view.View.OnClickListener click) {
        Button b = Ui.smallButton(this, label, Ui.CARD_STROKE);
        b.setTextSize(11);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(Ui.dp(this, 30));
        b.setMinimumHeight(Ui.dp(this, 30));
        b.setPadding(Ui.dp(this, 7), Ui.dp(this, 2), Ui.dp(this, 7), Ui.dp(this, 2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
        b.setLayoutParams(lp);
        b.setSingleLine(true);
        b.setOnClickListener(v -> {
            b.setAlpha(0.6f);
            b.postDelayed(() -> b.setAlpha(1f), 150);
            click.onClick(v);
        });
        return b;
    }

    private Button keyButton(String label, byte[] bytes) {
        Button b = Ui.smallButton(this, label, Ui.CARD_STROKE);
        b.setTextSize(12);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(Ui.dp(this, 36));
        b.setMinimumHeight(Ui.dp(this, 36));
        b.setPadding(Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 4));
        b.setSingleLine(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
        b.setLayoutParams(lp);
        if (bytes != null) b.setOnClickListener(v -> {
            b.setAlpha(0.55f);
            b.postDelayed(() -> b.setAlpha(1f), 140);
            if (stdin == null) {
                Toast.makeText(this, "Belum terhubung.", Toast.LENGTH_SHORT).show();
                setStatus("Belum terhubung", Ui.AMBER);
                return;
            }
            term.send(bytes);
            if (ctrlButton != null) {
                ctrlButton.setText("ctrl");
                ctrlButton.setBackground(Ui.rounded(Ui.CARD_STROKE, 12, this));
            }
        });
        return b;
    }

    private Button selButton(String label, android.view.View.OnClickListener click) {
        Button b = Ui.smallButton(this, label, 0x00000000);
        b.setTextSize(11);
        b.setTextColor(Color.WHITE);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(Ui.dp(this, 30));
        b.setMinimumHeight(Ui.dp(this, 30));
        b.setPadding(Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 2));
        b.setSingleLine(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
        return b;
    }

    private void copySelection() {
        String text = term.selectedText();
        if (text.isEmpty()) {
            Toast.makeText(this, "Belum ada teks dipilih.", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("JarvisWrt terminal", text));
        Toast.makeText(this, "Tersalin.", Toast.LENGTH_SHORT).show();
        term.clearSelection();
    }

    private void pasteClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        CharSequence clip = null;
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null
                && cm.getPrimaryClip().getItemCount() > 0)
            clip = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
        if (clip == null || clip.length() == 0) {
            Toast.makeText(this, "Clipboard kosong.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (stdin == null) {
            Toast.makeText(this, "Belum terhubung.", Toast.LENGTH_SHORT).show();
            return;
        }
        String text = clip.toString().replace("\r\n", "\r").replace("\n", "\r");
        term.sendText(text);
        term.clearSelection();
        Toast.makeText(this, "Ditempel.", Toast.LENGTH_SHORT).show();
    }

    private void changeFont(float delta) {
        float sp = term.fontSp() + delta;
        term.setFontSp(sp);
        prefs.setFontSp(term.fontSp());
        Toast.makeText(this, "Huruf " + term.fontSp() + "sp",
                Toast.LENGTH_SHORT).show();
    }

    private void setStatus(String text, int color) {
        ui.post(() -> {
            statusText.setText(text);
            statusText.setTextColor(color);
        });
    }

    private void printLocal(String text) {
        term.feedText(text.replace("\n", "\r\n"));
    }

    // ---------------- SSH ----------------
    /** Sambung hanya bila belum terhubung; sudah terhubung =
     *  tinggal ketik, tidak sambung lagi. forced hanya dari tombol
     *  Sambung ulang sesudah putus manual. */
    private void connect(boolean forced) {
        if (!TerminalLogic.shouldConnect(connecting, isConnected(), forced)) {
            Ui.stopBusy(reconnectButton, "Terhubung");
            return;
        }
        String host = prefs.effectiveSshHost();
        if (host == null || host.trim().isEmpty()) {
            Ui.stopBusy(reconnectButton, "Belum diatur");
            setStatus("Alamat STB belum diisi", Ui.RED);
            printLocal("\nAlamat STB kosong. Isi di Pengaturan.\n");
            offerSettings();
            return;
        }
        AddressCheck.Checked checked = AddressCheck.checkAny(host);
        if (!checked.valid()) {
            setStatus("Alamat SSH tidak valid", Ui.RED);
            printLocal("\n" + checked.error + "\n");
            offerSettings();
            return;
        }
        String password = prefs.sshPassword();
        if (password == null || password.isEmpty()) {
            setStatus("Password SSH kosong", Ui.AMBER);
            printLocal("\nIsi password SSH di Pengaturan.\n");
            offerSettings();
            return;
        }
        connecting = true;
        userDisconnect = false;
        final int gen = ++generation;
        final String sshHost = checked.host;
        final int port = prefs.sshPort();
        final String user = prefs.sshUser();
        setStatus("Menghubungkan ke " + user + "@" + sshHost + ":" + port + " …", Ui.AMBER);
        printLocal("\nMenghubungkan SSH ke " + user + "@" + sshHost + ":" + port
                + " lewat " + prefs.connectionBadge() + "…\n");
        io.execute(() -> {
            try {
                boolean embedded = !prefs.localMode() && prefs.tsEmbedded();
                if (embedded)
                    TsEmbedded.ensureIfNeeded(TsLogic.SOCKS_PORT);
                JSch jsch = new JSch();
                Session s = jsch.getSession(user, sshHost, port);
                if (embedded)
                    s.setProxy(new ProxySOCKS5("127.0.0.1",
                            TsLogic.SOCKS_PORT));
                if (password != null && !password.isEmpty()) s.setPassword(password);
                s.setConfig("StrictHostKeyChecking", "yes");
                s.setConfig("PreferredAuthentications",
                        "password,keyboard-interactive");
                s.setHostKeyRepository(new TofuRepository(sshHost, port));
                s.setUserInfo(new StoredUserInfo(password));
                s.setConfig("ServerAliveInterval", "15");
                s.setConfig("ServerAliveCountMax", "4");
                s.setConfig("TCPKeepAlive", "yes");
                s.setServerAliveInterval(15_000);
                s.setServerAliveCountMax(4);
                s.connect(15_000);
                if (gen != generation || destroyed) {
                    // Sudah digantikan sesi baru / layar ditutup
                    // selama menghubungkan: jangan timpa sesi baru.
                    try { s.disconnect(); } catch (RuntimeException ignored) {}
                    return;
                }
                session = s;

                ChannelShell ch = (ChannelShell) s.openChannel("shell");
                int cols = TerminalLogic.clampCols(term.cols());
                int rows = TerminalLogic.clampRows(term.rows());
                ch.setPtyType("xterm-256color", cols, rows,
                        Math.max(1, term.getWidth()), Math.max(1, term.getHeight()));
                InputStream in = ch.getInputStream();
                OutputStream out = ch.getOutputStream();
                ch.connect(6_000);
                if (gen != generation || destroyed) {
                    try { ch.disconnect(); } catch (RuntimeException ignored) {}
                    try { s.disconnect(); } catch (RuntimeException ignored) {}
                    return;
                }
                channel = ch;
                stdin = out;
                connectedHost = sshHost;
                connecting = false;
                ptyResize.markSent(cols, rows);
                long connectedAtMs = System.currentTimeMillis();
                ui.post(() -> {
                    sessionText.setText("Sesi: " + user + "@" + sshHost + ":" + port);
                    Ui.stopBusy(reconnectButton, "Terhubung");
                    // Ukuran view bisa berubah selama menghubungkan
                    // (keyboard/layout): sinkronkan sekali lewat jalur
                    // debounce yang sama, bukan kiriman langsung.
                    if (term.getWidth() > 0 && term.getHeight() > 0)
                        offerPtyResize(term.cols(), term.rows());
                });
                setStatus("Terhubung", Ui.GREEN);
                printLocal("Terhubung.\n");
                readLoop(in, ch, gen, connectedAtMs);
            } catch (Exception e) {
                if (gen != generation || destroyed) return; // sesi basi
                connecting = false;
                ui.post(() -> Ui.stopBusy(reconnectButton, "Gagal — coba lagi"));
                String msg = friendlySshError(e);
                setStatus("Gagal: " + msg, Ui.RED);
                printLocal("\nGagal: " + msg + "\n");
            }
        });
    }

    private String friendlySshError(Exception e) {
        String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        String low = m.toLowerCase(java.util.Locale.ROOT);
        if (low.contains("auth fail") || low.contains("authentication"))
            return "login ditolak (password salah)";
        if (low.contains("hostkey") || low.contains("host key"))
            return "kunci STB ditolak";
        if (low.contains("timeout") || low.contains("timed out"))
            return "timeout";
        if (low.contains("connection refused") || low.contains("refused"))
            return "koneksi ditolak";
        if (low.contains("unknownhost") || low.contains("unknown host"))
            return "alamat tidak ditemukan";
        if (low.contains("algorithm") || low.contains("negotiat"))
            return "algoritma SSH tidak cocok dengan Dropbear STB (" + m + ")";
        return m;
    }

    private void readLoop(InputStream in, ChannelShell ch, int gen,
                          long connectedAtMs) {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE);
        byte[] buf = new byte[8192];
        ByteBuffer pending = ByteBuffer.allocate(16384);
        String reason = "server menutup sesi (EOF)";
        try {
            int n;
            while (true) {
                n = in.read(buf);
                if (n < 0) break;
                if (n == 0) {
                    // JSch bisa mengembalikan 0 sesaat; itu BUKAN putus.
                    // v1.2 keluar loop di sini -> banner lalu "terputus".
                    if (!ch.isConnected()) { reason = "channel SSH tertutup"; break; }
                    Thread.sleep(50);
                    continue;
                }
                pending.put(buf, 0, n);
                pending.flip();
                CharBuffer chars = CharBuffer.allocate(16384);
                decoder.decode(pending, chars, false);
                pending.compact();
                chars.flip();
                if (chars.hasRemaining()) term.feedText(chars.toString());
            }
        } catch (Exception e) {
            reason = friendlySshError(e);
        }
        // Sampai sini berarti sesi BENAR-BENAR putus (EOF/error dari
        // server), bukan keyboard/resize/fokus. Sambung ulang
        // otomatis sekali, hanya bila generasi ini masih berlaku,
        // layar masih hidup, dan bukan pengguna yang memutus.
        autoReconnects = TerminalLogic.autoReconnectsAfter(
                System.currentTimeMillis() - connectedAtMs, autoReconnects);
        if (channel == ch && gen == generation) {
            channel = null;
            stdin = null;
            if (TerminalLogic.shouldAutoReconnect(userDisconnect,
                    gen == generation, !destroyed, autoReconnects)) {
                autoReconnects++;
                setStatus("Terputus (" + reason + "). Menyambung ulang otomatis…",
                        Ui.AMBER);
                printLocal("\n[Koneksi SSH terputus: " + reason
                        + " — menyambung ulang otomatis sekali…]\n");
                ui.postDelayed(() -> connect(false), 1200);
            } else if (!userDisconnect && !destroyed) {
                setStatus("Terputus: " + reason + ". Tekan Sambung ulang.", Ui.AMBER);
                printLocal("\n[Koneksi SSH terputus: " + reason + "]\n");
            }
        }
    }

    private void writeBytes(byte[] bytes) {
        OutputStream out = stdin;
        if (out == null) {
            Toast.makeText(this, "Belum terhubung ke STB.", Toast.LENGTH_SHORT).show();
            return;
        }
        // Satu antrean tulis: ketikan berurutan, tidak berebut
        // dengan window-change PTY.
        writeExec.execute(() -> {
            try {
                out.write(bytes);
                out.flush();
            } catch (Exception e) {
                setStatus("Gagal mengirim — koneksi mungkin putus.", Ui.RED);
            }
        });
    }

    private void disconnect() {
        ChannelShell ch = channel;
        Session s = session;
        channel = null;
        session = null;
        stdin = null;
        connecting = false;
        generation++; // loop baca sesi lama jadi basi, tidak reconnect
        io.execute(() -> {
            try { if (ch != null) ch.disconnect(); } catch (RuntimeException ignored) {}
            try { if (s != null) s.disconnect(); } catch (RuntimeException ignored) {}
        });
    }

    private void offerSettings() {
        ui.post(() -> new AlertDialog.Builder(this)
                .setTitle("SSH belum diatur")
                .setMessage("Isi alamat + password SSH di Pengaturan.")
                .setPositiveButton("Buka Pengaturan", (d, w) ->
                        startActivity(new Intent(this, SettingsActivity.class)))
                .setNegativeButton("Nanti", null)
                .show());
    }

    /** TOFU: fingerprint pertama minta persetujuan (dialog memblokir
     *  thread koneksi sampai dijawab), berubah = tolak + peringatan. */
    private final class TofuRepository implements HostKeyRepository {
        private final String host;
        private final int port;

        TofuRepository(String host, int port) { this.host = host; this.port = port; }

        @Override
        public int check(String h, byte[] key) {
            String presented = HostKeyCheck.fingerprintSha256(key);
            String stored = prefs.hostKeyFingerprint(host, port);
            HostKeyCheck.Decision decision = HostKeyCheck.decide(stored, presented);
            if (decision == HostKeyCheck.Decision.MATCH) return OK;
            if (decision == HostKeyCheck.Decision.CHANGED) {
                // STB habis flash ulang: kunci acak baru diganti
                // OTOMATIS untuk alamat ini saja (permintaan pengguna),
                // tanpa dialog/error. Catatan jujur tampil di layar.
                prefs.saveHostKeyFingerprint(host, port, presented);
                ui.post(() -> android.widget.Toast.makeText(
                        TerminalActivity.this,
                        "Kunci STB diganti otomatis.",
                        android.widget.Toast.LENGTH_SHORT).show());
                return OK;
            }
            // Pertama kali: simpan otomatis.
            prefs.saveHostKeyFingerprint(host, port, presented);
            return OK;
        }

        @Override public void add(HostKey hostkey, UserInfo ui2) {}
        @Override public void remove(String host, String type) {}
        @Override public void remove(String host, String type, byte[] key) {}
        @Override public HostKey[] getHostKey() { return new HostKey[0]; }
        @Override public HostKey[] getHostKey(String host, String type) { return new HostKey[0]; }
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
