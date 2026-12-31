package main

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"
)

type downloadProgress struct {
	Total     int64
	Validator string
	Done      []int64
	Finished  bool
}

type progressWriter struct {
	mu   sync.Mutex
	file string
	p    downloadProgress
}

func (w *progressWriter) save() error {
	w.mu.Lock()
	data, err := json.Marshal(w.p)
	w.mu.Unlock()
	if err != nil {
		return err
	}
	if err = os.WriteFile(w.file+".tmp", data, 0600); err != nil {
		return err
	}
	return os.Rename(w.file+".tmp", w.file)
}

type segmentWriter struct {
	w     *progressWriter
	out   *os.File
	index int
	m     *meter
}

func (s segmentWriter) Write(b []byte) (int, error) {
	s.w.mu.Lock()
	defer s.w.mu.Unlock()
	offset := int64(s.index)*segmentSize + s.w.p.Done[s.index]
	n, err := s.out.WriteAt(b, offset)
	s.w.p.Done[s.index] += int64(n)
	s.m.received.Add(int64(n))
	return n, err
}

func exists(path string) bool {
	_, err := os.Lstat(path)
	return err == nil
}

// resumableRetrieve is the built-in queue downloader. It records written byte
// counts so a paused or interrupted download continues with HTTP Range requests.
func resumableRetrieve(ctx context.Context, src, file string, m *meter, threads, retries int, expected int64) (result error) {
	if info, err := os.Lstat(file); err == nil && !info.Mode().IsRegular() {
		return errors.New("临时文件无效")
	}
	w := &progressWriter{file: file + ".resume"}
	if data, err := os.ReadFile(w.file); err == nil {
		if json.Unmarshal(data, &w.p) != nil {
			w.p = downloadProgress{}
		}
	}
	out, err := os.OpenFile(file, os.O_CREATE|os.O_WRONLY, 0600)
	if err != nil {
		return errors.New("无法创建临时文件")
	}
	defer func() {
		if ce := out.Close(); result == nil && ce != nil {
			result = ce
		}
	}()

	probe, stop := context.WithTimeout(ctx, 20*time.Second)
	res, probeErr := fetch(probe, src, "bytes=0-0", "")
	ranges := false
	var total int64
	validator := ""
	if probeErr == nil {
		total, _ = strconv.ParseInt(strings.TrimPrefix(res.Header.Get("Content-Range"), "bytes 0-0/"), 10, 64)
		ranges = res.StatusCode == http.StatusPartialContent && total > 0 && total <= 1<<52
		validator = res.Header.Get("ETag")
		if validator == "" || strings.HasPrefix(validator, "W/") {
			validator = res.Header.Get("Last-Modified")
		}
		res.Body.Close()
		if res.StatusCode != 200 && res.StatusCode != 206 && res.StatusCode != 416 {
			stop()
			return fmt.Errorf("HTTP %d", res.StatusCode)
		}
	}
	stop()
	if ctx.Err() != nil {
		return ctx.Err()
	}
	if probeErr != nil {
		return errors.New("连接下载服务器失败")
	}
	if ranges && expected > 0 && total != expected {
		return errors.New("文件大小已改变，请刷新后重试")
	}

	sequentialFull := func(size int64) error {
		if err := w.reset(out); err != nil {
			return err
		}
		return full(ctx, src, out, m, size)
	}
	if !ranges {
		return sequentialFull(expected)
	}

	count := int((total + segmentSize - 1) / segmentSize)
	info, err := out.Stat()
	if err != nil {
		return err
	}
	valid := w.p.Total == total && w.p.Validator == validator && len(w.p.Done) == count
	var received int64
	if valid {
		for i, n := range w.p.Done {
			length := min(segmentSize, total-int64(i)*segmentSize)
			if n < 0 || n > length || n > 0 && info.Size() < int64(i)*segmentSize+n {
				valid = false
				break
			}
			received += n
		}
	}
	if !valid {
		if err := out.Truncate(0); err != nil {
			return err
		}
		w.p = downloadProgress{Total: total, Validator: validator, Done: make([]int64, count)}
		received = 0
	}
	if w.p.Finished && received == total && info.Size() == total {
		m.received.Store(total)
		return nil
	}
	m.received.Store(received)
	m.total.Store(total)
	if err := w.save(); err != nil {
		return err
	}
	saver, stopSaver := make(chan struct{}), make(chan struct{})
	go func() {
		defer close(stopSaver)
		tick := time.NewTicker(time.Second)
		defer tick.Stop()
		for {
			select {
			case <-saver:
				return
			case <-tick.C:
				w.save()
			}
		}
	}()

	if threads <= 0 {
		threads = 1
	}
	threads = min(threads, 16, count)
	m.workers.Store(int64(threads))
	pool, cancel := context.WithCancel(ctx)
	defer cancel()
	var next atomic.Int64
	var wg sync.WaitGroup
	var once sync.Once
	var failure error
	for range threads {
		wg.Add(1)
		go func() {
			defer wg.Done()
			for pool.Err() == nil {
				index := int(next.Add(1) - 1)
				if index >= count {
					return
				}
				startBase := int64(index) * segmentSize
				end := min(total, startBase+segmentSize) - 1
				var e error
				for attempt := 0; attempt <= retries; attempt++ {
					w.mu.Lock()
					start := startBase + w.p.Done[index]
					w.mu.Unlock()
					if start > end {
						e = nil
						break
					}
					e = resumeSegment(pool, src, segmentWriter{w: w, out: out, index: index, m: m}, start, end, total, validator)
					if e == nil || errors.Is(e, unsupported) || pool.Err() != nil {
						break
					}
					if attempt < retries {
						select {
						case <-pool.Done():
						case <-time.After(time.Duration(attempt+1) * 250 * time.Millisecond):
						}
					}
				}
				if e != nil {
					once.Do(func() { failure = e; cancel() })
					return
				}
			}
		}()
	}
	wg.Wait()
	close(saver)
	<-stopSaver
	if ctx.Err() != nil {
		w.save()
		return ctx.Err()
	}
	if errors.Is(failure, unsupported) {
		return sequentialFull(total)
	}
	if failure != nil {
		w.save()
		return failure
	}
	if m.received.Load() != total {
		w.save()
		return errors.New("分段校验失败")
	}
	if err := out.Truncate(total); err != nil {
		return err
	}
	w.p.Finished = true
	return w.save()
}

func (w *progressWriter) reset(out *os.File) error {
	if err := os.Remove(w.file); err != nil && !os.IsNotExist(err) {
		return err
	}
	return out.Truncate(0)
}

func resumeSegment(ctx context.Context, src string, dst segmentWriter, start, end, total int64, validator string) error {
	ctx, cancel := context.WithTimeout(ctx, 90*time.Second)
	defer cancel()
	resp, err := fetch(ctx, src, fmt.Sprintf("bytes=%d-%d", start, end), validator)
	if err != nil {
		return errors.New("分段连接失败")
	}
	defer resp.Body.Close()
	if resp.StatusCode != 206 || resp.Header.Get("Content-Range") != fmt.Sprintf("bytes %d-%d/%d", start, end, total) {
		return unsupported
	}
	if _, err := io.CopyN(dst, resp.Body, end-start+1); err != nil {
		return errors.New("分段传输中断")
	}
	return nil
}
