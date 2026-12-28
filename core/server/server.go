package server

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"sync"
	"time"

	"mydramatv/core/internal/hg"
	"mydramatv/core/internal/tvbox"
)

// ErrClosed 表示本地核心服务已被关闭。
var ErrClosed = errors.New("core server closed")

// searchCacheEntry 保存短期影视搜索缓存，避免重复搜索相同片名等待网络。
type searchCacheEntry struct {
	items     []tvVodDTO
	createdAt time.Time
}

// liveCacheEntry 保存电视直播 M3U 解析结果缓存，避免切换页面反复从网络拉取大列表。
type liveCacheEntry struct {
	groups    []tvbox.LiveGroup
	createdAt time.Time
}

// homeCacheEntry 保存影视站点首页缓存，切回页面秒开不重复转圈。
type homeCacheEntry struct {
	categories []tvbox.Category
	items      []tvVodDTO
	createdAt  time.Time
}

// Server 封装了本地 HTTP API 服务、红果短剧协议客户端、TVBox 影视/直播客户端与本地流媒体代理。
type Server struct {
	dataDir string
	port    int
	ln      net.Listener
	httpSrv *http.Server
	hg      *hg.Client
	tv      *tvbox.Client
	proxy   *MediaProxy

	siteMu      sync.RWMutex
	siteOrder   []string
	sites       map[string]tvbox.Site
	siteBadTil  map[string]time.Time // 记录最近超时或不可达站点的冷却截止时间
	searchMu    sync.RWMutex
	searchCache map[string]searchCacheEntry
	liveMu      sync.RWMutex
	liveCache   map[string]liveCacheEntry
	homeMu         sync.RWMutex
	homeCache      map[string]homeCacheEntry
	blockedCats    map[string]map[string]bool     // 记录每个站点被过滤的少儿不宜分类 ID
	parentChildren map[string]map[string][]string // 记录每个站点顶级父分类 ID -> 安全子分类 ID 列表
}

// Start 在本机回环地址 127.0.0.1 上随机分配空闲端口启动核心 HTTP 服务。
// 参数：
//   - dataDir: 本地数据存储目录，用于存放红果匿名设备档案等状态文件
//
// 返回值：
//   - *Server: 运行中的服务实例
//   - error: 初始化客户端或监听端口失败时返回错误
func Start(dataDir string) (*Server, error) {
	if dataDir == "" {
		dataDir = os.TempDir()
	}
	if err := os.MkdirAll(dataDir, 0o755); err != nil {
		return nil, fmt.Errorf("创建数据目录失败: %w", err)
	}

	hgClient, err := hg.New(hg.Config{
		ProfileDir: filepath.Join(dataDir, "hongguo"),
		Direct:     true,
	})
	if err != nil {
		return nil, fmt.Errorf("初始化红果客户端失败: %w", err)
	}

	tvClient := tvbox.New(tvbox.Config{
		ProfileDir: filepath.Join(dataDir, "tvbox"),
	})

	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return nil, fmt.Errorf("监听本地端口失败: %w", err)
	}
	tcpAddr := ln.Addr().(*net.TCPAddr)

	s := &Server{
		dataDir:     dataDir,
		port:        tcpAddr.Port,
		ln:          ln,
		hg:          hgClient,
		tv:          tvClient,
		proxy:       NewMediaProxy(),
		sites:       make(map[string]tvbox.Site),
		siteBadTil:  make(map[string]time.Time),
		searchCache: make(map[string]searchCacheEntry),
		liveCache:   make(map[string]liveCacheEntry),
		homeCache:      make(map[string]homeCacheEntry),
		blockedCats:    make(map[string]map[string]bool),
		parentChildren: make(map[string]map[string][]string),
	}

	// 按稳定顺序初始化默认公开 CMS 影视站索引
	for _, site := range tvbox.BuiltinCineFlowSites() {
		s.siteOrder = append(s.siteOrder, site.Key)
		s.sites[site.Key] = site
	}

	mux := http.NewServeMux()
	s.registerRoutes(mux)

	s.httpSrv = &http.Server{
		Handler:           mux,
		ReadHeaderTimeout: 15 * time.Second,
	}

	go func() {
		_ = s.httpSrv.Serve(ln)
	}()

	return s, nil
}

