package main

import (
	"errors"
	"fmt"
	wr "github.com/wailsapp/wails/v2/pkg/runtime"
	"io"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"
)

func safeName(name string) string {
	n := filepath.Base(strings.ReplaceAll(name, "\\", "/"))
	if !filepath.IsLocal(n) || n == "." || strings.ContainsAny(n, ":\x00") {
		return "download.bin"
	}
	return n
}
func (a *App) Download(id, name string) error {
	dest, e := wr.SaveFileDialog(a.ctx, wr.SaveDialogOptions{Title: "保存文件", DefaultFilename: safeName(name)})
	if dest == "" {
		return errors.New("已取消保存")
	}
	if e != nil {
		return e
	}
	out, e := os.OpenFile(dest, os.O_CREATE|os.O_EXCL|os.O_WRONLY, 0600)
	if e != nil {
		return errors.New("请选一个未占用的文件名")
	}
	done := false
	defer func() {
		out.Close()
		if !done {
			os.Remove(dest)
		}
	}()
	r, e := a.api("file/download", Obj{"file_id": id})
	if e != nil {
		return e
	}
	u, e := url.Parse(str(r, "download_url"))
	if e != nil || u.Scheme != "https" || u.User != nil {
		return errors.New("下载地址无效")
	}
	dl := http.Client{Timeout: 6 * time.Hour, CheckRedirect: func(req *http.Request, via []*http.Request) error {
		if len(via) > 6 || req.URL.Scheme != "https" || req.URL.User != nil {
			return errors.New("跳转失败")
		}
		return nil
	}}
	req, _ := http.NewRequestWithContext(a.ctx, "GET", u.String(), nil)
	resp, e := dl.Do(req)
	if e != nil {
		return errors.New("下载连接失败")
	}
	defer resp.Body.Close()
	if resp.StatusCode != 200 {
		return fmt.Errorf("下载失败 HTTP %d", resp.StatusCode)
	}
	if _, e = io.Copy(out, resp.Body); e != nil {
		return errors.New("下载未完成")
	}
	if e = out.Close(); e != nil {
		return e
	}
	done = true
	return nil
}

func (a *App) Upload(dir string) ([]string, error) {
	paths, e := wr.OpenMultipleFilesDialog(a.ctx, wr.OpenDialogOptions{Title: "选择上传文件"})
	if e != nil {
		return nil, e
	}
	results := make([]string, len(paths))
	var wg sync.WaitGroup
	limit := make(chan struct{}, 3)
	for i, path := range paths {
		limit <- struct{}{}
		wg.Add(1)
		go func() {
			defer func() { <-limit; wg.Done() }()
			name := filepath.Base(path)
			results[i] = name
			if err := a.uploadOne(dir, path); err != nil {
				results[i] = "失败 · " + name
			}
		}()
	}
	wg.Wait()
	return results, nil
}
func (a *App) uploadOne(dir, path string) error {
	f, e := os.Open(path)
	if e != nil {
		return e
	}
	defer f.Close()
	stat, e := f.Stat()
	if e != nil || !stat.Mode().IsRegular() {
		return errors.New("文件不可读")
	}
	r, e := a.api("file/upload", Obj{"parent_dir_id": dir, "file_name": stat.Name(), "file_size": stat.Size(), "conflict_resolution_strategy": "rename", "is_multipart": false})
	if e != nil || r["is_quick_upload"] == true {
		return e
	}
	domain := strings.TrimPrefix(str(r, "domain"), "https://")
	u, e := url.Parse("https://" + domain + str(r, "path"))
	if e != nil || u.User != nil || !strings.HasPrefix(str(r, "path"), "/") {
		return errors.New("上传地址错误")
	}
	h := strings.ToLower(u.Hostname())
	if !(strings.HasSuffix(h, ".myqcloud.com") || strings.HasSuffix(h, ".tencentcos.cn") || strings.HasSuffix(h, ".data-tencentsmh.com")) {
		return errors.New("存储地址错误")
	}
	req, e := http.NewRequestWithContext(a.ctx, "PUT", u.String(), f)
	if e != nil {
		return e
	}
	req.ContentLength = stat.Size()
	if stat.Size() == 0 {
		req.Body = http.NoBody
	}
	headers, _ := r["headers"].(Obj)
	for k := range headers {
		key := strings.ToLower(k)
		if key == "authorization" || key == "content-type" || key == "content-md5" || strings.HasPrefix(key, "x-cos-") {
			req.Header.Set(k, str(headers, k))
		}
	}
	put := http.Client{Timeout: 6 * time.Hour, CheckRedirect: client.CheckRedirect}
	resp, e := put.Do(req)
	if e != nil {
		return e
	}
	resp.Body.Close()
	if resp.StatusCode/100 != 2 {
		return errors.New("上传失败")
	}
	_, e = a.api("file/upload/complete", Obj{"task_id": r["task_id"], "confirm_key": r["confirm_key"]})
	return e
}
