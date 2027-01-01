package id.dzawrt.jarviswrt;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Locale;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Layar utama JarvisWrt: kartu status, tombol besar, mic, terminal.
 *  Tombol/suara lewat SSH exec jarviswrt-cmd (agen 2.1 tanpa daemon);
 *  terminal juga SSH. */
public class MainActivity extends Activity {
    private Prefs prefs;
    // Cached pool: perintah pengguna tetap satu-satu (gerbang busy),
    // tetapi cek status latar boleh jalan sejajar dan tidak pernah
    // mengantre di depan perintah yang baru ditekan pengguna.
    private final ExecutorService exec = Executors.newCachedThreadPool();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private TextView statusTitle, resultText, heardText, micLabel;
    private LinearLayout statusRows;
    private Button refreshButton;
    private Button remoteOnButton, remoteOffButton;
    private Button openWebUiButton, terminalButton;
    private Boolean lastSshListening, lastWebUiListening;
    private TextView remoteStateText;
    private final HashMap<String, Button> cmdByName = new HashMap<>();
    private Button busyButton;
    private View statusDot;
    private ProgressBar progress;
    private RobotFaceView micFace;
    private final ArrayList<Button> cmdButtons = new ArrayList<>();
    // Kartu layanan: auto-deteksi (v2.2) — hanya yang terpasang
    // yang tampil; sebelum status pertama diketahui semua sembunyi.
    private Map<String, Services.Info> serviceInfo = Services.parse(null);
    private final HashMap<String, TextView> svcBadge = new HashMap<>();
    private final HashMap<String, TextView> svcSub = new HashMap<>();
    private final HashMap<String, View> svcCards = new HashMap<>();
    private final HashMap<String, View> svcSysRows = new HashMap<>();
    private View svcSystemCard;
    private TextView svcNote;
    private boolean servicesReported = false;
    private boolean serviceCheckFailed = false;
    private final HashMap<Button, String> svcButtonKey = new HashMap<>();
    private final HashMap<Button, String> svcButtonAction = new HashMap<>();
    private final ArrayList<Button> svcButtons = new ArrayList<>();
    private volatile boolean busy = false;       // perintah pengguna
    private volatile boolean statusBusy = false; // cek status latar (silent)
    private volatile int cmdGeneration = 0;      // hasil status basi dibuang
    private long lastRefreshMs = 0;
    private boolean pinPassed = false;
    private ModeSwitchUi modeSwitch;
    private ConnectionSwitchUi connectionSwitch;
    private String lastConnectionKey = "";

