package id.dzawrt.jarviswrt;

/** Keputusan sertifikat self-signed Web UI. Murni, teruji.
 *  Hanya host STB yang diatur yang boleh disetujui pengguna, sekali per
 *  fingerprint; host lain tidak pernah diterima diam-diam. */
public final class CertDecision {
    private CertDecision() {}

    public enum Decision { ACCEPT_STORED, ASK_USER, REJECT_OTHER_HOST }

    public static Decision decide(boolean hostIsConfiguredStb,
                                  String storedFingerprint,
                                  String presentedFingerprint) {
        if (!hostIsConfiguredStb) return Decision.REJECT_OTHER_HOST;
        if (presentedFingerprint != null && !presentedFingerprint.isEmpty()
                && presentedFingerprint.equals(storedFingerprint))
            return Decision.ACCEPT_STORED;
        return Decision.ASK_USER;
    }

    public static String storageKey(String host) {
        return "certfp_" + (host == null ? "" : host.toLowerCase(java.util.Locale.ROOT));
    }
}
