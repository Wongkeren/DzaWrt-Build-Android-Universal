package id.dzawrt.jarviswrt;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Pilihan suara lokal (TTS) v3.9 — logika murni tanpa Android,
 *  supaya bisa diuji di sandbox. Android tidak memberi tahu
 *  jenis kelamin suara; dugaan hanya dari nama suara bila jelas
 *  (female/male/perempuan/laki), selain itu jujur "tidak
 *  diketahui" dan pengguna memilih sendiri lewat tombol Tes.
 *  Bila HP hanya punya satu suara Indonesia, nada (pitch) dan
 *  kecepatan (rate) tetap bisa diatur: pitch rendah terdengar
 *  lebih laki-laki, pitch normal/tinggi lebih perempuan. */
public final class VoiceChoice {
    private VoiceChoice() {}

    public static final String GENDER_FEMALE = "perempuan";
    public static final String GENDER_MALE = "laki-laki";
    public static final String GENDER_UNKNOWN = "";

    public static final float PITCH_MIN = 0.5f;
    public static final float PITCH_MAX = 1.5f;
    public static final float RATE_MIN = 0.5f;
    public static final float RATE_MAX = 1.5f;
    public static final float PITCH_MALE = 0.72f;
    public static final float PITCH_FEMALE = 1.05f;
    public static final float RATE_NORMAL = 1.0f;

    public static final String SAMPLE =
            "Halo Abang, ini suara JarvisWrt. OpenWrt siap diperintah.";

    /** Satu suara TTS di HP (nama + bahasa), tanpa tipe Android. */
    public static final class Info {
        public final String name;
        public final String language; // mis. "id" / "id-ID" / "en-US"
        public final boolean network;
        public Info(String name, String language, boolean network) {
            this.name = name == null ? "" : name;
            this.language = language == null ? "" : language;
            this.network = network;
        }
        public boolean indonesian() {
            String l = language.toLowerCase(Locale.ROOT);
            return l.equals("id") || l.startsWith("id-") || l.startsWith("id_")
                    || l.equals("in") || l.startsWith("in-") || l.startsWith("in_");
        }
        public String gender() { return guessGender(name); }
    }

    /** Dugaan jenis kelamin dari nama suara. Hanya bila namanya
     *  jelas menyebut; kode acak mesin (idc/idd/sfg) tidak
     *  ditebak supaya tidak salah label. */
    public static String guessGender(String name) {
        if (name == null) return GENDER_UNKNOWN;
        String n = name.toLowerCase(Locale.ROOT);
        if (n.contains("female") || n.contains("perempuan")
                || n.contains("wanita") || n.contains("woman")
                || n.contains("-f-") || n.endsWith("-f")
                || n.contains("zira") || n.contains("samantha")) {
            return GENDER_FEMALE;
        }
        if (n.contains("male") && !n.contains("female")
                || n.contains("laki") || n.contains("pria")
                || n.contains("-m-") || n.endsWith("-m")
                || n.contains("david") || n.contains("daniel")) {
            return GENDER_MALE;
        }
        return GENDER_UNKNOWN;
    }

    /** Suara Indonesia saja, lokal dulu baru jaringan, urut nama.
     *  Bila tidak ada suara Indonesia sama sekali, kembalikan
     *  semua suara (jujur: bahasa lain) supaya tetap bisa pilih. */
    public static List<Info> displayList(List<Info> all) {
        List<Info> id = new ArrayList<>();
        if (all != null) for (Info v : all) if (v.indonesian()) id.add(v);
        List<Info> base = id.isEmpty() && all != null
                ? new ArrayList<>(all) : id;
        base.sort((a, b) -> {
            if (a.network != b.network) return a.network ? 1 : -1;
            return a.name.compareToIgnoreCase(b.name);
        });
        return base;
    }

    public static boolean hasIndonesian(List<Info> all) {
        if (all == null) return false;
        for (Info v : all) if (v.indonesian()) return true;
        return false;
    }

    /** Label ringkas satu suara untuk daftar di Setting. */
    public static String label(Info v, int index) {
        StringBuilder s = new StringBuilder("Suara ").append(index + 1);
        String g = v.gender();
        if (!g.isEmpty()) s.append(" · ").append(g);
        if (v.network) s.append(" · jaringan");
        s.append("\n").append(v.name);
        if (!v.language.isEmpty()) s.append(" (").append(v.language).append(')');
        return s.toString();
    }

    /** Catatan jujur di bawah daftar, sesuai isi HP. */
    public static String note(List<Info> shown, boolean indonesian) {
        if (shown == null || shown.isEmpty()) {
            return "Tidak ada suara TTS terdeteksi di HP ini. "
                    + "Periksa Pengaturan HP > Bahasa & masukan > "
                    + "Keluaran text-to-speech, unduh data suara Indonesia.";
        }
        if (!indonesian) {
            return "HP ini belum punya suara Indonesia, daftar di atas "
                    + "suara bahasa lain. Unduh data suara Indonesia di "
                    + "Pengaturan HP > Keluaran text-to-speech agar "
                    + "ucapannya benar.";
        }
        if (shown.size() == 1) {
            return "HP ini hanya punya 1 suara Indonesia, jadi tidak "
                    + "ada pilihan laki-laki/perempuan bawaan. "
                    + "Pakai tombol Laki-laki/Perempuan atau geser "
                    + "Nada: nada rendah terdengar lebih laki-laki.";
        }
        boolean anyGender = false;
        for (Info v : shown) if (!v.gender().isEmpty()) anyGender = true;
        return anyGender
                ? "Ketuk suara untuk memilih, tombol Tes untuk mendengar."
                : "Android tidak memberi label laki-laki/perempuan; "
                + "dengarkan lewat Tes lalu pilih yang cocok. "
                + "Nada juga bisa digeser.";
    }

    /** Nama suara pilihan yang masih ada di daftar; kosong =
     *  bawaan HP. Pilihan lama yang hilang (data suara dihapus)
     *  jatuh ke bawaan, bukan error. */
    public static String resolve(String savedName, List<Info> shown) {
        if (savedName == null || savedName.trim().isEmpty()) return "";
        if (shown != null) {
            for (Info v : shown) if (v.name.equals(savedName)) return v.name;
        }
        return "";
    }

    /** Suara dugaan laki-laki/perempuan pertama; kosong bila
     *  tidak ada yang berlabel jelas. */
    public static String firstOfGender(List<Info> shown, String gender) {
        if (shown == null || gender == null || gender.isEmpty()) return "";
        for (Info v : shown) if (gender.equals(v.gender())) return v.name;
        return "";
    }

    public static float clampPitch(float p) {
        if (Float.isNaN(p)) return 1.0f;
        return Math.max(PITCH_MIN, Math.min(PITCH_MAX, p));
    }

    public static float clampRate(float r) {
        if (Float.isNaN(r)) return RATE_NORMAL;
        return Math.max(RATE_MIN, Math.min(RATE_MAX, r));
    }

    /** Slider 0..100 <-> pitch/rate 0,5..1,5. */
    public static int toSlider(float value) {
        float v = clampPitch(value);
        return Math.round((v - PITCH_MIN) / (PITCH_MAX - PITCH_MIN) * 100f);
    }

    public static float fromSlider(int progress) {
        int p = Math.max(0, Math.min(100, progress));
        return PITCH_MIN + (PITCH_MAX - PITCH_MIN) * p / 100f;
    }

    public static String valueLabel(float value) {
        return String.format(Locale.ROOT, "%.2f×", value)
                .replace('.', ',');
    }
}
