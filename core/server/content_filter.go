package server

import (
	"strings"

	"mydramatv/core/internal/tvbox"
)

// blockedCategoryKeywords 定义电视直播分组、影视点播分类及外部站点的少儿不宜关键词黑名单（统一按小写匹配）。
var blockedCategoryKeywords = []string{
	"伦理", "倫理", "理论", "理論", "福利", "成人", "情色", "色情", "三级", "三級",
	"写真", "寫真", "擦边", "擦邊", "两性", "兩性", "午夜", "深夜", "限制级", "限制級",
	"r级", "r級", "18+", "18禁", "禁片", "禁忌", "无码", "無碼", "有码", "有碼",
	"里番", "裏番", "肉番", "h漫", "绅士", "紳士", "色播", "秀场", "秀場",
	"性爱", "性愛", "情欲", "情慾", "诱惑", "誘惑", "偷拍", "自拍", "丝袜", "絲襪",
	"美腿", "sm", "麻豆", "精东", "精東", "天美传媒", "果冻传媒", "蜜桃传媒", "星空传媒", "杏吧",
	"草榴", "老司机", "老司機", "抖阴", "抖陰", "色诱", "色誘", "淫", "嫖", "裸聊", "艳照", "艷照",
	"热舞", "熱舞", "美女热舞", "韩国主播", "韓國主播", "美女主播", "女优", "女優", "av女优",
	"日本有码", "日本无码", "欧美情色", "亚洲情色", "中文字幕", "国产自拍",
	"国产传媒", "动漫成人", "成人动漫", "成人电影", "成人影院", "午夜剧场",
	"午夜影院", "午夜福利", "福利视频", "福利电影", "私密", "涩涩", "污漫",
	"adult", "nsfw", "porn", "xxx", "erotic", "hentai", "jav", "18only",
}

// blockedTitleKeywords 定义影片标题或频道名中强特征的少儿不宜关键词（避免误杀正常影视与新闻频道）。
var blockedTitleKeywords = []string{
	"伦理片", "倫理片", "三级片", "三級片", "福利片", "成人片", "情色片", "色情",
	"无码", "無碼", "有码", "有碼", "擦边", "擦邊", "18禁", "18+",
	"麻豆传媒", "果冻传媒", "精东影业", "天美传媒", "里番", "裏番", "肉番",
	"午夜福利", "午夜剧场", "女优", "女優", "av解说", "偷拍", "裸聊", "色播", "nsfw", "porn", "hentai",
}

// containsAnyKeyword 判断目标字符串（忽略大小写）是否命中给定关键词切片中的任意一项。
// 参数：
//   - text: 待检测文本
//   - keywords: 小写关键词列表
//
// 返回值：
//   - bool: 命中返回 true，否则返回 false
func containsAnyKeyword(text string, keywords []string) bool {
	normalized := strings.ToLower(strings.TrimSpace(text))
	if normalized == "" {
		return false
	}
	for _, kw := range keywords {
		if strings.Contains(normalized, kw) {
			return true
		}
	}
	return false
}

// isBlockedCategoryName 判断影视点播分类名称或直播分组名称是否属于少儿不宜分类。
// 参数：
//   - name: 分类名或分组名
//
// 返回值：
//   - bool: 若命中少儿不宜规则返回 true，应当过滤
func isBlockedCategoryName(name string) bool {
	normalized := strings.ToLower(strings.TrimSpace(name))
	if normalized == "" {
		return false
	}
	if normalized == "av" || strings.HasPrefix(normalized, "av ") || strings.HasSuffix(normalized, " av") ||
		strings.Contains(normalized, "av片") || strings.Contains(normalized, "av区") {
		return true
	}
	return containsAnyKeyword(normalized, blockedCategoryKeywords)
}

// isBlockedSiteName 判断外部导入的影视站点名称是否属于少儿不宜站点。
// 参数：
//   - name: 站点名称
//
// 返回值：
//   - bool: 命中少儿不宜站点规则返回 true
func isBlockedSiteName(name string) bool {
	return isBlockedCategoryName(name)
}

// isBlockedVodItem 判断单部影视条目是否属于少儿不宜内容（同时校验其分类名与强特征标题词）。
// 参数：
//   - v: TVBox 协议返回的影视条目
//
// 返回值：
//   - bool: 若应被过滤返回 true
func isBlockedVodItem(v tvbox.Vod) bool {
	if isBlockedCategoryName(v.TypeName) {
		return true
	}
	if containsAnyKeyword(v.Title, blockedTitleKeywords) {
		return true
	}
	return false
}

// filterVodCategories 过滤掉影视站点首页返回中的少儿不宜分类，并返回被屏蔽的分类 ID 集合。
// 参数：
//   - cats: 原始分类列表
//
// 返回值：
//   - []tvbox.Category: 安全可见的分类列表
//   - map[string]bool: 被屏蔽的分类 ID 集合
func filterVodCategories(cats []tvbox.Category) ([]tvbox.Category, map[string]bool) {
	safe := make([]tvbox.Category, 0, len(cats))
	blocked := make(map[string]bool)
	for _, c := range cats {
		if isBlockedCategoryName(c.Name) {
			if id := strings.TrimSpace(c.ID); id != "" {
				blocked[id] = true
			}
			continue
		}
		safe = append(safe, c)
	}
	return safe, blocked
}

// filterVodItems 从影视条目列表中过滤掉少儿不宜分类或标题的影片。
// 参数：
//   - items: 原始影视条目列表
//
// 返回值：
//   - []tvbox.Vod: 过滤后的安全影视条目列表
func filterVodItems(items []tvbox.Vod) []tvbox.Vod {
	safe := make([]tvbox.Vod, 0, len(items))
	for _, it := range items {
		if isBlockedVodItem(it) {
			continue
		}
		safe = append(safe, it)
	}
	return safe
}

// filterLiveGroups 过滤电视直播分组与频道中的少儿不宜内容，保证家庭大屏观看安全。
// 参数：
//   - groups: 原始解析出的直播分组列表
//
// 返回值：
//   - []tvbox.LiveGroup: 过滤后的安全直播分组列表
func filterLiveGroups(groups []tvbox.LiveGroup) []tvbox.LiveGroup {
	safeGroups := make([]tvbox.LiveGroup, 0, len(groups))
	for _, g := range groups {
		gName := strings.TrimSpace(g.Name)
		if isBlockedCategoryName(gName) || gName == "更新时间" || gName == "更新日期" {
			continue
		}
		safeChannels := make([]tvbox.LiveChannel, 0, len(g.Channels))
		for _, ch := range g.Channels {
			if isBlockedCategoryName(ch.Group) || containsAnyKeyword(ch.Name, blockedTitleKeywords) {
				continue
			}
			safeChannels = append(safeChannels, ch)
		}
		if len(safeChannels) > 0 {
			safeGroups = append(safeGroups, tvbox.LiveGroup{
				Name:     g.Name,
				Channels: safeChannels,
			})
		}
	}
	return safeGroups
}
