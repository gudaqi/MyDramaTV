package com.mydramatv.android.ui.drama

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import coil.compose.AsyncImage
import com.mydramatv.android.data.ApiClient
import com.mydramatv.android.data.DramaSeries
import com.mydramatv.android.ui.components.CapsuleSearchBar
import com.mydramatv.android.ui.components.ElegantPillChip
import com.mydramatv.android.ui.components.SoftIconButton
import com.mydramatv.android.ui.theme.LocalAppColors
import kotlinx.coroutines.launch

/**
 * 红果短剧首页，采用 3:4 高质感竖版海报书架、精致搜索胶囊与按需触底分页加载（绝不预加载多余流量）。
 *
 * @param api 本地 Go 核心 API 客户端
 * @param onSelectSeries 点击任意短剧海报后的回调，进入详情选集页
 */
@Composable
fun DramaScreen(
    api: ApiClient,
    onSelectSeries: (DramaSeries) -> Unit
) {
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()

    var activeTab by remember { mutableIntStateOf(0) } // 0: 精选推荐, 1: 热播榜单
    var searchQuery by remember { mutableStateOf("") }
    var submittedQuery by remember { mutableStateOf("") }

    var items by remember { mutableStateOf<List<DramaSeries>>(emptyList()) }
    var cursor by remember { mutableStateOf("") }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }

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
            val nextCursor = if (reset) "" else cursor
            runCatching {
                when {
                    submittedQuery.isNotEmpty() -> api.hgSearch(submittedQuery, nextCursor)
                    activeTab == 1 -> api.hgRank(nextCursor)
                    else -> api.hgDiscover("", nextCursor)
                }
            }.onSuccess { page ->
                items = if (reset) page.items else items + page.items
                cursor = page.cursor
                hasMore = page.hasMore
            }.onFailure { err ->
                errorMsg = err.message ?: "加载失败，请稍后重试"
            }
            loading = false
        }
    }

    LaunchedEffect(activeTab, submittedQuery) {
        loadData(reset = true)
    }

    // 仅当用户真正滑动接近列表底部时才按需加载下一页，节省流量且浏览顺滑
    val shouldLoadMore by remember {
        derivedStateOf {
            val total = gridState.layoutInfo.totalItemsCount
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - 4 && hasMore && !loading
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) {
            loadData(reset = false)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
    ) {
        CapsuleSearchBar(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = "搜索红果免费短剧 / 漫剧",
            onSearch = { submittedQuery = searchQuery.trim() },
            onClear = {
                searchQuery = ""
                submittedQuery = ""
            }
        )

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ElegantPillChip(
                text = "精选推荐",
                selected = submittedQuery.isEmpty() && activeTab == 0,
                onClick = {
                    submittedQuery = ""
                    searchQuery = ""
                    activeTab = 0
                }
            )
            ElegantPillChip(
                text = "热播榜单",
                selected = submittedQuery.isEmpty() && activeTab == 1,
                onClick = {
                    submittedQuery = ""
                    searchQuery = ""
                    activeTab = 1
                }
            )
            if (submittedQuery.isNotEmpty()) {
                ElegantPillChip(
                    text = "搜索：$submittedQuery",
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

        Spacer(Modifier.height(10.dp))

        when {
            loading && items.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.5.dp)
                }
            }
            errorMsg.isNotEmpty() && items.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(text = errorMsg, color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { loadData(reset = true) }, shape = RoundedCornerShape(20.dp)) {
                            Text("重新加载")
                        }
                    }
                }
            }
            else -> {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(bottom = 96.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(items, key = { idx, s -> "${idx}_${s.id}" }) { _, series ->
                        DramaPosterCard(series = series, onClick = { onSelectSeries(series) })
                    }

                    if (loading && items.isNotEmpty()) {
                        item(span = { GridItemSpan(3) }) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 3:4 竖版高质感短剧海报卡片，带极细描边、暗角渐变与毛玻璃角标。
 *
 * @param series 单部短剧数据对象
 * @param onClick 点击卡片回调
 */
@Composable
private fun DramaPosterCard(
    series: DramaSeries,
    onClick: () -> Unit
) {
    val extColors = LocalAppColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, extColors.cardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.74f)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (series.coverUrl.isNotEmpty()) {
                    AsyncImage(
                        model = series.coverUrl,
                        contentDescription = series.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // 底部柔和暗角渐变
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                            )
                        )
                )

                val badge = series.statusText.ifEmpty {
                    if (series.episodeCount > 0) "全${series.episodeCount}集" else ""
                }
                if (badge.isNotEmpty()) {
                    Text(
                        text = badge,
                        color = Color.White.copy(alpha = 0.94f),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                    )
                }

                if (series.score.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .clip(RoundedCornerShape(bottomStart = 10.dp))
                            .background(extColors.accentBrush())
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = series.score,
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = series.title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
