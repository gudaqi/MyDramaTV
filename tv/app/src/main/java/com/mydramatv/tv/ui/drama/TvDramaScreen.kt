package com.mydramatv.tv.ui.drama

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mydramatv.tv.data.ApiClient
import com.mydramatv.tv.data.DramaRankBoard
import com.mydramatv.tv.data.DramaSeries
import com.mydramatv.tv.ui.components.*
import com.mydramatv.tv.ui.theme.TvColors
import kotlinx.coroutines.launch

/**
 * 红果短剧大屏专区：
 * 支持「发现推荐」与「热播榜单」一键切换、真实子榜分组筛选、大屏海报墙与触底无限加载。
 *
 * @param apiClient 本地 Go 核心服务 API 客户端
 * @param onPlayDrama 点击短剧卡片进入全屏短剧播放器回调
 */
@Composable
fun TvDramaScreen(
    apiClient: ApiClient,
    onPlayDrama: (DramaSeries) -> Unit
) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf("discover") } // "discover" 或 "rank"
    var items by remember { mutableStateOf<List<DramaSeries>>(emptyList()) }
    var boards by remember { mutableStateOf<List<DramaRankBoard>>(emptyList()) }
    var activeContentId by remember { mutableStateOf("") }
    var activeBoardId by remember { mutableStateOf("") }
    var cursor by remember { mutableStateOf("") }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }

    /**
     * 加载发现推荐或热播榜单首屏数据。
     */
    fun loadFirstPage(targetMode: String, contentId: String = "", boardId: String = "") {
        scope.launch {
            loading = true
            errorMsg = ""
            runCatching {
                if (targetMode == "rank") {
                    apiClient.hgRank(cursor = "", contentId = contentId, boardId = boardId)
                } else {
                    apiClient.hgDiscover(cursor = "")
                }
            }.onSuccess { page ->
                items = page.items
                cursor = page.cursor
                hasMore = page.hasMore
                if (targetMode == "rank") {
                    if (page.boards.isNotEmpty()) boards = page.boards
                    activeContentId = page.contentId
                    activeBoardId = page.boardId
                }
            }.onFailure { err ->
                errorMsg = err.message ?: "短剧加载失败，请在设置中尝试重置设备身份"
                items = emptyList()
            }
            loading = false
        }
    }

    /**
     * 触底自动加载下一页短剧。
     */
    fun loadMore() {
        if (loadingMore || !hasMore || cursor.isEmpty()) return
        scope.launch {
            loadingMore = true
            runCatching {
                if (mode == "rank") {
                    apiClient.hgRank(cursor = cursor, contentId = activeContentId, boardId = activeBoardId)
                } else {
                    apiClient.hgDiscover(cursor = cursor)
                }
            }.onSuccess { page ->
                val seen = items.map { it.id }.toHashSet()
                val added = page.items.filterNot { seen.contains(it.id) }
                items = items + added
                cursor = page.cursor
                hasMore = page.hasMore && added.isNotEmpty()
            }
            loadingMore = false
        }
    }

    LaunchedEffect(Unit) {
        loadFirstPage("discover")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.BgCanvas)
            .padding(start = 24.dp, end = 28.dp, top = 18.dp, bottom = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "红果短剧",
                color = TvColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.width(18.dp))
            TvFilterChip(
                label = "发现推荐",
                selected = mode == "discover",
                onClick = {
                    if (mode != "discover") {
                        mode = "discover"
                        loadFirstPage("discover")
                    }
                }
            )
            Spacer(Modifier.width(10.dp))
            TvFilterChip(
                label = "热播榜单",
                selected = mode == "rank",
                onClick = {
                    if (mode != "rank") {
                        mode = "rank"
                        loadFirstPage("rank")
                    }
                }
            )
        }

        if (mode == "rank" && boards.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(
                    items = boards,
                    key = { idx, b -> "${b.contentId}_${b.boardId}_${b.name}_$idx" }
                ) { _, board ->
                    val isSel = board.selected ||
                        (board.contentId == activeContentId && board.boardId == activeBoardId)
                    TvFilterChip(
                        label = board.name,
                        selected = isSel,
                        onClick = {
                            loadFirstPage("rank", board.contentId, board.boardId)
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        when {
            loading -> TvLoadingView(message = "正在加载精彩短剧...")
            errorMsg.isNotEmpty() && items.isEmpty() -> TvEmptyView(
                title = "红果短剧加载失败",
                description = errorMsg,
                actionLabel = "重新加载",
                onAction = { loadFirstPage(mode, activeContentId, activeBoardId) }
            )
            items.isEmpty() -> TvEmptyView(title = "暂无短剧内容")
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 152.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    gridItemsIndexed(
                        items = items,
                        key = { idx, drama -> "hg_${drama.id}_$idx" }
                    ) { index, drama ->
                        if (hasMore && !loadingMore && index >= items.size - 10) {
                            LaunchedEffect(items.size) { loadMore() }
                        }
                        val badge = when {
                            drama.rankPosition in 1..20 -> "TOP ${drama.rankPosition}"
                            drama.statusText.isNotEmpty() -> drama.statusText
                            drama.episodeCount > 0 -> "全 ${drama.episodeCount} 集"
                            else -> ""
                        }
                        val sub = listOfNotNull(
                            drama.category.takeIf { it.isNotEmpty() },
                            if (drama.episodeCount > 0) "${drama.episodeCount} 集" else null
                        ).joinToString(" · ")
                        TvPosterCard(
                            title = drama.title,
                            coverUrl = drama.coverUrl,
                            badgeText = badge,
                            scoreText = drama.score,
                            subtitleText = sub,
                            badgeAccentColor = if (drama.rankPosition in 1..3) {
                                TvColors.BadgeHotEnd
                            } else {
                                TvColors.AccentBlue
                            },
                            onClick = { onPlayDrama(drama) }
                        )
                    }

                    if (loadingMore) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "正在加载更多短剧...",
                                    color = TvColors.TextSecondary,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
