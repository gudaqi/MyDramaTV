package com.mydramatv.android.ui.drama

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.mydramatv.android.data.ApiClient
import com.mydramatv.android.data.DramaSeries
import kotlinx.coroutines.launch

/**
 * 红果短剧首页，复刻 MyDouyin 电脑版极简 3:4 竖版海报书架与胶囊筛选风格。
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
    var activeTab by remember { mutableIntStateOf(0) } // 0: 发现推荐, 1: 热播榜单
    var searchQuery by remember { mutableStateOf("") }
    var submittedQuery by remember { mutableStateOf("") }

    var items by remember { mutableStateOf<List<DramaSeries>>(emptyList()) }
    var cursor by remember { mutableStateOf("") }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }

    /**
     * 加载第一页或下一页红果短剧数据。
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp)
    ) {
        // 搜索框
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("搜索红果短剧 / 漫剧") },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = "搜索") },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            searchQuery = ""
                            submittedQuery = ""
                        }
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "清空")
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = { submittedQuery = searchQuery.trim() }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
        )

        // 频道胶囊栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = submittedQuery.isEmpty() && activeTab == 0,
                onClick = {
                    submittedQuery = ""
                    searchQuery = ""
                    activeTab = 0
                },
                label = { Text("发现推荐") }
            )
            FilterChip(
                selected = submittedQuery.isEmpty() && activeTab == 1,
                onClick = {
                    submittedQuery = ""
                    searchQuery = ""
                    activeTab = 1
                },
                label = { Text("热播榜单") }
            )
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { loadData(reset = true) }) {
                Icon(Icons.Default.Refresh, contentDescription = "刷新")
            }
        }

        if (errorMsg.isNotEmpty() && items.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(text = errorMsg, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { loadData(reset = true) }) {
                        Text("重新加载")
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(items, key = { idx, s -> "${idx}_${s.id}" }) { _, series ->
                    DramaPosterCard(series = series, onClick = { onSelectSeries(series) })
                }

                if (hasMore) {
                    item(span = { GridItemSpan(3) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (loading) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp))
                            } else {
                                OutlinedButton(onClick = { loadData(reset = false) }) {
                                    Text("加载更多")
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
 * 3:4 竖版短剧海报卡片，复刻 MyDouyin 电脑版卡片圆角、底部渐变蒙层与角标视觉。
 *
 * @param series 单部短剧数据对象
 * @param onClick 点击卡片回调
 */
@Composable
private fun DramaPosterCard(
    series: DramaSeries,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.75f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (series.coverUrl.isNotEmpty()) {
                AsyncImage(
                    model = series.coverUrl,
                    contentDescription = series.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // 底部渐变信息条
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                        )
                    )
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            ) {
                val badge = series.statusText.ifEmpty {
                    if (series.episodeCount > 0) "全${series.episodeCount}集" else ""
                }
                if (badge.isNotEmpty()) {
                    Text(
                        text = badge,
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (series.score.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                    shape = RoundedCornerShape(bottomStart = 8.dp),
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Text(
                        text = series.score,
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = series.title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
