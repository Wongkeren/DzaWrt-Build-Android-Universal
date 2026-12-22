package id.dzawrt.jarviswrt;

import android.webkit.CookieManager;
import android.webkit.HttpAuthHandler;
import android.webkit.WebView;

import java.util.HashMap;
import java.util.Map;

/** Login otomatis untuk SEMUA halaman di aplikasi (v2.2, permintaan
 *  pengguna): LuCI + semua menu layanan (dzaparental/Nikki/OpenClash/
 *  Tomato/AdGuard/JarvisWrt) di tab Web UI, dan File Manager/TinyFM
 *  di tab File. Memakai user/password yang sudah tersimpan
 *  terenkripsi di Pengaturan (password SSH/LuCI); tidak ada
 *  penyimpanan password baru.
 *
 *  Sesi cookie dipertahankan BERSAMA antar tab/halaman: semua
 *  WebView aplikasi memakai CookieManager yang sama (satu origin
 *  LuCI utama), dan cookie di-flush setiap halaman selesai dimuat
 *  + saat layar dijeda, jadi login di satu tab berlaku di tab lain
 *  dan tidak minta login berulang.
 *
 *  Aman: hanya host STB yang diatur; form ke host lain tidak diisi;
 *  maksimal satu percobaan otomatis per halaman login — bila login
 *  muncul lagi sesudah percobaan, berhenti, beri sebab jujur, dan
 *  halaman manual tetap terbuka untuk diisi sendiri. */
public final class WebAutoLogin {
    public interface Status { void onStatus(String message); }

    private final Prefs prefs;
    private final Status status;
    private final Map<String, Integer> attempts = new HashMap<>();
    private final Map<String, Integer> basicAuthAttempts = new HashMap<>();
    private boolean attemptedThisScreen = false;
    private boolean failureReported = false;

    public WebAutoLogin(Prefs prefs, Status status) {
        this.prefs = prefs;
        this.status = status;
    }

    /** Panggil dari onPageFinished setiap WebView aplikasi. */
    public void onPageFinished(WebView view, String url) {
        CookieManager.getInstance().flush(); // sesi bersama antar tab
        if (view == null || url == null || !WebUiUrls.isHttp(url)) return;
        if (!WebUiUrls.sameHost(url, prefs.address())) return;
        view.evaluateJavascript(AutoLogin.detectScript(), value -> {
            String kind = AutoLogin.unquote(value);
            if (!AutoLogin.isLoginKind(kind)) {
                if (attemptedThisScreen && !failureReported) {
                    attemptedThisScreen = false;
                    report("Login otomatis berhasil.");
                }
                return;
            }
            String key = attemptKey(url);
            int soFar = attempts.containsKey(key) ? attempts.get(key) : 0;
            String password = prefs.sshPassword();
            boolean hasPassword = password != null && !password.isEmpty();
            if (!AutoLogin.canAttempt(true, hasPassword, soFar)) {
                if (!hasPassword) {
                    report("Password kosong. Isi di tab Setting.");
                } else if (!failureReported) {
                    failureReported = true;
                    report("Login otomatis gagal. Login manual.");
                }
                return;
            }
            attempts.put(key, soFar + 1);
            attemptedThisScreen = true;
            failureReported = false;
            report("Login otomatis…");
            view.evaluateJavascript(
                    AutoLogin.fillScript(prefs.sshUser(), password), fillValue -> {
                        if (!AutoLogin.isSubmitted(fillValue)) {
                            failureReported = true;
                            report("Login otomatis gagal. Login manual.");
                        }
                    });
        });
    }

    /** HTTP Basic Auth (mis. TinyFM mandiri): jawab sekali dengan
     *  kredensial tersimpan, hanya host STB yang diatur. Bila server
     *  meminta lagi (password ditolak), batalkan + sebab jujur,
     *  jangan loop. Mengembalikan true bila ditangani. */
    public boolean onHttpAuthRequest(HttpAuthHandler handler, String host,
                                     String realm) {
        String address = prefs.address();
        if (host == null || address == null
                || !host.equalsIgnoreCase(address.trim())) {
            handler.cancel();
            return true;
        }
        String password = prefs.sshPassword();
        int soFar = basicAuthAttempts.containsKey(host)
                ? basicAuthAttempts.get(host) : 0;
        if (password == null || password.isEmpty()
                || !AutoLogin.canAttempt(true, true, soFar)) {
            handler.cancel();
            report(password == null || password.isEmpty()
                    ? "Password kosong. Isi di tab Setting."
                    : "Login otomatis ditolak.");
            return true;
        }
        basicAuthAttempts.put(host, soFar + 1);
        attemptedThisScreen = true;
        report("Login otomatis…");
        handler.proceed(prefs.sshUser(), password);
        return true;
    }

    /** Kunci percobaan per halaman login (host+path), supaya login
     *  LuCI dan login TinyFM masing-masing dapat satu percobaan,
     *  tapi halaman yang sama tidak dicoba berulang-ulang. */
    static String attemptKey(String url) {
        String host = WebUiUrls.hostOf(url);
        String path = "/";
        int scheme = url.indexOf("://");
        if (scheme >= 0) {
            int slash = url.indexOf('/', scheme + 3);
            if (slash >= 0) path = url.substring(slash);
        }
        int q = path.indexOf('?');
        if (q >= 0) path = path.substring(0, q);
        return (host == null ? "" : host) + path;
    }

    private void report(String message) {
        if (status != null) status.onStatus(message);
    }
}
