package id.dzawrt.jarviswrt;

/** Alur PIN aplikasi (permintaan pengguna v2.1):
 *  - Bawaan OFF dan TIDAK ada PIN default/bawaan sama sekali.
 *  - Mau menyalakan: wajib membuat PIN dulu (isi + konfirmasi sama)
 *    baru bisa ON. Tanpa PIN / konfirmasi beda -> tetap OFF.
 *  - Mematikan PIN wajib memasukkan PIN saat ini yang benar.
 *  - Install-over: hash PIN lama yang sudah ada tetap utuh dan
 *    tetap ON (konstruktor dari hash tersimpan).
 *  Murni Java, teruji di sandbox; SettingsActivity memakai ini. */
public final class PinFlow {
    private boolean enabled;
    private String hash; // hash PBKDF2, bukan PIN polos; null = belum ada PIN

    /** Keadaan bawaan aplikasi baru: OFF, tanpa PIN apa pun. */
    public PinFlow() {
        this.enabled = false;
        this.hash = null;
    }

    /** Dari simpanan lama (install-over): PIN yang sudah dibuat
     *  pengguna tetap utuh dan tetap aktif. */
    public PinFlow(String storedHash) {
        this.hash = storedHash == null || storedHash.isEmpty() ? null : storedHash;
        this.enabled = this.hash != null;
    }

    public boolean enabled() { return enabled && hash != null; }
    public String hash() { return enabled() ? hash : null; }

    /** Validasi PIN baru + konfirmasi. null = boleh dipakai. */
    public static String validateNewPin(String newPin, String confirmPin) {
        if (newPin == null || newPin.trim().isEmpty())
            return "Isi PIN baru 4–8 angka.";
        if (!PinHash.validPinFormat(newPin.trim()))
            return "PIN baru harus 4–8 angka.";
        if (confirmPin == null || confirmPin.trim().isEmpty())
            return "Ulang PIN baru.";
        if (!newPin.trim().equals(confirmPin.trim()))
            return "PIN tidak sama.";
        return null;
    }

    /** Nyalakan PIN dari keadaan OFF. Gagal -> tetap OFF, hash tetap
     *  kosong (tidak pernah ada PIN default yang terpasang diam-diam).
     *  @return pesan error, atau null bila berhasil ON. */
    public String enable(String newPin, String confirmPin) {
        if (enabled())
            return "PIN sudah aktif.";
        String err = validateNewPin(newPin, confirmPin);
        if (err != null) return err;
        hash = PinHash.hash(newPin.trim());
        enabled = true;
        return null;
    }

    /** Ubah PIN yang sudah aktif: wajib PIN saat ini + baru + konfirmasi. */
    public String change(String currentPin, String newPin, String confirmPin) {
        if (!enabled())
            return "PIN mati.";
        if (currentPin == null || !PinHash.verify(currentPin.trim(), hash))
            return "PIN saat ini salah.";
        String err = validateNewPin(newPin, confirmPin);
        if (err != null) return err;
        hash = PinHash.hash(newPin.trim());
        enabled = true;
        return null;
    }

    /** Matikan PIN: wajib PIN saat ini yang benar. Gagal -> tetap ON. */
    public String disable(String currentPin) {
        if (!enabled()) return "PIN mati.";
        if (currentPin == null || currentPin.trim().isEmpty())
            return "Isi PIN saat ini.";
        if (!PinHash.verify(currentPin.trim(), hash))
            return "PIN salah.";
        enabled = false;
        hash = null;
        return null;
    }

    /** Cek PIN saat membuka aplikasi. PIN mati = tidak ada yang dicek
     *  (tidak ada PIN default yang bisa dimasukkan). */
    public boolean check(String pin) {
        return enabled() && pin != null && PinHash.verify(pin.trim(), hash);
    }
}
