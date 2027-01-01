import id.dzawrt.jarviswrt.AddressCheck;
import id.dzawrt.jarviswrt.ConnectionMode;
import id.dzawrt.jarviswrt.AgentClient;
import id.dzawrt.jarviswrt.CommandParse;
import id.dzawrt.jarviswrt.Format;
import id.dzawrt.jarviswrt.MiniJson;
import id.dzawrt.jarviswrt.Protocol;
import id.dzawrt.jarviswrt.HostKeyCheck;
import id.dzawrt.jarviswrt.KeyBytes;
import id.dzawrt.jarviswrt.PinHash;
import id.dzawrt.jarviswrt.PinFlow;
import id.dzawrt.jarviswrt.Services;
import id.dzawrt.jarviswrt.VtScreen;
import id.dzawrt.jarviswrt.BackNav;
import id.dzawrt.jarviswrt.FaceLogic;
import id.dzawrt.jarviswrt.CertDecision;
import id.dzawrt.jarviswrt.WebUiUrls;
import id.dzawrt.jarviswrt.TerminalFont;
import id.dzawrt.jarviswrt.AutoLogin;
import id.dzawrt.jarviswrt.KeySaveLogic;
import id.dzawrt.jarviswrt.KeySyncLogic;
import id.dzawrt.jarviswrt.RouteStatusLogic;
import id.dzawrt.jarviswrt.TerminalLogic;
import id.dzawrt.jarviswrt.SetupCardLogic;
import id.dzawrt.jarviswrt.AccessMode;
import id.dzawrt.jarviswrt.NativeFiles;
import id.dzawrt.jarviswrt.VoiceCommands;
import id.dzawrt.jarviswrt.VoiceChoice;
import id.dzawrt.jarviswrt.TsLogic;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Harness uji sandbox: menjalankan kode klien yang sama dengan aplikasi
 *  melawan agen tiruan sesuai protokol. Keluar != 0 bila ada yang gagal. */
public class TestMain {
    static int pass = 0, fail = 0;

    static void check(String name, boolean cond) {
        if (cond) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    static void eq(String name, Object want, Object got) {
        boolean ok = want == null ? got == null : want.equals(got);
        if (!ok) System.out.println("  want=" + want + " got=" + got);
        check(name, ok);
    }

    public static void main(String[] args) throws Exception {
        // Transport SSH in-process: Java TCP diblokir guard sandbox
        // ("Other TCP connections is turned off"), jadi SSH sungguhan
        // tidak bisa diuji di sini. Stub ini meniru level SSH exec:
        // menerima Config + perintah exec + JSON stdin, membalas
        // exit status + stdout JSON agen tiruan. Semua kode di atas
        // transport (bangun request, parse respons, mapping error,
        // alur confirm, remote_off) adalah kode aplikasi yang sama.
        StubLogic stub = new StubLogic();
        final String[] lastExec = {null};
        final AgentClient.Config[] lastCfg = {null};
        AgentClient.transport = (cfg, execCmd, stdin, cms, rms) -> {
            lastExec[0] = execCmd;
            lastCfg[0] = cfg;
            String text = new String(stdin, StandardCharsets.UTF_8);
            if (cfg.port == 9) throw new ConnectException("refused (tiruan)");
            if ("100.64.9.9".equals(cfg.host))
                throw new AgentClient.SshAuthException("Auth fail (tiruan)");
            if ("100.64.9.10".equals(cfg.host))
                throw new AgentClient.HostKeyChangedException(
                        "SHA256:lama", "SHA256:baru");
            if (text.contains("\"cmd\":\"lambat\"")) {
                Thread.sleep(Math.min(rms + 200L, 3000L));
                throw new SocketTimeoutException("read timed out (tiruan)");
            }
            if (execCmd.contains("df -kP"))
                return new AgentClient.Response(0,
                        "/dev/root 1048576 524288 524288 50% /\n"
                        + "/dev/mmcblk2p2 2097152 1048576 1048576 50% /overlay\n", "");
            if (execCmd.contains("ping -c 1"))
                return new AgentClient.Response(0,
                        "PING_OK\nDNS_OK\nHTTPS_OK 203.0.113.9\n", "");
            if (execCmd.contains("api.ipify.org"))
                return new AgentClient.Response(0, "203.0.113.9\n", "");
            if (execCmd.contains("setuci") && execCmd.contains("label='"))
                return new AgentClient.Response(0,
                        "{\"ok\":true,\"installed\":true,\"running\":true,"
                        + "\"enabled\":true,\"init\":\"nikki\","
                        + "\"message\":\"Layanan berjalan (proses terverifikasi di STB).\"}\n", "");
            if ("jarviswrt key".equals(execCmd))
                return new AgentClient.Response(0, StubLogic.KEY + "\n", "");
            if (text.contains("\"cmd\":\"cmd_hilang\""))
                return new AgentClient.Response(127, "",
                        "sh: /usr/bin/jarviswrt-cmd: not found");
            return new AgentClient.Response(0, stub.handle(text), "");
        };
        AgentClient.Config cfg = new AgentClient.Config();
        cfg.host = "100.101.102.103";
        cfg.port = 22;
        cfg.user = "root";
        cfg.password = "password-uji";
        try {
            // 1. status parse semua field
            AgentClient.Outcome o = AgentClient.send(cfg, StubLogic.KEY, "status", null, 3000, 5000);
            check("status ok", o.ok());
            eq("status hostname", "Dza-Wrt", Protocol.str(o.resp.data, "hostname"));
            eq("status uptime_s", 90061L, Protocol.lng(o.resp.data, "uptime_s", -1));
            eq("status nikki", Boolean.TRUE, Protocol.bool(o.resp.data, "nikki"));
            eq("status parental", "5.2-r3 aktif", Protocol.str(o.resp.data, "parental"));
            eq("status devices_count", 3L, Protocol.lng(o.resp.data, "devices_count", -1));
            check("kartu status ada RAM 512 MB dari 1.0 GB",
                    Format.statusCard(o.resp.data).contains("512 MB dari 1.0 GB"));
            String card = Format.statusCard(o.resp.data);
            check("kartu status hanya WAN aktif tampil, WAN mati sembunyi",
                    card.contains("WAN wifi: 192.168.100.149 AKTIF (jalur utama)")
                    && card.contains("WAN wwan: 10.24.36.189 AKTIF (cadangan default)")
                    && !card.contains("WAN wan:")
                    && !card.contains("MATI"));
            check("hanya satu jalur utama (metric terkecil)",
                    card.indexOf("jalur utama") == card.lastIndexOf("jalur utama"));
            eq("status webui_enabled", Boolean.TRUE, Protocol.bool(o.resp.data, "webui_enabled"));
            eq("status webui_port 80 (LuCI utama)", 80L, Protocol.lng(o.resp.data, "webui_port", -1));
            check("kalimat TTS status", Format.statusSpoken(o.resp.data)
                    .startsWith("STB Dza-Wrt online. Uptime 1 hari 1 jam 1 menit."));
            check("body request sesuai protokol",
                    stub.lastBody.equals("{\"key\":\"" + StubLogic.KEY + "\",\"cmd\":\"status\"}"));

            // 2. kunci lama sesudah flash ulang: ambil kunci baru lewat
            // SSH root tersimpan, simpan, ulangi status otomatis.
            final String[] savedKey = {null};
            cfg.keySaver = k -> savedKey[0] = k;
            o = AgentClient.send(cfg, "kunci-lama-sesudah-flash", "status", null, 3000, 5000);
            check("kunci berubah tersinkron otomatis", o.ok() && o.keySynced);
            eq("kunci baru tersimpan", StubLogic.KEY, savedKey[0]);
            check("catatan sinkron jujur", o.resp.message.contains("disinkron otomatis"));
            eq("parse kunci CLI", StubLogic.KEY,
                    KeySyncLogic.parseFetchedKey("catatan\n" + StubLogic.KEY + "\n"));
            check("kunci pendek ditolak", KeySyncLogic.parseFetchedKey("pendek") == null);
            String localAuth = RouteStatusLogic.message(ConnectionMode.LOCAL,
                    "192.168.1.1", "auth", "Kunci agen salah.");
            check("status Lokal tidak dicampur kunci agen",
                    localAuth.contains("Lokal") && localAuth.contains("terdeteksi")
                            && !localAuth.toLowerCase().contains("kunci agen"));
            String remoteAuth = RouteStatusLogic.message(ConnectionMode.REMOTE,
                    "100.116.93.18", "auth", "Kunci agen salah.");
            check("pesan kunci hanya jalur Jauh",
                    remoteAuth.contains("Jauh") && remoteAuth.contains("kunci agen"));
            eq("judul status Lokal", "🏠 Lokal STB Online",
                    RouteStatusLogic.title(ConnectionMode.LOCAL, true));
            eq("baris Jauh terpisah", "🌍 Jauh • 100.116.93.18 — belum dicek",
                    RouteStatusLogic.routeLine(ConnectionMode.REMOTE,
                            "100.116.93.18", "belum dicek"));

            // 3. unknown_cmd
            o = AgentClient.send(cfg, StubLogic.KEY, "terbang", null, 3000, 5000);
            eq("unknown_cmd errorKind", "unknown_cmd", o.errorKind);

            // 4. need_confirm -> confirm (reboot & poweroff)
            for (String cmd : new String[]{"reboot", "poweroff"}) {
                o = AgentClient.send(cfg, StubLogic.KEY, cmd, null, 3000, 5000);
                check(cmd + " need_confirm", o.resp != null && o.resp.needConfirm());
                eq(cmd + " token terbaca", StubLogic.TOKEN, o.resp.token);
                o = AgentClient.send(cfg, StubLogic.KEY, cmd, o.resp.token, 3000, 5000);
                check(cmd + " confirm ok", o.ok());
                check(cmd + " body ada confirm", stub.lastBody.contains("\"confirm\":\"" + StubLogic.TOKEN + "\""));
            }
            // token di dalam data juga diterima
            Protocol.Result r = Protocol.parseResponse(
                    "{\"ok\":false,\"error\":\"need_confirm\",\"data\":{\"token\":\"abc\"}}");
            check("token di data terbaca", r.needConfirm() && "abc".equals(r.token));

            // 5. devices
            o = AgentClient.send(cfg, StubLogic.KEY, "devices", null, 3000, 5000);
            check("devices ok", o.ok());
            eq("devices jumlah", 3, o.resp.devices.size());
            check("devices teks", Format.devicesText(o.resp.devices).contains("Realme 9 Pro — 192.168.1.50"));
            check("devices TTS", Format.devicesSpoken(o.resp.devices)
                    .equals("3 perangkat online: Realme 9 Pro, PC pengguna."));

            // 6. perintah aksi sederhana
            for (String cmd : new String[]{"restart_nikki", "wifi_on", "wifi_off"}) {
                o = AgentClient.send(cfg, StubLogic.KEY, cmd, null, 3000, 5000);
                check(cmd + " ok", o.ok());
            }

            // 7. timeout: stub tidur 3 dtk, klien batas 600 ms
            long t0 = System.currentTimeMillis();
            o = AgentClient.send(cfg, StubLogic.KEY, "lambat", null, 3000, 600);
            long dt = System.currentTimeMillis() - t0;
            eq("timeout errorKind", "timeout", o.errorKind);
            check("timeout terpetakan cepat (" + dt + "ms)", dt < 2500);
            check("timeout pesan singkat Tailscale",
                    o.friendly.contains("timeout") && o.friendly.contains("Tailscale"));

            // 8. tidak terjangkau: port tertutup
            cfg.port = 9;
            o = AgentClient.send(cfg, StubLogic.KEY, "status", null, 1500, 1500);
            cfg.port = 22;
            eq("unreachable errorKind", "unreachable", o.errorKind);
            check("unreachable pesan singkat Tailscale",
                    o.friendly.contains("tidak terjangkau")
                    && o.friendly.contains("Tailscale"));

            // 9. respons rusak
            o = AgentClient.send(cfg, StubLogic.KEY, "rusak", null, 3000, 5000);
            eq("bad_response errorKind", "bad_response", o.errorKind);

            // 10. parental null + nikki mati tetap terformat
            r = Protocol.parseResponse("{\"ok\":true,\"cmd\":\"status\",\"data\":{"
                    + "\"hostname\":\"STB\",\"uptime_s\":65,\"mem_total_kb\":524288,"
                    + "\"mem_avail_kb\":262144,\"nikki\":false,\"parental\":null,\"devices_count\":0}}");
            check("parental null -> tidak terdeteksi",
                    Format.statusCard(r.data).contains("dzaparental: tidak terdeteksi"));
            check("nikki mati di kartu", Format.statusCard(r.data).contains("Nikki: mati"));

            // 11. escaping kunci aneh tetap JSON valid & terbaca balik
            String weird = "ku\"nci\\rahasia\nbaru";
            Object back = MiniJson.parseObject(Protocol.buildRequestJson(weird, "status", null)).get("key");
            eq("escaping kunci", weird, back);

            // 12. suara -> perintah
            eq("suara status", "status", CommandParse.parse("cek status STB"));
            eq("suara perangkat", "devices", CommandParse.parse("Perangkat online siapa saja?"));
            eq("suara restart nikki", "restart_nikki", CommandParse.parse("restart Nikki"));
            eq("suara wifi nyala", "wifi_on", CommandParse.parse("nyalakan wifi"));
            eq("suara wifi mati", "wifi_off", CommandParse.parse("matikan wifi"));
            eq("suara wifi off", "wifi_off", CommandParse.parse("wifi off"));
            eq("suara restart stb", "reboot", CommandParse.parse("restart stb"));
            eq("suara reboot openwrt", "reboot", CommandParse.parse("reboot openwrt"));
            eq("suara matikan stb", "poweroff", CommandParse.parse("matikan stb"));
            eq("suara shutdown router", "poweroff", CommandParse.parse("shutdown router"));
            eq("suara ambigu restart saja ditolak", null, CommandParse.parse("restart"));
            eq("suara ngawur ditolak", null, CommandParse.parse("putar musik dangdut"));
            eq("suara kosong ditolak", null, CommandParse.parse(""));

            // 13. set berbahaya
            check("berbahaya: restart_nikki/wifi_off/reboot/poweroff",
                    Protocol.isDangerous("restart_nikki") && Protocol.isDangerous("wifi_off")
                    && Protocol.isDangerous("reboot") && Protocol.isDangerous("poweroff"));
            check("tidak berbahaya: status/devices/wifi_on",
                    !Protocol.isDangerous("status") && !Protocol.isDangerous("devices")
                    && !Protocol.isDangerous("wifi_on"));

            // 14. alamat Tailscale
            eq("alamat 100.x valid", "100.101.102.103", AddressCheck.check("100.101.102.103").host);
            eq("alamat http+port dinormalkan", "100.101.102.103",
                    AddressCheck.check("http://100.101.102.103:22/").host);
            eq("alamat MagicDNS valid", "dza-wrt.tail1234.ts.net",
                    AddressCheck.check("Dza-Wrt.Tail1234.ts.net").host);
            eq("alamat nama pendek valid", "dza-wrt", AddressCheck.check("dza-wrt").host);
            check("IP LAN ditolak", !AddressCheck.check("192.168.1.1").valid());
            check("100.x di luar CGNAT ditolak", !AddressCheck.check("100.200.1.1").valid());
            check("domain internet ditolak", !AddressCheck.check("contoh.com").valid());
            check("alamat kosong ditolak", !AddressCheck.check("  ").valid());
            check("alamat ada path ditolak", !AddressCheck.check("100.64.1.1/cmd").valid());

            // 15. format uptime/RAM
            eq("uptime detik", "45 detik", Format.uptime(45));
            eq("uptime jam", "2 jam 5 menit", Format.uptime(7500));
            eq("mb", "512 MB", Format.mb(524288));
            // 16. terminal VT: teks, warna, kursor, hapus, scrollback, alt screen
            VtScreen vt = new VtScreen(20, 4);
            vt.feed("root@Dza-Wrt:~# ls\r\nfile1  file2\r\n");
            check("vt teks dasar", vt.screenText().startsWith("root@Dza-Wrt:~# ls"));
            vt.feed("\u001b[31mMERAH\u001b[0m biasa");
            check("vt warna merah tercatat", vt.snapshot(false).get(2)[0].fg == 1
                    && vt.snapshot(false).get(2)[5].fg == -1);
            vt.feed("\r\u001b[Kbersih");
            check("vt hapus baris (EL)", vt.screenText().contains("bersih")
                    && !vt.screenText().contains("MERAH"));
            vt.feed("\u001b[1;1HATAS");
            check("vt gerak kursor CUP", vt.screenText().startsWith("ATAS"));
            VtScreen vt2 = new VtScreen(10, 3);
            vt2.feed("satu\r\ndua\r\ntiga\r\nempat\r\nlima");
            check("vt scrollback", vt2.scrollbackSize() == 2
                    && vt2.screenText().equals("tiga\nempat\nlima"));
            vt2.feed("\u001b[?1049hLAYAR ALT");
            check("vt alt screen masuk", vt2.screenText().equals("LAYAR ALT"));
            vt2.feed("\u001b[?1049l");
            check("vt alt screen keluar, layar lama balik",
                    vt2.screenText().equals("tiga\nempat\nlima"));
            VtScreen vt3 = new VtScreen(10, 3);
            vt3.feed("abc\bX");
            check("vt backspace", vt3.screenText().equals("abX"));
            vt3.feed("\u001b]0;judul\u0007\r\nbaru");
            check("vt OSC diabaikan", vt3.screenText().contains("baru"));
            vt3.resize(20, 5);
            check("vt resize", vt3.cols() == 20 && vt3.rows() == 5);

            // 17. tombol bantuan -> byte benar
            check("key Esc/Tab/Enter", KeyBytes.ESC[0] == 0x1b
                    && KeyBytes.TAB[0] == 0x09 && KeyBytes.ENTER[0] == '\r');
            check("key panah riwayat atas/bawah",
                    Arrays.equals(KeyBytes.UP, new byte[]{0x1b,'[','A'})
                    && Arrays.equals(KeyBytes.DOWN, new byte[]{0x1b,'[','B'}));
            check("key Ctrl+C/D/Z", KeyBytes.ctrl('c')[0] == 3
                    && KeyBytes.ctrl('D')[0] == 4 && KeyBytes.ctrl('z')[0] == 26);

            // 18. PIN: hash, benar, salah, format
            String stored = PinHash.hash("1234");
            check("pin tersimpan bukan polos", !stored.contains("1234") && stored.split(":").length == 3);
            check("pin benar diterima", PinHash.verify("1234", stored));
            check("pin salah ditolak", !PinHash.verify("9999", stored));
            check("pin rusak ditolak", !PinHash.verify("1234", "rusak"));
            check("format pin", PinHash.validPinFormat("123456")
                    && !PinHash.validPinFormat("123") && !PinHash.validPinFormat("abcd"));

            // 19. host key TOFU
            String fp1 = HostKeyCheck.fingerprintSha256("kunci-host-1".getBytes(StandardCharsets.UTF_8));
            String fp2 = HostKeyCheck.fingerprintSha256("kunci-host-2".getBytes(StandardCharsets.UTF_8));
            check("fingerprint gaya OpenSSH", fp1.startsWith("SHA256:") && !fp1.endsWith("="));
            check("tofu pertama kali", HostKeyCheck.decide(null, fp1) == HostKeyCheck.Decision.FIRST_SEEN);
            check("tofu cocok", HostKeyCheck.decide(fp1, fp1) == HostKeyCheck.Decision.MATCH);
            check("tofu berubah ditolak", HostKeyCheck.decide(fp1, fp2) == HostKeyCheck.Decision.CHANGED);
            // 20. Web UI URL & jalan pintas
            eq("webui luci utama port 80 tanpa port di URL", "http://100.101.102.103/cgi-bin/luci/",
                    WebUiUrls.luci("100.101.102.103", false, 80));
            eq("webui luci https 443", "https://dza-wrt.tail1.ts.net/cgi-bin/luci/",
                    WebUiUrls.luci("dza-wrt.tail1.ts.net", true, 443));
            eq("webui port khusus", "http://100.64.1.1:8080/cgi-bin/luci/",
                    WebUiUrls.luci("100.64.1.1", false, 8080));
            eq("webui dzaparental port 80", "http://100.64.1.1/cgi-bin/luci/admin/services/dzaparental",
                    WebUiUrls.dzaparental("100.64.1.1", false, 80));
            eq("webui nikki port 80", "http://100.64.1.1/cgi-bin/luci/admin/services/nikki",
                    WebUiUrls.nikki("100.64.1.1", false, 80));
            // migrasi port sekali v2.0: 18080 lama -> 80, pilihan eksplisit dihormati
            eq("migrasi port 18080 -> 80", 80, WebUiUrls.migratePort(18080, false));
            eq("port 18080 eksplisit sesudah migrasi dihormati", 18080,
                    WebUiUrls.migratePort(18080, true));
            eq("port 80 tetap 80", 80, WebUiUrls.migratePort(80, false));
            eq("port khusus lain tidak disentuh migrasi", 8080,
                    WebUiUrls.migratePort(8080, false));
            check("webui sameHost benar",
                    WebUiUrls.sameHost("http://100.64.1.1:8080/cgi-bin/luci/", "100.64.1.1"));
            check("webui sameHost host lain ditolak",
                    !WebUiUrls.sameHost("https://jahat.example.com/", "100.64.1.1"));
            check("webui isHttp", WebUiUrls.isHttp("https://x/") && !WebUiUrls.isHttp("intent://x"));

            // 21. Semua perintah tombol Remote + Web UI (audit tombol)
            for (String cmd : new String[]{Protocol.CMD_DEVICES, Protocol.CMD_RESTART_NIKKI,
                    Protocol.CMD_WIFI_ON, Protocol.CMD_WIFI_OFF}) {
                o = AgentClient.send(cfg, StubLogic.KEY, cmd, null, 3000, 5000);
                check("tombol perintah " + cmd + " ok", o.ok());
            }
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_WEBUI_OFF, null, 3000, 5000);
            check("webui_off ok", o.ok()
                    && Boolean.FALSE.equals(Protocol.bool(o.resp.data, "webui_enabled")));
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_STATUS, null, 3000, 5000);
            check("status sesudah webui_off nonaktif",
                    Boolean.FALSE.equals(Protocol.bool(o.resp.data, "webui_enabled")));
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_WEBUI_ON, null, 3000, 5000);
            check("webui_on ok port 80", o.ok()
                    && Protocol.lng(o.resp.data, "webui_port", -1) == 80L);
            check("label tombol webui", Protocol.label(Protocol.CMD_WEBUI_ON).contains("Web UI"));

