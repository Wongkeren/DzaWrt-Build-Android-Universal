package main

import (
	_ "embed"
	"fmt"
	"io"
	"net"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"time"
)

//go:embed JarvisWrt-PC.bat
var batData []byte

//go:embed Diagnosa-JarvisWrt-PC.bat
var diagData []byte

//go:embed README-PC-WINDOWS.md
var readmeData []byte

//go:embed jarviswrt.ico
var iconData []byte

const appName = "JarvisWrt PC"
const version = "4.0"

func installDir() string {
	base := os.Getenv("LOCALAPPDATA")
	if base == "" {
		home, _ := os.UserHomeDir()
		base = filepath.Join(home, "AppData", "Local")
	}
	return filepath.Join(base, "Programs", "JarvisWrtPC")
}

func run(name string, args ...string) {
	cmd := exec.Command(name, args...)
	hideWindow(cmd)
	cmd.Stdout = os.Stdout
	cmd.Stderr = os.Stderr
	_ = cmd.Run()
}

func freePort() int {
	for p := 18765; p <= 18770; p++ {
		ln, err := net.Listen("tcp", fmt.Sprintf("127.0.0.1:%d", p))
		if err == nil {
			ln.Close()
			return p
		}
	}
	return 18765
}

var bridgePort = 18765

func bridgeURL() string { return fmt.Sprintf("http://127.0.0.1:%d/?v=380", bridgePort) } // cache-bust: tampilan lama tidak boleh muncul

// bridgeVersionAt: versi jembatan di port itu ("" bila tidak ada).
// Jembatan lama (mis. v2.6 mojibake) menjawab /ping tanpa version -> "lama".
func bridgeVersionAt(port int) string {
	client := &http.Client{Timeout: 600 * time.Millisecond, Transport: &http.Transport{Proxy: nil}}
	resp, err := client.Get(fmt.Sprintf("http://127.0.0.1:%d/ping", port))
	if err != nil {
		return ""
	}
	defer resp.Body.Close()
	body, _ := io.ReadAll(io.LimitReader(resp.Body, 8192))
	txt := string(body)
	if resp.StatusCode != 200 || !strings.Contains(txt, "JarvisWrt") {
		return ""
	}
	if i := strings.Index(txt, "\"version\""); i >= 0 {
		rest := txt[i+9:]
		if j := strings.Index(rest, "\""); j >= 0 {
			if k := strings.Index(rest[j+1:], "\""); k >= 0 {
				return rest[j+1 : j+1+k]
			}
		}
	}
	return "lama"
}

func bridgeAlive() bool { return bridgeVersionAt(bridgePort) != "" }

func anyBridgeAlive() bool {
	for p := 18765; p <= 18770; p++ {
		if bridgeVersionAt(p) != "" {
			return true
		}
	}
	return false
}

// killPortOwners: bunuh pemilik port 18765-18770 yang bukan diri sendiri
// (jembatan PowerShell versi lama), lewat netstat+taskkill, tanpa PowerShell.
func killPortOwners() {
	cmd := exec.Command("netstat", "-ano", "-p", "tcp")
	hideWindow(cmd)
	out, err := cmd.Output()
	if err != nil {
		return
	}
	seen := map[int]bool{}
	for _, line := range strings.Split(string(out), "\n") {
		f := strings.Fields(line)
		if len(f) < 5 || !strings.EqualFold(f[3], "LISTENING") {
			continue
		}
		for p := 18765; p <= 18770; p++ {
			if strings.HasSuffix(f[1], ":"+strconv.Itoa(p)) {
				if pid, e := strconv.Atoi(f[4]); e == nil && pid > 0 && pid != os.Getpid() && !seen[pid] {
					seen[pid] = true
					k := exec.Command("taskkill", "/PID", strconv.Itoa(pid), "/T", "/F")
					hideWindow(k)
					_ = k.Run()
					writeLog(fmt.Sprintf("Pemilik port lama PID %d dihentikan.", pid))
				}
			}
		}
	}
}

