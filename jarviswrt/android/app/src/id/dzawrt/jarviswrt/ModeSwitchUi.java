package id.dzawrt.jarviswrt;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;

/** Pemilih mode akses v2.4 (kartu di Remote + Pengaturan, dan
 *  pengirim perintah bersama untuk tombol ganti mode di tab
 *  Web UI/File): "Web UI LuCI" vs "Hanya Terminal + File".
 *  Menekan pilihan mengirim mode_webui/mode_termfile ke agen
 *  (spinner + jujur bila gagal, mode lama tidak berubah),
 *  tersimpan lokal, dan disinkronkan dari status agen
 *  (agen sumber kebenaran). Tanpa daemon: satu perintah = satu
 *  koneksi SSH exec, hanya saat tombol ditekan. */
public final class ModeSwitchUi {
    public interface Callback {
        void onModeChanged(String mode);
    }
    public interface StatusSink {
        void show(String message, boolean ok);
    }

    private final Activity act;
    private final Prefs prefs;
    private final ExecutorService exec;
    private final Callback callback;
    private final LinearLayout card;
    private final Button webUiButton;
    private final Button termfileButton;
    private final TextView statusText;
    private boolean busy = false;
    // Label hasil spinner ("Berhasil"/"Gagal") dipulihkan Ui
    // sesudah 1,6 dtk; selama itu refresh tidak menimpa teks
    // tombol sumber, dan refresh susulan memasang tanda AKTIF.
    private Button resultButton;
    private long resultLabelUntil = 0;

    public ModeSwitchUi(Activity act, Prefs prefs, ExecutorService exec,
                        Callback callback) {
        this.act = act;
        this.prefs = prefs;
        this.exec = exec;
        this.callback = callback;

        card = Ui.card(act);
        card.addView(Ui.text(act, "Mode akses", 17, Ui.TEXT, true));

        webUiButton = optionButton(Icons.GLOBE, AccessMode.WEBUI, Ui.PURPLE);
        card.addView(webUiButton);
        termfileButton = optionButton(Icons.TERMINAL, AccessMode.TERMFILE, Ui.TEAL);
        card.addView(termfileButton);

        statusText = Ui.text(act, "", 12.5f, Ui.MUTED, true);
        statusText.setPadding(0, Ui.dp(act, 8), 0, 0);
        card.addView(statusText);
        refresh();
    }

    public View view() { return card; }

    private Button optionButton(int icon, String mode, int color) {
        Button b = Ui.iconButton(act, icon, AccessMode.label(mode), color);
        b.setTextSize(15);
        b.setMinHeight(Ui.dp(act, 52));
        b.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, Ui.dp(act, 4), 0, 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> requestSwitch(mode, b));
        return b;
    }

    /** Perbarui tanda AKTIF dari cache lokal (sesudah sinkron
     *  status agen / sesudah ganti mode berhasil). */
    public void refresh() {
        String mode = prefs.accessMode();
        refreshButton(webUiButton, AccessMode.WEBUI, mode);
        refreshButton(termfileButton, AccessMode.TERMFILE, mode);
        if (!busy) statusText.setText("");
    }

    private void refreshButton(Button b, String mode, String current) {
        if (Ui.isBusy(b)) return;
        boolean active = mode.equals(current);
        if (!(b == resultButton
                && System.currentTimeMillis() < resultLabelUntil))
            b.setText(AccessMode.label(mode) + (active ? "  ✓ AKTIF" : ""));
        Ui.paintChoice(b,
                AccessMode.isTermfile(mode) ? Ui.TEAL : Ui.PURPLE, active);
        b.setEnabled(!busy);
    }

    private void setStatus(String message, boolean ok) {
        statusText.setText(message);
        statusText.setTextColor(ok ? 0xFF86EFAC : 0xFFFCA5A5);
    }

    private void requestSwitch(String target, Button source) {
        if (busy) return;
        // Konfirmasi jelas: pindah mode mengubah akses LuCI dari HP.
        String title = AccessMode.isTermfile(target)
                ? "Pindah ke Hanya Terminal + File?"
                : "Pindah ke Web UI LuCI?";
        String message = AccessMode.isTermfile(target)
                ? "LuCI mati dari HP. Terminal + File tetap jalan."
                : "LuCI + TinyFM jalan lagi dari HP.";
        new AlertDialog.Builder(act)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Ya", (d, w) -> {
                    busy = true;
                    refresh();
                    sendMode(act, prefs, exec, source, target, mode -> {
                        busy = false;
                        refresh();
                        if (callback != null) callback.onModeChanged(mode);
                    }, (msg, ok) -> {
                        busy = false;
                        resultButton = source;
                        resultLabelUntil = System.currentTimeMillis() + 1650;
                        setStatus(msg, ok);
                        // Tombol hasil ("Berhasil"/"Gagal") tampil
                        // sesaat; tanda AKTIF diperbarui sesudahnya
                        // agar tidak ditimpa pemulihan label spinner.
                        statusText.postDelayed(this::refresh, 1700);
                        // Gagal: callback TIDAK dipanggil, agar layar
                        // pemanggil tidak menampilkan pesan sukses
                        // palsu; mode lama tetap, sebabnya di status.
                    });
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    /** Kirim mode_webui/mode_termfile ke agen dengan spinner di
     *  tombol. Berhasil: cache lokal = access_mode balasan agen
     *  (atau mode tujuan bila agen tidak mengulanginya), callback
     *  dipanggil. Gagal: cache lokal TIDAK berubah, sebab jujur
     *  disampaikan lewat status sink + toast. */
    public static void sendMode(Activity act, Prefs prefs, ExecutorService exec,
                                Button source, String target,
                                Callback callback, StatusSink status) {
        String cmd = AccessMode.cmdFor(target);
        if (!prefs.configured()) {
            String msg = "Atur koneksi + password SSH dulu.";
            if (status != null) status.show(msg, false);
            Toast.makeText(act, msg, Toast.LENGTH_LONG).show();
            return;
        }
        Ui.startBusy(source, Ui.busyLabelFor(cmd));
        if (status != null)
            status.show(Ui.busyLabelFor(cmd), true);
        exec.execute(() -> {
            AgentClient.Outcome o = AgentClient.send(
                    prefs.agentConfig(), prefs.agentKey(), cmd, null);
            act.runOnUiThread(() -> {
                if (o.ok()) {
                    String mode = AccessMode.reported(o.resp.data)
                            ? AccessMode.fromData(o.resp.data)
                            : AccessMode.normalize(target);
                    prefs.setAccessMode(mode);
                    Ui.stopBusy(source, "Berhasil");
                    String msg = AccessMode.label(mode) + " aktif.";
                    if (status != null) status.show(msg, true);
                    Toast.makeText(act, msg, Toast.LENGTH_LONG).show();
                    if (callback != null) callback.onModeChanged(mode);
                } else {
                    Ui.stopBusy(source, "Gagal — coba lagi");
                    String msg = "Gagal: " + ("unknown_cmd".equals(o.errorKind)
                            ? "agen lama. Perbarui agen." : o.friendly);
                    if (status != null) status.show(msg, false);
                    Toast.makeText(act, msg, Toast.LENGTH_LONG).show();
                }
            });
        });
    }
}
