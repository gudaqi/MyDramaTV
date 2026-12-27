package com.mydramatv.tv.ui.player

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.mydramatv.tv.data.*
import com.mydramatv.tv.ui.components.*
import com.mydramatv.tv.ui.theme.TvColors
import kotlinx.coroutines.delay

/**
 * 播放器启动目标密封模型：统一承接「影视点播」与「红果短剧」两种点播大屏播放。
 */
sealed class TvPlayerTarget {
    /**
     * 影视点播播放目标。
     */
    data class Vod(val item: VodItem) : TvPlayerTarget()

    /**
     * 红果短剧播放目标。
     */
    data class Drama(val series: DramaSeries) : TvPlayerTarget()
}

/**
 * TV 端全屏影院点播 & 短剧播放器：
 * - 自动读取并续播上次集数与精确秒级进度，定时保存播放记录；
 * - 遥控器 OK 暂停/播放，左/右键快退/快进 15 秒，下键呼出选集/线路/倍速面板，返回键先关面板再退出；
 * - 集尾自动连播下一集；影视代理流失败自动回退原始直链兜底。
 *
 * @param apiClient 本地 Go 核心服务 API 客户端
 * @param prefs 本地偏好与续播记录管理器
 * @param target 待播放目标（影视点播或红果短剧）
 * @param onBack 退出播放器回调
 */
