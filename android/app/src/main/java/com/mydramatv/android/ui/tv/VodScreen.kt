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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mydramatv.android.data.ApiClient
import com.mydramatv.android.data.VodItem
import com.mydramatv.android.ui.VodTabState
import com.mydramatv.android.ui.components.ElegantPillChip
import com.mydramatv.android.ui.components.HomeSearchTopBar
import com.mydramatv.android.ui.components.UnderlineTabItem
import com.mydramatv.android.ui.theme.LocalAppColors
import kotlinx.coroutines.launch

/**
 * 影视点播片库页：B站式单行融合搜索顶栏 + 站点下划线 Tab + 轻量分类小标签 + 3 列白底实体海报卡。
 * 点击任意影视海报直接进入一站式 B站风影视播放详情页（无多余中间弹窗抽屉），并支持切 Tab 零延迟保活。
 *
 * @param api 本地 Go 核心 API 客户端
 * @param state 跨 Tab 保活的影视页面状态容器
 * @param darkTheme 当前是否为深色模式
 * @param onToggleTheme 切换日夜模式回调
 * @param onOpenSettings 打开设置页回调
 * @param onSelectVod 点击任意影片海报回调，携带影片对象与当前激活站点 Key
 */
@Composable
fun VodScreen(
    api: ApiClient,
    state: VodTabState,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectVod: (vod: VodItem, activeSiteKey: String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val ext = LocalAppColors.current

    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }

    // 首次进入拉取可用影视站点列表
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

    // 仅在站点变化且未缓存当前站点首页时拉取，切回 Tab 秒开不浪费流量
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
                        VodPosterCard(
                            vod = vod,
                            onClick = { onSelectVod(vod, state.activeSiteKey) }
                        )
                    }
                }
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
