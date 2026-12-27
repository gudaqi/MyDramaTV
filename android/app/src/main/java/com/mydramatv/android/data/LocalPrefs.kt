package com.mydramatv.android.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * 单条轻量观看续播记录（仅保存在本地 SharedPreferences，保存集数与秒级播放进度，不建数据库、占用极低）。
 */
data class WatchRecord(
    val key: String,
    val type: String = "",
    val siteKey: String = "",
    val vodId: String = "",
    val title: String = "",
    val coverUrl: String = "",
    val episodeIndex: Int = 0,
    val episodeTitle: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = 0L
)

/**
 * 本地偏好设置管理器，仅在本机 SharedPreferences 保存用户的主题、直播源、收藏频道、影视订阅与最近 20 条秒级续播记忆。
 *
 * @param context Android 应用上下文
 */
class LocalPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("mydramatv_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_DARK_THEME = "dark_theme_v2"
        private const val KEY_LIVE_URL = "live_m3u_url"
        private const val KEY_VOD_SUB_URL = "vod_sub_url"
        private const val KEY_WATCH_HISTORY = "watch_history_v2"
        private const val KEY_LIVE_FAVORITES = "live_favorites_v1"
        private const val KEY_GITHUB_TOKEN = "github_release_token_v1"
        private const val MAX_HISTORY_ITEMS = 20

        /**
         * 公开开源社区持续维护的纯文本 M3U 直播源快捷选项，供用户在设置页或直播页按需一键选用。
         */
        val PUBLIC_LIVE_PRESETS: List<Pair<String, String>> = listOf(
            "vbskycn 央视卫视（IPv4/IPv6 双栈）" to "https://live.zbds.top/tv/iptv4.m3u",
            "vbskycn 纯 IPv6 高清源（需家庭宽带支持 IPv6）" to "https://live.zbds.top/tv/iptv6.m3u",
            "GitHub suxuang/myIPTV（经 gh-proxy 加速）" to "https://gh-proxy.org/https://raw.githubusercontent.com/suxuang/myIPTV/main/ipv4.m3u"
        )
    }

    /**
     * 读取用户是否启用深色夜间主题（默认清爽浅色日间模式）。
     *
     * @return true 表示深色夜间主题，false 表示清爽浅色主题
     */
    fun isDarkTheme(): Boolean = prefs.getBoolean(KEY_DARK_THEME, false)

    /**
     * 保存主题偏好设置。
     *
     * @param dark true 为深色夜间主题，false 为清爽浅色主题
     */
    fun setDarkTheme(dark: Boolean) {
        prefs.edit().putBoolean(KEY_DARK_THEME, dark).apply()
    }

    /**
     * 读取用户当前配置的电视直播 M3U / TXT 订阅地址。
     *
     * @return 直播源 URL，未配置时返回空字符串
     */
    fun getLiveUrl(): String = prefs.getString(KEY_LIVE_URL, "") ?: ""

    /**
     * 保存用户配置的电视直播 M3U / TXT 订阅地址。
     *
     * @param url 直播源 URL
     */
    fun setLiveUrl(url: String) {
        prefs.edit().putString(KEY_LIVE_URL, url.trim()).apply()
    }

    /**
     * 读取用户配置的外部 TVBox 影视订阅地址。
     *
     * @return 影视订阅 URL，未配置时返回空字符串
     */
    fun getVodSubUrl(): String = prefs.getString(KEY_VOD_SUB_URL, "") ?: ""

    /**
     * 保存用户配置的外部 TVBox 影视订阅地址。
     *
     * @param url 影视订阅 URL
     */
    fun setVodSubUrl(url: String) {
        prefs.edit().putString(KEY_VOD_SUB_URL, url.trim()).apply()
    }

    /**
     * 读取已收藏置顶的电视频道名集合。
     *
     * @return 收藏频道名集合
     */
    fun getLiveFavorites(): Set<String> =
        prefs.getStringSet(KEY_LIVE_FAVORITES, emptySet())?.toSet() ?: emptySet()

    /**
     * 切换某个电视频道的收藏状态并返回最新收藏集合。
     *
     * @param channelName 频道名称
     * @return 更新后的收藏频道集合
     */
    fun toggleLiveFavorite(channelName: String): Set<String> {
        val next = getLiveFavorites().toMutableSet()
        if (!next.add(channelName)) {
            next.remove(channelName)
        }
        prefs.edit().putStringSet(KEY_LIVE_FAVORITES, next).apply()
        return next
    }

    /**
     * 保存一条包含集数与秒级播放位置的剧集/影片续播记录，自动去重并最多保留最近 20 条。
     *
     * @param key 剧目唯一标识（如 hg:<id> 或 vod:<siteKey>:<id>）
     * @param title 剧目名称
     * @param episodeIndex 当前观看到的分集索引（从 0 开始）
     * @param episodeTitle 当前分集标题
     * @param positionMs 当前播放进度毫秒数
     * @param durationMs 当前集总时长毫秒数
     * @param coverUrl 可选封面图地址
     * @param type 剧目类型标识（"hg" 或 "vod"）
     * @param siteKey 影视站点 Key（仅 vod 需要）
     * @param vodId 影视影片 ID（仅 vod 需要）
     */
    fun saveWatchProgress(
        key: String,
        title: String,
        episodeIndex: Int,
        episodeTitle: String,
        positionMs: Long = 0L,
        durationMs: Long = 0L,
        coverUrl: String = "",
        type: String = if (key.startsWith("hg:")) "hg" else "vod",
        siteKey: String = "",
        vodId: String = ""
    ) {
        if (key.isBlank()) return
        val existing = getWatchProgress(key)
        val finalCover = coverUrl.ifEmpty { existing?.coverUrl.orEmpty() }
        val finalSiteKey = siteKey.ifEmpty { existing?.siteKey.orEmpty() }
        val finalVodId = vodId.ifEmpty { existing?.vodId.orEmpty() }

        val current = getRecentHistory().filterNot { it.key == key }.toMutableList()
        current.add(
            0,
            WatchRecord(
                key = key,
                type = type,
                siteKey = finalSiteKey,
                vodId = finalVodId,
                title = title,
                coverUrl = finalCover,
                episodeIndex = episodeIndex.coerceAtLeast(0),
                episodeTitle = episodeTitle,
                positionMs = positionMs.coerceAtLeast(0L),
                durationMs = durationMs.coerceAtLeast(0L),
                updatedAt = System.currentTimeMillis()
            )
        )
        val trimmed = current.take(MAX_HISTORY_ITEMS)
        val arr = JSONArray()
        trimmed.forEach { rec ->
            arr.put(
                JSONObject().apply {
                    put("key", rec.key)
                    put("type", rec.type)
                    put("siteKey", rec.siteKey)
                    put("vodId", rec.vodId)
                    put("title", rec.title)
                    put("coverUrl", rec.coverUrl)
                    put("episodeIndex", rec.episodeIndex)
                    put("episodeTitle", rec.episodeTitle)
                    put("positionMs", rec.positionMs)
                    put("durationMs", rec.durationMs)
                    put("updatedAt", rec.updatedAt)
                }
            )
        }
        prefs.edit().putString(KEY_WATCH_HISTORY, arr.toString()).apply()
    }

    /**
     * 查询某部剧集/影片的上次观看进度（含秒级位置）。
     *
     * @param key 剧目唯一标识
     * @return 匹配到的续播记录，未看过则返回 null
     */
    fun getWatchProgress(key: String): WatchRecord? {
        if (key.isBlank()) return null
        return getRecentHistory().firstOrNull { it.key == key }
    }

    /**
     * 读取本机最近保存的观看续播记录（支持按 "hg" / "vod" 过滤，按最近观看倒序）。
     *
     * @param typeFilter 可选类型过滤（"hg" 或 "vod"，null 表示全部）
     * @return 续播记录列表
     */
    fun getRecentHistory(typeFilter: String? = null): List<WatchRecord> {
        val raw = prefs.getString(KEY_WATCH_HISTORY, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<WatchRecord>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val key = obj.optString("key")
                val type = obj.optString("type", if (key.startsWith("hg:")) "hg" else "vod")
                if (key.isNotEmpty() && (typeFilter == null || type == typeFilter)) {
                    list.add(
                        WatchRecord(
                            key = key,
                            type = type,
                            siteKey = obj.optString("siteKey"),
                            vodId = obj.optString("vodId"),
                            title = obj.optString("title"),
                            coverUrl = obj.optString("coverUrl"),
                            episodeIndex = obj.optInt("episodeIndex", 0),
                            episodeTitle = obj.optString("episodeTitle"),
                            positionMs = obj.optLong("positionMs", 0L),
                            durationMs = obj.optLong("durationMs", 0L),
                            updatedAt = obj.optLong("updatedAt", 0L)
                        )
                    )
                }
            }
            list
        }.getOrDefault(emptyList())
    }

    /**
     * 清空本机全部观看续播记录。
     */
    fun clearHistory() {
        prefs.edit().remove(KEY_WATCH_HISTORY).apply()
    }

    /**
     * 读取本机保存的 GitHub 只读更新口令（仅私有仓库检查更新与下载 APK 时需要，绝不上传第三方）。
     *
     * @return 只读 Token，未配置时返回空字符串
     */
    fun getGitHubToken(): String = prefs.getString(KEY_GITHUB_TOKEN, "") ?: ""

    /**
     * 保存本机 GitHub 只读更新口令。
     *
     * @param token GitHub Personal Access Token（仅需 Contents: Read-only 权限）
     */
    fun setGitHubToken(token: String) {
        prefs.edit().putString(KEY_GITHUB_TOKEN, token.trim()).apply()
    }
}
