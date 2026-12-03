package media

import (
	"context"
	"net/http"
)

// CENCPlan 对外导出流式 ISO-BMFF CENC (AES-128-CTR) 解密计划对象，
// 供本地媒体代理服务在边拉流边解密的场景下复用。
type CENCPlan = cencPlan

// fetch 负责执行上游 HTTP 请求，供同包内 cenc.go 发起字节范围探测与拉流使用。
// 参数：
//   - client: 用于发送请求的 HTTP 客户端，若为 nil 则回退到 http.DefaultClient
//   - req: 已构造好的上游 HTTP 请求对象
//
// 返回值：
//   - *http.Response: 上游响应对象
//   - error: 请求发送失败时返回具体错误
func fetch(client *http.Client, req *http.Request) (*http.Response, error) {
	if client == nil {
		client = http.DefaultClient
	}
	return client.Do(req)
}

// NewCENCPlan 探测加密 MP4 文件头（moov/senc 等盒结构）并初始化流式解密计划。
// 参数：
//   - ctx: 请求上下文，用于控制探测超时或取消
//   - client: 拉取上游视频流的 HTTP 客户端
//   - source: 上游加密视频直链 URL
//   - headers: 访问上游视频所需的自定义请求头
//   - key: 16 字节 AES-128-CTR 解密密钥
//
// 返回值：
//   - *CENCPlan: 初始化完成的解密计划对象
//   - error: 探测或解析失败时返回错误信息
func NewCENCPlan(ctx context.Context, client *http.Client, source string, headers map[string]string, key []byte) (*CENCPlan, error) {
	return newCENCPlan(ctx, client, source, headers, key)
}

// ServeHTTP 将 HTTP Range 请求实时转换为解密后的明文 MP4 视频流返回给播放器。
// 参数：
//   - ctx: 请求上下文
//   - w: HTTP 响应写入器
//   - r: 播放器发起的 HTTP GET/HEAD Range 请求
func (p *cencPlan) ServeHTTP(ctx context.Context, w http.ResponseWriter, r *http.Request) {
	p.serve(ctx, w, r)
}

// FilterM3U8Ads 过滤点播 HLS (m3u8) 播放列表中的短时插播广告切片。
// 参数：
//   - body: 原始 m3u8 文本内容
//
// 返回值：
//   - string: 过滤广告后的 m3u8 文本（主播放列表或误删风险过大时原样返回）
//   - int: 本次移除的广告切片数量
func FilterM3U8Ads(body string) (string, int) {
	return filterM3U8Ads(body)
}
