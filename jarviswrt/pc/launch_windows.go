//go:build windows

package main

import (
	"os/exec"
	"syscall"
)

// hideWindow: proses anak konsol (ssh/netstat/taskkill/tasklist/reg)
// tanpa jendela CMD sama sekali, tidak berkedip.
func hideWindow(cmd *exec.Cmd) {
	cmd.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: 0x08000000} // CREATE_NO_WINDOW
}

// noConsoleWindow: aplikasi GUI anak (Edge/browser/notepad) tanpa
// konsol, tapi jendela GUI-nya tetap tampil normal.
func noConsoleWindow(cmd *exec.Cmd) {
	cmd.SysProcAttr = &syscall.SysProcAttr{CreationFlags: 0x08000000} // CREATE_NO_WINDOW
}

// newConsoleWindow: khusus Terminal SSH yang memang diminta pengguna:
// satu jendela konsol ssh langsung, tanpa cmd /c start perantara
// yang berkedip dulu.
func newConsoleWindow(cmd *exec.Cmd) {
	cmd.SysProcAttr = &syscall.SysProcAttr{CreationFlags: 0x00000010} // CREATE_NEW_CONSOLE
}
