package com.mydramatv.android.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mydramatv.android.data.DramaRankBoard
import com.mydramatv.android.data.DramaSeries
import com.mydramatv.android.data.LiveChannel
import com.mydramatv.android.data.LiveGroup
import com.mydramatv.android.data.VodCategory
import com.mydramatv.android.data.VodItem
import com.mydramatv.android.data.VodSite

/**
 * 精选首页轻量状态容器：在底部 Tab 切换时保留已加载的影视精选、安全分类、红果短剧与换一批偏移量，秒切不重刷。
 */
class HomeTabState {
    var activeSiteKey by mutableStateOf("")
    var vodCategories by mutableStateOf<List<VodCategory>>(emptyList())
    var vodItems by mutableStateOf<List<VodItem>>(emptyList())
    var dramaItems by mutableStateOf<List<DramaSeries>>(emptyList())
    var vodBatchOffset by mutableIntStateOf(0)
    var selectedLiveGroup by mutableStateOf("全部")
    var loaded by mutableStateOf(false)
    val listState: LazyListState = LazyListState()
}

/**
 * 短剧页轻量状态容器：在底部 Tab 切换时保留已加载列表、热搜词、榜单分支与滚动位置，避免重复请求浪费流量。
 */
class DramaTabState {
    var activeTab by mutableIntStateOf(0)
    var searchQuery by mutableStateOf("")
    var submittedQuery by mutableStateOf("")
    var items by mutableStateOf<List<DramaSeries>>(emptyList())
    var hotWords by mutableStateOf<List<String>>(emptyList())
    var rankBoards by mutableStateOf<List<DramaRankBoard>>(emptyList())
    var rankContentId by mutableStateOf("")
    var rankBoardId by mutableStateOf("")
    var cursor by mutableStateOf("")
    var hasMore by mutableStateOf(false)
    var loadedKey by mutableStateOf("")
    val gridState: LazyGridState = LazyGridState()
    val rankListState: LazyListState = LazyListState()
}

/**
 * 电视直播页轻量状态容器：保留已解析的频道分组与频道搜索词，切 Tab 秒开且离开页面仍即时断流省流量。
 */
class LiveTabState {
    var groups by mutableStateOf<List<LiveGroup>>(emptyList())
    var selectedGroupIdx by mutableIntStateOf(0)
    var loadedLiveUrl by mutableStateOf("")
    var searchQuery by mutableStateOf("")
    var pendingChannel by mutableStateOf<LiveChannel?>(null)
}

/**
 * 影视点播页轻量状态容器：保留当前站点、分类分页进度、搜索结果与滚动位置，切换 Tab 零延迟不重复联网。
 */
class VodTabState {
    var sites by mutableStateOf<List<VodSite>>(emptyList())
    var activeSiteKey by mutableStateOf("")
    var categories by mutableStateOf<List<VodCategory>>(emptyList())
    var activeCatId by mutableStateOf("")
    var pendingCatId by mutableStateOf("")
    var activeArea by mutableStateOf("")
    var items by mutableStateOf<List<VodItem>>(emptyList())
    var catPage by mutableIntStateOf(1)
    var catHasMore by mutableStateOf(false)
    var searchQuery by mutableStateOf("")
    var isSearching by mutableStateOf(false)
    var loadedHomeKey by mutableStateOf("")
    val catRowState: LazyListState = LazyListState()
    val gridState: LazyGridState = LazyGridState()
}
