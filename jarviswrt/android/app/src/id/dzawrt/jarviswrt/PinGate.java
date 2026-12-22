package id.dzawrt.jarviswrt;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.widget.EditText;
import android.widget.Toast;

/** PIN aplikasi opsional: diminta saat aplikasi dibuka, dan lagi sebelum
 *  terminal bila sudah >5 menit sejak dibuka. Hash saja yang disimpan. */
public final class PinGate {
    private static long unlockedAtMs = 0;
    private static int wrongCount = 0;
    private static long lockedUntilMs = 0;

    private PinGate() {}

    public interface Done { void run(); }

    public static boolean fresh() {
        return System.currentTimeMillis() - unlockedAtMs < 5 * 60_000L;
    }

    /** Jalankan done() setelah PIN benar (atau langsung bila PIN mati/masih segar). */
    public static void require(Activity act, Prefs prefs, String title, Done done) {
        if (!prefs.pinEnabled() || prefs.pinHash() == null || fresh()) {
            done.run();
            return;
        }
        EditText input = new EditText(act);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("PIN 4–8 angka");
        new AlertDialog.Builder(act)
                .setTitle("" + title)
                .setMessage("Masukkan PIN aplikasi JarvisWrt.")
                .setView(input)
                .setCancelable(false)
                .setPositiveButton("Buka", (d, w) -> {
                    long now = System.currentTimeMillis();
                    if (now < lockedUntilMs) {
                        Toast.makeText(act, "Terlalu banyak PIN salah. Tunggu "
                                + ((lockedUntilMs - now) / 1000 + 1) + " detik.", Toast.LENGTH_LONG).show();
                        require(act, prefs, title, done);
                        return;
                    }
                    String pin = input.getText().toString().trim();
                    // PBKDF2 agak berat: hitung di luar thread UI.
                    new Thread(() -> {
                        boolean ok = PinHash.verify(pin, prefs.pinHash());
                        act.runOnUiThread(() -> {
                            if (ok) {
                                wrongCount = 0;
                                unlockedAtMs = System.currentTimeMillis();
                                done.run();
                            } else {
                                wrongCount++;
                                if (wrongCount >= 5) {
                                    lockedUntilMs = System.currentTimeMillis() + 30_000;
                                    wrongCount = 0;
                                }
                                Toast.makeText(act, "PIN salah.", Toast.LENGTH_SHORT).show();
                                require(act, prefs, title, done);
                            }
                        });
                    }).start();
                })
                .setNegativeButton("Keluar", (d, w) -> act.finish())
                .show();
    }
}
