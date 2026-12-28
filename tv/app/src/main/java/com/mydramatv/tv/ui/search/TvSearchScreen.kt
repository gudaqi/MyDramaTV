package com.mydramatv.tv.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mydramatv.tv.data.*
import com.mydramatv.tv.ui.components.*
import com.mydramatv.tv.ui.theme.TvColors
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * TV 大屏全站聚合搜索页：
 * 输入关键词或点选真实热搜词，一次性并发搜索影视点播（已安全过滤）、红果短剧与电视直播频道。
 *
 * @param apiClient 本地 Go 核心服务 API 客户端
 * @param liveGroups 当前已加载的直播分组列表（用于匹配频道名）
 * @param liveFavorites 已收藏频道名集合
 * @param onPlayVod 点击搜索到的影视点播卡片回调
 * @param onPlayDrama 点击搜索到的红果短剧卡片回调
 * @param onPlayLive 点击搜索到的直播频道卡片回调
 */
@Composable
fun TvSearchScreen(
    apiClient: ApiClient,
    liveGroups: List<LiveGroup>,
    liveFavorites: Set<String>,
    onPlayVod: (VodItem) -> Unit,
    onPlayDrama: (DramaSeries) -> Unit,
    onPlayLive: (LiveChannel, List<LiveChannel>) -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var hotWords by remember { mutableStateOf<List<String>>(emptyList()) }
    var vodResults by remember { mutableStateOf<List<VodItem>>(emptyList()) }
    var dramaResults by remember { mutableStateOf<List<DramaSeries>>(emptyList()) }
    var liveResults by remember { mutableStateOf<List<LiveChannel>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var hasSearched by remember { mutableStateOf(false) }

    val allLiveChannels = remember(liveGroups) { liveGroups.flatMap { it.channels } }

    LaunchedEffect(Unit) {
        runCatching { apiClient.hgHotSearch() }.onSuccess { words ->
            hotWords = words.take(14)
        }
    }

    /**
     * 触发全站并发搜索（影视点播 + 红果短剧 + 本地已加载直播频道）。
     */
    fun performSearch(keyword: String) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return
        query = trimmed
        scope.launch {
            searching = true
            hasSearched = true
            val vodDeferred = async { runCatching { apiClient.tvSearch(trimmed) }.getOrDefault(emptyList()) }
            val dramaDeferred = async { runCatching { apiClient.hgSearch(trimmed).items }.getOrDefault(emptyList()) }
            liveResults = allLiveChannels.filter {
                it.name.contains(trimmed, ignoreCase = true) || it.group.contains(trimmed, ignoreCase = true)
            }.take(20)
            vodResults = vodDeferred.await()
            dramaResults = dramaDeferred.await()
            searching = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.BgCanvas)
            .padding(start = 24.dp, end = 28.dp, top = 18.dp, bottom = 12.dp)
    ) {
        Text(
            text = "全站聚合搜索",
            color = TvColors.TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = {
                    Text(
                        text = "输入剧名、电影名、红果短剧或电视频道名...",
                        color = TvColors.TextMuted,
                        fontSize = 14.sp
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = TvColors.AccentBlueGlow
                    )
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { performSearch(query) }),
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TvColors.TextPrimary,
                    unfocusedTextColor = TvColors.TextPrimary,
                    focusedContainerColor = TvColors.BgSurfaceElevated,
                    unfocusedContainerColor = TvColors.BgSurface,
                    focusedBorderColor = TvColors.BorderFocus,
                    unfocusedBorderColor = TvColors.BorderSubtle
                ),
                modifier = Modifier.weight(1f)
            )

            TvActionButton(
                label = "立即搜索",
                icon = Icons.Rounded.Search,
                primary = true,
                onClick = { performSearch(query) }
            )
        }

        if (hotWords.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "大家都在搜",
                    color = TvColors.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.width(12.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(items = hotWords, key = { idx, word -> "hw_${word}_$idx" }) { _, word ->
                        TvFilterChip(
                            label = word,
                            selected = query == word,
                            onClick = { performSearch(word) }
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        when {
            searching -> TvLoadingView(message = "正在全站极速搜片...")
            !hasSearched -> TvEmptyView(
                title = "输入关键词开始搜片",
                description = "支持同时检索全站安全影视片源、红果短剧与电视直播频道"
            )
            vodResults.isEmpty() && dramaResults.isEmpty() && liveResults.isEmpty() -> TvEmptyView(
                title = "未找到与「$query」相关的安全内容",
                description = "可尝试换一个简短关键词重新搜索"
            )
            else -> {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                    contentPadding = PaddingValues(bottom = 28.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (liveResults.isNotEmpty()) {
                        item(key = "search_live") {
                            Column {
                                TvSectionHeader(title = "匹配电视频道 (${liveResults.size})")
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    contentPadding = PaddingValues(vertical = 4.dp)
                                ) {
                                    itemsIndexed(
                                        items = liveResults,
                                        key = { idx, ch -> "${ch.group}_${ch.name}_$idx" }
                                    ) { _, ch ->
                                        TvLiveCard(
                                            channel = ch,
                                            isFavorite = liveFavorites.contains(ch.name),
                                            onClick = { onPlayLive(ch, liveResults) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (vodResults.isNotEmpty()) {
                        item(key = "search_vod") {
                            Column {
                                TvSectionHeader(title = "影视点播结果 (${vodResults.size})")
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    contentPadding = PaddingValues(vertical = 6.dp)
                                ) {
                                    itemsIndexed(
                                        items = vodResults,
                                        key = { idx, vod -> "sv_${vod.siteKey}_${vod.id}_$idx" }
                                    ) { _, vod ->
                                        val sub = listOfNotNull(
                                            vod.siteName.takeIf { it.isNotEmpty() },
                                            vod.year.takeIf { it.isNotEmpty() }
                                        ).joinToString(" · ")
                                        TvPosterCard(
                                            title = vod.title,
                                            coverUrl = vod.coverUrl,
                                            badgeText = vod.remarks,
                                            scoreText = vod.score,
                                            subtitleText = sub,
                                            badgeAccentColor = TvColors.AccentBlue,
                                            onClick = { onPlayVod(vod) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (dramaResults.isNotEmpty()) {
                        item(key = "search_drama") {
                            Column {
                                TvSectionHeader(title = "红果短剧结果 (${dramaResults.size})")
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    contentPadding = PaddingValues(vertical = 6.dp)
                                ) {
                                    itemsIndexed(
                                        items = dramaResults,
                                        key = { idx, drama -> "sd_${drama.id}_$idx" }
                                    ) { _, drama ->
                                        val sub = listOfNotNull(
                                            drama.category.takeIf { it.isNotEmpty() },
                                            if (drama.episodeCount > 0) "${drama.episodeCount} 集" else null
                                        ).joinToString(" · ")
                                        TvPosterCard(
                                            title = drama.title,
                                            coverUrl = drama.coverUrl,
                                            badgeText = drama.statusText,
                                            scoreText = drama.score,
                                            subtitleText = sub,
                                            badgeAccentColor = Color(0xFF1E293B),
                                            onClick = { onPlayDrama(drama) }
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
}
