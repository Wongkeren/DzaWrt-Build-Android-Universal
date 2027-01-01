package id.dzawrt.jarviswrt;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.http.SslCertificate;
import android.net.http.SslError;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import java.security.MessageDigest;
import java.security.cert.X509Certificate;

/** Web UI LuCI/DzaWrt panel di dalam aplikasi, lewat alamat
 *  aktif mode koneksi (🏠 Lokal LAN / 🌍 Jauh Tailscale).
 *  Semua tautan http/https tetap di WebView ini, tidak ke browser luar.
 *  Sertifikat self-signed: hanya host STB yang diatur, sekali per
 *  fingerprint dengan persetujuan pengguna.
 *  Mode termfile (Hanya Terminal + File, v2.4): tab ini jujur
 *  NONAKTIF — halaman penjelasan, chip LuCI tidak membuka apa
 *  pun, WebView tidak memuat LuCI, webui_on tidak dikirim.
 *  Login otomatis hanya relevan di mode webui. */
public class WebUiActivity extends Activity {
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/120.0 Safari/537.36 JarvisWrt/2.4";

    private Prefs prefs;
    private WebView web;
    private ProgressBar progress;
    private LinearLayout errorBox;
    private TextView errorText, titleText, autoLoginText;
    private Button desktopButton, enableButton, retryButton;
    private LinearLayout modeBox;
    private TextView modeStatusText;
    private Button switchModeButton;
    private LinearLayout chipsRow;
    private boolean termfileShown = false;
    private Button busyChip;
    private String pendingUrl;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private String host;
    private String lastConfig = "";
    private boolean started = false;
    // Chip jalan pintas auto-deteksi + path menu dari agen (v2.2).
    private final java.util.HashMap<String, Button> shortcutChips =
            new java.util.HashMap<>();
    private java.util.Map<String, String> agentLuciPaths =
            new java.util.HashMap<>();
    private java.util.Map<String, Object> lastStatusData;
    private WebAutoLogin autoLogin;
    private int noticeToken = 0;
    // Web UI sudah terkonfirmasi nyala pada sesi layar ini: jalan
    // pintas berikutnya langsung muat LuCI tanpa cek SSH ulang.
    private boolean webUiConfirmed = false;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = new Prefs(this);
        TsEmbedded.init(this, prefs);
        buildUi();
        PinGate.require(this, prefs, "Web UI terkunci", this::start);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Mode bisa diganti di Remote/Pengaturan: ikuti cache lokal
        // yang sudah disinkronkan, lalu verifikasi ke agen.
        if (started && prefs.termfileMode() && !termfileShown) {
            showTermfilePage(null);
            syncModeInBackground();
            return;
        }
        if (started && !prefs.termfileMode() && termfileShown) {
            hideTermfilePage();
            webUiConfirmed = false;
            String h = prefs.address();
            if (h != null && AddressCheck.checkAny(h).valid())
                checkThenLoad(WebUiUrls.luci(h, prefs.webHttps(), prefs.webPort()));
            return;
        }
        // Alamat/port bisa berubah di Pengaturan: muat ulang bila berubah.
        String config = prefs.address() + "|" + prefs.webPort() + "|" + prefs.webHttps();
        if (started && !termfileShown && !config.equals(lastConfig)) {
            webUiConfirmed = false; // alamat/port berubah: cek lagi
            lastConfig = config;
            host = prefs.address();
            if (host != null && AddressCheck.checkAny(host).valid())
                checkThenLoad(WebUiUrls.luci(host, prefs.webHttps(), prefs.webPort()));
        }
    }

    @Override
    protected void onPause() {
        CookieManager.getInstance().flush(); // sesi login LuCI dipertahankan
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (web != null) web.destroy();
        exec.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (!termfileShown && web != null
                && BackNav.decide(web.canGoBack()) == BackNav.Action.WEBVIEW_BACK) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 0));
        titleText = Ui.text(this, "Web UI", 15, Ui.TEXT, true);
        titleText.setSingleLine(true);
        bar.addView(titleText, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setVisibility(View.INVISIBLE);
        root.addView(progress, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 3)));

        // Jalan pintas
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chipsRow = chips;
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4));
        // Jalan pintas menu LuCI (path, bukan port). Chip layanan
        // auto-deteksi: sembunyi sampai status agen membuktikan
        // terpasang; LuCI selalu tampil.
        chips.addView(shortcutChip("luci", Icons.GLOBE, "LuCI", Ui.PURPLE));
        chips.addView(shortcutChip("dzaparental", Icons.SHIELD, "dzaparental", Ui.GREEN));
        chips.addView(shortcutChip("nikki", Icons.CAT, "Nikki", Ui.PINK));
        chips.addView(shortcutChip("openclash", Icons.OPENCLASH, "OpenClash", Ui.BLUE));
        chips.addView(shortcutChip("tomato", Icons.TOMATO, "Tomato", 0xFFB91C1C));
        chips.addView(shortcutChip("adguard", Icons.ADGUARD, "AdGuard", Ui.GREEN));
        chips.addView(shortcutChip("jarviswrt", Icons.ROBOT, "JarvisWrt", Ui.TEAL));
        chips.addView(shortcutChip("tinyfm", Icons.FOLDER, "TinyFM", Ui.PINK));
        chips.addView(chip(Icons.REFRESH, "Muat ulang", Ui.CARD_STROKE, () -> { hideError(); web.reload(); }));
        desktopButton = chip(Icons.PHONE, desktopLabel(), Ui.CARD_STROKE, this::toggleDesktop);
        chips.addView(desktopButton);
        chips.addView(chip(Icons.SEARCH, "Zoom +", Ui.CARD_STROKE, () -> zoom(true)));
        chips.addView(chip(Icons.SEARCH, "Zoom \u2212", Ui.CARD_STROKE, () -> zoom(false)));
        hsv.addView(chips);
        root.addView(hsv);
        // Keterangan login otomatis (semua halaman): muncul hanya
        // saat ada yang perlu disampaikan, tidak memakan ruang tetap.
        autoLoginText = Ui.text(this, "", 12.5f, 0xFF93C5FD, true);
        autoLoginText.setPadding(Ui.dp(this, 12), Ui.dp(this, 2),
                Ui.dp(this, 12), Ui.dp(this, 4));
        autoLoginText.setVisibility(View.GONE);
        root.addView(autoLoginText);
        autoLogin = new WebAutoLogin(prefs, message -> runOnUiThread(() -> {
            autoLoginText.setText(message);
            autoLoginText.setVisibility(View.VISIBLE);
            // v2.3: keterangan hanya sebentar, lalu hilang sendiri
            // agar isi LuCI tampil penuh (tidak menetap menutupi).
            int token = ++noticeToken;
            long shownAt = System.currentTimeMillis();
            autoLoginText.postDelayed(() -> {
                if (token == noticeToken && SetupCardLogic.noticeExpired(
                        shownAt, System.currentTimeMillis()))
                    autoLoginText.setVisibility(View.GONE);
            }, SetupCardLogic.NOTICE_MS);
        }));

        FrameLayout frame = new FrameLayout(this);
        web = new WebView(this);
        frame.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        errorBox = new LinearLayout(this);
        errorBox.setOrientation(LinearLayout.VERTICAL);
        errorBox.setGravity(Gravity.CENTER);
        errorBox.setBackgroundColor(Ui.BG);
        errorBox.setPadding(Ui.dp(this, 24), Ui.dp(this, 24), Ui.dp(this, 24), Ui.dp(this, 24));
        errorBox.setVisibility(View.GONE);
        errorText = Ui.text(this, "", 16, Ui.TEXT, false);
        errorText.setGravity(Gravity.CENTER);
        errorBox.addView(errorText);
        retryButton = Ui.iconButton(this, Icons.REFRESH, "Coba lagi", Ui.BLUE);
        Button retry = retryButton;
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(0, Ui.dp(this, 16), 0, 0);
        retry.setLayoutParams(rlp);
        retry.setOnClickListener(v -> {
            Ui.startBusy(retry, "Sedang memuat ulang…");
            hideError();
            if (pendingUrl != null) checkThenLoad(pendingUrl); else web.reload();
        });
        errorBox.addView(retry);
        enableButton = Ui.iconButton(this, Icons.GLOBE, "Nyalakan Web UI", Ui.GREEN);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.setMargins(0, Ui.dp(this, 14), 0, 0);
        enableButton.setLayoutParams(elp);
        enableButton.setVisibility(View.GONE);
        enableButton.setOnClickListener(v -> enableWebUi());
        errorBox.addView(enableButton);
        Button toSettings = Ui.smallIconButton(this, Icons.GEAR, "Setting", Ui.CARD_STROKE);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(0, Ui.dp(this, 10), 0, 0);
        toSettings.setLayoutParams(slp);
        toSettings.setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                                | Intent.FLAG_ACTIVITY_SINGLE_TOP)));
        errorBox.addView(toSettings);
        frame.addView(errorBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Halaman nonaktif mode termfile: penjelasan jujur +
        // tombol ganti mode / Terminal / File native. Chip di
        // atas dinonaktifkan, WebView tidak memuat apa pun.
        modeBox = new LinearLayout(this);
        modeBox.setOrientation(LinearLayout.VERTICAL);
        modeBox.setGravity(Gravity.CENTER);
        modeBox.setBackgroundColor(Ui.BG);
        modeBox.setPadding(Ui.dp(this, 24), Ui.dp(this, 24),
                Ui.dp(this, 24), Ui.dp(this, 24));
        modeBox.setVisibility(View.GONE);
        TextView modeTitle = Ui.text(this,
                "Web UI nonaktif", 20, Ui.TEXT, true);
        modeTitle.setGravity(Gravity.CENTER);
        modeBox.addView(modeTitle);
        TextView modeText = Ui.text(this,
                "Mode Terminal + File aktif.",
                15, Ui.MUTED, false);
        modeText.setGravity(Gravity.CENTER);
        modeText.setPadding(0, Ui.dp(this, 12), 0, 0);
        modeBox.addView(modeText);
        modeStatusText = Ui.text(this, "", 13.5f, 0xFF5EEAD4, true);
        modeStatusText.setGravity(Gravity.CENTER);
        modeStatusText.setPadding(0, Ui.dp(this, 10), 0, 0);
        modeBox.addView(modeStatusText);
        switchModeButton = Ui.iconButton(this, Icons.GLOBE,
                "Ganti ke Web UI LuCI", Ui.PURPLE);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.setMargins(0, Ui.dp(this, 16), 0, 0);
        switchModeButton.setLayoutParams(mlp);
        switchModeButton.setOnClickListener(v -> switchToWebUiMode());
        modeBox.addView(switchModeButton);
        Button toTerminal = Ui.iconButton(this, Icons.TERMINAL,
                "Terminal SSH", Ui.TEAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.setMargins(0, Ui.dp(this, 10), 0, 0);
        toTerminal.setLayoutParams(tlp);
        toTerminal.setOnClickListener(v ->
                PinGate.require(this, prefs, "Terminal SSH terkunci", () ->
                        startActivity(new Intent(this, TerminalActivity.class))));
        modeBox.addView(toTerminal);
        Button toFile = Ui.iconButton(this, Icons.FOLDER,
                "File Manager", Ui.PINK);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.setMargins(0, Ui.dp(this, 10), 0, 0);
        toFile.setLayoutParams(flp);
        toFile.setOnClickListener(v -> startActivity(
                new Intent(this, FileManagerActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                                | Intent.FLAG_ACTIVITY_SINGLE_TOP)));
        modeBox.addView(toFile);
        frame.addView(modeBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(frame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(Tabs.bar(this, Tabs.WEBUI));
        setContentView(root);
        setupWebView();
    }

    private Button chip(int icon, String label, int color, Runnable action) {
        Button b = Ui.slimChip(this, icon, label, color);
        b.setSingleLine(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> {
            if (prefs.termfileMode()) {
                // Chip LuCI dll tidak membuka apa pun di termfile.
                showTermfilePage(null);
                Toast.makeText(this, "Web UI nonaktif.",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            busyChip = b;
            Ui.startBusy(b, "Sedang membuka…");
            action.run();
        });
        return b;
    }

    private String desktopLabel() {
        return prefs.desktopMode() ? "Mode mobile" : "Mode desktop";
    }

    /** Chip jalan pintas satu menu LuCI. Selain LuCI, chip mulai
     *  sembunyi dan hanya muncul bila terdeteksi terpasang. */
    private Button shortcutChip(String key, int icon, String label, int color) {
        Button b = chip(icon, label, color, () -> openShortcut(key, label));
        if (!"luci".equals(key)) b.setVisibility(View.GONE);
        shortcutChips.put(key, b);
        return b;
    }

    private String shortcut(String key) {
        return WebUiUrls.luciUrl(prefs.address(), prefs.webHttps(),
                prefs.webPort(), key, agentLuciPaths);
    }

    private void openShortcut(String key, String label) {
        // Path dari agen = terdeteksi di STB, langsung buka. Path
        // standar cadangan ditandai jujur untuk menu yang nama
        // paketnya bisa beda; LuCI/dzaparental/TinyFM terbukti.
        boolean fromAgent = agentLuciPaths.containsKey(key);
        boolean proven = "luci".equals(key) || "dzaparental".equals(key)
                || "tinyfm".equals(key);
        if (!fromAgent && !proven)
            Toast.makeText(this, "Membuka " + label + "…",
                    Toast.LENGTH_SHORT).show();
        load(shortcut(key));
    }

    /** Perbarui chip + path dari status agen terakhir. */
    private void updateShortcuts(java.util.Map<String, Object> data) {
        lastStatusData = data;
        agentLuciPaths = WebUiUrls.parseLuciPaths(data);
        for (java.util.Map.Entry<String, Button> e : shortcutChips.entrySet())
            e.getValue().setVisibility(
                    Services.chipVisible(e.getKey(), data)
                            ? View.VISIBLE : View.GONE);
    }

    private void zoom(boolean in) {
        boolean moved = in ? web.zoomIn() : web.zoomOut();
        if (!moved)
            Toast.makeText(this, in ? "Sudah zoom paling besar."
                    : "Sudah zoom paling kecil.", Toast.LENGTH_SHORT).show();
        Button chip = busyChip;
        if (chip != null) chip.postDelayed(() -> Ui.stopBusy(chip), 500);
    }

    private void toggleDesktop() {
        boolean desktop = !prefs.desktopMode();
        prefs.setDesktopMode(desktop);
        applyUserAgent(desktop);
        // Label tombol diperbarui sesudah halaman termuat (spinner
        // "Sedang membuka…" tidak ditimpa); lihat onPageFinished.
        web.setInitialScale(0); // biar overview yang menentukan zoom awal
        web.reload();
        Toast.makeText(this, desktop
                ? "Mode desktop." : "Mode mobile.",
                Toast.LENGTH_SHORT).show();
    }

    private void applyUserAgent(boolean desktop) {
        WebSettings s = web.getSettings();
        s.setUserAgentString(desktop ? DESKTOP_UA : null);
        // Viewport lebar + overview selalu: halaman lebar LuCI tampil
        // utuh di HP. Mode desktop memakai layout 1280px (meta viewport
        // dipasang di onPageFinished) + teks 115% agar tetap terbaca
        // sesudah overview mengecilkan; mode mobile 100%.
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setTextZoom(WebUiUrls.textZoom(desktop));
    }

    /** Pasang meta viewport sesuai mode sesudah halaman termuat, agar
     *  halaman lebar benar-benar memakai layout desktop (bukan hanya
     *  UA desktop dengan layout sempit). */
    private void applyViewportMeta() {
        String meta = WebUiUrls.viewportMeta(prefs.desktopMode());
        web.evaluateJavascript(
                "(function(){var m=document.querySelector('meta[name=viewport]');"
                + "if(!m){m=document.createElement('meta');m.name='viewport';"
                + "document.head.appendChild(m);}m.content='" + meta + "';})()",
                null);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setBuiltInZoomControls(true);   // zoom cubit
        s.setDisplayZoomControls(false);
        s.setSupportZoom(true);
        s.setMinimumFontSize(8);
        applyUserAgent(prefs.desktopMode());
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progress.setIndeterminate(false);
                progress.setProgress(newProgress);
                progress.setVisibility(newProgress >= 100 ? View.INVISIBLE : View.VISIBLE);
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                if (title != null && !title.isEmpty())
                    titleText.setText(title);
            }
        });

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (WebUiUrls.isHttp(url)) {
                    view.loadUrl(url); // tetap di dalam aplikasi
                } else {
                    Toast.makeText(WebUiActivity.this,
                            "Tautan non-web tidak dibuka: " + url, Toast.LENGTH_LONG).show();
                }
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                hideError();
            }

            @Override
            public void onReceivedHttpAuthRequest(WebView view,
                    android.webkit.HttpAuthHandler handler, String host,
                    String realm) {
                autoLogin.onHttpAuthRequest(handler, host, realm);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                // Login otomatis SEMUA halaman (LuCI + menu layanan)
                // + flush cookie sesi bersama antar tab.
                autoLogin.onPageFinished(view, url);
                applyViewportMeta();
                if (busyChip == desktopButton) {
                    // Tanpa label hasil: stopBusy berlabel menjadwalkan
                    // pemulihan teks lama yang akan menimpa label mode baru.
                    Ui.stopBusy(busyChip);
                    desktopButton.setText(desktopLabel());
                } else {
                    Ui.stopBusy(busyChip, "Terbuka");
                }
                Ui.stopBusy(retryButton);
                // Halaman Forbidden uhttpd utama (rfc1918_filter):
                // jangan tampilkan mentah, beri panduan + tombol nyalakan.
                view.evaluateJavascript(
                        "(document.body?document.body.innerText:'').slice(0,400)",
                        value -> {
                            if (value != null && (value.contains("RFC1918")
                                    || value.contains("Rejected request"))) {
                                showWebUiGuide("LuCI menolak " + prefs.connectionBadge()
                                        + ". Nyalakan Web UI di bawah.");
                            }
                        });
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request.isForMainFrame()) {
                    showError("STB tidak terjangkau • " + prefs.connectionBadge());
                }
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                String url = error.getUrl();
                String presented = fingerprintOf(error.getCertificate());
                boolean isStb = WebUiUrls.sameHost(url, prefs.address());
                CertDecision.Decision decision = CertDecision.decide(
                        isStb, prefs.certFingerprint(prefs.address()), presented);
                switch (decision) {
                    case ACCEPT_STORED:
                        handler.proceed();
                        break;
                    case REJECT_OTHER_HOST:
                        handler.cancel();
                        showError("Sertifikat bukan milik STB.");
                        break;
                    default: // ASK_USER
                        new AlertDialog.Builder(WebUiActivity.this)
                                .setTitle("Sertifikat LuCI")
                                .setMessage(prefs.address() + "\n" + presented)
                                .setCancelable(false)
                                .setPositiveButton("Terima", (d, w) -> {
                                    prefs.saveCertFingerprint(prefs.address(), presented);
                                    handler.proceed();
                                })
                                .setNegativeButton("Batal", (d, w) -> {
                                    handler.cancel();
                                    showError("Sertifikat ditolak.");
                                })
                                .show();
                }
            }
        });
    }

    /** Fingerprint SHA256 sertifikat; cadangan dari data sertifikat
     *  bila API X509 tidak tersedia di Android lama. */
    private String fingerprintOf(SslCertificate cert) {
        try {
            X509Certificate x509 = cert.getX509Certificate();
            if (x509 != null) {
                byte[] digest = MessageDigest.getInstance("SHA-256").digest(x509.getEncoded());
                StringBuilder b = new StringBuilder("SHA256:");
                for (int i = 0; i < digest.length; i++) {
                    if (i > 0) b.append(':');
                    b.append(String.format("%02X", digest[i]));
                }
                return b.toString();
            }
        } catch (Exception ignored) {
            // lanjut ke cadangan di bawah
        }
        try {
            String raw = cert.getIssuedTo().getDName() + "|" + cert.getIssuedBy().getDName()
                    + "|" + cert.getValidNotBeforeDate() + "|" + cert.getValidNotAfterDate();
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder("SHA256(data):");
            for (byte v : digest) b.append(String.format("%02X", v));
            return b.toString();
        } catch (Exception e) {
            return "tidak terbaca";
        }
    }

    private void start() {
        started = true;
        host = prefs.address();
        lastConfig = host + "|" + prefs.webPort() + "|" + prefs.webHttps();
        if (prefs.termfileMode()) {
            // Cache lokal termfile: halaman nonaktif langsung,
            // WebView tidak memuat LuCI; status agen memverifikasi
            // di latar (agen sumber kebenaran).
            showTermfilePage(null);
            syncModeInBackground();
            return;
        }
        if (host == null || host.trim().isEmpty()
                || !AddressCheck.checkAny(host).valid()) {
            showError("Alamat STB kosong.");
            return;
        }
        checkThenLoad(WebUiUrls.luci(host, prefs.webHttps(), prefs.webPort()));
    }

    private void load(String url) {
        if (prefs.termfileMode()) {
            Ui.stopBusy(busyChip);
            showTermfilePage(null);
            return;
        }
        String h = prefs.address();
        if (h == null || h.trim().isEmpty() || !AddressCheck.checkAny(h).valid()) {
            Ui.stopBusy(busyChip);
            showError("Alamat STB kosong.");
            return;
        }
        checkThenLoad(url);
    }

    /** Cek status agen dulu (SSH exec): Web UI LuCI utama nyala?
     *  Bila belum, panduan + tombol nyalakan (webui_on), bukan
     *  halaman Forbidden mentah. Status gagal (mis. saklar OFF):
     *  tetap coba muat LuCI utama langsung. */
    /** v4.1: mode Jauh tertanam, WebView tidak bisa proxy SOCKS,
     *  jadi LuCI dimuat lewat forwarder 127.0.0.1 -> tunnel. */
    private String embeddedUrl(String url) {
        if (prefs.localMode() || !prefs.tsEmbedded() || url == null)
            return url;
        String h = prefs.address();
        int fp = TsEmbedded.forward(this, prefs, h, prefs.webPort());
        if (fp <= 0) return url;
        return url.replaceFirst("^(https?://)[^/]+",
                "$1127.0.0.1:" + fp);
    }

    private void checkThenLoad(String rawUrl) {
        final String url = embeddedUrl(rawUrl);
        pendingUrl = url;
        if (prefs.termfileMode()) {
            showTermfilePage(null);
            return;
        }
        hideError();
        // Progress jujur langsung tampil, termasuk selama cek SSH.
        progress.setIndeterminate(true);
        progress.setVisibility(View.VISIBLE);
        if (!prefs.configured() || webUiConfirmed) {
            progress.setIndeterminate(false);
            progress.setProgress(5);
            web.loadUrl(url);
            if (prefs.configured() && lastStatusData == null)
                fetchShortcutsInBackground();
            return;
        }
        exec.execute(() -> {
            AgentClient.Outcome o = AgentClient.send(
                    prefs.agentConfig(), prefs.agentKey(), Protocol.CMD_STATUS, null);
            uiPost(() -> {
                if (o.ok()) {
                    // Agen sumber kebenaran mode akses.
                    prefs.setAccessMode(AccessMode.syncFromStatus(
                            prefs.accessMode(), o.resp.data));
                    if (prefs.termfileMode()) {
                        showTermfilePage(null);
                        return;
                    }
                    updateShortcuts(o.resp.data);
                    Boolean en = Protocol.bool(o.resp.data, "webui_enabled");
                    long port = Protocol.lng(o.resp.data, "webui_port", -1);
                    if (en == null) {
                        showWebUiGuide("Agen lama. Perbarui agen.");
                        return;
                    }
                    Boolean listening = Protocol.bool(o.resp.data, "webui_listening");
                    if (en && listening != null && !listening) {
                        String werr = Protocol.str(o.resp.data, "webui_error");
                        showWebUiGuide("Web UI gagal di port "
                                + (port > 0 ? port : prefs.webPort())
                                + (werr == null || werr.isEmpty() ? "" : ": " + werr));
                        return;
                    }
                    if (en) webUiConfirmed = true;
                    if (!en && prefs.localMode()) {
                        // webui_enabled agen soal jalur Jauh/Tailscale;
                        // LuCI LAN rumah tetap dimuat langsung.
                        webUiConfirmed = true;
                    } else if (!en) {
                        showWebUiGuide("Web UI nonaktif • " + prefs.connectionBadge());
                        return;
                    }
                }
                progress.setIndeterminate(false);
                progress.setProgress(5);
                web.loadUrl(url);
            });
        });
    }

    /** Ambil status hanya untuk chip/path (halaman sudah dimuat,
     *  tidak menghalangi). Gagal = chip layanan tetap sembunyi. */
    private void fetchShortcutsInBackground() {
        exec.execute(() -> {
            AgentClient.Outcome o = AgentClient.send(
                    prefs.agentConfig(), prefs.agentKey(), Protocol.CMD_STATUS, null);
            if (o.ok()) uiPost(() -> {
                prefs.setAccessMode(AccessMode.syncFromStatus(
                        prefs.accessMode(), o.resp.data));
                if (prefs.termfileMode()) {
                    showTermfilePage(null);
                    return;
                }
                updateShortcuts(o.resp.data);
            });
        });
    }

    /** Verifikasi mode ke agen di latar saat halaman nonaktif
     *  termfile tampil. Agen bilang webui -> halaman LuCI dibuka;
     *  agen bilang termfile -> tetap nonaktif; status gagal ->
     *  tetap nonaktif menurut cache lokal + keterangan jujur
     *  (tidak menebak LuCI nyala). */
    private void syncModeInBackground() {
        if (!prefs.configured()) {
            if (modeStatusText != null)
                modeStatusText.setText("Belum diatur.");
            return;
        }
        exec.execute(() -> {
            AgentClient.Outcome o = AgentClient.send(
                    prefs.agentConfig(), prefs.agentKey(), Protocol.CMD_STATUS, null);
            uiPost(() -> {
                if (o.ok()) {
                    prefs.setAccessMode(AccessMode.syncFromStatus(
                            prefs.accessMode(), o.resp.data));
                    if (!prefs.termfileMode()) {
                        hideTermfilePage();
                        webUiConfirmed = false;
                        String h = prefs.address();
                        if (h != null && AddressCheck.checkAny(h).valid())
                            checkThenLoad(WebUiUrls.luci(h,
                                    prefs.webHttps(), prefs.webPort()));
                    } else if (modeStatusText != null) {
                        modeStatusText.setText("Mode Terminal + File aktif.");
                    }
                } else if (modeStatusText != null) {
                    modeStatusText.setText(o.friendly);
                }
            });
        });
    }

    private void showTermfilePage(String note) {
        termfileShown = true;
        webUiConfirmed = false;
        if (web != null) {
            web.stopLoading();
            // Kosongkan halaman LuCI lama agar tidak tampil basi.
            web.loadUrl("about:blank");
        }
        progress.setIndeterminate(false);
        progress.setVisibility(View.INVISIBLE);
        errorBox.setVisibility(View.GONE);
        autoLoginText.setVisibility(View.GONE);
        titleText.setText("Web UI nonaktif");
        if (note != null && modeStatusText != null)
            modeStatusText.setText(note);
        setChipsEnabled(false);
        modeBox.setVisibility(View.VISIBLE);
    }

    private void hideTermfilePage() {
        termfileShown = false;
        modeBox.setVisibility(View.GONE);
        titleText.setText("Web UI");
        setChipsEnabled(true);
    }

    /** Chip jalan pintas + muat ulang/desktop/zoom nonaktif di
     *  mode termfile (terlihat redup, tidak membuka apa pun). */
    private void setChipsEnabled(boolean enabled) {
        if (chipsRow == null) return;
        for (int i = 0; i < chipsRow.getChildCount(); i++) {
            View child = chipsRow.getChildAt(i);
            child.setEnabled(enabled);
            child.setAlpha(enabled ? 1f : 0.45f);
        }
    }

    /** Tombol ganti mode di halaman nonaktif: kirim mode_webui
     *  ke agen (spinner + jujur gagal), berhasil -> LuCI dimuat. */
    private void switchToWebUiMode() {
        ModeSwitchUi.sendMode(this, prefs, exec, switchModeButton,
                AccessMode.WEBUI, mode -> {
                    hideTermfilePage();
                    webUiConfirmed = false;
                    String h = prefs.address();
                    if (h != null && AddressCheck.checkAny(h).valid())
                        checkThenLoad(pendingUrl != null ? pendingUrl
                                : WebUiUrls.luci(h, prefs.webHttps(),
                                        prefs.webPort()));
                }, (message, ok) -> {
                    if (modeStatusText != null) {
                        modeStatusText.setText(message);
                        modeStatusText.setTextColor(
                                ok ? 0xFF5EEAD4 : 0xFFFCA5A5);
                    }
                });
    }

    private void uiPost(Runnable r) { runOnUiThread(r); }

    private void showWebUiGuide(String message) {
        progress.setIndeterminate(false);
        Ui.stopBusy(busyChip);
        errorText.setText(message);
        enableButton.setVisibility(View.VISIBLE);
        errorBox.setVisibility(View.VISIBLE);
        progress.setVisibility(View.INVISIBLE);
    }

    private void enableWebUi() {
        if (prefs.termfileMode()) {
            // webui_on tidak pernah dikirim di mode termfile.
            showTermfilePage(null);
            return;
        }
        Ui.startBusy(enableButton, "Sedang menyalakan Web UI…");
        exec.execute(() -> {
            AgentClient.Outcome o = AgentClient.send(
                    prefs.agentConfig(), prefs.agentKey(), Protocol.CMD_WEBUI_ON, null);
            uiPost(() -> {
                if (o.ok()) {
                    webUiConfirmed = true;
                    Ui.stopBusy(enableButton, "Web UI aktif");
                    Toast.makeText(this, "Web UI aktif.",
                            Toast.LENGTH_LONG).show();
                    progress.setIndeterminate(true);
                    progress.setVisibility(View.VISIBLE);
                    errorBox.postDelayed(() -> {
                        hideError();
                        progress.setIndeterminate(false);
                        progress.setProgress(5);
                        if (pendingUrl != null) web.loadUrl(pendingUrl);
                    }, 500);
                } else if ("mode_termfile".equals(o.errorKind)) {
                    // Agen menegaskan termfile: sinkronkan + halaman
                    // nonaktif, bukan panduan webui_on berulang.
                    prefs.setAccessMode(AccessMode.TERMFILE);
                    Ui.stopBusy(enableButton);
                    showTermfilePage(o.friendly);
                } else {
                    Ui.stopBusy(enableButton, "Gagal");
                    errorText.setText("Gagal: " + o.friendly);
                }
            });
        });
    }

    private void showError(String message) {
        if (termfileShown) return; // halaman nonaktif yang tampil
        progress.setIndeterminate(false);
        Ui.stopBusy(busyChip, "Gagal");
        Ui.stopBusy(retryButton);
        if (enableButton != null) enableButton.setVisibility(View.GONE);
        errorText.setText(message);
        errorBox.setVisibility(View.VISIBLE);
        progress.setVisibility(View.INVISIBLE);
    }

    private void hideError() {
        errorBox.setVisibility(View.GONE);
    }
}
