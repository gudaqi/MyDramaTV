package com.mydramatv.android.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.mydramatv.android.R
import com.mydramatv.android.data.*
import com.mydramatv.android.ui.HomeTabState
import com.mydramatv.android.ui.LiveTabState
import com.mydramatv.android.ui.components.formatDurationMs
import com.mydramatv.android.ui.theme.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 手机版全新「精选首页」：
 * 深度对齐参考图视觉布局与电光蓝质感，所有内容均来自真实安全过滤接口与本机记录：
 * 1. 顶部沉浸式深色 Hero 轮播头图（融合品牌顶栏、磨砂搜索栏、安全分类胶囊、滑动轮播与电光蓝主按钮）；
 * 2. 「继续观看」本机真实续播卡片（有记录才展示，支持展开全部观看记录）；
 * 3. 「正在直播」2 列频道卡片网格与真实分组筛选；
 * 4. 「热播影视精选」2 列竖版海报墙与「换一批」；
 * 5. 「红果热门短剧」宽幅沉浸精选卡与竖版短剧网格。
 *
 * @param api 本地 Go 核心服务 API 客户端
 * @param prefs 本地偏好与续播记录管理器
 * @param state 首页跨 Tab 复用状态容器
 * @param liveState 电视直播共享状态容器
 * @param liveUrl 当前电视直播源地址
 * @param darkTheme 是否处于深色模式
 * @param refreshVersion 从播放器或设置页返回时递增，用于刷新续播记录
 * @param onToggleTheme 切换日夜主题回调
 * @param onOpenSettings 打开设置页回调
 * @param onOpenSearch 点击顶部搜索栏回调
 * @param onOpenLiveTab 点击进入电视直播 Tab 回调
 * @param onOpenVodCategory 点击安全分类进入影视片库回调
 * @param onOpenDramaTab 点击进入红果短剧 Tab 回调
 * @param onSelectVod 点击影视作品进入播放页回调
 * @param onSelectDrama 点击红果短剧进入播放页回调
 * @param onResumeRecord 点击续播历史记录回调
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeDiscoverScreen(
    api: ApiClient,
    prefs: LocalPrefs,
    state: HomeTabState,
    liveState: LiveTabState,
    liveUrl: String,
    darkTheme: Boolean,
    refreshVersion: Int,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenLiveTab: () -> Unit,
    onOpenVodCategory: (String?) -> Unit,
    onOpenDramaTab: () -> Unit,
    onSelectVod: (VodItem, String) -> Unit,
    onSelectDrama: (DramaSeries) -> Unit,
    onResumeRecord: (WatchRecord) -> Unit,
    onLiveUrlResolved: (String) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val ext = LocalAppColors.current

    var loading by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var historyList by remember { mutableStateOf<List<WatchRecord>>(emptyList()) }
    var showAllHistorySheet by remember { mutableStateOf(false) }

    LaunchedEffect(refreshVersion) {
        historyList = prefs.getRecentHistory(null)
    }

    /**
     * 三路完全解耦并发加载首页（影视多站竞速 + 红果短剧 + 电视直播）：
     * - 任意一路率先返回即刻上屏结束全屏转圈，彻底杜绝某一路慢站或直播源拖死整个精选首页；
     * - 影视推荐同时并发请求前 3 个站点，谁最快返回带封面片单立即采用。
     */
    fun loadHomeData(isPull: Boolean) {
        if (isPull) refreshing = true else if (state.vodItems.isEmpty() && state.dramaItems.isEmpty()) loading = true
        errorMsg = ""

        // 1. 影视推荐：前 3 站并发竞速，单站 6 秒截断，最快返回带封面片单立即上屏
        val vodJob = scope.launch {
            val sites = withTimeoutOrNull(5000L) {
                runCatching { api.tvSites() }.getOrDefault(emptyList())
            }.orEmpty()
            val orderedSites = buildList {
                sites.firstOrNull { it.key == state.activeSiteKey }?.let { add(it) }
                sites.forEach { if (it.key != state.activeSiteKey) add(it) }
            }

            var applied = false
            // 并发竞速前 3 个健康站点，谁最先拿到带封面片单立刻渲染
            val topCandidates = orderedSites.take(3)
            val raceJobs = topCandidates.map { site ->
                launch {
                    val home = withTimeoutOrNull(6500L) {
                        runCatching { api.tvHome(site.key) }.getOrNull()
                    }
                    if (!applied && home != null && home.items.any { it.coverUrl.isNotEmpty() }) {
                        applied = true
                        state.activeSiteKey = site.key
                        state.vodCategories = home.categories
                        state.vodItems = home.items
                        state.loaded = true
                        loading = false
                    }
                }
            }
            raceJobs.forEach { it.join() }

            // 若前 3 站均临时不可达，再补试剩余站点中的前 2 个
            if (!applied) {
                for (site in orderedSites.drop(3).take(2)) {
                    val home = withTimeoutOrNull(6000L) {
                        runCatching { api.tvHome(site.key) }.getOrNull()
                    }
                    if (home != null && home.items.any { it.coverUrl.isNotEmpty() }) {
                        state.activeSiteKey = site.key
                        state.vodCategories = home.categories
                        state.vodItems = home.items
                        state.loaded = true
                        loading = false
                        break
                    }
                }
            }
        }

        // 2. 红果短剧：独立并发拉取，1 秒出数据即刻上屏，不被影视慢站阻塞
        val dramaJob = scope.launch {
            val page = withTimeoutOrNull(6500L) {
                runCatching { api.hgDiscover() }.getOrNull()
            }
            if (page != null && page.items.isNotEmpty()) {
                state.dramaItems = page.items
                state.loaded = true
                loading = false
            }
        }

        // 3. 电视直播：后台静默异步加载（不阻塞首屏转圈），加载好后平滑出现「正在直播」区
        scope.launch {
            if (isPull || liveState.loadedLiveUrl != liveUrl || liveState.groups.isEmpty()) {
                val candidates = buildList {
                    if (liveUrl.isNotEmpty()) add(liveUrl)
                    LocalPrefs.PUBLIC_LIVE_PRESETS.forEach { (_, u) ->
                        if (u.isNotEmpty() && u != liveUrl) add(u)
                    }
                }
                for (candidate in candidates) {
                    val res = withTimeoutOrNull(7000L) {
                        runCatching { api.tvLoadLive(candidate, force = isPull) }.getOrNull()
                    }
                    if (!res.isNullOrEmpty()) {
                        liveState.groups = res
                        liveState.loadedLiveUrl = candidate
                        if (candidate != liveUrl) {
                            onLiveUrlResolved(candidate)
                        }
                        break
                    }
                }
            }
        }

        // 收尾：只等待主内容（影视与短剧），最长不超过 7 秒必结束刷新动画
        scope.launch {
            withTimeoutOrNull(7500L) {
                vodJob.join()
                dramaJob.join()
            }
            if (state.vodItems.isEmpty() && state.dramaItems.isEmpty()) {
                errorMsg = "当前网络较慢，请下拉刷新重试"
            }
            state.loaded = true
            loading = false
            refreshing = false
        }
    }

    LaunchedEffect(api, liveUrl) {
        if (!state.loaded || (state.vodItems.isEmpty() && state.dramaItems.isEmpty())) {
            loadHomeData(isPull = false)
        } else if (liveUrl.isNotEmpty() && liveState.loadedLiveUrl != liveUrl) {
            runCatching { api.tvLoadLive(liveUrl, force = false) }.onSuccess { groups ->
                if (groups.isNotEmpty()) {
                    liveState.groups = groups
                    liveState.loadedLiveUrl = liveUrl
                }
            }
        }
    }

    // Hero 焦点轮播优先展示带封面的真实影视推荐；若影视暂空，自动用带封面的真实红果短剧顶上，绝不黑屏
    val heroVodItems = remember(state.vodItems) {
        state.vodItems.filter { it.coverUrl.isNotEmpty() }.take(5)
    }
    val heroFallbackDramas = remember(state.dramaItems, heroVodItems) {
        if (heroVodItems.isNotEmpty()) emptyList()
        else state.dramaItems.filter { it.coverUrl.isNotEmpty() }.take(5)
    }
    val allLiveChannels = remember(liveState.groups) {
        liveState.groups.flatMap { it.channels }
    }
    val displayLiveChannels = remember(liveState.groups, state.selectedLiveGroup) {
        if (state.selectedLiveGroup == "全部") {
            allLiveChannels.take(4)
        } else {
            liveState.groups.firstOrNull { it.name == state.selectedLiveGroup }?.channels?.take(4).orEmpty()
        }
    }

    // 热播影视精选（支持「换一批」轮换，每批 6 部）
    val featuredVodBatch = remember(state.vodItems, state.vodBatchOffset) {
        val list = state.vodItems
        if (list.isEmpty()) emptyList()
        else {
            val start = (state.vodBatchOffset * 6) % list.size
            val picked = ArrayList<VodItem>(6)
            for (i in 0 until minOf(6, list.size)) {
                picked.add(list[(start + i) % list.size])
            }
            picked
        }
    }

    val latestRecord = historyList.firstOrNull()
    val historyByKey = remember(historyList) { historyList.associateBy { it.key } }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { loadHomeData(isPull = true) },
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (loading && state.vodItems.isEmpty() && state.dramaItems.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = ext.accent, strokeWidth = 2.5.dp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "正在加载精选内容...",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            LazyColumn(
                state = state.listState,
                contentPadding = PaddingValues(bottom = bottomInset + 96.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                // 1. 顶部沉浸式深色 Hero 轮播头图区
                item(key = "home_hero") {
                    MobileHeroHeader(
                        heroItems = heroVodItems,
                        fallbackDramas = heroFallbackDramas,
                        categories = state.vodCategories.take(5),
                        historyByKey = historyByKey,
                        darkTheme = darkTheme,
                        onToggleTheme = onToggleTheme,
                        onOpenSettings = onOpenSettings,
                        onOpenSearch = onOpenSearch,
                        onOpenLive = onOpenLiveTab,
                        onOpenCategory = { cat -> onOpenVodCategory(cat.id) },
                        onOpenDrama = onOpenDramaTab,
                        onPlayVod = { vod -> onSelectVod(vod, vod.siteKey.ifEmpty { state.activeSiteKey }) },
                        onPlayDrama = onSelectDrama,
                        onOpenLibrary = { onOpenVodCategory(null) }
                    )
                }

                // 错误提示条（仅在失败且无数据时显示）
                if (errorMsg.isNotEmpty() && state.vodItems.isEmpty()) {
                    item(key = "home_error") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(text = errorMsg, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                                Spacer(Modifier.height(10.dp))
                                Button(
                                    onClick = { loadHomeData(isPull = false) },
                                    shape = RoundedCornerShape(20.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = ext.accent)
                                ) {
                                    Text("重新加载", color = Color.White)
                                }
                            }
                        }
                    }
                }

                // 2. 「继续观看」卡片（严格仅在存在真实本机记录时显示）
                if (latestRecord != null) {
                    item(key = "home_continue") {
                        ContinueWatchingSection(
                            record = latestRecord,
                            onResume = { onResumeRecord(latestRecord) },
                            onViewAll = { showAllHistorySheet = true }
                        )
                    }
                }

                // 3. 「正在直播」2 列频道卡片区
                if (allLiveChannels.isNotEmpty()) {
                    item(key = "home_live") {
                        MobileLiveSection(
                            groups = liveState.groups,
                            totalCount = allLiveChannels.size,
                            selectedGroup = state.selectedLiveGroup,
                            channels = displayLiveChannels,
                            onSelectGroup = { state.selectedLiveGroup = it },
                            onOpenAllLive = onOpenLiveTab,
                            onClickChannel = { ch ->
                                val grpIdx = liveState.groups.indexOfFirst { g ->
                                    g.channels.any { it.name == ch.name && it.group == ch.group }
                                }
                                if (grpIdx >= 0) {
                                    // LiveTvScreen 的 displayGroups 第 0 项为「★ 收藏」，真实分组需 +1 偏移
                                    liveState.selectedGroupIdx = grpIdx + 1
                                }
                                liveState.pendingChannel = ch
                                onOpenLiveTab()
                            }
                        )
                    }
                }

                // 4. 「热播影视精选」2 列竖版海报墙
                if (featuredVodBatch.isNotEmpty()) {
                    item(key = "home_vod_grid") {
                        MobileVodFeaturedSection(
                            items = featuredVodBatch,
                            onShuffle = { state.vodBatchOffset += 1 },
                            onSelectVod = { vod ->
                                onSelectVod(vod, vod.siteKey.ifEmpty { state.activeSiteKey })
                            }
                        )
                    }
                }

                // 5. 「红果热门短剧」宽幅精选卡 + 2 列短剧海报
                if (state.dramaItems.isNotEmpty()) {
                    item(key = "home_drama_section") {
                        MobileDramaFeaturedSection(
                            items = state.dramaItems.take(5),
                            onOpenAllDrama = onOpenDramaTab,
                            onSelectDrama = onSelectDrama
                        )
                    }
                }
            }
        }
    }

    // 全部观看记录底部弹窗
    if (showAllHistorySheet) {
        ModalBottomSheet(
            onDismissRequest = { showAllHistorySheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "全部观看记录 (${historyList.size})",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            prefs.clearHistory()
                            historyList = emptyList()
                            showAllHistorySheet = false
                        }
                    ) {
                        Text("清空", color = BrandCoralEnd, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.heightIn(max = 380.dp)
                ) {
                    itemsIndexed(items = historyList, key = { idx, rec -> "${rec.key}_$idx" }) { _, rec ->
                        ContinueWatchingCard(
                            record = rec,
                            onResume = {
                                showAllHistorySheet = false
                                onResumeRecord(rec)
                            }
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

/**
 * 顶部沉浸式深色 Hero 轮播头图区（对齐参考图上部视觉与信息层级）。
 */
@Composable
private fun MobileHeroHeader(
    heroItems: List<VodItem>,
    fallbackDramas: List<DramaSeries>,
    categories: List<VodCategory>,
    historyByKey: Map<String, WatchRecord>,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenLive: () -> Unit,
    onOpenCategory: (VodCategory) -> Unit,
    onOpenDrama: () -> Unit,
    onPlayVod: (VodItem) -> Unit,
    onPlayDrama: (DramaSeries) -> Unit,
    onOpenLibrary: () -> Unit
) {
    val totalSlides = if (heroItems.isNotEmpty()) heroItems.size else fallbackDramas.size
    val pagerState = rememberPagerState(pageCount = { totalSlides.coerceAtLeast(1) })
    val activeVod = heroItems.getOrNull(pagerState.currentPage)
    val activeDrama = if (activeVod == null) fallbackDramas.getOrNull(pagerState.currentPage) else null

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(430.dp)
            .background(
                Brush.verticalGradient(listOf(Color(0xFF132240), Color(0xFF0A0F1A)))
            )
    ) {
        // 1. 可左右滑动的巨幅背景海报轮播（限制最大解码尺寸以控制低配手机内存峰值）
        if (totalSlides > 0) {
            val context = LocalContext.current
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val imgUrl = heroItems.getOrNull(page)?.coverUrl
                    ?: fallbackDramas.getOrNull(page)?.coverUrl.orEmpty()
                val title = heroItems.getOrNull(page)?.title
                    ?: fallbackDramas.getOrNull(page)?.title.orEmpty()
                if (imgUrl.isNotEmpty()) {
                    val request = remember(imgUrl) {
                        ImageRequest.Builder(context)
                            .data(imgUrl)
                            .size(1080, 960)
                            .crossfade(true)
                            .build()
                    }
                    AsyncImage(
                        model = request,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        // 2. 通透的顶部与底部影院级渐暗遮罩（保留中间海报主体清晰鲜亮）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color(0x99070B13),
                        0.28f to Color(0x14070B13),
                        0.58f to Color(0x30070B13),
                        0.85f to Color(0xD8080D18),
                        1.0f to Color(0xF50A0F1A)
                    )
                )
        )

        // 3. 顶部品牌栏 + 磨砂搜索框 + 横向分类胶囊
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_brand_logo),
                    contentDescription = "拾光",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(7.dp))
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "拾光",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "纯净版",
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Spacer(Modifier.weight(1f))
                HeaderGlassIconButton(
                    icon = if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                    contentDescription = "切换日夜主题",
                    onClick = onToggleTheme
                )
                Spacer(Modifier.width(8.dp))
                HeaderGlassIconButton(
                    icon = Icons.Rounded.Settings,
                    contentDescription = "设置",
                    onClick = onOpenSettings
                )
            }

            Spacer(Modifier.height(10.dp))

            // 磨砂半透明搜索条
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.White.copy(alpha = 0.14f))
                    .border(0.8.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(20.dp))
                    .clickable(onClick = onOpenSearch)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "搜索",
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "搜片名、电视频道、红果短剧...",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(10.dp))

            // 横向分类胶囊条（精选白底高亮）
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item(key = "hero_cat_featured") {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .padding(horizontal = 14.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "精选",
                            color = Color(0xFF0F172A),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                item(key = "hero_cat_live") {
                    HeroCategoryTextChip(label = "电视直播", onClick = onOpenLive)
                }
                itemsIndexed(items = categories, key = { idx, cat -> "hc_${cat.id}_$idx" }) { _, cat ->
                    HeroCategoryTextChip(label = cat.name, onClick = { onOpenCategory(cat) })
                }
                item(key = "hero_cat_drama") {
                    HeroCategoryTextChip(label = "红果短剧", onClick = onOpenDrama)
                }
            }
        }

        // 4. 底部 Hero 影片/短剧信息 + 电光蓝全宽播放按钮 + 轮播指示器
        if (activeVod != null || activeDrama != null) {
            val heroTitle = activeVod?.title ?: activeDrama?.title.orEmpty()
            val heroTag1 = activeVod?.typeName?.ifEmpty { "" } ?: activeDrama?.category.orEmpty()
            val heroTag2 = activeVod?.remarks?.ifEmpty { "" }
                ?: activeDrama?.let { d ->
                    d.statusText.ifEmpty { if (d.episodeCount > 0) "全 ${d.episodeCount} 集" else "" }
                }.orEmpty()
            val heroScore = activeVod?.score ?: activeDrama?.score.orEmpty()
            val recordKey = if (activeVod != null) {
                "vod:${activeVod.siteKey}:${activeVod.id}"
            } else {
                "hg:${activeDrama?.id.orEmpty()}"
            }
            val vodRecord = historyByKey[recordKey]
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(
                                Brush.horizontalGradient(listOf(BrandCoralStart, BrandCoralEnd))
                            )
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "精选推荐 #${pagerState.currentPage + 1}",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (heroTag1.isNotEmpty()) {
                        HeroMetaTag(heroTag1)
                    }
                    if (heroTag2.isNotEmpty()) {
                        HeroMetaTag(heroTag2)
                    }
                    if (heroScore.isNotEmpty() && heroScore != "0" && heroScore != "0.0") {
                        HeroMetaTag("评分 $heroScore")
                    }
                }

                Spacer(Modifier.height(8.dp))

                Text(
                    text = heroTitle,
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                val desc = remember(activeVod, activeDrama) {
                    if (activeVod != null) {
                        activeVod.content.replace(Regex("<[^>]+>"), "").trim().ifEmpty {
                            listOfNotNull(
                                activeVod.year.takeIf { it.isNotEmpty() },
                                activeVod.area.takeIf { it.isNotEmpty() },
                                activeVod.actor.takeIf { it.isNotEmpty() }?.let { "主演：$it" },
                                activeVod.siteName.takeIf { it.isNotEmpty() }
                            ).joinToString(" · ")
                        }
                    } else {
                        activeDrama?.abstractText?.trim().orEmpty()
                    }
                }
                if (desc.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = desc,
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val btnLabel = if (vodRecord != null && vodRecord.episodeTitle.isNotEmpty()) {
                        "继续观看 · ${vodRecord.episodeTitle}"
                    } else {
                        "立即播放"
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(21.dp))
                            .background(
                                Brush.horizontalGradient(listOf(BrandBlueDark, BrandBlueLight))
                            )
                            .clickable {
                                if (activeVod != null) onPlayVod(activeVod)
                                else if (activeDrama != null) onPlayDrama(activeDrama)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = btnLabel,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.16f))
                            .border(0.8.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                            .clickable(onClick = onOpenLibrary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VideoLibrary,
                            contentDescription = "进入片库",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // 底部灵动轮播指示点
                if (totalSlides > 1) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        for (idx in 0 until totalSlides) {
                            val selected = idx == pagerState.currentPage
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 3.dp)
                                    .width(if (selected) 16.dp else 5.dp)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(
                                        if (selected) Color.White else Color.White.copy(alpha = 0.35f)
                                    )
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 头图右上角半透明玻璃态图标按钮。
 */
@Composable
private fun HeaderGlassIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.16f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(17.dp)
        )
    }
}

/**
 * 头图顶部分类文字胶囊。
 */
@Composable
private fun HeroCategoryTextChip(
    label: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.88f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

/**
 * Hero 区小型半透明元数据标签。
 */
@Composable
private fun HeroMetaTag(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(Color.White.copy(alpha = 0.18f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

/**
 * 「继续观看」分区（参考图第二块卡片样式）。
 */
@Composable
private fun ContinueWatchingSection(
    record: WatchRecord,
    onResume: () -> Unit,
    onViewAll: () -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        HomeSectionHeader(
            title = "继续观看",
            actionLabel = "全部记录",
            onActionClick = onViewAll
        )
        Spacer(Modifier.height(10.dp))
        ContinueWatchingCard(record = record, onResume = onResume)
    }
}

/**
 * 单条「继续观看」精致圆角白卡。
 */
@Composable
private fun ContinueWatchingCard(
    record: WatchRecord,
    onResume: () -> Unit
) {
    val ext = LocalAppColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.6.dp, ext.divider),
        shadowElevation = if (ext.isDark) 0.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onResume)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(92.dp)
                    .height(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ext.inputBg),
                contentAlignment = Alignment.Center
            ) {
                if (record.coverUrl.isNotEmpty()) {
                    AsyncImage(
                        model = record.coverUrl,
                        contentDescription = record.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (record.episodeTitle.isNotEmpty()) {
                        "${record.title} · ${record.episodeTitle}"
                    } else record.title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                val progressDesc = buildString {
                    if (record.durationMs > 0L && record.positionMs > 0L) {
                        val pct = ((record.positionMs * 100L) / record.durationMs).coerceIn(1L, 99L)
                        append("已看 $pct% · ")
                    }
                    if (record.positionMs > 0L) {
                        append(formatDurationMs(record.positionMs))
                    } else {
                        append(if (record.type == "hg") "红果短剧" else "影视点播")
                    }
                }
                Text(
                    text = progressDesc,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }

            Spacer(Modifier.width(10.dp))

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(ext.softAccentBg)
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(
                    text = "续播",
                    color = ext.accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/**
 * 「正在直播」2 列频道卡片区（参考图第三块布局）。
 */
@Composable
private fun MobileLiveSection(
    groups: List<LiveGroup>,
    totalCount: Int,
    selectedGroup: String,
    channels: List<LiveChannel>,
    onSelectGroup: (String) -> Unit,
    onOpenAllLive: () -> Unit,
    onClickChannel: (LiveChannel) -> Unit
) {
    val ext = LocalAppColors.current
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "正在直播",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(BrandCoralEnd.copy(alpha = 0.12f))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "● $totalCount 台在线",
                    color = BrandCoralEnd,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onOpenAllLive)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "全部频道",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.5.sp
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // 分组快捷胶囊
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "live_f_all") {
                MobileFilterChip(
                    label = "全部",
                    selected = selectedGroup == "全部",
                    onClick = { onSelectGroup("全部") }
                )
            }
            itemsIndexed(items = groups.take(4), key = { idx, grp -> "live_f_${grp.name}_$idx" }) { _, grp ->
                MobileFilterChip(
                    label = grp.name,
                    selected = selectedGroup == grp.name,
                    onClick = { onSelectGroup(grp.name) }
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // 2 列直播频道卡片网格
        val rows = channels.chunked(2)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            rows.forEachIndexed { rIdx, pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    pair.forEachIndexed { cIdx, ch ->
                        val isHotAccent = (rIdx == 0)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(0.6.dp, ext.divider),
                            shadowElevation = if (ext.isDark) 0.dp else 1.dp,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onClickChannel(ch) }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(ext.softAccentBg),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (ch.logo.isNotEmpty()) {
                                            AsyncImage(
                                                model = ch.logo,
                                                contentDescription = ch.name,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.size(18.dp).clip(CircleShape)
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.LiveTv,
                                                contentDescription = null,
                                                tint = ext.accent,
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = ch.name,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(
                                                if (isHotAccent) BrandCoralEnd.copy(alpha = 0.14f)
                                                else ext.inputBg
                                            )
                                            .padding(horizontal = 5.dp, vertical = 1.5.dp)
                                    ) {
                                        Text(
                                            text = if (isHotAccent) "直播" else "高清",
                                            color = if (isHotAccent) BrandCoralEnd else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                val subMeta = buildList {
                                    if (ch.group.isNotEmpty()) add(ch.group)
                                    if (ch.urls.size > 1) add("${ch.urls.size} 条线路")
                                }.joinToString(" · ")
                                Text(
                                    text = subMeta.ifEmpty { "电视直播" },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(10.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(ext.inputBg)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(if ((rIdx + cIdx) % 2 == 0) 0.62f else 0.42f)
                                            .fillMaxHeight()
                                            .background(if (isHotAccent) BrandCoralEnd else ext.accent)
                                    )
                                }
                            }
                        }
                    }
                    if (pair.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/**
 * 「热播影视精选」2 列竖版高清海报墙（参考图第四块布局）。
 */
@Composable
private fun MobileVodFeaturedSection(
    items: List<VodItem>,
    onShuffle: () -> Unit,
    onSelectVod: (VodItem) -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "热播影视精选",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onShuffle)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "换一批",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    text = "换一批",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.5.sp
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        val rows = items.chunked(2)
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            rows.forEachIndexed { rIdx, pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    pair.forEachIndexed { cIdx, vod ->
                        val badgeColor = when ((rIdx * 2 + cIdx) % 3) {
                            0 -> BrandBlue
                            1 -> Color(0xCC0F172A)
                            else -> BrandCoralEnd
                        }
                        val sub = listOfNotNull(
                            vod.remarks.takeIf { it.isNotEmpty() },
                            vod.typeName.takeIf { it.isNotEmpty() },
                            vod.year.takeIf { it.isNotEmpty() },
                            vod.area.takeIf { it.isNotEmpty() }
                        ).take(2).joinToString(" · ")
                        MobilePosterCard(
                            title = vod.title,
                            coverUrl = vod.coverUrl,
                            badgeText = vod.remarks.ifEmpty { vod.typeName },
                            scoreText = vod.score,
                            subtitleText = sub,
                            badgeColor = badgeColor,
                            onClick = { onSelectVod(vod) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/**
 * 「红果热门短剧」宽幅沉浸精选卡 + 2 列短剧海报（参考图底部宽幅精选卡片风格）。
 */
@Composable
private fun MobileDramaFeaturedSection(
    items: List<DramaSeries>,
    onOpenAllDrama: () -> Unit,
    onSelectDrama: (DramaSeries) -> Unit
) {
    val spotlight = items.firstOrNull()
    val gridItems = items.drop(1)

    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        HomeSectionHeader(
            title = "红果热门短剧",
            actionLabel = "全部短剧",
            onActionClick = onOpenAllDrama
        )
        Spacer(Modifier.height(12.dp))

        // 首部宽幅沉浸大卡
        if (spotlight != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF0F172A))
                    .clickable { onSelectDrama(spotlight) }
            ) {
                if (spotlight.coverUrl.isNotEmpty()) {
                    AsyncImage(
                        model = spotlight.coverUrl,
                        contentDescription = spotlight.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0x33080C14), Color(0xCC080C14))
                            )
                        )
                )
                if (spotlight.category.isNotEmpty() || spotlight.statusText.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(BrandBlue.copy(alpha = 0.92f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = spotlight.statusText.ifEmpty { spotlight.category },
                            color = Color.White,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = spotlight.title,
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val info = listOfNotNull(
                            spotlight.category.takeIf { it.isNotEmpty() },
                            if (spotlight.episodeCount > 0) "全 ${spotlight.episodeCount} 集" else null,
                            spotlight.abstractText.takeIf { it.isNotEmpty() }
                        ).joinToString(" · ")
                        if (info.isNotEmpty()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = info,
                                color = Color.White.copy(alpha = 0.8f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.White),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "播放",
                            tint = BrandBlue,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }

        if (gridItems.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            val rows = gridItems.chunked(2)
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                rows.forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        pair.forEach { drama ->
                            val sub = listOfNotNull(
                                drama.category.takeIf { it.isNotEmpty() },
                                if (drama.episodeCount > 0) "全 ${drama.episodeCount} 集" else null
                            ).joinToString(" · ")
                            MobilePosterCard(
                                title = drama.title,
                                coverUrl = drama.coverUrl,
                                badgeText = drama.statusText.ifEmpty {
                                    if (drama.episodeCount > 0) "${drama.episodeCount}集" else ""
                                },
                                scoreText = drama.score,
                                subtitleText = sub,
                                badgeColor = BrandBlue,
                                onClick = { onSelectDrama(drama) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/**
 * 手机端 2 列竖版高清海报卡片（对齐参考图海报比例与角标规范）。
 */
@Composable
private fun MobilePosterCard(
    title: String,
    coverUrl: String,
    badgeText: String,
    scoreText: String,
    subtitleText: String,
    badgeColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalAppColors.current
    Column(
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(14.dp))
                .background(ext.inputBg)
        ) {
            if (coverUrl.isNotEmpty()) {
                val context = LocalContext.current
                val request = remember(coverUrl) {
                    ImageRequest.Builder(context)
                        .data(coverUrl)
                        .size(420, 580)
                        .crossfade(true)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color(0xBB080C14)))
                    )
            )
            if (badgeText.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(badgeColor.copy(alpha = 0.92f))
                        .padding(horizontal = 7.dp, vertical = 2.5.dp)
                ) {
                    Text(
                        text = badgeText,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (scoreText.isNotEmpty() && scoreText != "0" && scoreText != "0.0") {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xAA080C14))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = scoreText,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (subtitleText.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitleText,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 手机端通用分区标题栏。
 */
@Composable
private fun HomeSectionHeader(
    title: String,
    actionLabel: String = "",
    onActionClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Spacer(Modifier.weight(1f))
        if (actionLabel.isNotEmpty() && onActionClick != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onActionClick)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = actionLabel,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.5.sp
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/**
 * 手机端轻量筛选胶囊。
 */
@Composable
private fun MobileFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val ext = LocalAppColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) ext.softAccentBg else ext.inputBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            color = if (selected) ext.accent else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}
