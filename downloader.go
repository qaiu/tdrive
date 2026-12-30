package main

import (
	"context"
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

const segmentSize int64 = 2 << 20

var unsupported = errors.New("不支持分段请求")

type meter struct{ received, total, workers atomic.Int64 }
type counted struct {
	io.Writer
	n *atomic.Int64
}

func (c counted) Write(p []byte) (int, error) {
	n, e := c.Writer.Write(p)
	c.n.Add(int64(n))
	return n, e
}
func fetch(ctx context.Context, src, part, validator string) (*http.Response, error) {
	req, e := http.NewRequestWithContext(ctx, http.MethodGet, src, nil)
	if e != nil {
		return nil, e
	}
	req.Header.Set("Accept-Encoding", "identity")
	if part != "" {
		req.Header.Set("Range", part)
	}
	if validator != "" {
		req.Header.Set("If-Range", validator)
	}
	return mediaClient.Do(req)
}
func full(ctx context.Context, src string, out *os.File, m *meter, expected int64) error {
	if err := out.Truncate(0); err != nil {
		return err
	}
	if _, err := out.Seek(0, 0); err != nil {
		return err
	}
	m.received.Store(0)
	m.workers.Store(1)
	res, e := fetch(ctx, src, "", "")
	if e != nil {
		return errors.New("连接下载服务器失败")
	}
	defer res.Body.Close()
	if res.StatusCode != 200 {
		return fmt.Errorf("HTTP %d", res.StatusCode)
	}
	m.total.Store(res.ContentLength)
	n, e := io.Copy(counted{out, &m.received}, res.Body)
	if e != nil || expected > 0 && expected != n || res.ContentLength >= 0 && res.ContentLength != n {
		return errors.New("文件下载不完整")
	}
	return nil
}
func part(ctx context.Context, src string, out *os.File, m *meter, start, end, total int64, validator string) error {
	ctx, cancel := context.WithTimeout(ctx, 90*time.Second)
	defer cancel()
	resp, e := fetch(ctx, src, fmt.Sprintf("bytes=%d-%d", start, end), validator)
	if e != nil {
		return errors.New("分段连接失败")
	}
	defer resp.Body.Close()
	if resp.StatusCode != 206 || resp.Header.Get("Content-Range") != fmt.Sprintf("bytes %d-%d/%d", start, end, total) {
		return unsupported
	}
	n, e := io.CopyN(counted{io.NewOffsetWriter(out, start), &m.received}, resp.Body, end-start+1)
	if e != nil {
		m.received.Add(-n)
		return errors.New("分段传输中断")
	}
	return nil
}
func retrieve(ctx context.Context, src string, out *os.File, m *meter, threads, retries int, expected int64) error {
	if threads <= 1 || expected > 0 && expected <= segmentSize {
		return full(ctx, src, out, m, expected)
	}
	probe, stop := context.WithTimeout(ctx, 20*time.Second)
	res, e := fetch(probe, src, "bytes=0-0", "")
	stop()
	if e != nil {
		return full(ctx, src, out, m, expected)
	}
	res.Body.Close()
	total, _ := strconv.ParseInt(strings.TrimPrefix(res.Header.Get("Content-Range"), "bytes 0-0/"), 10, 64)
	if res.StatusCode != 206 || total <= segmentSize || total > 1<<52 {
		return full(ctx, src, out, m, expected)
	}
	if expected > 0 && total != expected {
		return errors.New("文件大小已改变，请刷新后重试")
	}
	validator := res.Header.Get("ETag")
	if validator == "" || strings.HasPrefix(validator, "W/") {
		validator = res.Header.Get("Last-Modified")
	}
	m.total.Store(total)
	pool, cancel := context.WithCancel(ctx)
	defer cancel()
	var next atomic.Int64
	var wg sync.WaitGroup
	var once sync.Once
	var failure error
	threads = min(threads, 16, int((total+segmentSize-1)/segmentSize))
	m.workers.Store(int64(threads))
	for range threads {
		wg.Add(1)
		go func() {
			defer wg.Done()
			for pool.Err() == nil {
				start := next.Add(segmentSize) - segmentSize
				if start >= total {
					return
				}
				end := min(total, start+segmentSize) - 1
				var err error
				for attempt := 0; attempt <= retries; attempt++ {
					err = part(pool, src, out, m, start, end, total, validator)
					if err == nil || errors.Is(err, unsupported) || pool.Err() != nil {
						break
					}
					if attempt < retries {
						time.Sleep(time.Duration(attempt+1) * 250 * time.Millisecond)
					}
				}
				if err != nil {
					once.Do(func() { failure = err; cancel() })
					return
				}
			}
		}()
	}
	wg.Wait()
	if ctx.Err() != nil {
		return ctx.Err()
	}
	if failure != nil {
		return full(ctx, src, out, m, total)
	}
	info, e := out.Stat()
	if e != nil || info.Size() != total || m.received.Load() != total {
		return errors.New("分段校验失败")
	}
	return nil
}
