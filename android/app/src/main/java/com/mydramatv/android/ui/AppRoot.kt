package com.mydramatv.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mydramatv.android.data.ApiClient
import com.mydramatv.android.data.AppMode
import com.mydramatv.android.data.DramaSeries
import com.mydramatv.android.data.LocalPrefs
import com.mydramatv.android.data.VodItem
import com.mydramatv.android.data.WatchRecord
import com.mydramatv.android.ui.drama.DramaScreen
import com.mydramatv.android.ui.drama.ShortDramaPlayerScreen
import com.mydramatv.android.ui.home.HomeDiscoverScreen
import com.mydramatv.android.ui.settings.SettingsScreen
import com.mydramatv.android.ui.theme.LocalAppColors
import com.mydramatv.android.ui.theme.MyDramaTVTheme
import com.mydramatv.android.ui.tv.LiveTvScreen
import com.mydramatv.android.ui.tv.VodPlayerScreen
import com.mydramatv.android.ui.tv.VodScreen

/**
 * 手机版应用根视图控制器：
 * - 默认进入全新参考图风格「精选」首页，底部采用悬浮圆角毛玻璃胶囊导航栏（精选 / 直播 / 片库 / 短剧）；
 * - 统一管理四大 Tab 的轻量状态容器，切 Tab 秒切零重刷、切离直播页立即停播断流；
 * - 协调全屏沉浸短剧播放页、影视点播播放页与设置页路由及续播历史实时刷新。
 *
 * @param baseUrl 本地 Go 媒体核心监听地址（如 http://127.0.0.1:xxxx）
 */
