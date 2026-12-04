package com.mydramatv.android.ui.tv

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.mydramatv.android.data.ApiClient
import com.mydramatv.android.data.LiveChannel
import com.mydramatv.android.data.LocalPrefs
import com.mydramatv.android.ui.LiveTabState
import com.mydramatv.android.ui.components.SoftIconButton
import com.mydramatv.android.ui.components.UnderlineTabItem
import com.mydramatv.android.ui.theme.LocalAppColors
import kotlinx.coroutines.launch

/**
 * 电视直播页面：紧凑单行顶栏 + 满宽无缝 16:9 顶窗 + 下划线分组 Tab + 清爽白底双列频道卡。
 * 支持横屏全屏时自动隐藏状态栏和底部导航条、侧滑返回自动退全屏；进入不自动偷跑流，离开立即释放连接。
 *
 * @param api 本地 Go 核心 API 客户端
 * @param state 跨 Tab 保活的频道列表状态
 * @param liveUrl 当前配置的 M3U/TXT 直播源地址
 * @param darkTheme 当前是否为深色模式
 * @param onToggleTheme 切换日夜模式回调
 * @param onOpenSettings 打开设置页回调
 * @param onSaveLiveUrl 一键选用公开直播源的保存回调
 * @param onFullscreenChange 全屏状态变化回调（通知根布局隐藏或恢复底部导航栏）
 */
