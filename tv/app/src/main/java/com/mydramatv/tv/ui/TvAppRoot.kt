package com.mydramatv.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mydramatv.tv.R
import com.mydramatv.tv.data.*
import com.mydramatv.tv.ui.components.tvFocusableAction
import com.mydramatv.tv.ui.drama.TvDramaScreen
import com.mydramatv.tv.ui.home.TvHomeScreen
import com.mydramatv.tv.ui.library.TvLibraryScreen
import com.mydramatv.tv.ui.live.TvLiveScreen
import com.mydramatv.tv.ui.mine.TvMineScreen
import com.mydramatv.tv.ui.player.TvLivePlayerScreen
import com.mydramatv.tv.ui.player.TvPlayerTarget
import com.mydramatv.tv.ui.player.TvVodPlayerScreen
import com.mydramatv.tv.ui.search.TvSearchScreen
import com.mydramatv.tv.ui.settings.TvSettingsScreen
import com.mydramatv.tv.ui.theme.MyDramaTvTheme
import com.mydramatv.tv.ui.theme.TvColors
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 拾光 TV 应用根容器：
 * - 复刻参考图左侧深色极简窄导航栏（品牌Logo、搜索、首页、直播、片库、短剧、我的、底部设置）+ 右侧沉浸主内容区；
 * - 集中缓存首页安全影视推荐、红果热门短剧与直播频道分组，切页零重复加载；
 * - 点击任意直播/影视/短剧无缝切入全屏遥控器播放器，退出后自动刷新续播历史。
 *
 * @param baseUrl 本地 Go 核心服务基础地址
 */