// killOtherAppWindows: tutup jendela JarvisWrtPC.exe lama (bukan diri
// sendiri) lewat tasklist+taskkill, tanpa PowerShell. Wajib sebelum
// menulis ulang berkas saat upgrade dan saat uninstall, supaya versi
// lama tidak pernah tertinggal/dipakai lagi.
func killOtherAppWindows() {
	cmd := exec.Command("tasklist", "/FI", "IMAGENAME eq JarvisWrtPC.exe", "/FO", "CSV", "/NH")
	hideWindow(cmd)
	out, err := cmd.Output()
	if err != nil {
		return
	}
	for _, line := range strings.Split(string(out), "\n") {
		f := strings.Split(line, ",")
		if len(f) < 2 {
			continue
		}
		pid, e := strconv.Atoi(strings.Trim(strings.TrimSpace(f[1]), `"`))
		if e == nil && pid > 0 && pid != os.Getpid() {
			k := exec.Command("taskkill", "/PID", strconv.Itoa(pid), "/T", "/F")
			hideWindow(k)
			_ = k.Run()
			writeLog(fmt.Sprintf("Jendela JarvisWrtPC lama PID %d ditutup.", pid))
		}
	}
}

func openBrowser(url string) {
	writeLog("Membuka browser: " + url)
	for _, c := range [][]string{
		{"rundll32", "url.dll,FileProtocolHandler", url},
		{"cmd", "/c", "start", "", url},
		{"explorer", url},
	} {
		cmd := exec.Command(c[0], c[1:]...)
		noConsoleWindow(cmd)
		if err := cmd.Start(); err == nil {
			return
		}
	}
	failLoud("Jembatan jalan tapi browser gagal dibuka otomatis. Buka manual alamat ini: " + url)
}

func bridgePidPath() string {
	return filepath.Join(filepath.Dir(logPath()), "bridge.pid")
}

// killBridgeTree: bunuh pohon proses jembatan PowerShell (beserta anak
// ssh.exe bila ada) supaya tidak ada sisa di Task Manager dan port bebas.
func killBridgeTree() {
	data, err := os.ReadFile(bridgePidPath())
	if err != nil {
		return
	}
	pid, err := strconv.Atoi(strings.TrimSpace(string(data)))
	if err != nil || pid <= 0 || pid == os.Getpid() {
		return
	}
	cmd := exec.Command("taskkill", "/PID", strconv.Itoa(pid), "/T", "/F")
	hideWindow(cmd)
	_ = cmd.Run()
	_ = os.Remove(bridgePidPath())
	writeLog(fmt.Sprintf("Pohon proses jembatan PID %d dihentikan.", pid))
}

// stopBridge: tutup jendela aplikasi = SEMUA proses JarvisWrt PC berhenti.
// Minta berhenti sopan dulu, lalu pastikan pohon prosesnya benar-benar mati.
func stopBridge() {
	shutdownBridge() // jembatan di dalam proses ini (v3.4)
	for p := 18765; p <= 18770; p++ {
		client := &http.Client{Timeout: 700 * time.Millisecond, Transport: &http.Transport{Proxy: nil}}
		resp, err := client.Post(fmt.Sprintf("http://127.0.0.1:%d/stop", p), "application/json", strings.NewReader("{}"))
		if err == nil {
			resp.Body.Close()
		}
	}
	for i := 0; i < 20 && anyBridgeAlive(); i++ {
		time.Sleep(100 * time.Millisecond)
	}
	killBridgeTree()
	killPortOwners()
	for i := 0; i < 30 && anyBridgeAlive(); i++ {
		time.Sleep(100 * time.Millisecond)
	}
	writeLog("Jendela ditutup, semua proses JarvisWrt PC dihentikan, port bebas.")
}

// watchBridgeStopped: bila tombol Berhenti ditekan di dalam jendela,
// jembatan mati -> jendela aplikasi ikut tertutup sendiri.
func watchBridgeStopped(closeWindow func()) {
	time.Sleep(2 * time.Second)
	for {
		if !anyBridgeAlive() {
			writeLog("Jembatan berhenti dari dalam, jendela aplikasi ditutup.")
			closeWindow()
			return
		}
		time.Sleep(1 * time.Second)
	}
}

// openWindowOrFallback: jendela aplikasi sendiri (WebView2), tanpa browser.
// Cadangan: jendela aplikasi Edge (--app), terakhir browser biasa.
func openWindowOrFallback() {
	writeLog("Membuka jendela aplikasi JarvisWrt PC: " + bridgeURL())
	hideOwnConsole()
	if openAppWindow(bridgeURL(), watchBridgeStopped) {
		stopBridge()
		return
	}
	writeLog("WebView2 tidak tersedia, mencoba jendela aplikasi Edge.")
	if openEdgeAppWindow(bridgeURL(), watchBridgeStopped) {
		stopBridge()
		return
	}
	writeLog("Edge tidak ditemukan, cadangan terakhir browser biasa.")
	openBrowser(bridgeURL())
}

