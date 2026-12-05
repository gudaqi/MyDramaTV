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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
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
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.mydramatv.android.data.ApiClient
import com.mydramatv.android.data.DramaEpisode
import com.mydramatv.android.data.DramaSeries
import com.mydramatv.android.data.LocalPrefs
import com.mydramatv.android.ui.components.ElegantPillChip
import com.mydramatv.android.ui.theme.LocalAppColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 抖音 / 红果短剧风格沉浸式竖屏刷剧页：
 * - 点短剧海报直达播放（自动恢复上次续播集数，省去多余中间详情页）；
 * - 支持上下滑动（VerticalPager）丝滑切集，单集播完自动平滑翻页连播下一集；
 * - 单一 ExoPlayer 复用架构：仅当前可见集解码拉流，后台不偷跑流量、不占多余内存；
 * - 全套顺手手势：单击秒暂停/继续、长按 2.0x 倍速快进松手恢复、底部超细进度条精准拖动、一键选集与简介抽屉。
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
    val scope = rememberCoroutineScope()
    val ext = LocalAppColors.current

    var detail by remember(initialSeries.id) { mutableStateOf(initialSeries) }
    var episodes by remember(initialSeries.id) { mutableStateOf<List<DramaEpisode>>(emptyList()) }
    var listLoading by remember(initialSeries.id) { mutableStateOf(true) }
    var listError by remember(initialSeries.id) { mutableStateOf("") }

    val savedIndex = remember(initialSeries.id) {
        prefs.getWatchProgress("hg:${initialSeries.id}")?.episodeIndex ?: 0
    }

    // 加载完整剧集信息与全部选集列表
    LaunchedEffect(initialSeries.id) {
        listLoading = true
        listError = ""
        runCatching {
            val fullDetail = runCatching { api.hgSeriesDetail(initialSeries.id) }.getOrDefault(initialSeries)
            val epList = api.hgEpisodes(initialSeries.id)
            detail = fullDetail
            episodes = epList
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
    var showEpisodeSheet by remember { mutableStateOf(false) }
    var showIntroSheet by remember { mutableStateOf(false) }

    var currentPosMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isDraggingBar by remember { mutableStateOf(false) }
    var dragPreviewMs by remember { mutableLongStateOf(0L) }

    // 复用单实例 ExoPlayer（OkHttp 连接池 + 抗抖动省流量缓冲），任何时候仅解码当前一集
    val exoPlayer = remember(context) {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(10_000, 25_000, 1_500, 3_500)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val okClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
        val httpFactory = OkHttpDataSource.Factory(okClient)
        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
            .apply { playWhenReady = true }
    }

    // 监听播完自动平滑上滑连播下一集，以及实时播放/缓冲状态
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> videoLoading = true
                    Player.STATE_READY -> videoLoading = false
                    Player.STATE_ENDED -> {
                        val next = pagerState.settledPage + 1
                        if (next < episodes.size) {
                            scope.launch {
                                pagerState.animateScrollToPage(next)
                            }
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
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // 定时刷新当前进度条与总时长（低频 300ms，几乎零 CPU 开销）
    LaunchedEffect(exoPlayer) {
        while (true) {
            if (!isDraggingBar) {
                val dur = exoPlayer.duration
                val pos = exoPlayer.currentPosition
                if (dur > 0L) durationMs = dur
                if (pos >= 0L) currentPosMs = pos
            }
            delay(300)
        }
    }

    // 解析并起播指定集数索引的挂起 Lambda（Kotlin 不允许局部 suspend fun，改用挂起函数值）
    val loadAndPlayEpisode: suspend (Int) -> Unit = { pageIdx ->
        val ep = episodes.getOrNull(pageIdx)
        if (ep != null) {
            val epLabel = ep.title.ifEmpty { "第${if (ep.index > 0) ep.index else pageIdx + 1}集" }
            prefs.saveWatchProgress("hg:${detail.id}", detail.title, pageIdx, epLabel)

            videoLoading = true
            playError = ""
            isPaused = false
            currentPosMs = 0L
            durationMs = ep.durationMs.coerceAtLeast(0L)
            exoPlayer.stop()

            runCatching {
                val url = prefetchedUrls[pageIdx] ?: api.hgResolvePlay(ep.id).playUrl.also {
                    if (it.isNotEmpty()) prefetchedUrls[pageIdx] = it
                }
                if (url.isEmpty()) throw IllegalStateException("未解析到视频地址")
                exoPlayer.setMediaItem(MediaItem.fromUri(url))
                exoPlayer.playbackParameters = PlaybackParameters(normalSpeed)
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
            }.onFailure { err ->
                videoLoading = false
                playError = err.message ?: "解析播放地址失败"
            }
        }
    }

    // 当用户上下滑动停稳在某一集时自动切播，并在观看到 65% 或最后 25 秒时静默预解析下一集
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
                        if (nextUrl.isNotEmpty()) prefetchedUrls[nextIdx] = nextUrl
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
        // 抖音/红果同款垂直翻页刷剧容器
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
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    // 非当前集仅展示封面图占位，零解码器开销、零偷跑流量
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

                // 底部柔和暗角遮罩，确保白色文字在亮画面上也清晰可读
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

                // 居中暂停图标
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

                // 居中加载转圈
                if (isCurrent && videoLoading && playError.isEmpty()) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(32.dp),
                        strokeWidth = 2.5.dp,
                        color = ext.accent
                    )
                }

                // 播放失败重试浮卡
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

        // 顶部极简透明返回栏 + 长按 2.0x 提示胶囊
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

        // 拖动进度条时画面居中浮现大号时间预览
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

        // 右侧单手大拇指快捷操作列（选集 / 倍速 / 剧情）
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 12.dp, bottom = 78.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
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
                icon = Icons.Default.Info,
                label = "剧情",
                onClick = { showIntroSheet = true }
            )
        }

        // 底部剧集信息 + 选集条 + 超细 2.5dp 丝滑拖动进度条
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 74.dp, bottom = 10.dp)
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
                // 底部快捷拉起选集小胶囊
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

            // 极简超细拖动进度条（平时 2.5dp 不遮画面，手指拖动时变粗）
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

    // 分组选集底部抽屉（20 集分组，自动高亮当前集）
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

    // 剧情简介底部抽屉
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
    icon: androidx.compose.ui.graphics.vector.ImageVector,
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

