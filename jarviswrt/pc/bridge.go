package main

// Jembatan JarvisWrt PC di dalam exe langsung (v3.2): TANPA PowerShell.
// Akar gagal v3.0: .ps1 ParserError here-string $html=@' tanpa terminator
// di PowerShell 5.1 -> exit 1 sebelum Web UI terbuka. Sekarang server HTTP
// lokal + SSH (ssh.exe bawaan Windows) jalan di proses Go ini sendiri,
// jadi antivirus/AMSI PowerShell bukan lagi titik gagal.

import (
	"context"
	_ "embed"
	"encoding/json"
	"fmt"
	"net"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"strings"
	"sync"
	"time"
)

//go:embed index.html
var indexHTML []byte

var (
	bridgeSrv *http.Server
	bridgeMu  sync.Mutex
)

type apiReq struct {
	Host          string `json:"host"`
	User          string `json:"user"`
	Password      string `json:"password"`
	Keyfile       string `json:"keyfile"`
	Remote        string `json:"remote"`
	Stdin         string `json:"stdin"`
	AcceptHostKey bool   `json:"acceptHostKey"`
	Mode          string `json:"mode"` // lokal | jauh (simpanan kunci terpisah)
}

var safeName = regexp.MustCompile(`^[A-Za-z0-9._-]+$`)

func sendJSON(w http.ResponseWriter, code int, v map[string]interface{}) {
	b, _ := json.Marshal(v)
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(code)
	_, _ = w.Write(b)
}

// knownHostsFile: kunci host SSH disimpan JarvisWrt sendiri, TERPISAH
// per alamat: known_hosts-lokal untuk LAN, known_hosts-jauh untuk
// Tailscale. Jadi STB flash ulang (kunci host berubah acak) cukup
// disetujui SEKALI per alamat lewat dialog, alamat satunya tidak
// ikut error, dan known_hosts global PC tidak disentuh sama sekali.
// Di PC baru berkas ini belum ada -> kunci pertama diterima otomatis
// (accept-new) dan tersimpan, tanpa error.
func knownHostsFile(mode string) string {
	name := "known_hosts-lokal"
	if mode == "jauh" {
		name = "known_hosts-jauh"
	}
	dir := installDir()
	_ = os.MkdirAll(dir, 0700)
	return filepath.Join(dir, name)
}

// sshArgs: StrictHostKeyChecking=accept-new menerima kunci BARU otomatis,
// tapi kunci BERUBAH (STB flash ulang) tetap ditolak ssh -> ditangani
// sopan lewat dialog persetujuan di UI (acceptHostKey), bukan gagal mentah.
func sshArgs(req apiReq) []string {
	kh := strings.ReplaceAll(knownHostsFile(req.Mode), "\\", "/")
	args := []string{"-o", "StrictHostKeyChecking=accept-new", "-o", "ConnectTimeout=10",
		"-o", "UserKnownHostsFile=" + kh, "-o", "GlobalKnownHostsFile=none"}
	if req.Keyfile != "" {
		args = append(args, "-i", req.Keyfile, "-o", "BatchMode=yes")
	}
	return args
}

// askpassPath: helper askpass berupa exe GUI (salinan aplikasi ini
// sendiri bernama jarviswrt-askpass.exe), BUKAN .bat. Akar kedip CMD
// pengguna: askpass .bat lama dipanggil ssh.exe pada SETIAP permintaan,
// dan tiap panggilan memunculkan jendela CMD sekilas. Exe GUI tidak
// membuat konsol sama sekali. Password tidak pernah ditulis ke
// berkas, hanya lewat env proses ssh; helper mencetaknya ke stdout.
// helperExePath: salinan exe aplikasi sendiri dengan nama khusus
// (askpass/terminal), dipastikan ada dan seversi.
func helperExePath(name string) string {
	dir := installDir()
	_ = os.MkdirAll(dir, 0700)
	p := filepath.Join(dir, name)
	// Pastikan helper ada dan seversi: salin dari exe yang sedang jalan
	// bila belum ada atau ukurannya beda (upgrade).
	if self, err := os.Executable(); err == nil {
		if si, err := os.Stat(self); err == nil {
			if pi, err := os.Stat(p); err != nil || pi.Size() != si.Size() {
				if data, err := os.ReadFile(self); err == nil {
					_ = os.WriteFile(p, data, 0755)
				}
			}
		}
	}
	return p
}

