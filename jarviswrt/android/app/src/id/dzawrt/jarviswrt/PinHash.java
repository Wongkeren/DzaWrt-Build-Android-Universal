package id.dzawrt.jarviswrt;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Hash PIN aplikasi (PBKDF2-HMAC-SHA256 + garam acak).
 *  Yang disimpan hanya "iterasi:garam:hash", bukan PIN polos. Murni, teruji. */
public final class PinHash {
    private static final int ITERATIONS = 120_000;
    private PinHash() {}

    public static boolean validPinFormat(String pin) {
        return pin != null && pin.matches("[0-9]{4,8}");
    }

    public static String hash(String pin) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        byte[] dk = derive(pin, salt, ITERATIONS);
        return ITERATIONS + ":"
                + Base64.getEncoder().encodeToString(salt) + ":"
                + Base64.getEncoder().encodeToString(dk);
    }

    public static boolean verify(String pin, String stored) {
        if (pin == null || stored == null) return false;
        try {
            String[] p = stored.split(":");
            if (p.length != 3) return false;
            int iter = Integer.parseInt(p[0]);
            byte[] salt = Base64.getDecoder().decode(p[1]);
            byte[] want = Base64.getDecoder().decode(p[2]);
            byte[] got = derive(pin, salt, iter);
            return MessageDigest.isEqual(want, got);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static byte[] derive(String pin, byte[] salt, int iter) {
        try {
            PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, iter, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
        } catch (Exception e) {
            // Cadangan sangat jarang: SHA-256 bergaram (tetap bukan PIN polos).
            try {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                md.update(salt);
                return md.digest(pin.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e2) {
                throw new IllegalStateException(e2);
            }
        }
    }
}
