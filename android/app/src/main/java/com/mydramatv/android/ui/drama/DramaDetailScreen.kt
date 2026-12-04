package com.mydramatv.android.ui.drama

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mydramatv.android.data.ApiClient
import com.mydramatv.android.data.DramaEpisode
import com.mydramatv.android.data.DramaSeries
import com.mydramatv.android.data.LocalPrefs
import com.mydramatv.android.data.PlayableEpisode
import com.mydramatv.android.ui.components.ElegantPillChip
import com.mydramatv.android.ui.theme.LocalAppColors

/**
 * 红果短剧详情与分段选集页面：清爽原生顶栏 + 实体剧集信息卡 + 自动识别上次续播集数高亮 + 20 集分组网格。
 *
 * @param api 本地 Go 核心 API 客户端
 * @param prefs 本地偏好管理器（读取本机续播记录）
 * @param initialSeries 从列表页传入的剧集基础信息
 * @param onBack 返回上一页回调
 * @param onPlay 点击开始播放或具体集数后的回调
 */
@Composable
fun DramaDetailScreen(
    api: ApiClient,
    prefs: LocalPrefs,
    initialSeries: DramaSeries,
    onBack: () -> Unit,
    onPlay: (title: String, episodes: List<PlayableEpisode>, startIndex: Int) -> Unit
) {
    val ext = LocalAppColors.current
    var detail by remember { mutableStateOf(initialSeries) }
    var episodes by remember { mutableStateOf<List<DramaEpisode>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf("") }

    val watchRecord = remember(initialSeries.id) { prefs.getWatchProgress("hg:${initialSeries.id}") }
    val groupSize = 20
    var selectedGroup by remember(initialSeries.id) {
        mutableIntStateOf((watchRecord?.episodeIndex ?: 0) / groupSize)
    }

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

    val groupCount = remember(playableList.size) {
        if (playableList.isEmpty()) 0 else (playableList.size + groupSize - 1) / groupSize
    }
    val safeGroup = if (groupCount > 0) selectedGroup.coerceIn(0, groupCount - 1) else 0
    val resumeIdx = watchRecord?.episodeIndex?.takeIf { it in playableList.indices }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 清爽顶部导航栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ext.barBg)
                .statusBarsPadding()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text(
                text = detail.title,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 16.dp)
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = ext.divider)

        // 剧集头部信息白卡
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        modifier = Modifier
                            .width(100.dp)
                            .aspectRatio(0.75f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(ext.inputBg)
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
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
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
                                fontSize = 12.sp,
                                color = ext.accent,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        if (detail.actors.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = detail.actors.joinToString(" / "),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        if (playableList.isNotEmpty()) {
                            val startTarget = resumeIdx ?: 0
                            val btnText = if (resumeIdx != null) {
                                "继续看 · 第${resumeIdx + 1}集"
                            } else {
                                "立即播放"
                            }
                            Button(
                                onClick = { onPlay(detail.title, playableList, startTarget) },
                                shape = RoundedCornerShape(18.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ext.accent),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                modifier = Modifier.height(36.dp)
                            ) {
                                Icon(
                                    Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(btnText, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                if (detail.abstractText.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = detail.abstractText,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // 选集区域白卡
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "选集",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (episodes.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "全 ${episodes.size} 集",
                            fontSize = 12.sp,
                            color = ext.textMuted
                        )
                    }
                }

                if (groupCount > 1) {
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        lazyRowItemsIndexed((0 until groupCount).toList()) { idx, _ ->
                            val start = idx * groupSize + 1
                            val end = minOf((idx + 1) * groupSize, playableList.size)
                            ElegantPillChip(
                                text = "$start-$end",
                                selected = idx == safeGroup,
                                onClick = { selectedGroup = idx }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                when {
                    loading -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(strokeWidth = 2.5.dp, color = ext.accent)
                        }
                    }
                    errorMsg.isNotEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(text = errorMsg, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    else -> {
                        val startIdx = safeGroup * groupSize
                        val endIdx = minOf(startIdx + groupSize, playableList.size)
                        val slice = if (startIdx < endIdx) playableList.subList(startIdx, endIdx) else emptyList()

                        LazyVerticalGrid(
                            columns = GridCells.Fixed(5),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(slice) { offset, _ ->
                                val globalIdx = startIdx + offset
                                val isLastWatched = resumeIdx == globalIdx
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isLastWatched) ext.softAccentBg else ext.inputBg)
                                        .clickable { onPlay(detail.title, playableList, globalIdx) }
                                        .padding(vertical = 11.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${globalIdx + 1}",
                                        fontSize = 13.sp,
                                        fontWeight = if (isLastWatched) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isLastWatched) ext.accent else MaterialTheme.colorScheme.onSurface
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