@Composable
fun TvAppRoot(baseUrl: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val apiClient = remember(baseUrl) { ApiClient(baseUrl) }
    val prefs = remember(context) { LocalPrefs(context) }

    var activeSection by remember { mutableStateOf(TvNavSection.HOME) }
    var libraryInitialCatId by remember { mutableStateOf<String?>(null) }

    // 全局共享数据状态
    var sites by remember { mutableStateOf<List<VodSite>>(emptyList()) }
    var activeSiteKey by remember { mutableStateOf("") }
    var homeVodCategories by remember { mutableStateOf<List<VodCategory>>(emptyList()) }
    var homeVodItems by remember { mutableStateOf<List<VodItem>>(emptyList()) }
    var homeDramaItems by remember { mutableStateOf<List<DramaSeries>>(emptyList()) }
    var homeLoading by remember { mutableStateOf(true) }
    var homeError by remember { mutableStateOf("") }

    var liveUrl by remember {
        mutableStateOf(
            prefs.getLiveUrl().ifEmpty { LocalPrefs.PUBLIC_LIVE_PRESETS.first().second }
        )
    }
    var vodSubUrl by remember { mutableStateOf(prefs.getVodSubUrl()) }
    var liveGroups by remember { mutableStateOf<List<LiveGroup>>(emptyList()) }
    var liveLoading by remember { mutableStateOf(false) }
    var liveError by remember { mutableStateOf("") }
    var liveFavorites by remember { mutableStateOf(prefs.getLiveFavorites()) }
    var watchHistory by remember { mutableStateOf(prefs.getRecentHistory()) }

    // 全屏播放器覆盖状态
    var activeLivePlay by remember { mutableStateOf<Pair<LiveChannel, List<LiveChannel>>?>(null) }
    var activeVodTarget by remember { mutableStateOf<TvPlayerTarget?>(null) }

    /**
     * 拉取并刷新电视直播频道列表（已双层过滤少儿不宜分组与频道，首源失败自动尝试备用公开源）。
     */
    fun refreshLiveChannels(url: String, force: Boolean = false) {
        if (url.isEmpty()) {
            liveGroups = emptyList()
            liveError = ""
            return
        }
        scope.launch {
            liveLoading = true
            liveError = ""
            val candidates = buildList {
                add(url)
                if (!force) {
                    LocalPrefs.PUBLIC_LIVE_PRESETS.forEach { (_, presetUrl) ->
                        if (presetUrl.isNotEmpty() && presetUrl != url) add(presetUrl)
                    }
                }
            }
            var loadedOk = false
            var lastErr = ""
            for (candidate in candidates) {
                runCatching { apiClient.tvLoadLive(candidate, force = force) }
                    .onSuccess { groups ->
                        if (groups.isNotEmpty()) {
                            liveGroups = groups
                            loadedOk = true
                        }
                    }
                    .onFailure { err ->
                        lastErr = err.message ?: "直播源加载失败"
                    }
                if (loadedOk) break
            }
            if (!loadedOk) {
                liveError = lastErr.ifEmpty { "直播源加载失败，请前往设置切换其他公开源" }
            }
            liveLoading = false
        }
    }

    /**
     * 三路并发解耦加载 TV 首页：前 3 个影视站点并发竞速（谁先返回立刻上屏），
     * 与红果热门短剧完全独立，绝不互相阻塞或卡死转圈。
     */
    fun loadHomeData() {
        homeLoading = homeVodItems.isEmpty() && homeDramaItems.isEmpty()
        homeError = ""

        val vodJob = scope.launch {
            runCatching {
                if (vodSubUrl.isNotEmpty()) {
                    withTimeoutOrNull(5000L) { runCatching { apiClient.tvLoadConfig(vodSubUrl) } }
                }
                val loadedSites = withTimeoutOrNull(5000L) { apiClient.tvSites() }.orEmpty()
                sites = loadedSites
                val orderedSites = buildList {
                    loadedSites.firstOrNull { it.key == activeSiteKey }?.let { add(it) }
                    loadedSites.forEach { if (it.key != activeSiteKey) add(it) }
                }

                var applied = false
                val raceJobs = orderedSites.take(3).map { site ->
                    launch {
                        val vodHome = withTimeoutOrNull(6500L) {
                            runCatching { apiClient.tvHome(site.key) }.getOrNull()
                        }
                        if (!applied && vodHome != null && vodHome.items.any { it.coverUrl.isNotEmpty() }) {
                            applied = true
                            activeSiteKey = site.key
                            homeVodCategories = vodHome.categories
                            homeVodItems = vodHome.items
                            homeLoading = false
                        }
                    }
                }
                raceJobs.forEach { it.join() }

                if (!applied) {
                    for (site in orderedSites.drop(3).take(2)) {
                        val vodHome = withTimeoutOrNull(6000L) {
                            runCatching { apiClient.tvHome(site.key) }.getOrNull()
                        }
                        if (vodHome != null && vodHome.items.any { it.coverUrl.isNotEmpty() }) {
                            activeSiteKey = site.key
                            homeVodCategories = vodHome.categories
                            homeVodItems = vodHome.items
                            homeLoading = false
                            break
                        }
                    }
                }
                if (activeSiteKey.isEmpty()) {
                    activeSiteKey = orderedSites.firstOrNull()?.key.orEmpty()
                }
            }.onFailure { err ->
                if (homeVodItems.isEmpty() && homeDramaItems.isEmpty()) {
                    homeError = err.message ?: "初始化数据失败"
                }
            }
        }

        val dramaJob = scope.launch {
            val dramaPage = withTimeoutOrNull(6500L) {
                runCatching { apiClient.hgDiscover() }.getOrNull()
            }
            if (dramaPage != null && dramaPage.items.isNotEmpty()) {
                homeDramaItems = dramaPage.items
                homeLoading = false
            }
        }

        scope.launch {
            withTimeoutOrNull(7500L) {
                vodJob.join()
                dramaJob.join()
            }
            homeLoading = false
        }
    }

    LaunchedEffect(baseUrl) {
        loadHomeData()
        if (liveUrl.isNotEmpty()) {
            refreshLiveChannels(liveUrl, force = false)
        }
    }

    MyDramaTvTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(TvColors.BgCanvas)
        ) {
            // 1. 主界面框架：左侧导航栏 + 右侧内容区
            Row(modifier = Modifier.fillMaxSize()) {
                TvNavigationRail(
                    activeSection = activeSection,
                    onSelectSection = { section ->
                        if (section != TvNavSection.LIBRARY) {
                            libraryInitialCatId = null
                        }
                        if (section == TvNavSection.MINE || section == TvNavSection.HOME) {
                            watchHistory = prefs.getRecentHistory()
                        }
                        activeSection = section
                    }
                )

                // 左侧栏与主内容区极细分割线
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(1.dp)
                        .background(TvColors.Divider)
                )

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (activeSection) {
                        TvNavSection.HOME -> TvHomeScreen(
                            vodCategories = homeVodCategories,
                            vodItems = homeVodItems,
                            dramaItems = homeDramaItems,
                            liveGroups = liveGroups,
                            liveFavorites = liveFavorites,
                            watchHistory = watchHistory,
                            isLoading = homeLoading,
                            errorMsg = homeError,
                            onOpenSearch = { activeSection = TvNavSection.SEARCH },
                            onOpenLive = { activeSection = TvNavSection.LIVE },
                            onOpenLibrary = { catId ->
                                libraryInitialCatId = catId
                                activeSection = TvNavSection.LIBRARY
                            },
                            onOpenDrama = { activeSection = TvNavSection.DRAMA },
                            onQuickApplyLivePreset = { presetUrl ->
                                liveUrl = presetUrl
                                prefs.setLiveUrl(presetUrl)
                                refreshLiveChannels(presetUrl, force = true)
                            },
                            onPlayLive = { ch, list -> activeLivePlay = ch to list },
                            onPlayVod = { vod -> activeVodTarget = TvPlayerTarget.Vod(vod) },
                            onPlayDrama = { drama -> activeVodTarget = TvPlayerTarget.Drama(drama) },
                            onRetry = { loadHomeData() }
                        )

                        TvNavSection.LIVE -> TvLiveScreen(
                            liveUrl = liveUrl,
                            liveGroups = liveGroups,
                            liveFavorites = liveFavorites,
                            isLoading = liveLoading,
                            errorMsg = liveError,
                            onRefresh = { refreshLiveChannels(liveUrl, force = true) },
                            onApplyPreset = { presetUrl ->
                                liveUrl = presetUrl
                                prefs.setLiveUrl(presetUrl)
                                refreshLiveChannels(presetUrl, force = true)
                            },
                            onOpenSettings = { activeSection = TvNavSection.SETTINGS },
                            onPlayLive = { ch, list -> activeLivePlay = ch to list }
                        )

                        TvNavSection.LIBRARY -> TvLibraryScreen(
                            apiClient = apiClient,
                            sites = sites,
                            activeSiteKey = activeSiteKey,
                            initialCategoryId = libraryInitialCatId,
                            onSelectSite = { newKey ->
                                activeSiteKey = newKey
                                libraryInitialCatId = null
                            },
                            onPlayVod = { vod -> activeVodTarget = TvPlayerTarget.Vod(vod) }
                        )

                        TvNavSection.DRAMA -> TvDramaScreen(
                            apiClient = apiClient,
                            onPlayDrama = { drama -> activeVodTarget = TvPlayerTarget.Drama(drama) }
                        )

                        TvNavSection.SEARCH -> TvSearchScreen(
                            apiClient = apiClient,
                            liveGroups = liveGroups,
                            liveFavorites = liveFavorites,
                            onPlayVod = { vod -> activeVodTarget = TvPlayerTarget.Vod(vod) },
                            onPlayDrama = { drama -> activeVodTarget = TvPlayerTarget.Drama(drama) },
                            onPlayLive = { ch, list -> activeLivePlay = ch to list }
                        )

                        TvNavSection.MINE -> TvMineScreen(
                            watchHistory = watchHistory,
                            liveGroups = liveGroups,
                            liveFavorites = liveFavorites,
                            onResumeHistory = { rec ->
                                if (rec.type == "hg") {
                                    activeVodTarget = TvPlayerTarget.Drama(
                                        DramaSeries(
                                            id = rec.vodId.ifEmpty { rec.key.removePrefix("hg:") },
                                            title = rec.title,
                                            coverUrl = rec.coverUrl
                                        )
                                    )
                                } else {
                                    activeVodTarget = TvPlayerTarget.Vod(
                                        VodItem(
                                            siteKey = rec.siteKey,
                                            id = rec.vodId,
                                            title = rec.title,
                                            coverUrl = rec.coverUrl
                                        )
                                    )
                                }
                            },
                            onPlayLive = { ch, list -> activeLivePlay = ch to list },
                            onClearHistory = {
                                prefs.clearHistory()
                                watchHistory = emptyList()
                            }
                        )

                        TvNavSection.SETTINGS -> TvSettingsScreen(
                            apiClient = apiClient,
                            prefs = prefs,
                            currentLiveUrl = liveUrl,
                            currentVodSubUrl = vodSubUrl,
                            onSaveLiveUrl = { newUrl ->
                                liveUrl = newUrl
                                prefs.setLiveUrl(newUrl)
                                refreshLiveChannels(newUrl, force = true)
                            },
                            onImportVodSub = { subUrl ->
                                vodSubUrl = subUrl
                                prefs.setVodSubUrl(subUrl)
                                scope.launch {
                                    runCatching { apiClient.tvLoadConfig(subUrl) }.onSuccess {
                                        loadHomeData()
                                    }
                                }
                            }
                        )
                    }
                }
            }

            // 2. 全屏电视直播播放器覆盖层
            activeLivePlay?.let { (channel, list) ->
                TvLivePlayerScreen(
                    apiClient = apiClient,
                    initialChannel = channel,
                    channels = list,
                    favorites = liveFavorites,
                    onToggleFavorite = { name ->
                        liveFavorites = prefs.toggleLiveFavorite(name)
                    },
                    onBack = { activeLivePlay = null }
                )
            }

            // 3. 全屏影视点播 / 红果短剧播放器覆盖层
            activeVodTarget?.let { target ->
                TvVodPlayerScreen(
                    apiClient = apiClient,
                    prefs = prefs,
                    target = target,
                    onBack = {
                        activeVodTarget = null
                        watchHistory = prefs.getRecentHistory()
                    }
                )
            }
        }
    }
}

