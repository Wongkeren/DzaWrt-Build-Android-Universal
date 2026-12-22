//go:build windows

package main

import (
	"bufio"
	"fmt"
	"io"
	"os"
	"os/exec"
	"strings"
	"syscall"
	"time"
	"unsafe"
)

// runTerminalHelper: proses khusus terminal (jarviswrt-terminal.exe
// /terminal). Helper membuka konsolnya sendiri lalu membuka
// CONIN$/CONOUT$ secara eksplisit dan memberikannya ke ssh sebagai
// stdin/stdout. Stderr ssh disalin ke konsol sambil ditampung
// ekornya, supaya kegagalan tertentu diterjemahkan jelas ke UI
// lewat berkas status, bukan "exit status 1" mentah.
//
// Bila sesi interaktif biasa ditolak cepat tanpa sebab fatal
// (PTY/shell/channel, koneksi ditutup, atau ssh berhenti tanpa
// pesan seperti kasus STB pengguna), helper mencoba sekali lagi
// shell langsung /bin/ash -i. Password tetap hanya lewat env +
// askpass GUI, tidak pernah di argumen.
func runTerminalHelper() int {
	statusPath := os.Getenv("JARVISWRT_TERM_STATUS")
	kernel32 := syscall.NewLazyDLL("kernel32.dll")
	_, _, _ = kernel32.NewProc("AllocConsole").Call()
	_, _, _ = kernel32.NewProc("SetConsoleOutputCP").Call(65001)
	_, _, _ = kernel32.NewProc("SetConsoleCP").Call(65001)
	if title, err := syscall.UTF16PtrFromString("JarvisWrt Terminal SSH"); err == nil {
		_, _, _ = kernel32.NewProc("SetConsoleTitleW").Call(uintptr(unsafe.Pointer(title)))
	}
	conin, errIn := os.OpenFile("CONIN$", os.O_RDWR, 0)
	conout, errOut := os.OpenFile("CONOUT$", os.O_RDWR, 0)
	if errIn != nil || errOut != nil {
		msg := "Terminal gagal membuka jendela konsol Windows. Tutup JarvisWrt PC, pasang ulang versi terbaru, lalu coba lagi."
		writeLog(fmt.Sprintf("Terminal gagal membuka konsol: CONIN$=%v CONOUT$=%v", errIn, errOut))
		writeTerminalStatus(statusPath, "failed", msg)
		return 1
	}
	defer conin.Close()
	defer conout.Close()

	host := os.Getenv("JARVISWRT_TERM_HOST")
	user := os.Getenv("JARVISWRT_TERM_USER")
	mode := os.Getenv("JARVISWRT_TERM_MODE")
	keyfile := os.Getenv("JARVISWRT_TERM_KEYFILE")
	req := apiReq{Host: host, User: user, Mode: mode, Keyfile: keyfile}
	if !safeName.MatchString(host) || !safeName.MatchString(user) {
		msg := "Alamat/pengguna STB tidak sah. Periksa Pengaturan JarvisWrt PC."
		fmt.Fprintln(conout, msg)
		writeTerminalStatus(statusPath, "failed", msg)
		waitEnter(conin, conout)
		return 1
	}
	ssh, err := exec.LookPath("ssh.exe")
	if err != nil {
		ssh, err = exec.LookPath("ssh")
		if err != nil {
			msg := "OpenSSH (ssh.exe) tidak ditemukan di PC. Aktifkan OpenSSH Client di Pengaturan > Aplikasi > Fitur opsional."
			fmt.Fprintln(conout, msg)
			writeTerminalStatus(statusPath, "failed", msg)
			waitEnter(conin, conout)
			return 1
		}
	}

	type attempt struct {
		label string
		args  []string
	}
	base := append(append([]string{}, sshArgs(req)...),
		"-o", "ServerAliveInterval=30", "-o", "ServerAliveCountMax=3")
	attempts := []attempt{
		{"sesi interaktif", append(append([]string{}, base...), "-tt", user+"@"+host)},
		{"shell langsung /bin/ash", append(append([]string{}, base...), "-tt", user+"@"+host, "/bin/ash -i")},
	}

	var lastFailure sshFailure
	for i, at := range attempts {
		if i == 0 {
			fmt.Fprintf(conout, "Menghubungkan ke %s@%s (%s) ...\r\n", user, host, modeName(mode))
		} else {
			fmt.Fprintf(conout, "\r\nSesi biasa belum masuk. Mencoba %s ...\r\n", at.label)
		}
		writeTerminalStatus(statusPath, "connecting", at.label)
		start := time.Now()
		runErr, errTail := runSSHInConsole(ssh, at.args, conin, conout)
		elapsed := time.Since(start)
		if runErr == nil {
			fmt.Fprintln(conout, "\r\nSesi SSH selesai.")
			writeTerminalStatus(statusPath, "done", "Sesi SSH selesai.")
			return 0
		}
		lastFailure = classifySSHFailure(errTail, req)
		// Sesi yang sudah berjalan cukup lama lalu berakhir dengan
		// kode shell bukan kegagalan masuk terminal.
		if elapsed > 4*time.Second && !lastFailure.fatal {
			fmt.Fprintln(conout, "\r\nSesi SSH selesai.")
			writeTerminalStatus(statusPath, "done", "Sesi SSH selesai.")
			return 0
		}
		writeLog(fmt.Sprintf("Terminal percobaan %s gagal sesudah %s: %s", at.label, elapsed.Round(time.Millisecond), lastFailure.msg))
		if lastFailure.fatal {
			break
		}
	}

	msg := lastFailure.msg
	if msg == "" {
		msg = "Terminal SSH gagal masuk. Periksa STB menyala, alamat Lokal/Jauh, dan password SSH."
	}
	fmt.Fprintf(conout, "\r\nTerminal gagal masuk: %s\r\n", msg)
	writeTerminalStatus(statusPath, "failed", msg)
	waitEnter(conin, conout)
	return 1
}

// runSSHInConsole menjalankan ssh dengan stdin/stdout konsol asli.
// Stderr disalin langsung ke konsol dan ekornya ditampung untuk
// klasifikasi sebab; password tidak pernah masuk tampungan ini.
func runSSHInConsole(ssh string, args []string, conin, conout *os.File) (error, string) {
	cmd := exec.Command(ssh, args...)
	cmd.Stdin = conin
	cmd.Stdout = conout
	cmd.Env = os.Environ() // SSH_ASKPASS + password dari jembatan
	pr, pw, err := os.Pipe()
	if err != nil {
		cmd.Stderr = conout
		return cmd.Run(), ""
	}
	cmd.Stderr = pw
	var tail strings.Builder
	done := make(chan struct{})
	go func() {
		defer close(done)
		buf := make([]byte, 4096)
		for {
			n, rerr := pr.Read(buf)
			if n > 0 {
				_, _ = conout.Write(buf[:n])
				tail.Write(buf[:n])
				if tail.Len() > 8192 {
					s := tail.String()
					tail.Reset()
					tail.WriteString(s[len(s)-8192:])
				}
			}
			if rerr != nil {
				if rerr != io.EOF {
					// Abaikan: tampungan sebab tetap dipakai.
				}
				return
			}
		}
	}()
	runErr := cmd.Run()
	_ = pw.Close()
	<-done
	_ = pr.Close()
	return runErr, tail.String()
}

func waitEnter(conin, conout *os.File) {
	fmt.Fprint(conout, "Tekan Enter untuk menutup. ")
	_, _ = bufio.NewReader(conin).ReadString('\n')
}
