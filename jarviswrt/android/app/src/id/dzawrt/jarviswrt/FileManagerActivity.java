package id.dzawrt.jarviswrt;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.os.Build;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import android.graphics.Bitmap;
import android.net.Uri;
import android.net.http.SslCertificate;
import android.net.http.SslError;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Tab File Manager dwimode (v2.4):
 *  - Mode webui: Tiny File Manager di STB dibuka di dalam aplikasi
 *    (perilaku v2.3 persis). Pengaturan menyatu di tab ini: URL bisa
 *    diisi manual atau dideteksi otomatis dari status agen (tinyfm
 *    port/path), disimpan di prefs, sesi login dipertahankan lewat
 *    cookies, login otomatis semua halaman.
 *  - Mode termfile (Hanya Terminal + File): LuCI/TinyFM mati dari
 *    Tailscale, jadi File Manager NATIVE lewat perintah file_*
 *    whitelist agen via SSH (daftar/unduh chunk/unggah chunk/
 *    folder baru/hapus). Tidak ada halaman web, login otomatis
 *    tidak relevan di mode ini.
 *  Agen sumber kebenaran mode: status agen menyinkronkan tampilan. */
public class FileManagerActivity extends Activity {
    private static final int REQ_FILE_CHOOSER = 41;
    private static final int REQ_UPLOAD_PICKER = 42;

