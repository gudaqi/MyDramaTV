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
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.mydramatv.android.data.PlayableEpisode
import com.mydramatv.android.ui.theme.LocalAppColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 统一原生硬件解码播放页，基于 AndroidX Media3 ExoPlayer + OkHttp HTTP/2 连接池：
 * - 红果短剧（isVerticalContent = true）：竖屏沉浸式全屏播放；
 * - 影视点播（isVerticalContent = false）：默认 B站播放页式「顶部 16:9 横版播放窗 + 下方影片详情与选集网格」，
 *   点击全屏按钮时无闪烁切换横屏满屏，侧滑返回自动退回顶窗再退回列表。
 *
 * @param title 当前播放的剧集或影片总标题
 * @param episodes 全部可播放分集列表
 * @param initialIndex 初始起播分集索引
 * @param isVerticalContent true 表示竖屏短剧（默认全屏竖播），false 表示横版影视（默认顶部 16:9 + 下方选集）
 * @param subtitleMeta 可选元信息（年份/地区/更新状态），展示于影视播放页下半屏
 * @param description 可选简介文案，展示于影视播放页下半屏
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
    isVerticalContent: Boolean = true,
    subtitleMeta: String = "",
    description: String = "",
    resolveUrl: suspend (PlayableEpisode) -> Pair<String, String>,
    onEpisodeChanged: (index: Int, epTitle: String) -> Unit = { _, _ -> },
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val ext = LocalAppColors.current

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

    // 侧滑返回拦截：横屏全屏先退回竖屏顶窗，再返回上一页
    BackHandler {
        if (isLandscape) {
            applyOrientation(false)
        } else {
            onBack()
        }
    }

    val exoPlayer = remember(context) {
        // 抗卡顿兼顾省流量流控：2 秒起播、卡顿后稳攒 4.5 秒再续播（告别一两秒卡一下），最大只缓冲 30 秒绝不浪费流量
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                12_000, // 最小维持 12 秒安全缓冲垫
                30_000, // 最多超前缓冲 30 秒，滑走即停不浪费流量
                2_000,  // 首次起播 2 秒出画
                4_500   // 重缓冲时稳稳攒够 4.5 秒再续播，彻底消除锯齿卡顿
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        // 启用 OkHttp 连接池 + HTTP/2 多路复用，连续拉取 HLS .ts 分片免去重复握手延迟
        val okClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()

        val httpFactory = OkHttpDataSource.Factory(okClient)
            .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")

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
    val isFullPlayer = isVerticalContent || isLandscape

    // 统一单根 Column，保证旋转横竖屏时 PlayerView 节点不销毁重建（零黑屏闪烁）
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isFullPlayer) Color.Black else MaterialTheme.colorScheme.background)
    ) {
        // 顶部状态栏黑色垫底（仅在非全屏影视顶窗模式下，保证 16:9 画面不被挖孔状态栏遮挡）
        if (!isFullPlayer) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black)
                    .statusBarsPadding()
            )
        }

        // 视频播放区：全屏时占满屏幕，影视竖屏时固定顶部 16:9 宽屏窗
        Box(
            modifier = if (isFullPlayer) {
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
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

            // 播放器顶部渐变控制栏
            val overlayBarMod = if (isFullPlayer && !isLandscape) {
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            } else {
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                        )
                    )
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            }

            Row(
                modifier = overlayBarMod,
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
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (currentEp != null && currentEp.title.isNotEmpty()) {
                        Text(
                            text = currentEp.title,
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 11.sp,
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
                    Icon(Icons.Default.Speed, contentDescription = "倍速", tint = Color.White, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("${speed}x", color = Color.White, fontSize = 12.sp)
                }

                if (isFullPlayer && episodes.size > 1) {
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
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(34.dp),
                    strokeWidth = 2.5.dp,
                    color = ext.accent
                )
            }

            if (errorMsg.isNotEmpty()) {
                Card(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xDD1A1A20)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(text = errorMsg, color = Color.White, fontSize = 13.sp)
                        Spacer(Modifier.height(10.dp))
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
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ext.accent),
                            shape = RoundedCornerShape(18.dp)
                        ) {
                            Text("重试", color = Color.White)
                        }
                    }
                }
            }
        }

        // B站播放页下半屏（仅在影视点播竖屏模式展示：影片信息 + 直接选集网格，点击即切播）
        if (!isFullPlayer) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = title,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (currentIndex + 1 < episodes.size) {
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(ext.softAccentBg)
                                    .clickable { currentIndex += 1 }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text("下一集", color = ext.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    if (subtitleMeta.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = subtitleMeta,
                            fontSize = 12.sp,
                            color = ext.accent
                        )
                    }
                    if (description.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = description,
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = ext.divider)

            // 下半屏直接选集网格
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "选集",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "共 ${episodes.size} 集",
                            fontSize = 12.sp,
                            color = ext.textMuted
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(episodes) { idx, ep ->
                            val selected = idx == currentIndex
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) ext.softAccentBg else ext.inputBg)
                                    .clickable { currentIndex = idx }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = ep.title.ifEmpty { "第${idx + 1}集" },
                                    color = if (selected) ext.accent else MaterialTheme.colorScheme.onSurface,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 全屏模式下的选集底部抽屉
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
                            color = if (selected) ext.accent else MaterialTheme.colorScheme.surfaceVariant,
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
