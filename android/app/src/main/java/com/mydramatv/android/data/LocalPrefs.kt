package com.mydramatv.android.data

import android.content.Context
import android.content.SharedPreferences

/**
 * 本地偏好设置管理器，仅在本机 SharedPreferences 保存用户的主题、直播源与影视订阅地址。
 *
 * @param context Android 应用上下文
 */
class LocalPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("mydramatv_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_LIVE_URL = "live_m3u_url"
        private const val KEY_VOD_SUB_URL = "vod_sub_url"

        /**
         * 公开开源社区持续维护的纯文本 M3U 直播源快捷选项，供用户在设置页按需一键选用。
         */
        val PUBLIC_LIVE_PRESETS: List<Pair<String, String>> = listOf(
            "vbskycn 央视卫视（IPv4/IPv6 双栈）" to "https://live.zbds.top/tv/iptv4.m3u",
            "vbskycn 纯 IPv6 高清源（需家庭宽带支持 IPv6）" to "https://live.zbds.top/tv/iptv6.m3u",
            "GitHub suxuang/myIPTV（经 gh-proxy 加速）" to "https://gh-proxy.org/https://raw.githubusercontent.com/suxuang/myIPTV/main/ipv4.m3u"
        )
    }

    /**
     * 读取用户是否启用“纯黑黑洞”深色主题（默认开启浅色“极净瓷白”或随用户上次选择）。
     *
     * @return true 表示纯黑深色主题，false 表示极净瓷白浅色主题
     */
    fun isDarkTheme(): Boolean = prefs.getBoolean(KEY_DARK_THEME, true)

    /**
     * 保存主题偏好设置。
     *
     * @param dark true 为深色主题，false 为浅色主题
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
}
