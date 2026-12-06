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

const (
	// maxProxyRoutes 严格限制本地回环代理保留的最大路由数（仅保留当前与上一条），控制低内存占用。
	maxProxyRoutes = 2
	// proxyRouteTTL 单个代理路由的最长空闲保留时长。
	proxyRouteTTL = 15 * time.Minute
	// prefetchAhead 仅超前预取当前播放分片之后的 2 个分片（约 10~15 秒，不浪费流量、彻底防卡顿）。
	prefetchAhead = 2
	// maxSegCacheEntries 单个播放路由内存分片缓存最大条数上限，严格锁死内存水位。
	maxSegCacheEntries = 2
	// maxCachedSegBytes 单个分片允许缓存在内存中的最大字节数（6 MB），超大直链直接透传不缓存。
	maxCachedSegBytes = 6 << 20
)

// cachedSegment 保存单个 HLS 预取分片的异步加载状态与明文载荷。
type cachedSegment struct {
	idx         int
	done        chan struct{}
	data        []byte
	contentType string
	err         error
}

// mediaRoute 表示一条注册在本地媒体代理中的临时播放路由，附带极轻量的 2 分片滑动窗口预取器。
type mediaRoute struct {
	id        string
	sourceURL string
	headers   map[string]string
	client    *http.Client
	plan      *media.CENCPlan
	filterAds bool
	isLive    bool
	createdAt time.Time

	segMu    sync.Mutex
	segOrder []string
	segIndex map[string]int
	segCache map[string]*cachedSegment
}

// clearCacheLocked 清空路由内缓存的分片字节，释放内存。
func (rt *mediaRoute) clearCacheLocked() {
	for k := range rt.segCache {
		delete(rt.segCache, k)
	}
}

// setPlaylistSegments 记录最近解析的 m3u8 分片顺序列表，供滑动窗口预取定位上一分片/下一分片。
func (rt *mediaRoute) setPlaylistSegments(urls []string) {
	if len(urls) == 0 {
		return
	}
	idxMap := make(map[string]int, len(urls))
	for i, u := range urls {
		if _, exists := idxMap[u]; !exists {
			idxMap[u] = i
		}
	}
	rt.segMu.Lock()
	rt.segOrder = urls
	rt.segIndex = idxMap
	rt.clearCacheLocked()
	rt.segMu.Unlock()
}

// takeCachedSegment 查询并认领已启动预取的缓存分片（取走后从缓存移除，保持内存低水位）。
func (rt *mediaRoute) takeCachedSegment(target string) (*cachedSegment, int, bool) {
	rt.segMu.Lock()
	defer rt.segMu.Unlock()
	idx, hasIdx := rt.segIndex[target]
	if !hasIdx {
		idx = -1
	}
	ent, ok := rt.segCache[target]
	if ok {
		delete(rt.segCache, target)
	}
	return ent, idx, ok
}

