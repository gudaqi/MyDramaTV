package com.mydramatv.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 负责与本机回环 Go 核心服务通信的异步 API 客户端。
 *
 * @param baseUrl 本地 Go 核心服务基础地址（形如 "http://127.0.0.1:<port>"）
 */
class ApiClient(private val baseUrl: String) {

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /**
     * 向本地 Go 服务发起 GET 请求并解析返回的 JSONObject。
     *
     * @param path 接口路径（例如 "/api/hg/discover"）
     * @param params 查询参数键值对
     * @return 解析后的 JSONObject
     * @throws IOException 当网络异常或服务端返回非 2xx 错误时抛出
     */
    private suspend fun getJson(path: String, params: Map<String, String> = emptyMap()): JSONObject =
        withContext(Dispatchers.IO) {
            val urlBuilder = (baseUrl + path).toHttpUrl().newBuilder()
            params.forEach { (k, v) ->
                if (v.isNotEmpty()) {
                    urlBuilder.addQueryParameter(k, v)
                }
            }
            val req = Request.Builder().url(urlBuilder.build()).get().build()
            httpClient.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errMsg = runCatching { JSONObject(bodyStr).optString("error") }
                        .getOrDefault("")
                        .ifEmpty { "请求失败 (${resp.code})" }
                    throw IOException(errMsg)
                }
                if (bodyStr.isEmpty()) JSONObject() else JSONObject(bodyStr)
            }
        }

    /**
     * 将 JSONObject 解析为 DramaSeries 数据对象。
     *
     * @param obj 单个剧集的 JSON 对象
     * @return DramaSeries 实例
     */
    private fun parseDramaSeries(obj: JSONObject): DramaSeries {
        return DramaSeries(
            id = obj.optString("id"),
            title = obj.optString("title"),
            coverUrl = obj.optString("coverUrl"),
            abstractText = obj.optString("abstract"),
            score = obj.optString("score"),
            category = obj.optString("category"),
            statusText = obj.optString("statusText"),
            episodeCount = obj.optInt("episodeCount", 0),
            rankPosition = obj.optInt("rankPosition", 0),
            actors = jsonArrayToStrings(obj.optJSONArray("actors")),
            tags = jsonArrayToStrings(obj.optJSONArray("tags"))
        )
    }

    /**
     * 将 JSONArray 安全转换为字符串列表。
     *
     * @param arr 可能为空的 JSONArray
     * @return 字符串列表
     */
    private fun jsonArrayToStrings(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optString(i)
            if (s.isNotEmpty()) list.add(s)
        }
        return list
    }

    /**
     * 获取红果短剧发现页列表。
     *
     * @param channel 频道标识（空字符串为默认推荐）
     * @param cursor 分页游标
     * @return 红果短剧分页结果
     */
    suspend fun hgDiscover(channel: String = "", cursor: String = ""): DramaPage {
        val json = getJson("/api/hg/discover", mapOf("channel" to channel, "cursor" to cursor))
        return parseDramaPage(json)
    }

    /**
     * 获取红果短剧实时热搜关键词列表。
     *
     * @return 去重后的真实热搜词列表
     */
    suspend fun hgHotSearch(): List<String> {
        val json = getJson("/api/hg/hot")
        val result = linkedSetOf<String>()
        val guesses = json.optJSONArray("guesses")
        if (guesses != null) {
            for (i in 0 until guesses.length()) {
                val w = guesses.optString(i).trim()
                if (w.isNotEmpty()) result.add(w)
            }
        }
        val boards = json.optJSONArray("boards")
        if (boards != null) {
            for (i in 0 until boards.length()) {
                val b = boards.optJSONObject(i) ?: continue
                val bItems = b.optJSONArray("items") ?: continue
                for (j in 0 until bItems.length()) {
                    val word = bItems.optJSONObject(j)?.optString("word")?.trim().orEmpty()
                    if (word.isNotEmpty()) result.add(word)
                }
            }
        }
        return result.toList()
    }

    /**
     * 获取红果短剧排行榜列表及真实子榜分组。
     *
     * @param cursor 分页游标
     * @param contentId 可选内容大类 ID（如真人剧/漫剧）
     * @param boardId 可选榜单类型 ID（如热播榜/新剧榜）
     * @return 红果短剧分页结果
     */
    suspend fun hgRank(
        cursor: String = "",
        contentId: String = "",
        boardId: String = ""
    ): DramaPage {
        val params = buildMap {
            if (cursor.isNotEmpty()) put("cursor", cursor)
            if (contentId.isNotEmpty()) put("content", contentId)
            if (boardId.isNotEmpty()) put("board", boardId)
        }
        val json = getJson("/api/hg/rank", params)
        return parseDramaPage(json)
    }

    /**
     * 按关键词搜索红果短剧与漫剧。
     *
     * @param query 搜索关键词
     * @param cursor 分页游标
     * @return 红果短剧分页结果
     */
    suspend fun hgSearch(query: String, cursor: String = ""): DramaPage {
        val json = getJson("/api/hg/search", mapOf("q" to query, "cursor" to cursor))
        return parseDramaPage(json)
    }

    /**
     * 解析红果分页 JSON 响应。
     *
     * @param json 服务端返回的 JSONObject
     * @return DramaPage 分页对象
     */
    private fun parseDramaPage(json: JSONObject): DramaPage {
        val arr = json.optJSONArray("items")
        val items = mutableListOf<DramaSeries>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { items.add(parseDramaSeries(it)) }
            }
        }
        val boardsArr = json.optJSONArray("boards")
        val boards = mutableListOf<DramaRankBoard>()
        if (boardsArr != null) {
            for (i in 0 until boardsArr.length()) {
                val bObj = boardsArr.optJSONObject(i) ?: continue
                val name = bObj.optString("name")
                if (name.isNotEmpty()) {
                    boards.add(
                        DramaRankBoard(
                            contentId = bObj.optString("contentId"),
                            boardId = bObj.optString("boardId"),
                            name = name,
                            selected = bObj.optBoolean("selected", false)
                        )
                    )
                }
            }
        }
        return DramaPage(
            items = items,
            cursor = json.optString("cursor"),
            hasMore = json.optBoolean("hasMore", false),
            contentId = json.optString("content"),
            boardId = json.optString("board"),
            boards = boards
        )
    }

    /**
     * 获取单部红果短剧的完整详情。
     *
     * @param seriesId 剧集 ID
     * @return DramaSeries 剧集详情对象
     */
    suspend fun hgSeriesDetail(seriesId: String): DramaSeries {
        val json = getJson("/api/hg/series", mapOf("id" to seriesId))
        return parseDramaSeries(json)
    }

    /**
     * 获取红果短剧的全部选集列表。
     *
     * @param seriesId 剧集 ID
     * @return 选集列表
     */
    suspend fun hgEpisodes(seriesId: String): List<DramaEpisode> {
        val json = getJson("/api/hg/episodes", mapOf("seriesId" to seriesId))
        val arr = json.optJSONArray("episodes") ?: return emptyList()
        val list = mutableListOf<DramaEpisode>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            list.add(
                DramaEpisode(
                    id = obj.optString("id"),
                    index = obj.optInt("index", i + 1),
                    title = obj.optString("title"),
                    durationMs = obj.optLong("durationMs", 0L),
                    coverUrl = obj.optString("coverUrl")
                )
            )
        }
        return list
    }

    /**
     * 解析红果短剧单集播放地址（加密流会自动转为本地解密代理 URL）。
     *
     * @param episodeId 单集 ID
     * @return DramaPlayInfo 播放信息
     */
    suspend fun hgResolvePlay(episodeId: String): DramaPlayInfo {
        val json = getJson("/api/hg/play", mapOf("episodeId" to episodeId))
        return DramaPlayInfo(
            episodeId = json.optString("episodeId"),
            playUrl = json.optString("playUrl"),
            definition = json.optString("definition"),
            quality = json.optString("quality"),
            codec = json.optString("codec"),
            durationMs = json.optLong("durationMs", 0L)
        )
    }

    /**
     * 重置红果本地匿名设备身份，用于应对偶尔触发的限流。
     */
    suspend fun hgResetDevice() {
        getJson("/api/hg/reset-device")
    }

    /**
     * 拉取并解析用户提供的 M3U / TXT 电视直播源（默认复用本地 30 分钟缓存秒开）。
     *
     * @param liveUrl M3U 或 TXT 直播源订阅链接
     * @param force true 表示跳过缓存强制从网络刷新
     * @return 按分类聚合的直播频道分组列表
     */
    suspend fun tvLoadLive(liveUrl: String, force: Boolean = false): List<LiveGroup> {
        val params = if (force) mapOf("url" to liveUrl, "force" to "1") else mapOf("url" to liveUrl)
        val json = getJson("/api/tv/live", params)
        val groupsArr = json.optJSONArray("groups") ?: return emptyList()
        val groups = mutableListOf<LiveGroup>()
        for (i in 0 until groupsArr.length()) {
            val gObj = groupsArr.optJSONObject(i) ?: continue
            val chArr = gObj.optJSONArray("channels")
            val channels = mutableListOf<LiveChannel>()
            if (chArr != null) {
                for (j in 0 until chArr.length()) {
                    val cObj = chArr.optJSONObject(j) ?: continue
                    val urls = jsonArrayToStrings(cObj.optJSONArray("urls"))
                    if (urls.isNotEmpty()) {
                        val hdrObj = cObj.optJSONObject("headers")
                        val headers = buildMap {
                            if (hdrObj != null) {
                                val keys = hdrObj.keys()
                                while (keys.hasNext()) {
                                    val k = keys.next()
                                    val v = hdrObj.optString(k)
                                    if (v.isNotEmpty()) put(k, v)
                                }
                            }
                        }
                        channels.add(
                            LiveChannel(
                                name = cObj.optString("name"),
                                group = cObj.optString("group"),
                                logo = cObj.optString("logo"),
                                urls = urls,
                                headers = headers
                            )
                        )
                    }
                }
            }
            if (channels.isNotEmpty()) {
                groups.add(LiveGroup(name = gObj.optString("name"), channels = channels))
            }
        }
        return ContentFilter.filterLiveGroups(groups)
    }

    /**
     * 为电视直播流申请本地零缓存容错代理地址（注入 User-Agent/Referer 及容错 TLS）。
     *
     * @param rawUrl 原始直播流 URL
     * @param headers 频道自带的可选请求头映射
     * @return 本地 Go 代理播放地址
     */
    suspend fun tvResolveLivePlay(rawUrl: String, headers: Map<String, String> = emptyMap()): String {
        val params = buildMap {
            put("url", rawUrl)
            headers["User-Agent"]?.takeIf { it.isNotEmpty() }?.let { put("ua", it) }
            headers["Referer"]?.takeIf { it.isNotEmpty() }?.let { put("referer", it) }
            headers["Origin"]?.takeIf { it.isNotEmpty() }?.let { put("origin", it) }
        }
        val json = getJson("/api/tv/live-play", params)
        return json.optString("playUrl", rawUrl)
    }

    /**
     * 获取当前已加载的所有影视站点列表。
     *
     * @return 影视站点列表
     */
    suspend fun tvSites(): List<VodSite> {
        val json = getJson("/api/tv/sites")
        val arr = json.optJSONArray("sites") ?: return emptyList()
        val list = mutableListOf<VodSite>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val name = obj.optString("name")
            if (!ContentFilter.isBlockedCategory(name)) {
                list.add(VodSite(key = obj.optString("key"), name = name))
            }
        }
        return list
    }

    /**
     * 导入外部 TVBox 订阅链接并返回解析出的安全纯 HTTP 影视站点列表。
     *
     * @param subUrl TVBox 订阅链接
     * @return 解析成功的站点列表
     */
    suspend fun tvLoadConfig(subUrl: String): List<VodSite> {
        val json = getJson("/api/tv/load-config", mapOf("url" to subUrl))
        val arr = json.optJSONArray("sites") ?: return emptyList()
        val list = mutableListOf<VodSite>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val name = obj.optString("name")
            if (!ContentFilter.isBlockedCategory(name)) {
                list.add(VodSite(key = obj.optString("key"), name = name))
            }
        }
        return list
    }

    /**
     * 获取指定影视站点的分类列表与首页推荐影片。
     *
     * @param siteKey 影视站点 Key
     * @return VodHomeResult 首页结果
     */
    suspend fun tvHome(siteKey: String): VodHomeResult {
        val json = getJson("/api/tv/home", mapOf("siteKey" to siteKey))
        val catArr = json.optJSONArray("categories")
        val cats = mutableListOf<VodCategory>()
        if (catArr != null) {
            for (i in 0 until catArr.length()) {
                val c = catArr.optJSONObject(i) ?: continue
                cats.add(VodCategory(id = c.optString("type_id"), name = c.optString("type_name")))
            }
        }
        return VodHomeResult(
            categories = ContentFilter.filterCategories(cats),
            items = ContentFilter.filterVods(parseVodList(json.optJSONArray("items")))
        )
    }

    /**
     * 获取指定影视站点分类下的分页影片列表（包含 hasMore 分页状态以支持触底无限加载）。
     *
     * @param siteKey 影视站点 Key
     * @param tid 分类 ID
     * @param page 页码（从 1 开始）
     * @return 分页影片结果对象
     */
    suspend fun tvCategory(siteKey: String, tid: String, page: Int = 1): VodCategoryPage {
        val json = getJson(
            "/api/tv/category",
            mapOf("siteKey" to siteKey, "tid" to tid, "page" to page.toString())
        )
        return VodCategoryPage(
            items = ContentFilter.filterVods(parseVodList(json.optJSONArray("items"))),
            page = json.optInt("page", page),
            hasMore = json.optBoolean("hasMore", false)
        )
    }

    /**
     * 全站并发搜索影视点播内容。
     *
     * @param query 搜索关键词
     * @return 汇总后的影片列表
     */
    suspend fun tvSearch(query: String): List<VodItem> {
        val json = getJson("/api/tv/search", mapOf("q" to query))
        return ContentFilter.filterVods(parseVodList(json.optJSONArray("items")))
    }

    /**
     * 获取单部影视作品的详情与所有播放线路/分集。
     *
     * @param siteKey 影视站点 Key
     * @param vodId 影片 ID
     * @return VodDetail 详情对象
     */
    suspend fun tvDetail(siteKey: String, vodId: String): VodDetail {
        val json = getJson("/api/tv/detail", mapOf("siteKey" to siteKey, "vodId" to vodId))
        val vodObj = json.optJSONObject("vod")
        val vod = if (vodObj != null) parseVodItem(vodObj) else VodItem()
        val routesArr = json.optJSONArray("routes")
        val routes = mutableListOf<VodPlayRoute>()
        if (routesArr != null) {
            for (i in 0 until routesArr.length()) {
                val rObj = routesArr.optJSONObject(i) ?: continue
                val epArr = rObj.optJSONArray("episodes")
                val eps = mutableListOf<VodEpisode>()
                if (epArr != null) {
                    for (j in 0 until epArr.length()) {
                        val eObj = epArr.optJSONObject(j) ?: continue
                        eps.add(
                            VodEpisode(
                                name = eObj.optString("name"),
                                url = eObj.optString("url"),
                                index = eObj.optInt("index", j)
                            )
                        )
                    }
                }
                routes.add(VodPlayRoute(flag = rObj.optString("flag"), episodes = eps))
            }
        }
        return VodDetail(vod = vod, routes = routes)
    }

    /**
     * 解析影视单集播放地址，同时返回本地去广告代理地址与原始直链兜底地址。
     *
     * @param siteKey 影视站点 Key
     * @param flag 线路标识
     * @param epUrl 分集原始地址
     * @return Pair(本地代理地址, 原始直链兜底地址)
     */
    suspend fun tvResolvePlay(siteKey: String, flag: String, epUrl: String): Pair<String, String> {
        val json = getJson(
            "/api/tv/play",
            mapOf("siteKey" to siteKey, "flag" to flag, "url" to epUrl)
        )
        return json.optString("playUrl") to json.optString("rawUrl")
    }

    /**
     * 将 JSONArray 解析为 VodItem 列表。
     *
     * @param arr 影片 JSON 数组
     * @return VodItem 列表
     */
    private fun parseVodList(arr: JSONArray?): List<VodItem> {
        if (arr == null) return emptyList()
        val list = mutableListOf<VodItem>()
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { list.add(parseVodItem(it)) }
        }
        return list
    }

    /**
     * 将单个影片 JSONObject 解析为 VodItem。
     *
     * @param obj 单个影片 JSON 对象
     * @return VodItem 实例
     */
    private fun parseVodItem(obj: JSONObject): VodItem {
        return VodItem(
            siteKey = obj.optString("siteKey"),
            siteName = obj.optString("siteName"),
            id = obj.optString("id"),
            title = obj.optString("title"),
            coverUrl = obj.optString("coverUrl"),
            remarks = obj.optString("remarks"),
            typeName = obj.optString("typeName"),
            year = obj.optString("year"),
            area = obj.optString("area"),
            score = obj.optString("score"),
            actor = obj.optString("actor"),
            director = obj.optString("director"),
            content = obj.optString("content")
        )
    }
}
