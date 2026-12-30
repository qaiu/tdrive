package main

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strings"
	"time"
)

func str(o Obj, k string) string { s, _ := o[k].(string); return s }
func num(o Obj, k string) int    { v, _ := o[k].(float64); return int(v) }

var client = &http.Client{Timeout: 35 * time.Second, CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}

func request(ctx context.Context, path, ticket string, form url.Values, data Obj) (Obj, error) {
	method := "GET"
	var reader io.Reader
	if form != nil {
		method = "POST"
		reader = strings.NewReader(form.Encode())
	}
	if data != nil {
		method = "POST"
		b, _ := json.Marshal(data)
		reader = strings.NewReader(string(b))
	}
	req, err := http.NewRequestWithContext(ctx, method, host+path, reader)
	if err != nil {
		return nil, err
	}
	if form != nil {
		req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	} else {
		if ticket == "" {
			return nil, errors.New("请先登录")
		}
		req.Header.Set("Content-Type", "application/json")
		req.Header.Set("TDheader", "mcp_token="+ticket)
	}
	resp, err := client.Do(req)
	if err != nil {
		return nil, errors.New("网络连接失败，请重试")
	}
	defer resp.Body.Close()
	var raw Obj
	if json.NewDecoder(io.LimitReader(resp.Body, 8<<20)).Decode(&raw) != nil {
		return nil, fmt.Errorf("响应异常 HTTP %d", resp.StatusCode)
	}
	if form != nil && str(raw, "error") != "" {
		return raw, nil
	}
	if resp.StatusCode != 200 {
		return nil, fmt.Errorf("HTTP %d", resp.StatusCode)
	}
	if form != nil {
		return raw, nil
	}
	result, ok := raw["result"].(Obj)
	if !ok || raw["retcode"] != float64(0) || num(result, "code") != 0 {
		return nil, fmt.Errorf("网盘请求失败 (%v / %d)", raw["retcode"], num(result, "code"))
	}
	if items, ok := result["items"].([]any); ok {
		for _, v := range items {
			if o, ok := v.(Obj); ok && num(o, "code") != 0 {
				return nil, errors.New("部分文件操作失败")
			}
		}
	}
	return result, nil
}