    private TextToSpeech tts;
    private boolean ttsReady = false;
    private SpeechRecognizer recognizer;
    private boolean listening = false;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = new Prefs(this);
        TsEmbedded.init(this, prefs);
        buildUi();
        initTts();
        PinGate.require(this, prefs, "JarvisWrt terkunci", () -> {
            pinPassed = true;
            if (!prefs.configured()) {
                if (!prefs.setupShown()) {
                    prefs.setSetupShown();
                    startActivity(new Intent(this, SettingsActivity.class));
                }
                showNotConfigured();
            } else {
                // Deteksi otomatis sekali saat buka: coba Lokal +
                // Jauh, utamakan Lokal, baru status alamat terpilih.
                lastConnectionKey = connectionKey();
                connectionSwitch.autoDetectOnce(() -> {
                    lastConnectionKey = connectionKey();
                    refreshStatus(false);
                });
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (micFace != null) micFace.setActive(true);
        if (ttsReady) applyTtsVoiceChoice();
        if (modeSwitch != null) modeSwitch.refresh();
        if (connectionSwitch != null) connectionSwitch.refresh();
        boolean connectionChanged = prefs != null
                && !connectionKey().equals(lastConnectionKey);
        if (connectionChanged) lastConnectionKey = connectionKey();
        if (prefs != null && pinPassed && prefs.configured()
                && (connectionChanged
                    || System.currentTimeMillis() - lastRefreshMs > 10_000)
                && !busy) {
            refreshStatus(false);
        } else if (prefs != null && pinPassed && !prefs.configured()) {
            showNotConfigured();
        }
    }

    @Override
    protected void onPause() {
        if (micFace != null) micFace.setActive(false);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (tts != null) { tts.stop(); tts.shutdown(); }
        if (recognizer != null) { recognizer.destroy(); }
        exec.shutdownNow();
        super.onDestroy();
    }

    // ---------------- UI ----------------
    private String appVersion() {
        try { return getPackageManager()
                .getPackageInfo(getPackageName(), 0).versionName; }
        catch (Exception e) { return ""; }
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 20));
        scroll.addView(root);

        // Kepala: judul satu baris, tombol ringkas ditumpuk di
        // kanan supaya tidak mendesak judul (keluhan pengguna v2.9:
        // "Jarvis/Wrt/Remote/OpenWrt" patah bertumpuk).
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(this, 18), Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 2));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        android.widget.TextView title = Ui.text(this, "JarvisWrt", 26, Ui.TEXT, true);
        title.setSingleLine(true);
        title.setAutoSizeTextTypeUniformWithConfiguration(18, 26, 1,
                android.util.TypedValue.COMPLEX_UNIT_SP);
        titles.addView(title);
        android.widget.TextView subtitle =
                Ui.text(this, "Remote OpenWrt \u2022 v" + appVersion(), 13, 0xFFBFDBFE, true);
        subtitle.setSingleLine(true);
        subtitle.setAutoSizeTextTypeUniformWithConfiguration(11, 13, 1,
                android.util.TypedValue.COMPLEX_UNIT_SP);
        titles.addView(subtitle);
        head.addView(titles, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout headButtons = new LinearLayout(this);
        headButtons.setOrientation(LinearLayout.VERTICAL);
        Button readme = ReadmeUi.button(this);
        headButtons.addView(readme, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        Button settings = Ui.headerButton(this, Icons.GEAR, "Setting", Ui.CARD_STROKE);
        settings.setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));
        LinearLayout.LayoutParams setLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        setLp.setMargins(0, Ui.dp(this, 6), 0, 0);
        headButtons.addView(settings, setLp);
        LinearLayout.LayoutParams hbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        hbLp.setMargins(Ui.dp(this, 10), 0, 0, 0);
        head.addView(headButtons, hbLp);
        root.addView(head);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 6));
        plp.setMargins(Ui.dp(this, 18), Ui.dp(this, 4), Ui.dp(this, 18), 0);
        progress.setLayoutParams(plp);
        root.addView(progress);

        // Pilihan koneksi v2.5: 🏠 Lokal vs 🌍 Jauh sekali ketuk
        // + deteksi otomatis. Semua fitur ikut alamat aktif.
        connectionSwitch = new ConnectionSwitchUi(this, prefs,
                (mode, message, ok, changed) -> {
                    lastConnectionKey = connectionKey();
                    paintLuciTerminal();
                    if (resultText != null) {
                        resultText.setTextColor(ok ? 0xFF86EFAC : 0xFFFCA5A5);
                        resultText.setText(message);
                    }
                    if (ok && changed && prefs.configured() && !busy)
                        ui.postDelayed(() -> refreshStatus(false), 350);
                });
        root.addView(connectionSwitch.view());
        Ui.fadeIn(connectionSwitch.view());

        // Kartu status
        LinearLayout statusCard = Ui.card(this);
        LinearLayout statusHead = new LinearLayout(this);
        statusHead.setOrientation(LinearLayout.HORIZONTAL);
        statusHead.setGravity(Gravity.CENTER_VERTICAL);
        statusDot = new View(this);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(Ui.MUTED);
        statusDot.setBackground(dot);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                Ui.dp(this, 16), Ui.dp(this, 16));
        dlp.setMargins(0, 0, Ui.dp(this, 10), 0);
        statusDot.setLayoutParams(dlp);
        statusHead.addView(statusDot);
        statusTitle = Ui.text(this, "STB …", 20, Ui.TEXT, true);
        statusHead.addView(statusTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        refreshButton = Ui.smallIconButton(this, Icons.REFRESH, "Refresh", Ui.BLUE);
        refreshButton.setOnClickListener(v -> refreshStatus(true));
        statusHead.addView(refreshButton);
        statusCard.addView(statusHead);
        statusRows = new LinearLayout(this);
        statusRows.setOrientation(LinearLayout.VERTICAL);
        statusRows.setPadding(0, Ui.dp(this, 8), 0, 0);
        statusCard.addView(statusRows);
        setStatusMessage("Menghubungi STB…");
        root.addView(statusCard);
        Ui.fadeIn(statusCard);

        // Saklar Remote full control dari HP (v2.6): bisa
        // menyalakan dari keadaan OFF lewat SSH langsung
        // "jarviswrt on", sama seperti PC. Yang aktif terang
        // berwarna, yang tidak aktif gelap redup.
        LinearLayout remoteCard = Ui.card(this);
        remoteCard.addView(Ui.text(this, "Saklar Remote", 17, Ui.TEXT, true));
        remoteStateText = Ui.text(this, "Belum diketahui",
                12.5f, Ui.MUTED, false);
        remoteStateText.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 8));
        remoteCard.addView(remoteStateText);
        remoteOnButton = Ui.compactIconButton(this, Icons.CHECK,
                "Nyalakan Remote", Ui.GREEN);
        remoteOffButton = Ui.compactIconButton(this, Icons.POWER,
                "Matikan Remote", Ui.AMBER);
        remoteOnButton.setOnClickListener(v -> switchRemote(true, remoteOnButton));
        remoteOffButton.setOnClickListener(v -> switchRemote(false, remoteOffButton));
        cmdButtons.add(remoteOnButton);
        cmdButtons.add(remoteOffButton);
        remoteCard.addView(Ui.row2(this, remoteOnButton, remoteOffButton));
        root.addView(remoteCard);
        Ui.fadeIn(remoteCard);

        // Mic: wajah robot animasi, seluruh kartu bisa ditekan.
        LinearLayout micCard = Ui.card(this);
        micCard.setGravity(Gravity.CENTER_HORIZONTAL);
        micFace = new RobotFaceView(this);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                Ui.dp(this, 172), Ui.dp(this, 204));
        mlp.gravity = Gravity.CENTER_HORIZONTAL;
        micFace.setLayoutParams(mlp);
        micFace.setOnClickListener(v -> onMicTap());
        micCard.addView(micFace);
        micLabel = Ui.text(this, "Tekan lalu bicara", 16, Ui.TEXT, true);
        micLabel.setGravity(Gravity.CENTER);
        micLabel.setPadding(0, Ui.dp(this, 8), 0, 0);
        micCard.addView(micLabel);
        heardText = Ui.text(this, CommandParse.examples(), 13, Ui.MUTED, false);
        heardText.setGravity(Gravity.CENTER);
        heardText.setPadding(Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6), 0);
        micCard.addView(heardText);
        Button voiceReadme = Ui.smallIconButton(this, Icons.BOOK,
                "README suara", Ui.PURPLE);
        LinearLayout.LayoutParams vrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        vrLp.gravity = Gravity.CENTER_HORIZONTAL;
        vrLp.setMargins(0, Ui.dp(this, 10), 0, 0);
        voiceReadme.setLayoutParams(vrLp);
        voiceReadme.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("📖 Panduan perintah suara")
                .setMessage(VoiceCommands.readmeText())
                .setPositiveButton("Tutup", null)
                .show());
        micCard.addView(voiceReadme);
        micCard.setClickable(true);
        micCard.setOnClickListener(v -> onMicTap());
        root.addView(micCard);
        Ui.fadeIn(micCard);

        // Tombol perintah ringkas (v2.1): muat lebih banyak, tetap
        // nyaman ditekan. Restart Nikki ada di kartu layanan Nikki.
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(Ui.dp(this, 9), Ui.dp(this, 2), Ui.dp(this, 9), 0);
        grid.addView(Ui.row2(this,
                cmdButton(Icons.CHART, "Status", Ui.BLUE, Protocol.CMD_STATUS),
                cmdButton(Icons.PHONE, "Perangkat Online", Ui.PURPLE, Protocol.CMD_DEVICES)));
        // Buka Web UI LuCI + Terminal SSH: terang berwarna bila
        // aktif untuk jalur/mode saat ini, gelap redup bila tidak
        // aktif (permintaan pengguna, sama seperti PC).
        openWebUiButton = Ui.compactIconButton(this, Icons.GLOBE,
                "Buka Web UI LuCI", Ui.PURPLE);
        openWebUiButton.setOnClickListener(v -> {
            Ui.startBusy(openWebUiButton, "Sedang membuka Web UI\u2026");
            ui.postDelayed(() -> {
                Ui.stopBusy(openWebUiButton);
                paintLuciTerminal();
            }, 900);
            startActivity(new Intent(this, WebUiActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        });
        terminalButton = cmdButton(Icons.TERMINAL, "Terminal SSH", Ui.TEAL, null);
        grid.addView(Ui.row2(this, openWebUiButton, terminalButton));
        Button fileButton = cmdButton(Icons.FOLDER, "File Manager", Ui.PINK, "file");
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.setMargins(Ui.dp(this, 5), Ui.dp(this, 4), Ui.dp(this, 5), Ui.dp(this, 4));
        fileButton.setLayoutParams(flp);
        grid.addView(fileButton);
        paintLuciTerminal();
        grid.addView(Ui.row2(this,
                cmdButton(Icons.WIFI, "WiFi Nyala", Ui.GREEN, Protocol.CMD_WIFI_ON),
                cmdButton(Icons.WIFI_OFF, "WiFi Mati", Ui.PINK, Protocol.CMD_WIFI_OFF)));
        // Reboot / poweroff menonjol, lebar penuh, tetap ringkas.
        Button reboot = Ui.compactIconButton(this, Icons.RESTART, "RESTART STB (Reboot)", Ui.AMBER);
        reboot.setTextSize(16);
        reboot.setOnClickListener(v -> requestCommand(Protocol.CMD_REBOOT, false, reboot));
        cmdByName.put(Protocol.CMD_REBOOT, reboot);
        cmdButtons.add(reboot);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(Ui.dp(this, 5), Ui.dp(this, 6), Ui.dp(this, 5), Ui.dp(this, 4));
        reboot.setLayoutParams(rlp);
        grid.addView(reboot);
        Button poweroff = Ui.compactIconButton(this, Icons.POWER, "MATIKAN STB (Poweroff)", Ui.RED);
        poweroff.setTextSize(16);
        poweroff.setOnClickListener(v -> requestCommand(Protocol.CMD_POWEROFF, false, poweroff));
        cmdByName.put(Protocol.CMD_POWEROFF, poweroff);
        cmdButtons.add(poweroff);
        LinearLayout.LayoutParams polp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        polp.setMargins(Ui.dp(this, 5), Ui.dp(this, 4), Ui.dp(this, 5), Ui.dp(this, 5));
        poweroff.setLayoutParams(polp);
        grid.addView(poweroff);
        root.addView(grid);

        // Pilihan mode akses v2.4: Web UI LuCI vs Hanya Terminal
        // + File. Menekan pilihan mengirim mode_webui/
        // mode_termfile ke agen; status agen menyinkronkannya.
        modeSwitch = new ModeSwitchUi(this, prefs, exec, mode -> {
            if (AccessMode.isTermfile(mode)) lastWebUiListening = false;
            paintLuciTerminal();
            resultText.setTextColor(0xFF86EFAC);
            resultText.setText(AccessMode.label(mode) + " aktif.");
            ui.postDelayed(() -> refreshStatus(false), 800);
        });
        root.addView(modeSwitch.view());
        Ui.fadeIn(modeSwitch.view());

        // Kartu kontrol layanan (OpenClash/Tomato/Nikki/AdGuard +
        // restart Firewall/rpcd/uhttpd).
        buildServiceCards(root);

        // Hasil
        LinearLayout resultCard = Ui.card(this);
        resultCard.addView(Ui.text(this, "HASIL", 13, 0xFF93C5FD, true));
        resultText = Ui.text(this, "Siap.", 15, Ui.TEXT, true);
        resultText.setTextIsSelectable(true);
        resultText.setPadding(0, Ui.dp(this, 6), 0, 0);
        resultCard.addView(resultText);
        root.addView(resultCard);

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(Ui.BG);
        outer.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        outer.addView(Tabs.bar(this, Tabs.REMOTE));
        setContentView(outer);
    }

    /** Buka Web UI LuCI + Terminal SSH ikut aturan pengguna: terang
     *  berwarna bila aktif, gelap redup bila tidak aktif, mengikuti
     *  mode + keadaan sebenarnya. LuCI jalur Lokal (LAN) selalu
     *  jalan; jalur Jauh hanya bila agen membuktikan webui
     *  mendengarkan (mode Web UI + enable + Remote ON). Terminal
     *  terang bila SSH STB benar mendengarkan. */
    private void paintLuciTerminal() {
        if (openWebUiButton == null) return;
        boolean local = ConnectionMode.isLocal(prefs.connectionMode());
        boolean luciActive = local
                || Boolean.TRUE.equals(lastWebUiListening);
        boolean termActive = Boolean.TRUE.equals(lastSshListening);
        Ui.paintChoice(openWebUiButton, Ui.PURPLE, luciActive);
        Ui.paintChoice(terminalButton, Ui.TEAL, termActive);
        openWebUiButton.setText("Buka Web UI LuCI"
                + (luciActive ? " \u2713 AKTIF" : " (tidak aktif)"));
        terminalButton.setText("Terminal SSH"
                + (termActive ? " \u2713 AKTIF" : " (tidak aktif)"));
    }

    /** Aktif terang, tidak aktif gelap (permintaan pengguna). */
    private void paintRemoteState(Boolean on) {
        if (remoteOnButton == null) return;
        if (on == null) {
            Ui.paintChoice(remoteOnButton, Ui.GREEN, false);
            Ui.paintChoice(remoteOffButton, Ui.AMBER, false);
            return;
        }
        Ui.paintChoice(remoteOnButton, Ui.GREEN, on);
        Ui.paintChoice(remoteOffButton, Ui.AMBER, !on);
        remoteOnButton.setText(on ? "Remote ON \u2713 AKTIF" : "Nyalakan Remote");
        remoteOffButton.setText(!on ? "Remote OFF \u2713 AKTIF" : "Matikan Remote");
        remoteStateText.setText(on ? "Remote ON" : "Remote OFF");
        remoteStateText.setTextColor(on ? 0xFF86EFAC : 0xFFFBBF24);
    }

    private void switchRemote(boolean on, Button source) {
        switchRemote(on, source, false);
    }

    private void switchRemote(boolean on, Button source, boolean fromVoice) {
        if (busy) return;
        if (!prefs.configured()) {
            Toast.makeText(this,
                    "Atur koneksi + password SSH dulu.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        cmdGeneration++;
        busyButton = source;
        Ui.startBusy(source, on ? "Sedang menyalakan Remote\u2026"
                : "Sedang mematikan Remote\u2026");
        setBusy(true);
        resultText.setTextColor(0xFFFBBF24);
        resultText.setText(on ? "Menyalakan Remote…" : "Mematikan Remote…");
        exec.execute(() -> {
            AgentClient.Outcome o = AgentClient.sendSwitch(
                    prefs.agentConfig(), on);
            ui.post(() -> {
                setBusy(false);
                if (o.ok()) {
                    paintRemoteState(on);
                    lastSshListening = true;
                    if (!on) lastWebUiListening = false;
                    paintLuciTerminal();
                    resultText.setTextColor(0xFF86EFAC);
                    resultText.setText(o.resp.message);
                    Ui.stopBusy(source, "Berhasil");
                    if (micFace != null) micFace.setState(FaceLogic.SUCCESS);
                    if (fromVoice) {
                        micLabel.setText("Tekan lalu bicara");
                        speak(o.resp.message);
                    }
                    if (on) ui.postDelayed(() -> refreshStatus(false), 700);
                } else {
                    if ("remote_off".equals(o.errorKind)) paintRemoteState(false);
                    resultText.setTextColor(0xFFFCA5A5);
                    resultText.setText(o.friendly);
                    Ui.stopBusy(source, "Gagal");
                    if (micFace != null) micFace.setState(FaceLogic.FAIL);
                    if (fromVoice) {
                        micLabel.setText("Tekan lalu bicara");
                        speak(o.friendly);
                    }
                }
                updateControls();
            });
        });
    }

    private Button cmdButton(int icon, String label, int color, String cmd) {
        Button b = Ui.compactIconButton(this, icon, label, color);
        if (cmd == null) { // Terminal SSH
            b.setOnClickListener(v -> {
                Ui.startBusy(b, "Sedang membuka terminal…");
                ui.postDelayed(() -> Ui.stopBusy(b), 900);
                openTerminal();
            });
        } else if ("file".equals(cmd)) { // File Manager
            b.setOnClickListener(v -> {
                Ui.startBusy(b, "Sedang membuka File Manager…");
                ui.postDelayed(() -> Ui.stopBusy(b), 900);
                startActivity(new Intent(this, FileManagerActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                                | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            });
        } else {
            b.setOnClickListener(v -> requestCommand(cmd, false, b));
            cmdButtons.add(b);
            cmdByName.put(cmd, b);
        }
        return b;
    }

    public void openTerminalTab() { openTerminal(); }

    private void openTerminal() {
        PinGate.require(this, prefs, "Terminal SSH terkunci", () ->
                startActivity(new Intent(this, TerminalActivity.class)));
    }

    private void setBusy(boolean value) {
        busy = value;
        updateControls();
    }

    /** Tombol perintah hanya dikunci perintah pengguna. Cek status
     *  latar (awal/resume/sesudah aksi) hanya menampilkan progress
     *  jujur dan mengunci tombol Refresh, tidak memblokir UI. */
    private void updateControls() {
        progress.setVisibility(busy || statusBusy
                ? View.VISIBLE : View.INVISIBLE);
        for (Button b : cmdButtons)
            if (!Ui.isBusy(b) && !svcButtonKey.containsKey(b)) b.setEnabled(!busy);
        refreshServiceButtons();
        if (refreshButton != null && !Ui.isBusy(refreshButton))
            refreshButton.setEnabled(!busy && !statusBusy);
        if (micFace != null && !listening) micFace.setEnabled(!busy);
    }

    private void setDot(int color) {
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(color);
        statusDot.setBackground(dot);
    }

    private String connectionKey() {
        return prefs == null ? ""
                : prefs.connectionMode() + "|" + prefs.activeAddress();
    }

    private void showNotConfigured() {
        serviceInfo = Services.parse(null);
        servicesReported = false;
        serviceCheckFailed = false;
        refreshServiceCards();
        setDot(Ui.AMBER);
        statusTitle.setText("Belum diatur");
        if (prefs.hasAddressAndKey() && !prefs.hasSshCredentials()) {
            setStatusMessage("Password SSH kosong.");
            resultText.setText("Isi password SSH di tab Setting.");
        } else {
            setStatusMessage("Belum diatur.");
            resultText.setText("Buka tab Setting.");
        }
    }

    // ---------------- perintah ----------------
    private void requestCommand(String cmd, boolean fromVoice) { requestCommand(cmd, fromVoice, cmdByName.get(cmd)); }

    private void requestCommand(String cmd, boolean fromVoice, Button source) {
        requestCommand(cmd, fromVoice, source, null);
    }

    private void requestCommand(String cmd, boolean fromVoice, Button source,
                                String heardTextValue) {
        if (busy) return;
        if (!prefs.configured()) {
            Toast.makeText(this, prefs.hasAddressAndKey() && !prefs.hasSshCredentials()
                    ? "Isi password SSH di Pengaturan."
                    : "Atur koneksi + password SSH dulu.",
                    Toast.LENGTH_LONG).show();
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }
        // Semua perintah suara wajib konfirmasi dulu, termasuk cek
        // baca-saja, membuka halaman, enable/restart layanan, mode,
        // dan saklar Remote. Tombol manual mempertahankan aturan lama:
        // hanya perintah berbahaya yang minta dialog.
        if (VoiceCommands.requiresConfirmation(cmd, fromVoice)) {
            String msg = VoiceCommands.confirmMessage(cmd);
            if (fromVoice) {
                String heard = heardTextValue == null ? ""
                        : "Terdengar: “" + heardTextValue + "”\n";
                msg = heard + "Dipahami sebagai: " + Protocol.label(cmd)
                        + ".\n\n" + msg;
            }
            boolean powerCmd = Protocol.CMD_REBOOT.equals(cmd)
                    || Protocol.CMD_POWEROFF.equals(cmd);
            new AlertDialog.Builder(this)
                    .setTitle(Protocol.CMD_REBOOT.equals(cmd)
                            ? "Yakin reboot STB sekarang?"
                            : Protocol.CMD_POWEROFF.equals(cmd)
                                    ? "Yakin matikan STB sekarang?"
                                    : "Yakin? " + Protocol.label(cmd))
                    .setMessage(msg)
                    .setPositiveButton(powerCmd ? "Ya" : "Ya, lakukan",
                            (d, w) -> executeConfirmed(cmd, fromVoice, source))
                    .setNegativeButton("Batal", (d, w) -> {
                        if (fromVoice) {
                            micLabel.setText("Tekan lalu bicara");
                            resultText.setTextColor(Ui.MUTED);
                            resultText.setText("Perintah suara dibatalkan.");
                            if (micFace != null)
                                micFace.setState(FaceLogic.IDLE);
                        }
                    })
                    .show();
        } else {
            execute(cmd, null, fromVoice, false, source);
        }
    }

    /** Jalan hanya sesudah pengguna menekan Ya pada dialog. */
    private void executeConfirmed(String cmd, boolean fromVoice, Button source) {
        if (VoiceCommands.OPEN_WEBUI.equals(cmd)
                || VoiceCommands.OPEN_TERMINAL.equals(cmd)
                || VoiceCommands.OPEN_FILE_MANAGER.equals(cmd)) {
            executeVoiceOpen(cmd);
            return;
        }
        if (VoiceCommands.REMOTE_ON.equals(cmd)) {
            switchRemote(true, remoteOnButton, true);
            return;
        }
        if (VoiceCommands.REMOTE_OFF.equals(cmd)) {
            switchRemote(false, remoteOffButton, true);
            return;
        }
        if (VoiceCommands.isStatusCheck(cmd)) {
            execute(Protocol.CMD_STATUS, null, fromVoice, true, source, cmd);
            return;
        }
        execute(cmd, null, fromVoice, true, source);
    }

    private void executeVoiceOpen(String cmd) {
        String msg;
        if (VoiceCommands.OPEN_WEBUI.equals(cmd)) {
            msg = "Membuka Web UI LuCI.";
            startActivity(new Intent(this, WebUiActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        } else if (VoiceCommands.OPEN_TERMINAL.equals(cmd)) {
            msg = "Membuka Terminal SSH.";
            openTerminal();
        } else {
            msg = "Membuka File Manager.";
            startActivity(new Intent(this, FileManagerActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        }
        micLabel.setText("Tekan lalu bicara");
        resultText.setTextColor(0xFF86EFAC);
        resultText.setText(msg);
        if (micFace != null) micFace.setState(FaceLogic.SUCCESS);
        speak(msg);
    }

    private void execute(String cmd, String confirmToken, boolean fromVoice,
                         boolean preConfirmed, Button source) {
        execute(cmd, confirmToken, fromVoice, preConfirmed, source, null);
    }

    private void execute(String cmd, String confirmToken, boolean fromVoice,
                         boolean preConfirmed, Button source,
                         String voiceCheckCmd) {
        String labelCmd = voiceCheckCmd == null ? cmd : voiceCheckCmd;
        cmdGeneration++; // hasil cek status latar yang lebih lama jadi basi
        busyButton = source;
        // Tombol kartu layanan sempit: label sibuk pendek satu baris;
        // kalimat panjangnya tampil di kartu Hasil di bawah.
        if (source != null) Ui.startBusy(source, svcButtonKey.containsKey(source)
                ? Services.busyShortLabel(cmd) : Ui.busyLabelFor(labelCmd));
        if (fromVoice) micLabel.setText(Ui.busyLabelFor(labelCmd));
        if (micFace != null) micFace.setState(FaceLogic.THINK);
        setBusy(true);
        resultText.setTextColor(0xFFFBBF24);
        resultText.setText(Ui.busyLabelFor(labelCmd));
        exec.execute(() -> {
            // Config + kunci dibangun di latar: frame spinner tampil
            // dulu, thread UI tidak menunggu dekripsi rahasia.
            AgentClient.Config cfg = prefs.agentConfig();
            String key = prefs.agentKey();
            AgentClient.Outcome o;
            if (VoiceCommands.isDirectInfoCheck(cmd)) {
                o = AgentClient.sendVoiceInfo(cfg, cmd);
            } else if (fromVoice
                    && VoiceCommands.serviceShellCommand(cmd) != null) {
                // Layanan suara terverifikasi prosesnya, sama pola PC,
                // agar agen lama tidak memberi Berhasil palsu.
                o = AgentClient.sendVoiceService(cfg, cmd);
            } else {
                o = AgentClient.send(cfg, key, cmd, confirmToken);
            }
            ui.post(() -> {
                if (o.resp != null && o.resp.needConfirm()) {
                    Ui.stopBusy(source);
                    setBusy(false);
                    if (preConfirmed) {
                        // Pengguna sudah menekan "Ya": token ditukar otomatis
                        // di belakang layar, langsung jalan tanpa dialog lagi.
                        execute(cmd, o.resp.token, fromVoice, true, source,
                                voiceCheckCmd);
                    } else {
                        new AlertDialog.Builder(this)
                                .setTitle(Protocol.CMD_REBOOT.equals(cmd)
                                        ? "Yakin reboot STB sekarang?"
                                        : Protocol.CMD_POWEROFF.equals(cmd)
                                                ? "Yakin matikan STB sekarang?"
                                                : "Yakin? " + Protocol.label(cmd))
                                .setMessage(Protocol.CMD_REBOOT.equals(cmd)
                                        ? "Internet putus 1\u20132 menit."
                                        : Protocol.CMD_POWEROFF.equals(cmd)
                                                ? "Nyalakan lagi manual dari adaptor."
                                                : "Lanjutkan?")
                                .setPositiveButton("Ya",
                                        (d, w) -> execute(cmd, o.resp.token, fromVoice, true, source, voiceCheckCmd))
                                .setNegativeButton("Batal", null)
                                .show();
                    }
                    return;
                }
                setBusy(false);
                handleOutcome(cmd, o, fromVoice, source, voiceCheckCmd);
            });
        });
    }

    private void handleOutcome(String cmd, AgentClient.Outcome o,
                               boolean fromVoice, Button source,
                               String voiceCheckCmd) {
        if (!o.ok()) {
            setDot(Ui.RED);
            if (Protocol.CMD_STATUS.equals(cmd)) {
                statusTitle.setText(RouteStatusLogic.title(
                        prefs.connectionMode(), false));
                setStatusMessage(RouteStatusLogic.message(
                        prefs.connectionMode(), prefs.activeAddress(),
                        o.errorKind, o.friendly));
                serviceCheckFailed = true;
                refreshServiceCards();
            }
            if ("remote_off".equals(o.errorKind)) {
                paintRemoteState(false);
                lastSshListening = true;
                lastWebUiListening = false;
                paintLuciTerminal();
            }
            resultText.setTextColor(0xFFFCA5A5);
            resultText.setText(Protocol.CMD_STATUS.equals(cmd)
                    ? RouteStatusLogic.message(prefs.connectionMode(),
                            prefs.activeAddress(), o.errorKind, o.friendly)
                    : o.friendly);
            Ui.stopBusy(source, "Gagal");
            updateControls();
            if ("not_installed".equals(o.errorKind))
                ui.postDelayed(() -> refreshStatus(false), 600);
            if (micFace != null) micFace.setState(FaceLogic.FAIL);
            if (fromVoice) { micLabel.setText("Tekan lalu bicara"); speak(o.friendly); }
            return;
        }
        String spoken;
        if (Protocol.CMD_STATUS.equals(cmd)) {
            setDot(Ui.GREEN);
            statusTitle.setText(RouteStatusLogic.title(
                    prefs.connectionMode(), true));
            renderStatusRows(o.resp.data);
            lastRefreshMs = System.currentTimeMillis();
            resultText.setTextColor(0xFF86EFAC);
            if (voiceCheckCmd != null) {
                spoken = VoiceCommands.statusAnswer(voiceCheckCmd, o.resp.data);
                resultText.setText(spoken);
            } else {
                resultText.setText("Status diperbarui.");
                spoken = Format.statusSpoken(o.resp.data);
            }
        } else if (Protocol.CMD_DEVICES.equals(cmd)) {
            resultText.setTextColor(Ui.TEXT);
            resultText.setText(Format.devicesText(o.resp.devices));
            spoken = Format.devicesSpoken(o.resp.devices);
        } else {
            String msg = Format.successText(cmd, o.resp);
            resultText.setTextColor(0xFF86EFAC);
            resultText.setText(msg);
            spoken = msg;
            if (Protocol.CMD_REBOOT.equals(cmd) || Protocol.CMD_POWEROFF.equals(cmd)) {
                setDot(Ui.AMBER);
                statusTitle.setText(Protocol.CMD_REBOOT.equals(cmd)
                        ? "STB sedang restart…" : "STB dimatikan");
                setStatusMessage(msg);
            } else {
                // Beri STB sesaat menerapkan perubahan, lalu kartu
                // status diperbarui di latar tanpa mengunci tombol.
                ui.postDelayed(() -> refreshStatus(false), 1200);
            }
        }
        if (o.resp.data != null && Services.reported(o.resp.data)) {
            serviceInfo = Services.parse(o.resp.data);
            servicesReported = true;
            serviceCheckFailed = false;
            refreshServiceCards();
        } else if (Protocol.CMD_STATUS.equals(cmd)) {
            // Status berhasil tapi agen lama belum melaporkan layanan:
            // kartu tetap sembunyi (bukan tebakan), keterangan jujur.
            serviceInfo = Services.parse(null);
            servicesReported = false;
            serviceCheckFailed = false;
            refreshServiceCards();
        }
        Ui.stopBusy(source, "Berhasil");
        updateControls();
        if (micFace != null) micFace.setState(FaceLogic.SUCCESS);
        if (fromVoice) { micLabel.setText("Tekan lalu bicara"); speak(spoken); }
    }


    // ---------------- kartu layanan v2.1 ----------------
    private static int serviceIcon(String key) {
        switch (key) {
            case "openclash": return Icons.OPENCLASH;
            case "tomato": return Icons.TOMATO;
            case "nikki": return Icons.CAT;
            case "adguard": return Icons.ADGUARD;
            case "firewall": return Icons.FIREWALL;
            case "rpcd": return Icons.RPCD;
            default: return Icons.UHTTPD;
        }
    }

    private static int serviceColor(String key) {
        switch (key) {
            case "openclash": return Ui.BLUE;
            case "tomato": return 0xFF7F1D1D;
            case "nikki": return Ui.PINK;
            case "adguard": return 0xFF14532D;
            case "firewall": return Ui.AMBER;
            case "rpcd": return Ui.TEAL;
            default: return Ui.PURPLE;
        }
    }

    private ImageView serviceLogo(String key, int boxDp) {
        ImageView logo = new ImageView(this);
        logo.setImageDrawable(Icons.drawable(serviceIcon(key),
                Color.WHITE, Ui.dp(this, boxDp - 12)));
        logo.setBackground(Ui.rounded(serviceColor(key), 14, this));
        logo.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
        logo.setContentDescription("Logo " + Services.displayName(key));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.dp(this, boxDp), Ui.dp(this, boxDp));
        lp.setMargins(0, 0, Ui.dp(this, 10), 0);
        logo.setLayoutParams(lp);
        return logo;
    }

    private Button serviceActionButton(String key, String action, int icon,
                                       String label, int color) {
        String cmd = Services.cmdFor(key, action);
        Button b = Ui.serviceButton(this, icon, label, color);
        b.setOnClickListener(v -> requestCommand(cmd, false, b));
        cmdButtons.add(b);
        cmdByName.put(cmd, b);
        svcButtons.add(b);
        svcButtonKey.put(b, key);
        svcButtonAction.put(b, action);
        return b;
    }

    private void buildServiceCards(LinearLayout root) {
        TextView heading = Ui.text(this, "KONTROL LAYANAN", 14, 0xFF93C5FD, true);
        heading.setPadding(Ui.dp(this, 18), Ui.dp(this, 12), Ui.dp(this, 18), 0);
        root.addView(heading);
        svcNote = Ui.text(this,
                "Memeriksa layanan yang terpasang di STB…",
                12, Ui.MUTED, false);
        svcNote.setPadding(Ui.dp(this, 18), Ui.dp(this, 2), Ui.dp(this, 18), 0);
        root.addView(svcNote);

        for (String key : Services.APPS) {
            LinearLayout card = Ui.card(this);
            card.setPadding(Ui.dp(this, 14), Ui.dp(this, 12),
                    Ui.dp(this, 14), Ui.dp(this, 12));
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.addView(serviceLogo(key, 42));
            LinearLayout titles = new LinearLayout(this);
            titles.setOrientation(LinearLayout.VERTICAL);
            TextView name = Ui.text(this, Services.displayName(key), 16, Ui.TEXT, true);
            name.setSingleLine(true);
            titles.addView(name);
            // Sub satu baris utuh: keadaan + nyala/mati saat boot
            // digabung di sini (badge boot terpisah di 2.1 terpotong
            // "Nyala saa…" karena kolom badge sempit).
            TextView sub = Ui.text(this, "", 12.5f, Ui.MUTED, false);
            svcSub.put(key, sub);
            titles.addView(sub);
            head.addView(titles, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView badge = badge("…", Ui.MUTED);
            svcBadge.put(key, badge);
            head.addView(badge);
            card.addView(head);

            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setPadding(0, Ui.dp(this, 10), 0, 0);
            Button[] btns = {
                    serviceActionButton(key, "restart", Icons.RESTART,
                            Services.actionLabel("restart"), Ui.ORANGE),
                    serviceActionButton(key, "enable", Icons.CHECK,
                            Services.actionLabel("enable"), Ui.GREEN),
                    serviceActionButton(key, "disable", Icons.POWER,
                            Services.actionLabel("disable"), Ui.RED),
            };
            for (Button b : btns) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
                b.setLayoutParams(lp);
                actions.addView(b);
            }
            card.addView(actions);
            card.setVisibility(View.GONE); // sampai terbukti terpasang
            svcCards.put(key, card);
            root.addView(card);
        }

        // Layanan sistem: restart saja.
        LinearLayout sys = Ui.card(this);
        sys.addView(Ui.text(this, "Layanan sistem (restart saja)", 16, Ui.TEXT, true));
        for (String key : Services.SYSTEM) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(this, 9), 0, Ui.dp(this, 3));
            row.addView(serviceLogo(key, 40));
            LinearLayout titles = new LinearLayout(this);
            titles.setOrientation(LinearLayout.VERTICAL);
            LinearLayout nameRow = new LinearLayout(this);
            nameRow.setOrientation(LinearLayout.HORIZONTAL);
            nameRow.setGravity(Gravity.CENTER_VERTICAL);
            nameRow.addView(Ui.text(this, Services.displayName(key), 15.5f, Ui.TEXT, true));
            TextView badge = badge("…", Ui.MUTED);
            svcBadge.put(key, badge);
            nameRow.addView(badge);
            titles.addView(nameRow);
            TextView sub = Ui.text(this, "", 12, Ui.MUTED, false);
            svcSub.put(key, sub);
            titles.addView(sub);
            row.addView(titles, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button restart = serviceActionButton(key, "restart",
                    Icons.RESTART, Services.actionLabel("restart"), Ui.BLUE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    Ui.dp(this, 104), ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(Ui.dp(this, 6), 0, 0, 0);
            restart.setLayoutParams(lp);
            row.addView(restart);
            row.setVisibility(View.GONE); // sampai terbukti terpasang
            svcSysRows.put(key, row);
            sys.addView(row);
        }
        sys.setVisibility(View.GONE);
        svcSystemCard = sys;
        root.addView(sys);
        refreshServiceCards();
    }

    /** Auto-deteksi kartu layanan: HANYA yang diketahui terpasang
     *  yang tampil (aplikasi maupun layanan sistem). Belum diketahui
     *  / tidak terpasang = sembunyi sama sekali, keterangan jujur
     *  di bawah judul. Badge hanya JALAN/MATI, tidak terpotong. */
    private void refreshServiceCards() {
        List<String> apps = Services.visibleApps(serviceInfo);
        List<String> system = Services.visibleSystem(serviceInfo);
        for (String key : Services.ALL) {
            Services.Info info = serviceInfo.get(key);
            if (info == null) info = new Services.Info();
            boolean show = Services.visible(info);
            View card = svcCards.get(key);
            if (card != null) card.setVisibility(show ? View.VISIBLE : View.GONE);
            View row = svcSysRows.get(key);
            if (row != null) row.setVisibility(show ? View.VISIBLE : View.GONE);
            TextView badge = svcBadge.get(key);
            if (badge != null) {
                badge.setText(info.running ? "JALAN" : "MATI");
                badge.setBackground(Ui.rounded(
                        info.running ? Ui.GREEN : Ui.RED, 999, this));
            }
            TextView sub = svcSub.get(key);
            if (sub != null) {
                String boot = info.badgeEnabled();
                sub.setText(info.subText()
                        + (boot.isEmpty() ? "" : " • " + boot));
            }
        }
        if (svcSystemCard != null)
            svcSystemCard.setVisibility(system.isEmpty() ? View.GONE : View.VISIBLE);
        if (svcNote != null) {
            if (!apps.isEmpty() || !system.isEmpty())
                svcNote.setText("");
            else if (servicesReported)
                svcNote.setText("Tidak ada layanan tambahan.");
            else if (serviceCheckFailed)
                svcNote.setText("Layanan belum terdeteksi.");
            else if (prefs != null && prefs.configured())
                svcNote.setText("Memeriksa layanan…");
            else
                svcNote.setText("Belum diatur.");
        }
        refreshServiceButtons();
    }

    /** Tombol layanan hanya menyala bila terpasang menurut agen dan
     *  tidak ada perintah lain berjalan. */
    private void refreshServiceButtons() {
        for (Button b : svcButtons) {
            if (Ui.isBusy(b)) continue;
            Services.Info info = serviceInfo.get(svcButtonKey.get(b));
            boolean on = !busy && info != null && info.known && info.installed;
            b.setEnabled(on);
            // Enable/Disable: keadaan sekarang terang berwarna,
            // lawannya gelap redup (permintaan pengguna).
            String action = svcButtonAction.get(b);
            if (info != null && info.known && info.installed
                    && "enable".equals(action))
                Ui.paintChoice(b, Ui.GREEN, info.enabled);
            else if (info != null && info.known && info.installed
                    && "disable".equals(action))
                Ui.paintChoice(b, Ui.AMBER, !info.enabled);
            else
                b.setAlpha(on ? 1f : 0.45f);
        }
    }

    private void setStatusMessage(String msg) {
        if (statusRows == null) return;
        statusRows.removeAllViews();
        TextView t = Ui.text(this, msg, 15, Ui.TEXT, true);
        t.setLineSpacing(0, 1.25f);
        statusRows.addView(t);
    }

    private LinearLayout infoRow(String label, String value, int labelColor) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 5));
        TextView l = Ui.text(this, label, 12, labelColor, true);
        l.setSingleLine(true);
        row.addView(l, new LinearLayout.LayoutParams(Ui.dp(this, 118),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView v = Ui.text(this, value, 15, Color.WHITE, true);
        v.setLineSpacing(0, 1.15f);
        row.addView(v, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private TextView badge(String text, int color) {
        TextView b = Ui.text(this, text, 11, Color.WHITE, true);
        b.setSingleLine(true);
        b.setBackground(Ui.rounded(color, 999, this));
        b.setPadding(Ui.dp(this, 9), Ui.dp(this, 3), Ui.dp(this, 9), Ui.dp(this, 3));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(this, 6), 0, 0, 0);
        b.setLayoutParams(lp);
        return b;
    }

    /** Kartu status v1.2: label kecil bold berwarna + nilai besar bold,
     *  WAN per jalur dengan badge. Mengganti teks polos tipis v1.1. */
    @SuppressWarnings("unchecked")
    private void renderStatusRows(Map<String, Object> d) {
        // Agen sumber kebenaran mode akses (agen lama tanpa
        // access_mode = webui): sinkronkan cache + kartu mode.
        prefs.setAccessMode(AccessMode.syncFromStatus(prefs.accessMode(), d));
        paintRemoteState(Protocol.bool(d, "remote_enabled"));
        lastSshListening = Protocol.bool(d, "ssh_listening");
        lastWebUiListening = Protocol.bool(d, "webui_listening");
        paintLuciTerminal();
        if (modeSwitch != null) modeSwitch.refresh();
        serviceInfo = Services.parse(d);
        servicesReported = Services.reported(d);
        serviceCheckFailed = false;
        refreshServiceCards();
        statusRows.removeAllViews();
        String host = Protocol.str(d, "hostname");
        TextView hostView = Ui.text(this, host == null ? "OpenWrt" : host, 24, Color.WHITE, true);
        statusRows.addView(hostView);
        long up = Protocol.lng(d, "uptime_s", -1);
        statusRows.addView(infoRow("UPTIME", Format.uptime(up), 0xFF93C5FD));
        long total = Protocol.lng(d, "mem_total_kb", -1);
        long avail = Protocol.lng(d, "mem_avail_kb", -1);
        if (total > 0 && avail >= 0) {
            long used = Math.max(0, total - avail);
            int pct = (int) Math.round(used * 100.0 / total);
            statusRows.addView(infoRow("RAM", Format.mb(used) + " dari " + Format.mb(total)
                    + " (" + pct + "%)", 0xFFFBBF24));
            ProgressBar ram = new ProgressBar(this, null,
                    android.R.attr.progressBarStyleHorizontal);
            ram.setMax(100); ram.setProgress(pct);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 8));
            rlp.setMargins(Ui.dp(this, 118), 0, 0, Ui.dp(this, 4));
            ram.setLayoutParams(rlp);
            statusRows.addView(ram);
        }
        long dev = Protocol.lng(d, "devices_count", -1);
        if (dev >= 0) statusRows.addView(infoRow("PERANGKAT", dev + " online", 0xFFF9A8D4));
        Boolean nikki = Protocol.bool(d, "nikki");
        statusRows.addView(infoRow("NIKKI", nikki == null ? "tidak diketahui"
                : nikki ? "AKTIF" : "MATI", 0xFFC4B5FD));
        String parental = Protocol.str(d, "parental");
        statusRows.addView(infoRow("DZAPARENTAL",
                parental == null || parental.isEmpty() ? "tidak terdeteksi" : parental,
                0xFF6EE7B7));
        Object wansObj = d.get("wans");
        boolean wanShown = false;
        boolean wansReported = wansObj instanceof List && !((List<?>) wansObj).isEmpty();
        if (wansObj instanceof List) {
            for (Object o : (List<?>) wansObj) {
                if (!(o instanceof Map)) continue;
                Map<String, Object> w = (Map<String, Object>) o;
                if (!Format.wanActive(w)) continue; // WAN mati tidak tampil
                wanShown = true;
                String name = Protocol.str(w, "name");
                String ip = Protocol.str(w, "ipv4");
                if (ip == null) ip = Protocol.str(w, "ipv6");
                boolean prim = Boolean.TRUE.equals(Protocol.bool(w, "is_primary"));
                boolean def = Boolean.TRUE.equals(Protocol.bool(w, "is_default"));
                LinearLayout wanCard = new LinearLayout(this);
                wanCard.setOrientation(LinearLayout.VERTICAL);
                wanCard.setBackground(Ui.rounded(0xFF0F1B36, 12, this));
                wanCard.setPadding(Ui.dp(this, 12), Ui.dp(this, 9), Ui.dp(this, 12), Ui.dp(this, 9));
                LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                wlp.setMargins(0, Ui.dp(this, 5), 0, Ui.dp(this, 5));
                wanCard.setLayoutParams(wlp);
                LinearLayout wanHead = new LinearLayout(this);
                wanHead.setOrientation(LinearLayout.HORIZONTAL);
                wanHead.setGravity(Gravity.CENTER_VERTICAL);
                TextView wanName = Ui.text(this, "WAN " + (name == null ? "-" : name),
                        15, Color.WHITE, true);
                wanName.setSingleLine(true);
                wanHead.addView(wanName, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                wanHead.addView(badge("AKTIF", Ui.GREEN));
                if (prim) wanHead.addView(badge("JALUR UTAMA", Ui.BLUE));
                else if (def) wanHead.addView(badge("CADANGAN", Ui.AMBER));
                wanCard.addView(wanHead);
                TextView wanIp = Ui.text(this, ip == null ? "tidak ada IP" : ip,
                        16, 0xFFBFDBFE, true);
                wanIp.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
                wanIp.setPadding(0, Ui.dp(this, 3), 0, 0);
                wanCard.addView(wanIp);
                String gw = Protocol.str(w, "gateway");
                if (gw == null) gw = Protocol.str(w, "gateway6");
                String devName = Protocol.str(w, "device");
                String sub = (devName == null ? "" : devName)
                        + (gw == null ? "" : "  •  gateway " + gw);
                if (!sub.isEmpty()) {
                    TextView wanSub = Ui.text(this, sub, 12, Ui.MUTED, true);
                    wanSub.setPadding(0, Ui.dp(this, 2), 0, 0);
                    wanCard.addView(wanSub);
                }
                statusRows.addView(wanCard);
            }
        }
        if (wansReported && !wanShown)
            statusRows.addView(infoRow("WAN", "tidak ada jalur aktif", 0xFFFCA5A5));
        double temp = Protocol.dbl(d, "temp_c", -1);
        double load = Protocol.dbl(d, "load1", -1);
        if (temp > 0 || load >= 0)
            statusRows.addView(infoRow("SUHU / LOAD",
                    (temp > 0 ? String.format(Locale.ROOT, "%.0f°C", temp) : "-")
                    + "  •  " + (load >= 0 ? String.format(Locale.ROOT, "%.2f", load) : "-"),
                    0xFFFCA5A5));
        statusRows.addView(infoRow("KONEKSI", prefs.connectionBadge(),
                ConnectionMode.isLocal(prefs.connectionMode())
                        ? 0xFF86EFAC : 0xFF93C5FD));
        String ts = Protocol.str(d, "tailscale_ip");
        if (ts != null) statusRows.addView(infoRow("TAILSCALE", ts, 0xFFA5B4FC));
        Services.TinyFm tiny = Services.parseTinyFm(d);
        if (AccessMode.isTermfile(AccessMode.fromData(d))) {
            statusRows.addView(infoRow("FILE MANAGER",
                    "Native",
                    0xFFF9A8D4));
        } else if (tiny.known && tiny.installed) {
            // Konsisten auto-deteksi: yang tidak terpasang tidak tampil.
            statusRows.addView(infoRow("FILE MANAGER",
                    "TinyFM" + (tiny.luciPath != null && !tiny.luciPath.isEmpty()
                            ? " • " + tiny.luciPath : ""),
                    0xFFF9A8D4));
        }
        String accessMode = AccessMode.fromData(d);
        statusRows.addView(infoRow("MODE AKSES",
                AccessMode.label(accessMode),
                0xFF5EEAD4));
        Boolean webui = Protocol.bool(d, "webui_enabled");
        if (AccessMode.isTermfile(accessMode)) {
            statusRows.addView(infoRow("WEB UI",
                    "NONAKTIF", 0xFFC4B5FD));
        } else if (webui != null) {
            long wport = Protocol.lng(d, "webui_port", -1);
            statusRows.addView(infoRow("WEB UI",
                    webui ? "AKTIF" + (wport > 0 ? " • port " + wport : "")
                          : "NONAKTIF",
                    0xFFC4B5FD));
        }
    }

    private void refreshStatus(boolean manual) {
        if (!prefs.configured()) {
            if (manual) showNotConfigured();
            return;
        }
        if (manual) {
            // Refresh manual = perintah pengguna: spinner di tombol.
            if (busy || statusBusy) return;
            lastRefreshMs = System.currentTimeMillis();
            execute(Protocol.CMD_STATUS, null, false, false, refreshButton);
            return;
        }
        silentStatus();
    }

    /** Cek status latar: progress tampil jujur, tombol perintah dan
     *  mic tetap bisa dipakai; bila pengguna menekan perintah saat
     *  cek ini jalan, hasil cek dibuang (generasi berubah) agar
     *  tidak menimpa hasil perintah yang lebih baru. */
    private void silentStatus() {
        if (busy || statusBusy) return;
        statusBusy = true;
        lastRefreshMs = System.currentTimeMillis();
        final int gen = cmdGeneration;
        updateControls();
        exec.execute(() -> {
            AgentClient.Outcome o = AgentClient.send(
                    prefs.agentConfig(), prefs.agentKey(),
                    Protocol.CMD_STATUS, null);
            ui.post(() -> {
                statusBusy = false;
                updateControls();
                if (gen != cmdGeneration || busy) return; // sudah basi
                if (o.ok()) {
                    setDot(Ui.GREEN);
                    statusTitle.setText(RouteStatusLogic.title(
                            prefs.connectionMode(), true));
                    renderStatusRows(o.resp.data);
                    lastRefreshMs = System.currentTimeMillis();
                } else {
                    setDot(Ui.RED);
                    statusTitle.setText(RouteStatusLogic.title(
                            prefs.connectionMode(), false));
                    setStatusMessage(RouteStatusLogic.message(
                            prefs.connectionMode(), prefs.activeAddress(),
                            o.errorKind, o.friendly));
                    serviceCheckFailed = true;
                    refreshServiceCards();
                }
            });
        });
    }

    // ---------------- suara ----------------
    private void initTts() {
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int r = tts.setLanguage(new Locale("id", "ID"));
                ttsReady = r != TextToSpeech.LANG_MISSING_DATA
                        && r != TextToSpeech.LANG_NOT_SUPPORTED;
                if (!ttsReady) tts.setLanguage(Locale.getDefault());
                applyTtsVoiceChoice();
                ttsReady = true;
            }
        });
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) {
                ui.post(() -> { if (micFace != null) micFace.setState(FaceLogic.SPEAK); });
            }
            @Override public void onDone(String id) {
                ui.post(() -> { if (micFace != null
                        && micFace.getState() == FaceLogic.SPEAK)
                    micFace.setState(FaceLogic.IDLE); });
            }
            @Override public void onError(String id) { onDone(id); }
            @Override public void onRangeStart(String id, int start, int end, int frame) {
                ui.post(() -> { if (micFace != null) micFace.setSpeechLevel(0.75f); });
            }
        });
    }

    /** Terapkan suara/nada/kecepatan pilihan di Setting (v3.9).
     *  Pilihan yang sudah tidak ada di HP jatuh ke bawaan. */
    private void applyTtsVoiceChoice() {
        if (tts == null || prefs == null) return;
        try {
            String wanted = prefs.ttsVoiceName();
            if (!wanted.isEmpty() && tts.getVoices() != null) {
                for (android.speech.tts.Voice v : tts.getVoices()) {
                    if (wanted.equals(v.getName())) {
                        tts.setVoice(v);
                        break;
                    }
                }
            }
            tts.setPitch(prefs.ttsPitch());
            tts.setSpeechRate(prefs.ttsRate());
        } catch (Exception ignored) {
            // Mesin TTS HP bermasalah: suara bawaan tetap jalan.
        }
    }

    private void speak(String text) {
        if (tts != null && ttsReady && text != null && !text.isEmpty()) {
            if (micFace != null) micFace.setState(FaceLogic.SPEAK);
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarviswrt");
        }
    }

    private void onMicTap() {
        if (listening) {
            if (recognizer != null) recognizer.stopListening();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7);
            return;
        }
        startListening();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(code, perms, grants);
        if (code == 7 && grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) {
            startListening();
        } else if (code == 7) {
            heardText.setText("Izin mic ditolak.");
            if (micFace != null) micFace.setState(FaceLogic.FAIL);
        }
    }

    private void startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            heardText.setText("Suara tidak tersedia.");
            if (micFace != null) micFace.setState(FaceLogic.FAIL);
            return;
        }
        if (tts != null) tts.stop();
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle p) { setListeningUi(true); }
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float rms) {
                    if (micFace != null) micFace.setMicLevel(FaceLogic.micLevel(rms));
                }
                @Override public void onBufferReceived(byte[] b) {}
                @Override public void onEndOfSpeech() {}
                @Override public void onError(int error) {
                    setListeningUi(false);
                    if (micFace != null) micFace.setState(FaceLogic.FAIL);
                    String msg;
                    switch (error) {
                        case SpeechRecognizer.ERROR_NO_MATCH:
                        case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                            msg = "Tidak terdengar jelas."; break;
                        case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                            msg = "Izin mic belum diberikan."; break;
                        case SpeechRecognizer.ERROR_NETWORK:
                        case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                            msg = "Suara butuh internet."; break;
                        default:
                            msg = "Mic gagal (" + error + ").";
                    }
                    heardText.setText(msg);
                }
                @Override public void onResults(Bundle results) {
                    setListeningUi(false);
                    ArrayList<String> heard = results.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION);
                    onHeard(heard);
                }
                @Override public void onPartialResults(Bundle p) {
                    ArrayList<String> heard = p.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION);
                    if (heard != null && !heard.isEmpty())
                        heardText.setText("“" + heard.get(0) + "”");
                }
                @Override public void onEvent(int t, Bundle p) {}
            });
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID");
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        try {
            recognizer.startListening(intent);
            setListeningUi(true);
        } catch (RuntimeException e) {
            setListeningUi(false);
            heardText.setText("Mic gagal dimulai.");
        }
    }

    private void setListeningUi(boolean on) {
        listening = on;
        micLabel.setText(on ? "Mendengarkan…" : "Tekan lalu bicara");
        if (micFace != null) {
            micFace.setEnabled(true);
            micFace.setState(on ? FaceLogic.LISTEN : FaceLogic.THINK);
        }
    }

    private void onHeard(ArrayList<String> alternatives) {
        String text = alternatives == null || alternatives.isEmpty()
                ? "" : alternatives.get(0);
        String cmd = null;
        if (alternatives != null) {
            for (String candidate : alternatives) {
                cmd = CommandParse.parse(candidate);
                if (cmd != null) {
                    text = candidate;
                    break;
                }
            }
        }
        heardText.setText("Terdengar: “" + text + "”");
        if (cmd == null) {
            String msg = "Perintah tidak dikenali.";
            resultText.setText(msg);
            if (micFace != null) micFace.setState(FaceLogic.FAIL);
            speak("Perintah tidak dikenali.");
            return;
        }
        requestCommand(cmd, true, cmdByName.get(cmd), text);
    }
}
