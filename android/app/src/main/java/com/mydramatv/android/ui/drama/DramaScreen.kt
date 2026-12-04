package com.mydramatv.android.ui.drama

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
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
import com.mydramatv.android.ui.DramaTabState
import com.mydramatv.android.ui.components.HomeSearchTopBar
import com.mydramatv.android.ui.components.SoftIconButton
import com.mydramatv.android.ui.components.UnderlineTabItem
import com.mydramatv.android.ui.theme.LocalAppColors
import kotlinx.coroutines.launch

/**
 * 红果短剧首页：B站式单行融合搜索顶栏 + 紧贴下划线 Tab + 浅灰画布纯白实体海报卡，
 * 切 Tab 保持状态与滚动位置不重复耗流量，仅触底按需翻页。
 *
 * @param api 本地 Go 核心 API 客户端
 * @param state 跨 Tab 保活的短剧页面状态容器
 * @param darkTheme 当前是否为深色模式
 * @param onToggleTheme 切换日夜模式回调
 * @param onOpenSettings 打开设置页回调
 * @param onSelectSeries 点击任意短剧卡片回调
 */
@Composable
fun DramaScreen(
    api: ApiClient,
    state: DramaTabState,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectSeries: (DramaSeries) -> Unit
) {
    val scope = rememberCoroutineScope()
    val ext = LocalAppColors.current

    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }

    val requestKey = "${state.activeTab}|${state.submittedQuery}"

    /**
     * 按需加载第一页或下一页红果短剧数据。
     *
     * @param reset true 表示清空现有列表重新加载，false 表示加载下一页
     */
    fun loadData(reset: Boolean) {
        if (loading) return
        scope.launch {
            loading = true
            errorMsg = ""
            val nextCursor = if (reset) "" else state.cursor
            runCatching {
                when {
                    state.submittedQuery.isNotEmpty() -> api.hgSearch(state.submittedQuery, nextCursor)
                    state.activeTab == 1 -> api.hgRank(nextCursor)
                    else -> api.hgDiscover("", nextCursor)
                }
            }.onSuccess { page ->
                state.items = if (reset) page.items else state.items + page.items
                state.cursor = page.cursor
                state.hasMore = page.hasMore
                state.loadedKey = requestKey
            }.onFailure { err ->
                errorMsg = err.message ?: "加载失败，请稍后重试"
            }
            loading = false
        }
    }

    // 仅当首次加载或切换榜单/搜索词变化时才请求网络；切换底部 Tab 回来秒开不重复耗流量
    LaunchedEffect(requestKey) {
        if (state.loadedKey != requestKey || state.items.isEmpty()) {
            loadData(reset = true)
        }
    }

    // 仅当用户真正滑动接近列表底部时才按需请求下一页
    val shouldLoadMore by remember {
        derivedStateOf {
            val total = state.gridState.layoutInfo.totalItemsCount
            val lastVisible = state.gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - 4 && state.hasMore && !loading
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) {
            loadData(reset = false)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // B站首页式单行融合顶栏（品牌字 + 搜索条 + 日夜切换 + 设置）
        HomeSearchTopBar(
            searchValue = state.searchQuery,
            onSearchValueChange = { state.searchQuery = it },
            placeholder = "搜索红果短剧、漫剧",
            onSearch = { state.submittedQuery = state.searchQuery.trim() },
            onClear = {
                state.searchQuery = ""
                state.submittedQuery = ""
            },
            darkTheme = darkTheme,
            onToggleTheme = onToggleTheme,
            onOpenSettings = onOpenSettings
        )

        // 紧贴顶栏的清爽下划线 Tab 行 + 右侧刷新按钮
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ext.barBg)
                .padding(start = 10.dp, end = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            UnderlineTabItem(
                text = "精选推荐",
                selected = state.submittedQuery.isEmpty() && state.activeTab == 0,
                onClick = {
                    state.submittedQuery = ""
                    state.searchQuery = ""
                    state.activeTab = 0
                }
            )
            UnderlineTabItem(
                text = "热播榜单",
                selected = state.submittedQuery.isEmpty() && state.activeTab == 1,
                onClick = {
                    state.submittedQuery = ""
                    state.searchQuery = ""
                    state.activeTab = 1
                }
            )
            if (state.submittedQuery.isNotEmpty()) {
                UnderlineTabItem(
                    text = "搜索：${state.submittedQuery}",
                    selected = true,
                    onClick = {}
                )
            }
            Spacer(Modifier.weight(1f))
            SoftIconButton(onClick = { loadData(reset = true) }) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "刷新",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = ext.divider)

        // 内容区：浅灰画布 + 3 列纯白实体卡片
        when {
            loading && state.items.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.5.dp, color = ext.accent)
                }
            }
            errorMsg.isNotEmpty() && state.items.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(text = errorMsg, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { loadData(reset = true) },
                            shape = RoundedCornerShape(20.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ext.accent)
                        ) {
                            Text("重新加载", color = Color.White)
                        }
                    }
                }
            }
            else -> {
                LazyVerticalGrid(
                    state = state.gridState,
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(state.items, key = { idx, s -> "${idx}_${s.id}" }) { _, series ->
                        DramaPosterCard(series = series, onClick = { onSelectSeries(series) })
                    }

                    if (loading && state.items.isNotEmpty()) {
                        item(span = { GridItemSpan(3) }) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 14.dp),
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

/**
 * 哔哩哔哩同款白底实体竖版海报卡片：圆角 8dp、封面铺满上部、下方留白排清晰标题。
 *
 * @param series 单部短剧数据对象
 * @param onClick 点击卡片回调
 */
@Composable
private fun DramaPosterCard(
    series: DramaSeries,
    onClick: () -> Unit
) {
    val ext = LocalAppColors.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.75f)
                    .background(ext.inputBg)
            ) {
                if (series.coverUrl.isNotEmpty()) {
                    AsyncImage(
                        model = series.coverUrl,
                        contentDescription = series.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f))
                            )
                        )
                )

                val badge = series.statusText.ifEmpty {
                    if (series.episodeCount > 0) "全${series.episodeCount}集" else ""
                }
                if (badge.isNotEmpty()) {
                    Text(
                        text = badge,
                        color = Color.White,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }

                if (series.score.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(ext.accent.copy(alpha = 0.92f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = series.score,
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 7.dp, vertical = 7.dp)
            ) {
                Text(
                    text = series.title,
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
