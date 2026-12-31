package main

import (
	"crypto/rand"
	"fmt"
	"io"
	"sync"
	"time"

	wr "github.com/wailsapp/wails/v2/pkg/runtime"
)

// UploadJob is one file upload. Bytes counts the bytes handed to the PUT
// request body for the storage URL, so the UI can show real progress.
type UploadJob struct {
	Key   string `json:"key"`
	Name  string `json:"name"`
	State string `json:"state"`
	Total int64  `json:"total"`
	Bytes int64  `json:"bytes"`
	Speed int64  `json:"speed"`
	Kind  int    `json:"kind"`
	Error string `json:"error,omitempty"`
	Note  string `json:"note,omitempty"`
	ctl   *uploadControl
}

type uploads struct {
	sync.Mutex
	jobs []*UploadJob
	last time.Time
}

func (a *App) Uploads() []UploadJob {
	a.ups.Lock()
	defer a.ups.Unlock()
	out := make([]UploadJob, 0, len(a.ups.jobs))
	for i := len(a.ups.jobs) - 1; i >= 0; i-- {
		out = append(out, *a.ups.jobs[i])
	}
	return out
}

// ClearUploads drops finished upload records from the transfer list.
func (a *App) ClearUploads() []UploadJob {
	a.ups.Lock()
	kept := a.ups.jobs[:0]
	for _, j := range a.ups.jobs {
		if j.State != "已完成" && j.State != "失败" && j.State != "已取消" {
			kept = append(kept, j)
		}
	}
	a.ups.jobs = kept
	a.ups.Unlock()
	a.emitUploads(true)
	return a.Uploads()
}

func (a *App) emitUploads(force bool) {
	if a.ctx == nil {
		return
	}
	a.ups.Lock()
	if !force && time.Since(a.ups.last) < 200*time.Millisecond {
		a.ups.Unlock()
		return
	}
	a.ups.last = time.Now()
	a.ups.Unlock()
	wr.EventsEmit(a.ctx, "uploads", a.Uploads())
}

func (a *App) newUpload(name string, total int64) *UploadJob {
	var nonce [8]byte
	rand.Read(nonce[:])
	j := &UploadJob{Key: "u" + fmt.Sprintf("%x", nonce), Name: name, State: "等待中", Total: total, ctl: &uploadControl{wake: make(chan struct{})}}
	a.ups.Lock()
	if len(a.ups.jobs) > 500 {
		kept := a.ups.jobs[:0]
		for _, old := range a.ups.jobs {
			if old.State != "已完成" {
				kept = append(kept, old)
			}
		}
		a.ups.jobs = kept
	}
	a.ups.jobs = append(a.ups.jobs, j)
	a.ups.Unlock()
	a.emitUploads(true)
	return j
}

func (a *App) setUpload(j *UploadJob, state string, err error) {
	a.ups.Lock()
	if u := j.ctl; u != nil {
		if state == "传输中" && u.paused {
			state = "已暂停"
		}
		if state == "处理中" {
			u.paused = false
			u.signal()
		}
	}
	j.State = state
	if err != nil {
		j.Error = err.Error()
	}
	if state != "传输中" {
		j.Speed = 0
	}
	a.ups.Unlock()
	a.emitUploads(true)
}

// countingReader wraps the upload body and records how many bytes the HTTP
// transport has read from it, which is what has been written to the socket.
type countingReader struct {
	src        io.Reader
	a          *App
	j          *UploadJob
	stamp      time.Time
	stampBytes int64
	abandoned  bool
}

func (c *countingReader) Read(p []byte) (int, error) {
	if err := c.a.waitUpload(c.j, c); err != nil {
		return 0, err
	}
	if len(p) > 64*1024 {
		p = p[:64*1024]
	}
	n, err := c.src.Read(p)
	if c.a.cancelledUpload(c.j) {
		return 0, errUploadCancelled
	}
	if n > 0 {
		now := time.Now()
		c.a.ups.Lock()
		if c.abandoned {
			c.a.ups.Unlock()
			return 0, errUploadCancelled
		}
		c.j.Bytes += int64(n)
		if c.j.ctl != nil && c.j.ctl.paused {
			c.j.Speed = 0
			c.stamp = time.Time{}
		} else if c.stamp.IsZero() {

			c.stamp, c.stampBytes = now, c.j.Bytes-int64(n)
		} else if dt := now.Sub(c.stamp).Seconds(); dt >= 0.5 {
			inst := float64(c.j.Bytes-c.stampBytes) / dt
			if c.j.Speed == 0 {
				c.j.Speed = int64(inst)
			} else {
				c.j.Speed = int64(0.6*float64(c.j.Speed) + 0.4*inst)
			}
			c.stamp, c.stampBytes = now, c.j.Bytes
		}
		c.a.ups.Unlock()
		c.a.emitUploads(false)
	}
	return n, err
}
