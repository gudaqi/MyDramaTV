package com.mydramatv.android.ui.player

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.mydramatv.android.data.PlayableEpisode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 统一原生硬件解码播放页，基于 AndroidX Media3 ExoPlayer，
 * 支持红果短剧 CENC 流式解密播放、影视点播 m3u8 播放、代理失败自动回退直链、
 * 省流量智能缓冲、横屏沉浸式隐藏状态栏与导航栏、侧滑返回手势及本机续播记录回调。
 *
 * @param title 当前播放的剧集或影片总标题
 * @param episodes 全部可播放分集列表
 * @param initialIndex 初始起播分集索引
 * @param resolveUrl 异步解析单集播放地址的回调函数，返回 Pair(主播放地址, 可选备用直链地址)
 * @param onEpisodeChanged 切换或起播某一分集时的回调，用于更新本机轻量续播记录
 * @param onBack 返回上一页回调
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    title: String,
    episodes: List<PlayableEpisode>,
    initialIndex: Int,
    resolveUrl: suspend (PlayableEpisode) -> Pair<String, String>,
    onEpisodeChanged: (index: Int, epTitle: String) -> Unit = { _, _ -> },
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    var currentIndex by remember { mutableIntStateOf(initialIndex.coerceIn(0, (episodes.size - 1).coerceAtLeast(0))) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf("") }
    var speed by remember { mutableFloatStateOf(1.0f) }
    var isLandscape by remember { mutableStateOf(false) }
    var showEpisodeSheet by remember { mutableStateOf(false) }
    var fallbackUrl by remember { mutableStateOf("") }
    var usedFallback by remember { mutableStateOf(false) }
    val prefetchedUrls = remember(episodes) { mutableMapOf<Int, Pair<String, String>>() }

    /**
     * 切换横竖屏并控制全屏沉浸式系统栏显隐。
     *
     * @param landscape true 为横屏沉浸全屏，false 为竖屏并恢复系统栏
     */
    fun applyOrientation(landscape: Boolean) {
        isLandscape = landscape
        val act = context as? Activity
        act?.requestedOrientation = if (landscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        act?.window?.let { win ->
            val controller = WindowCompat.getInsetsController(win, view)
            if (landscape) {
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // 侧滑返回拦截：横屏全屏先退回竖屏，再返回上一页
    BackHandler {
        if (isLandscape) {
            applyOrientation(false)
        } else {
            onBack()
        }
    }

    val exoPlayer = remember(context) {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(6_000, 15_000, 1_000, 1_800)
            .build()
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
            .apply { playWhenReady = true }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && currentIndex + 1 < episodes.size) {
                    currentIndex += 1
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!usedFallback && fallbackUrl.isNotEmpty()) {
                    usedFallback = true
                    errorMsg = ""
                    exoPlayer.stop()
                    exoPlayer.setMediaItem(MediaItem.fromUri(fallbackUrl))
                    exoPlayer.playbackParameters = PlaybackParameters(speed)
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = true
                } else {
                    val detail = error.cause?.localizedMessage ?: error.localizedMessage ?: "未知错误"
                    errorMsg = "播放失败：$detail"
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
            val act = context as? Activity
            act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            act?.window?.let { win ->
                WindowCompat.getInsetsController(win, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    LaunchedEffect(currentIndex, episodes) {
        val ep = episodes.getOrNull(currentIndex) ?: return@LaunchedEffect
        onEpisodeChanged(currentIndex, ep.title.ifEmpty { "第${currentIndex + 1}集" })

        loading = true
        errorMsg = ""
        fallbackUrl = ""
        usedFallback = false
        exoPlayer.stop()
        runCatching {
            val (primaryUrl, rawFallback) = prefetchedUrls[currentIndex] ?: resolveUrl(ep).also {
                prefetchedUrls[currentIndex] = it
            }
            if (primaryUrl.isEmpty()) {
                throw IllegalStateException("未解析到可用视频地址")
            }
            fallbackUrl = if (rawFallback != primaryUrl) rawFallback else ""
            exoPlayer.setMediaItem(MediaItem.fromUri(primaryUrl))
            exoPlayer.playbackParameters = PlaybackParameters(speed)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }.onFailure { err ->
            errorMsg = err.message ?: "解析播放地址失败"
        }
        loading = false

        // 省流量智能预热：仅在观看到当前集 65% 或最后 25 秒时才静默预解析下一集
        val nextIdx = currentIndex + 1
        val nextEp = episodes.getOrNull(nextIdx)
        if (nextEp != null && !prefetchedUrls.containsKey(nextIdx)) {
            while (true) {
                delay(3_000)
                val dur = exoPlayer.duration
                val pos = exoPlayer.currentPosition
                val nearEnd = dur > 0L && (pos * 100L / dur >= 65L || dur - pos <= 25_000L)
                if (nearEnd) {
                    runCatching {
                        val resolved = resolveUrl(nextEp)
                        if (resolved.first.isNotEmpty()) {
                            prefetchedUrls[nextIdx] = resolved
                        }
                    }
                    break
                }
            }
        }
    }

    val currentEp = episodes.getOrNull(currentIndex)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)
                    )
                )
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    if (isLandscape) applyOrientation(false) else onBack()
                }
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (currentEp != null && currentEp.title.isNotEmpty()) {
                    Text(
                        text = currentEp.title,
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            TextButton(
                onClick = {
                    speed = when (speed) {
                        1.0f -> 1.25f
                        1.25f -> 1.5f
                        1.5f -> 2.0f
                        else -> 1.0f
                    }
                    exoPlayer.playbackParameters = PlaybackParameters(speed)
                }
            ) {
                Icon(Icons.Default.Speed, contentDescription = "倍速", tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("${speed}x", color = Color.White)
            }

            if (episodes.size > 1) {
                IconButton(onClick = { showEpisodeSheet = true }) {
                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = "选集", tint = Color.White)
                }
                if (currentIndex + 1 < episodes.size) {
                    IconButton(onClick = { currentIndex += 1 }) {
                        Icon(Icons.Default.SkipNext, contentDescription = "下一集", tint = Color.White)
                    }
                }
            }

            IconButton(onClick = { applyOrientation(!isLandscape) }) {
                Icon(
                    imageVector = if (isLandscape) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                    contentDescription = "切换横竖屏",
                    tint = Color.White
                )
            }
        }

        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (errorMsg.isNotEmpty()) {
            Card(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xDD1A1A20)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(text = errorMsg, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            scope.launch {
                                val ep = episodes.getOrNull(currentIndex) ?: return@launch
                                loading = true
                                errorMsg = ""
                                usedFallback = false
                                runCatching {
                                    val (primaryUrl, rawFallback) = resolveUrl(ep)
                                    fallbackUrl = if (rawFallback != primaryUrl) rawFallback else ""
                                    exoPlayer.setMediaItem(MediaItem.fromUri(primaryUrl))
                                    exoPlayer.prepare()
                                    exoPlayer.playWhenReady = true
                                }.onFailure { errorMsg = it.message ?: "重试失败" }
                                loading = false
                            }
                        }
                    ) {
                        Text("重试")
                    }
                }
            }
        }
    }

    if (showEpisodeSheet) {
        ModalBottomSheet(onDismissRequest = { showEpisodeSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "选集（共 ${episodes.size} 集）",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(12.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.heightIn(max = 360.dp)
                ) {
                    itemsIndexed(episodes) { idx, ep ->
                        val selected = idx == currentIndex
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.clickable {
                                currentIndex = idx
                                showEpisodeSheet = false
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = ep.title.ifEmpty { "第${idx + 1}集" },
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
