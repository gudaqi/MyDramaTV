package com.mydramatv.tv.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mydramatv.tv.data.*
import com.mydramatv.tv.ui.components.*
import com.mydramatv.tv.ui.theme.TvColors
import kotlinx.coroutines.launch

/**
 * TV 大屏影视点播片库页：
 * 支持多影视站点切换、已过滤少儿不宜的安全分类筛选、6 列大屏海报网格及触底自动翻页加载。
 *
 * @param apiClient 本地 Go 核心服务 API 客户端
 * @param sites 当前已加载的所有安全影视站点列表
 * @param activeSiteKey 当前选中的站点 Key
 * @param initialCategoryId 从首页跳入时可选指定的分类 ID
 * @param onSelectSite 切换影视站点回调
 * @param onPlayVod 点击某部影片进入全屏播放回调
 */
@Composable
fun TvLibraryScreen(
    apiClient: ApiClient,
    sites: List<VodSite>,
    activeSiteKey: String,
    initialCategoryId: String? = null,
    onSelectSite: (String) -> Unit,
    onPlayVod: (VodItem) -> Unit
) {
    val scope = rememberCoroutineScope()
    var categories by remember { mutableStateOf<List<VodCategory>>(emptyList()) }
    var selectedCatId by remember(activeSiteKey, initialCategoryId) {
        mutableStateOf(initialCategoryId.orEmpty())
    }
    var selectedArea by remember(activeSiteKey) { mutableStateOf("") }
    var items by remember { mutableStateOf<List<VodItem>>(emptyList()) }
    val catRowState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    var page by remember { mutableIntStateOf(1) }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }

    /**
     * 加载指定站点首页推荐及安全分类列表。
     */
    fun loadSiteHome(siteKey: String, preferredCatId: String) {
        if (siteKey.isEmpty()) return
        scope.launch {
            loading = true
            errorMsg = ""
            selectedArea = ""
            runCatching { catRowState.scrollToItem(0) }
            runCatching { gridState.scrollToItem(0) }
            runCatching {
                apiClient.tvHome(siteKey)
            }.onSuccess { home ->
                categories = home.categories
                val matchedCat = preferredCatId.takeIf { id ->
                    id.isNotEmpty() && home.categories.any { it.id == id }
                }
                if (matchedCat != null) {
                    selectedCatId = matchedCat
                    val catPage = apiClient.tvCategory(siteKey, matchedCat, 1)
                    items = catPage.items
                    page = catPage.page
                    hasMore = catPage.hasMore
                } else {
                    selectedCatId = ""
                    items = home.items
                    page = 1
                    hasMore = false
                }
            }.onFailure { err ->
                errorMsg = err.message ?: "片库加载失败，请切换其他片源站点"
                items = emptyList()
            }
            loading = false
        }
    }

    /**
     * 切换到某个安全分类并加载第一页。
     */
    fun selectCategory(catId: String) {
        if (activeSiteKey.isEmpty()) return
        selectedCatId = catId
        selectedArea = ""
        if (catId.isEmpty()) {
            loadSiteHome(activeSiteKey, "")
            return
        }
        scope.launch {
            loading = true
            errorMsg = ""
            selectedArea = ""
            runCatching { catRowState.scrollToItem(0) }
            runCatching { gridState.scrollToItem(0) }
            runCatching {
                apiClient.tvCategory(activeSiteKey, catId, 1)
            }.onSuccess { res ->
                items = res.items
                page = res.page
                hasMore = res.hasMore
            }.onFailure { err ->
                errorMsg = err.message ?: "分类加载失败"
                items = emptyList()
            }
            loading = false
        }
    }

    /**
     * 触底自动加载下一页影片。
     */
    fun loadNextPage() {
        if (loadingMore || !hasMore || selectedCatId.isEmpty() || activeSiteKey.isEmpty()) return
        scope.launch {
            loadingMore = true
            val nextPage = page + 1
            runCatching {
                apiClient.tvCategory(activeSiteKey, selectedCatId, nextPage)
            }.onSuccess { res ->
                val existingIds = items.map { it.id }.toHashSet()
                val appended = res.items.filterNot { existingIds.contains(it.id) }
                items = items + appended
                page = res.page
                hasMore = res.hasMore && appended.isNotEmpty()
            }
            loadingMore = false
        }
    }

    LaunchedEffect(activeSiteKey, initialCategoryId) {
        if (activeSiteKey.isNotEmpty()) {
            loadSiteHome(activeSiteKey, initialCategoryId.orEmpty())
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.BgCanvas)
            .padding(start = 24.dp, end = 28.dp, top = 18.dp, bottom = 12.dp)
    ) {
        // 标题与站点切换行
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "影视片库",
                color = TvColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = "已开启家庭安全过滤",
                color = TvColors.BadgeGreen,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.width(18.dp))
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(items = sites, key = { idx, site -> "${site.key}_$idx" }) { _, site ->
                    TvFilterChip(
                        label = site.name,
                        selected = site.key == activeSiteKey,
                        onClick = { onSelectSite(site.key) }
                    )
                }
            }
        }

        // 安全分类筛选行（切站点自动滚回最左）
        if (categories.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            LazyRow(
                state = catRowState,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                item(key = "cat_all") {
                    TvFilterChip(
                        label = "站内推荐",
                        selected = selectedCatId.isEmpty(),
                        onClick = { selectCategory("") }
                    )
                }
                itemsIndexed(items = categories, key = { idx, cat -> "lib_cat_${cat.id}_$idx" }) { _, cat ->
                    TvFilterChip(
                        label = cat.name,
                        selected = selectedCatId == cat.id,
                        onClick = { selectCategory(cat.id) }
                    )
                }
            }
        }

        // 真实地区/国家筛选行（由当前片单真实 area 字段提取）
        val availableAreas = remember(items) { extractTvVodAreas(items) }
        val displayItems = remember(items, selectedArea) {
            if (selectedArea.isEmpty()) items
            else items.filter { normalizeTvVodArea(it.area) == selectedArea }
        }
        if (availableAreas.size >= 2) {
            Spacer(Modifier.height(8.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                item(key = "tv_area_all") {
                    TvFilterChip(
                        label = "全部地区",
                        selected = selectedArea.isEmpty(),
                        onClick = { selectedArea = "" }
                    )
                }
                itemsIndexed(items = availableAreas, key = { idx, a -> "tv_area_${a}_$idx" }) { _, area ->
                    TvFilterChip(
                        label = area,
                        selected = selectedArea == area,
                        onClick = { selectedArea = area }
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        when {
            loading -> TvLoadingView(message = "正在加载片库内容...")
            errorMsg.isNotEmpty() && items.isEmpty() -> TvEmptyView(
                title = "当前站点暂时不可用",
                description = errorMsg,
                actionLabel = "重试加载",
                onAction = { loadSiteHome(activeSiteKey, selectedCatId) }
            )
            items.isEmpty() -> TvEmptyView(
                title = "该分类暂无可展示内容",
                description = "可尝试切换其他安全分类或上方片源站点"
            )
            else -> {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = 152.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    gridItemsIndexed(
                        items = displayItems,
                        key = { idx, vod -> "${vod.siteKey}_${vod.id}_$idx" }
                    ) { index, vod ->
                        // 浏览到倒数第 10 张卡片时自动触发下一页加载
                        if (hasMore && !loadingMore && index >= items.size - 10) {
                            LaunchedEffect(items.size) { loadNextPage() }
                        }
                        val sub = listOfNotNull(
                            vod.year.takeIf { it.isNotEmpty() },
                            vod.area.takeIf { it.isNotEmpty() },
                            vod.typeName.takeIf { it.isNotEmpty() }
                        ).take(2).joinToString(" · ")
                        TvPosterCard(
                            title = vod.title,
                            coverUrl = vod.coverUrl,
                            badgeText = vod.remarks,
                            scoreText = vod.score,
                            subtitleText = sub,
                            badgeAccentColor = if (vod.remarks.contains("更新")) TvColors.AccentBlue else Color(0xFF1E293B),
                            onClick = { onPlayVod(vod) }
                        )
                    }

                    if (loadingMore) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "正在加载更多影片...",
                                    color = TvColors.TextSecondary,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 将 TV 端影片原始地区字段归一化为简洁国家/地区名。
 *
 * @param raw 原始 area 字段
 * @return 归一化后的国家/地区短名
 */
private fun normalizeTvVodArea(raw: String): String {
    val first = raw.split(",", "，", "/", " ", "　").firstOrNull()?.trim().orEmpty()
    if (first.isEmpty() || first == "未知" || first == "其他" || first == "其它") return ""
    return when {
        first.contains("大陆") || first == "内地" || first == "中国" || first == "国产" -> "大陆"
        first.contains("香港") || first == "港台" -> "香港"
        first.contains("台湾") -> "台湾"
        first.contains("美国") || first == "欧美" -> "美国"
        first.contains("韩国") -> "韩国"
        first.contains("日本") -> "日本"
        first.contains("英国") -> "英国"
        first.contains("泰国") -> "泰国"
        first.contains("法国") -> "法国"
        first.contains("印度") -> "印度"
        else -> first
    }
}

/**
 * 从当前片单中提取出现过的真实国家/地区筛选标签（按频次降序）。
 *
 * @param items 当前片单列表
 * @return 国家/地区标签列表
 */
private fun extractTvVodAreas(items: List<VodItem>): List<String> {
    val counts = linkedMapOf<String, Int>()
    items.forEach { item ->
        val area = normalizeTvVodArea(item.area)
        if (area.isNotEmpty()) {
            counts[area] = (counts[area] ?: 0) + 1
        }
    }
    return counts.entries.sortedByDescending { it.value }.map { it.key }.take(12)
}