@Composable
fun AppRoot(baseUrl: String) {
    val context = LocalContext.current
    val prefs = remember(context) { LocalPrefs(context) }
    val api = remember(baseUrl) { ApiClient(baseUrl) }

    var darkTheme by remember { mutableStateOf(prefs.isDarkTheme()) }
    var currentMode by remember { mutableStateOf(AppMode.HOME) }
    var liveUrl by remember {
        mutableStateOf(
            prefs.getLiveUrl().ifEmpty { LocalPrefs.PUBLIC_LIVE_PRESETS.first().second }
        )
    }
    var vodSubUrl by remember { mutableStateOf(prefs.getVodSubUrl()) }
    var liveFullscreen by remember { mutableStateOf(false) }

    var activeDrama by remember { mutableStateOf<DramaSeries?>(null) }
    var activeVod by remember { mutableStateOf<Pair<VodItem, String>?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var historyRefreshTick by remember { mutableIntStateOf(0) }

    val homeState = remember { HomeTabState() }
    val dramaState = remember { DramaTabState() }
    val liveState = remember { LiveTabState() }
    val vodState = remember { VodTabState() }

    val onToggleTheme: () -> Unit = {
        val next = !darkTheme
        darkTheme = next
        prefs.setDarkTheme(next)
    }

    /**
     * 根据本机续播记录路由至对应短剧或影视播放器。
     */
    val onResumeWatchRecord: (WatchRecord) -> Unit = { rec ->
        if (rec.type == "hg") {
            val seriesId = rec.vodId.ifEmpty { rec.key.removePrefix("hg:") }
            if (seriesId.isNotEmpty()) {
                activeDrama = DramaSeries(
                    id = seriesId,
                    title = rec.title,
                    coverUrl = rec.coverUrl
                )
            }
        } else {
            val parts = rec.key.removePrefix("vod:").split(":", limit = 2)
            val siteKey = rec.siteKey.ifEmpty { parts.getOrNull(0).orEmpty() }
            val vodId = rec.vodId.ifEmpty { parts.getOrNull(1).orEmpty() }
            if (vodId.isNotEmpty()) {
                activeVod = VodItem(
                    siteKey = siteKey,
                    id = vodId,
                    title = rec.title,
                    coverUrl = rec.coverUrl
                ) to siteKey
            }
        }
    }

    // 首次进入若存在自定义 TVBox 订阅，则异步通知 Go 核心加载
    LaunchedEffect(api, vodSubUrl) {
        if (vodSubUrl.isNotEmpty()) {
            runCatching { api.tvLoadConfig(vodSubUrl) }
        }
    }

    // 系统返回键分层接管
    BackHandler(enabled = showSettings || activeDrama != null || activeVod != null || currentMode != AppMode.HOME) {
        when {
            showSettings -> {
                showSettings = false
                historyRefreshTick++
            }
            activeDrama != null -> {
                activeDrama = null
                historyRefreshTick++
            }
            activeVod != null -> {
                activeVod = null
                historyRefreshTick++
            }
            currentMode != AppMode.HOME -> {
                currentMode = AppMode.HOME
            }
        }
    }

    val darkSystemBars = darkTheme || activeDrama != null || liveFullscreen ||
        (currentMode == AppMode.HOME && !showSettings && activeVod == null)

    MyDramaTVTheme(
        darkTheme = darkTheme,
        mode = currentMode,
        darkSystemBars = darkSystemBars
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            when {
                activeDrama != null -> {
                    ShortDramaPlayerScreen(
                        api = api,
                        prefs = prefs,
                        initialSeries = activeDrama!!,
                        onBack = {
                            activeDrama = null
                            historyRefreshTick++
                        }
                    )
                }

                activeVod != null -> {
                    val (vodItem, fallbackSite) = activeVod!!
                    VodPlayerScreen(
                        api = api,
                        prefs = prefs,
                        initialVod = vodItem,
                        fallbackSiteKey = fallbackSite,
                        onBack = {
                            activeVod = null
                            historyRefreshTick++
                        }
                    )
                }

                showSettings -> {
                    SettingsScreen(
                        api = api,
                        prefs = prefs,
                        darkTheme = darkTheme,
                        liveUrl = liveUrl,
                        vodSubUrl = vodSubUrl,
                        onToggleTheme = onToggleTheme,
                        onSaveLiveUrl = { newUrl ->
                            liveUrl = newUrl
                            prefs.setLiveUrl(newUrl)
                            liveState.loadedLiveUrl = ""
                            homeState.loaded = false
                        },
                        onSaveVodSubUrl = { newUrl ->
                            vodSubUrl = newUrl
                            prefs.setVodSubUrl(newUrl)
                        },
                        onVodConfigReloaded = {
                            vodState.sites = emptyList()
                            vodState.activeSiteKey = ""
                            vodState.loadedHomeKey = ""
                            vodState.items = emptyList()
                            homeState.loaded = false
                        },
                        onBack = {
                            showSettings = false
                            historyRefreshTick++
                        }
                    )
                }

                else -> {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Crossfade(
                            targetState = currentMode,
                            label = "mode_switch",
                            modifier = if (currentMode == AppMode.HOME || liveFullscreen) {
                                Modifier.fillMaxSize()
                            } else {
                                Modifier
                                    .fillMaxSize()
                                    .navigationBarsPadding()
                                    .padding(bottom = 76.dp)
                            }
                        ) { mode ->
                            when (mode) {
                                AppMode.HOME -> {
                                    HomeDiscoverScreen(
                                        api = api,
                                        prefs = prefs,
                                        state = homeState,
                                        liveState = liveState,
                                        liveUrl = liveUrl,
                                        darkTheme = darkTheme,
                                        refreshVersion = historyRefreshTick,
                                        onToggleTheme = onToggleTheme,
                                        onOpenSettings = { showSettings = true },
                                        onOpenSearch = { currentMode = AppMode.VOD },
                                        onOpenLiveTab = { currentMode = AppMode.LIVE_TV },
                                        onOpenVodCategory = { catId ->
                                            if (homeState.activeSiteKey.isNotEmpty() && vodState.activeSiteKey.isEmpty()) {
                                                vodState.activeSiteKey = homeState.activeSiteKey
                                            }
                                            if (!catId.isNullOrEmpty()) {
                                                vodState.pendingCatId = catId
                                            }
                                            currentMode = AppMode.VOD
                                        },
                                        onOpenDramaTab = { currentMode = AppMode.DRAMA },
                                        onSelectVod = { vod, siteKey -> activeVod = vod to siteKey },
                                        onSelectDrama = { activeDrama = it },
                                        onResumeRecord = onResumeWatchRecord,
                                        onLiveUrlResolved = { resolvedUrl ->
                                            liveUrl = resolvedUrl
                                            prefs.setLiveUrl(resolvedUrl)
                                        }
                                    )
                                }

                                AppMode.LIVE_TV -> {
                                    LiveTvScreen(
                                        api = api,
                                        prefs = prefs,
                                        state = liveState,
                                        liveUrl = liveUrl,
                                        darkTheme = darkTheme,
                                        onToggleTheme = onToggleTheme,
                                        onOpenSettings = { showSettings = true },
                                        onSaveLiveUrl = { newUrl ->
                                            liveUrl = newUrl
                                            prefs.setLiveUrl(newUrl)
                                            if (liveState.loadedLiveUrl != newUrl) {
                                                liveState.loadedLiveUrl = ""
                                            }
                                        },
                                        onFullscreenChange = { liveFullscreen = it }
                                    )
                                }

                                AppMode.VOD -> {
                                    VodScreen(
                                        api = api,
                                        prefs = prefs,
                                        state = vodState,
                                        darkTheme = darkTheme,
                                        refreshVersion = historyRefreshTick,
                                        onToggleTheme = onToggleTheme,
                                        onOpenSettings = { showSettings = true },
                                        onSelectVod = { vod, siteKey -> activeVod = vod to siteKey },
                                        onResumeVod = onResumeWatchRecord
                                    )
                                }

                                AppMode.DRAMA -> {
                                    DramaScreen(
                                        api = api,
                                        prefs = prefs,
                                        state = dramaState,
                                        darkTheme = darkTheme,
                                        refreshVersion = historyRefreshTick,
                                        onToggleTheme = onToggleTheme,
                                        onOpenSettings = { showSettings = true },
                                        onSelectSeries = { activeDrama = it }
                                    )
                                }
                            }
                        }

                        if (!liveFullscreen) {
                            FloatingPillBottomNavBar(
                                currentMode = currentMode,
                                onSelectMode = { currentMode = it },
                                modifier = Modifier.align(Alignment.BottomCenter)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 参考图同款底部悬浮毛玻璃胶囊导航栏（精选 / 直播 / 片库 / 短剧），
 * 兼具轻盈悬浮阴影、微透边框与电光蓝选中胶囊反馈。
 *
 * @param currentMode 当前选中的业务模式
 * @param onSelectMode 切换业务模式回调
 * @param modifier 外部对齐修饰符
 */
@Composable
private fun FloatingPillBottomNavBar(
    currentMode: AppMode,
    onSelectMode: (AppMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalAppColors.current
    val pillBg = if (ext.isDark) Color(0xEB131B2B) else Color(0xF5FFFFFF)
    val pillBorder = if (ext.isDark) Color(0x24FFFFFF) else Color(0x160F172A)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = pillBg,
            border = BorderStroke(0.8.dp, pillBorder),
            shadowElevation = if (ext.isDark) 10.dp else 8.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppMode.entries.forEach { mode ->
                    val selected = currentMode == mode
                    val icon = when (mode) {
                        AppMode.HOME -> Icons.Rounded.AutoAwesome
                        AppMode.LIVE_TV -> Icons.Rounded.LiveTv
                        AppMode.VOD -> Icons.Rounded.VideoLibrary
                        AppMode.DRAMA -> Icons.Rounded.PlayCircle
                    }
                    val tint = if (selected) ext.accent else MaterialTheme.colorScheme.onSurfaceVariant

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onSelectMode(mode) }
                            ),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = if (selected) ext.softAccentBg else Color.Transparent
                        ) {
                            Row(
                                modifier = Modifier.padding(
                                    horizontal = if (selected) 14.dp else 10.dp,
                                    vertical = 7.dp
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = mode.label,
                                    tint = tint,
                                    modifier = Modifier.size(19.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = mode.label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = tint,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
