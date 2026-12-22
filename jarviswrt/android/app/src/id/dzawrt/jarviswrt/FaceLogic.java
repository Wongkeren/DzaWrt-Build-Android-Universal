package id.dzawrt.jarviswrt;

/** Logika murni wajah robot JarvisWrt (tanpa Android, bisa diuji sandbox):
 *  keadaan, kedip, bukaan mulut mengikuti level suara. */
public final class FaceLogic {
    public static final int IDLE = 0;     // diam: berkedip, napas halus
    public static final int LISTEN = 1;   // mendengarkan: mata fokus, level mic
    public static final int THINK = 2;    // berpikir: titik memproses berputar
    public static final int SPEAK = 3;    // bicara: mulut mengikuti TTS
    public static final int SUCCESS = 4;  // senyum singkat
    public static final int FAIL = 5;     // ekspresi gagal singkat

    private FaceLogic() {}

    public static float clamp01(float v) {
        return v < 0f ? 0f : v > 1f ? 1f : v;
    }

    /** Level mic dari RMS SpeechRecognizer (kira-kira -2..10 dB) ke 0..1. */
    public static float micLevel(float rmsDb) {
        return clamp01((rmsDb + 2f) / 12f);
    }

    /** Kedip: 0 = mata terbuka penuh, 1 = tertutup. Kedip ~180ms tiap ~3,4 dtk. */
    public static float blink(long nowMs) {
        long cycle = 3400;
        long t = ((nowMs % cycle) + cycle) % cycle;
        if (t > 180) return 0f;
        double phase = t / 180.0; // 0..1
        return (float) Math.sin(phase * Math.PI);
    }

    /** Bukaan mulut 0..1: mengikuti level; diam kecil, bicara/dengar besar. */
    public static float mouthOpen(int state, float level, long nowMs) {
        float lv = clamp01(level);
        switch (state) {
            case SPEAK:
                // Bila level TTS tidak tersedia, gerak ritmis tetap hidup.
                float rhythm = 0.30f + 0.30f * (float) Math.abs(
                        Math.sin(nowMs / 130.0));
                return clamp01(Math.max(lv, rhythm * 0.8f));
            case LISTEN:
                return clamp01(0.12f + lv * 0.75f);
            case THINK:
                return 0.10f;
            case SUCCESS:
                return 0.45f;
            case FAIL:
                return 0.08f;
            default:
                return 0.06f + 0.03f * (float) Math.sin(nowMs / 900.0);
        }
    }

    /** Napas halus keadaan diam: skala 0,99..1,01. */
    public static float breathe(long nowMs) {
        return 1f + 0.01f * (float) Math.sin(nowMs / 1100.0);
    }

    /** Warna cincin per keadaan (ARGB). */
    public static int ringColor(int state) {
        switch (state) {
            case LISTEN: return 0xFFDC2626;  // merah: mic hidup
            case THINK: return 0xFFF59E0B;   // amber: memproses
            case SPEAK: return 0xFF38BDF8;   // biru muda: bicara
            case SUCCESS: return 0xFF22C55E; // hijau
            case FAIL: return 0xFFEF4444;    // merah terang
            default: return 0xFF7C3AED;      // ungu JarvisWrt
        }
    }

    /** Keadaan sesudah ekspresi singkat selesai: kembali diam. */
    public static boolean isFlash(int state) {
        return state == SUCCESS || state == FAIL;
    }

    // ---- Joget robot full body (v3.8) ----
    // Semua fungsi murni 0..1 / -1..1 supaya bisa diuji sandbox dan
    // gerakan selalu terbatas (tidak keluar kartu / mengganggu tombol).

    /** Kecepatan joget per keadaan (radian per ms). Gagal = tidak joget. */
    public static double danceSpeed(int state) {
        switch (state) {
            case LISTEN: return 0.011;   // groove cepat mengikuti mic
            case SPEAK:  return 0.009;
            case SUCCESS:return 0.013;   // lompat gembira
            case THINK:  return 0.004;   // goyang pelan sambil mikir
            case FAIL:   return 0.0;     // lesu, diam
            default:     return 0.0075;  // idle tetap joget santai
        }
    }

    /** Fase joget 0..2pi dari waktu. */
    public static double dancePhase(int state, long nowMs) {
        double p = nowMs * danceSpeed(state);
        double twoPi = Math.PI * 2;
        p = p % twoPi;
        return p < 0 ? p + twoPi : p;
    }

    /** Pantulan badan -1..1 (naik saat positif). */
    public static float danceBob(int state, long nowMs, float level) {
        if (state == FAIL) return -0.35f;
        double ph = dancePhase(state, nowMs);
        float amp = state == SUCCESS ? 1f : 0.72f + clamp01(level) * 0.28f;
        return (float) Math.abs(Math.sin(ph)) * amp;
    }

    /** Goyang kiri-kanan badan -1..1. */
    public static float danceSway(int state, long nowMs) {
        if (state == FAIL) return 0.18f;
        return (float) Math.sin(dancePhase(state, nowMs));
    }

    /** Ayunan lengan -1..1; side -1 kiri, +1 kanan (berlawanan fase). */
    public static float armSwing(int state, long nowMs, int side) {
        if (state == FAIL) return -0.85f;
        if (state == SUCCESS) return 1f;
        double ph = dancePhase(state, nowMs) + (side < 0 ? 0 : Math.PI);
        return (float) Math.sin(ph);
    }

    /** Langkah kaki 0..1 (terangkat); kaki kiri/kanan bergantian. */
    public static float legStep(int state, long nowMs, int side) {
        if (state == FAIL || state == THINK) return 0f;
        double ph = dancePhase(state, nowMs) + (side < 0 ? 0 : Math.PI);
        return (float) Math.max(0, Math.sin(ph));
    }

    /** Kemiringan kepala derajat, terbatas -8..8. */
    public static float headTilt(int state, long nowMs) {
        if (state == FAIL) return 7f;
        if (state == THINK) return -6f;
        return danceSway(state, nowMs) * 6f;
    }
}