            // 22. Terminal sempit HP: prompt hijau ANSI + riwayat panah atas
            VtScreen vtNarrow = new VtScreen(46, 18);
            vtNarrow.feed("\u001b[1;32mroot@Dza-Wrt\u001b[0m:~# ls\r\nfile1  file2\r\nroot@Dza-Wrt:~# ");
            check("terminal prompt rapi 46 kolom", vtNarrow.screenText().contains("root@Dza-Wrt:~# ls")
                    && vtNarrow.screenText().contains("file1  file2"));
            check("panah atas = ESC[A riwayat", Arrays.equals(KeyBytes.UP,
                    new byte[]{27, '[', 'A'}));
            check("panah bawah/kiri/kanan", KeyBytes.DOWN[2] == 'B'
                    && KeyBytes.LEFT[2] == 'D' && KeyBytes.RIGHT[2] == 'C');
            check("ctrl/esc/tab bytes", KeyBytes.ESC[0] == 27 && KeyBytes.TAB[0] == 9
                    && KeyBytes.ctrl('c')[0] == 3);

            // 21. keputusan sertifikat self-signed
            check("cert host STB pertama ditanya",
                    CertDecision.decide(true, null, "SHA256:AA") == CertDecision.Decision.ASK_USER);
            check("cert host STB sama sesudah setuju diterima",
                    CertDecision.decide(true, "SHA256:AA", "SHA256:AA") == CertDecision.Decision.ACCEPT_STORED);
            check("cert berubah ditanya lagi",
                    CertDecision.decide(true, "SHA256:AA", "SHA256:BB") == CertDecision.Decision.ASK_USER);
            check("cert host lain selalu ditolak",
                    CertDecision.decide(false, "SHA256:AA", "SHA256:AA") == CertDecision.Decision.REJECT_OTHER_HOST);

            // 22. tombol kembali Web UI
            check("kembali: riwayat dulu", BackNav.decide(true) == BackNav.Action.WEBVIEW_BACK);
            check("kembali: keluar layar", BackNav.decide(false) == BackNav.Action.EXIT_SCREEN);

            // 23. wajah robot animasi: keadaan, kedip, mulut, level mic
            check("wajah: level mic sunyi kecil, keras besar",
                    FaceLogic.micLevel(-2f) == 0f && FaceLogic.micLevel(10f) == 1f
                    && FaceLogic.micLevel(4f) > 0.4f && FaceLogic.micLevel(4f) < 0.6f);
            check("wajah: kedip tertutup di tengah, terbuka sesudahnya",
                    FaceLogic.blink(90) > 0.9f && FaceLogic.blink(1000) == 0f);
            check("wajah: mulut bicara bergerak, diam kecil",
                    FaceLogic.mouthOpen(FaceLogic.SPEAK, 0f, 0) !=
                        FaceLogic.mouthOpen(FaceLogic.SPEAK, 0f, 200)
                    && FaceLogic.mouthOpen(FaceLogic.IDLE, 0f, 0) < 0.15f
                    && FaceLogic.mouthOpen(FaceLogic.LISTEN, 1f, 0) > 0.8f);
            // 23b. robot full body joget: gerakan terbatas & beda per keadaan
            boolean jogetTerbatas = true;
            for (long t = 0; t < 20000; t += 37) {
                for (int st = 0; st <= 5; st++) {
                    float b = FaceLogic.danceBob(st, t, 0.7f);
                    float sw = FaceLogic.danceSway(st, t);
                    float aL = FaceLogic.armSwing(st, t, -1);
                    float aR = FaceLogic.armSwing(st, t, 1);
                    float lL = FaceLogic.legStep(st, t, -1);
                    float lR = FaceLogic.legStep(st, t, 1);
                    float ht = FaceLogic.headTilt(st, t);
                    if (b < -0.4f || b > 1f || sw < -1f || sw > 1f
                            || aL < -1f || aL > 1f || aR < -1f || aR > 1f
                            || lL < 0f || lL > 1f || lR < 0f || lR > 1f
                            || ht < -8f || ht > 8f) jogetTerbatas = false;
                }
            }
            check("robot joget: semua gerakan terbatas", jogetTerbatas);
            check("robot joget: idle & dengar joget, gagal diam lesu",
                    FaceLogic.danceSpeed(FaceLogic.IDLE) > 0
                    && FaceLogic.danceSpeed(FaceLogic.LISTEN) > FaceLogic.danceSpeed(FaceLogic.IDLE)
                    && FaceLogic.danceSpeed(FaceLogic.FAIL) == 0
                    && FaceLogic.armSwing(FaceLogic.SUCCESS, 0, -1) == 1f
                    && FaceLogic.legStep(FaceLogic.FAIL, 500, -1) == 0f);
            check("robot joget: kaki & tangan bergantian",
                    FaceLogic.legStep(FaceLogic.IDLE, 210, -1)
                        != FaceLogic.legStep(FaceLogic.IDLE, 210, 1)
                    && FaceLogic.armSwing(FaceLogic.IDLE, 210, -1)
                        != FaceLogic.armSwing(FaceLogic.IDLE, 210, 1));
            check("wajah: warna cincin beda per keadaan",
                    FaceLogic.ringColor(FaceLogic.LISTEN) != FaceLogic.ringColor(FaceLogic.IDLE)
                    && FaceLogic.ringColor(FaceLogic.SUCCESS) != FaceLogic.ringColor(FaceLogic.FAIL)
                    && FaceLogic.isFlash(FaceLogic.SUCCESS) && !FaceLogic.isFlash(FaceLogic.IDLE));

            // 24. transport SSH exec: perintah + config yang dipakai
            check("exec command jarviswrt-cmd", "/usr/bin/jarviswrt-cmd".equals(lastExec[0])
                    && "/usr/bin/jarviswrt-cmd".equals(Protocol.EXEC_COMMAND));
            check("config SSH efektif diteruskan ke transport",
                    lastCfg[0] == cfg && "root".equals(lastCfg[0].user)
                    && lastCfg[0].port == 22);
            check("read timeout restart_nikki lebih lama",
                    AgentClient.readTimeoutMs("restart_nikki")
                            > AgentClient.readTimeoutMs("status"));

            // 25. remote_off: pesan saklar OFF, dinyalakan sesudah LuCI normal
            stub.remoteOff = true;
            o = AgentClient.send(cfg, StubLogic.KEY, "status", null, 3000, 5000);
            stub.remoteOff = false;
            eq("remote_off errorKind", "remote_off", o.errorKind);
            check("remote_off pesan singkat",
                    o.friendly.contains("Remote OFF"));

