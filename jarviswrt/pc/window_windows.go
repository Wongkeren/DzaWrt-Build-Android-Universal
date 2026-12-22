//go:build windows

package main

import (
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"syscall"
	"unsafe"

	webview2 "github.com/jchv/go-webview2"
)

// openAppWindow: jendela aplikasi sendiri memakai WebView2 bawaan
// Windows 10/11 (runtime Edge). Tanpa browser, tanpa jendela CMD.
// Mengembalikan false bila runtime WebView2 tidak tersedia.
func openAppWindow(url string, watch func(closeWindow func())) (ok bool) {
	defer func() {
		if recover() != nil {
			ok = false
		}
	}()
	base := os.Getenv("LOCALAPPDATA")
	if base == "" {
		home, _ := os.UserHomeDir()
		base = filepath.Join(home, "AppData", "Local")
	}
	dataPath := filepath.Join(base, "JarvisWrtPC", "webview2")
	_ = os.MkdirAll(dataPath, 0755)
	w := webview2.NewWithOptions(webview2.WebViewOptions{
		Debug:     false,
		AutoFocus: true,
		DataPath:  dataPath,
		WindowOptions: webview2.WindowOptions{
			Title:  "JarvisWrt PC v" + version + " - Remot STB OpenWrt",
			Width:  980,
			Height: 640,
			Center: true,
		},
	})
	if w == nil {
		return false
	}
	defer w.Destroy()
	// Kontrol jendela lengkap: minimize, maximize, resize dari tepi, X.
	ensureWindowControls(w.Window())
	w.SetSize(860, 560, webview2.HintMin)
	// Tombol Berhenti di dalam aplikasi memanggil ini: jendela ikut tertutup,
	// lalu stopBridge() di pemanggil membersihkan semua proses.
	_ = w.Bind("jarvisCloseApp", func() {
		w.Dispatch(func() { w.Terminate() })
	})
	go watch(func() { w.Dispatch(func() { w.Terminate() }) })
	w.Navigate(url)
	w.Run() // kembali saat jendela ditutup pengguna
	return true
}

// openEdgeAppWindow: cadangan jendela aplikasi Edge (--app) bila
// runtime WebView2 tidak ada. Menunggu sampai jendela ditutup.
func openEdgeAppWindow(url string, watch func(closeWindow func())) bool {
	candidates := []string{
		filepath.Join(os.Getenv("ProgramFiles(x86)"), "Microsoft", "Edge", "Application", "msedge.exe"),
		filepath.Join(os.Getenv("ProgramFiles"), "Microsoft", "Edge", "Application", "msedge.exe"),
		filepath.Join(os.Getenv("LOCALAPPDATA"), "Microsoft", "Edge", "Application", "msedge.exe"),
	}
	edge := ""
	for _, c := range candidates {
		if c != "" {
			if _, err := os.Stat(c); err == nil {
				edge = c
				break
			}
		}
	}
	if edge == "" {
		if p, err := exec.LookPath("msedge"); err == nil {
			edge = p
		}
	}
	if edge == "" {
		return false
	}
	base := os.Getenv("LOCALAPPDATA")
	if base == "" {
		home, _ := os.UserHomeDir()
		base = filepath.Join(home, "AppData", "Local")
	}
	profile := filepath.Join(base, "JarvisWrtPC", "edge-app")
	_ = os.MkdirAll(profile, 0755)
	cmd := exec.Command(edge,
		"--app="+url,
		"--user-data-dir="+profile,
		"--window-size=980,640",
		"--no-first-run",
	)
	noConsoleWindow(cmd)
	if err := cmd.Start(); err != nil {
		return false
	}
	go watch(func() {
		kill := exec.Command("taskkill", "/PID", strconv.Itoa(cmd.Process.Pid), "/T", "/F")
		hideWindow(kill)
		_ = kill.Run()
	})
	_ = cmd.Wait() // profil khusus: proses hidup selama jendela terbuka
	return true
}

// hideOwnConsole: sembunyikan jendela konsol launcher sendiri,
// supaya yang terlihat hanya jendela aplikasi.
func hideOwnConsole() {
	kernel32 := syscall.NewLazyDLL("kernel32.dll")
	proc := kernel32.NewProc("FreeConsole")
	proc.Call()
}

// acquireSingleInstance: satu jendela JarvisWrt PC saja; klik kedua
// tidak membuat proses sisa baru di Task Manager.
var singleInstanceHandle uintptr

func acquireSingleInstance() bool {
	kernel32 := syscall.NewLazyDLL("kernel32.dll")
	createMutex := kernel32.NewProc("CreateMutexW")
	getLastError := kernel32.NewProc("GetLastError")
	name, _ := syscall.UTF16PtrFromString("Local\\JarvisWrtPC-SingleInstance")
	h, _, _ := createMutex.Call(0, 0, uintptr(unsafe.Pointer(name)))
	if h == 0 {
		return true // gagal membuat mutex: tetap jalan seperti biasa
	}
	singleInstanceHandle = h
	errCode, _, _ := getLastError.Call()
	return errCode != 183 // ERROR_ALREADY_EXISTS
}

// ensureWindowControls: paksa gaya jendela Windows lengkap
// (WS_SYSMENU | WS_MINIMIZEBOX | WS_MAXIMIZEBOX | WS_THICKFRAME)
// supaya minimize/maximize/perbesar-perkecil/X selalu ada dan bekerja.
func ensureWindowControls(hwnd unsafe.Pointer) {
	gwlStyle := uintptr(^uintptr(15)) // GWL_STYLE = -16
	const wsSysMenu = 0x00080000
	const wsThickFrame = 0x00040000
	const wsMinimizeBox = 0x00020000
	const wsMaximizeBox = 0x00010000
	user32 := syscall.NewLazyDLL("user32.dll")
	getLong := user32.NewProc("GetWindowLongW")
	setLong := user32.NewProc("SetWindowLongW")
	setPos := user32.NewProc("SetWindowPos")
	style, _, _ := getLong.Call(uintptr(hwnd), gwlStyle)
	style |= wsSysMenu | wsThickFrame | wsMinimizeBox | wsMaximizeBox
	setLong.Call(uintptr(hwnd), gwlStyle, style)
	// SWP_NOMOVE|SWP_NOSIZE|SWP_NOZORDER|SWP_FRAMECHANGED
	setPos.Call(uintptr(hwnd), 0, 0, 0, 0, 0, 0x0001|0x0002|0x0004|0x0020)
}

// messageBox: kotak pesan Windows untuk kegagalan yang harus bersuara.
func messageBox(title, text string) {
	user32 := syscall.NewLazyDLL("user32.dll")
	proc := user32.NewProc("MessageBoxW")
	t, _ := syscall.UTF16PtrFromString(text)
	ti, _ := syscall.UTF16PtrFromString(title)
	proc.Call(0, uintptr(unsafe.Pointer(t)), uintptr(unsafe.Pointer(ti)), 0x10) // MB_ICONERROR
}
