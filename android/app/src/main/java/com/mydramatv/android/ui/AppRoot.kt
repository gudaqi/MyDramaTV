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
import com.mydramatv.android.ui.drama.DramaScreen
import com.mydramatv.android.ui.drama.ShortDramaPlayerScreen
import com.mydramatv.android.ui.settings.SettingsScreen
import com.mydramatv.android.ui.theme.LocalAppColors
import com.mydramatv.android.ui.theme.MyDramaTVTheme
import com.mydramatv.android.ui.tv.LiveTvScreen
import com.mydramatv.android.ui.tv.VodPlayerScreen
import com.mydramatv.android.ui.tv.VodScreen

/**
 * 应用根界面容器：
 * - 短剧卡片直达抖音/红果风竖滑刷剧页（ShortDramaPlayerScreen）；
 * - 影视卡片直达 B站风顶部 16:9 宽屏+多线路选集一站式播放页（VodPlayerScreen）；
 * - 全局同步状态栏深浅图标、拦截侧滑返回手势，并保持三个主 Tab 列表状态不重复耗流量。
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
    var activeDrama by remember { mutableStateOf<DramaSeries?>(null) }
    var activeVod by remember { mutableStateOf<Pair<VodItem, String>?>(null) }

    // 三个主 Tab 轻量保活状态：切换底部导航时保留列表与滚动位置，不重复发网请求
    val dramaState = remember { DramaTabState() }
    val liveState = remember { LiveTabState() }
    val vodState = remember { VodTabState() }

    // 精准同步状态栏与底部手势条的图标深浅色
    val darkStatusBar = darkTheme || activeDrama != null || activeVod != null || liveFullscreen
    val darkNavBar = darkTheme || activeDrama != null || liveFullscreen
    SideEffect {
        val window = (context as? Activity)?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkStatusBar
            controller.isAppearanceLightNavigationBars = !darkNavBar
        }
    }

    LaunchedEffect(currentMode) {
        if (currentMode != AppMode.LIVE_TV) {
            liveFullscreen = false
        }
    }

    BackHandler(enabled = showSettings && activeDrama == null && activeVod == null) {
        showSettings = false
    }

    MyDramaTVTheme(darkTheme = darkTheme, mode = currentMode) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            when {
                // 抖音/红果风竖滑刷短剧页（点击海报直达，自动续播、上下滑切集、播完自动下一集）
                activeDrama != null -> {
                    ShortDramaPlayerScreen(
                        api = api,
                        prefs = prefs,
                        initialSeries = activeDrama!!,
                        onBack = { activeDrama = null }
                    )
                }

                // B站风全手势一站式影视播放详情页（点击海报直达，顶窗 16:9 + 下半屏多线路与选集）
                activeVod != null -> {
                    val (vodItem, siteKey) = activeVod!!
                    VodPlayerScreen(
                        api = api,
                        prefs = prefs,
                        initialVod = vodItem,
                        fallbackSiteKey = siteKey,
                        onBack = { activeVod = null }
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
                                        onSelectSeries = { activeDrama = it }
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
                                        state = vodState,
                                        darkTheme = darkTheme,
                                        onToggleTheme = {
                                            darkTheme = !darkTheme
                                            prefs.setDarkTheme(darkTheme)
                                        },
                                        onOpenSettings = { showSettings = true },
                                        onSelectVod = { vod, siteKey ->
                                            activeVod = vod to siteKey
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
                icon = Icons.Filled.PlayCircle,
                selected = currentMode == AppMode.DRAMA,
                onClick = { onSelectMode(AppMode.DRAMA) },
                modifier = Modifier.weight(1f)
            )
            BottomTabButton(
                label = "直播",
                icon = Icons.Filled.LiveTv,
                selected = currentMode == AppMode.LIVE_TV,
                onClick = { onSelectMode(AppMode.LIVE_TV) },
                modifier = Modifier.weight(1f)
            )
            BottomTabButton(
                label = "影视",
                icon = Icons.Filled.LocalMovies,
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
 * @param icon 图标矢量
 * @param selected 是否选中
 * @param onClick 点击回调
 * @param modifier 布局修饰符
 */
@Composable
private fun BottomTabButton(
    label: String,
    icon: ImageVector,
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
            imageVector = icon,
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
