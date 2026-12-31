package main

import "testing"

func TestProfile(t *testing.T) {
	cases := []struct {
		in                Obj
		nick, avatar, uid string
	}{
		{Obj{"name": "小明", "picture": "https://example.com/a.png", "uid": "123456"}, "小明", "https://example.com/a.png", "123456"},
		{Obj{"user_info": Obj{"nickname": "阿花", "avatar_url": "//cdn.example.com/b.jpg", "user_id": float64(42)}}, "阿花", "https://cdn.example.com/b.jpg", "42"},
		{Obj{"user": Obj{"profile": Obj{"nick_name": "N"}}}, "N", "", ""},
		{Obj{"avatar": "http://insecure.example.com/x.png"}, "", "", ""},
		{Obj{}, "", "", ""},
	}
	for _, c := range cases {
		n, a, u := profile(c.in)
		if n != c.nick || a != c.avatar || u != c.uid {
			t.Errorf("profile(%v) = %q %q %q", c.in, n, a, u)
		}
	}
}
