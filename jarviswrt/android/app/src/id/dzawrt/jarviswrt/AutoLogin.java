package id.dzawrt.jarviswrt;

/** Login otomatis File Manager (v2.2): memakai user/password yang
 *  SUDAH tersimpan terenkripsi di Pengaturan (password SSH/LuCI).
 *  Tidak ada penyimpanan password baru di sini — kelas ini hanya
 *  logika keputusan + pembangun skrip pengisian form, murni Java
 *  dan teruji sandbox.
 *
 *  Aturan aman:
 *  - Hanya di host STB yang diatur pengguna (sameHost dicek pemanggil).
 *  - Form yang mengirim ke host lain tidak pernah diisi.
 *  - Maksimal SATU percobaan otomatis per halaman login; bila halaman
 *    login muncul lagi sesudah percobaan, berhenti dan beri jalan
 *    manual (tidak ada loop login). */
public final class AutoLogin {
    public static final int MAX_ATTEMPTS = 1;

    private AutoLogin() {}

    /** Boleh mencoba login otomatis sekarang? */
    public static boolean canAttempt(boolean sameHost, boolean hasPassword,
                                     int attemptsSoFar) {
        return sameHost && hasPassword && attemptsSoFar < MAX_ATTEMPTS;
    }

    /** Skrip deteksi (TANPA kredensial): mengembalikan
     *  "luci" / "tinyfm" / "generic" bila ada form login,
     *  "foreign-form" bila form mengirim ke host lain,
     *  "none" bila tidak ada form login. */
    public static String detectScript() {
        return "(function(){try{"
                + "var pw=document.querySelector('input[type=password]');"
                + "if(!pw||!pw.form)return 'none';"
                + "var form=pw.form;"
                + "var a=document.createElement('a');"
                + "a.href=form.getAttribute('action')||location.href;"
                + "if(a.host!==location.host)return 'foreign-form';"
                + "if(form.querySelector('input[name=fm_pwd]')"
                + "||form.querySelector('input[name=fm_usr]'))return 'tinyfm';"
                + "if(form.querySelector('input[name=luci_password]')"
                + "||form.querySelector('input[name=luci_username]')"
                + "||a.pathname.indexOf('/cgi-bin/luci')>=0)return 'luci';"
                + "return 'generic';"
                + "}catch(e){return 'none';}})()";
    }

    /** Skrip isi + kirim form login. Mengembalikan
     *  "submitted-luci"/"submitted-tinyfm"/"submitted-generic",
     *  "foreign-form", "no-login-form", atau "error".
     *  Kredensial hanya masuk skrip ini, dan pemanggil hanya
     *  menjalankannya di host STB yang diatur. */
    public static String fillScript(String user, String password) {
        return "(function(){try{"
                + "var pw=document.querySelector('input[type=password]');"
                + "if(!pw||!pw.form)return 'no-login-form';"
                + "var form=pw.form;"
                + "var a=document.createElement('a');"
                + "a.href=form.getAttribute('action')||location.href;"
                + "if(a.host!==location.host)return 'foreign-form';"
                + "var kind='generic';"
                + "if(form.querySelector('input[name=fm_pwd]')"
                + "||form.querySelector('input[name=fm_usr]'))kind='tinyfm';"
                + "else if(form.querySelector('input[name=luci_password]')"
                + "||form.querySelector('input[name=luci_username]')"
                + "||a.pathname.indexOf('/cgi-bin/luci')>=0)kind='luci';"
                + "function setVal(el,v){if(!el)return;"
                + "el.focus();el.value=v;"
                + "el.dispatchEvent(new Event('input',{bubbles:true}));"
                + "el.dispatchEvent(new Event('change',{bubbles:true}));}"
                + "var u=form.querySelector('input[name=luci_username]')"
                + "||form.querySelector('input[name=fm_usr]')"
                + "||form.querySelector('input[name=username]')"
                + "||form.querySelector('input[name=user]')"
                + "||form.querySelector('input[type=text]')"
                + "||form.querySelector('input[type=email]');"
                + "setVal(u," + jsQuote(user) + ");"
                + "setVal(pw," + jsQuote(password) + ");"
                + "var btn=form.querySelector("
                + "'input[type=submit],button[type=submit],button:not([type])');"
                + "if(btn){btn.click();}"
                + "else if(form.requestSubmit){form.requestSubmit();}"
                + "else{form.submit();}"
                + "return 'submitted-'+kind;"
                + "}catch(e){return 'error';}})()";
    }

    /** Kutip string aman untuk disisipkan ke skrip JS: tanda kutip,
     *  backslash, baris baru, dan < > & di-escape, jadi password
     *  aneh tidak bisa memecah skrip. */
    public static String jsQuote(String s) {
        if (s == null) s = "";
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                case '<': b.append("\\u003c"); break;
                case '>': b.append("\\u003e"); break;
                case '&': b.append("\\u0026"); break;
                default:
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        return b.append('"').toString();
    }

    /** Hasil skrip deteksi berarti halaman login? */
    public static boolean isLoginKind(String detectResult) {
        String k = unquote(detectResult);
        return "luci".equals(k) || "tinyfm".equals(k) || "generic".equals(k);
    }

    /** Hasil skrip isi berarti form terkirim? */
    public static boolean isSubmitted(String fillResult) {
        String k = unquote(fillResult);
        return k != null && k.startsWith("submitted-");
    }

    /** evaluateJavascript membalas string JSON berkutip; kupas. */
    public static String unquote(String jsResult) {
        if (jsResult == null) return null;
        String s = jsResult.trim();
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\""))
            return s.substring(1, s.length() - 1);
        return s;
    }
}
