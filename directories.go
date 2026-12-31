package main

import (
	"encoding/json"
	"errors"
	"fmt"
	wr "github.com/wailsapp/wails/v2/pkg/runtime"
	"os"
	"path/filepath"
	"strings"
)

type Directories struct {
	Concurrent int    `json:"concurrent"`
	Rate       int    `json:"rate"`
	Builtin    bool   `json:"builtin"`
	Threads    int    `json:"threads"`
	Retries    int    `json:"retries"`
	Ask        bool   `json:"ask"`
	Sync       string `json:"sync"`
	Down       string `json:"down"`
}

func configFile() string {
	p, e := os.UserConfigDir()
	if e != nil {
		return ""
	}
	return filepath.Join(p, service, "folders.json")
}
func (a *App) Folders() Directories {
	f := Directories{Threads: 4, Retries: 2}
	b, e := os.ReadFile(configFile())
	if e == nil {
		json.Unmarshal(b, &f)
	}
	if f.Concurrent < 1 || f.Concurrent > 6 {
		f.Concurrent = 3
	}
	if f.Rate < 0 || f.Rate > 1048576 {
		f.Rate = 0
	}
	if f.Threads < 1 || f.Threads > 16 {
		f.Threads = 4
	}
	if f.Retries < 0 || f.Retries > 5 {
		f.Retries = 2
	}
	if f.Down == "" {
		f.Down = defaultDir()
	}
	return f
}
func defaultDir() string {
	path := systemDownloads()
	if !filepath.IsAbs(path) {
		home, _ := os.UserHomeDir()
		path = filepath.Join(home, "Downloads")
	}
	if filepath.IsAbs(path) && os.MkdirAll(path, 0700) == nil {
		return path
	}
	home, _ := os.UserHomeDir()
	return home
}
func (a *App) DownloadOptions(threads, retries int, ask bool) (Directories, error) {
	f := a.Folders()
	if threads < 1 || threads > 16 || retries < 0 || retries > 5 {
		return f, errors.New("配置值无效")
	}
	f.Threads = threads
	f.Retries = retries
	f.Ask = ask
	return store(f)
}
func (a *App) ChooseFolder(key string) (Directories, error) {
	f := a.Folders()
	if key == "resetDirs" {
		f.Sync = ""
		f.Down = defaultDir()
	} else {
		if key != "selectSync" && key != "selectDown" {
			return f, errors.New("未知设置")
		}
		path, e := wr.OpenDirectoryDialog(a.ctx, wr.OpenDialogOptions{Title: "选择文件夹", DefaultDirectory: defaultDir()})
		if e != nil || path == "" {
			return f, e
		}
		if key == "selectSync" {
			f.Sync = path
		} else {
			f.Down = path
		}
	}
	return store(f)
}
func store(f Directories) (Directories, error) {
	p := configFile()
	if p == "" {
		return f, errors.New("无配置目录")
	}
	if err := os.MkdirAll(filepath.Dir(p), 0700); err != nil {
		return f, err
	}
	b, _ := json.Marshal(f)
	return f, os.WriteFile(p, b, 0600)
}
func (a *App) SyncFolder(dest, label string) ([]string, error) {
	src := a.Folders().Sync
	if !filepath.IsAbs(src) {
		return nil, errors.New("请先选择同步目录")
	}
	info, err := os.Lstat(src)
	if err != nil || !info.IsDir() {
		return nil, errors.New("同步目录不可用")
	}
	answer, err := wr.MessageDialog(a.ctx, wr.MessageDialogOptions{Type: wr.QuestionDialog, Title: "确认单向同步", Message: fmt.Sprintf("上传 %s 和子目录中的文件至网盘 %s？同名同大小跳过，不同大小另存副本。不删除文件。", src, label), Buttons: []string{"Yes", "No"}, DefaultButton: "No", CancelButton: "No"})
	if err != nil || answer != "Yes" {
		return nil, err
	}
	result := []string{}
	err = a.walk(src, dest, &result)
	return result, err
}
func sameSize(f Obj, size int64) bool {
	return f != nil && fmt.Sprint(f["size"]) == fmt.Sprint(size)
}
func (a *App) walk(src, dest string, result *[]string) error {
	entries, err := os.ReadDir(src)
	if err != nil {
		return err
	}
	rows, err := a.List(dest)
	if err != nil {
		return err
	}
	names := map[string]Obj{}
	for _, f := range rows {
		names[str(f, "name")] = f
	}
	for _, item := range entries {
		if err := a.ctx.Err(); err != nil {
			return err
		}
		name := item.Name()
		path := filepath.Join(src, name)
		if item.Type()&os.ModeSymlink != 0 || strings.HasPrefix(name, ".") {
			continue
		}
		f := names[name]
		folder := f != nil && (f["file_type"] == nil || fmt.Sprint(f["file_type"]) == "0")
		if item.IsDir() {
			if f == nil {
				r, e := a.api("dir/create", Obj{"parent_id": dest, "name": name})
				if e != nil {
					return e
				}
				f, _ = r["dir"].(Obj)
			} else if !folder {
				*result = append(*result, "失败 · "+name)
				continue
			}
			id := str(f, "file_id")
			if id == "" {
				return errors.New("目录创建失败")
			}
			if e := a.walk(path, id, result); e != nil {
				return e
			}
		} else if info, e := item.Info(); e != nil {
			*result = append(*result, "失败 · "+name)
		} else if info.Mode().IsRegular() && (folder || !sameSize(f, info.Size())) {
			if a.uploadOne(dest, path) != nil {
				name = "失败 · " + name
			}
			*result = append(*result, name)
		}
	}
	return nil
}
func (a *App) EngineOptions(concurrent, rate int, builtin bool) (Directories, error) {
	f := a.Folders()
	if concurrent < 1 || concurrent > 6 || rate < 0 || rate > 1048576 {
		return f, errors.New("配置值无效")
	}
	f.Concurrent = concurrent
	f.Rate = rate
	f.Builtin = builtin
	return store(f)
}
