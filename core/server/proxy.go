package server

import (
	"context"
	"crypto/rand"
	"encoding/hex"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strings"
	"sync"
	"time"

	"mydramatv/core/internal/media"
)

// mediaRoute 表示一条注册在本地媒体代理中的临时播放路由。
type mediaRoute struct {
	id        string
	sourceURL string
	headers   map[string]string
	client    *http.Client
	plan      *media.CENCPlan
	filterAds bool
	createdAt time.Time
}

// MediaProxy 管理本地回环媒体代理，支持红果 CENC 流式解密以及 TVBox m3u8 广告过滤与请求头透传。
type MediaProxy struct {
	mu     sync.RWMutex
	routes map[string]*mediaRoute
}

// NewMediaProxy 创建并返回一个新的本地媒体代理实例。
// 返回值：
//   - *MediaProxy: 初始化完成的媒体代理管理器
func NewMediaProxy() *MediaProxy {
	return &MediaProxy{
		routes: make(map[string]*mediaRoute),
	}
}

// randomRouteID 生成一个 16 字节随机十六进制路由标识。
// 返回值：
//   - string: 32 位小写十六进制随机字符串
func randomRouteID() string {
	var b [16]byte
	_, _ = rand.Read(b[:])
	return hex.EncodeToString(b[:])
}

// pruneLocked 在持有写锁的前提下清理超过 2 小时的过期代理路由，防止内存持续增长。
func (p *MediaProxy) pruneLocked() {
	cutoff := time.Now().Add(-2 * time.Hour)
	for k, r := range p.routes {
		if r.createdAt.Before(cutoff) {
			delete(p.routes, k)
		}
	}
}

// RegisterCENC 注册一条带 AES-128-CTR 流式解密的 MP4 播放路由。
// 参数：
//   - ctx: 探测加密头使用的上下文
//   - client: 上游拉流使用的 HTTP 客户端
//   - sourceURL: 上游加密 MP4 视频地址
//   - headers: 访问上游地址所需的自定义请求头
//   - keyHex: 十六进制字符串格式的 16 字节解密密钥
//
// 返回值：
//   - string: 相对路径格式的本地代理播放路径（如 /proxy/cenc/<id>.mp4）
//   - error: 密钥解码失败或 MP4 头部探测失败时返回错误
func (p *MediaProxy) RegisterCENC(ctx context.Context, client *http.Client, sourceURL string, headers map[string]string, keyHex string) (string, error) {
	keyBytes, err := hex.DecodeString(strings.TrimSpace(keyHex))
	if err != nil {
		return "", fmt.Errorf("解析解密密钥失败: %w", err)
	}
	plan, err := media.NewCENCPlan(ctx, client, sourceURL, headers, keyBytes)
	if err != nil {
		return "", fmt.Errorf("初始化流式解密失败: %w", err)
	}
	id := randomRouteID()
	p.mu.Lock()
	p.pruneLocked()
	p.routes[id] = &mediaRoute{
		id:        id,
		sourceURL: sourceURL,
		headers:   headers,
		client:    client,
		plan:      plan,
		createdAt: time.Now(),
	}
	p.mu.Unlock()
	return "/proxy/cenc/" + id + ".mp4", nil
}

// RegisterStream 注册一条通用媒体流代理路由，用于透传 Referer/UA 或对 m3u8 列表执行去广告重写。
// 参数：
//   - client: 上游拉流使用的 HTTP 客户端
//   - sourceURL: 上游视频或 m3u8 播放列表地址
//   - headers: 上游所需的自定义 HTTP 请求头
//   - filterAds: 是否对点播 m3u8 列表启用插播广告切片过滤
//
// 返回值：
//   - string: 相对路径格式的本地代理播放路径
func (p *MediaProxy) RegisterStream(client *http.Client, sourceURL string, headers map[string]string, filterAds bool) string {
	id := randomRouteID()
	ext := ".m3u8"
	lower := strings.ToLower(sourceURL)
	if strings.Contains(lower, ".mp4") && !strings.Contains(lower, ".m3u8") {
		ext = ".mp4"
	}
	p.mu.Lock()
	p.pruneLocked()
	p.routes[id] = &mediaRoute{
		id:        id,
		sourceURL: sourceURL,
		headers:   headers,
		client:    client,
		filterAds: filterAds,
		createdAt: time.Now(),
	}
	p.mu.Unlock()
	return "/proxy/stream/" + id + ext
}

