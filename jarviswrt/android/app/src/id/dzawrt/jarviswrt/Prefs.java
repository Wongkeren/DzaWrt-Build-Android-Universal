package id.dzawrt.jarviswrt;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Pengaturan sekali isi. Rahasia (kunci agen + password SSH)
 *  dienkripsi AES-GCM dengan kunci AndroidKeyStore, disimpan di
 *  SharedPreferences privat. Tidak pernah dicatat ke log.
 *  Bila KeyStore gagal di HP tertentu, cadangan jujur: prefs privat saja. */
public final class Prefs {
    private static final String FILE = "jarviswrt";
    private static final String ALIAS = "jarviswrt_secrets";
    private final SharedPreferences sp;

    // Cache dekripsi rahasia (fast respon): tanpa ini setiap ketuk
    // tombol mendekripsi ulang 4-6 rahasia di thread UI, dan tiap
    // dekripsi memuat AndroidKeyStore lagi. Cache hanya di memori
    // proses, dibersihkan setiap save(), tidak pernah ke log/disk.
    private static final ConcurrentHashMap<String, String> SECRET_CACHE =
            new ConcurrentHashMap<>();
    private static volatile SecretKey cachedKey;

    public Prefs(Context ctx) {
        sp = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        // v2.9: kunci privat SSH + passphrase dibuang dari HP.
        if (sp.contains("ssh_privkey") || sp.contains("ssh_passphrase")) {
            sp.edit().remove("ssh_privkey").remove("ssh_passphrase").apply();
            SECRET_CACHE.remove("ssh_privkey");
            SECRET_CACHE.remove("ssh_passphrase");
        }
        ensureConnectionMigration();
    }

    // --- koneksi Lokal/Jauh v2.5 ---
    /** Migrasi sekali alamat tunggal lama ke dua alamat terpisah
     *  (100.x -> Jauh, 192.168.x -> Lokal, Lokal bawaan
     *  192.168.1.1). Idempoten; kunci "address" lama tetap
     *  dicerminkan ke alamat aktif agar tidak ada pembaca lama
     *  yang tertinggal di alamat salah. */
    private void ensureConnectionMigration() {
        boolean done = sp.getBoolean("conn_v25", false);
        ConnectionMode.Migrated m = ConnectionMode.migrate(
                sp.getString("address", ""), sp.getString("ssh_host", ""),
                sp.getString("address_local", ""),
                sp.getString("address_remote", ""),
                sp.getString("connection_mode", ""), done);
        String active = m.active();
        if (!done
                || !m.local.equals(sp.getString("address_local", ""))
                || !m.remote.equals(sp.getString("address_remote", ""))
                || !m.mode.equals(sp.getString("connection_mode", ""))
                || !active.equals(sp.getString("address", ""))) {
            sp.edit().putString("address_local", m.local)
                    .putString("address_remote", m.remote)
                    .putString("connection_mode", m.mode)
                    .putString("address", active)
                    .putBoolean("conn_v25", true).apply();
        }
    }
    public String localAddress() {
        String a = sp.getString("address_local", "");
        return a == null || a.trim().isEmpty()
                ? ConnectionMode.DEFAULT_LOCAL : a.trim();
    }
    public String remoteAddress() {
        String a = sp.getString("address_remote", "");
        return a == null ? "" : a.trim();
    }
    public String connectionMode() {
        return ConnectionMode.normalize(
                sp.getString("connection_mode", ConnectionMode.REMOTE));
    }
    public boolean localMode() {
        return ConnectionMode.isLocal(connectionMode());
    }
    /** Alamat aktif mode terpilih: dipakai SEMUA fitur. */
    public String activeAddress() {
        return ConnectionMode.addressFor(
                connectionMode(), localAddress(), remoteAddress());
    }
    public String connectionBadge() {
        return ConnectionMode.badge(connectionMode(), activeAddress());
    }
    /** Ganti mode sekali ketuk; tersimpan + cermin alamat aktif. */
    public void setConnectionMode(String mode) {
        String m = ConnectionMode.normalize(mode);
        sp.edit().putString("connection_mode", m)
                .putString("address", ConnectionMode.addressFor(
                        m, localAddress(), remoteAddress()))
                .putBoolean("conn_v25", true).apply();
    }
    /** Simpan dua alamat + mode saja (pilihan di Pengaturan). */
    public void saveAddresses(String local, String remote, String mode) {
        String l = local == null || local.trim().isEmpty()
                ? ConnectionMode.DEFAULT_LOCAL : local.trim();
        String r = remote == null ? "" : remote.trim();
        String m = ConnectionMode.normalize(mode);
        sp.edit().putString("address_local", l)
                .putString("address_remote", r)
                .putString("connection_mode", m)
                .putString("address",
                        ConnectionMode.addressFor(m, l, r))
                .putBoolean("conn_v25", true).apply();
    }