func askpassPath() string {
	p := helperExePath("jarviswrt-askpass.exe")
	_ = os.Remove(filepath.Join(installDir(), "jarviswrt-askpass.bat")) // sisa lama
	return p
}

// terminalPath: helper terminal konsol sendiri (lihat
// terminal_windows.go) supaya ssh tidak blank.
func terminalPath() string { return helperExePath("jarviswrt-terminal.exe") }

func sshEnv(req apiReq) ([]string, func()) {
	env := os.Environ()
	cleanup := func() {} // askpass persisten, tidak dihapus
	if req.Password != "" && req.Keyfile == "" {
		env = append(env,
			"SSH_ASKPASS_REQUIRE=force",
			"SSH_ASKPASS="+askpassPath(),
			"JARVISWRT_SSH_PASSWORD="+req.Password)
	}
	return env, cleanup
}

// forgetHostKey: hapus kunci lama host ini dari known_hosts (ssh-keygen -R),
// diganti otomatis atas permintaan pengguna (STB sering flash ulang).
func forgetHostKey(host, mode string) {
	cmd := exec.Command("ssh-keygen", "-R", host, "-f", knownHostsFile(mode))
	hideWindow(cmd)
	_ = cmd.Run()
	writeLog("Kunci lama " + host + " dihapus dari simpanan JarvisWrt (" + modeName(mode) + "), diganti kunci baru otomatis.")
}

// invokeSSH: kunci host STB berubah (flash ulang, kunci acak baru)
// diganti OTOMATIS di PC ini atas permintaan pengguna: kunci lama alamat
// ini dihapus, permintaan diulang sekali, kunci baru tersimpan
// (accept-new). Tanpa dialog, tanpa error mentah. Catatan jujur
// dikembalikan ke UI + ditulis ke log.
func invokeSSH(req apiReq) (string, string, string, error) {
	out, code, err := invokeSSHOnce(req)
	if code != "hostkey_changed" {
		return out, code, "", err
	}
	forgetHostKey(req.Host, req.Mode)
	note := "Kunci keamanan STB " + req.Host + " berubah (STB habis flash ulang) dan sudah diganti otomatis di PC ini untuk alamat " + modeName(req.Mode) + ". Kunci baru tersimpan, tidak error lagi."
	writeLog(note)
	out, code, err = invokeSSHOnce(req)
	return out, code, note, err
}

type sshFailure struct {
	code  string // kode khusus UI, mis. hostkey_changed
	msg   string // sebab jelas bahasa Indonesia, bukan exit status mentah
	fatal bool   // true: jangan buka terminal; false: helper masih bisa mencoba fallback
}

