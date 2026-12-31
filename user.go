package main

import (
	"fmt"
	"net/url"
	"strings"
)

// UserInfo returns the signed-in user's nickname and avatar.
//
// Endpoint: POST https://drive.tencent.com/api/open/drive/user/info with the
// TDheader mcp_token ticket, the same auth as file/list. Without a ticket the
// route answers retcode 12100 "尚未登录", while unknown routes answer retcode 12
// "rpc name ... invalid", so the route exists on the open service. Its response
// fields are not documented publicly, so several plausible field names are
// accepted and missing values simply stay empty (the UI then falls back to
// "腾讯网盘" and a default avatar).
func (a *App) UserInfo() (Obj, error) {
	r, e := a.api("user/info", Obj{})
	if e != nil {
		return nil, e
	}
	nick, avatar, uid := profile(r)
	return Obj{"nick": nick, "avatar": avatar, "uid": uid}, nil
}

var profileContainers = []string{"user_info", "userInfo", "user", "profile", "account_info", "account", "info"}
var nickKeys = []string{"nickname", "nick_name", "nickName", "nick", "display_name", "displayName", "user_name", "userName", "name"}
var avatarKeys = []string{"avatar", "avatar_url", "avatarUrl", "picture", "head_url", "headUrl", "headimgurl", "head_img_url", "photo", "icon"}
var uidKeys = []string{"user_id", "uid", "userId", "uin", "open_id", "openid"}

func text(o Obj, keys []string) string {
	for _, k := range keys {
		switch v := o[k].(type) {
		case string:
			if s := strings.TrimSpace(v); s != "" && len(s) <= 2048 {
				return s
			}
		case float64:
			if v != 0 {
				return fmt.Sprintf("%.0f", v)
			}
		}
	}
	return ""
}

func profile(r Obj) (nick, avatar, uid string) {
	candidates := []Obj{r}
	for _, k := range profileContainers {
		if o, ok := r[k].(Obj); ok {
			candidates = append(candidates, o)
			for _, kk := range profileContainers {
				if oo, ok := o[kk].(Obj); ok {
					candidates = append(candidates, oo)
				}
			}
		}
	}
	for _, o := range candidates {
		if nick == "" {
			nick = text(o, nickKeys)
		}
		if avatar == "" {
			avatar = text(o, avatarKeys)
		}
		if uid == "" {
			uid = text(o, uidKeys)
		}
	}
	if len([]rune(nick)) > 64 {
		nick = string([]rune(nick)[:64])
	}
	if strings.HasPrefix(avatar, "//") {
		avatar = "https:" + avatar
	}
	if u, e := url.Parse(avatar); e != nil || u.Scheme != "https" || u.Host == "" {
		avatar = ""
	}
	return
}
