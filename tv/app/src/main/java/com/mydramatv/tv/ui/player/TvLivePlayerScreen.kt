package com.mydramatv.tv.ui.player

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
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
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.mydramatv.tv.data.ApiClient
import com.mydramatv.tv.data.LiveChannel
import com.mydramatv.tv.ui.components.ObserveTvLifecyclePause
import com.mydramatv.tv.ui.components.TvActionButton
import com.mydramatv.tv.ui.components.buildTvExoPlayer
import com.mydramatv.tv.ui.components.tvFocusableAction
import com.mydramatv.tv.ui.theme.TvColors
import kotlinx.coroutines.delay

/**
 * TV 端全屏电视直播播放器：
 * - 遥控器上/下键直接无缝切台，左/右键切换备用直播源线路，OK 键呼出半透明频道列表抽屉，返回键先关抽屉再退出；
 * - 某条线路报错时自动切往下一条备用源，保障客厅看电视顺畅不黑屏。
 *
 * @param apiClient 本地 Go 核心服务 API 客户端
 * @param initialChannel 初始进入的直播频道
 * @param channels 当前可切换的频道列表
 * @param favorites 当前已收藏频道名集合
 * @param onToggleFavorite 切换收藏状态回调
 * @param onBack 退出全屏播放回调
 */
