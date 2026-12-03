package com.mydramatv.android.ui.drama

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.mydramatv.android.data.ApiClient
import com.mydramatv.android.data.DramaEpisode
import com.mydramatv.android.data.DramaSeries
import com.mydramatv.android.data.PlayableEpisode

/**
 * 红果短剧详情与选集页面，展示竖版海报、简介、主演标签和全部集数网格。
 *
 * @param api 本地 Go 核心 API 客户端
 * @param initialSeries 从列表页传入的剧集基础信息
 * @param onBack 返回上一页回调
 * @param onPlay 点击开始播放或具体集数后的回调，携带完整分集列表与起播索引
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DramaDetailScreen(
    api: ApiClient,
    initialSeries: DramaSeries,
    onBack: () -> Unit,
    onPlay: (title: String, episodes: List<PlayableEpisode>, startIndex: Int) -> Unit
) {
    var detail by remember { mutableStateOf(initialSeries) }
    var episodes by remember { mutableStateOf<List<DramaEpisode>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf("") }

    LaunchedEffect(initialSeries.id) {
        loading = true
        errorMsg = ""
        runCatching {
            val fullDetail = runCatching { api.hgSeriesDetail(initialSeries.id) }.getOrDefault(initialSeries)
            val epList = api.hgEpisodes(initialSeries.id)
            detail = fullDetail
            episodes = epList
        }.onFailure { err ->
            errorMsg = err.message ?: "加载剧集信息失败"
        }
        loading = false
    }

    val playableList = remember(episodes) {
        episodes.mapIndexed { idx, ep ->
            PlayableEpisode(
                id = ep.id,
                title = ep.title.ifEmpty { "第${if (ep.index > 0) ep.index else idx + 1}集" }
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = detail.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            // 顶部海报与元数据
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(108.dp)
                        .aspectRatio(0.75f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    if (detail.coverUrl.isNotEmpty()) {
                        AsyncImage(
                            model = detail.coverUrl,
                            contentDescription = detail.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = detail.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(6.dp))
                    val meta = listOfNotNull(
                        detail.statusText.takeIf { it.isNotEmpty() },
                        detail.score.takeIf { it.isNotEmpty() }?.let { "${it}分" },
                        detail.category.takeIf { it.isNotEmpty() }
                    ).joinToString(" · ")
                    if (meta.isNotEmpty()) {
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (detail.actors.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = detail.actors.joinToString(" / "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    if (playableList.isNotEmpty()) {
                        Button(
                            onClick = { onPlay(detail.title, playableList, 0) },
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("立即播放")
                        }
                    }
                }
            }

            if (detail.abstractText.isNotEmpty()) {
                Text(
                    text = detail.abstractText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Text(
                text = if (episodes.isNotEmpty()) "选集（共 ${episodes.size} 集）" else "选集",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(8.dp))

            when {
                loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                errorMsg.isNotEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(text = errorMsg, color = MaterialTheme.colorScheme.error)
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(5),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(playableList) { idx, ep ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.clickable {
                                    onPlay(detail.title, playableList, idx)
                                }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp, horizontal = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${idx + 1}",
                                        style = MaterialTheme.typography.labelLarge,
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
}
