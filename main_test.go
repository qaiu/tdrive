package main

import "testing"

func TestDisplayNames(t *testing.T) {
	for _, c := range []struct {
		base, ext string
		dir       bool
		want      string
	}{
		{"manual", " .pdf ", false, "manual.pdf"}, {"DOC.PDF", "pdf", false, "DOC.PDF"}, {"folder", "pdf", true, "folder"}, {"file.v2", "exe", false, "file.v2.exe"},
	} {
		if got := fullName(c.base, c.ext, c.dir); got != c.want {
			t.Errorf("%q: %q", c.base, got)
		}
	}
	if safeName("../dir/report.pdf") != "report.pdf" {
		t.Fatal("unsafe save name")
	}
}
