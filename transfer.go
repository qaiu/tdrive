package main

import (
	"errors"
	"fmt"
	wr "github.com/wailsapp/wails/v2/pkg/runtime"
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
func (a *App) Download(id, name string, expected int64) error {
	var dest string
	var e error
	cfg := a.Folders()
	if !filepath.IsAbs(cfg.Down) {
		return errors.New("请重新选择下载目录")
	}
	if folder := cfg.Down; !cfg.Ask {
		base := safeName(name)
		ext := filepath.Ext(base)
		dest = filepath.Join(folder, base)
		for i := 1; i < 10000; i++ {
			if _, err := os.Lstat(dest); os.IsNotExist(err) {
				break
			} else if err != nil {
				return err
			}
			dest = filepath.Join(folder, fmt.Sprintf("%s (%d)%s", strings.TrimSuffix(base, ext), i, ext))
		}
	} else {
		dest, e = wr.SaveFileDialog(a.ctx, wr.SaveDialogOptions{Title: "保存文件", DefaultDirectory: cfg.Down, DefaultFilename: safeName(name)})
	}
	if dest == "" {
		return errors.New("已取消保存")
	}
	if e != nil {
		return e
	}
	return a.enqueue(id, name, dest, expected)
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
	job := a.newUpload(stat.Name(), stat.Size())
	e = a.resumableUpload(dir, path, f, stat, job)
	if e != nil && a.cancelledUpload(job) {
		e = errUploadCancelled
		a.setUpload(job, "已取消", nil)
	} else if e != nil {
		a.setUpload(job, "失败", e)
	} else {
		a.ups.Lock()
		job.Bytes = job.Total
		a.ups.Unlock()
		a.setUpload(job, "已完成", nil)
	}
	return e
}
func (a *App) sendUpload(dir string, f *os.File, stat os.FileInfo, job *UploadJob) error {
	if e := a.waitUpload(job, nil); e != nil {
		return e
	}
	a.setUpload(job, "传输中", nil)
	r, e := a.api("file/upload", Obj{"parent_dir_id": dir, "file_name": stat.Name(), "file_size": stat.Size(), "conflict_resolution_strategy": "rename", "is_multipart": false})
	if e != nil || r["is_quick_upload"] == true {
		if e == nil {
			a.setUpload(job, "处理中", nil)
		}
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
	if e := a.waitUpload(job, nil); e != nil {
		return e
	}
	body := &countingReader{src: f, a: a, j: job}
	ctx, cancel := a.beginUploadPut(job)
	defer cancel()
	defer func() {
		a.ups.Lock()
		body.abandoned = true
		job.ctl.abort = nil
		job.ctl.signal()
		a.ups.Unlock()
	}()
	req, e := http.NewRequestWithContext(ctx, "PUT", u.String(), body)
	if e != nil {
		return e
	}
	req.ContentLength = stat.Size()
	if stat.Size() == 0 {
		req.Body = http.NoBody
	} else {
		// Let the transport close the file itself on failure; never replay the body.
		req.GetBody = nil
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
		return uploadPutError{e}
	}
	resp.Body.Close()
	if resp.StatusCode/100 != 2 {
		return uploadPutError{errors.New("上传失败")}
	}
	if a.cancelledUpload(job) {
		return errUploadCancelled
	}
	a.setUpload(job, "处理中", nil)
	_, e = a.api("file/upload/complete", Obj{"task_id": r["task_id"], "confirm_key": r["confirm_key"]})
	return e
}
