package id.dzawrt.jarviswrt;

import java.security.MessageDigest;
import java.util.Base64;

/** TOFU host key SSH: simpan fingerprint pertama, peringatkan bila berubah.
 *  Logika keputusan murni, teruji tanpa jaringan. */
public final class HostKeyCheck {
    private HostKeyCheck() {}

    public enum Decision { FIRST_SEEN, MATCH, CHANGED }

    /** Fingerprint gaya OpenSSH: SHA256:<base64 tanpa padding>. */
    public static String fingerprintSha256(byte[] keyBlob) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(keyBlob);
            return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static Decision decide(String storedFingerprint, String presentedFingerprint) {
        if (presentedFingerprint == null || presentedFingerprint.isEmpty())
            return Decision.CHANGED; // tanpa fingerprint jangan percaya
        if (storedFingerprint == null || storedFingerprint.isEmpty())
            return Decision.FIRST_SEEN;
        return storedFingerprint.equals(presentedFingerprint)
                ? Decision.MATCH : Decision.CHANGED;
    }

    public static String storageKey(String host, int port) {
        return "hostkey_" + host + "_" + port;
    }
}
