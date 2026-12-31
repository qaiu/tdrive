package main

import (
	"bufio"
	"context"
	"crypto/rand"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"runtime"
	"strconv"
	"strings"
	"sync"
	"time"
)

type DownloadJob struct {
	Key       string `json:"key"`
	ID        string `json:"id"`
	Name      string `json:"name"`
	Path      string `json:"path"`
	State     string `json:"state"`
	Engine    string `json:"engine"`
	Total     int64  `json:"total"`
	Bytes     int64  `json:"bytes"`
	Speed     int64  `json:"speed"`
	Workers   int    `json:"workers"`
	Limit     int    `json:"limit"`
	Validator string `json:"validator,omitempty"`
}
type queue struct {
	sync.Mutex
	file    string
	jobs    []*DownloadJob
	workers map[string]context.CancelFunc
	wg      sync.WaitGroup
	closing bool
}

func (q *queue) save() {
	if q.file == "" {
		return
	}
	if os.MkdirAll(filepath.Dir(q.file), 0700) != nil {
		return
	}
	data, _ := json.Marshal(q.jobs)
	if os.WriteFile(q.file+".tmp", data, 0600) == nil {
		os.Rename(q.file+".tmp", q.file)
	}
}
func (q *queue) load(scope string) {
	if q.file != "" || scope == "" || configFile() == "" {
		return
	}
	q.file = filepath.Join(filepath.Dir(configFile()), "queue-"+scope+".json")
	q.workers = map[string]context.CancelFunc{}
	data, _ := os.ReadFile(q.file)
	var jobs []*DownloadJob
	if json.Unmarshal(data, &jobs) != nil {
		return
	}
	for _, j := range jobs {
		if j == nil || len(j.Key) != 32 || !filepath.IsLocal(j.Key) || !filepath.IsAbs(j.Path) || filepath.Base(j.Key) != j.Key || strings.ContainsAny(j.Key, "./\\") {
			continue
		}
		if j.State != "已完成" && j.State != "已取消" {
			j.State = "已暂停"
		}
		j.Speed = 0
		j.Workers = 0
		q.jobs = append(q.jobs, j)
	}
}
func (q *queue) stop() {
	q.Lock()
	q.closing = true
	for _, cancel := range q.workers {
		cancel()
	}
	q.Unlock()
	q.wg.Wait()
	q.Lock()
	q.save()
	q.jobs = nil
	q.file = ""
	q.closing = false
	q.Unlock()
}
func (a *App) Downloads() []DownloadJob {
	q := &a.queue
	q.Lock()
	defer q.Unlock()
	q.load(a.Scope())
	rows := []DownloadJob{}
	for i := len(q.jobs) - 1; i >= 0; i-- {
		row := *q.jobs[i]
		row.Validator = ""
		rows = append(rows, row)
	}
	return rows
}
func (j *DownloadJob) partial() string {
	return filepath.Join(filepath.Dir(j.Path), ".tdrive-"+j.Key+".part")
}
func cleanPart(file string) {
	os.Remove(file)
	os.Remove(file + ".aria2")
	os.Remove(file + ".resume")
	os.Remove(file + ".resume.tmp")
}
func (a *App) ChangeDownload(key, action string, limit int) error {
	q := &a.queue
	q.Lock()
	defer q.Unlock()
	for _, j := range q.jobs {
		if j.Key != key && key != "*" {
			continue
		}
		if j.State == "已完成" || j.State == "已取消" {
			continue
		}
		switch action {
		case "pause", "cancel":
			if action == "cancel" {
				j.State = "已取消"
			} else {
				j.State = "已暂停"
			}
			if cancel := q.workers[j.Key]; cancel != nil {
				cancel()
			} else if action == "cancel" {
				cleanPart(j.partial())
			}
		case "resume":
			if q.workers[j.Key] == nil {
				j.State = "等待中"
			} else if j.State == "已暂停" {
				// The previous worker is still stopping; start again once it exits.
				j.State = "等待中"
			}
		case "limit":
			if limit < 0 || limit > 1048576 {
				return errors.New("限速超出范围")
			}
			j.Limit = limit
			if cancel := q.workers[j.Key]; cancel != nil {
				j.State = "等待中"
				cancel()
			}
		default:
			return errors.New("未知操作")
		}
	}
	q.save()
	a.startQueued()
	return nil
}

