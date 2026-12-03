package server

import (
	"errors"
	"net/http"
	"strconv"
	"strings"

	"mydramatv/core/internal/tvbox"
)

// tvVodDTO 定义返回给移动端的影视点播条目数据结构，严格对应 tvbox.Vod 真实字段。
type tvVodDTO struct {
	SiteKey  string `json:"siteKey"`
	SiteName string `json:"siteName"`
	ID       string `json:"id"`
	Title    string `json:"title"`
	CoverURL string `json:"coverUrl"`
	Remarks  string `json:"remarks"`
	Year     string `json:"year"`
	Area     string `json:"area"`
	Score    string `json:"score"`
	Actor    string `json:"actor"`
	Director string `json:"director"`
	Content  string `json:"content"`
}

// toTVVodDTO 将内部 tvbox.Vod 转换为移动端 JSON DTO。
// 参数：
//   - v: TVBox 协议返回的影视条目
//
// 返回值：
//   - tvVodDTO: 序列化就绪的影视条目 DTO
func toTVVodDTO(v tvbox.Vod) tvVodDTO {
	return tvVodDTO{
		SiteKey:  v.SiteKey,
		SiteName: v.SiteName,
		ID:       v.ID,
		Title:    v.Title,
		CoverURL: v.CoverURL,
		Remarks:  v.Remarks,
		Year:     v.Year,
		Area:     v.Area,
		Score:    v.Score,
		Actor:    v.Actor,
		Director: v.Director,
		Content:  v.Content,
	}
}

// handleTVLive 根据用户提供的 M3U/TXT 电视直播源地址拉取并解析频道分组列表。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象（查询参数 url）
func (s *Server) handleTVLive(w http.ResponseWriter, r *http.Request) {
	liveURL := strings.TrimSpace(r.URL.Query().Get("url"))
	if liveURL == "" {
		writeError(w, http.StatusBadRequest, errors.New("请先在设置中配置电视直播源链接（M3U / TXT）"))
		return
	}
	groups, err := s.tv.LoadLive(r.Context(), tvbox.LiveSource{
		Name: "电视直播",
		URL:  liveURL,
	})
	if err != nil {
		writeError(w, http.StatusBadGateway, err)
		return
	}

	type groupDTO struct {
		Name     string              `json:"name"`
		Channels []tvbox.LiveChannel `json:"channels"`
	}
	out := make([]groupDTO, 0, len(groups))
	for _, g := range groups {
		chs := g.Channels
		if chs == nil {
			chs = []tvbox.LiveChannel{}
		}
		out = append(out, groupDTO{
			Name:     g.Name,
			Channels: chs,
		})
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"groups": out,
	})
}

// handleTVSites 返回当前已加载的所有纯 Go 支持的影视站点列表（CMS JSON/XML 与 T4）。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象
func (s *Server) handleTVSites(w http.ResponseWriter, r *http.Request) {
	s.siteMu.RLock()
	list := make([]tvbox.Site, 0, len(s.sites))
	for _, site := range s.sites {
		list = append(list, site)
	}
	s.siteMu.RUnlock()
	writeJSON(w, http.StatusOK, map[string]any{
		"sites": list,
	})
}

// handleTVLoadConfig 加载外部 TVBox 订阅链接，提取其中兼容的纯 Go 影视站点（跳过不安全的 T3 JAR 脚本站）和直播源。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象（查询参数 url）
func (s *Server) handleTVLoadConfig(w http.ResponseWriter, r *http.Request) {
	subURL := strings.TrimSpace(r.URL.Query().Get("url"))
	if subURL == "" {
		writeError(w, http.StatusBadRequest, errors.New("订阅链接不能为空"))
		return
	}
	cfg, err := s.tv.LoadConfig(r.Context(), subURL, "")
	if err != nil {
		writeError(w, http.StatusBadGateway, err)
		return
	}

	supported := make([]tvbox.Site, 0, len(cfg.Sites))
	s.siteMu.Lock()
	for _, site := range cfg.Sites {
		// 仅保留安全的纯 HTTP 站点（CMS XML/JSON、T4），不执行 T3 安卓 JAR/脚本爬虫
		if site.Type.Supported() {
			s.sites[site.Key] = site
			supported = append(supported, site)
		}
	}
	s.siteMu.Unlock()

	lives := cfg.Lives
	if lives == nil {
		lives = []tvbox.LiveSource{}
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"sites": supported,
		"lives": lives,
	})
}

// lookupSite 根据站点 Key 查找已加载的影视站点配置。
// 参数：
//   - key: 站点唯一标识
//
// 返回值：
//   - tvbox.Site: 站点配置对象
//   - bool: 是否存在
func (s *Server) lookupSite(key string) (tvbox.Site, bool) {
	s.siteMu.RLock()
	defer s.siteMu.RUnlock()
	site, ok := s.sites[key]
	return site, ok
}

// handleTVHome 获取指定影视站点的分类栏与首页推荐影片列表。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象（查询参数 siteKey）
func (s *Server) handleTVHome(w http.ResponseWriter, r *http.Request) {
	siteKey := strings.TrimSpace(r.URL.Query().Get("siteKey"))
	site, ok := s.lookupSite(siteKey)
	if !ok {
		writeError(w, http.StatusNotFound, errors.New("未找到对应影视站点"))
		return
	}
	res, err := s.tv.Home(r.Context(), site)
	if err != nil {
		writeError(w, http.StatusBadGateway, err)
		return
	}
	items := make([]tvVodDTO, 0, len(res.Items))
	for _, it := range res.Items {
		items = append(items, toTVVodDTO(it))
	}
	cats := res.Categories
	if cats == nil {
		cats = []tvbox.Category{}
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"categories": cats,
		"items":      items,
	})
}

