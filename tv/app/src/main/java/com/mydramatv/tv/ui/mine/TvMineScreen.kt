package com.mydramatv.tv.ui.mine

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mydramatv.tv.data.*
import com.mydramatv.tv.ui.components.*
import com.mydramatv.tv.ui.theme.TvColors

/**
 * TV 端「我的」页面：
 * 展示本机真实观看续播记录（含上次集数与精确秒级进度）与已收藏电视频道，支持一键续播与清空历史。
 *
 * @param watchHistory 本机真实观看历史列表
 * @param liveGroups 已加载的直播分组（用于匹配收藏频道详情）
 * @param liveFavorites 已收藏频道名集合
 * @param onResumeHistory 点击某条历史记录续播回调
 * @param onPlayLive 点击收藏频道播放回调
 * @param onClearHistory 清空本机历史回调
 */
@Composable
fun TvMineScreen(
    watchHistory: List<WatchRecord>,
    liveGroups: List<LiveGroup>,
    liveFavorites: Set<String>,
    onResumeHistory: (WatchRecord) -> Unit,
    onPlayLive: (LiveChannel, List<LiveChannel>) -> Unit,
    onClearHistory: () -> Unit
) {
    val favChannels = remember(liveGroups, liveFavorites) {
        liveGroups.flatMap { it.channels }.filter { liveFavorites.contains(it.name) }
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
                text = "我的观看与收藏",
                color = TvColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.weight(1f))
            if (watchHistory.isNotEmpty()) {
                TvActionButton(
                    label = "清空观看记录",
                    icon = Icons.Rounded.DeleteOutline,
                    primary = false,
                    onClick = onClearHistory
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        if (watchHistory.isEmpty() && favChannels.isEmpty()) {
            TvEmptyView(
                title = "暂无观看记录与收藏频道",
                description = "观看任意影片、短剧或收藏电视频道后，将自动保存在此处方便续播"
            )
            return
        }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(24.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            if (watchHistory.isNotEmpty()) {
                item(key = "mine_history") {
                    Column {
                        TvSectionHeader(title = "最近观看 · 自动续播 (${watchHistory.size})")
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(vertical = 6.dp)
                        ) {
                            itemsIndexed(items = watchHistory, key = { idx, rec -> "${rec.key}_$idx" }) { _, rec ->
                                val progressText = buildString {
                                    if (rec.episodeTitle.isNotEmpty()) append(rec.episodeTitle)
                                    if (rec.positionMs > 0L) {
                                        if (isNotEmpty()) append(" · ")
                                        append(formatDurationMs(rec.positionMs))
                                    }
                                }
                                TvPosterCard(
                                    title = rec.title,
                                    coverUrl = rec.coverUrl,
                                    badgeText = if (rec.type == "hg") "红果短剧" else "影视点播",
                                    subtitleText = progressText,
                                    badgeAccentColor = if (rec.type == "hg") TvColors.BadgeHotEnd else TvColors.AccentBlue,
                                    onClick = { onResumeHistory(rec) }
                                )
                            }
                        }
                    }
                }
            }

            if (favChannels.isNotEmpty()) {
                item(key = "mine_fav_live") {
                    Column {
                        TvSectionHeader(title = "收藏的电视频道 (${favChannels.size})")
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(vertical = 6.dp)
                        ) {
                            itemsIndexed(
                                items = favChannels,
                                key = { idx, ch -> "fav_${ch.group}_${ch.name}_$idx" }
                            ) { _, ch ->
                                TvLiveCard(
                                    channel = ch,
                                    isFavorite = true,
                                    onClick = { onPlayLive(ch, favChannels) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
