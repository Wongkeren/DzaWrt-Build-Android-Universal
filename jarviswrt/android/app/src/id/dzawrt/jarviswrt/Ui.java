package id.dzawrt.jarviswrt;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.os.Handler;
import android.os.Looper;

/** Pembantu UI programmatic: colorful, tombol besar jelas, ringkas. */
public final class Ui {
    public static final int BG = 0xFF0B1226;
    public static final int CARD = 0xFF16213F;
    public static final int CARD_STROKE = 0xFF2A3A66;
    public static final int TEXT = 0xFFF1F5F9;
    public static final int MUTED = 0xFF94A3B8;
    public static final int BLUE = 0xFF2563EB;
    public static final int PURPLE = 0xFF7C3AED;
    public static final int ORANGE = 0xFFEA580C;
    public static final int GREEN = 0xFF16A34A;
    public static final int PINK = 0xFFDB2777;
    public static final int TEAL = 0xFF0D9488;
    public static final int RED = 0xFFDC2626;
    public static final int AMBER = 0xFFD97706;

    /** Warna tombol pilihan/status: AKTIF terang berwarna,
     *  TIDAK AKTIF gelap redup (permintaan pengguna: jelas sekilas,
     *  yang tidak aktif jangan ikut menyala). */
    public static final int CHOICE_OFF = 0xFF1E293B;
    public static final int CHOICE_OFF_TEXT = 0xFF7D90B5;

    public static void paintChoice(Button b, int activeColor,
                                   boolean active) {
        if (b == null || isBusy(b)) return;
        GradientDrawable g = rounded(active ? activeColor : CHOICE_OFF,
                16, b.getContext());
        if (!active) g.setStroke(dp(b.getContext(), 1), CARD_STROKE);
        b.setBackground(g);
        b.setTextColor(active ? Color.WHITE : CHOICE_OFF_TEXT);
        b.setAlpha(active ? 1f : 0.9f);
    }

