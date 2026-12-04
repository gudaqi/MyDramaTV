package server

import (
	"bufio"
	"bytes"
	"context"
	"crypto/rand"
	"encoding/base64"
	"encoding/hex"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"path"
	"regexp"
	"strings"
	"sync"
	"time"

	"mydramatv/core/internal/media"
)

// m3u8URIAttr 用于匹配 HLS 标签中的 URI="..." 属性（如 #EXT-X-KEY 加密密钥、#EXT-X-MAP 初始化分片等）。
var m3u8URIAttr = regexp.MustCompile(`URI="([^"]+)"`)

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

// MediaProxy 管理本地回环媒体代理，支持红果 CENC 流式解密、TVBox m3u8 广告过滤、
// 密钥/子分片后缀还原以及伪装图片 TS 切片兼容处理。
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

const (
	// maxProxyRoutes 限制本地回环代理同时保留的最大路由数，防止长时间刷剧累积内存。
	maxProxyRoutes = 6
	// proxyRouteTTL 单个代理路由的最长空闲保留时长。
	proxyRouteTTL = 15 * time.Minute
)

// pruneLocked 在持有写锁的前提下淘汰超时路由，并将缓存路由总数严格限制在 maxProxyRoutes 以内。
func (p *MediaProxy) pruneLocked() {
	cutoff := time.Now().Add(-proxyRouteTTL)
	for k, r := range p.routes {
		if r.createdAt.Before(cutoff) {
			delete(p.routes, k)
		}
	}
	// 若仍超过上限，持续移除最早创建的路由，确保内存始终保持低水位
	for len(p.routes) >= maxProxyRoutes {
		var oldestKey string
		var oldestTime time.Time
		for k, r := range p.routes {
			if oldestKey == "" || r.createdAt.Before(oldestTime) {
				oldestKey = k
				oldestTime = r.createdAt
			}
		}
		if oldestKey == "" {
			break
		}
		delete(p.routes, oldestKey)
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

// RegisterStream 注册一条通用媒体流代理路由，用于透传请求头并对点播 m3u8 列表执行去广告与分片路径重写。
// 参数：
//   - client: 上游拉流使用的 HTTP 客户端
//   - sourceURL: 上游视频或 m3u8 播放列表地址
//   - headers: 上游所需的自定义 HTTP 请求头
//   - filterAds: 是否对点播 m3u8 列表启用插播广告切片过滤
//
// 返回值：
//   - string: 相对路径格式的本地代理播放路径（如 /proxy/stream/<id>/index.m3u8）
func (p *MediaProxy) RegisterStream(client *http.Client, sourceURL string, headers map[string]string, filterAds bool) string {
	id := randomRouteID()
	ext := detectStreamExt(sourceURL, ".m3u8")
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
	return "/proxy/stream/" + id + "/index" + ext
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

// HandleStream 处理通用媒体流、子 m3u8、AES 密钥及视频切片代理请求。
// 路由格式：/proxy/stream/<id>/<leaf>?u=<base64url-encoded-target>
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象
func (p *MediaProxy) HandleStream(w http.ResponseWriter, r *http.Request) {
	rest := strings.TrimPrefix(r.URL.Path, "/proxy/stream/")
	id := rest
	if slash := strings.IndexByte(rest, '/'); slash > 0 {
		id = rest[:slash]
	} else if dot := strings.IndexByte(rest, '.'); dot > 0 {
		id = rest[:dot]
	}

	p.mu.RLock()
	rt := p.routes[id]
	p.mu.RUnlock()
	if rt == nil {
		http.NotFound(w, r)
		return
	}

	target := rt.sourceURL
	if rawU := r.URL.Query().Get("u"); rawU != "" {
		if decoded, derr := base64.RawURLEncoding.DecodeString(rawU); derr == nil && len(decoded) > 0 {
			target = string(decoded)
		} else {
			target = rawU
		}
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
	if upReq.Header.Get("User-Agent") == "" {
		upReq.Header.Set("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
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
	lowerTarget := strings.ToLower(target)
	looksM3U8 := strings.Contains(ct, "mpegurl") || strings.Contains(lowerTarget, ".m3u8")

	// 读取头部一小段字节用于识别真实文件类型（有些采集站无 .m3u8 后缀或把 TS 伪装成 PNG）
	br := bufio.NewReaderSize(resp.Body, 32<<10)
	peek, _ := br.Peek(512)
	trimmedPeek := bytes.TrimSpace(peek)
	isM3U8 := resp.StatusCode == http.StatusOK && (looksM3U8 || bytes.HasPrefix(trimmedPeek, []byte("#EXTM3U")))

	if isM3U8 {
		rawBytes, rerr := io.ReadAll(io.LimitReader(br, 4<<20))
		if rerr != nil {
			http.Error(w, rerr.Error(), http.StatusBadGateway)
			return
		}
		text := string(rawBytes)
		if rt.filterAds {
			text, _ = media.FilterM3U8Ads(text)
		}
		proxyPrefix := "/proxy/stream/" + id
		rewritten := rewriteM3U8URLs(text, resp.Request.URL, proxyPrefix, len(rt.headers) > 0)
		w.Header().Set("Content-Type", "application/vnd.apple.mpegurl; charset=utf-8")
		w.Header().Set("Cache-Control", "no-store")
		w.WriteHeader(http.StatusOK)
		_, _ = io.WriteString(w, rewritten)
		return
	}

	// 检测并兼容采集站将 MPEG-TS 视频切片伪装成 PNG/JPEG 图片的反爬手段
	skipBytes := detectFakeImageHeaderOffset(peek)
	if skipBytes > 0 {
		_, _ = br.Discard(skipBytes)
		w.Header().Set("Content-Type", "video/mp2t")
		w.WriteHeader(resp.StatusCode)
		_, _ = io.Copy(w, br)
		return
	}

	// 普通视频切片、密钥或直链 MP4 透传
	outCT := resp.Header.Get("Content-Type")
	if strings.HasPrefix(ct, "image/") && strings.HasSuffix(strings.ToLower(r.URL.Path), ".ts") {
		outCT = "video/mp2t"
	}
	if outCT != "" {
		w.Header().Set("Content-Type", outCT)
	}
	for _, hdr := range []string{"Content-Length", "Content-Range", "Accept-Ranges"} {
		if v := resp.Header.Get(hdr); v != "" {
			w.Header().Set(hdr, v)
		}
	}
	w.WriteHeader(resp.StatusCode)
	_, _ = io.Copy(w, br)
}

// detectFakeImageHeaderOffset 检测分片头部是否包含采集站伪造的 PNG/GIF 图片前缀，
// 若在头 256 字节内找到连续两个 188 字节对齐的 MPEG-TS 同步字节 0x47，则返回应跳过的偏移量。
// 参数：
//   - head: 预读的分片头部字节（建议至少 400 字节）
//
// 返回值：
//   - int: 需要剥离的伪造头部字节数；正常分片返回 0
func detectFakeImageHeaderOffset(head []byte) int {
	if len(head) < 380 {
		return 0
	}
	// 已经是标准 TS 包头，无需处理
	if head[0] == 0x47 && head[188] == 0x47 {
		return 0
	}
	// 仅在检测到伪 PNG/GIF/BMP 签名时才搜索真正的 TS 同步头，避免误伤 MP4/AAC/AES 密钥
	isFakePNG := len(head) >= 8 && head[0] == 0x89 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G'
	isFakeGIF := len(head) >= 6 && head[0] == 'G' && head[1] == 'I' && head[2] == 'F'
	if !isFakePNG && !isFakeGIF {
		return 0
	}
	limit := len(head) - 189
	if limit > 256 {
		limit = 256
	}
	for i := 1; i <= limit; i++ {
		if head[i] == 0x47 && head[i+188] == 0x47 {
			return i
		}
	}
	return 0
}

// detectStreamExt 从 URL 路径中提取媒体扩展名，供 ExoPlayer 正确识别 HLS/TS/MP4/KEY 类型。
// 参数：
//   - rawURL: 上游 URL 字符串
//   - fallback: 无法识别后缀时的默认扩展名
//
// 返回值：
//   - string: 带点号的小写扩展名（如 ".m3u8"、".ts"、".mp4"、".key"）
func detectStreamExt(rawURL, fallback string) string {
	u, err := url.Parse(strings.TrimSpace(rawURL))
	if err != nil {
		return fallback
	}
	ext := strings.ToLower(path.Ext(u.Path))
	switch ext {
	case ".m3u8", ".m3u", ".ts", ".m4s", ".mp4", ".aac", ".key", ".vtt":
		return ext
	case ".jpg", ".jpeg", ".png", ".webp", ".gif":
		// 采集站常把 TS 切片后缀伪装成图片，统一映射回 .ts 方便 ExoPlayer 识别
		return ".ts"
	default:
		return fallback
	}
}

// rewriteM3U8URLs 重写 m3u8 内的所有地址：
// - 二级子 m3u8、伪装图片后缀分片或需要自定义请求头的分片走本地代理（确保去广告、剥伪图头与带头鉴权）；
// - 无鉴权要求的普通 .ts/.m4s/.mp4/.key 分片直接输出上游绝对 CDN 地址，交由 ExoPlayer OkHttp 连接池直拉，消除本地中转卡顿。
// 参数：
//   - body: 原始或已过滤广告的 m3u8 文本
//   - baseURL: 当前 m3u8 的上游基准 URL（已包含重定向后的真实路径）
//   - proxyPrefix: 本地代理路由前缀（如 "/proxy/stream/<id>"）
//   - requireProxy: 是否因存在自定义请求头（Referer/Cookie 等）必须强制代理所有分片
//
// 返回值：
//   - string: 重写完成后的 m3u8 文本
func rewriteM3U8URLs(body string, baseURL *url.URL, proxyPrefix string, requireProxy bool) string {
	rewriteOne := func(raw string, defaultExt string) string {
		ref, err := url.Parse(strings.TrimSpace(raw))
		if err != nil {
			return raw
		}
		abs := baseURL.ResolveReference(ref)
		if abs.Scheme != "http" && abs.Scheme != "https" {
			return raw
		}
		absStr := abs.String()
		rawExt := strings.ToLower(path.Ext(abs.Path))
		isDisguisedImg := rawExt == ".jpg" || rawExt == ".jpeg" || rawExt == ".png" || rawExt == ".webp" || rawExt == ".gif"
		ext := detectStreamExt(absStr, defaultExt)
		isSubPlaylist := ext == ".m3u8" || ext == ".m3u"

		// 仅对子列表、伪图切片或需要透传鉴权头的资源走本地代理；普通 TS/KEY 直连 CDN 提速
		if !requireProxy && !isSubPlaylist && !isDisguisedImg {
			return absStr
		}

		enc := base64.RawURLEncoding.EncodeToString([]byte(absStr))
		return proxyPrefix + "/seg" + ext + "?u=" + enc
	}

	var out strings.Builder
	out.Grow(len(body) + 512)
	lines := strings.Split(strings.ReplaceAll(body, "\r\n", "\n"), "\n")
	for _, line := range lines {
		trimmed := strings.TrimSpace(line)
		switch {
		case trimmed == "":
			out.WriteByte('\n')
		case strings.HasPrefix(trimmed, "#"):
			if strings.Contains(line, `URI="`) {
				defExt := ".key"
				if strings.HasPrefix(strings.ToUpper(trimmed), "#EXT-X-MAP") {
					defExt = ".mp4"
				}
				line = m3u8URIAttr.ReplaceAllStringFunc(line, func(m string) string {
					inner := m[5 : len(m)-1]
					return `URI="` + rewriteOne(inner, defExt) + `"`
				})
			}
			out.WriteString(line)
			out.WriteByte('\n')
		default:
			out.WriteString(rewriteOne(trimmed, ".ts"))
			out.WriteByte('\n')
		}
	}
	return out.String()
}