@OptIn(UnstableApi::class)
@Composable
fun TvVodPlayerScreen(
    apiClient: ApiClient,
    prefs: LocalPrefs,
    target: TvPlayerTarget,
    onBack: () -> Unit
) {
    val context = LocalContext.current

    // 统一剧集与线路元数据
    val recordKey = remember(target) {
        when (target) {
            is TvPlayerTarget.Vod -> "vod:${target.item.siteKey}:${target.item.id}"
            is TvPlayerTarget.Drama -> "hg:${target.series.id}"
        }
    }
    val title = remember(target) {
        when (target) {
            is TvPlayerTarget.Vod -> target.item.title
            is TvPlayerTarget.Drama -> target.series.title
        }
    }
    val coverUrl = remember(target) {
        when (target) {
            is TvPlayerTarget.Vod -> target.item.coverUrl
            is TvPlayerTarget.Drama -> target.series.coverUrl
        }
    }

    var vodRoutes by remember { mutableStateOf<List<VodPlayRoute>>(emptyList()) }
    var activeRouteIdx by remember { mutableIntStateOf(0) }
    var dramaEpisodes by remember { mutableStateOf<List<DramaEpisode>>(emptyList()) }
    var currentEpIdx by remember { mutableIntStateOf(0) }
    var pendingSeekMs by remember { mutableLongStateOf(0L) }

    var loadingMeta by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf("") }
    var fallbackRawUrl by remember { mutableStateOf("") }
    var usedFallback by remember { mutableStateOf(false) }

    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }

    var showOverlay by remember { mutableStateOf(true) }
    var showPanel by remember { mutableStateOf(false) }
    var overlayTrigger by remember { mutableIntStateOf(0) }
    var seekHudText by remember { mutableStateOf("") }

    val rootFocusRequester = remember { FocusRequester() }

    val episodeTitles: List<String> = remember(target, vodRoutes, activeRouteIdx, dramaEpisodes) {
        when (target) {
            is TvPlayerTarget.Vod -> vodRoutes.getOrNull(activeRouteIdx)?.episodes?.map { it.name }.orEmpty()
            is TvPlayerTarget.Drama -> dramaEpisodes.map { it.title.ifEmpty { "第 ${it.index} 集" } }
        }
    }

    val exoPlayer = remember {
        buildTvExoPlayer(
            context = context,
            minBufferMs = 4000,
            maxBufferMs = 20000,
            startBufferMs = 1500,
            rebufferMs = 2500,
            seekClosestSync = true,
            targetBufferBytes = 16 * 1024 * 1024,
            backBufferMs = 2000,
            minRetryCount = 3
        )
    }

    ObserveTvLifecyclePause(exoPlayer)

    /**
     * 将当前播放进度保存到本机 SharedPreferences，供首页与「我的」页面秒级续播。
     */
    fun persistCurrentProgress() {
        val epName = episodeTitles.getOrNull(currentEpIdx).orEmpty()
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val dur = exoPlayer.duration.coerceAtLeast(0L)
        when (target) {
            is TvPlayerTarget.Vod -> prefs.saveWatchProgress(
                key = recordKey,
                title = title,
                episodeIndex = currentEpIdx,
                episodeTitle = epName,
                positionMs = pos,
                durationMs = dur,
                coverUrl = coverUrl,
                type = "vod",
                siteKey = target.item.siteKey,
                vodId = target.item.id
            )
            is TvPlayerTarget.Drama -> prefs.saveWatchProgress(
                key = recordKey,
                title = title,
                episodeIndex = currentEpIdx,
                episodeTitle = epName,
                positionMs = pos,
                durationMs = dur,
                coverUrl = coverUrl,
                type = "hg",
                vodId = target.series.id
            )
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    errorMsg = ""
                    if (pendingSeekMs > 2000L && exoPlayer.duration > pendingSeekMs + 2000L) {
                        exoPlayer.seekTo(pendingSeekMs)
                        pendingSeekMs = 0L
                    }
                } else if (playbackState == Player.STATE_ENDED) {
                    // 自动连播下一集
                    if (currentEpIdx + 1 < episodeTitles.size) {
                        currentEpIdx += 1
                    }
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!usedFallback && fallbackRawUrl.isNotEmpty()) {
                    usedFallback = true
                    exoPlayer.setMediaItem(MediaItem.fromUri(fallbackRawUrl))
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = true
                } else {
                    isBuffering = false
                    errorMsg = "播放出错：${error.errorCodeName}，请按下键切换其他线路或分集"
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            persistCurrentProgress()
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // 首次加载剧集与线路元数据，并恢复本机续播位置
    LaunchedEffect(target) {
        loadingMeta = true
        errorMsg = ""
        val saved = prefs.getWatchProgress(recordKey)
        runCatching {
            when (target) {
                is TvPlayerTarget.Vod -> {
                    val detail = apiClient.tvDetail(target.item.siteKey, target.item.id)
                    vodRoutes = detail.routes.filter { it.episodes.isNotEmpty() }
                    activeRouteIdx = 0
                    val maxIdx = (vodRoutes.firstOrNull()?.episodes?.size ?: 1) - 1
                    currentEpIdx = (saved?.episodeIndex ?: 0).coerceIn(0, maxIdx.coerceAtLeast(0))
                    pendingSeekMs = saved?.positionMs ?: 0L
                }
                is TvPlayerTarget.Drama -> {
                    val eps = apiClient.hgEpisodes(target.series.id)
                    dramaEpisodes = eps
                    val maxIdx = (eps.size - 1).coerceAtLeast(0)
                    currentEpIdx = (saved?.episodeIndex ?: 0).coerceIn(0, maxIdx)
                    pendingSeekMs = saved?.positionMs ?: 0L
                }
            }
        }.onFailure { err ->
            errorMsg = err.message ?: "获取选集列表失败"
        }
        loadingMeta = false
    }

    // 当前分集或线路变化时解析真实播放地址并起播
    LaunchedEffect(loadingMeta, activeRouteIdx, currentEpIdx) {
        if (loadingMeta) return@LaunchedEffect
        isBuffering = true
        errorMsg = ""
        usedFallback = false
        fallbackRawUrl = ""
        showOverlay = true
        overlayTrigger += 1

        runCatching {
            when (target) {
                is TvPlayerTarget.Vod -> {
                    val route = vodRoutes.getOrNull(activeRouteIdx)
                    val ep = route?.episodes?.getOrNull(currentEpIdx)
                        ?: throw IllegalStateException("暂无可用播放分集")
                    val (proxyUrl, rawUrl) = apiClient.tvResolvePlay(
                        siteKey = target.item.siteKey,
                        flag = route.flag,
                        epUrl = ep.url
                    )
                    fallbackRawUrl = rawUrl
                    proxyUrl.ifEmpty { rawUrl }
                }
                is TvPlayerTarget.Drama -> {
                    val ep = dramaEpisodes.getOrNull(currentEpIdx)
                        ?: throw IllegalStateException("暂无可用短剧分集")
                    val playInfo = apiClient.hgResolvePlay(ep.id)
                    playInfo.playUrl
                }
            }
        }.onSuccess { url ->
            if (url.isEmpty()) {
                errorMsg = "未解析到可用播放地址"
                isBuffering = false
            } else {
                exoPlayer.setMediaItem(MediaItem.fromUri(url))
                exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
            }
        }.onFailure { err ->
            isBuffering = false
            errorMsg = err.message ?: "解析播放地址失败"
        }
    }

    // 实时进度轮询与每 5 秒自动持久化续播记录
    LaunchedEffect(exoPlayer) {
        var tick = 0
        while (true) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            tick++
            if (tick % 5 == 0 && durationMs > 0L) {
                persistCurrentProgress()
            }
            delay(1000L)
        }
    }

    // 控制栏 4.5 秒自动隐藏
    LaunchedEffect(overlayTrigger, showPanel, isPlaying) {
        if (showOverlay && !showPanel && isPlaying) {
            delay(4500L)
            showOverlay = false
        }
    }

    // 快进/快退提示 1.5 秒自动消失
    LaunchedEffect(seekHudText) {
        if (seekHudText.isNotEmpty()) {
            delay(1500L)
            seekHudText = ""
        }
    }

    // 面板关闭时归还焦点给播放器根容器
    LaunchedEffect(showPanel) {
        if (!showPanel) {
            runCatching { rootFocusRequester.requestFocus() }
        }
    }

    BackHandler {
        if (showPanel) {
            showPanel = false
        } else {
            persistCurrentProgress()
            onBack()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (showPanel || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause -> {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        showOverlay = true
                        overlayTrigger += 1
                        true
                    }
                    Key.DirectionLeft -> {
                        val nextPos = (exoPlayer.currentPosition - 15_000L).coerceAtLeast(0L)
                        exoPlayer.seekTo(nextPos)
                        positionMs = nextPos
                        seekHudText = "快退 15 秒 · ${formatDurationMs(nextPos)}"
                        showOverlay = true
                        overlayTrigger += 1
                        true
                    }
                    Key.DirectionRight -> {
                        val dur = exoPlayer.duration.coerceAtLeast(0L)
                        val nextPos = if (dur > 0L) {
                            (exoPlayer.currentPosition + 15_000L).coerceAtMost(dur)
                        } else {
                            exoPlayer.currentPosition + 15_000L
                        }
                        exoPlayer.seekTo(nextPos)
                        positionMs = nextPos
                        seekHudText = "快进 15 秒 · ${formatDurationMs(nextPos)}"
                        showOverlay = true
                        overlayTrigger += 1
                        true
                    }
                    Key.DirectionDown -> {
                        showPanel = true
                        showOverlay = true
                        true
                    }
                    Key.DirectionUp -> {
                        showOverlay = !showOverlay
                        overlayTrigger += 1
                        true
                    }
                    else -> false
                }
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    keepScreenOn = true
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // 加载缓冲提示
        if ((loadingMeta || isBuffering) && errorMsg.isEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xAA080C14))
                    .padding(horizontal = 24.dp, vertical = 16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.5.dp,
                        color = TvColors.AccentBlueBright
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "正在加载高清视频流...",
                        color = TvColors.TextPrimary,
                        fontSize = 14.sp
                    )
                }
            }
        }

        // 快进/快退居中提示
        if (seekHudText.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xCC0B101C))
                    .border(1.dp, TvColors.BorderFocus, RoundedCornerShape(14.dp))
                    .padding(horizontal = 22.dp, vertical = 12.dp)
            ) {
                Text(
                    text = seekHudText,
                    color = TvColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // 播放错误提示
        if (errorMsg.isNotEmpty()) {
            Surface(
                color = Color(0xDD0B101C),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, TvColors.BadgeHotEnd.copy(alpha = 0.65f)),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Text(
                    text = errorMsg,
                    color = TvColors.TextPrimary,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
                )
            }
        }

        // 顶部标题信息条
        AnimatedVisibility(
            visible = showOverlay,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color(0xD9080C14), Color.Transparent))
                    )
                    .padding(horizontal = 36.dp, vertical = 22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val epLabel = episodeTitles.getOrNull(currentEpIdx).orEmpty()
                Text(
                    text = if (epLabel.isNotEmpty()) "$title · $epLabel" else title,
                    color = TvColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${playbackSpeed}x  ·  按下键选集/换源/倍速",
                    color = TvColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
        }

        // 底部播放进度条 + 选集/线路/倍速面板
        AnimatedVisibility(
            visible = showOverlay || showPanel,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color(0xEB080C14), Color(0xFA080C14))
                        )
                    )
                    .padding(horizontal = 36.dp, vertical = 22.dp)
            ) {
                // 进度条行
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = TvColors.TextPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = formatDurationMs(positionMs),
                        color = TvColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.width(14.dp))
                    val progress = if (durationMs > 0L) {
                        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color.White.copy(alpha = 0.22f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .fillMaxHeight()
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(TvColors.AccentBlue, TvColors.AccentCyan)
                                    )
                                )
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(
                        text = formatDurationMs(durationMs),
                        color = TvColors.TextSecondary,
                        fontSize = 13.sp
                    )
                }

                // 遥控器下键呼出的选集、线路、倍速面板
                if (showPanel) {
                    Spacer(Modifier.height(16.dp))

                    // 倍速选择行
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "倍速",
                            color = TvColors.TextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.width(42.dp)
                        )
                        listOf(1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                            TvFilterChip(
                                label = "${spd}x",
                                selected = playbackSpeed == spd,
                                onClick = {
                                    playbackSpeed = spd
                                    exoPlayer.playbackParameters = PlaybackParameters(spd)
                                }
                            )
                        }
                    }

                    // 多线路切换行（仅影视点播有多条线路时展示）
                    if (target is TvPlayerTarget.Vod && vodRoutes.size > 1) {
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "线路",
                                color = TvColors.TextSecondary,
                                fontSize = 12.sp,
                                modifier = Modifier.width(42.dp)
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                itemsIndexed(vodRoutes) { rIdx, route ->
                                    TvFilterChip(
                                        label = route.flag,
                                        selected = rIdx == activeRouteIdx,
                                        onClick = {
                                            activeRouteIdx = rIdx
                                            currentEpIdx = currentEpIdx.coerceIn(0, (route.episodes.size - 1).coerceAtLeast(0))
                                            showPanel = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // 选集列表行
                    if (episodeTitles.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "选集",
                                color = TvColors.TextSecondary,
                                fontSize = 12.sp,
                                modifier = Modifier.width(42.dp)
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                itemsIndexed(episodeTitles) { idx, epTitle ->
                                    TvFilterChip(
                                        label = epTitle,
                                        selected = idx == currentEpIdx,
                                        onClick = {
                                            persistCurrentProgress()
                                            pendingSeekMs = 0L
                                            currentEpIdx = idx
                                            showPanel = false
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
