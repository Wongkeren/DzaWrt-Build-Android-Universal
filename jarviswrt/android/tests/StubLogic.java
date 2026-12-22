import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import id.dzawrt.jarviswrt.MiniJson;

/** Logika agen tiruan 2.4 sesuai kontrak: JSON stdin jarviswrt-cmd
 *  -> JSON stdout (transport SSH in-process; Java TCP diblokir
 *  guard sandbox). Termasuk access_mode webui|termfile dan
 *  file native file_* (hanya termfile) di filesystem memori. */
public class StubLogic {
    public static final String KEY = "kunci-rahasia-uji-0123456789abcdef";
    public static final String TOKEN = "tok-123";
    public String lastBody = "";
    public int requestCount = 0;
    public boolean webuiEnabled = true;
    public boolean remoteOff = false;
    public String accessMode = "webui";

    // Filesystem memori untuk file native.
    public final Set<String> dirs = new LinkedHashSet<>();
    public final Map<String, byte[]> files = new LinkedHashMap<>();

    public StubLogic() {
        dirs.add("/");
        dirs.add("/root");
        dirs.add("/root/dokumen");
        files.put("/root/halo.txt",
                "halo dari STB\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        files.put("/root/kosong.bin", new byte[0]);
        files.put("/root/dokumen/catatan.txt",
                "catatan\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        byte[] big = new byte[48 * 1024 * 2 + 1234];
        for (int i = 0; i < big.length; i++) big[i] = (byte) (i * 31 + 7);
        files.put("/root/besar.bin", big);
    }

    public String handle(String body) {
        requestCount++;
        lastBody = body;
        try {
            Map<String, Object> req = MiniJson.parseObject(body);
            String key = (String) req.get("key");
            String cmd = (String) req.get("cmd");
            String confirm = (String) req.get("confirm");
            if (!KEY.equals(key))
                return "{\"ok\":false,\"error\":\"auth\",\"message\":\"kunci salah\"}";
            if (remoteOff)
                return "{\"ok\":false,\"error\":\"remote_off\",\"message\":\"saklar OFF\"}";
            if ("status".equals(cmd))
                return "{\"ok\":true,\"cmd\":\"status\",\"message\":\"ok\",\"data\":{"
                    + "\"hostname\":\"Dza-Wrt\",\"uptime_s\":90061,\"load1\":0.42,"
                    + "\"mem_total_kb\":1048576,\"mem_avail_kb\":524288,\"temp_c\":55.5,"
                    + "\"wan_iface\":\"eth1\",\"wan_ip\":\"192.168.100.149\","
                    + "\"wans\":[{\"name\":\"wifi\",\"device\":\"wlan1\",\"up\":true,\"ipv4\":\"192.168.100.149\",\"is_default\":true,\"metric\":10,\"is_primary\":true},"
                    + "{\"name\":\"wwan\",\"device\":\"wwan0\",\"up\":true,\"ipv4\":\"10.24.36.189\",\"is_default\":true,\"metric\":20,\"is_primary\":false},"
                    + "{\"name\":\"wan\",\"device\":\"eth0\",\"up\":false,\"is_default\":false,\"metric\":-1,\"is_primary\":false}],\"nikki\":true,"
                    + "\"parental\":\"5.2-r3 aktif\",\"devices_count\":3,"
                    + "\"webui_enabled\":" + (webuiEnabled && "webui".equals(accessMode))
                    + ",\"webui_port\":80,"
                    + "\"webui_url\":\"http://100.101.102.103/cgi-bin/luci/\","
                    + "\"access_mode\":\"" + accessMode + "\","
                    + "\"agent\":\"2.4\","
                    + "\"services\":{"
                    + "\"openclash\":{\"installed\":true,\"running\":true,\"enabled\":true},"
                    + "\"tomato\":{\"installed\":true,\"running\":false,\"enabled\":false},"
                    + "\"nikki\":{\"installed\":true,\"running\":true,\"enabled\":true},"
                    + "\"adguard\":{\"installed\":false,\"running\":false,\"enabled\":false},"
                    + "\"firewall\":{\"installed\":true,\"running\":true,\"enabled\":true},"
                    + "\"rpcd\":{\"installed\":true,\"running\":true,\"enabled\":true},"
                    + "\"uhttpd\":{\"installed\":true,\"running\":true,\"enabled\":true}},"
                    + "\"tinyfm\":{\"installed\":true,\"port\":8080,\"path\":\"/tinyfm/\"},"
                    + "\"luci_paths\":{\"luci\":\"\",\"dzaparental\":\"admin/services/dzaparental\","
                    + "\"nikki\":\"admin/services/nikki\",\"openclash\":\"admin/services/openclash\","
                    + "\"tomato\":\"admin/services/tomato\",\"jarviswrt\":\"admin/services/jarviswrt\","
                    + "\"tinyfm\":\"admin/system/tinyfm\"},"
                    + "\"tailscale_ip\":\"100.101.102.103\"}}";
            if ("devices".equals(cmd))
                return "{\"ok\":true,\"cmd\":\"devices\",\"data\":{\"devices\":["
                    + "{\"name\":\"Realme 9 Pro\",\"ip\":\"192.168.1.50\",\"mac\":\"aa:bb:cc:dd:ee:01\"},"
                    + "{\"name\":\"\",\"ip\":\"192.168.1.51\",\"mac\":\"aa:bb:cc:dd:ee:02\"},"
                    + "{\"name\":\"PC pengguna\",\"ip\":\"192.168.1.60\",\"mac\":\"aa:bb:cc:dd:ee:03\"}]}}";
            if ("reboot".equals(cmd) || "poweroff".equals(cmd)) {
                if (confirm == null)
                    return "{\"ok\":false,\"error\":\"need_confirm\",\"token\":\"" + TOKEN
                         + "\",\"message\":\"yakin?\"}";
                if (TOKEN.equals(confirm))
                    return "{\"ok\":true,\"cmd\":\"" + cmd + "\",\"message\":\"dilaksanakan\",\"data\":{}}";
                return "{\"ok\":false,\"error\":\"bad_confirm\",\"message\":\"token salah\"}";
            }
            if ("mode_termfile".equals(cmd) || "mode_webui".equals(cmd)) {
                accessMode = "mode_termfile".equals(cmd) ? "termfile" : "webui";
                return "{\"ok\":true,\"cmd\":\"" + cmd + "\",\"data\":{"
                    + "\"access_mode\":\"" + accessMode + "\","
                    + "\"webui_enabled\":" + ("webui".equals(accessMode) && webuiEnabled)
                    + ",\"agent\":\"2.4\"}}";
            }
            if ("webui_on".equals(cmd) && "termfile".equals(accessMode))
                return "{\"ok\":false,\"error\":\"mode_termfile\","
                    + "\"message\":\"Web UI dimatikan di mode termfile\"}";
            if ("webui_on".equals(cmd) || "webui_off".equals(cmd)) {
                webuiEnabled = "webui_on".equals(cmd);
                return "{\"ok\":true,\"cmd\":\"" + cmd + "\",\"data\":{\"webui_enabled\":"
                    + webuiEnabled + ",\"webui_port\":80,"
                    + "\"access_mode\":\"" + accessMode + "\"}}";
            }
            if (cmd != null && cmd.startsWith("file_"))
                return handleFile(cmd, req, confirm);
            if (cmd.startsWith("svc_adguard_"))
                return "{\"ok\":false,\"error\":\"not_installed\",\"message\":\"adguard tidak terpasang\"}";
            if (cmd.startsWith("svc_") || cmd.equals("restart_firewall")
                    || cmd.equals("restart_rpcd") || cmd.equals("restart_uhttpd"))
                return "{\"ok\":true,\"cmd\":\"" + cmd + "\",\"data\":{}}";
            if ("restart_nikki".equals(cmd) || "wifi_on".equals(cmd) || "wifi_off".equals(cmd))
                return "{\"ok\":true,\"cmd\":\"" + cmd + "\",\"data\":{}}";
            if ("rusak".equals(cmd)) return "ini bukan json {{{";
            return "{\"ok\":false,\"error\":\"unknown_cmd\",\"message\":\"tidak dikenal\"}";
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":\"bad_json\",\"message\":"
                + MiniJson.quote(String.valueOf(e.getMessage())) + "}";
        }
    }

    private String handleFile(String cmd, Map<String, Object> req, String confirm) {
        if (!"termfile".equals(accessMode))
            return "{\"ok\":false,\"error\":\"mode_webui\","
                + "\"message\":\"file native hanya di mode termfile\"}";
        String path = normalize((String) req.get("path"));
        if ("file_list".equals(cmd)) {
            if (!dirs.contains(path))
                return error("not_found", "folder tidak ada: " + path);
            List<String> names = new ArrayList<>();
            for (String d : dirs)
                if (!d.equals(path) && path.equals(parentOf(d))) names.add(d);
            for (String f : files.keySet())
                if (path.equals(parentOf(f))) names.add(f);
            Collections.sort(names);
            StringBuilder b = new StringBuilder();
            b.append("{\"ok\":true,\"cmd\":\"file_list\",\"data\":{");
            b.append("\"path\":").append(MiniJson.quote(path)).append(',');
            String parent = parentOf(path);
            b.append("\"parent\":")
             .append(parent == null ? "null" : MiniJson.quote(parent))
             .append(",\"entries\":[");
            boolean first = true;
            for (String child : names) {
                if (!first) b.append(',');
                first = false;
                boolean isDir = dirs.contains(child);
                b.append("{\"name\":").append(MiniJson.quote(nameOf(child)))
                 .append(",\"type\":\"").append(isDir ? "dir" : "file").append('"')
                 .append(",\"size\":").append(isDir ? 0 : files.get(child).length)
                 .append(",\"mtime\":1766000000}");
            }
            b.append("],\"truncated\":false}}");
            return b.toString();
        }
        if ("file_download".equals(cmd)) {
            byte[] data = files.get(path);
            if (data == null) return error("not_found", "berkas tidak ada: " + path);
            long offset = req.get("offset") instanceof Number
                    ? ((Number) req.get("offset")).longValue() : 0;
            if (offset < 0 || offset > data.length)
                return error("bad_offset", "offset di luar berkas");
            int from = (int) offset;
            int length = Math.min(48 * 1024, data.length - from);
            byte[] chunk = new byte[length];
            System.arraycopy(data, from, chunk, 0, length);
            long next = offset + length;
            return "{\"ok\":true,\"cmd\":\"file_download\",\"data\":{"
                + "\"size\":" + data.length
                + ",\"next_offset\":" + next
                + ",\"eof\":" + (next >= data.length)
                + ",\"data_b64\":\""
                + Base64.getEncoder().encodeToString(chunk) + "\"}}";
        }
        if ("file_upload".equals(cmd)) {
            String parent = parentOf(path);
            if (parent == null || !dirs.contains(parent))
                return error("not_found", "folder tujuan tidak ada: " + parent);
            if (dirs.contains(path))
                return error("is_dir", "tujuan adalah folder: " + path);
            String b64 = (String) req.get("data");
            byte[] chunk = b64 == null || b64.isEmpty()
                    ? new byte[0] : Base64.getDecoder().decode(b64);
            if ("truncate".equals(confirm)) {
                files.put(path, chunk);
            } else if ("append".equals(confirm)) {
                byte[] old = files.get(path);
                if (old == null) return error("not_found", "append tanpa truncate");
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                out.write(old, 0, old.length);
                out.write(chunk, 0, chunk.length);
                files.put(path, out.toByteArray());
            } else {
                return error("need_confirm", "confirm truncate/append wajib");
            }
            return "{\"ok\":true,\"cmd\":\"file_upload\",\"data\":{"
                + "\"path\":" + MiniJson.quote(path)
                + ",\"size\":" + files.get(path).length + "}}";
        }
        if ("file_mkdir".equals(cmd)) {
            String parent = parentOf(path);
            if (parent == null || !dirs.contains(parent))
                return error("not_found", "folder induk tidak ada: " + parent);
            if (dirs.contains(path) || files.containsKey(path))
                return error("exists", "sudah ada: " + path);
            dirs.add(path);
            return "{\"ok\":true,\"cmd\":\"file_mkdir\",\"data\":{\"path\":"
                + MiniJson.quote(path) + "}}";
        }
        if ("file_delete".equals(cmd)) {
            if (files.containsKey(path)) {
                if (!"yes".equals(confirm) && !"yes-recursive".equals(confirm))
                    return error("need_confirm", "confirm yes wajib");
                files.remove(path);
                return okData(cmd, path);
            }
            if (dirs.contains(path)) {
                if ("/".equals(path) || "/root".equals(path))
                    return error("protected", "folder ini dilindungi");
                if (!"yes-recursive".equals(confirm))
                    return error("need_recursive",
                            "folder butuh confirm yes-recursive");
                String prefix = path + "/";
                dirs.removeIf(d -> d.equals(path) || d.startsWith(prefix));
                files.keySet().removeIf(f -> f.startsWith(prefix));
                return okData(cmd, path);
            }
            return error("not_found", "tidak ada: " + path);
        }
        return "{\"ok\":false,\"error\":\"unknown_cmd\",\"message\":\"tidak dikenal\"}";
    }

    private static String okData(String cmd, String path) {
        return "{\"ok\":true,\"cmd\":\"" + cmd + "\",\"data\":{\"path\":"
            + MiniJson.quote(path) + "}}";
    }

    private static String error(String kind, String message) {
        return "{\"ok\":false,\"error\":\"" + kind + "\",\"message\":"
            + MiniJson.quote(message) + "}";
    }

    private static String normalize(String path) {
        if (path == null || path.trim().isEmpty()) return "/root";
        String p = path.trim();
        if (!p.startsWith("/")) p = "/" + p;
        while (p.contains("//")) p = p.replace("//", "/");
        while (p.length() > 1 && p.endsWith("/"))
            p = p.substring(0, p.length() - 1);
        return p;
    }

    private static String parentOf(String path) {
        if ("/".equals(path)) return null;
        int slash = path.lastIndexOf('/');
        return slash <= 0 ? "/" : path.substring(0, slash);
    }

    private static String nameOf(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