// Port 返回服务当前监听的本地 TCP 端口号。
// 返回值：
//   - int: 本地回环端口号
func (s *Server) Port() int {
	return s.port
}

// Close 优雅关闭本地 HTTP 服务并释放网络监听资源。
// 返回值：
//   - error: 关闭过程中发生的错误
func (s *Server) Close() error {
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	return s.httpSrv.Shutdown(ctx)
}

// registerRoutes 将所有红果短剧、电视直播、影视点播及本地媒体代理路由注册到 ServeMux。
// 参数：
//   - mux: Go 标准库 HTTP 路由复用器
func (s *Server) registerRoutes(mux *http.ServeMux) {
	// 健康检查
	mux.HandleFunc("/api/health", s.handleHealth)

	// 红果短剧 API
	mux.HandleFunc("/api/hg/discover", s.handleHGDiscover)
	mux.HandleFunc("/api/hg/search", s.handleHGSearch)
	mux.HandleFunc("/api/hg/hot", s.handleHGHotSearch)
	mux.HandleFunc("/api/hg/rank", s.handleHGRank)
	mux.HandleFunc("/api/hg/series", s.handleHGSeriesDetail)
	mux.HandleFunc("/api/hg/episodes", s.handleHGEpisodes)
	mux.HandleFunc("/api/hg/play", s.handleHGPlay)
	mux.HandleFunc("/api/hg/image", s.handleHGImage)
	mux.HandleFunc("/api/hg/reset-device", s.handleHGResetDevice)

	// 电视直播 & 影视点播 API
	mux.HandleFunc("/api/tv/live", s.handleTVLive)
	mux.HandleFunc("/api/tv/live-play", s.handleTVLivePlay)
	mux.HandleFunc("/api/tv/sites", s.handleTVSites)
	mux.HandleFunc("/api/tv/load-config", s.handleTVLoadConfig)
	mux.HandleFunc("/api/tv/home", s.handleTVHome)
	mux.HandleFunc("/api/tv/category", s.handleTVCategory)
	mux.HandleFunc("/api/tv/search", s.handleTVSearch)
	mux.HandleFunc("/api/tv/detail", s.handleTVDetail)
	mux.HandleFunc("/api/tv/play", s.handleTVPlay)

	// 本地媒体流代理（红果 CENC 流式解密 & HLS 去广告/密钥/分片代理）
	mux.HandleFunc("/proxy/cenc/", s.proxy.HandleCENC)
	mux.HandleFunc("/proxy/stream/", s.proxy.HandleStream)
}

// handleHealth 返回本地核心服务运行状态和端口号，供客户端启动探活使用。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象
func (s *Server) handleHealth(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, map[string]any{
		"ok":   true,
		"port": s.port,
	})
}

// baseURL 构造本机回环基础访问地址，用于拼接返回给播放器的本地代理 URL。
// 返回值：
//   - string: 形如 "http://127.0.0.1:<port>" 的基础地址
func (s *Server) baseURL() string {
	return fmt.Sprintf("http://127.0.0.1:%d", s.port)
}

// writeJSON 以 UTF-8 JSON 格式向客户端写入响应体。
// 参数：
//   - w: HTTP 响应写入器
//   - status: HTTP 状态码
//   - payload: 需要序列化为 JSON 的数据结构
func writeJSON(w http.ResponseWriter, status int, payload any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(payload)
}

// writeError 以统一 JSON 错误结构返回异常信息。
// 参数：
//   - w: HTTP 响应写入器
//   - status: HTTP 状态码
//   - err: 具体错误对象
func writeError(w http.ResponseWriter, status int, err error) {
	msg := ""
	if err != nil {
		msg = err.Error()
	}
	writeJSON(w, status, map[string]any{
		"error": msg,
	})
}
