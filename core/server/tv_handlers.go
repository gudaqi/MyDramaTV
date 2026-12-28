package server

import (
	"context"
	"errors"
	"net/http"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"

	"mydramatv/core/internal/tvbox"
)

const (
	// fastSearchSiteTimeout 单个影视站点的最大搜索等待时间，防止慢站拖死整体搜片体验。
	fastSearchSiteTimeout = 3 * time.Second
	// fastSearchTotalTimeout 一次全站并发搜索的总时间上限。
	fastSearchTotalTimeout = 3500 * time.Millisecond
	// badSiteCooldown 超时或报错站点的冷却跳过时长。
	badSiteCooldown = 5 * time.Minute
	// searchCacheTTL 相同关键词的搜片结果内存缓存有效期。
	searchCacheTTL = 3 * time.Minute
	// liveCacheTTL 电视直播 M3U 频道列表内存缓存有效期，避免切页重复下载列表。
	liveCacheTTL = 30 * time.Minute
	// homeCacheTTL 影视站点首页内存缓存有效期。
	homeCacheTTL = 5 * time.Minute
)

// tvVodDTO 定义返回给移动端的影视点播条目数据结构，严格对应 tvbox.Vod 真实字段。
type tvVodDTO struct {
	SiteKey  string `json:"siteKey"`
	SiteName string `json:"siteName"`
	ID       string `json:"id"`
	Title    string `json:"title"`
	CoverURL string `json:"coverUrl"`
	Remarks  string `json:"remarks"`
	TypeName string `json:"typeName"`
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
		TypeName: v.TypeName,
		Year:     v.Year,
		Area:     v.Area,
		Score:    v.Score,
		Actor:    v.Actor,
		Director: v.Director,
		Content:  v.Content,
	}
}

// markSiteBad 将响应超时或不可达的影视站点标记进入短期冷却，避免后续搜索反复等待。
// 参数：
//   - key: 站点唯一标识
func (s *Server) markSiteBad(key string) {
	s.siteMu.Lock()
	s.siteBadTil[key] = time.Now().Add(badSiteCooldown)
	s.siteMu.Unlock()
}

// markSiteHealthy 清除指定站点的冷却标记。
// 参数：
//   - key: 站点唯一标识
func (s *Server) markSiteHealthy(key string) {
	s.siteMu.Lock()
	delete(s.siteBadTil, key)
	s.siteMu.Unlock()
}

