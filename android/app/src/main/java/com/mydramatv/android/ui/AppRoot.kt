package com.mydramatv.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.LocalMovies
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mydramatv.android.data.*
import com.mydramatv.android.ui.components.SoftIconButton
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
    val title: String,
    val episodes: List<PlayableEpisode>,
    val startIndex: Int,
    val resolver: suspend (PlayableEpisode) -> Pair<String, String>
)

/**
 * 应用根界面容器，采用极简品牌顶栏与底部悬浮胶囊导航栏设计，
 * 复刻 MyDouyin 电脑版「极净瓷白 / 纯黑黑洞」双主题质感并适配手机单手操控。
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

                // 主页面（顶部极简品牌栏 + 内容区 + 底部悬浮胶囊导航栏）
                else -> {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                        ) {
                            TopMinimalHeader(
                                currentMode = currentMode,
                                darkTheme = darkTheme,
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

                        // 底部悬浮圆角胶囊导航栏，单手拇指轻松切换
                        FloatingBottomNavBar(
                            currentMode = currentMode,
                            onSelectMode = { currentMode = it },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 24.dp, vertical = 12.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * 顶部极简品牌标题栏，展示当前模式氛围圆点、主标题及深浅主题与设置快捷入口。
 *
 * @param currentMode 当前所处模式
 * @param darkTheme 当前是否为深色主题
 * @param onToggleTheme 切换主题回调
 * @param onOpenSettings 打开设置页回调
 */
@Composable
private fun TopMinimalHeader(
    currentMode: AppMode,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val extColors = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(extColors.accentBrush())
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = currentMode.label,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f)
        )
        SoftIconButton(onClick = onToggleTheme) {
            Icon(
                imageVector = if (darkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                contentDescription = "切换主题",
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(8.dp))
        SoftIconButton(onClick = onOpenSettings) {
            Icon(
                imageVector = Icons.Default.Settings,
                contentDescription = "设置",
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * 底部悬浮胶囊导航栏，灵感源自 MyDouyin 悬浮胶囊美学，带柔光边框与渐变选中胶囊。
 *
 * @param currentMode 当前选中模式
 * @param onSelectMode 点击切换模式回调
 * @param modifier 外部对齐与边距修饰符
 */
@Composable
private fun FloatingBottomNavBar(
    currentMode: AppMode,
    onSelectMode: (AppMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val extColors = LocalAppColors.current
    Surface(
        shape = RoundedCornerShape(30.dp),
        color = extColors.navBarBackground,
        border = BorderStroke(1.dp, extColors.cardBorder),
        modifier = modifier
            .shadow(14.dp, RoundedCornerShape(30.dp), clip = false)
            .fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavItem(
                label = "短剧",
                icon = Icons.Default.PlayCircle,
                selected = currentMode == AppMode.DRAMA,
                onClick = { onSelectMode(AppMode.DRAMA) },
                modifier = Modifier.weight(1f)
            )
            NavItem(
                label = "直播",
                icon = Icons.Default.LiveTv,
                selected = currentMode == AppMode.LIVE_TV,
                onClick = { onSelectMode(AppMode.LIVE_TV) },
                modifier = Modifier.weight(1f)
            )
            NavItem(
                label = "影视",
                icon = Icons.Default.LocalMovies,
                selected = currentMode == AppMode.VOD,
                onClick = { onSelectMode(AppMode.VOD) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/**
 * 底部悬浮导航栏单项按钮。
 *
 * @param label 短标签文字
 * @param icon 图标矢量
 * @param selected 是否处于当前选中态
 * @param onClick 点击回调
 * @param modifier 布局修饰符
 */
@Composable
private fun NavItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extColors = LocalAppColors.current
    val itemMod = if (selected) {
        modifier
            .clip(RoundedCornerShape(24.dp))
            .background(extColors.accentBrush())
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp)
    } else {
        modifier
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp)
    }

    Row(
        modifier = itemMod,
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
