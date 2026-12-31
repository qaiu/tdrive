package main

import (
	"os"
	"strconv"
	"testing"
	"time"
)

func TestMpvTracks(t *testing.T) {
	if os.Getenv("TEST_MPV") == "" {
		t.Skip("native libmpv + test fixture required")
	}
	m, e := newMPV(os.Getenv("TEST_MPV"))
	if e != nil {
		t.Fatal(e)
	}
	defer m.destroy(m.h)
	if e = m.start(playRequest{Source: os.Getenv("TEST_MKV"), Name: "fixture"}, true); e != nil {
		t.Fatal(e)
	}
	wait := func(ok func() bool) {
		end := time.Now().Add(6 * time.Second)
		for !ok() {
			if time.Now().After(end) {
				t.Fatal("timeout", m.property("audio-codec-name"), m.property("audio-out-params/channels"), m.property("video-codec"))
			}
			m.event(m.h, 0.03)
		}
	}
	wait(func() bool { return len(m.tracks()) >= 4 && m.number("time-pos") > 0 })
	t.Log(m.property("video-codec"), m.tracks())
	for i, c := range []string{"dts", "eac3", "truehd", "aac"} {
		start := m.number("time-pos")
		m.control(control{"aid", float64(i + 1)})
		wait(func() bool {
			return m.number("time-pos") > start+0.25 && m.property("audio-params/channels") != "" && m.property("aid") == strconv.Itoa(i+1) && m.property("audio-codec-name") == c && m.property("audio-out-params/channels") == "stereo"
		})
		t.Log(c, m.property("audio-params/channels"), m.property("audio-out-params/channels"))
	}
}
