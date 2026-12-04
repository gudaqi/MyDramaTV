package com.mydramatv.android.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mydramatv.android.data.*
import com.mydramatv.android.ui.VodTabState
import com.mydramatv.android.ui.components.ElegantPillChip
import com.mydramatv.android.ui.components.HomeSearchTopBar
import com.mydramatv.android.ui.components.UnderlineTabItem
import com.mydramatv.android.ui.theme.LocalAppColors
import kotlinx.coroutines.launch

/**
 * 影视点播页面：B站式单行融合搜索顶栏 + 站点下划线 Tab + 轻量分类小标签 + 3 列白底实体海报卡，
 * 支持切换底部 Tab 零延迟保活与详情抽屉续播高亮。
 *
 * @param api 本地 Go 核心 API 客户端
 * @param prefs 本地偏好管理器（读取本机续播记录）
 * @param state 跨 Tab 保活的影视页面状态容器
 * @param darkTheme 当前是否为深色模式
 * @param onToggleTheme 切换日夜模式回调
 * @param onOpenSettings 打开设置页回调
 * @param onPlay 点击任意影片分集后的播放回调
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VodScreen(
    api: ApiClient,
    prefs: LocalPrefs,
    state: VodTabState,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit,
    onPlay: (
        siteKey: String,
        vodId: String,
        flag: String,
        title: String,
        meta: String,
        desc: String,
        episodes: List<PlayableEpisode>,
        startIndex: Int
    ) -> Unit
) {
    val scope = rememberCoroutineScope()
    val ext = LocalAppColors.current

    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }

    var detailTarget by remember { mutableStateOf<VodItem?>(null) }
    var vodDetail by remember { mutableStateOf<VodDetail?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var activeRouteIdx by remember { mutableIntStateOf(0) }

    // 仅当尚未获取站点时拉取一次站点列表
    LaunchedEffect(Unit) {
        if (state.sites.isEmpty()) {
            loading = true
            runCatching { api.tvSites() }
                .onSuccess { list ->
                    state.sites = list
                    if (state.activeSiteKey.isEmpty() && list.isNotEmpty()) {
                        state.activeSiteKey = list.first().key
                    }
                }
                .onFailure { errorMsg = it.message ?: "获取站点失败" }
            loading = false
        }
    }

    // 仅在站点变化且未缓存当前站点首页时拉取，切回 Tab 零流量秒开
    LaunchedEffect(state.activeSiteKey, state.isSearching) {
        if (state.activeSiteKey.isEmpty() || state.isSearching) return@LaunchedEffect
        val homeKey = "${state.activeSiteKey}|home"
        if (state.loadedHomeKey == homeKey && state.items.isNotEmpty() && state.activeCatId.isEmpty()) {
            return@LaunchedEffect
        }
        if (state.activeCatId.isNotEmpty() && state.loadedHomeKey.startsWith("${state.activeSiteKey}|")) {
            return@LaunchedEffect
        }
        loading = true
        errorMsg = ""
        state.activeCatId = ""
        runCatching { api.tvHome(state.activeSiteKey) }
            .onSuccess { home ->
                state.categories = home.categories
                state.items = home.items
                state.loadedHomeKey = homeKey
            }
            .onFailure { errorMsg = it.message ?: "当前站点加载超时，可切换上方其他站点" }
        loading = false
    }

    /**
     * 按当前选中站点与分类加载影片列表。
     *
     * @param tid 分类 ID
     */
    fun loadCategory(tid: String) {
        if (state.activeSiteKey.isEmpty()) return
        scope.launch {
            loading = true
            errorMsg = ""
            state.isSearching = false
            state.activeCatId = tid
            runCatching { api.tvCategory(state.activeSiteKey, tid, 1) }
                .onSuccess {
                    state.items = it
                    state.loadedHomeKey = "${state.activeSiteKey}|cat:$tid"
                }
                .onFailure { errorMsg = it.message ?: "加载分类失败" }
            loading = false
        }
    }

    /**
     * 在全部健康站点中并发极速搜片（3.5 秒截断，最快站点优先）。
     */
    fun doSearch() {
        val q = state.searchQuery.trim()
        if (q.isEmpty()) return
        scope.launch {
            loading = true
            errorMsg = ""
            state.isSearching = true
            runCatching { api.tvSearch(q) }
                .onSuccess { state.items = it }
                .onFailure { errorMsg = it.message ?: "搜片失败" }
            loading = false
        }
    }

    /**
     * 打开影片详情与多线路选集底部抽屉。
     *
     * @param item 被点击的影片条目
     */
    fun openDetail(item: VodItem) {
        detailTarget = item
        vodDetail = null
        activeRouteIdx = 0
        detailLoading = true
        scope.launch {
            val siteKey = item.siteKey.ifEmpty { state.activeSiteKey }
            runCatching { api.tvDetail(siteKey, item.id) }
                .onSuccess { vodDetail = it }
                .onFailure { errorMsg = it.message ?: "加载影片详情失败" }
            detailLoading = false
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // B站首页式单行融合搜索顶栏
        HomeSearchTopBar(
            searchValue = state.searchQuery,
            onSearchValueChange = { state.searchQuery = it },
            placeholder = "全站极速搜电影、电视剧、动漫",
            onSearch = { doSearch() },
            onClear = {
                state.searchQuery = ""
                state.isSearching = false
                state.loadedHomeKey = ""
            },
            darkTheme = darkTheme,
            onToggleTheme = onToggleTheme,
            onOpenSettings = onOpenSettings
        )

        // 紧贴顶栏的站点 Tab 与轻柔分类小标签
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(ext.barBg)
        ) {
            if (state.isSearching) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (loading) "正在极速搜索..." else "找到 ${state.items.size} 条结果（最快片源优先）",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            state.searchQuery = ""
                            state.isSearching = false
                            state.loadedHomeKey = ""
                        }
                    ) {
                        Text("返回片库", color = ext.accent, fontSize = 13.sp)
                    }
                }
            } else {
                if (state.sites.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        items(state.sites) { site ->
                            UnderlineTabItem(
                                text = site.name,
                                selected = site.key == state.activeSiteKey,
                                onClick = {
                                    if (state.activeSiteKey != site.key) {
                                        state.activeSiteKey = site.key
                                        state.activeCatId = ""
                                        state.loadedHomeKey = ""
                                    }
                                }
                            )
                        }
                    }
                }
                if (state.categories.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 8.dp)
                    ) {
                        items(state.categories) { cat ->
                            ElegantPillChip(
                                text = cat.name,
                                selected = cat.id == state.activeCatId,
                                onClick = { loadCategory(cat.id) }
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = ext.divider)
        }

        // 浅灰画布 + 3 列纯白实体卡片
        when {
            loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.5.dp, color = ext.accent)
                }
            }
            errorMsg.isNotEmpty() && state.items.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(text = errorMsg, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                }
            }
            else -> {
                LazyVerticalGrid(
                    state = state.gridState,
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(state.items, key = { idx, v -> "${idx}_${v.siteKey}_${v.id}" }) { _, vod ->
                        VodPosterCard(vod = vod, onClick = { openDetail(vod) })
                    }
                }
            }
        }
    }

    // 影片详情与多线路选集抽屉（含本机续播高亮）
    if (detailTarget != null) {
        ModalBottomSheet(
            onDismissRequest = { detailTarget = null },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            val detail = vodDetail
            val displayVod = detail?.vod ?: detailTarget!!
            val targetSiteKey = displayVod.siteKey.ifEmpty { state.activeSiteKey }
            val watchRecord = remember(targetSiteKey, displayVod.id) {
                prefs.getWatchProgress("vod:${targetSiteKey}:${displayVod.id}")
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        modifier = Modifier
                            .width(72.dp)
                            .aspectRatio(0.75f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(ext.inputBg)
                    ) {
                        if (displayVod.coverUrl.isNotEmpty()) {
                            AsyncImage(
                                model = displayVod.coverUrl,
                                contentDescription = displayVod.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayVod.title,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(4.dp))
                        val meta = listOfNotNull(
                            displayVod.year.takeIf { it.isNotEmpty() },
                            displayVod.area.takeIf { it.isNotEmpty() },
                            displayVod.remarks.takeIf { it.isNotEmpty() }
                        ).joinToString(" · ")
                        if (meta.isNotEmpty()) {
                            Text(
                                text = meta,
                                fontSize = 12.sp,
                                color = ext.accent
                            )
                        }
                        if (displayVod.content.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = displayVod.content,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                if (detailLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.5.dp, color = ext.accent)
                    }
                } else if (detail != null && detail.routes.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(detail.routes.indices.toList()) { idx ->
                            ElegantPillChip(
                                text = detail.routes[idx].flag,
                                selected = idx == activeRouteIdx,
                                onClick = { activeRouteIdx = idx }
                            )
                        }
                    }

                    val route = detail.routes.getOrNull(activeRouteIdx)
                    val eps = route?.episodes.orEmpty()
                    val playable = eps.map { ep ->
                        PlayableEpisode(id = ep.url, title = ep.name, rawUrl = ep.url)
                    }
                    val resumeIdx = watchRecord?.episodeIndex?.takeIf { it in playable.indices }

                    val vodMeta = listOfNotNull(
                        displayVod.year.takeIf { it.isNotEmpty() },
                        displayVod.area.takeIf { it.isNotEmpty() },
                        displayVod.remarks.takeIf { it.isNotEmpty() }
                    ).joinToString(" · ")

                    if (resumeIdx != null) {
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = {
                                val flag = route?.flag.orEmpty()
                                detailTarget = null
                                onPlay(
                                    targetSiteKey,
                                    displayVod.id,
                                    flag,
                                    detail.vod.title,
                                    vodMeta,
                                    displayVod.content,
                                    playable,
                                    resumeIdx
                                )
                            },
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ext.accent),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            val epLabel = playable[resumeIdx].title.ifEmpty { "第${resumeIdx + 1}集" }
                            Text("继续看 · $epLabel", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.heightIn(max = 280.dp)
                    ) {
                        itemsIndexed(playable) { idx, ep ->
                            val isLast = resumeIdx == idx
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isLast) ext.softAccentBg else ext.inputBg)
                                    .clickable {
                                        val flag = route?.flag.orEmpty()
                                        detailTarget = null
                                        onPlay(
                                            targetSiteKey,
                                            displayVod.id,
                                            flag,
                                            detail.vod.title,
                                            vodMeta,
                                            displayVod.content,
                                            playable,
                                            idx
                                        )
                                    }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = ep.title.ifEmpty { "第${idx + 1}集" },
                                    fontSize = 12.sp,
                                    fontWeight = if (isLast) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isLast) ext.accent else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = "该站点暂未返回可播放线路，请切换其他站点。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/**
 * 哔哩哔哩同款白底实体影视海报卡片。
 *
 * @param vod 单部影视作品数据
 * @param onClick 点击卡片回调
 */
@Composable
private fun VodPosterCard(
    vod: VodItem,
    onClick: () -> Unit
) {
    val ext = LocalAppColors.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.75f)
                    .background(ext.inputBg)
            ) {
                if (vod.coverUrl.isNotEmpty()) {
                    AsyncImage(
                        model = vod.coverUrl,
                        contentDescription = vod.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (vod.remarks.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f))
                                )
                            )
                    )
                    Text(
                        text = vod.remarks,
                        color = Color.White,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 7.dp, vertical = 7.dp)
            ) {
                Text(
                    text = vod.title,
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (vod.siteName.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = vod.siteName,
                        fontSize = 10.5.sp,
                        color = ext.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