func logPath() string {
	base := os.Getenv("LOCALAPPDATA")
	if base == "" {
		home, _ := os.UserHomeDir()
		base = filepath.Join(home, "AppData", "Local")
	}
	return filepath.Join(base, "JarvisWrtPC", "jarviswrt-pc.log")
}

func writeLog(msg string) {
	p := logPath()
	_ = os.MkdirAll(filepath.Dir(p), 0755)
	f, err := os.OpenFile(p, os.O_APPEND|os.O_CREATE|os.O_WRONLY, 0644)
	if err != nil {
		return
	}
	defer f.Close()
	fmt.Fprintf(f, "%s %s\n", time.Now().Format("2006-01-02 15:04:05"), msg)
}

func failLoud(msg string) {
	writeLog("GAGAL: " + msg)
	fmt.Println("GAGAL:", msg)
	messageBox("JarvisWrt PC gagal jalan", msg+"\n\nLog: "+logPath())
	if _, err := os.Stat(logPath()); err == nil {
		cmd := exec.Command("notepad", logPath())
		noConsoleWindow(cmd)
		_ = cmd.Start()
	}
}

// launchAndVerify: tutup versi lama dulu, jalankan jembatan DI DALAM
// proses ini (tanpa PowerShell), tunggu port menjawab, baru buka jendela.
func launchAndVerify(dir string) {
	writeLog("launchAndVerify v" + version + " mulai, folder " + dir)
	for p := 18765; p <= 18770; p++ {
		if v := bridgeVersionAt(p); v != "" {
			// Versi berapa pun yang masih hidup (termasuk v2.6/v3.0 lama)
			// SELALU ditutup dulu; tidak pernah dipakai lagi.
			writeLog("Jembatan lama (" + v + ") di port " + strconv.Itoa(p) + " ditutup dulu.")
			fmt.Println("Menutup JarvisWrt PC versi lama (" + v + ") dulu...")
			stopBridge()
			break
		}
	}
	bridgePort = freePort()
	fmt.Println("Menjalankan JarvisWrt PC v" + version + " (jendela aplikasi, tanpa CMD)...")
	if err := startBridge(bridgePort); err != nil {
		failLoud(fmt.Sprintf("Tidak bisa mendengar di 127.0.0.1:%d: %v. Port mungkin dipakai aplikasi lain; tutup aplikasi itu lalu klik shortcut lagi.", bridgePort, err))
		return
	}
	for i := 0; i < 40; i++ {
		if bridgeAlive() {
			writeLog("Jembatan menjawab di " + bridgeURL())
			openWindowOrFallback()
			return
		}
		time.Sleep(100 * time.Millisecond)
	}
	failLoud("Jembatan mulai tapi tidak menjawab di " + bridgeURL() + ". Klik shortcut Diagnosa JarvisWrt PC dan kirim tangkapan layarnya.")
}

func desktopDir() string {
	home, _ := os.UserHomeDir()
	return filepath.Join(home, "Desktop")
}

func startMenuDir() string {
	return filepath.Join(os.Getenv("APPDATA"), "Microsoft", "Windows", "Start Menu", "Programs")
}

