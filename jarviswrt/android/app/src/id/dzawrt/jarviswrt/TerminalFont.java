package id.dzawrt.jarviswrt;

/** Ukuran huruf terminal (murni, teruji di sandbox).
 *  Bawaan v2.0: 9sp (permintaan pengguna: sedikit lebih kecil lagi
 *  dari 9,5sp). Migrasi sekali hanya untuk yang masih di bawaan
 *  lama (13 / 11,5 / 10,5 / 9,5sp); pilihan manual lain tidak
 *  disentuh, dan sesudah migrasi pilihan manual 9,5sp dihormati. */
public final class TerminalFont {
    public static final float DEFAULT_SP = 9f;
    public static final float STEP_SP = 0.5f;
    public static final float MIN_SP = 8f;
    public static final float MAX_SP = 24f;

    private TerminalFont() {}

    public static boolean isOldDefault(float sp) {
        return sp == 13f || sp == 11.5f || sp == 10.5f || sp == 9.5f;
    }

    /** Nilai efektif sesudah migrasi sekali. migrationDone=true
     *  berarti pengguna sudah melewati migrasi: nilai tersimpan
     *  adalah pilihan manual dan tidak pernah diubah lagi. */
    public static float migrate(float stored, boolean migrationDone) {
        if (migrationDone) return stored;
        return isOldDefault(stored) ? DEFAULT_SP : stored;
    }

    public static float clamp(float sp) {
        return Math.max(MIN_SP, Math.min(MAX_SP, sp));
    }

    /** Perkiraan kolom pada lebar layar tertentu (dp), fontScale 1,0.
     *  Huruf monospace Android lebarnya ~0,6em per karakter dan
     *  TerminalView memakai padding 4dp kiri+kanan. Nilai nyata di
     *  HP dihitung TerminalView dari ukuran huruf terukur, jadi ini
     *  hanya perkiraan jujur untuk laporan/uji. */
    public static int colsEstimate(float widthDp, float fontSp) {
        float charDp = fontSp * 0.6f;
        if (charDp <= 0) return 0;
        return Math.max(0, (int) ((widthDp - 8f) / charDp));
    }
}
