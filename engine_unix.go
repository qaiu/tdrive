//go:build !windows

package main

import (
	"github.com/ebitengine/purego"
	"os"
	"os/exec"
	"runtime"
)

func loadMPV(path string) (uintptr, error) {
	return purego.Dlopen(path, purego.RTLD_NOW|purego.RTLD_LOCAL)
}
func prepareProcess(cmd *exec.Cmd) {
	if _, e := os.Stat(enginePath("lib")); runtime.GOOS == "linux" && e == nil {
		cmd.Env = append(os.Environ(), "LD_LIBRARY_PATH="+enginePath("lib"))
	}
}
