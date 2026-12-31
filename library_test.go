package main

import (
	"archive/zip"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"testing"
)

func TestLocalArchive(t *testing.T) {
	d := t.TempDir()
	t.Setenv("HOME", d)
	t.Setenv("APPDATA", d)
	t.Setenv("XDG_CONFIG_HOME", d)
	a := &App{ticket: "one"}
	p, e := a.local("file")
	if e != nil {
		t.Fatal(e)
	}
	f, e := os.Create(p)
	if e != nil {
		t.Fatal(e)
	}
	z := zip.NewWriter(f)
	x, _ := z.Create("docs/hello.txt")
	io.WriteString(x, "test")
	if z.Close() != nil || f.Close() != nil {
		t.Fatal("test ZIP")
	}
	list, e := a.Archive("file", -1, "")
	if e != nil || len(list) != 1 || list[0]["name"] != "docs/hello.txt" {
		t.Fatal(e)
	}
	if _, e = a.Archive("file", 1, ""); e == nil {
		t.Fatal("bad index")
	}
	r := httptest.NewRequest("GET", "/media?id=file&type=text&offline=1", nil)
	r.Header.Set("Range", "bytes=0-1")
	w := httptest.NewRecorder()
	a.media(w, r)
	if w.Code != http.StatusPartialContent || w.Body.String() != "PK" {
		t.Fatal("offline range")
	}
	a.ticket = "two"
	w = httptest.NewRecorder()
	a.media(w, r)
	if w.Code != 404 {
		t.Fatal("cross-account offline access")
	}
	a.ticket = "one"
	if e = a.SaveOffline("file", 0, true); e != nil {
		t.Fatal(e)
	}
	if _, e = os.Stat(p); !os.IsNotExist(e) {
		t.Fatal("cache not removed")
	}
}
