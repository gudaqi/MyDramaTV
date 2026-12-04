package com.mydramatv.android.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.LocalMovies
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.outlined.LiveTv as OutlinedLiveTv
import androidx.compose.material.icons.outlined.LocalMovies as OutlinedLocalMovies
import androidx.compose.material.icons.outlined.PlayCircle as OutlinedPlayCircle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.mydramatv.android.data.*
import com.mydramatv.android.ui.drama.DramaDetailScreen
import com.mydramatv.android.ui.drama.DramaScreen
import com.mydramatv.android.ui.player.VideoPlayerScreen
import com.mydramatv.android.ui.settings.SettingsScreen
import com.mydramatv.android.ui.theme.LocalAppColors
import com.mydramatv.android.ui.theme.MyDramaTVTheme
import com.mydramatv.android.ui.tv.LiveTvScreen
import com.mydramatv.android.ui.tv.VodScreen

/**
 * 封装一次正在进行的播放器会话参数。
 */
private data class PlayerSession(
    val historyKey: String,
    val title: String,
    val episodes: List<PlayableEpisode>,
    val startIndex: Int,
    val resolver: suspend (PlayableEpisode) -> Pair<String, String>
)

/**
 * 应用根界面容器：提供系统状态栏深浅自动同步、侧滑返回手势栈拦截、
 * 底部 Tab 状态保活（切页不重复请求流量）以及轻量观看续播记忆。
 *
 * @param baseUrl 本地 Go 核心 HTTP 服务基础地址
 */