// triggerPrefetch 以当前正在播放的分片索引为基准，淘汰已过期分片并后台预取紧邻的后 2 个分片。
func (rt *mediaRoute) triggerPrefetch(curIdx int) {
	if curIdx < 0 {
		return
	}
	client := rt.client
	if client == nil {
		client = http.DefaultClient
	}

	rt.segMu.Lock()
	if curIdx >= len(rt.segOrder) {
		rt.segMu.Unlock()
		return
	}

	// 清理已播过或快进跨过的旧缓存分片，严格控制内存中只保留紧邻的几个分片
	for k, ent := range rt.segCache {
		if ent.idx <= curIdx || ent.idx > curIdx+prefetchAhead {
			delete(rt.segCache, k)
		}
	}

	var toFetch []struct {
		idx int
		url string
		ent *cachedSegment
	}
	for offset := 1; offset <= prefetchAhead; offset++ {
		nextIdx := curIdx + offset
		if nextIdx >= len(rt.segOrder) {
			break
		}
		if len(rt.segCache) >= maxSegCacheEntries {
			break
		}
		nextURL := rt.segOrder[nextIdx]
		if _, exists := rt.segCache[nextURL]; exists {
			continue
		}
		ent := &cachedSegment{
			idx:  nextIdx,
			done: make(chan struct{}),
		}
		rt.segCache[nextURL] = ent
		toFetch = append(toFetch, struct {
			idx int
			url string
			ent *cachedSegment
		}{idx: nextIdx, url: nextURL, ent: ent})
	}
	rt.segMu.Unlock()

	for _, job := range toFetch {
		j := job
		go func() {
			defer close(j.ent.done)
			ctx, cancel := context.WithTimeout(context.Background(), 14*time.Second)
			defer cancel()

			req, err := http.NewRequestWithContext(ctx, http.MethodGet, j.url, nil)
			if err != nil {
				j.ent.err = err
				return
			}
			for k, v := range rt.headers {
				req.Header.Set(k, v)
			}
			if req.Header.Get("User-Agent") == "" {
				req.Header.Set("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
			}

			resp, err := client.Do(req)
			if err != nil {
				j.ent.err = err
				return
			}
			defer resp.Body.Close()

			if resp.StatusCode != http.StatusOK {
				j.ent.err = fmt.Errorf("prefetch status %d", resp.StatusCode)
				return
			}

			br := bufio.NewReaderSize(resp.Body, 32<<10)
			peek, _ := br.Peek(512)
			if skip := detectFakeImageHeaderOffset(peek); skip > 0 {
				_, _ = br.Discard(skip)
				j.ent.contentType = "video/mp2t"
			} else {
				ct := resp.Header.Get("Content-Type")
				if strings.HasPrefix(strings.ToLower(ct), "image/") {
					ct = "video/mp2t"
				}
				j.ent.contentType = ct
			}

			raw, rerr := io.ReadAll(io.LimitReader(br, maxCachedSegBytes+1))
			if rerr != nil {
				j.ent.err = rerr
				return
			}
			if len(raw) > maxCachedSegBytes {
				j.ent.err = fmt.Errorf("segment too large for cache")
				return
			}
			j.ent.data = raw
		}()
	}
}

// MediaProxy 管理本地回环媒体代理，支持红果 CENC 流式解密、TVBox m3u8 广告过滤、
// 容错 TLS 转发、伪装图片 TS 切片剥离以及 2 分片滑动窗口预取（消除卡顿与快进冻结）。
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

// pruneLocked 在持有写锁的前提下淘汰超时路由、清空旧路由预取缓存并限制总路由数。
func (p *MediaProxy) pruneLocked() {
	cutoff := time.Now().Add(-proxyRouteTTL)
	for k, r := range p.routes {
		if r.createdAt.Before(cutoff) {
			r.segMu.Lock()
			r.clearCacheLocked()
			r.segMu.Unlock()
			delete(p.routes, k)
		}
	}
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
		if old := p.routes[oldestKey]; old != nil {
			old.segMu.Lock()
			old.clearCacheLocked()
			old.segMu.Unlock()
		}
		delete(p.routes, oldestKey)
	}
}

