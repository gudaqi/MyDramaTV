package com.mydramatv.tv.ui.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mydramatv.tv.data.*
import com.mydramatv.tv.ui.components.*
import com.mydramatv.tv.ui.theme.TvColors
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 首页主推荐界面，深度对齐参考图视觉布局与暗夜电光蓝风格：
 * 1. 顶部安全分类胶囊条 + 搜索入口 + 实时系统时钟；
 * 2. Hero 巨幅沉浸推荐轮播区（支持右下角缩略图焦点联动切换与续播进度展示）；
 * 3. 「正在直播」横向频道卡片区（支持分组筛选与未配源一键启用公开源）；
 * 4. 「热播剧集与院线大片」横向海报墙（严格展示已过滤少儿不宜后的真实片源）；
 * 5. 「红果热门短剧」横向海报墙。
 *
 * @param vodCategories 当前站点的安全影视分类列表
 * @param vodItems 当前站点的安全推荐影片列表
 * @param dramaItems 红果短剧热门推荐列表
 * @param liveGroups 已加载的安全电视直播分组列表
 * @param liveFavorites 已收藏的直播频道名称集合
 * @param watchHistory 本机真实观看续播记录列表
 * @param isLoading 是否正在首次加载
 * @param errorMsg 错误提示信息
 * @param onOpenSearch 点击顶部搜索栏回调
 * @param onOpenLive 点击跳转直播专区回调
 * @param onOpenLibrary 点击跳转片库并可选指定分类 ID 回调
 * @param onOpenDrama 点击跳转红果短剧专区回调
 * @param onQuickApplyLivePreset 未配置直播源时一键启用默认公开源回调
 * @param onPlayLive 点击播放指定直播频道回调
 * @param onPlayVod 点击播放指定影视作品回调
 * @param onPlayDrama 点击播放指定红果短剧回调
 * @param onRetry 加载失败重试回调
 */