// Caller owns the queue mutex. No credentials or signed URLs are persisted.
func (a *App) startQueued() {
	q := &a.queue
	if q.closing {
		return
	}
	cfg := a.Folders()
	for _, j := range q.jobs {
		if len(q.workers) >= cfg.Concurrent {
			return
		}
		if j.State != "等待中" || q.workers[j.Key] != nil {
			continue
		}
		ctx, cancel := context.WithCancel(a.ctx)
		q.workers[j.Key] = cancel
		j.State = "传输中"
		q.wg.Add(1)
		go func(job *DownloadJob, snapshot DownloadJob) {
			defer q.wg.Done()
			defer cancel()
			err := a.transfer(ctx, job, snapshot, cfg)
			q.Lock()
			defer q.Unlock()
			delete(q.workers, job.Key)
			job.Speed = 0
			job.Workers = 0
			if err == nil {
				job.State = "已完成"
				job.Bytes = job.Total
			} else if job.State == "已取消" {
				cleanPart(job.partial())
			} else if job.State == "传输中" {
				if ctx.Err() != nil {
					job.State = "已暂停"
				} else {
					job.State = "失败 · " + err.Error()
				}
			}
			q.save()
			a.startQueued()
		}(j, *j)
	}
}
func (a *App) enqueue(id, name, dest string, total int64) error {
	if id == "" || total < 0 || !filepath.IsAbs(dest) {
		return errors.New("无效的下载任务")
	}
	q := &a.queue
	q.Lock()
	defer q.Unlock()
	q.load(a.Scope())
	if q.file == "" || q.closing {
		return errors.New("请先登录")
	}
	base := dest
	ext := filepath.Ext(dest)
	for i := 1; ; i++ {
		taken := false
		for _, j := range q.jobs {
			if strings.EqualFold(j.Path, dest) && j.State != "已取消" && j.State != "已完成" {
				taken = true
				break
			}
		}
		if _, e := os.Lstat(dest); os.IsNotExist(e) && !taken {
			break
		} else if e != nil && !os.IsNotExist(e) {
			return e
		}
		if i > 9999 {
			return errors.New("目标文件名冲突")
		}
		dest = fmt.Sprintf("%s (%d)%s", strings.TrimSuffix(base, ext), i, ext)
	}
	var nonce [16]byte
	if _, e := rand.Read(nonce[:]); e != nil {
		return e
	}
	q.jobs = append(q.jobs, &DownloadJob{Key: fmt.Sprintf("%x", nonce), ID: id, Name: name, Total: total, Path: dest, State: "等待中"})
	q.save()
	a.startQueued()
	return nil
}
func (a *App) transfer(ctx context.Context, j *DownloadJob, s DownloadJob, cfg Directories) error {
	part := s.partial()
	report := func(engine string, n int64, workers int, speed int64) {
		a.queue.Lock()
		defer a.queue.Unlock()
		j.Engine = engine
		j.Workers = workers
		j.Speed = speed
		if n >= 0 {
			j.Bytes = n
		}
	}
	limit := s.Limit
	if cfg.Rate > 0 {
		share := max(1, cfg.Rate/cfg.Concurrent)
		if limit == 0 || limit > share {
			limit = share
		}
	}
	ok := false
	if _, e := os.Stat(ariaPath()); e == nil && !cfg.Builtin && !(exists(part+".resume") && limit == 0) {
		report("aria2", -1, 0, 0)
		for attempt := 0; attempt < 2; attempt++ {
			if ctx.Err() != nil {
				return ctx.Err()
			}
			src, e := a.signedURL(s.ID)
			if e != nil {
				continue
			}
			validator, e := validateRemote(ctx, src, s.Total)
			if e != nil {
				continue
			}
			if validator == "" || validator != s.Validator {
				cleanPart(part)
			}
			s.Validator = validator
			a.queue.Lock()
			j.Validator = validator
			a.queue.save()
			a.queue.Unlock()
			e = aria(ctx, ariaPath(), src, part, cfg, limit, func(n int64, c int, v int64) { report("aria2", n, c, v) })
			if e == nil {
				ok = true
				break
			}
		}
	}
	if ctx.Err() != nil {
		return ctx.Err()
	}
	if !ok {
		if limit > 0 {
			return errors.New("aria2 不可用，无法保证限速")
		}
		if !exists(part + ".resume") {
			cleanPart(part)
		}
		initial := int64(0)
		if exists(part + ".resume") {
			initial = s.Bytes
		}
		report("内置分段", initial, 1, 0)
		src, e := a.signedURL(s.ID)
		if e != nil {
			return e
		}
		m := &meter{}
		done := make(chan struct{})
		go func() {
			defer close(done)
			e = resumableRetrieve(ctx, src, part, m, cfg.Threads, cfg.Retries, s.Total)
		}()
		var last int64
		for running := true; running; {
			select {
			case <-done:
				running = false
			case <-time.After(time.Second):
				n := m.received.Load()
				report("内置分段", n, int(m.workers.Load()), max(0, n-last))
				last = n
			}
		}
		report("内置分段", m.received.Load(), 0, 0)
		if ctx.Err() != nil {
			return ctx.Err()
		}
		if e != nil {
			if !exists(part + ".resume") {
				cleanPart(part)
			}
			return fmt.Errorf("下载中断，请重试：%w", e)
		}
	}
	if ctx.Err() != nil {
		return ctx.Err()
	}
	info, e := os.Lstat(part)
	if e != nil || !info.Mode().IsRegular() || s.Total > 0 && info.Size() != s.Total {
		cleanPart(part)
		return errors.New("下载长度校验失败")
	}
	if s.Total == 0 {
		a.queue.Lock()
		j.Total = info.Size()
		a.queue.Unlock()
	}
	if e = os.Link(part, s.Path); e != nil {
		if e = exclusiveCopy(ctx, part, s.Path); e != nil {
			return errors.New("另存失败，检查文件名及剩余空间")
		}
	}
	cleanPart(part)
	return nil
}
func exclusiveCopy(ctx context.Context, part, dest string) error {
	f, e := os.Open(part)
	if e != nil {
		return e
	}
	defer f.Close()
	out, e := os.OpenFile(dest, os.O_EXCL|os.O_CREATE|os.O_WRONLY, 0600)
	if e != nil {
		return e
	}
	_, e = io.Copy(out, f)
	if ce := out.Close(); e == nil {
		e = ce
	}
	if e == nil {
		e = ctx.Err()
	}
	if e != nil {
		os.Remove(dest)
	}
	return e
}
func validateRemote(ctx context.Context, src string, size int64) (string, error) {
	ctx, cancel := context.WithTimeout(ctx, 20*time.Second)
	defer cancel()
	r, e := fetch(ctx, src, "bytes=0-0", "")
	if e != nil {
		return "", e
	}
	defer r.Body.Close()
	if r.StatusCode != http.StatusPartialContent && r.StatusCode != http.StatusOK {
		return "", errors.New("地址不可用")
	}
	if r.StatusCode == 206 && size > 0 && r.Header.Get("Content-Range") != "bytes 0-0/"+strconv.FormatInt(size, 10) {
		return "", errors.New("文件大小变化")
	}
	tag := r.Header.Get("ETag")
	if tag == "" || strings.HasPrefix(tag, "W/") {
		tag = r.Header.Get("Last-Modified")
	}
	return tag, nil
}

