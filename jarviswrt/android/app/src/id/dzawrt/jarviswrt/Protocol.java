package id.dzawrt.jarviswrt;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Protokol JarvisWrt (wajib, sama dengan agen OpenWrt):
 *  SSH exec /usr/bin/jarviswrt-cmd, stdin {"key":"...","cmd":"status"[,"confirm":"token"]}
 *  -> {"ok":true,"cmd":..,"data":{...},"message":..}
 *  -> {"ok":false,"error":"auth|unknown_cmd|need_confirm|..","message":..}
 *  v2.4 menambah mode akses (access_mode webui|termfile, perintah
 *  mode_webui/mode_termfile) dan file native mode termfile
 *  (file_list/download/upload/mkdir/delete; JSON perintah boleh
 *  field path/offset/data). Agen lama tanpa access_mode = webui.
 *  Murni Java, tanpa Android, supaya teruji di sandbox. */
public final class Protocol {
    /** Perintah SSH exec agen 2.1 (tanpa daemon, tanpa port khusus). */
    public static final String EXEC_COMMAND = "/usr/bin/jarviswrt-cmd";

    public static final String CMD_STATUS = "status";
    public static final String CMD_DEVICES = "devices";
    public static final String CMD_RESTART_NIKKI = "restart_nikki";
    public static final String CMD_WIFI_ON = "wifi_on";
    public static final String CMD_WIFI_OFF = "wifi_off";
    public static final String CMD_REBOOT = "reboot";
    public static final String CMD_POWEROFF = "poweroff";
    public static final String CMD_WEBUI_ON = "webui_on";
    public static final String CMD_WEBUI_OFF = "webui_off";
    // Agen 2.4: mode akses + file native (hanya mode termfile).
    public static final String CMD_MODE_WEBUI = "mode_webui";
    public static final String CMD_MODE_TERMFILE = "mode_termfile";
    public static final String CMD_FILE_LIST = "file_list";
    public static final String CMD_FILE_DOWNLOAD = "file_download";
    public static final String CMD_FILE_UPLOAD = "file_upload";
    public static final String CMD_FILE_MKDIR = "file_mkdir";
    public static final String CMD_FILE_DELETE = "file_delete";
    // Agen 2.1: svc_<openclash|tomato|nikki|adguard>_restart/enable/disable
    // dan restart_firewall / restart_rpcd / restart_uhttpd (lihat Services).

    private Protocol() {}

    /** Perintah yang selalu minta dialog "Yakin?" sebelum dikirim. */
    public static boolean isDangerous(String cmd) {
        return CMD_RESTART_NIKKI.equals(cmd) || CMD_WIFI_OFF.equals(cmd)
                || CMD_REBOOT.equals(cmd) || CMD_POWEROFF.equals(cmd)
                || Services.needsConfirm(cmd);
    }

    public static String label(String cmd) {
        if (CMD_STATUS.equals(cmd)) return "Status";
        if (CMD_DEVICES.equals(cmd)) return "Perangkat Online";
        if (CMD_RESTART_NIKKI.equals(cmd)) return "Restart Nikki";
        if (CMD_WIFI_ON.equals(cmd)) return "WiFi Nyala";
        if (CMD_WIFI_OFF.equals(cmd)) return "WiFi Mati";
        if (CMD_REBOOT.equals(cmd)) return "Restart STB";
        if (CMD_POWEROFF.equals(cmd)) return "Matikan STB";
        if (CMD_WEBUI_ON.equals(cmd)) return "Nyalakan Web UI";
        if (CMD_WEBUI_OFF.equals(cmd)) return "Matikan Web UI";
        if (CMD_MODE_WEBUI.equals(cmd)) return "Mode Web UI LuCI";
        if (CMD_MODE_TERMFILE.equals(cmd)) return "Mode Hanya Terminal + File";
        if (CMD_FILE_LIST.equals(cmd)) return "Daftar File";
        if (CMD_FILE_DOWNLOAD.equals(cmd)) return "Unduh File";
        if (CMD_FILE_UPLOAD.equals(cmd)) return "Unggah File";
        if (CMD_FILE_MKDIR.equals(cmd)) return "Folder Baru";
        if (CMD_FILE_DELETE.equals(cmd)) return "Hapus File";
        String svc = Services.labelFor(cmd);
        if (svc != null) return svc;
        String voice = VoiceCommands.label(cmd);
        if (voice != null) return voice;
        return cmd == null ? "" : cmd;
    }

