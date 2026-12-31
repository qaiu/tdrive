package main

import (
	"crypto/rand"
	"encoding/hex"
	"errors"
	wr "github.com/wailsapp/wails/v2/pkg/runtime"
	"github.com/zalando/go-keyring"
	"net/url"
	"runtime"
	"time"
)

func (a *App) Restore() bool {
	a.mu.Lock()
	defer a.mu.Unlock()
	t, e := keyring.Get(service, "account")
	if e == nil {
		a.ticket = t
	}
	return a.ticket != ""
}
func (a *App) Login(browser bool) (Obj, error) {
	a.mu.Lock()
	defer a.mu.Unlock()
	b := make([]byte, 16)
	if _, e := rand.Read(b); e != nil {
		return nil, e
	}
	f := url.Values{"client_id": {"tdrive-cli"}, "agent_name": {"T盘"}, "device_name": {runtime.GOOS}, "device_id": {hex.EncodeToString(b)}}
	r, e := request(a.ctx, "/oauth/v2/device/code", "", f, nil)
	if e != nil {
		return nil, e
	}
	u := str(r, "user_code")
	a.code = str(r, "device_code")
	if u == "" || a.code == "" || num(r, "expires_in") <= 0 {
		return nil, errors.New("设备授权暂不可用")
	}
	a.expiry = time.Now().Add(time.Duration(num(r, "expires_in")) * time.Second)
	a.delay = time.Duration(max(1, num(r, "interval"))) * time.Second
	a.next = time.Now().Add(a.delay)
	link := host + "/scenario/mcp-tickets/auth?user_code=" + url.QueryEscape(u) + "&agent_name=" + url.QueryEscape("T盘")
	if browser {
		wr.BrowserOpenURL(a.ctx, link)
	}
	return Obj{"code": u, "qr": link, "ttl": num(r, "expires_in")}, nil
}
func (a *App) Poll() (string, error) {
	a.mu.Lock()
	defer a.mu.Unlock()
	if a.code == "" || time.Now().After(a.expiry) {
		return "", errors.New("授权已过期")
	}
	if time.Now().Before(a.next) {
		return "wait", nil
	}
	r, e := request(a.ctx, "/oauth/v2/device/token", "", url.Values{"client_id": {"tdrive-cli"}, "grant_type": {"urn:ietf:params:oauth:grant-type:device_code"}, "device_code": {a.code}}, nil)
	if e != nil {
		return "", e
	}
	if str(r, "error") == "slow_down" {
		a.delay += 5 * time.Second
	}
	a.next = time.Now().Add(a.delay)
	if str(r, "error") == "authorization_pending" || str(r, "error") == "slow_down" {
		return "wait", nil
	}
	t := str(r, "ticket_id")
	if t == "" || time.Now().After(a.expiry) {
		return "", errors.New("授权失败或已取消")
	}
	return a.storeTicket(t)
}
func (a *App) storeTicket(t string) (string, error) {
	a.ticket = t
	a.code = ""
	if keyring.Set(service, "account", t) != nil {
		return "session", nil
	}
	return "ok", nil
}
func (a *App) Logout() error {
	a.cancelUploads()
	a.player.stop()
	a.queue.stop()
	a.mu.Lock()
	defer a.mu.Unlock()
	a.pair = nil
	a.ticket = ""
	a.code = ""
	if e := keyring.Delete(service, "account"); e != nil && !errors.Is(e, keyring.ErrNotFound) {
		return errors.New("请在系统凭证管理中检查保存的登录信息")
	}
	return nil
}
func (a *App) Invite() {
	wr.BrowserOpenURL(a.ctx, "https://www.workbuddy.cn/events/invitee/?inviteCode=k2fzgc1mx&fromSource=invite_general")
}