@Composable
fun TvHomeScreen(
    vodCategories: List<VodCategory>,
    vodItems: List<VodItem>,
    dramaItems: List<DramaSeries>,
    liveGroups: List<LiveGroup>,
    liveFavorites: Set<String>,
    watchHistory: List<WatchRecord>,
    isLoading: Boolean,
    errorMsg: String,
    onOpenSearch: () -> Unit,
    onOpenLive: () -> Unit,
    onOpenLibrary: (String?) -> Unit,
    onOpenDrama: () -> Unit,
    onQuickApplyLivePreset: (String) -> Unit,
    onPlayLive: (LiveChannel, List<LiveChannel>) -> Unit,
    onPlayVod: (VodItem) -> Unit,
    onPlayDrama: (DramaSeries) -> Unit,
    onRetry: () -> Unit
) {
    // 实时时钟，每 15 秒刷新一次
    var clockText by remember { mutableStateOf(formatCurrentTime()) }
    LaunchedEffect(Unit) {
        while (true) {
            clockText = formatCurrentTime()
            delay(15_000L)
        }
    }

    // 精选 Hero 列表：优先使用有封面的真实影视推荐，影视暂空时自动兜底展示红果热门短剧（绝不空白）
    val heroVods = remember(vodItems) {
        vodItems.filter { it.coverUrl.isNotEmpty() }.take(5)
    }
    val heroFallbackDramas = remember(dramaItems, heroVods) {
        if (heroVods.isNotEmpty()) emptyList()
        else dramaItems.filter { it.coverUrl.isNotEmpty() }.take(5)
    }
    val heroCount = if (heroVods.isNotEmpty()) heroVods.size else heroFallbackDramas.size
    var activeHeroIdx by remember(heroCount) { mutableIntStateOf(0) }
    val safeHeroIdx = if (heroCount > 0) activeHeroIdx.coerceIn(0, heroCount - 1) else 0

    // 直播分组筛选
    var selectedLiveGroup by remember { mutableStateOf("全部") }
    val allLiveChannels = remember(liveGroups) { liveGroups.flatMap { it.channels } }
    val displayLiveChannels = remember(liveGroups, selectedLiveGroup) {
        if (selectedLiveGroup == "全部") {
            allLiveChannels.take(18)
        } else {
            liveGroups.firstOrNull { it.name == selectedLiveGroup }?.channels?.take(18).orEmpty()
        }
    }

    // 观看进度快速索引表
    val historyMap = remember(watchHistory) { watchHistory.associateBy { it.key } }

    if (isLoading && vodItems.isEmpty() && dramaItems.isEmpty()) {
        TvLoadingView(message = "正在为您加载精选推荐...")
        return
    }

    if (errorMsg.isNotEmpty() && vodItems.isEmpty() && dramaItems.isEmpty()) {
        TvEmptyView(
            title = "加载推荐内容失败",
            description = errorMsg,
            actionLabel = "重新加载",
            onAction = onRetry
        )
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.BgCanvas),
        contentPadding = PaddingValues(start = 24.dp, end = 28.dp, top = 16.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // 1. 顶部栏：安全分类胶囊 + 搜索框 + 当前时间
        item(key = "top_bar") {
            HomeTopBar(
                categories = vodCategories.take(5),
                clockText = clockText,
                onSelectLive = onOpenLive,
                onSelectCategory = { cat -> onOpenLibrary(cat.id) },
                onSelectDrama = onOpenDrama,
                onOpenSearch = onOpenSearch
            )
        }

        // 2. Hero 巨幅沉浸式推荐区（影视优先，无影视时自动展示红果热门短剧）
        if (heroVods.isNotEmpty()) {
            item(key = "hero_banner") {
                val activeVod = heroVods[safeHeroIdx]
                val vodRecord = historyMap["vod:${activeVod.siteKey}:${activeVod.id}"]
                HeroSpotlightBanner(
                    heroVods = heroVods,
                    activeIndex = safeHeroIdx,
                    watchRecord = vodRecord,
                    onSelectHeroIndex = { idx -> activeHeroIdx = idx },
                    onPlayVod = onPlayVod,
                    onOpenLibrary = { onOpenLibrary(null) }
                )
            }
        } else if (heroFallbackDramas.isNotEmpty()) {
            item(key = "hero_banner_drama") {
                val fakeVods = remember(heroFallbackDramas) {
                    heroFallbackDramas.map { d ->
                        VodItem(
                            siteKey = "hg",
                            id = d.id,
                            title = d.title,
                            coverUrl = d.coverUrl,
                            remarks = d.statusText.ifEmpty { if (d.episodeCount > 0) "全 ${d.episodeCount} 集" else "" },
                            typeName = d.category.ifEmpty { "红果短剧" },
                            score = d.score,
                            content = d.abstractText
                        )
                    }
                }
                val activeDrama = heroFallbackDramas[safeHeroIdx]
                val dramaRec = historyMap["hg:${activeDrama.id}"]
                HeroSpotlightBanner(
                    heroVods = fakeVods,
                    activeIndex = safeHeroIdx,
                    watchRecord = dramaRec,
                    onSelectHeroIndex = { idx -> activeHeroIdx = idx },
                    onPlayVod = { clicked ->
                        heroFallbackDramas.firstOrNull { it.id == clicked.id }?.let(onPlayDrama)
                    },
                    onOpenLibrary = onOpenDrama
                )
            }
        }

        // 3. 「正在直播」横向频道卡片区
        item(key = "live_section") {
            Column {
                TvSectionHeader(
                    title = "正在直播",
                    actionLabel = if (allLiveChannels.isNotEmpty()) "全部频道" else "配置直播源",
                    onActionClick = onOpenLive,
                    trailingChips = if (liveGroups.isNotEmpty()) {
                        {
                            TvFilterChip(
                                label = "全部",
                                selected = selectedLiveGroup == "全部",
                                onClick = { selectedLiveGroup = "全部" }
                            )
                            liveGroups.take(4).forEach { grp ->
                                TvFilterChip(
                                    label = grp.name,
                                    selected = selectedLiveGroup == grp.name,
                                    onClick = { selectedLiveGroup = grp.name }
                                )
                            }
                        }
                    } else null
                )

                if (displayLiveChannels.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(vertical = 6.dp)
                    ) {
                        itemsIndexed(
                            items = displayLiveChannels,
                            key = { idx, it -> "${it.group}_${it.name}_$idx" }
                        ) { _, channel ->
                            TvLiveCard(
                                channel = channel,
                                isFavorite = liveFavorites.contains(channel.name),
                                onClick = { onPlayLive(channel, allLiveChannels) }
                            )
                        }
                    }
                } else {
                    LiveQuickSetupBanner(
                        onApplyDefault = {
                            val defaultPreset = LocalPrefs.PUBLIC_LIVE_PRESETS.first().second
                            onQuickApplyLivePreset(defaultPreset)
                        },
                        onOpenLiveSettings = onOpenLive
                    )
                }
            }
        }

        // 4. 「热播剧集与院线大片」横向海报行
        if (vodItems.isNotEmpty()) {
            item(key = "vod_row") {
                Column {
                    TvSectionHeader(
                        title = "热播剧集与院线大片",
                        actionLabel = "进入片库",
                        onActionClick = { onOpenLibrary(null) }
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        itemsIndexed(
                            items = vodItems.take(18),
                            key = { idx, it -> "${it.siteKey}_${it.id}_$idx" }
                        ) { _, vod ->
                            val sub = listOfNotNull(
                                vod.remarks.takeIf { it.isNotEmpty() },
                                vod.typeName.takeIf { it.isNotEmpty() },
                                vod.year.takeIf { it.isNotEmpty() },
                                vod.area.takeIf { it.isNotEmpty() }
                            ).take(2).joinToString(" · ")
                            TvPosterCard(
                                title = vod.title,
                                coverUrl = vod.coverUrl,
                                badgeText = vod.remarks.ifEmpty { vod.typeName },
                                scoreText = vod.score,
                                subtitleText = sub,
                                badgeAccentColor = if (vod.remarks.contains("更新") || vod.remarks.contains("4K")) {
                                    TvColors.AccentBlue
                                } else {
                                    Color(0xFF1E293B)
                                },
                                onClick = { onPlayVod(vod) }
                            )
                        }
                    }
                }
            }
        }

        // 5. 「红果热门短剧」横向海报行
        if (dramaItems.isNotEmpty()) {
            item(key = "drama_row") {
                Column {
                    TvSectionHeader(
                        title = "红果热门短剧",
                        actionLabel = "进入短剧",
                        onActionClick = onOpenDrama
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        itemsIndexed(
                            items = dramaItems.take(18),
                            key = { idx, it -> "hg_${it.id}_$idx" }
                        ) { _, drama ->
                            val badge = when {
                                drama.rankPosition in 1..10 -> "热播 TOP${drama.rankPosition}"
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
                    }
                }
            }
        }
    }
}

/**
 * 首页顶栏：左侧横向频道/分类胶囊 + 右侧可聚焦搜索入口 + 实时时钟。
 *
 * @param categories 真实安全影视分类
 * @param clockText 当前时间字符串（HH:mm）
 * @param onSelectLive 跳转电视直播回调
 * @param onSelectCategory 跳转指定影视分类回调
 * @param onSelectDrama 跳转红果短剧回调
 * @param onOpenSearch 打开聚合搜索回调
 */
@Composable
private fun HomeTopBar(
    categories: List<VodCategory>,
    clockText: String,
    onSelectLive: () -> Unit,
    onSelectCategory: (VodCategory) -> Unit,
    onSelectDrama: () -> Unit,
    onOpenSearch: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item(key = "cat_featured") {
                TvFilterChip(
                    label = "精选推荐",
                    selected = true,
                    onClick = {}
                )
            }
            item(key = "cat_live") {
                TvFilterChip(
                    label = "电视直播",
                    selected = false,
                    onClick = onSelectLive
                )
            }
            itemsIndexed(items = categories, key = { idx, cat -> "top_${cat.id}_$idx" }) { _, cat ->
                TvFilterChip(
                    label = cat.name,
                    selected = false,
                    onClick = { onSelectCategory(cat) }
                )
            }
            item(key = "cat_drama") {
                TvFilterChip(
                    label = "红果短剧",
                    selected = false,
                    onClick = onSelectDrama
                )
            }
        }

        Spacer(Modifier.width(16.dp))

        // 右上角圆角搜索框入口
        var searchFocused by remember { mutableStateOf(false) }
        val searchScale by animateFloatAsState(
            targetValue = if (searchFocused) 1.04f else 1f,
            label = "searchBarScale"
        )
        Row(
            modifier = Modifier
                .scale(searchScale)
                .width(210.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(if (searchFocused) TvColors.BgSurfaceElevated else TvColors.BgSurface.copy(alpha = 0.85f))
                .border(
                    width = if (searchFocused) 2.dp else 1.dp,
                    color = if (searchFocused) TvColors.BorderFocus else TvColors.BorderSubtle,
                    shape = RoundedCornerShape(20.dp)
                )
                .tvFocusableAction(onFocused = { searchFocused = it }, onClick = onOpenSearch)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = "搜索",
                tint = if (searchFocused) TvColors.AccentBlueGlow else TvColors.TextSecondary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "搜剧名、影片、频道...",
                color = if (searchFocused) TvColors.TextPrimary else TvColors.TextMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.width(16.dp))

        // 右上角实时系统时间
        Text(
            text = clockText,
            color = TvColors.TextPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/**
 * 巨幅 Hero 焦点推荐区（参考图顶部核心视觉区）：
 * 背景随焦点缩略图平滑 Crossfade 切换，叠加影院级双向渐暗遮罩，突出片名、元数据与操作按钮。
 *
 * @param heroVods 焦点推荐影片列表
 * @param activeIndex 当前展示的影片索引
 * @param watchRecord 当前影片的本机真实续播记录（无记录则为 null）
 * @param onSelectHeroIndex 切换焦点推荐索引回调
 * @param onPlayVod 点击播放当前影片回调
 * @param onOpenLibrary 点击进入片库回调
 */
@Composable
private fun HeroSpotlightBanner(
    heroVods: List<VodItem>,
    activeIndex: Int,
    watchRecord: WatchRecord?,
    onSelectHeroIndex: (Int) -> Unit,
    onPlayVod: (VodItem) -> Unit,
    onOpenLibrary: () -> Unit
) {
    val activeVod = heroVods[activeIndex]
    val containerShape = RoundedCornerShape(22.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(332.dp)
            .clip(containerShape)
            .background(TvColors.BgSurface)
            .border(1.dp, TvColors.BorderSubtle, containerShape)
    ) {
        // 沉浸式背景图 Crossfade
        Crossfade(
            targetState = activeVod.coverUrl,
            animationSpec = tween(durationMillis = 420),
            label = "heroBackdrop"
        ) { url ->
            AsyncImage(
                model = url,
                contentDescription = activeVod.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        // 左侧深邃渐变遮罩（确保大屏文字极高可读性）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to Color(0xF5080C14),
                        0.45f to Color(0xCC0A101C),
                        0.78f to Color(0x440A101C),
                        1.0f to Color(0x22080C14)
                    )
                )
        )

        // 底部柔和渐暗过渡
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color(0x33080C14),
                        0.60f to Color.Transparent,
                        1.0f to Color(0xE8080C14)
                    )
                )
        )

        // 左侧主信息区
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.58f)
                .padding(start = 28.dp, bottom = 26.dp, top = 24.dp),
            verticalArrangement = Arrangement.Bottom
        ) {
            // 真实标签行（仅渲染有值的真实字段）
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(TvColors.BadgeHotStart, TvColors.BadgeHotEnd)
                            )
                        )
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "精选推荐 #${activeIndex + 1}",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (activeVod.typeName.isNotEmpty()) {
                    MetaPill(text = activeVod.typeName)
                }
                if (activeVod.remarks.isNotEmpty()) {
                    MetaPill(text = activeVod.remarks)
                }
                if (activeVod.score.isNotEmpty() && activeVod.score != "0" && activeVod.score != "0.0") {
                    MetaPill(text = "评分 ${activeVod.score}", textColor = TvColors.BadgeGold)
                }
            }

            Spacer(Modifier.height(12.dp))

            Text(
                text = activeVod.title,
                color = TvColors.TextPrimary,
                fontSize = 34.sp,
                lineHeight = 40.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            val summaryLine = remember(activeVod) {
                activeVod.content.replace(Regex("<[^>]+>"), "").trim().ifEmpty {
                    listOfNotNull(
                        activeVod.year.takeIf { it.isNotEmpty() },
                        activeVod.area.takeIf { it.isNotEmpty() },
                        activeVod.actor.takeIf { it.isNotEmpty() }?.let { "主演：$it" },
                        activeVod.siteName.takeIf { it.isNotEmpty() }?.let { "来源：$it" }
                    ).joinToString(" · ")
                }
            }

            if (summaryLine.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = summaryLine,
                    color = TvColors.TextSecondary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(18.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val playLabel = if (watchRecord != null && watchRecord.episodeTitle.isNotEmpty()) {
                    "继续观看 · ${watchRecord.episodeTitle}"
                } else {
                    "立即播放"
                }
                TvActionButton(
                    label = playLabel,
                    icon = Icons.Rounded.PlayArrow,
                    primary = true,
                    onClick = { onPlayVod(activeVod) }
                )

                TvActionButton(
                    label = "进入片库",
                    icon = Icons.Rounded.VideoLibrary,
                    primary = false,
                    onClick = onOpenLibrary
                )

                if (watchRecord != null && watchRecord.durationMs > 0L && watchRecord.positionMs > 0L) {
                    val pct = ((watchRecord.positionMs * 100L) / watchRecord.durationMs).coerceIn(1L, 99L)
                    Text(
                        text = "已看 $pct%",
                        color = TvColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // 右下角焦点推荐缩略图切换条
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 24.dp, bottom = 22.dp),
            horizontalAlignment = Alignment.End
        ) {
            Text(
                text = "焦点推荐 · 按左右键切换",
                color = TvColors.TextSecondary.copy(alpha = 0.85f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                heroVods.forEachIndexed { idx, item ->
                    HeroThumbnailChip(
                        coverUrl = item.coverUrl,
                        title = item.title,
                        selected = idx == activeIndex,
                        onFocused = { isFocused ->
                            if (isFocused) onSelectHeroIndex(idx)
                        },
                        onClick = { onPlayVod(item) }
                    )
                }
            }
        }
    }
}

/**
 * Hero 区小号磨砂元数据胶囊。
 *
 * @param text 展示文本
 * @param textColor 文字颜色
 */
@Composable
private fun MetaPill(
    text: String,
    textColor: Color = TvColors.TextPrimary
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0x991E293B))
            .border(1.dp, TvColors.BorderSubtle, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

/**
 * Hero 右下角可聚焦迷你缩略图切换卡片。
 *
 * @param coverUrl 封面图地址
 * @param title 影片标题
 * @param selected 是否为当前选中项
 * @param onFocused 焦点变化回调
 * @param onClick 确认直接播放回调
 */
@Composable
private fun HeroThumbnailChip(
    coverUrl: String,
    title: String,
    selected: Boolean,
    onFocused: (Boolean) -> Unit,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.09f else 1f,
        label = "thumbScale"
    )
    val shape = RoundedCornerShape(10.dp)

    Box(
        modifier = Modifier
            .scale(scale)
            .width(96.dp)
            .height(56.dp)
            .clip(shape)
            .background(TvColors.BgSurface)
            .border(
                width = if (focused || selected) 2.dp else 1.dp,
                color = when {
                    focused -> Color.White
                    selected -> TvColors.BorderFocus
                    else -> TvColors.BorderSubtle
                },
                shape = shape
            )
            .tvFocusableAction(
                onFocused = {
                    focused = it
                    onFocused(it)
                },
                onClick = onClick
            )
    ) {
        AsyncImage(
            model = coverUrl,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    if (selected || focused) Color.Transparent else Color(0x55080C14)
                )
        )
    }
}