// classifySSHFailure menerjemahkan pesan ssh.exe menjadi sebab yang
// bisa ditindaklanjuti. Kasus pengguna v3.7: dashboard/status jalan,
// tetapi pra-cek terminal ssh ... "exit" keluar kode 1 TANPA pesan
// (shell/profile STB mengembalikan kode gagal). Itu bukan bukti
// login gagal, jadi tidak fatal: terminal interaktif tetap dicoba.
func classifySSHFailure(txt string, req apiReq) sshFailure {
	low := strings.ToLower(txt)
	switch {
	case strings.Contains(low, "remote host identification has changed") || strings.Contains(low, "host key verification failed"):
		return sshFailure{"hostkey_changed", fmt.Sprintf("Kunci keamanan STB %s berubah (biasanya karena STB habis flash ulang).", req.Host), true}
	case strings.Contains(low, "ssh_askpass") || strings.Contains(low, "askpass"):
		return sshFailure{"", "Helper password SSH di PC gagal jalan. Pasang ulang JarvisWrt PC v" + version + " dari zip terbaru, lalu coba lagi.", true}
	case strings.Contains(low, "too many authentication failures"):
		return sshFailure{"", "Login SSH ditolak: terlalu banyak percobaan gagal. Tunggu sebentar, periksa password SSH di Pengaturan, lalu coba lagi.", true}
	case strings.Contains(low, "permission denied") || strings.Contains(low, "authentication failed") || strings.Contains(low, "no supported authentication methods"):
		return sshFailure{"", "Login SSH ditolak: password SSH salah/kosong atau pengguna SSH bukan root. Periksa Pengaturan JarvisWrt PC.", true}
	case strings.Contains(low, "connection refused"):
		return sshFailure{"", fmt.Sprintf("SSH STB menolak koneksi di %s jalur %s. STB menyala dan layanan SSH/Dropbear aktif?", req.Host, modeName(req.Mode)), true}
	case strings.Contains(low, "could not resolve hostname") || strings.Contains(low, "name or service not known") || strings.Contains(low, "no such host"):
		return sshFailure{"", fmt.Sprintf("Alamat STB %s tidak dikenal di jalur %s. Periksa alamat Lokal/Jauh di Pengaturan.", req.Host, modeName(req.Mode)), true}
	case strings.Contains(low, "timed out") || strings.Contains(low, "no route to host") || strings.Contains(low, "network is unreachable") || strings.Contains(low, "host is unreachable"):
		return sshFailure{"", fmt.Sprintf("STB %s tidak terjangkau dari jalur %s. Periksa jaringan Lokal atau Tailscale untuk jalur Jauh.", req.Host, modeName(req.Mode)), true}
	case strings.Contains(low, "no matching host key type") || strings.Contains(low, "no matching key exchange method") || strings.Contains(low, "no matching cipher") || strings.Contains(low, "no matching mac") || strings.Contains(low, "protocol major versions differ"):
		return sshFailure{"", "SSH PC dan SSH STB tidak punya metode keamanan yang cocok. Perbarui OpenSSH Client Windows atau firmware/Dropbear STB.", true}
	case strings.Contains(low, "pty allocation request failed") || strings.Contains(low, "shell request failed") || strings.Contains(low, "channel") && strings.Contains(low, "failed"):
		return sshFailure{"", "STB menolak sesi terminal interaktif (PTY/shell). JarvisWrt mencoba shell langsung /bin/ash sebagai cadangan.", false}
	case strings.Contains(low, "connection closed by") || strings.Contains(low, "connection reset by") || strings.Contains(low, "kex_exchange_identification") || strings.Contains(low, "broken pipe"):
		return sshFailure{"", fmt.Sprintf("Koneksi SSH ke %s ditutup STB sebelum terminal masuk. Bisa karena Dropbear penuh/restart atau batas sesi; terminal dicoba sekali lagi lewat helper.", req.Host), false}
	case strings.TrimSpace(txt) == "":
		return sshFailure{"", "SSH berhenti tanpa pesan dari STB. Terdeteksi kemungkinan shell/profile STB mengembalikan kode gagal walau login berhasil (dashboard bisa jalan), jadi terminal interaktif tetap dicoba dengan fallback shell langsung.", false}
	default:
		msg := strings.TrimSpace(txt)
		if i := strings.Index(msg, "\n"); i >= 0 {
			msg = strings.TrimSpace(msg[:i])
		}
		if len(msg) > 220 {
			msg = msg[:220] + "..."
		}
		return sshFailure{"", "SSH STB gagal: " + msg, true}
	}
}

const terminalMarker = "JARVISWRT_TERMINAL_OK"

// terminalPrecheckDecision: penanda di stdout membuktikan login +
// perintah jalan, walau shell/profile STB mengembalikan exit 1.
// Kegagalan tertentu yang fatal ditampilkan jelas; kegagalan ambigu
// (kosong/PTY/shell/koneksi ditutup) tidak membatalkan terminal.
func terminalPrecheckDecision(stdout, stderr string, runErr error, req apiReq) (open bool, code, msg string) {
	if strings.Contains(stdout, terminalMarker) {
		return true, "", ""
	}
	if runErr == nil {
		return true, "", ""
	}
	f := classifySSHFailure(stderr, req)
	if f.fatal {
		return false, f.code, f.msg
	}
	return true, "", f.msg
}

func writeTerminalStatus(path, state, msg string) {
	if path == "" {
		return
	}
	msg = strings.ReplaceAll(strings.ReplaceAll(msg, "\r", " "), "\n", " ")
	_ = os.WriteFile(path, []byte(state+"\t"+msg+"\n"), 0600)
}

func readTerminalStatus(path string) (string, string) {
	b, err := os.ReadFile(path)
	if err != nil {
		return "", ""
	}
	parts := strings.SplitN(strings.TrimSpace(string(b)), "\t", 2)
	if len(parts) == 2 {
		return parts[0], parts[1]
	}
	return parts[0], ""
}

