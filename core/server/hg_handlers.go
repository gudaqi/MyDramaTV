package server

import (
	"errors"
	"net/http"
	"net/url"
	"strings"

	"mydramatv/core/internal/hg"
)

// hgSeriesDTO 定义返回给移动端的红果短剧条目数据结构，严格映射 hg.Series 真实字段。
type hgSeriesDTO struct {
	ID           string   `json:"id"`
	Title        string   `json:"title"`
	CoverURL     string   `json:"coverUrl"`
	Abstract     string   `json:"abstract"`
	Score        string   `json:"score"`
	Category     string   `json:"category"`
	StatusText   string   `json:"statusText"`
	EpisodeCount int      `json:"episodeCount"`
	RankPosition int      `json:"rankPosition,omitempty"`
	Actors       []string `json:"actors"`
	Tags         []string `json:"tags"`
}

// hgEpisodeDTO 定义返回给移动端的红果短剧单集数据结构。
type hgEpisodeDTO struct {
	ID         string `json:"id"`
	Index      int    `json:"index"`
	Title      string `json:"title"`
	DurationMs int64  `json:"durationMs"`
	CoverURL   string `json:"coverUrl"`
}

// toHGSeriesDTO 将内部 hg.Series 转换为移动端 JSON DTO，并将封面地址转为本地代理地址。
// 参数：
//   - item: 红果 SDK 返回的剧集对象
//
// 返回值：
//   - hgSeriesDTO: 序列化就绪的剧集 DTO
func (s *Server) toHGSeriesDTO(item hg.Series) hgSeriesDTO {
	cover := ""
	if item.CoverURL != "" {
		cover = s.baseURL() + "/api/hg/image?url=" + url.QueryEscape(item.CoverURL)
	}
	actors := item.Actors
	if actors == nil {
		actors = []string{}
	}
	tags := item.Tags
	if tags == nil {
		tags = []string{}
	}
	return hgSeriesDTO{
		ID:           item.ID,
		Title:        item.Title,
		CoverURL:     cover,
		Abstract:     item.Abstract,
		Score:        item.Score,
		Category:     item.Category,
		StatusText:   item.DisplayStatus(),
		EpisodeCount: item.EpisodeCount,
		Actors:       actors,
		Tags:         tags,
	}
}

// handleHGDiscover 获取红果短剧发现页列表（支持推荐/真人剧/漫剧等频道及分页游标）。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象（查询参数 channel、cursor）
func (s *Server) handleHGDiscover(w http.ResponseWriter, r *http.Request) {
	channel := strings.TrimSpace(r.URL.Query().Get("channel"))
	cursor := strings.TrimSpace(r.URL.Query().Get("cursor"))

	page, err := s.hg.Discover(r.Context(), channel, cursor)
	if err != nil {
		writeError(w, http.StatusBadGateway, err)
		return
	}
	items := make([]hgSeriesDTO, 0, len(page.Items))
	for _, it := range page.Items {
		items = append(items, s.toHGSeriesDTO(it))
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"items":   items,
		"cursor":  page.Cursor,
		"hasMore": page.HasMore,
	})
}

// handleHGSearch 按关键词搜索红果短剧与漫剧。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象（查询参数 q、cursor）
func (s *Server) handleHGSearch(w http.ResponseWriter, r *http.Request) {
	q := strings.TrimSpace(r.URL.Query().Get("q"))
	if q == "" {
		writeError(w, http.StatusBadRequest, errors.New("搜索关键词不能为空"))
		return
	}
	cursor := strings.TrimSpace(r.URL.Query().Get("cursor"))
	page, err := s.hg.Search(r.Context(), q, cursor, nil)
	if err != nil {
		writeError(w, http.StatusBadGateway, err)
		return
	}
	items := make([]hgSeriesDTO, 0, len(page.Items))
	for _, it := range page.Items {
		items = append(items, s.toHGSeriesDTO(it))
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"items":   items,
		"cursor":  page.Cursor,
		"hasMore": page.HasMore,
	})
}

// handleHGHotSearch 获取红果短剧实时热搜词列表。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象
func (s *Server) handleHGHotSearch(w http.ResponseWriter, r *http.Request) {
	hot, err := s.hg.HotSearch(r.Context())
	if err != nil {
		writeError(w, http.StatusBadGateway, err)
		return
	}
	writeJSON(w, http.StatusOK, hot)
}