    private Ui() {}

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable rounded(int color, float radiusDp, Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = rounded(CARD, 18, c);
        g.setStroke(dp(c, 1), CARD_STROKE);
        l.setBackground(g);
        l.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(c, 14), dp(c, 7), dp(c, 14), dp(c, 7));
        l.setLayoutParams(lp);
        return l;
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    public static Button bigButton(Context c, String label, int color) {
        Button b = new Button(c);
        b.setText(label);
        b.setTextSize(16);
        b.setTextColor(Color.WHITE);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        b.setBackground(rounded(color, 16, c));
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 8), dp(c, 10), dp(c, 8), dp(c, 10));
        b.setMinHeight(dp(c, 64));
        b.setMaxLines(2);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setIncludeFontPadding(false);
        return b;
    }

    public static Button smallButton(Context c, String label, int color) {
        Button b = bigButton(c, label, color);
        b.setTextSize(14);
        b.setMinHeight(dp(c, 44));
        return b;
    }

    /** Dua tombol sebanding dalam satu baris. */
    public static LinearLayout row2(Context c, View a, View b) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(c, 5), dp(c, 5), dp(c, 5), dp(c, 5));
        a.setLayoutParams(lp);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp2.setMargins(dp(c, 5), dp(c, 5), dp(c, 5), dp(c, 5));
        b.setLayoutParams(lp2);
        row.addView(a);
        row.addView(b);
        return row;
    }

    /** Tombol dengan ikon vektor di kiri (bukan emoji). */
    public static Button iconButton(Context c, int icon, String label, int color) {
        Button b = bigButton(c, label, color);
        android.graphics.drawable.Drawable d =
                Icons.drawable(icon, Color.WHITE, dp(c, 22));
        b.setCompoundDrawablesWithIntrinsicBounds(d, null, null, null);
        b.setCompoundDrawablePadding(dp(c, 8));
        return b;
    }

    public static Button smallIconButton(Context c, int icon, String label, int color) {
        Button b = iconButton(c, icon, label, color);
        b.setTextSize(14);
        b.setMinHeight(dp(c, 44));
        android.graphics.drawable.Drawable d =
                Icons.drawable(icon, Color.WHITE, dp(c, 18));
        b.setCompoundDrawablesWithIntrinsicBounds(d, null, null, null);
        return b;
    }

    /** Tombol header ringkas (README/Setting): lebar seperlunya saja,
     *  tidak mendesak judul sampai patah. Satu baris selalu. */
    public static Button headerButton(Context c, int icon, String label, int color) {
        Button b = iconButton(c, icon, label, color);
        b.setTextSize(13f);
        b.setSingleLine(true);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(c, 40));
        b.setMinimumHeight(dp(c, 40));
        b.setPadding(dp(c, 10), dp(c, 6), dp(c, 12), dp(c, 6));
        android.graphics.drawable.Drawable d =
                Icons.drawable(icon, Color.WHITE, dp(c, 16));
        b.setCompoundDrawablesWithIntrinsicBounds(d, null, null, null);
        b.setCompoundDrawablePadding(dp(c, 5));
        return b;
    }

    /** Tombol depan Remote yang ringkas (v2.1): lebih kecil dari
     *  bigButton supaya muat lebih banyak, tetap nyaman ditekan
     *  (tinggi minimal 52dp, di atas batas nyaman 48dp). */
    public static Button compactIconButton(Context c, int icon, String label, int color) {
        Button b = iconButton(c, icon, label, color);
        b.setTextSize(14.5f);
        b.setMinHeight(dp(c, 52));
        b.setMinimumHeight(dp(c, 52));
        b.setPadding(dp(c, 6), dp(c, 7), dp(c, 6), dp(c, 7));
        android.graphics.drawable.Drawable d =
                Icons.drawable(icon, Color.WHITE, dp(c, 19));
        b.setCompoundDrawablesWithIntrinsicBounds(d, null, null, null);
        b.setCompoundDrawablePadding(dp(c, 6));
        return b;
    }

    /** Tombol aksi kecil di kartu layanan: minimal 48dp, teks jelas.
     *  v2.2 (keluhan pengguna "Restar t"/"Disabl e"): label SATU baris
     *  tidak pernah patah per huruf — ikon lebih kecil, padding
     *  ramping, dan ukuran teks menyusut otomatis (autosize) bila
     *  layar sempit/font besar, bukan mematahkan kata. */
    public static Button serviceButton(Context c, int icon, String label, int color) {
        Button b = iconButton(c, icon, label, color);
        b.setTextSize(13f);
        b.setMinHeight(dp(c, 48));
        b.setMinimumHeight(dp(c, 48));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(c, 2), dp(c, 6), dp(c, 2), dp(c, 6));
        b.setSingleLine(true);
        b.setMaxLines(1);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setAutoSizeTextTypeUniformWithConfiguration(
                10, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        android.graphics.drawable.Drawable d =
                Icons.drawable(icon, Color.WHITE, dp(c, 14));
        b.setCompoundDrawablesWithIntrinsicBounds(d, null, null, null);
        b.setCompoundDrawablePadding(dp(c, 3));
        return b;
    }

    /** Chip ramping satu baris (toolbar Web UI): tinggi seragam,
     *  ikon kecil, tidak memakan ruang halaman. */
    public static Button slimChip(Context c, int icon, String label, int color) {
        Button b = smallIconButton(c, icon, label, color);
        b.setTextSize(13);
        b.setMinHeight(dp(c, 38));
        b.setMinimumHeight(dp(c, 38));
        b.setPadding(dp(c, 10), dp(c, 4), dp(c, 10), dp(c, 4));
        b.setSingleLine(true);
        b.setMaxLines(1);
        android.graphics.drawable.Drawable d =
                Icons.drawable(icon, Color.WHITE, dp(c, 16));
        b.setCompoundDrawablesWithIntrinsicBounds(d, null, null, null);
        b.setCompoundDrawablePadding(dp(c, 6));
        return b;
    }

    // --- Keadaan sibuk tombol: animasi spinner + "Sedang …", terkunci.
    // Keluhan pengguna v1.1: tombol tidak ada keterangan/animasi saat
    // tugas berjalan. Semua tombol async wajib lewat sini.
    private static final String[] SPIN = {"|", "/", "-", "\\"};
    private static final Handler BUSY_HANDLER = new Handler(Looper.getMainLooper());

    public static void startBusy(Button b, String busyLabel) {
        if (b == null) return;
        Object prev = b.getTag();
        if (prev instanceof BusyState) return;
        BusyState st = new BusyState();
        st.original = b.getText() == null ? "" : b.getText().toString();
        st.label = busyLabel;
        b.setTag(st);
        b.setEnabled(false);
        b.setAlpha(0.85f);
        Runnable tick = new Runnable() {
            @Override public void run() {
                if (b.getTag() != st) return;
                b.setText(SPIN[st.frame % SPIN.length] + "  " + st.label);
                st.frame++;
                BUSY_HANDLER.postDelayed(this, 140);
            }
        };
        st.tick = tick;
        tick.run();
    }

    public static void stopBusy(Button b) { stopBusy(b, null); }

    /** Berhenti sibuk; resultLabel (mis. "Berhasil") tampil sesaat. */
    public static void stopBusy(Button b, String resultLabel) {
        if (b == null) return;
        Object prev = b.getTag();
        if (!(prev instanceof BusyState)) { b.setEnabled(true); b.setAlpha(1f); return; }
        BusyState st = (BusyState) prev;
        BUSY_HANDLER.removeCallbacks(st.tick);
        b.setTag(null);
        b.setEnabled(true);
        b.setAlpha(1f);
        if (resultLabel != null && !resultLabel.isEmpty()) {
            b.setText(resultLabel);
            BUSY_HANDLER.postDelayed(() -> {
                if (b.getTag() == null) b.setText(st.original);
            }, 1600);
        } else {
            b.setText(st.original);
        }
    }

    public static boolean isBusy(Button b) {
        return b != null && b.getTag() instanceof BusyState;
    }

    private static final class BusyState {
        String original, label;
        int frame;
        Runnable tick;
    }

    /** Label sibuk per perintah agen (murni, teruji). */
    public static String busyLabelFor(String cmd) {
        if (VoiceCommands.isVoiceOnly(cmd)) return VoiceCommands.busyLabel(cmd);
        if (Protocol.CMD_STATUS.equals(cmd)) return "Sedang memeriksa status…";
        if (Protocol.CMD_DEVICES.equals(cmd)) return "Sedang mengambil perangkat…";
        if (Protocol.CMD_RESTART_NIKKI.equals(cmd)) return "Sedang merestart Nikki…";
        if (Protocol.CMD_WIFI_ON.equals(cmd)) return "Sedang menyalakan WiFi…";
        if (Protocol.CMD_WIFI_OFF.equals(cmd)) return "Sedang mematikan WiFi…";
        if (Protocol.CMD_REBOOT.equals(cmd)) return "Sedang merestart STB…";
        if (Protocol.CMD_POWEROFF.equals(cmd)) return "Sedang mematikan STB…";
        if (Protocol.CMD_WEBUI_ON.equals(cmd)) return "Sedang menyalakan Web UI…";
        if (Protocol.CMD_WEBUI_OFF.equals(cmd)) return "Sedang mematikan Web UI…";
        if (Protocol.CMD_MODE_TERMFILE.equals(cmd))
            return "Sedang pindah ke Hanya Terminal + File…";
        if (Protocol.CMD_MODE_WEBUI.equals(cmd))
            return "Sedang pindah ke Web UI LuCI…";
        if (Protocol.CMD_FILE_LIST.equals(cmd)) return "Sedang memuat daftar file…";
        if (Protocol.CMD_FILE_DOWNLOAD.equals(cmd)) return "Sedang mengunduh…";
        if (Protocol.CMD_FILE_UPLOAD.equals(cmd)) return "Sedang mengunggah…";
        if (Protocol.CMD_FILE_MKDIR.equals(cmd)) return "Sedang membuat folder…";
        if (Protocol.CMD_FILE_DELETE.equals(cmd)) return "Sedang menghapus…";
        String svc = Services.labelFor(cmd);
        if (svc != null) {
            if (svc.startsWith("Restart ")) return "Sedang merestart " + svc.substring(8) + "…";
            if (svc.startsWith("Enable ")) return "Sedang meng-enable " + svc.substring(7) + "…";
            if (svc.startsWith("Disable ")) return "Sedang men-disable " + svc.substring(8) + "…";
            return "Sedang " + svc + "…";
        }
        return "Sedang bekerja…";
    }

    public static void fadeIn(View v) {
        v.setAlpha(0f);
        v.setTranslationY(24f);
        v.animate().alpha(1f).translationY(0f).setDuration(350).start();
    }
}
