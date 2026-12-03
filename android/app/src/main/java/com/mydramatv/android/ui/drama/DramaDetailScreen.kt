package com.mydramatv.android.ui.drama

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed as lazyRowItemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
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
import com.mydramatv.android.data.DramaEpisode
import com.mydramatv.android.data.DramaSeries
import com.mydramatv.android.data.PlayableEpisode
import com.mydramatv.android.ui.components.ElegantPillChip
import com.mydramatv.android.ui.theme.LocalAppColors

/**
 * 红果短剧详情与分段选集页面：采用氛围头图海报、渐变主播放按钮与 20 集分组选集网格。
 *
 * @param api 本地 Go 核心 API 客户端
 * @param initialSeries 从列表页传入的剧集基础信息
 * @param onBack 返回上一页回调
 * @param onPlay 点击开始播放或具体集数后的回调，携带完整分集列表与起播索引
 */
@Composable
fun DramaDetailScreen(
    api: ApiClient,
    initialSeries: DramaSeries,
    onBack: () -> Unit,
    onPlay: (title: String, episodes: List<PlayableEpisode>, startIndex: Int) -> Unit
) {
    val extColors = LocalAppColors.current
    var detail by remember { mutableStateOf(initialSeries) }
    var episodes by remember { mutableStateOf<List<DramaEpisode>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableIntStateOf(0) }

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

    // 每 20 集划分为一组，方便快速定位长篇短剧选集
    val groupSize = 20
    val groupCount = remember(playableList.size) {
        if (playableList.isEmpty()) 0 else (playableList.size + groupSize - 1) / groupSize
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 顶部氛围头图区
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
        ) {
            if (detail.coverUrl.isNotEmpty()) {
                AsyncImage(
                    model = detail.coverUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = 0.22f,
                    modifier = Modifier.matchParentSize()
                )
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.background.copy(alpha = 0.45f),
                                MaterialTheme.colorScheme.background
                            )
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.offset(x = (-10).dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, extColors.cardBorder),
                        modifier = Modifier
                            .width(114.dp)
                            .aspectRatio(0.74f)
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
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium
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
                        Spacer(Modifier.height(14.dp))
                        if (playableList.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(extColors.accentBrush())
                                    .clickable { onPlay(detail.title, playableList, 0) }
                                    .padding(horizontal = 20.dp, vertical = 10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "从第 1 集播放",
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            if (detail.abstractText.isNotEmpty()) {
                Text(
                    text = detail.abstractText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "选集列表",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                if (episodes.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "共 ${episodes.size} 集",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (groupCount > 1) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 10.dp)
                ) {
                    lazyRowItemsIndexed((0 until groupCount).toList()) { idx, _ ->
                        val start = idx * groupSize + 1
                        val end = minOf((idx + 1) * groupSize, playableList.size)
                        ElegantPillChip(
                            text = "$start-$end",
                            selected = idx == selectedGroup,
                            onClick = { selectedGroup = idx }
                        )
                    }
                }
            }

            when {
                loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(strokeWidth = 2.5.dp)
                    }
                }
                errorMsg.isNotEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(text = errorMsg, color = MaterialTheme.colorScheme.error)
                    }
                }
                else -> {
                    val startIdx = selectedGroup * groupSize
                    val endIdx = minOf(startIdx + groupSize, playableList.size)
                    val slice = if (startIdx < endIdx) playableList.subList(startIdx, endIdx) else emptyList()

                    LazyVerticalGrid(
                        columns = GridCells.Fixed(5),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 28.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(slice) { offset, _ ->
                            val globalIdx = startIdx + offset
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, extColors.cardBorder),
                                modifier = Modifier.clickable {
                                    onPlay(detail.title, playableList, globalIdx)
                                }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${globalIdx + 1}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Medium,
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
