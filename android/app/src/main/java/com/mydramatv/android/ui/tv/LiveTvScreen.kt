package com.mydramatv.android.ui.tv

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.mydramatv.android.data.ApiClient
import com.mydramatv.android.data.LiveChannel
import com.mydramatv.android.data.LiveGroup
import com.mydramatv.android.data.LocalPrefs
import com.mydramatv.android.ui.LiveTabState
import com.mydramatv.android.ui.components.CapsuleSearchBar
import com.mydramatv.android.ui.components.ElegantPillChip
import com.mydramatv.android.ui.components.ObserveLifecyclePause
import com.mydramatv.android.ui.components.SoftIconButton
import com.mydramatv.android.ui.components.buildPlaybackExoPlayer
import com.mydramatv.android.ui.theme.LocalAppColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 电视直播播放器与频道表界面：
 * - 严格按需起播，进入页面未点击频道前不发起视频流连接，退出页面立即释放播放器断流省流量
 * - 统一采用定制透明浮层控制器、左亮度/右音量滑动手势、多备用路线自动切换与横屏全屏控制
 * - 支持频道关键词快速过滤、星标收藏频道分组及内置公开直播源一键切换
 *
 * @param api Go 内核 HTTP API 客户端
 * @param prefs 本地收藏与偏好存储
 * @param state 跨 Tab 复用的直播频道表状态容器
 * @param liveUrl 当前配置的 M3U/TXT 直播源地址
 * @param darkTheme 当前是否处于深色模式
 * @param onToggleTheme 切换日夜主题回调
 * @param onOpenSettings 打开设置页回调
 * @param onSaveLiveUrl 保存直播源地址回调
 * @param onFullscreenChange 全屏状态变更回调，用于隐藏外部底部导航栏
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun LiveTvScreen(
    api: ApiClient,
    prefs: LocalPrefs,
    state: LiveTabState,
    liveUrl: String,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit,
    onSaveLiveUrl: (String) -> Unit,
    onFullscreenChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    val scope = rememberCoroutineScope()
    val ext = LocalAppColors.current

    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var favorites by remember { mutableStateOf(prefs.getLiveFavorites()) }

    var activeChannel by remember { mutableStateOf<LiveChannel?>(null) }
    var urlIdx by remember { mutableIntStateOf(0) }
    var isFullscreen by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(false) }
    var playerError by remember { mutableStateOf("") }
    var showOverlay by remember { mutableStateOf(true) }
    var showSourceSheet by remember { mutableStateOf(false) }
    var gestureHudText by remember { mutableStateOf("") }
    var usedProxyForCurrentLine by remember { mutableStateOf(false) }
    var behindWindowRetryCount by remember { mutableIntStateOf(0) }
    var streamEndedRetryCount by remember { mutableIntStateOf(0) }

    val exoPlayer = remember {
        buildPlaybackExoPlayer(
            context = context,
            minBufferMs = 4_000,
            maxBufferMs = 12_000,
            startBufferMs = 700,
            rebufferMs = 1_500,
            seekClosestSync = false,
            targetBufferBytes = 6 * 1024 * 1024,
            backBufferMs = 0,
            minRetryCount = 4
        )
    }

    ObserveLifecyclePause(exoPlayer)

    val startChannelStream: (LiveChannel, Int, Boolean) -> Unit = { ch, idx, forceProxy ->
        if (ch.urls.isNotEmpty()) {
            val safeIdx = idx.coerceIn(0, ch.urls.lastIndex)
            val rawUrl = ch.urls[safeIdx]
            val useProxy = forceProxy || ch.headers.isNotEmpty()
            activeChannel = ch
            urlIdx = safeIdx
            playerError = ""
            showOverlay = true
            usedProxyForCurrentLine = useProxy
            if (useProxy) {
                scope.launch {
                    val resolved = runCatching {
                        api.tvResolveLivePlay(rawUrl, ch.headers)
                    }.getOrDefault(rawUrl)
                    if (activeChannel?.name == ch.name && urlIdx == safeIdx) {
                        exoPlayer.setMediaItem(MediaItem.fromUri(resolved))
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = true
                    }
                }
            } else {
                exoPlayer.setMediaItem(MediaItem.fromUri(rawUrl))
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
            }
        }
    }

    // 离开直播 Tab 立即断流释放，并恢复系统栏与屏幕亮度
    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    behindWindowRetryCount = 0
                    streamEndedRetryCount = 0
                } else if (playbackState == Player.STATE_ENDED) {
                    val ch = activeChannel
                    if (ch != null && streamEndedRetryCount < 1) {
                        streamEndedRetryCount += 1
                        startChannelStream(ch, urlIdx, true)
                    } else if (ch != null && urlIdx + 1 < ch.urls.size) {
                        behindWindowRetryCount = 0
                        streamEndedRetryCount = 0
                        startChannelStream(ch, urlIdx + 1, false)
                    } else if (ch != null) {
                        playerError = "直播流已断开，点击下方按钮重连"
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val ch = activeChannel
                when {
                    error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && behindWindowRetryCount < 3 -> {
                        behindWindowRetryCount += 1
                        playerError = ""
                        exoPlayer.seekToDefaultPosition()
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = true
                    }
                    ch != null && !usedProxyForCurrentLine -> {
                        startChannelStream(ch, urlIdx, true)
                    }
                    ch != null && urlIdx + 1 < ch.urls.size -> {
                        behindWindowRetryCount = 0
                        streamEndedRetryCount = 0
                        startChannelStream(ch, urlIdx + 1, false)
                    }
                    else -> {
                        playerError = "频道信号暂不可用，请切换备用线路或其他频道"
                    }
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            onFullscreenChange(false)
            activity?.let { act ->
                val lp = act.window.attributes
                if (lp.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                    lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    act.window.attributes = lp
                }
                val ctrl = WindowCompat.getInsetsController(act.window, act.window.decorView)
                ctrl.show(WindowInsetsCompat.Type.systemBars())
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            exoPlayer.removeListener(listener)
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            exoPlayer.release()
        }
    }

    // 同步全屏横屏系统栏隐藏与恢复
    LaunchedEffect(isFullscreen) {
        onFullscreenChange(isFullscreen)
        activity?.let { act ->
            val ctrl = WindowCompat.getInsetsController(act.window, act.window.decorView)
            if (isFullscreen) {
                ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                ctrl.hide(WindowInsetsCompat.Type.systemBars())
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ctrl.show(WindowInsetsCompat.Type.systemBars())
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    BackHandler(enabled = isFullscreen) {
        isFullscreen = false
    }

    LaunchedEffect(showOverlay, isPlaying, activeChannel) {
        if (showOverlay && isPlaying && activeChannel != null) {
            delay(4_000)
            showOverlay = false
        }
    }

    LaunchedEffect(gestureHudText) {
        if (gestureHudText.isNotEmpty()) {
            delay(1_100)
            gestureHudText = ""
        }
    }

    val reloadLive: suspend (String, Boolean) -> Unit = { url, force ->
        loading = true
        errorMsg = ""
        try {
            val candidates = buildList {
                if (url.isNotEmpty()) add(url)
                if (!force) {
                    LocalPrefs.PUBLIC_LIVE_PRESETS.forEach { (_, presetUrl) ->
                        if (presetUrl.isNotEmpty() && presetUrl != url) add(presetUrl)
                    }
                }
            }
            var lastErr: String = ""
            var successLoaded = false
            for (candidate in candidates) {
                runCatching { api.tvLoadLive(candidate, force) }
                    .onSuccess { loaded ->
                        if (loaded.isNotEmpty()) {
                            state.groups = loaded
                            state.loadedLiveUrl = candidate
                            if (candidate != url) {
                                onSaveLiveUrl(candidate)
                            }
                            successLoaded = true
                        }
                    }
                    .onFailure { e ->
                        lastErr = e.message ?: "直播列表加载失败"
                    }
                if (successLoaded) break
            }
            if (!successLoaded) {
                errorMsg = lastErr.ifEmpty { "当前直播源暂无有效频道，请点击右上角切换其他公开源" }
            }
        } finally {
            loading = false
        }
    }

    LaunchedEffect(liveUrl) {
        if (state.loadedLiveUrl != liveUrl || state.groups.isEmpty()) {
            reloadLive(liveUrl, false)
        }
    }

    val playChannel: (LiveChannel, Int) -> Unit = { ch, idx ->
        behindWindowRetryCount = 0
        streamEndedRetryCount = 0
        startChannelStream(ch, idx, false)
    }

    // 承接从首页点击直播卡片跳入的频道并自动起播
    LaunchedEffect(state.pendingChannel, state.groups.size) {
        val pending = state.pendingChannel
        if (pending != null) {
            state.pendingChannel = null
            playChannel(pending, 0)
        }
    }

    // 拼接收藏虚拟分组 + 实际解析分组
    val allChannelsFlat = remember(state.groups) {
        state.groups.flatMap { it.channels }
    }
    val favoriteChannels = remember(allChannelsFlat, favorites) {
        allChannelsFlat.filter { it.name in favorites }.distinctBy { it.name }
    }
    val displayGroups = remember(state.groups, favoriteChannels) {
        buildList {
            add(LiveGroup(name = "★ 收藏", channels = favoriteChannels))
            addAll(state.groups)
        }
    }
    LaunchedEffect(state.groups.size) {
        if (state.groups.isNotEmpty() && state.selectedGroupIdx == 0 && favoriteChannels.isEmpty()) {
            state.selectedGroupIdx = 1
        }
    }
    val safeGroupIdx = state.selectedGroupIdx.coerceIn(0, (displayGroups.size - 1).coerceAtLeast(0))
    val searchQ = state.searchQuery.trim()
    val visibleChannels = remember(displayGroups, safeGroupIdx, searchQ, allChannelsFlat) {
        if (searchQ.isNotEmpty()) {
            allChannelsFlat.filter { it.name.contains(searchQ, ignoreCase = true) }
        } else {
            displayGroups.getOrNull(safeGroupIdx)?.channels ?: emptyList()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isFullscreen) Color.Black else MaterialTheme.colorScheme.background)
    ) {
        // 顶部状态栏占位（仅非全屏展示紧凑标题行，节省空间给播放器）
        if (!isFullscreen) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ext.barBg)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.LiveTv,
                    contentDescription = null,
                    tint = ext.accent,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = "电视直播",
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.width(8.dp))
                CapsuleSearchBar(
                    value = state.searchQuery,
                    onValueChange = { state.searchQuery = it },
                    placeholder = "搜索电视频道...",
                    onSearch = {},
                    onClear = { state.searchQuery = "" },
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(4.dp))
                SoftIconButton(onClick = { showSourceSheet = true }) {
                    Icon(
                        imageVector = Icons.Default.SwapHoriz,
                        contentDescription = "切换直播源",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                }
                SoftIconButton(onClick = { scope.launch { reloadLive(liveUrl, true) } }) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "刷新列表",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        // 视频播放舞台（16:9 或全屏填满）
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
                .pointerInput(activeChannel) {
                    detectTapGestures(
                        onTap = {
                            if (activeChannel != null) {
                                showOverlay = !showOverlay
                            }
                        }
                    )
                }
                .pointerInput(activeChannel, activity) {
                    if (activeChannel == null) return@pointerInput
                    var accumulatedY = 0f
                    var isLeftSide = true
                    var startVol = 0
                    var startBright = 0.5f
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            accumulatedY = 0f
                            isLeftSide = offset.x < size.width / 2f
                            startVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                            val curBright = activity?.window?.attributes?.screenBrightness ?: -1f
                            startBright = if (curBright < 0f) 0.5f else curBright
                        },
                        onVerticalDrag = { _, dragAmount ->
                            accumulatedY -= dragAmount
                            val deltaRatio = accumulatedY / size.height.coerceAtLeast(1)
                            if (isLeftSide) {
                                val nextBright = (startBright + deltaRatio * 1.15f).coerceIn(0.05f, 1f)
                                activity?.let { act ->
                                    val lp = act.window.attributes
                                    lp.screenBrightness = nextBright
                                    act.window.attributes = lp
                                }
                                gestureHudText = "亮度 ${(nextBright * 100).roundToInt()}%"
                            } else {
                                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                val nextVol = (startVol + (deltaRatio * maxVol).roundToInt()).coerceIn(0, maxVol)
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                gestureHudText = "音量 ${(nextVol * 100f / maxVol).roundToInt()}%"
                            }
                        }
                    )
                }
        ) {
            if (activeChannel == null) {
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
                        text = "点击下方任意频道即可流畅起播",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 12.5.sp
                    )
                }
            } else {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            layoutParams = FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT
                            )
                            player = exoPlayer
                        }
                    },
                    update = { view ->
                        if (view.player !== exoPlayer) {
                            view.player = exoPlayer
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                if (isBuffering) {
                    CircularProgressIndicator(
                        color = ext.accent,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier
                            .size(34.dp)
                            .align(Alignment.Center)
                    )
                }

                if (playerError.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color.Black.copy(alpha = 0.75f),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(playerError, color = Color.White, fontSize = 12.5.sp)
                            Spacer(Modifier.height(8.dp))
                            TextButton(
                                onClick = {
                                    activeChannel?.let { ch ->
                                        val nextIdx = if (ch.urls.size > 1) (urlIdx + 1) % ch.urls.size else 0
                                        playChannel(ch, nextIdx)
                                    }
                                }
                            ) {
                                Text("切换线路 / 重试", color = ext.accent, fontSize = 12.sp)
                            }
                        }
                    }
                }

                // 手势亮度/音量 HUD
                if (gestureHudText.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color.Black.copy(alpha = 0.72f),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (gestureHudText.startsWith("亮度")) {
                                    Icons.Default.BrightnessHigh
                                } else {
                                    Icons.Default.VolumeUp
                                },
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = gestureHudText,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // 定制透明播放浮层
                androidx.compose.animation.AnimatedVisibility(
                    visible = showOverlay,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.fillMaxSize()
                ) {
                    val ch = activeChannel!!
                    Box(modifier = Modifier.fillMaxSize()) {
                        // 顶部渐变与频道信息
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)
                                    )
                                )
                                .padding(
                                    horizontal = 10.dp,
                                    vertical = if (isFullscreen) 14.dp else 8.dp
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isFullscreen) {
                                IconButton(
                                    onClick = { isFullscreen = false },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "退出全屏",
                                        tint = Color.White
                                    )
                                }
                                Spacer(Modifier.width(4.dp))
                            }
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF22C55E))
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = ch.name,
                                color = Color.White,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (ch.urls.size > 1) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = Color.White.copy(alpha = 0.18f),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable {
                                            playChannel(ch, (urlIdx + 1) % ch.urls.size)
                                        }
                                ) {
                                    Text(
                                        text = "线路 ${urlIdx + 1}/${ch.urls.size}",
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }

                        // 底部渐变与播放/收藏/全屏控制条
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))
                                    )
                                )
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlaying) "暂停" else "播放",
                                    tint = Color.White
                                )
                            }
                            Text(
                                text = "直播中",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 11.5.sp
                            )
                            Spacer(Modifier.weight(1f))
                            val isFav = ch.name in favorites
                            IconButton(
                                onClick = { favorites = prefs.toggleLiveFavorite(ch.name) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = if (isFav) Icons.Default.Star else Icons.Default.StarBorder,
                                    contentDescription = "收藏频道",
                                    tint = if (isFav) Color(0xFFFFB400) else Color.White
                                )
                            }
                            IconButton(
                                onClick = { isFullscreen = !isFullscreen },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = if (isFullscreen) {
                                        Icons.Default.FullscreenExit
                                    } else {
                                        Icons.Default.Fullscreen
                                    },
                                    contentDescription = "全屏切换",
                                    tint = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }

        // 下方分组与频道列表（非全屏展示）
        if (!isFullscreen) {
            if (displayGroups.isNotEmpty() && searchQ.isEmpty()) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ext.barBg)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(displayGroups, key = { idx, g -> "${g.name}_$idx" }) { idx, group ->
                        ElegantPillChip(
                            text = "${group.name} (${group.channels.size})",
                            selected = safeGroupIdx == idx,
                            onClick = { state.selectedGroupIdx = idx }
                        )
                    }
                }
                HorizontalDivider(color = ext.divider, thickness = 0.5.dp)
            }

            when {
                loading && state.groups.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = ext.accent, strokeWidth = 2.5.dp)
                    }
                }
                errorMsg.isNotEmpty() && state.groups.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(errorMsg, color = ext.textMuted, fontSize = 13.sp)
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { scope.launch { reloadLive(liveUrl, true) } },
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text("重新加载", fontSize = 12.5.sp)
                                }
                                Button(
                                    onClick = { showSourceSheet = true },
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text("换个直播源", fontSize = 12.5.sp)
                                }
                            }
                        }
                    }
                }
                else -> {
                    if (visibleChannels.isEmpty() && safeGroupIdx == 0 && searchQ.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "点击任意频道右侧 ☆ 即可收藏到此处",
                                color = ext.textMuted,
                                fontSize = 13.sp
                            )
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(
                                items = visibleChannels,
                                key = { idx, ch -> "${ch.name}_${ch.group}_$idx" }
                            ) { _, ch ->
                                val isActive = activeChannel?.name == ch.name
                                val isFav = ch.name in favorites
                                LiveChannelRowCard(
                                    channel = ch,
                                    isActive = isActive,
                                    isFavorite = isFav,
                                    onPlay = { playChannel(ch, 0) },
                                    onToggleFavorite = { favorites = prefs.toggleLiveFavorite(ch.name) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSourceSheet) {
        AlertDialog(
            onDismissRequest = { showSourceSheet = false },
            title = { Text("切换内置公开直播源", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LocalPrefs.PUBLIC_LIVE_PRESETS.forEach { (label, url) ->
                        val selected = url == liveUrl
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) ext.softAccentBg else ext.inputBg,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    showSourceSheet = false
                                    onSaveLiveUrl(url)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 13.5.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) ext.accent else MaterialTheme.colorScheme.onSurface
                                )
                                if (selected) {
                                    Text("当前", fontSize = 11.sp, color = ext.accent)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSourceSheet = false }) {
                    Text("关闭")
                }
            }
        )
    }
}