/**
 * 左侧窄导航栏（严格复刻参考图左侧深色边栏视觉风格）：
 * 顶部品牌 Logo、中部核心导航项、底部系统设置入口。
 *
 * @param activeSection 当前激活模块
 * @param onSelectSection 切换模块回调
 */
@Composable
private fun TvNavigationRail(
    activeSection: TvNavSection,
    onSelectSection: (TvNavSection) -> Unit
) {
    val mainNavItems = remember {
        listOf(
            TvNavSection.SEARCH to Icons.Rounded.Search,
            TvNavSection.HOME to Icons.Rounded.Home,
            TvNavSection.LIVE to Icons.Rounded.LiveTv,
            TvNavSection.LIBRARY to Icons.Rounded.VideoLibrary,
            TvNavSection.DRAMA to Icons.Rounded.PlayCircle,
            TvNavSection.MINE to Icons.Rounded.Person
        )
    }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(84.dp)
            .background(TvColors.BgRail)
            .padding(vertical = 18.dp, horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 品牌 Logo 与名称
        Image(
            painter = painterResource(id = R.drawable.ic_brand_logo),
            contentDescription = "拾光 TV",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "拾光",
            color = TvColors.TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.height(22.dp))

        // 主导航项列表
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.weight(1f)
        ) {
            mainNavItems.forEach { (section, icon) ->
                TvRailItem(
                    label = section.label,
                    icon = icon,
                    selected = activeSection == section,
                    onClick = { onSelectSection(section) }
                )
            }
        }

        // 底部设置图标
        TvRailItem(
            label = TvNavSection.SETTINGS.label,
            icon = Icons.Rounded.Settings,
            selected = activeSection == TvNavSection.SETTINGS,
            onClick = { onSelectSection(TvNavSection.SETTINGS) }
        )
    }
}

