package com.mydramatv.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mydramatv.android.data.ApiClient
import com.mydramatv.android.data.AppMode
import com.mydramatv.android.data.DramaSeries
import com.mydramatv.android.data.LocalPrefs
import com.mydramatv.android.data.VodItem
import com.mydramatv.android.ui.drama.DramaScreen
import com.mydramatv.android.ui.drama.ShortDramaPlayerScreen
import com.mydramatv.android.ui.settings.SettingsScreen
import com.mydramatv.android.ui.theme.LocalAppColors
import com.mydramatv.android.ui.theme.MyDramaTVTheme
import com.mydramatv.android.ui.tv.LiveTvScreen
import com.mydramatv.android.ui.tv.VodPlayerScreen
import com.mydramatv.android.ui.tv.VodScreen

/**
 * 应用根视图控制器：
 * - 统一管理底部 3 个业务模式 Tab 的轻量状态容器（切 Tab 秒切零重刷、切换离开直播页立即停播断流）
 * - 协调全屏沉浸短剧刷剧页、横版影视播放页与设置页面路由及历史记录实时刷新
 *
 * @param baseUrl 本地 Go 媒体核心监听地址（如 http://127.0.0.1:xxxx）
 */
@Composable
fun AppRoot(baseUrl: String) {
    val context = LocalContext.current
    val prefs = remember(context) { LocalPrefs(context) }
    val api = remember(baseUrl) { ApiClient(baseUrl) }

    var darkTheme by remember { mutableStateOf(prefs.isDarkTheme()) }
    var currentMode by remember { mutableStateOf(AppMode.DRAMA) }
    var liveUrl by remember {
        mutableStateOf(
            prefs.getLiveUrl().ifEmpty { LocalPrefs.PUBLIC_LIVE_PRESETS.first().second }
        )
    }
    var vodSubUrl by remember { mutableStateOf(prefs.getVodSubUrl()) }
    var liveFullscreen by remember { mutableStateOf(false) }

    var activeDrama by remember { mutableStateOf<DramaSeries?>(null) }
    var activeVod by remember { mutableStateOf<Pair<VodItem, String>?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var historyRefreshTick by remember { mutableIntStateOf(0) }

    val dramaState = remember { DramaTabState() }
    val liveState = remember { LiveTabState() }
    val vodState = remember { VodTabState() }

    val onToggleTheme: () -> Unit = {
        val next = !darkTheme
        darkTheme = next
        prefs.setDarkTheme(next)
    }

    // 首次进入若存在自定义 TVBox 订阅，则异步通知 Go 核心加载
    LaunchedEffect(api, vodSubUrl) {
        if (vodSubUrl.isNotEmpty()) {
            runCatching { api.tvLoadConfig(vodSubUrl) }
        }
    }

    // 系统返回键分层接管
    BackHandler(enabled = showSettings || activeDrama != null || activeVod != null) {
        when {
            showSettings -> {
                showSettings = false
                historyRefreshTick++
            }
            activeDrama != null -> {
                activeDrama = null
                historyRefreshTick++
            }
            activeVod != null -> {
                activeVod = null
                historyRefreshTick++
            }
        }
    }

    val darkSystemBars = darkTheme || activeDrama != null || liveFullscreen
    MyDramaTVTheme(
        darkTheme = darkTheme,
        mode = currentMode,
        darkSystemBars = darkSystemBars
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            when {
                activeDrama != null -> {
                    ShortDramaPlayerScreen(
                        api = api,
                        prefs = prefs,
                        initialSeries = activeDrama!!,
                        onBack = {
                            activeDrama = null
                            historyRefreshTick++
                        }
                    )
                }

                activeVod != null -> {
                    val (vodItem, fallbackSite) = activeVod!!
                    VodPlayerScreen(
                        api = api,
                        prefs = prefs,
                        initialVod = vodItem,
                        fallbackSiteKey = fallbackSite,
                        onBack = {
                            activeVod = null
                            historyRefreshTick++
                        }
                    )
                }

                showSettings -> {
                    SettingsScreen(
                        api = api,
                        prefs = prefs,
                        darkTheme = darkTheme,
                        liveUrl = liveUrl,
                        vodSubUrl = vodSubUrl,
                        onToggleTheme = onToggleTheme,
                        onSaveLiveUrl = { newUrl ->
                            liveUrl = newUrl
                            prefs.setLiveUrl(newUrl)
                            liveState.loadedLiveUrl = ""
                        },
                        onSaveVodSubUrl = { newUrl ->
                            vodSubUrl = newUrl
                            prefs.setVodSubUrl(newUrl)
                        },
                        onVodConfigReloaded = {
                            vodState.sites = emptyList()
                            vodState.activeSiteKey = ""
                            vodState.loadedHomeKey = ""
                            vodState.items = emptyList()
                        },
                        onBack = {
                            showSettings = false
                            historyRefreshTick++
                        }
                    )
                }

                else -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            Crossfade(targetState = currentMode, label = "mode_switch") { mode ->
                                when (mode) {
                                    AppMode.DRAMA -> {
                                        DramaScreen(
                                            api = api,
                                            prefs = prefs,
                                            state = dramaState,
                                            darkTheme = darkTheme,
                                            refreshVersion = historyRefreshTick,
                                            onToggleTheme = onToggleTheme,
                                            onOpenSettings = { showSettings = true },
                                            onSelectSeries = { activeDrama = it }
                                        )
                                    }

                                    AppMode.LIVE_TV -> {
                                        LiveTvScreen(
                                            api = api,
                                            prefs = prefs,
                                            state = liveState,
                                            liveUrl = liveUrl,
                                            darkTheme = darkTheme,
                                            onToggleTheme = onToggleTheme,
                                            onOpenSettings = { showSettings = true },
                                            onSaveLiveUrl = { newUrl ->
                                                liveUrl = newUrl
                                                prefs.setLiveUrl(newUrl)
                                                liveState.loadedLiveUrl = ""
                                            },
                                            onFullscreenChange = { liveFullscreen = it }
                                        )
                                    }

                                    AppMode.VOD -> {
                                        VodScreen(
                                            api = api,
                                            prefs = prefs,
                                            state = vodState,
                                            darkTheme = darkTheme,
                                            refreshVersion = historyRefreshTick,
                                            onToggleTheme = onToggleTheme,
                                            onOpenSettings = { showSettings = true },
                                            onSelectVod = { vod, siteKey -> activeVod = vod to siteKey },
                                            onResumeVod = { rec ->
                                                val parts = rec.key.removePrefix("vod:").split(":", limit = 2)
                                                val siteKey = rec.siteKey.ifEmpty { parts.getOrNull(0).orEmpty() }
                                                val vodId = rec.vodId.ifEmpty { parts.getOrNull(1).orEmpty() }
                                                if (vodId.isNotEmpty()) {
                                                    activeVod = VodItem(
                                                        siteKey = siteKey,
                                                        id = vodId,
                                                        title = rec.title,
                                                        coverUrl = rec.coverUrl
                                                    ) to siteKey
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        if (!liveFullscreen) {
                            NativeBottomNavBar(
                                currentMode = currentMode,
                                onSelectMode = { currentMode = it }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 原生底部三栏胶囊指示器导航栏（红果短剧 / 电视直播 / 影视点播）。
 *
 * @param currentMode 当前选中的业务模式
 * @param onSelectMode 切换业务模式回调
 */
@Composable
private fun NativeBottomNavBar(
    currentMode: AppMode,
    onSelectMode: (AppMode) -> Unit
) {
    val ext = LocalAppColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ext.barBg)
    ) {
        HorizontalDivider(color = ext.divider, thickness = 0.5.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppMode.entries.forEach { mode ->
                val selected = currentMode == mode
                val icon = when (mode) {
                    AppMode.DRAMA -> Icons.Default.PlayCircle
                    AppMode.LIVE_TV -> Icons.Default.LiveTv
                    AppMode.VOD -> Icons.Default.Movie
                }
                val label = when (mode) {
                    AppMode.DRAMA -> "短剧"
                    AppMode.LIVE_TV -> "直播"
                    AppMode.VOD -> "影视"
                }
                val tint = if (selected) ext.accent else MaterialTheme.colorScheme.onSurfaceVariant
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSelectMode(mode) }
                        )
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (selected) ext.softAccentBg else androidx.compose.ui.graphics.Color.Transparent
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = label,
                            tint = tint,
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                .size(21.dp)
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = tint
                    )
                }
            }
        }
    }
}