// waitTerminalHelper menunggu kabar helper terminal: gagal tertentu
// dikembalikan sebagai sebab jelas ke UI (bukan exit status mentah),
// sesi yang masih hidup sesudah masa pantau dianggap terminal masuk.
func waitTerminalHelper(cmd *exec.Cmd, statusPath string) error {
	done := make(chan error, 1)
	go func() { done <- cmd.Wait() }()
	deadline := time.Now().Add(8 * time.Second)
	for time.Now().Before(deadline) {
		if state, msg := readTerminalStatus(statusPath); state == "failed" {
			if msg == "" {
				msg = "Terminal SSH gagal masuk. Sebab tampil di jendela terminal dan log JarvisWrt PC."
			}
			return fmt.Errorf("%s", msg)
		}
		select {
		case err := <-done:
			state, msg := readTerminalStatus(statusPath)
			if state == "done" || err == nil {
				return nil
			}
			if msg != "" {
				return fmt.Errorf("%s", msg)
			}
			return fmt.Errorf("Terminal SSH berhenti sebelum masuk. Sebab tampil di log JarvisWrt PC; periksa STB menyala, alamat %s, dan password SSH.", modeName(""))
		case <-time.After(120 * time.Millisecond):
		}
	}
	return nil
}

// wifiStatusCommand: perintah tetap baca-saja di STB. present = ada
// radio/interface wireless, enabled = ada radio UCI tidak disabled,
// running = ada interface wireless operstate up. Tidak ada masukan
// pengguna di perintah ini.
const wifiStatusCommand = "present=false; enabled=false; running=false; " +
	"for sec in $(uci -q show wireless 2>/dev/null | sed -n 's/^wireless\\.\\([^.=]*\\)=wifi-device$/\\1/p'); do " +
	"present=true; [ \"$(uci -q get \"wireless.$sec.disabled\" 2>/dev/null)\" = 1 ] || enabled=true; done; " +
	"for d in /sys/class/net/*; do [ -e \"$d/phy80211\" ] || continue; present=true; " +
	"[ \"$(cat \"$d/operstate\" 2>/dev/null)\" = up ] && running=true; done; " +
	"printf '{\"present\":%s,\"enabled\":%s,\"running\":%s}\\n' \"$present\" \"$enabled\" \"$running\""

func parseWifiStatus(out string) (present, enabled, running, ok bool) {
	lines := strings.Split(strings.TrimSpace(out), "\n")
	if len(lines) == 0 {
		return false, false, false, false
	}
	var v struct {
		Present bool `json:"present"`
		Enabled bool `json:"enabled"`
		Running bool `json:"running"`
	}
	if err := json.Unmarshal([]byte(strings.TrimSpace(lines[len(lines)-1])), &v); err != nil {
		return false, false, false, false
	}
	return v.Present, v.Enabled, v.Running, true
}

// --- Kontrol layanan langsung dari PC (v4.0) ------------------------
// Akar "Enable Nikki Berhasil tapi Nikki tetap MATI" di STB pengguna:
// agen lama hanya menjalankan init enable + start dan membuang
// keluarannya tanpa verifikasi. Nikki/OpenClash/AdGuard menolak
// start bila flag UCI-nya 0 (nikki.config.enabled,
// openclash.config.enable, adguardhome.config.enabled) tetapi init
// keluar kode 0, jadi UI melaporkan Berhasil palsu. Sekarang PC
// menjalankan perintah tetap whitelist lewat SSH (jalan juga dengan
// agen lama): flag UCI enabled/enable diset dulu, init
// enable/start/stop/disable/restart, lalu proses DIVERIFIKASI
// (ubus instance procd / pidof) sampai 10 detik. Gagal = ok:false
// dengan sebab + ekor keluaran init, bukan Berhasil palsu.
type svcSpec struct{ label, inits, procs, cfgs string }

var svcSpecs = map[string]svcSpec{
	"openclash": {"OpenClash", "openclash", "clash clash_meta openclash", "openclash"},
	"tomato":    {"Tomato", "tomato tomato-tunnel tomatotunnel", "tomato tomato-tunnel tomatotunnel xray", "tomato tomato-tunnel tomatotunnel"},
	"nikki":     {"Nikki", "nikki", "mihomo clash nikki", "nikki"},
	"adguard":   {"AdGuard Home", "adguardhome adguard-home", "AdGuardHome adguardhome adguard-home", "adguardhome adguard-home"},
	"firewall":  {"Firewall", "firewall", "fw4", ""},
	"rpcd":      {"rpcd", "rpcd", "rpcd", ""},
	"uhttpd":    {"uhttpd", "uhttpd", "uhttpd", ""},
}