/**
 * 左侧导航栏单个可聚焦菜单项。
 *
 * @param label 菜单名称
 * @param icon 菜单图标
 * @param selected 是否为当前选中项
 * @param onClick 点击或 OK 键切换回调
 */
@Composable
private fun TvRailItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.07f else 1f,
        label = "railScale"
    )
    val shape = RoundedCornerShape(14.dp)
    val bgColor = when {
        focused -> TvColors.AccentBlue.copy(alpha = 0.35f)
        selected -> TvColors.BgSurfaceElevated
        else -> Color.Transparent
    }
    val iconColor = when {
        focused -> Color.White
        selected -> TvColors.AccentBlueBright
        else -> TvColors.TextSecondary
    }
    val labelColor = when {
        focused || selected -> TvColors.TextPrimary
        else -> TvColors.TextMuted
    }

    Column(
        modifier = Modifier
            .scale(scale)
            .fillMaxWidth()
            .clip(shape)
            .background(bgColor)
            .border(
                width = if (focused) 2.dp else if (selected) 1.dp else 0.dp,
                color = when {
                    focused -> TvColors.BorderFocus
                    selected -> TvColors.AccentBlue.copy(alpha = 0.5f)
                    else -> Color.Transparent
                },
                shape = shape
            )
            .tvFocusableAction(onFocused = { focused = it }, onClick = onClick)
            .padding(vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = iconColor,
            modifier = Modifier.size(21.dp)
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            color = labelColor,
            fontSize = 11.sp,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}
