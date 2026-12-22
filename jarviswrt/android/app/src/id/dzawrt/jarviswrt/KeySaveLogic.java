package id.dzawrt.jarviswrt;

import java.util.Map;

/** Simpan kunci rahasia agen TERPISAH dari simpan global (v2.2,
 *  permintaan pengguna): tombol "Simpan Key" hanya menyimpan key;
 *  tombol Simpan global pengaturan TIDAK mengubah/menimpa key,
 *  termasuk key yang sedang diubah di kolom tapi belum disimpan
 *  khusus. Sebaliknya Simpan Key tidak menyimpan pengaturan lain.
 *  Murni Java (store = peta kunci->nilai) supaya teruji sandbox;
 *  Prefs memakai aturan yang sama persis. */
public final class KeySaveLogic {
    /** Nama kunci penyimpanan key agen di prefs. */
    public static final String KEY_FIELD = "agent_key";

    private KeySaveLogic() {}

    /** Validasi key sebelum disimpan khusus. null = boleh disimpan.
     *  Key kosong ditolak jujur (tidak diam-diam menghapus key lama). */
    public static String validate(String formKey) {
        if (formKey == null || formKey.trim().isEmpty())
            return "Kunci agen kosong.";
        return null;
    }

    /** Key efektif yang disimpan: spasi/baris baru di ujung hasil
     *  tempel dibuang, isi tengah tidak disentuh. */
    public static String normalize(String formKey) {
        return formKey == null ? "" : formKey.trim();
    }

    /** Kolom key berbeda dari yang tersimpan? (belum disimpan khusus) */
    public static boolean isDirty(String formKey, String storedKey) {
        return !normalize(formKey).equals(normalize(storedKey));
    }

    /** Simpan HANYA key ke store. Mengembalikan pesan gagal, atau
     *  null bila berhasil. Pengaturan lain di store tidak disentuh. */
    public static String saveKeyOnly(Map<String, String> store, String formKey) {
        String err = validate(formKey);
        if (err != null) return err;
        store.put(KEY_FIELD, normalize(formKey));
        return null;
    }

    /** Simpan global: semua field pengaturan ditulis KECUALI key.
     *  Apa pun isi kolom key di form, key tersimpan tetap yang lama
     *  sampai pengguna menekan Simpan Key sendiri. */
    public static void saveGlobal(Map<String, String> store,
                                  Map<String, String> formFields) {
        for (Map.Entry<String, String> e : formFields.entrySet()) {
            if (KEY_FIELD.equals(e.getKey())) continue; // key bukan urusan global
            store.put(e.getKey(), e.getValue());
        }
    }
}