func svcCommand(key, action string) (string, bool) {
	s, ok := svcSpecs[key]
	if !ok || (action != "enable" && action != "disable" && action != "restart") {
		return "", false
	}
	// Semua nilai dari peta tetap di atas; tidak ada masukan pengguna.
	return "label='" + s.label + "'; action=" + action + "; " +
		"init=''; for n in " + s.inits + "; do [ -x /etc/init.d/$n ] && { init=$n; break; }; done; " +
		"esc(){ printf '%s' \"$1\" | tr '\\n\\r\\t\"\\\\' '     ' | cut -c1-300; }; " +
		"if [ -z \"$init\" ]; then printf '{\"ok\":false,\"installed\":false,\"running\":false,\"enabled\":false,\"init\":\"\",\"message\":\"%s tidak terpasang di STB (init script tidak ditemukan).\"}\\n' \"$label\"; exit 0; fi; " +
		"running(){ [ $init = firewall ] && { nft list table inet fw4 >/dev/null 2>&1; return; }; ubus call service list \"{\\\"name\\\":\\\"$init\\\"}\" 2>/dev/null | grep -Eq '\"instances\":\\{[^}]' && return 0; " +
		"for p in " + s.procs + "; do pidof \"$p\" >/dev/null 2>&1 && return 0; done; return 1; }; " +
		"setuci(){ v=$1; for cfg in " + s.cfgs + "; do [ -f /etc/config/$cfg ] || continue; " +
		"for sec in $(uci -q show $cfg 2>/dev/null | sed -n \"s/^$cfg\\.\\([^.=]*\\)=.*/\\1/p\" | sort -u); do " +
		"for opt in enabled enable; do uci -q get $cfg.$sec.$opt >/dev/null 2>&1 && uci set $cfg.$sec.$opt=$v; done; done; " +
		"uci commit $cfg >/dev/null 2>&1; done; }; " +
		"out=''; " +
		"case $action in " +
		"enable) setuci 1; out=$(/etc/init.d/$init enable 2>&1); out=\"$out $(/etc/init.d/$init start 2>&1)\";; " +
		"restart) setuci 1; out=$(/etc/init.d/$init restart 2>&1); running || out=\"$out $(/etc/init.d/$init start 2>&1)\";; " +
		"disable) setuci 0; out=$(/etc/init.d/$init stop 2>&1); out=\"$out $(/etc/init.d/$init disable 2>&1)\";; " +
		"esac; " +
		"i=0; if [ $action = disable ]; then while running && [ $i -lt 5 ]; do sleep 1; i=$((i+1)); done; " +
		"else while ! running && [ $i -lt 10 ]; do sleep 1; i=$((i+1)); done; fi; " +
		"run=false; running && run=true; en=false; ls /etc/rc.d/S[0-9][0-9]$init >/dev/null 2>&1 && en=true; " +
		"ok=false; msg=''; " +
		"if [ $action = disable ]; then if [ $run = false ]; then ok=true; msg=\"$label dimatikan dan dinonaktifkan, proses sudah berhenti.\"; " +
		"else msg=\"$label masih berjalan sesudah stop. Keluaran init: $(esc \"$out\")\"; fi; " +
		"else if [ $run = true ]; then ok=true; msg=\"$label berjalan (proses terverifikasi di STB).\"; " +
		"else msg=\"$label belum berjalan sesudah $action. Periksa konfigurasi $label di LuCI (profil/subscription bisa kosong atau salah). Keluaran init: $(esc \"$out\")\"; fi; fi; " +
		"printf '{\"ok\":%s,\"installed\":true,\"running\":%s,\"enabled\":%s,\"init\":\"%s\",\"message\":\"%s\"}\\n' \"$ok\" \"$run\" \"$en\" \"$init\" \"$(esc \"$msg\")\"", true
}

func modeName(mode string) string {
	if mode == "jauh" {
		return "Jauh (Tailscale)"
	}
	return "Lokal (LAN)"
}