    // --- alamat & kunci agen ---
    /** Alamat aktif (Lokal/Jauh terpilih). Nama lama dipertahankan
     *  agar semua fitur otomatis mengikuti mode koneksi. */
    public String address() { return activeAddress(); }
    public String agentKey() { return secret("agent_key"); }
    /** Siap perintah remote: alamat + kunci agen + kredensial SSH
     *  (perintah 2.1 lewat SSH exec). Pengguna lama tanpa kredensial
     *  SSH tetap bisa membuka Pengaturan untuk mengisinya sekali. */
    public boolean configured() {
        // Kunci agen tidak wajib diisi manual: bila kosong/berubah
        // sesudah flash ulang, HP mengambilnya otomatis lewat SSH
        // root tersimpan lalu menyimpannya terenkripsi.
        return !address().isEmpty() && hasSshCredentials();
    }
    public boolean hasAddressAndKey() {
        String k = agentKey();
        return !address().isEmpty() && k != null && !k.isEmpty();
    }
    public boolean hasSshCredentials() {
        String pw = sshPassword();
        return pw != null && !pw.isEmpty();
    }

    /** Konfigurasi SSH efektif untuk perintah agen: host selalu
     *  alamat aktif mode koneksi (Lokal/Jauh) + TOFU terminal. */
    public AgentClient.Config agentConfig() {
        AgentClient.Config c = new AgentClient.Config();
        c.host = effectiveSshHost();
        c.port = sshPort();
        c.user = sshUser();
        c.password = sshPassword();
        c.hostKeys = hostKeyStore();
        c.keySaver = key -> saveAgentKey(key);
        // v4.1: mode Jauh + Tailscale tertanam = SSH lewat proxy
        // SOCKS5 daemon tertanam, tanpa aplikasi Tailscale.
        if (!localMode() && tsEmbedded()) c.socksPort = TsLogic.SOCKS_PORT;
        return c;
    }
    public AgentClient.HostKeyStore hostKeyStore() {
        return new AgentClient.HostKeyStore() {
            @Override public String stored(String host, int port) {
                return hostKeyFingerprint(host, port);
            }
            @Override public void save(String host, int port, String fp) {
                saveHostKeyFingerprint(host, port, fp);
            }
        };
    }

    // --- SSH ---
    /** Alamat SSH khusus lama (v2.4): hanya dibaca migrasi v2.5
     *  ke slot Lokal/Jauh; tidak lagi menimpa alamat aktif. */
    public String sshHost() { return sp.getString("ssh_host", ""); }
    public int sshPort() { return sp.getInt("ssh_port", 22); }
    public String sshUser() {
        String u = sp.getString("ssh_user", "root");
        return u == null || u.trim().isEmpty() ? "root" : u.trim();
    }
    public String sshPassword() { return secret("ssh_password"); }
    public String effectiveSshHost() {
        return activeAddress();
    }

    // --- Tailscale tertanam v4.1 ---
    public boolean tsEmbedded() { return sp.getBoolean("ts_embedded", false); }
    public void setTsEmbedded(boolean v) {
        sp.edit().putBoolean("ts_embedded", v).apply();
    }
    public String tsAuthKey() { return secret("ts_auth_key"); }
    public void saveTsAuthKey(String key) {
        SECRET_CACHE.remove("ts_auth_key");
        SharedPreferences.Editor e = sp.edit();
        putSecret(e, "ts_auth_key", key == null ? "" : key.trim());
        e.apply();
    }

    // --- PIN ---
    public boolean pinEnabled() { return sp.getBoolean("pin_enabled", false); }
    public String pinHash() { return sp.getString("pin_hash", null); }
    public void setPin(String hash) {
        sp.edit().putBoolean("pin_enabled", hash != null)
                .putString("pin_hash", hash).apply();
    }

