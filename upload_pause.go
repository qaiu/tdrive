package main

import (
	"context"
	"errors"
	"os"
)

var errUploadCancelled = errors.New("上传已取消")

type uploadControl struct {
	paused, cancelled, interrupted bool
	wake                           chan struct{}
	abort                          context.CancelFunc
}

type uploadPutError struct{ error }

func (e uploadPutError) Unwrap() error { return e.error }

func (c *uploadControl) signal() {
	close(c.wake)
	c.wake = make(chan struct{})
}

// ChangeUpload pauses, resumes or cancels uploads. The open API sends each file
// in one PUT, so pausing holds the current stream at its current offset.
func (a *App) ChangeUpload(key, action string) error {
	if action != "pause" && action != "resume" && action != "cancel" {
		return errors.New("未知操作")
	}
	a.ups.Lock()
	for _, j := range a.ups.jobs {
		c := j.ctl
		if c == nil || j.Key != key && key != "*" {
			continue
		}
		if j.State != "等待中" && j.State != "传输中" && j.State != "已暂停" {
			continue
		}
		switch action {
		case "pause":
			if !c.paused {
				c.paused = true
				c.interrupted = true
				j.State = "已暂停"
				j.Speed = 0
				if j.Note == "" {
					j.Note = "继续时接着上传；若存储服务器断开连接，将从头重新上传"
				}
			}
		case "resume":
			if c.paused {
				c.paused = false
				j.State = "传输中"
				c.signal()
			}
		case "cancel":
			c.cancelled = true
			c.paused = false
			c.signal()
			if c.abort != nil {
				c.abort()
			}
		}
	}
	a.ups.Unlock()
	a.emitUploads(true)
	return nil
}

func (a *App) cancelUploads() { a.ChangeUpload("*", "cancel") }

func (a *App) cancelledUpload(j *UploadJob) bool {
	a.ups.Lock()
	defer a.ups.Unlock()
	return j.ctl != nil && j.ctl.cancelled
}

func (a *App) waitUpload(j *UploadJob, c *countingReader) error {
	for {
		a.ups.Lock()
		u := j.ctl
		if u == nil {
			a.ups.Unlock()
			return nil
		}
		if u.cancelled || c != nil && c.abandoned {
			a.ups.Unlock()
			return errUploadCancelled
		}
		if !u.paused {
			a.ups.Unlock()
			return nil
		}
		wake := u.wake
		a.ups.Unlock()
		var done <-chan struct{}
		if a.ctx != nil {
			done = a.ctx.Done()
		}
		select {
		case <-wake:
		case <-done:
			return a.ctx.Err()
		}
	}
}

func (a *App) beginUploadPut(j *UploadJob) (context.Context, context.CancelFunc) {
	base := a.ctx
	if base == nil {
		base = context.Background()
	}
	ctx, cancel := context.WithCancel(base)
	a.ups.Lock()
	if j.ctl.cancelled {
		cancel()
	}
	j.ctl.abort = cancel
	a.ups.Unlock()
	return ctx, cancel
}

func (a *App) resumableUpload(dir, path string, f *os.File, stat os.FileInfo, job *UploadJob) error {
	current := f
	for {
		a.ups.Lock()
		job.ctl.interrupted = job.ctl.paused
		a.ups.Unlock()
		e := a.sendUpload(dir, current, stat, job)
		var putErr uploadPutError
		if !errors.As(e, &putErr) || a.cancelledUpload(job) {
			return e
		}
		a.ups.Lock()
		retry := job.ctl.interrupted
		if retry {
			job.Bytes = 0
			job.Note = "暂停期间连接已断开，继续后将从头重新上传"
		}
		a.ups.Unlock()
		if !retry {
			return e
		}
		a.emitUploads(true)
		if e = a.waitUpload(job, nil); e != nil {
			return e
		}
		fresh, oe := os.Open(path)
		if oe != nil {
			return oe
		}
		defer fresh.Close()
		now, oe := fresh.Stat()
		if oe != nil || now.Size() != stat.Size() || !now.ModTime().Equal(stat.ModTime()) {
			return errors.New("本地文件已改变，请重新上传")
		}
		current = fresh
		a.ups.Lock()
		job.Note = "暂停期间连接已断开，已从头重新上传"
		a.ups.Unlock()
	}
}
