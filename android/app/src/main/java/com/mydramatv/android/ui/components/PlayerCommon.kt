package com.mydramatv.android.ui.components

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.Inet4Address
import java.net.InetAddress
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * IPv4 优先的 DNS 解析器：避免部分国内手机网络/路由器的残缺 IPv6 线路导致视频分片连接挂起卡死。
 */
private val Ipv4PreferredDns = object : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val all = InetAddress.getAllByName(hostname).toList()
        return all.sortedBy { if (it is Inet4Address) 0 else 1 }
    }
}

// 全局复用轻量媒体拉流 OkHttpClient 与连接池：限制空闲连接与超时，避免长期占用手机内存或连接挂死
private val SharedMediaOkHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .dns(Ipv4PreferredDns)
        .connectionPool(ConnectionPool(5, 60, TimeUnit.SECONDS))
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()
}

/**
 * 构建统一调优且严格限制内存占用的 Media3 ExoPlayer 实例：
 * - 复用 IPv4 优先轻量 OkHttp 连接池，起播更快、减少线程与握手开销；
 * - 设置明确的缓冲字节上限与回退清理策略（targetBufferBytes），杜绝高码率影片撑爆手机内存；
 * - 接管系统音频焦点并在拔出耳机/蓝牙断开时自动暂停；
 * - 对点播启用 CLOSEST_SYNC 关键帧吸附定位，彻底消除快进卡顿。
 *
 * @param context Android 应用上下文
 * @param minBufferMs 最小保持缓冲毫秒数
 * @param maxBufferMs 最大允许超前缓冲毫秒数
 * @param startBufferMs 首次起播所需缓冲毫秒数
 * @param rebufferMs 卡顿/快进后恢复播放所需缓冲毫秒数
 * @param seekClosestSync 是否启用关键帧近似快进定位（点播/短剧 true，直播 false）
 * @param targetBufferBytes 允许在内存中缓冲的最大字节上限，防止高码率片源占用过多 RAM
 * @param backBufferMs 已播片段保留回退毫秒数（短剧/直播设为 0 最省内存）
 * @param minRetryCount 单个媒体分片失败时的自动重试次数
 * @return 初始化完毕的 ExoPlayer 实例
 */
@OptIn(UnstableApi::class)
fun buildPlaybackExoPlayer(
    context: Context,
    minBufferMs: Int,
    maxBufferMs: Int,
    startBufferMs: Int,
    rebufferMs: Int,
    seekClosestSync: Boolean = true,
    targetBufferBytes: Int = 10 * 1024 * 1024,
    backBufferMs: Int = 0,
    minRetryCount: Int = 3
): ExoPlayer {
    val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(minBufferMs, maxBufferMs, startBufferMs, rebufferMs)
        .setTargetBufferBytes(targetBufferBytes)
        .setBackBuffer(backBufferMs, false)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()

    val httpFactory = OkHttpDataSource.Factory(SharedMediaOkHttpClient)
        .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")

    val mediaSourceFactory = DefaultMediaSourceFactory(httpFactory)
        .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(minRetryCount))

    val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()

    return ExoPlayer.Builder(context)
        .setLoadControl(loadControl)
        .setMediaSourceFactory(mediaSourceFactory)
        .build()
        .apply {
            setAudioAttributes(audioAttributes, true)
            setHandleAudioBecomingNoisy(true)
            if (seekClosestSync) {
                setSeekParameters(SeekParameters.CLOSEST_SYNC)
            }
            playWhenReady = true
        }
}

/**
 * 监听页面宿主生命周期，在用户切回桌面或切换到其他 App（ON_STOP）时立即暂停播放器，
 * 释放硬解资源并停止后台耗电/偷跑流量。
 *
 * @param exoPlayer 需要受控暂停的 ExoPlayer 实例
 */
@Composable
fun ObserveLifecyclePause(exoPlayer: ExoPlayer) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && exoPlayer.isPlaying) {
                exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
}

/**
 * 高灵敏防打断细进度条：
 * 使用 rememberUpdatedState 绑定总时长，确保播放过程中时长变化绝不会中途打断手指拖动，
 * 具备 32dp 宽松热区与清晰的拖动放大视觉反馈。
 *
 * @param positionMs 当前播放或预览进度（毫秒）
 * @param durationMs 媒体总时长（毫秒）
 * @param accentColor 拖动高亮主题色
 * @param isDragging 是否处于拖动中
 * @param onDragStart 开始拖动回调（参数为目标毫秒）
 * @param onDragMove 拖动移动回调（参数为目标毫秒）
 * @param onDragEnd 松手确认跳转回调（参数为目标毫秒）
 * @param modifier 外部布局修饰符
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
    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestOnStart by rememberUpdatedState(onDragStart)
    val latestOnMove by rememberUpdatedState(onDragMove)
    val latestOnEnd by rememberUpdatedState(onDragEnd)

    val fraction = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(32.dp)
            .padding(horizontal = 12.dp)
            .onSizeChanged { if (it.width > 0) widthPx = it.width }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val dur = latestDurationMs
                    if (dur > 0L) {
                        val ratio = (offset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                        latestOnEnd((dur * ratio).toLong())
                    }
                }
            }
            .pointerInput(Unit) {
                var latestMs = 0L
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val dur = latestDurationMs
                        if (dur > 0L) {
                            val ratio = (offset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                            latestMs = (dur * ratio).toLong()
                            latestOnStart(latestMs)
                        }
                    },
                    onHorizontalDrag = { change, _ ->
                        val dur = latestDurationMs
                        if (dur > 0L) {
                            change.consume()
                            val ratio = (change.position.x / widthPx.toFloat()).coerceIn(0f, 1f)
                            latestMs = (dur * ratio).toLong()
                            latestOnMove(latestMs)
                        }
                    },
                    onDragEnd = {
                        if (latestDurationMs > 0L) {
                            latestOnEnd(latestMs)
                        }
                    },
                    onDragCancel = {
                        if (latestDurationMs > 0L) {
                            latestOnEnd(latestMs)
                        }
                    }
                )
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val barHeight = if (isDragging) 5.5.dp else 3.dp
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
                    .background(if (isDragging) accentColor else Color.White.copy(alpha = 0.94f))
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
        String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}
