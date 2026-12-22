package id.dzawrt.jarviswrt;

/** Sinkron kunci agen sesudah flash ulang: kunci di STB dibuat acak
 *  baru bila berkas kunci lama hilang, sedangkan HP menyimpan kunci
 *  lama. Login SSH root yang sudah tersimpan membuktikan pemilik,
 *  jadi HP boleh membaca kunci baru lewat perintah tetap
 *  "jarviswrt key", menyimpannya, lalu mengulang perintah sekali. */
public final class KeySyncLogic {
    private KeySyncLogic() {}
    public static final String FETCH_COMMAND = "jarviswrt key";
    public static final String SYNCED_NOTE =
            "Kunci agen berubah sesudah flash ulang dan sudah disinkron otomatis dari STB.";

    /** Ambil kunci sah dari stdout CLI. Kunci agen berbentuk token
     *  tanpa spasi minimal 24 karakter; baris lain diabaikan. */
    public static String parseFetchedKey(String stdout) {
        if (stdout == null) return null;
        for (String line : stdout.split("\\r?\\n")) {
            String s = line.trim();
            if (isValidKey(s)) return s;
        }
        return null;
    }
    public static boolean isValidKey(String s) {
        if (s == null || s.length() < 24 || s.length() > 128) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_';
            if (!ok) return false;
        }
        return true;
    }
}
