package com.mydramatv.tv.ui.live

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mydramatv.tv.data.LiveChannel
import com.mydramatv.tv.data.LiveGroup
import com.mydramatv.tv.data.LocalPrefs
import com.mydramatv.tv.ui.components.*
import com.mydramatv.tv.ui.theme.TvColors

/**
 * TV 大屏电视直播专区：
 * 展示已过滤少儿不宜分组后的全部安全电视频道，支持「我的收藏」与真实分组筛选、一键选用公开源与全屏播台。
 *
 * @param liveUrl 当前配置的直播源地址
 * @param liveGroups 已加载的安全直播分组列表
 * @param liveFavorites 已收藏频道名集合
 * @param isLoading 是否正在拉取直播源
 * @param errorMsg 错误提示
 * @param onRefresh 强制刷新直播源回调
 * @param onApplyPreset 一键应用指定公开直播源回调
 * @param onOpenSettings 前往设置页自定义直播源回调
 * @param onPlayLive 点击频道进入全屏直播播放器回调
 */
@Composable
fun TvLiveScreen(
    liveUrl: String,
    liveGroups: List<LiveGroup>,
    liveFavorites: Set<String>,
    isLoading: Boolean,
    errorMsg: String,
    onRefresh: () -> Unit,
    onApplyPreset: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onPlayLive: (LiveChannel, List<LiveChannel>) -> Unit
) {
    val allChannels = remember(liveGroups) { liveGroups.flatMap { it.channels } }
    val favChannels = remember(allChannels, liveFavorites) {
        allChannels.filter { liveFavorites.contains(it.name) }
    }
    var selectedGroup by remember { mutableStateOf("全部") }

    val displayChannels = remember(selectedGroup, allChannels, favChannels, liveGroups) {
        when (selectedGroup) {
            "全部" -> allChannels
            "我的收藏" -> favChannels
            else -> liveGroups.firstOrNull { it.name == selectedGroup }?.channels.orEmpty()
        }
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
                text = "电视直播",
                color = TvColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = if (allChannels.isNotEmpty()) "共 ${allChannels.size} 个安全频道" else "已开启少儿安全过滤",
                color = TvColors.BadgeGreen,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.weight(1f))
            if (liveUrl.isNotEmpty()) {
                TvActionButton(
                    label = "刷新频道",
                    icon = Icons.Rounded.Refresh,
                    primary = false,
                    onClick = onRefresh
                )
                Spacer(Modifier.width(10.dp))
            }
            TvActionButton(
                label = "直播源设置",
                icon = Icons.Rounded.Settings,
                primary = false,
                onClick = onOpenSettings
            )
        }

        if (liveUrl.isEmpty()) {
            Spacer(Modifier.height(24.dp))
            Surface(
                color = TvColors.BgSurface.copy(alpha = 0.85f),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, TvColors.BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(28.dp)) {
                    Text(
                        text = "选择一个公开电视直播源即可立即观看",
                        color = TvColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "内置开源社区维护的纯文本 M3U 源（不含任何脚本），系统会自动过滤少儿不宜分组与频道。",
                        color = TvColors.TextSecondary,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(18.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        LocalPrefs.PUBLIC_LIVE_PRESETS.forEach { (label, url) ->
                            TvActionButton(
                                label = label,
                                icon = Icons.Rounded.AutoAwesome,
                                primary = true,
                                onClick = { onApplyPreset(url) }
                            )
                        }
                    }
                }
            }
            return
        }

        if (liveGroups.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "grp_all") {
                    TvFilterChip(
                        label = "全部",
                        selected = selectedGroup == "全部",
                        onClick = { selectedGroup = "全部" }
                    )
                }
                if (favChannels.isNotEmpty()) {
                    item(key = "grp_fav") {
                        TvFilterChip(
                            label = "我的收藏 (${favChannels.size})",
                            selected = selectedGroup == "我的收藏",
                            onClick = { selectedGroup = "我的收藏" }
                        )
                    }
                }
                itemsIndexed(items = liveGroups, key = { idx, grp -> "live_grp_${grp.name}_$idx" }) { _, grp ->
                    TvFilterChip(
                        label = "${grp.name} (${grp.channels.size})",
                        selected = selectedGroup == grp.name,
                        onClick = { selectedGroup = grp.name }
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        when {
            isLoading -> TvLoadingView(message = "正在解析电视直播频道...")
            errorMsg.isNotEmpty() && allChannels.isEmpty() -> TvEmptyView(
                title = "直播源加载失败",
                description = errorMsg,
                actionLabel = "重试加载",
                onAction = onRefresh
            )
            displayChannels.isEmpty() -> TvEmptyView(
                title = "当前分组暂无频道",
                description = "请切换其他频道分组或前往设置更换直播源"
            )
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 236.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    gridItemsIndexed(
                        items = displayChannels,
                        key = { idx, ch -> "${ch.group}_${ch.name}_$idx" }
                    ) { _, ch ->
                        TvLiveCard(
                            channel = ch,
                            isFavorite = liveFavorites.contains(ch.name),
                            onClick = { onPlayLive(ch, displayChannels) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}
