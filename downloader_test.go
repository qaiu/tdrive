package main

import (
	"bytes"
	"context"
	"fmt"
	"net/http"
	"net/http/httptest"
	"os"
	"sync/atomic"
	"testing"
	"time"
)

func TestDownloads(t *testing.T) {
	data := make([]byte, 7*1024*1024+41)
	for i := range data {
		data[i] = byte(i % 251)
	}
	for _, mode := range []string{"normal", "single", "ignore", "retry", "badRange"} {
		t.Run(mode, func(t *testing.T) {
			var failed atomic.Bool
			var current, peak atomic.Int32
			server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
				n := current.Add(1)
				defer current.Add(-1)
				for old := peak.Load(); n > old && !peak.CompareAndSwap(old, n); old = peak.Load() {
				}
				time.Sleep(time.Millisecond * 10)
				header := r.Header.Get("Range")
				if mode == "ignore" {
					w.Write(data)
					return
				}
				if header != "" && header != "bytes=0-0" {
					if mode == "badRange" {
						w.Write(data)
						return
					}
					if mode == "retry" && failed.CompareAndSwap(false, true) {
						var start, end int64
						fmt.Sscanf(header, "bytes=%d-%d", &start, &end)
						w.Header().Set("Content-Range", fmt.Sprintf("bytes %d-%d/%d", start, end, len(data)))
						w.WriteHeader(206)
						w.Write(data[start : start+15])
						return
					}
				}
				http.ServeContent(w, r, "data", time.Time{}, bytes.NewReader(data))
			}))
			defer server.Close()
			out, e := os.CreateTemp(t.TempDir(), "file")
			if e != nil {
				t.Fatal(e)
			}
			defer out.Close()
			m := &meter{}
			threads := 4
			if mode == "single" {
				threads = 1
			}
			if e = retrieve(context.Background(), server.URL, out, m, threads, 2, int64(len(data))); e != nil {
				t.Fatal(e)
			}
			got, e := os.ReadFile(out.Name())
			if e != nil || !bytes.Equal(got, data) {
				t.Fatal("download corrupted")
			}
			if mode == "normal" && peak.Load() < 2 {
				t.Fatal("no concurrency")
			}
			if mode == "retry" && !failed.Load() {
				t.Fatal("retry not exercised")
			}
			if mode == "badRange" && m.workers.Load() != 1 {
				t.Fatal("no fallback")
			}
		})
	}
}

func TestPreferences(t *testing.T) {
	dir := t.TempDir()
	t.Setenv("XDG_CONFIG_HOME", dir)
	t.Setenv("HOME", dir)
	t.Setenv("APPDATA", dir)
	a := new(App)
	f := a.Folders()
	if f.Threads != 4 || f.Retries != 2 || f.Ask || f.Down == "" {
		t.Fatalf("defaults %+v", f)
	}
	if _, err := a.DownloadOptions(8, 3, true); err != nil {
		t.Fatal(err)
	}
	saved := new(App).Folders()
	if saved.Threads != 8 || saved.Retries != 3 || !saved.Ask || saved.Down != f.Down {
		t.Fatalf("saved %+v", saved)
	}
	if _, err := a.DownloadOptions(17, 0, false); err == nil {
		t.Fatal("accepted invalid threads")
	}
}
