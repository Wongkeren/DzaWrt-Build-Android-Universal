package id.dzawrt.jarviswrt;

/** Tombol kembali di Web UI: riwayat halaman dulu, baru keluar layar. */
public final class BackNav {
    private BackNav() {}
    public enum Action { WEBVIEW_BACK, EXIT_SCREEN }
    public static Action decide(boolean webViewCanGoBack) {
        return webViewCanGoBack ? Action.WEBVIEW_BACK : Action.EXIT_SCREEN;
    }
}
