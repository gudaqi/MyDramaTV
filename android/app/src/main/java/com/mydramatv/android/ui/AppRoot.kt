package com.mydramatv.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mydramatv.android.data.*
import com.mydramatv.android.ui.drama.DramaDetailScreen
import com.mydramatv.android.ui.drama.DramaScreen
import com.mydramatv.android.ui.player.VideoPlayerScreen
import com.mydramatv.android.ui.settings.SettingsScreen
import com.mydramatv.android.ui.theme.MyDramaTVTheme
import com.mydramatv.android.ui.tv.LiveTvScreen
import com.mydramatv.android.ui.tv.VodScreen

/**
 * 封装一次正在进行的播放器会话参数。
 */
private data class PlayerSession(
    val title: String,
    val episodes: List<PlayableEpisode>,
    val startIndex: Int,
    val resolver: suspend (PlayableEpisode) -> Pair<String, String>
)

/**
 * 应用根界面容器，复刻 MyDouyin 电脑版顶栏品牌胶囊一键切换模式与极净双主题体验。
 *
 * @param baseUrl 本地 Go 核心 HTTP 服务基础地址
 */
@Composable
fun AppRoot(baseUrl: String) {
    val context = LocalContext.current
    val prefs = remember(context) { LocalPrefs(context) }
    val api = remember(baseUrl) { ApiClient(baseUrl) }

    var darkTheme by remember { mutableStateOf(prefs.isDarkTheme()) }
    var currentMode by remember { mutableStateOf(AppMode.DRAMA) }
    var liveUrl by remember { mutableStateOf(prefs.getLiveUrl()) }
    var vodSubUrl by remember { mutableStateOf(prefs.getVodSubUrl()) }

    var showSettings by remember { mutableStateOf(false) }
    var selectedDrama by remember { mutableStateOf<DramaSeries?>(null) }
    var playerSession by remember { mutableStateOf<PlayerSession?>(null) }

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
                        onBack = { playerSession = null }
                    )
                }

                // 设置与片源管理页
                showSettings -> {
                    SettingsScreen(
                        api = api,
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
                    DramaDetailScreen(
                        api = api,
                        initialSeries = selectedDrama!!,
                        onBack = { selectedDrama = null },
                        onPlay = { title, episodes, startIdx ->
                            playerSession = PlayerSession(
                                title = title,
                                episodes = episodes,
                                startIndex = startIdx,
                                resolver = { ep -> api.hgResolvePlay(ep.id).playUrl to "" }
                            )
                        }
                    )
                }

                // 主页面（顶栏品牌模式胶囊 + 内容区）
                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                    ) {
                        TopBrandCapsuleBar(
                            currentMode = currentMode,
                            darkTheme = darkTheme,
                            onSelectMode = { currentMode = it },
                            onToggleTheme = {
                                darkTheme = !darkTheme
                                prefs.setDarkTheme(darkTheme)
                            },
                            onOpenSettings = { showSettings = true }
                        )

                        Box(modifier = Modifier.weight(1f)) {
                            when (currentMode) {
                                AppMode.DRAMA -> {
                                    DramaScreen(
                                        api = api,
                                        onSelectSeries = { selectedDrama = it }
                                    )
                                }

                                AppMode.LIVE_TV -> {
                                    LiveTvScreen(
                                        api = api,
                                        liveUrl = liveUrl,
                                        onOpenSettings = { showSettings = true }
                                    )
                                }

                                AppMode.VOD -> {
                                    VodScreen(
                                        api = api,
                                        onPlay = { siteKey, flag, title, episodes, startIdx ->
                                            playerSession = PlayerSession(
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
                    }
                }
            }
        }
    }
}

/**
 * 复刻 MyDouyin 电脑版顶部品牌切换胶囊栏，实现单窗口一键在「红果短剧」「电视直播」「影视点播」间秒切。
 *
 * @param currentMode 当前选中的业务模式
 * @param darkTheme 当前是否为深色主题
 * @param onSelectMode 切换模式回调
 * @param onToggleTheme 切换浅色/深色主题回调
 * @param onOpenSettings 打开设置页回调
 */
@Composable
private fun TopBrandCapsuleBar(
    currentMode: AppMode,
    darkTheme: Boolean,
    onSelectMode: (AppMode) -> Unit,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 品牌模式切换胶囊
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.weight(1f)
        ) {
            Row(
                modifier = Modifier.padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AppMode.entries.forEach { mode ->
                    val selected = mode == currentMode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                            .clickable { onSelectMode(mode) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Spacer(Modifier.width(4.dp))

        IconButton(onClick = onToggleTheme) {
            Icon(
                imageVector = if (darkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                contentDescription = "切换主题"
            )
        }
        IconButton(onClick = onOpenSettings) {
            Icon(Icons.Default.Settings, contentDescription = "设置")
        }
    }
}
