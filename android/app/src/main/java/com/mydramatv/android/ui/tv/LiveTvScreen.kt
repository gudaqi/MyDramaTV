package com.mydramatv.android.ui.tv

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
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
import com.mydramatv.android.data.LiveGroup
import com.mydramatv.android.ui.components.ElegantPillChip
import com.mydramatv.android.ui.components.SoftIconButton
import com.mydramatv.android.ui.theme.LocalAppColors
import kotlinx.coroutines.launch

/**
 * 电视直播页面：采用 16:9 影院顶窗 + 分组胶囊 + 双列频道卡片网格。
 * 遵循省流量原则：进入页面不自动后台偷跑流，点击目标频道才开始按需流式播放，离开页面立即释放连接。
 *
 * @param api 本地 Go 核心 API 客户端
 * @param liveUrl 用户当前配置的 M3U/TXT 直播源订阅链接
 * @param onOpenSettings 跳转至设置页配置直播源的回调
 */
@OptIn(UnstableApi::class)
@Composable
fun LiveTvScreen(
    api: ApiClient,
    liveUrl: String,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val extColors = LocalAppColors.current

    var groups by remember { mutableStateOf<List<LiveGroup>>(emptyList()) }
    var selectedGroupIdx by remember { mutableIntStateOf(0) }
    var activeChannel by remember { mutableStateOf<LiveChannel?>(null) }
    var activeLineIdx by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var playErr by remember { mutableStateOf("") }
    var isFullscreen by remember { mutableStateOf(false) }

    val exoPlayer = remember(context) {
        // 电视直播省流量极速流控：最多只缓冲 8 秒，0.8 秒即出画，6 秒连不上闪电切备用线路
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                3_000,  // 最小缓冲 3 秒
                8_000,  // 最大缓冲 8 秒，换台几乎零流量浪费
                800,    // 首次出画 0.8 秒
                1_500   // 恢复播放 1.5 秒
            )
            .build()
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(6_000)
            .setReadTimeoutMs(8_000)
        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
            .apply {
                playWhenReady = true
            }
    }

    /**
     * 播放指定频道的某一条直播线路，失败时自动顺延尝试下一条备用线路。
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
                    playErr = "当前频道线路暂不可用，请换其他频道或切换直播源"
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
            (context as? Activity)?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    /**
     * 从本地 Go 服务拉取并解析电视直播频道列表（不自动起播视频，零流量浪费）。
     *
     * @param force true 表示强制绕过缓存重新联网拉取，false 表示优先读本地缓存秒开
     */
    fun refreshLive(force: Boolean = false) {
        if (liveUrl.isBlank()) {
            groups = emptyList()
            return
        }
        scope.launch {
            loading = true
            errorMsg = ""
            runCatching {
                api.tvLoadLive(liveUrl, force = force)
            }.onSuccess { list ->
                groups = list
                selectedGroupIdx = 0
            }.onFailure { err ->
                errorMsg = err.message ?: "直播源加载失败"
            }
            loading = false
        }
    }

    LaunchedEffect(liveUrl) {
        refreshLive(force = false)
    }

    if (liveUrl.isBlank()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 40.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, extColors.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(extColors.accentBrush()),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.LiveTv,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "配置电视直播源",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "前往设置页可一键选用免费开源的央视/卫视 M3U 直播源，或填入自家 IPTV 地址。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(18.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(22.dp))
                            .background(extColors.accentBrush())
                            .clickable(onClick = onOpenSettings)
                            .padding(horizontal = 22.dp, vertical = 10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Settings, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("去设置选用直播源", color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // 顶部 16:9 影院播放器容器（圆角卡片式，全屏时自动铺满）
        Box(
            modifier = if (isFullscreen) {
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            } else {
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black)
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

                // 顶部渐变信息与切源/全屏控制栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF22C55E))
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = activeChannel?.let { "${it.name} · 线路 ${activeLineIdx + 1}/${it.urls.size}" }.orEmpty(),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if ((activeChannel?.urls?.size ?: 0) > 1) {
                        IconButton(
                            onClick = {
                                val ch = activeChannel ?: return@IconButton
                                playChannel(ch, (activeLineIdx + 1) % ch.urls.size)
                            }
                        ) {
                            Icon(Icons.Default.SwapHoriz, contentDescription = "切换线路", tint = Color.White)
                        }
                    }
                    IconButton(
                        onClick = {
                            val act = context as? Activity
                            isFullscreen = !isFullscreen
                            act?.requestedOrientation = if (isFullscreen) {
                                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            } else {
                                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                            }
                        }
                    ) {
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
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            } else {
                // 未选台时的优雅省流量占位提示
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.LiveTv,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.45f),
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "点击下方任意频道开始观看（按需加载省流量）",
                        color = Color.White.copy(alpha = 0.7f),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        if (!isFullscreen) {
            Spacer(Modifier.height(10.dp))

            // 频道分组胶囊栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    itemsIndexed(groups) { idx, grp ->
                        ElegantPillChip(
                            text = grp.name.ifEmpty { "默认" },
                            selected = idx == selectedGroupIdx,
                            onClick = { selectedGroupIdx = idx }
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                SoftIconButton(onClick = { refreshLive(force = true) }) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "刷新直播源",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            when {
                loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(strokeWidth = 2.5.dp)
                    }
                }
                errorMsg.isNotEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = errorMsg, color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(10.dp))
                            Button(onClick = { refreshLive(force = true) }, shape = RoundedCornerShape(20.dp)) {
                                Text("重试")
                            }
                        }
                    }
                }
                else -> {
                    val channels = groups.getOrNull(selectedGroupIdx)?.channels.orEmpty()
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 96.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(channels) { ch ->
                            val selected = activeChannel?.name == ch.name && activeChannel?.group == ch.group
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else extColors.cardBorder
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { playChannel(ch, 0) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = ch.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = if (selected) "正在播放" else "${ch.urls.size} 条线路",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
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