            // 26. kredensial SSH belum diisi: jujur, transport tidak dipanggil
            AgentClient.Config noCred = new AgentClient.Config();
            noCred.host = "100.101.102.103";
            int before = stub.requestCount;
            o = AgentClient.send(noCred, StubLogic.KEY, "status", null, 3000, 5000);
            eq("tanpa kredensial SSH errorKind", "no_ssh_credentials", o.errorKind);
            check("tanpa password SSH pesan singkat",
                    o.friendly.contains("Password SSH kosong"));
            check("tanpa kredensial SSH tidak menghubungi STB",
                    stub.requestCount == before);
            AgentClient.Config passwordOnly = new AgentClient.Config();
            passwordOnly.host = "100.101.102.103";
            passwordOnly.password = "uji";
            check("password saja cukup sebagai kredensial SSH",
                    passwordOnly.hasSshCredentials() && !noCred.hasSshCredentials());

            // 27. login SSH ditolak & host key berubah
            AgentClient.Config badAuth = new AgentClient.Config();
            badAuth.host = "100.64.9.9"; badAuth.password = "salah";
            o = AgentClient.send(badAuth, StubLogic.KEY, "status", null, 3000, 5000);
            eq("ssh_auth errorKind", "ssh_auth", o.errorKind);
            check("ssh_auth pesan password SSH",
                    o.friendly.contains("Login SSH ditolak"));
            AgentClient.Config changed = new AgentClient.Config();
            changed.host = "100.64.9.10"; changed.password = "x";
            o = AgentClient.send(changed, StubLogic.KEY, "status", null, 3000, 5000);
            eq("hostkey_changed errorKind", "hostkey_changed", o.errorKind);
            check("hostkey_changed pesan singkat",
                    o.friendly.contains("Kunci STB berubah"));

            // 28. jarviswrt-cmd tidak ada di STB (exit 127)
            o = AgentClient.send(cfg, StubLogic.KEY, "cmd_hilang", null, 3000, 5000);
            eq("cmd hilang bad_response", "bad_response", o.errorKind);
            check("cmd hilang pesan pasang agen",
                    o.friendly.contains("belum terpasang"));

            // 29. huruf terminal 9sp: migrasi sekali dari bawaan lama
            check("font bawaan v2.0 = 9sp", TerminalFont.DEFAULT_SP == 9f);
            check("migrasi font 9,5 -> 9", TerminalFont.migrate(9.5f, false) == 9f);
            check("migrasi font 13/11,5/10,5 -> 9",
                    TerminalFont.migrate(13f, false) == 9f
                    && TerminalFont.migrate(11.5f, false) == 9f
                    && TerminalFont.migrate(10.5f, false) == 9f);
            check("pilihan manual lain tidak disentuh migrasi",
                    TerminalFont.migrate(12f, false) == 12f
                    && TerminalFont.migrate(8.5f, false) == 8.5f
                    && TerminalFont.migrate(14f, false) == 14f
                    && TerminalFont.migrate(9f, false) == 9f);
            check("sesudah migrasi manual 9,5 dihormati (sekali saja)",
                    TerminalFont.migrate(9.5f, true) == 9.5f
                    && TerminalFont.migrate(13f, true) == 13f);
            check("langkah A+/A- 0,5sp + batas 8..24",
                    TerminalFont.STEP_SP == 0.5f
                    && TerminalFont.clamp(9f + TerminalFont.STEP_SP) == 9.5f
                    && TerminalFont.clamp(9f - TerminalFont.STEP_SP) == 8.5f
                    && TerminalFont.clamp(7f) == 8f
                    && TerminalFont.clamp(30f) == 24f);
            // Perkiraan kolom HP sempit 360dp, fontScale 1,0,
            // monospace 0,6em, padding total 8dp.
            eq("perkiraan kolom 360dp @9sp", 65,
                    TerminalFont.colsEstimate(360f, 9f));
            eq("perkiraan kolom 360dp @9,5sp (lama)", 61,
                    TerminalFont.colsEstimate(360f, 9.5f));

            // 30. timeout fast respon: tidak kepanjangan
            eq("connect timeout 15 dtk", 15000, AgentClient.connectTimeoutMs());
            eq("read timeout status 20 dtk", 20000,
                    AgentClient.readTimeoutMs("status"));
            eq("read timeout restart_nikki 30 dtk", 30000,
                    AgentClient.readTimeoutMs("restart_nikki"));
            eq("read timeout webui_on 30 dtk", 30000,
                    AgentClient.readTimeoutMs("webui_on"));

            // 31. layanan v2.1: parse services + tinyfm dari status
            o = AgentClient.send(cfg, StubLogic.KEY, "status", null, 3000, 5000);
            java.util.Map<String, Services.Info> svc = Services.parse(o.resp.data);
            check("svc openclash jalan+boot", svc.get("openclash").known
                    && svc.get("openclash").installed && svc.get("openclash").running
                    && svc.get("openclash").enabled
                    && "JALAN".equals(svc.get("openclash").badgeRunning())
                    && "Boot ON".equals(svc.get("openclash").badgeEnabled()));
            check("svc tomato terpasang tapi mati", svc.get("tomato").installed
                    && !svc.get("tomato").running && !svc.get("tomato").enabled
                    && "MATI".equals(svc.get("tomato").badgeRunning())
                    && "Boot OFF".equals(svc.get("tomato").badgeEnabled()));
            check("svc adguard tidak terpasang jujur", svc.get("adguard").known
                    && !svc.get("adguard").installed
                    && "TIDAK TERPASANG".equals(svc.get("adguard").badgeRunning()));
            check("svc sistem firewall/rpcd/uhttpd terbaca",
                    svc.get("firewall").running && svc.get("rpcd").running
                    && svc.get("uhttpd").running);
            Services.TinyFm tiny = Services.parseTinyFm(o.resp.data);
            check("tinyfm terpasang port/path", tiny.known && tiny.installed
                    && tiny.port == 8080 && "/tinyfm/".equals(tiny.path));
            eq("tinyfm URL dari deteksi", "http://100.101.102.103:8080/tinyfm/",
                    WebUiUrls.tinyFmUrl("100.101.102.103", tiny.port, tiny.path));
            // agen lama tanpa services/tinyfm: belum diketahui, bukan tebakan
            Protocol.Result old = Protocol.parseResponse(
                    "{\"ok\":true,\"cmd\":\"status\",\"data\":{\"hostname\":\"STB\"}}");
            check("agen lama services belum diketahui",
                    !Services.parse(old.data).get("nikki").known
                    && "BELUM DIKETAHUI".equals(
                            Services.parse(old.data).get("nikki").badgeRunning())
                    && !Services.parseTinyFm(old.data).known);

            Protocol.Result flex = Protocol.parseResponse(
                    "{\"ok\":true,\"data\":{\"services\":{\"nikki\":"
                    + "{\"installed\":1,\"running\":\"true\",\"enabled\":0}},"
                    + "\"tinyfm\":{\"installed\":\"1\",\"port\":\"8081\",\"path\":\"fm\"}}}");
            check("svc/tinyfm tahan variasi tipe agen",
                    Services.parse(flex.data).get("nikki").installed
                    && Services.parse(flex.data).get("nikki").running
                    && !Services.parse(flex.data).get("nikki").enabled
                    && Services.parseTinyFm(flex.data).installed
                    && Services.parseTinyFm(flex.data).port == 8081);

            // 32. perintah layanan: nama, label, konfirmasi, kirim ke stub
            eq("cmd svc restart", "svc_openclash_restart",
                    Services.cmdFor("openclash", "restart"));
            eq("cmd svc disable tomato", "svc_tomato_disable",
                    Services.cmdFor("tomato", "disable"));
            eq("cmd sistem restart", "restart_uhttpd",
                    Services.cmdFor("uhttpd", "restart"));
            eq("label disable nikki", "Disable Nikki",
                    Protocol.label("svc_nikki_disable"));
            eq("label restart firewall", "Restart Firewall",
                    Protocol.label("restart_firewall"));
            check("konfirmasi: semua disable + restart sistem",
                    Protocol.isDangerous("svc_nikki_disable")
                    && Protocol.isDangerous("svc_openclash_disable")
                    && Protocol.isDangerous("svc_tomato_disable")
                    && Protocol.isDangerous("svc_adguard_disable")
                    && Protocol.isDangerous("restart_firewall")
                    && Protocol.isDangerous("restart_rpcd")
                    && Protocol.isDangerous("restart_uhttpd"));
            check("tanpa konfirmasi: restart/enable aplikasi",
                    !Protocol.isDangerous("svc_openclash_restart")
                    && !Protocol.isDangerous("svc_tomato_enable")
                    && !Protocol.isDangerous("svc_adguard_restart"));
            check("peringatan disable nikki soal tunnel internet",
                    Services.confirmMessage("svc_nikki_disable").contains("tunnel Nikki")
                    && Services.confirmMessage("svc_nikki_disable").contains("Internet"));
            check("pesan konfirmasi firewall/rpcd/uhttpd ada",
                    Services.confirmMessage("restart_firewall").contains("Firewall")
                    && Services.confirmMessage("restart_rpcd").contains("LuCI")
                    && Services.confirmMessage("restart_uhttpd").contains("LuCI")
                    && Services.confirmMessage("svc_openclash_restart") == null);
            for (String cmd : new String[]{"svc_openclash_restart", "svc_openclash_enable",
                    "svc_tomato_restart", "svc_tomato_disable", "svc_nikki_restart",
                    "svc_nikki_enable", "restart_firewall", "restart_rpcd",
                    "restart_uhttpd"}) {
                o = AgentClient.send(cfg, StubLogic.KEY, cmd, null, 3000, 5000);
                check("perintah layanan " + cmd + " ok", o.ok());
            }
            o = AgentClient.send(cfg, StubLogic.KEY, "svc_adguard_restart", null, 3000, 5000);
            eq("not_installed errorKind", "not_installed", o.errorKind);
            check("not_installed pesan jujur tidak terpasang",
                    o.friendly.contains("tidak terpasang"));
            eq("read timeout perintah layanan 30 dtk", 30000,
                    AgentClient.readTimeoutMs("svc_openclash_restart"));
            check("sukses layanan terformat",
                    Format.successText("svc_tomato_enable", null).contains("Enable Tomato Tunnel"));

            // 33. chip Web UI baru + viewport desktop/mobile
            eq("webui openclash path", "http://100.64.1.1/cgi-bin/luci/admin/services/openclash",
                    WebUiUrls.openclash("100.64.1.1", false, 80));
            eq("webui tomato path", "http://100.64.1.1/cgi-bin/luci/admin/services/tomato",
                    WebUiUrls.tomato("100.64.1.1", false, 80));
            eq("webui adguard path", "http://100.64.1.1/cgi-bin/luci/admin/services/adguardhome",
                    WebUiUrls.adguard("100.64.1.1", false, 80));
            eq("webui jarviswrt path", "http://100.64.1.1/cgi-bin/luci/admin/services/jarviswrt",
                    WebUiUrls.jarviswrt("100.64.1.1", false, 80));
            eq("viewport desktop 1280", "width=1280", WebUiUrls.viewportMeta(true));
            eq("viewport mobile device-width", "width=device-width, initial-scale=1",
                    WebUiUrls.viewportMeta(false));
            check("textZoom desktop lebih besar dari mobile",
                    WebUiUrls.textZoom(true) == 115 && WebUiUrls.textZoom(false) == 100);

            // 34. URL File Manager manual + deteksi
            eq("fm URL penuh", "http://100.64.1.1:8080/tinyfm/",
                    WebUiUrls.normalizeManualUrl("http://100.64.1.1:8080/tinyfm/", "100.64.1.1"));
            eq("fm tanpa skema", "http://100.64.1.1:8080/",
                    WebUiUrls.normalizeManualUrl("100.64.1.1:8080", "100.64.9.9"));
            eq("fm port saja pakai alamat STB", "http://100.64.1.1:8080/",
                    WebUiUrls.normalizeManualUrl("8080", "100.64.1.1"));
            eq("fm path saja pakai alamat STB", "http://100.64.1.1/tinyfm/",
                    WebUiUrls.normalizeManualUrl("/tinyfm/", "100.64.1.1"));
            check("fm kosong/skema lain/port ngawur ditolak",
                    WebUiUrls.normalizeManualUrl("", "100.64.1.1") == null
                    && WebUiUrls.normalizeManualUrl("ftp://100.64.1.1/", "100.64.1.1") == null
                    && WebUiUrls.normalizeManualUrl("100.64.1.1:99999", "100.64.1.1") == null
                    && WebUiUrls.normalizeManualUrl("ada spasi", "100.64.1.1") == null
                    && WebUiUrls.normalizeManualUrl("8080", "") == null);
            eq("tinyfm port 443 https", "https://100.64.1.1/",
                    WebUiUrls.tinyFmUrl("100.64.1.1", 443, null));
            check("tinyfm port tidak masuk akal null",
                    WebUiUrls.tinyFmUrl("100.64.1.1", -1, "/") == null
                    && WebUiUrls.tinyFmUrl("", 8080, "/") == null);

            // 35. PIN bawaan OFF, tanpa PIN default (permintaan pengguna)
            PinFlow pin = new PinFlow();
            check("pin bawaan OFF tanpa hash", !pin.enabled() && pin.hash() == null);
            check("pin bawaan tidak bisa dicek/ditebak",
                    !pin.check("") && !pin.check("0000") && !pin.check("1234"));
            check("nyalakan tanpa isi PIN ditolak, tetap OFF",
                    pin.enable("", "") != null && !pin.enabled() && pin.hash() == null);
            check("nyalakan tanpa konfirmasi ditolak, tetap OFF",
                    pin.enable("1234", "") != null && !pin.enabled());
            check("konfirmasi beda ditolak, tetap OFF",
                    pin.enable("1234", "4321") != null && !pin.enabled()
                    && pin.hash() == null);
            check("format PIN salah ditolak, tetap OFF",
                    pin.enable("12", "12") != null
                    && pin.enable("abcd", "abcd") != null && !pin.enabled());
            check("buat PIN + konfirmasi sama -> ON",
                    pin.enable("1234", "1234") == null && pin.enabled()
                    && pin.hash() != null && !pin.hash().contains("1234"));
            check("pin benar diterima, salah ditolak",
                    pin.check("1234") && !pin.check("9999"));
            check("matikan tanpa PIN saat ini ditolak, tetap ON",
                    pin.disable("") != null && pin.enabled());
            check("matikan PIN saat ini salah ditolak, tetap ON",
                    pin.disable("9999") != null && pin.enabled() && pin.check("1234"));
            check("ubah PIN tanpa PIN saat ini benar ditolak",
                    pin.change("9999", "5678", "5678") != null && pin.check("1234"));
            check("ubah PIN benar + konfirmasi -> PIN baru jalan",
                    pin.change("1234", "5678", "5678") == null
                    && pin.check("5678") && !pin.check("1234"));
            // install-over: hash lama dimuat lagi, PIN tetap utuh & ON
            PinFlow restored = new PinFlow(pin.hash());
            check("install-over PIN lama utuh tetap ON",
                    restored.enabled() && restored.check("5678")
                    && !restored.check("1234"));
            check("matikan dengan PIN saat ini benar -> OFF tanpa sisa PIN",
                    pin.disable("5678") == null && !pin.enabled()
                    && pin.hash() == null && !pin.check("5678"));
            check("sesudah mati, nyalakan lagi wajib buat PIN lagi",
                    pin.enable("", "") != null && !pin.enabled()
                    && pin.enable("4321", "4321") == null && pin.check("4321"));

