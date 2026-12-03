package com.mydramatv.android.ui.tv

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import kotlinx.coroutines.launch

/**
 * 电视直播页面，顶部嵌入原生 Media3 直播播放器，下方按频道分组展示 M3U/TXT 频道列表，
 * 支持一键切台、故障自动切换备用线路以及横屏全屏观看。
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

    var groups by remember { mutableStateOf<List<LiveGroup>>(emptyList()) }
    var selectedGroupIdx by remember { mutableIntStateOf(0) }
    var activeChannel by remember { mutableStateOf<LiveChannel?>(null) }
    var activeLineIdx by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var playErr by remember { mutableStateOf("") }
    var isFullscreen by remember { mutableStateOf(false) }

    val exoPlayer = remember(context) {
        // 电视直播极速起播策略：0.8 秒即出画，单线路 6 秒连不上自动切下一条备用源，避免干等转圈
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                4_000,   // 最小缓冲 4 秒
                15_000,  // 最大缓冲 15 秒（流式拉取，绝不整段加载）
                800,     // 首次起播仅需缓冲 0.8 秒即出画
                1_500    // 偶发卡顿后 1.5 秒快速恢复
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
     * 播放指定频道的某一条直播线路，失败时由监听器自动尝试下一条备用线路。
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
                    playErr = "当前频道线路暂不可用，请切换其他频道或更换直播源"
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
     * 从本地 Go 服务拉取并解析电视直播频道列表。
     *
     * @param force true 表示强制绕过缓存重新联网拉取，false 表示优先读取本地缓存实现秒开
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
                if (activeChannel == null) {
                    list.firstOrNull()?.channels?.firstOrNull()?.let { playChannel(it, 0) }
                }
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
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "尚未配置电视直播源",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "前往设置页即可一键选用公开免费的央视/卫视开源 M3U 直播源，或填入你自己的家庭 IPTV 地址。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = onOpenSettings, shape = RoundedCornerShape(20.dp)) {
                    Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("去配置直播源")
                }
            }
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // 顶部播放器区域（支持一键横屏全屏）
        Box(
            modifier = if (isFullscreen) {
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            } else {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(Color.Black)
            }
        ) {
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

            // 右上角频道名、切源与全屏控制
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = activeChannel?.let { "${it.name}（线路 ${activeLineIdx + 1}/${it.urls.size}）" } ?: "",
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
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
                        .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        if (!isFullscreen) {
            // 频道分组胶囊栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    itemsIndexed(groups) { idx, grp ->
                        FilterChip(
                            selected = idx == selectedGroupIdx,
                            onClick = { selectedGroupIdx = idx },
                            label = { Text(grp.name.ifEmpty { "默认" }) }
                        )
                    }
                }
                IconButton(onClick = { refreshLive(force = true) }) {
                    Icon(Icons.Default.Refresh, contentDescription = "刷新直播源")
                }
            }

            when {
                loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                errorMsg.isNotEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = errorMsg, color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { refreshLive() }) { Text("重试") }
                        }
                    }
                }
                else -> {
                    val channels = groups.getOrNull(selectedGroupIdx)?.channels.orEmpty()
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(channels) { ch ->
                            val selected = activeChannel?.name == ch.name && activeChannel?.group == ch.group
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { playChannel(ch, 0) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = ch.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${ch.urls.size} 路",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
