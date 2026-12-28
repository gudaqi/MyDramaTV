package com.mydramatv.android.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed as rowItemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mydramatv.android.data.ApiClient
import com.mydramatv.android.data.LocalPrefs
import com.mydramatv.android.data.VodItem
import com.mydramatv.android.data.WatchRecord
import com.mydramatv.android.ui.VodTabState
import com.mydramatv.android.ui.components.ElegantPillChip
import com.mydramatv.android.ui.components.HomeSearchTopBar
import com.mydramatv.android.ui.components.PosterGridSkeleton
import com.mydramatv.android.ui.components.ResumeHistoryStrip
import com.mydramatv.android.ui.components.UnderlineTabItem
import com.mydramatv.android.ui.theme.LocalAppColors
import kotlinx.coroutines.launch

/**
 * 影视点播聚合主界面：
 * - 单行融合搜索顶栏（跨站全网聚搜）
 * - 站点下划线分页 + 分类药丸筛选条
 * - 影视最近观看进度横条 + 3 列圆角海报流
 * - 支持下拉刷新（PullToRefreshBox）、呼吸骨架屏加载与分类触底无限翻页
 *
 * @param api Go 内核 HTTP API 客户端
 * @param prefs 本地观看记录与偏好存储
 * @param state 跨 Tab 复用的影视页状态容器
 * @param darkTheme 当前是否处于深色模式
 * @param refreshVersion 从播放器返回时递增，用于刷新最近观看条
 * @param onToggleTheme 切换日夜主题回调
 * @param onOpenSettings 打开设置页回调
 * @param onSelectVod 点击海报卡片进入详情播放页（携带影片条目与当前站点 key）
 * @param onResumeVod 点击最近观看条目续播
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VodScreen(
    api: ApiClient,
    prefs: LocalPrefs,
    state: VodTabState,
    darkTheme: Boolean,
    refreshVersion: Int = 0,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectVod: (VodItem, String) -> Unit,
    onResumeVod: (WatchRecord) -> Unit
) {
    val scope = rememberCoroutineScope()
    val ext = LocalAppColors.current

    var loading by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var resumeList by remember { mutableStateOf<List<WatchRecord>>(emptyList()) }

    LaunchedEffect(refreshVersion) {
        resumeList = prefs.getRecentHistory("vod")
    }

    val loadHome: suspend (String, Boolean) -> Unit = { siteKey, isPull ->
        if (isPull) refreshing = true else loading = true
        errorMsg = ""
        try {
            val res = api.tvHome(siteKey)
            state.categories = res.categories
            state.items = res.items
            state.activeCatId = ""
            state.activeArea = ""
            state.catPage = 1
            state.catHasMore = false
            state.loadedHomeKey = siteKey
            if (!isPull) {
                runCatching { state.catRowState.scrollToItem(0) }
                runCatching { state.gridState.scrollToItem(0) }
            }
            if (state.items.isEmpty()) errorMsg = "该站点暂无推荐影片，可切换其他站点或搜索"
        } catch (e: Exception) {
            errorMsg = e.message ?: "站点连接超时，请切换上方其他站点"
        } finally {
            loading = false
            refreshing = false
        }
    }

    val loadCategoryPage: suspend (String, String, Boolean, Boolean) -> Unit = { siteKey, tid, reset, isPull ->
        if (reset) {
            if (isPull) {
                refreshing = true
            } else {
                loading = true
                state.items = emptyList()
                state.activeArea = ""
            }
            errorMsg = ""
        } else {
            if (loadingMore || !state.catHasMore) {
                // 无更多数据直接跳过
            } else {
                loadingMore = true
            }
        }
        if (reset || loadingMore) {
            try {
                val targetPage = if (reset) 1 else state.catPage + 1
                val res = api.tvCategory(siteKey, tid, targetPage)
                if (reset) {
                    state.items = res.items
                } else {
                    val existing = state.items.map { "${it.siteKey}:${it.id}" }.toSet()
                    state.items = state.items + res.items.filter { "${it.siteKey}:${it.id}" !in existing }
                }
                state.catPage = res.page
                state.catHasMore = res.hasMore
                if (state.items.isEmpty()) errorMsg = "当前分类暂无影片"
            } catch (e: Exception) {
                errorMsg = e.message ?: "分类数据加载失败"
            } finally {
                loading = false
                refreshing = false
                loadingMore = false
            }
        }
    }

    val runSearch: suspend (String, Boolean) -> Unit = { q, isPull ->
        val query = q.trim()
        if (query.isNotEmpty()) {
            state.isSearching = true
            if (isPull) refreshing = true else loading = true
            errorMsg = ""
            try {
                state.items = api.tvSearch(query)
                state.catHasMore = false
                if (state.items.isEmpty()) errorMsg = "未搜索到“$query”相关影视资源"
            } catch (e: Exception) {
                errorMsg = e.message ?: "聚合搜索失败，请重试"
            } finally {
                loading = false
                refreshing = false
            }
        }
    }

    // 初始化站点列表、默认站点首页以及从首页带入的目标分类直达
    LaunchedEffect(state.pendingCatId) {
        if (state.sites.isEmpty()) {
            loading = true
            try {
                val sites = api.tvSites()
                state.sites = sites
                if (sites.isNotEmpty() && state.activeSiteKey.isEmpty()) {
                    state.activeSiteKey = sites.first().key
                }
            } catch (e: Exception) {
                errorMsg = e.message ?: "无法加载影视站点列表"
            } finally {
                loading = false
            }
        }
        if (state.activeSiteKey.isEmpty()) return@LaunchedEffect

        val targetPendingCat = state.pendingCatId
        if (targetPendingCat.isNotEmpty()) {
            state.pendingCatId = ""
            state.isSearching = false
            if (state.loadedHomeKey != state.activeSiteKey || state.categories.isEmpty()) {
                loadHome(state.activeSiteKey, false)
            }
            if (state.categories.any { it.id == targetPendingCat }) {
                state.activeCatId = targetPendingCat
                loadCategoryPage(state.activeSiteKey, targetPendingCat, true, false)
            }
        } else if (!state.isSearching && state.loadedHomeKey != state.activeSiteKey) {
            // 首屏加载自动容错：若当前首选站点连接失败或无数据，自动顺延切至下一个健康站点
            val candidates = buildList {
                state.sites.firstOrNull { it.key == state.activeSiteKey }?.let { add(it.key) }
                state.sites.forEach { if (it.key != state.activeSiteKey) add(it.key) }
            }.take(4)
            for (siteKey in candidates) {
                state.activeSiteKey = siteKey
                loadHome(siteKey, false)
                if (state.items.isNotEmpty()) break
            }
        }
    }

    // 分类触底自动分页
    LaunchedEffect(
        state.gridState,
        state.items.size,
        state.activeCatId,
        state.catHasMore,
        state.isSearching
    ) {
        if (state.activeCatId.isEmpty() || state.isSearching) return@LaunchedEffect
        snapshotFlow {
            val layout = state.gridState.layoutInfo
            val total = layout.totalItemsCount
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible to total
        }.collect { (lastVisible, total) ->
            if (total > 0 && lastVisible >= total - 4 && state.catHasMore && !loading && !loadingMore) {
                loadCategoryPage(state.activeSiteKey, state.activeCatId, false, false)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        HomeSearchTopBar(
            searchValue = state.searchQuery,
            onSearchValueChange = { state.searchQuery = it },
            placeholder = "全网聚搜电影、剧集、动漫、综艺...",
            onSearch = {
                scope.launch { runSearch(state.searchQuery, false) }
            },
            onClear = {
                state.searchQuery = ""
                if (state.isSearching) {
                    state.isSearching = false
                    if (state.activeSiteKey.isNotEmpty()) {
                        scope.launch {
                            if (state.activeCatId.isEmpty()) {
                                loadHome(state.activeSiteKey, false)
                            } else {
                                loadCategoryPage(state.activeSiteKey, state.activeCatId, true, false)
                            }
                        }
                    }
                }
            },
            darkTheme = darkTheme,
            onToggleTheme = onToggleTheme,
            onOpenSettings = onOpenSettings
        )

        // 站点切换下划线标签条
        if (state.sites.isNotEmpty()) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ext.barBg)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                rowItemsIndexed(state.sites, key = { idx, s -> "${s.key}_$idx" }) { _, site ->
                    UnderlineTabItem(
                        text = site.name,
                        selected = !state.isSearching && state.activeSiteKey == site.key,
                        onClick = {
                            state.isSearching = false
                            state.activeSiteKey = site.key
                            state.activeCatId = ""
                            state.activeArea = ""
                            scope.launch {
                                runCatching { state.catRowState.scrollToItem(0) }
                                runCatching { state.gridState.scrollToItem(0) }
                                loadHome(site.key, false)
                            }
                        }
                    )
                }
            }
            HorizontalDivider(color = ext.divider, thickness = 0.5.dp)
        }

        // 分类筛选药丸条（绑定 catRowState，切渠道时自动复位回最左侧）
        if (!state.isSearching && state.categories.isNotEmpty()) {
            LazyRow(
                state = state.catRowState,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item(key = "cat_all") {
                    ElegantPillChip(
                        text = "精选推荐",
                        selected = state.activeCatId.isEmpty(),
                        onClick = {
                            if (state.activeCatId.isNotEmpty()) {
                                scope.launch { loadHome(state.activeSiteKey, false) }
                            }
                        }
                    )
                }
                rowItemsIndexed(state.categories, key = { idx, c -> "${c.id}_$idx" }) { _, cat ->
                    ElegantPillChip(
                        text = cat.name,
                        selected = state.activeCatId == cat.id,
                        onClick = {
                            state.activeCatId = cat.id
                            scope.launch {
                                loadCategoryPage(state.activeSiteKey, cat.id, true, false)
                            }
                        }
                    )
                }
            }
        } else if (state.isSearching) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "“${state.searchQuery.trim()}” 跨站搜索结果（${state.items.size}）",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = ext.softAccentBg,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            state.searchQuery = ""
                            state.isSearching = false
                            if (state.activeSiteKey.isNotEmpty()) {
                                scope.launch { loadHome(state.activeSiteKey, false) }
                            }
                        }
                ) {
                    Text(
                        text = "返回片库",
                        fontSize = 11.sp,
                        color = ext.accent,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }
        }

        // 从当前片单真实 area 字段动态提取国家/地区筛选条（绝不捏造空地区）
        val availableAreas = remember(state.items) {
            extractVodAreas(state.items)
        }
        val filteredItems = remember(state.items, state.activeArea) {
            if (state.activeArea.isEmpty()) state.items
            else state.items.filter { normalizeVodArea(it.area) == state.activeArea }
        }
        if (availableAreas.size >= 2) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(start = 10.dp, end = 10.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item(key = "area_all") {
                    ElegantPillChip(
                        text = "全部地区",
                        selected = state.activeArea.isEmpty(),
                        onClick = { state.activeArea = "" }
                    )
                }
                rowItemsIndexed(availableAreas, key = { idx, a -> "area_${a}_$idx" }) { _, area ->
                    ElegantPillChip(
                        text = area,
                        selected = state.activeArea == area,
                        onClick = { state.activeArea = area }
                    )
                }
            }
        }

        // 海报矩阵 + 下拉刷新
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    resumeList = prefs.getRecentHistory("vod")
                    when {
                        state.isSearching -> runSearch(state.searchQuery, true)
                        state.activeCatId.isNotEmpty() -> {
                            loadCategoryPage(state.activeSiteKey, state.activeCatId, true, true)
                        }
                        state.activeSiteKey.isNotEmpty() -> loadHome(state.activeSiteKey, true)
                    }
                }
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                loading && state.items.isEmpty() -> {
                    PosterGridSkeleton(showBanner = false)
                }
                errorMsg.isNotEmpty() && state.items.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = errorMsg,
                                color = ext.textMuted,
                                fontSize = 13.sp
                            )
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        when {
                                            state.isSearching -> runSearch(state.searchQuery, false)
                                            state.activeCatId.isNotEmpty() -> {
                                                loadCategoryPage(state.activeSiteKey, state.activeCatId, true, false)
                                            }
                                            state.activeSiteKey.isNotEmpty() -> loadHome(state.activeSiteKey, false)
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(50)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("重新加载", fontSize = 13.sp)
                            }
                        }
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        state = state.gridState,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (!state.isSearching && resumeList.isNotEmpty()) {
                            item(key = "vod_resume", span = { GridItemSpan(3) }) {
                                ResumeHistoryStrip(
                                    records = resumeList,
                                    onResume = onResumeVod
                                )
                            }
                        }

                        gridItemsIndexed(
                            items = filteredItems,
                            key = { idx, it -> "${it.siteKey}:${it.id}:$idx" }
                        ) { _, vod ->
                            VodPosterCard(
                                item = vod,
                                showSiteBadge = state.isSearching,
                                onClick = { onSelectVod(vod, vod.siteKey.ifEmpty { state.activeSiteKey }) }
                            )
                        }

                        if (loadingMore) {
                            item(key = "vod_loading_more", span = { GridItemSpan(3) }) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = ext.accent
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 极简 3 列影视点播海报卡片，突出海报圆角画幅、更新进度角标与跨站来源标签。
 *
 * @param item 影视条目数据模型
 * @param showSiteBadge 是否在右上角展示站点来源标签（聚搜模式启用）
 * @param onClick 点击卡片进入播放详情页回调
 */
