package main

import (
	"archive/zip"
	"crypto/sha256"
	"errors"
	"fmt"
	"io"
	"net/url"
	"os"
	"path/filepath"
	"strings"

	wr "github.com/wailsapp/wails/v2/pkg/runtime"
)

func (a *App) Scope() string {
	a.mu.Lock()
	defer a.mu.Unlock()
	if a.ticket == "" {
		return ""
	}
	return fmt.Sprintf("%x", sha256.Sum256([]byte("local:"+a.ticket)))[:24]
}
func (a *App) local(id string) (string, error) {
	scope := a.Scope()
	if scope == "" || id == "" || configFile() == "" {
		return "", errors.New("本地目录不可用")
	}
	folder := filepath.Join(filepath.Dir(configFile()), "offline", scope)
	return filepath.Join(folder, fmt.Sprintf("%x", sha256.Sum256([]byte(id)))), os.MkdirAll(folder, 0700)
}
func (a *App) SaveOffline(id string, size int64, remove bool) error {
	dest, e := a.local(id)
	if e != nil {
		return e
	}
	if remove {
		if e = os.Remove(dest); os.IsNotExist(e) {
			return nil
		}
		return e
	}
	file, e := os.CreateTemp(filepath.Dir(dest), "incoming-")
	if e != nil {
		return e
	}
	defer os.Remove(file.Name())
	defer file.Close()
	r, e := a.api("file/download", Obj{"file_id": id})
	if e != nil {
		return e
	}
	u, e := url.Parse(str(r, "download_url"))
	if e != nil || u.Scheme != "https" || u.User != nil || u.Hostname() == "" {
		return errors.New("下载链接无效")
	}
	cfg := a.Folders()
	if e = retrieve(a.ctx, u.String(), file, &meter{}, cfg.Threads, cfg.Retries, size); e != nil {
		return e
	}
	if e = file.Close(); e != nil {
		return e
	}
	return os.Rename(file.Name(), dest)
}

const zipLimit = 128 << 20

func (a *App) Archive(id string, index int, dest string) ([]Obj, error) {
	path, e := a.local(id)
	if e != nil {
		return nil, e
	}
	f, e := zip.OpenReader(path)
	if e != nil {
		return nil, errors.New("ZIP 不可读或已损坏")
	}
	defer f.Close()
	if len(f.File) > 3000 {
		return nil, errors.New("压缩包超过 3000 项")
	}
	if index < 0 {
		items := []Obj{}
		for n, z := range f.File {
			if z.Mode().IsRegular() {
				items = append(items, Obj{"name": z.Name, "size": z.UncompressedSize64, "index": n})
			}
		}
		return items, nil
	}
	if index >= len(f.File) {
		return nil, errors.New("条目不存在")
	}
	z := f.File[index]
	name := filepath.Base(strings.ReplaceAll(z.Name, "\\", "/"))
	if !z.Mode().IsRegular() || z.UncompressedSize64 > zipLimit || !filepath.IsLocal(name) || name == "." || strings.Contains(name, ":") {
		return nil, errors.New("无效条目或超过 128 MB")
	}
	src, e := z.Open()
	if e != nil {
		return nil, e
	}
	defer src.Close()
	tmp, e := os.MkdirTemp("", "tdrive-zip-")
	if e != nil {
		return nil, e
	}
	defer os.RemoveAll(tmp)
	dst := filepath.Join(tmp, name)
	out, e := os.OpenFile(dst, os.O_CREATE|os.O_EXCL|os.O_WRONLY, 0600)
	if e != nil {
		return nil, e
	}
	n, e := io.Copy(out, io.LimitReader(src, zipLimit+1))
	ce := out.Close()
	if e != nil || ce != nil || n != int64(z.UncompressedSize64) {
		return nil, errors.New("ZIP 校验失败")
	}
	return nil, a.uploadOne(dest, dst)
}
func (a *App) FolderUpload(dest string) ([]string, error) {
	folder, e := wr.OpenDirectoryDialog(a.ctx, wr.OpenDialogOptions{Title: "选择上传文件夹"})
	if e != nil || folder == "" {
		return nil, e
	}
	return a.UploadDrop(dest, []string{folder})
}
func (a *App) UploadDrop(dest string, paths []string) ([]string, error) {
	if len(paths) == 0 {
		return nil, nil
	}
	answer, e := wr.MessageDialog(a.ctx, wr.MessageDialogOptions{Type: wr.QuestionDialog, Title: "确认上传", Message: fmt.Sprintf("上传 %d 个项目及其子文件到当前云端目录？\n%s", len(paths), strings.Join(paths, "\n")), Buttons: []string{"Yes", "No"}, DefaultButton: "No", CancelButton: "No"})
	if e != nil || answer != "Yes" {
		return nil, e
	}
	result := []string{}
	for _, p := range paths {
		stat, e := os.Lstat(p)
		if e != nil || !filepath.IsAbs(p) || stat.Mode()&os.ModeSymlink != 0 {
			return result, errors.New("跳过无效路径或符号链接")
		}
		if stat.IsDir() {
			r, e := a.api("dir/create", Obj{"parent_id": dest, "name": stat.Name()})
			if e != nil {
				return result, e
			}
			child, _ := r["dir"].(Obj)
			id := str(child, "file_id")
			if id == "" {
				return result, errors.New("目标目录创建失败")
			}
			if e = a.walk(p, id, &result); e != nil {
				return result, e
			}
		} else if stat.Mode().IsRegular() {
			if e = a.uploadOne(dest, p); e != nil {
				return result, e
			}
			result = append(result, stat.Name())
		}
	}
	return result, nil
}
func (a *App) AutoBackup() ([]string, error) {
	src := a.Folders().Sync
	if !filepath.IsAbs(src) {
		return nil, errors.New("请设置备份源")
	}
	info, e := os.Lstat(src)
	if e != nil || !info.IsDir() {
		return nil, errors.New("同步源失效")
	}
	result := []string{}
	e = a.walk(src, "", &result)
	return result, e
}
