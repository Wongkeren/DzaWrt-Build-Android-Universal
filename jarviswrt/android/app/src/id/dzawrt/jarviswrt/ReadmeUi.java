package id.dzawrt.jarviswrt;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;

/** README dalam aplikasi: semua penjelasan tinggal di sini,
 *  layar utama cukup label singkat (permintaan pengguna). */
public final class ReadmeUi {
    private ReadmeUi() {}

    public static Button button(Activity act) {
        Button b = Ui.headerButton(act, Icons.BOOK, "README", Ui.PURPLE);
        b.setSingleLine(true);
        b.setOnClickListener(v -> show(act));
        return b;
    }

    public static void show(Activity act) {
        TextView body = Ui.text(act, TEXT, 14.5f, Ui.TEXT, false);
        body.setTextIsSelectable(true);
        body.setPadding(Ui.dp(act, 20), Ui.dp(act, 14),
                Ui.dp(act, 20), Ui.dp(act, 18));
        ScrollView scroll = new ScrollView(act);
        scroll.setBackgroundColor(Ui.BG);
        scroll.addView(body);
        new AlertDialog.Builder(act)
                .setTitle("📖 README JarvisWrt")
                .setView(scroll)
                .setPositiveButton("Tutup", null)
                .show();
    }

    static final String TEXT =
            "MULAI\n"
            + "1. Pasang agen JarvisWrt di STB.\n"
            + "2. Tab Setting: isi alamat Lokal + Jauh dan password SSH root. Kunci agen tersinkron otomatis.\n"
            + "3. Simpan Key, lalu SIMPAN.\n"
            + "4. Tab Remote: nyalakan Saklar Remote.\n\n"

            + "KONEKSI\n"
            + "🏠 Lokal = WiFi/LAN rumah, tanpa Tailscale.\n"
            + "🌍 Jauh = Tailscale (100.x / MagicDNS).\n"
            + "Deteksi otomatis di tab Remote mencoba Lokal dulu. "
            + "Bila Lokal tidak terjangkau, baru mencoba Jauh/Tailscale.\n"
            + "Semua fitur mengikuti alamat aktif.\n\n"

            + "SAKLAR REMOTE\n"
            + "Bawaan OFF, tidak menyala sendiri saat STB boot. "
            + "Nyalakan/matikan dari tab Remote. Reboot + Matikan selalu minta konfirmasi.\n\n"

            + "MODE AKSES\n"
            + "Web UI LuCI = LuCI + TinyFM dari HP.\n"
            + "Hanya Terminal + File = LuCI mati dari HP/Tailscale; "
            + "Terminal + File native tetap jalan. LuCI lokal tetap bisa dibuka.\n\n"

            + "FILE MANAGER\n"
            + "Deteksi otomatis mencari lokasi TinyFM dulu, termasuk "
            + "admin/system/tinyfm dan admin/Nas/tinyfm. Link mengikuti lokasi yang ketemu. "
            + "Bila tidak ketemu, isi URL manual lewat tombol Setting di tab File.\n\n"

            + "SSH\n"
            + "Login memakai password root saja. Kunci privat + passphrase tidak dipakai lagi "
            + "dan data lamanya dibuang saat aplikasi diperbarui.\n"
            + "Kunci keamanan STB tersimpan terpisah untuk Lokal/Jauh. "
            + "Sesudah flash ulang, kunci baru diganti otomatis tanpa error.\n\n"

            + "WEB UI\n"
            + "Bawaan http port 80. Bila LuCI memakai https, ubah port 443 + centang https di tab Setting. "
            + "Login otomatis memakai user/password SSH tersimpan.\n\n"

            + "PIN\n"
            + "Bawaan OFF, tidak ada PIN bawaan. Menyalakan PIN wajib membuat PIN 4–8 angka "
            + "+ konfirmasi yang sama.\n\n"

            + "PERINTAH SUARA\n"
            + VoiceCommands.readmeText() + "\n\n"

            + "AMAN\n"
            + "Password + kunci agen terenkripsi di HP. Aplikasi hanya menghubungi alamat STB yang diisi. "
            + "Terminal SSH adalah akses root penuh, jadi jaga HP + password root.\n\n"

            + "BILA GAGAL\n"
            + "Lokal: cek satu WiFi/LAN + alamat Lokal.\n"
            + "Jauh: cek Tailscale HP + STB.\n"
            + "Cek Dropbear SSH nyala, password root benar, agen terpasang, Saklar Remote ON.";
}