    public static String buildRequestJson(String key, String cmd, String confirmToken) {
        return buildRequestJson(key, cmd, confirmToken, null, null, null);
    }

    /** Request lengkap v2.4: field tambahan file native path /
     *  offset / data hanya dikirim bila diisi, jadi request lama
     *  bentuknya persis sama seperti sebelumnya. confirm dipakai
     *  token reboot/poweroff maupun nilai file_upload
     *  (truncate/append) dan file_delete (yes/yes-recursive). */
    public static String buildRequestJson(String key, String cmd, String confirmToken,
                                          String path, Long offset, String data) {
        StringBuilder b = new StringBuilder("{");
        b.append("\"key\":").append(MiniJson.quote(key == null ? "" : key));
        b.append(",\"cmd\":").append(MiniJson.quote(cmd == null ? "" : cmd));
        if (confirmToken != null && !confirmToken.isEmpty())
            b.append(",\"confirm\":").append(MiniJson.quote(confirmToken));
        if (path != null)
            b.append(",\"path\":").append(MiniJson.quote(path));
        if (offset != null)
            b.append(",\"offset\":").append(offset.longValue());
        if (data != null)
            b.append(",\"data\":").append(MiniJson.quote(data));
        return b.append('}').toString();
    }

    public static final class Result {
        public boolean ok;
        public String cmd;
        public String error;      // auth | unknown_cmd | need_confirm | lainnya | null
        public String message;
        public String token;      // token konfirmasi bila need_confirm
        public Map<String, Object> data = Collections.emptyMap();
        public List<Object> devices = Collections.emptyList(); // khusus cmd devices

        public boolean needConfirm() {
            return !ok && "need_confirm".equals(error) && token != null && !token.isEmpty();
        }
    }

    @SuppressWarnings("unchecked")
    public static Result parseResponse(String json) {
        Map<String, Object> root = MiniJson.parseObject(json);
        Result r = new Result();
        Object ok = root.get("ok");
        if (!(ok instanceof Boolean))
            throw new IllegalArgumentException("respons tanpa field ok");
        r.ok = (Boolean) ok;
        r.cmd = asString(root.get("cmd"));
        r.error = asString(root.get("error"));
        r.message = asString(root.get("message"));
        Object data = root.get("data");
        if (data instanceof Map) r.data = (Map<String, Object>) data;
        // devices: data bisa berupa {"devices":[...]} atau langsung array di data.
        Object dev = r.data.get("devices");
        if (dev instanceof List) r.devices = (List<Object>) dev;
        else if (data instanceof List) r.devices = (List<Object>) data;
        // Token konfirmasi: terima di beberapa tempat wajar agar tahan variasi agen.
        r.token = firstNonEmpty(asString(root.get("token")),
                asString(root.get("confirm_token")),
                asString(r.data.get("token")),
                asString(r.data.get("confirm_token")));
        return r;
    }

    private static String firstNonEmpty(String... vals) {
        for (String v : vals) if (v != null && !v.isEmpty()) return v;
        return null;
    }

    public static String asString(Object v) {
        return v instanceof String ? (String) v : null;
    }

    public static String str(Map<String, Object> m, String k) {
        return m == null ? null : asString(m.get(k));
    }

    public static long lng(Map<String, Object> m, String k, long def) {
        Object v = m == null ? null : m.get(k);
        if (v instanceof Number) return ((Number) v).longValue();
        return def;
    }

    public static double dbl(Map<String, Object> m, String k, double def) {
        Object v = m == null ? null : m.get(k);
        if (v instanceof Number) return ((Number) v).doubleValue();
        return def;
    }

    public static Boolean bool(Map<String, Object> m, String k) {
        Object v = m == null ? null : m.get(k);
        return v instanceof Boolean ? (Boolean) v : null;
    }
}