    // --- host key TOFU ---
    public String hostKeyFingerprint(String host, int port) {
        return sp.getString(HostKeyCheck.storageKey(host, port), null);
    }
    public void saveHostKeyFingerprint(String host, int port, String fp) {
        sp.edit().putString(HostKeyCheck.storageKey(host, port), fp).apply();
    }
    public void forgetHostKeys() {
        SharedPreferences.Editor e = sp.edit();
        for (String k : sp.getAll().keySet())
            if (k.startsWith("hostkey_")) e.remove(k);
        e.apply();
    }
    public boolean hasAnyHostKey() {
        for (String k : sp.getAll().keySet()) if (k.startsWith("hostkey_")) return true;
        return false;
    }

    // --- Web UI ---
    /** Port Web UI LuCI utama (agen 2.1), bawaan 80. Migrasi sekali:
     *  port khusus lama 18080 dipindah ke 80; pilihan eksplisit
     *  sesudahnya (disimpan lewat save) dihormati. */
    public int webPort() {
        int stored = sp.getInt("web_port", WebUiUrls.DEFAULT_PORT);
        boolean done = sp.getBoolean("web_port_v20", false);
        int port = WebUiUrls.migratePort(stored, done);
        if (port != stored || !done)
            sp.edit().putInt("web_port", port)
                    .putBoolean("web_port_v20", true).apply();
        return port;
    }
    public boolean webHttps() { return sp.getBoolean("web_https", false); }
    public boolean desktopMode() { return sp.getBoolean("web_desktop", false); }
    public void setDesktopMode(boolean v) { sp.edit().putBoolean("web_desktop", v).apply(); }
    public String certFingerprint(String host) {
        return sp.getString(CertDecision.storageKey(host), null);
    }
    public void saveCertFingerprint(String host, String fp) {
        sp.edit().putString(CertDecision.storageKey(host), fp).apply();
    }

    // --- mode akses v2.4 (webui | termfile) ---
    /** Cache lokal mode akses untuk tampilan awal. Agen sumber
     *  kebenaran: status agen menyinkronkan nilai ini (agen lama
     *  tanpa access_mode = webui). Bawaan webui = perilaku lama,
     *  install-over mempertahankan pilihan yang sudah tersimpan. */
    public String accessMode() {
        return AccessMode.normalize(sp.getString("access_mode", AccessMode.WEBUI));
    }
    public void setAccessMode(String mode) {
        sp.edit().putString("access_mode", AccessMode.normalize(mode)).apply();
    }
    public boolean termfileMode() {
        return AccessMode.isTermfile(accessMode());
    }

    // --- File Manager (Tiny File Manager, mode webui) ---
    /** URL File Manager pilihan pengguna / hasil deteksi; kosong bila
     *  belum pernah diatur. Install-over mempertahankan nilai ini. */
    public String fileManagerUrl() { return sp.getString("filemanager_url", ""); }
    public void setFileManagerUrl(String url) {
        sp.edit().putString("filemanager_url", url == null ? "" : url).apply();
    }

    // --- lain ---
    public float fontSp() {
        float f = sp.getFloat("font_sp", TerminalFont.DEFAULT_SP);
        // v2.0: huruf terminal 9,5sp -> 9sp atas permintaan pengguna.
        // Migrasi sekali hanya untuk yang masih di bawaan lama
        // (13 / 11,5 / 10,5 / 9,5sp); pilihan manual lain tidak
        // disentuh, dan sesudah migrasi pilihan manual (termasuk
        // kembali ke 9,5sp lewat A+) dihormati selamanya.
        if (!sp.getBoolean("font_v20", false)) {
            float migrated = TerminalFont.migrate(f, false);
            sp.edit().putFloat("font_sp", migrated)
                    .putBoolean("font_v14", true)
                    .putBoolean("font_v15", true)
                    .putBoolean("font_v20", true).apply();
            return migrated;
        }
        return f;
    }
    public void setFontSp(float v) {
        // Pilihan manual A+/A- tidak boleh dimigrasi sesudahnya.
        sp.edit().putFloat("font_sp", v)
                .putBoolean("font_v20", true).apply();
    }
    // --- suara lokal TTS v3.9 ---
    /** Nama suara TTS pilihan; kosong = bawaan HP. */
    public String ttsVoiceName() {
        String n = sp.getString("tts_voice_name", "");
        return n == null ? "" : n;
    }
    public float ttsPitch() {
        return VoiceChoice.clampPitch(sp.getFloat("tts_pitch", 1.0f));
    }
    public float ttsRate() {
        return VoiceChoice.clampRate(sp.getFloat("tts_rate", 1.0f));
    }
    /** Simpan pilihan suara langsung (auto-save di Setting). */
    public void saveTtsVoice(String name, float pitch, float rate) {
        sp.edit().putString("tts_voice_name", name == null ? "" : name)
                .putFloat("tts_pitch", VoiceChoice.clampPitch(pitch))
                .putFloat("tts_rate", VoiceChoice.clampRate(rate)).apply();
    }