var ariaProgress = regexp.MustCompile(`([0-9]+)B?/([0-9]+)B?[^\]]*?CN:([0-9]+).*?DL:([0-9]+)`)

func aria(ctx context.Context, exe, src, part string, cfg Directories, limit int, report func(int64, int, int64)) error {
	if strings.ContainsAny(src, "\n\r\t ") || !filepath.IsAbs(part) {
		return errors.New("无效任务")
	}
	if _, e := os.Stat(part + ".aria2"); e != nil {
		os.Remove(part)
	}
	args := []string{"--no-conf=true", "--enable-rpc=false", "--follow-torrent=false", "--follow-metalink=false", "--no-netrc=true", "--input-file=-", "--auto-file-renaming=false", "--allow-overwrite=false", "--continue=true", "--file-allocation=none", "--auto-save-interval=1", "--min-split-size=1M", "--piece-length=1M", "--summary-interval=1", "--human-readable=false", "--enable-color=false", "--console-log-level=warn", "--download-result=hide", "--connect-timeout=12", "--timeout=25", "--retry-wait=1", "--dir=" + filepath.Dir(part), "--out=" + filepath.Base(part), "--split=" + strconv.Itoa(cfg.Threads), "--max-connection-per-server=" + strconv.Itoa(cfg.Threads), "--max-tries=" + strconv.Itoa(cfg.Retries+1), "--max-download-limit=" + strconv.Itoa(limit) + "K"}
	// --out is per URI when reading stdin. Keep temporary names independent of remote paths.
	if _, err := os.Stat(enginePath("ca.pem")); err == nil {
		args = append(args, "--ca-certificate="+enginePath("ca.pem"))
	}
	cmd := exec.CommandContext(ctx, exe, args...)
	prepareProcess(cmd)
	if runtime.GOOS != "windows" {
		cmd.Cancel = func() error { return cmd.Process.Signal(os.Interrupt) }
		cmd.WaitDelay = 3 * time.Second
	}
	cmd.Stdin = strings.NewReader(src + "\n  out=" + filepath.Base(part) + "\n")
	pipe, e := cmd.StdoutPipe()
	if e != nil {
		return e
	}
	if e = cmd.Start(); e != nil {
		return e
	}
	scan := bufio.NewScanner(pipe)
	scan.Split(func(data []byte, eof bool) (int, []byte, error) {
		if i := strings.IndexAny(string(data), "\r\n"); i >= 0 {
			return i + 1, data[:i], nil
		}
		if eof && len(data) > 0 {
			return len(data), data, nil
		}
		return 0, nil, nil
	})
	for scan.Scan() {
		match := ariaProgress.FindStringSubmatch(scan.Text())
		if len(match) != 5 {
			continue
		}
		n, _ := strconv.ParseInt(match[1], 10, 64)
		cn, _ := strconv.Atoi(match[3])
		v, _ := strconv.ParseInt(match[4], 10, 64)
		report(n, cn, v)
	}
	return cmd.Wait()
}
