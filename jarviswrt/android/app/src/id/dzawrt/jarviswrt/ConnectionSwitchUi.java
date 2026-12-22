package id.dzawrt.jarviswrt;

import android.app.Activity;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Kartu pilihan koneksi v2.5 (Remote + Pengaturan): 🏠 Lokal
 *  (LAN rumah, tanpa Tailscale) vs 🌍 Jauh (Tailscale), sekali
 *  ketuk. Semua fitur memakai alamat aktif. Deteksi otomatis
 *  mencoba TCP port SSH Lokal dulu, baru Jauh, dan jujur bila tidak ada
 *  yang terjangkau (mode tidak berubah). */
public final class ConnectionSwitchUi {
    public interface Callback {
        void onConnectionChanged(String mode, String message,
                                 boolean ok, boolean changed);
    }
    /** Sumber alamat: bawaan Prefs; Pengaturan memakai isian form
     *  agar ketuk/deteksi sekaligus menyimpan alamat form. */
    public interface AddressSource {
        String local();
        String remote();
        /** Simpan alamat + mode; kembalikan pesan gagal atau null. */
        String persist(String local, String remote, String mode);
    }

    private static final int PROBE_TIMEOUT_MS = 1500;
    private static final ExecutorService PROBE_EXEC =
            Executors.newCachedThreadPool();
    // Deteksi otomatis hanya sekali per proses aplikasi dibuka;
    // pilihan manual sesudahnya tidak ditimpa saat resume.
    private static volatile boolean autoDetectDone = false;

    private final Activity act;
    private final Prefs prefs;
    private final Callback callback;
    private final AddressSource source;
    private final LinearLayout card;
    private final Button localButton;
    private final Button remoteButton;
    private final Button detectButton;
    private final TextView badgeText;
    private final TextView statusText;
    private final TextView localStatusText;
    private final TextView remoteStatusText;
    private String localState = "belum dicek";
    private String remoteState = "belum dicek";
    private boolean busy = false;
    private Button resultButton;
    private long resultLabelUntil = 0;

    public ConnectionSwitchUi(Activity act, Prefs prefs, Callback callback) {
        this(act, prefs, callback, null);
    }

