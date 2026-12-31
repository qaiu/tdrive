package main

import (
	"errors"
	"fmt"
	wr "github.com/wailsapp/wails/v2/pkg/runtime"
	"net/url"
	"strings"
)

func (a *App) api(route string, data Obj) (Obj, error) {
	a.mu.Lock()
	t := a.ticket
	a.mu.Unlock()
	return request(a.ctx, "/api/open/drive/"+route, t, nil, data)
}
func fullName(n, x string, folder bool) string {
	x = strings.TrimLeft(strings.TrimSpace(x), ".")
	if folder || x == "" || strings.EqualFold(x, "folder") || strings.ContainsAny(x, "/\\") || strings.HasSuffix(strings.ToLower(n), "."+strings.ToLower(x)) {
		return n
	}
	return n + "." + x
}
func (a *App) List(dir string) ([]Obj, error) {
	rows := []Obj{}
	marker := ""
	seen := map[string]bool{}
	for {
		if seen[marker] || len(seen) >= 500 {
			return nil, errors.New("目录分页错误")
		}
		seen[marker] = true
		q := url.Values{"count": {"20"}, "marker": {marker}, "order_by": {"modify_time"}, "descending": {"true"}}
		if dir != "" {
			q.Set("dir_id", dir)
		}
		r, e := a.api("file/list?"+q.Encode(), nil)
		if e != nil {
			return nil, e
		}
		entries, _ := r["files"].([]any)
		for _, v := range entries {
			f, ok := v.(Obj)
			if !ok || str(f, "file_id") == "" {
				continue
			}
			folder := f["file_type"] == nil || fmt.Sprint(f["file_type"]) == "0"
			rows = append(rows, Obj{"file_id": str(f, "file_id"), "file_type": f["file_type"], "name": fullName(str(f, "name"), str(f, "ext"), folder), "ext": str(f, "ext"), "modify_time": f["modify_time"], "size": f["size"]})
		}
		if r["has_more"] != true {
			break
		}
		marker = str(r, "next_marker")
	}
	return rows, nil
}
func (a *App) Change(action, id, arg string) error {
	var e error
	switch action {
	case "mkdir":
		_, e = a.api("dir/create", Obj{"parent_id": id, "name": arg})
	case "rename":
		_, e = a.api("file/rename", Obj{"file_id": id, "new_name": arg})
	case "copy":
		_, e = a.api("file/copy", Obj{"src_file_ids": []string{id}, "dest_dir_id": arg, "conflict_strategy": "rename"})
	case "move":
		_, e = a.api("file/move", Obj{"file_id": id, "dest_dir_id": arg})
	case "delete":
		answer, err := wr.MessageDialog(a.ctx, wr.MessageDialogOptions{Type: wr.QuestionDialog, Title: "删除云端文件", Message: "从网盘删除「" + arg + "」？", Buttons: []string{"Yes", "No"}, DefaultButton: "No", CancelButton: "No"})
		if err != nil {
			return err
		}
		if answer != "Yes" {
			return errors.New("已取消删除")
		}
		_, e = a.api("file/delete", Obj{"file_id": id})
	default:
		return errors.New("未知操作")
	}
	return e
}
