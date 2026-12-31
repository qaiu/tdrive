package main

import (
	"bytes"
	"context"
	"crypto/rand"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strconv"
	"sync/atomic"
	"testing"
	"time"
)

func TestAriaResume(t *testing.T) {
	exe := os.Getenv("ARIA")
	if exe == "" {
		t.Skip("set ARIA to aria2c")
	}
	data := make([]byte, 12<<20)
	rand.Read(data)
	var active, parallel, sent atomic.Int64
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		n := active.Add(1)
		defer active.Add(-1)
		if n > 1 {
			parallel.Store(1)
		}
		w.Header().Set("ETag", `"test"`)
		http.ServeContent(&slowWriter{w, &sent}, r, "test", time.Time{}, bytes.NewReader(data))
	}))
	defer server.Close()
	part := filepath.Join(t.TempDir(), "file.part")
	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
	defer cancel()
	cfg := Directories{Threads: 4, Retries: 1}
	first, stop := context.WithCancel(ctx)
	defer stop()
	var progress int64
	err := aria(first, exe, server.URL+"/data", part, cfg, 0, func(n int64, c int, v int64) {
		if n > 6<<20 {
			progress = n
			stop()
		}
	})
	if err == nil || progress == 0 || parallel.Load() == 0 {
		t.Fatal("expected parallel transfer with progress and cancellation", err, progress, parallel.Load(), sent.Load())
	}
	if _, err = os.Stat(part + ".aria2"); err != nil {
		t.Fatal(err)
	}
	sent.Store(0)
	err = aria(ctx, exe, server.URL+"/renewed", part, cfg, 0, func(int64, int, int64) {})
	result, _ := os.ReadFile(part)
	if err != nil || !bytes.Equal(data, result) || sent.Load() >= int64(len(data)) {
		t.Fatal("resume failed", err, len(result), sent.Load())
	}
	t.Log("paused at", progress, "resumed bytes", sent.Load())
}

type slowWriter struct {
	http.ResponseWriter
	sent *atomic.Int64
}

func (w *slowWriter) Write(p []byte) (int, error) {
	time.Sleep(30 * time.Millisecond)
	n, e := w.ResponseWriter.Write(p)
	w.sent.Add(int64(n))
	return n, e
}

func TestQueueRestoreAndCancellation(t *testing.T) {
	root := t.TempDir()
	t.Setenv("XDG_CONFIG_HOME", root)
	t.Setenv("HOME", root)
	t.Setenv("APPDATA", root)
	a := &App{ticket: "dummy-private-ticket", ctx: context.Background()}
	dest := filepath.Join(root, "video.mkv")
	// Hold one worker slot per configured transfer to keep these jobs queued.
	a.Downloads()
	for i := 0; i < a.Folders().Concurrent; i++ {
		a.queue.workers[strconv.Itoa(i)] = func() {}
	}
	for range 2 {
		if err := a.enqueue("id", "video.mkv", dest, 20); err != nil {
			t.Fatal(err)
		}
	}
	jobs := a.Downloads()
	if len(jobs) != 2 || jobs[0].Path == jobs[1].Path {
		t.Fatal(jobs)
	}
	if b, e := os.ReadFile(a.queue.file); e != nil || bytes.Contains(b, []byte(a.ticket)) {
		t.Fatal("bad queue file", e)
	}
	a.queue.stop()
	jobs = a.Downloads()
	if len(jobs) != 2 || jobs[0].State != "已暂停" {
		t.Fatal(jobs)
	}
	if err := os.WriteFile(jobs[0].partial(), []byte("partial"), 0600); err != nil {
		t.Fatal(err)
	}
	if err := a.ChangeDownload(jobs[0].Key, "cancel", 0); err != nil {
		t.Fatal(err)
	}
	if _, err := os.Stat(jobs[0].partial()); !os.IsNotExist(err) {
		t.Fatal("partial not removed")
	}
	a.queue.stop()
	a.ticket = "second-user"
	if len(a.Downloads()) != 0 {
		t.Fatal("queue scope")
	}
}