func install(silent bool) {
	dir := installDir()
	fmt.Printf("Memasang %s %s ke %s ...\n", appName, version, dir)
	if err := os.MkdirAll(dir, 0755); err != nil {
		fmt.Println("Gagal membuat folder:", err)
		os.Exit(1)
	}
	writeLog("Installer v" + version + " mulai, tujuan " + dir)
	// Upgrade bersih: tutup jendela + jembatan versi lama DULU, supaya
	// berkas tidak terkunci dan tampilan lama tidak pernah muncul lagi.
	stopBridge()
	killOtherAppWindows()
	time.Sleep(400 * time.Millisecond)
	_ = os.Remove(filepath.Join(dir, "JarvisWrt-PC.ps1"))      // sisa v3.0, tidak dipakai lagi
	_ = os.Remove(filepath.Join(dir, "jarviswrt-askpass.bat")) // askpass .bat lama: sumber kedip CMD tiap SSH
	for name, data := range map[string][]byte{
		"JarvisWrt-PC.bat":          batData,
		"Diagnosa-JarvisWrt-PC.bat": diagData,
	} {
		p := filepath.Join(dir, name)
		if err := os.WriteFile(p, data, 0644); err != nil {
			failLoud("Gagal menulis " + p + ": " + err.Error())
			os.Exit(1)
		}
		_ = os.Remove(p + ":Zone.Identifier") // buang tanda unduhan (Mark of the Web)
	}
	_ = os.WriteFile(filepath.Join(dir, "README-PC-WINDOWS.md"), readmeData, 0644)
	icon := filepath.Join(dir, "jarviswrt.ico")
	_ = os.WriteFile(icon, iconData, 0644)
	// Uninstaller = salinan installer ini sendiri.
	self, err := os.Executable()
	if err == nil {
		if data, err := os.ReadFile(self); err == nil {
			_ = os.WriteFile(filepath.Join(dir, "uninstall.exe"), data, 0755)
			_ = os.WriteFile(filepath.Join(dir, "JarvisWrtPC.exe"), data, 0755)
			_ = os.WriteFile(filepath.Join(dir, "jarviswrt-askpass.exe"), data, 0755)  // helper GUI, tanpa CMD
			_ = os.WriteFile(filepath.Join(dir, "jarviswrt-terminal.exe"), data, 0755) // helper konsol terminal
		}
	}
	launcher := filepath.Join(dir, "JarvisWrtPC.exe")
	createShortcut(filepath.Join(desktopDir(), "JarvisWrt PC.lnk"), launcher, "/launch", dir, icon) // jendela aplikasi sendiri
	createShortcut(filepath.Join(startMenuDir(), "JarvisWrt PC.lnk"), launcher, "/launch", dir, icon)
	createShortcut(filepath.Join(desktopDir(), "Diagnosa JarvisWrt PC.lnk"), filepath.Join(dir, "Diagnosa-JarvisWrt-PC.bat"), "", dir, icon)
	writeLog("Shortcut dibuat: Desktop + Start Menu + Diagnosa")
	if _, err := os.Stat(filepath.Join(desktopDir(), "JarvisWrt PC.lnk")); err != nil {
		fmt.Println("PERINGATAN: shortcut Desktop gagal dibuat; jalankan JarvisWrt-PC.bat di", dir)
	}
	// Entri di Pengaturan > Aplikasi (per-pengguna, tanpa admin).
	regKey := `HKCU\Software\Microsoft\Windows\CurrentVersion\Uninstall\JarvisWrtPC`
	run("reg", "add", regKey, "/v", "DisplayName", "/t", "REG_SZ", "/d", appName, "/f")
	run("reg", "add", regKey, "/v", "DisplayVersion", "/t", "REG_SZ", "/d", version, "/f")
	run("reg", "add", regKey, "/v", "Publisher", "/t", "REG_SZ", "/d", "DzaWrt", "/f")
	run("reg", "add", regKey, "/v", "InstallLocation", "/t", "REG_SZ", "/d", dir, "/f")
	run("reg", "add", regKey, "/v", "DisplayIcon", "/t", "REG_SZ", "/d", icon, "/f")
	run("reg", "add", regKey, "/v", "UninstallString", "/t", "REG_SZ", "/d", filepath.Join(dir, "uninstall.exe")+" /uninstall", "/f")
	fmt.Println("Selesai. Shortcut JarvisWrt PC ada di Desktop dan Start Menu.")
	fmt.Println("Koneksi: Lokal (LAN 192.168.1.1, tanpa Tailscale) atau Jauh (Tailscale), terdeteksi otomatis.")
	fmt.Println("Syarat: agen JarvisWrt terpasang di STB; untuk Jauh, Tailscale PC menyala.")
	if !silent {
		launchAndVerify(dir) // jendela aplikasi; tutup jendela = selesai
	}
}

