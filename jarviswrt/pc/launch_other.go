//go:build !windows

package main

import "os/exec"

func hideWindow(cmd *exec.Cmd)       {}
func noConsoleWindow(cmd *exec.Cmd)  {}
func newConsoleWindow(cmd *exec.Cmd) {}