/**
 * 当用户尚未配置直播源时在首页「正在直播」区域展示的一键启用引导条。
 *
 * @param onApplyDefault 一键启用公开央视/卫视直播源回调
 * @param onOpenLiveSettings 前往直播设置回调
 */
@Composable
private fun LiveQuickSetupBanner(
    onApplyDefault: () -> Unit,
    onOpenLiveSettings: () -> Unit
) {
    Surface(
        color = TvColors.BgSurface.copy(alpha = 0.85f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, TvColors.BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.LiveTv,
                contentDescription = null,
                tint = TvColors.AccentCyan,
                modifier = Modifier.size(30.dp)
            )
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "尚未配置电视直播源",
                    color = TvColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "遥控器一键启用公开央视/卫视直播源，已自动过滤少儿不宜分组与频道",
                    color = TvColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
            Spacer(Modifier.width(16.dp))
            TvActionButton(
                label = "一键启用公开源",
                icon = Icons.Rounded.AutoAwesome,
                primary = true,
                onClick = onApplyDefault
            )
            Spacer(Modifier.width(10.dp))
            TvActionButton(
                label = "更多源设置",
                primary = false,
                onClick = onOpenLiveSettings
            )
        }
    }
}

/**
 * 格式化当前系统时间为 HH:mm 形式。
 *
 * @return 当前时间文本
 */
private fun formatCurrentTime(): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