    private Prefs prefs;
    private WebView web;
    private ProgressBar progress;
    private EditText urlField;
    private TextView statusText, titleText, errorText;
    private LinearLayout errorBox;
    private Button detectButton, saveButton, retryButton, backButton, reloadButton;
    private Button gearButton;
    private LinearLayout setupCard;
    private TextView noticeText;
    private int noticeToken = 0;
    private boolean pageFailed = false;
    // v2.3: kartu alamat sembunyi otomatis sesudah tersimpan/
    // terhubung (isi file tampil penuh), gear membukanya lagi.
    private final SetupCardLogic setupLogic = new SetupCardLogic();
    private Button busyButton;
    private String pendingUrl;
    private ValueCallback<Uri[]> fileCallback;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private boolean started = false;
    private WebAutoLogin autoLogin;
    // Dwimode v2.4
    private LinearLayout webContainer, nativeContainer;
    private TextView subtitleText;
    private String shownMode = null;
    private boolean nativeMode = false;
    // Native termfile
    private String nativePath = NativeFiles.START_PATH;
    private String nativeParent = null;
    private NativeFiles.Listing nativeListing;
    private TextView nativePathText, nativeStatusText;
    private LinearLayout nativeList;
    private ProgressBar nativeProgress;
    private Button nativeUpButton, nativeRefreshButton, nativeUploadButton,
            nativeMkdirButton, nativeCancelButton, nativeModeButton;
    private volatile boolean nativeBusy = false;
    private volatile boolean transferCancel = false;
    private int nativeGeneration = 0;
    private String lastActiveAddress = "";

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = new Prefs(this);
        TsEmbedded.init(this, prefs);
        buildUi();
        PinGate.require(this, prefs, "File Manager terkunci", this::start);
    }

    @Override
    protected void onPause() {
        CookieManager.getInstance().flush(); // sesi login TinyFM dipertahankan
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (started && !nativeBusy) {
            // Mode akses/koneksi bisa diganti di Remote/Pengaturan.
            boolean addressChanged =
                    !prefs.activeAddress().equals(lastActiveAddress);
            if (prefs.termfileMode() != nativeMode) {
                applyModeView(prefs.accessMode());
            } else if (addressChanged) {
                // Alamat aktif berubah: muat ulang sisi yang tampil
                // dari alamat baru, jangan tertinggal di alamat lama.
                shownMode = null;
                nativeListing = null;
                applyModeView(prefs.accessMode());
            }
            syncModeInBackground();
        }
    }

    @Override
    protected void onDestroy() {
        transferCancel = true;
        if (web != null) web.destroy();
        exec.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (nativeMode) {
            if (nativeBusy) {
                Toast.makeText(this,
                        "Transfer/daftar file sedang berjalan. "
                        + "Tekan Batal dulu bila mau berhenti.",
                        Toast.LENGTH_LONG).show();
            } else if (nativeParent != null) {
                loadNative(nativeParent);
            } else {
                super.onBackPressed();
            }
            return;
        }
        if (web != null && BackNav.decide(web.canGoBack()) == BackNav.Action.WEBVIEW_BACK) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_UPLOAD_PICKER) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null)
                confirmUpload(data.getData());
            return;
        }
        if (requestCode == REQ_FILE_CHOOSER && fileCallback != null) {
            Uri[] result = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null)
                result = new Uri[]{data.getData()};
            fileCallback.onReceiveValue(result);
            fileCallback = null;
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
        bar.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 2));
        ImageViewHolder.addLogo(this, bar);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titleText = Ui.text(this, "File Manager", 17, Ui.TEXT, true);
        titleText.setSingleLine(true);
        titles.addView(titleText);
        subtitleText = Ui.text(this, prefs.connectionBadge(),
                12, Ui.MUTED, false);
        titles.addView(subtitleText);
        bar.addView(titles, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar);

        // Konten dwimode: webContainer (TinyFM, mode webui) dan
        // nativeContainer (file native, mode termfile).
        webContainer = new LinearLayout(this);
        webContainer.setOrientation(LinearLayout.VERTICAL);
        nativeContainer = new LinearLayout(this);
        nativeContainer.setOrientation(LinearLayout.VERTICAL);
        nativeContainer.setVisibility(View.GONE);
        FrameLayout content = new FrameLayout(this);
        content.addView(webContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        content.addView(nativeContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        buildNativeUi(nativeContainer);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setVisibility(View.INVISIBLE);
        webContainer.addView(progress, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 3)));

        // Pengaturan menyatu di tab ini, tetapi SEMBUNYI otomatis
        // sesudah alamat tersimpan/terhubung (v2.3): isi file tampil
        // penuh, tombol gear Pengaturan membukanya lagi bila perlu.
        LinearLayout setup = Ui.card(this);
        setupCard = setup;
        setup.addView(Ui.text(this, "TinyFM", 15, Ui.TEXT, true));
        statusText = Ui.text(this, "URL TinyFM",
                12.5f, Ui.MUTED, false);
        statusText.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 6));
        setup.addView(statusText);
        urlField = new EditText(this);
        urlField.setHint("URL TinyFM");
        urlField.setTextColor(Ui.TEXT);
        urlField.setHintTextColor(Ui.MUTED);
        urlField.setTextSize(14.5f);
        urlField.setSingleLine(true);
        urlField.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        urlField.setBackground(Ui.rounded(0xFF0F1B36, 12, this));
        urlField.setPadding(Ui.dp(this, 12), Ui.dp(this, 10),
                Ui.dp(this, 12), Ui.dp(this, 10));
        setup.addView(urlField, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout setupButtons = new LinearLayout(this);
        setupButtons.setOrientation(LinearLayout.HORIZONTAL);
        setupButtons.setPadding(0, Ui.dp(this, 8), 0, 0);
        saveButton = Ui.serviceButton(this, Icons.SAVE, "Simpan", Ui.GREEN);
        saveButton.setOnClickListener(v -> saveManualUrl());
        detectButton = Ui.serviceButton(this, Icons.SEARCH, "Deteksi otomatis", Ui.BLUE);
        detectButton.setOnClickListener(v -> detect(true));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        blp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
        saveButton.setLayoutParams(blp);
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        blp2.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
        detectButton.setLayoutParams(blp2);
        setupButtons.addView(saveButton);
        setupButtons.addView(detectButton);
        setup.addView(setupButtons);
        webContainer.addView(setup);
        // Keterangan status singkat di luar kartu: hanya tampil
        // sebentar bila kartu sembunyi, tidak memakan ruang tetap.
        noticeText = Ui.text(this, "", 12.5f, 0xFF93C5FD, true);
        noticeText.setPadding(Ui.dp(this, 12), Ui.dp(this, 2),
                Ui.dp(this, 12), Ui.dp(this, 4));
        noticeText.setVisibility(View.GONE);
        webContainer.addView(noticeText);
        autoLogin = new WebAutoLogin(prefs, message -> runOnUiThread(
                () -> setStatus(message)));

        // Navigasi halaman.
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setPadding(Ui.dp(this, 10), Ui.dp(this, 2), Ui.dp(this, 10), Ui.dp(this, 6));
        backButton = Ui.slimChip(this, Icons.BACK, "Kembali", Ui.CARD_STROKE);
        backButton.setOnClickListener(v -> {
            if (web.canGoBack()) {
                busyButton = backButton;
                Ui.startBusy(backButton, "Sedang kembali…");
                web.goBack();
            } else {
                Toast.makeText(this, "Halaman pertama.",
                        Toast.LENGTH_SHORT).show();
            }
        });
        reloadButton = Ui.slimChip(this, Icons.REFRESH, "Muat ulang", Ui.CARD_STROKE);
        reloadButton.setOnClickListener(v -> {
            busyButton = reloadButton;
            Ui.startBusy(reloadButton, "Sedang memuat ulang…");
            hideError();
            if (pendingUrl != null && web.getUrl() == null) web.loadUrl(pendingUrl);
            else web.reload();
        });
        nav.addView(backButton);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.setMargins(Ui.dp(this, 6), 0, 0, 0);
        reloadButton.setLayoutParams(nlp);
        nav.addView(reloadButton);
        // Gear kecil: buka/tutup kartu pengaturan alamat.
        gearButton = Ui.slimChip(this, Icons.GEAR, "Setting", Ui.CARD_STROKE);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.setMargins(Ui.dp(this, 6), 0, 0, 0);
        gearButton.setLayoutParams(glp);
        gearButton.setOnClickListener(v -> {
            setupLogic.toggleGear();
            applySetupVisibility();
        });
        nav.addView(gearButton);
        webContainer.addView(nav);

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
        errorText = Ui.text(this, "", 15.5f, Ui.TEXT, false);
        errorText.setGravity(Gravity.CENTER);
        errorBox.addView(errorText);
        retryButton = Ui.iconButton(this, Icons.REFRESH, "Coba lagi", Ui.BLUE);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(0, Ui.dp(this, 16), 0, 0);
        retryButton.setLayoutParams(rlp);
        retryButton.setOnClickListener(v -> {
            busyButton = retryButton;
            Ui.startBusy(retryButton, "Sedang memuat ulang…");
            hideError();
            if (pendingUrl != null) load(pendingUrl); else web.reload();
        });
        errorBox.addView(retryButton);
        frame.addView(errorBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        webContainer.addView(frame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(Tabs.bar(this, Tabs.FILE));
        setContentView(root);
        setupWebView();
    }

    /** Logo folder kecil di kepala tab (dipisah agar buildUi ringkas). */
    private static final class ImageViewHolder {
        static void addLogo(Activity act, LinearLayout bar) {
            android.widget.ImageView logo = new android.widget.ImageView(act);
            logo.setImageDrawable(Icons.drawable(Icons.FOLDER,
                    android.graphics.Color.WHITE, Ui.dp(act, 26)));
            logo.setBackground(Ui.rounded(Ui.PINK, 12, act));
            logo.setPadding(Ui.dp(act, 7), Ui.dp(act, 7), Ui.dp(act, 7), Ui.dp(act, 7));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    Ui.dp(act, 42), Ui.dp(act, 42));
            lp.setMargins(0, 0, Ui.dp(act, 10), 0);
            logo.setLayoutParams(lp);
            bar.addView(logo);
        }
    }

    /** Terapkan tampil/sembunyi kartu alamat dari SetupCardLogic. */
    private void applySetupVisibility() {
        setupCard.setVisibility(setupLogic.cardVisible()
                ? View.VISIBLE : View.GONE);
        if (setupLogic.cardVisible()) noticeText.setVisibility(View.GONE);
    }

    /** Keterangan status: di dalam kartu; bila kartu sembunyi,
     *  tampil sebagai baris singkat sebentar saja lalu hilang. */
    private void setStatus(String message) { setStatus(message, message); }

    private void setStatus(String message, String notice) {
        if (nativeMode) return; // keterangan TinyFM tidak tampil di native
        statusText.setText(message);
        if (setupLogic.noticeOutsideCard()) {
            noticeText.setText(notice);
            noticeText.setVisibility(View.VISIBLE);
            int token = ++noticeToken;
            long shownAt = System.currentTimeMillis();
            noticeText.postDelayed(() -> {
                if (token == noticeToken && SetupCardLogic.noticeExpired(
                        shownAt, System.currentTimeMillis()))
                    noticeText.setVisibility(View.GONE);
            }, SetupCardLogic.NOTICE_MS);
        } else {
            noticeText.setVisibility(View.GONE);
        }
    }

    private void start() {
        started = true;
        // Tampilan awal dari cache lokal, lalu status agen
        // memverifikasi (agen sumber kebenaran).
        syncModeInBackground();
        applyModeView(prefs.accessMode());
    }

    /** Tampilkan sisi yang sesuai mode: native termfile atau
     *  TinyFM webui. Pindah sisi membatalkan operasi sisi lama. */
    private void applyModeView(String mode) {
        String normalized = AccessMode.normalize(mode);
        if (normalized.equals(shownMode)) return;
        shownMode = normalized;
        nativeMode = AccessMode.isTermfile(normalized);
        nativeGeneration++; // callback native lama jadi basi
        transferCancel = true;
        if (nativeMode) {
            webContainer.setVisibility(View.GONE);
            nativeContainer.setVisibility(View.VISIBLE);
            titleText.setText("File Manager");
            lastActiveAddress = prefs.activeAddress();
            subtitleText.setText("Native • " + prefs.connectionBadge());
            if (web != null) {
                web.stopLoading();
                web.loadUrl("about:blank");
            }
            nativeBusy = false;
            transferCancel = false;
            if (nativeListing == null) {
                nativePath = NativeFiles.START_PATH;
                loadNative(NativeFiles.START_PATH);
            } else {
                renderNative();
            }
        } else {
            nativeContainer.setVisibility(View.GONE);
            webContainer.setVisibility(View.VISIBLE);
            titleText.setText("File Manager");
            subtitleText.setText(prefs.connectionBadge());
            startWeb();
        }
    }

    /** Sinkronkan mode dari status agen di latar. Berbeda dari
     *  tampilan -> pindah sisi dengan keterangan jujur. Status
     *  gagal -> tampilan cache lokal dipertahankan. */
    private void syncModeInBackground() {
        if (!prefs.configured()) return;
        exec.execute(() -> {
            AgentClient.Outcome o = AgentClient.send(
                    prefs.agentConfig(), prefs.agentKey(),
                    Protocol.CMD_STATUS, null);
            if (!o.ok()) return;
            runOnUiThread(() -> {
                String before = prefs.accessMode();
                prefs.setAccessMode(AccessMode.syncFromStatus(
                        before, o.resp.data));
                if (!prefs.accessMode().equals(before))
                    applyModeView(prefs.accessMode());
            });
        });
    }

    private void startWeb() {
        lastActiveAddress = prefs.activeAddress();
        String saved = prefs.fileManagerUrl();
        String rewritten = WebUiUrls.rewriteHostToActive(saved,
                prefs.localAddress(), prefs.remoteAddress(),
                prefs.activeAddress());
        if (rewritten != null) {
            saved = rewritten;
            prefs.setFileManagerUrl(saved);
        }
        setupLogic.onStart(saved != null && !saved.trim().isEmpty());
        applySetupVisibility();
        if (saved != null && !saved.trim().isEmpty()) {
            String migrated = WebUiUrls.migrateFileManagerUrl(saved,
                    prefs.address(), prefs.webHttps(), prefs.webPort(), null);
            if (migrated != null) {
                saved = migrated;
                prefs.setFileManagerUrl(saved);
                setStatus("Alamat diperbarui.", "Alamat diperbarui.");
            } else {
                setStatus("Alamat tersimpan.", "Alamat tersimpan.");
            }
            urlField.setText(saved);
            load(saved);
        } else {
            showInfo("Mencari TinyFM…");
            if (prefs.configured()) detect(false);
            else setStatus("Atur koneksi dulu.");
        }
    }

    private void saveManualUrl() {
        String url = WebUiUrls.normalizeManualUrl(
                urlField.getText().toString(), prefs.address());
        if (url == null) {
            Toast.makeText(this, "URL tidak terbaca.",
                    Toast.LENGTH_LONG).show();
            setupLogic.onSetupProblem();
            applySetupVisibility();
            urlField.requestFocus();
            return;
        }
        busyButton = saveButton;
        Ui.startBusy(saveButton, "Sedang membuka\u2026");
        prefs.setFileManagerUrl(url);
        urlField.setText(url);
        setupLogic.onSaved();
        applySetupVisibility();
        setStatus("Alamat tersimpan.", "Alamat tersimpan.");
        load(url);
    }

    /** Deteksi otomatis: cari dulu di mana Tiny File Manager
     *  berada (pindai agen + probe jalur berurutan), baru link
     *  mengikuti lokasi yang ketemu. */
    private void detect(boolean manual) {
        if (!prefs.configured()) {
            String msg = "Atur koneksi + password SSH dulu.";
            setupLogic.onSetupProblem();
            applySetupVisibility();
            setStatus(msg);
            if (manual) Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            return;
        }
        busyButton = detectButton;
        Ui.startBusy(detectButton, "Sedang mendeteksi\u2026");
        setStatus("Mencari TinyFM\u2026");
        progress.setIndeterminate(true);
        progress.setVisibility(View.VISIBLE);
        exec.execute(() -> {
            AgentClient.Outcome o = AgentClient.send(
                    prefs.agentConfig(), prefs.agentKey(), Protocol.CMD_STATUS, null);
            // Deteksi jalur TinyFM berurutan (latar belakang):
            // jalur terdeteksi agen dulu (mis. admin/Nas/tinyfm),
            // lalu kandidat dikenal. Jangan anggap tidak terpasang
            // hanya karena admin/system/tinyfm tidak ada.
            String foundPath = null;
            java.util.List<String> tried = new java.util.ArrayList<>();
            Services.TinyFm tinyBg = null;
            if (o.ok() && !AccessMode.isTermfile(
                    AccessMode.fromData(o.resp.data))) {
                tinyBg = Services.parseTinyFm(o.resp.data);
                java.util.Map<String, String> paths =
                        WebUiUrls.parseLuciPaths(o.resp.data);
                String agentPath = tinyBg.luciDetected
                        ? tinyBg.luciPath : paths.get("tinyfm");
                // parseLuciPaths tidak membawa flag detected; hanya
                // percaya sebagai "terdeteksi" bila tinyfm bilang
                // begitu. Selain itu ia kandidat pertama yang
                // tetap harus dibuktikan probe.
                if (tinyBg.luciDetected) {
                    foundPath = tinyBg.luciPath;
                    tried.add(foundPath);
                } else {
                    for (String cand : WebUiUrls.tinyFmCandidatePaths(
                            agentPath)) {
                        tried.add(cand);
                        if (probeTinyFmPath(cand)) {
                            foundPath = cand;
                            break;
                        }
                    }
                }
            }
            final String found = foundPath;
            final java.util.List<String> triedFinal = tried;
            final Services.TinyFm tinyFinal = tinyBg;
            runOnUiThread(() -> {
                progress.setIndeterminate(false);
                progress.setVisibility(View.INVISIBLE);
                if (!o.ok()) {
                    Ui.stopBusy(detectButton, "Gagal \u2014 coba lagi");
                    setupLogic.onSetupProblem();
                    applySetupVisibility();
                    setStatus("Gagal: " + o.friendly);
                    return;
                }
                prefs.setAccessMode(AccessMode.syncFromStatus(
                        prefs.accessMode(), o.resp.data));
                if (prefs.termfileMode()) {
                    applyModeView(AccessMode.TERMFILE);
                    return;
                }
                Services.TinyFm tiny = tinyFinal != null
                        ? tinyFinal : Services.parseTinyFm(o.resp.data);
                if (found == null) {
                    Ui.stopBusy(detectButton, "Tidak ketemu");
                    setupLogic.onSetupProblem();
                    applySetupVisibility();
                    String msg = "TinyFM tidak ketemu. Dicoba: "
                            + joinPaths(triedFinal);
                    setStatus(msg);
                    showInfo(msg);
                    return;
                }
                String url = WebUiUrls.base(prefs.address(),
                        prefs.webHttps(), prefs.webPort())
                        + "/cgi-bin/luci/" + found;
                prefs.setFileManagerUrl(url);
                urlField.setText(url);
                setupLogic.onSaved(); // kartu sembunyi otomatis
                applySetupVisibility();
                setStatus("Terdeteksi: " + found,
                        "Terdeteksi: " + found);
                Ui.stopBusy(detectButton, "Terdeteksi");
                load(url);
            });
        });
    }

    private static String joinPaths(java.util.List<String> paths) {
        StringBuilder sb = new StringBuilder();
        for (String s : paths) {
            if (sb.length() > 0) sb.append(", ");
            sb.append("/cgi-bin/luci/").append(s);
        }
        return sb.toString();
    }

    /** Probe satu jalur menu TinyFM di alamat aktif STB.
     *  Redirect login / 200 / auth challenge = jalur ada;
     *  404 = tidak ada, lanjut kandidat berikutnya. */
    private boolean probeTinyFmPath(String path) {
        java.net.HttpURLConnection c = null;
        try {
            String url = WebUiUrls.base(prefs.address(),
                    prefs.webHttps(), prefs.webPort())
                    + "/cgi-bin/luci/" + path;
            c = (java.net.HttpURLConnection)
                    new java.net.URL(url).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(3000);
            c.setReadTimeout(3000);
            c.setRequestMethod("GET");
            c.setRequestProperty("User-Agent", "JarvisWrt");
            return WebUiUrls.tinyFmPathExistsStatus(c.getResponseCode());
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private void load(String url) {
        if (nativeMode) return; // TinyFM tidak dimuat di termfile
        pendingUrl = url;
        pageFailed = false;
        hideError();
        progress.setIndeterminate(false);
        progress.setProgress(5);
        progress.setVisibility(View.VISIBLE);
        web.loadUrl(url);
    }

    private void showInfo(String message) {
        errorText.setText(message);
        retryButton.setVisibility(pendingUrl == null ? View.GONE : View.VISIBLE);
        errorBox.setVisibility(View.VISIBLE);
        progress.setVisibility(View.INVISIBLE);
    }

    private void showError(String message) {
        if (nativeMode) return;
        pageFailed = true;
        // Gagal terhubung: kartu alamat tampil lagi agar bisa
        // diperbaiki/dideteksi ulang, tidak perlu cari gear dulu.
        setupLogic.onLoadFailed();
        applySetupVisibility();
        Ui.stopBusy(busyButton, "Gagal");
        Ui.stopBusy(saveButton);
        errorText.setText(message);
        retryButton.setVisibility(View.VISIBLE);
        errorBox.setVisibility(View.VISIBLE);
        progress.setVisibility(View.INVISIBLE);
    }

    private void hideError() { errorBox.setVisibility(View.GONE); }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setSupportZoom(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setTextZoom(WebUiUrls.MOBILE_TEXT_ZOOM);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);

        // Unduh berkas dari TinyFM lewat DownloadManager (cookie sesi ikut).
        web.setDownloadListener((url, userAgent, contentDisposition, mimeType, length) -> {
            try {
                DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null) req.addRequestHeader("Cookie", cookie);
                req.setMimeType(mimeType);
                req.setNotificationVisibility(
                        DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                req.setDestinationInExternalPublicDir(
                        Environment.DIRECTORY_DOWNLOADS,
                        android.webkit.URLUtil.guessFileName(url, contentDisposition, mimeType));
                ((DownloadManager) getSystemService(DOWNLOAD_SERVICE)).enqueue(req);
                Toast.makeText(this, "Sedang mengunduh ke folder Download…",
                        Toast.LENGTH_LONG).show();
            } catch (RuntimeException e) {
                Toast.makeText(this, "Unduhan gagal dimulai: " + e.getMessage(),
                        Toast.LENGTH_LONG).show();
            }
        });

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

            @Override
            public boolean onShowFileChooser(WebView view,
                    ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                try {
                    startActivityForResult(
                            Intent.createChooser(intent, "Pilih berkas untuk diunggah"),
                            REQ_FILE_CHOOSER);
                } catch (RuntimeException e) {
                    fileCallback = null;
                    Toast.makeText(FileManagerActivity.this,
                            "Pemilih berkas tidak tersedia di HP ini.",
                            Toast.LENGTH_LONG).show();
                    return false;
                }
                return true;
            }
        });

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (WebUiUrls.isHttp(url)) {
                    view.loadUrl(url); // tetap di dalam aplikasi
                } else {
                    Toast.makeText(FileManagerActivity.this,
                            "Tautan non-web tidak dibuka: " + url, Toast.LENGTH_LONG).show();
                }
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                pageFailed = false;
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
                if (nativeMode) return;
                // Terhubung: kartu alamat sembunyi (kecuali dibuka
                // sendiri lewat gear). Galat main-frame yang baru
                // terjadi tidak boleh tertutup onPageFinished susulan.
                if (!pageFailed) {
                    setupLogic.onLoadOk();
                    applySetupVisibility();
                }
                Ui.stopBusy(busyButton, "Terbuka");
                Ui.stopBusy(saveButton, "Terbuka");
                Ui.stopBusy(retryButton);
                // Login otomatis (LuCI/TinyFM) + flush cookie sesi
                // bersama antar tab: tidak minta login berulang.
                autoLogin.onPageFinished(view, url);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request.isForMainFrame()) {
                    showError("TinyFM tidak terjangkau • "
                            + prefs.connectionBadge());
                }
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler,
                                           SslError error) {
                String presented = fingerprintOf(error.getCertificate());
                boolean isStb = WebUiUrls.sameHost(error.getUrl(), prefs.address());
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
                    default:
                        new AlertDialog.Builder(FileManagerActivity.this)
                                .setTitle("Sertifikat TinyFM")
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
            // lanjut ke cadangan
        }
        return "tidak terbaca";
    }

    // ============================================================
    // File Manager NATIVE mode termfile (v2.4)
    // Perintah file_* whitelist agen lewat SSH exec, chunk 48KB.
    // ============================================================

    private void buildNativeUi(LinearLayout container) {
        // Baris mode + ganti mode.
        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeRow.setGravity(Gravity.CENTER_VERTICAL);
        modeRow.setPadding(Ui.dp(this, 12), Ui.dp(this, 4),
                Ui.dp(this, 12), Ui.dp(this, 2));
        TextView modeInfo = Ui.text(this, "File native",
                12.5f, Ui.MUTED, false);
        modeRow.addView(modeInfo, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nativeModeButton = Ui.slimChip(this, Icons.GLOBE,
                "Web UI", Ui.CARD_STROKE);
        LinearLayout.LayoutParams mblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        mblp.setMargins(Ui.dp(this, 8), 0, 0, 0);
        nativeModeButton.setLayoutParams(mblp);
        nativeModeButton.setOnClickListener(v -> confirmSwitchToWebUi());
        modeRow.addView(nativeModeButton);
        container.addView(modeRow);

        // Path + Naik + Refresh.
        LinearLayout pathRow = new LinearLayout(this);
        pathRow.setOrientation(LinearLayout.HORIZONTAL);
        pathRow.setGravity(Gravity.CENTER_VERTICAL);
        pathRow.setPadding(Ui.dp(this, 12), Ui.dp(this, 6),
                Ui.dp(this, 12), Ui.dp(this, 2));
        nativePathText = Ui.text(this, NativeFiles.START_PATH, 15,
                0xFFBFDBFE, true);
        nativePathText.setTypeface(android.graphics.Typeface.MONOSPACE,
                android.graphics.Typeface.BOLD);
        nativePathText.setTextIsSelectable(true);
        pathRow.addView(nativePathText, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nativeUpButton = Ui.slimChip(this, Icons.UP, "Naik", Ui.BLUE);
        nativeUpButton.setOnClickListener(v -> {
            if (nativeParent != null) loadNative(nativeParent);
        });
        pathRow.addView(nativeUpButton);
        nativeRefreshButton = Ui.slimChip(this, Icons.REFRESH,
                "Refresh", Ui.CARD_STROKE);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(Ui.dp(this, 6), 0, 0, 0);
        nativeRefreshButton.setLayoutParams(rlp);
        nativeRefreshButton.setOnClickListener(v -> loadNative(nativePath));
        pathRow.addView(nativeRefreshButton);
        container.addView(pathRow);

        // Aksi: Unggah + Folder baru.
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(Ui.dp(this, 9), Ui.dp(this, 4),
                Ui.dp(this, 9), Ui.dp(this, 2));
        nativeUploadButton = Ui.serviceButton(this, Icons.UPLOAD,
                "Unggah berkas", Ui.GREEN);
        nativeUploadButton.setOnClickListener(v -> pickUploadFile());
        nativeMkdirButton = Ui.serviceButton(this, Icons.PLUS,
                "Folder baru", Ui.BLUE);
        nativeMkdirButton.setOnClickListener(v -> promptMkdir());
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        alp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
        nativeUploadButton.setLayoutParams(alp);
        LinearLayout.LayoutParams alp2 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        alp2.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
        nativeMkdirButton.setLayoutParams(alp2);
        actions.addView(nativeUploadButton);
        actions.addView(nativeMkdirButton);
        container.addView(actions);

        // Progres + status + Batal transfer.
        nativeProgress = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        nativeProgress.setMax(100);
        nativeProgress.setVisibility(View.GONE);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 8));
        plp.setMargins(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), 0);
        nativeProgress.setLayoutParams(plp);
        container.addView(nativeProgress);
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusRow.setPadding(Ui.dp(this, 14), Ui.dp(this, 6),
                Ui.dp(this, 14), Ui.dp(this, 2));
        nativeStatusText = Ui.text(this, "Siap.",
                12.5f, Ui.MUTED, true);
        statusRow.addView(nativeStatusText, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nativeCancelButton = Ui.slimChip(this, Icons.POWER,
                "Batal", Ui.RED);
        nativeCancelButton.setVisibility(View.GONE);
        nativeCancelButton.setOnClickListener(v -> {
            transferCancel = true;
            setNativeStatus("Membatalkan…", true);
        });
        statusRow.addView(nativeCancelButton);
        container.addView(statusRow);

        // Daftar berkas.
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        nativeList = new LinearLayout(this);
        nativeList.setOrientation(LinearLayout.VERTICAL);
        nativeList.setPadding(Ui.dp(this, 6), Ui.dp(this, 4),
                Ui.dp(this, 6), Ui.dp(this, 16));
        scroll.addView(nativeList);
        container.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private void setNativeStatus(String message, boolean ok) {
        if (nativeStatusText == null) return;
        nativeStatusText.setText(message);
        nativeStatusText.setTextColor(ok ? 0xFF93C5FD : 0xFFFCA5A5);
    }

    /** Kunci tombol native selama operasi; progres jujur tampil. */
    private void setNativeBusy(boolean busy, boolean cancellable) {
        nativeBusy = busy;
        Button[] buttons = {nativeUpButton, nativeRefreshButton,
                nativeUploadButton, nativeMkdirButton, nativeModeButton};
        for (Button b : buttons) {
            if (b == null) continue;
            b.setEnabled(!busy);
            b.setAlpha(busy ? 0.5f : 1f);
        }
        if (nativeUpButton != null && !busy)
            nativeUpButton.setEnabled(nativeParent != null);
        if (nativeProgress != null)
            nativeProgress.setVisibility(busy ? View.VISIBLE : View.GONE);
        if (nativeCancelButton != null)
            nativeCancelButton.setVisibility(
                    busy && cancellable ? View.VISIBLE : View.GONE);
    }

    private void nativeProgressPercent(int percent) {
        runOnUiThread(() -> {
            if (nativeProgress == null) return;
            if (percent < 0) {
                nativeProgress.setIndeterminate(true);
            } else {
                nativeProgress.setIndeterminate(false);
                nativeProgress.setProgress(percent);
            }
        });
    }

    /** Error mode_webui dari agen = mode sebenarnya webui:
     *  sinkronkan cache + pindah tampilan ke TinyFM. */
    private boolean handleNativeModeError(AgentClient.Outcome o) {
        if (o == null || !"mode_webui".equals(o.errorKind)) return false;
        prefs.setAccessMode(AccessMode.WEBUI);
        Toast.makeText(this, o.friendly, Toast.LENGTH_LONG).show();
        applyModeView(AccessMode.WEBUI);
        return true;
    }

    private boolean nativeConfiguredOrExplain() {
        if (prefs.configured()) return true;
        setNativeStatus("Belum diatur.", false);
        renderNativeMessage("Buka tab Setting.");
        return false;
    }

    private void loadNative(String path) {
        if (nativeBusy) return;
        String target = NativeFiles.normalizePath(path);
        if (!nativeConfiguredOrExplain()) return;
        final int gen = ++nativeGeneration;
        setNativeBusy(true, false);
        nativeProgress.setIndeterminate(true);
        setNativeStatus("Memuat daftar file " + target + " dari STB…", true);
        exec.execute(() -> {
            AgentClient.Outcome o = AgentClient.send(prefs.agentConfig(),
                    prefs.agentKey(), Protocol.CMD_FILE_LIST, null,
                    target, null, null);
            runOnUiThread(() -> {
                if (gen != nativeGeneration || !nativeMode) return;
                setNativeBusy(false, false);
                if (handleNativeModeError(o)) return;
                if (!o.ok()) {
                    setNativeStatus("Gagal memuat " + target + ": "
                            + o.friendly, false);
                    if (nativeListing == null)
                        renderNativeError(target, o.friendly);
                    return;
                }
                nativeListing = NativeFiles.parseListing(o.resp.data, target);
                nativePath = nativeListing.path;
                nativeParent = nativeListing.parent;
                renderNative();
                setNativeStatus(nativeListing.entries.size()
                        + " isi di " + nativePath
                        + (nativeListing.truncated
                                ? " (daftar dipotong agen)" : "")
                        + ".",
                        true);
            });
        });
    }

    private void renderNativeMessage(String message) {
        nativeList.removeAllViews();
        TextView t = Ui.text(this, message, 14.5f, Ui.MUTED, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(this, 20), Ui.dp(this, 28),
                Ui.dp(this, 20), Ui.dp(this, 20));
        nativeList.addView(t);
    }

    private void renderNativeError(String path, String message) {
        nativeList.removeAllViews();
        TextView t = Ui.text(this,
                "Tidak bisa memuat " + path + ".\n\n" + message,
                14.5f, Ui.TEXT, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(this, 20), Ui.dp(this, 28),
                Ui.dp(this, 20), Ui.dp(this, 12));
        nativeList.addView(t);
        Button retry = Ui.iconButton(this, Icons.REFRESH,
                "Coba lagi", Ui.BLUE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        retry.setLayoutParams(lp);
        retry.setOnClickListener(v -> loadNative(path));
        nativeList.addView(retry);
    }

    private void renderNative() {
        nativePathText.setText(nativePath);
        if (nativeUpButton != null) {
            nativeUpButton.setEnabled(!nativeBusy && nativeParent != null);
            nativeUpButton.setAlpha(nativeParent != null ? 1f : 0.45f);
        }
        nativeList.removeAllViews();
        if (nativeListing == null) {
            renderNativeMessage("Memuat daftar file…");
            return;
        }
        if (nativeListing.truncated) {
            TextView warn = Ui.text(this,
                    "Daftar dipotong agen: hanya "
                    + nativeListing.entries.size()
                    + " isi pertama yang ditampilkan.",
                    12.5f, 0xFFFBBF24, true);
            warn.setPadding(Ui.dp(this, 12), Ui.dp(this, 6),
                    Ui.dp(this, 12), Ui.dp(this, 6));
            nativeList.addView(warn);
        }
        if (nativeListing.entries.isEmpty()) {
            renderNativeMessage("Folder kosong.");
            // Pesan kosong mengganti daftar; path tetap tampil di atas.
            return;
        }
        for (NativeFiles.Entry entry : nativeListing.entries)
            nativeList.addView(nativeRow(entry));
    }

    private View nativeRow(NativeFiles.Entry entry) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.rounded(Ui.CARD, 14, this));
        row.setPadding(Ui.dp(this, 12), Ui.dp(this, 10),
                Ui.dp(this, 8), Ui.dp(this, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(this, 6), Ui.dp(this, 4),
                Ui.dp(this, 6), Ui.dp(this, 4));
        row.setLayoutParams(lp);
        row.setClickable(true);
        row.setFocusable(true);

        android.widget.ImageView icon = new android.widget.ImageView(this);
        icon.setImageDrawable(Icons.drawable(
                entry.isDir() ? Icons.FOLDER : Icons.FILE,
                android.graphics.Color.WHITE, Ui.dp(this, 22)));
        icon.setBackground(Ui.rounded(
                entry.isDir() ? Ui.BLUE : Ui.PINK, 10, this));
        icon.setPadding(Ui.dp(this, 6), Ui.dp(this, 6),
                Ui.dp(this, 6), Ui.dp(this, 6));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                Ui.dp(this, 38), Ui.dp(this, 38));
        ilp.setMargins(0, 0, Ui.dp(this, 10), 0);
        icon.setLayoutParams(ilp);
        row.addView(icon);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView name = Ui.text(this, entry.name, 15.5f, Ui.TEXT, true);
        texts.addView(name);
        texts.addView(Ui.text(this, entry.subText(), 12.5f, Ui.MUTED, false));
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        android.widget.ImageButton delete = new android.widget.ImageButton(this);
        delete.setImageDrawable(Icons.drawable(Icons.TRASH,
                android.graphics.Color.WHITE, Ui.dp(this, 18)));
        delete.setBackground(Ui.rounded(Ui.RED, 10, this));
        delete.setPadding(Ui.dp(this, 8), Ui.dp(this, 8),
                Ui.dp(this, 8), Ui.dp(this, 8));
        delete.setContentDescription("Hapus " + entry.name);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                Ui.dp(this, 40), Ui.dp(this, 40));
        dlp.setMargins(Ui.dp(this, 6), 0, 0, 0);
        delete.setLayoutParams(dlp);
        delete.setOnClickListener(v -> confirmDelete(entry));
        row.addView(delete);

        row.setOnClickListener(v -> {
            if (nativeBusy) return;
            String target = NativeFiles.joinPath(nativePath, entry.name);
            if (entry.isDir()) loadNative(target);
            else downloadNative(entry, target);
        });
        row.setOnLongClickListener(v -> {
            if (!nativeBusy) confirmDelete(entry);
            return true;
        });
        return row;
    }

    // --- unduh chunk ke folder Download HP ---
    private void downloadNative(NativeFiles.Entry entry, String path) {
        if (nativeBusy || !nativeConfiguredOrExplain()) return;
        final int gen = ++nativeGeneration;
        transferCancel = false;
        setNativeBusy(true, true);
        nativeProgress.setIndeterminate(false);
        nativeProgress.setProgress(0);
        setNativeStatus("Mengunduh " + entry.name + "…", true);
        exec.execute(() -> {
            Uri destUri = null;
            File destFile = null;
            OutputStream out = null;
            String savedName = entry.name;
            try {
                // Tujuan di folder Download HP.
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, entry.name);
                    String mime = mimeForName(entry.name);
                    if (mime != null)
                        values.put(MediaStore.Downloads.MIME_TYPE, mime);
                    values.put(MediaStore.Downloads.RELATIVE_PATH,
                            Environment.DIRECTORY_DOWNLOADS);
                    values.put(MediaStore.Downloads.IS_PENDING, 1);
                    destUri = getContentResolver().insert(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (destUri == null)
                        throw new IllegalStateException(
                                "folder Download HP tidak bisa ditulis");
                    savedName = displayNameOf(destUri, entry.name);
                    out = getContentResolver().openOutputStream(destUri);
                } else {
                    File dir = Environment.getExternalStoragePublicDirectory(
                            Environment.DIRECTORY_DOWNLOADS);
                    if (!dir.exists() && !dir.mkdirs())
                        throw new IllegalStateException(
                                "folder Download HP tidak bisa dibuat");
                    destFile = uniqueFile(dir, entry.name);
                    savedName = destFile.getName();
                    out = new FileOutputStream(destFile);
                }
                if (out == null)
                    throw new IllegalStateException(
                            "folder Download HP tidak bisa ditulis");

                long offset = 0;
                long total = entry.size;
                while (true) {
                    if (transferCancel || gen != nativeGeneration)
                        throw new TransferCancelled();
                    AgentClient.Outcome o = AgentClient.send(
                            prefs.agentConfig(), prefs.agentKey(),
                            Protocol.CMD_FILE_DOWNLOAD, null,
                            path, offset, null);
                    if (!o.ok()) {
                        if ("mode_webui".equals(o.errorKind)) {
                            final AgentClient.Outcome outcome = o;
                            runOnUiThread(() -> {
                                setNativeBusy(false, false);
                                handleNativeModeError(outcome);
                            });
                            deletePartialDownload(destUri, destFile);
                            return;
                        }
                        throw new IllegalStateException(o.friendly);
                    }
                    NativeFiles.Chunk chunk =
                            NativeFiles.parseChunk(o.resp.data, offset);
                    if (chunk.size >= 0) total = chunk.size;
                    out.write(chunk.data);
                    offset = chunk.nextOffset;
                    final long done = offset;
                    final long totalNow = total;
                    final String nameNow = savedName;
                    int pct = NativeFiles.percent(done, totalNow);
                    nativeProgressPercent(pct);
                    runOnUiThread(() -> setNativeStatus(
                            "Mengunduh " + nameNow + "… "
                            + NativeFiles.formatSize(done)
                            + (totalNow > 0
                                    ? " dari " + NativeFiles.formatSize(totalNow)
                                            + " (" + NativeFiles.percent(done, totalNow) + "%)"
                                    : ""),
                            true));
                    if (chunk.eof) break;
                }
                out.flush();
                out.close();
                out = null;
                if (destUri != null && Build.VERSION.SDK_INT >= 29) {
                    ContentValues doneValues = new ContentValues();
                    doneValues.put(MediaStore.Downloads.IS_PENDING, 0);
                    getContentResolver().update(destUri, doneValues, null, null);
                }
                final String finalName = savedName;
                final long finalSize = offset;
                runOnUiThread(() -> {
                    if (gen != nativeGeneration) return;
                    setNativeBusy(false, false);
                    setNativeStatus("Selesai: " + finalName + " ("
                            + NativeFiles.formatSize(finalSize)
                            + ") tersimpan di folder Download HP.", true);
                    Toast.makeText(this,
                            "Tersimpan di Download/" + finalName,
                            Toast.LENGTH_LONG).show();
                });
            } catch (TransferCancelled cancelled) {
                closeQuietly(out);
                deletePartialDownload(destUri, destFile);
                runOnUiThread(() -> {
                    if (gen != nativeGeneration || !nativeMode) return;
                    setNativeBusy(false, false);
                    setNativeStatus("Unduhan " + entry.name
                            + " dibatalkan; berkas sebagian di HP dihapus.",
                            false);
                });
            } catch (Exception e) {
                closeQuietly(out);
                deletePartialDownload(destUri, destFile);
                String msg = e.getMessage() == null
                        ? e.getClass().getSimpleName() : e.getMessage();
                runOnUiThread(() -> {
                    if (gen != nativeGeneration || !nativeMode) return;
                    setNativeBusy(false, false);
                    setNativeStatus("Unduhan " + entry.name + " gagal: "
                            + msg + " Berkas sebagian di HP dihapus.", false);
                });
            } finally {
                closeQuietly(out);
            }
        });
    }

    private static final class TransferCancelled extends Exception {}

    private void deletePartialDownload(Uri uri, File file) {
        try {
            if (uri != null) getContentResolver().delete(uri, null, null);
        } catch (RuntimeException ignored) {
            // berkas sebagian mungkin sudah hilang; status tetap jujur
        }
        try {
            if (file != null && file.exists()) file.delete();
        } catch (RuntimeException ignored) {
            // sama seperti di atas
        }
    }

    private static File uniqueFile(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            f = new File(dir, base + " (" + i + ")" + ext);
            if (!f.exists()) return f;
        }
        return f;
    }

    private static String mimeForName(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return null;
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                name.substring(dot + 1).toLowerCase(java.util.Locale.ROOT));
    }

    private String displayNameOf(Uri uri, String fallback) {
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String name = cursor.getString(0);
                if (name != null && !name.isEmpty()) return name;
            }
        } catch (RuntimeException ignored) {
            // pakai nama asal
        }
        return fallback;
    }

    private static void closeQuietly(OutputStream out) {
        if (out == null) return;
        try { out.close(); } catch (Exception ignored) { /* sudah ditutup */ }
    }
    private static void closeQuietly(InputStream in) {
        if (in == null) return;
        try { in.close(); } catch (Exception ignored) { /* sudah ditutup */ }
    }

    // --- unggah chunk dari pemilih berkas Android ---
    private void pickUploadFile() {
        if (nativeBusy || !nativeConfiguredOrExplain()) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, REQ_UPLOAD_PICKER);
        } catch (RuntimeException e) {
            Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
            fallback.addCategory(Intent.CATEGORY_OPENABLE);
            fallback.setType("*/*");
            try {
                startActivityForResult(
                        Intent.createChooser(fallback, "Pilih berkas untuk diunggah"),
                        REQ_UPLOAD_PICKER);
            } catch (RuntimeException e2) {
                setNativeStatus("Pemilih berkas tidak tersedia di HP ini.",
                        false);
            }
        }
    }

    private void confirmUpload(Uri uri) {
        String displayName = displayNameOf(uri, null);
        String safeName = NativeFiles.safeUploadName(displayName);
        if (safeName == null) {
            setNativeStatus("Nama berkas pilihan tidak terbaca/aman "
                    + "untuk diunggah. Pilih berkas lain.", false);
            return;
        }
        long size = -1;
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0))
                size = cursor.getLong(0);
        } catch (RuntimeException ignored) {
            // ukuran tidak diketahui: progres tampil byte terkirim
        }
        boolean exists = false;
        if (nativeListing != null) {
            for (NativeFiles.Entry e : nativeListing.entries)
                if (safeName.equals(e.name)) exists = true;
        }
        final long uploadSize = size;
        new AlertDialog.Builder(this)
                .setTitle("Unggah berkas?")
                .setMessage(safeName
                        + (size >= 0 ? " (" + NativeFiles.formatSize(size) + ")" : "")
                        + "\n\nTujuan: " + NativeFiles.joinPath(nativePath, safeName)
                        + (exists
                                ? "\n\nNama sama: akan ditimpa."
                                : ""))
                .setPositiveButton(exists ? "Timpa" : "Unggah",
                        (d, w) -> uploadNative(uri, safeName, uploadSize))
                .setNegativeButton("Batal", null)
                .show();
    }

    private void uploadNative(Uri uri, String name, long size) {
        if (nativeBusy || !nativeConfiguredOrExplain()) return;
        String target = NativeFiles.joinPath(nativePath, name);
        final int gen = ++nativeGeneration;
        transferCancel = false;
        setNativeBusy(true, true);
        nativeProgress.setIndeterminate(size <= 0);
        nativeProgress.setProgress(0);
        setNativeStatus("Mengunggah " + name + " ke " + nativePath + "…", true);
        exec.execute(() -> {
            InputStream in = null;
            long sent = 0;
            try {
                in = getContentResolver().openInputStream(uri);
                if (in == null)
                    throw new IllegalStateException(
                            "berkas pilihan tidak bisa dibaca di HP");
                byte[] buffer = new byte[NativeFiles.CHUNK_BYTES];
                int chunkIndex = 0;
                while (true) {
                    if (transferCancel || gen != nativeGeneration)
                        throw new TransferCancelled();
                    int length = readFully(in, buffer);
                    // Berkas kosong: tetap satu chunk truncate kosong
                    // agar berkas kosong tercipta di STB.
                    if (length == 0 && chunkIndex > 0) break;
                    AgentClient.Outcome o = AgentClient.send(
                            prefs.agentConfig(), prefs.agentKey(),
                            Protocol.CMD_FILE_UPLOAD,
                            NativeFiles.uploadConfirm(chunkIndex),
                            target, null,
                            NativeFiles.encodeChunk(buffer, length));
                    if (!o.ok()) {
                        if ("mode_webui".equals(o.errorKind)) {
                            final AgentClient.Outcome outcome = o;
                            runOnUiThread(() -> {
                                setNativeBusy(false, false);
                                handleNativeModeError(outcome);
                            });
                            return;
                        }
                        throw new IllegalStateException(o.friendly);
                    }
                    sent += length;
                    chunkIndex++;
                    final long sentNow = sent;
                    nativeProgressPercent(NativeFiles.percent(sentNow, size));
                    runOnUiThread(() -> setNativeStatus(
                            "Mengunggah " + name + "… "
                            + NativeFiles.formatSize(sentNow)
                            + (size > 0
                                    ? " dari " + NativeFiles.formatSize(size)
                                            + " (" + NativeFiles.percent(sentNow, size) + "%)"
                                    : " terkirim"),
                            true));
                    if (length < buffer.length) break;
                }
                final long finalSent = sent;
                runOnUiThread(() -> {
                    if (gen != nativeGeneration || !nativeMode) return;
                    setNativeBusy(false, false);
                    setNativeStatus("Selesai: " + name + " ("
                            + NativeFiles.formatSize(finalSent)
                            + ") terunggah ke " + nativePath + ".", true);
                    Toast.makeText(this, "Terunggah: " + target,
                            Toast.LENGTH_LONG).show();
                    loadNative(nativePath);
                });
            } catch (TransferCancelled cancelled) {
                final long sentNow = sent;
                runOnUiThread(() -> {
                    if (gen != nativeGeneration || !nativeMode) return;
                    setNativeBusy(false, false);
                    setNativeStatus("Batal. Berkas sebagian: " + target,
                            false);
                    loadNative(nativePath);
                });
            } catch (Exception e) {
                String msg = e.getMessage() == null
                        ? e.getClass().getSimpleName() : e.getMessage();
                final long sentNow = sent;
                runOnUiThread(() -> {
                    if (gen != nativeGeneration || !nativeMode) return;
                    setNativeBusy(false, false);
                    setNativeStatus("Gagal: " + msg
                            + (sentNow > 0 ? " Berkas sebagian: " + target : ""),
                            false);
                    if (sentNow > 0) loadNative(nativePath);
                });
            } finally {
                closeQuietly(in);
            }
        });
    }

    private static int readFully(InputStream in, byte[] buffer)
            throws java.io.IOException {
        int total = 0;
        while (total < buffer.length) {
            int n = in.read(buffer, total, buffer.length - total);
            if (n < 0) break;
            total += n;
        }
        return total;
    }

    // --- folder baru + hapus ---
    private void promptMkdir() {
        if (nativeBusy || !nativeConfiguredOrExplain()) return;
        EditText input = new EditText(this);
        input.setHint("nama folder baru");
        input.setTextColor(Ui.TEXT);
        input.setHintTextColor(Ui.MUTED);
        input.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("Folder baru di " + nativePath)
                .setView(input)
                .setPositiveButton("Buat folder", (d, w) -> {
                    String name = input.getText().toString().trim();
                    String err = NativeFiles.validateName(name);
                    if (err != null) {
                        setNativeStatus("Folder belum dibuat: " + err, false);
                        Toast.makeText(this, err, Toast.LENGTH_LONG).show();
                        return;
                    }
                    mkdirNative(name);
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void mkdirNative(String name) {
        String target = NativeFiles.joinPath(nativePath, name);
        final int gen = ++nativeGeneration;
        setNativeBusy(true, false);
        nativeProgress.setIndeterminate(true);
        setNativeStatus("Membuat folder " + target + "…", true);
        exec.execute(() -> {
            AgentClient.Outcome o = AgentClient.send(prefs.agentConfig(),
                    prefs.agentKey(), Protocol.CMD_FILE_MKDIR, null,
                    target, null, null);
            runOnUiThread(() -> {
                if (gen != nativeGeneration || !nativeMode) return;
                setNativeBusy(false, false);
                if (handleNativeModeError(o)) return;
                if (!o.ok()) {
                    setNativeStatus("Gagal membuat folder " + target
                            + ": " + o.friendly, false);
                    return;
                }
                setNativeStatus("Folder " + target + " dibuat.", true);
                loadNative(nativePath);
            });
        });
    }

    private void confirmDelete(NativeFiles.Entry entry) {
        if (nativeBusy || !nativeConfiguredOrExplain()) return;
        String target = NativeFiles.joinPath(nativePath, entry.name);
        if (!entry.isDir()) {
            new AlertDialog.Builder(this)
                    .setTitle("Hapus berkas?")
                    .setMessage(target)
                    .setPositiveButton("Hapus",
                            (d, w) -> deleteNative(entry, target, "yes"))
                    .setNegativeButton("Batal", null)
                    .show();
            return;
        }
        // Folder rekursif: konfirmasi lebih keras, dua tahap.
        new AlertDialog.Builder(this)
                .setTitle("Hapus folder + isi?")
                .setMessage(target)
                .setPositiveButton("Lanjut", (d, w) ->
                        new AlertDialog.Builder(this)
                                .setTitle("Yakin?")
                                .setMessage(target)
                                .setPositiveButton("Hapus",
                                        (d2, w2) -> deleteNative(entry, target,
                                                "yes-recursive"))
                                .setNegativeButton("Batal", null)
                                .show())
                .setNegativeButton("Batal", null)
                .show();
    }

    private void deleteNative(NativeFiles.Entry entry, String target,
                              String confirm) {
        final int gen = ++nativeGeneration;
        setNativeBusy(true, false);
        nativeProgress.setIndeterminate(true);
        setNativeStatus("Menghapus " + target + "…", true);
        exec.execute(() -> {
            AgentClient.Outcome o = AgentClient.send(prefs.agentConfig(),
                    prefs.agentKey(), Protocol.CMD_FILE_DELETE, confirm,
                    target, null, null);
            runOnUiThread(() -> {
                if (gen != nativeGeneration || !nativeMode) return;
                setNativeBusy(false, false);
                if (handleNativeModeError(o)) return;
                if (!o.ok()) {
                    setNativeStatus("Gagal menghapus " + target
                            + ": " + o.friendly, false);
                    return;
                }
                setNativeStatus("Terhapus: " + target + ".", true);
                loadNative(nativePath);
            });
        });
    }

    private void confirmSwitchToWebUi() {
        if (nativeBusy) return;
        new AlertDialog.Builder(this)
                .setTitle("Pindah ke Web UI LuCI?")
                .setMessage("LuCI + TinyFM jalan lagi.")
                .setPositiveButton("Ya", (d, w) ->
                        ModeSwitchUi.sendMode(this, prefs, exec,
                                nativeModeButton, AccessMode.WEBUI,
                                mode -> applyModeView(mode),
                                (message, ok) -> setNativeStatus(message, ok)))
                .setNegativeButton("Batal", null)
                .show();
    }

}
