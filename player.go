package main

import (
	"bufio"
	"encoding/json"
	"errors"
	"fmt"
	"github.com/ebitengine/purego"
	wr "github.com/wailsapp/wails/v2/pkg/runtime"
	"io"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strconv"
	"strings"
	"sync"
	"time"
	"unsafe"
)

func enginePath(file string) string {
	exe, _ := os.Executable()
	return filepath.Join(filepath.Dir(exe), "engines", file)
}
func mpvPath() string {
	switch runtime.GOOS {
	case "windows":
		return enginePath("libmpv-2.dll")
	case "darwin":
		return enginePath("libmpv.2.dylib")
	}
	return enginePath("lib/libmpv.so.2")
}
func ariaPath() string {
	if runtime.GOOS == "windows" {
		return enginePath("aria2c.exe")
	}
	return enginePath("aria2c")
}
func (a *App) Engines() Obj {
	_, m := os.Stat(mpvPath())
	_, d := os.Stat(ariaPath())
	return Obj{"mpv": m == nil, "aria": d == nil}
}
func (a *App) signedURL(id string) (string, error) {
	r, e := a.api("file/download", Obj{"file_id": id})
	if e != nil {
		return "", e
	}
	src := str(r, "download_url")
	u, e := url.Parse(src)
	if e != nil || u.Scheme != "https" || u.Hostname() == "" || u.User != nil || strings.ContainsAny(src, "\r\n\t ") {
		return "", errors.New("无效的下载地址")
	}
	return src, nil
}

type player struct {
	mu      sync.Mutex
	child   *exec.Cmd
	pipe    io.WriteCloser
	session string
}
type playRequest struct {
	Source, Name string
	Start        int
}
type control struct {
	Action string
	Value  float64
}

func (p *player) stop() {
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.pipe != nil {
		p.pipe.Close()
		p.pipe = nil
	}
	p.session = ""
}
func (a *App) PlayMedia(session, id, name string, offline bool, start int) error {
	src := ""
	var err error
	if offline {
		src, err = a.local(id)
		if err == nil {
			_, err = os.Stat(src)
		}
	} else {
		src, err = a.signedURL(id)
	}
	if err != nil {
		return err
	}
	exe, err := os.Executable()
	if err != nil {
		return err
	}
	cmd := exec.CommandContext(a.ctx, exe, "--tdrive-mpv")
	prepareProcess(cmd)
	in, err := cmd.StdinPipe()
	if err != nil {
		return err
	}
	out, err := cmd.StdoutPipe()
	if err != nil {
		return err
	}
	p := &a.player
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.pipe != nil {
		p.pipe.Close()
		p.pipe = nil
	}
	if err = cmd.Start(); err != nil {
		return err
	}
	p.child = cmd
	p.pipe = in
	p.session = session
	go func() {
		scan := bufio.NewScanner(out)
		var last Obj
		for scan.Scan() {
			var state Obj
			if json.Unmarshal(scan.Bytes(), &state) == nil {
				last = state
				wr.EventsEmit(a.ctx, "player", session, state)
			}
		}
		err := cmd.Wait()
		p.mu.Lock()
		defer p.mu.Unlock()
		if p.child == cmd {
			p.pipe = nil
			p.child = nil
		}
		message := ""
		if err != nil || last == nil {
			message = "libmpv 未能播放，请重试或改用系统预览"
		}
		wr.EventsEmit(a.ctx, "player", session, Obj{"closed": true, "error": message})
	}()
	return json.NewEncoder(in).Encode(playRequest{src, name, max(0, start)})
}
func (a *App) PlayerControl(session, action string, value float64) {
	p := &a.player
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.session == session && p.pipe != nil {
		if action == "quit" {
			p.pipe.Close()
			p.pipe = nil
			return
		}
		json.NewEncoder(p.pipe).Encode(control{action, value})
	}
}