func invokeSSHOnce(req apiReq) (string, string, error) {
	if !safeName.MatchString(req.Host) {
		return "", "", fmt.Errorf("Alamat STB tidak sah.")
	}
	if !safeName.MatchString(req.User) {
		return "", "", fmt.Errorf("Pengguna SSH tidak sah.")
	}
	allowed := map[string]bool{"jarviswrt-cmd": true, "jarviswrt on": true, "jarviswrt off": true, "jarviswrt status": true, "wifi-status": true}
	svcRemoteCmd, isSvc := "", false
	if strings.HasPrefix(req.Remote, "svc:") {
		p := strings.Split(req.Remote, ":")
		if len(p) == 3 {
			svcRemoteCmd, isSvc = svcCommand(p[1], p[2])
		}
	}
	if req.Remote != "terminal" && !allowed[req.Remote] && !isSvc {
		return "", "", fmt.Errorf("Perintah tidak diizinkan.")
	}
	ssh, err := exec.LookPath("ssh.exe")
	if err != nil {
		ssh, err = exec.LookPath("ssh")
		if err != nil {
			return "", "", fmt.Errorf("OpenSSH (ssh.exe) tidak ditemukan. Windows 10 ke atas: Pengaturan > Aplikasi > Fitur opsional > OpenSSH Client.")
		}
	}
	if req.AcceptHostKey {
		forgetHostKey(req.Host, req.Mode)
	}
	args := sshArgs(req)
	env, cleanup := sshEnv(req)
	defer cleanup()
	if req.Remote == "terminal" {
		// Pra-cek login memakai PENANDA, bukan perintah "exit":
		// v3.7 di STB pengguna dashboard jalan tetapi ssh ... "exit"
		// keluar kode 1 tanpa pesan, lalu terminal dibatalkan
		// mentah "exit status 1". Penanda membuktikan login jalan
		// walau shell/profile STB mengembalikan kode gagal.
		// Kegagalan tertentu (password salah, koneksi ditolak,
		// tidak terjangkau, kunci berubah) ditampilkan jelas;
		// kegagalan ambigu tetap membuka terminal interaktif.
		ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
		preArgs := append(append([]string{}, args...), "-T", "-o", "NumberOfPasswordPrompts=1",
			req.User+"@"+req.Host, "printf "+terminalMarker)
		pre := exec.CommandContext(ctx, ssh, preArgs...)
		pre.Env = env
		hideWindow(pre)
		var preOut, preErr strings.Builder
		pre.Stdout = &preOut
		pre.Stderr = &preErr
		preRunErr := pre.Run()
		cancel()
		if ctx.Err() == context.DeadlineExceeded && !strings.Contains(preOut.String(), terminalMarker) {
			return "", "", fmt.Errorf("STB %s tidak menjawab login SSH dalam 20 detik dari jalur %s. Periksa STB menyala, alamat, dan Tailscale bila jalur Jauh.", req.Host, modeName(req.Mode))
		}
		open, code, msg := terminalPrecheckDecision(preOut.String(), preErr.String(), preRunErr, req)
		if !open {
			return "", code, fmt.Errorf("%s", msg)
		}
		if msg != "" {
			writeLog("Pra-cek terminal ambigu, tetap membuka terminal interaktif: " + msg)
		}
		// Helper terminal membuka konsolnya sendiri (CONIN$/CONOUT$)
		// lalu menjalankan ssh -tt di dalamnya, dengan fallback
		// shell langsung /bin/ash bila sesi interaktif ditolak.
		statusPath := filepath.Join(installDir(), fmt.Sprintf("terminal-status-%d-%d.txt", os.Getpid(), time.Now().UnixNano()))
		_ = os.Remove(statusPath)
		defer os.Remove(statusPath)
		cmd := exec.Command(terminalPath(), "/terminal")
		newConsoleWindow(cmd)
		cmd.Env = append(append([]string{}, env...),
			"JARVISWRT_TERM_HOST="+req.Host,
			"JARVISWRT_TERM_USER="+req.User,
			"JARVISWRT_TERM_MODE="+req.Mode,
			"JARVISWRT_TERM_KEYFILE="+req.Keyfile,
			"JARVISWRT_TERM_STATUS="+statusPath)
		if err := cmd.Start(); err != nil {
			return "", "", fmt.Errorf("Terminal gagal dibuka di PC: %s. Pasang ulang JarvisWrt PC v%s dari zip terbaru.", err.Error(), version)
		}
		if err := waitTerminalHelper(cmd, statusPath); err != nil {
			writeLog("Terminal SSH gagal: " + err.Error())
			return "", "", err
		}
		writeLog("Terminal SSH dibuka ke " + req.User + "@" + req.Host + " (" + modeName(req.Mode) + ").")
		return "Terminal dibuka.", "", nil
	}
	ctx, cancel := context.WithTimeout(context.Background(), 60*time.Second)
	defer cancel()
	remoteCmd := req.Remote
	if isSvc {
		remoteCmd = svcRemoteCmd
	}
	if req.Remote == "wifi-status" {
		// Status WiFi dibaca PC langsung lewat SSH dengan perintah
		// tetap baca-saja, jadi tombol ON/OFF otomatis mengikuti
		// keadaan STB walau agen lama belum melaporkan wifi.
		remoteCmd = wifiStatusCommand
	}
	full := append(append([]string{}, args...), req.User+"@"+req.Host, remoteCmd)
	cmd := exec.CommandContext(ctx, ssh, full...)
	cmd.Env = env
	cmd.Stdin = strings.NewReader(req.Stdin)
	hideWindow(cmd)
	var stdout, stderr strings.Builder
	cmd.Stdout = &stdout
	cmd.Stderr = &stderr
	runErr := cmd.Run()
	out, errTxt := stdout.String(), stderr.String()
	if strings.Contains(errTxt, "REMOTE HOST IDENTIFICATION HAS CHANGED") ||
		strings.Contains(errTxt, "Host key verification failed") {
		// STB habis flash ulang: kunci berubah. UI menampilkan dialog
		// persetujuan; bila pengguna setuju, permintaan diulang dengan
		// acceptHostKey=true dan kunci lama dihapus dulu.
		return "", "hostkey_changed", fmt.Errorf("Kunci keamanan STB %s berubah (biasanya karena STB habis flash ulang).", req.Host)
	}
	if ctx.Err() == context.DeadlineExceeded {
		return "", "", fmt.Errorf("SSH timeout 60 detik.")
	}
	if runErr != nil && strings.TrimSpace(out) == "" {
		return "", "", fmt.Errorf("SSH gagal: %s", strings.TrimSpace(errTxt))
	}
	return out, "", nil
}

