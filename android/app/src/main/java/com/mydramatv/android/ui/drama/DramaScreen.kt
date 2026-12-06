package com.mydramatv.android.ui.drama

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.lazy.itemsIndexed as listItemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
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
import com.mydramatv.android.data.DramaSeries
import com.mydramatv.android.data.LocalPrefs
import com.mydramatv.android.data.WatchRecord
import com.mydramatv.android.ui.DramaTabState
import com.mydramatv.android.ui.components.ElegantPillChip
import com.mydramatv.android.ui.components.HomeSearchTopBar
import com.mydramatv.android.ui.components.PosterGridSkeleton
import com.mydramatv.android.ui.components.ResumeHistoryStrip
import com.mydramatv.android.ui.components.UnderlineTabItem
import com.mydramatv.android.ui.theme.LocalAppColors
import kotlinx.coroutines.launch

/**
 * 红果短剧主界面，复刻主流国产视频 App 的视觉质感与交互体验：
 * - 顶部单行融合栏（品牌徽标 + 搜剧框 + 日夜模式 + 设置）
 * - 三枚极简下划线分页（推荐发现 / 热播榜单 / 实时热搜词）
 * - 继续观看横滑进度条 + 首屏焦点轮播横幅 + 3 列圆角海报矩阵
 * - 支持下拉刷新（PullToRefreshBox）、呼吸骨架屏加载与触底自动翻页
 *
 * @param api Go 内核 HTTP API 客户端
 * @param prefs 本地观看记录与偏好存储
 * @param state 跨 Tab 复用的短剧页状态容器
 * @param darkTheme 当前是否处于柔炭深色模式
 * @param refreshVersion 外部播放器返回时递增，用于刷新最近观看条
 * @param onToggleTheme 切换日夜主题回调
 * @param onOpenSettings 打开设置页回调
 * @param onSelectSeries 点击剧集卡片或焦点横幅后进入沉浸刷剧播放器
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DramaScreen(
    api: ApiClient,
    prefs: LocalPrefs,
    state: DramaTabState,
    darkTheme: Boolean,
    refreshVersion: Int = 0,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectSeries: (DramaSeries) -> Unit
) {
    val scope = rememberCoroutineScope()
    val ext = LocalAppColors.current

    var loading by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var resumeList by remember { mutableStateOf<List<WatchRecord>>(emptyList()) }

    LaunchedEffect(refreshVersion) {
        resumeList = prefs.getRecentHistory("hg")
    }

    /**
     * 拉取短剧列表或热搜榜单数据；支持首页重置与触底增量翻页。
     *
     * @param reset true 表示从首页/新词重新拉取，false 表示加载下一页
     * @param isPull true 表示用户手动下拉刷新触发
     */
    val executeLoad: suspend (Boolean, Boolean) -> Unit = { reset, isPull ->
        val targetKey = when {
            state.submittedQuery.isNotEmpty() -> "search:${state.submittedQuery}"
            state.activeTab == 1 -> "rank:${state.rankContentId}:${state.rankBoardId}"
            state.activeTab == 2 -> "hot"
            else -> "discover"
        }

        if (targetKey == "hot") {
            if (isPull) refreshing = true else loading = true
            errorMsg = ""
            try {
                state.hotWords = api.hgHotSearch()
                state.loadedKey = targetKey
            } catch (e: Exception) {
                errorMsg = e.message ?: "热搜加载失败"
            } finally {
                loading = false
                refreshing = false
            }
        } else if (reset || (!loadingMore && state.hasMore)) {
            if (reset) {
                // 切换分页时立即清空旧分页数据，展示骨架屏且防止报错后误留上一页内容
                if (!isPull && state.loadedKey != targetKey) {
                    state.items = emptyList()
                    state.cursor = ""
                    state.hasMore = false
                }
                if (isPull) refreshing = true else loading = true
                errorMsg = ""
            } else {
                loadingMore = true
            }
            try {
                val reqCursor = if (reset) "" else state.cursor
                val page = when {
                    state.submittedQuery.isNotEmpty() -> api.hgSearch(state.submittedQuery, reqCursor)
                    state.activeTab == 1 -> api.hgRank(reqCursor, state.rankContentId, state.rankBoardId)
                    else -> api.hgDiscover(cursor = reqCursor)
                }
                if (reset) {
                    state.items = page.items
                    if (state.submittedQuery.isEmpty() && state.activeTab == 1) {
                        if (page.boards.isNotEmpty()) {
                            state.rankBoards = page.boards
                        }
                        if (state.rankContentId.isEmpty() && page.contentId.isNotEmpty()) {
                            state.rankContentId = page.contentId
                            state.rankBoardId = page.boardId
                        }
                        state.loadedKey = "rank:${state.rankContentId}:${state.rankBoardId}"
                    } else {
                        state.loadedKey = targetKey
                    }
                } else {
                    val existing = state.items.map { it.id }.toSet()
                    state.items = state.items + page.items.filter { it.id !in existing }
                }
                state.cursor = page.cursor
                state.hasMore = page.hasMore
                if (state.items.isEmpty()) {
                    errorMsg = if (state.submittedQuery.isNotEmpty()) {
                        "未找到相关短剧，请尝试更换关键词"
                    } else {
                        "暂无数据，请下拉刷新重试"
                    }
                }
            } catch (e: Exception) {
                errorMsg = e.message ?: "网络请求异常，请检查连接"
            } finally {
                loading = false
                refreshing = false
                loadingMore = false
            }
        }
    }

    LaunchedEffect(state.activeTab, state.submittedQuery, state.rankContentId, state.rankBoardId) {
        val targetKey = when {
            state.submittedQuery.isNotEmpty() -> "search:${state.submittedQuery}"
            state.activeTab == 1 -> "rank:${state.rankContentId}:${state.rankBoardId}"
            state.activeTab == 2 -> "hot"
            else -> "discover"
        }
        if (targetKey == "hot") {
            if (state.hotWords.isEmpty()) {
                executeLoad(true, false)
            }
        } else if (state.loadedKey != targetKey || state.items.isEmpty()) {
            executeLoad(true, false)
        }
    }

    val isSearching = state.submittedQuery.isNotEmpty()
    val isRankTab = !isSearching && state.activeTab == 1
    val showBanner = !isSearching && state.activeTab == 0 && state.items.size >= 6
    val bannerItems = remember(showBanner, state.items) {
        if (showBanner) state.items.take(3) else emptyList()
    }
    val gridItems = remember(showBanner, state.items) {
        if (showBanner) state.items.drop(3) else state.items
    }

    // 推荐发现 / 搜索结果 3 列网格触底预加载下一页
    LaunchedEffect(state.gridState, gridItems.size, state.hasMore, isSearching, state.activeTab) {
        if (!isSearching && state.activeTab != 0) return@LaunchedEffect
        snapshotFlow {
            val layout = state.gridState.layoutInfo
            val total = layout.totalItemsCount
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible to total
        }.collect { (lastVisible, total) ->
            if (total > 0 && lastVisible >= total - 4 && state.hasMore && !loading && !loadingMore) {
                executeLoad(false, false)
            }
        }
    }

    // 热播榜单列表触底预加载下一页
    LaunchedEffect(state.rankListState, state.items.size, state.hasMore, isRankTab) {
        if (!isRankTab) return@LaunchedEffect
        snapshotFlow {
            val layout = state.rankListState.layoutInfo
            val total = layout.totalItemsCount
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible to total
        }.collect { (lastVisible, total) ->
            if (total > 0 && lastVisible >= total - 3 && state.hasMore && !loading && !loadingMore) {
                executeLoad(false, false)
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
            placeholder = "搜短剧、霸总、古装、逆袭...",
            onSearch = {
                val q = state.searchQuery.trim()
                if (q != state.submittedQuery) {
                    state.submittedQuery = q
                } else if (q.isNotEmpty()) {
                    scope.launch { executeLoad(true, false) }
                }
            },
            onClear = {
                state.searchQuery = ""
                if (state.submittedQuery.isNotEmpty()) {
                    state.submittedQuery = ""
                }
            },
            darkTheme = darkTheme,
            onToggleTheme = onToggleTheme,
            onOpenSettings = onOpenSettings
        )

        // 极简底线子标签行
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ext.barBg)
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            UnderlineTabItem(
                text = "推荐发现",
                selected = !isSearching && state.activeTab == 0,
                onClick = {
                    state.submittedQuery = ""
                    state.activeTab = 0
                }
            )
            UnderlineTabItem(
                text = "热播榜单",
                selected = !isSearching && state.activeTab == 1,
                onClick = {
                    state.submittedQuery = ""
                    state.activeTab = 1
                }
            )
            UnderlineTabItem(
                text = "热搜词",
                selected = !isSearching && state.activeTab == 2,
                onClick = {
                    state.submittedQuery = ""
                    state.activeTab = 2
                }
            )
            Spacer(Modifier.weight(1f))
            if (isSearching) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = ext.softAccentBg,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            state.searchQuery = ""
                            state.submittedQuery = ""
                        }
                ) {
                    Text(
                        text = "搜索中 · 清除",
                        fontSize = 11.sp,
                        color = ext.accent,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }
        HorizontalDivider(color = ext.divider, thickness = 0.5.dp)

        // 主体内容区域（支持下拉刷新）
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    resumeList = prefs.getRecentHistory("hg")
                    executeLoad(true, true)
                }
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                // 1. 热搜词标签页（非搜索结果态）
                !isSearching && state.activeTab == 2 -> {
                    when {
                        loading && state.hotWords.isEmpty() -> PosterGridSkeleton(showBanner = false)
                        state.hotWords.isEmpty() -> {
                            EmptyErrorState(
                                message = errorMsg.ifEmpty { "暂无实时热搜词" },
                                onRetry = { scope.launch { executeLoad(true, false) } }
                            )
                        }
                        else -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.LocalFireDepartment,
                                        contentDescription = null,
                                        tint = ext.accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "实时短剧热搜榜 · 点击即搜",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                                Spacer(Modifier.height(12.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    state.hotWords.forEachIndexed { idx, word ->
                                        val isTop = idx < 3
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (isTop) ext.softAccentBg else MaterialTheme.colorScheme.surface,
                                            modifier = Modifier
                                                .border(
                                                    width = 0.5.dp,
                                                    color = if (isTop) ext.accent.copy(alpha = 0.35f) else ext.divider,
                                                    shape = RoundedCornerShape(10.dp)
                                                )
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable {
                                                    state.searchQuery = word
                                                    state.submittedQuery = word
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "${idx + 1}",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = if (isTop) ext.accent else ext.textMuted
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = word,
                                                    fontSize = 13.sp,
                                                    fontWeight = if (isTop) FontWeight.SemiBold else FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. 首屏或切换加载骨架屏
                loading && state.items.isEmpty() -> {
                    PosterGridSkeleton(showBanner = !isSearching && state.activeTab == 0)
                }

                // 3. 错误或空状态
                errorMsg.isNotEmpty() && state.items.isEmpty() -> {
                    EmptyErrorState(
                        message = errorMsg,
                        onRetry = { scope.launch { executeLoad(true, false) } }
                    )
                }

                // 4. 热播榜单专属 TOP 排行视图（带真实子榜筛选 + 金银铜名次徽章）
                isRankTab -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (state.rankBoards.isNotEmpty()) {
                            LazyRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(ext.barBg)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listItems(
                                    items = state.rankBoards,
                                    key = { "${it.contentId}:${it.boardId}:${it.name}" }
                                ) { board ->
                                    val isSelected = if (state.rankBoardId.isNotEmpty()) {
                                        board.contentId == state.rankContentId && board.boardId == state.rankBoardId
                                    } else {
                                        board.selected
                                    }
                                    ElegantPillChip(
                                        text = board.name,
                                        selected = isSelected,
                                        onClick = {
                                            if (board.contentId != state.rankContentId || board.boardId != state.rankBoardId) {
                                                state.rankContentId = board.contentId
                                                state.rankBoardId = board.boardId
                                            }
                                        }
                                    )
                                }
                            }
                            HorizontalDivider(color = ext.divider, thickness = 0.5.dp)
                        }
                        LazyColumn(
                            state = state.rankListState,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            listItemsIndexed(
                                items = state.items,
                                key = { idx, item -> "rank_${item.id}_$idx" }
                            ) { idx, item ->
                                val rankNo = if (item.rankPosition > 0) item.rankPosition else idx + 1
                                DramaRankCard(
                                    rank = rankNo,
                                    item = item,
                                    onClick = { onSelectSeries(item) }
                                )
                            }
                            if (loadingMore) {
                                item(key = "rank_loading_more") {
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

                // 5. 推荐发现 / 搜索结果 3 列海报流
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        state = state.gridState,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        // 最近观看进度条
                        if (!isSearching && resumeList.isNotEmpty()) {
                            item(key = "drama_resume", span = { GridItemSpan(3) }) {
                                ResumeHistoryStrip(
                                    records = resumeList,
                                    onResume = { rec ->
                                        val realId = rec.vodId.ifEmpty { rec.key.removePrefix("hg:") }
                                        onSelectSeries(
                                            DramaSeries(
                                                id = realId,
                                                title = rec.title,
                                                coverUrl = rec.coverUrl
                                            )
                                        )
                                    }
                                )
                            }
                        }

                        // 首屏焦点轮播横幅（严禁写死假数据，完全来自 state.items.take(3)）
                        if (bannerItems.isNotEmpty()) {
                            item(key = "drama_spotlight", span = { GridItemSpan(3) }) {
                                DramaSpotlightBanner(
                                    items = bannerItems,
                                    onSelect = onSelectSeries
                                )
                            }
                        }

                        // 3 列海报卡片
                        itemsIndexed(gridItems, key = { idx, item -> "${item.id}_$idx" }) { _, item ->
                            DramaPosterCard(item = item, onClick = { onSelectSeries(item) })
                        }

                        if (loadingMore) {
                            item(key = "drama_loading_more", span = { GridItemSpan(3) }) {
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
 * 首屏焦点短剧轮播横幅：基于真实接口前 3 条热门短剧构建大图视觉重心与一键直达刷剧入口。
 *
 * @param items 用于横幅展示的真实短剧条目列表
 * @param onSelect 点击横幅或播放按钮进入对应短剧
 */
@Composable
private fun DramaSpotlightBanner(
    items: List<DramaSeries>,
    onSelect: (DramaSeries) -> Unit
) {
    val ext = LocalAppColors.current
    val pagerState = rememberPagerState(pageCount = { items.size })

    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(0.dp),
            pageSpacing = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
        ) { pageIdx ->
            val series = items[pageIdx]
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF1A1B1E))
                    .clickable { onSelect(series) }
            ) {
                AsyncImage(
                    model = series.coverUrl,
                    contentDescription = series.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                // 左暗右渐透遮罩，突出标题与剧集简介
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.86f),
                                    Color.Black.copy(alpha = 0.45f),
                                    Color.Black.copy(alpha = 0.12f)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (series.score.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = ext.accent
                            ) {
                                Text(
                                    text = "★ ${series.score}",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        val statusTag = when {
                            series.statusText.isNotEmpty() -> series.statusText
                            series.episodeCount > 0 -> "${series.episodeCount}集"
                            series.category.isNotEmpty() -> series.category
                            else -> ""
                        }
                        if (statusTag.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color.White.copy(alpha = 0.18f)
                            ) {
                                Text(
                                    text = statusTag,
                                    fontSize = 10.sp,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    Column(modifier = Modifier.fillMaxWidth(0.76f)) {
                        Text(
                            text = series.title,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (series.abstractText.isNotEmpty()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = series.abstractText,
                                fontSize = 11.5.sp,
                                color = Color.White.copy(alpha = 0.8f),
                                maxLines = 2,
                                lineHeight = 15.sp,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = ext.accent
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = "立即刷剧",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }

                        if (items.size > 1) {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                repeat(items.size) { dotIdx ->
                                    val selected = pagerState.currentPage == dotIdx
                                    Box(
                                        modifier = Modifier
                                            .height(5.dp)
                                            .width(if (selected) 14.dp else 5.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (selected) ext.accent else Color.White.copy(alpha = 0.55f)
                                            )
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
 * 极简 3 列短剧海报卡片：无沉重白盒边框，10dp 大圆角海报 + 底部渐隐角标与两行剧名。
 *
 * @param item 短剧条目数据模型
 * @param onClick 点击卡片回调
 */
@Composable
private fun DramaPosterCard(
    item: DramaSeries,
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
                    .height(42.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                        )
                    )
            )
            if (item.score.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp)
                        .background(Color.Black.copy(alpha = 0.58f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = null,
                        tint = Color(0xFFFFB400),
                        modifier = Modifier.size(10.dp)
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = item.score,
                        color = Color.White,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            val rightCorner = when {
                item.episodeCount > 0 -> "${item.episodeCount}集"
                item.statusText.isNotEmpty() -> item.statusText
                else -> ""
            }
            if (rightCorner.isNotEmpty()) {
                Text(
                    text = rightCorner,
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
        if (item.category.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = item.category,
                fontSize = 10.5.sp,
                color = ext.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 热播榜单专属排行卡片：左侧 TOP 名次徽章 + 竖版封面海报，右侧展示剧名、评分集数、主演与简介。
 *
 * @param rank 真实榜单名次（从 1 开始）
 * @param item 短剧条目数据模型
 * @param onClick 点击卡片进入短剧播放器
 */
@Composable
private fun DramaRankCard(
    rank: Int,
    item: DramaSeries,
    onClick: () -> Unit
) {
    val ext = LocalAppColors.current
    val badgeBg = when (rank) {
        1 -> Color(0xFFF59E0B)
        2 -> Color(0xFF94A3B8)
        3 -> Color(0xFFD97706)
        else -> ext.inputBg
    }
    val badgeText = if (rank <= 3) Color.White else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, ext.divider, RoundedCornerShape(12.dp))
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(68.dp)
                    .height(92.dp)
                    .clip(RoundedCornerShape(8.dp))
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
                        .padding(4.dp)
                        .size(width = 24.dp, height = 18.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(badgeBg),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$rank",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = badgeText
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = item.title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.score.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = ext.softAccentBg
                        ) {
                            Text(
                                text = "★ ${item.score}",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = ext.accent,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (item.episodeCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = ext.inputBg
                        ) {
                            Text(
                                text = "${item.episodeCount}集",
                                fontSize = 10.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (item.actors.isNotEmpty()) {
                        Text(
                            text = item.actors.joinToString(" · "),
                            fontSize = 11.sp,
                            color = ext.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }

                if (item.abstractText.isNotEmpty()) {
                    Text(
                        text = item.abstractText,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * 通用空数据与错误重试占位视图。
 *
 * @param message 展示给用户的提示文案
 * @param onRetry 点击重试按钮触发回调
 */
@Composable
private fun EmptyErrorState(
    message: String,
    onRetry: () -> Unit
) {
    val ext = LocalAppColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = message,
                color = ext.textMuted,
                fontSize = 13.sp
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = onRetry,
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
