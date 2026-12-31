package main

import (
	"crypto/sha256"
	"errors"
	"fmt"
	"io"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strings"
	"sync"
	"time"

	wr "github.com/wailsapp/wails/v2/pkg/runtime"
)

var externalOpenMu sync.Mutex

// OpenExternal caches the file under its original name and opens it with the
// operating system's default application.
func (a *App) OpenExternal(id, name string, size int64, modified string) error {
	if !externalOpenMu.TryLock() {
		return errors.New("正在准备另一个文件，请稍候")
	}
	defer externalOpenMu.Unlock()
	offline, err := a.local(id)
	if err != nil {
		return err
	}
	scope := a.Scope()
	cache, err := os.UserCacheDir()
	if err != nil {
		return errors.New("无法创建缓存目录")
	}
	base := filepath.Join(cache, service, "open")
	if err = os.MkdirAll(base, 0700); err != nil {
		return errors.New("无法创建缓存目录")
	}
	if entries, e := os.ReadDir(base); e == nil {
		for _, entry := range entries {
			if info, e := entry.Info(); e == nil && time.Since(info.ModTime()) > 24*time.Hour {
				os.RemoveAll(filepath.Join(base, entry.Name()))
			}
		}
	}
	name = safeName(name)
	ext := strings.ToLower(filepath.Ext(name))
	dangerous := map[string]bool{
		".exe": true, ".msi": true, ".bat": true, ".cmd": true, ".com": true,
		".ps1": true, ".vbs": true, ".vbe": true, ".js": true, ".jse": true,
		".wsf": true, ".scr": true, ".sh": true, ".bash": true, ".app": true,
		".command": true, ".pkg": true, ".dmg": true, ".appimage": true,
		".desktop": true, ".run": true, ".lnk": true, ".jar": true, ".deb": true, ".rpm": true,
	}
	if dangerous[ext] {
		answer, e := wr.MessageDialog(a.ctx, wr.MessageDialogOptions{
			Type: wr.QuestionDialog, Title: "打开文件",
			Message: "「" + name + "」可能是程序或安装包，确定用系统默认应用打开吗？",
			Buttons: []string{"Yes", "No"}, DefaultButton: "No", CancelButton: "No",
		})
		if e != nil {
			return e
		}
		if answer != "Yes" {
			return nil
		}
	}
	key := sha256.Sum256([]byte(fmt.Sprintf("%s:%s:%s:%d:%s", scope, id, name, size, modified)))
	folder := filepath.Join(base, fmt.Sprintf("%x", key[:16]))
	if err = os.MkdirAll(folder, 0700); err != nil {
		return errors.New("无法创建缓存目录")
	}
	dest := filepath.Join(folder, name)
	if info, e := os.Lstat(dest); e != nil || !info.Mode().IsRegular() {
		tmp, e := os.CreateTemp(folder, "incoming-")
		if e != nil {
			return errors.New("无法创建临时文件")
		}
		defer os.Remove(tmp.Name())
		defer tmp.Close()
		if info, e := os.Stat(offline); e == nil && info.Mode().IsRegular() {
			src, e := os.Open(offline)
			if e != nil {
				return e
			}
			_, e = io.Copy(tmp, src)
			src.Close()
			if e != nil {
				return errors.New("无法读取离线副本")
			}
		} else {
			src, e := a.signedURL(id)
			if e != nil {
				return e
			}
			cfg := a.Folders()
			if e = retrieve(a.ctx, src, tmp, &meter{}, cfg.Threads, cfg.Retries, size); e != nil {
				return e
			}
		}
		if e = tmp.Close(); e != nil {
			return e
		}
		if a.Scope() != scope {
			return errors.New("登录状态已改变")
		}
		if e = os.Rename(tmp.Name(), dest); e != nil {
			return e
		}
	}
	return launchDefault(dest)
}

func launchDefault(path string) error {
	var cmd *exec.Cmd
	switch runtime.GOOS {
	case "windows":
		cmd = exec.Command("rundll32", "url.dll,FileProtocolHandler", path)
	case "darwin":
		cmd = exec.Command("open", path)
	default:
		cmd = exec.Command("xdg-open", path)
	}
	if err := cmd.Start(); err != nil {
		return errors.New("无法调用系统默认应用")
	}
	done := make(chan error, 1)
	go func() { done <- cmd.Wait() }()
	select {
	case err := <-done:
		if err != nil {
			return errors.New("没有可用的系统默认应用，或打开失败")
		}
	case <-time.After(2 * time.Second):
		// Some openers remain attached to the application they started.
	}
	return nil
}