@Composable
fun AppRoot(baseUrl: String) {
    val context = LocalContext.current
    val view = LocalView.current
    val prefs = remember(context) { LocalPrefs(context) }
    val api = remember(baseUrl) { ApiClient(baseUrl) }

    var darkTheme by remember { mutableStateOf(prefs.isDarkTheme()) }
    var currentMode by remember { mutableStateOf(AppMode.DRAMA) }
    var liveUrl by remember { mutableStateOf(prefs.getLiveUrl()) }
    var vodSubUrl by remember { mutableStateOf(prefs.getVodSubUrl()) }
    var liveFullscreen by remember { mutableStateOf(false) }

    var showSettings by remember { mutableStateOf(false) }
    var selectedDrama by remember { mutableStateOf<DramaSeries?>(null) }
    var playerSession by remember { mutableStateOf<PlayerSession?>(null) }

    // 三个主 Tab 轻量保活状态：切换底部导航时保留列表与滚动位置，不重复发网请求
    val dramaState = remember { DramaTabState() }
    val liveState = remember { LiveTabState() }
    val vodState = remember { VodTabState() }

    // 同步系统状态栏与底部手势条的深浅图标色，避免浅色白顶栏上时间电量看不清
    val isDarkBar = darkTheme || playerSession != null || liveFullscreen
    SideEffect {
        val window = (context as? Activity)?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !isDarkBar
            controller.isAppearanceLightNavigationBars = !isDarkBar
        }
    }

    // 离开直播页时复位全屏标记
    LaunchedEffect(currentMode) {
        if (currentMode != AppMode.LIVE_TV) {
            liveFullscreen = false
        }
    }

    // 系统侧滑返回键分级拦截：逐层退回而非直接退出 App
    BackHandler(enabled = showSettings && playerSession == null) {
        showSettings = false
    }
    BackHandler(enabled = selectedDrama != null && !showSettings && playerSession == null) {
        selectedDrama = null
    }

    MyDramaTVTheme(darkTheme = darkTheme, mode = currentMode) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            when {
                // 全屏视频播放层（优先级最高）
                playerSession != null -> {
                    val session = playerSession!!
                    VideoPlayerScreen(
                        title = session.title,
                        episodes = session.episodes,
                        initialIndex = session.startIndex,
                        resolveUrl = session.resolver,
                        onEpisodeChanged = { idx, epTitle ->
                            prefs.saveWatchProgress(
                                key = session.historyKey,
                                title = session.title,
                                episodeIndex = idx,
                                episodeTitle = epTitle
                            )
                        },
                        onBack = { playerSession = null }
                    )
                }

                // 设置与片源管理页
                showSettings -> {
                    SettingsScreen(
                        api = api,
                        prefs = prefs,
                        darkTheme = darkTheme,
                        onToggleDarkTheme = {
                            darkTheme = it
                            prefs.setDarkTheme(it)
                        },
                        liveUrl = liveUrl,
                        onSaveLiveUrl = {
                            liveUrl = it
                            prefs.setLiveUrl(it)
                        },
                        vodSubUrl = vodSubUrl,
                        onSaveVodSubUrl = {
                            vodSubUrl = it
                            prefs.setVodSubUrl(it)
                        },
                        onBack = { showSettings = false }
                    )
                }

                // 红果短剧详情选集页
                selectedDrama != null -> {
                    val series = selectedDrama!!
                    DramaDetailScreen(
                        api = api,
                        prefs = prefs,
                        initialSeries = series,
                        onBack = { selectedDrama = null },
                        onPlay = { title, episodes, startIdx ->
                            playerSession = PlayerSession(
                                historyKey = "hg:${series.id}",
                                title = title,
                                episodes = episodes,
                                startIndex = startIdx,
                                resolver = { ep -> api.hgResolvePlay(ep.id).playUrl to "" }
                            )
                        }
                    )
                }

                // 主页面（各 Tab 自带紧凑单行顶栏 + 内容区 + 贴底满宽原生底栏）
                else -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            when (currentMode) {
                                AppMode.DRAMA -> {
                                    DramaScreen(
                                        api = api,
                                        state = dramaState,
                                        darkTheme = darkTheme,
                                        onToggleTheme = {
                                            darkTheme = !darkTheme
                                            prefs.setDarkTheme(darkTheme)
                                        },
                                        onOpenSettings = { showSettings = true },
                                        onSelectSeries = { selectedDrama = it }
                                    )
                                }

                                AppMode.LIVE_TV -> {
                                    LiveTvScreen(
                                        api = api,
                                        state = liveState,
                                        liveUrl = liveUrl,
                                        darkTheme = darkTheme,
                                        onToggleTheme = {
                                            darkTheme = !darkTheme
                                            prefs.setDarkTheme(darkTheme)
                                        },
                                        onOpenSettings = { showSettings = true },
                                        onSaveLiveUrl = {
                                            liveUrl = it
                                            prefs.setLiveUrl(it)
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
                                        onToggleTheme = {
                                            darkTheme = !darkTheme
                                            prefs.setDarkTheme(darkTheme)
                                        },
                                        onOpenSettings = { showSettings = true },
                                        onPlay = { siteKey, vodId, flag, title, episodes, startIdx ->
                                            playerSession = PlayerSession(
                                                historyKey = "vod:${siteKey}:${vodId}",
                                                title = title,
                                                episodes = episodes,
                                                startIndex = startIdx,
                                                resolver = { ep -> api.tvResolvePlay(siteKey, flag, ep.rawUrl) }
                                            )
                                        }
                                    )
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
 * 贴底满宽原生底部导航栏（B站 / 主流原生 App 标准上图标+下小字样式，不遮挡海报）。
 *
 * @param currentMode 当前选中模式
 * @param onSelectMode 切换模式回调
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
            .navigationBarsPadding()
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = ext.divider)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BottomTabButton(
                label = "短剧",
                selectedIcon = Icons.Filled.PlayCircle,
                unselectedIcon = Icons.Outlined.OutlinedPlayCircle,
                selected = currentMode == AppMode.DRAMA,
                onClick = { onSelectMode(AppMode.DRAMA) },
                modifier = Modifier.weight(1f)
            )
            BottomTabButton(
                label = "直播",
                selectedIcon = Icons.Filled.LiveTv,
                unselectedIcon = Icons.Outlined.OutlinedLiveTv,
                selected = currentMode == AppMode.LIVE_TV,
                onClick = { onSelectMode(AppMode.LIVE_TV) },
                modifier = Modifier.weight(1f)
            )
            BottomTabButton(
                label = "影视",
                selectedIcon = Icons.Filled.LocalMovies,
                unselectedIcon = Icons.Outlined.OutlinedLocalMovies,
                selected = currentMode == AppMode.VOD,
                onClick = { onSelectMode(AppMode.VOD) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/**
 * 底部原生导航栏单项按钮。
 *
 * @param label 短标签文字
 * @param selectedIcon 选中态实心图标
 * @param unselectedIcon 未选中态线性图标
 * @param selected 是否选中
 * @param onClick 点击回调
 * @param modifier 布局修饰符
 */
@Composable
private fun BottomTabButton(
    label: String,
    selectedIcon: ImageVector,
    unselectedIcon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalAppColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val tint = if (selected) ext.accent else MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier
            .fillMaxHeight()
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = if (selected) selectedIcon else unselectedIcon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = tint
        )
    }
}
