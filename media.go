package main

import (
	"io"
	"net/http"
	"net/url"
	"os"
	"strings"
	"time"
)

var mediaClient = &http.Client{Timeout: 6 * time.Hour, CheckRedirect: func(req *http.Request, via []*http.Request) error {
	if len(via) > 6 || req.URL.Scheme != "https" || req.URL.User != nil {
		return http.ErrUseLastResponse
	}
	return nil
}}

// WebView receives only the file stream. Credentials stay on the API connection.
func (a *App) media(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	types := map[string]string{"image": "image/jpeg", "video": "video/mp4", "audio": "audio/mpeg", "pdf": "application/pdf", "text": "text/plain; charset=utf-8", "webm": "video/webm", "ogg": "audio/ogg", "wav": "audio/wav", "png": "image/png", "webp": "image/webp", "gif": "image/gif"}
	contentType, ok := types[q.Get("type")]
	if r.URL.Path != "/media" || !ok || q.Get("id") == "" || r.Method != "GET" {
		http.NotFound(w, r)
		return
	}
	if q.Get("offline") == "1" {
		path, e := a.local(q.Get("id"))
		if e != nil {
			http.NotFound(w, r)
			return
		}
		f, e := os.Open(path)
		if e != nil {
			http.NotFound(w, r)
			return
		}
		defer f.Close()
		w.Header().Set("Content-Type", contentType)
		w.Header().Set("X-Content-Type-Options", "nosniff")
		w.Header().Set("Content-Security-Policy", "default-src 'none'; sandbox")
		w.Header().Set("Cache-Control", "no-store")
		http.ServeContent(w, r, "", time.Time{}, f)
		return
	}
	result, err := a.api("file/download", Obj{"file_id": q.Get("id")})
	u, parseErr := url.Parse(str(result, "download_url"))
	if err != nil || parseErr != nil || u.Scheme != "https" || u.User != nil || u.Hostname() == "" {
		http.Error(w, "unavailable", 502)
		return
	}
	req, err := http.NewRequestWithContext(r.Context(), "GET", u.String(), nil)
	if err != nil {
		http.Error(w, "invalid", 502)
		return
	}
	if part := r.Header.Get("Range"); strings.HasPrefix(part, "bytes=") && !strings.Contains(part, ",") {
		req.Header.Set("Range", part)
	}
	resp, err := mediaClient.Do(req)
	if err != nil {
		http.Error(w, "offline", 502)
		return
	}
	defer resp.Body.Close()
	if resp.StatusCode != 200 && resp.StatusCode != 206 {
		http.Error(w, "unavailable", 502)
		return
	}
	w.Header().Set("Content-Type", contentType)
	w.Header().Set("X-Content-Type-Options", "nosniff")
	w.Header().Set("Content-Security-Policy", "default-src 'none'; sandbox")
	w.Header().Set("Cache-Control", "no-store")
	for _, k := range []string{"Accept-Ranges", "Content-Range", "Content-Length"} {
		if v := resp.Header.Get(k); v != "" {
			w.Header().Set(k, v)
		}
	}
	w.WriteHeader(resp.StatusCode)
	io.Copy(w, resp.Body)
}
