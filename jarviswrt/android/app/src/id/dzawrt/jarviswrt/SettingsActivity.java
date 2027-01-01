package id.dzawrt.jarviswrt;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Pengaturan inti saja. Deteksi koneksi + mode akses ada di
 *  tab Remote; penjelasan ada di README. */
public class SettingsActivity extends Activity {
    private Prefs prefs;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private EditText localAddress, remoteAddress, agentKey;
    private EditText sshPort, sshUser, sshPassword, webPort;
    private EditText pinCurrent, pinNew, pinConfirm;
    private CheckBox tsEmbeddedCheck;
    private EditText tsAuthKey;
    private TextView tsStatus, tsLog;
    private CheckBox webHttps;
    private TextView testResult, keyStatus, pinStatus;
    private Button saveKeyButton, pinSetButton, pinOffButton, showKeyButton;

    // Suara lokal TTS v3.9
    private TextToSpeech voiceTts;
    private boolean voiceTtsReady = false;
    private LinearLayout voiceListBox;
    private TextView voiceNote, voiceStatus, pitchLabel, rateLabel;
    private SeekBar pitchBar, rateBar;
    private Button maleButton, femaleButton, testVoiceButton;
    private final HashMap<String, Voice> voiceByName = new HashMap<>();
    private List<VoiceChoice.Info> shownVoices = new ArrayList<>();
    private String chosenVoice = "";
    private float chosenPitch = 1.0f;
    private float chosenRate = 1.0f;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = new Prefs(this);
        TsEmbedded.init(this, prefs);
        chosenVoice = prefs.ttsVoiceName();
        chosenPitch = prefs.ttsPitch();
        chosenRate = prefs.ttsRate();
        buildUi();
        loadValues();
        initVoiceTts();
        // v4.3: daemon langsung aktif saat Pengaturan dibuka
        // bila Tailscale tertanam dipilih.
        if (tsEmbeddedCheck.isChecked()) {
            TsEmbedded.autoStart();
            tsStatus.setText("Daemon Tailscale tertanam aktif "
                    + "otomatis. Tekan Login / Konek bila perlu login.");
        }
    }

    @Override
    protected void onPause() {
        // Kunci agen selalu tersembunyi lagi saat layar ditinggal.
        if (agentKey != null && agentKey.getTransformationMethod() == null) {
            agentKey.setTransformationMethod(
                    android.text.method.PasswordTransformationMethod.getInstance());
            if (showKeyButton != null) showKeyButton.setText("Lihat");
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (voiceTts != null) { voiceTts.stop(); voiceTts.shutdown(); }
        exec.shutdownNow();
        super.onDestroy();
    }

    private EditText field(LinearLayout parent, String label, String hint,
                           int inputType) {
        TextView l = Ui.text(this, label, 14, Ui.TEXT, true);
        l.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 4));
        parent.addView(l);
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTextColor(Ui.TEXT);
        e.setHintTextColor(Ui.MUTED);
        e.setTextSize(15);
        e.setSingleLine(true);
        e.setInputType(inputType);
        e.setBackground(Ui.rounded(0xFF0F1B36, 12, this));
        e.setPadding(Ui.dp(this, 12), Ui.dp(this, 10),
                Ui.dp(this, 12), Ui.dp(this, 10));
        e.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        parent.addView(e);
        return e;
    }

    private Button fullButton(LinearLayout parent, Button b, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, Ui.dp(this, topDp), 0, 0);
        b.setLayoutParams(lp);
        parent.addView(b);
        return b;
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 20));
        scroll.addView(root);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(this, 18), Ui.dp(this, 4),
                Ui.dp(this, 14), Ui.dp(this, 2));
        head.addView(Ui.text(this, "Pengaturan", 24, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(ReadmeUi.button(this));
        root.addView(head);

        LinearLayout conn = Ui.card(this);
        conn.addView(Ui.text(this, "Koneksi", 17, Ui.TEXT, true));
        localAddress = field(conn, "🏠 Lokal", "192.168.1.1",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        remoteAddress = field(conn, "🌍 Jauh (Tailscale)", "100.x / MagicDNS",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        agentKey = field(conn, "Kunci agen (otomatis)", "kosongkan = sinkron otomatis",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);

        LinearLayout keyButtons = new LinearLayout(this);
        keyButtons.setOrientation(LinearLayout.HORIZONTAL);
        keyButtons.setPadding(0, Ui.dp(this, 8), 0, 0);
        showKeyButton = Ui.smallIconButton(this, Icons.EYE, "Lihat", Ui.CARD_STROKE);
        showKeyButton.setSingleLine(true);
        showKeyButton.setOnClickListener(v -> {
            if (agentKey.getTransformationMethod() == null) {
                togglePassword(agentKey);
                showKeyButton.setText("Lihat");
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle("Tampilkan kunci agen?")
                    .setMessage("Kunci agen tersembunyi demi keamanan. "
                            + "Tampilkan hanya bila memang perlu.")
                    .setPositiveButton("Ya, tampilkan", (d, w) -> {
                        togglePassword(agentKey);
                        showKeyButton.setText("Sembunyi");
                    })
                    .setNegativeButton("Batal", null)
                    .show();
        });
        saveKeyButton = Ui.smallIconButton(this, Icons.SAVE, "Simpan IP + Key", Ui.GREEN);
        saveKeyButton.setSingleLine(true);
        saveKeyButton.setOnClickListener(v -> saveKeyOnly());
        LinearLayout.LayoutParams kb1 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        kb1.setMargins(0, 0, Ui.dp(this, 4), 0);
        showKeyButton.setLayoutParams(kb1);
        LinearLayout.LayoutParams kb2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        kb2.setMargins(Ui.dp(this, 4), 0, 0, 0);
        saveKeyButton.setLayoutParams(kb2);
        keyButtons.addView(showKeyButton);
        keyButtons.addView(saveKeyButton);
        conn.addView(keyButtons);
        keyStatus = Ui.text(this, "", 12.5f, Ui.MUTED, false);
        keyStatus.setPadding(0, Ui.dp(this, 6), 0, 0);
        conn.addView(keyStatus);

        Button test = Ui.iconButton(this, Icons.PLUG, "Tes Koneksi", Ui.BLUE);
        test.setOnClickListener(v -> testConnection(test));
        fullButton(conn, test, 10);
        testResult = Ui.text(this, "", 14, Ui.MUTED, false);
        testResult.setPadding(0, Ui.dp(this, 8), 0, 0);
        conn.addView(testResult);
        root.addView(conn);
        root.addView(buildTsCard());

        LinearLayout ssh = Ui.card(this);
        ssh.addView(Ui.text(this, "SSH", 17, Ui.TEXT, true));
        sshPort = field(ssh, "Port", "22", InputType.TYPE_CLASS_NUMBER);
        sshUser = field(ssh, "User", "root", InputType.TYPE_CLASS_TEXT);
        sshPassword = field(ssh, "Password root", "password root",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        root.addView(ssh);

        LinearLayout web = Ui.card(this);
        web.addView(Ui.text(this, "Web UI", 17, Ui.TEXT, true));
        webPort = field(web, "Port LuCI", "80", InputType.TYPE_CLASS_NUMBER);
        webHttps = new CheckBox(this);
        webHttps.setText("HTTPS");
        webHttps.setTextColor(Ui.TEXT);
        webHttps.setTextSize(15);
        webHttps.setPadding(0, Ui.dp(this, 8), 0, 0);
        web.addView(webHttps);
        root.addView(web);

        root.addView(buildVoiceCard());

        LinearLayout pin = Ui.card(this);
        pin.addView(Ui.text(this, "PIN", 17, Ui.TEXT, true));
        pinStatus = Ui.text(this, "", 14, Ui.MUTED, false);
        pinStatus.setPadding(0, Ui.dp(this, 4), 0, 0);
        pin.addView(pinStatus);
        pinCurrent = field(pin, "PIN saat ini", "PIN lama",
                InputType.TYPE_CLASS_NUMBER
                        | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pinNew = field(pin, "PIN baru 4–8 angka", "PIN baru",
                InputType.TYPE_CLASS_NUMBER
                        | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pinConfirm = field(pin, "Ulang PIN baru", "PIN baru lagi",
                InputType.TYPE_CLASS_NUMBER
                        | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pinSetButton = Ui.iconButton(this, Icons.LOCK, "Nyalakan PIN", Ui.PURPLE);
        pinSetButton.setOnClickListener(v -> setPin(pinSetButton));
        fullButton(pin, pinSetButton, 10);
        pinOffButton = Ui.smallButton(this, "Matikan PIN", Ui.CARD_STROKE);
        pinOffButton.setOnClickListener(v -> turnOffPin(pinOffButton));
        fullButton(pin, pinOffButton, 8);
        root.addView(pin);

        Button save = Ui.iconButton(this, Icons.SAVE, "SIMPAN", Ui.GREEN);
        save.setTextSize(17);
        save.setSingleLine(true);
        save.setOnClickListener(v -> saveAll(save));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(Ui.dp(this, 14), Ui.dp(this, 10),
                Ui.dp(this, 14), 0);
        save.setLayoutParams(slp);
        root.addView(save);

        TextView version = Ui.text(this, "JarvisWrt v4.3", 12, Ui.MUTED, false);
        version.setGravity(Gravity.CENTER);
        version.setPadding(0, Ui.dp(this, 12), 0, 0);
        root.addView(version);

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(Ui.BG);
        outer.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        outer.addView(Tabs.bar(this, Tabs.SETTINGS));
        setContentView(outer);
    }

    // ---------------- Tailscale tertanam v4.3 ----------------
    private LinearLayout buildTsCard() {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.text(this, "🌍 Tailscale tertanam", 17, Ui.TEXT, true));
        TextView sub = Ui.text(this,
                "JarvisWrt login ke tailnet sendiri dan konek otomatis "
                + "tanpa membuka aplikasi Tailscale. Tunnel hanya untuk "
                + "JarvisWrt (tanpa izin VPN, aplikasi Tailscale asli "
                + "tetap bisa jalan). Login pertama lewat browser atau "
                + "auth key; sesudah itu otomatis.",
                12.5f, Ui.MUTED, false);
        sub.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 6));
        card.addView(sub);
        tsEmbeddedCheck = new CheckBox(this);
        tsEmbeddedCheck.setText("Pakai Tailscale tertanam untuk mode Jauh");
        tsEmbeddedCheck.setTextColor(Ui.TEXT);
        tsEmbeddedCheck.setTextSize(15);
        card.addView(tsEmbeddedCheck);
        tsEmbeddedCheck.setOnCheckedChangeListener((v, on) -> {
            prefs.setTsEmbedded(on);
            if (on) {
                TsEmbedded.autoStart();
                tsStatus.setText("Daemon Tailscale tertanam "
                        + "dinyalakan…");
            }
        });
        tsAuthKey = field(card, "Auth key Tailscale (opsional)",
                "kosongkan = login browser sekali",
                InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        Button tsButton = Ui.iconButton(this, Icons.PLUG,
                "Login / Konek Tailscale tertanam", Ui.BLUE);
        tsButton.setOnClickListener(v -> connectTsEmbedded(tsButton));
        fullButton(card, tsButton, 10);
        tsStatus = Ui.text(this, "", 13, Ui.MUTED, false);
        tsStatus.setPadding(0, Ui.dp(this, 8), 0, 0);
        card.addView(tsStatus);
        // v4.3: log khusus Tailscale kecil saja
        TextView tsLogTitle = Ui.text(this, "Log Tailscale", 12,
                Ui.MUTED, true);
        tsLogTitle.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 2));
        card.addView(tsLogTitle);
        tsLog = Ui.text(this, TsEmbedded.smallLog(this), 11,
                Ui.MUTED, false);
        tsLog.setTypeface(android.graphics.Typeface.MONOSPACE);
        card.addView(tsLog);
        return card;
    }

    /** v4.3: URL login dibuka di browser begitu muncul
     *  (streaming), tanpa menunggu proses konek selesai. */
    private TsEmbedded.LoginListener tsLoginListener(TextView status) {
        return new TsEmbedded.LoginListener() {
            @Override public void onLoginUrl(String url) {
                ui.post(() -> {
                    status.setText("Halaman login Tailscale dibuka. "
                            + "Setujui di browser, lalu kembali "
                            + "ke JarvisWrt.");
                    status.setTextColor(Ui.MUTED);
                    try {
                        startActivity(new android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(url)));
                    } catch (RuntimeException ignored) {}
                });
            }
            @Override public void onProgress(String message) {
                ui.post(() -> status.setText(message));
            }
        };
    }

    private void connectTsEmbedded(Button button) {
        prefs.setTsEmbedded(tsEmbeddedCheck.isChecked());
        prefs.saveTsAuthKey(tsAuthKey.getText().toString());
        Ui.startBusy(button, "Menghubungkan…");
        tsStatus.setText("Menyalakan Tailscale tertanam…");
        tsStatus.setTextColor(Ui.MUTED);
        exec.execute(() -> {
            TsEmbedded.Result r = TsEmbedded.ensure(this, prefs, 45000,
                    tsLoginListener(tsStatus));
            ui.post(() -> {
                Ui.stopBusy(button, r.ok ? "Terhubung" : "Belum terhubung");
                tsStatus.setText(r.message);
                if (tsLog != null)
                    tsLog.setText(TsEmbedded.smallLog(this));
                tsStatus.setTextColor(r.ok ? 0xFF86EFAC : 0xFFFCA5A5);
            });
        });
    }

    // ---------------- suara lokal TTS v3.9 ----------------
    private LinearLayout buildVoiceCard() {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.text(this, "🎙 Suara lokal", 17, Ui.TEXT, true));
        TextView sub = Ui.text(this,
                "Suara jawaban JarvisWrt di HP ini. Pilihan tersimpan otomatis.",
                12.5f, Ui.MUTED, false);
        sub.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 6));
        card.addView(sub);

        maleButton = Ui.smallButton(this, "👨 Laki-laki", Ui.BLUE);
        femaleButton = Ui.smallButton(this, "👩 Perempuan", Ui.PINK);
        maleButton.setOnClickListener(v -> applyGenderPreset(true));
        femaleButton.setOnClickListener(v -> applyGenderPreset(false));
        card.addView(Ui.row2(this, maleButton, femaleButton));

        voiceListBox = new LinearLayout(this);
        voiceListBox.setOrientation(LinearLayout.VERTICAL);
        voiceListBox.setPadding(0, Ui.dp(this, 6), 0, 0);
        card.addView(voiceListBox);
        voiceNote = Ui.text(this, "Memuat daftar suara HP…",
                12.5f, Ui.MUTED, false);
        voiceNote.setPadding(0, Ui.dp(this, 6), 0, 0);
        card.addView(voiceNote);

        pitchLabel = Ui.text(this, "", 14, Ui.TEXT, true);
        pitchLabel.setPadding(0, Ui.dp(this, 12), 0, 0);
        card.addView(pitchLabel);
        pitchBar = voiceSeekBar();
        pitchBar.setProgress(VoiceChoice.toSlider(chosenPitch));
        pitchBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user) {
                    chosenPitch = VoiceChoice.fromSlider(p);
                    refreshVoiceLabels();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {
                saveVoiceChoice("Nada tersimpan ✓");
            }
        });
        card.addView(pitchBar);

        rateLabel = Ui.text(this, "", 14, Ui.TEXT, true);
        rateLabel.setPadding(0, Ui.dp(this, 8), 0, 0);
        card.addView(rateLabel);
        rateBar = voiceSeekBar();
        rateBar.setProgress(VoiceChoice.toSlider(chosenRate));
        rateBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user) {
                    chosenRate = VoiceChoice.fromSlider(p);
                    refreshVoiceLabels();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {
                saveVoiceChoice("Kecepatan tersimpan ✓");
            }
        });
        card.addView(rateBar);

        testVoiceButton = Ui.iconButton(this, Icons.MIC, "Tes Suara", Ui.PURPLE);
        testVoiceButton.setOnClickListener(v -> testVoice());
        fullButton(card, testVoiceButton, 10);
        voiceStatus = Ui.text(this, "", 13, Ui.MUTED, false);
        voiceStatus.setPadding(0, Ui.dp(this, 7), 0, 0);
        card.addView(voiceStatus);
        refreshVoiceLabels();
        return card;
    }

    private SeekBar voiceSeekBar() {
        SeekBar s = new SeekBar(this);
        s.setMax(100);
        s.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return s;
    }

    private void refreshVoiceLabels() {
        if (pitchLabel != null) pitchLabel.setText(
                "Nada (pitch): " + VoiceChoice.valueLabel(chosenPitch)
                + "  ·  rendah = laki-laki, tinggi = perempuan");
        if (rateLabel != null) rateLabel.setText(
                "Kecepatan: " + VoiceChoice.valueLabel(chosenRate));
        if (maleButton != null) Ui.paintChoice(maleButton, Ui.BLUE,
                chosenPitch <= 0.85f);
        if (femaleButton != null) Ui.paintChoice(femaleButton, Ui.PINK,
                chosenPitch >= 0.95f);
    }

    private void initVoiceTts() {
        voiceTts = new TextToSpeech(this, status -> {
            if (status != TextToSpeech.SUCCESS) {
                voiceNote.setText("Mesin suara (TTS) HP tidak bisa dibuka. "
                        + "Periksa Pengaturan HP > Keluaran text-to-speech.");
                return;
            }
            int r = voiceTts.setLanguage(new Locale("id", "ID"));
            if (r == TextToSpeech.LANG_MISSING_DATA
                    || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                voiceTts.setLanguage(Locale.getDefault());
            }
            voiceTtsReady = true;
            loadVoiceList();
            applyVoiceToTts();
        });
    }

    private void loadVoiceList() {
        voiceByName.clear();
        List<VoiceChoice.Info> all = new ArrayList<>();
        try {
            if (voiceTts.getVoices() != null) {
                for (Voice v : voiceTts.getVoices()) {
                    voiceByName.put(v.getName(), v);
                    String lang = v.getLocale() == null ? ""
                            : v.getLocale().toLanguageTag();
                    all.add(new VoiceChoice.Info(v.getName(), lang,
                            v.isNetworkConnectionRequired()));
                }
            }
        } catch (Exception ignored) {
            // Daftar suara tidak terbaca: catatan jujur di bawah.
        }
        shownVoices = VoiceChoice.displayList(all);
        chosenVoice = VoiceChoice.resolve(chosenVoice, shownVoices);
        voiceListBox.removeAllViews();

        Button def = Ui.smallButton(this,
                "Bawaan HP" + (chosenVoice.isEmpty() ? "  ✓ AKTIF" : ""),
                Ui.TEAL);
        Ui.paintChoice(def, Ui.TEAL, chosenVoice.isEmpty());
        def.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        def.setPadding(Ui.dp(this, 14), Ui.dp(this, 8),
                Ui.dp(this, 14), Ui.dp(this, 8));
        def.setOnClickListener(v -> chooseVoice(""));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.setMargins(0, Ui.dp(this, 4), 0, 0);
        def.setLayoutParams(dlp);
        voiceListBox.addView(def);

        for (int i = 0; i < shownVoices.size(); i++) {
            VoiceChoice.Info info = shownVoices.get(i);
            boolean active = info.name.equals(chosenVoice);
            Button b = Ui.smallButton(this,
                    VoiceChoice.label(info, i) + (active ? "  ✓ AKTIF" : ""),
                    Ui.PURPLE);
            b.setTextSize(13);
            b.setMaxLines(2);
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setPadding(Ui.dp(this, 14), Ui.dp(this, 8),
                    Ui.dp(this, 14), Ui.dp(this, 8));
            Ui.paintChoice(b, Ui.PURPLE, active);
            final String name = info.name;
            b.setOnClickListener(v -> chooseVoice(name));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, Ui.dp(this, 4), 0, 0);
            b.setLayoutParams(lp);
            voiceListBox.addView(b);
        }
        voiceNote.setText(VoiceChoice.note(shownVoices,
                VoiceChoice.hasIndonesian(all)));
    }

    private void chooseVoice(String name) {
        chosenVoice = name == null ? "" : name;
        saveVoiceChoice(chosenVoice.isEmpty()
                ? "Suara bawaan HP tersimpan ✓" : "Suara tersimpan ✓");
        loadVoiceList();
        testVoice();
    }

    /** Preset laki-laki/perempuan: pilih suara berlabel jelas bila
     *  ada, sekalian atur nada. Jalan juga bila HP hanya 1 suara. */
    private void applyGenderPreset(boolean male) {
        String gender = male ? VoiceChoice.GENDER_MALE
                : VoiceChoice.GENDER_FEMALE;
        String found = VoiceChoice.firstOfGender(shownVoices, gender);
        if (!found.isEmpty()) chosenVoice = found;
        chosenPitch = male ? VoiceChoice.PITCH_MALE
                : VoiceChoice.PITCH_FEMALE;
        if (pitchBar != null)
            pitchBar.setProgress(VoiceChoice.toSlider(chosenPitch));
        refreshVoiceLabels();
        saveVoiceChoice(found.isEmpty()
                ? (male ? "Nada laki-laki tersimpan ✓ (HP ini tidak "
                        + "melabeli suara laki-laki)"
                        : "Nada perempuan tersimpan ✓ (HP ini tidak "
                        + "melabeli suara perempuan)")
                : "Suara " + gender + " tersimpan ✓");
        loadVoiceList();
        testVoice();
    }

    private void saveVoiceChoice(String okText) {
        prefs.saveTtsVoice(chosenVoice, chosenPitch, chosenRate);
        applyVoiceToTts();
        if (voiceStatus != null) {
            voiceStatus.setText(okText);
            voiceStatus.setTextColor(0xFF86EFAC);
        }
        refreshVoiceLabels();
    }

    private void applyVoiceToTts() {
        if (voiceTts == null || !voiceTtsReady) return;
        try {
            Voice v = voiceByName.get(chosenVoice);
            if (v != null) voiceTts.setVoice(v);
            voiceTts.setPitch(chosenPitch);
            voiceTts.setSpeechRate(chosenRate);
        } catch (Exception ignored) {
            // Mesin TTS bermasalah: tes akan menampilkan gagal jujur.
        }
    }

    private void testVoice() {
        if (voiceTts == null || !voiceTtsReady) {
            voiceStatus.setText("Suara HP belum siap, tunggu sebentar "
                    + "lalu tekan Tes Suara lagi.");
            voiceStatus.setTextColor(0xFFFBBF24);
            return;
        }
        applyVoiceToTts();
        Ui.startBusy(testVoiceButton, "Sedang bicara…");
        int r = voiceTts.speak(VoiceChoice.SAMPLE,
                TextToSpeech.QUEUE_FLUSH, null, "jarviswrt-tes-suara");
        ui.postDelayed(() -> Ui.stopBusy(testVoiceButton,
                r == TextToSpeech.SUCCESS ? "Tes selesai" : "Gagal"), 2600);
        if (r != TextToSpeech.SUCCESS) {
            voiceStatus.setText("Tes suara gagal di mesin TTS HP ini.");
            voiceStatus.setTextColor(0xFFFCA5A5);
        }
    }

    private boolean togglePassword(EditText e) {
        boolean hidden = e.getTransformationMethod() != null;
        e.setTransformationMethod(hidden ? null
                : android.text.method.PasswordTransformationMethod.getInstance());
        e.setSelection(e.getText().length());
        return hidden;
    }

    private void loadValues() {
        localAddress.setText(prefs.localAddress());
        remoteAddress.setText(prefs.remoteAddress());
        String k = prefs.agentKey();
        agentKey.setText(k == null ? "" : k);
        sshPort.setText(String.valueOf(prefs.sshPort()));
        sshUser.setText(prefs.sshUser());
        String pw = prefs.sshPassword();
        sshPassword.setText(pw == null ? "" : pw);
        webPort.setText(String.valueOf(prefs.webPort()));
        webHttps.setChecked(prefs.webHttps());
        tsEmbeddedCheck.setChecked(prefs.tsEmbedded());
        String tak = prefs.tsAuthKey();
        tsAuthKey.setText(tak == null ? "" : tak);
        refreshPinStatus();
    }

    private void refreshPinStatus() {
        boolean on = prefs.pinEnabled() && prefs.pinHash() != null;
        pinStatus.setText(on ? "PIN AKTIF" : "PIN MATI");
        pinStatus.setTextColor(on ? 0xFF86EFAC : Ui.MUTED);
        if (pinSetButton != null && !Ui.isBusy(pinSetButton))
            pinSetButton.setText(on ? "Ubah PIN" : "Nyalakan PIN");
        if (pinOffButton != null && !Ui.isBusy(pinOffButton)) {
            pinOffButton.setEnabled(on);
            pinOffButton.setAlpha(on ? 1f : 0.45f);
        }
    }

    private String[] validatedFormAddresses(boolean forTest) {
        String localText = localAddress.getText().toString().trim();
        AddressCheck.Checked lc = localText.isEmpty()
                ? AddressCheck.checkLocal(ConnectionMode.DEFAULT_LOCAL)
                : AddressCheck.checkLocal(localText);
        if (!lc.valid()) {
            String msg = "Lokal: " + lc.error;
            if (forTest) testResult.setText(msg);
            else Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            localAddress.requestFocus();
            return null;
        }
        String remoteText = remoteAddress.getText().toString().trim();
        String remote = "";
        if (!remoteText.isEmpty()) {
            AddressCheck.Checked rc = AddressCheck.checkRemote(remoteText);
            if (!rc.valid()) {
                String msg = "Jauh: " + rc.error;
                if (forTest) testResult.setText(msg);
                else Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                remoteAddress.requestFocus();
                return null;
            }
            remote = rc.host;
        } else if (!prefs.localMode()) {
            String msg = "Alamat Jauh kosong.";
            if (forTest) testResult.setText(msg);
            else Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            remoteAddress.requestFocus();
            return null;
        }
        return new String[]{lc.host, remote};
    }

    private int parsePort(EditText field, int fallback) {
        try {
            int p = Integer.parseInt(field.getText().toString().trim());
            return p >= 1 && p <= 65535 ? p : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private AgentClient.Config formConfig(String host) {
        AgentClient.Config c = new AgentClient.Config();
        c.host = host;
        c.port = parsePort(sshPort, 22);
        c.user = sshUser.getText().toString().trim();
        c.password = sshPassword.getText().toString();
        c.hostKeys = prefs.hostKeyStore();
        c.keySaver = key -> prefs.saveAgentKey(key);
        if (!prefs.localMode() && tsEmbeddedCheck.isChecked())
            c.socksPort = TsLogic.SOCKS_PORT;
        return c;
    }

    private void testConnection(Button test) {
        String[] addresses = validatedFormAddresses(true);
        if (addresses == null) return;
        String host = ConnectionMode.addressFor(
                prefs.connectionMode(), addresses[0], addresses[1]);
        String key = agentKey.getText().toString().trim();
        AgentClient.Config cfg = formConfig(host);
        if (!cfg.hasSshCredentials()) {
            testResult.setText("Password SSH kosong.");
            sshPassword.requestFocus();
            return;
        }
        Ui.startBusy(test, "Sedang tes…");
        testResult.setText("Tes " + ConnectionMode.badge(
                prefs.connectionMode(), host) + "…");
        prefs.setTsEmbedded(tsEmbeddedCheck.isChecked());
        prefs.saveTsAuthKey(tsAuthKey.getText().toString());
        exec.execute(() -> {
            if (cfg.socksPort > 0) {
                TsEmbedded.Result tr = TsEmbedded.ensure(this, prefs, 45000,
                        tsLoginListener(testResult));
                if (!tr.ok) {
                    ui.post(() -> {
                        Ui.stopBusy(test, "Gagal");
                        testResult.setText(tr.message);
                        testResult.setTextColor(0xFFFCA5A5);
                    });
                    return;
                }
            }
            AgentClient.Outcome o = AgentClient.send(
                    cfg, key, Protocol.CMD_STATUS, null);
            ui.post(() -> {
                if (o.ok()) {
                    Ui.stopBusy(test, "Terhubung");
                    prefs.setAccessMode(AccessMode.syncFromStatus(
                            prefs.accessMode(), o.resp.data));
                    String name = Protocol.str(o.resp.data, "hostname");
                    if (o.keySynced) {
                        agentKey.setText(prefs.agentKey());
                        keyStatus.setText("Kunci tersinkron otomatis ✓");
                        keyStatus.setTextColor(0xFF86EFAC);
                    }
                    testResult.setText("Terhubung"
                            + (name == null ? "." : ": " + name + ".")
                            + (o.keySynced ? " Kunci agen tersinkron otomatis." : ""));
                    testResult.setTextColor(0xFF86EFAC);
                } else {
                    Ui.stopBusy(test, "Gagal");
                    testResult.setText(o.friendly);
                    testResult.setTextColor(0xFFFCA5A5);
                }
            });
        });
    }

    private void saveKeyOnly() {
        // Satu tombol menyimpan IP + key sekaligus (v4.0):
        // tidak perlu simpan global lagi sesudahnya.
        String[] addresses = validatedFormAddresses(false);
        if (addresses == null) return;
        int port = parsePort(sshPort, -1);
        int wPort = parsePort(webPort, -1);
        if (port < 0 || wPort < 0) {
            Toast.makeText(this, "Port tidak valid.", Toast.LENGTH_LONG).show();
            return;
        }
        final String fLocal = addresses[0];
        final String fRemote = addresses[1];
        final String fMode = prefs.connectionMode();
        final String fUser = sshUser.getText().toString().trim();
        final String fPw = sshPassword.getText().toString();
        final boolean fHttps = webHttps.isChecked();
        String formKey = agentKey.getText().toString();
        String err = KeySaveLogic.validate(formKey);
        if (err != null) {
            keyStatus.setText(err);
            keyStatus.setTextColor(0xFFFCA5A5);
            agentKey.requestFocus();
            return;
        }
        Ui.startBusy(saveKeyButton, "Menyimpan…");
        exec.execute(() -> {
            prefs.save(fLocal, fRemote, fMode, port, fUser, fPw, wPort, fHttps);
            String saveErr = prefs.saveAgentKey(formKey);
            ui.post(() -> {
                if (saveErr != null) {
                    Ui.stopBusy(saveKeyButton, "Gagal");
                    keyStatus.setText(saveErr);
                    keyStatus.setTextColor(0xFFFCA5A5);
                    return;
                }
                Ui.stopBusy(saveKeyButton, "Tersimpan");
                agentKey.setText(KeySaveLogic.normalize(formKey));
                keyStatus.setText("Key tersimpan ✓");
                keyStatus.setTextColor(0xFF86EFAC);
                // v4.1: simpan IP langsung konek otomatis.
                prefs.setTsEmbedded(tsEmbeddedCheck.isChecked());
                prefs.saveTsAuthKey(tsAuthKey.getText().toString());
                if (tsEmbeddedCheck.isChecked() && !prefs.localMode())
                    testConnection(saveKeyButton);
            });
        });
    }

    private void saveAll(Button save) {
        String[] addresses = validatedFormAddresses(false);
        if (addresses == null) return;
        int port = parsePort(sshPort, -1);
        if (port < 0) {
            Toast.makeText(this, "Port SSH tidak valid.", Toast.LENGTH_LONG).show();
            sshPort.requestFocus();
            return;
        }
        int wPort = parsePort(webPort, -1);
        if (wPort < 0) {
            Toast.makeText(this, "Port LuCI tidak valid.", Toast.LENGTH_LONG).show();
            webPort.requestFocus();
            return;
        }
        Ui.startBusy(save, "Menyimpan…");
        final boolean keyDirty = KeySaveLogic.isDirty(
                agentKey.getText().toString(), prefs.agentKey());
        final String fLocal = addresses[0];
        final String fRemote = addresses[1];
        final String fMode = prefs.connectionMode();
        final String fUser = sshUser.getText().toString().trim();
        final String fPw = sshPassword.getText().toString();
        final boolean fHttps = webHttps.isChecked();
        final String formKey = agentKey.getText().toString();
        exec.execute(() -> {
            prefs.save(fLocal, fRemote, fMode, port, fUser, fPw, wPort, fHttps);
            // Simpan global sekalian menyimpan key (v4.0), tidak 2x.
            if (keyDirty && KeySaveLogic.validate(formKey) == null)
                prefs.saveAgentKey(formKey);
            ui.post(() -> {
                Ui.stopBusy(save, "Tersimpan");
                localAddress.setText(prefs.localAddress());
                remoteAddress.setText(prefs.remoteAddress());
                keyStatus.setText("IP + Key tersimpan \u2713");
                keyStatus.setTextColor(0xFF86EFAC);
                Toast.makeText(this, "Tersimpan.", Toast.LENGTH_SHORT).show();
                ui.postDelayed(this::finish, 350);
            });
        });
    }

    private void setPin(Button pinSet) {
        String newPin = pinNew.getText().toString().trim();
        String confirmPin = pinConfirm.getText().toString().trim();
        String current = pinCurrent.getText().toString().trim();
        boolean wasOn = prefs.pinEnabled() && prefs.pinHash() != null;
        String err = PinFlow.validateNewPin(newPin, confirmPin);
        if (err != null) {
            Toast.makeText(this, err, Toast.LENGTH_LONG).show();
            (newPin.isEmpty() || !PinHash.validPinFormat(newPin)
                    ? pinNew : pinConfirm).requestFocus();
            return;
        }
        Ui.startBusy(pinSet, "Menyimpan PIN…");
        exec.execute(() -> {
            PinFlow flow = new PinFlow(prefs.pinHash());
            String flowErr = flow.enabled()
                    ? flow.change(current, newPin, confirmPin)
                    : flow.enable(newPin, confirmPin);
            ui.post(() -> {
                if (flowErr != null) {
                    Ui.stopBusy(pinSet, "Gagal");
                    Toast.makeText(this, flowErr, Toast.LENGTH_LONG).show();
                    pinCurrent.requestFocus();
                    refreshPinStatus();
                    return;
                }
                prefs.setPin(flow.hash());
                Ui.stopBusy(pinSet, "PIN aktif");
                pinCurrent.setText("");
                pinNew.setText("");
                pinConfirm.setText("");
                refreshPinStatus();
            });
        });
    }

    private void turnOffPin(Button pinOff) {
        if (!prefs.pinEnabled() || prefs.pinHash() == null) return;
        String current = pinCurrent.getText().toString().trim();
        if (current.isEmpty()) {
            Toast.makeText(this, "Isi PIN saat ini.", Toast.LENGTH_LONG).show();
            pinCurrent.requestFocus();
            return;
        }
        Ui.startBusy(pinOff, "Mematikan PIN…");
        exec.execute(() -> {
            PinFlow flow = new PinFlow(prefs.pinHash());
            String flowErr = flow.disable(current);
            ui.post(() -> {
                if (flowErr != null) {
                    Ui.stopBusy(pinOff, "PIN salah");
                    Toast.makeText(this, flowErr, Toast.LENGTH_LONG).show();
                    pinCurrent.requestFocus();
                    refreshPinStatus();
                    return;
                }
                prefs.setPin(null);
                Ui.stopBusy(pinOff, "PIN mati");
                pinCurrent.setText("");
                pinNew.setText("");
                pinConfirm.setText("");
                refreshPinStatus();
            });
        });
    }
}