    public boolean setupShown() { return sp.getBoolean("setup_shown", false); }
    public void setSetupShown() { sp.edit().putBoolean("setup_shown", true).apply(); }

    /** Simpan HANYA kunci rahasia agen (v2.2, permintaan pengguna):
     *  tombol Simpan Key khusus. Terenkripsi seperti rahasia lain.
     *  Mengembalikan pesan gagal, atau null bila berhasil.
     *  Pengaturan lain tidak disentuh sama sekali. */
    public String saveAgentKey(String formKey) {
        String err = KeySaveLogic.validate(formKey);
        if (err != null) return err;
        SECRET_CACHE.remove(KeySaveLogic.KEY_FIELD);
        SharedPreferences.Editor e = sp.edit();
        putSecret(e, KeySaveLogic.KEY_FIELD, KeySaveLogic.normalize(formKey));
        e.apply();
        return null;
    }

    /** Simpan global pengaturan. SENGAJA tanpa kunci rahasia agen:
     *  key hanya berubah lewat saveAgentKey (Simpan Key), jadi
     *  simpan global tidak pernah menimpa key — termasuk key yang
     *  sedang diubah di kolom tapi belum disimpan khusus. */
    public void save(String localAddress, String remoteAddress,
                     String connectionMode, int sshPort,
                     String sshUser, String sshPassword,
                     int webPort, boolean webHttps) {
        SECRET_CACHE.clear();
        String l = localAddress == null || localAddress.trim().isEmpty()
                ? ConnectionMode.DEFAULT_LOCAL : localAddress.trim();
        String r = remoteAddress == null ? "" : remoteAddress.trim();
        String m = ConnectionMode.normalize(connectionMode);
        SharedPreferences.Editor e = sp.edit();
        e.putString("address_local", l);
        e.putString("address_remote", r);
        e.putString("connection_mode", m);
        e.putString("address", ConnectionMode.addressFor(m, l, r));
        e.putBoolean("conn_v25", true);
        e.remove("ssh_host"); // sudah dimigrasi ke slot Lokal/Jauh
        e.putInt("ssh_port", sshPort);
        e.putInt("web_port", webPort);
        e.putBoolean("web_port_v20", true);
        e.putBoolean("web_https", webHttps);
        e.putString("ssh_user", sshUser);
        putSecret(e, "ssh_password", sshPassword);
        e.remove("ssh_privkey");
        e.remove("ssh_passphrase");
        e.apply();
    }

    // --- enkripsi rahasia ---
    private void putSecret(SharedPreferences.Editor e, String name, String value) {
        if (value == null || value.isEmpty()) { e.remove(name); return; }
        String enc = encrypt(value);
        e.putString(name, enc != null ? "enc:" + enc : "plain:" + value);
    }

    private String secret(String name) {
        String hit = SECRET_CACHE.get(name);
        if (hit != null) return hit;
        String v = sp.getString(name, null);
        if (v == null) return null;
        String plain;
        if (v.startsWith("enc:")) plain = decrypt(v.substring(4));
        else if (v.startsWith("plain:")) plain = v.substring(6);
        else plain = v;
        if (plain != null) SECRET_CACHE.put(name, plain);
        return plain;
    }

    private SecretKey key() throws Exception {
        SecretKey hit = cachedKey;
        if (hit != null) return hit;
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) {
            cachedKey = (SecretKey) ks.getKey(ALIAS, null);
            return cachedKey;
        }
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        cachedKey = gen.generateKey();
        return cachedKey;
    }

    private String encrypt(String plain) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = c.getIV();
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] all = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, all, 0, iv.length);
            System.arraycopy(ct, 0, all, iv.length, ct.length);
            return Base64.encodeToString(all, Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        }
    }

    private String decrypt(String encoded) {
        try {
            byte[] all = Base64.decode(encoded, Base64.NO_WRAP);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, all, 0, 12));
            return new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null; // kunci berubah/rusak: anggap belum diisi, minta isi ulang
        }
    }
}
