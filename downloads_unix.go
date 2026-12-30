//go:build !windows

package main

import (
	"os"
	"path/filepath"
	"strings"
)

func systemDownloads() string {
	home, _ := os.UserHomeDir()
	if config, e := os.UserConfigDir(); e == nil {
		data, _ := os.ReadFile(filepath.Join(config, "user-dirs.dirs"))
		for _, line := range strings.Split(string(data), "\n") {
			if dir, ok := strings.CutPrefix(line, "XDG_DOWNLOAD_DIR="); ok {
				path := strings.ReplaceAll(strings.Trim(dir, "\""), "$HOME", home)
				if filepath.IsAbs(path) {
					return path
				}
			}
		}
	}
	return filepath.Join(home, "Downloads")
}
