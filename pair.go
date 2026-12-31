package main

import (
	"bytes"
	"context"
	"crypto/aes"
	"crypto/cipher"
	"crypto/rand"
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"net/http"
	"runtime"
	"time"
)

const relay = "https://tdrive-pair.qaiu00.workers.dev/"

type pairSession struct {
	receiver, id string
	key          []byte
	until        time.Time
}

func (p *pairSession) call(ctx context.Context, op string) ([]byte, error) {
	ctx, cancel := context.WithTimeout(ctx, 9*time.Second)
	defer cancel()
	req, _ := http.NewRequestWithContext(ctx, "POST", relay+op, bytes.NewReader([]byte{0}))
	req.Header.Set("X-Session", p.id)
	req.Header.Set("X-Receiver", p.receiver)
	client := http.Client{CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}
	res, err := client.Do(req)
	if err != nil {
		return nil, errors.New("中转连接失败，可使用微信扫码")
	}
	defer res.Body.Close()
	if res.StatusCode == 410 {
		return nil, errors.New("二维码已失效")
	}
	if res.StatusCode == 204 || res.StatusCode == 201 {
		return nil, nil
	}
	if res.StatusCode != 200 {
		return nil, fmt.Errorf("中转服务 HTTP %d", res.StatusCode)
	}
	return io.ReadAll(io.LimitReader(res.Body, 8401))
}
func (a *App) PairStart() (Obj, error) {
	b := make([]byte, 64)
	if _, err := rand.Read(b); err != nil {
		return nil, err
	}
	receiver := hex.EncodeToString(b[:32])
	id := fmt.Sprintf("%x", sha256.Sum256([]byte(receiver)))
	p := &pairSession{receiver, id, b[32:], time.Now().Add(120 * time.Second)}
	if _, err := p.call(a.ctx, "start"); err != nil {
		return nil, err
	}
	a.mu.Lock()
	defer a.mu.Unlock()
	a.code = ""
	a.pair = p
	payload := fmt.Sprintf("tdrive:1:%s:%x:%s:%d", id, p.key, runtime.GOOS, p.until.Unix())
	pin := fmt.Sprintf("%X", sha256.Sum256([]byte(payload)))[:6]
	return Obj{"qr": payload, "code": pin, "ttl": 120}, nil
}
func (a *App) CancelLogin() {
	a.mu.Lock()
	p := a.pair
	a.code = ""
	a.pair = nil
	a.mu.Unlock()
	if p != nil {
		go p.call(a.ctx, "cancel")
	}
}
func (p *pairSession) open(data []byte) (string, error) {
	err := errors.New("手机授权验证失败")
	if len(data) < 30 || len(data) > 8220 {
		return "", err
	}
	block, _ := aes.NewCipher(p.key)
	g, _ := cipher.NewGCM(block)
	plain, e := g.Open(nil, data[:12], data[12:], []byte(p.id))
	if e != nil {
		return "", err
	}
	for _, b := range plain {
		if b < 33 || b > 126 {
			return "", err
		}
	}
	return string(plain), nil
}
func (a *App) PairPoll() (string, error) {
	a.mu.Lock()
	p := a.pair
	a.mu.Unlock()
	if p == nil || time.Now().After(p.until) {
		return "", errors.New("二维码已过期")
	}
	data, e := p.call(a.ctx, "take")
	if e != nil {
		return "", e
	}
	if len(data) == 0 {
		return "wait", nil
	}
	t, e := p.open(data)
	if e != nil {
		return "", e
	}
	if _, e = request(a.ctx, "/api/open/drive/file/list?count=1", t, nil, nil); e != nil {
		return "", errors.New("手机授权不可用于这台电脑，请改用官方扫码")
	}
	a.mu.Lock()
	defer a.mu.Unlock()
	if p != a.pair || time.Now().After(p.until) {
		return "", errors.New("授权已取消或过期")
	}
	a.pair = nil
	return a.storeTicket(t)
}