// handleTVLive 根据用户提供的 M3U/TXT 电视直播源地址拉取并解析频道分组列表；
// 默认命中 30 分钟本地内存缓存实现秒开，传入 force=1 时强制从远端重新拉取。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象（查询参数 url、force）
func (s *Server) handleTVLive(w http.ResponseWriter, r *http.Request) {
	liveURL := strings.TrimSpace(r.URL.Query().Get("url"))
	force := r.URL.Query().Get("force") == "1"
	if liveURL == "" {
		writeError(w, http.StatusBadRequest, errors.New("请先在设置中配置电视直播源链接（M3U / TXT）"))
		return
	}

	var groups []tvbox.LiveGroup
	var hitCache bool
	if !force {
		s.liveMu.RLock()
		if cached, ok := s.liveCache[liveURL]; ok && time.Since(cached.createdAt) < liveCacheTTL {
			groups = cached.groups
			hitCache = true
		}
		s.liveMu.RUnlock()
	}

	if !hitCache {
		ctx, cancel := context.WithTimeout(r.Context(), 15*time.Second)
		defer cancel()
		fetched, err := s.tv.LoadLive(ctx, tvbox.LiveSource{
			Name: "电视直播",
			URL:  liveURL,
		})
		if err != nil {
			writeError(w, http.StatusBadGateway, err)
			return
		}
		groups = filterLiveGroups(fetched)
		s.liveMu.Lock()
		if len(s.liveCache) >= 8 {
			s.liveCache = make(map[string]liveCacheEntry)
		}
		s.liveCache[liveURL] = liveCacheEntry{groups: groups, createdAt: time.Now()}
		s.liveMu.Unlock()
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

// handleTVSites 按稳定顺序返回当前已加载的所有纯 Go 支持的影视站点列表（健康站点优先）。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象
func (s *Server) handleTVSites(w http.ResponseWriter, r *http.Request) {
	now := time.Now()
	s.siteMu.RLock()
	healthy := make([]tvbox.Site, 0, len(s.siteOrder))
	cooling := make([]tvbox.Site, 0)
	for _, key := range s.siteOrder {
		site, ok := s.sites[key]
		if !ok {
			continue
		}
		if til, bad := s.siteBadTil[key]; bad && now.Before(til) {
			cooling = append(cooling, site)
		} else {
			healthy = append(healthy, site)
		}
	}
	s.siteMu.RUnlock()

	list := append(healthy, cooling...)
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
		// 仅保留安全的纯 HTTP 站点（CMS XML/JSON、T4），跳过 T3 脚本站及少儿不宜站点
		if site.Type.Supported() && !isBlockedSiteName(site.Name) {
			if _, exists := s.sites[site.Key]; !exists {
				s.siteOrder = append(s.siteOrder, site.Key)
			}
			s.sites[site.Key] = site
			delete(s.siteBadTil, site.Key)
			supported = append(supported, site)
		}
	}
	s.siteMu.Unlock()

	// 清空搜索缓存，使新导入片源立即生效
	s.searchMu.Lock()
	s.searchCache = make(map[string]searchCacheEntry)
	s.searchMu.Unlock()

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

// handleTVHome 获取指定影视站点的分类栏与首页推荐影片列表（带 5 分钟缓存与 5 秒快速超时）。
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

	s.homeMu.RLock()
	if cached, hit := s.homeCache[siteKey]; hit && time.Since(cached.createdAt) < homeCacheTTL {
		s.homeMu.RUnlock()
		writeJSON(w, http.StatusOK, map[string]any{
			"categories": cached.categories,
			"items":      cached.items,
		})
		return
	}
	s.homeMu.RUnlock()

	ctx, cancel := context.WithTimeout(r.Context(), 10*time.Second)
	defer cancel()

	res, err := s.tv.Home(ctx, site)
	if err != nil {
		s.markSiteBad(siteKey)
		writeError(w, http.StatusBadGateway, err)
		return
	}
	s.markSiteHealthy(siteKey)

	safeCats, blockedIDs := filterVodCategories(res.Categories)
	safeItems := filterVodItems(res.Items)
	items := make([]tvVodDTO, 0, len(safeItems))
	for _, it := range safeItems {
		items = append(items, toTVVodDTO(it))
	}

	// 构建顶级父分类到安全子分类 ID 的映射表（如 电影片(1) -> [动作片(6), 喜剧片(7), ...]）
	childMap := make(map[string][]string)
	for _, cat := range safeCats {
		pid := strings.TrimSpace(cat.ParentID)
		if pid != "" && pid != "0" && pid != cat.ID {
			childMap[pid] = append(childMap[pid], cat.ID)
		}
	}
	// 兜底：部分站点（如 zuid）不返回 type_pid，按大类与子类命名语义自动补全父子映射
	if len(childMap) == 0 {
		matchSub := func(parentID string, keywords []string) {
			for _, sub := range safeCats {
				if sub.ID == parentID {
					continue
				}
				for _, kw := range keywords {
					if strings.Contains(sub.Name, kw) {
						childMap[parentID] = append(childMap[parentID], sub.ID)
						break
					}
				}
			}
		}
		for _, cat := range safeCats {
			switch strings.TrimSpace(cat.Name) {
			case "电影", "电影片":
				matchSub(cat.ID, []string{"动作", "喜剧", "科幻", "爱情", "剧情", "悬疑", "战争"})
			case "电视剧", "连续剧":
				matchSub(cat.ID, []string{"国产剧", "香港剧", "港剧", "韩国剧", "韩剧", "欧美剧", "日本剧", "日剧"})
			case "综艺", "综艺片":
				matchSub(cat.ID, []string{"大陆综艺", "港台综艺", "日韩综艺", "欧美综艺"})
			case "动漫", "动漫片":
				matchSub(cat.ID, []string{"国产动漫", "日韩动漫", "欧美动漫", "港台动漫", "动画"})
			}
		}
	}

	s.homeMu.Lock()
	if len(s.homeCache) >= 24 {
		s.homeCache = make(map[string]homeCacheEntry)
	}
	if len(s.blockedCats) >= 24 {
		s.blockedCats = make(map[string]map[string]bool)
	}
	if len(s.parentChildren) >= 24 {
		s.parentChildren = make(map[string]map[string][]string)
	}
	s.homeCache[siteKey] = homeCacheEntry{
		categories: safeCats,
		items:      items,
		createdAt:  time.Now(),
	}
	s.blockedCats[siteKey] = blockedIDs
	s.parentChildren[siteKey] = childMap
	s.homeMu.Unlock()

	writeJSON(w, http.StatusOK, map[string]any{
		"categories": safeCats,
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

	// 若该分类 ID 已被识别为少儿不宜分类，直接拦截返回空列表；同时读取是否为包含子分类的顶级父分类
	s.homeMu.RLock()
	isBlockedCat := s.blockedCats[siteKey] != nil && s.blockedCats[siteKey][tid]
	var childTIDs []string
	if s.parentChildren[siteKey] != nil {
		childTIDs = append(childTIDs, s.parentChildren[siteKey][tid]...)
	}
	s.homeMu.RUnlock()
	if isBlockedCat {
		writeJSON(w, http.StatusOK, map[string]any{
			"items":   []tvVodDTO{},
			"page":    page,
			"hasMore": false,
		})
		return
	}

	ctx, cancel := context.WithTimeout(r.Context(), 10*time.Second)
	defer cancel()

	// MacCMS 顶级父分类（如 电影片=1、连续剧=2、综艺片=3、动漫片=4）自身通常无挂片，
	// 直接并发拉取其下前 4 个安全子分类并交错聚合返回，避免点大分类出现空列表或报错。
	if len(childTIDs) > 0 {
		targetChildren := childTIDs
		if len(targetChildren) > 4 {
			targetChildren = targetChildren[:4]
		}
		type subRes struct {
			items   []tvbox.Vod
			hasMore bool
		}
		results := make([]subRes, len(targetChildren))
		var wg sync.WaitGroup
		for i, ctid := range targetChildren {
			idx := i
			subTID := ctid
			wg.Add(1)
			go func() {
				defer wg.Done()
				if rSub, errSub := s.tv.Category(ctx, site, subTID, page, nil); errSub == nil && rSub != nil {
					results[idx] = subRes{
						items:   filterVodItems(rSub.Items),
						hasMore: rSub.HasMore,
					}
				}
			}()
		}
		wg.Wait()

		seen := make(map[string]bool)
		merged := make([]tvVodDTO, 0, 40)
		anyMore := false
		maxLen := 0
		for _, rSub := range results {
			if rSub.hasMore {
				anyMore = true
			}
			if len(rSub.items) > maxLen {
				maxLen = len(rSub.items)
			}
		}
		// 交错轮询各子分类，让「电影片/连续剧」首屏呈现丰富多元的片单
		for row := 0; row < maxLen; row++ {
			for _, rSub := range results {
				if row < len(rSub.items) {
					v := rSub.items[row]
					if v.ID != "" && !seen[v.ID] {
						seen[v.ID] = true
						merged = append(merged, toTVVodDTO(v))
					}
				}
			}
		}
		if len(merged) > 0 {
			s.markSiteHealthy(siteKey)
			writeJSON(w, http.StatusOK, map[string]any{
				"items":   merged,
				"page":    page,
				"hasMore": anyMore,
			})
			return
		}
	}

	res, err := s.tv.Category(ctx, site, tid, page, nil)
	if err != nil {
		s.markSiteBad(siteKey)
		writeError(w, http.StatusBadGateway, err)
		return
	}
	s.markSiteHealthy(siteKey)

	safeItems := filterVodItems(res.Items)
	items := make([]tvVodDTO, 0, len(safeItems))
	for _, it := range safeItems {
		items = append(items, toTVVodDTO(it))
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"items":   items,
		"page":    res.Page,
		"hasMore": res.HasMore,
	})
}

// normalizeSearchText 将标题或搜索词做小写与去空白/常见标点规范化，用于准确计算搜片相关性。
// 参数：
//   - s: 原始文本
//
// 返回值：
//   - string: 规范化后的连续小写文本
func normalizeSearchText(s string) string {
	s = strings.ToLower(strings.TrimSpace(s))
	if s == "" {
		return ""
	}
	replacer := strings.NewReplacer(
		" ", "", "\t", "", "　", "",
		"·", "", "：", "", ":", "", "—", "", "-", "",
		"（", "", "）", "", "(", "", ")", "",
		"《", "", "》", "", "“", "", "”", "", "!", "", "！", "", "?", "", "？", "",
	)
	return replacer.Replace(s)
}

// scoreSearchRelevance 计算单条影视搜索结果与关键词的相关性分值，确保精确/前缀/包含匹配的片源稳居前排，
// 避免采集站返回的无关杂片或解说把用户真正搜索的剧集挤到后面。
// 参数：
//   - item: 影视条目 DTO
//   - rawQuery: 用户输入的原始搜索词
//   - normQuery: 规范化后的搜索词
//
// 返回值：
//   - int: 相关性分值（越高越靠前，0 表示完全无关）
func scoreSearchRelevance(item tvVodDTO, rawQuery, normQuery string) int {
	normTitle := normalizeSearchText(item.Title)
	if normTitle == "" || normQuery == "" {
		return 0
	}

	score := 0
	switch {
	case normTitle == normQuery:
		score = 1000
	case strings.HasPrefix(normTitle, normQuery):
		// 片名越接近搜索词长度分值越高，正片排在衍生片前面
		extra := len([]rune(normTitle)) - len([]rune(normQuery))
		score = 850 - min(extra*8, 120)
	case strings.Contains(normTitle, normQuery):
		extra := len([]rune(normTitle)) - len([]rune(normQuery))
		score = 680 - min(extra*5, 120)
	default:
		// 多关键词拆词匹配（如空格分隔的多个词均在片名中）
		tokens := strings.Fields(strings.ToLower(rawQuery))
		if len(tokens) > 1 {
			allMatch := true
			for _, tk := range tokens {
				if nt := normalizeSearchText(tk); nt != "" && !strings.Contains(normTitle, nt) {
					allMatch = false
					break
				}
			}
			if allMatch {
				score = 450
			}
		}
		// 演员或导演匹配（方便用户按明星搜片）
		if score == 0 {
			normActor := normalizeSearchText(item.Actor)
			normDirector := normalizeSearchText(item.Director)
			if strings.Contains(normActor, normQuery) || strings.Contains(normDirector, normQuery) {
				score = 220
			}
		}
	}

	if score == 0 {
		return 0
	}

	// 正片优先于电影解说/预告片/花絮，有封面优先
	if strings.Contains(item.TypeName, "解说") || strings.Contains(item.Title, "解说") ||
		strings.Contains(item.Title, "预告") {
		score -= 90
	}
	if item.CoverURL != "" {
		score += 15
	}
	return score
}

// handleTVSearch 全站极速并发搜片：所有健康站点同时并发请求，单站 3 秒截断、总耗时不超过 3.5 秒，
// 并按标题/演员相关性智能排序、过滤无关杂片，启用 3 分钟关键词缓存。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象（查询参数 q）
func (s *Server) handleTVSearch(w http.ResponseWriter, r *http.Request) {
	q := strings.TrimSpace(r.URL.Query().Get("q"))
	if q == "" {
		writeError(w, http.StatusBadRequest, errors.New("搜索关键词不能为空"))
		return
	}

	// 命中短期搜索缓存时直接秒回
	s.searchMu.RLock()
	if cached, ok := s.searchCache[q]; ok && time.Since(cached.createdAt) < searchCacheTTL {
		s.searchMu.RUnlock()
		writeJSON(w, http.StatusOK, map[string]any{
			"items": cached.items,
		})
		return
	}
	s.searchMu.RUnlock()

	now := time.Now()
	s.siteMu.RLock()
	healthySites := make([]tvbox.Site, 0, len(s.siteOrder))
	allSites := make([]tvbox.Site, 0, len(s.siteOrder))
	for _, key := range s.siteOrder {
		st, ok := s.sites[key]
		if !ok || !st.CanSearch() {
			continue
		}
		allSites = append(allSites, st)
		if til, bad := s.siteBadTil[key]; !bad || now.After(til) {
			healthySites = append(healthySites, st)
		}
	}
	s.siteMu.RUnlock()

	targets := healthySites
	if len(targets) == 0 {
		targets = allSites
	}

	totalCtx, totalCancel := context.WithTimeout(r.Context(), fastSearchTotalTimeout)
	defer totalCancel()

	type fastHit struct {
		elapsed time.Duration
		items   []tvVodDTO
	}

	var (
		wg   sync.WaitGroup
		mu   sync.Mutex
		hits = make([]fastHit, 0, len(targets))
	)

	for _, st := range targets {
		site := st
		wg.Add(1)
		go func() {
			defer wg.Done()
			t0 := time.Now()
			siteCtx, cancel := context.WithTimeout(totalCtx, fastSearchSiteTimeout)
			defer cancel()

			res, err := s.tv.Search(siteCtx, site, q, 1)
			if err != nil {
				s.markSiteBad(site.Key)
				return
			}
			s.markSiteHealthy(site.Key)
			if res == nil || len(res.Items) == 0 {
				return
			}

			safeItems := filterVodItems(res.Items)
			if len(safeItems) == 0 {
				return
			}
			dtos := make([]tvVodDTO, 0, len(safeItems))
			for _, vod := range safeItems {
				if vod.SiteKey == "" {
					vod.SiteKey = site.Key
				}
				if vod.SiteName == "" {
					vod.SiteName = site.Name
				}
				dtos = append(dtos, toTVVodDTO(vod))
			}

			mu.Lock()
			hits = append(hits, fastHit{elapsed: time.Since(t0), items: dtos})
			mu.Unlock()
		}()
	}

	doneCh := make(chan struct{})
	go func() {
		wg.Wait()
		close(doneCh)
	}()

	select {
	case <-doneCh:
	case <-totalCtx.Done():
	}

	// 汇总所有站点命中并按相关性优先、站点速度次之进行排序，同时剔除采集站返回的无关杂片
	normQ := normalizeSearchText(q)
	type rankedItem struct {
		dto     tvVodDTO
		score   int
		elapsed time.Duration
	}

	mu.Lock()
	ranked := make([]rankedItem, 0, 64)
	fallback := make([]rankedItem, 0, 16)
	for _, h := range hits {
		for _, it := range h.items {
			sc := scoreSearchRelevance(it, q, normQ)
			entry := rankedItem{dto: it, score: sc, elapsed: h.elapsed}
			if sc > 0 {
				ranked = append(ranked, entry)
			} else if len(fallback) < 20 {
				fallback = append(fallback, entry)
			}
		}
	}
	mu.Unlock()

	targetList := ranked
	if len(targetList) == 0 {
		targetList = fallback
	}
	sort.SliceStable(targetList, func(i, j int) bool {
		if targetList[i].score != targetList[j].score {
			return targetList[i].score > targetList[j].score
		}
		return targetList[i].elapsed < targetList[j].elapsed
	})

	items := make([]tvVodDTO, 0, len(targetList))
	for _, rItem := range targetList {
		items = append(items, rItem.dto)
	}

	if len(items) > 0 {
		s.searchMu.Lock()
		if len(s.searchCache) > 64 {
			s.searchCache = make(map[string]searchCacheEntry)
		}
		s.searchCache[q] = searchCacheEntry{items: items, createdAt: time.Now()}
		s.searchMu.Unlock()
	}

	writeJSON(w, http.StatusOK, map[string]any{
		"items": items,
	})
}

// isDirectM3U8Route 判断一条播放线路是否为可直接由原生播放器播放的 HLS/MP4 直链线路。
// 参数：
//   - rt: 影片播放线路
//
// 返回值：
//   - bool: true 表示包含 m3u8/mp4 直链，应优先排在前面
func isDirectM3U8Route(rt tvbox.PlayRoute) bool {
	if strings.Contains(strings.ToLower(rt.Flag), "m3u8") {
		return true
	}
	if len(rt.Episodes) > 0 {
		u := strings.ToLower(rt.Episodes[0].URL)
		if strings.Contains(u, ".m3u8") || strings.Contains(u, ".mp4") {
			return true
		}
	}
	return false
}

// handleTVDetail 获取单部影片的完整介绍、播放线路与分集列表，并自动将 m3u8 直链线路排至最前。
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
	ctx, cancel := context.WithTimeout(r.Context(), 6*time.Second)
	defer cancel()

	detail, err := s.tv.Detail(ctx, site, vodID)
	if err != nil {
		writeError(w, http.StatusBadGateway, err)
		return
	}

	// 将可直接播放的 m3u8 / mp4 直链线路排到最前面，避免默认选中网页播放器线路导致 Source error
	sortedRoutes := append([]tvbox.PlayRoute(nil), detail.Routes...)
	sort.SliceStable(sortedRoutes, func(i, j int) bool {
		di := isDirectM3U8Route(sortedRoutes[i])
		dj := isDirectM3U8Route(sortedRoutes[j])
		return di && !dj
	})

	type epDTO struct {
		Name  string `json:"name"`
		URL   string `json:"url"`
		Index int    `json:"index"`
	}
	type routeDTO struct {
		Flag     string  `json:"flag"`
		Episodes []epDTO `json:"episodes"`
	}
	routes := make([]routeDTO, 0, len(sortedRoutes))
	for _, rt := range sortedRoutes {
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

// handleTVPlay 解析指定影片选集的播放地址，并自动通过本地流代理启用 m3u8 密钥重写、伪图 TS 兼容与广告过滤。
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
	ctx, cancel := context.WithTimeout(r.Context(), 6*time.Second)
	defer cancel()

	res, err := s.tv.Play(ctx, site, flag, epURL)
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

	// 经过本地媒体代理：自动重写 m3u8 密钥/分片扩展名、剥离伪图头并过滤短插播广告
	proxyPath := s.proxy.RegisterStream(s.tv.MediaClient(), playURL, res.Headers, true)
	writeJSON(w, http.StatusOK, map[string]any{
		"playUrl": s.baseURL() + proxyPath,
		"rawUrl":  playURL,
	})
}

// handleTVLivePlay 为单条电视直播流注册零缓存本地容错代理路由，注入 #EXTVLCOPT 自定义请求头并支持自签/过期证书。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象（查询参数 url、ua、referer、origin）
func (s *Server) handleTVLivePlay(w http.ResponseWriter, r *http.Request) {
	rawURL := strings.TrimSpace(r.URL.Query().Get("url"))
	if rawURL == "" {
		writeError(w, http.StatusBadRequest, errors.New("直播地址不能为空"))
		return
	}
	headers := make(map[string]string)
	if ua := strings.TrimSpace(r.URL.Query().Get("ua")); ua != "" {
		headers["User-Agent"] = ua
	}
	if ref := strings.TrimSpace(r.URL.Query().Get("referer")); ref != "" {
		headers["Referer"] = ref
	}
	if ori := strings.TrimSpace(r.URL.Query().Get("origin")); ori != "" {
		headers["Origin"] = ori
	}
	proxyPath := s.proxy.RegisterLiveStream(s.tv.MediaClient(), rawURL, headers)
	writeJSON(w, http.StatusOK, map[string]any{
		"playUrl": s.baseURL() + proxyPath,
		"rawUrl":  rawURL,
	})
}
