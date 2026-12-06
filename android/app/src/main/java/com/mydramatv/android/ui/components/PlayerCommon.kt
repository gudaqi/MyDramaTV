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
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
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

// 全局复用媒体拉流 OkHttpClient 与连接池，减少 TLS 握手与线程创建开销
private val SharedMediaOkHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .dns(Ipv4PreferredDns)
        .connectionPool(ConnectionPool(8, 2, TimeUnit.MINUTES))
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()
}

/**
 * 构建统一调优的 Media3 ExoPlayer 实例：
 * - 复用 IPv4 优先 OkHttp 连接池，提升分片请求稳定性；
 * - 接管系统音频焦点并在拔出耳机/蓝牙断开时自动暂停；
 * - 对点播启用 CLOSEST_SYNC 关键帧吸附定位，彻底消除快进时的黑屏/GOP 解码卡顿。
 *
 * @param context Android 应用上下文
 * @param minBufferMs 最小保持缓冲毫秒数
 * @param maxBufferMs 最大允许超前缓冲毫秒数
 * @param startBufferMs 首次起播所需缓冲毫秒数
 * @param rebufferMs 卡顿/快进后恢复播放所需缓冲毫秒数
 * @param seekClosestSync 是否启用关键帧近似快进定位（点播推荐 true，直播传 false）
 * @return 初始化完毕的 ExoPlayer 实例
 */
@OptIn(UnstableApi::class)
fun buildPlaybackExoPlayer(
    context: Context,
    minBufferMs: Int,
    maxBufferMs: Int,
    startBufferMs: Int,
    rebufferMs: Int,
    seekClosestSync: Boolean = true
): ExoPlayer {
    val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(minBufferMs, maxBufferMs, startBufferMs, rebufferMs)
        .setPrioritizeTimeOverSizeThresholds(true)
        .build()

    val httpFactory = OkHttpDataSource.Factory(SharedMediaOkHttpClient)
        .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")

    val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()

    return ExoPlayer.Builder(context)
        .setLoadControl(loadControl)
        .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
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
