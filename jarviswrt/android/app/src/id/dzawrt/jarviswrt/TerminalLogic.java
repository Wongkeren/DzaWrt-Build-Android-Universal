package id.dzawrt.jarviswrt;

/** Kebijakan sesi terminal (v2.2): keyboard dibuka/ditutup, resize,
 *  rotasi, dan perubahan fokus TIDAK boleh memutus atau menyambung
 *  ulang sesi SSH. Sambung hanya bila belum terhubung (atau pengguna
 *  menekan Sambung ulang), sambung ulang otomatis hanya bila sesi
 *  benar-benar putus (EOF/error) dan bukan karena pengguna sendiri.
 *
 *  Akar keluhan pengguna (2.1): keyboard dibuka -> adjustResize ->
 *  TerminalView berubah ukuran berkali-kali selama animasi keyboard
 *  -> setiap perubahan langsung dikirim sebagai window-change PTY
 *  (setPtySize) dari thread UI, termasuk ukuran transien. Sesi
 *  kemudian EOF dan tersambung ulang sekali, sesudah itu aman.
 *  Perbaikannya di sini: ukuran PTY digabung (debounce) — hanya
 *  ukuran akhir yang stabil yang dikirim, sekali; ukuran 0/tidak
 *  masuk akal dibuang; ukuran yang sama dengan terakhir terkirim
 *  tidak dikirim lagi (buka-tutup keyboard cepat = nol kiriman).
 *  Murni Java + jam disuntik pemanggil, teruji sandbox. */
public final class TerminalLogic {
    /** Tunggu ukuran stabil selama ini sebelum kirim window-change. */
    public static final long RESIZE_DEBOUNCE_MS = 350;
    public static final int MIN_COLS = 10, MAX_COLS = 500;
    public static final int MIN_ROWS = 4, MAX_ROWS = 200;
    /** Sesi yang bertahan selama ini dianggap sehat: jatah sambung
     *  ulang otomatis diisi lagi. */
    public static final long STABLE_SESSION_MS = 30_000;
    public static final int MAX_AUTO_RECONNECTS = 1;

    private TerminalLogic() {}

    /** Boleh mulai koneksi baru? Sudah terhubung = tinggal ketik,
     *  jangan sambung lagi (kecuali dipaksa tombol Sambung ulang
     *  sesudah putus manual). Sedang menghubungkan = jangan dobel. */
    public static boolean shouldConnect(boolean connecting, boolean connected,
                                        boolean forced) {
        if (connecting) return false;
        if (connected && !forced) return false;
        return true;
    }

    /** Sambung ulang otomatis sesudah sesi benar-benar putus?
     *  Tidak bila pengguna yang memutus, generasi sesi sudah basi
     *  (sesi lama), layar ditutup, atau jatah sudah habis. */
    public static boolean shouldAutoReconnect(boolean userDisconnect,
                                              boolean generationCurrent,
                                              boolean screenAlive,
                                              int autoReconnectsSoFar) {
        return !userDisconnect && generationCurrent && screenAlive
                && autoReconnectsSoFar < MAX_AUTO_RECONNECTS;
    }

    /** Jatah sambung ulang sesudah satu sesi berakhir: sesi sehat
     *  lama mengisi jatah lagi; sesi yang langsung putus tidak,
     *  supaya tidak loop sambung-putus. */
    public static int autoReconnectsAfter(long sessionDurationMs,
                                          int autoReconnectsSoFar) {
        return sessionDurationMs >= STABLE_SESSION_MS ? 0 : autoReconnectsSoFar;
    }

    /** Penggabung resize PTY. Pemanggil: offer() tiap ukuran view
     *  berubah, lalu jadwalkan poll() sesudah RESIZE_DEBOUNCE_MS;
     *  poll mengembalikan {cols,rows,widthPx,heightPx} yang harus
     *  dikirim, atau null bila tidak ada yang perlu dikirim. */
    public static final class PtyResize {
        private int sentCols = -1, sentRows = -1;
        private int pendingCols = -1, pendingRows = -1;
        private int pendingW = 0, pendingH = 0;
        private long pendingSinceMs = -1;

        /** Ukuran awal yang sudah dikirim lewat setPtyType saat connect. */
        public void markSent(int cols, int rows) {
            sentCols = clampCols(cols);
            sentRows = clampRows(rows);
            pendingCols = pendingRows = -1;
            pendingSinceMs = -1;
        }

        /** Tawarkan ukuran view terbaru. true = ada ukuran menunggu,
         *  pemanggil menjadwalkan poll. Ukuran 0 (view belum layout /
         *  transien keyboard) dan ukuran sama dengan terkirim dibuang. */
        public boolean offer(int cols, int rows, int widthPx, int heightPx,
                             long nowMs) {
            if (cols <= 0 || rows <= 0 || widthPx <= 0 || heightPx <= 0) {
                // Ukuran transien tidak membatalkan ukuran sah yang
                // sedang menunggu, dan tidak pernah dikirim ke PTY.
                return pendingCols > 0;
            }
            int c = clampCols(cols), r = clampRows(rows);
            if (c == sentCols && r == sentRows) {
                // Kembali ke ukuran terkirim (mis. keyboard ditutup
                // lagi): tidak ada window-change yang perlu dikirim.
                pendingCols = pendingRows = -1;
                pendingSinceMs = -1;
                return false;
            }
            if (c != pendingCols || r != pendingRows) {
                pendingCols = c;
                pendingRows = r;
                pendingSinceMs = nowMs; // stabil dihitung dari perubahan terakhir
            }
            pendingW = widthPx;
            pendingH = heightPx;
            return true;
        }

        /** Ukuran yang siap dikirim bila sudah stabil; null bila belum
         *  stabil / tidak ada / sama dengan terkirim. */
        public int[] poll(long nowMs) {
            if (pendingCols <= 0 || pendingSinceMs < 0) return null;
            if (nowMs - pendingSinceMs < RESIZE_DEBOUNCE_MS) return null;
            int[] out = {pendingCols, pendingRows,
                    Math.max(1, pendingW), Math.max(1, pendingH)};
            sentCols = pendingCols;
            sentRows = pendingRows;
            pendingCols = pendingRows = -1;
            pendingSinceMs = -1;
            return out;
        }

        public boolean hasPending() { return pendingCols > 0; }
        public int sentCols() { return sentCols; }
        public int sentRows() { return sentRows; }
    }

    /** Rentang satu blok kata tanpa spasi di sekitar kolom yang
     *  ditekan lama: melebar ke kiri/kanan sampai spasi/tab atau
     *  tepi baris. Mengembalikan {awal, akhir} inklusif. Kolom di
     *  atas spasi memilih sel itu saja. */
    public static int[] wordRange(String line, int col) {
        if (line == null || line.isEmpty()) return new int[]{0, 0};
        int c = Math.max(0, Math.min(line.length() - 1, col));
        if (line.charAt(c) == ' ' || line.charAt(c) == '\t')
            return new int[]{c, c};
        int a = c, b = c;
        while (a > 0 && line.charAt(a - 1) != ' ' && line.charAt(a - 1) != '\t') a--;
        while (b < line.length() - 1 && line.charAt(b + 1) != ' '
                && line.charAt(b + 1) != '\t') b++;
        return new int[]{a, b};
    }

    public static int clampCols(int cols) {
        return Math.max(MIN_COLS, Math.min(MAX_COLS, cols));
    }

    public static int clampRows(int rows) {
        return Math.max(MIN_ROWS, Math.min(MAX_ROWS, rows));
    }
}
