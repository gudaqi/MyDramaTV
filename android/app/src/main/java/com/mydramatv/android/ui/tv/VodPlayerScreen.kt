package com.mydramatv.android.ui.tv

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed as lazyRowItemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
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
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.mydramatv.android.data.*
import com.mydramatv.android.ui.components.ElegantPillChip
import com.mydramatv.android.ui.components.ObserveLifecyclePause
import com.mydramatv.android.ui.components.ThinDraggableSeekBar
import com.mydramatv.android.ui.components.buildPlaybackExoPlayer
import com.mydramatv.android.ui.components.formatDurationMs
import com.mydramatv.android.ui.theme.LocalAppColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 标识影视播放器当前手势拖动类型。
 */
private enum class PlayerDragMode {
    NONE, SEEK, BRIGHTNESS, VOLUME
}

/**
 * 哔哩哔哩 / 爱奇艺风格一站式影视播放详情页：
 * - 极速抗卡顿与快进秒切（CLOSEST_SYNC 关键帧吸附 + 1 秒快续播 + Go 2分片预取容错代理）；
 * - 真正的秒级断点续播：退出后再次打开自动回到上次播放的那一秒；
 * - 某条线路失效时自动顺延尝试下一条可用线路，免去手动退回重试；
 * - 零延迟单击显隐控制栏（居中一键暂停/播放）、长按 2.0x 快进、左右滑精准拖进度、左亮右音且退出自动还原亮度；
 * - 支持适应/铺满画面比例切换、选集正序/倒序一键切换、横屏全屏右侧半透明抽屉选集换线。
 *
 * @param api 本地 Go 核心 API 客户端
 * @param prefs 本地偏好设置管理器（读写秒级续播进度）
 * @param initialVod 从片库或搜索结果点击传入的影片条目
 * @param fallbackSiteKey 备用站点 Key（当 initialVod.siteKey 为空时使用）
 * @param onBack 返回片库列表回调
 */