@OptIn(UnstableApi::class)
@Composable
fun TvLivePlayerScreen(
    apiClient: ApiClient,
    initialChannel: LiveChannel,
    channels: List<LiveChannel>,
    favorites: Set<String>,
    onToggleFavorite: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val safeChannels = remember(channels, initialChannel) {
        if (channels.isNotEmpty()) channels else listOf(initialChannel)
    }
    var currentIdx by remember(initialChannel, safeChannels) {
        mutableIntStateOf(
            safeChannels.indexOfFirst { it.name == initialChannel.name && it.group == initialChannel.group }
                .coerceAtLeast(0)
        )
    }
    var sourceIdx by remember(currentIdx) { mutableIntStateOf(0) }
    var showDrawer by remember { mutableStateOf(false) }
    var showHud by remember { mutableStateOf(true) }
    var hudTrigger by remember { mutableIntStateOf(0) }
    var isBuffering by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf("") }

    val currentChannel = safeChannels[currentIdx.coerceIn(0, safeChannels.lastIndex)]
    val playerFocusRequester = remember { FocusRequester() }
    val drawerListState = rememberLazyListState()

    val exoPlayer = remember {
        buildTvExoPlayer(
            context = context,
            minBufferMs = 2500,
            maxBufferMs = 12000,
            startBufferMs = 1200,
            rebufferMs = 2000,
            seekClosestSync = false,
            targetBufferBytes = 10 * 1024 * 1024,
            backBufferMs = 0,
            minRetryCount = 2
        )
    }

    ObserveTvLifecyclePause(exoPlayer)

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    errorMsg = ""
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val urls = currentChannel.urls
                if (sourceIdx + 1 < urls.size) {
                    sourceIdx += 1
                    errorMsg = "当前线路不可用，正在自动切换线路 ${sourceIdx + 1}..."
                } else {
                    isBuffering = false
                    errorMsg = "频道线路暂时无法连接，请按左右键切源或上下键换台"
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // 切换频道或线路时通过本地 Go 容错代理拉流
    LaunchedEffect(currentIdx, sourceIdx) {
        val ch = safeChannels[currentIdx.coerceIn(0, safeChannels.lastIndex)]
        val rawUrl = ch.urls.getOrNull(sourceIdx) ?: ch.urls.firstOrNull().orEmpty()
        if (rawUrl.isEmpty()) {
            errorMsg = "该频道暂无可用播放线路"
            isBuffering = false
            return@LaunchedEffect
        }
        isBuffering = true
        errorMsg = ""
        showHud = true
        hudTrigger += 1
        val playUrl = runCatching {
            apiClient.tvResolveLivePlay(rawUrl, ch.headers)
        }.getOrDefault(rawUrl)
        exoPlayer.setMediaItem(MediaItem.fromUri(playUrl))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    // HUD 信息条 4.5 秒后自动淡出
    LaunchedEffect(hudTrigger, showDrawer) {
        if (showHud && !showDrawer) {
            delay(4500L)
            showHud = false
        }
    }

    // 关闭抽屉时把焦点归还给播放器根容器，确保遥控器上下键继续生效
    LaunchedEffect(showDrawer) {
        if (showDrawer) {
            drawerListState.scrollToItem(currentIdx.coerceAtLeast(0))
        } else {
            runCatching { playerFocusRequester.requestFocus() }
        }
    }

    BackHandler {
        if (showDrawer) {
            showDrawer = false
        } else {
            onBack()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(playerFocusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (showDrawer || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionUp, Key.ChannelUp -> {
                        currentIdx = if (currentIdx > 0) currentIdx - 1 else safeChannels.lastIndex
                        sourceIdx = 0
                        true
                    }
                    Key.DirectionDown, Key.ChannelDown -> {
                        currentIdx = if (currentIdx < safeChannels.lastIndex) currentIdx + 1 else 0
                        sourceIdx = 0
                        true
                    }
                    Key.DirectionLeft -> {
                        if (currentChannel.urls.size > 1) {
                            sourceIdx = if (sourceIdx > 0) sourceIdx - 1 else currentChannel.urls.lastIndex
                            showHud = true
                            hudTrigger += 1
                        }
                        true
                    }
                    Key.DirectionRight -> {
                        if (currentChannel.urls.size > 1) {
                            sourceIdx = if (sourceIdx < currentChannel.urls.lastIndex) sourceIdx + 1 else 0
                            showHud = true
                            hudTrigger += 1
                        }
                        true
                    }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        showDrawer = true
                        true
                    }
                    Key.Menu -> {
                        onToggleFavorite(currentChannel.name)
                        showHud = true
                        hudTrigger += 1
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
        if (isBuffering && errorMsg.isEmpty()) {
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
                        text = "正在连接 ${currentChannel.name}...",
                        color = TvColors.TextPrimary,
                        fontSize = 14.sp
                    )
                }
            }
        }

        // 错误提示卡片
        if (errorMsg.isNotEmpty()) {
            Surface(
                color = Color(0xDD0B101B),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, TvColors.BadgeHotEnd.copy(alpha = 0.6f)),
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

        // 底部频道 HUD 信息栏
        AnimatedVisibility(
            visible = showHud && !showDrawer,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color(0xE6080C14))
                        )
                    )
                    .padding(horizontal = 36.dp, vertical = 26.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(TvColors.AccentBlue)
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "${currentIdx + 1}",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = currentChannel.name,
                                color = TvColors.TextPrimary,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.width(12.dp))
                            if (currentChannel.group.isNotEmpty()) {
                                Text(
                                    text = currentChannel.group,
                                    color = TvColors.AccentCyan,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            if (favorites.contains(currentChannel.name)) {
                                Spacer(Modifier.width(10.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Star,
                                    contentDescription = "已收藏",
                                    tint = TvColors.BadgeGold,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        val lineInfo = if (currentChannel.urls.size > 1) {
                            "当前线路 ${sourceIdx + 1}/${currentChannel.urls.size}  ·  "
                        } else ""
                        Text(
                            text = "${lineInfo}上下键切台  ·  左右键切源  ·  OK 键频道列表  ·  返回退出",
                            color = TvColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        // 左侧毛玻璃频道抽屉
        AnimatedVisibility(
            visible = showDrawer,
            enter = slideInHorizontally(initialOffsetX = { -it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { -it }) + fadeOut(),
            modifier = Modifier.align(Alignment.CenterStart)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(340.dp)
                    .background(Color(0xEB0B101C))
                    .border(1.dp, TvColors.BorderSubtle)
                    .padding(horizontal = 18.dp, vertical = 22.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "频道列表 (${safeChannels.size})",
                        color = TvColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    val isFav = favorites.contains(currentChannel.name)
                    TvActionButton(
                        label = if (isFav) "已收藏" else "收藏当前台",
                        icon = if (isFav) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        primary = isFav,
                        onClick = { onToggleFavorite(currentChannel.name) }
                    )
                }

                Spacer(Modifier.height(14.dp))

                LazyColumn(
                    state = drawerListState,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(
                        items = safeChannels,
                        key = { idx, ch -> "${ch.group}_${ch.name}_$idx" }
                    ) { index, ch ->
                        val isPlaying = index == currentIdx
                        var itemFocused by remember { mutableStateOf(false) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    when {
                                        itemFocused -> TvColors.AccentBlue
                                        isPlaying -> TvColors.BgSurfaceElevated
                                        else -> TvColors.BgSurface.copy(alpha = 0.65f)
                                    }
                                )
                                .border(
                                    width = if (itemFocused || isPlaying) 1.5.dp else 1.dp,
                                    color = when {
                                        itemFocused -> Color.White
                                        isPlaying -> TvColors.BorderFocus
                                        else -> TvColors.BorderSubtle
                                    },
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .tvFocusableAction(
                                    onFocused = { itemFocused = it },
                                    onClick = {
                                        currentIdx = index
                                        sourceIdx = 0
                                        showDrawer = false
                                    }
                                )
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${index + 1}",
                                color = if (itemFocused || isPlaying) Color.White else TvColors.TextMuted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.width(30.dp)
                            )
                            Text(
                                text = ch.name,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = if (isPlaying || itemFocused) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (isPlaying) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(TvColors.AccentCyan)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