// clearAllSegmentCachesLocked 切换新视频时立刻清空此前其他路由的分片缓存，确保内存始终极小。
func (p *MediaProxy) clearAllSegmentCachesLocked() {
	for _, r := range p.routes {
		r.segMu.Lock()
		r.clearCacheLocked()
		r.segMu.Unlock()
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
	p.clearAllSegmentCachesLocked()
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

// RegisterStream 注册一条通用媒体流代理路由，用于透传请求头并对点播 m3u8 列表执行去广告、分片重写与预取加速。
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
	p.clearAllSegmentCachesLocked()
	p.pruneLocked()
	p.routes[id] = &mediaRoute{
		id:        id,
		sourceURL: sourceURL,
		headers:   headers,
		client:    client,
		filterAds: filterAds,
		createdAt: time.Now(),
		segIndex:  make(map[string]int),
		segCache:  make(map[string]*cachedSegment),
	}
	p.mu.Unlock()
	return "/proxy/stream/" + id + "/index" + ext
}

// RegisterLiveStream 注册一条电视直播流零缓存直通代理路由，支持容错 TLS、自定义请求头与低延迟边下边刷，
// 不做分片内存预取也不执行点播广告过滤，保证极低内存开销与稳定续流。
// 参数：
//   - client: 上游拉流使用的 HTTP 客户端
//   - sourceURL: 直播流或直播 m3u8 地址
//   - headers: 直播源附带的请求头（如 #EXTVLCOPT 中的 User-Agent / Referer）
//
// 返回值：
//   - string: 相对路径格式的本地直播代理路径
func (p *MediaProxy) RegisterLiveStream(client *http.Client, sourceURL string, headers map[string]string) string {
	id := randomRouteID()
	ext := detectStreamExt(sourceURL, "")
	p.mu.Lock()
	p.clearAllSegmentCachesLocked()
	p.pruneLocked()
	p.routes[id] = &mediaRoute{
		id:        id,
		sourceURL: sourceURL,
		headers:   headers,
		client:    client,
		filterAds: false,
		isLive:    true,
		createdAt: time.Now(),
	}
	p.mu.Unlock()
	return "/proxy/stream/" + id + "/live" + ext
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

	// 命中 HLS 2-分片预取缓存时毫秒级直出（仅针对非直播点播的完整 GET 且无 Range 请求）
	rngHeader := r.Header.Get("Range")
	if !rt.isLive && r.Method == http.MethodGet && rngHeader == "" {
		cached, curIdx, hit := rt.takeCachedSegment(target)
		if curIdx >= 0 {
			rt.triggerPrefetch(curIdx)
		}
		if hit && cached != nil {
			select {
			case <-cached.done:
				if cached.err == nil && len(cached.data) > 0 {
					if cached.contentType != "" {
						w.Header().Set("Content-Type", cached.contentType)
					}
					w.Header().Set("Content-Length", fmt.Sprintf("%d", len(cached.data)))
					w.WriteHeader(http.StatusOK)
					_, _ = w.Write(cached.data)
					return
				}
			case <-r.Context().Done():
				return
			}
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
	if rt.isLive {
		upReq.Header.Set("X-Live-Stream", "1")
	}
	if rngHeader != "" {
		upReq.Header.Set("Range", rngHeader)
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
		if !rt.isLive && rt.filterAds {
			text, _ = media.FilterM3U8Ads(text)
		}
		proxyPrefix := "/proxy/stream/" + id
		rewritten, segURLs := rewriteM3U8URLs(text, resp.Request.URL, proxyPrefix)
		if !rt.isLive && len(segURLs) > 0 {
			rt.setPlaylistSegments(segURLs)
		}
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
	if rt.isLive || resp.ContentLength < 0 {
		copyStreamingWithFlush(w, br)
		return
	}
	_, _ = io.Copy(w, br)
}

// copyStreamingWithFlush 以 16KB 小块边读边刷新写入 HTTP 响应，防止连续直播流在本地缓冲区堆积造成卡顿延迟。
// 参数：
//   - w: HTTP 响应写入器
//   - src: 上游流读取器
func copyStreamingWithFlush(w http.ResponseWriter, src io.Reader) {
	buf := make([]byte, 16<<10)
	flusher, canFlush := w.(http.Flusher)
	for {
		n, err := src.Read(buf)
		if n > 0 {
			if _, werr := w.Write(buf[:n]); werr != nil {
				return
			}
			if canFlush {
				flusher.Flush()
			}
		}
		if err != nil {
			return
		}
	}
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
	if head[0] == 0x47 && head[188] == 0x47 {
		return 0
	}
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
		return ".ts"
	default:
		return fallback
	}
}

// rewriteM3U8URLs 重写 m3u8 内的所有媒体分片、二级子播放列表以及 #EXT-X-KEY / #EXT-X-MAP 的 URI 属性，
// 全部统一走本地 Go 容错代理并收集顺序媒体分片列表以启用 2-分片预取加速。
// 参数：
//   - body: 原始或已过滤广告的 m3u8 文本
//   - baseURL: 当前 m3u8 的上游基准 URL（已包含重定向后的真实路径）
//   - proxyPrefix: 本地代理路由前缀（如 "/proxy/stream/<id>"）
//
// 返回值：
//   - string: 重写完成后的 m3u8 文本
//   - []string: 按播放顺序提取的上游绝对媒体分片 URL 列表
func rewriteM3U8URLs(body string, baseURL *url.URL, proxyPrefix string) (string, []string) {
	var segURLs []string
	rewriteOne := func(raw string, defaultExt string, isSegment bool) string {
		ref, err := url.Parse(strings.TrimSpace(raw))
		if err != nil {
			return raw
		}
		abs := baseURL.ResolveReference(ref)
		if abs.Scheme != "http" && abs.Scheme != "https" {
			return raw
		}
		absStr := abs.String()
		ext := detectStreamExt(absStr, defaultExt)
		if isSegment && ext != ".m3u8" && ext != ".m3u" {
			segURLs = append(segURLs, absStr)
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
					return `URI="` + rewriteOne(inner, defExt, false) + `"`
				})
			}
			out.WriteString(line)
			out.WriteByte('\n')
		default:
			out.WriteString(rewriteOne(trimmed, ".ts", true))
			out.WriteByte('\n')
		}
	}
	return out.String(), segURLs
}