// handleHGRank 获取红果短剧排行榜数据。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象（查询参数 content、board、cursor）
func (s *Server) handleHGRank(w http.ResponseWriter, r *http.Request) {
	content := strings.TrimSpace(r.URL.Query().Get("content"))
	board := strings.TrimSpace(r.URL.Query().Get("board"))
	cursor := strings.TrimSpace(r.URL.Query().Get("cursor"))

	page, err := s.hg.ShortRank(r.Context(), content, board, cursor)
	if err != nil {
		writeError(w, http.StatusBadGateway, err)
		return
	}
	// 若无参初次请求仅返回榜单板块目录而无条目，自动选用默认选中板块再拉一次真实榜单条目
	if len(page.Items) == 0 && len(page.Contents) > 0 && content == "" && board == "" {
		pickedContent := ""
		pickedBoard := ""
		for _, c := range page.Contents {
			if c.Selected || pickedContent == "" {
				pickedContent = c.ID
				pickedBoard = ""
				for _, b := range c.Boards {
					if b.Selected || pickedBoard == "" {
						pickedBoard = b.ID
					}
					if b.Selected {
						break
					}
				}
				if c.Selected {
					break
				}
			}
		}
		if pickedContent != "" || pickedBoard != "" {
			if p2, err2 := s.hg.ShortRank(r.Context(), pickedContent, pickedBoard, cursor); err2 == nil {
				page = p2
			}
		}
	}

	type rankBoardDTO struct {
		ContentID string `json:"contentId"`
		BoardID   string `json:"boardId"`
		Name      string `json:"name"`
		Selected  bool   `json:"selected"`
	}
	var boards []rankBoardDTO
	for _, c := range page.Contents {
		for _, b := range c.Boards {
			label := b.Name
			if len(page.Contents) > 1 && c.Name != "" && !strings.Contains(b.Name, c.Name) {
				label = c.Name + " · " + b.Name
			}
			boards = append(boards, rankBoardDTO{
				ContentID: c.ID,
				BoardID:   b.ID,
				Name:      label,
				Selected:  (c.ID == page.Content && b.ID == page.Board) || (page.Board == "" && c.Selected && b.Selected),
			})
		}
	}
	if boards == nil {
		boards = []rankBoardDTO{}
	}

	items := make([]hgSeriesDTO, 0, len(page.Items))
	for i, it := range page.Items {
		cover := ""
		if it.CoverURL != "" {
			cover = s.baseURL() + "/api/hg/image?url=" + url.QueryEscape(it.CoverURL)
		}
		actors := []string{}
		if strings.TrimSpace(it.Actor) != "" {
			actors = []string{strings.TrimSpace(it.Actor)}
		}
		pos := it.Position
		if pos <= 0 && cursor == "" {
			pos = i + 1
		}
		items = append(items, hgSeriesDTO{
			ID:           it.SeriesID,
			Title:        it.Title,
			CoverURL:     cover,
			Abstract:     it.Intro,
			Score:        it.Score,
			EpisodeCount: it.EpisodeCount,
			RankPosition: pos,
			Actors:       actors,
			Tags:         []string{},
		})
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"items":   items,
		"cursor":  page.Cursor,
		"hasMore": page.HasMore,
		"content": page.Content,
		"board":   page.Board,
		"boards":  boards,
	})
}

// handleHGSeriesDetail 获取单部红果短剧的详细元数据。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象（查询参数 id）
func (s *Server) handleHGSeriesDetail(w http.ResponseWriter, r *http.Request) {
	id := strings.TrimSpace(r.URL.Query().Get("id"))
	if id == "" {
		writeError(w, http.StatusBadRequest, errors.New("缺少剧集 id"))
		return
	}
	series, err := s.hg.GetSeries(r.Context(), id)
	if err != nil {
		writeError(w, http.StatusBadGateway, err)
		return
	}
	writeJSON(w, http.StatusOK, s.toHGSeriesDTO(series))
}