// tinyFmCandidatePaths: jalur menu LuCI Tiny File Manager yang
// dikenal, urutan coba. Beda firmware beda menu (admin/system/tinyfm
// vs admin/Nas/tinyfm). Deteksi memindai berurutan dan link
// mengikuti lokasi yang ketemu, bukan tebakan tetap.
var tinyFmCandidatePaths = []string{
	"admin/system/tinyfm",
	"admin/Nas/tinyfm",
	"admin/nas/tinyfm",
	"admin/services/tinyfm",
	"admin/system/tinyfilemanager",
	"admin/Nas/tinyfilemanager",
	"admin/nas/tinyfilemanager",
	"admin/services/tinyfilemanager",
}

func tinyFmCandidates(agentPath string) []string {
	out := []string{}
	seen := map[string]bool{}
	add := func(s string) {
		s = strings.Trim(strings.TrimSpace(s), "/")
		s = strings.TrimPrefix(s, "cgi-bin/luci/")
		if s != "" && !seen[s] {
			seen[s] = true
			out = append(out, s)
		}
	}
	add(agentPath) // hasil pindai agen di STB paling dulu
	for _, c := range tinyFmCandidatePaths {
		add(c)
	}
	return out
}

func tinyFmStatusExists(status int) bool {
	switch status {
	case 200, 301, 302, 303, 307, 308, 401, 403:
		return true
	}
	return false
}

// detectTinyFm: probe berurutan sampai ketemu; kembalikan path
// yang ketemu + daftar yang sudah dicoba (jujur bila tidak ada).
func detectTinyFm(host, agentPath string) (string, []string) {
	tried := []string{}
	if !regexp.MustCompile(`^[A-Za-z0-9._-]+(:[0-9]{1,5})?$`).MatchString(host) {
		return "", tried
	}
	client := &http.Client{
		Timeout: 2500 * time.Millisecond,
		CheckRedirect: func(req *http.Request, via []*http.Request) error {
			return http.ErrUseLastResponse
		},
	}
	for _, cand := range tinyFmCandidates(agentPath) {
		tried = append(tried, cand)
		url := "http://" + host + "/cgi-bin/luci/" + cand
		resp, err := client.Get(url)
		if err != nil {
			continue
		}
		resp.Body.Close()
		if tinyFmStatusExists(resp.StatusCode) {
			return cand, tried
		}
	}
	return "", tried
}