// Run native decoders in a separate process. stdin carries the URL and typed
// controls. stdout carries only playback metadata, never the URL or mpv logs.
type mpvAPI struct {
	h       uintptr
	option  func(uintptr, string, string) int32
	init    func(uintptr) int32
	destroy func(uintptr)
	command func(uintptr, unsafe.Pointer) int32
	set     func(uintptr, string, string) int32
	get     func(uintptr, string) unsafe.Pointer
	free    func(unsafe.Pointer)
	event   func(uintptr, float64) *mpvEvent
}
type mpvEvent struct {
	ID, Error int32
	User      uint64
	Data      unsafe.Pointer
}

func newMPV(path string) (*mpvAPI, error) {
	h, e := loadMPV(path)
	if e != nil {
		return nil, e
	}
	m := new(mpvAPI)
	var create func() uintptr
	for name, fn := range map[string]any{"create": &create, "initialize": &m.init, "terminate_destroy": &m.destroy, "command": &m.command, "set_option_string": &m.option, "get_property_string": &m.get, "set_property_string": &m.set, "free": &m.free, "wait_event": &m.event} {
		purego.RegisterLibFunc(fn, h, "mpv_"+name)
	}
	m.h = create()
	if m.h == 0 {
		return nil, errors.New("mpv_create")
	}
	return m, nil
}
func (m *mpvAPI) property(key string) string {
	p := m.get(m.h, key)
	if p == nil {
		return ""
	}
	defer m.free(p)
	n := 0
	for n < 8192 && *(*byte)(unsafe.Add(p, n)) != 0 {
		n++
	}
	return string(unsafe.Slice((*byte)(p), n))
}
func (m *mpvAPI) number(key string) float64 {
	v, _ := strconv.ParseFloat(m.property(key), 64)
	return v
}
func (m *mpvAPI) run(args ...string) int32 {
	ptrs := make([]*byte, len(args)+1)
	for i, arg := range args {
		b := append([]byte(arg), 0)
		ptrs[i] = &b[0]
	}
	ret := m.command(m.h, unsafe.Pointer(&ptrs[0]))
	runtime.KeepAlive(ptrs)
	return ret
}
func (m *mpvAPI) start(req playRequest, test bool) error {
	options := map[string]string{
		"config": "no", "terminal": "no", "load-scripts": "no", "ytdl": "no", "input-default-bindings": "yes", "input-vo-keyboard": "yes", "osc": "yes", "osd-level": "1",
		"audio-spdif": "", "audio-channels": "stereo", "alang": "zh,chi,zho,cmn,en,eng", "slang": "zh,chi,zho", "hwdec": "auto-safe", "cache": "yes",
		"demuxer-max-bytes": "96MiB", "title": "T盘 · " + strings.ReplaceAll(req.Name, "$", "$$"), "force-media-title": req.Name, "force-window": "yes", "idle": "yes",
		"sub-auto": "no", "audio-file-auto": "no", "access-references": "no", "load-unsafe-playlists": "no", "tls-verify": "yes",
	}
	if _, err := os.Stat(enginePath("ca.pem")); err == nil {
		options["tls-ca-file"] = enginePath("ca.pem")
	}
	if req.Start > 0 {
		options["start"] = strconv.Itoa(req.Start)
	}
	if test {
		options["vo"] = "null"
		options["ao"] = "null"
		options["hwdec"] = "no"
		options["osc"] = "no"
		options["force-window"] = "no"
	}
	for k, v := range options {
		m.option(m.h, k, v)
	}
	if m.init(m.h) < 0 || m.run("loadfile", req.Source, "replace") < 0 {
		return errors.New("mpv load failed")
	}
	return nil
}
func (m *mpvAPI) tracks() []Obj {
	var result = []Obj{}
	for i, n := 0, min(256, int(m.number("track-list/count"))); i < n; i++ {
		k := fmt.Sprintf("track-list/%d/", i)
		kind := m.property(k + "type")
		if kind != "audio" && kind != "sub" {
			continue
		}
		result = append(result, Obj{"type": kind, "id": int(m.number(k + "id")), "lang": m.property(k + "lang"), "title": m.property(k + "title"), "codec": m.property(k + "codec"), "channels": m.property(k + "demux-channels")})
	}
	return result
}
func (m *mpvAPI) control(c control) {
	val := strconv.FormatFloat(c.Value, 'f', -1, 64)
	switch c.Action {
	case "pause":
		m.run("cycle", "pause")
	case "seek":
		m.run("seek", val, "absolute+keyframes")
	case "fullscreen":
		m.run("cycle", "fullscreen")
	case "speed":
		if c.Value >= 0.25 && c.Value <= 4 {
			m.set(m.h, "speed", val)
		}
	case "volume":
		if c.Value >= 0 && c.Value <= 100 {
			m.set(m.h, "volume", val)
		}
	case "aid", "sid":
		if c.Value == 0 && c.Action == "sid" {
			val = "no"
		}
		m.set(m.h, c.Action, val)
	case "stereo":
		if c.Value == 0 {
			val = "auto-safe"
		} else {
			val = "stereo"
		}
		m.set(m.h, "audio-channels", val)
	case "software":
		m.set(m.h, "hwdec", "no")
	}
}
func playerMain(in io.Reader, out io.Writer) int {
	runtime.LockOSThread()
	decoder := json.NewDecoder(in)
	var req playRequest
	if decoder.Decode(&req) != nil {
		return 2
	}
	m, e := newMPV(mpvPath())
	if e != nil {
		return 3
	}
	defer m.destroy(m.h)
	if m.start(req, false) != nil {
		return 4
	}
	controls := make(chan control, 8)
	go func() {
		defer close(controls)
		for {
			var c control
			if decoder.Decode(&c) != nil {
				return
			}
			controls <- c
		}
	}()
	encoder := json.NewEncoder(out)
	loaded := false
	next := time.Now()
	lastAudio := time.Now()
	tried := map[int]bool{}
	for {
		select {
		case c, ok := <-controls:
			if !ok {
				return 0
			}
			m.control(c)
			lastAudio = time.Now()
			tried = map[int]bool{}
		default:
		}
		event := m.event(m.h, .05)
		switch event.ID {
		case 1:
			return 0
		case 8:
			loaded = true
			lastAudio = time.Now()
		case 7:
			if !loaded || event.Data != nil && *(*int32)(event.Data) == 4 {
				return 5
			}
			return 0
		}
		if !loaded || time.Now().Before(next) {
			continue
		}
		next = time.Now().Add(550 * time.Millisecond)
		tracks := m.tracks()
		aid := int(m.number("aid"))
		warning := ""
		if m.property("audio-out-params/format") != "" || m.property("pause") == "yes" || m.property("paused-for-cache") == "yes" {
			lastAudio = time.Now()
		}
		if time.Since(lastAudio) > 4*time.Second {
			tried[aid] = true
			for _, t := range tracks {
				if str(t, "type") == "audio" {
					warning = "音频未输出，请检查音频设备或更换音轨"
					if id := t["id"].(int); !tried[id] {
						tried[id] = true
						m.set(m.h, "aid", strconv.Itoa(id))
						lastAudio = time.Now()
						warning = "正在尝试其他音轨"
						break
					}
				}
			}
		}
		if encoder.Encode(Obj{"time": m.number("time-pos"), "duration": m.number("duration"), "aid": aid, "sid": m.number("sid"), "volume": m.number("volume"), "paused": m.property("pause") == "yes", "codec": m.property("video-codec"), "audio": m.property("audio-codec-name"), "channels": m.property("audio-out-params/channels"), "speed": m.number("speed"), "tracks": tracks, "warning": warning}) != nil {
			return 0
		}
	}
}