/**
 * 极简超细可拖动进度条：平时 2.5dp 不遮画面，点击或拖动时放大并实时反馈时间位置。
 *
 * @param positionMs 当前播放/拖动进度（毫秒）
 * @param durationMs 总时长（毫秒）
 * @param accentColor 已播放进度高亮色
 * @param isDragging 当前是否处于拖动状态
 * @param onDragStart 开始拖动回调（参数为目标毫秒）
 * @param onDragMove 拖动移动回调（参数为目标毫秒）
 * @param onDragEnd 松手确认跳转回调（参数为目标毫秒）
 */
@Composable
fun ThinDraggableSeekBar(
    positionMs: Long,
    durationMs: Long,
    accentColor: Color,
    isDragging: Boolean,
    onDragStart: (Long) -> Unit,
    onDragMove: (Long) -> Unit,
    onDragEnd: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var widthPx by remember { mutableIntStateOf(1) }
    val fraction = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(22.dp)
            .padding(horizontal = 14.dp)
            .onSizeChanged { if (it.width > 0) widthPx = it.width }
            .pointerInput(durationMs) {
                detectTapGestures { offset ->
                    if (durationMs > 0L) {
                        val ratio = (offset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                        onDragEnd((durationMs * ratio).toLong())
                    }
                }
            }
            .pointerInput(durationMs) {
                var latestMs = 0L
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        if (durationMs > 0L) {
                            val ratio = (offset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                            latestMs = (durationMs * ratio).toLong()
                            onDragStart(latestMs)
                        }
                    },
                    onHorizontalDrag = { change, _ ->
                        if (durationMs > 0L) {
                            change.consume()
                            val ratio = (change.position.x / widthPx.toFloat()).coerceIn(0f, 1f)
                            latestMs = (durationMs * ratio).toLong()
                            onDragMove(latestMs)
                        }
                    },
                    onDragEnd = {
                        if (durationMs > 0L) {
                            onDragEnd(latestMs)
                        }
                    },
                    onDragCancel = {
                        if (durationMs > 0L) {
                            onDragEnd(latestMs)
                        }
                    }
                )
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val barHeight = if (isDragging) 5.dp else 2.5.dp
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight)
                .clip(RoundedCornerShape(3.dp))
                .background(Color.White.copy(alpha = 0.28f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .background(if (isDragging) accentColor else Color.White.copy(alpha = 0.92f))
            )
        }
    }
}

/**
 * 将毫秒时长格式化为易读的 mm:ss 或 HH:mm:ss 字符串。
 *
 * @param ms 毫秒值
 * @return 格式化时间文本
 */
fun formatDurationMs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L)) / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(java.util.Locale.US, "%02d:%02d:%02d", h, m, s)
    } else {
        String.format(java.util.Locale.US, "%02d:%02d", m, s)
    }
}