func probeHosts(hosts []string) []map[string]interface{} {
	results := make([]map[string]interface{}, len(hosts))
	var wg sync.WaitGroup
	for i, h := range hosts {
		wg.Add(1)
		go func(i int, h string) {
			defer wg.Done()
			reachable := false
			if safeName.MatchString(h) {
				conn, err := net.DialTimeout("tcp", net.JoinHostPort(h, "22"), 700*time.Millisecond)
				if err == nil {
					reachable = true
					conn.Close()
				}
			}
			results[i] = map[string]interface{}{"host": h, "reachable": reachable}
		}(i, h)
	}
	wg.Wait()
	return results
}

// startBridge: server HTTP lokal di dalam proses ini. Port dipilih bebas
// 18765-18770 oleh pemanggil; gagal dengar = error jelas, bukan exit diam.
func startBridge(port int) error {
	mux := http.NewServeMux()
	mux.HandleFunc("/ping", func(w http.ResponseWriter, r *http.Request) {
		sendJSON(w, 200, map[string]interface{}{"ok": true, "app": "JarvisWrt", "version": version})
	})
	mux.HandleFunc("/stop", func(w http.ResponseWriter, r *http.Request) {
		writeLog("Berhenti lewat tombol Berhenti.")
		sendJSON(w, 200, map[string]interface{}{"ok": true, "output": "JarvisWrt PC berhenti."})
		go shutdownBridge()
	})
	mux.HandleFunc("/probe", func(w http.ResponseWriter, r *http.Request) {
		var req struct {
			Hosts []string `json:"hosts"`
		}
		_ = json.NewDecoder(r.Body).Decode(&req)
		sendJSON(w, 200, map[string]interface{}{"ok": true, "results": probeHosts(req.Hosts)})
	})
	mux.HandleFunc("/tinyfm-detect", func(w http.ResponseWriter, r *http.Request) {
		var req struct {
			Host      string `json:"host"`
			AgentPath string `json:"agentPath"`
		}
		_ = json.NewDecoder(r.Body).Decode(&req)
		found, tried := detectTinyFm(req.Host, req.AgentPath)
		resp := map[string]interface{}{"ok": found != "", "tried": tried}
		if found != "" {
			resp["path"] = found
			resp["url"] = "http://" + req.Host + "/cgi-bin/luci/" + found
		}
		sendJSON(w, 200, resp)
	})
	mux.HandleFunc("/api", func(w http.ResponseWriter, r *http.Request) {
		var req apiReq
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			sendJSON(w, 500, map[string]interface{}{"ok": false, "error": err.Error()})
			return
		}
		out, code, note, err := invokeSSH(req)
		if err != nil {
			writeLog("Error permintaan: " + err.Error())
			resp := map[string]interface{}{"ok": false, "error": err.Error()}
			if code != "" {
				resp["code"] = code
				resp["host"] = req.Host
			}
			sendJSON(w, 500, resp)
			return
		}
		resp := map[string]interface{}{"ok": true, "output": out}
		if note != "" {
			resp["note"] = note
		}
		sendJSON(w, 200, resp)
	})
	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		w.Header().Set("Cache-Control", "no-store, no-cache, must-revalidate")
		w.Header().Set("Pragma", "no-cache")
		_, _ = w.Write(indexHTML)
	})
	ln, err := net.Listen("tcp", fmt.Sprintf("127.0.0.1:%d", port))
	if err != nil {
		return err
	}
	srv := &http.Server{Handler: mux}
	bridgeMu.Lock()
	bridgeSrv = srv
	bridgeMu.Unlock()
	writeLog(fmt.Sprintf("Jembatan v%s (di dalam exe, tanpa PowerShell) mendengar di http://127.0.0.1:%d/", version, port))
	go func() { _ = srv.Serve(ln) }()
	return nil
}

func shutdownBridge() {
	bridgeMu.Lock()
	srv := bridgeSrv
	bridgeSrv = nil
	bridgeMu.Unlock()
	if srv != nil {
		ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
		defer cancel()
		_ = srv.Shutdown(ctx)
	}
}
