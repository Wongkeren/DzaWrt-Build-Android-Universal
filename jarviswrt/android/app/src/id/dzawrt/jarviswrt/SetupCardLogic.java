package id.dzawrt.jarviswrt;

/** Kartu pengaturan alamat File Manager (v2.3, keluhan pengguna:
 *  "Kalau udah setting harusnya hidden jangan tampil seperti itu
 *  menutupin"): sesudah alamat tersimpan/terhubung kartu
 *  DISEMBUNYIKAN otomatis agar isi file tampil penuh; tombol kecil
 *  Pengaturan (gear) membuka/menutupnya lagi bila perlu.
 *
 *  Aturan murni (diuji di sandbox, tanpa Android):
 *  - Buka tab dengan alamat tersimpan -> kartu langsung sembunyi.
 *  - Belum ada alamat tersimpan -> kartu tampil (memang perlu diisi).
 *  - Simpan & Buka / Deteksi otomatis berhasil -> kartu sembunyi.
 *  - Halaman selesai dimuat tanpa galat -> kartu tetap sembunyi,
 *    KECUALI pengguna membukanya sendiri lewat gear (tidak dilawan).
 *  - Muat gagal / deteksi gagal / tidak terpasang -> kartu tampil
 *    lagi otomatis agar alamat bisa diperbaiki.
 *  - Gear men-toggle kartu kapan pun.
 *  Keterangan status singkat hanya perlu tampil di luar kartu bila
 *  kartu sedang sembunyi, dan hanya sebentar (NOTICE_MS). */
public final class SetupCardLogic {
    /** Keterangan status di luar kartu tampil selama ini saja. */
    public static final long NOTICE_MS = 5_000;

    private boolean hasSavedUrl;
    private boolean cardVisible = true;
    private boolean manualOpen;

    /** Tab dibuka: alamat tersimpan ada -> langsung sembunyi. */
    public void onStart(boolean hasSavedUrl) {
        this.hasSavedUrl = hasSavedUrl;
        this.manualOpen = false;
        this.cardVisible = !hasSavedUrl;
    }

    /** Alamat baru tersimpan (manual atau hasil deteksi): sembunyi. */
    public void onSaved() {
        hasSavedUrl = true;
        manualOpen = false;
        cardVisible = false;
    }

    /** Halaman selesai dimuat tanpa galat: tetap sembunyi, kecuali
     *  pengguna sendiri yang membuka kartu lewat gear. */
    public void onLoadOk() {
        if (hasSavedUrl && !manualOpen) cardVisible = false;
    }

    /** Muat halaman gagal: tampilkan lagi agar bisa diperbaiki. */
    public void onLoadFailed() {
        manualOpen = false;
        cardVisible = true;
    }

    /** Deteksi gagal / tidak terpasang / alamat tidak terbaca:
     *  kartu tetap/ kembali tampil. */
    public void onSetupProblem() {
        manualOpen = false;
        cardVisible = true;
    }

    /** Tombol gear Pengaturan: buka bila sembunyi, tutup bila tampil. */
    public void toggleGear() {
        cardVisible = !cardVisible;
        manualOpen = cardVisible;
    }

    public boolean cardVisible() { return cardVisible; }
    public boolean hasSavedUrl() { return hasSavedUrl; }

    /** Keterangan status perlu baris sendiri di luar kartu hanya
     *  bila kartu sembunyi (kalau kartu tampil, keterangan sudah
     *  ada di dalam kartu, jangan dobel memakan ruang). */
    public boolean noticeOutsideCard() { return !cardVisible; }

    /** Keterangan sesaat sudah kedaluwarsa? */
    public static boolean noticeExpired(long shownAtMs, long nowMs) {
        return nowMs - shownAtMs >= NOTICE_MS;
    }
}
