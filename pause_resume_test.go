package main

import (
	"bytes"
	"context"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"testing"
	"time"
)

func TestBuiltinDownloadPauseResume(t *testing.T) {
	for _, threads := range []int{1, 4} {
		t.Run(fmt.Sprint(threads), func(t *testing.T) {
			data := make([]byte, 5*1024*1024+123)
			for i := range data {
				data[i] = byte(i % 251)
			}
			var mu sync.Mutex
			block := true
			var ranges []string
			server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
				h := r.Header.Get("Range")
				mu.Lock()
				blocked := block
				if h != "bytes=0-0" {
					ranges = append(ranges, h)
				}
				mu.Unlock()
				w.Header().Set("ETag", "'test'")
				if blocked && h != "bytes=0-0" {
					var start, end int64
					fmt.Sscanf(h, "bytes=%d-%d", &start, &end)
					w.Header().Set("Content-Range", fmt.Sprintf("bytes %d-%d/%d", start, end, len(data)))
					w.WriteHeader(http.StatusPartialContent)
					w.Write(data[start : start+65536])
					w.(http.Flusher).Flush()
					<-r.Context().Done()
					return
				}
				http.ServeContent(w, r, "file", time.Time{}, bytes.NewReader(data))
			}))
			defer server.Close()
			file := filepath.Join(t.TempDir(), "download.part")
			ctx, cancel := context.WithCancel(context.Background())
			defer cancel()
			m := &meter{}
			done := make(chan error, 1)
			go func() { done <- resumableRetrieve(ctx, server.URL, file, m, threads, 0, int64(len(data))) }()
			deadline := time.Now().Add(5 * time.Second)
			for m.received.Load() < int64(65536*threads) && time.Now().Before(deadline) {
				time.Sleep(10 * time.Millisecond)
			}
			cancel()
			if err := <-done; err == nil {
				t.Fatal("expected interrupted download")
			}
			if saved := m.received.Load(); saved == 0 || !exists(file+".resume") {
				t.Fatalf("partial download not saved: %d", saved)
			}
			mu.Lock()
			block = false
			ranges = nil
			mu.Unlock()
			if err := resumableRetrieve(context.Background(), server.URL, file, &meter{}, threads, 0, int64(len(data))); err != nil {
				t.Fatal(err)
			}
			got, err := os.ReadFile(file)
			if err != nil || !bytes.Equal(got, data) {
				t.Fatal("resumed download differs")
			}
			mu.Lock()
			defer mu.Unlock()
			found := false
			for _, r := range ranges {
				if strings.HasPrefix(r, "bytes=65536-") {
					found = true
				}
			}
			if !found {
				t.Fatalf("did not resume from saved offset: %v", ranges)
			}
			cleanPart(file)
			if exists(file) || exists(file+".resume") {
				t.Fatal("partial files not cleaned")
			}
		})
	}
}

func TestUploadPauseResumeCancel(t *testing.T) {
	a := &App{}
	data := bytes.Repeat([]byte("abc"), 50000)
	j := a.newUpload("demo.bin", int64(len(data)))
	c := &countingReader{src: bytes.NewReader(data), a: a, j: j}
	buf := make([]byte, 1024)
	first, err := c.Read(buf)
	if err != nil {
		t.Fatal(err)
	}
	if err := a.ChangeUpload(j.Key, "pause"); err != nil {
		t.Fatal(err)
	}
	done := make(chan error, 1)
	var rest bytes.Buffer
	go func() {
		_, err := io.Copy(&rest, c)
		done <- err
	}()
	select {
	case err := <-done:
		t.Fatalf("paused upload continued: %v", err)
	case <-time.After(80 * time.Millisecond):
	}
	if got := a.Uploads()[0]; got.State != "已暂停" || got.Bytes != int64(first) {
		t.Fatalf("unexpected paused state: %+v", got)
	}
	if err := a.ChangeUpload(j.Key, "resume"); err != nil {
		t.Fatal(err)
	}
	select {
	case err := <-done:
		if err != nil {
			t.Fatal(err)
		}
	case <-time.After(5 * time.Second):
		t.Fatal("upload did not resume")
	}
	if !bytes.Equal(append(append([]byte{}, data[:first]...), rest.Bytes()...), data) {
		t.Fatal("resumed upload differs")
	}
	j2 := a.newUpload("cancel.bin", 10)
	a.ChangeUpload(j2.Key, "pause")
	a.ChangeUpload(j2.Key, "cancel")
	if err := a.waitUpload(j2, nil); err != errUploadCancelled {
		t.Fatalf("cancel: %v", err)
	}
}
