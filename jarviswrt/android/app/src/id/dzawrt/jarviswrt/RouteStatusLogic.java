package id.dzawrt.jarviswrt;

/** Label status per jalur: Lokal dan Jauh tidak dicampur.
 *  Terdeteksi Lokal berarti status Lokal yang ditampilkan; pesan
 *  kunci agen hanya ditempel ke jalur Jauh/Tailscale bila jalur
 *  itu yang sedang dipakai dan bermasalah. */
public final class RouteStatusLogic {
    private RouteStatusLogic() {}

    public static String title(String mode, boolean online) {
        return ConnectionMode.label(mode) + " STB "
                + (online ? "Online" : "Offline");
    }

    public static String routeLine(String mode, String address, String state) {
        String addr = address == null || address.trim().isEmpty()
                ? "belum diisi" : address.trim();
        return ConnectionMode.label(mode) + " • " + addr + " — " + state;
    }

    /** Pesan status hanya untuk jalur aktif yang benar-benar dicek. */
    public static String message(String mode, String address,
                                 String errorKind, String friendly) {
        boolean local = ConnectionMode.isLocal(mode);
        String route = routeLine(mode, address, "");
        route = route.substring(0, route.length() - 3);
        if ("auth".equals(errorKind)) {
            if (local)
                return route + " terdeteksi. Login agen Lokal belum beres; "
                        + "cek password SSH root lalu Refresh.";
            return route + " — kunci agen Jauh/Tailscale berubah/salah. "
                    + "Sinkron otomatis belum berhasil; cek password SSH root.";
        }
        String msg = friendly == null ? "" : friendly.trim();
        // Jangan tempel pesan kunci agen ke status Lokal.
        if (local && msg.toLowerCase().contains("kunci agen"))
            return route + " terdeteksi. Login agen Lokal belum beres; "
                    + "cek password SSH root lalu Refresh.";
        return route + (msg.isEmpty() ? "" : " — " + msg);
    }
}
