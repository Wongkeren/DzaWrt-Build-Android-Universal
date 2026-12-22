//go:build !windows

package main

import "fmt"

// Stub non-Windows (uji sandbox): terminal konsol hanya di Windows.
func runTerminalHelper() int {
	fmt.Println("Terminal JarvisWrt PC hanya jalan di Windows.")
	return 1
}
