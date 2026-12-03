package com.mydramatv.android.ui.tv

import androidx.compose.foundation.BorderStroke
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
import coil.compose.AsyncImage
import com.mydramatv.android.data.*
import com.mydramatv.android.ui.components.CapsuleSearchBar
import com.mydramatv.android.ui.components.ElegantPillChip
import com.mydramatv.android.ui.theme.LocalAppColors
import kotlinx.coroutines.launch

/**
 * 影视点播页面：采用精致搜索胶囊、多站点与分类胶囊栏、3 列高质感 3:4 海报书架及美化详情选集抽屉。
 *
 * @param api 本地 Go 核心 API 客户端
 * @param onPlay 点击任意影片分集后的播放回调
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VodScreen(
    api: ApiClient,
    onPlay: (siteKey: String, flag: String, title: String, episodes: List<PlayableEpisode>, startIndex: Int) -> Unit
) {
    val scope = rememberCoroutineScope()
    val extColors = LocalAppColors.current

    var sites by remember { mutableStateOf<List<VodSite>>(emptyList()) }
    var activeSiteKey by remember { mutableStateOf("") }
    var categories by remember { mutableStateOf<List<VodCategory>>(emptyList()) }
    var activeCatId by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<VodItem>>(emptyList()) }

    var searchQuery by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }

    var detailTarget by remember { mutableStateOf<VodItem?>(null) }
    var vodDetail by remember { mutableStateOf<VodDetail?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var activeRouteIdx by remember { mutableIntStateOf(0) }

    // 首次进入拉取可用影视站点列表
    LaunchedEffect(Unit) {
        loading = true
        runCatching { api.tvSites() }
            .onSuccess { list ->
                sites = list
                if (activeSiteKey.isEmpty() && list.isNotEmpty()) {
                    activeSiteKey = list.first().key
                }
            }
            .onFailure { errorMsg = it.message ?: "获取站点失败" }
        loading = false
    }

    // 切换站点时加载首页推荐与分类（优先命中本地 5 分钟缓存实现秒开）
    LaunchedEffect(activeSiteKey, isSearching) {
        if (activeSiteKey.isEmpty() || isSearching) return@LaunchedEffect
        loading = true
        errorMsg = ""
        activeCatId = ""
        runCatching { api.tvHome(activeSiteKey) }
            .onSuccess { home ->
                categories = home.categories
                items = home.items
            }
            .onFailure { errorMsg = it.message ?: "当前站点加载超时，可点击上方切换其他站点" }
        loading = false
    }

    /**
     * 按当前选中的站点和分类拉取影片列表。
     *
     * @param tid 分类 ID
     */
    fun loadCategory(tid: String) {
        if (activeSiteKey.isEmpty()) return
        scope.launch {
            loading = true
            errorMsg = ""
            isSearching = false
            activeCatId = tid
            runCatching { api.tvCategory(activeSiteKey, tid, 1) }
                .onSuccess { items = it }
                .onFailure { errorMsg = it.message ?: "加载分类失败" }
            loading = false
        }
    }

    /**
     * 在所有健康影视站点中并发极速搜片（3.5 秒截断，按最快站点排序）。
     */
    fun doSearch() {
        val q = searchQuery.trim()
        if (q.isEmpty()) return
        scope.launch {
            loading = true
            errorMsg = ""
            isSearching = true
            runCatching { api.tvSearch(q) }
                .onSuccess { items = it }
                .onFailure { errorMsg = it.message ?: "搜片失败" }
            loading = false
        }
    }

    /**
     * 打开影片详情与线路选集底部抽屉。
     *
     * @param item 被点击的影片条目
     */
    fun openDetail(item: VodItem) {
        detailTarget = item
        vodDetail = null
        activeRouteIdx = 0
        detailLoading = true
        scope.launch {
            val siteKey = item.siteKey.ifEmpty { activeSiteKey }
            runCatching { api.tvDetail(siteKey, item.id) }
                .onSuccess { vodDetail = it }
                .onFailure { errorMsg = it.message ?: "加载影片详情失败" }
            detailLoading = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
    ) {
        CapsuleSearchBar(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = "全站极速搜电影 / 电视剧 / 动漫",
            onSearch = { doSearch() },
            onClear = {
                searchQuery = ""
                isSearching = false
            }
        )

        Spacer(Modifier.height(10.dp))

        if (isSearching) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (loading) "正在极速搜索..." else "找到 ${items.size} 条结果（最快片源优先）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        searchQuery = ""
                        isSearching = false
                    }
                ) {
                    Text("返回片库")
                }
            }
        } else {
            // 站点选择胶囊
            if (sites.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 8.dp)
                ) {
                    items(sites) { site ->
                        ElegantPillChip(
                            text = site.name,
                            selected = site.key == activeSiteKey,
                            onClick = { activeSiteKey = site.key }
                        )
                    }
                }
            }

            // 分类标签胶囊
            if (categories.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(bottom = 10.dp)
                ) {
                    items(categories) { cat ->
                        val selected = cat.id == activeCatId
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            } else {
                                Color.Transparent
                            },
                            modifier = Modifier.clickable { loadCategory(cat.id) }
                        ) {
                            Text(
                                text = cat.name,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }

        when {
            loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.5.dp)
                }
            }
            errorMsg.isNotEmpty() && items.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(text = errorMsg, color = MaterialTheme.colorScheme.error)
                }
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(bottom = 96.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(items, key = { idx, v -> "${idx}_${v.siteKey}_${v.id}" }) { _, vod ->
                        VodPosterCard(vod = vod, onClick = { openDetail(vod) })
                    }
                }
            }
        }
    }

    // 影片详情与多线路选集抽屉
    if (detailTarget != null) {
        ModalBottomSheet(
            onDismissRequest = { detailTarget = null },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            val detail = vodDetail
            val displayVod = detail?.vod ?: detailTarget!!
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, extColors.cardBorder),
                        modifier = Modifier
                            .width(74.dp)
                            .aspectRatio(0.74f)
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
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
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
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (displayVod.content.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = displayVod.content,
                                style = MaterialTheme.typography.bodySmall,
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
                        CircularProgressIndicator(strokeWidth = 2.5.dp)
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
                    Spacer(Modifier.height(12.dp))
                    val route = detail.routes.getOrNull(activeRouteIdx)
                    val eps = route?.episodes.orEmpty()
                    val playable = eps.map { ep ->
                        PlayableEpisode(id = ep.url, title = ep.name, rawUrl = ep.url)
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.heightIn(max = 280.dp)
                    ) {
                        itemsIndexed(playable) { idx, ep ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, extColors.cardBorder),
                                modifier = Modifier.clickable {
                                    val siteKey = detail.vod.siteKey.ifEmpty { activeSiteKey }
                                    val flag = route?.flag.orEmpty()
                                    detailTarget = null
                                    onPlay(siteKey, flag, detail.vod.title, playable, idx)
                                }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp, horizontal = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = ep.title.ifEmpty { "第${idx + 1}集" },
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        text = "该站点暂未返回可播放线路，请尝试切换其他站点。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/**
 * 影视点播 3:4 竖版高质感海报卡片。
 *
 * @param vod 单部影视作品数据
 * @param onClick 点击卡片回调
 */
@Composable
private fun VodPosterCard(
    vod: VodItem,
    onClick: () -> Unit
) {
    val extColors = LocalAppColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, extColors.cardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.74f)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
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
                            .height(42.dp)
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                                )
                            )
                    )
                    Text(
                        text = vod.remarks,
                        color = Color.White.copy(alpha = 0.94f),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = vod.title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (vod.siteName.isNotEmpty()) {
            Text(
                text = vod.siteName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
