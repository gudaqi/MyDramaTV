package com.mydramatv.android.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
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
import com.mydramatv.android.data.*
import kotlinx.coroutines.launch

/**
 * 影视点播页面，支持多站点切换、分类浏览、全站聚合搜片与详情选集。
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

    // 首次进入拉取可用影视站点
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

    // 切换站点时加载首页推荐与分类
    LaunchedEffect(activeSiteKey) {
        if (activeSiteKey.isEmpty() || isSearching) return@LaunchedEffect
        loading = true
        errorMsg = ""
        activeCatId = ""
        runCatching { api.tvHome(activeSiteKey) }
            .onSuccess { home ->
                categories = home.categories
                items = home.items
            }
            .onFailure { errorMsg = it.message ?: "加载影视首页失败" }
        loading = false
    }

    /**
     * 按当前选中的站点和分类拉取第一页影片。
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
     * 在所有可用影视站点中并发搜索影片。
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
     * 打开某部影片的详情选集抽屉。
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
            .padding(horizontal = 12.dp)
    ) {
        // 全站搜片输入框
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("全站搜索电影 / 电视剧 / 动漫") },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = "搜片") },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            searchQuery = ""
                            isSearching = false
                        }
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "清空")
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { doSearch() }),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
        )

        // 站点选择胶囊
        if (sites.isNotEmpty() && !isSearching) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 6.dp)
            ) {
                items(sites) { site ->
                    FilterChip(
                        selected = site.key == activeSiteKey,
                        onClick = { activeSiteKey = site.key },
                        label = { Text(site.name) }
                    )
                }
            }
        }

        // 分类胶囊
        if (categories.isNotEmpty() && !isSearching) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                items(categories) { cat ->
                    AssistChip(
                        onClick = { loadCategory(cat.id) },
                        label = { Text(cat.name) },
                        colors = if (cat.id == activeCatId) {
                            AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                labelColor = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            AssistChipDefaults.assistChipColors()
                        }
                    )
                }
            }
        }

        when {
            loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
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
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(items) { vod ->
                        VodPosterCard(vod = vod, onClick = { openDetail(vod) })
                    }
                }
            }
        }
    }

    // 影片详情与选集底部抽屉
    if (detailTarget != null) {
        ModalBottomSheet(onDismissRequest = { detailTarget = null }) {
            val detail = vodDetail
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = detail?.vod?.title?.ifEmpty { detailTarget?.title.orEmpty() } ?: detailTarget?.title.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                if (detailLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                } else if (detail != null) {
                    if (detail.vod.content.isNotEmpty()) {
                        Text(
                            text = detail.vod.content,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(10.dp))
                    }

                    if (detail.routes.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(detail.routes.indices.toList()) { idx ->
                                FilterChip(
                                    selected = idx == activeRouteIdx,
                                    onClick = { activeRouteIdx = idx },
                                    label = { Text(detail.routes[idx].flag) }
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        val route = detail.routes.getOrNull(activeRouteIdx)
                        val eps = route?.episodes.orEmpty()
                        val playable = eps.map { ep ->
                            PlayableEpisode(id = ep.url, title = ep.name, rawUrl = ep.url)
                        }
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(4),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.heightIn(max = 300.dp)
                        ) {
                            itemsIndexed(playable) { idx, ep ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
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
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/**
 * 影视点播 3:4 竖版海报卡片。
 *
 * @param vod 单部影视作品数据
 * @param onClick 点击卡片回调
 */
@Composable
private fun VodPosterCard(
    vod: VodItem,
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
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                            )
                        )
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = vod.remarks,
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = vod.title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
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
