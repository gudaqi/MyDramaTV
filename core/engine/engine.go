// Package engine 提供面向 Android / Android TV 的 gomobile 绑定入口。
// 仅导出基础类型签名，避免 gomobile 生成复杂桥接代码。
package engine

import (
	"errors"
	"sync"

	"mydramatv/core/server"
)

var (
	mu  sync.Mutex
	srv *server.Server
)

// Start 在本机回环地址 (127.0.0.1) 启动共享核心 HTTP 服务（包含红果短剧、TVBox 影视/直播与流式解密代理）。
// 参数：
//   - dataDir: Android 应用私有文件目录路径（用于保存匿名设备配置、本地缓存等）
//
// 返回值：
//   - int: 实际监听的本地端口号
//   - error: 启动失败时返回具体错误
func Start(dataDir string) (int, error) {
	mu.Lock()
	defer mu.Unlock()
	if srv != nil {
		return srv.Port(), nil
	}
	s, err := server.Start(dataDir)
	if err != nil {
		return 0, err
	}
	srv = s
	return s.Port(), nil
}

// Port 返回当前正在运行的本地核心服务端口号；若服务尚未启动则返回 0。
// 返回值：
//   - int: 本地监听端口，未启动时为 0
func Port() int {
	mu.Lock()
	defer mu.Unlock()
	if srv == nil {
		return 0
	}
	return srv.Port()
}

// Stop 优雅关闭本地核心 HTTP 服务并释放端口资源。
// 返回值：
//   - error: 关闭过程中发生的错误，若服务未运行则返回 nil
func Stop() error {
	mu.Lock()
	defer mu.Unlock()
	if srv == nil {
		return nil
	}
	err := srv.Close()
	srv = nil
	if err != nil && !errors.Is(err, server.ErrClosed) {
		return err
	}
	return nil
}
