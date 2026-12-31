package main

import (
	"context"
	"embed"
	"github.com/wailsapp/wails/v2"
	"github.com/wailsapp/wails/v2/pkg/options"
	"github.com/wailsapp/wails/v2/pkg/options/assetserver"
	"github.com/wailsapp/wails/v2/pkg/options/linux"
	"io/fs"
	"net/http"
	"os"
	"runtime"
	"sync"
	"time"
)

//go:embed all:frontend/dist
var ui embed.FS

const host = "https://drive.tencent.com"
const service = "cn.qaiu.tdrive.desktop"

type Obj = map[string]any
type App struct {
	ctx          context.Context
	mu           sync.Mutex
	ticket, code string
	expiry, next time.Time
	delay        time.Duration
	pair         *pairSession
	player       player
	queue        queue
	ups          uploads
}

func main() {
	if len(os.Args) == 2 && os.Args[1] == "--tdrive-mpv" {
		os.Exit(playerMain(os.Stdin, os.Stdout))
	}
	a := &App{}
	root, _ := fs.Sub(ui, "frontend/dist")
	icon, _ := ui.ReadFile("frontend/dist/cloud.png")
	err := wails.Run(&options.App{Title: "T盘", Frameless: runtime.GOOS == "windows", Width: 1160, Height: 800, MinWidth: 840, MinHeight: 600,
		DragAndDrop: &options.DragAndDrop{EnableFileDrop: true, DisableWebViewDrop: true},
		AssetServer: &assetserver.Options{Assets: root, Handler: http.HandlerFunc(a.media)}, Linux: &linux.Options{Icon: icon},
		OnShutdown: func(ctx context.Context) { a.cancelUploads(); a.player.stop(); a.queue.stop() }, OnStartup: func(ctx context.Context) { a.ctx = ctx }, Bind: []interface{}{a}})
	if err != nil {
		println(err.Error())
	}
}
