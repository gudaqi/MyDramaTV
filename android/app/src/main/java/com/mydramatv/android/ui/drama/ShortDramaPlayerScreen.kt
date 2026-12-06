package com.mydramatv.android.ui.drama

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed as lazyRowItemsIndexed
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
import coil.compose.AsyncImage
import com.mydramatv.android.data.ApiClient
import com.mydramatv.android.data.DramaEpisode
import com.mydramatv.android.data.DramaSeries
import com.mydramatv.android.data.LocalPrefs
import com.mydramatv.android.ui.components.ElegantPillChip
import com.mydramatv.android.ui.components.ObserveLifecyclePause
import com.mydramatv.android.ui.components.ThinDraggableSeekBar
import com.mydramatv.android.ui.components.buildPlaybackExoPlayer
import com.mydramatv.android.ui.components.formatDurationMs
import com.mydramatv.android.ui.theme.LocalAppColors
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 抖音 / 红果短剧风格沉浸式竖屏刷剧页：
 * - 并发拉取详情与选集列表，减少等待直接秒开首集；
 * - 支持秒级断点续播、上下滑丝滑切集、播完自动翻页连播下一集；
 * - 单实例 ExoPlayer + 关键帧快进吸附 + 音频焦点接管，绝不后台偷跑流量或叠音；
 * - 单击暂停/继续、长按 2.0x 倍速快进松手恢复、适应/铺满比例切换、高灵敏进度条与分组选集抽屉。
 *
 * @param api 本地 Go 核心 API 客户端
 * @param prefs 本地偏好设置管理器（读写续播进度）
 * @param initialSeries 从短剧列表传入的剧集基础信息
 * @param onBack 返回短剧首页回调
 */
@OptIn(UnstableApi::class)
@Composable
fun ShortDramaPlayerScreen(
    api: ApiClient,
    prefs: LocalPrefs,
    initialSeries: DramaSeries,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val ext = LocalAppColors.current

    var detail by remember(initialSeries.id) { mutableStateOf(initialSeries) }
    var episodes by remember(initialSeries.id) { mutableStateOf<List<DramaEpisode>>(emptyList()) }
    var listLoading by remember(initialSeries.id) { mutableStateOf(true) }
    var listError by remember(initialSeries.id) { mutableStateOf("") }

    val savedRecord = remember(initialSeries.id) { prefs.getWatchProgress("hg:${initialSeries.id}") }
    val savedIndex = savedRecord?.episodeIndex ?: 0
    val savedPositionMs = savedRecord?.positionMs ?: 0L

    // 并发拉取完整详情和选集列表，缩短打开首屏等待
    LaunchedEffect(initialSeries.id) {
        listLoading = true
        listError = ""
        runCatching {
            coroutineScope {
                val detailDeferred = async { runCatching { api.hgSeriesDetail(initialSeries.id) }.getOrDefault(initialSeries) }
                val episodesDeferred = async { api.hgEpisodes(initialSeries.id) }
                detail = detailDeferred.await()
                episodes = episodesDeferred.await()
            }
        }.onFailure { err ->
            listError = err.message ?: "加载短剧选集失败"
        }
        listLoading = false
    }

    // 锁定竖屏浏览短剧，退出时恢复系统默认方向
    DisposableEffect(Unit) {
        val act = context as? Activity
        act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose {
            act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    BackHandler(onBack = onBack)

    when {
        listLoading -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                if (detail.coverUrl.isNotEmpty()) {
                    AsyncImage(
                        model = detail.coverUrl,
                        contentDescription = detail.title,
                        contentScale = ContentScale.Crop,
                        alpha = 0.35f,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(strokeWidth = 2.5.dp, color = ext.accent)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = detail.title,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    )
                }
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(8.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
                }
            }
        }

        listError.isNotEmpty() || episodes.isEmpty() -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Text(
                        text = listError.ifEmpty { "暂无可播放剧集" },
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 14.sp
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = onBack,
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ext.accent)
                    ) {
                        Text("返回", color = Color.White)
                    }
                }
            }
        }

        else -> {
            ShortDramaPagerBody(
                api = api,
                prefs = prefs,
                detail = detail,
                episodes = episodes,
                initialPage = savedIndex.coerceIn(0, (episodes.size - 1).coerceAtLeast(0)),
                initialResumePositionMs = savedPositionMs,
                onBack = onBack
            )
        }
    }
}