// HandleCENC 处理播放器发起的本地 CENC 解密流 HTTP 请求。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象
func (p *MediaProxy) HandleCENC(w http.ResponseWriter, r *http.Request) {
	id := strings.TrimPrefix(r.URL.Path, "/proxy/cenc/")
	id = strings.TrimSuffix(id, ".mp4")
	p.mu.RLock()
	rt := p.routes[id]
	p.mu.RUnlock()
	if rt == nil || rt.plan == nil {
		http.NotFound(w, r)
		return
	}
	rt.plan.ServeHTTP(r.Context(), w, r)
}

// HandleStream 处理通用媒体流和 m3u8 广告过滤代理请求。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象
func (p *MediaProxy) HandleStream(w http.ResponseWriter, r *http.Request) {
	id := strings.TrimPrefix(r.URL.Path, "/proxy/stream/")
	if dot := strings.IndexByte(id, '.'); dot > 0 {
		id = id[:dot]
	}
	p.mu.RLock()
	rt := p.routes[id]
	p.mu.RUnlock()
	if rt == nil {
		http.NotFound(w, r)
		return
	}

	target := rt.sourceURL
	if rawSub := r.URL.Query().Get("u"); rawSub != "" {
		target = rawSub
	}
	client := rt.client
	if client == nil {
		client = http.DefaultClient
	}

	upReq, err := http.NewRequestWithContext(r.Context(), r.Method, target, nil)
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	for k, v := range rt.headers {
		upReq.Header.Set(k, v)
	}
	if rng := r.Header.Get("Range"); rng != "" {
		upReq.Header.Set("Range", rng)
	}

	resp, err := client.Do(upReq)
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadGateway)
		return
	}
	defer resp.Body.Close()

	ct := strings.ToLower(resp.Header.Get("Content-Type"))
	isM3U8 := strings.Contains(ct, "mpegurl") || strings.Contains(strings.ToLower(target), ".m3u8")

	if isM3U8 && resp.StatusCode == http.StatusOK {
		rawBytes, rerr := io.ReadAll(io.LimitReader(resp.Body, 4<<20))
		if rerr != nil {
			http.Error(w, rerr.Error(), http.StatusBadGateway)
			return
		}
		text := string(rawBytes)
		if rt.filterAds {
			text, _ = media.FilterM3U8Ads(text)
		}
		rewritten := rewriteM3U8URLs(text, resp.Request.URL, "/proxy/stream/"+id+".m3u8")
		w.Header().Set("Content-Type", "application/vnd.apple.mpegurl")
		w.Header().Set("Cache-Control", "no-store")
		w.WriteHeader(http.StatusOK)
		_, _ = io.WriteString(w, rewritten)
		return
	}

	for _, hdr := range []string{"Content-Type", "Content-Length", "Content-Range", "Accept-Ranges"} {
		if v := resp.Header.Get(hdr); v != "" {
			w.Header().Set(hdr, v)
		}
	}
	w.WriteHeader(resp.StatusCode)
	_, _ = io.Copy(w, resp.Body)
}

// rewriteM3U8URLs 将 m3u8 内的相对分片/子列表地址解析为绝对 URL，并继续经由本地代理路径透传请求头。
// 参数：
//   - body: 原始或已过滤广告的 m3u8 文本
//   - baseURL: 当前 m3u8 的上游基准 URL
//   - proxyPath: 本地代理路由路径前缀
//
// 返回值：
//   - string: 重写完成后的 m3u8 文本
func rewriteM3U8URLs(body string, baseURL *url.URL, proxyPath string) string {
	lines := strings.Split(strings.ReplaceAll(body, "\r\n", "\n"), "\n")
	out := make([]string, 0, len(lines))
	for _, line := range lines {
		trimmed := strings.TrimSpace(line)
		if trimmed == "" || strings.HasPrefix(trimmed, "#") {
			out = append(out, line)
			continue
		}
		ref, err := url.Parse(trimmed)
		if err != nil {
			out = append(out, line)
			continue
		}
		resolved := baseURL.ResolveReference(ref).String()
		out = append(out, proxyPath+"?u="+url.QueryEscape(resolved))
	}
	return strings.Join(out, "\n")
}