            // 36. v2.2 auto-deteksi kartu layanan: hanya terpasang tampil
            o = AgentClient.send(cfg, StubLogic.KEY, "status", null, 3000, 5000);
            svc = Services.parse(o.resp.data);
            eq("kartu aplikasi tampil hanya yang terpasang",
                    "[openclash, tomato, nikki]",
                    Services.visibleApps(svc).toString());
            check("adguard tidak terpasang tidak tampil sama sekali",
                    !Services.visible(svc.get("adguard"))
                    && !Services.visibleApps(svc).contains("adguard"));
            eq("kartu sistem tampil yang terpasang",
                    "[firewall, rpcd, uhttpd]",
                    Services.visibleSystem(svc).toString());
            check("sebelum status pertama: tidak ada kartu tebakan",
                    Services.visibleApps(Services.parse(null)).isEmpty()
                    && Services.visibleSystem(Services.parse(null)).isEmpty()
                    && !Services.visible(null)
                    && !Services.reported(null)
                    && Services.reported(o.resp.data));
            Protocol.Result noSvc = Protocol.parseResponse(
                    "{\"ok\":true,\"data\":{\"services\":{"
                    + "\"tomato\":{\"installed\":false,\"running\":false,\"enabled\":false},"
                    + "\"firewall\":{\"installed\":false,\"running\":false,\"enabled\":false}}}}");
            check("tomato+firewall tidak terpasang: keduanya sembunyi",
                    Services.visibleApps(Services.parse(noSvc.data)).isEmpty()
                    && Services.visibleSystem(Services.parse(noSvc.data)).isEmpty());

            // 37. v2.2 WAN aktif saja
            java.util.Map<String, Object> wanUp = new java.util.HashMap<>();
            wanUp.put("up", true); wanUp.put("ipv4", "10.0.0.2");
            java.util.Map<String, Object> wanDownStale = new java.util.HashMap<>();
            wanDownStale.put("up", false); wanDownStale.put("ipv4", "10.0.0.3");
            wanDownStale.put("is_default", true);
            java.util.Map<String, Object> wanBackup = new java.util.HashMap<>();
            wanBackup.put("ipv4", "10.0.0.4"); wanBackup.put("is_default", true);
            java.util.Map<String, Object> wanDead = new java.util.HashMap<>();
            wanDead.put("name", "wan");
            check("WAN up aktif, up=false mati walau IP/default basi",
                    Format.wanActive(wanUp) && !Format.wanActive(wanDownStale));
            check("WAN cadangan ber-IP+default tanpa field up = aktif",
                    Format.wanActive(wanBackup));
            check("WAN tanpa bukti apa pun = tidak aktif",
                    !Format.wanActive(wanDead) && !Format.wanActive(null));
            Protocol.Result allDown = Protocol.parseResponse(
                    "{\"ok\":true,\"data\":{\"hostname\":\"STB\",\"wans\":["
                    + "{\"name\":\"wan\",\"up\":false},"
                    + "{\"name\":\"wwan\",\"up\":false,\"ipv4\":\"10.1.1.1\"}]}}");
            check("semua WAN mati: hanya keterangan tidak ada jalur aktif",
                    Format.statusCard(allDown.data)
                            .contains("WAN: tidak ada jalur aktif")
                    && !Format.statusCard(allDown.data).contains("WAN wan:")
                    && !Format.statusCard(allDown.data).contains("10.1.1.1"));

            // 38. v2.2 label tombol satu baris, tidak patah per huruf
            for (String action : new String[]{"restart", "enable", "disable"}) {
                String label = Services.actionLabel(action);
                check("label tombol " + action + " satu kata satu baris",
                        !label.contains(" ") && !label.contains("\n")
                        && label.length() <= 7);
            }
            eq("label Restart utuh", "Restart", Services.actionLabel("restart"));
            eq("label Disable utuh", "Disable", Services.actionLabel("disable"));
            check("label sibuk tombol sempit pendek satu baris",
                    Services.busyShortLabel("svc_openclash_restart").equals("Restart…")
                    && Services.busyShortLabel("svc_nikki_disable").equals("Disable…")
                    && Services.busyShortLabel("restart_uhttpd").equals("Restart…"));

            // 39. v2.2 path menu LuCI tanpa port + luci_paths agen
            eq("tinyfm path menu LuCI terbukti, tanpa port",
                    "http://100.116.93.18/cgi-bin/luci/admin/system/tinyfm",
                    WebUiUrls.tinyFmLuciUrl("100.116.93.18", false, 80, null));
            java.util.Map<String, String> agentPaths =
                    WebUiUrls.parseLuciPaths(o.resp.data);
            eq("luci_paths agen terbaca tinyfm", "admin/system/tinyfm",
                    agentPaths.get("tinyfm"));
            check("luci_paths tanpa adguard (tidak terpasang)",
                    !agentPaths.containsKey("adguard"));
            for (String key : WebUiUrls.SHORTCUT_KEYS) {
                String url = WebUiUrls.luciUrl("100.116.93.18", false, 80,
                        key, agentPaths);
                check("jalan pintas " + key + " path LuCI tanpa port: " + url,
                        url.startsWith("http://100.116.93.18/cgi-bin/luci/")
                        && !url.contains(":8080") && !url.contains(":80/"));
            }
            Protocol.Result customPaths = Protocol.parseResponse(
                    "{\"ok\":true,\"data\":{\"luci_paths\":{"
                    + "\"tinyfm\":\"/cgi-bin/luci/admin/system/filemanager\","
                    + "\"adguardhome\":\"admin/services/adguard\","
                    + "\"jahat\":\"https://jahat.example.com/x\","
                    + "\"nikki\":\"../etc/passwd\"}}}");
            java.util.Map<String, String> cp =
                    WebUiUrls.parseLuciPaths(customPaths.data);
            eq("path agen bentuk penuh dinormalkan",
                    "admin/system/filemanager", cp.get("tinyfm"));
            eq("alias adguardhome -> adguard", "admin/services/adguard",
                    cp.get("adguard"));
            check("path agen jahat/.. dibuang, fallback standar dipakai",
                    !cp.containsKey("nikki")
                    && WebUiUrls.luciUrl("100.64.1.1", false, 80, "nikki", cp)
                            .endsWith("/admin/services/nikki"));
            eq("URL dari path agen dipakai apa adanya (path-nya)",
                    "http://100.64.1.1/cgi-bin/luci/admin/system/filemanager",
                    WebUiUrls.tinyFmLuciUrl("100.64.1.1", false, 80, cp));
            // migrasi alamat File Manager lama berport
            eq("migrasi FM lama :8080/tinyfm/ -> menu LuCI",
                    "http://100.116.93.18/cgi-bin/luci/admin/system/tinyfm",
                    WebUiUrls.migrateFileManagerUrl(
                            "http://100.116.93.18:8080/tinyfm/",
                            "100.116.93.18", false, 80, null));
            check("URL FM manual lain tidak dimigrasi",
                    WebUiUrls.migrateFileManagerUrl(
                            "http://100.116.93.18:8080/",
                            "100.116.93.18", false, 80, null) == null
                    && WebUiUrls.migrateFileManagerUrl(
                            "http://100.64.9.9:8080/tinyfm/",
                            "100.116.93.18", false, 80, null) == null
                    && WebUiUrls.migrateFileManagerUrl(
                            "http://100.116.93.18/cgi-bin/luci/admin/system/tinyfm",
                            "100.116.93.18", false, 80, null) == null);
            // chip auto-deteksi konsisten dengan kartu
            check("chip LuCI selalu, layanan sebelum status sembunyi",
                    Services.chipVisible("luci", null)
                    && !Services.chipVisible("nikki", null)
                    && !Services.chipVisible("tinyfm", null));
            check("chip terpasang tampil, adguard sembunyi",
                    Services.chipVisible("nikki", o.resp.data)
                    && Services.chipVisible("openclash", o.resp.data)
                    && Services.chipVisible("dzaparental", o.resp.data)
                    && Services.chipVisible("jarviswrt", o.resp.data)
                    && Services.chipVisible("tinyfm", o.resp.data)
                    && !Services.chipVisible("adguard", o.resp.data));
            Protocol.Result chipNo = Protocol.parseResponse(
                    "{\"ok\":true,\"data\":{\"services\":{"
                    + "\"nikki\":{\"installed\":false}},"
                    + "\"luci_paths\":{\"nikki\":\"admin/services/nikki\"},"
                    + "\"tinyfm\":{\"installed\":false}}}");
            check("services tegas tidak terpasang menang atas luci_paths basi",
                    !Services.chipVisible("nikki", chipNo.data)
                    && !Services.chipVisible("tinyfm", chipNo.data));

            // 40. v2.2 login otomatis SEMUA halaman (LuCI + TinyFM)
            check("auto-login hanya host STB + ada password + sekali",
                    AutoLogin.canAttempt(true, true, 0)
                    && !AutoLogin.canAttempt(false, true, 0)
                    && !AutoLogin.canAttempt(true, false, 0)
                    && !AutoLogin.canAttempt(true, true, 1));
            String detect = AutoLogin.detectScript();
            check("deteksi login kenal form LuCI + TinyFM + form asing",
                    detect.contains("luci_password")
                    && detect.contains("fm_pwd") && detect.contains("fm_usr")
                    && detect.contains("foreign-form")
                    && !detect.contains("password-uji"));
            String fill = AutoLogin.fillScript("root", "password-uji");
            check("isi login LuCI+TinyFM+generic, kirim form",
                    fill.contains("luci_username") && fill.contains("fm_usr")
                    && fill.contains("submitted-") && fill.contains("btn.click()")
                    && fill.contains("\"root\"") && fill.contains("\"password-uji\""));
            String evil = AutoLogin.fillScript("root", "a\"b\\c\nd</script>");
            check("password aneh di-escape, tidak memecah skrip",
                    evil.contains("a\\\"b\\\\c\\nd\\u003c/script\\u003e")
                    && !evil.contains("</script>"));
            check("hasil deteksi/isi terbaca dari balasan JS berkutip",
                    AutoLogin.isLoginKind("\"luci\"")
                    && AutoLogin.isLoginKind("\"tinyfm\"")
                    && !AutoLogin.isLoginKind("\"none\"")
                    && !AutoLogin.isLoginKind("\"foreign-form\"")
                    && AutoLogin.isSubmitted("\"submitted-luci\"")
                    && AutoLogin.isSubmitted("\"submitted-tinyfm\"")
                    && !AutoLogin.isSubmitted("\"error\""));

            // 41. v2.2 terminal tidak reconnect karena keyboard/resize
            check("sudah terhubung: tidak sambung lagi, tinggal ketik",
                    !TerminalLogic.shouldConnect(false, true, false)
                    && TerminalLogic.shouldConnect(false, false, false)
                    && !TerminalLogic.shouldConnect(true, false, false)
                    && TerminalLogic.shouldConnect(false, true, true));
            check("reconnect otomatis hanya putus sungguhan sekali",
                    TerminalLogic.shouldAutoReconnect(false, true, true, 0)
                    && !TerminalLogic.shouldAutoReconnect(true, true, true, 0)
                    && !TerminalLogic.shouldAutoReconnect(false, false, true, 0)
                    && !TerminalLogic.shouldAutoReconnect(false, true, false, 0)
                    && !TerminalLogic.shouldAutoReconnect(false, true, true, 1));
            check("sesi sehat lama mengisi jatah reconnect lagi",
                    TerminalLogic.autoReconnectsAfter(60_000, 1) == 0
                    && TerminalLogic.autoReconnectsAfter(500, 1) == 1);
            TerminalLogic.PtyResize pty = new TerminalLogic.PtyResize();
            pty.markSent(65, 30);
            // Keyboard dibuka: ukuran berubah berkali-kali selama animasi.
            check("resize transien keyboard menunggu, belum dikirim",
                    pty.offer(65, 22, 1080, 900, 1000)
                    && pty.offer(65, 18, 1080, 760, 1100)
                    && pty.offer(65, 16, 1080, 700, 1200)
                    && pty.poll(1300) == null);
            int[] sentSize = pty.poll(1200 + TerminalLogic.RESIZE_DEBOUNCE_MS);
            check("hanya ukuran akhir stabil dikirim sekali",
                    sentSize != null && sentSize[0] == 65 && sentSize[1] == 16
                    && pty.poll(5000) == null);
            check("ukuran 0 transien tidak pernah dikirim",
                    !pty.offer(0, 0, 0, 0, 6000)
                    && !pty.offer(65, 0, 1080, 0, 6100)
                    && pty.poll(9000) == null);
            check("keyboard ditutup balik ke ukuran terkirim: nol kiriman",
                    pty.offer(65, 30, 1080, 1500, 10000)
                    && pty.offer(65, 16, 1080, 700, 10100) == false
                    && pty.poll(11000) == null);
            check("ukuran sama dengan terkirim tidak dikirim ulang",
                    !pty.offer(65, 16, 1080, 700, 12000)
                    && pty.poll(13000) == null);
            check("tekan lama memilih satu blok kata tanpa spasi",
                    java.util.Arrays.equals(
                            TerminalLogic.wordRange("halo dunia-baru lagi", 8),
                            new int[]{5, 14})
                    && java.util.Arrays.equals(
                            TerminalLogic.wordRange("root@Dza-Wrt:~# jarviswrt", 2),
                            new int[]{0, 14})
                    && java.util.Arrays.equals(
                            TerminalLogic.wordRange("satu dua", 4),
                            new int[]{4, 4})
                    && java.util.Arrays.equals(
                            TerminalLogic.wordRange("  abc", 4),
                            new int[]{2, 4}));
            check("clamp cols/rows masuk akal",
                    TerminalLogic.clampCols(0) == 10
                    && TerminalLogic.clampCols(9999) == 500
                    && TerminalLogic.clampRows(0) == 4
                    && TerminalLogic.clampRows(9999) == 200);