/**
 * 短剧 VerticalPager 主体与单实例 ExoPlayer 复用控制器。
 *
 * @param api 本地 Go 核心 API 客户端
 * @param prefs 本地偏好设置管理器
 * @param detail 短剧详情对象
 * @param episodes 完整分集列表
 * @param initialPage 初始定位集数索引
 * @param initialResumePositionMs 初始集数上次保存的秒级进度
 * @param onBack 返回回调
 */
@OptIn(UnstableApi::class)
@Composable
private fun ShortDramaPagerBody(
    api: ApiClient,
    prefs: LocalPrefs,
    detail: DramaSeries,
    episodes: List<DramaEpisode>,
    initialPage: Int,
    initialResumePositionMs: Long,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ext = LocalAppColors.current

    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { episodes.size })
    val prefetchedUrls = remember(detail.id) { mutableMapOf<Int, String>() }

    var videoLoading by remember { mutableStateOf(true) }
    var playError by remember { mutableStateOf("") }
    var isPaused by remember { mutableStateOf(false) }
    var normalSpeed by remember { mutableFloatStateOf(1.0f) }
    var isLongPressFast by remember { mutableStateOf(false) }
    var fillScreen by remember { mutableStateOf(false) }
    var showEpisodeSheet by remember { mutableStateOf(false) }
    var showIntroSheet by remember { mutableStateOf(false) }
    var appliedInitialSeek by remember(detail.id) { mutableStateOf(false) }

    var currentPosMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isDraggingBar by remember { mutableStateOf(false) }
    var dragPreviewMs by remember { mutableLongStateOf(0L) }

    // 复用单实例调优 ExoPlayer（快速起播、关键帧瞬时快进、严格限制内存、音频焦点接管）
    val exoPlayer = remember(context) {
        buildPlaybackExoPlayer(
            context = context,
            minBufferMs = 6_000,
            maxBufferMs = 15_000,
            startBufferMs = 400,
            rebufferMs = 800,
            seekClosestSync = true,
            targetBufferBytes = 8 * 1024 * 1024,
            backBufferMs = 0,
            minRetryCount = 3
        )
    }

    ObserveLifecyclePause(exoPlayer)

    /**
     * 持久化当前集数和秒级播放位置到本机偏好。
     */
    fun persistCurrentProgress() {
        val pageIdx = pagerState.settledPage.coerceIn(0, episodes.lastIndex)
        val ep = episodes.getOrNull(pageIdx) ?: return
        val epLabel = ep.title.ifEmpty { "第${if (ep.index > 0) ep.index else pageIdx + 1}集" }
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val dur = exoPlayer.duration.coerceAtLeast(ep.durationMs.coerceAtLeast(0L))
        prefs.saveWatchProgress(
            key = "hg:${detail.id}",
            title = detail.title,
            episodeIndex = pageIdx,
            episodeTitle = epLabel,
            positionMs = pos,
            durationMs = dur,
            coverUrl = detail.coverUrl,
            type = "hg"
        )
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> videoLoading = true
                    Player.STATE_READY -> videoLoading = false
                    Player.STATE_ENDED -> {
                        val next = pagerState.settledPage + 1
                        if (next < episodes.size) {
                            scope.launch { pagerState.animateScrollToPage(next) }
                        }
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    isPaused = false
                    videoLoading = false
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                videoLoading = false
                val msg = error.cause?.localizedMessage ?: error.localizedMessage ?: "未知错误"
                playError = "当前集加载失败：$msg"
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            persistCurrentProgress()
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // 定时同步进度条，每 3 秒顺手保存一次秒级续播点
    LaunchedEffect(exoPlayer) {
        var tick = 0
        while (true) {
            if (!isDraggingBar) {
                val dur = exoPlayer.duration
                val pos = exoPlayer.currentPosition
                if (dur > 0L) durationMs = dur
                if (pos >= 0L) currentPosMs = pos
            }
            tick++
            if (tick % 10 == 0 && exoPlayer.isPlaying) {
                persistCurrentProgress()
            }
            delay(300)
        }
    }

    // 解析并起播指定集数索引的挂起 Lambda
    val loadAndPlayEpisode: suspend (Int) -> Unit = { pageIdx ->
        val ep = episodes.getOrNull(pageIdx)
        if (ep != null) {
            val epLabel = ep.title.ifEmpty { "第${if (ep.index > 0) ep.index else pageIdx + 1}集" }
            val startSeekMs = if (!appliedInitialSeek && pageIdx == initialPage && initialResumePositionMs > 3_000L) {
                appliedInitialSeek = true
                initialResumePositionMs
            } else {
                appliedInitialSeek = true
                0L
            }

            prefs.saveWatchProgress(
                key = "hg:${detail.id}",
                title = detail.title,
                episodeIndex = pageIdx,
                episodeTitle = epLabel,
                positionMs = startSeekMs,
                durationMs = ep.durationMs.coerceAtLeast(0L),
                coverUrl = detail.coverUrl,
                type = "hg"
            )

            videoLoading = true
            playError = ""
            isPaused = false
            currentPosMs = startSeekMs
            durationMs = ep.durationMs.coerceAtLeast(0L)
            exoPlayer.stop()

            runCatching {
                val url = prefetchedUrls[pageIdx] ?: api.hgResolvePlay(ep.id).playUrl.also {
                    if (it.isNotEmpty()) prefetchedUrls[pageIdx] = it
                }
                if (url.isEmpty()) throw IllegalStateException("未解析到视频地址")
                exoPlayer.setMediaItem(MediaItem.fromUri(url))
                exoPlayer.playbackParameters = PlaybackParameters(normalSpeed)
                if (startSeekMs > 0L) {
                    exoPlayer.seekTo(startSeekMs)
                }
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
            }.onFailure { err ->
                videoLoading = false
                playError = err.message ?: "解析播放地址失败"
            }
        }
    }

    val activePage = pagerState.settledPage
    LaunchedEffect(activePage) {
        loadAndPlayEpisode(activePage)

        val nextIdx = activePage + 1
        val nextEp = episodes.getOrNull(nextIdx)
        if (nextEp != null && !prefetchedUrls.containsKey(nextIdx)) {
            while (true) {
                delay(2_500)
                val dur = exoPlayer.duration
                val pos = exoPlayer.currentPosition
                val nearEnd = dur > 0L && (pos * 100L / dur >= 65L || dur - pos <= 25_000L)
                if (nearEnd) {
                    runCatching {
                        val nextUrl = api.hgResolvePlay(nextEp.id).playUrl
                        if (nextUrl.isNotEmpty()) {
                            prefetchedUrls.keys.filter { it < activePage - 1 || it > activePage + 2 }
                                .forEach { prefetchedUrls.remove(it) }
                            prefetchedUrls[nextIdx] = nextUrl
                        }
                    }
                    break
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val ep = episodes[page]
            val isCurrent = page == activePage

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .pointerInput(isCurrent) {
                        if (!isCurrent) return@pointerInput
                        detectTapGestures(
                            onTap = {
                                if (exoPlayer.isPlaying) {
                                    exoPlayer.pause()
                                    isPaused = true
                                } else {
                                    exoPlayer.play()
                                    isPaused = false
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
            ) {
                if (isCurrent) {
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
                            if (pv.player !== exoPlayer) {
                                pv.player = exoPlayer
                            }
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
                } else {
                    val thumb = ep.coverUrl.ifEmpty { detail.coverUrl }
                    if (thumb.isNotEmpty()) {
                        AsyncImage(
                            model = thumb,
                            contentDescription = detail.title,
                            contentScale = ContentScale.Crop,
                            alpha = 0.45f,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                // 底部柔和暗角遮罩
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                            )
                        )
                )

                AnimatedVisibility(
                    visible = isCurrent && isPaused && !videoLoading && playError.isEmpty(),
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "继续播放",
                            tint = Color.White.copy(alpha = 0.92f),
                            modifier = Modifier.size(40.dp)
                        )
                    }
                }

                if (isCurrent && videoLoading && playError.isEmpty()) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(32.dp),
                        strokeWidth = 2.5.dp,
                        color = ext.accent
                    )
                }

                if (isCurrent && playError.isNotEmpty()) {
                    Card(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xDD1A1A20)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(text = playError, color = Color.White, fontSize = 13.sp)
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = { scope.launch { loadAndPlayEpisode(activePage) } },
                                shape = RoundedCornerShape(18.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ext.accent)
                            ) {
                                Text("重试", color = Color.White)
                            }
                        }
                    }
                }
            }
        }

        // 顶部透明返回栏 + 2.0x 提示
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.align(Alignment.CenterStart)
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
            }

            AnimatedVisibility(
                visible = isLongPressFast,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.FastForward,
                        contentDescription = null,
                        tint = ext.accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("2.0x 快进中", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // 拖动进度条时画面居中时间预览
        AnimatedVisibility(
            visible = isDraggingBar && durationMs > 0L,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "${formatDurationMs(dragPreviewMs)} / ${formatDurationMs(durationMs)}",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // 右侧单手大拇指快捷操作列
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 12.dp, bottom = 78.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            DramaSideAction(
                icon = Icons.AutoMirrored.Filled.List,
                label = "${activePage + 1}/${episodes.size}",
                onClick = { showEpisodeSheet = true }
            )
            DramaSideAction(
                icon = Icons.Default.Speed,
                label = "${normalSpeed}x",
                onClick = {
                    normalSpeed = when (normalSpeed) {
                        1.0f -> 1.25f
                        1.25f -> 1.5f
                        1.5f -> 2.0f
                        else -> 1.0f
                    }
                    exoPlayer.playbackParameters = PlaybackParameters(normalSpeed)
                }
            )
            DramaSideAction(
                icon = Icons.Default.AspectRatio,
                label = if (fillScreen) "铺满" else "适应",
                onClick = { fillScreen = !fillScreen }
            )
            DramaSideAction(
                icon = Icons.Default.Info,
                label = "剧情",
                onClick = { showIntroSheet = true }
            )
        }

        // 底部剧集信息 + 选集入口 + 超细丝滑进度条
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 6.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 74.dp, bottom = 6.dp)
            ) {
                Text(
                    text = detail.title,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                val epTitle = episodes.getOrNull(activePage)?.title.orEmpty()
                    .ifEmpty { "第${activePage + 1}集" }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "$epTitle · 共${episodes.size}集",
                        color = Color.White.copy(alpha = 0.86f),
                        fontSize = 12.5.sp
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "上滑下一集 · 长按2x",
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 11.sp
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.16f))
                        .clickable { showEpisodeSheet = true }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.List,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "选集 · 全 ${episodes.size} 集",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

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
                }
            )
        }
    }

    if (showEpisodeSheet) {
        val groupSize = 20
        val groupCount = (episodes.size + groupSize - 1) / groupSize
        var selectedGroup by remember(activePage) { mutableIntStateOf(activePage / groupSize) }
        val safeGroup = selectedGroup.coerceIn(0, (groupCount - 1).coerceAtLeast(0))

        ModalBottomSheet(
            onDismissRequest = { showEpisodeSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "${detail.title}（全 ${episodes.size} 集）",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (groupCount > 1) {
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        lazyRowItemsIndexed((0 until groupCount).toList()) { idx, _ ->
                            val start = idx * groupSize + 1
                            val end = minOf((idx + 1) * groupSize, episodes.size)
                            ElegantPillChip(
                                text = "$start-$end",
                                selected = idx == safeGroup,
                                onClick = { selectedGroup = idx }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                val startIdx = safeGroup * groupSize
                val endIdx = minOf(startIdx + groupSize, episodes.size)
                val slice = if (startIdx < endIdx) episodes.subList(startIdx, endIdx) else emptyList()
                LazyVerticalGrid(
                    columns = GridCells.Fixed(5),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.heightIn(max = 300.dp)
                ) {
                    itemsIndexed(slice) { offset, _ ->
                        val globalIdx = startIdx + offset
                        val selected = globalIdx == activePage
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) ext.accent else ext.inputBg)
                                .clickable {
                                    showEpisodeSheet = false
                                    scope.launch { pagerState.scrollToPage(globalIdx) }
                                }
                                .padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${globalIdx + 1}",
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showIntroSheet) {
        ModalBottomSheet(
            onDismissRequest = { showIntroSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (detail.coverUrl.isNotEmpty()) {
                        AsyncImage(
                            model = detail.coverUrl,
                            contentDescription = detail.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .width(76.dp)
                                .aspectRatio(0.75f)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = detail.title,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(6.dp))
                        val meta = listOfNotNull(
                            detail.statusText.takeIf { it.isNotEmpty() },
                            detail.score.takeIf { it.isNotEmpty() }?.let { "${it}分" },
                            detail.category.takeIf { it.isNotEmpty() }
                        ).joinToString(" · ")
                        if (meta.isNotEmpty()) {
                            Text(text = meta, fontSize = 12.sp, color = ext.accent)
                        }
                        if (detail.actors.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = detail.actors.joinToString(" / "),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (detail.abstractText.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = detail.abstractText,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/**
 * 抖音/红果风格右侧轻悬浮单手按钮。
 *
 * @param icon 图标矢量
 * @param label 下方短文字说明
 * @param onClick 点击回调
 */
@Composable
private fun DramaSideAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.36f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(21.dp)
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