    public ConnectionSwitchUi(Activity act, Prefs prefs, Callback callback,
                              AddressSource source) {
        this.act = act;
        this.prefs = prefs;
        this.callback = callback;
        this.source = source != null ? source : new AddressSource() {
            @Override public String local() { return prefs.localAddress(); }
            @Override public String remote() { return prefs.remoteAddress(); }
            @Override public String persist(String local, String remote,
                                            String mode) {
                prefs.saveAddresses(local, remote, mode);
                return null;
            }
        };

        card = Ui.card(act);
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(act, "Koneksi", 17, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        badgeText = Ui.text(act, "", 12, Color.WHITE, true);
        badgeText.setSingleLine(true);
        badgeText.setPadding(Ui.dp(act, 10), Ui.dp(act, 4),
                Ui.dp(act, 10), Ui.dp(act, 4));
        head.addView(badgeText);
        card.addView(head);

        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        localButton = optionButton(ConnectionMode.LOCAL, Ui.GREEN);
        remoteButton = optionButton(ConnectionMode.REMOTE, Ui.BLUE);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l1.setMargins(0, 0, Ui.dp(act, 4), 0);
        localButton.setLayoutParams(l1);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l2.setMargins(Ui.dp(act, 4), 0, 0, 0);
        remoteButton.setLayoutParams(l2);
        row.addView(localButton);
        row.addView(remoteButton);
        card.addView(row);

        detectButton = Ui.smallIconButton(act, Icons.SEARCH,
                "Deteksi otomatis", Ui.PURPLE);
        detectButton.setSingleLine(true);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.setMargins(0, Ui.dp(act, 9), 0, 0);
        detectButton.setLayoutParams(dlp);
        detectButton.setOnClickListener(v -> detect(false, null));
        card.addView(detectButton);

        localStatusText = Ui.text(act, "", 12.5f, 0xFF86EFAC, true);
        localStatusText.setPadding(0, Ui.dp(act, 8), 0, 0);
        card.addView(localStatusText);
        remoteStatusText = Ui.text(act, "", 12.5f, 0xFF93C5FD, true);
        remoteStatusText.setPadding(0, Ui.dp(act, 3), 0, 0);
        card.addView(remoteStatusText);

        statusText = Ui.text(act, "", 12.5f, Ui.MUTED, true);
        statusText.setPadding(0, Ui.dp(act, 8), 0, 0);
        card.addView(statusText);
        refresh();
    }

    public View view() { return card; }

    private Button optionButton(String mode, int color) {
        Button b = Ui.bigButton(act, ConnectionMode.label(mode), color);
        b.setTextSize(15);
        b.setMinHeight(Ui.dp(act, 58));
        b.setMinimumHeight(Ui.dp(act, 58));
        b.setMaxLines(2);
        b.setPadding(Ui.dp(act, 4), Ui.dp(act, 6),
                Ui.dp(act, 4), Ui.dp(act, 6));
        b.setOnClickListener(v -> requestSwitch(mode, b));
        return b;
    }

    private String addressOf(String mode) {
        String a = ConnectionMode.isLocal(mode)
                ? source.local() : source.remote();
        return a == null ? "" : a.trim();
    }

    /** Perbarui badge + tanda AKTIF dari mode tersimpan. */
    public void refresh() {
        String mode = prefs.connectionMode();
        String active = ConnectionMode.addressFor(mode,
                addressOf(ConnectionMode.LOCAL),
                addressOf(ConnectionMode.REMOTE));
        badgeText.setText(ConnectionMode.badge(mode, active));
        badgeText.setBackground(Ui.rounded(
                ConnectionMode.isLocal(mode) ? Ui.GREEN : Ui.BLUE, 999, act));
        refreshButton(localButton, ConnectionMode.LOCAL, mode);
        refreshButton(remoteButton, ConnectionMode.REMOTE, mode);
        paintRouteLines();
        if (!Ui.isBusy(detectButton)) detectButton.setEnabled(!busy);
        if (!busy && System.currentTimeMillis() >= resultLabelUntil) {
            statusText.setTextColor(Ui.MUTED);
            statusText.setText("");
        }
    }

    private void refreshButton(Button b, String mode, String current) {
        if (Ui.isBusy(b)) return;
        boolean active = mode.equals(current);
        if (!(b == resultButton
                && System.currentTimeMillis() < resultLabelUntil)) {
            String addr = addressOf(mode);
            b.setText(ConnectionMode.label(mode)
                    + (active ? "  ✓ AKTIF" : "")
                    + "\n" + (addr.isEmpty() ? "belum diisi" : addr));
        }
        Ui.paintChoice(b,
                ConnectionMode.isLocal(mode) ? Ui.GREEN : Ui.BLUE, active);
        b.setEnabled(!busy);
    }

    private void paintRouteLines() {
        localStatusText.setText(RouteStatusLogic.routeLine(
                ConnectionMode.LOCAL, addressOf(ConnectionMode.LOCAL), localState));
        remoteStatusText.setText(RouteStatusLogic.routeLine(
                ConnectionMode.REMOTE, addressOf(ConnectionMode.REMOTE), remoteState));
    }

    private void setStatus(String message, boolean ok) {
        statusText.setText(message);
        statusText.setTextColor(ok ? 0xFF86EFAC : 0xFFFCA5A5);
    }

    private void finishResult(Button sourceButton, boolean ok) {
        resultButton = sourceButton;
        resultLabelUntil = System.currentTimeMillis() + 1650;
        Ui.stopBusy(sourceButton, ok ? "Berhasil" : "Gagal — coba lagi");
        statusText.postDelayed(this::refresh, 1700);
    }

    /** Pindah mode sekali ketuk (manual selalu menang). */
    private void requestSwitch(String target, Button sourceButton) {
        if (busy) return;
        String local = addressOf(ConnectionMode.LOCAL);
        String remote = addressOf(ConnectionMode.REMOTE);
        String targetAddress = ConnectionMode.addressFor(target, local, remote);
        AddressCheck.Checked checked =
                AddressCheck.checkForMode(target, targetAddress);
        if (!checked.valid()) {
            String msg = checked.error;
            setStatus(msg, false);
            Toast.makeText(act, msg, Toast.LENGTH_LONG).show();
            if (callback != null)
                callback.onConnectionChanged(prefs.connectionMode(),
                        msg, false, false);
            return;
        }
        boolean changed = !target.equals(prefs.connectionMode())
                || !checked.host.equals(prefs.activeAddress());
        busy = true;
        Ui.startBusy(sourceButton, "Sedang pindah ke "
                + ConnectionMode.label(target) + "…");
        setStatus("Pindah ke " + ConnectionMode.badge(target,
                checked.host) + "…", true);
        refreshButtonsOnly();
        PROBE_EXEC.execute(() -> {
            String err = source.persist(
                    ConnectionMode.isLocal(target) ? checked.host : local,
                    ConnectionMode.isLocal(target) ? remote : checked.host,
                    target);
            act.runOnUiThread(() -> {
                busy = false;
                if (err != null) {
                    String msg = "Gagal: " + err;
                    setStatus(msg, false);
                    finishResult(sourceButton, false);
                    Toast.makeText(act, msg, Toast.LENGTH_LONG).show();
                    if (callback != null) callback.onConnectionChanged(
                            prefs.connectionMode(), msg, false, false);
                    return;
                }
                if (ConnectionMode.isLocal(target)) localState = "dipilih manual";
                else remoteState = "dipilih manual";
                paintRouteLines();
                String msg = prefs.connectionBadge();
                setStatus(msg, true);
                finishResult(sourceButton, true);
                Toast.makeText(act, msg, Toast.LENGTH_SHORT).show();
                if (callback != null) callback.onConnectionChanged(
                        target, msg, true, changed);
            });
        });
    }

    private void refreshButtonsOnly() {
        String mode = prefs.connectionMode();
        refreshButton(localButton, ConnectionMode.LOCAL, mode);
        refreshButton(remoteButton, ConnectionMode.REMOTE, mode);
        detectButton.setEnabled(false);
    }

    /** Deteksi otomatis saat aplikasi dibuka (sekali per proses),
     *  lalu jalankan after (mis. refresh status alamat terpilih). */
    public void autoDetectOnce(Runnable after) {
        if (autoDetectDone) {
            if (after != null) after.run();
            return;
        }
        autoDetectDone = true;
        detect(true, after);
    }

    /** Coba TCP port SSH kedua alamat singkat & sejajar. */
    public void detect(boolean automatic, Runnable after) {
        if (busy) {
            if (after != null) after.run();
            return;
        }
        String localRaw = addressOf(ConnectionMode.LOCAL);
        String remoteRaw = addressOf(ConnectionMode.REMOTE);
        AddressCheck.Checked localChecked = AddressCheck.checkLocal(localRaw);
        AddressCheck.Checked remoteChecked =
                AddressCheck.checkRemote(remoteRaw);
        final String local = localChecked.valid() ? localChecked.host : "";
        final String remote = remoteChecked.valid() ? remoteChecked.host : "";
        final int port = prefs.sshPort();
        busy = true;
        Ui.startBusy(detectButton, "Sedang mendeteksi…");
        setStatus("Cek 🏠 Lokal dulu…", true);
        refreshButtonsOnly();
        PROBE_EXEC.execute(() -> {
            // Berurutan sesuai permintaan pengguna: Lokal dulu.
            // Jauh/Tailscale hanya dicoba bila Lokal gagal.
            boolean localOk = probe(local, port);
            boolean remoteOk = !localOk && probe(remote, port);
            String chosen = ConnectionMode.chooseDetected(
                    localOk, remoteOk, local, remote);
            String persistErr = null;
            boolean changed = false;
            if (chosen != null) {
                changed = !chosen.equals(prefs.connectionMode())
                        || !ConnectionMode.addressFor(chosen, local, remote)
                                .equals(prefs.activeAddress());
                persistErr = source.persist(local, remote, chosen);
            }
            final String fChosen = chosen;
            final String fErr = persistErr;
            final boolean fChanged = changed;
            act.runOnUiThread(() -> {
                busy = false;
                localState = localOk ? "terdeteksi" : "tidak terjangkau";
                remoteState = localOk ? "belum dicek (Lokal terpilih)"
                        : (remoteOk ? "terdeteksi" : "tidak terjangkau");
                paintRouteLines();
                String msg;
                boolean ok;
                if (fChosen != null && fErr == null) {
                    msg = ConnectionMode.detectMessage(localOk, remoteOk,
                            local, remote, fChosen);
                    ok = true;
                } else if (fChosen != null) {
                    msg = "Gagal simpan: " + fErr;
                    ok = false;
                } else {
                    msg = ConnectionMode.detectMessage(localOk, remoteOk,
                            local, remote, null);
                    ok = false;
                }
                setStatus(msg, ok);
                finishResult(detectButton, ok);
                if (!automatic || fChanged)
                    Toast.makeText(act, msg, Toast.LENGTH_LONG).show();
                if (callback != null) callback.onConnectionChanged(
                        prefs.connectionMode(), msg, ok,
                        ok && fChanged);
                if (after != null) after.run();
            });
        });
    }

    /** TCP connect singkat saja (bukan login SSH): alamat hidup? */
    static boolean probe(String host, int port) {
        if (host == null || host.trim().isEmpty()) return false;
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host.trim(), port),
                    PROBE_TIMEOUT_MS);
            return socket.isConnected();
        } catch (Exception e) {
            return false;
        } finally {
            try { socket.close(); } catch (Exception ignored) {}
        }
    }
}