@OptIn(UnstableApi::class)
@Composable
fun VodPlayerScreen(
    api: ApiClient,
    prefs: LocalPrefs,
    initialVod: VodItem,
    fallbackSiteKey: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val ext = LocalAppColors.current

    val siteKey = initialVod.siteKey.ifEmpty { fallbackSiteKey }
    val historyKey = "vod:${siteKey}:${initialVod.id}"
    val savedRecord = remember(historyKey) { prefs.getWatchProgress(historyKey) }
    val savedIndex = savedRecord?.episodeIndex ?: 0
    val savedPositionMs = savedRecord?.positionMs ?: 0L

    var vodDetail by remember(historyKey) { mutableStateOf<VodDetail?>(null) }
    var detailLoading by remember(historyKey) { mutableStateOf(true) }
    var detailError by remember(historyKey) { mutableStateOf("") }

    var activeRouteIdx by remember(historyKey) { mutableIntStateOf(0) }
    var currentEpIdx by remember(historyKey) { mutableIntStateOf(savedIndex) }
    var appliedInitialSeek by remember(historyKey) { mutableStateOf(false) }
    var introExpanded by remember(historyKey) { mutableStateOf(false) }
    var descSort by remember(historyKey) { mutableStateOf(false) }
    var fillScreen by remember(historyKey) { mutableStateOf(false) }

    // 播放器控制与手势状态
    var isLandscape by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(true) }
    var controlsTouchTick by remember { mutableIntStateOf(0) }
    var showFullDrawer by remember { mutableStateOf(false) }

    var videoLoading by remember { mutableStateOf(true) }
    var playError by remember { mutableStateOf("") }
    var routeSwitchNotice by remember { mutableStateOf("") }
    var isPlaying by remember { mutableStateOf(false) }
    var normalSpeed by remember { mutableFloatStateOf(1.0f) }
    var isLongPressFast by remember { mutableStateOf(false) }

    var currentPosMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isDraggingBar by remember { mutableStateOf(false) }
    var dragPreviewMs by remember { mutableLongStateOf(0L) }

    var dragMode by remember { mutableStateOf(PlayerDragMode.NONE) }
    var gestureHudText by remember { mutableStateOf("") }
    var gestureHudProgress by remember { mutableFloatStateOf(-1f) }
    var playerWidthPx by remember { mutableIntStateOf(1) }
    var playerHeightPx by remember { mutableIntStateOf(1) }

    var fallbackUrl by remember { mutableStateOf("") }
    var usedFallback by remember { mutableStateOf(false) }
    val failedRoutesInSession = remember(historyKey) { mutableSetOf<Int>() }
    val prefetchedUrls = remember(historyKey) { mutableMapOf<String, Pair<String, String>>() }

    /**
     * 切换横竖屏全屏状态并控制系统状态栏/导航条显隐。
     *
     * @param landscape true 为横屏全屏，false 为竖屏顶窗
     */
    fun applyOrientation(landscape: Boolean) {
        isLandscape = landscape
        if (!landscape) showFullDrawer = false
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

    BackHandler {
        when {
            showFullDrawer -> showFullDrawer = false
            isLandscape -> applyOrientation(false)
            else -> onBack()
        }
    }

    LaunchedEffect(historyKey) {
        detailLoading = true
        detailError = ""
        runCatching { api.tvDetail(siteKey, initialVod.id) }
            .onSuccess { d ->
                vodDetail = d
                activeRouteIdx = 0
                val firstEps = d.routes.firstOrNull()?.episodes.orEmpty()
                if (firstEps.isNotEmpty()) {
                    currentEpIdx = savedIndex.coerceIn(0, firstEps.size - 1)
                }
            }
            .onFailure { err ->
                detailError = err.message ?: "加载影片详情失败"
            }
        detailLoading = false
    }

    val exoPlayer = remember(context) {
        buildPlaybackExoPlayer(
            context = context,
            minBufferMs = 10_000,
            maxBufferMs = 20_000,
            startBufferMs = 450,
            rebufferMs = 900,
            seekClosestSync = true,
            targetBufferBytes = 12 * 1024 * 1024,
            backBufferMs = 2_000,
            minRetryCount = 3
        )
    }

    ObserveLifecyclePause(exoPlayer)

    val routes = vodDetail?.routes.orEmpty()
    val activeRoute = routes.getOrNull(activeRouteIdx)
    val episodes = activeRoute?.episodes.orEmpty()
    val displayVod = vodDetail?.vod ?: initialVod

    /**
     * 持久化当前集数和秒级播放进度。
     */
    fun persistProgress() {
        val rt = routes.getOrNull(activeRouteIdx)
        val ep = rt?.episodes?.getOrNull(currentEpIdx)
        val epTitle = ep?.name?.ifEmpty { "第${currentEpIdx + 1}集" }
            ?: if (episodes.isNotEmpty()) "第${currentEpIdx + 1}集" else ""
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val dur = exoPlayer.duration.coerceAtLeast(0L)
        prefs.saveWatchProgress(
            key = historyKey,
            title = displayVod.title,
            episodeIndex = currentEpIdx,
            episodeTitle = epTitle,
            positionMs = pos,
            durationMs = dur,
            coverUrl = displayVod.coverUrl,
            type = "vod",
            siteKey = siteKey,
            vodId = initialVod.id
        )
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> videoLoading = true
                    Player.STATE_READY -> videoLoading = false
                    Player.STATE_ENDED -> {
                        if (currentEpIdx + 1 < episodes.size) {
                            currentEpIdx += 1
                        }
                    }
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) {
                    videoLoading = false
                    routeSwitchNotice = ""
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!usedFallback && fallbackUrl.isNotEmpty()) {
                    usedFallback = true
                    playError = ""
                    videoLoading = true
                    exoPlayer.stop()
                    exoPlayer.setMediaItem(MediaItem.fromUri(fallbackUrl))
                    exoPlayer.playbackParameters = PlaybackParameters(normalSpeed)
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = true
                } else {
                    failedRoutesInSession.add(activeRouteIdx)
                    val nextRoute = routes.indices.firstOrNull { idx ->
                        idx != activeRouteIdx &&
                            !failedRoutesInSession.contains(idx) &&
                            routes[idx].episodes.isNotEmpty()
                    }
                    if (nextRoute != null) {
                        val nextFlag = routes[nextRoute].flag
                        routeSwitchNotice = "原线路失效，已自动切换：$nextFlag"
                        activeRouteIdx = nextRoute
                        val maxIdx = (routes[nextRoute].episodes.size - 1).coerceAtLeast(0)
                        currentEpIdx = currentEpIdx.coerceIn(0, maxIdx)
                    } else {
                        videoLoading = false
                        val detailMsg = error.cause?.localizedMessage ?: error.localizedMessage ?: "未知错误"
                        playError = "当前线路播放失败（可点下方切换其他线路）：$detailMsg"
                    }
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            persistProgress()
            exoPlayer.removeListener(listener)
            exoPlayer.release()
            val act = context as? Activity
            act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            act?.window?.let { win ->
                // 退出播放页自动恢复系统亮度接管，避免把全局页面弄暗
                val lp = win.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                win.attributes = lp
                WindowCompat.getInsetsController(win, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // 定时同步播放进度并每 3 秒保存一次秒级续播位置
    LaunchedEffect(exoPlayer) {
        var tick = 0
        while (true) {
            if (!isDraggingBar && dragMode != PlayerDragMode.SEEK) {
                val dur = exoPlayer.duration
                val pos = exoPlayer.currentPosition
                if (dur > 0L) durationMs = dur
                if (pos >= 0L) currentPosMs = pos
            }
            tick++
            if (tick % 10 == 0 && exoPlayer.isPlaying) {
                persistProgress()
            }
            delay(300)
        }
    }

    // 控制栏 3.5 秒无操作自动隐藏
    LaunchedEffect(showControls, controlsTouchTick, isPlaying, isDraggingBar) {
        if (showControls && isPlaying && !isDraggingBar) {
            delay(3_500)
            showControls = false
        }
    }

    val playCurrentEpisode: suspend () -> Unit = {
        val rt = routes.getOrNull(activeRouteIdx)
        val ep = rt?.episodes?.getOrNull(currentEpIdx)
        if (rt != null && ep != null) {
            val epTitle = ep.name.ifEmpty { "第${currentEpIdx + 1}集" }
            val startSeekMs = if (!appliedInitialSeek && currentEpIdx == savedIndex && savedPositionMs > 3_000L) {
                appliedInitialSeek = true
                savedPositionMs
            } else {
                appliedInitialSeek = true
                0L
            }

            prefs.saveWatchProgress(
                key = historyKey,
                title = displayVod.title,
                episodeIndex = currentEpIdx,
                episodeTitle = epTitle,
                positionMs = startSeekMs,
                durationMs = 0L,
                coverUrl = displayVod.coverUrl,
                type = "vod",
                siteKey = siteKey,
                vodId = initialVod.id
            )

            videoLoading = true
            playError = ""
            fallbackUrl = ""
            usedFallback = false
            currentPosMs = startSeekMs
            durationMs = 0L
            exoPlayer.stop()

            val cacheKey = "${rt.flag}|${ep.url}"
            runCatching {
                val (primaryUrl, rawFallback) = prefetchedUrls[cacheKey]
                    ?: api.tvResolvePlay(siteKey, rt.flag, ep.url).also {
                        if (it.first.isNotEmpty()) prefetchedUrls[cacheKey] = it
                    }
                if (primaryUrl.isEmpty()) throw IllegalStateException("未解析到有效视频流")
                fallbackUrl = if (rawFallback != primaryUrl) rawFallback else ""
                exoPlayer.setMediaItem(MediaItem.fromUri(primaryUrl))
                exoPlayer.playbackParameters = PlaybackParameters(normalSpeed)
                if (startSeekMs > 0L) {
                    exoPlayer.seekTo(startSeekMs)
                }
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
            }.onFailure { err ->
                videoLoading = false
                playError = err.message ?: "解析播放地址失败，可切换其他线路"
            }
        }
    }

    LaunchedEffect(vodDetail, activeRouteIdx, currentEpIdx) {
        if (routes.isEmpty() || episodes.isEmpty()) return@LaunchedEffect
        playCurrentEpisode()

        val rt = routes.getOrNull(activeRouteIdx) ?: return@LaunchedEffect
        val nextEp = rt.episodes.getOrNull(currentEpIdx + 1) ?: return@LaunchedEffect
        val nextKey = "${rt.flag}|${nextEp.url}"
        if (!prefetchedUrls.containsKey(nextKey)) {
            while (true) {
                delay(3_000)
                val dur = exoPlayer.duration
                val pos = exoPlayer.currentPosition
                val nearEnd = dur > 0L && (pos * 100L / dur >= 65L || dur - pos <= 25_000L)
                if (nearEnd) {
                    runCatching {
                        val res = api.tvResolvePlay(siteKey, rt.flag, nextEp.url)
                        if (res.first.isNotEmpty()) {
                            if (prefetchedUrls.size >= 4) prefetchedUrls.clear()
                            prefetchedUrls[nextKey] = res
                        }
                    }
                    break
                }
            }
        }
    }

    val currentEpTitle = episodes.getOrNull(currentEpIdx)?.name.orEmpty()
        .ifEmpty { if (episodes.isNotEmpty()) "第${currentEpIdx + 1}集" else "" }
    val latestDurationMs by rememberUpdatedState(durationMs)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isLandscape) Color.Black else MaterialTheme.colorScheme.background)
    ) {
        if (!isLandscape) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black)
                    .statusBarsPadding()
            )
        }

        // 顶部 16:9 / 横屏全屏播放器容器
        Box(
            modifier = (if (isLandscape) {
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
            } else {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
            })
                .background(Color.Black)
                .onSizeChanged { sz ->
                    if (sz.width > 0) playerWidthPx = sz.width
                    if (sz.height > 0) playerHeightPx = sz.height
                }
                .pointerInput(Unit) {
                    // 去除 onDoubleTap 300ms 等待，单击即刻响应显隐控制栏
                    detectTapGestures(
                        onTap = {
                            if (showFullDrawer) {
                                showFullDrawer = false
                            } else {
                                showControls = !showControls
                                controlsTouchTick++
                            }
                        },
                        onLongPress = {
                            isLongPressFast = true
                            exoPlayer.playbackParameters = PlaybackParameters(2.0f)
                        },
                        onPress = {
                            tryAwaitRelease()
                            if (isLongPressFast) {
                                isLongPressFast = false
                                exoPlayer.playbackParameters = PlaybackParameters(normalSpeed)
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    var startPosMs = 0L
                    var totalDx = 0f
                    var totalDy = 0f
                    var startBrightness = 0.5f
                    var startVolFloat = 0.5f
                    var maxVol = 15
                    var startX = 0f

                    detectDragGestures(
                        onDragStart = { offset ->
                            dragMode = PlayerDragMode.NONE
                            startX = offset.x
                            totalDx = 0f
                            totalDy = 0f
                            startPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                            val act = context as? Activity
                            val curB = act?.window?.attributes?.screenBrightness ?: -1f
                            startBrightness = if (curB in 0.01f..1f) curB else 0.5f
                            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                            maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                            startVolFloat = am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol.toFloat()
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            totalDx += dragAmount.x
                            totalDy += dragAmount.y

                            if (dragMode == PlayerDragMode.NONE) {
                                if (abs(totalDx) > 18f || abs(totalDy) > 18f) {
                                    dragMode = if (abs(totalDx) >= abs(totalDy)) {
                                        PlayerDragMode.SEEK
                                    } else if (startX < playerWidthPx * 0.5f) {
                                        PlayerDragMode.BRIGHTNESS
                                    } else {
                                        PlayerDragMode.VOLUME
                                    }
                                }
                            }

                            when (dragMode) {
                                PlayerDragMode.SEEK -> {
                                    val dur = latestDurationMs
                                    if (dur > 0L) {
                                        val deltaMs = ((totalDx / playerWidthPx.toFloat()) * 90_000f).toLong()
                                        val target = (startPosMs + deltaMs).coerceIn(0L, dur)
                                        dragPreviewMs = target
                                        val sign = if (deltaMs >= 0L) "+" else "-"
                                        gestureHudText = "${formatDurationMs(target)} / ${formatDurationMs(dur)} (${sign}${abs(deltaMs) / 1000}s)"
                                        gestureHudProgress = target.toFloat() / dur.toFloat()
                                    }
                                }
                                PlayerDragMode.BRIGHTNESS -> {
                                    val delta = -totalDy / (playerHeightPx.toFloat().coerceAtLeast(1f) * 0.85f)
                                    val newB = (startBrightness + delta).coerceIn(0.05f, 1.0f)
                                    val act = context as? Activity
                                    act?.window?.let { win ->
                                        val lp = win.attributes
                                        lp.screenBrightness = newB
                                        win.attributes = lp
                                    }
                                    gestureHudText = "亮度 ${(newB * 100).toInt()}%"
                                    gestureHudProgress = newB
                                }
                                PlayerDragMode.VOLUME -> {
                                    val delta = -totalDy / (playerHeightPx.toFloat().coerceAtLeast(1f) * 0.85f)
                                    val newV = (startVolFloat + delta).coerceIn(0f, 1f)
                                    val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                                    am.setStreamVolume(
                                        AudioManager.STREAM_MUSIC,
                                        (newV * maxVol).toInt().coerceIn(0, maxVol),
                                        0
                                    )
                                    gestureHudText = "音量 ${(newV * 100).toInt()}%"
                                    gestureHudProgress = newV
                                }
                                PlayerDragMode.NONE -> Unit
                            }
                        },
                        onDragEnd = {
                            if (dragMode == PlayerDragMode.SEEK && latestDurationMs > 0L) {
                                currentPosMs = dragPreviewMs
                                exoPlayer.seekTo(dragPreviewMs)
                            }
                            dragMode = PlayerDragMode.NONE
                            gestureHudText = ""
                            gestureHudProgress = -1f
                        },
                        onDragCancel = {
                            dragMode = PlayerDragMode.NONE
                            gestureHudText = ""
                            gestureHudProgress = -1f
                        }
                    )
                }
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = false
                        keepScreenOn = true
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                update = { pv ->
                    val targetResize = if (fillScreen) {
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                    if (pv.resizeMode != targetResize) {
                        pv.resizeMode = targetResize
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            // 长按 2.0x 提示胶囊
            androidx.compose.animation.AnimatedVisibility(
                visible = isLongPressFast,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.68f))
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.FastForward, contentDescription = null, tint = ext.accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("2.0x 快进中", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            // 自动切线路轻提示胶囊
            if (routeSwitchNotice.isNotEmpty() && !isLongPressFast) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.68f))
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(routeSwitchNotice, color = Color.White, fontSize = 11.5.sp)
                }
            }

            // 手势调节居中浮层
            androidx.compose.animation.AnimatedVisibility(
                visible = dragMode != PlayerDragMode.NONE && gestureHudText.isNotEmpty(),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (dragMode == PlayerDragMode.BRIGHTNESS) {
                            Icon(Icons.Default.Brightness6, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                        } else if (dragMode == PlayerDragMode.VOLUME) {
                            Icon(Icons.Default.VolumeUp, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(text = gestureHudText, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (gestureHudProgress >= 0f) {
                        Spacer(Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .width(120.dp)
                                .height(3.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color.White.copy(alpha = 0.28f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(gestureHudProgress.coerceIn(0f, 1f))
                                    .fillMaxHeight()
                                    .background(ext.accent)
                            )
                        }
                    }
                }
            }

            // 清爽自定义顶/底控制栏 + 居中一键暂停/继续按钮
            androidx.compose.animation.AnimatedVisibility(
                visible = showControls && dragMode == PlayerDragMode.NONE,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                                )
                            )
                            .padding(horizontal = 6.dp, vertical = 4.dp),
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
                                text = displayVod.title,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (currentEpTitle.isNotEmpty()) {
                                val flagTag = activeRoute?.flag.orEmpty()
                                Text(
                                    text = if (flagTag.isNotEmpty()) "$currentEpTitle · $flagTag" else currentEpTitle,
                                    color = Color.White.copy(alpha = 0.78f),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        TextButton(
                            onClick = {
                                fillScreen = !fillScreen
                                controlsTouchTick++
                            }
                        ) {
                            Icon(Icons.Default.AspectRatio, contentDescription = "画面比例", tint = Color.White, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(if (fillScreen) "铺满" else "适应", color = Color.White, fontSize = 11.5.sp)
                        }
                        TextButton(
                            onClick = {
                                normalSpeed = when (normalSpeed) {
                                    1.0f -> 1.25f
                                    1.25f -> 1.5f
                                    1.5f -> 2.0f
                                    else -> 1.0f
                                }
                                exoPlayer.playbackParameters = PlaybackParameters(normalSpeed)
                                controlsTouchTick++
                            }
                        ) {
                            Icon(Icons.Default.Speed, contentDescription = "倍速", tint = Color.White, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("${normalSpeed}x", color = Color.White, fontSize = 11.5.sp)
                        }
                        if (isLandscape && episodes.isNotEmpty()) {
                            TextButton(
                                onClick = {
                                    showFullDrawer = true
                                    showControls = false
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Filled.List, contentDescription = "选集换源", tint = Color.White, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("选集", color = Color.White, fontSize = 11.5.sp)
                            }
                        }
                    }

                    // 居中圆形播放/暂停快捷按钮（未加载转圈时显示，触感比双击更直觉迅速）
                    if (!videoLoading && !detailLoading && playError.isEmpty() && detailError.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.45f))
                                .clickable {
                                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                    controlsTouchTick++
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "播放或暂停",
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }

                    // 底部播控条
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                                )
                            )
                            .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                controlsTouchTick++
                            }
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "播放/暂停",
                                tint = Color.White
                            )
                        }
                        if (currentEpIdx + 1 < episodes.size) {
                            IconButton(
                                onClick = {
                                    currentEpIdx += 1
                                    controlsTouchTick++
                                }
                            ) {
                                Icon(Icons.Default.SkipNext, contentDescription = "下一集", tint = Color.White)
                            }
                        }
                        Text(
                            text = formatDurationMs(if (isDraggingBar) dragPreviewMs else currentPosMs),
                            color = Color.White,
                            fontSize = 11.sp
                        )
                        ThinDraggableSeekBar(
                            positionMs = if (isDraggingBar) dragPreviewMs else currentPosMs,
                            durationMs = durationMs,
                            accentColor = ext.accent,
                            isDragging = isDraggingBar,
                            onDragStart = { targetMs ->
                                isDraggingBar = true
                                dragPreviewMs = targetMs
                            },
                            onDragMove = { targetMs ->
                                dragPreviewMs = targetMs
                            },
                            onDragEnd = { targetMs ->
                                isDraggingBar = false
                                currentPosMs = targetMs
                                exoPlayer.seekTo(targetMs)
                                controlsTouchTick++
                            },
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = formatDurationMs(durationMs),
                            color = Color.White.copy(alpha = 0.75f),
                            fontSize = 11.sp
                        )
                        IconButton(onClick = { applyOrientation(!isLandscape) }) {
                            Icon(
                                imageVector = if (isLandscape) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                contentDescription = "全屏",
                                tint = Color.White
                            )
                        }
                    }
                }
            }

            if ((videoLoading || detailLoading) && playError.isEmpty() && detailError.isEmpty()) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(32.dp),
                    strokeWidth = 2.5.dp,
                    color = ext.accent
                )
            }

            if (playError.isNotEmpty() || detailError.isNotEmpty()) {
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
                        Text(
                            text = playError.ifEmpty { detailError },
                            color = Color.White,
                            fontSize = 12.5.sp
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = { scope.launch { playCurrentEpisode() } },
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ext.accent)
                        ) {
                            Text("重试", color = Color.White, fontSize = 12.5.sp)
                        }
                    }
                }
            }

            // 横屏全屏态下的右侧半透明「选集/换线路」抽屉
            androidx.compose.animation.AnimatedVisibility(
                visible = isLandscape && showFullDrawer,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.CenterEnd)
            ) {
                Surface(
                    color = Color(0xE6141518),
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(320.dp)
                        .clickable(enabled = false) {}
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                    ) {
                        Text("切换线路", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            lazyRowItemsIndexed(routes) { idx, rt ->
                                val selected = idx == activeRouteIdx
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (selected) ext.accent else Color.White.copy(alpha = 0.14f))
                                        .clickable {
                                            if (activeRouteIdx != idx) {
                                                activeRouteIdx = idx
                                                val maxIdx = (rt.episodes.size - 1).coerceAtLeast(0)
                                                currentEpIdx = currentEpIdx.coerceIn(0, maxIdx)
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(rt.flag, color = Color.White, fontSize = 12.sp)
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text("选集（共 ${episodes.size} 集）", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            itemsIndexed(episodes) { idx, ep ->
                                val selected = idx == currentEpIdx
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (selected) ext.accent else Color.White.copy(alpha = 0.14f))
                                        .clickable {
                                            currentEpIdx = idx
                                            showFullDrawer = false
                                        }
                                        .padding(vertical = 9.dp, horizontal = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = ep.name.ifEmpty { "第${idx + 1}集" },
                                        color = Color.White,
                                        fontSize = 11.5.sp,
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

        // B站播放页下半屏
        if (!isLandscape) {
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
                            text = displayVod.title,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (savedPositionMs > 3_000L && currentEpIdx == savedIndex) {
                            Spacer(Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(ext.softAccentBg)
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "已续播 ${formatDurationMs(savedPositionMs)}",
                                    color = ext.accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                        if (currentEpIdx + 1 < episodes.size) {
                            Spacer(Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(ext.softAccentBg)
                                    .clickable { currentEpIdx += 1 }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text("下一集", color = ext.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    val meta = listOfNotNull(
                        displayVod.year.takeIf { it.isNotEmpty() },
                        displayVod.area.takeIf { it.isNotEmpty() },
                        displayVod.remarks.takeIf { it.isNotEmpty() },
                        displayVod.siteName.takeIf { it.isNotEmpty() }
                    ).joinToString(" · ")
                    if (meta.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(text = meta, fontSize = 12.sp, color = ext.accent)
                    }

                    if (displayVod.content.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = displayVod.content,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (introExpanded) 8 else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { introExpanded = !introExpanded }
                        )
                    }

                    if (routes.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "线路",
                                fontSize = 12.sp,
                                color = ext.textMuted,
                                modifier = Modifier.padding(end = 8.dp)
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                lazyRowItemsIndexed(routes) { idx, rt ->
                                    ElegantPillChip(
                                        text = rt.flag,
                                        selected = idx == activeRouteIdx,
                                        onClick = {
                                            if (activeRouteIdx != idx) {
                                                activeRouteIdx = idx
                                                val maxIdx = (rt.episodes.size - 1).coerceAtLeast(0)
                                                currentEpIdx = currentEpIdx.coerceIn(0, maxIdx)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = ext.divider)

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
                        if (episodes.isNotEmpty()) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "共 ${episodes.size} 集",
                                fontSize = 12.sp,
                                color = ext.textMuted,
                                modifier = Modifier.weight(1f)
                            )
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(ext.inputBg)
                                    .clickable { descSort = !descSort }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SwapVert,
                                    contentDescription = "切换正倒序",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = if (descSort) "倒序" else "正序",
                                    fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    when {
                        detailLoading -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(strokeWidth = 2.5.dp, color = ext.accent)
                            }
                        }
                        episodes.isEmpty() -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = detailError.ifEmpty { "当前站点暂未返回可播放选集" },
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        else -> {
                            val displayIndices = remember(episodes.size, descSort) {
                                if (descSort) (episodes.lastIndex downTo 0).toList() else episodes.indices.toList()
                            }
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(4),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(bottom = 16.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                itemsIndexed(displayIndices) { _, epIdx ->
                                    val ep = episodes[epIdx]
                                    val selected = epIdx == currentEpIdx
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (selected) ext.softAccentBg else ext.inputBg)
                                            .clickable { currentEpIdx = epIdx }
                                            .padding(vertical = 10.dp, horizontal = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = ep.name.ifEmpty { "第${epIdx + 1}集" },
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
        }
    }
}