// handleHGEpisodes 获取指定红果短剧的全部选集列表。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象（查询参数 seriesId）
func (s *Server) handleHGEpisodes(w http.ResponseWriter, r *http.Request) {
	seriesID := strings.TrimSpace(r.URL.Query().Get("seriesId"))
	if seriesID == "" {
		writeError(w, http.StatusBadRequest, errors.New("缺少 seriesId"))
		return
	}
	eps, err := s.hg.ListEpisodes(r.Context(), seriesID)
	if err != nil {
		writeError(w, http.StatusBadGateway, err)
		return
	}
	out := make([]hgEpisodeDTO, 0, len(eps))
	for _, ep := range eps {
		cover := ""
		if ep.CoverURL != "" {
			cover = s.baseURL() + "/api/hg/image?url=" + url.QueryEscape(ep.CoverURL)
		}
		out = append(out, hgEpisodeDTO{
			ID:         ep.ID,
			Index:      ep.Index,
			Title:      ep.Title,
			DurationMs: ep.Duration.Milliseconds(),
			CoverURL:   cover,
		})
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"episodes": out,
	})
}

// handleHGPlay 解析红果短剧单集播放流；若为 CENC 加密流则自动注册本地解密代理并返回明文流地址。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象（查询参数 episodeId）
func (s *Server) handleHGPlay(w http.ResponseWriter, r *http.Request) {
	epID := strings.TrimSpace(r.URL.Query().Get("episodeId"))
	if epID == "" {
		writeError(w, http.StatusBadRequest, errors.New("缺少 episodeId"))
		return
	}
	pb, err := s.hg.ResolvePlayback(r.Context(), epID)
	if err != nil {
		writeError(w, http.StatusBadGateway, err)
		return
	}
	if len(pb.Streams) == 0 {
		writeError(w, http.StatusBadGateway, errors.New("未解析到可用视频流"))
		return
	}

	chosen := pickBestHGStream(pb.Streams)
	playURL := chosen.URL

	// 若红果返回了加密流与解密密钥，则注册本地 CENC 流式解密代理
	if pb.KeyHex != "" && (chosen.Protected || pb.Protected) {
		proxyPath, perr := s.proxy.RegisterCENC(r.Context(), s.hg.MediaClient(), chosen.URL, nil, pb.KeyHex)
		if perr != nil && chosen.BackupURL != "" {
			proxyPath, perr = s.proxy.RegisterCENC(r.Context(), s.hg.MediaClient(), chosen.BackupURL, nil, pb.KeyHex)
		}
		if perr != nil {
			writeError(w, http.StatusBadGateway, perr)
			return
		}
		playURL = s.baseURL() + proxyPath
	}

	writeJSON(w, http.StatusOK, map[string]any{
		"episodeId":  pb.EpisodeID,
		"playUrl":    playURL,
		"definition": chosen.Definition,
		"quality":    chosen.Quality,
		"codec":      chosen.Codec,
		"durationMs": pb.Duration.Milliseconds(),
	})
}

// pickBestHGStream 从红果返回的多档清晰度流中优先选择最高码率的 MP4/直链流。
// 参数：
//   - streams: 红果解析返回的视频流候选列表
//
// 返回值：
//   - hg.Stream: 选中的最佳视频流对象
func pickBestHGStream(streams []hg.Stream) hg.Stream {
	best := streams[0]
	for _, st := range streams[1:] {
		if st.URL == "" {
			continue
		}
		if st.Bitrate > best.Bitrate {
			best = st
		}
	}
	return best
}

// handleHGImage 代理拉取红果签名封面图片，解决移动端直接请求可能缺少请求头的问题。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象（查询参数 url）
func (s *Server) handleHGImage(w http.ResponseWriter, r *http.Request) {
	rawURL := strings.TrimSpace(r.URL.Query().Get("url"))
	if rawURL == "" {
		http.Error(w, "missing url", http.StatusBadRequest)
		return
	}
	data, err := s.hg.Image(r.Context(), rawURL)
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadGateway)
		return
	}
	w.Header().Set("Content-Type", http.DetectContentType(data))
	w.Header().Set("Cache-Control", "public, max-age=86400")
	w.WriteHeader(http.StatusOK)
	_, _ = w.Write(data)
}

// handleHGResetDevice 重置红果短剧本地匿名设备指纹（遇到限流或风控时调用）。
// 参数：
//   - w: HTTP 响应写入器
//   - r: HTTP 请求对象
func (s *Server) handleHGResetDevice(w http.ResponseWriter, r *http.Request) {
	if err := s.hg.ResetDevice(r.Context()); err != nil {
		writeError(w, http.StatusInternalServerError, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}