            // 42. v2.2 Simpan Key terpisah dari simpan global
            java.util.Map<String, String> store = new java.util.HashMap<>();
            store.put(KeySaveLogic.KEY_FIELD, "key-lama");
            store.put("address", "100.116.93.18");
            check("key kosong ditolak, key lama utuh",
                    KeySaveLogic.saveKeyOnly(store, "  ") != null
                    && "key-lama".equals(store.get(KeySaveLogic.KEY_FIELD)));
            check("Simpan Key hanya mengubah key",
                    KeySaveLogic.saveKeyOnly(store, " key-baru\n") == null
                    && "key-baru".equals(store.get(KeySaveLogic.KEY_FIELD))
                    && "100.116.93.18".equals(store.get("address")));
            java.util.Map<String, String> form = new java.util.HashMap<>();
            form.put("address", "100.64.1.1");
            form.put("ssh_user", "root");
            form.put(KeySaveLogic.KEY_FIELD, "key-di-kolom-belum-disimpan");
            KeySaveLogic.saveGlobal(store, form);
            check("simpan global tidak menimpa key yang belum disimpan khusus",
                    "key-baru".equals(store.get(KeySaveLogic.KEY_FIELD))
                    && "100.64.1.1".equals(store.get("address"))
                    && "root".equals(store.get("ssh_user")));
            check("dirty key terdeteksi untuk peringatan",
                    KeySaveLogic.isDirty("key-lain", "key-baru")
                    && !KeySaveLogic.isDirty(" key-baru ", "key-baru")
                    && KeySaveLogic.validate("") != null
                    && KeySaveLogic.validate("key-baru") == null);

            // 43. v2.3 kartu alamat File Manager auto-hide (keluhan
            // pengguna: sesudah setting harus hidden, jangan menutupi isi)
            SetupCardLogic fmCard = new SetupCardLogic();
            fmCard.onStart(true);
            check("alamat tersimpan: kartu langsung sembunyi saat tab dibuka",
                    !fmCard.cardVisible() && fmCard.noticeOutsideCard());
            fmCard.onLoadOk();
            check("terhubung: kartu tetap sembunyi, isi file tampil penuh",
                    !fmCard.cardVisible());
            fmCard.toggleGear();
            check("gear Pengaturan membuka kartu lagi", fmCard.cardVisible()
                    && !fmCard.noticeOutsideCard());
            fmCard.onLoadOk();
            check("dibuka sendiri lewat gear: tidak dilawan auto-hide",
                    fmCard.cardVisible());
            fmCard.toggleGear();
            check("gear lagi menutup kartu", !fmCard.cardVisible());
            fmCard.onLoadFailed();
            check("muat gagal: kartu tampil lagi agar bisa diperbaiki",
                    fmCard.cardVisible());
            fmCard.onSaved();
            check("simpan alamat baru: kartu sembunyi lagi",
                    !fmCard.cardVisible() && fmCard.hasSavedUrl());
            SetupCardLogic fresh = new SetupCardLogic();
            fresh.onStart(false);
            check("belum ada alamat: kartu tampil untuk diisi/dideteksi",
                    fresh.cardVisible() && !fresh.hasSavedUrl());
            fresh.onSetupProblem();
            check("deteksi gagal/tidak terpasang: kartu tetap tampil",
                    fresh.cardVisible());
            fresh.onSaved();
            fresh.onSetupProblem();
            check("masalah sesudah tersimpan: kartu kembali tampil",
                    fresh.cardVisible());
            check("keterangan status sesaat kedaluwarsa 5 detik",
                    !SetupCardLogic.noticeExpired(1000, 1000 + 4999)
                    && SetupCardLogic.noticeExpired(1000, 1000 + 5000));


            // 44. v2.4 mode akses + file native (kontrak agen 2.4)
            // Parsing access_mode: agen lama tanpa field = webui.
            Protocol.Result oldAgent = Protocol.parseResponse(
                    "{\"ok\":true,\"cmd\":\"status\",\"data\":{\"hostname\":\"STB\",\"agent\":\"2.3\"}}");
            check("agen lama tanpa access_mode = webui",
                    AccessMode.WEBUI.equals(AccessMode.fromData(oldAgent.data))
                    && !AccessMode.reported(oldAgent.data)
                    && AccessMode.webUiAllowed(AccessMode.fromData(oldAgent.data))
                    && !AccessMode.nativeFilesAllowed(AccessMode.fromData(oldAgent.data)));
            Protocol.Result termAgent = Protocol.parseResponse(
                    "{\"ok\":true,\"cmd\":\"status\",\"data\":{\"access_mode\":\"termfile\",\"agent\":\"2.4\"}}");
            check("access_mode termfile terbaca",
                    AccessMode.TERMFILE.equals(AccessMode.fromData(termAgent.data))
                    && AccessMode.reported(termAgent.data)
                    && AccessMode.nativeFilesAllowed("termfile")
                    && !AccessMode.webUiAllowed("termfile"));
            check("access_mode asing/kosong jatuh ke webui",
                    AccessMode.WEBUI.equals(AccessMode.normalize("asing"))
                    && AccessMode.WEBUI.equals(AccessMode.normalize(null))
                    && AccessMode.WEBUI.equals(AccessMode.normalize("")));
            check("sinkron status agen menang atas cache lokal",
                    AccessMode.TERMFILE.equals(AccessMode.syncFromStatus(
                            "webui", termAgent.data))
                    && AccessMode.WEBUI.equals(AccessMode.syncFromStatus(
                            "termfile", oldAgent.data))
                    && AccessMode.TERMFILE.equals(AccessMode.syncFromStatus(
                            "termfile", null)));
            eq("cmd mode termfile", "mode_termfile",
                    AccessMode.cmdFor("termfile"));
            eq("cmd mode webui", "mode_webui", AccessMode.cmdFor("webui"));
            check("label mode jelas",
                    AccessMode.label("termfile").contains("Terminal + File")
                    && AccessMode.label("webui").contains("Web UI LuCI")
                    && AccessMode.description("termfile").contains("Terminal")
                    && Protocol.label("mode_termfile").contains("Terminal"));
            check("kartu status menyebut mode akses",
                    Format.statusCard(termAgent.data)
                            .contains("Mode akses: Hanya Terminal + File")
                    && Format.statusCard(oldAgent.data)
                            .contains("Mode akses: Web UI LuCI (agen lama)"));

            // JSON perintah file: path/offset/data/confirm terbaca balik,
            // request lama bentuknya tidak berubah.
            java.util.Map<String, Object> fileReq = MiniJson.parseObject(
                    Protocol.buildRequestJson(StubLogic.KEY, "file_download",
                            null, "/root/besar.bin", 49152L, null));
            check("request file_download ada path+offset tanpa data/confirm",
                    "/root/besar.bin".equals(fileReq.get("path"))
                    && Long.valueOf(49152L).equals(fileReq.get("offset"))
                    && !fileReq.containsKey("data")
                    && !fileReq.containsKey("confirm"));
            java.util.Map<String, Object> upReq = MiniJson.parseObject(
                    Protocol.buildRequestJson(StubLogic.KEY, "file_upload",
                            "truncate", "/root/a b.txt", null, "aGVsbG8="));
            check("request file_upload ada path+data+confirm truncate",
                    "/root/a b.txt".equals(upReq.get("path"))
                    && "aGVsbG8=".equals(upReq.get("data"))
                    && "truncate".equals(upReq.get("confirm"))
                    && !upReq.containsKey("offset"));
            eq("request lama persis sama",
                    "{\"key\":\"" + StubLogic.KEY + "\",\"cmd\":\"status\"}",
                    Protocol.buildRequestJson(StubLogic.KEY, "status", null));

            // Timeout wajar per chunk / ganti mode.
            eq("read timeout mode_termfile 30 dtk", 30000,
                    AgentClient.readTimeoutMs("mode_termfile"));
            eq("read timeout file_download chunk 30 dtk", 30000,
                    AgentClient.readTimeoutMs("file_download"));
            eq("read timeout file_upload chunk 30 dtk", 30000,
                    AgentClient.readTimeoutMs("file_upload"));
            eq("read timeout file_list 15 dtk", 15000,
                    AgentClient.readTimeoutMs("file_list"));