/**
 * 直播频道列表单行卡片：展示台标/分类缩写徽章、频道名称、备用路线数及收藏星标。
 *
 * @param channel 频道数据模型
 * @param isActive 当前是否正在播放该频道
 * @param isFavorite 是否已被用户星标收藏
 * @param onPlay 点击切换播放该频道
 * @param onToggleFavorite 点击星标切换收藏状态
 */
@Composable
private fun LiveChannelRowCard(
    channel: LiveChannel,
    isActive: Boolean,
    isFavorite: Boolean,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val ext = LocalAppColors.current
    Surface(
        shape = RoundedCornerShape(11.dp),
        color = if (isActive) ext.softAccentBg else MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 0.5.dp,
                color = if (isActive) ext.accent.copy(alpha = 0.45f) else ext.divider,
                shape = RoundedCornerShape(11.dp)
            )
            .clip(RoundedCornerShape(11.dp))
            .clickable(onClick = onPlay)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isActive) ext.accent.copy(alpha = 0.16f) else ext.inputBg),
                contentAlignment = Alignment.Center
            ) {
                if (channel.logo.isNotEmpty()) {
                    AsyncImage(
                        model = channel.logo,
                        contentDescription = channel.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(4.dp)
                    )
                } else {
                    val badge = when {
                        channel.name.contains("CCTV", ignoreCase = true) -> "CCTV"
                        channel.name.contains("卫视") -> "卫视"
                        else -> channel.name.take(2)
                    }
                    Text(
                        text = badge,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isActive) ext.accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = channel.name,
                    fontSize = 13.5.sp,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                    color = if (isActive) ext.accent else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                val meta = buildString {
                    if (channel.group.isNotEmpty()) append(channel.group).append(" · ")
                    append("${channel.urls.size} 条路线")
                }
                Text(
                    text = meta,
                    fontSize = 11.sp,
                    color = ext.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = "收藏",
                    tint = if (isFavorite) Color(0xFFFFB400) else ext.textMuted,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
