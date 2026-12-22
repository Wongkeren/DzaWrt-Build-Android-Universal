//go:build !windows

package main

// Stub non-Windows (uji sandbox): jendela aplikasi hanya di Windows.
func openAppWindow(url string, watch func(closeWindow func())) bool     { return false }
func openEdgeAppWindow(url string, watch func(closeWindow func())) bool { return false }
func hideOwnConsole()                                                   {}
func acquireSingleInstance() bool                                       { return true }

func createShortcut(link, target, args, workdir, icon string) bool { return false }

func messageBox(title, text string) {}
