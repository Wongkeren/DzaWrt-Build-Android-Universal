//go:build windows

package main

// Shortcut .lnk lewat COM IShellLinkW langsung: tanpa PowerShell sama
// sekali di seluruh aplikasi (jembatan, shortcut, diagnosa, cleanup).

import (
	"syscall"
	"unsafe"
)

type guid struct {
	Data1 uint32
	Data2 uint16
	Data3 uint16
	Data4 [8]byte
}

var (
	clsidShellLink  = guid{0x00021401, 0x0000, 0x0000, [8]byte{0xC0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x46}}
	iidIShellLinkW  = guid{0x000214F9, 0x0000, 0x0000, [8]byte{0xC0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x46}}
	iidIPersistFile = guid{0x0000010B, 0x0000, 0x0000, [8]byte{0xC0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x46}}
)

type comVtbl struct{ f [21]uintptr }
type comObj struct{ v *comVtbl }

func comCall(obj *comObj, vtableIndex int, args ...uintptr) uintptr {
	all := append([]uintptr{uintptr(unsafe.Pointer(obj))}, args...)
	r, _, _ := syscall.SyscallN(obj.v.f[vtableIndex], all...)
	return r
}

func utf16(s string) uintptr {
	p, _ := syscall.UTF16PtrFromString(s)
	return uintptr(unsafe.Pointer(p))
}

// createShortcut: tulis berkas .lnk (target, argumen, folder kerja, ikon).
func createShortcut(link, target, args, workdir, icon string) bool {
	ole32 := syscall.NewLazyDLL("ole32.dll")
	coInit := ole32.NewProc("CoInitializeEx")
	coCreate := ole32.NewProc("CoCreateInstance")
	coUninit := ole32.NewProc("CoUninitialize")
	if r, _, _ := coInit.Call(0, 0x2); int32(r) < 0 { // COINIT_APARTMENTTHREADED
		return false
	}
	defer coUninit.Call()
	var linkObj *comObj
	r, _, _ := coCreate.Call(
		uintptr(unsafe.Pointer(&clsidShellLink)), 0, 1, // CLSCTX_INPROC_SERVER
		uintptr(unsafe.Pointer(&iidIShellLinkW)),
		uintptr(unsafe.Pointer(&linkObj)))
	if int32(r) < 0 || linkObj == nil {
		return false
	}
	defer comCall(linkObj, 2) // Release
	// IShellLinkW: SetPath=20 SetArguments=11 SetWorkingDirectory=9
	// SetDescription=7 SetIconLocation=17
	comCall(linkObj, 20, utf16(target))
	if args != "" {
		comCall(linkObj, 11, utf16(args))
	}
	if workdir != "" {
		comCall(linkObj, 9, utf16(workdir))
	}
	comCall(linkObj, 7, utf16("JarvisWrt PC v"+version+" - dashboard desktop remot STB OpenWrt, Lokal (LAN) atau Jauh (Tailscale)"))
	if icon != "" {
		comCall(linkObj, 17, utf16(icon), 0)
	}
	var persist *comObj
	r = comCall(linkObj, 0, uintptr(unsafe.Pointer(&iidIPersistFile)), uintptr(unsafe.Pointer(&persist))) // QueryInterface
	if int32(r) < 0 || persist == nil {
		return false
	}
	defer comCall(persist, 2)               // Release
	r = comCall(persist, 6, utf16(link), 1) // IPersistFile::Save(path, TRUE)
	return int32(r) >= 0
}