@OptIn(UnstableApi::class)
@Composable
fun LiveTvScreen(
    api: ApiClient,
    state: LiveTabState,
    liveUrl: String,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit,
    onSaveLiveUrl: (String) -> Unit,
    onFullscreenChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val ext = LocalAppColors.current

    var activeChannel by remember { mutableStateOf<LiveChannel?>(null) }
    var activeLineIdx by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var playErr by remember { mutableStateOf("") }
    var isFullscreen by remember { mutableStateOf(false) }

    /**
     * 切换电视直播横竖屏全屏状态并同步隐藏/恢复系统状态栏与底部导航条。
     *
     * @param fullscreen true 进入全屏横屏，false 退出全屏恢复竖屏
     */
    fun setFullscreenMode(fullscreen: Boolean) {
        isFullscreen = fullscreen
        onFullscreenChange(fullscreen)
        val act = context as? Activity
        act?.requestedOrientation = if (fullscreen) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        val window = act?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            if (fullscreen) {
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // 全屏态下按返回手势优先退出全屏
    BackHandler(enabled = isFullscreen) {
        setFullscreenMode(false)
    }

    val exoPlayer = remember(context) {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(3_000, 8_000, 800, 1_500)
            .build()
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(6_000)
            .setReadTimeoutMs(8_000)
        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
            .apply { playWhenReady = true }
    }

    /**
     * 播放指定频道的某一条直播线路，失败自动切备用线路。
     *
     * @param ch 目标直播频道
     * @param lineIdx 线路索引
     */
    fun playChannel(ch: LiveChannel, lineIdx: Int = 0) {
        val safeIdx = lineIdx.coerceIn(0, (ch.urls.size - 1).coerceAtLeast(0))
        val targetUrl = ch.urls.getOrNull(safeIdx).orEmpty()
        activeChannel = ch
        activeLineIdx = safeIdx
        playErr = ""
        if (targetUrl.isEmpty()) {
            playErr = "该频道暂无可用线路"
            return
        }
        exoPlayer.stop()
        exoPlayer.setMediaItem(MediaItem.fromUri(targetUrl))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val ch = activeChannel
                if (ch != null && activeLineIdx + 1 < ch.urls.size) {
                    playChannel(ch, activeLineIdx + 1)
                } else {
                    playErr = "当前频道线路暂不可用，请换台或切换直播源"
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
            onFullscreenChange(false)
            val act = context as? Activity
            act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            act?.window?.let { win ->
                WindowCompat.getInsetsController(win, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    /**
     * 加载并解析电视直播频道列表（不自动起播视频）。
     *
     * @param force true 强制刷新，false 优先走本地 30 分钟缓存秒开
     */
    fun refreshLive(force: Boolean = false) {
        if (liveUrl.isBlank()) {
            state.groups = emptyList()
            state.loadedLiveUrl = ""
            return
        }
        scope.launch {
            loading = true
            errorMsg = ""
            runCatching { api.tvLoadLive(liveUrl, force = force) }
                .onSuccess { list ->
                    state.groups = list
                    state.selectedGroupIdx = 0
                    state.loadedLiveUrl = liveUrl
                }
                .onFailure { err -> errorMsg = err.message ?: "直播源加载失败" }
            loading = false
        }
    }

    LaunchedEffect(liveUrl) {
        if (liveUrl != state.loadedLiveUrl || state.groups.isEmpty()) {
            refreshLive(force = false)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (!isFullscreen) {
            // 紧凑单行直播顶栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ext.barBg)
                    .statusBarsPadding()
                    .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "轻影",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = ext.accent
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "电视直播",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                SoftIconButton(onClick = onToggleTheme) {
                    Icon(
                        imageVector = if (darkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                        contentDescription = "切换日夜模式",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                }
                SoftIconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "设置",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        if (liveUrl.isBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(ext.softAccentBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.LiveTv,
                                contentDescription = null,
                                tint = ext.accent,
                                modifier = Modifier.size(25.dp)
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("一键选用开源央视 / 卫视源", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "点下方任意公开纯文本 M3U 源即可立刻看电视，也可在设置里填自家 IPTV 地址。",
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(14.dp))
                        LocalPrefs.PUBLIC_LIVE_PRESETS.forEach { (label, url) ->
                            OutlinedButton(
                                onClick = { onSaveLiveUrl(url) },
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                            ) {
                                Text(label, maxLines = 1, fontSize = 12.5.sp, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = onOpenSettings) {
                            Text("前往设置自定义直播源", color = ext.accent, fontSize = 13.sp)
                        }
                    }
                }
            }
        } else {
            // 顶部无缝满宽 16:9 影院播放区
        Box(
            modifier = if (isFullscreen) {
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            } else {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(Color(0xFF111214))
            }
        ) {
            if (activeChannel != null) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = true
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.68f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(ext.accent)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = activeChannel?.let { "${it.name} · 线路 ${activeLineIdx + 1}/${it.urls.size}" }.orEmpty(),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if ((activeChannel?.urls?.size ?: 0) > 1) {
                        IconButton(
                            onClick = {
                                activeChannel?.let { ch ->
                                    playChannel(ch, (activeLineIdx + 1) % ch.urls.size)
                                }
                            }
                        ) {
                            Icon(Icons.Default.SwapHoriz, contentDescription = "切换线路", tint = Color.White)
                        }
                    }
                    IconButton(onClick = { setFullscreenMode(!isFullscreen) }) {
                        Icon(
                            imageVector = if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                            contentDescription = "全屏",
                            tint = Color.White
                        )
                    }
                }

                if (playErr.isNotEmpty()) {
                    Text(
                        text = playErr,
                        color = Color.White,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            } else {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.LiveTv,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.45f),
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "点击下方任意频道开始观看（按需加载省流量）",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 12.sp
                    )
                }
            }
        }

        if (!isFullscreen) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ext.barBg)
                    .padding(start = 10.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    itemsIndexed(state.groups) { idx, grp ->
                        UnderlineTabItem(
                            text = grp.name.ifEmpty { "默认" },
                            selected = idx == state.selectedGroupIdx,
                            onClick = { state.selectedGroupIdx = idx }
                        )
                    }
                }
                SoftIconButton(onClick = { refreshLive(force = true) }) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "刷新直播源",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = ext.divider)

            when {
                loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(strokeWidth = 2.5.dp, color = ext.accent)
                    }
                }
                errorMsg.isNotEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = errorMsg, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = { refreshLive(force = true) },
                                shape = RoundedCornerShape(18.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ext.accent)
                            ) {
                                Text("重试", color = Color.White)
                            }
                        }
                    }
                }
                else -> {
                    val channels = state.groups.getOrNull(state.selectedGroupIdx)?.channels.orEmpty()
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(channels) { ch ->
                            val selected = activeChannel?.name == ch.name && activeChannel?.group == ch.group
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) ext.softAccentBg else MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { playChannel(ch, 0) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (selected) {
                                        Box(
                                            modifier = Modifier
                                                .width(3.dp)
                                                .height(22.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(ext.accent)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = ch.name,
                                            fontSize = 13.5.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) ext.accent else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = if (selected) "正在播放" else "${ch.urls.size} 条线路",
                                            fontSize = 11.sp,
                                            color = if (selected) ext.accent else ext.textMuted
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
    }
}
