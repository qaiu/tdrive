package main

import "golang.org/x/sys/windows"

func systemDownloads() string {
	dir, _ := windows.KnownFolderPath(windows.FOLDERID_Downloads, 0)
	return dir
}