// handleTVCategory 获取指定影视站点某个分类下的分页影片列表。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象（查询参数 siteKey、tid、page）
func (s *Server) handleTVCategory(w http.ResponseWriter, r *http.Request) {
	siteKey := strings.TrimSpace(r.URL.Query().Get("siteKey"))
	tid := strings.TrimSpace(r.URL.Query().Get("tid"))
	page, _ := strconv.Atoi(r.URL.Query().Get("page"))
	if page <= 0 {
		page = 1
	}
	site, ok := s.lookupSite(siteKey)
	if !ok {
		writeError(w, http.StatusNotFound, errors.New("未找到对应影视站点"))
		return
	}
	res, err := s.tv.Category(r.Context(), site, tid, page, nil)
	if err != nil {
		writeError(w, http.StatusBadGateway, err)
		return
	}
	items := make([]tvVodDTO, 0, len(res.Items))
	for _, it := range res.Items {
		items = append(items, toTVVodDTO(it))
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"items":   items,
		"page":    res.Page,
		"hasMore": res.HasMore,
	})
}

// handleTVSearch 在所有已加载的支持搜索的影视站点中并发搜片并汇总结果。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象（查询参数 q）
func (s *Server) handleTVSearch(w http.ResponseWriter, r *http.Request) {
	q := strings.TrimSpace(r.URL.Query().Get("q"))
	if q == "" {
		writeError(w, http.StatusBadRequest, errors.New("搜索关键词不能为空"))
		return
	}
	s.siteMu.RLock()
	sites := make([]tvbox.Site, 0, len(s.sites))
	for _, st := range s.sites {
		if st.CanSearch() {
			sites = append(sites, st)
		}
	}
	s.siteMu.RUnlock()

	hits := s.tv.SearchSites(r.Context(), sites, q, nil)
	items := make([]tvVodDTO, 0)
	for _, hit := range hits {
		for _, vod := range hit.Items {
			items = append(items, toTVVodDTO(vod))
		}
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"items": items,
	})
}

// handleTVDetail 获取单部影片的完整介绍、播放线路与分集列表。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象（查询参数 siteKey、vodId）
func (s *Server) handleTVDetail(w http.ResponseWriter, r *http.Request) {
	siteKey := strings.TrimSpace(r.URL.Query().Get("siteKey"))
	vodID := strings.TrimSpace(r.URL.Query().Get("vodId"))
	site, ok := s.lookupSite(siteKey)
	if !ok {
		writeError(w, http.StatusNotFound, errors.New("未找到对应影视站点"))
		return
	}
	detail, err := s.tv.Detail(r.Context(), site, vodID)
	if err != nil {
		writeError(w, http.StatusBadGateway, err)
		return
	}

	type epDTO struct {
		Name  string `json:"name"`
		URL   string `json:"url"`
		Index int    `json:"index"`
	}
	type routeDTO struct {
		Flag     string  `json:"flag"`
		Episodes []epDTO `json:"episodes"`
	}
	routes := make([]routeDTO, 0, len(detail.Routes))
	for _, rt := range detail.Routes {
		eps := make([]epDTO, 0, len(rt.Episodes))
		for _, ep := range rt.Episodes {
			eps = append(eps, epDTO{
				Name:  ep.Name,
				URL:   ep.URL,
				Index: ep.Index,
			})
		}
		routes = append(routes, routeDTO{
			Flag:     rt.Flag,
			Episodes: eps,
		})
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"vod":    toTVVodDTO(detail.Vod),
		"routes": routes,
	})
}

// handleTVPlay 解析指定影片选集的播放地址，并自动通过本地流代理启用 m3u8 插播广告过滤。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象（查询参数 siteKey、flag、url）
func (s *Server) handleTVPlay(w http.ResponseWriter, r *http.Request) {
	siteKey := strings.TrimSpace(r.URL.Query().Get("siteKey"))
	flag := strings.TrimSpace(r.URL.Query().Get("flag"))
	epURL := strings.TrimSpace(r.URL.Query().Get("url"))
	site, ok := s.lookupSite(siteKey)
	if !ok {
		writeError(w, http.StatusNotFound, errors.New("未找到对应影视站点"))
		return
	}
	res, err := s.tv.Play(r.Context(), site, flag, epURL)
	if err != nil {
		writeError(w, http.StatusBadGateway, err)
		return
	}
	playURL := res.URL
	if playURL == "" && len(res.Streams) > 0 {
		playURL = res.Streams[0].URL
	}
	if playURL == "" {
		writeError(w, http.StatusBadGateway, errors.New("未解析到可用播放地址"))
		return
	}

	// 经过本地媒体代理：透传自定义 Headers 并自动过滤 m3u8 短插播广告
	proxyPath := s.proxy.RegisterStream(s.tv.MediaClient(), playURL, res.Headers, true)
	writeJSON(w, http.StatusOK, map[string]any{
		"playUrl": s.baseURL() + proxyPath,
		"rawUrl":  playURL,
	})
}
