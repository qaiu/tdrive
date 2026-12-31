package main

import (
	"bytes"
	"io"
	"testing"
)

func TestCountingReader(t *testing.T) {
	a := &App{}
	j := a.newUpload("demo.bin", 100000)
	data := bytes.Repeat([]byte("x"), 100000)
	body := &countingReader{src: bytes.NewReader(data), a: a, j: j}
	buf := make([]byte, 4096)
	var total int
	for {
		n, err := body.Read(buf)
		total += n
		if err == io.EOF {
			break
		}
		if err != nil {
			t.Fatal(err)
		}
	}
	if total != len(data) || j.Bytes != int64(len(data)) {
		t.Fatalf("counted %d / job %d, want %d", total, j.Bytes, len(data))
	}
	jobs := a.Uploads()
	if len(jobs) != 1 || jobs[0].Name != "demo.bin" || jobs[0].Kind != 0 {
		t.Fatalf("unexpected jobs %+v", jobs)
	}
	a.setUpload(j, "已完成", nil)
	a.ClearUploads()
	if len(a.Uploads()) != 0 {
		t.Fatal("finished upload not cleared")
	}
}