            // Mode webui (awal): file native ditolak mode_webui.
            o = AgentClient.send(cfg, StubLogic.KEY, "status", null, 3000, 5000);
            check("status agen 2.4 access_mode webui awal",
                    o.ok() && "webui".equals(Protocol.str(o.resp.data, "access_mode"))
                    && "2.4".equals(Protocol.str(o.resp.data, "agent")));
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_FILE_LIST,
                    null, "/root", null, null, 3000, 5000);
            eq("file_list di mode webui error mode_webui", "mode_webui", o.errorKind);
            check("pesan mode_webui singkat TinyFM",
                    o.friendly.contains("TinyFM"));

            // Pindah ke termfile: status sinkron, webui_on ditolak.
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_MODE_TERMFILE,
                    null, 3000, 5000);
            check("mode_termfile ok + access_mode balasan",
                    o.ok() && "termfile".equals(
                            Protocol.str(o.resp.data, "access_mode")));
            o = AgentClient.send(cfg, StubLogic.KEY, "status", null, 3000, 5000);
            check("status sesudah termfile: access_mode termfile, webui mati",
                    "termfile".equals(Protocol.str(o.resp.data, "access_mode"))
                    && Boolean.FALSE.equals(Protocol.bool(o.resp.data, "webui_enabled")));
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_WEBUI_ON,
                    null, 3000, 5000);
            eq("webui_on saat termfile error mode_termfile",
                    "mode_termfile", o.errorKind);
            check("pesan mode_termfile singkat",
                    o.friendly.contains("Terminal + File")
                    && o.friendly.contains("LuCI mati"));

            // file_list /root: parse, folder dulu, parent, truncated.
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_FILE_LIST,
                    null, "/root", null, null, 3000, 5000);
            check("file_list /root ok", o.ok());
            NativeFiles.Listing listing =
                    NativeFiles.parseListing(o.resp.data, "/root");
            eq("listing path", "/root", listing.path);
            eq("listing parent", "/", listing.parent);
            check("listing tidak truncated", !listing.truncated);
            check("listing folder dulu lalu berkas urut nama",
                    listing.entries.size() == 4
                    && listing.entries.get(0).isDir()
                    && "dokumen".equals(listing.entries.get(0).name)
                    && "besar.bin".equals(listing.entries.get(1).name)
                    && listing.entries.get(1).size == 48 * 1024 * 2 + 1234
                    && listing.entries.get(1).mtime == 1766000000L);
            check("subjudul entri ukuran+folder",
                    listing.entries.get(0).subText().startsWith("Folder")
                    && listing.entries.get(1).subText().contains("97.2 KB"));
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_FILE_LIST,
                    null, "/root/dokumen", null, null, 3000, 5000);
            NativeFiles.Listing sub =
                    NativeFiles.parseListing(o.resp.data, "/root/dokumen");
            check("listing subfolder + parent /root",
                    sub.entries.size() == 1
                    && "catatan.txt".equals(sub.entries.get(0).name)
                    && "/root".equals(sub.parent));
            check("path join/parent/normalize",
                    "/root/dokumen".equals(NativeFiles.joinPath("/root", "dokumen"))
                    && "/halo.txt".equals(NativeFiles.joinPath("/", "halo.txt"))
                    && "/root".equals(NativeFiles.parentPath("/root/dokumen"))
                    && "/".equals(NativeFiles.parentPath("/root"))
                    && NativeFiles.parentPath("/") == null
                    && "/root".equals(NativeFiles.normalizePath("/root//"))
                    && "besar.bin".equals(NativeFiles.fileName("/root/besar.bin")));

            // Unduh besar.bin per chunk 48KB sampai eof, isi utuh.
            java.io.ByteArrayOutputStream downloaded =
                    new java.io.ByteArrayOutputStream();
            long offset = 0;
            int chunks = 0;
            long totalSize = -1;
            while (true) {
                o = AgentClient.send(cfg, StubLogic.KEY,
                        Protocol.CMD_FILE_DOWNLOAD, null,
                        "/root/besar.bin", offset, null, 3000, 5000);
                check("chunk unduh " + chunks + " ok", o.ok());
                NativeFiles.Chunk chunk =
                        NativeFiles.parseChunk(o.resp.data, offset);
                totalSize = chunk.size;
                check("chunk unduh maks 48KB", chunk.data.length <= 48 * 1024);
                downloaded.write(chunk.data, 0, chunk.data.length);
                offset = chunk.nextOffset;
                chunks++;
                if (chunk.eof) break;
                if (chunks > 10) break;
            }
            byte[] bigWant = stub.files.get("/root/besar.bin");
            check("unduh chunking: 3 chunk, ukuran + isi persis",
                    chunks == 3 && totalSize == bigWant.length
                    && offset == bigWant.length
                    && Arrays.equals(bigWant, downloaded.toByteArray()));
            // Berkas kosong: satu chunk eof tanpa data.
            o = AgentClient.send(cfg, StubLogic.KEY,
                    Protocol.CMD_FILE_DOWNLOAD, null,
                    "/root/kosong.bin", 0L, null, 3000, 5000);
            NativeFiles.Chunk emptyChunk =
                    NativeFiles.parseChunk(o.resp.data, 0);
            check("unduh berkas kosong eof ukuran 0",
                    o.ok() && emptyChunk.eof && emptyChunk.size == 0
                    && emptyChunk.data.length == 0
                    && emptyChunk.nextOffset == 0);
            // Chunk rusak ditolak jujur, tidak loop selamanya.
            boolean chunkRejected = false;
            try {
                java.util.Map<String, Object> bad = new java.util.HashMap<>();
                bad.put("size", 100L); bad.put("next_offset", 0L);
                bad.put("eof", false); bad.put("data_b64", "");
                NativeFiles.parseChunk(bad, 0);
            } catch (IllegalArgumentException expected) {
                chunkRejected = true;
            }
            check("chunk kosong belum eof ditolak", chunkRejected);

            // Unggah >48KB: truncate lalu append, unduh balik persis.
            byte[] uploadData = new byte[48 * 1024 + 5000];
            for (int i = 0; i < uploadData.length; i++)
                uploadData[i] = (byte) (255 - (i % 251));
            check("rencana chunk unggah",
                    NativeFiles.uploadChunkCount(uploadData.length) == 2
                    && NativeFiles.uploadChunkCount(0) == 1
                    && "truncate".equals(NativeFiles.uploadConfirm(0))
                    && "append".equals(NativeFiles.uploadConfirm(1))
                    && NativeFiles.uploadLength(uploadData.length, 1) == 5000
                    && NativeFiles.uploadOffset(1) == 48 * 1024);
            for (int i = 0; i < NativeFiles.uploadChunkCount(uploadData.length); i++) {
                int length = NativeFiles.uploadLength(uploadData.length, i);
                byte[] part = Arrays.copyOfRange(uploadData,
                        (int) NativeFiles.uploadOffset(i),
                        (int) NativeFiles.uploadOffset(i) + length);
                o = AgentClient.send(cfg, StubLogic.KEY,
                        Protocol.CMD_FILE_UPLOAD,
                        NativeFiles.uploadConfirm(i),
                        "/root/unggahan.bin", null,
                        NativeFiles.encodeChunk(part, part.length),
                        3000, 5000);
                check("chunk unggah " + i + " ok", o.ok());
            }
            check("isi unggahan di STB persis",
                    Arrays.equals(uploadData, stub.files.get("/root/unggahan.bin")));
            // Unggah berkas kosong: satu truncate kosong.
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_FILE_UPLOAD,
                    NativeFiles.uploadConfirm(0), "/root/unggah-kosong.bin",
                    null, NativeFiles.encodeChunk(new byte[0], 0), 3000, 5000);
            check("unggah berkas kosong tercipta ukuran 0",
                    o.ok() && stub.files.get("/root/unggah-kosong.bin") != null
                    && stub.files.get("/root/unggah-kosong.bin").length == 0);
            // Timpa berkas lama: truncate mengecilkan isi.
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_FILE_UPLOAD,
                    "truncate", "/root/unggahan.bin", null,
                    NativeFiles.encodeChunk("kecil".getBytes(
                            java.nio.charset.StandardCharsets.UTF_8), 5),
                    3000, 5000);
            check("truncate menimpa isi lama",
                    o.ok() && stub.files.get("/root/unggahan.bin").length == 5);

            // Folder baru + unggah ke dalamnya + hapus.
            check("validasi nama folder/berkas",
                    NativeFiles.validateName("folder baru") == null
                    && NativeFiles.validateName("") != null
                    && NativeFiles.validateName("a/b") != null
                    && NativeFiles.validateName("..") != null
                    && "laporan.pdf".equals(
                            NativeFiles.safeUploadName("folder/laporan.pdf"))
                    && NativeFiles.safeUploadName("") == null);
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_FILE_MKDIR,
                    null, "/root/folder-baru", null, null, 3000, 5000);
            check("file_mkdir ok", o.ok() && stub.dirs.contains("/root/folder-baru"));
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_FILE_UPLOAD,
                    "truncate", "/root/folder-baru/isi.txt", null,
                    NativeFiles.encodeChunk("isi".getBytes(
                            java.nio.charset.StandardCharsets.UTF_8), 3),
                    3000, 5000);
            check("unggah ke folder baru ok", o.ok());
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_FILE_DELETE,
                    "yes", "/root/folder-baru", null, null, 3000, 5000);
            check("hapus folder tanpa yes-recursive ditolak agen",
                    !o.ok() && stub.dirs.contains("/root/folder-baru"));
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_FILE_DELETE,
                    "yes-recursive", "/root/folder-baru", null, null, 3000, 5000);
            check("hapus folder yes-recursive beserta isinya",
                    o.ok() && !stub.dirs.contains("/root/folder-baru")
                    && !stub.files.containsKey("/root/folder-baru/isi.txt"));
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_FILE_DELETE,
                    "yes", "/root/unggahan.bin", null, null, 3000, 5000);
            check("hapus berkas yes ok",
                    o.ok() && !stub.files.containsKey("/root/unggahan.bin"));
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_FILE_LIST,
                    null, "/tidak-ada", null, null, 3000, 5000);
            check("file_list folder tidak ada gagal jujur", !o.ok());

            // Format ukuran/persen progres.
            check("format ukuran native",
                    "0 B".equals(NativeFiles.formatSize(0))
                    && "48.0 KB".equals(NativeFiles.formatSize(48 * 1024))
                    && NativeFiles.percent(50, 200) == 25
                    && NativeFiles.percent(0, 0) == 0
                    && NativeFiles.percent(10, -1) == -1);

            // Pindah kembali ke webui: file native ditolak lagi,
            // webui_on jalan lagi (perilaku lama utuh).
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_MODE_WEBUI,
                    null, 3000, 5000);
            check("mode_webui ok + access_mode balasan",
                    o.ok() && "webui".equals(
                            Protocol.str(o.resp.data, "access_mode")));
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_FILE_LIST,
                    null, "/root", null, null, 3000, 5000);
            eq("file_list sesudah balik webui ditolak mode_webui",
                    "mode_webui", o.errorKind);
            o = AgentClient.send(cfg, StubLogic.KEY, Protocol.CMD_WEBUI_ON,
                    null, 3000, 5000);
            check("webui_on jalan lagi di mode webui", o.ok());
            check("pesan sukses ganti mode terformat",
                    Format.successText("mode_termfile", null)
                            .contains("Terminal + File")
                    && Format.successText("mode_webui", null)
                            .contains("Web UI LuCI"));

            // 17. v2.5 koneksi Lokal/Jauh: validasi per mode.
            eq("lokal 192.168 valid", "192.168.1.1",
                    AddressCheck.checkLocal("192.168.1.1").host);
            eq("lokal 10.x valid", "10.0.0.1",
                    AddressCheck.checkLocal("http://10.0.0.1:22/").host);
            eq("lokal 172.16 valid", "172.16.0.1",
                    AddressCheck.checkLocal("172.16.0.1").host);
            eq("lokal nama .lan valid", "reyrey-wrt.lan",
                    AddressCheck.checkLocal("Reyrey-Wrt.LAN").host);
            check("lokal menolak 100.x tailscale",
                    !AddressCheck.checkLocal("100.101.102.103").valid()
                    && AddressCheck.checkLocal("100.101.102.103").error
                            .contains("Jauh"));
            check("lokal menolak IP publik + domain internet",
                    !AddressCheck.checkLocal("8.8.8.8").valid()
                    && !AddressCheck.checkLocal("contoh.com").valid()
                    && !AddressCheck.checkLocal("192.168.1.999").valid());
            check("jauh menolak LAN dengan petunjuk Lokal",
                    !AddressCheck.checkRemote("192.168.1.1").valid()
                    && AddressCheck.checkRemote("192.168.1.1").error
                            .contains("Lokal"));
            eq("checkForMode lokal", "192.168.1.1",
                    AddressCheck.checkForMode(ConnectionMode.LOCAL,
                            "192.168.1.1").host);
            eq("checkForMode jauh", "100.64.1.1",
                    AddressCheck.checkForMode(ConnectionMode.REMOTE,
                            "100.64.1.1").host);
            check("checkAny menerima lokal + jauh, menolak publik",
                    AddressCheck.checkAny("192.168.1.1").valid()
                    && AddressCheck.checkAny("100.64.1.1").valid()
                    && !AddressCheck.checkAny("8.8.8.8").valid());

            // Migrasi alamat lama -> dua alamat terpisah.
            ConnectionMode.Migrated mig = ConnectionMode.migrate(
                    "100.101.102.103", "", "", "", "", false);
            check("migrasi 100.x jadi Jauh, Lokal bawaan, mode Jauh",
                    "100.101.102.103".equals(mig.remote)
                    && "192.168.1.1".equals(mig.local)
                    && ConnectionMode.REMOTE.equals(mig.mode)
                    && "100.101.102.103".equals(mig.active()));
            mig = ConnectionMode.migrate(
                    "192.168.1.1", "", "", "", "", false);
            check("migrasi 192.168.x jadi Lokal, mode Lokal",
                    "192.168.1.1".equals(mig.local)
                    && mig.remote.isEmpty()
                    && ConnectionMode.LOCAL.equals(mig.mode)
                    && "192.168.1.1".equals(mig.active()));
            mig = ConnectionMode.migrate(
                    "reyrey-wrt.tail1234.ts.net", "192.168.1.5",
                    "", "", "", false);
            check("migrasi MagicDNS Jauh + ssh_host lama jadi Lokal",
                    "reyrey-wrt.tail1234.ts.net".equals(mig.remote)
                    && "192.168.1.5".equals(mig.local)
                    && ConnectionMode.REMOTE.equals(mig.mode));
            mig = ConnectionMode.migrate("", "", "", "", "", false);
            check("instal baru: Lokal bawaan + mode Lokal",
                    "192.168.1.1".equals(mig.local) && mig.remote.isEmpty()
                    && ConnectionMode.LOCAL.equals(mig.mode));
            mig = ConnectionMode.migrate("100.64.1.1", "",
                    "192.168.0.1", "100.64.9.9", "local", true);
            check("sudah migrasi: tersimpan dihormati",
                    "192.168.0.1".equals(mig.local)
                    && "100.64.9.9".equals(mig.remote)
                    && ConnectionMode.LOCAL.equals(mig.mode)
                    && "192.168.0.1".equals(mig.active()));
            eq("badge lokal jujur", "🏠 Lokal • 192.168.1.1",
                    ConnectionMode.badge(ConnectionMode.LOCAL, "192.168.1.1"));
            eq("badge jauh jujur", "🌍 Jauh • 100.64.1.1",
                    ConnectionMode.badge(ConnectionMode.REMOTE, "100.64.1.1"));

            // Deteksi otomatis: utamakan Lokal, jujur bila gagal.
            eq("deteksi dua-duanya bisa -> Lokal", ConnectionMode.LOCAL,
                    ConnectionMode.chooseDetected(true, true,
                            "192.168.1.1", "100.64.1.1"));
            eq("deteksi hanya jauh -> Jauh", ConnectionMode.REMOTE,
                    ConnectionMode.chooseDetected(false, true,
                            "192.168.1.1", "100.64.1.1"));
            eq("deteksi hanya lokal -> Lokal", ConnectionMode.LOCAL,
                    ConnectionMode.chooseDetected(true, false,
                            "192.168.1.1", "100.64.1.1"));
            check("deteksi tidak ada -> null (mode tetap)",
                    ConnectionMode.chooseDetected(false, false,
                            "192.168.1.1", "100.64.1.1") == null
                    && ConnectionMode.detectMessage(false, false,
                            "192.168.1.1", "100.64.1.1", null)
                            .contains("tidak terjangkau"));
            check("deteksi alamat kosong tidak dipilih",
                    ConnectionMode.chooseDetected(true, true,
                            "", "100.64.1.1").equals(ConnectionMode.REMOTE));
            check("pesan deteksi Lokal singkat",
                    ConnectionMode.detectMessage(true, false,
                            "192.168.1.1", "100.64.1.1",
                            ConnectionMode.LOCAL).contains("Lokal"));

            // URL File Manager tersimpan mengikuti alamat aktif.
            eq("tinyfm URL host jauh -> lokal aktif",
                    "http://192.168.1.1/cgi-bin/luci/admin/system/tinyfm",
                    WebUiUrls.rewriteHostToActive(
                            "http://100.64.1.1/cgi-bin/luci/admin/system/tinyfm",
                            "192.168.1.1", "100.64.1.1", "192.168.1.1"));
            eq("tinyfm URL host lokal -> jauh aktif + port utuh",
                    "http://100.64.1.1:8080/tinyfm/",
                    WebUiUrls.rewriteHostToActive(
                            "http://192.168.1.1:8080/tinyfm/",
                            "192.168.1.1", "100.64.1.1", "100.64.1.1"));
            check("tinyfm URL manual host lain tidak disentuh",
                    WebUiUrls.rewriteHostToActive(
                            "http://192.168.1.50/tinyfm/",
                            "192.168.1.1", "100.64.1.1", "100.64.1.1") == null
                    && WebUiUrls.rewriteHostToActive(
                            "http://192.168.1.1/tinyfm/",
                            "192.168.1.1", "100.64.1.1", "192.168.1.1") == null);
            // Web UI LuCI mengikuti alamat aktif.
            eq("luci lokal", "http://192.168.1.1/cgi-bin/luci/",
                    WebUiUrls.luci("192.168.1.1", false, 80));
            check("pesan error lokal menyebut Lokal, bukan Tailscale",
                    AgentClient.routeHint("192.168.1.1").contains("WiFi")
                    && AgentClient.routeName("192.168.1.1").contains("Lokal")
                    && AgentClient.routeHint("100.64.1.1")
                            .contains("Tailscale"));

            // Deteksi TinyFM: pindai lokasi sebenarnya, bukan tebakan.
            java.util.List<String> cands =
                    WebUiUrls.tinyFmCandidatePaths("admin/Nas/tinyfm");
            check("tinyfm kandidat agen Nas pertama",
                    "admin/Nas/tinyfm".equals(cands.get(0))
                    && cands.contains("admin/system/tinyfm")
                    && cands.size() == new java.util.HashSet<>(cands).size());
            check("tinyfm kandidat tanpa agen mulai system lalu Nas",
                    "admin/system/tinyfm".equals(
                            WebUiUrls.tinyFmCandidatePaths(null).get(0))
                    && "admin/Nas/tinyfm".equals(
                            WebUiUrls.tinyFmCandidatePaths(null).get(1)));
            check("tinyfm status probe",
                    WebUiUrls.tinyFmPathExistsStatus(302)
                    && WebUiUrls.tinyFmPathExistsStatus(200)
                    && !WebUiUrls.tinyFmPathExistsStatus(404)
                    && !WebUiUrls.tinyFmPathExistsStatus(500));
            java.util.Map<String, Object> nasData = MiniJson.parseObject(
                    "{\"tinyfm\":{\"installed\":false,\"port\":80,"
                    + "\"path\":\"/tinyfilemanager/\","
                    + "\"luci_path\":\"admin/Nas/tinyfm\","
                    + "\"luci_detected\":true}}");
            Services.TinyFm nas = Services.parseTinyFm(nasData);
            check("tinyfm Nas terdeteksi = terpasang",
                    nas.luciDetected && nas.installed
                    && "admin/Nas/tinyfm".equals(nas.luciPath)
                    && Services.chipVisible("tinyfm", nasData));


            // Perintah suara lengkap v3.2: layanan, cek, buka, mode,
            // Remote, daya. Semua dari suara wajib konfirmasi.
            eq("suara enable nikki", "svc_nikki_enable",
                    CommandParse.parse("enable Nikki"));
            eq("suara disable nikki", "svc_nikki_disable",
                    CommandParse.parse("disable Nikki"));
            eq("suara restart openclash", "svc_openclash_restart",
                    CommandParse.parse("restart OpenClash"));
            eq("suara enable oc", "svc_openclash_enable",
                    CommandParse.parse("enable OC"));
            eq("suara disable oc", "svc_openclash_disable",
                    CommandParse.parse("disable OC"));
            eq("suara restart tomato tunnel", "svc_tomato_restart",
                    CommandParse.parse("restart Tomato Tunnel"));
            eq("suara enable tomato", "svc_tomato_enable",
                    CommandParse.parse("enable Tomato"));
            eq("suara disable tomato", "svc_tomato_disable",
                    CommandParse.parse("disable Tomato"));
            eq("suara restart adguard", "svc_adguard_restart",
                    CommandParse.parse("restart AdGuard Home"));
            eq("suara enable adguard", "svc_adguard_enable",
                    CommandParse.parse("enable AdGuard"));
            eq("suara disable adguard", "svc_adguard_disable",
                    CommandParse.parse("disable AdGuard Home"));
            eq("suara cek suhu", VoiceCommands.CHECK_TEMP,
                    CommandParse.parse("cek suhu STB"));
            eq("suara cek ram", VoiceCommands.CHECK_RAM,
                    CommandParse.parse("cek RAM"));
            eq("suara cek storage", VoiceCommands.CHECK_STORAGE,
                    CommandParse.parse("cek storage"));
            eq("suara cek wifi", VoiceCommands.CHECK_WIFI,
                    CommandParse.parse("cek WiFi"));
            eq("suara cek dzaparental", VoiceCommands.CHECK_PARENTAL,
                    CommandParse.parse("cek dzaparental"));
            eq("suara cek modem", VoiceCommands.CHECK_MODEM,
                    CommandParse.parse("cek modem"));
            eq("suara cek internet", VoiceCommands.CHECK_INTERNET,
                    CommandParse.parse("cek internet"));
            eq("suara cek ip wan", VoiceCommands.CHECK_WAN_IP,
                    CommandParse.parse("cek IP WAN"));
            eq("suara cek ip tailscale", VoiceCommands.CHECK_TAILSCALE_IP,
                    CommandParse.parse("cek IP Tailscale"));
            eq("suara cek ip publik tunnel", VoiceCommands.CHECK_PUBLIC_IP,
                    CommandParse.parse("cek IP publik tunnel"));
            eq("suara restart firewall", "restart_firewall",
                    CommandParse.parse("restart firewall"));
            eq("suara restart rpcd", "restart_rpcd",
                    CommandParse.parse("restart rpcd"));
            eq("suara restart uhttpd", "restart_uhttpd",
                    CommandParse.parse("restart uhttpd"));
            eq("suara buka web ui", VoiceCommands.OPEN_WEBUI,
                    CommandParse.parse("buka Web UI"));
            eq("suara buka terminal", VoiceCommands.OPEN_TERMINAL,
                    CommandParse.parse("buka terminal"));
            eq("suara buka file manager", VoiceCommands.OPEN_FILE_MANAGER,
                    CommandParse.parse("buka file manager"));
            eq("suara mode web ui", Protocol.CMD_MODE_WEBUI,
                    CommandParse.parse("mode Web UI"));
            eq("suara mode terminal file", Protocol.CMD_MODE_TERMFILE,
                    CommandParse.parse("mode Terminal+File"));
            eq("suara nyalakan remote", VoiceCommands.REMOTE_ON,
                    CommandParse.parse("nyalakan Remote"));
            eq("suara matikan remote", VoiceCommands.REMOTE_OFF,
                    CommandParse.parse("matikan Remote"));
            String[] voiceCmds = {
                    "status", "devices", "restart_nikki", "svc_nikki_enable",
                    "svc_openclash_disable", "svc_tomato_restart",
                    "svc_adguard_enable", "restart_firewall", "restart_rpcd",
                    "restart_uhttpd", "wifi_on", "wifi_off", "reboot",
                    "poweroff", Protocol.CMD_MODE_WEBUI,
                    Protocol.CMD_MODE_TERMFILE, VoiceCommands.CHECK_TEMP,
                    VoiceCommands.CHECK_RAM, VoiceCommands.CHECK_STORAGE,
                    VoiceCommands.CHECK_WIFI, VoiceCommands.CHECK_PARENTAL,
                    VoiceCommands.CHECK_MODEM, VoiceCommands.CHECK_INTERNET,
                    VoiceCommands.CHECK_WAN_IP,
                    VoiceCommands.CHECK_TAILSCALE_IP,
                    VoiceCommands.CHECK_PUBLIC_IP, VoiceCommands.OPEN_WEBUI,
                    VoiceCommands.OPEN_TERMINAL,
                    VoiceCommands.OPEN_FILE_MANAGER, VoiceCommands.REMOTE_ON,
                    VoiceCommands.REMOTE_OFF};
            boolean allVoiceConfirm = true;
            boolean allVoiceLabelConfirm = true;
            for (String cmd : voiceCmds) {
                allVoiceConfirm &= VoiceCommands.requiresConfirmation(cmd, true);
                allVoiceLabelConfirm &= Protocol.label(cmd) != null
                        && !Protocol.label(cmd).isEmpty()
                        && VoiceCommands.confirmMessage(cmd) != null
                        && !VoiceCommands.confirmMessage(cmd).isEmpty();
            }
            check("semua perintah suara wajib konfirmasi", allVoiceConfirm);
            check("semua perintah suara ada label + pesan konfirmasi",
                    allVoiceLabelConfirm);
            check("tombol status manual tetap tanpa konfirmasi",
                    !VoiceCommands.requiresConfirmation("status", false));
            // Alias fuzzy bunyi mirip Indonesia/Inggris v3.4.
            eq("suara IP One berapa aja", VoiceCommands.CHECK_WAN_IP,
                    CommandParse.parse("IP One berapa aja"));
            eq("suara cek IP wen", VoiceCommands.CHECK_WAN_IP,
                    CommandParse.parse("cek IP wen"));
            eq("suara cek IP tunnel", VoiceCommands.CHECK_PUBLIC_IP,
                    CommandParse.parse("cek IP tunnel"));
            eq("suara IP tunnel berapa", VoiceCommands.CHECK_PUBLIC_IP,
                    CommandParse.parse("IP tunnel berapa"));
            eq("suara tunnel berapa", VoiceCommands.CHECK_PUBLIC_IP,
                    CommandParse.parse("tunnel berapa"));
            eq("suara cek IP tunel", VoiceCommands.CHECK_PUBLIC_IP,
                    CommandParse.parse("cek IP tunel"));
            eq("suara cek ai pi tanel", VoiceCommands.CHECK_PUBLIC_IP,
                    CommandParse.parse("cek ai pi tanel"));
            eq("suara restart tomato tunnel tetap layanan",
                    "svc_tomato_restart",
                    CommandParse.parse("restart tomato tunnel"));
            eq("suara cek IP tel skal", VoiceCommands.CHECK_TAILSCALE_IP,
                    CommandParse.parse("cek IP tel skal"));
            eq("suara cek IP tell skill", VoiceCommands.CHECK_TAILSCALE_IP,
                    CommandParse.parse("cek IP tell skill"));
            eq("suara cek IP tel skill", VoiceCommands.CHECK_TAILSCALE_IP,
                    CommandParse.parse("cek IP tel skill"));
            eq("suara cek IP tail skill", VoiceCommands.CHECK_TAILSCALE_IP,
                    CommandParse.parse("cek IP tail skill"));
            eq("suara cek IP telscale", VoiceCommands.CHECK_TAILSCALE_IP,
                    CommandParse.parse("cek IP telscale"));
            eq("suara cek IP tellscale", VoiceCommands.CHECK_TAILSCALE_IP,
                    CommandParse.parse("cek IP tellscale"));
            eq("suara rista niki", "restart_nikki",
                    CommandParse.parse("rista niki"));
            eq("suara enebel oc", "svc_openclash_enable",
                    CommandParse.parse("enebel oc"));
            eq("suara disebel open clash", "svc_openclash_disable",
                    CommandParse.parse("disebel open clash"));
            eq("suara restart tomato tunel", "svc_tomato_restart",
                    CommandParse.parse("restart tomato tunel"));
            eq("suara enebel ad guard", "svc_adguard_enable",
                    CommandParse.parse("enebel ad guard"));
            eq("suara cek setatus", "status",
                    CommandParse.parse("cek setatus"));
            eq("suara cek suhuu", VoiceCommands.CHECK_TEMP,
                    CommandParse.parse("cek suhuu"));
            eq("suara cek moden", VoiceCommands.CHECK_MODEM,
                    CommandParse.parse("cek moden"));
            eq("suara cek interner", VoiceCommands.CHECK_INTERNET,
                    CommandParse.parse("cek interner"));
            eq("suara cek waifai", VoiceCommands.CHECK_WIFI,
                    CommandParse.parse("cek waifai"));
            eq("suara cek jasa parental", VoiceCommands.CHECK_PARENTAL,
                    CommandParse.parse("cek jasa parental"));
            eq("suara alternatif recognizer kedua dipakai",
                    VoiceCommands.CHECK_WAN_IP,
                    CommandParse.parseAny(java.util.Arrays.asList(
                            "putar musik", "IP One berapa aja")));
            eq("suara one sendirian ambigu ditolak", null,
                    CommandParse.parse("one"));
            eq("suara rista sendirian ambigu ditolak", null,
                    CommandParse.parse("rista"));
            eq("suara enebel sendirian ambigu ditolak", null,
                    CommandParse.parse("enebel"));
            // Pertanyaan alami panjang/pendek v3.7.
            eq("alami gimana internet saya", VoiceCommands.CHECK_INTERNET,
                    CommandParse.parse("gimana internet saya"));
            eq("alami bagaimana internet saya panjang",
                    VoiceCommands.CHECK_INTERNET,
                    CommandParse.parse("tolong dong bagaimana internet saya hari ini lancar tidak ya"));
            eq("alami internetku gimana", VoiceCommands.CHECK_INTERNET,
                    CommandParse.parse("internetku gimana"));
            eq("alami internet lancar tidak", VoiceCommands.CHECK_INTERNET,
                    CommandParse.parse("internet lancar tidak"));
            eq("alami internet mati", VoiceCommands.CHECK_INTERNET,
                    CommandParse.parse("internet mati"));
            eq("alami internet pendek", VoiceCommands.CHECK_INTERNET,
                    CommandParse.parse("internet"));
            eq("alami gimana kondisi openwrt", VoiceCommands.CHECK_CONDITION,
                    CommandParse.parse("gimana kondisi OpenWrt saya"));
            eq("alami kondisi stb panjang", VoiceCommands.CHECK_CONDITION,
                    CommandParse.parse("aku mau tanya gimana kondisi STB saya sekarang sehat tidak"));
            eq("alami router sehat tidak", VoiceCommands.CHECK_CONDITION,
                    CommandParse.parse("router sehat tidak"));
            eq("alami openwrt baik baik saja", VoiceCommands.CHECK_CONDITION,
                    CommandParse.parse("OpenWrt baik-baik saja"));
            eq("alami kondisi pendek", VoiceCommands.CHECK_CONDITION,
                    CommandParse.parse("kondisi"));
            eq("alami lemot kenapa", VoiceCommands.CHECK_SLOW,
                    CommandParse.parse("lemot kenapa"));
            eq("alami kenapa internet lemot", VoiceCommands.CHECK_SLOW,
                    CommandParse.parse("kenapa internet saya lemot banget"));
            eq("alami kok lambat", VoiceCommands.CHECK_SLOW,
                    CommandParse.parse("kok lambat"));
            eq("alami stb panas tidak", VoiceCommands.CHECK_TEMP,
                    CommandParse.parse("STB panas tidak"));
            eq("alami panas pendek", VoiceCommands.CHECK_TEMP,
                    CommandParse.parse("panas"));
            eq("alami ram penuh tidak", VoiceCommands.CHECK_RAM,
                    CommandParse.parse("RAM penuh tidak"));
            eq("alami siapa saja online", "devices",
                    CommandParse.parse("siapa saja online"));
            eq("alami siapa saja yang online di wifi", "devices",
                    CommandParse.parse("siapa saja yang lagi online di WiFi saya"));
            eq("alami berapa perangkat online", "devices",
                    CommandParse.parse("berapa perangkat online"));
            eq("alami wifi hidup tidak", VoiceCommands.CHECK_WIFI,
                    CommandParse.parse("WiFi hidup tidak"));
            eq("alami wifi nyala nggak", VoiceCommands.CHECK_WIFI,
                    CommandParse.parse("WiFi nyala nggak"));
            eq("alami modem nyambung tidak", VoiceCommands.CHECK_MODEM,
                    CommandParse.parse("modem nyambung tidak"));
            eq("alami sinyal modem gimana", VoiceCommands.CHECK_MODEM,
                    CommandParse.parse("sinyal modem gimana"));
            eq("alami nikki jalan tidak",
                    VoiceCommands.checkServiceCmd("nikki"),
                    CommandParse.parse("Nikki jalan tidak"));
            eq("alami nikki mati", VoiceCommands.checkServiceCmd("nikki"),
                    CommandParse.parse("Nikki mati"));
            eq("alami oc hidup tidak",
                    VoiceCommands.checkServiceCmd("openclash"),
                    CommandParse.parse("OC hidup tidak"));
            eq("alami tomato aktif tidak",
                    VoiceCommands.checkServiceCmd("tomato"),
                    CommandParse.parse("Tomato aktif tidak"));
            eq("alami adguard jalan tidak",
                    VoiceCommands.checkServiceCmd("adguard"),
                    CommandParse.parse("AdGuard jalan tidak"));
            eq("alami parental aktif tidak", VoiceCommands.CHECK_PARENTAL,
                    CommandParse.parse("parental aktif tidak"));
            eq("alami dzaparental jalan tidak", VoiceCommands.CHECK_PARENTAL,
                    CommandParse.parse("dzaparental jalan tidak"));
            eq("alami ip saya berapa", VoiceCommands.CHECK_PUBLIC_IP,
                    CommandParse.parse("IP saya berapa"));
            eq("alami ip lokal berapa", VoiceCommands.CHECK_LAN_IP,
                    CommandParse.parse("IP lokal STB berapa"));
            eq("alami uptime berapa lama", VoiceCommands.CHECK_UPTIME,
                    CommandParse.parse("STB sudah nyala berapa lama"));
            eq("alami mode akses apa", VoiceCommands.CHECK_MODE,
                    CommandParse.parse("mode akses apa sekarang"));
            eq("alami remote aktif tidak", VoiceCommands.CHECK_REMOTE,
                    CommandParse.parse("Remote aktif tidak"));
            eq("alami tailscale nyambung tidak",
                    VoiceCommands.CHECK_TAILSCALE_IP,
                    CommandParse.parse("Tailscale nyambung tidak"));
            eq("alami wan nyambung tidak", VoiceCommands.CHECK_WAN_IP,
                    CommandParse.parse("WAN nyambung tidak"));
            // Aksi eksplisit tidak ditelan pertanyaan alami.
            eq("alami restart nikki tetap aksi", "restart_nikki",
                    CommandParse.parse("restart Nikki biar internet lancar"));
            eq("alami nyalakan wifi tetap aksi", "wifi_on",
                    CommandParse.parse("nyalakan WiFi"));
            eq("alami matikan remote tetap aksi", VoiceCommands.REMOTE_OFF,
                    CommandParse.parse("matikan Remote"));
            eq("alami restart stb tetap aksi", "reboot",
                    CommandParse.parse("restart STB"));
            String[] naturalCmds = {VoiceCommands.CHECK_CONDITION,
                    VoiceCommands.CHECK_SLOW, VoiceCommands.CHECK_UPTIME,
                    VoiceCommands.CHECK_LAN_IP, VoiceCommands.CHECK_REMOTE,
                    VoiceCommands.CHECK_MODE,
                    VoiceCommands.checkServiceCmd("nikki"),
                    VoiceCommands.checkServiceCmd("openclash")};
            boolean naturalConfirm = true;
            for (String cmd : naturalCmds)
                naturalConfirm &= VoiceCommands.requiresConfirmation(cmd, true)
                        && VoiceCommands.isStatusCheck(cmd)
                        && Protocol.label(cmd) != null
                        && VoiceCommands.confirmMessage(cmd) != null;
            check("pertanyaan alami wajib konfirmasi + label", naturalConfirm);

            String voiceReadme = VoiceCommands.readmeText();
            check("README suara lengkap dekat mic",
                    voiceReadme.contains("restart / enable / disable Nikki")
                    && voiceReadme.contains("OpenClash (atau OC)")
                    && voiceReadme.contains("Tomato Tunnel")
                    && voiceReadme.contains("AdGuard Home")
                    && voiceReadme.contains("cek IP publik tunnel")
                    && voiceReadme.contains("mode Terminal+File")
                    && voiceReadme.contains("gimana internet saya")
                    && voiceReadme.contains("gimana kondisi OpenWrt saya")
                    && voiceReadme.contains("kenapa lemot")
                    && voiceReadme.contains("IP one = IP WAN")
                    && voiceReadme.contains("konfirmasi dulu"));

            java.util.Map<String, Object> voiceData = MiniJson.parseObject(
                    "{\"temp_c\":55.5,\"mem_total_kb\":1048576,"
                    + "\"mem_avail_kb\":524288,\"parental\":\"5.2-r3 aktif\","
                    + "\"tailscale_ip\":\"100.116.93.18\","
                    + "\"wifi\":{\"present\":true,\"enabled\":true,\"running\":true},"
                    + "\"wans\":[{\"name\":\"wwan\",\"device\":\"wwand0\","
                    + "\"proto\":\"qmi\",\"up\":true,\"active\":true,"
                    + "\"ipv4\":\"10.24.36.189\",\"is_primary\":true}]}");
            check("jawaban cek suhu", VoiceCommands.statusAnswer(
                    VoiceCommands.CHECK_TEMP, voiceData).contains("56°C"));
            check("jawaban cek RAM", VoiceCommands.statusAnswer(
                    VoiceCommands.CHECK_RAM, voiceData).contains("512 MB"));
            check("jawaban cek WiFi", VoiceCommands.statusAnswer(
                    VoiceCommands.CHECK_WIFI, voiceData).contains("HIDUP"));
            check("jawaban cek dzaparental", VoiceCommands.statusAnswer(
                    VoiceCommands.CHECK_PARENTAL, voiceData).contains("5.2-r3"));
            check("jawaban cek modem", VoiceCommands.statusAnswer(
                    VoiceCommands.CHECK_MODEM, voiceData).contains("wwand0"));
            check("jawaban cek IP WAN", VoiceCommands.statusAnswer(
                    VoiceCommands.CHECK_WAN_IP, voiceData).contains("10.24.36.189"));
            check("jawaban cek IP Tailscale", VoiceCommands.statusAnswer(
                    VoiceCommands.CHECK_TAILSCALE_IP, voiceData)
                    .contains("100.116.93.18"));
            java.util.Map<String, Object> condData = MiniJson.parseObject(
                    "{\"hostname\":\"reyrey-wrt\",\"uptime_s\":7200,"
                    + "\"temp_c\":50,\"load1\":0.40,\"mem_total_kb\":1048576,"
                    + "\"mem_avail_kb\":786432,\"devices_count\":3,"
                    + "\"nikki\":true,\"parental\":\"5.2-r3 aktif\","
                    + "\"lan_ip\":\"192.168.1.1\",\"remote_enabled\":true,"
                    + "\"access_mode\":\"termfile\","
                    + "\"wifi\":{\"present\":true,\"enabled\":true,\"running\":true},"
                    + "\"services\":{\"nikki\":{\"installed\":true,\"running\":true,\"enabled\":true}},"
                    + "\"wans\":[{\"name\":\"wwan\",\"device\":\"wwand0\",\"up\":true,"
                    + "\"active\":true,\"ipv4\":\"10.24.36.189\",\"is_primary\":true}]}");
            String condAnswer = VoiceCommands.statusAnswer(
                    VoiceCommands.CHECK_CONDITION, condData);
            check("jawaban kondisi sehat ringkas",
                    condAnswer.contains("sehat") && condAnswer.contains("50°C")
                    && condAnswer.contains("wwand0")
                    && condAnswer.contains("3 perangkat online"));
            check("jawaban lemot tidak ada penyebab STB",
                    VoiceCommands.statusAnswer(VoiceCommands.CHECK_SLOW, condData)
                            .contains("tidak kelihatan penyebabnya"));
            java.util.Map<String, Object> hotData = MiniJson.parseObject(
                    "{\"hostname\":\"reyrey-wrt\",\"temp_c\":82,\"load1\":5.2,"
                    + "\"mem_total_kb\":1048576,\"mem_avail_kb\":52428,"
                    + "\"nikki\":false,\"wans\":[]}");
            check("jawaban kondisi perlu perhatian",
                    VoiceCommands.statusAnswer(VoiceCommands.CHECK_CONDITION, hotData)
                            .contains("perlu perhatian"));
            check("jawaban lemot penyebab panas RAM load Nikki",
                    VoiceCommands.statusAnswer(VoiceCommands.CHECK_SLOW, hotData)
                            .contains("panas")
                    && VoiceCommands.statusAnswer(VoiceCommands.CHECK_SLOW, hotData)
                            .contains("Nikki mati"));
            check("jawaban nikki jalan",
                    VoiceCommands.statusAnswer(
                            VoiceCommands.checkServiceCmd("nikki"), condData)
                            .contains("jalan"));
            check("jawaban uptime alami",
                    VoiceCommands.statusAnswer(VoiceCommands.CHECK_UPTIME, condData)
                            .contains("2 jam"));
            check("jawaban ip lokal alami",
                    VoiceCommands.statusAnswer(VoiceCommands.CHECK_LAN_IP, condData)
                            .contains("192.168.1.1"));
            check("jawaban remote aktif alami",
                    VoiceCommands.statusAnswer(VoiceCommands.CHECK_REMOTE, condData)
                            .contains("Remote ON"));
            check("jawaban mode akses alami",
                    VoiceCommands.statusAnswer(VoiceCommands.CHECK_MODE, condData)
                            .length() > 10);
            o = AgentClient.sendVoiceInfo(cfg, VoiceCommands.CHECK_STORAGE);
            check("cek storage SSH tetap ok + overlay",
                    o.ok() && o.resp.message.contains("/overlay")
                    && lastExec[0].contains("df -kP"));
            o = AgentClient.sendVoiceInfo(cfg, VoiceCommands.CHECK_PUBLIC_IP);
            check("cek IP publik tunnel SSH tetap ok",
                    o.ok() && o.resp.message.contains("203.0.113.9")
                    && lastExec[0].contains("api.ipify.org"));
            o = AgentClient.sendVoiceInfo(cfg, VoiceCommands.CHECK_INTERNET);
            check("cek internet SSH tetap ok",
                    o.ok() && o.resp.message.contains("Internet STB jalan")
                    && o.resp.message.contains("203.0.113.9"));
            String svcShell = VoiceCommands.serviceShellCommand("svc_nikki_enable");
            check("shell layanan suara whitelist terverifikasi",
                    svcShell != null && svcShell.contains("setuci 1")
                    && svcShell.contains("/etc/init.d/$init start")
                    && svcShell.contains("proses terverifikasi")
                    && VoiceCommands.serviceShellCommand("svc_nikki_hapus") == null);
            o = AgentClient.sendVoiceService(cfg, "svc_nikki_enable");
            check("enable layanan suara terverifikasi ok",
                    o.ok() && o.resp.message.contains("terverifikasi")
                    && lastExec[0].contains("setuci"));

            // --- pilihan suara lokal v3.9 ---
            java.util.List<VoiceChoice.Info> voices = Arrays.asList(
                    new VoiceChoice.Info("en-us-x-sfg-local", "en-US", false),
                    new VoiceChoice.Info("id-id-x-idc-network", "id-ID", true),
                    new VoiceChoice.Info("id-id-female-local", "id-ID", false),
                    new VoiceChoice.Info("id-id-male-local", "id", false));
            java.util.List<VoiceChoice.Info> shown =
                    VoiceChoice.displayList(voices);
            check("daftar suara hanya Indonesia, lokal dulu",
                    shown.size() == 3
                    && shown.get(0).name.equals("id-id-female-local")
                    && shown.get(2).network);
            check("label gender jelas terbaca",
                    VoiceChoice.GENDER_FEMALE.equals(
                            VoiceChoice.guessGender("id-id-female-local"))
                    && VoiceChoice.GENDER_MALE.equals(
                            VoiceChoice.guessGender("id-id-male-local")));
            check("kode mesin tidak ditebak gendernya",
                    VoiceChoice.guessGender("id-id-x-idc-local").isEmpty());
            eq("preset laki-laki menemukan suara berlabel",
                    "id-id-male-local", VoiceChoice.firstOfGender(
                            shown, VoiceChoice.GENDER_MALE));
            eq("pilihan lama yang hilang jatuh ke bawaan", "",
                    VoiceChoice.resolve("suara-sudah-dihapus", shown));
            eq("pilihan yang masih ada dipertahankan",
                    "id-id-male-local",
                    VoiceChoice.resolve("id-id-male-local", shown));
            java.util.List<VoiceChoice.Info> one = VoiceChoice.displayList(
                    Arrays.asList(new VoiceChoice.Info(
                            "id-id-x-idd-local", "id-ID", false)));
            check("satu suara: catatan jujur + jalan pitch",
                    one.size() == 1
                    && VoiceChoice.note(one, true).contains("hanya punya 1")
                    && VoiceChoice.note(one, true).contains("Nada"));
            check("tanpa suara Indonesia: catatan unduh data",
                    VoiceChoice.note(VoiceChoice.displayList(Arrays.asList(
                            new VoiceChoice.Info("en-voice", "en-US", false))),
                            false).contains("belum punya suara Indonesia"));
            check("pitch/rate terclamp aman",
                    VoiceChoice.clampPitch(9f) == VoiceChoice.PITCH_MAX
                    && VoiceChoice.clampRate(0f) == VoiceChoice.RATE_MIN
                    && VoiceChoice.clampPitch(Float.NaN) == 1.0f);
            check("slider pitch bolak-balik",
                    Math.abs(VoiceChoice.fromSlider(
                            VoiceChoice.toSlider(0.72f)) - 0.72f) < 0.02f
                    && VoiceChoice.toSlider(1.0f) == 50);
            check("label suara ringkas ada nama",
                    VoiceChoice.label(shown.get(0), 0)
                            .contains("Suara 1")
                    && VoiceChoice.label(shown.get(0), 0)
                            .contains("perempuan"));

            // Tailscale tertanam v4.1
            TsLogic.Status run = TsLogic.parseStatus(
                    "{\"BackendState\":\"Running\",\"Self\":{\"TailscaleIPs\":[\"100.105.192.13\"]}}");
            check("ts tertanam status Running + IP sendiri",
                    run.running() && "100.105.192.13".equals(run.selfIp));
            TsLogic.Status need = TsLogic.parseStatus(
                    "{\"BackendState\":\"NeedsLogin\",\"AuthURL\":\"https://login.tailscale.com/a/abc\"}");
            check("ts tertanam NeedsLogin + AuthURL",
                    need.needsLogin()
                    && need.authUrl.contains("login.tailscale.com"));
            eq("ts tertanam ekstrak URL login CLI",
                    "https://login.tailscale.com/a/xyz",
                    TsLogic.extractLoginUrl(
                            "To authenticate, visit: https://login.tailscale.com/a/xyz\n"));
            check("ts tertanam status rusak aman",
                    !TsLogic.parseStatus("bukan json").running());
            // v4.2 login streaming: URL dari baris keluaran CLI
            eq("ts v4.2 URL login dari baris streaming",
                    "https://login.tailscale.com/a/stream1",
                    TsLogic.loginUrlFromLine(
                            "To authenticate, visit:\nhttps://login.tailscale.com/a/stream1"));
            check("ts v4.2 baris tanpa URL kosong",
                    TsLogic.loginUrlFromLine("Starting tailscaled...").isEmpty()
                    && TsLogic.loginUrlFromLine(null).isEmpty()
                    && TsLogic.loginUrlFromLine("").isEmpty());
            eq("ts v4.2 URL login di tengah baris",
                    "https://login.tailscale.com/a/mid2",
                    TsLogic.loginUrlFromLine(
                            "visit https://login.tailscale.com/a/mid2 to continue"));
            // v4.3 log panic utuh + restart maks 3x
            String panic = TsLogic.panicLog("awal\npanic: deadlock\n"
                    + "goroutine 1 [running]:\nframe\n");
            check("ts v4.3 log mulai dari panic utuh",
                    panic.startsWith("panic: deadlock")
                    && panic.contains("goroutine 1"));
            check("ts v4.3 log tanpa panic ekor biasa",
                    TsLogic.panicLog("baris biasa").equals("baris biasa")
                    && TsLogic.panicLog(null).isEmpty());
            check("ts v4.3 restart maks 3x sebelum deadline",
                    TsLogic.shouldRestart(1, 100, 1000)
                    && TsLogic.shouldRestart(2, 100, 1000)
                    && !TsLogic.shouldRestart(3, 100, 1000)
                    && !TsLogic.shouldRestart(1, 1000, 1000));
            String small = TsLogic.smallLog(
                    "a\nb\nc\nd\ne\nf\ng\nh\npanic: deadlock\nframe");
            check("ts v4.3 log khusus kecil + panic ikut",
                    small.contains("panic: deadlock")
                    && small.split("\n").length <= 7
                    && small.length() <= 700);
            check("ts v4.3 log kecil kosong jujur",
                    TsLogic.smallLog("").contains("kosong"));
            // v4.4 loop login: URL sama tidak dibuka berulang
            check("ts v4.4 URL login sama tidak dibuka ulang",
                    !TsLogic.shouldOpenLogin(
                            "https://login.tailscale.com/a/x",
                            "https://login.tailscale.com/a/x")
                    && TsLogic.shouldOpenLogin(
                            "https://login.tailscale.com/a/y",
                            "https://login.tailscale.com/a/x")
                    && TsLogic.shouldOpenLogin(
                            "https://login.tailscale.com/a/x", "")
                    && !TsLogic.shouldOpenLogin("", "")
                    && !TsLogic.shouldOpenLogin(null, ""));
            check("ts tertanam pesan jujur login sekali",
                    TsLogic.friendly(need).contains("login sekali"));

        } finally {
        }
        System.out.println("== " + pass + " lulus, " + fail + " gagal ==");
        if (fail > 0) System.exit(1);
    }
}
