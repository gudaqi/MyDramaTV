package com.mydramatv.android.data

/**
 * 应用顶层模式枚举，复刻 MyDouyin 电脑版单窗多模式切换理念，
 * 后续扩展抖音、B站、YouTube 等模块时只需在此追加模式项。
 */
enum class AppMode(val label: String) {
    HOME("精选"),
    LIVE_TV("直播"),
    VOD("片库"),
    DRAMA("短剧")
}

/**
 * 红果短剧条目数据模型，严格对应 Go 服务 /api/hg/ 相关接口返回字段。
 */
data class DramaSeries(
    val id: String = "",
    val title: String = "",
    val coverUrl: String = "",
    val abstractText: String = "",
    val score: String = "",
    val category: String = "",
    val statusText: String = "",
    val episodeCount: Int = 0,
    val rankPosition: Int = 0,
    val actors: List<String> = emptyList(),
    val tags: List<String> = emptyList()
)

/**
 * 红果短剧热播榜单分组与子榜选项（由真实榜单接口返回）。
 */
data class DramaRankBoard(
    val contentId: String = "",
    val boardId: String = "",
    val name: String = "",
    val selected: Boolean = false
)

/**
 * 红果短剧分页结果模型。
 */
data class DramaPage(
    val items: List<DramaSeries> = emptyList(),
    val cursor: String = "",
    val hasMore: Boolean = false,
    val contentId: String = "",
    val boardId: String = "",
    val boards: List<DramaRankBoard> = emptyList()
)

/**
 * 红果短剧单集信息模型。
 */
data class DramaEpisode(
    val id: String = "",
    val index: Int = 0,
    val title: String = "",
    val durationMs: Long = 0L,
    val coverUrl: String = ""
)

/**
 * 红果短剧单集播放解析结果模型。
 */
data class DramaPlayInfo(
    val episodeId: String = "",
    val playUrl: String = "",
    val definition: String = "",
    val quality: String = "",
    val codec: String = "",
    val durationMs: Long = 0L
)

/**
 * 电视直播频道条目模型，对应 M3U/TXT 直播源真实解析结果。
 */
data class LiveChannel(
    val name: String = "",
    val group: String = "",
    val logo: String = "",
    val urls: List<String> = emptyList(),
    val headers: Map<String, String> = emptyMap()
)

/**
 * 电视直播频道分组模型。
 */
data class LiveGroup(
    val name: String = "",
    val channels: List<LiveChannel> = emptyList()
)

/**
 * 影视点播站点信息模型。
 */
data class VodSite(
    val key: String = "",
    val name: String = ""
)

/**
 * 影视点播分类条目模型。
 */
data class VodCategory(
    val id: String = "",
    val name: String = ""
)

/**
 * 影视点播影片卡片模型。
 */
data class VodItem(
    val siteKey: String = "",
    val siteName: String = "",
    val id: String = "",
    val title: String = "",
    val coverUrl: String = "",
    val remarks: String = "",
    val typeName: String = "",
    val year: String = "",
    val area: String = "",
    val score: String = "",
    val actor: String = "",
    val director: String = "",
    val content: String = ""
)

/**
 * 影视点播首页返回模型。
 */
data class VodHomeResult(
    val categories: List<VodCategory> = emptyList(),
    val items: List<VodItem> = emptyList()
)

/**
 * 影视点播分类分页结果模型。
 */
data class VodCategoryPage(
    val items: List<VodItem> = emptyList(),
    val page: Int = 1,
    val hasMore: Boolean = false
)

/**
 * 影视点播单集模型。
 */
data class VodEpisode(
    val name: String = "",
    val url: String = "",
    val index: Int = 0
)

/**
 * 影视点播播放线路模型。
 */
data class VodPlayRoute(
    val flag: String = "",
    val episodes: List<VodEpisode> = emptyList()
)

/**
 * 影视点播详情页数据模型。
 */
data class VodDetail(
    val vod: VodItem = VodItem(),
    val routes: List<VodPlayRoute> = emptyList()
)

/**
 * 播放器页面统一的待播放剧集条目模型（同时服务红果短剧与影视点播）。
 */
data class PlayableEpisode(
    val id: String = "",
    val title: String = "",
    val rawUrl: String = ""
)