@Composable
private fun VodPosterCard(
    item: VodItem,
    showSiteBadge: Boolean,
    onClick: () -> Unit
) {
    val ext = LocalAppColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(10.dp))
                .background(ext.inputBg)
        ) {
            AsyncImage(
                model = item.coverUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                        )
                    )
            )
            if (showSiteBadge && item.siteName.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(5.dp),
                    color = ext.accent,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp)
                ) {
                    Text(
                        text = item.siteName,
                        color = Color.White,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }
            if (item.remarks.isNotEmpty()) {
                Text(
                    text = item.remarks,
                    color = Color.White,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = item.title,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            lineHeight = 16.sp,
            overflow = TextOverflow.Ellipsis
        )
        val sub = listOfNotNull(
            item.year.takeIf { it.isNotEmpty() },
            item.area.takeIf { it.isNotEmpty() }
        ).joinToString(" · ")
        if (sub.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = sub,
                fontSize = 10.5.sp,
                color = ext.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 将影视站点返回的原始地区/国家文本规范化（如「中国大陆 / 内地」统一归为「大陆」）。
 *
 * @param raw 原始 area 字段
 * @return 规范化后的单个国家/地区短名，空或无意义返回空字符串
 */
private fun normalizeVodArea(raw: String): String {
    val first = raw.split(",", "，", "/", " ", "　").firstOrNull()?.trim().orEmpty()
    if (first.isEmpty() || first == "未知" || first == "其他" || first == "其它") return ""
    return when {
        first.contains("大陆") || first == "内地" || first == "中国" || first == "国产" -> "大陆"
        first.contains("香港") || first == "港台" -> "香港"
        first.contains("台湾") -> "台湾"
        first.contains("美国") || first == "欧美" -> "美国"
        first.contains("韩国") -> "韩国"
        first.contains("日本") -> "日本"
        first.contains("英国") -> "英国"
        first.contains("泰国") -> "泰国"
        first.contains("法国") -> "法国"
        first.contains("印度") -> "印度"
        else -> first
    }
}

/**
 * 从当前已加载的真实影片列表中按出现频次提取去重后的国家/地区选项列表。
 *
 * @param items 当前片单列表
 * @return 按影片数量降序排列的地区名称列表
 */
private fun extractVodAreas(items: List<VodItem>): List<String> {
    val counts = linkedMapOf<String, Int>()
    items.forEach { item ->
        val area = normalizeVodArea(item.area)
        if (area.isNotEmpty()) {
            counts[area] = (counts[area] ?: 0) + 1
        }
    }
    return counts.entries
        .sortedByDescending { it.value }
        .map { it.key }
        .take(12)
}