func uninstall(silent bool) {
	stopBridge() // semua port + pohon proses jembatan
	// Hentikan jendela aplikasi JarvisWrtPC lain yang masih terbuka
	// (bukan proses uninstall ini sendiri).
	killOtherAppWindows()
	dir := installDir()
	fmt.Println("Menghapus", appName, "...")
	_ = os.Remove(filepath.Join(desktopDir(), "JarvisWrt PC.lnk"))
	_ = os.Remove(filepath.Join(desktopDir(), "Diagnosa JarvisWrt PC.lnk"))
	_ = os.Remove(filepath.Join(startMenuDir(), "JarvisWrt PC.lnk"))
	run("reg", "delete", `HKCU\Software\Microsoft\Windows\CurrentVersion\Uninstall\JarvisWrtPC`, "/f")
	_ = os.Remove(filepath.Join(dir, "JarvisWrt-PC.bat"))
	_ = os.Remove(filepath.Join(dir, "JarvisWrt-PC.ps1"))
	_ = os.Remove(filepath.Join(dir, "jarviswrt-askpass.bat"))
	_ = os.Remove(filepath.Join(dir, "jarviswrt-askpass.exe"))
	_ = os.Remove(filepath.Join(dir, "jarviswrt-terminal.exe"))
	_ = os.Remove(filepath.Join(dir, "Diagnosa-JarvisWrt-PC.bat"))
	_ = os.Remove(filepath.Join(dir, "README-PC-WINDOWS.md"))
	_ = os.Remove(filepath.Join(dir, "jarviswrt.ico"))
	// Hapus folder termasuk uninstall.exe sesudah proses ini keluar.
	script := fmt.Sprintf(`timeout /t 2 /nobreak >nul & rmdir /s /q "%s"`, dir)
	cmd := exec.Command("cmd", "/c", script)
	hideWindow(cmd)
	_ = cmd.Start()
	fmt.Println("Selesai. JarvisWrt PC sudah dihapus bersih.")
	if !silent {
		fmt.Print("Tekan Enter untuk keluar. ")
		var line string
		fmt.Scanln(&line)
	}
}

func main() {
	// Dipanggil ssh.exe sebagai SSH_ASKPASS (nama berkas mengandung
	// "askpass"): cetak password dari env, keluar. Exe GUI, jadi
	// tidak ada jendela CMD berkedip seperti askpass .bat lama.
	if strings.Contains(strings.ToLower(filepath.Base(os.Args[0])), "askpass") {
		fmt.Println(os.Getenv("JARVISWRT_SSH_PASSWORD"))
		return
	}
	silent := false
	mode := "install"
	for _, a := range os.Args[1:] {
		switch strings.ToLower(a) {
		case "/s", "/silent", "-s":
			silent = true
		case "/uninstall", "-uninstall", "uninstall":
			mode = "uninstall"
		case "/launch", "-launch", "launch":
			mode = "launch"
		case "/diagnosa", "-diagnosa", "diagnosa":
			mode = "diagnosa"
		case "/terminal", "-terminal", "terminal":
			mode = "terminal"
		}
	}
	// Bila dijalankan sebagai uninstall.exe, anggap uninstall.
	if strings.Contains(strings.ToLower(filepath.Base(os.Args[0])), "uninstall") {
		mode = "uninstall"
	}
	switch mode {
	case "terminal":
		os.Exit(runTerminalHelper())
	case "uninstall":
		uninstall(silent)
	case "launch":
		if !acquireSingleInstance() {
			writeLog("JarvisWrt PC sudah terbuka, klik kedua diabaikan.")
			return
		}
		launchAndVerify(installDir())
	case "diagnosa":
		diagnosa()
	default:
		install(silent)
	}
}

// diagnosa: satu klik, tanpa PowerShell: ssh.exe, port, berkas, log.
func diagnosa() {
	fmt.Println("=== Diagnosa JarvisWrt PC v" + version + " ===")
	if p, err := exec.LookPath("ssh.exe"); err == nil {
		fmt.Println("[1] ssh.exe: ada di", p)
	} else {
		fmt.Println("[1] ssh.exe: TIDAK ADA - aktifkan OpenSSH Client di Fitur opsional Windows.")
	}
	alive := false
	for p := 18765; p <= 18770; p++ {
		if v := bridgeVersionAt(p); v != "" {
			fmt.Printf("[2] Jembatan jalan di port %d versi %s\n", p, v)
			alive = true
		}
	}
	if !alive {
		fmt.Println("[2] Jembatan belum jalan (klik shortcut JarvisWrt PC).")
	}
	fmt.Println("[3] Folder install:", installDir())
	if entries, err := os.ReadDir(installDir()); err == nil {
		for _, e := range entries {
			fmt.Println("   ", e.Name())
		}
	} else {
		fmt.Println("    belum ada - pasang dulu dengan installer.")
	}
	fmt.Println("[4] Log terakhir:", logPath())
	if data, err := os.ReadFile(logPath()); err == nil {
		lines := strings.Split(strings.TrimRight(string(data), "\n"), "\n")
		if len(lines) > 30 {
			lines = lines[len(lines)-30:]
		}
		for _, l := range lines {
			fmt.Println("   ", l)
		}
	} else {
		fmt.Println("    log belum ada.")
	}
	fmt.Println("Kirim tangkapan layar jendela ini ke pengembang bila masih gagal.")
	fmt.Print("Tekan Enter untuk keluar. ")
	var line string
	fmt.Scanln(&line)
}
